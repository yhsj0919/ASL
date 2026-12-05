# 首次使用与 Debian 终端验收

2026-11-25，Asia/Shanghai。ALR 0.3.0，设备 M367FC，固件 OS4.0.21.0.XBMCNXM，普通调试应用身份 dev.alr.app。

这次验收要求可交互终端，替代此前仅执行内核的验证标准。早期内核测试不代表首阶段成功。

## 首次准备

在应用界面点击“启动 Debian”。此前的 kernel-smoke 私有目录不参与此流程；debian-v1 目录初始不存在。镜像由 Android 应用直接从网络下载，没有通过 ADB 注入。

1. 下载固定 Podroid v1.3.0 引导包，SHA-256 校验通过后提取并解压内核、准备带 ALR init 覆盖层的 initrd，删除原下载包。
2. 下载固定提交的官方 Debian ARM64 OCI rootfs，校验 SHA-256。
3. 应用创建独立的 2 GiB 持久化磁盘文件。首次 Guest 启动初始化 ext4，解包 Debian，生成 shell 引导入口。
4. Guest 输出 ALR_GUEST_READY 后，应用显示“Debian 终端已就绪”。只有框架接受 run 不会显示就绪。

下载总量 374,935,491 字节，约 358 MiB，界面按约 375 MB 提示。引导包暂时使用完整上游 APK，后续自建可复现的精简引导资产后可减少下载量。实际来源与摘要见 images/debian-arm64.manifest.json。

## 已实测

| 验收 | 结果 |
| --- | --- |
| 首次应用内下载、校验、准备和启动 | 通过 |
| 中途取消，再次点击启动 | 通过；约 110 MiB 部分文件得到保留，重试后下载完成；续传按服务器 Range 响应处理 |
| 内置终端真实键盘输入 | 通过；控制台双向输入输出 |
| uname -a | Linux 7.3.0 / aarch64 |
| cat /etc/os-release | Debian GNU/Linux 13，DEBIAN_VERSION_FULL=13.8 |
| dpkg --print-architecture | arm64 |
| 文件写入并读取 | /root/alr-persistence.txt 返回 ALR_PERSISTENCE_20261125 |
| 停止时同步 | Guest 返回独立的 ALR_DISK_SYNCED 行后停止并删除 VM 元数据 |
| 停止后启动 | 复用本地镜像与原磁盘，没有重新下载或重新格式化 |
| 重启后读取测试文件 | 返回相同内容，持久化通过 |
| Ctrl-C | 中断 sleep 30，随后的 echo ALR_INPUT_OK 立即执行 |
| 切回桌面，再打开应用 | 同一 Guest 会话继续可操作 |
| 最终 APK 更新后冷启动 | 无需重新下载，仍能读取此前文件 |
| 启动及快捷键后的物理键盘焦点 | 已修正并实测，回车发送给终端；echo ALR_FOCUS_OK 返回相同标记 |

本机原始证据：evidence/local/debian-first-boot.log、debian-restart.log、debian-final.log 和 terminal.png（Git 忽略）。应用的 files/debian-console.log 保存最近一段控制台日志，限制约 2 MiB；终端滚屏独立保留 4000 行。

## 功能边界

- 当前为可操作完整 Debian 根文件系统的开发者 root 终端，能运行任意已安装程序，不是预设命令面板。
- 以最小 shell supervisor 作为 PID 1，尚未接入 systemd 与普通用户桌面会话。
- 尚未配置 Guest 网络，因此本轮没有宣称 APT 联网安装通过。
- 初始 Guest 控制台尺寸为 100×32。终端视图可调整尺寸，Guest tty 尺寸暂未自动同步，需要时可执行 stty rows N cols M。
- 未测 Android 设备重启、异常断电和锁屏恢复；不能将 VM 启停的持久化结果替代这些验收。

## 重试与数据

网络失败显示具体错误，可点击重试；.part 文件保留用于 HTTP Range 续传。SHA-256 不匹配会丢弃该下载并提示重新获取。已存在的用户 root.img 不会由 Android 下载流程覆盖；Guest 仅允许初始化内容全零的磁盘，无法识别的非空磁盘进入恢复 shell。

正常停止先向 shell 发送中断、保存 history 并执行 sync，等待确认后停止 VM。同步超时会显示失败，不假报已保存。
