# 基础依赖与参考补丁

[依赖版本与补丁清单](../docs/dependencies-and-patches.md)记录 APK 固定构件、上游链接、补丁顺序和升级核对方法。

- xwayland 包含本地 24.1.10 源码、已验证补丁、独立构建脚本和随 APK 分发的 ARM64 预编译包。
- patches/native 与 patches/legacy-avf 保留原工程 tools 下的补丁路径，作为迁移资料保存。只有明确接入组件构建的补丁才会生效。
- docs/reference/native 与 docs/reference/legacy-avf 保存两套原工程的文档、可用的许可证和规则快照。新工程规则以 AGENTS.md 为准。

## 独立窗口菜单与对话框

patches/native/asl-xdg-popup.patch 从 ASL-Native 的 pp/src/main/cpp 应用，参考本机基线 c6169cba808d82f4d247b00bf01827506c1db54d。应用补丁后编译 ARM64 的 droiddeckwayland CMake 目标，把构件放入 pp/src/main/jniLibs/arm64-v8a 再打包。

菜单通过 xdg_popup 的父 surface、定位参数和绘制层级合成，点击坐标换算到菜单自身。带 xdg_toplevel 父窗口的对话框由客户端确定尺寸，并相对父窗口居中。Xwayland 纯 X11 客户端的窗口归属仍需由 Xwayland 侧传递。

2026-12-01 小米平板实测，Firefox 主菜单原位弹出并能进入设置，Mousepad 文件和帮助菜单原位弹出，关于对话框以独立大小居中。另存为选择器仍接近铺满，尚需处理。

2026-12-01 复测，过大的瞬态对话框由合成器向客户端请求缩到父窗口可用尺寸内，客户端重新布局后居中。小米平板上的 Mousepad「另存为」保留可见的编辑器背景和完整的取消、保存按钮。测试取消，未保存文件。

浮层视觉效果由 patches/native/asl-floating-effects.patch 提供，接在 asl-xdg-popup.patch 之后，重新编译同一个 ARM64 droiddeckwayland 目标。补丁同时包含 GLSL 和生成的 SPIR-V 头文件。共用 Vulkan 合成器在菜单和瞬态对话框下绘制柔化阴影，并用同一几何计算抗锯齿圆角。纯 X11 Mousepad 在小米平板验证了文件菜单、最近文档子菜单和居中的另存为。测试取消，未保存文件。

纯 X11 无父启动对话框使用 asl-x11-startup-dialog.patch，接在 asl-floating-effects.patch 之后，与 Xwayland 0007 配套。此类对话框按自身尺寸居中，保留独立的绘制和命中区域。

默认 Wayland 入口的启动对话框使用 patches/native/asl-wayland-startup-dialog.patch，接在 asl-x11-startup-dialog.patch 之后。合成器保留固定大小窗口的配置，并以 Android 内容区为最小场景尺寸，避免只有小窗口时把缓冲拉伸到全屏。Ubuntu 简体中文语言包的翻译目录补到标准 gettext 查找路径，保留应用已有的翻译。真机从正式应用网格打开 Mousepad，恢复提示居中，按钮为「否」「是」，点击「是」在同一窗口进入编辑器并恢复内容。

## 独立窗口关闭

asl-close-visible-toplevel.patch 接在 asl-wayland-startup-dialog.patch 后编译进 ARM64 droiddeckwayland。Android 外壳的关闭请求按会话内的可见顶层窗口选择目标，通过 xdg_toplevel.close 交给客户端处理，保留客户端的保存确认。

## Linux 音频输出

复用本地 DroidDeck 基线 c6169cba808d82f4d247b00bf01827506c1db54d 的 pulseaudio.tzst、ARM64 PulseAudio 13.0 及其依赖。运行时只解包 UNIX 原生协议和 classic AAudio 输出所需模块，Android 通过 linker64 启动 PulseAudio，Ubuntu 使用 PULSE_SERVER 指向应用私有目录下的 UNIX socket。AAudio 模块源码参考上游 tools/aaudio-sink，DroidDeck 原许可证保存在 docs/reference/native/LICENSE。复用构件在本次平板测试中引出了 16 KB ELF 对齐提示，原生 16 KB 设备上的兼容性尚未验证。

当前正式合成器从带窗口关闭修复和停止支持的基线构建。在该基线依次恢复 asl-xdg-popup.patch、asl-floating-effects.patch、asl-x11-startup-dialog.patch 和 asl-wayland-startup-dialog.patch，然后应用 [窗口尺寸与浮层样式补丁](patches/native/asl-window-bounds-and-popup-constraints.patch)。合成器以外的停止资源清理改动也一并保留。

窗口尺寸与浮层样式补丁之后应用 [菜单阴影与等比呈现](patches/native/asl-menu-shadow-and-aspect-fit.patch)，包含 GLSL 和对应的 SPIR-V 头文件。

应用 [Wayland 独立窗口最小化](patches/native/asl-wayland-window-minimize.patch) 让 GTK 等客户端的顶层最小化请求经 JNI 交给同一 ASL 窗口任务。

[独立窗口装饰协商](patches/native/asl-xdg-window-decoration.patch) 接在最小化补丁之后。配套的 Xwayland 0011 从 X11 标准窗口提示读取系统装饰需求。
