# AVF 真机验证

日期：2026-11-25，Asia/Shanghai。应用：ALR 0.2.0 / versionCode 2，ADB 安装的普通调试应用，包名 dev.alr.app。

## 环境

- 设备报告型号：M367FC；ABI：arm64-v8a。
- 固件：Xiaomi/yingtian/yingtian:17/CP2A.260605.016/OS4.0.21.0.XBMCNXM:user/release-keys。
- AVF feature 和 /apex/com.android.virt 均存在。
- ALR 的 MANAGE_VIRTUAL_MACHINE 与 USE_CUSTOM_VIRTUAL_MACHINE 已通过 ADB 授予，应用内检查均通过。
- ALR 进程取得 VirtualMachineManager；getCapabilities 返回 3，包含非保护 VM 能力；自定义镜像配置 API 可访问。

## 构建

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon --console plain
```

结果：构建、4 项核心测试、lint 均通过。lint 仍有版本更新、target SDK、备份规则和图标提示，无阻断错误。

## 本地测试资产

本次只提取已安装 Podroid 的公开 APK 内核资产，未读取其私有数据或控制其 VM。安装包不保证与锁定源码提交对应，故另记实际二进制哈希。

- Podroid APK SHA-256：705d7f400e32d8e0b0f49b52c97dc25cd20bc8719bcecc1d24eb070b4456d6a3。
- 内核来源：APK 的 assets/vmlinuz-virt，gzip 解压得到原始 ARM64 Image。
- Image SHA-256：f141f566d82047a837890c1e9f6f1bf0d775dff1e688b88967771766c2e78782。
- Image 大小：63,392,256 字节；实测日志报告 Linux 7.3.0。
- 开发资产位于忽略的 build/bootstrap 中，不含在 ALR APK 或 Git 中。

开发者准备同一原始 Image 后执行（替换设备序列号）：

```powershell
adb -s <serial> push build/bootstrap/Image /data/local/tmp/alr-smoke-Image
adb -s <serial> shell run-as dev.alr.app mkdir -p files/kernel-smoke
adb -s <serial> shell run-as dev.alr.app cp /data/local/tmp/alr-smoke-Image files/kernel-smoke/Image
```

随后在 ALR 刷新诊断并点击“运行内核测试”。该准备方式仅适用于 debuggable 开发包，不作为用户镜像导入流程。

## 实测步骤与结果

1. ALR 应用内前置诊断：7 项通过。
2. 创建独立命名的临时非保护 VM：成功。
3. 运行配置：256 MiB 内存、平台默认 CPU 配置、console=hvc0 panic=0，无 initrd、无根磁盘、未配置网络。
4. 控制台读取：成功，出现内核驱动初始化和预期的 VFS 无 rootfs panic。
5. 停止并删除：成功，cleanupSucceeded=true；应用私有 vm 目录为空。
6. 最终 APK 已安装并打开。

证据在本机忽略目录 evidence/local/kernel-smoke-result.txt，应用内保留 files/kernel-smoke-result.txt。提取命令：

```powershell
adb -s <serial> shell run-as dev.alr.app cat files/kernel-smoke-result.txt
adb -s <serial> shell run-as dev.alr.app ls -la vm
```

早期版本仅匹配 Linux version，误判为未确认。实测此固件的控制台未保留早期 banner，已改为同时接受该无 rootfs 测试特定的 VFS panic；读者在 run 前接入。VM run 返回本身仍不计为内核执行通过。

## 尚未验收

本次只证明 ALR 的 AVF 接入、Linux 内核执行、停止和删除。Debian rootfs、systemd、磁盘持久化、设备重启、Guest Agent、网络和图形均未验收。两个上游原版的完整构建与运行基线也尚未完成。

下一步准备有版本与校验值的 Debian 镜像和启动链，先跑通控制台与持久化，再增加 Guest Agent。
