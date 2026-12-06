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

固定尺寸 Wayland 浮层的透明填充修复随后应用 [asl-fixed-shm-content.patch](patches/native/asl-fixed-shm-content.patch)。仅识别独立会话中固定尺寸 ARGB SHM 缓冲左上角的等比例内容。按窗口声明的会话像素尺寸呈现，空间不足时等比缩小。裁剪纹理与输入命中使用同一显示矩形，客户端事件仍按其声明的 Wayland 坐标交付。小米平板隔离包通过微信原应用入口验证，700×950 缓冲内约 280×380 的内容恢复到正常尺寸并居中，右侧、下方点击均未改变卡片，点击齿轮能打开设置。验证未扫码。

在透明浮层补丁之后应用 [ASL Surface 尺寸交接补丁](patches/native/asl-finish-surface-resize.patch)。小米平板从自由窗口恢复全屏时，SurfaceView 已裁剪为 3408×2190，BLAST 仍锁存 2350×1614 并沿两轴拉伸。旧版约 2.04 秒后随下一次点击重建。修复让合成器在输出尺寸改变后主动完成交接，等待期间固定窗口沿用上一次的场景尺寸。隔离包同路径在 88 ms 内绘制正确尺寸，无需点击。全屏和自由窗口尺寸稳定时，设置返回的 SurfaceFlinger 图层快照未发现裁剪或缩放变化。

在 Surface 尺寸交接补丁之后应用 [固定尺寸 SHM 与 xdg_popup 交接补丁](patches/native/asl-fixed-shm-popup-stability.patch)。小米平板微信网络代理设置的关闭提示创建 xdg_popup 时，原规则撤销了父窗口裁剪，绘制仍是 700×950，纹理采样却从 280×380 变成 700×950，导致内容缩到 40%。标准 xdg_popup 使用父窗口声明的坐标，独立显示，不再改变父窗口的纹理裁剪与点击映射。普通 subsurface 仍参与裁剪资格判断。

正式包回归通过复用真实鼠标移动和点击路径，固定全屏、自由窗口各做 5 次设置返回，每轮在返回前悬停触发关闭提示。修复前的全屏录制在 1704×1136 采样分辨率下出现 138×188 与 348×474 两种卡片尺寸。修复后固定全屏 27 个采样帧均为 348×474，自由窗口 25 个采样帧均为 186×252。提示的锚点位置仍需单独核对。

在固定尺寸 SHM 与 xdg_popup 交接补丁之后应用 [xdg_popup 锚点修复](patches/native/asl-xdg-popup-anchor-recovery.patch)。微信关闭提示的客户端锚点为 (173, -123)，全屏和自由窗口中都完全在 700×950 父窗口外。旧版把提示放在父窗口顶边。修复使用实际父窗口场景原点计算约束，仅对固定尺寸裁切窗口的越界点锚，在指针仍位于父窗口内时，用指针的父窗口局部位置恢复。有效锚点仍以客户端请求为准。

随后应用 [xdg_popup SHM DPI 补丁](patches/native/asl-xdg-popup-shm-dpi.patch)。关闭提示的缓冲为 90×58，实际内容仅覆盖左上 36×23。仅当 ARGB 弹出层的透明填充比例与已确认裁切的父窗口一致时，按弹出层原有声明尺寸呈现有效内容，保留逻辑锚点以及点击坐标。完整绘制的普通弹出层不触发此规则。

正式 APK 小米平板回归：全屏和自由窗口的微信关闭提示均出现在关闭按钮旁，提示内容按其声明尺寸显示，父卡片没有缩放。WPS 新建下拉菜单与 Mousepad 文件菜单分别在触发控件下原位打开，布局可读。未扫码。

