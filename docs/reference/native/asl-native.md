# ASL 原生运行验证

项目全名为 Android Subsystem for Linux（安卓子系统 for Linux），简称 ASL。

- 上游：DroidDeck 0.7.11，c6169cba808d82f4d247b00bf01827506c1db54d。
- Android 安装包使用 dev.asl.app。源码命名空间保留上游名称，以便合并后续修复。
- Linux 用户空间、宿主 Android 内核运行方式和图形桥均以上游为基线。现有 E:/ALR 的 Debian + AVF 项目独立维护。
- 首轮只验收独立打开：ASL 与原版 DroidDeck、AVF 版 ASL 可并存，使用上游现有入口启动一个 Linux 应用，确认该应用能在独立的 Android 窗口打开并关闭。优先复用上游入口和窗口能力。
- 首轮仅保留项目名称、安装包名、部署入口和本文档的调整。游戏功能、Linux 用户空间、启动器及图形桥沿用上游。Firefox 视频性能、WPS 文件读写及互通能力迁移留待后续。
- 许可证和上游版权随代码保留。

## 里程碑 · Venus 原生分辨率接近 120 FPS

2026-11-29，玄戒小米平板上完成原生分辨率的 Venus 立方体真机验收。vkcube 经 Mali 渲染，通过线性 DMA-BUF 直连 ASL Wayland 合成器，省掉 Gamescope 路径中的 CPU 整帧读回和重新上传。

| 3408×2272、120 Hz | Gamescope 缓存读回 | ASL Wayland 直连 |
| --- | ---: | ---: |
| 平均实际上屏 FPS | 43.12 | 118.68 |
| 最低滚动 5 秒 FPS | 39.4 | 118.0 |
| 帧间隔 P95 | 25.03 ms | 8.37 ms |
| 稳态相关进程 CPU | 约 1.04 核 | 约 0.82 核 |
| 每上屏帧 CPU 开销 | 约 24.1 CPU ms | 约 6.9 CPU ms |

直连数据取自关闭详细日志的 69.76 秒真机长跑，以 SurfaceFlinger 的实际呈现时间戳计。另一轮带协议日志的长跑为 118.77 FPS，最低滚动 5 秒同为 118.0 FPS。对照 Android 原生立方体基线为 120.00 FPS。每帧 CPU 开销以稳态进程 CPU 占用除以上屏帧率估算。

