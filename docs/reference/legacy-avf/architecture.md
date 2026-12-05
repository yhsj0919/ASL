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

### gfxstream 实验启动与真机结果

#### 绕过 Xtigervnc 的独立窗口呈现

独立 Vulkan staging 真机诊断：临时 ICD 代理为 vkcube 交换链加上 `TRANSFER_SRC`，在 3408×2010 呈现前从指定索引执行 `vkCmdCopyImageToBuffer`，等待提交栅栏并使映射缓存失效。整帧 staging（27,400,320 字节，内存类型 12，flags=0xb）分配后 `vkMapMemory` 返回 `VK_ERROR_OUT_OF_DEVICE_MEMORY`。改用类型 6（flags=0x7）的 40 字节采样缓冲后调用成功，但三个索引都只得到背景，而同一运行中 X11 提交还包含可见画面。X11 回调可延迟，探针当前的索引标签不可逐帧对应。小缓冲尚未通过有效图像正对照，无法据此判定故障发生于渲染还是读回。未切换 ASL 窗口传输，未做绕过 X11 后的性能验收。

GPU 主线继续保留 AVF，Lavapipe 作为 CPU 兜底和对照。3408×2010 下，Lavapipe 1,800 帧耗时 86.294 秒，Guest 约 20.9 帧/秒，ASL 窗口后段约 6.4–7.1 次像素更新/秒，四张有效截图未见灰屏或裁切。它与 Mali 都受现有窗口传输限制。

