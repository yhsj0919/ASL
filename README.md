# ASL · Linux 子系统

ASL 在 Android 上运行 Ubuntu ARM64，并把 Linux 应用显示为独立的 Android 窗口。运行时基于 DroidDeck 的原生 Linux 用户空间方案。Android 界面使用 Jetpack Compose 和 Miuix。

## 开始使用

- 当前构建面向 ARM64 设备，最低支持 Android 15（API 35）。主要真机验证在小米平板上完成。
- 首次打开时，ASL 会下载并校验 Ubuntu 镜像、安装基础组件，然后检查 Ubuntu 的命令执行和文件读写。初始化包内锁定 Ubuntu 镜像版本和 SHA-256，下载走 ASL 发布页。当前镜像为 DroidDeck-Components 的 Ubuntu ARM64 rc7 原件。[ASL 镜像下载](https://github.com/yhsj0919/ASL-Runtime/releases/tag/ubuntu-r1-rc7)
- 初始化后可从「终端」进入 Ubuntu，从「应用」启动 Linux 软件、添加桌面快捷方式或选择本地 `.deb` 安装。离线安装能否完成取决于本机是否具备软件包所需的依赖。

## 窗口、图形与设备互通

- 图形应用可通过原生 Wayland 或 Xwayland 显示。独立窗口、窗口缩放、键鼠和触控、中文输入法、深浅色都有对应的适配。菜单和从属对话框的定位依赖客户端提供的窗口类型、父窗口和锚点。
- 「设置 → 图形渲染」提供自动、Manet、Venus、实验性的 MaliBridge 和软件渲染。可按应用覆盖为软件渲染，修改后重开应用生效。视频硬解由独立的兼容模式控制，实际使用情况取决于设备、驱动、码流与应用。
- 「设置」提供共享存储、默认应用、剪贴板、通知、音频、摄像头、传感器和 USB 相关入口。设备互通按功能授权，具体支持范围和真机结果见[迁移与验收记录](docs/alr-migration.md)。
- 在「设置 → 开发调试」开启「Android 宿主开发调试」后，新开 Ubuntu 终端运行 `asl-devices` 可查看宿主和外设清单。通过 ADB 部署 APK 还需要 Android 系统的无线调试与配对授权。宿主枚举已验收，配对与部署仍待联调。[Android ADB 指南](https://developer.android.com/tools/adb)

## 播放性能实测

以下是 **2026-12-05** 在小米平板（面板 3408×2272）使用当时的 APK 和原版应用进行的短测。各组播放同一段 1080p60 H.264，启用视频兼容模式。帧率取自播放端，mpv 使用媒体时钟与掉帧估算。CPU 为「应用 / ASL 图形与 Venus 宿主」，100% 代表一个逻辑核，统计范围见原始记录。

| 应用 | Manet | MaliBridge | Venus |
| --- | --- | --- | --- |
| VLC | 59.9 fps · 22% / 53% · 硬解 | 60.0 fps · 20% / 42% · 硬解 | 58.1 fps · 21% / 64% · 硬解 |
| mpv | 59.1 fps · 34% / 42% · 硬解 | 60.0 fps · 28% / 36% · 硬解 | 47.8 fps · 32% / 75% · 硬解 |
| Chrome | 60.0 fps · 31% / 42% · 硬解 | 60.0 fps · 32% / 42% · 硬解 | 60.0 fps · 37% / 51% · 硬解 |
| Firefox | 59.4 fps · 48% / 41% · 硬解 | 59.2 fps · 59% / 22% · 软解 | 59.3 fps · 70% / 55% · 硬解 |

[完整性能矩阵与图形验证](docs/graphics-validation.md#1080p60-基础播放性能矩阵2026-12-05)包含掉帧、采样时长和解码路线。Linux QQ 在 Venus/X11 下的首页黑块仍待定位，可在按应用渲染设置里临时切换软件渲染。

## 构建与文档

在项目根目录执行：

```powershell
.\gradlew.bat :app:assembleDebug
```

调试 APK 输出到 `app/build/outputs/apk/debug/`。

- [依赖版本、上游链接与补丁顺序](docs/dependencies-and-patches.md)
- [Xwayland 独立构建与预编译构件](dependencies/xwayland/README.md)
- [运行时组件与许可证记录](dependencies/runtime/README.md)
- [开发规则](AGENTS.md)

## 参考与鸣谢

感谢这些项目的维护者、贡献者，以及参与真机反馈和回归验证的用户。

- Linux 运行时、Wayland 合成器和部分宿主桥接沿用 DroidDeck 的实现，Ubuntu ARM64 镜像沿用 DroidDeck-Components 的发行构件并保留原始校验值。[DroidDeck](https://github.com/Droid-Deck/DroidDeck) · [DroidDeck-Components](https://github.com/Droid-Deck/DroidDeck-Components) · [Ubuntu](https://ubuntu.com/)
- 图形链路使用 Xwayland、Mesa 和 virglrenderer。Manet 提供 Mali Vulkan 驱动路径，MaliBridge 提供独立的实验性桥接后端。[X.Org](https://www.x.org/) · [Mesa](https://mesa3d.org/) · [virglrenderer](https://gitlab.freedesktop.org/virgl/virglrenderer) · [Manet](https://github.com/DsoTsin/mesa-manet) · [MaliBridge](https://github.com/ASEbrahim/MaliBridge)
- 内置终端复用 Termux 的终端组件，Android 界面使用 Compose 和 Miuix。初始化和设置的组织参考了 Linuxhub 和旧版 ALR。[Termux](https://github.com/termux/termux-app) · [Jetpack Compose](https://developer.android.com/compose) · [Miuix](https://github.com/compose-miuix-ui/miuix) · [Linuxhub](https://github.com/xishanp/Linuxhub) · [ALR 迁移记录](docs/alr-migration.md)
- 音视频和设备互通使用 FFmpeg、libva、PulseAudio、PipeWire 等项目提供的接口和组件。[FFmpeg](https://ffmpeg.org/) · [libva](https://github.com/intel/libva) · [PulseAudio](https://www.freedesktop.org/wiki/Software/PulseAudio/) · [PipeWire](https://pipewire.org/)

具体版本、源码出处和许可证记录见[基础依赖说明](dependencies/README.md)及[依赖版本与补丁清单](docs/dependencies-and-patches.md)。
