# 架构与参考边界

记录日期：2026-11-25。交接文档是设计输入，用户指定 Podroid、DroidNative 与 Linuxhub 为参考项目。

## 架构方向

Android UI → Runtime Backend → AVF Debian VM → Guest Agent → 普通用户 D-Bus / X11 会话。

图形：暂不接完整桌面。共享 Xtigervnc + Openbox 会话，Gio 读取和启动 .desktop 应用，XComposite / XDamage 捕获每个 Linux 窗口，通过私有 vsock RFB 连接传给 Android。顶层窗口映射独立 Android 文档任务，transient 对话框跟随父窗口，override-redirect 菜单在原始坐标显示为浮层。`dev.alr.graphics.protocol` 负责协议，`dev.alr.graphics` 负责原生像素显示与输入，app 只管理 Android 窗口。中文语言环境与字体在基础初始化安装。当前软件绘制，GPU 后续单独验证；不实现 PRoot 回退。

当前采用 Kotlin + Compose + Miuix；模拟状态和一次性内核测试入口已移除。`dev.alr.runtime` 暴露会话状态、启停和控制台 API；`dev.alr.images` 完成首次下载与校验；`dev.alr.avf` 管理持久化 Debian 根磁盘和控制台；`dev.alr.terminal` 提供真实终端；app 的前台服务持有会话。已实测正常启停、文件跨 VM 重启保留与后台切回。

## AVF GPU 真机探测

2026-11-26，在小米平板以 AOSP Terminal 的自定义 GPU 配置为参考测试。Android 提供 Mali Vulkan 驱动；AVF 框架提供 GpuConfig，渲染布尔参数在该固件上使用 java.lang.Boolean。

- VirGL（virglrenderer + virgl2）：参数传入 crosvm，GPU 工作线程报 invalid rutabaga build parameters，Guest 未启动。
- gfxstream（gfxstream-vulkan 和 gfxstream-composer）：Guest、普通用户终端和图形会话正常启动。Guest 枚举到 virtio GPU（设备 ID 0x0010），但驱动未绑定。Podroid 7.3.0 的运行内核配置明确为 CONFIG_DRM 未开启，系统没有 /dev/dri，也没有可加载的匹配模块。
- 接入顺序：先用单独的实验内核启用 DRM 与 virtio-gpu，验证渲染节点，再验证 Vulkan 物理设备和实际绘制。最后评估现有 Xtigervnc 窗口怎样使用这条路径。成功枚举虚拟设备不代表硬件渲染已启用。

参考：[AOSP Terminal GPU 配置](https://android.googlesource.com/platform/packages/modules/Virtualization/+/8e2475af9af45098e21c515d786680280709697f/android/TerminalApp/java/com/android/virtualization/terminal/VmLauncherService.kt#245)

## DroidNative

[架构原文](https://github.com/DroidNative/DroidNativeApp/blob/main/docs/architecture.md) 描述 Android 内 Wayland compositor 和每个顶层窗口对应 WindowActivity 的方式。重点审阅 app 中窗口、Surface、输入及 compositor 生命周期。上游运行环境为 Void + PRoot。

跨 VM 时不能直接沿用同内核 Unix socket / memfd / dma-buf 的传递假设。需要独立设计帧传输、窗口 ID、同步和背压。现在没有复制其实现。

## Podroid

[仓库](https://github.com/ExTV/Podroid) / [后端说明](https://extv.github.io/Podroid/guide/backends.html)。上游确有 AVF 后端，并提供 QEMU 与实验性 UML。其 AVF 自动选择检查 feature、MANAGE_VIRTUAL_MACHINE、USE_CUSTOM_VIRTUAL_MACHINE 及 non-protected VM 能力。文档描述通过 ADB 或 Shizuku shell 授予两个权限，并提供诊断和启动 smoke test。

上游文档用于确定探测项。ALR 自身身份的权限、系统服务、自定义配置、Debian 启动、持久化和正常关机已在当前固件实测通过，记录见 terminal-validation.md 与 systemd-validation.md。feature 存在不等于端到端可用。

优先追踪：AVF 探测与 API 调用 → VM 配置和启动回调 → Alpine 内核与 rootfs 契约 → 控制台与 vsock → 持久化盘和共享目录。Debian 适配需重新验证内核、init、磁盘布局、systemd 和普通用户会话。

## Linuxhub

[仓库](https://github.com/xishanp/Linuxhub)，固定提交 f25d631b02a2cfe4286db472daacd5ed5eff68be，源码在 references/Linuxhub。

上游采用 Ubuntu 24.04.4 + PRoot + GNOME 46 / Lorie X11。ALR 继续采用 Debian + AVF，重点借鉴流程设计与模块边界；跨 VM 的传输和 GPU 路径单独验证。

已初读 README、ARCHITECTURE、OFFLINE_ASSETS 及下列源码（相对 app/src/main/java/com/doro/terminal/shell/linux）：

- OfflineInstallProgress.kt、InstallFailureSummary.kt：安装、配置进度及面向用户的错误摘要。
- DeviceGpuProbe.kt：驱动条件探测与软件回退；不能代替 ALR 的 GPU 真机验收。
- RustSessionControl.kt：桌面会话控制边界，后续追踪 rust/linuxhub-sessiond。

后续重点查看终端工作区 TerminalWorkspace.kt / DoroTerminalPane.java、x11 显示目录，以及 SetupCatalog.kt / VendorAppsUpgradePolicy.kt 的初始化与升级策略。终端工作区位于 app/src/main/java/com/java/myapplication，显示目录位于 app/src/main/java/com/doro/terminal/shell/x11。

Linuxhub 根 LICENSE 为 GPL v3 文本，具体模块和依赖在引入时核对。本轮完成参考登记和源码初读，原版尚未构建或运行。

## 上游版本与许可证

三个上游已下载并固定提交，见根目录 upstreams.lock.json。已审阅 Podroid 的 AVF 实现与终端，以及 DroidNative 的架构和 WindowActivity。`dev.alr.terminal` 引入了 Podroid 维护的 Termux terminal-emulator 和 terminal-view Java 源码与资源，保留来源和许可证记录，新增独立控制台字节流适配，见 app/src/main/assets/licenses/termux/ORIGIN.md。其余 AVF 适配与首次准备流程为 ALR 实现。

AVF 实现使用 HiddenApiBypass 6.1 开放当前进程的 AVF API 前缀；界面使用 Miuix 0.8.8。未设置全局隐藏 API 策略。引导资产和 Debian rootfs 从固定上游下载并校验。首次 shell 引导安装 systemd 与用户会话组件，之后以 systemd 为 PID1；初始化账户通过独立 vsock 传入，sudo 使用密码验证。网络、状态、关机和串口登录由独立 systemd 服务管理，启动时同步 Android 时间。

## 下一实施顺序

1. 已固定两个上游提交并建立 ALR 标准构建；两个原版完整构建基线尚未验收。
2. 已验证 ALR 自身身份下的 AVF、首次下载、Debian 终端和文件持久化，见 terminal-validation.md；早期内核记录见 device-validation.md。
3. 已接入 Guest 网络、systemd 和普通用户会话；后续扩大异常恢复和设备重启验收。
4. 接入版本化 Agent 与会话恢复。
5. 已接入应用列表和 Linux 窗口映射，继续扩大真实应用与输入法兼容性验收；完整桌面暂缓。

