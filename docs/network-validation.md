# AVF Debian 联网验收

2026-11-25，ALR 0.6.0，在已连接 Xiaomi M367FC / Android 17 真机测试。使用已有 Debian 磁盘升级，没有删除或重装用户系统。

## 实现

- runtime-avf 的 AvfApi 显式启用 CustomImageConfig 网络；兼容 useNetwork / setNetworkSupported 两个方法名，缺失时报告实际错误。
- image-store 的 guest/alr-network 配置 virtio 网卡和 loopback，使用引导组件已有 BusyBox udhcpc 获取租约。dhcp-hook 应用地址、路由、DNS，并输出配置事件；DHCP 客户端保留在后台续租，首次取不到租约时后台重试。
- 开机以 alr.epoch 内核参数传入 Android 当前时间，init 设置 Guest 时钟。首次实测暴露 Guest 默认 1970 年导致 apt 签名验证失败，修复后无需手动改时间。
- init、alr-init、alr-network 和 dhcp-hook 独立维护，统一打进 initramfs 覆盖层并参与升级哈希；已有安装也更新 ALR 管理的脚本。用户数据、已安装软件及个人 .bashrc 不会被替换。
- session.network 暴露 DHCP 配置状态，看板分开显示宿主连接与 Guest 地址；地址已分配不等同于互联网验证通过。控制台解析支持事件跨读取边界，不把带提示符的命令回显识别成事件。

网络与时间同步方案参考固定版本 Podroid 的 AvfEngine、AvfReflect、podroid-network 和 podroid-bootstrap；未引入其 OpenRC 服务或整个基础环境。

## 真机结果

1. DHCP：首次最终版开机获得 10.174.193.197，正常停止后再次开机获得 10.174.193.142；路由、DNS 自动配置，不硬编码 IP。
2. 时间：重启后终端 `date -u` 为 2026-11-25 07:30 UTC，与宿主一致。
3. `getent hosts deb.debian.org` 成功；`apt-get update` 完成，保留软件源签名和有效期校验。
4. `apt-get install -y ca-certificates git python3 curl` 完成。
5. `git --version` 输出 2.47.3；`python3 --version` 输出 3.13.5，执行 `python3 -c 'print(6*7)'` 输出 42。
6. `curl -I --fail --max-time 20 https://deb.debian.org/debian/` 返回 HTTP/2 200，未使用 -k 或关闭证书校验。
7. 正常停止触发 Guest sync，VM 元数据清空、磁盘保留；重启后 Git、Python、HTTPS 均再次通过，/root/alr-python-check.txt 仍为 42，原 /root/alr-persistence.txt 的标记 ALR_PERSISTENCE_20261125 仍在。
8. 停止后看板 Guest 地址清空，重启后显示新 DHCP 地址。齿轮进入设置、左侧箭头返回终端均通过；运行终端从 y=222 开始，旧界面为 y=683，资源与启停区不再常驻。
9. 提示符输出真实 ANSI 颜色：用户名绿色、路径蓝色，ls/grep 默认启用自动颜色；真机截图已检查。

本地原始证据位于忽略目录 evidence/local：network-apt-update.log、network-before-restart.log、network-after-restart.log、network-settings.xml、network-terminal.xml、network-dashboard.xml、network-stopped.xml 和 terminal-color-compact.png。

## 自动检查与限制

assembleDebug、runtime-core:test、runtime-avf:testDebugUnitTest、lintDebug 均通过。核心 8 项测试和网络事件 3 项测试通过，lint 无 Error；配色脚本变更后重新 assembleDebug 并安装确认。

本次网络验收使用已有磁盘，未删除用户系统重新跑一遍全新下载。尚未实测 Android 切换网络/VPN 后的即时恢复、长达一小时的 DHCP 自动续租、断网后恢复以及多厂商固件。续租/重试代码已接入，不能把尚未观察到的长时间行为称作实测通过。systemd、Guest 图形桌面与自动资源策略尚未实现。