随后应用 [主窗口会话 DPI 裁切补丁](patches/native/asl-output-shm-session-dpi.patch)。小米平板登录后的聊天会话中，两张 3408×2190 SHM 缓冲的非透明范围均为左上 1363×876，符合该会话的 240 DPI。ASL 将同一个会话 DPI 传给合成器和 Linux 会话。合成器仅在无显式 viewport 的独立主窗口缓冲与输出同尺寸，并且左上内容边界与会话 DPI 相符时扩展通用裁切复用；由该主窗派生且同比例填充的弹出层复用同一规则。已构建并装机，覆盖安装后微信回到登录窗口，登录后的聊天页仍待验收。

登录后补测发现，用 Android 当前输出尺寸限制上述规则会漏掉切换模式期间仍在使用的缓冲。实测恢复全屏后，Android 输出已是 3408×2190，客户端两张 SHM 缓冲仍是 3408×2123，左上有效区域 1363×849，继续符合 240 DPI。修订版对独立 SHM 窗口使用缓冲自身尺寸计算会话 DPI 比例，保留等比例、左上边界和显式 viewport 检查，不再依赖输出尺寸恰好相同。

Qt 缩放对照：ASL 的原生 Wayland 输出仍通告 wl_output.scale=1，正式会话同时向 Qt 进程导出 QT_FONT_DPI=240。微信登录窗口隔离测试中，QT_FONT_DPI=96、QT_SCALE_FACTOR=2.5 时仍提交 700×950 SHM，非透明内容仍为 280×380，wl_surface.set_buffer_scale 为 1；同一入口改为 96 DPI 和 1 倍后，缓冲与非透明内容均为 280×380。系统 Qt 6 Audacious 原生 Wayland 在 240 DPI 和显式 2.5 倍两个对照中均基本画满 3409×2191 缓冲。WeChatAppEx 继承 QT_FONT_DPI=240，但内嵌网页的缩放因果尚未验收。当前透明裁切属于兼容措施，不能替代 Wayland 输出、逻辑窗口、缓冲和输入坐标的统一缩放协议。

Wayland 协议版隔离验证使用 [asl-wayland-protocol-dpi.patch](patches/native/asl-wayland-protocol-dpi.patch)。补丁以当前合成器为基线，替换依靠 SHM 透明边界的 DPI 修正，使用整数 wl_output 缩放以及 wp_fractional_scale_v1、wp_viewporter 和 wl_surface.buffer_scale，将 XDG 逻辑尺寸和 Android 物理缓冲、弹层坐标及输入统一。隔离包同时取消全局 Qt 字号 DPI 和 GTK 额外字号倍率，X11 仍沿用 RandR/Xft DPI。协议参考 wayland-protocols staging/fractional-scale/fractional-scale-v1.xml。

小米平板上的 Audacious 无画面协议探针验收：2.5 倍时，全尺寸输出配置为 1363×876 并提交 3408×2190，模拟小窗配置为 940×646 并提交 2350×1615，物理位置 (1000, 300) 转为逻辑位置 (400, 120) 并接收到鼠标按下与抬起。仅整数缩放时客户端读到 wl_output.scale=3，逻辑尺寸 1136×730，提交 3408×2190 且 buffer_scale=3。隔离 APK 已构建，实际 Android 呈现、菜单锚点、微信聊天和 WeChatAppEx 尚待真机验证。

隔离版会话配套使用 [Wayland 缩放运行时补丁](runtime/asl-wayland-protocol-dpi-runtime.patch)，以替换全局 Qt DPI 并让 GTK3 主题模块只在 X11 使用 Xft DPI。首次真机发现 GTK 主题模块将 240 DPI 再叠到 Wayland 的整数缩放上。修复后，默认 GTK3 Audacious 与 Qt Wayland Audacious 的全屏、小窗字号和文件菜单均通过目视和点击验收，两种窗口模式都验证了点击打开文件会弹出选择器。微信登录页使用整数缩放后，两张 840×1140 SHM 缓冲均完整绘制，未使用透明边界补偿。已装隔离包，聊天页和 WeChatAppEx 待登录后测。

