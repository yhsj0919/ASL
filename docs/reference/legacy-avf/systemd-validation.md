# systemd、初始化账户与正常关机验收

2026-11-25，ALR 0.8.0，Xiaomi M367FC / Android 17，已有 Debian 13 ARM64 磁盘升级。

## 实现

- 初始化页面填写用户名、密码和确认密码；已有安装尚未创建普通账户时也先进入该页面。用户名校验拒绝系统保留名称和 shell 语法，密码为 8–128 个字符并拒绝换行/NUL。
- AccountCredentials 只在内存中暂存，不使用包含密码的 data class 字符串。密码字段不参与 rememberSaveable，提交后清空界面值。Guest 通过独立 vsock 4052 接收，写入 /run 下的原子临时文件；安装脚本消费并删除文件，通过 stdin 调用 chpasswd，再清除变量。
- Guest 使用标准 /etc/shadow 密码哈希和 Debian sudo 密码验证。未安装 NOPASSWD 规则，应用配置只保存账户名，不保存密码。最初的免密码 sudo 方案被自动审批拒绝，已改为密码验证方案，用户在初始化界面自行设置并在设备终端验证。
- 首次安装 systemd-sysv、libpam-systemd、sudo、dbus、util-linux、ca-certificates，之后 exec systemd 为 PID 1。普通用户通过专用 hvc0 串口服务自动进入本地控制台，需要提权时输入 sudo 密码。
- alr-network、alr-stats、alr-poweroff、alr-console 为四个独立 systemd 服务，分别管理 DHCP 续租、存储查询、宿主关机请求和本地登录。查询与控制分用 vsock 端口，控制端口不接受 Guest 本地 CID。
- 初始化引导同步 Android 时间。当前内核不支持外部模块且没有 /lib/modules，systemd-modules-load 仅在匹配的 modules.dep 存在时运行；不把无法加载模块的错误伪装成成功。另补齐本地主机名解析，消除 sudo 主机名告警。
- 应用停止不再向正常用户终端发送 sync/poweroff 命令；独立服务向 PID 1 发送 SIGRTMIN+4，请求正常 poweroff.target。应用等待 AVF 确认 VM 自行退出后才清理元数据，60 秒超时不会自动强停；重试仍走正常关机。

关机信号约定依据 [systemd 官方文档](https://www.freedesktop.org/software/systemd/man/257/systemd.html)。数据通道详见 protocol/stats.md。

## 真机结果

1. 用户在初始化界面自行提交账号密码，账户 alr 创建成功。未在聊天中索取密码，未通过 adb 输入或读取用户密码。
2. systemd 版本 257.13-1~deb13u1，/proc/1/comm 为 systemd；修复模块加载条件后，systemctl is-system-running 为 running，systemctl --failed 为 0 个失败单元。
3. 默认 id 为 uid=1000(alr)、gid=1000(alr)、groups=1000(alr),27(sudo)，不是 root。四个 ALR 服务均 active。
4. 未认证的 sudo -n true 提示需要密码；用户在设备终端输入初始化密码后，sudo 验证脚本执行 id 得到 uid=0(root)。重启后缓存失效，再次 sudo -n true 仍要求密码。
5. 用 sudo 创建并启用一次性自启验证服务，首次运行记录 08:36:51 UTC；应用正常停止后再次开机自动记录 08:39:56 UTC。测试单元在第二次执行后自行禁用并删除，未作为永久产品服务留下。
6. 普通用户写入 /home/alr/alr-persistence-check.txt。正常关机后再次开机，内容仍为 ALR_USER_FILE_PERSISTED；Git 2.47.3、Python 3.13.5 仍可运行。
7. 应用停止触发网络服务收到 SIGTERM、VM 自行退出，vm 元数据目录为空。离线读取 ext4 超级块：s_state=01 00（干净），s_feature_incompat=c2 22 00 00，不含需要恢复的 0x4 标记。
8. 另在终端前台运行一个 sleep 120 秒的 Python 进程，应用停止仍可通过独立通道正常关机；同样得到干净 ext4 状态，无需向该进程 stdin 注入 shell 命令。
9. 后续启动继续自动登录 alr，无需重新设置密码。/run/alr-account 与 .tmp 文件不存在。应用资源配置只有 mode、diskGiB、memoryMiB、accountUsername 四个键。

ext4 字段位置和恢复标记参考 [Linux 内核文档](https://docs.kernel.org/filesystems/ext4/super.html)：超级块从 1024 字节起，s_state 位于其 0x3A，s_feature_incompat 位于 0x60。本轮未执行强制修复来制造干净结果。

本次从已有环境升级，apt 报告额外下载 7796 kB、安装增加约 30.7 MB；全新环境的依赖下载量可能不同，界面和第 7 步不把该数值当作固定大小。

## 检查和范围

assembleDebug、runtime-core:test、runtime-avf:testDebugUnitTest、lintDebug 通过：核心 17 项、网络事件 3 项，共 20 项测试，lint 无 Error。新增账户测试覆盖 Unicode 密码、保留用户名、shell 语法、换行帧破坏、短密码，以及对象字符串不暴露密码。

本次关机验收走应用“停止”，重启指正常停止后再次启动；终端自行执行 reboot/poweroff 后的应用状态同步未单独验收。首次安装中断、断网重试和 60 秒关机超时没有故意在真机诱发。图形桌面与 tty 视图尺寸持续同步仍未实现。

本地证据在忽略目录 evidence/local：system-account-empty.xml（空表单）、system-first-boot.log、system-auth-and-service.log、system-first-poweroff.log、system-after-restart.log、system-busy-poweroff.log、system-final-validation.log、system-final-stopped.xml。没有保存填写中的密码表单截图或 XML。
