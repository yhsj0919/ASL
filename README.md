# ASL

安卓子系统 for Linux。基于 DroidDeck 的原生 Linux 用户空间路线重写。验证项目 E:/ASL-Native 的本地基线为 c6169cba808d82f4d247b00bf01827506c1db54d，包含随后记录在工作区的图形、输入和会话验证变更。新 Android 应用只包含一个 app Gradle 项目，按功能分包，界面使用 Compose 和 Miuix。

## 迁移顺序

1. 沿用参考实现的 Ubuntu 运行时、安装校验与会话生命周期，先跑通首次安装、默认用户和内置终端，真机验证命令、文件读写、退出与重启。
2. 迁移 Linux 应用目录、启动与独立窗口。复用 Android 合成器和输入桥的已验证路径。覆盖真实尺寸与 DPI、深色、键鼠与触控、IME、单窗口关闭、桌面快捷方式和后台恢复。
3. 接入独立 dependencies/xwayland 项目的产物。保留 Manet、Venus 和应用原生软件路径。复用线性 DMA-BUF 协商及导入、xdg configure 尺寸下发、Alt+F4 和 ICCCM WM_DELETE_WINDOW。需要进入应用正式入口才算迁移完成。
4. 按功能迁移目录共享、默认应用、剪贴板、通知与媒体控制、麦克风和摄像头。复用可验证的实现和权限生命周期，逐项按 Android 与 Linux 双向行为验收。离线安装、USB、蓝牙与 Wi-Fi 按各自验证状态排期。

## 基础迁移后处理

- 标准 X11 菜单归属和原位定位，Chrome 与 Firefox 的动态缩放、Firefox 多窗口独立关闭。
- 120 Hz 面板下 Choreographer 仅回调 60 次/秒。持续动画已证明 ASL 队列没有丢失或合并这一半节拍。保留诊断计数。
- 浏览器解码和合成 CPU 尚无可信分项，Firefox 视频与 Chrome DRI3 路径保留原有真机基线。
- 图形结果、配置和限制见 docs/graphics-validation.md。原型里实现过的功能先按原验证范围迁移，逐项核对，避免将原型结果当作重写版验收。

## 当前状态

新应用 dev.asl 已编译并装到小米平板，首次启动显示六步 Ubuntu 初始化。Ubuntu ARM64 镜像来自 DroidDeck 发布目录，下载完成后核对 SHA-256。Xwayland 安装在 Ubuntu 的 /opt/asl-x11。运行时自检要在 Ubuntu 里创建并读回文件，检查通过才进入 Termux PTY 终端。已验证 APK 启动与安装页可见，完整下载和终端操作由用户验收。

构建命令为 gradlew.bat :app:assembleDebug。其他补丁和参考文档见 dependencies/README.md。

## 基础播放性能

小米平板 3408×2272 屏幕，正式 APK，原版应用播放同一段 1080p60
H.264，开启视频兼容模式。表格为稳态短测的平均播放帧率、CPU
（应用 / ASL 图形及 Venus 宿主）和实际解码路径。CPU 的 100%
表示一个逻辑核，统计不含独立 Codec2 服务、Xwayland 和 Android 系统合成。
帧率按播放端统计，mpv 使用媒体时钟与掉帧估算。

| 应用 | Manet | MaliBridge | Venus |
| --- | --- | --- | --- |
| VLC | 59.9 fps · 22% / 53% · 硬解 | 60.0 fps · 20% / 42% · 硬解 | 58.1 fps · 21% / 64% · 硬解 |
| mpv | 59.1 fps · 34% / 42% · 硬解 | 60.0 fps · 28% / 36% · 硬解 | 47.8 fps · 32% / 75% · 硬解 |
| Chrome | 60.0 fps · 31% / 42% · 硬解 | 60.0 fps · 32% / 42% · 硬解 | 60.0 fps · 37% / 51% · 硬解 |
| Firefox | 59.4 fps · 48% / 41% · 硬解 | 59.2 fps · 59% / 22% · 软解 | 59.3 fps · 70% / 55% · 硬解 |

Venus 的 mpv 同条件复测仍约 48 fps。MaliBridge 的 Firefox 软解
回退以及硬解配置、统计细节见 [真机验收记录](docs/graphics-validation.md)。


## Android 宿主开发目标

在「设置 → 开发调试」开启「Android 宿主开发调试」后，新开 Ubuntu
终端运行 `asl-devices` 可查看当前 Android 宿主和外设清单。
要让开发工具发现宿主并部署 APK，需要 Ubuntu 内支持无线配对的
ADB 和 Android 系统无线调试授权。配对端口与连接端口分别使用设置页
显示的值。启用或撤销系统调试均从 Android 设置操作。

授权流程可参考 [Android ADB 指南](https://developer.android.com/tools/adb)。
当前仅验收宿主清单和开关，ADB 配对与部署仍待真机联调。