隔离包补充 [Wayland 窗口交接等比呈现补丁](patches/native/asl-wayland-resize-aspect.patch)。真机复现微信从全屏切自由窗口时，MIUI 先报告 1050×1726，随后报告 3408×2123；微信旧缓冲仍为 1260×1725。旧实现将其非等比拉伸，新版在比例不一致时采用与输入共用的等比呈现。微信主窗与内嵌页在稳定的小窗输出 2350×1614 下分别提交 2349×1614、2350×1615，内嵌网页的右上角菜单及字体尺寸子菜单能跟随锚点，网页关闭后回到聊天主窗。然而一次全屏转自由窗口仍保留了竖向缓冲，手动调整边界后只更新到 1260×1224；当前处理避免形变，仍需查客户端未采用横向 configure 的原因。微信的网页和设置已被识别为独立 xdg_toplevel，但一条 Linux 会话只有一个 Android Surface，原生合成器仍把这些顶层绘制在该 Surface。多顶层到独立 Android 任务的映射尚未实现，菜单和 transient 应继续随父窗。

随后测试 [稳定逻辑输出 configure 补丁](patches/native/asl-wayland-stable-configure.patch)。登录态真机抓包确认，切自由窗口时临时报告 1050×1875、1050×1726，对应 configure 350×625、350×575，客户端依次确认并提交 1260×1875、1260×1725。最终 3408×2123 对应 configure 1136×708，客户端也发出 ack，但紧接着提交了旧缓冲 ID 22。补丁将 Android 物理 Surface 和向客户端发布的 Wayland 逻辑尺寸分开，方向反转的中间尺寸持续不足 650 ms 时不发布。已编译装机，微信过渡暂待重新登录验收。

同一小米平板已登录微信真机复测：全屏转自由窗口仍短暂收到 Android 1050×1726，隔离版只向客户端发布最终 3408×2123。协议追踪中未出现竖向 350×575 configure，最终 configure 1136×708，客户端以相同几何 ack 17，attach 并 commit 缓冲 ID 24（3408×2124）。已保留当前登录态，期间未改系统权限。尺寸交接仍需验证更慢的系统动画与真实竖屏旋转；650 ms 防抖到期会如实发布持续存在的新方向。

独立顶层映射核对：旧 ALR 在 LinuxWindows.kt 用窗口 ID 维护 Activity，并区分 popup、parentId 和普通顶层。当前 ASL 在 X11WindowActivity 启动时按应用会话绑定一个 Surface，Wayland 合成器把每个根顶层依次绘到该输出。后续实现应以会话与顶层 ID 绑定宿主，保持每宿主的几何、输入和释放独立，同时重用共享合成器里的缓冲与子树；菜单和有父级的对话框从属父窗口。现有隔离包尚未加入独立顶层输出。

## Wayland 顶层的 Android 任务

在已经包含标准 Wayland DPI、等比缩放和稳定 configure 的原生基线上，依次应用 `asl-wayland-toplevel-identity.patch`、`asl-wayland-independent-output.patch`、`asl-wayland-host-routing.patch`、`asl-wayland-host-jni.patch`、`asl-wayland-host-fixes.patch`、`asl-wayland-host-title.patch` 和 `asl-wayland-host-cleanup.patch`，再构建 ARM64 合成器。Android 宿主按会话和顶层 ID 创建任务，同一 Wayland 会话内的弹出菜单及带父窗口的对话框继续归属其父窗口。任务标题取顶层标题，图标取启动应用的图标。

2026-12-06 小米平板隔离包验证，GTK 第二个顶层创建独立 Android 任务，日志确认使用该任务的 SurfaceControl 输出。任务标题与 GTK 标题相同，点击关闭后客户端只销毁第二个顶层，Android 回到第一个顶层。微信内嵌网页、实际应用图标、自由窗口缩放及从属浮层仍需实测。