验收范围为单个原生 Wayland Vulkan 客户端，ASL 仍在宿主侧做一次 GPU 合成。直连通过临时启动参数启用。Firefox 已完成独立窗口播放复测，结果见下节。正式应用启动入口、X11 应用和端到端 AHardwareBuffer 直显还待验证。复跑参数和原始结果见本文的 [Venus Wayland 直连降低 CPU](#venus-wayland-直连降低-cpu)。


## 2026-11-29 平板基线

- 已连接 M367FC，使用平板预装的 DroidDeck 0.7.11（同一上游提交）先做基线对照。Ubuntu runtime 为 ubuntu-r1-rc5。
- 通过上游 droiddeckctl 的 run 模式单独启动 Konsole。日志确认 native userland、Mali Venus 和 Gamescope，Guest 窗口已获得焦点。解锁后会话进入 READY 并完成首帧。实机截图确认 Konsole 显示在独立 Android 全屏任务（SessionActivity #1278），未启动完整 Linux 桌面。Konsole 提示默认 shell 配置有误，回退到 /bin/bash。输入 exit 后 Guest 退出码 0，会话回到 IDLE，Android 返回系统桌面。本轮覆盖单应用独立打开与关闭，自由缩放及多个 Linux 顶层窗口分别映射仍待验证。
- dev.asl.app 的本机构建已通过 Gradle 环境配置，完整构建需要先准备上游 runtime assets。

## 2026-11-29 玄戒平板 GPU 与视频编解码

- 原版 DroidDeck 0.7.11，Ubuntu ubuntu-r1-rc5。原生 Linux 会话经 Venus 接入宿主 Mali-G2-Ultra-NX MC16。Vulkan 枚举为 Mesa Venus，OpenGL 枚举为 Zink，报告 OpenGL 4.6 / GLES 3.2。
- vkcube 在 Gamescope 的 1280×720 会话创建 BGRA8 三缓冲交换链，1200 帧约 11.13 秒，退出码 0。实机截图显示完整立方体。glxgears 5 秒报告 594 帧（118.7 FPS）。两项均为 Linux 应用侧计数，未测 Android 实际上屏率或长跑。
- 普通单应用会话：FFmpeg libx264 软件编码与软件解码通过。强制走 V4L2 的 H.264 编码和解码均返回 Permission denied，未枚举 Vulkan Video 编解码扩展。
- Steam 会话：直接通过上游 MediaCodec 桥用 320×240 NV12 测试帧做 H.264 往返。12 个编码输出，共 38,725 字节，收到 11 帧解码输出，亮度采样 75 符合输入范围。Android CCodec 日志确认 c2.xring.avc.encoder 与 c2.xring.avc.decoder 真正实例化并参与本轮。普通单应用会话未启用这条桥。Firefox 硬解、HEVC 和长跑性能未验收。

## Firefox 原生独立窗口基线

### 2026-11-29 · Firefox 1080p60 与回退诊断

使用 `ffmpeg -f lavfi -i testsrc2=size=1920x1080:rate=60 -t 20 -c:v libx264 -threads 4 -preset ultrafast -crf 23 -pix_fmt yuv420p -movflags +faststart` 生成平板 Download/asl-qa-1080p60.mp4。ffprobe 确认 1920×1080、60 FPS、1200 帧、27.75 Mbit/s。以 3408×2272、120 Hz 的 ASL 原生窗口循环播放。

- 65 秒采样中，Firefox 视频帧回调为 23.2–24.8 FPS，稳态 24.6–24.8 FPS。浏览器报告共 3889 帧、丢 1097 帧（28.2%），无播放器错误。回调频率、解码掉帧统计与 Android 图层呈现是独立指标。本轮片源无音轨。
- Firefox 主进程 197–214%，ASL 29.6–39%，按一核 100% 计，来自五次 top 样本。
- Firefox 自身图形决策日志确认，WebRender 被 FEATURE_FAILURE_SOFTWARE_GL 拦截，硬件合成被平台阻止。DMA-BUF 初始化独立失败，错误 FEATURE_FAILURE_NO_DRM_DEVICE。常规硬解同时有解码测试失败和 FEATURE_FAILURE_REQUIRES_DMABUF。通用 EGL 探针已经能在相同 Wayland 路径报告 Mali，因此下一处需对照 Firefox 自身 GL 探测与探针的设备选择。此轮未更改驱动。


- 对齐 Firefox GLX_TEST 与 eglinfo 后，两者均报告 Zink/Venus Mali-G2-Ultra-NX。Firefox 的 Wayland EGL 初始化成功，探测输出仍为 MESA_ACCELERATED FALSE。Mozilla 的 EGL 探测根据 EGL 设备公开的软件设备扩展判断加速属性。此处应检查 Mesa 无 DRM 的设备分类和窗口缓冲分配。
- 临时测试 profile 强制 WebRender 后，Firefox gfxInfo 显示 force_enabled，Wayland 提交进入 Mesa EGL 队列，但 1280×720 窗口缓冲仍由 wl_shm 创建。约 35 秒采到 2093 帧、丢 22 帧，回调 23.6–24.8 FPS。这轮窗口缓冲尺寸与 3408×2272 基线不同，且开了协议跟踪，数据只用于路径诊断。临时配置随测试会话结束清除。

### Mesa 26.0.8 · 无 DRM 的 EGL 与窗口缓冲

在平板的 Venus 会话中，关闭 Gamescope WSI 覆盖和 MESA_VK_WSI_DEBUG=sw，直接查询 EGL_DEVICE_EXT。Wayland、surfaceless 初始化均成功，但两者返回相同的 EGLDevice，扩展包含 EGL_MESA_device_software，DRM render node 查询返回空。与此同时，vulkaninfo 把 Mali 报为集成 GPU，并报告 VK_EXT_external_memory_dma_buf 与 VK_EXT_image_drm_format_modifier。Guest 进程访问 /dev/dri 返回 Permission denied。

Mesa 26.0.8 的 dri2_setup_device 要求硬件分支找到可用 DRM render node，失败后 Wayland 重试路径可继续创建 Zink 上下文，却选择软件 EGLDevice。单独运行 eglgears_wayland 复现同一个 EGLDevice 初始化错误，随后由 Mesa EGL 队列创建 300×300 及 1280×720 的 wl_shm 缓冲，没有创建 DMA-BUF。Firefox 和 eglgears 均在同一层复现。窗口缓冲分配仍需分辨当前打包驱动实际选择的是 EGL swrast 提交还是 Kopper 内部路径，协议队列名称本身不足以证明调用栈。

待验收的通用修改应将实际 Vulkan 物理设备的加速属性与是否存在 DRM 节点分开，并让真正可导出和导入的 DMA-BUF 走窗口提交。保留软件回退，并用 eglgears_wayland 验收后再用默认 Firefox 配置重测原生窗口。当前未部署改版 Mesa，无新的性能结果。

2026-11-30 已准备第一项 Mesa 补丁 `tools/ubuntu/patches/mesa/0006-egl-report-accelerated-zink-without-drm.patch`。没有 DRM render FD 时，只有实际报告硬件加速的 Gallium pipe screen 才关联独立的 EGLDevice，软件光栅器继续关联原软件设备。该 EGLDevice 不声明 DRM 节点能力。补丁已对 Mesa 26.0.8 标签源码通过 Git 和构建脚本所用 GNU patch 的应用检查，已在下述真机测试中编译和验证。窗口 DMA-BUF 的验收另看 Wayland 缓冲创建和合成器导入日志。

在平板 Ubuntu 环境从 Mesa 26.0.8 编译 ARM64 的 libEGL_mesa 和 Gallium，Firefox 通过临时 GLVND manifest 仅在测试会话加载改版库。首次编译的补丁仍触发软件判定，分支日志显示实际重试为 software=1、fd=-1、kopper=0、accelerated=1。去掉对 Kopper 标志的依赖后，使用不含诊断日志的改版复测，Firefox 默认图形配置的实际合成器为 WebRender，renderer 是 Zink/Venus Mali-G2-Ultra-NX，WEBRENDER 和 HW_COMPOSITING 均为 available。Wayland 记录 6 次 wl_shm 缓冲创建，无 DMA-BUF 创建。Firefox 的 DMABUF 仍以 FEATURE_FAILURE_NO_DRM_DEVICE 失败。使用同一段 1080p60 片源确认视频能出帧，短测仅作路径验收。改版库保存在平板的独立构建目录，未替换运行时系统图形库。

### 2026-11-30 · Firefox Wayland DMA-BUF 与 1080p60

Mesa 补丁 0007 允许已确认加速的无 DRM Kopper 屏幕完成 EGL 初始化。先用 eglgears_wayland 真机复现通用路径，再用 Firefox 默认配置确认 WebRender/Mali 和线性 AR24 DMA-BUF。ASL 日志确认在 3408×2272 实际导入并复制到宿主 GPU swapchain。窗口 DMA-BUF 已通过，Firefox 自己的 DMABUF 功能仍报 FEATURE_FAILURE_NO_DRM_DEVICE，VA-API 尚未打通。

- 小米平板、3408×2272、120 Hz，以同一段无音轨 1080p60 视频循环播放约 80 秒。Firefox 报告 4793 帧、丢 27 帧（0.56%）、无播放器错误。视频合成提交约 60 FPS，JS 回调仍约 24–25 FPS。
- SurfaceFlinger 在 63.14 秒采到 7501 次图层呈现，平均 118.80 次/秒，固定 5 秒最低 117.6，P95 帧间隔 8.38 ms。图层重复呈现仍在此计数内，未独立测量实际显示的不同视频像素帧。
- 稳态 14 个 CPU 样本，按一核 100% 计，Firefox 主进程平均 45.9%，ASL 23.6%，活跃 Venus 服务 10.7%。旧 1080p60 软件基线主进程 197–214%，ASL 29.6–39%。当前数据使用独立构建的 Mesa，测试窗口关闭后恢复刷新率。
- Manet 候选分支 manet-v15-magni-g2-ultra-nx 在 c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca。分支文档要求支持的 kbase /dev/mali0 或 Panthor DRM。ASL 实际 Guest 进程成功以 O_RDWR 打开 /dev/mali0，尚未加载 Manet ICD 或提交命令。保留 Venus 基线。

### 2026-11-30 · Firefox 120 Hz 不同画面验收

小米平板固定 120 Hz，ASL 窗口 3408×2272。Firefox 默认配置的 WebRender 使用 Zink/Venus Mali，宿主确认导入窗口线性 AR24 DMA-BUF。测试网页在每次 requestAnimationFrame 时绘制不同的 16 位帧编号，使用 2 个固定校验格。稳态网页生成 116.18–118.40 帧/秒，首个 5 秒为 113.58。SurfaceFlinger 32.60 秒记录图层平均 119.11 次/秒，固定 5 秒最低 118.6，帧间隔 P95 为 8.37 ms。

通过 Android screenrecord 以 960×640 录制约 10 秒，再用 ffprobe 原始 PTS 和 FFmpeg passthrough 逐帧读取校验格与编号。1190 个录制帧均能解码编号，得到 961 个不同画面、229 次重复、215 个未观察到的编号，平均 96.37 次不同画面更新/秒，滚动 5 秒最低 94.4、最高 98.4。录制可能影响表现或漏采，仍需对齐 Wayland 缓冲提交、宿主呈现与采集，才能归因。此轮确认 GPU 路径和高刷新率运行，尚未验收 120 个不同画面/秒。测试会话已关闭并恢复刷新率。

### 2026-11-30 · 其他 Linux 应用的 GPU 路径

同一小米平板、同一套独立 Mesa 0006/0007，使用宿主 Wayland 直连。FFplay 显式选择 SDL Wayland/OpenGL，播放 1080p60 测试片，输出日志确认 OpenGL renderer 初始化，ASL 导入 1920×1080 线性 XR24 DMA-BUF。此轮验证 GPU 绘制和呈现，未启用硬解。eglgears_wayland 也走 Mali 和 DMA-BUF。Konsole 与一个全新 Kate 会话均打开了独立窗口，主窗口均提交 1280×720 wl_shm，未观察到 DMA-BUF。软件绘制应用的 Android 最后合成与 Linux 应用自身 GPU 渲染应分别判断。本轮通过临时会话加载改版库，未验收正式启动入口默认启用。

2026-11-30 真机测试清理。FFplay 的测试计时器返回 124，触发会话失败页。Mesa 构建依赖 libdrm-dev 留下 libdrm_intel.so 指向缺失的 libdrm_intel.so.1，导致页面误提示运行时损坏。已把悬空链接备份移出库目录，真机命令正常执行并自动返回看板。运行时检查现排除同时具有静态归档的未版本化构建链接，版本化运行库链接仍受检查。

### 2026-11-30 · FFplay 软件与 GPU 绘制对照

同一 1920×1080、60 FPS H.264 片源，1920×1080 Wayland 窗口，两轮各 20 秒，均用 FFplay 软件解码。SDL 分别明确报告 software 和 opengl renderer。ASL 两轮都导入线性 XR24 DMA-BUF，因此应用绘制后端与最终窗口缓冲类型需分别验收。取开始后第 5–17 秒的 13 个 top CPU 样本，100% 为单核心。

| 指标 | SDL 软件 | SDL OpenGL |
| --- | ---: | ---: |
| FFplay 平均 CPU | 90.0% | 89.5% |
| ASL 平均 CPU | 13.9% | 16.2% |
| Venus 服务进程平均 CPU 合计 | 100.9% | 10.5% |
| Gamescope 平均 CPU | 4.1% | 3.5% |
| 以上进程平均 CPU 合计 | 208.9% | 119.7% |
| FFplay 末个稳态样本 RSS | 225 MiB | 199 MiB |
| 播放器报告掉帧 | 31 | 1 |

软件轮最后一个进度样本为 18.74 秒，OpenGL 为 19.67 秒。掉帧是 FFplay 统计，未测像素级实际帧率或 GPU 忙碌率。测试控制器接受预期的 124 并以状态 0 退出，避免触发会话异常页。

### 2026-11-30 · Google Chrome ARM64 对照

从 Google 官方下载安装 google-chrome-stable 158.0.8127.88-1。小米平板 ASL Ubuntu 中分别用原运行时 Mesa 与包含 0006/0007 的 Mesa 26.0.8 运行 Chrome，Wayland 直连，使用独立的临时配置和本地动画页。未加 GPU 强制开关或 no-sandbox。

两轮 Chrome CDP 均报告 ANGLE/Mesa Zink Vulkan/Venus Mali-G2-Ultra-NX，gpu_compositing=disabled_software、webgl=enabled_readback。Wayland 均仅创建 wl_shm，未创建 DMA-BUF。两轮 Ozone 日志均报告 drmGetDevices2 Permission denied (13)。修复支持原生 EGL/Kopper 窗口，但本测试未改变 Chrome 自己的 Ozone/DRM 窗口路径。未测 Chrome 视频硬解。Google Chrome 保留安装。

2026-11-30 通用 GBM 复查。Chromium Ozone 先枚举实际 DRM render node，再验证设备能否创建 GBM，并用 GBM 分配 native pixmap。平板 Guest 无 renderD128、card0 无访问权限，能打开 /dev/mali0。标准 libgbm 可在 Mali fd 上返回设备对象，但与浏览器无关的 1280×720 GBM 验证中，XR24/AR24/XB24/AB24 的 rendering、linear、rendering+linear 共 12 种分配均在 Zink 的 vkCreateImage 返回 VK_ERROR_INVALID_DRM_FORMAT_MODIFIER_PLANE_LAYOUT_EXT，没有可导出 FD。窗口直连验收仍需标准设备发现与实际 GBM 分配和导出两项都通过。单纯调整 Wayland main device 或改 Chrome 启动参数无法验证通用性。

### 2026-11-30 · GBM 分配回退与 Manet 光追探针

普通 GBM 分配失败，显式 DRM_FORMAT_MOD_LINEAR 的同类分配可成功。改用公共 Mesa DRI 0008 补丁，保留原分配，失败且调用方未指定 modifier 时对共享资源尝试显式 LINEAR。使用同源码配套编译的 Gallium 和 dri_gbm，独立探针由 gbm_bo_create 分配 1280×720 XR24，导出 FD，stride 5120、offset 0、modifier 0。Wayland 提交通过，ASL 确认导入并拷贝到宿主 swapchain。原版和改版 GBM 模块依赖不同版本化 Gallium 私有符号，测试时成套加载。

标准设备发现仍未通过。EGL GBM 探针初始化失败。Chrome 加载改版公共库、保持默认图形设置，仍显示 ANGLE/Mali 和 gpu_compositing=disabled_software，仍只提交 wl_shm。DRM render node 独立于 GBM 分配回退，不能用可打开的 kbase /dev/mali0 直接替代。

用户指定 Manet 分支 c6ffbdc5 的源码对 PAN_ARCH >= 15 声明 ray query，光追管线和张量另受 Kraid 开关约束。实机使用公开发行包 a2a7103fc7f，校验散列后隔离解包。该发行版与指定分支提交不同。vulkaninfo 枚举 Mali-G2-Ultra MC16 Manet，报告 VK_KHR_acceleration_structure、VK_KHR_ray_query、VK_KHR_ray_tracing_pipeline、VK_KHR_cooperative_matrix、VK_ARM_tensors。vkCreateRayTracingPipelinesKHR 与 vkCmdTraceRaysKHR 运行成功，raygen 写回 0x41534c52。vkcube 成功运行 120 帧，ASL 导入其 DMA-BUF。探针未验证场景遍历和张量计算。OpenMark Solar Bay 下载超时，未运行场景。当前 Venus 也报告 Vulkan 光追和 cooperative matrix 扩展。Manet 可以复用同一 ASL Wayland 导入接口，两个 ICD 适合并行选择。测试未调整系统权限。

### 2026-11-30 · Manet 独立 ICD 导入

ASL 现有 Linux ICD 导入器新增识别 libvulkan_manet.so。用官方公开发行版 a2a7103fc7f 的单个驱动库和导入器同结构的 manifest 真机复测，未加载发行包的 EGL/GLX/GBM 库，vkcube 跑完 120 帧，ASL 确认收到线性 XR24 DMA-BUF。平板下载目录已放入 ASL-Manet-a2a7103fc7f-Linux-arm64.zip。应用源码已支持导入，更新 APK 后的正式入口验证见下节。

同一独立 ICD 下，Chrome 的 ANGLE 确认切到 MESA_PANVK，但窗口合成仍为 disabled_software，Wayland 保留 wl_shm。Chrome 继续遵循真实 DRM/GBM 设备发现。Konsole、Kate 等应用的原生软件绘制行为保持。后续图形修复以标准 Linux API 和驱动实际能力为边界。

### 2026-11-30 · 正式 Manet 导入与 ICD 性能对照

assembleDebug 成功，覆盖安装成功。经更多 → 组件 → GPU 驱动 → 自由搭配 → 导入 ZIP，正式安装并选择 Manet_Mali。停用优先级更高的 Venus 和 Mali 桥接后，会话日志确认导入 ICD 被加载，但 Gamescope 报 physical device has no primary node 及 Wayland surface extension 未启用。会话在 vkcube 启动前退出。切回原来的 Venus 自动配置后正常运行。正式入口已验证导入，Manet 整个会话尚未验收。

使用同一 Venus 宿主、3408×2272、120 Hz，仅在诊断进程切换 ICD，保留应用的软件回退。GPU 日志确认两种 ICD 的立方体和 Firefox 都有原生尺寸 DMA-BUF。CPU 按一核 100% 计。

| 指标 | Venus | Manet |
| --- | ---: | ---: |
| vkcube 图层呈现次数/秒 | 119.44 | 118.94 |
| vkcube 5 秒最低图层呈现 | 119.4 | 118.6 |
| vkcube 进程平均 CPU | 9.9% | 3.2% |
| vkcube 期间 ASL CPU | 15.3% | 14.7% |
| Firefox 视频合成提交稳态 | 约 60 FPS | 约 60 FPS |
| Firefox 图层呈现次数/秒 | 118.86 | 118.25 |
| Firefox 首个约 20 秒掉帧 | 27 / 1193 | 35 / 1173 |
| Firefox 主进程平均 CPU | 47.4% | 48.4% |
| 视频期间 ASL CPU | 25.0% | 27.1% |

立方体各采约 12 秒，P95 帧间隔均 8.36 ms，图层计数不能视为不同画面数。Firefox 图层各采约 18 秒，视频合成提交率取 presentedFrames，播放器使用软件解码。本表是共享宿主的进程对照，CPU 列只代表指定进程。测试会话已关，刷新率及原 Venus 设置已恢复。

设备 sysfs 只有 DPU card0 和显示连接器，无 render 节点。上游 PR #3350 处理 KDE 中把 /dev/mali0 别名当 DRM 节点后 Chromium 不绘制的问题，采用浏览器启动默认参数，通过页面绘制验收。它尚未合并，也没有验证 GPU 合成、DMA-BUF 或 Manet Gamescope 启动。

### 2026-11-29 · Firefox 原生分辨率真机复测

玄戒小米平板，ASL 原生版，3408×2272、120 Hz。通过 `droiddeckctl run` 用临时 Firefox 配置直连宿主 Wayland，循环静音播放 `Download/asl-qa-fixed-video.mp4`。ffprobe 确认源文件是 MP4，视频编码 H.264 Main、853×480、YUV420P、25 FPS（平均 20300/811 FPS）、约 2.28 Mbit/s，共 812 帧。网页报告显示尺寸 854×480。音频为 AAC-LC、48 kHz、6 声道，容器时长约 33 秒。实机截图确认独立窗口显示视频。

- 约 75 秒共 15 个网页 5 秒采样，通常 24.4–24.8 FPS，跨循环点最低 22.2 FPS。浏览器报告 1840 帧、丢 5 帧，播放器未报告错误。
- 同配置复跑，SurfaceFlinger 的 SessionActivity BLAST 图层在 25.88 秒记录 3021 次呈现，平均 116.75 次/秒。该图层包含合成器重复呈现，不能据此计算独立视频帧率。
- 补测最后三个 2 秒样本中，Firefox 主进程 166–171%，Android ASL 进程 29.5–32%，Gamescope 约 4%，按一核 100% 计。
- 宿主日志报告 Firefox 只提交共享内存软件缓冲，未验收到 Mali WebRender。首次播放诊断报告 Firefox 的 H.264 硬解被 gfxVars 禁用。本轮静音，音频未测。
- 后续平板诊断中，Wayland 与 surfaceless 的 eglinfo 均能创建 Zink/Venus 上下文并报告 Mali renderer。Firefox 的 Wayland 协议跟踪只观察到 wl_shm 缓冲创建，未观察到 DMA-BUF 缓冲创建。合成器发布 main device 0:0。已定位为浏览器提交前的回退，Firefox 具体能力检查仍待确认。


- 原版 DroidDeck 的 run 会话以 1280×720 播放同一段 H.264 视频（853×480、25 FPS）。会话日志确认 Firefox 使用 Zink/Venus 的 Mali 路径，解码日志显示 FFmpeg 软件 YUV 帧。
- SurfaceFlinger 的 droiddeck_wayland_game 图层采到 303 次呈现，约 24.03 次/秒。网页 5 秒回调样本为 24.8 和 22.2 FPS。带解码诊断日志时，后三个 1 秒 CPU 样本分别为 Firefox 主进程 130/178/157%，RDD 4/6/6%，Gamescope 5/4/4%，按一个核心为 100% 计。这是原版短测基线。
- ASL 源码已让普通 run 会话启动上游 VideoEncodeBridge。上游 Linux 解码入口是面向 streaming_client 的 V4L2 适配，Firefox 尚缺可对接该桥的 Linux 解码适配。此前构建在 verifyRuntimeInputs 被未准备的上游运行时资源拦住，本次已通过资源校验和 assembleDebug。

## 改版运行时准备

- 用已安装的同提交 DroidDeck APK 还原基础运行时资源，APK SHA-256 为 bbcdc476bc51e2e3701b161db4a3eca50aa58a1c57697117d13aa74f73e3573b。DroidDeck-Components 的 11 个附加包按原 APK 内置 SHA-256 逐个验证，再准备本地构建输入。MaliBridge、MediaCodec 原生库和 Android 源码走本次 Gradle 构建。上游商店原生库沿用同提交 APK 中的 ARM64 产物。
- Firefox 的 VA-API 对接仍需把解码后的 NV12 帧通过可导入的 DMA-BUF 交给浏览器。作为复用参考，DroidSpaces Media Decode 的 4524be7 包含 H.264 码流重组和旧 socket 后端接口，其 DRM dumb buffer 导出依赖不能直接带过来。玄戒原版单应用会话实测两个 Android dma_heap 节点均可分配 DMA-BUF，标准 Linux /dev/dri/renderD128 路径不存在。还需验证浏览器进程能否访问 VA 显示并通过 Zink/Venus 导入该缓冲。

- 改版 Debug APK 构建成功。平板两次拒绝 ADB 安装，返回 INSTALL_FAILED_USER_RESTRICTED。已把 APK 复制到平板 Download/ASL-Native-codec-test.apk，待通过正常安装界面确认。另已下载并核验上游 Ubuntu rc6 根文件系统。Firefox 硬解和新性能数据均未验收。

- 用户确认后重新安装成功。设备登记 dev.asl.app 0.7.11，首次启动进入 Android 的所有文件访问设置，运行时初始化和 Firefox 硬解尚未验收。

## ASL 原生版普通会话真机验证

- dev.asl.app 已授予文件访问，使用校验过的上游 Ubuntu rc6 初始化成功，设置中的 Mali（Venus）已启用。
- 非 Steam 的 run 会话 2026-11-29-01-sleep 中复用现有 MediaCodec 协议，320×240 NV12 测试得到 12 个 H.264 编码包（38,725 字节）、11 帧解码结果，亮度采样 75。Android CCodec 日志确认 dev.asl.app 进程实际实例化 c2.xring.avc.encoder 和 c2.xring.avc.decoder。
- 该测试直接调用桥。Firefox 尚需 Linux 端 VA-API 适配。现有 VDEC_RESULT 只有状态和是否出帧，适用于串流探针，浏览器适配还需验证含 B 帧的输出时间戳、拖动进度后的 flush 和 DMA-BUF 导入。

- 上游桌面组件安装完成后，用 dev.asl.app 的普通 run 会话独立打开 Firefox，1280×720 窗口播放原 853×480、25 FPS 测试视频。Firefox 仍通过 FFmpeg 软件解码，渲染日志记录 Zink。后续核对 APK 与会话日志，确认这轮的 Vulkan 后端是 MaliBridge（safe mode），由 Mali 绘制。网页 5 秒采样三次均为 24.8 FPS，SurfaceFlinger 播放稳态短测 232 次呈现、约 24.98 次/秒。带诊断日志的 1 秒采样中，Firefox 主进程 61–157%、RDD 7.6–10%、Gamescope 3–4%。
- 同会话用同一视频的前 125 个 H.264 包直接调用桥，将结果写到 Android DMA heap 分配的 NV12 缓冲。输入有 60 次 PTS 回退，探针收到 103 次有效出帧应答和 103 个不同亮度哈希，无错误应答。该探针未 drain，现有协议也不返回输出 PTS，103 次应答不能用于推断完整解码帧数或 Firefox 硬解。Android 日志确认探针使用 c2.xring.avc.decoder。

- Firefox 同一视频循环复测（ASL 原生版，1280×720，MaliBridge 渲染、软解）：SurfaceFlinger 连续采样 61.44 秒，记录 1,540 次呈现，平均 25.06 次/秒。12 个固定 5 秒窗口最低 22.4 次/秒，其余 25.0–26.6 次/秒。末次网页计数 9,603 帧、0 dropped、0 error。Firefox 主进程 24–36.5%，RDD 3.8–10%，Gamescope 3.5–4.5%，按单核 100% 计。截图抽查画面正常。解码日志仍显示 FFmpeg 共享内存帧，没有新的玄戒硬解会话。

## Android 原生与 DroidDeck Vulkan 呈现对照

- 玄戒平板，Vulkan cube 场景、1280×720 缓冲、FIFO、120 Hz。Android 端由 Vulkan Tools 1.4.313 的 NativeActivity 构建，Linux 端使用上游 Ubuntu 随附的 vkcube。二者不是同一构建。取 SurfaceFlinger 图层实际呈现时间戳。
- Android 原生：13.18 秒，1,582 次呈现，120.00 次/秒，5 秒窗口 119.8 / 120.2，P95 8.36 ms，最大 8.48 ms，测试进程 11.1–12.5% CPU。
- 原版 DroidDeck 0.7.11 Vulkan 渲染使用 Venus / Mali-G2-Ultra-NX MC16，13.15 秒，1,573 次呈现，119.62 次/秒，5 秒窗口 119.8 / 120.0，P95 8.36 ms，最大 16.75 ms。vkcube 23–27%，Gamescope 13.5–19.2%，主要 virgl render server 113–115%。按单核 100% 计。
- ASL 本地包之前缺少 Venus 的 ICD 与 virgl server，默认使用 MaliBridge，运行 vkcube 时纹理初始化断言失败。旧 Firefox 日志证实使用 Zink → MaliBridge → Mali。已补入同版本原版 APK 的 Venus 组件并覆盖安装。ASL 正在准备另一 Steam 会话，本轮相同呈现对照用原版 DroidDeck 完成。两项测试窗口均已关闭。

## ASL 本地包 Venus 复测

- 同版本原版 APK 复用完整 Venus 组件：Linux ICD、vtest server、render server、virglrenderer 和 libepoxy。后两项服务依赖通过 ELF DT_NEEDED 核对。Gradle Debug 构建、覆盖安装通过。两个分辨率的 vkcube 均报告 Virtio-GPU Venus (Mali-G2-Ultra-NX MC16)。
- 1280×720 FIFO：SurfaceFlinger 13.07 秒记录 1,512 次呈现，平均 115.71 次/秒。两个完整 5 秒窗为 120.0 / 119.6，P95 8.37 ms，最长 16.75 ms。Android 原生基线 120.00 次/秒、P95 8.36 ms、最长 8.48 ms。ASL 主 virgl render server 多数采样 118–119%，vkcube 25.5–28%，Gamescope 17–19.2%，按单核 100% 计。
- 3408×2272 FIFO：64.37 秒记录 1,635 次呈现，平均 25.40 次/秒，最低固定 5 秒窗 20.6，P95 50.01 ms，最长 83.32 ms。前段 5 秒窗 31.8–32.8，后段多数为 23–25。ASL 记录刷新周期在 8.33 与 20.00 ms 间变化。主 virgl render server 的前段样本 121–126%，vkcube 42.5–46.1%。
- 线程观测将高用量定位到主 virgl render server 的 vkr-ring 线程，热点样本约 99–100%；vkcube 对应的另一服务线程显著更低。用户态 simpleperf 采到 Mali 驱动转换、时钟查询、同步和命令环相关样本，样本量较低，尚无法给出各操作的开销比例或确认降帧根因。原生分辨率的系统刷新率变化也未隔离。
- 测试结束后两个测试窗口均关闭，ASL 会话回到 IDLE，临时分辨率设置已恢复。

- Android 原生 vkcube 补测全尺寸 FIFO：SurfaceFlinger 确认 NativeActivity 实际缓冲 3408×2272，屏幕 120 Hz。64.44 秒呈现 7,733 次，平均 120.00，最低固定 5 秒窗 119.8，P95 8.36 ms，最长 9.53 ms，进程 CPU 11.2–12.4%。与 ASL 同尺寸 25.40 次/秒形成直接对照。结束后关闭测试窗口。

## ASL Venus 固定 120 Hz 全尺寸长跑

3408×2272，FIFO，SurfaceFlinger 去重后的实际呈现时间戳。平板设为最低及最高 120 Hz，关闭智能帧率，采样确认 Android 显示模式为 120 Hz。两次 ASL 运行的 Gamescope 嵌套刷新日志仍曾从 120 切到 50 再回 120 Hz，因此内外层刷新率分别记录。

| 路径 | 秒数 | 平均 FPS | 最低固定 5 秒 FPS | 帧间隔 P95 | 主渲染服务 CPU |
| --- | ---: | ---: | ---: | ---: | ---: |
| Android 原生 Vulkan cube（此前基线） | 64.44 | 120.00 | 119.8 | 8.36 ms | 原生进程 11.2–12.4% |
| ASL Venus，XCB | 63.26 | 26.16 | 20.2 | 58.32 ms | 110–111% |
| ASL Venus，直连 Gamescope Wayland | 64.13 | 26.69 | 20.8 | 59.67 ms | 110–111% |

两轮 Venus 均选中 Mali-G2-Ultra-NX MC16，后半段主要是 23–25 FPS。主 virgl 服务的 vkr-ring-1 约占一个核，宿主采样命中 Mali 驱动、内存初始化及同步相关代码。XCB 路径中，10 秒采样估算 Vulkan WSI 线程约消耗 4.4 CPU 秒、Gamescope XWM 线程约消耗 0.87 CPU 秒在 glibc 的向量复制循环。该数据是 CPU 时间。GPU 栅栏等待和命令环各阶段的逐帧墙钟时间尚无对应真机数据，无法把后段降速归因到单一同步点。

Wayland 对照使用当前会话的 gamescope-0 套接字，仍经过软件 WSI 和 Gamescope。CPU 占用相近，平均帧率差约 0.5 FPS，P95 略高，未合入路径切换。测试窗口已关闭，ASL 会话回到 IDLE，刷新和分辨率设置已恢复。

## Venus 分段计时诊断构建

- `ASL_VENUS_TIMING=1`（或 Build Venus 工作流的 timing 开关）启用诊断补丁。Mesa 输出呈现、栅栏等待、队列锁等待及 Wayland 共享内存复制的单调时钟时间戳。virglrenderer 输出每批命令的读取、分派、空轮询次数和阻塞空闲时间，按进程及 ring 分组。
- 与 SurfaceFlinger 的实际呈现时间戳按同一设备单调时钟对齐；使用完整的时间戳序列，保留 Gamescope 刷新事件。命令批次和帧可能并行，先对比各阶段的时间窗口和尾延迟，再核查逐帧关联。逐条日志会影响性能，应与同设置的无诊断构建对照。
- 补丁已按构建顺序应用到 Mesa 26.2.5 和 virglrenderer 1.3.0 源码。当前 Windows 环境运行诊断构建时缺少 Docker，也无可用的 WSL Linux 发行版。该诊断没有生成上机产物，尚未执行新的长跑。

## 3408×2272 Venus 诊断长跑与刷新率隔离

- 无诊断对照 63.82 秒，平均 26.17 FPS，最低固定 5 秒窗 22.6 FPS，末段约 23–24 FPS。ASL 先识别了 25 FPS 内容，随后请求 50 Hz，约 3.1 秒后恢复 120 Hz，末段仍约 24 FPS。
- 修复 ASL 显示模式选择，遵守 Android 最低刷新率，并将同一范围公布给 Gamescope。系统上下限均为 120 Hz 时，无诊断版 Gamescope 全程只报告 8.33 ms，平均 27.40 FPS，最低固定 5 秒窗 23.4 FPS，后半约 24–25 FPS。
- 初始诊断构建来自 Actions 46254171432。63.33 秒实际呈现 1,914 帧，平均 30.22 FPS，最低固定 5 秒窗 27.2 FPS，P95 41.68 ms。没有 50 Hz 切换。SurfaceFlinger 单调时钟对齐下，0–10 秒为 41.50 FPS，30–58 秒 28.14 FPS。两段的 Mesa 整帧复制中位数为 10.63 / 18.02 ms，栅栏等待 2.73 / 4.70 ms，Venus 呈现线程 23.60 / 35.63 ms。队列锁等待大部分与复制重叠。慢段抽样中 virgl 命令环读取 P95 约 1 微秒、常驻 Gamescope 环分派 P95 约 2.24 ms。启动阶段另一个环出现 100 ms 级的命令分派，该环在稳态数据中不再出现。
- 原生 Vulkan cube 同尺寸复核，SurfaceFlinger 呈现 7,645 帧，按时间戳计算为 120.00 FPS（面板设 120 Hz）。
- 设备 Vulkan 探针确认转移目标缓冲的 memoryTypeBits 为 0x1040（6 和 12）。类型 6 为 coherent，类型 12 为非 coherent、CPU cached。旧 Venus 只尝试全局首个 cached 类型 1。修复将候选与缓冲要求求交，仍使用现有 DMA-BUF 缓存同步和不兼容时的回退路径。
- 缓存修复诊断构建来自 Actions 46254901623。三个缓冲均记录 cached_readback_type=12。63.37 秒呈现 2,601 帧，平均 41.05 FPS，最低固定 5 秒窗 37.4 FPS，P95 33.34 ms，后段约 38 FPS。以 18–25 秒同区间比较，整帧复制含缓存同步由 18.07 降到 5.58 ms，栅栏等待中位数由 4.68 降到 3.54 ms，Venus 呈现由 35.63 降到 25.76 ms。主 virgl 进程开始几个样本 128–130% CPU，后半约 29–30%，单核为 100%。首段占满核的额外环与旧版诊断的启动期现象一致。早段截图确认立方体完整显示。
- 无诊断日志的缓存修复包来自 Actions 46255129763，已覆盖安装并保留在平板。63.42 秒呈现 2,493 帧，平均 39.31 FPS，最低固定 5 秒窗 34.8 FPS，P95 33.35 ms，最长 49.98 ms。前两个 5 秒窗为 59.2 / 58.0 FPS，后段约 35–36 FPS。后段主 virgl 服务约 30%、vkcube 约 27%、Gamescope 约 23%，单核为 100%。与同样固定 120 Hz 的未修复无诊断版相比，平均 FPS 提升约 43%。
- 真机复测后关闭 ASL 和原生测试窗口，ASL 会话处于 IDLE。Android 最低刷新率、智能帧率和 ASL 会话分辨率恢复到测试前。Android Debug 构建通过，PerfMode 的 Robolectric 单元测试因 nativeruntime-dist-compat 依赖下载未完成而未执行。

## Venus 缓存修复后的帧间耗时

- 3408×2272、120 Hz，按单调时间戳把 Venus 呈现线程的一次调用与其中的栅栏及 Wayland 读回配对。18–28 秒共 281 个完整样本，呈现线程中位数 25.76 ms。第一个已记录栅栏 3.57 ms，从该栅栏返回到 Wayland 入口 15.64 ms，整帧复制 5.57 ms，两次呈现调用之间的空闲约 0.20 ms。前 0–8 秒的对应值为 16.88、2.33、10.95、3.18、0.15 ms。
- 同一无诊断 APK，仅把 XCB 立方体从 FIFO 改成 MAILBOX。两轮相同 20–40 秒上屏窗口为 35.45 / 37.50 FPS，P95 帧间隔约 33.3 ms。FIFO 后段大部分呈现间隔为 3 或 4 个 120 Hz 刷新周期。Android 合成器收到新帧后的等待均值约 0.5 ms，日志未见待画新帧被替换。模式差异幅度较小，单轮对照不用于归因约 2 FPS 的差别。
- 同一无诊断 APK 的 FIFO 像素量对照。将 Guest 输出和 vkcube 一起设为 1704×1136，维持面板 120 Hz。41.04 秒实际呈现 3,790 帧，平均 92.35 FPS，最低固定 5 秒窗 80.2 FPS，后段约 80–81 FPS，P95 16.70 ms。宽高各减半使源帧像素数变为四分之一，显著提高稳态吞吐。
- Actions 46258296666 的细分诊断包在 3408×2272、120 Hz 下完成 41.47 秒上屏采样，后段约 38–39 FPS。含细分事件的 Guest 日志覆盖开头 8 秒的 459 帧，重新获取交换链及队列锁的中位数 9.22 ms、P95 10.89 ms，读回栅栏中位数 0.135 ms，图像复用栅栏 0.103 ms。旧诊断包在后段量到栅栏返回至读回入口合计 15.64 ms，后段缺少单锁拆分。代码中 AcquireNextImage2 持交换链获取锁执行 Wayland 图像获取，图像不足时该路径可等待释放事件。细分计时覆盖合计锁等待，尚未确认由哪把锁的持有方拖长。
- 已关闭窗口，恢复临时显示设置及无诊断日志的 APK。

## 交换链锁长跑分段

- 3408×2272、120 Hz。对照无诊断包长跑 69.44 秒，平均 40.62 FPS，固定 5 秒最低 36.4 FPS。使用专门的 Guest stderr 文件采集分锁日志，69.33 秒诊断跑得到 2,847 次实际呈现，平均 41.06 FPS，完整覆盖 40–65 秒。
- 40–65 秒共 952 次呈现重新获取锁。交换链锁中位数 15.31 ms、P95 18.33 ms，队列锁 P95 约 1 微秒。同期 AcquireNextImage2 持锁中位数 18.50 ms，Wayland 等待缓冲事件中位数 18.46 ms。锁等待与 Wayland 等待的重叠比例中位数 99.4%。读回栅栏中位数 0.175 ms。
- 修复让单交换链的软件 WSI 呈现在等待读回栅栏时保留交换链锁，避免下一次取图在这一帧提交前持锁等待旧缓冲释放。单交换链的队列锁仍按原路径释放。
- 先行提交的持锁方案在无日志真机复测中回退，69.64 秒平均 37.13 FPS，最低滚动 5 秒 31.6 FPS，P95 50.04 ms。对照 40.62 FPS、35.8 FPS、33.34 ms。该候选已从本地默认构建移除，平板已恢复上一版，测试窗口已关闭。
- 同一分锁诊断 APK 对照，面板保持 120 Hz，取 40–65 秒。三缓冲半分辨率 1704×1136 的 Wayland 等待、交换链锁等待和呈现线程中位数分别为 11.09、8.29、14.32 ms，三缓冲 3408×2272 则为 18.46、15.31、25.87 ms。最低滚动 5 秒实际呈现分别为 67.6 和 36.8 FPS。两组队列锁 P95 均约 1 微秒。
- 全分辨率用 Gamescope 环境变量确认实际从三个换成四个交换链图像。最低滚动 5 秒实际呈现 34.6 FPS，平均 39.93 FPS。40–65 秒，交换链锁等待中位数降至 12.71 ms、P95 升至 29.35 ms（原 18.33 ms）。新增缓冲减少部分争用，也出现更长的等待。恢复原 APK 和显示设置，窗口关闭。

## Venus 零拷贝宿主探针

- 小米平板 Mali-G2-Ultra-NX MC16，原生 Android Vulkan。RGBA8 AHardwareBuffer 的最优平铺图像支持颜色附件与采样，外部内存能力为 0x7（可导入、可导出、要求专用分配）。同用法的 BGRA8 AHardwareBuffer 和 RGBA8/BGRA8 最优平铺 DMA-BUF 查询返回 VK_ERROR_FORMAT_NOT_SUPPORTED。DMA-BUF 查询未测试 DRM modifier。
- 真机实际分配了 3408×2272 的 RGBA8 AHardwareBuffer，将其作为专用内存绑定到 Vulkan 图像，提交洋红清屏。vkGetFenceFdKHR 返回有效 sync_file FD，poll 返回 POLLIN。该探针单独运行于 Android shell，未验证像素内容或跨进程导入，未接 Venus 和实际上屏。
- 3408×2272、120 Hz 真机尝试现有 Venus 构建关闭软件 WSI，直接连接 Gamescope 的 gamescope-0。vkcube 选中 Mali Venus，但在初始化交换链时退出，两次均无首帧。WAYLAND_DEBUG 日志中该连接未公布 zwp_linux_dmabuf_v1。现有构建没有可计量的 Venus 零拷贝实际上屏帧率。测试窗口关闭并恢复临时显示设置。
- 真机原生独立探针 dev.asl.ahbprobe 将 3408×2272 RGBA8 AHardwareBuffer 绑定给 Mali Vulkan，提交洋红清屏后转交 FOREIGN 队列族，再将同一 AHB 与 Vulkan 导出的 acquire sync_file FD 一起提交给 Android SurfaceControl。无 CPU 像素映射或拷贝。SurfaceFlinger 创建 ASL AHB direct 图层，真机截图 3408×2272，中心和左上皆为洋红色（截图 RGB 234/51/247）。单帧探针暂未接 Venus 或 ASL 会话，无长跑 FPS。已关闭测试窗口。
- 真机跨进程探针验证同一个 3408×2272 RGBA8 AHB。Android 生产者在 Mali Vulkan 清屏并转交 FOREIGN 队列族，通过同 UID Unix socket 发送 AHB（AHardwareBuffer_sendHandleToUnixSocket）和 GPU acquire sync_file（SCM_RIGHTS）。独立的 NativeActivity 接收并直接提交 SurfaceControl。生产者和合成窗口 PID 不同，SurfaceFlinger 出现 ASL AHB IPC 图层，截图核对洋红像素。单帧传输无 CPU 像素映射或复制，测试窗口已关闭。ASL 现有 droiddeck_ahb_v1 协议的 attach 依赖已有 DMA-BUF wl_buffer，当前 Venus/Gamescope 主路径尚未接入此次经验证的 AHB 传递。
- 真机跨进程双缓冲验证。生产者用两块 3408×2272 RGBA8 AHB 依次提交洋红和青色，第一帧 OnComplete 后才发送第二块。第二次 SurfaceControl OnComplete 查询到前一块缓冲的 release fence FD 为 -1（按 NDK 定义，前一块已释放），接收进程通过 Unix socket 把此回执发给生产者，生产者收到后才放下第一块 AHB 引用。第二帧截图中心 RGB 117/251/253。验证覆盖释放回执和已释放分支，尚未验证带有效 release FD 的回传或原缓冲重新绘制，未测 FPS。测试窗口已关闭。
- 宿主直显上限真机测试，3408×2272、120 Hz。跨进程生产者预先用 Mali 绘制两张不同颜色的 RGBA8 AHB，接收端按 Choreographer 轮流提交同两块只读缓冲到 SurfaceControl。60 秒提交 7,200 次，7,200 个呈现回调均获得有效且互异的 present fence 信号时间戳。59.9917 秒平均 120.00 FPS，最低滚动 5 秒 119.8 FPS，帧间隔 P95 8.366 ms，最长 10.617 ms。此测试未逐帧重新渲染，未验证 Venus 吞吐。窗口已关闭，临时设置已恢复。
- 现有 Venus 缓存读回路径，3408×2272 FIFO、120 Hz。69.57 秒实际呈现 3,000 帧，平均 43.12 FPS，最低滚动 5 秒 39.4 FPS，后半最低 39.8 FPS，P95 帧间隔 25.03 ms。日志确认 Mali Venus，Android 合成统计 zero-copy=0。后八个 CPU 样本均值（单核 100%）为 ASL 15.8%、Gamescope 21.4%、vkcube 26.0%、主 virgl 渲染服务 28.5%、第二渲染服务 4.9%、两个 vtest 子进程共 7.5%，合计约 104%。启动期主 vkr-ring 线程曾占满一核。中后段主应用、Gamescope、vkcube 和两个 virgl 渲染服务 PSS 快照合计约 1.13 GiB。GPU usage sysfs 对 shell 拒绝访问。窗口已关闭并恢复刷新率。
- 真机 A/B/A 动态复用。两块 3408×2272 AHB 先显示洋红和青色，生产者收到 A 的显示释放回执后，重新导入同一分配，从 FOREIGN 队列族取回并用 Mali 重绘为黄色，再交回 FOREIGN。第三次仅跨进程发送新的 acquire fence，接收端复用首次收到的 AHB。真机截图中心 RGB 255/255/84，确认显示了重绘内容。释放回执仍为已释放分支（FD -1）。此项未接 Venus、未做长跑，窗口已关闭。
- 真机动态重绘探针使用两个 3408×2272 RGBA8 AHB，Mali 每帧写入不同颜色并导出 acquire fence，生产端收到并等待旧缓冲的 release fence 后再复用。两轮 30.03 秒均提交并实际呈现 1,803 帧，1,802 次获得有效 release FD。先测 present fence 再回传 release 与反向顺序的均值均约 60 FPS，最低滚动 5 秒 59.8 FPS，P95 约 16.70 ms，面板是 120 Hz。接收端约 10–15% CPU，生产端约 2–4%，单核为 100%，短采样且不含系统合成。两进程 PSS 快照合计约 152 MiB。串行双缓冲探针，未接 Venus。测试窗口和临时显示设置已清理。

## Venus Wayland 直连降低 CPU

- Native Mali-G2-Ultra-NX MC16 真机查询确认 RGBA8 和 BGRA8 支持线性 DRM modifier 的 DMA-BUF 颜色附件和采样，两者均是仅导入（0x4）。另实际从 system-uncached DMA heap 分配 30,971,904 字节，导入 3408×2272 BGRA8 图像（可用内存类型 0x1000），提交 Vulkan 清屏并取得正常 signal 的 sync_file。此与先前最优平铺格式查询失败并不矛盾。
- 临时对普通 run 会话里的原生 Wayland 客户端设置 WAYLAND_DISPLAY=wayland-0、去掉 MESA_VK_WSI_DEBUG=sw 与 ENABLE_GAMESCOPE_WSI，并设置 DISABLE_GAMESCOPE_WSI=1。vkcube --wsi wayland 通过 Venus 渲染，直接提交线性 XR24 DMA-BUF 给 ASL 的 Wayland 合成器。协议跟踪证明四个 3408×2272 的 DMA-BUF wl_buffer 反复提交、释放。ASL 导入并在宿主 GPU 上复制到显示层缓冲（全链路 zero-copy 计数为 0）。正常立方体截图已留存。
- 首次短等就绪超时。随后两次跑通长跑，带完整 Wayland 跟踪 69.90 秒、8,302 帧、118.77 FPS。关详细日志 69.76 秒、8,279 帧、118.68 FPS。两次最低滚动 5 秒均 118.0 FPS，P95 8.37 ms。无日志版后八个进程 CPU 样本合计 82.4% 单核，主要为 ASL 40.9%、vkcube 12.7%、主 Venus 渲染服务 15.5%、对应 vtest 8.5%、空闲 Gamescope 3.6%。对照现有嵌套路径 43.12 FPS / 104% 单核，按全程平均上屏 FPS 归一化约 24.1 降至 6.9 CPU ms/帧。启动实验已结束，窗口关闭，临时设置已恢复。该直连以本轮临时启动参数启用，应用默认启动未切换。

### 里程碑复测配方与原始数据

使用 dev.asl.app 0.7.11、DroidDeck 基线 c6169cb、Ubuntu ubuntu-r1-rc6、已集成兼容缓存内存类型选择修复的 Mesa Venus 26.2.5 / virglrenderer 1.3.0。平板面板设置 120 Hz，ASL 会话分辨率选「屏幕」，启动后确认 ASL 输出 3408×2272、Mali-G2-Ultra-NX MC16 及 FIFO。两项测试各采约 70 秒，CPU 对照关闭详细协议和逐帧日志。

从项目根目录用 PowerShell 启动。每次只运行一项，采样后停止该会话。

```powershell
$env:DROIDDECK_PACKAGE = 'dev.asl.app'

# Gamescope 缓存读回基线
py tools/droiddeckctl run /usr/bin/vkcube --wsi xcb --width 3408 --height 2272 --present_mode 2 --c 15000

# 原生 Wayland 客户端直连 ASL，按单次命令传入环境变量
py tools/droiddeckctl run /bin/sh -c 'exec env -u MESA_VK_WSI_DEBUG -u ENABLE_GAMESCOPE_WSI DISABLE_GAMESCOPE_WSI=1 WAYLAND_DISPLAY=wayland-0 /usr/bin/vkcube --wsi wayland --width 3408 --height 2272 --present_mode 2 --c 15000'
```

- 帧率取 SurfaceFlinger 的 droiddeck_wayland_game 图层在 `dumpsys SurfaceFlinger --latency` 中的第二列实际上屏时间戳。间隔约 400 ms 轮询并汇总，过滤 0 和未完成标记，再去重排序。最低滚动 5 秒按完整 5 秒窗口计，P95 按相邻上屏间隔计。原始数据：[Gamescope 呈现时间戳](testing/venus-wayland-2026-11-29/gamescope-present-ns.txt) · [直连呈现时间戳](testing/venus-wayland-2026-11-29/direct-present-ns.txt)。
- CPU 对 ASL、Gamescope、vkcube 和 virgl/vtest 进程用 Android `top -b -n 15 -d 4` 采样，每个 PID 取后八次平均再求和，单核满载记作 100%。每帧 CPU 开销用该稳态总占用除以全程平均实际上屏帧率估算。原始数据为 PID 和 CPU 百分比逐行对，保留采样顺序：[Gamescope CPU](testing/venus-wayland-2026-11-29/gamescope-cpu.txt) · [直连 CPU](testing/venus-wayland-2026-11-29/direct-cpu.txt)。
- 直连路径的识别依据是 ASL 日志显示导入 3408×2272、XR24、linear 的 DMA-BUF。最终显示层仍用宿主 GPU 合成一次。按上述条件复跑后，与里程碑表对照，同时检查实际缓冲格式、首帧、画面和应用退出。
- CPU 进程对应（Gamescope 基线 → 直连）：ASL 主进程 15823 → 15823，Gamescope 16037 → 23349，vkcube 16236 → 23558，Gamescope 的 virgl 渲染服务 16160 → 23475，vkcube 的 virgl 渲染服务 16238 → 23562。两份原始数据记录的其余 PID 是 vtest 和会话管理进程。文档里的总平均 FPS 用首个采样基准时间到最后一帧计算；留档的时间戳从基准后的第一帧开始，直接用首末时间戳重算时按帧间隔数计算。

### 2026-11-30 · Separate the Gamescope and imported Vulkan ICDs

[Rock 5B Manet integration](https://raw.githubusercontent.com/DsoTsin/mesa-manet/manet-v15-magni-g2-ultra-nx/docs/drivers/manet-packaging.md) selects the driver with a standard Vulkan ICD manifest. On the Xiaomi tablet, the imported Manet ICD selected Mali, but nested Gamescope failed to create a Wayland surface because its Vulkan instance lacked VK_KHR_wayland_surface. The tablet exposes Mali kbase and has no usable DRM render node.

When a Linux ICD is selected on this type of host, ASL starts Venus for Gamescope and uses the imported manifest in the application process. Both use the standard Vulkan loader environment. The device permissions were unchanged.

Debug APK device check at 1280×720 used the same direct Wayland vkcube command with the formal session preferences and no command-line ICD override. Sessions 53, 54 and 56 switched Manet → Venus → Manet. Session 53 imported the app's XR24 DMA-BUF and completed 1200 frames. Session 54 selected Virtio-GPU Venus and completed 600 frames. Session 55 also initialized Gamescope after switching back to Manet, but the XCB probe aborted during swapchain creation. Xwayland Vulkan remains a separate compatibility issue.

### 2026-11-30 · Native XCB WSI with an imported ICD

Manet XCB failed at vkCreateSwapchainKHR with the Gamescope WSI layer enabled (session 55). Disabling only that layer made the same probe complete on Manet (session 57). This isolates the failure to the Gamescope WSI path. The exact internal call returning the failure was not captured.

When Gamescope and the imported Vulkan driver use separate ICDs, the session now disables the Gamescope WSI layer for the client after selecting its ICD. The client uses the driver's standard XCB or Wayland WSI. Venus sessions keep the existing WSI behavior.

Xiaomi tablet, 1280×720, rebuilt and installed APK. Manet XCB completed 1200 frames in session 58, and Gamescope presented XR24 DMA-BUFs to ASL. Manet Wayland completed 600 frames in session 59, and ASL imported the app's XR24 DMA-BUFs. Venus XCB completed 600 frames in session 60 with a Gamescope WSI swapchain. XCB validation does not establish direct DMA-BUF presentation from the client to Xwayland.

### 2026-11-30 · Manet 和 Venus 的原生分辨率 X11 / Wayland 对照

平板的嵌套 Xwayland 通过 xdpyinfo 公布 MIT-SHM 和 Present，没有 DRI3。会话 62 的 Xwayland 日志报告 GBM Wayland 接口不可用，glamor 回退到软件呈现。同一配置下的 Manet XCB 因此走复制呈现，应用没有通过 DRI3 传 DMA-BUF 给 Xwayland。临时的 libxcb 调用探针使客户进程退出，未获得逐请求数据，不能进一步区分 MIT-SHM 与普通 PutImage。ASL 收到的 X11 路径 XR24 DMA-BUF 来自 Gamescope 输出。

同一 APK、同一 vkcube、3408×2272、FIFO，每组 2400 帧。会话 65–68 分别为下表四组，均正常退出。XCB 使用会话默认 WSI，Wayland 直连 ASL 的 wayland-0，Venus 直连对照临时去掉软件 WSI 标志。两组 Wayland 均在 ASL 日志确认由 vkcube 直接提交 3408×2272 XR24 DMA-BUF，ASL 再复制到屏幕交换链。

| 路径 | vkcube FPS | SurfaceFlinger 呈现/秒 | 最低 5 秒呈现/秒 | 进程组 CPU | vkcube / Xwayland CPU |
|---|---:|---:|---:|---:|---:|
| Manet XCB | 23.53 | 47.12 | 43.2 | 230.0% | 84.5% / 50.8% |
| Manet Wayland | 119.47 | 119.55 | 118.2 | 72.9% | 3.2% / 2.0% |
| Venus XCB | 41.34 | 41.46 | 36.4 | 130.8% | 27.1% / 1.5% |
| Venus Wayland | 119.03 | 119.50 | 118.6 | 117.0% | 9.7% / 1.4% |

应用 FPS 用固定帧数除以应用进程用时。SurfaceFlinger 用第二列呈现时间戳去重，仍可能重复呈现同一应用画面，尤其是 Manet XCB。CPU 为 ASL、vkcube、Gamescope、Xwayland、该会话的 virgl 和 vtest 进程加总，单核满载记作 100%，不包含整个系统。Manet 的 CPU 样本来自同尺寸补测会话 69、70，分别选用 6、13 个窗口，Venus 取各原会话 22、7 个窗口。保留系统自适应刷新，Manet XCB 期间 Gamescope 有 48/120 Hz 切换。测试窗口关闭，ASL 恢复原有自动驱动与显示配置。无应用专用补丁或系统权限改动。

### 2026-11-30 · Tiny Container 和 ASL 的 X11 对照

小米平板安装官方 Tiny Container v4.2.2 XFCE（Debian 13 / PRoot），从默认 AVNC 切到内置 Termux:X11。默认 1704×1136，公布 DRI3、MIT-SHM、Present。原装 Vulkan 在本机无法枚举 GPU，Firefox 的 GL 退到 llvmpipe。旁加载 Debian Lavapipe 可枚举 CPU 设备，FIFO vkcube 240 帧在 30 秒内未完成。

用临时 ICD 清单给 Tiny 加载与 ASL 相同的 Manet a2a7103fc7，1704×1136 FIFO vkcube 两次分别完成 240 帧 / 5.003 秒、720 帧 / 11.755 秒（48.0 / 61.3 应用 FPS）。诊断探针截获 DRI3 PixmapFromBuffers（opcode 7）传递 /dmabuf:，FenceFromFD 传递 xshmfence，同一次探针正常退出。证实应用到 X11 服务器走 DMA-BUF；未验证后续提交是否零拷贝。Tiny 的 SurfaceFlinger 图层没有返回可用时间戳。

ASL Manet XCB 同尺寸两次分别完成 240 帧 / 1.857 秒、1440 帧 / 10.446 秒（129.2 / 137.8 应用 FPS），后一次 SurfaceFlinger 呈现 119.62 次/秒。应用完成速率和显示呈现速率分别统计，不能按两者差值计算掉帧。3408×2272 的 ASL Manet XCB 直接截获普通 PutImage，每帧 3408×1230（16,767,360 字节）加 3408×1042（14,204,544 字节），单帧 30,971,904 字节，按 23.53 应用 FPS 约 0.73 GB/s 像素请求载荷。这是无 DRI3 的本机 Xwayland 路径，直连 Wayland 不需要这次像素传输。

相同 1920×1080、60 FPS 本地视频、各约 30 秒、两边输出缓冲均为 1704×1136。Tiny 原装 Firefox ESR 140 的 WebGL 报 llvmpipe，735 次视频帧回调，浏览器报告 1801 帧和 4 掉帧。ASL 选择 Manet 的 Firefox 161 的 WebGL 报 Mali-G51 or similar，745 次回调，浏览器报告 1800 帧和 0 掉帧。不同浏览器版本、网页 CSS 尺寸不同，约 24.5 / 24.8 回调每秒也不是 Android 实际视频上屏统计。未验证两端的硬解和 WebRender 状态。

Tiny 默认图形栈未体现性能优势，暂不作为运行时替换候选。其 Termux:X11 DRI3 导入路径可作为 ASL X11 改进参考。测试后关闭两边窗口，恢复 ASL 自动配置并撤销 Tiny 临时通知授权。

## 重建前的验证与迁移约定

现有 ASL Native 以 DroidDeck 为基线，用于验证图形栈、独立窗口和与 Android 的集成，为未来很可能重建的 ASL 提供实现依据。重建时先查本页的真机记录及现有代码，移植已经实现、符合新架构的功能和通用修复，保留验收方法与上游来源。仅在底层接口确实不同或原实现未通过验收时重写对应部分。

- DroidDeck 基线与 ASL Native 实现：以本仓库的上游提交和当前代码为入口。Manet ICD 导入见 LinuxVulkanDriverManager，合成器与应用 ICD 分离见 SessionService、VenusComponent，客户端标准 WSI 选择见 droiddeck-session。复用时保留 Wayland 与 X11 的验证矩阵。
- 既有 Debian + AVF 版：先核对 E:/ALR 的 docs/runtime-api.md、docs/application-windows-validation.md、docs/display-validation.md、docs/device-integration-plan.md 和 docs/device-validation.md，再从对应代码迁移已实现功能。跨底层复用公开 API、UI 和验收用例，分别核对运行时实现的依赖。
- Tiny Container 作为 X11 前端参考。已验证其 Termux:X11 能收 Manet 的 DRI3 DMA-BUF，可用作功能对照。

### 2026-11-30 · 标准 DRI3 的阻断位置

平板正式会话中，外层 ASL wayland-0 公布 zwp_linux_dmabuf_v1 v4。Gamescope 内层 gamescope-0 公布 wl_shm，没有公布 zwp_linux_dmabuf_v1 或 wl_drm。日志显示 wlroots 拿不到 DRM FD，Xwayland 报 GBM Wayland 接口不可用，X11 公布 MIT-SHM 和 Present，没有 DRI3。当前 ASL 内层 X11 路径无法使用标准 DRI3 导入 Manet 的 DMA-BUF，详情与已验证的 PutImage 路径见上一节。

重建或后续原型的验证条件：Xwayland 实际公布 DRI3，捕获 Manet 的 PixmapFromBuffers 和 DMA-BUF FD，然后确认服务端导入、同步及同尺寸实际上屏帧率。外层 Wayland 已有的 DMA-BUF 能力可以复用。无需为单个应用加规则或放宽设备权限。

### 2026-11-30 · 直接连接外层 ASL Wayland 的 Xwayland 探针

正式 Manet 会话 79 内临时启动独立 Xwayland :93，直接连接 ASL 的 wayland-0，解除进程级 XWAYLAND_NO_GLAMOR（如有）。外层公布 linux-dmabuf v4；Xwayland 在 feedback 的 main_device 和 tranche_target_device 上均无法取得 DRM 设备，随后明确报 No main linux-dmabuf device advertised by compositor 和 EGL setup failed, disabling glamor。:93 的 xdpyinfo 只有 MIT-SHM 和 Present，没有 DRI3。标准路径在服务器公告 DRI3 前失败，未进入 PixmapFromBuffers 或首帧呈现。测试进程已退出，自动模式已恢复，系统权限未改。

Termux:X11 上游 lorie/InitOutput.c 的 loriePixmapFromFds 提供另一种可参考的实现：标准 DRI3 请求接收单 FD 线性缓冲，按宽高、stride 和 offset 封装为服务端 pixmap。这个分支与其 Android 专用 AHardwareBuffer socket modifier 各自独立。现有 Tiny Container 已验证 Manet 通过标准 DRI3 发送 DMA-BUF。迁移原型可复用 ASL 的 Android 端 DMA-BUF 导入能力，验证 pixmap 生命周期、同步和显示；Tiny 的测试未证明服务端到屏幕零拷贝。

### 标准 DRI3 已知图案探针

可复用源码为 [x11_dri3_pattern_probe.c](../tools/tests/x11_dri3_pattern_probe.c)。在 ARM64 Linux 会话用 gcc 编译，链接 -lxcb -lxcb-dri3。探针分配 DMA heap 缓冲，写入 256×128 双色图案，做 DMA_BUF_IOCTL_SYNC，再以标准 PixmapFromBuffers 导入单 FD、线性、1024 字节 stride 的 pixmap。用 XGetImage 对全部 32768 像素验收。

同一平板同一二进制，Tiny Container 内置 Termux:X11 返回 ff0040 和 20e0ff，mismatches=0。ASL 内层 Xwayland（会话 81）返回 DRI3 unavailable，退出码 2。此项验证的是 X 服务器 pixmap 的实际内容。Android 上屏、连续 GPU 呈现与释放时序仍需在迁移原型中独立验收。

### ASL 直连 Wayland 的双色 DMA-BUF 首帧

会话 82 复用 DRI3 探针的 DMA heap 双色图案，向 ASL 外层 Wayland 直接提交单 FD、256×128、线性 XR24 缓冲。收到 Wayland frame callback。ASL 日志确认导入该缓冲并复制到独立 SurfaceControl 显示层。安卓截图左右中心 RGB 为 234/51/71 和 106/221/251，确认图案与左右布局。截图像素与缓冲原值有显示转换差异，未做颜色标定。

[Wayland 探针](../tools/tests/wayland_dmabuf_pattern_probe.c) 使用仓库 app/src/main/cpp/waylandcomp/generated 下的 linux-dmabuf-v1、xdg-shell 客户端头和协议 C 文件。ARM64 Linux 中以 gcc 编译探针和两个协议 C 文件，添加生成目录的 -I 参数并链接 -lwayland-client，在 WAYLAND_DISPLAY=wayland-0 下运行。此结果验收的是 ASL 显示端。ASL 尚缺将 X11 PixmapFromBuffers 的服务端缓冲交给该显示端的桥，连续帧与释放时序尚未验收。

### 2026-11-30 · Xwayland 标准 DRI3 导入原型

基于上游 X.Org Xwayland 24.1.10，在平板单独编译，启用 glamor 和 DRI3 构建选项。补丁目录 tools/xwayland/patches。0001 的 ASL_XWAYLAND_LINEAR_DRI3=1 仅在无 glamor 且父 Wayland 公布 DMA-BUF 时启用，注册单 FD 线性 XR24/AR24 导入。原型复用 Xwayland 的 pixmap 生命周期与 wl_buffer.release，并直连 ASL 外层 wayland-0。系统 Xwayland 二进制未替换。

会话 92 以标准 DRI3 导入 256×128 双色图案，GetImage 读回 32768 像素全部匹配，X11 Present 无错误，Android 截图抓到两个色块。Manet 交换链发来的布局标记为 DRM_FORMAT_MOD_INVALID，严格路径会拒绝。0002 仅供受控对照，通过 ASL_XWAYLAND_TEST_LEGACY_LINEAR 临时按线性导入。通用实现需要客户端明确协商线性布局或提供可验证的布局，不能把未知布局默认为线性。

3408×2272 FIFO。会话 97 的窗口未与根窗口对齐，创建了三个导入的 DMA-BUF wl_buffer，实际提交仍为别的共享内存缓冲。会话 98 通过普通 X11 ConfigureWindow 将等尺寸测试窗口对齐到原点，三个导入的 wl_buffer 各约 198 次提交及释放，ASL 确认直接收到 XR24 DMA-BUF，再以 GPU 复制到 Android 显示交换链。该原型是独立的 rootful Xwayland 测试窗，尚未接入产品的逐应用窗口映射。

会话 99 同一对齐路径无逐帧跟踪，1800 帧用时 30.131 秒，应用 59.7 FPS，ASL 合成器稳态 10 秒记录 60.0 次呈现/秒。SurfaceFlinger 外部时间戳未采到可用序列。21 个 top 样本，相关进程组 CPU 合计 54.0%（单核满载 100%），其中 Xwayland 原型 1.3%、vkcube 2.7%、ASL 9.9%、virgl render server 33.1%。历史 3408×2272 PutImage 会话为 23.5 应用 FPS、SurfaceFlinger 47.1 次/秒（包含重复画面）、约 230% CPU。呈现计数口径与会话结构不同，应用吞吐和 CPU 只作为原型对照。测试窗口已关闭，显示配置已恢复，未改 Android 系统权限。

### 2026-11-30 · DRI3 1.2 线性协商与独立 X11 窗口

迁移以 X.Org Xwayland 24.1.10 为基线，按顺序应用 tools/xwayland/patches 的 0001、0003、0004。0002 只为保留此前隐式线性对照，可跳过。Xwayland 的 DRI3 QueryVersion 要求导入、导出及 modifier 回调均存在才能报告 1.2。0003 保留已导入线性 pixmap 的 FD，导出时复制 FD，最后一个 pixmap 引用释放时关闭。原装 Manet a2a7103fc7 在禁用旧布局假设和私有 raw 模式后协商成功，1280×720 与 3408×2272 的交换链均按 modifier=0 导入。

0004 为隔离 rootless Xwayland 添加 xdg-toplevel 角色，沿用 ASL 现有合成器入口。测试启动方式为 WAYLAND_DISPLAY=wayland-0 ASL_XWAYLAND_LINEAR_DRI3=1 ASL_XWAYLAND_ROOTLESS_XDG=1 Xwayland :93 -rootless -noreset -nolisten tcp，使用测试环境本地 X11 连接。用 tools/xwayland/x11-redirect-probe.c（链接 -lX11 -l:libXcomposite.so.1）在同一 DISPLAY 做 Composite 重定向，然后以 Manet ICD 启动通用 X11 客户端。Xwayland 的初次 configure 走异步回调。正式会话的 Xwayland 未被替换。原型为每个重定向的顶层窗口创建 Wayland surface，当前使用通用 Xwayland 标题。应用元数据、各窗口关闭与调整尺寸、菜单和 Android 独立任务生命周期留待正式接入与真实软件回归。

会话 104，3408×2272 FIFO，无 ConfigureWindow 对齐操作。协议日志确认三张 Manet 线性 XR24 缓冲各约 79–80 次 attach，并收到相应 release。ASL 直接导入这三张缓冲，再用 GPU 复制到 Android 显示交换链。会话 106 真机截图确认立方体正确显示，未观察到之前偏离根窗口原点导致的黑边。

会话 105 关闭逐帧日志，完成 3600 帧 / 60.124 秒，应用 59.88 FPS；ASL 合成器五个完整的 10 秒窗口皆为 600 次呈现。CPU 按单核满载 100%，29 组采样合计 36.87%，其中 vkcube 2.97%、原型 Xwayland 1.45%、ASL 10.00%、Gamescope 3.00%、virgl render server 17.07%、vtest 1.10%、原内层 Xwayland 1.28%。历史 3408×2272 的 PutImage 对照为 23.53 应用 FPS、230% CPU，原型实测 CPU 还有会话结构差异。SurfaceFlinger 的 latency 时间戳在本机保持旧值，补测会话 106 的 TimeStats 记录窗口层 762 帧、0 掉帧，呈现间隔均落在无效的 0 ms 桶。不能用这些数据独立计算面板实际 FPS 或最低 5 秒帧率。

后续用真实应用覆盖 Vulkan X11（如 vkmark）、OpenGL X11（如 glmark2）及 Firefox 1080p60，逐项核对实际后端、呈现方式、窗口关闭及缩放。真实软件的结果不可由 vkcube 推断。

### 独立应用入口与 X11 应用回归（2026-11-30）

正式 `run` 入口由 `droiddeck-session` 调用 `droiddeck-asl-x11-session`。启用条件是当前会话选中了独立的合成器 Vulkan 驱动，并且运行时安装了 `/opt/asl-x11/Xwayland` 与 `/opt/asl-x11/redirect`。脚本由 APK 的 SessionFiles 解包。本轮仍需从前节 Xwayland 24.1.10 补丁 0001、0003、0004 和 redirect probe 构建并暂存两个二进制，尚未接入发行包。脚本使用私有 :93、Xauthority 和 Composite 重定向，等待服务器和重定向就绪才执行原会话入口。原生 Wayland 应用继续使用 ASL 的 Wayland socket。X11 调试客户端现在会在连接时提交对应的 MIT-MAGIC-COOKIE-1。

小米平板输出设为 1704×1136，设备会话显示 120 Hz，应用缓冲尺寸随程序而变。CPU 以单核满载为 100%，合计包括应用全部可识别子进程、Xwayland 和 ASL。浏览器都明确选择 X11 作为对照，使用同一段 1920×1080、60 FPS 视频。合成器计数统计 Android 呈现调用，SurfaceFlinger 在本机返回的时间戳未更新，面板实测 FPS 和最低 5 秒 FPS 未确认。

| 会话 | 客户端与缓冲路径 | ASL 合成器呈现 | 采样 CPU |
| --- | --- | --- | --- |
| 112 | vkmark XCB，Manet Mali-G2-Ultra，线性 XR24 DMA-BUF | MAILBOX 段受启动与退出影响，应用分数 7529 是提交速率 | 169.8% |
| 113 | glmark2 GLX，Zink → Manet Mali，线性 XR24 DMA-BUF | 完整 10 秒 60.0 FPS | 25.5% |
| 114 | Firefox X11，WebGL 暴露 Mali；浏览器窗口为共享内存，无 GPU 窗口缓冲导入 | 完整 10 秒 59.0 FPS，30 秒内视频帧回调约 24.8 次/秒 | 212.8% |
| 115 | Chrome X11，ANGLE → Zink → Manet Mali，线性 XR24 DMA-BUF | 完整 10 秒区间 59.5–60.0 FPS，视频帧回调约 59.6 次/秒，浏览器报掉 7 帧 | 140.9% |

浏览器结果没有证明硬件视频解码或 Firefox WebRender 的实际后端。测试环境原有的 Chrome 启动包装器带有 --no-sandbox，本轮没有新增浏览器专用分支。会话 117 中 Chrome 主窗口成功显示，但初始 1050×1116 缓冲未填满 ASL 窗口。交互过程中合成器收到第二张 436×820 顶层窗口缓冲。当前 Xwayland 原型还缺少标准 XWM 的窗口归属和菜单角色，日志不足以判定菜单正确贴合锚点。Android 壳到 X11 客户端的单窗口关闭和缩放也未通过验收。调试客户端仍有 X socket 找不到的日志，需要单独核对 socket 路径。可复用的目前是线性缓冲协商、导入和正式会话分流，窗口生命周期仍待补齐。

会话 118 用 vkmark --winsys xcb --present-mode fifo --size 1704x1136 --benchmark cube:duration=22 复测。应用 60 FPS、16.667 ms，完整 10 秒内 ASL 呈现 599 帧。进入稳态后的短采样中，vkmark 约 2–3%、Xwayland 约 1–2%，已捕获的 ASL 样本约 10.5–12%。测试结束后关闭会话并恢复平板原有 GPU 和分辨率设置。

### X11 顶层事件与帧率复核（2026-11-30）

在 0004 之后应用 `tools/xwayland/patches/0005-rootless-toplevel-events.patch`。Xwayland 将非零的 xdg-toplevel 建议尺寸传给 X11 顶层窗口，并在收到关闭请求时优先发 ICCCM WM_DELETE_WINDOW。无该协议时仅销毁对应窗口。override-redirect 窗口跳过这两项处理。补丁在平板的应用私有 Ubuntu 环境通过 Ninja 重编译，替换 /opt/asl-x11/Xwayland。会话 119 的 Chrome 主缓冲变为 1704×1136，ASL 仍导入线性 XR24 DMA-BUF，确认初始尺寸下发且 DRI3 路径保留。Firefox 在会话 120 复启。动态自由窗口缩放和宿主单窗口关闭仍需正式验收，当前 Android 合成器没有 xdg_toplevel_send_close 调用方。现有 xdg_popup handler 建立资源后立即发 popup_done，原型仍把菜单当顶层；Chrome 菜单测试出现第二个 436×820 surface，原位弹出未通过验收。重建应补齐 XWM 和合成器的 popup 归属、定位和输入，再接 Android 单窗口关闭。

当前源码对输出刷新率的 60 Hz 是初始化值，可由 Android 更新。会话 119 运行时性能日志有 600 ticks / 10 秒，说明当时 ASL 收到的调度节拍约为 60 Hz，即使会话配置显示 120 Hz。尚未把分频定位到 Android 实际回调或应用调度策略，不能判定为面板或系统硬限。1080p60 视频本身也无法证明超过 60 个不同视频帧。要验证 120 FPS，应使用持续动画和 FIFO，分别记录 Android 实际回调、Xwayland Present 与面板呈现。

先前 CPU 数据为采样期间多个进程的合计，100% 是一个核心。Firefox 的 Firefox 进程合计 179.8%、Xwayland 10.2%、ASL 22.8%；Chrome 的浏览器进程合计约 115.2%、Xwayland 6.9%、ASL 18.8%。两者大头在浏览器进程，现有数据无法把视频解码、页面工作与图形线程分开。

### Android 单窗口关闭与 120 Hz 对照（2026-11-30）

Android 的普通应用会话通过 Alt+F4 请求关闭当前获得 Wayland 键盘焦点的顶层窗口。请求经 JNI 和合成器输入队列发送 xdg_toplevel.close，Xwayland 0005 负责转换到 ICCCM WM_DELETE_WINDOW。Android 返回键行为照旧。会话 122 在 Chrome 首帧后通过 Android input keycombination 57 134 发出关闭，立即回到 IDLE、无失败，早于 50 秒测试超时。此例验证单个 Chrome 窗口能关闭，多窗口互不影响仍需验证。

平板 dumpsys display 报告物理与 render 120 Hz，SurfaceFlinger 对 ASL UID 10128 列出 gameDefaultOverride=60。用临时去掉 game 分类和 game_mode_config 的 APK 覆盖安装后，UID 和该记录保持不变。会话 121 的 vkmark FIFO 动画中 ASL 仍统计 600 ticks / 10 秒。本次对照不支持把单改清单当作修复，源码已恢复原声明。未修改任何系统设置。要确定因果，需要继续区分 Choreographer 到达次数、输入管道中合并、系统 UID override 实际生效状态。该轮 vkmark 在拿到完整应用分数之前结束，仅使用中途节拍日志。

X11 菜单归属和锚点未完成，需要同时补上 XWM 的 transient / override-redirect 归属及 Android 合成器的弹出层。动态独立窗口缩放和浏览器内部解码与合成 CPU 归因也仍待测。

会话 123 使用相同 Android 快捷键，Firefox 首帧后也在 35 秒超时前回到 IDLE，无失败。会话 122 的 Chrome 合成器日志确认仍收到 1704×1136 的 XR24 线性 DMA-BUF。会话 121 的完整 10 秒窗口有 600 ticks、600 scenes、600 次合成器呈现。

### Choreographer 与合成器节拍对照

合成器 10 秒统计增加 Choreographer 到 JNI 的调用次数、队列写入失败、读出和实际派发次数。会话 124 在小米平板以 vkmark XCB FIFO 持续动画，输出 1704×1136，应用报告 60 FPS（16.667 ms）。同一会话 dumpsys display 报告 renderFrameRate 120.00001。稳定采样每 10 秒都是回调 600、失败 0、读取 600、派发 600。可排除这次实验中 ASL 输入队列丢失或合并了一半回调。约 60 Hz 在 Android Choreographer 到达 ASL 时已存在，仍需区分 Android 对该 UID 的调度策略及其余可能原因。没有修改系统权限或设备刷新率设置。

会话 125 通过 Android Ctrl+N 和连续两次 Alt+F4 对照 Chrome。第一次关闭后会话 READY，第二次后 IDLE，无错误。合成器收到第二张 1704×1136 线性 XR24 DMA-BUF，Chrome 保持 DRI3。会话 126 的 Firefox 未复现稳定的两窗口关闭序列。动态缩放及 X11 菜单归属和原位定位尚未验收。会话 127、128 尝试对同一 1080p60 文件做线程采样，未获得可核对的解码和合成分项，保留前次进程总量作为基线。
