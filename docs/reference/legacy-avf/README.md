# ASL · Android Subsystem for Linux

安卓 Linux 子系统

Android 上的 AVF Debian ARM64 运行环境。当前版本 0.11.0 已跑通首次下载、持久化磁盘、systemd、普通用户与密码 sudo、彩色终端、Guest 联网、自动资源配置和正常关机，初始化后提供看板、终端、应用三个入口。图形环境按需安装，读取已安装应用的 .desktop 条目，按 Linux 顶层窗口打开独立 Android 窗口，默认以窗口原生像素绘制。

## 使用

1. 安装调试 APK，为 dev.alr.app 授予两项 AVF 开发权限。
2. 首次打开进入初始化页，设置用户名、密码、确认密码，默认使用自动资源配置；手动参数在高级设置。首次镜像需要下载约 375 MB，支持取消及续传。第 7 步还会从 Debian 下载 systemd、sudo、D-Bus、登录组件、中文语言包与字体，具体大小由 apt 显示。已有系统升级时先补账户设置，旧文件保留。
   准备面板列出全部 7 步、每项状态及两项下载清单：引导组件约 310.1 MiB、Debian rootfs 约 47.5 MiB。缓存标记为已复用，系统盘按选定容量在本地创建。
3. 首次就绪后进入看板；已有账户的安装直接进入看板。底部切换看板、终端、应用。默认终端使用初始化账户，sudo 验证该账户密码；可用 passwd 修改密码。升级前 /root 下的文件仍在，需用 sudo 访问。初始化清单保留在设置页，看板区分宿主统计与 Guest 配置。
4. 点击“停止”，应用通过独立 vsock 通道请求 systemd 正常关机，等待服务退出和 VM 自行停止后清理元数据；超时会报告失败，不自动强停正常系统。设置中的资源修改下次启动生效；磁盘支持保留数据的停机扩容，不支持缩容。新安装自动选择 512 MiB 至 4 GiB 的内存上限、32 GiB 稀疏磁盘容量；已有安装保留原手动配置。

看板与设置显示磁盘文件实际占用、Guest 可用空间；宿主可用存储单独标识。Guest 剩余低于容量的 10% 且不足 2 GiB 时提示停机扩容；128 GiB 为当前上限。内存自动配置不等于即时回收，当前设备短时测试未观察到 Guest 释放内存后宿主 RSS 立即下降，详见 [自动资源验收](docs/automatic-resources-validation.md)。

```powershell
adb -s <serial> shell pm grant dev.alr.app android.permission.MANAGE_VIRTUAL_MACHINE
adb -s <serial> shell pm grant dev.alr.app android.permission.USE_CUSTOM_VIRTUAL_MACHINE
```

Guest 开机通过 DHCP 获取地址、路由和 DNS，从 Android 同步时间；看板分别展示宿主网络与 Debian 网络配置。终端运行时隐藏资源和启停区，设置为齿轮 action，返回为左侧箭头。默认提示符、ls 和 grep 支持彩色输出。

日常启动使用 systemd；最小 shell 只用于首次安装和失败恢复。内置控制台 Guest tty 初始尺寸为 100×32，暂未自动同步视图尺寸。账号密码只在应用内存与 Guest 临时通道中短暂传递，Guest 保存标准密码哈希；应用配置只保存用户名。没有免密码 sudo。验收见 [systemd 与用户会话](docs/systemd-validation.md)。

“应用”页按需安装 X11、Openbox、应用识别组件和 Mousepad，不安装完整桌面。应用列表读取 Linux 的 .desktop 名称、描述和图标，点击通过 GLib 启动；每个 Linux 顶层窗口独立映射到 Android，菜单在父窗口的原始坐标显示，对话框保留 Linux 的归属与模态。关闭窗口不停止 Linux，断开显示连接也不杀应用。设置支持自动 DPI 和 75%–200% 缩放，保留原生像素。中文语言环境与文泉驿字体在基础初始化安装，已有安装下次启动补齐；支持中文翻译的应用默认使用中文菜单。当前仍为软件绘制，支持 Android 与 Linux 双向纯文本剪贴板，图形窗口获得焦点时同步。GPU 和音频尚未接入。验收见 [应用与中文](docs/application-windows-validation.md)。

首次安装软件可在终端执行 `sudo apt-get update`，然后 `sudo apt-get install -y ca-certificates git python3 curl`。软件源保留正常签名验证，HTTPS 使用 ca-certificates 验证证书；没有禁用校验。网络验证记录见 [docs/network-validation.md](docs/network-validation.md)。

## 构建

使用 JDK 17+ 和 Android SDK 36。设置 ANDROID_HOME 或在 local.properties 中填写 sdk.dir。Gradle Wrapper 8.13（含 SHA-256）、AGP 8.13.2、Kotlin 2.3.20、Compose、Miuix 0.8.8。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb -s <serial> install -r app\build\outputs\apk\debug\app-debug.apk
```

默认使用 Android 调试签名；本机若有 .local/debug.keystore，则保留初版签名。密钥与构建产物不提交。构建还需 Android NDK 29.0.14206865，用于从源码生成无 libc 依赖的 ARM64 Guest 只读状态服务；APK 中附带该小型程序，用户初始化不额外下载它。

## 功能包

| 包 | 职责 | 基本 API |
| --- | --- | --- |
| dev.alr.runtime | 不依赖 Android 的 Runtime API、会话状态与诊断模型 | RuntimeBackend |
| dev.alr.images | 下载、校验、引导资产处理、磁盘文件准备 | GuestImageStore.prepare |
| dev.alr.avf | AVF 诊断、VM 生命周期和控制台字节流 | AvfBackend |
| dev.alr.terminal | 终端仿真、键盘/IME、滚屏和 Compose 嵌入 | TerminalController / ConsoleTerminal |
| dev.alr.graphics.protocol | RFB 握手、帧解码、输入和尺寸协议，不依赖 Android | RfbClient / FrameSink |
| dev.alr.graphics | 图形显示、触摸/键盘/IME 与连接生命周期 | GraphicsController / LinuxApplicationDisplay |
| dev.alr.app | Miuix 界面、装配、前台服务与用户操作 | AlrApplication / RuntimeService |

所有功能包都在同一个 `app` Gradle 项目内。`dev.alr.integration` 下按剪贴板、目录共享、采集和通知分包。界面通过公开接口调用各项功能，系统反射集中在 `dev.alr.avf`。

## 参考与证据

主要参考 [Podroid](https://github.com/ExTV/Podroid) 的 AVF 后端和 [DroidNative](https://github.com/DroidNative/DroidNativeApp) 的窗口交互，并参考 [Linuxhub](https://github.com/xishanp/Linuxhub) 的初始化、桌面会话、GPU 探测和宿主集成。固定提交见 upstreams.lock.json。终端包引入 Podroid 所维护的 Termux 终端库，来源、改动与许可证见 app/src/main/assets/licenses/termux/ORIGIN.md。

镜像从固定上游地址下载并校验，不包含在 APK 中；下载来源和摘要见 images/debian-arm64.manifest.json。镜像、磁盘与缓存都在应用私有目录，卸载应用会删除它们。

[开发规则](AGENTS.md) · [Runtime API](docs/runtime-api.md) · [首次使用与终端验收](docs/terminal-validation.md) · [P0 清单](docs/p0-checklist.md) · [架构](docs/architecture.md)