DroidDeck 固定提交的实际路径是 Guest Mesa Venus 经 Unix vtest 把 Vulkan 命令交给 Android 侧 virgl render server，由 Mali 绘制。历史 Mali 测试中的游戏帧经 Vulkan 复制到 CPU 可读中转缓冲，再进 Wayland SHM、gamescope 和 Android 合成器。DroidDeck 的补丁让 WSI 选择带缓存的读回内存，等待 fence 后做缓存失效，并修复 gamescope 对复用 SHM 缓冲只上传一次的问题。其 Pixel 9 Pro 原型资料中的 Silksong 是约 45–52 FPS，60 Hz 指合成器节奏。必须分别测游戏产帧、像素更新、最终呈现。 [DroidDeck Mali 测量](https://github.com/Droid-Deck/DroidDeck/blob/d788afc12633c14c0e133614ee9132a443fc2bb5/docs/development/mali-venus.md) · [Venus 实现](https://github.com/Droid-Deck/DroidDeck/blob/d788afc12633c14c0e133614ee9132a443fc2bb5/tools/venus/mesa-venus-vtest.patch) · [gamescope 更新补丁](https://github.com/Droid-Deck/DroidDeck/blob/d788afc12633c14c0e133614ee9132a443fc2bb5/tools/gamescope/patches/0927-shm-buffers-upload-every-commit.patch)

下一轮 GPU 验证从现有 AVF gfxstream 出发：先在同一交换链按图像索引对照 GPU 复制到独立 staging buffer 的像素和 Mesa 的 WSI 映射像素，测试提交完成后的缓存失效。若独立 staging 的三个索引都正确，试验绕过 X11 整帧 PutImage/GetImage 往返，将同一次读回接到现有按窗口传输，再用 3408×2010 做真机对照。若 staging 也缺图，则先定位绑图或渲染层，评估上游 AHB 延迟绑定修复。DroidDeck vtest 与 TAWC Kumquat 的宿主 Unix FD 传递依赖同一内核，移植整条后端需要另解决跨 VM 资源与栅栏交接。参考仓库代码引入时应按固定提交记录来源与许可证。本次只对照实现。 [gfxstream 延迟绑定讨论](https://github.com/google/gfxstream/pull/205)

灰帧缓冲归属对照（3408×2010）：将 Mesa 软件 WSI 从直接映射线性图像改为 `sw,buffer` 的 Vulkan 中转缓冲，灰屏仍在。按完整 `xcb_put_image` 源地址计数，在 2,880 次原生尺寸提交中，三个地址分别提交 960 次，中心采样为灰底的次数依次是 0、960、0。这段固定归属在 X11 请求发出前就可观察，排除了三块缓冲之间随机出现灰帧的解释。独立窗口中后段约 9.4–10.7 次呈现/秒，采样仍有灰屏。 [Mesa 25.0.7 软件 WSI 源码](https://archive.mesa3d.org/mesa-25.0.7.tar.xz)

重新验证 `sw,linear`，3,120 次原生尺寸完整 `PutImage` 在三个地址各 1,040 次，仍全部灰帧集中于其中一个地址。首次尝试通过应用符号插入 `vkQueueWaitIdle` 时，Vulkan 的动态分发没有进入该探针，这段数据仅作为不加等待的对照。

隔离 ICD 代理在同一个原生分辨率交换链中成功拦截 Vulkan 设备分发。前 360 次提交未额外等待，灰底地址对应 Vulkan 图像索引 0，120 次提交都呈灰，另两个地址均为 0 次。从第 361 次起每次 present 前调用 `vkQueueWaitIdle`，到第 720 次时，灰底地址在新增的 120 次中仍全部呈灰，另外两个地址仍无灰底样本。随后同一地址在累计 2,640 次完整提交中仍保持 880/880 次灰底。额外等待无法修复，尚未确定发生在图像渲染、绑定或读回的哪一步。长测中段和后段独立窗口约 9.8–12 次呈现/秒，每 5 秒约 22–33 次像素更新。三张截屏中两张灰底、一张立方体完整。未应用图形配置改动。

原生分辨率增量传输复测（3408×2010，Mali，`sw,linear`）：沿用 Podroid 只传更新矩形的思路。Guest 将最近两次 X11 取像按 64 像素块比较，裁出一个包含变化的矩形，再压缩发送。首帧、尺寸变化和强制刷新仍发整帧。Android 保留双位图，局部更新只补齐备用位图缺失的上次变化区域，收到完整更新后提交。随机像素重建验证覆盖小于块尺寸、边缘不对齐和原生分辨率。

接近一分钟的真机采样里，SurfaceFlinger 独立窗口约 10.7–11.7 次呈现/秒，上一轮整帧约 7 次/秒。每帧待压缩数据从约 27.4 MB 降到约 18–21 MB；Android 每 5 秒解码 26–35 次像素更新，实际像素更新约 5–7 次/秒。SurfaceFlinger 会计入光标等窗口更新，两者不可等同。

灰屏定位：在 vkcube 进程内临时探测 Mesa 调用 `xcb_put_image` 的源像素。稳定到 3408×2010、完整请求从 `(0, 0)` 写入后，日志每增加 120 次请求，就有约 40 次的中心网格采样与角落背景一致，分块请求累计数保持不变。灰底在送入 X11 前已经出现，仍待区分 vkcube 渲染、软件交换链同步与映射。可见立方体的采样截图没有水平裁切，后段仍复现灰屏。此结果不支持稳定 60 FPS。

软件 WSI 分段实测（3408×2010，Mali，`sw,linear`）：Guest 每 5 秒统计 X11 捕获、压缩及发送，Android 统计像素负载接收、解码和位图上传，实际窗口呈现单独采集 SurfaceFlinger。启动短样本约 30 次呈现/秒，基线在原生窗口尺寸下约 3.3–3.5 次/秒。Guest 捕获每帧约 170–250 ms，压缩约 54–62 ms，发送约 1 ms，Android 解码与上传约 34–43 ms。Python Xlib 对大回复反复拼接接收字节，改用 libxcb 读取同一 pixmap 后，捕获降至约 26–34 ms，窗口中后段约 7.0–7.2 次呈现/秒。 [Python Xlib 接收实现](https://github.com/python-xlib/python-xlib/blob/master/Xlib/protocol/display.py#L547)

压缩对照尝试 libdeflate，包更小，Guest 压缩每帧仍约 59–67 ms，Android 解码在该轮升至约 67–76 ms，窗口中后段约 5.4–6 次/秒，因此保留 zlib。libxcb 和压缩对照中的可见立方体截屏未复现水平裁切，灰屏仍出现。压缩前抽样中每 5 秒有约 6–15 帧的中心网格采样与角落背景匹配，说明部分灰底在 Guest 捕获侧已出现。该抽样不能区分 Mesa 的软件呈现与 X11 捕获时序，也不能证明每一帧均完整。

参考实现对照：Podroid 的 AVF 图形路径最接近 ASL。它的 RFB 客户端收集更新矩形，可选 ZRLE，并把接收、像素上传、呈现分开统计。Surface 渲染线程合并待显示更新，只重绘受损区域。ASL 目前压缩整帧，适合先借鉴分段计时，确认后段从约 34 次呈现/秒降到约 3 次/秒发生在 Guest 取像、压缩、传输、Android 上传还是 Surface 提交，再决定局部更新或替换显示层的收益。 [Podroid 呈现实现](https://github.com/ExTV/Podroid/blob/e3fc1befa3c135d28bf8d40e3c2264d93fea87ef/app/src/main/java/com/excp/podroid/x11/X11SurfaceRenderer.kt) · [Podroid RFB 实现](https://github.com/ExTV/Podroid/blob/e3fc1befa3c135d28bf8d40e3c2264d93fea87ef/app/src/main/java/com/excp/podroid/x11/VncClient.kt)

DroidNative 将 Android Surface 按 Wayland toplevel ID 绑定到合成器，独立处理 attach、resize、detach。Linuxhub 内置的 Termux:X11 通过宿主 Unix socket 在 X server 与 Android 渲染侧传递 AHB，在 GLES 导入为纹理。DroidDeck 的 Mali Venus 路径通过 Unix vtest 接入 Android render server，适合参考帧读回缓存和 Mali 兼容探测；历史帧率没有覆盖 ASL 的 AVF 路径。TAWC 可以参考 ColorBuffer 与 Wayland 窗口的关联。后三种缓冲交接都依赖宿主进程或同内核 socket，没有提供原厂 AVF 的跨 VM 缓冲出口。此次只分析源码，未引入上游代码。 [DroidNative 窗口绑定](https://github.com/DroidNative/DroidNativeApp/blob/fa591010d6e33adbf5a79178b874fd4abdc58931/app/src/main/kotlin/app/droidnative/display/WindowActivity.kt#L164) · [Linuxhub 缓冲传输](https://github.com/xishanp/Linuxhub/blob/f25d631b02a2cfe4286db472daacd5ed5eff68be/termux_ubuntu_rebuild/termux_x11_source/lorie/src/main/cpp/lorie/buffer.c#L356) · [DroidDeck Mali 实现](https://github.com/Droid-Deck/DroidDeck/blob/main/docs/development/mali-venus.md) · [TAWC gfxstream 桥接](https://github.com/wmww/tawc/blob/main/notes/gfxstream-bridge.md)

不刷机、保留固件 AVF 的条件下，未找到将 ASL 自带 gfxstream 装为该 VM 的 GPU 后端的接口。上游 crosvm 支持独立的 vhost-user GPU 进程，但需要 VM 启动器建立到该后端的 socket；平板 AVF 的 GpuConfig 与 AOSP virtmgr 只接入内置 GPU 配置。不能通过选择 gfxstream 能力集让其连接应用里的 renderer。 [crosvm 独立 GPU 设备](https://chromium.googlesource.com/crosvm/crosvm/+/78c5df67a6ff5548157d8d12618162b91ae12d47) · [AOSP AVF 启动配置](https://android.googlesource.com/platform/packages/modules/Virtualization/+/HEAD/android/virtmgr/src/crosvm.rs)

软件 WSI 优化实测：活跃帧改按 60 Hz 截止时间调度，空闲窗口维持 40 ms 检查。私有 RFB 协商压缩帧，原始像素条带复用解码空间，Android 仅在整个更新接收后交换显示位图。实验 Xtigervnc 的 X11 大请求上限提高至 64 MiB，使 3408×2010 的 32 bpp 图像能在一个 Mesa PutImage 请求内更新。平板第一轮只改节流与整帧提交，SurfaceFlinger 约 4 次呈现/秒，三张截图包含灰底及水平断层。第二轮加上压缩与 X11 大请求，启动阶段的滚动采样约 34 次呈现/秒，随后约 3 次/秒，最长相邻呈现间隔约 1 秒。三个采样截屏均显示完整立方体。截图只能验证采样时刻的画面，且帧率结果未证明长时间性能改善。 [Mesa X11 software present](https://archive.mesa3d.org/mesa-25.0.7.tar.xz) · [X11 Big Requests](https://xorg.freedesktop.org/archive/X11R7.5/doc/Xext/bigreq.pdf)

宿主导出入口复核（HyperOS `OS4.0.21.0.XBMCNXM`）：crosvm 的内部 ResourceBridge 已实现按资源 ID 导出缓冲描述符、按序号导出栅栏描述符。缓冲回复携带描述符、平面布局和 modifier，并没有 Android `HardwareBuffer` 对象。当前平板的 AVF framework、Terminal 显示 Binder 和已注册服务中未发现应用可连接的 ResourceBridge 或按窗口订阅帧的入口。ASL 已持有 `MANAGE_VIRTUAL_MACHINE` 和 `USE_CUSTOM_VIRTUAL_MACHINE`，现有权限已足够启动 VM，但不提供这个接口。AOSP virtmgr 的 GPU 配置生成了 `--gpu` 和虚拟显示服务参数，未向应用接出资源桥 socket。 [crosvm ResourceBridge 分发](https://android.googlesource.com/platform/external/crosvm/+/359e7de9a19bf82ffd54cc383c47ad5ef5e936f1/devices/src/virtio/gpu/mod.rs) · [AVF virtmgr](https://android.googlesource.com/platform/packages/modules/Virtualization/+/HEAD/android/virtmgr/src/crosvm.rs)

保留 AVF 的首帧验证仍需要宿主显示接口支持。最小交接由 Guest present 关联窗口、ColorBuffer ID 和完成同步，宿主在实际 renderer 进程解析 AHB，再向拥有该 VM 的 ASL 交付缓冲与 acquire fence，Android 消费后回报 release，以免过早复用。上游 gfxstream 的延迟 AHB 绑定改动涉及在 bind 时补齐专用分配，可用于评估此前零长度与绑定问题，但没有提供应用接收端点。当前固件无法验证这条链路的 vkcube 首帧。 [gfxstream AHB 绑定改动](https://github.com/google/gfxstream/pull/205)

ASL 独立窗口目前用 XComposite 获取 X11 窗口 pixmap，再用 `GetImage` 读像素，通过私有 RFB 发给 Android 的 `Bitmap`。停用 Xtigervnc 的 GBM 映射后，这一通路仍需要可在 Guest 读出的像素。

检查目标小米平板上安装的 AVF framework 和 Terminal APK，确认固件有 `DisplayConfig`、`VirtualMachine.addDisplay`，以及内部 `ICrosvmAndroidDisplayService.setSurface(Surface, boolean)`。后者选择主显示或光标，未提供按 Linux 窗口、scanout ID、GPU 资源 ID 或 AHardwareBuffer 绑定的方法。AOSP 的 Android crosvm 显示后端通过 `framebuffer` 获取可写 Surface 缓冲，未实现外部资源导入。crosvm scanout 在导入失败后调用 `rutabaga.transfer_read` 再提交 Surface。这条路径可以作为单个虚拟显示的候选，它无法凭现有接口接收每个 Linux 窗口的 RGBA8 缓冲。 [AOSP Terminal Surface 接口](https://android.googlesource.com/platform/packages/modules/Virtualization/+/aa6989ebf936cc865a156de2fb0591500ed6d242/android/TerminalApp/java/com/android/virtualization/terminal/DisplayProvider.kt#98) · [Android 显示后端](https://android.googlesource.com/platform/external/crosvm/+/refs/heads/main/gpu_display/src/gpu_display_android.rs) · [crosvm scanout](https://android.googlesource.com/platform/external/crosvm/+/refs/heads/main/devices/src/virtio/gpu/virtio_gpu.rs)

Guest 中通过 PRIME 导出的 FD 属于 Guest 内核。ASL 需要宿主 crosvm/gfxstream 提供窗口对应的宿主 AHB 与同步栅栏，才能把共享缓冲提交给对应的 Android Surface。将目前的 View 换成 SurfaceView 只会改变 Android 绘制目标。TAWC 的实现把 gfxstream renderer 放在 Android 合成器进程里，拿到 AHB 后按 Wayland 窗口合成，可参考宿主接口设计。它使用的共享机制依赖自带 renderer，在 ASL 当前使用固件 crosvm 的情况下无法直接接入。此次未找到可用的固件导出接口，也未执行 vkcube 性能或画面验收。 [TAWC gfxstream 桥接](https://github.com/wmww/tawc/blob/main/notes/gfxstream-bridge.md)

TAWC 源码复核：自带的 gfxstream 在 renderer 进程内通过 ColorBuffer ID 查找并增加 AHB 引用。Android 合成器与 renderer 同进程，Wayland 消息只传 ColorBuffer ID。该协议不传 GPU 栅栏，TAWC 在 present 前等待 Vulkan 队列空闲，再靠 `wl_buffer.release` 回收窗口缓冲。AVF 的 GpuConfig 可以选 renderer、能力集和特性，AOSP virtmgr 将这些字段传给 crosvm 的 `--gpu`，未接收应用自带 GPU backend 的 Unix socket 或窗口缓冲导出端点。 [TAWC AHB 查找](https://github.com/wmww/tawc/blob/main/deps/gfxstream-patches/gfxstream/02-tawc-lookup-ahb.patch) · [TAWC Vulkan WSI](https://github.com/wmww/tawc/blob/main/deps/mesa-patches/mesa/05-tawc-vulkan-wsi.patch) · [AVF virtmgr](https://android.googlesource.com/platform/packages/modules/Virtualization/+/HEAD/android/virtmgr/src/crosvm.rs)

Android 接收端最小验证已上平板。调试 APK 的 `GpuBufferProbeActivity` 让 Android GPU 渲染 512×512 RGBA8 AHB，并把返回的 `SyncFence` 随缓冲交给该独立窗口的 SurfaceControl。日志确认 render status=0、栅栏有效、事务提交，SurfaceFlinger 列出独立缓冲图层，平板截屏验证红、绿、蓝、白色块均可见。测试使用 Android 本地生成的 AHB，仅覆盖接收端。ADB 调试入口为 `adb shell am start -W -f 0x18000000 -n dev.alr.app/.GpuBufferProbeActivity`。AVF 提供真实 Linux 窗口帧后才能进入 vkcube 长跑验收。

RGBA8 双端跟踪：vkcube 在 DRI3 `PixmapFromBuffer` 请求中用 `SCM_RIGHTS` 发送 DMA-BUF，Xtigervnc 收到 FD，`PRIME_FD_TO_HANDLE` 成功。随后 X11 返回错误码 11（`BadAlloc`）。请求使用 500×500、32 bpp、每行 2,048 字节，之前按紧密排列填入的 blob 经对齐后只有 1,003,520 字节，小于按请求行跨度所需的 1,024,000 字节。按真实行跨度填入 1,024,000 后，三个窗口缓冲均创建成功，X11 不再返回 `BadAlloc`，但 Xtigervnc 为读取像素发起的 `mmap(PROT_READ, MAP_SHARED)` 返回 `EINVAL`。30 帧短测在 16 秒后超时，没有可靠画面。 [TigerVNC 的 DRI3 导入与像素读取](https://github.com/TigerVNC/tigervnc/blob/v1.15.0/unix/xserver/hw/vnc/vncDRI3.c#L110)

零长度出现在 AHB 图像绑定之前。gfxstream 上游将 Guest 的 DMA-BUF 图像转换为宿主默认的 AHB 图像，Mesa 25.0.7 的 X11 WSI 却在绑定前读取图像内存需求并传入 blob 分配。平板原生 Mali 探针复现了差异，同样的 500×500 RGBA8 图像在普通最优、线性布局分别返回 1,073,216 和 1,032,256 字节，指定 AHB 后绑定前均返回大小和对齐值 0。Vulkan 规范明确禁止绑定前对这类 AHB 图像查询内存需求。 [gfxstream 的宿主图像转换](https://github.com/google/gfxstream/blob/main/host/vulkan/vk_decoder_global_state.cpp#L11506) · [Vulkan 图像内存需求规范](https://docs.vulkan.org/spec/latest/chapters/resources.html)

对照中显式给三个 RGBA8 blob 加上 `USE_MAPPABLE`，创建仍成功，但宿主 crosvm 对每个资源报 `no map info available`，Guest 的读映射仍返回 `EINVAL`。当前 Xtigervnc 需要通过 GBM 映射这个共享缓冲才能读取像素。直接 DRI3 的短测未通过，因此未执行 60 FPS 长跑、裁切和灰屏验收。

直接 DRI3 后续排查：Mesa 25.0.7 的 gfxstream `on_vkCreateImage` 在函数结束前已有 `info.baseRequirements = memReqs`，平板所用 Debian 二进制也有这次写入。之前提前写缓存的补丁重复了现有逻辑，已撤回。将该二进制复制到隔离 ICD 后跳过缓存有效位，让 Vulkan 单独查询需求，RGBA8 窗口实验仍向 `RESOURCE_CREATE_BLOB` 提交了零长度。零值的上游来源尚未确认。 [Mesa 25.0.7 源码发布包](https://archive.mesa3d.org/mesa-25.0.7.tar.xz)

同一平板的独立 X11 会话只设 `MESA_VK_WSI_DEBUG=linear` 时仍报 ENOSPC。临时诊断探针仅将 500×500 的测试图像 blob 长度从 0 改为 1,000,000 字节，Guest ioctl 随即返回成功。宿主 gfxstream 在 `vk_common_operations.cpp:2606` 报告 `VK_FORMAT_B8G8R8A8_UNORM [44] is not supported`，随后 `ColorBufferVk` 创建失败，crosvm 中止。诊断探针只验证内核与宿主的失败边界。

在平板 Android 侧原生查询 Mali，BGRA8、RGBA8 和 A2B10G10R10 在普通 Vulkan 图像模式下都通过。对线性和最优布局、颜色附件、采样及双向传输的组合，Android Hardware Buffer 查询中 BGRA8 返回 `VK_ERROR_FORMAT_NOT_SUPPORTED`，另两个格式返回成功且报告可导入、可导出。三种格式在同一用途组合下的 DMA-BUF 和 OPAQUE_FD 查询均失败。独立 Xtigervnc 会话用 BGR888 像素布局，临时 ICD 公布 RGBA8 后，跟踪确认窗口 blob 从 VIRGL BGRA 格式 1 变成 RGBA 格式 67。诊断探针补入长度后，RGBA8 没有出现 BGRA 的宿主中止，Guest 的 blob 创建、等待和首个 `DRM_IOCTL_PRIME_HANDLE_TO_FD` 均成功。vkcube 随后仍在交换链创建处中止，X11 是否接收了首个 FD 尚未确认。 [gfxstream 的 ColorBuffer 格式检查](https://github.com/google/gfxstream/blob/main/host/vulkan/vk_common_operations.cpp#L2827)

直接 DRI3 的 ioctl 真机跟踪显示，`RESOURCE_CREATE_BLOB` 的首个请求（mem=2, flags=0x1, size=1060864, id=0）成功，随后窗口缓冲请求（mem=2, flags=0x6, size=0, id=1）返回 ENOSPC。Linux 6.12 的 virtio-gpu 在提交 host create blob 前先建立 GEM mmap 偏移，DRM 范围分配拒绝零页长度。零长度的来源及兼容修复仍待验证。 [virtio-gpu 源码](https://github.com/torvalds/linux/blob/v6.12/drivers/gpu/drm/virtio/virtgpu_vram.c#L185) · [DRM 范围分配源码](https://github.com/torvalds/linux/blob/v6.12/drivers/gpu/drm/drm_mm.c#L495)

2026-11-26 平板性能复测（Mali + 软件 WSI）：1,200 帧正常退出，耗时 4.809 秒，Guest 端约 250 帧/秒。同一 VM 紧接着再启动一次，停在 GPU 枚举输出前。新 VM 的 30,000 帧测试 170 秒超时，未得到完成帧数。前台独立窗口的 SurfaceFlinger 五次短采样得到约 24–47 次缓冲呈现/秒，最长相邻呈现间隔约 408 毫秒。平板直接截图两次看到完整立方体，后段一次只见灰底。远程画面报告了固定水平边缘截断立方体，尚无同一时刻的平板截图用于判断是远程采集还是本地偶发呈现问题。

2026-11-26，使用 AOSP 官方 ARM64 镜像中的 Linux 6.12.60 内核。运行时保留 ASL 的 initrd 和 Debian 磁盘。首次启动时 gfxstream 初始化成功，但 crosvm 随后在创建启动图形缓冲时退出。关闭启动 framebuffer 客户端后，终端和现有 X11 服务都能启动。

调试 APK 可在停机时把实验内核放入应用私有目录 `files/gpu-experiment/Image`。存在该文件时启用 gfxstream。停机后将其改名即可恢复常规内核。构建产物使用解压后的 ARM64 Image。

平板上，普通用户可读写 `/dev/dri/renderD128`。Debian 13 的 `mesa-vulkan-drivers` 包包含 gfxstream ICD，显式指定该 ICD 后，`vulkaninfo --summary` 报告 Mali-G2-Ultra-NX MC16、集成 GPU 和 Vulkan 1.3.0。2026-11-26 离屏验证：仅加载 gfxstream ICD，测试程序要求 ARM 集成 GPU，经 Vulkan 队列清屏 32×32 RGBA8 纹理、复制到主机可读缓冲，逐像素匹配 1024 个 RGBA=ff00ffff，退出码 0。此测试覆盖纹理清屏和读回，尚未覆盖着色器绘制。复测窗口时先启动 X11 会话并提供 XAUTHORITY，xrandr 正常。现有 Xtigervnc 使用空 rendernode，vkcube 明确报缺少 DRI3 并中止。全新 AVF 会话内在独立 Xtigervnc :9 指定 renderD128 后，vkcube 选中 Mali，但 DRM_VIRTGPU_RESOURCE_CREATE_BLOB 返回 ENOSPC，并在准备窗口缓冲时中止。2026-11-26 呈现复测：实验会话启用 Mesa 软件 WSI（sw,linear），用 Mali/Gfxstream 绘制，再经 X11 CPU 拷贝呈现。直接运行 180 帧和从 ASL 应用列表启动 1200 帧均退出 0，后者在独立 LinuxWindowActivity 中显示纹理立方体。连续长跑未确认稳定。直接 DRI3 路径的 ENOSPC 仍待追踪到具体内核分配点。Guest 看到 8 GiB 的大 PCI BAR，不能以低位 PCI MMIO 窗口的大小解释这一错误。

### GPU 上游实现对照

- AOSP Terminal 的 `VmLauncherService` 提供 AVF 的 gfxstream 和 VirGL 配置。ASL 已用前者在目标平板枚举虚拟 GPU。AOSP 的公开 ARM64 Debian 镜像可作为独立对照，已确认下载入口可用，镜像约 606 MB，内核已提取并用于下述真机实验。 [AVF 配置](https://android.googlesource.com/platform/packages/modules/Virtualization/+/8e2475af9af45098e21c515d786680280709697f/android/TerminalApp/java/com/android/virtualization/terminal/VmLauncherService.kt#245) · [官方镜像入口源码](https://android.googlesource.com/platform/packages/modules/Virtualization/+/dd12ec774f09365d4f898c7739b23356e35198cc/android/TerminalApp/java/com/android/virtualization/terminal/ImageArchive.kt)
- Rutabaga 的 Debian Guest 示例已经使用 Mesa gfxstream Vulkan ICD 和 Weston DRM 后端。借鉴 Guest 驱动构建与测试流程，ASL 仍使用固件提供的 AVF gfxstream 服务，对照示例里的 Kumquat 另作测试环境。 [Guest 驱动与验证流程](https://android.googlesource.com/platform/external/rust/rutabaga_gfx/+/refs/tags/android-17.0.0_r1/README.md)
- Linuxhub 和 DroidNative 在 Mali 路径使用 Android 端 VirGL 服务与 Guest 的 virpipe；该路径可作为 ASL 的 OpenGL 备选。现有实现与 ASL 的 AVF 隔离不同，采用前需验证跨 VM 传输、进程生命周期和 Android GLES 上下文。两者的 Adreno Turnip 路径不适用于当前 Mali 平板。 [Linuxhub](https://github.com/xishanp/Linuxhub/tree/f25d631b02a2cfe4286db472daacd5eff68be) · [DroidNative VirGL 构建](https://github.com/DroidNative/DroidNativeApp/blob/fa591010d6e33adbf5a79178b874fd4abdc58931/native-host/build.sh#L248)
- DroidDeck 的 Mali 支持使用 MaliBridge 和 Venus。玄戒 O1 / Immortalis-G925 案例可用于对照驱动识别、Vulkan 内存类型兼容和实际纹理绘制验收。上游有自检通过后 Gamescope 仍在分配纹理时失败的记录。ASL 保持 AVF gfxstream 优先，MaliBridge / Venus 作为独立候选，须验证跨 VM 驱动和传输。 [DroidDeck 发布记录](https://github.com/Droid-Deck/DroidDeck/releases) · [玄戒 O1 上游记录](https://github.com/ASEbrahim/MaliBridge/issues/8)
- Podroid 提供当前可启动内核的构建基线。目标内核上确认了 DRM 未启用，因此先比较 AOSP 对照内核，再决定是否使用 ASL 实验内核构建脚本。

### Guest GPU 实施顺序

1. **实验内核。** 用同版 Linux 源码和当前能启动的 Guest 完整配置作为基线。运行 `bash scripts/build-gpu-kernel.sh LINUX_SOURCE BASE_CONFIG OUTPUT_DIRECTORY`，产出独立的 ARM64 `Image`。脚本先验证关键驱动是内建的。原系统镜像继续使用正常内核。
2. **Vulkan 实际绘制。** 在实验 VM 启用已探测过的 gfxstream 配置，确认普通用户能打开 `/dev/dri/renderD*`。使用 Mesa 的 gfxstream Vulkan ICD 单独测试，先核对物理设备，再实际提交渲染并读回结果。软件 Vulkan 设备只作为对照。
3. **现有应用窗口。** 有 GPU 渲染结果后再测 Qt、SDL 或 GTK 的窗口呈现。OpenGL 可评估 Zink。根据 X11 呈现结果决定保留 Xtigervnc 还是替换 Guest 显示后端。验收需要同时覆盖独立窗口、尺寸更新、菜单和输入。
4. **Android 传输。** 在 Guest 渲染确定后再量化像素读取与 vsock 带宽，按结果决定是否接入 GPU 编解码。

### GPU 能力范围

| 优先级 | 能力 | ASL 当前状态与验收 |
| --- | --- | --- |
| 1 | Linux 应用 Vulkan 渲染 | 首要目标。gfxstream 已能启动并枚举虚拟 GPU。待实验内核提供 DRM 渲染节点后，用 Mesa gfxstream ICD 验证普通用户提交绘制并读回结果。 |
| 2 | Linux 应用 OpenGL 与窗口呈现 | Vulkan 通过后评估 Zink，再验证真实应用的窗口显示、缩放、菜单和输入。GTK、Qt、浏览器等应用实际是否走 GPU，以各自的渲染后端为准。 |
| 3 | Guest 窗口合成 | 如果现有 X11 后端无法呈现 GPU 缓冲，再评估 Guest 合成器和窗口捕获方式。以可继续映射独立 Android 窗口为验收条件。 |
| 4 | 跨 VM 帧传输与 Android 端 GPU 编解码 | 暂缓。先测像素读回、vsock 带宽和端到端延迟，再比较压缩和共享缓冲路径。 |
| 后续 | Linux 应用视频硬解、硬编及通用计算 | 单独验证 Guest 可用接口、驱动能力及真实应用。Vulkan 绘制结果不能替代视频或计算验收。 |

Mesa 的 gfxstream Guest 驱动参考 [Rutabaga 的 Linux Guest 测试说明](https://android.googlesource.com/platform/external/rust/rutabaga_gfx/+/refs/tags/android-17.0.0_r1/README.md) 和 [Mesa 的 Vulkan ICD 加载说明](https://docs.mesa3d.org/install.html)。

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

