# ASL 原生运行验证

[视频驱动验收清单与编解码格式支持情况](video-driver-checklist.md)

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

### Independent X11 tasks

The current migration supports two concurrent Android tasks with separate compositor processes and Xwayland displays :93 and :94. Both use the same Ubuntu installation and home directory. Xiaomi tablet validation opened Mousepad and xmessage, then closed xmessage while the Mousepad task remained. Native window caption sizing and popup placement are tracked separately.

- 2026-12-02，ASL 的 VA H.264 输入适配在小米平板 Ubuntu 内通过 ARM64 编译和回归。用非零偏移的 BEGIN/END 分片验证 Annex B 拼接，越界分片被拒绝并保留当前组包状态，未完成的分片不会提交，完整帧按原 PTS 提交后清空组包状态。本轮提交接口使用测试替身，浏览器 VA 驱动和 SPS/PPS 重建仍待接入。

- 2026-12-02，移植 DroidSpaces Media Decode 4524be7 的 Apache-2.0 H.264 SPS/PPS 重建及 RBSP 写入代码。平板 Ubuntu ARM64 严格编译通过，验证 854×480 High Profile 参数集的 Annex B/NAL 标头和容量不足返回。参数集目前使用 PPS ID 0，未重建自定义 scaling list，参考帧默认索引由调用侧提供；尚未接 VA 驱动，也没有用重建后的码流跑 MediaCodec。

- 2026-12-02，VA H.264 组包器可在空访问单元中写入重建的 SPS/PPS，再追加 slice。平板 Ubuntu ARM64 严格编译及组包回归通过，验证 Annex B 顺序、PPS 容量不足时保持空组包状态，以及成功提交后可以复用缓冲。回归使用测试替身，尚未验证重建码流经 MediaCodec 解码。

- 2026-12-02，小米平板用四对独立 MediaCodec 会话对照同一段 854×480 H.264 Main 视频，Android CCodec 确认实例化 c2.xring.avc.decoder。只替换 SPS/PPS 并保留原 slice 与输入 PTS。重建版每轮输出全部 125 帧，PTS 0–4.96 秒，逐个匹配输入；原流每轮输出 124 帧，缺 PTS 3.52 秒。共有 124 帧的可见 NV12 Y/UV 区域 SHA-256 逐帧一致。额外一帧没有原流硬解像素可供对照。复测脚本见 dependencies/runtime/codec/tests。浏览器 VA 驱动验收仍待完成。

- 2026-12-02，MediaCodec 桥新增 VDEC_PEEK。调用方先取得已重排输出的 PTS，再选择对应的 capture DMA-BUF 接收同一帧；flush 与销毁清除暂存输出。小米平板用重建 SPS/PPS 的 854×480 样片测试，按 PTS 选两个 DMA-BUF 槽，125 帧的 PTS 与可见 NV12 SHA-256 全部匹配此前真机结果。已恢复正式 APK。本轮验证桥接协议，尚未通过 libva 驱动导出，也未验收 Firefox 和 Chrome。

- 2026-12-02，新增 ASL H.264 libva 驱动和 DRM PRIME 2 导出。小米平板 Ubuntu ARM64 通过 libva 加载驱动，提交同一段 854×480 Main 样片的前 12 个编码包，经 vaSyncSurface 和 vaExportSurfaceHandle 导出 8 个 NV12 帧。按输入 PTS 对照此前玄戒解码结果，可见 Y/UV SHA-256 全部一致。测试用显式驱动发现夹具，默认 DRM/Wayland VADisplay 未建成，因此 Firefox/Chrome 未验收。当前驱动尚未覆盖 EOS 尾帧、全部 SPS/PPS 变体或完整 VA Image 接口。复测代码见 dependencies/runtime/codec/tests/va_h264_prime2.c。

- 2026-12-02，ASL 正式独立窗口的 Wayland 会话确认原版 libva 2.23 在 DMA-BUF feedback 的 device ID 无法解析为 DRM 节点后，vaGetDisplayWl 返回 NULL，甚至未进入 LIBVA_DRIVER_NAME 的驱动选择。新增 dependencies/patches/libva/0001-wayland-explicit-asl-driver.patch，标准后端均不可用时仅为显式选择的 asl 驱动继续创建 Wayland VA 显示。小米平板用 Meson/Ninja 编译 2.23.0，正式入口日志确认 vaInitialize 成功、加载 __vaDriverInit_1_23 并显示 ASL MediaCodec H.264。测试按会话覆盖库路径，未替换系统库，已移除临时应用入口。浏览器解码与正式服务部署未验收。

- 2026-12-02，正式 APK 集成 ARM64 MediaCodec JNI 服务、ASL VA H.264 驱动和带补丁的 libva-wayland 2.23.0。独立图形会话引用计数启停桥接，库仅在 ASL 会话内加载。小米平板上从正式应用入口调用真实 vaGetDisplayWl、vaInitialize、vaSyncSurface 和 vaExportSurfaceHandle，Android CCodec 创建 c2.xring.avc.decoder；导出的 8 帧可见 NV12 与参考逐帧一致。探针见 dependencies/runtime/codec/tests/va_h264_wayland.c。
- 同一段本地 1080p60 H.264 MP4 启动 Firefox 和 Google Chrome。Firefox 日志确认播放、输出 765 帧以上，同时 vaapitest 报 failed to open renderDeviceFD，RDD 只广播 H264 SWDEC。Chrome 的 Ozone 与 VA 后端分别报告 drmGetDevices2 无设备和没有合适 render node，未观察到两款浏览器启动新的玄戒 AVC 解码器。Chrome 画面未验收。标准 Wayland VA 驱动可用，浏览器各自的 DRM 设备前置检查仍阻止硬解。临时测试入口已移除。

- 2026-12-02，复查浏览器硬解共同前置条件。Android shell 看到 /dev/dri 下只有属主 system:system 的 DPU card0，sysfs 没有 render 节点。平板 ASL Ubuntu 普通应用身份实测 drmGetDevices2 返回 -EACCES，打开 renderD128 返回 ENOENT，打开 card0 返回 EACCES。/dev/mali0 可打开，但标准 DRM_IOCTL_VERSION 返回 EPERM，因此不能作为当前浏览器要求的 DRM render node 使用。复测源文件为 dependencies/runtime/codec/tests/drm_discovery.c。
- 标准 Wayland VA-API 和 MediaCodec 桥的先前验收有效。两款原版浏览器仍在调用 ASL VA 驱动前要求可用的 DRM render node。在当前平板和普通应用权限下，未找到可供两款浏览器共同使用的原生节点。本轮未修改 APK 或系统权限，也未实施浏览器专用适配。

### 无 DRM render node 的原版浏览器硬解评估

- DroidDeck 的 Steam Remote Play 自带 V4L2 兼容入口，通过 MediaCodec 或 Steam 的 FFmpeg 解码，再向 Vulkan 导入 dma-heap 缓冲。可复用的是解码桥，Steam 入口无法用于两个浏览器。来源 https://github.com/Droid-Deck/DroidDeck/blob/main/README.md
- DroidSpaces Media Decode 的当前驱动通过 V4L2 调用 Qualcomm 解码器，浏览器说明仍要求透传真实 DRM render node。来源 https://github.com/Re-s/droidspaces-media-decode/blob/master/README.en.md
- Tensor G1 方案在 Mesa EGL 设备属性里报告 Kbase /dev/mali0，并把该 FD 当作 VA 显示载体。参考项目记录了 Firefox 路径，未提供 Chrome 通过同一路径的验收。Kbase FD 本身不实现标准 DRM 查询，本平板探针也确认其 DRM_IOCTL_VERSION 返回 EPERM。来源 https://github.com/SaicharanKandukuri/tensor-g1-proot-gpu/blob/tensor-g1/tensor-g1/media-codec/README.md
- Chromium 上游默认 VA 路径通过 libdrm 枚举 render node，再调用 vaGetDisplayDRM。常规 render-node override 仍检查 drmGetVersion。平板已装 Chrome 二进制包含 hardware-video-device-path 与 render-node-override 字符串，上游前者可强制采用指定 FD，但依然要经过 DRM VA 显示初始化，且属于 Chrome 专用启动配置。Firefox 使用自己的设备探测和 vaapitest。来源 https://raw.githubusercontent.com/chromium/chromium/main/media/gpu/vaapi/vaapi_wrapper.cc 和 https://sources.debian.org/src/firefox-esr/153.7.0esr-1/widget/gtk/vaapitest/vaapitest.cpp
- 在不改权限、保持两个原版浏览器、遵循标准 Linux 设备行为的条件下，没有找到符合要求的共同接入方案。本轮没有新装包或重复回放已明确卡在设备发现的样片。

- Tensor G1 对照：小米平板临时 libva-drm 接受明确选择 asl 驱动时的真实 /dev/mali0 FD，未注册 DRM 节点。标准 libdrm 节点类型仍为 -1，临时库的 vaGetDisplayDRM 返回有效显示。相同 1080p60 H.264 视频中，Firefox 临时指定 MOZ_DRM_DEVICE 后仍记录 IsHardwareAccelerated=false。Chrome 临时使用原生 hardware-video-device-path 参数后成功加载 ASL VA 驱动，最初拒绝缺少分辨率上限的 H.264 profile。补齐通用 VA 分辨率能力并重编后，该错误消失，但没有新的 c2.xring.avc.decoder 实例，浏览器硬解未通过。临时 DRM 库及浏览器参数没有打进 APK。

- 2026-12-03，Chrome 以临时 Mali FD 载体播放同一 1080p60 H.264 样片，libva trace 确认 H.264 配置创建及 NV12、16–4096 分辨率能力查询成功，随后 vaTerminate；播放期间没有 vaCreateContext 和 vaBeginPicture。媒体能力报告 supported=true、powerEfficient=false，前约 8 秒 481 帧计入统计、225 帧掉帧。临时启用 Linux GL 视频解码特性做对照，GPU 进程仍有 EGL_NOT_INITIALIZED 并退出，VA 调用仍停在能力探测，前约 8 秒 484 帧计入统计、252 帧掉帧。没有观察到新的 c2.xring.avc.decoder 实例。证据定位到 Chrome 播放管线选择前，尚未证明 EGL 失败是唯一原因。没有部署浏览器专用逻辑；临时入口已清理。
 - 2026-12-03，保留会话 Mesa 路径后，换用 Chrome 临时 ANGLE Vulkan 与 Xwayland 对照使 Chrome 创建 VA 解码上下文并实际启动 c2.xring.avc.decoder。先修复 VA 表面拒绝标准 DECODER usage hint 的问题并复测。Chrome 现在能分配表面，但在任何 vaBeginPicture 之前对空闲表面执行 vaSyncSurface，驱动因表面仅在 BeginPicture 才绑定缓冲而返回 INVALID_SURFACE。尚无硬解画面通过。Wayland Vulkan 对照另有 Skia Vulkan surface 创建失败。

- VA 表面现在在分配时拥有 DMA-BUF，空闲表面能提前同步与导出，提交时同一 DMA-BUF 注册给 MediaCodec。更新 APK 已安装。Chrome 临时 Xwayland/Vulkan 对照成功同步和导出空闲表面，启动玄戒组件，但跟踪没有 vaBeginPicture，播放仍未验证为硬解。该会话仍报告 DRI3 不可用。

- 2026-12-03：VA trace 显示 Chrome GPU 进程在首个 vaRenderPicture 调用前崩溃。补入 VA BufferInfo 后，跟踪经过首帧提交；随后修复仍有待处理帧的表面复用，以及解码捕获槽与 VA 表面池数量不一致。新版 APK 已装机。临时 Tensor G1 FD 载体 + Chrome Xwayland/Vulkan 对照启动 c2.xring.avc.decoder，跟踪记录 975 条 vaEndPicture，页面约 7.92 秒时统计 481 帧、215 掉帧。已确认该对照经过持续 VA 提交，但尚未核验浏览器画面像素或 Firefox 硬解。临时入口已清理。

- Chrome 同一 1080p60 样片做 Xwayland/Vulkan 玄戒与禁用硬解对照。回环 HTTP 页面按 requestVideoFrameCallback 读取 32×18 RGB，硬解会话与软件会话各得到 8 张不同画面，约 8 秒分别呈现 283 与 273 帧，VA trace 对照为 1199 与 0 条 vaEndPicture 记录。采样 PTS 差 0–50 ms，RGB MAE 为 4.14–16.87，恰好同 PTS 的 5 秒样本为 6.47。浏览器有持续变化的非黑画面，但该像素误差和 Android 实际显示输出仍未完全核验，不能据此确认颜色正确。Firefox 本轮未复测。

- 2026-12-03：直接读取 1080p60 MP4 的 avcC，原始 PPS ID/SPS ID 均为 0，L0/L1 默认参考索引减一均为 0。按每帧引用数重发 PPS 的试验能编译并播放，但原始样片没有证据支持此前的默认值错误，因此撤回实验改动。Chrome RGB 差异仍需进一步隔离。
- 小米平板从当前原版 Firefox 安装执行 gfxtest vaapi -d /dev/mali0，临时库选择 ASL 驱动，返回 VAAPI_SUPPORTED TRUE、VAAPI_HWCODECS 16。此结果证明 Firefox 自带探针接受该 VA 显示载体。完整 Firefox 会话仍需通过 EGL 设备发现把同一个 FD 路径传给探针，再验证实际硬解。正式 APK 和浏览器未改动。

- 2026-12-03：Firefox 161 在小米平板用临时 Mesa EGL variant 报告 /dev/mali0 载体，正式浏览器二进制及沙箱设置未修改。gfxtest 返回路径后 vaapitest 识别 H.264 HWDEC，RDD 记录 IsHardwareAccelerated=true、VAAPI_VLD 和实际 VA-API DMA-BUF，Android CCodec 创建 c2.xring.avc.decoder。回环 HTTP 的同一 1080p60 文件用 requestVideoFrameCallback 记录不同且非黑的 RGB 帧，前三秒分别呈现 62、122、182 帧。临时 Mesa 变体和载体库未进入产品 APK。颜色精确对照与正式零参数入口仍未通过验收。

- 2026-12-03：Firefox 1080p60 同一文件用临时硬解、软件解码配置和相同 32×18 浏览器像素读取路径做逐 PTS 对照。日志分别确认 IsHardwareAccelerated=true/false。1–6 秒采集硬解 18 个样本、软件 124 个样本，其中 9 个 PTS 完全相同。匹配样本 RGB MAE 中位数 3.16/255，范围 0.66–5.54/255。逐帧 Canvas 采集增加额外负载，采样数不可与无采集呈现帧率直接比较。结果支持两条路径呈现同一内容，仍需原始 NV12 或 Android 上屏对照才能归因剩余颜色差异。

- Firefox 同 PTS RGB 差异进一步核查：9 组中 3 组 MAE 约 0.66–0.68/255，且三通道均值差约 0–0.17；其余差异集中在不同的行，峰值行 MAE 约 11.56–18.45/255，没有固定色偏或固定位置横带的证据。与 ±100 ms 内邻帧对照，6 组仍在同 PTS 最接近，另 3 组用约 +33 ms 的软件邻帧只能部分降低差异。MediaCodec 对该片报告 1920×1088、stride 1920、rows 1088、半平面。实际 Firefox VA trace 显示先导出 DMA-BUF、再成功同步，不能仅凭画面采样判定导出顺序导致旧帧。仍需可见区域的原始 Y/UV 对照来区分解码与呈现。

- 2026-12-03：平板用临时解包的 Ubuntu FFmpeg 8.0.1 生成同一 1920×1080、60 FPS、H.264 样片的前 360 帧软件 NV12 SHA-256。经原始 SPS/PPS 及按实际 VA 1088 编码高度重建 SPS/PPS 两种方式送玄戒，分别输出完整 360 帧。按 PTS 对齐并按 1088 行存储布局提取 1080 行 Y 和 540 行 UV，三组可见像素哈希逐帧完全一致。样片 FFprobe 的色彩空间、原色、传递和范围均未声明。该结果排除这段样片直接解码和参数集重建本身造成 RGB 差异，浏览器表面复用与后续采样、合成和 Android 上屏仍需对照。

- 2026-12-03：在小米平板用 Android screencap 对照同一 1080p60 视频的实际窗口输出。Chrome 会话 2201 与 Firefox 会话 2203 均有新的 c2.xring.avc.decoder 实例及持续 VA 提交。两张 Chrome 截图显示彩条、棋盘和斜线位置随播放变化，视频为完整 16:9，无明显裁切。Firefox 截图也显示变化的彩条，但首次启动欢迎层覆盖部分内容，仍需无遮挡复测。诊断依赖临时会话参数与库，未进入正式默认入口。截图在 previous-validation/browser-hardware-decode。

- 2026-12-03：Firefox 隔离测试配置以 Mozilla 的 termsofuse.bypassNotification 测试选项消除首次启动测试遮挡。Android screencap 截到两张无遮挡的同一 1080p60 视频画面，彩条、棋盘和斜线随播放变化，视频区域完整 16:9。同会话 Firefox 日志确认 IsHardwareAccelerated=true 及 VA DMA-BUF，Android 创建 c2.xring.avc.decoder。截图 firefox-clear-1.png、firefox-clear-2.png。临时 EGL 和 libva 载体依旧未进入正式包。

- 2026-12-03：VA 表面释放更新，已同步的表面在上下文仍存活时可销毁，客户端和 Android 服务都解除捕获槽的 FD 引用，下一次绑定可复用槽。仍待输出或正在提交的 surface 保留 busy 语义。更新 APK 上机，真实 Wayland VA 回归校验已同步表面销毁后重新分配与同步，前 8 帧 PRIME2 NV12 保持逐帧一致。

- 2026-12-03：表面回收新版 APK 安装后复测正式 ASL 图形入口，不加载临时 Mali FD 库、不指定硬解设备或图形后端。会话 2212 的 Firefox 仍报 vaapitest failed to open renderDeviceFD，播放 IsHardwareAccelerated=false。会话 2214 的 Chrome 仍报 drmGetDevices2() has not found any devices，播放能力 powerEfficient=false，约 7.95 秒时统计 483 帧、309 掉帧。两条正式会话均未出现新玄戒 AVC 实例。临时测试入口已删除。

- 2026-12-03：复核平板可用于正式设备发现的接口。/dev/dri 与 /sys/class/drm 仍只有显示控制器 card0，ASL UID 访问 /dev/dri、/dev/fuse、/dev/kvm 均 EACCES；/dev/cuse 及 /dev/video* 不存在。/dev/mali0 可访问，但先前探针已证明 libdrm 无法将其识别为 DRM 节点。ASL Venus 的 VTEST_SOCKET_NAME 是用户态 Vulkan 转发入口，不会提供内核 DRM render node。当前没有发现能让两款原版浏览器通过标准设备发现调用既有 MediaCodec 服务的设备接口。

### 可选玄戒 H.264 兼容模式

在 ASL「设置 → 图形渲染」打开「玄戒视频硬解兼容模式」，关闭并重新打开 Linux 应用。默认关闭。自动模式选到 Manet 或显式选 Manet 时，会话从应用资产加载 VA 驱动、兼容 libva 和 EGL。EGL 仅在该模式向用户态报告 Mali VA 载体，系统设备和权限保持原样。Mesa 26.3.1 和 libva 2.23.0 补丁见 0011-egl-opt-in-mali-video-carrier.patch 与 0002-drm-opt-in-mali-video-carrier.patch。

Firefox 161 无需额外硬解启动参数。Chrome 通过已有的应用启动参数配置显式选择设备和 Xwayland/Vulkan 路径。真机验证的硬解与图形参数如下，Chrome 的沙箱兼容按已有配置单独处理。

```
--hardware-video-device-path=/dev/mali0 --enable-features=AcceleratedVideoDecodeLinuxGL,VaapiIgnoreDriverChecks,Vulkan,DefaultANGLEVulkan,VulkanFromANGLE --ignore-gpu-blocklist --use-gl=angle --use-angle=vulkan --ozone-platform=x11
```

- 2026-12-03：安装包确认初始状态关闭。开启后用现有启动参数存储、正式图形入口播放同一 1920×1080 60 FPS 样片。Chrome 创建 VaapiVideoDecoder，Firefox 报 IsHardwareAccelerated=true，两次各有一条新的 c2.xring.avc.decoder 实例。两款浏览器各有两张 Android 上屏取样，彩条、棋盘和斜线随时间变化，画面完整。截图见 previous-validation/browser-hardware-decode/compat-*。进一步限定 libva 载体分支后再次装机，两个浏览器重新创建玄戒解码器。测试条目与启动参数已清理，平板开关恢复关闭。

### 2026-12-03 · 玄戒 H.264 长跑与 Xwayland DRI3 修复

小米平板原有刷新率和窗口条件，同一 1920×1080 60 FPS H.264 文件循环播放，分别预热约 7 秒后测约 60 秒。Chrome 走 Xwayland/Vulkan，网页视口 1364×669 CSS px；Firefox 走 Wayland，网页视口 1226×645 CSS px。同一浏览器的硬解与软件对照保持同一视口。Chrome 修复后的 Android 合成器日志确认外层缓冲为 3408×2030。玄戒硬解组各确认 Android 创建 c2.xring.avc.decoder，关闭组没有新增对应实例。

呈现 FPS 取浏览器 requestVideoFrameCallback 的 presentedFrames 差分，最低 5 秒按采样窗口计算。它不是 Android 面板的独立扫描输出计数。掉帧取 getVideoPlaybackQuality。CPU 是每组 14 个 top 稳态样本的平均值，单核满载为 100%。浏览器列含子进程，ASL 列为独立窗口进程，玄戒服务列含该系统服务的后台开销。

| 配置 | 计量秒数 | 呈现 FPS | 最低 5 秒 FPS | 掉帧 / 总帧 | 浏览器 CPU | Xwayland CPU | ASL CPU | 玄戒服务 CPU |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Chrome 硬解，修复前 | 59 | 36.25 | 33.80 | 1689 / 3533 | 111.6% | 44.4% | 44.3% | 22.6% |
| Chrome 软件，修复前 | 59 | 38.07 | 36.42 | 1679 / 3531 | 133.1% | 44.4% | 25.1% | 11.9% |
| Chrome 硬解，修复后 | 59 | 59.86 | 59.20 | 0 / 3532 | 46.8% | 1.9% | 71.4% | 24.9% |
| Chrome 软件，修复后 | 59 | 59.93 | 59.59 | 0 / 3535 | 100.5% | 1.6% | 24.6% | 12.7% |
| Firefox 硬解 | 58 | 48.50（计数不连续） | 0 | 2981 / 2994 | 48.2% | 0% | 58.9% | 24.7% |
| Firefox 软件 | 58 | 60.12 | 59.76 | 12 / 3481 | 113.6% | 0% | 29.6% | 17.6% |

- Chrome 共因是 Xwayland 的 -shm 会话跳过了 linux-dmabuf 全局对象注册，已有线性 DRI3 路径因此无法启动。补丁 dependencies/xwayland/patches/0008-bind-dmabuf-for-linear-dri3.patch 让无 Glamor 的线性 DRI3 会话也绑定 linux-dmabuf v3。ARM64 Xwayland 已重编、更新 APK 资产校验和并装机。xdpyinfo 从仅有 Present 变为 DRI3 与 Present 同时可用，合成器确认 XR24 线性 DMA-BUF 进入 GPU swapchain。硬解和软件解码的帧率均恢复，Xwayland CPU 从 44.4% 降至约 2%。硬解进一步降低浏览器进程 CPU，但部分开销移到 ASL 和玄戒服务，几项合计未比修复后的软件解码更低。
- Firefox 硬解会出现数秒没有新呈现回调，随后 presentedFrames 计数跳增，且掉帧计数很高，48.50 不能作为流畅度通过的依据。Firefox 软件解码更稳定。Xwayland 修复适用于 Chrome 测试路径，Firefox 原生 Wayland 硬解长播仍待处理。
- 已清理临时测试入口，平板兼容模式恢复关闭。系统权限以及浏览器产品规则未修改。

### 2026-12-03 · Firefox Wayland 硬解停顿定位与 Chrome 复测

同一台小米平板、同一 1920×1080 60 FPS H.264 样片循环播放。Firefox 使用原生 Wayland，Chrome 使用已修复的 Xwayland DRI3。系统日志确认两组均创建了玄戒 `c2.xring.avc.decoder`。预热后统计如下，CPU 按进程树或对应服务取样，100% 为单核满载。

| 配置 | 计量秒数 | 网页呈现 FPS | 最低 5 秒 | 网页掉帧 / 总帧 | 浏览器 CPU | Xwayland CPU | ASL 窗口 CPU | 玄戒服务 CPU |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Firefox 硬解 | 58 | 42.90（计数不连续） | 0（回调停报） | 2886 / 2896 | 22.6% | 0% | 65.8% | 23.7% |
| Chrome 硬解 | 59 | 59.86 | 59.40 | 0 / 3533 | 42.1% | 1.7% | 75.9% | 23.9% |

- Firefox 38 秒诊断中记录 1899 个 VA-API 出帧 PTS，出帧日志间隔 P95 23.93 ms，最大 70.53 ms。libva 跟踪记录 1897 次成功同步，未见同步失败。主 Wayland Surface 有 2390 次提交，提交间隔 P95 32.02 ms，最大 79.82 ms。合成器确认 AR24 线性 DMA-BUF 导入并拷入 swapchain，未见导入错误。Wayland 提交属于客户端侧事件，不能替代呈现反馈。
- 独立长跑中，Firefox 的网页回调连续约四秒维持同一个计数，随后 presentedFrames 跳增。Android 截取的六张画面中，独立视频区域的像素均不同，并可见测试图案变化。采样间隔约五秒，仍无法判定两次取样之间是否存在重复帧或短时冻结。42.90 FPS、最低 5 秒及网页掉帧数据保留供诊断，不能当成 Android 实际上屏指标。
- 目前定位到网页统计停报期间解码和 Wayland 提交仍在推进。真实视频帧与 Android 呈现之间尚缺逐帧关联，无法据此将剩余性能问题归因于 VA 同步或 swapchain，未修改生产代码。Chrome 本轮继续维持约 60 FPS，ASL 窗口进程仍有明显 CPU 开销。
- 两轮使用独立测试入口，结束后已关闭硬解兼容模式。


### 2026-12-03 · Firefox 真机画面冻结与 Wayland 缓冲对齐

使用同一段自带时间码的 1080p60 H.264 样片。玄戒兼容模式开启，Firefox 走原生 Wayland，Android 日志确认创建 `c2.xring.avc.decoder`，ASL 导入 3065×1825 AR24 线性 DMA-BUF。录屏设置为 720×480，仅用于识别是否重复显示同一源帧。录屏开始时的欢迎浮层遮挡区间已排除。

- 58 秒 Android 录像中，无遮挡的运动图案与源视频匹配，最长一段连续 499 个录制样本指向同一源帧，从 40.593 秒持续到 50.453 秒，共 9.860 秒。对应 Firefox 主 Surface 两次 `wl_surface.attach` 相隔 9860.53 ms，同期持续有 `commit`，整段记录中的 commit 最大间隔 78.48 ms。只有 attach 和 damage 记录对应新内容提交，单独统计 commit 会高估画面更新。
- 停止录屏后，16 次独立 Android 截图里前 14 次的视频区域像素校验完全一致，首尾相隔 11.96 秒。其后两张更新为另一组像素。无录屏的 Wayland 日志也出现最长约 18.53 秒的 attach 间隔。冻结可以在无录屏条件下复现。
- 画面冻结已定位到 Firefox 侧缺少新的 Wayland 缓冲提交。上一轮单独诊断显示 VA-API 出帧和同步可持续推进。尚需同一轮追踪解码表面、WebRender 接帧和 EGL 缓冲交接，确定新缓冲停止提交的根因。本轮未修改生产代码，录制采样率也不用于报告面板 FPS。Chrome 保留前一轮回归记录，硬解兼容开关已恢复关闭。


### 2026-12-03 · 同一次 Firefox 冻结的解码、纹理与缓冲跟踪

同一 1080p60 样片，在平板 Firefox 原生 Wayland 会话同时记录 libva、Firefox DMA-BUF 和 Wayland 协议。主窗口两次新缓冲提交相隔 9186.14 ms。该区间内有 433 条 VA-API 出帧记录、433 次视频表面序列化和 433 次 Firefox Compositor 导入记录，以及 466 次主 Surface commit。采样最完整的 VA 线程文件记录 462 次成功同步和 463 次成功导出。

Firefox 的 Renderer 在停顿起点释放上一次的纹理，约 9.18 秒后才为下一次绘制创建 NV12 的两个 EGL 纹理，两平面均导入成功，并随即 attach 新窗口缓冲。同期 Android 合成器日志显示，主 Surface 的旧缓冲在被替换后约 0–1 ms 即由服务端发出 release。客户端调试日志中的 release 成批出现，不能用客户端打印时刻反推服务端延迟。

排查范围已缩到 Firefox Compositor 收到解码表面之后、Renderer 开始绑定纹理之前的调度与队列。现有日志无法判定是渲染任务未及时入队、Renderer 等待任务或同步，还是 Mesa/EGL 调用长时间阻塞。没有据此更改缓冲释放策略或生产代码。测试窗口已关闭，玄戒兼容模式已恢复关闭。


### 2026-12-03 · Firefox 呈现对照与外部 Mesa 参考

小米平板在两个临时入口分别运行同一 1080p60 样片。Firefox 固定 60 Hz 帧时钟组录得 3138 次 VA-API 出帧，主 Surface 最长 attach 间隔 11.82 秒。Mesa `ZINK_DEBUG=flushsync` 组录得 2762 次 VA-API 出帧，最长 attach 间隔 10.04 秒。两项对照均未消除停顿，未进入生产配置。测试后移除了临时设置并关闭玄戒兼容开关。

[mesa-for-android-container 讨论 #132](https://github.com/lfdevs/mesa-for-android-container/discussions/132) 提供基于 zenithblue-oss 的实验性 PanVK/kbase 和 Zink 构建，可作为与 ASL 当前 Mali 图形栈的独立对照。讨论未提供 Firefox Wayland 硬解停顿的修复。关联的 [Termux:VA](https://github.com/lfdevs/termux-va) 提供标准 VA 驱动 ABI 和 MediaCodec 桥，可用于隔离对比解码端，尚未在该平板验证。


### Android 宿主编解码器探测

设置和会话启动现在使用 MediaCodecList 查询常规硬件视频组件，按 MIME 与编解码方向区分，并过滤别名。Manet 兼容模式要求宿主报告 AVC 硬件解码能力。当前 VA 前端仍只发布 H.264 解码；编码及其他格式尚待接入。Debug APK 构建通过并覆盖安装到小米平板。本次未复测 Firefox 冻结。

### 玄戒 AVC 编码宿主回环

平板 Ubuntu 安装 FFmpeg 8.0.1。正式 ASL 图形会话内，FFmpeg 生成 320×240、30 fps 的 testsrc2 NV12 图案，通过 VENC_CONFIG 和 VENC_FRAME 提交 30 帧。Android 日志确认创建 c2.xring.avc.encoder。FFmpeg 解码生成的 H.264 码流，得到完整 30 帧，原始和解码 NV12 全字节平均绝对误差为 0.140/255。本项覆盖宿主编码协议，尚未覆盖 FFmpeg h264_vaapi 编码入口、玄戒硬解或 Firefox 冻结。测试后关闭兼容模式。

### FFmpeg 通用 VA-API 解码性能

小米平板，Ubuntu FFmpeg 8.0.1，显式 VA 载体 /dev/mali0，同一 1080p60 H.264 文件 1200 帧，null 输出。玄戒硬解日志确认创建 c2.xring.avc.decoder，FFmpeg 用时 2.074 秒，579 帧/秒，进程 CPU 0.474 核秒，峰值 RSS 101444 KiB。软件解码 0.459 秒，约 2614 帧/秒，CPU 3.232 核秒，峰值 RSS 147260 KiB。吞吐仅覆盖 FFmpeg 交付帧到 null，不含逐帧像素同步、显示及 Android 服务资源。独立 hwdownload 到 NV12 测试输出 0 帧，错误 -22，未通过像素验收。Chrome 客户端对照 46 秒，59.85 FPS，最低 5 秒 59.20 FPS，0/2754 掉帧，浏览器、Xwayland、ASL 窗口、玄戒服务 CPU 分别为 43.2%、1.9%、73.2%、25.1%。第二个桌面测试入口复用了 Chrome，已剔除该组数据。

### VA-API NV12 读回与 VLC 对照

ARM64 驱动新增 NV12 图像格式枚举、创建、同步读取和销毁，按两个平面的真实偏移和步长复制。驱动实例同步保护并发提交与读回。新版 APK 在平板完成安装。FFmpeg 8.0.1 对同一 1080p60 样片执行 hwdownload,format=nv12，1200 帧的 framemd5 与软件解码转 NV12 全部一致。独立吞吐测试：硬解加读回耗时 11.161 秒，107.5 FPS，客户端 CPU 20.4%，峰值 RSS 111.9 MiB；软解转 NV12 耗时 0.517 秒，2321 FPS，客户端 CPU 675.6%，峰值 RSS 174.4 MiB。CPU 以单核为 100%，不含 Android 服务，未计入显示和哈希计算。VLC 3.0.23 实际进入 glconv_vaapi_x11，在 vaDeriveImage 返回未实现后退出硬解路径。VLC 硬解显示尚未通过。

### VLC 派生图像与 PRIME 句柄验证

新版 ARM64 驱动实现 NV12 派生图像、PRIME 句柄获取与释放，并统一 AVC 捕获缓冲的存储高度对齐，兼容 1080 行可见表面和 1088 行编码上下文。小米平板上 VLC 3.0.23 实际选择 ASL VA-API，Android 确认启动玄戒 AVC 解码器，VA trace 确认 vaDeriveImage 和 vaAcquireBufferHandle 成功。约 17 秒时 VLC 自报 515 帧显示、488 帧丢失。Android 录像视频区域保持黑色，VLC 自报计数无法用于认定实际上屏。录屏期间示例进程样本为 VLC CPU 9–18.5%、RSS 163 MiB，ASL 窗口 CPU 63–92.5%、RSS 340 MiB，玄戒服务 CPU 22–44.4%、RSS 16 MiB。FFmpeg 的 1200 帧 NV12 硬解读回与同一软解参考的 framemd5 完全一致。已退出测试入口并关闭兼容模式。

### VLC 黑屏与 mpv Wayland 真机对照

VLC 3.0.23 的 Wayland 插件使用旧版 xdg_shell，ASL 发布稳定版 xdg_wm_base。VLC 的 X11 软件解码加 xcb_x11 与 VA-API 硬解加 EGL 均打开输出模块，但 Android 录像中心视频区域保持黑色。mpv 使用稳定 Wayland、同一 VA 驱动及 Mali 设备，日志确认 VA-API NV12，8 秒 Android 录像捕获 357 个样本，视频区域持续有图像。录像采样不作为精确面板帧率。VLC X11 窗口到 Android 呈现仍待修复。

### XCB MIT-SHM 探测兼容

独立 XCB 探针向 Xwayland 子窗口发送小帧和 1920×1090 PutImage，请求均成功，GetImage 读回洋红。VLC 软件输出的 XCB 连接错误为 2（扩展缺失），其 MIT-SHM 版本查询使缺少该扩展的连接失效。通用 X11 运行时兼容层先查询扩展是否存在，让客户端回落至普通 PutImage。新版已构建安装。VLC 1080p60 软解通过 Android 录屏确认画面持续更新，录屏约 6.97 秒捕获 439 个合成样本。玄戒硬解路径仍需独立验证视频合成。录屏样本不等同于源视频帧数或掉帧统计。

### VLC 硬解迟帧与黑屏对照

玄戒硬解基线的 libva 日志记录 1200 次成功 vaEndPicture、2 次成功 vaDeriveImage 和 1 次成功 vaAcquireBufferHandle。vaEndPicture 表示提交，无法当作完成出帧。VLC 同时选用 glconv_vaapi_x11，Mesa 报取不到 DRI3 设备，录屏仍黑。仅为对照关闭 VLC 迟帧丢弃，迟帧警告从 350 次变为零，录像视频区仍黑。该实验未直接捕获每个 EGLImage 导入及 X11 Present 完成事件，尚无证据支持更改通用同步或呈现策略。测试后恢复关闭硬解兼容模式。

### VLC EGL 与 Present 进程探针

原有 DRI3 设备警告仍出现。同一 VLC 玄戒会话中，libva 记录 1200 次 EndPicture 提交，未捕获应用侧 SyncSurface。EGL 探针捕获启动时两个 DMA-BUF 平面导入成功，此后记录 417 次交换调用及成功返回。通过 xcb_poll_for_special_event 未捕获 Present 完成，当前探针未覆盖其他事件读取路径，也未证明交换内容包含视频。没有据此修改通用呈现策略。临时入口已清理，兼容模式恢复关闭。

### VLC 硬解交换前像素探针

同一 1080p60 样片，硬解下在 eglSwapBuffers 前同步读取 EGL surface 中央 3×3 采样点。307 次交换前样本的 RGB 最大值均为 77，未在这些采样点观测到片源亮色图案。两次初始 DMA-BUF 图像导入成功，307 次交换均返回成功。XCB 特殊事件轮询和等待均未捕获 Present Complete。采样仅保存最大值，不能证明完整帧一致，glReadPixels 也会改变 GPU 时序。测试完成后关闭硬解兼容模式。

### PRIME2 默认分层与 VLC 首帧

VLC 的 flags=0 导出原先返回一层两平面的 NV12，VLC 的逐帧 EGL 转换器会在导入前拒绝多平面层。通用 VA 驱动现默认导出分别可导入的 R8 与 GR88 层，显式 COMPOSED_LAYERS 仍返回 NV12。单独修改分层后的首批 VLC 实际视频导入与 mpv 一致，线性 Y/UV 尺寸为 1920×1080、960×540，字节步长均为 1920，偏移为 0、2088960。VLC 探针捕获纹理绑定，交换前视频采样出现亮色。未插桩 Android 录像中，VLC 硬解视频区域仍为黑色，mpv 同片源可见。VLC 软解可见结论沿用此前记录。本轮未得到可靠的 VLC 硬解实际帧率或掉帧率，兼容模式已关闭。

### VLC X11 硬解实际呈现恢复

动态探针截获 EGL 平台视频窗口。交换前可读到亮色，交换后从该 X11 drawable 读取的 160 个样本为黑，Android 同轮录像也黑。未捕获匹配的 PutImage 或 Present 完成。Mesa Zink 在无 DRM render node 的 Xwayland 下启用 LIBGL_KOPPER_DRI2 后恢复实际呈现。通用设置随 Manet 硬解兼容会话启用。新版编译安装后用同一 1080p60 视频复测，软解 Android 录像 7.966 秒记录 479 次明显视频区像素变化，约 60.1 次/秒，VLC 日志零迟帧警告。玄戒硬解 Android 录像 8.112 秒记录 273 次明显变化，约 33.7 次/秒，VLC 日志记录 362 次迟帧警告。像素变化为录屏估计，迟帧警告为播放日志计数，未换算成精确掉帧率。硬解上屏通过，60 FPS 目标仍未通过。

### VLC 硬解呈现吞吐与 CPU 对照

同一 1080p60 样片的 Android 录像像素变化估计：软解 60.16 次/秒，默认硬解 32.43，关闭 VLC 迟帧丢弃 36.59，Mesa vblank_mode=0 诊断 31.44。默认组 VA trace 1190 次 EndPicture、602 次 ExportSurfaceHandle，未捕获应用显式 SyncSurface，不能将提交计作玄戒输出或 GPU 完成。默认硬解 VLC 迟帧警告 365 条，关闭迟帧警告为零但视频更新仍不达标，无交换节拍组 370 条。CPU 单核 100%：软解 VLC 97.5%、Xwayland 53.5%、ASL 窗口 31.0%；默认硬解 17.5%、12.2%、65.3%；玄戒系统服务默认硬解 32.8%，软解采样仍有后台服务占用，不能直接归于 VLC。未改生产配置。测试后关闭兼容模式。

### VLC 表面 token 对齐和同步导出对照

临时驱动按 token 关联同一 1080p60 视频中 VA 提交、收到解码结果和表面导出。原路径提交 1200、收到结果 1188、导出 629，其中 585 次导出时尚未收到对应结果。577 个可关联的待完成表面从导出请求到收到结果中位数 34.56 ms，P95 71.78 ms。同步导出组提交与收到结果均为 1200，仅导出 619，575 个待完成表面在导出处等待中位数 1.93 ms，P95 11.84 ms。两组提交到 VA 收到结果的中位数分别约 331、333 ms，包含调用方收取和排队，不能视为 MediaCodec 本身延迟。Android 录像像素更新分别 31.84、29.67 次/秒，VLC 迟帧警告分别 567、581。平均 CPU 原路径 VLC 17.2%、Xwayland 12.8%、ASL 67.8%、玄戒服务 34.7%；同步组分别 17.0%、11.2%、68.0%、28.7%。未取得同一 token 的 Zink 与 Android 呈现事件，未合入同步导出，测试后关闭兼容模式。

### VLC 解码桥输入队列优化

诊断 APK 在 MediaCodec 同步 API 返回输出缓冲时记录 token 与单调时钟。1181 帧配对，VA 提交到成功取出 MediaCodec 输出中位数 306.98 ms、P95 461.12 ms，取出后到 VA 收帧中位数 2.21 ms、P95 9.34 ms。有 596 个已取出输出的 token 没有 VLC 导出记录。时间戳测的是同步取出时刻，包含应用轮询等待。EGL 交换和 Android 合成统计仅同会话对照，未携带同一个 token。

正常 VDEC_SUBMIT 输入槽轮询从最长等待 20 ms 改成即时返回。槽满时复用现有重试协议，让 VA 客户端先收输出再重试。排空和旧协议保留原行为。无额外诊断日志的正式 APK 真机播放同一 1080p60 文件，Android 录像 8.943 秒中视频区 529 次明显变化（59.15 次/秒），合成器先后两个 10 秒窗口为 59.9、60.8 FPS。VLC 迟帧警告 32 条，未换算为精确掉帧。单核满载 100%，VLC 24.8%、Xwayland 22.1%、ASL 窗口 68.6%、玄戒服务 33.1%。测试后关闭兼容模式。

### VLC 长跑、画面断层与解码回归

小米平板新版，VLC 循环播放同一 1080p60 H.264 样片。64.98 秒 Android 录像有 3755 次明显视频区变化，平均 57.79 次/秒，滚动最低 5 秒 55.6 次/秒。宿主 10 秒窗口为 58.4–61.0 FPS。14 个稳态 CPU 样本平均为 VLC 24.7%、Xwayland 18.2%、ASL 窗口 69.3%、玄戒系统服务 32.5%，单核满载为 100%。录像轮 VLC 记录 145 条迟帧警告。独立 65 秒 VLC RC 采样中显示/丢帧快照先后为 836/28、297/12、870/41、275/8、857/41、287/10。片源循环时计数回落，快照不能相加作为全程精确掉帧。

用户截图时间码约 18.63 秒。与源片第 1118 帧对照，源片斜线连续，截图的右侧斜线出现错位。录像分区域运动匹配存在多解，未据此统计出现率。截图异常已确认，生成环节和面板扫描行为尚未确定。

FFmpeg 硬解读回 NV12 的 1200 帧 framemd5 与软件参考文件完全一致。Firefox 原生 Wayland 仍复现旧冻结，最长主 Surface 新缓冲间隔约 5.42 秒，Android 录像有连续约 4.42 秒视频区域像素完全一致。此次未修改生产代码，测试窗和兼容模式已关闭。

### Firefox 视频冻结与窗口动画对照

同一 1080p60 片源及玄戒硬解，在原生 Wayland 页面右上角加入独立 requestAnimationFrame 动画。Android 录像中，最长一段视频区域哈希不变约 2.35 秒，同期动画区域出现 185 个不同哈希。该组录得 1735 条 VA 解码帧日志，Firefox 持续提交窗口缓冲。窗口仍可重绘时视频可单独冻结。随后用同一版本 Firefox 切到 Xwayland，确认 VA 硬解（1372 条解码帧日志），仍观察到约 3.95 秒的视频区域像素停顿，并截图捕获视频内容异常。两组窗口视口不同，未用于性能排名。冻结在两条窗口路径均复现，目前集中排查 Firefox 的硬解视频帧交付、复用与合成，尚未定位可验证的通用修复。本轮暂停 scrcpy 对照，退出临时窗口并关闭兼容模式。

### Firefox VideoSink 迟帧定位

按解码线程 PTS、VA 表面 ID、DMA-BUF UID 和 Renderer 纹理绑定记录关联。同一次 4.318 秒 Renderer 视频纹理更新间隔，214 个解码表面进入 Compositor，期间只有 3 个 DMA-BUF UID 轮转，VideoSink 记录 213 次主动丢弃。区间起点帧 PTS 15.816666 秒，媒体时钟 18.645549 秒，相差约 2.83 秒。诊断组 VA 输出约 51.69 FPS，连续输出中位间隔 19.61 ms，VideoSink 丢弃 1283 帧。播放速率设为 0.75 的同片源对照，网页呈现计数持续推进且显著减少掉帧。减速仅作为诊断，未进入生产。当前定位至 VideoSink 按时钟丢弃迟到解码帧，仍需拆分单帧解码、VA 包处理与同步中的耗时，未确定通用吞吐修复。

### Firefox 硬解分段计时

同一 1080p60 片源、平板 Firefox 原速播放。诊断中位数/P95（毫秒）：MediaCodec dequeue 15.234/19.252，输出到 NV12 DMA-BUF 捕获槽复制 0.645/1.413，VA BeginPicture 0.037/0.074，RenderPicture 单次 0.078/0.163，EndPicture 0.895/1.561，SyncSurface 0.071/0.168，ExportSurfaceHandle 0.020/0.024。阶段统计来自各自调用样本，不应直接相加。dequeue 包含等待就绪和线程调度，不能等同于 GPU/VPU 硬件执行时长。移除低延迟配置组的隔离对照仍冻结，Android 23.93 秒录屏中视频区仅有 9 次明显变化，最低 5 秒为零。对照未合入，正式 APK 和关闭兼容开关已恢复。

### Firefox 与 VLC 的 Codec2 同帧队列对照

小米平板同一 1080p60 片源，按播放器 PID 与 MediaCodec presentationTimeUs token 关联 Android video trace 的 CCodecBufferChannel::queue、onWorkDone 和 native dequeue。Firefox 入队到 Codec2 完成中位数/P95 为 12.122/13.494 ms，完成到取帧为 3.327/7.927 ms。740/740 对连续帧在上一帧取出后才入队下一帧，间隔中位数 4.122 ms。VLC 入队到完成为 21.913/38.964 ms，完成到取帧为 268.523/338.939 ms。968 对连续帧均在上一帧取出前已入队下一帧，显示两款客户端采用不同的在途帧深度。Codec2 完成是框架事件而非硬件内部执行时间。Firefox 当前路径无法让尚未提交的码流提前入队。原始 Firefox 冻结录像与无录屏对照在此文档的 VLC 输入队列优化之前已记录。诊断 APK 已恢复，未合入新的队列或浏览器专用配置。

### Firefox 与 VLC 单线程解码管线对照

Mozilla FFmpeg 硬解初始化将 thread_count 设置为 1。其每帧 VA-API 图像交付在导出 PRIME2 后调用 vaSyncSurface，再构造视频图像。VLC 同片源强制 avcodec-threads=1 仍可重叠提交，Codec2 trace 732 对连续帧全部在上一帧取出前已入队。单线程、六线程 Android 录像明确视频更新率分别 57.73、58.69 次/秒，迟帧警告 30、22 条。线程数本身不能解释 Firefox 的串行，差异在各客户端是否在交付当前帧前同步等待。VA-API 允许多个表面在途，但无法代替客户端提交下一包。FFmpeg 1200 帧 NV12 硬解读回校验与软件参考完全一致。未合入兼容补丁，Firefox 原速长跑修复尚未验收。测试后关闭兼容模式。

### VA 取帧桥接合并与回归

VA 驱动将当前上下文的待完成 token 与捕获槽对应表放入一次 RECEIVE_PENDING 请求。宿主按输出 token 选择槽并复制后回包，合并旧 PEEK 和 RECEIVE 的两次往返，保留旧接口。新版构建安装到小米平板。FFmpeg 1200 帧硬解 NV12 framemd5 与软件参考完全一致。VLC 硬解录像 8.98 秒记录 525 次明显像素变化，58.47 次/秒，有 24 条迟帧警告。Firefox 使用干净配置原速回归，Android 录像 35.97 秒视频区统计 22 次明显变化，最低 5 秒为零，主 Surface 新缓冲间隔最长 6.873 秒。进程树 CPU 平均 Firefox 49.1%、ASL 窗口 56.4%、玄戒服务 32.0%，单核为 100%。网页计数仍停报跳增，不能用于确认真实掉帧。该优化减少单次取帧往返，未证明剩余 3.3 ms 和 4.1 ms 各自的完整线程分项，Firefox 冻结未解决。测试后关闭兼容模式。

### 2026-12-03 · 自动后端回归与性能优化计划

普通图形会话的自动模式优先探测 Venus，硬解兼容桥接可用时优先探测 Manet。两种硬件后端都不可用时回退到 Mesa 软件渲染。手动后端仍按原方式选择。平板覆盖安装后，Chrome 和 Firefox 正式入口都记录了 AUTO 选择 Venus。Chrome 新标签页截图未见黑块。Firefox 用同一段 1080p60 样片复测 Venus 软件解码，在约 50 秒的页面计数中掉 2 / 3007 帧，各次采样计数持续增长。页面数据未验证 Android 实际上屏，也未覆盖 Manet 玄戒硬解时的冻结。

性能验收排在 Chrome 黑屏和 Firefox 卡屏稳定之后。

- 原生对照使用同一台平板、固定 120 Hz、相同输出像素尺寸和相同负载。先用同一个 Three.js 场景或等价 Vulkan 负载对照 Android 原生，再用同一段 1080p60 视频对照原生播放。记录平均和最低 5 秒实际呈现帧率、帧间隔、掉帧、CPU、内存及温度，报告 ASL 相对原生的绝对差和比例。分别记录应用渲染、ASL 提交和 Android 实际呈现，只有测试条件匹配的数字用于性能比较。
- ASL Android 窗口壳的 CPU 占用单独排查。分别录制空闲、静态页面、持续动画、视频、窗口缩放和切后台的线程 CPU。把窗口壳、Linux 应用、Xwayland、Venus/virglrenderer、MediaCodec 和 SurfaceFlinger 拆开统计，用 Perfetto 对齐 Choreographer 回调、缓冲提交、像素复制和栅栏等待。先检查无变化时是否仍重复合成或唤醒，然后按热点优化。
- 每次优化用同一构建条件和同一负载做前后复测，保留最低 5 秒帧率、CPU 和资源释放数据。窗口缩放、输入和前后台切换一并回归。Manet 黑屏与 Firefox 硬解冻结分别跟踪。

### 2026-12-03 · Manet Xwayland 黑块的像素读回

同一台平板手动选 Manet。Chrome 在 Xwayland 下的新标签页出现黑块。对 3408×2030 的 Chrome 顶层 X11 窗口直接执行 xwd，Linux 侧读回同样有明显黑块，因此这次异常在 Android 窗口壳的最终呈现之前已经存在。随后取得的 Android 截图已经恢复，二者未逐帧同步，不能用来判断黑块持续时间或首次出现的位置。单独使用 ZINK_DEBUG=flushsync 或 LIBGL_KOPPER_DRI2=1 后仍可见黑块，未纳入生产设置。

同一 Manet 驱动下临时通过 Chrome 原生 Wayland 启动，Three.js 在 3408×1887 视口报告 ANGLE／Zink／PanVK Mali。首个约 15 秒观测到 23–24 次网页回调每秒，截图图形完整。原生 Wayland 使用 GLES 3.2，Xwayland 对照使用 OpenGL，因此此结果不能单独归因于 Xwayland Present。后续用相同 API 和尺寸逐帧对齐交换前像素与 X11 Present 完成后的读回，优先区分 Zink/PanVK 绘制与 Xwayland 提交。自动模式保持原设置，本轮无浏览器专用规则进入 ASL。

### 2026-12-03 · Manet 黑块与图形内存时间序列

在显式 Manet 会话内，以带时间戳的 X11 窗口读回、Android 截图和 dumpsys meminfo 对照 Chrome。浏览器主进程图形内存计数为零，PSS 约 87–94 MiB。进程树中的绘图子进程 PID 768 持有约 3.76 GiB 图形内存时，两张 X11 新标签页抽样均正常。随后页面导航中，同一子进程图形内存从 3,680,368 KiB 上升到 7,213,236 KiB，系统 MemAvailable 最低为 1,105,796 KiB。内存升至 6,556,176 KiB 时抽取的画面仍正常，后续大面积黑块截图对应约 6,519,232 KiB。会话日志记录 kbase 提交队列超时和 Zink DEVICE LOST，未见明确 OOM 报错。此次导航地址由触屏注入时发生错误并进入搜索结果，所以这组数据不属于 Three.js 负载，也不能用来断言内存压力就是黑块的根因。

临时 GLX/EGL 交换拦截在此 Chrome 路径未采到有效交换前像素，X11 读回有效。现阶段确认故障伴随明显的图形内存膨胀与提交超时，尚未分清实际显存分配、驱动内存记账与资源延迟释放各自所占比例。下一轮用固定本地页面、相同窗口尺寸对照 Manet 与 Venus，给 Vulkan 图像创建和 VkDeviceMemory 分配、绑定、释放记资源 ID，与首张坏帧对齐。不开启任何浏览器专用生产配置。

### 2026-12-03 · 修复 X11 混用 Mesa 造成的 Manet 图像过量分配

Vulkan 跟踪确认旧 X11 路径将 MSRTSS 标记 0x40000 传入 Manet。一张 1364×669 的单采样 RGBA8 图像报告 115,355,648 字节，旧会话中的最大单次图像需求为 1,067,962,368 字节。Android 的图形内存读数和 Vulkan 分配跟踪均出现大幅膨胀。问题与此前记录的 PanVK 为单采样图像预留多重采样影子缓冲一致。

GLVND 的 GLX 供应库独立于 EGL 选择。ASL 之前只随会话部署配套的 EGL 和 Gallium，X11 仍可加载 Ubuntu 自带 GLX 路径。现随所有硬件会话部署原 Mesa 26.3.1 ARM64 构建的 libGLX_mesa.so.0，继续使用同一套 EGL/Gallium。GLX 文件 SHA-256 为 5a06922bdb2806e5571ef9a3f8d863e689dc7151aeac60a325f790d6986b7c30。没有修改浏览器参数或软件会话的选库行为。

Debug APK 构建通过并覆盖安装。小米平板用相同本地 Three.js 页面、显式 Manet 复测，Vulkan 跟踪中大于 100 MiB 的图像需求从 38 次降至 0，最大图像需求降到约 27.8 MiB，峰值在途已记录 VkDeviceMemory 由约 4.17 GiB 降到约 394 MiB。采样数和覆盖时长不同，这些属于已观测分配量，不能替代全量驱动内存。先前配套 GLX 临时对照仍有 DEVICE LOST，正式复测页面出现长时间低回调，Manet 呈现稳定性尚未通过。自动后端恢复 AUTO。

### 2026-12-03 · GLX 修复后 Manet 黑屏的 Vulkan 分段计时

小米平板上通过同一临时 Vulkan 层记录 acquire、submit、timeline semaphore wait 和 present 的 CPU 调用跨度、返回值及完成时间。每轮同时记录 Vulkan 在途分配、跟踪进程的 PSS／图形内存／CPU、系统 MemAvailable，前后抽取 Android 截图。探针只传递原命令和同步参数，没有插入 GPU 指令。截图与计时按轮关联，未获得交换链图像的逐帧像素。

两次 Manet 均先在 vkWaitSemaphores 观测到 VK_ERROR_DEVICE_LOST，随后 vkQueuePresentKHR 报同样错误。第二轮丢失前 91 ms 有一次 17.019 ms 的成功信号量等待，丢失前 2 ms 仍有成功的 submit 和 present。出错的 semaphore 调用只花 32 µs，代表在调用时发现设备已丢失，不能计为 GPU 卡住的持续时间。截屏复现大面积黑屏和零散旧画面。

第二轮 Manet 成功调用 P95 为 acquire 0.023 ms、submit 0.034 ms、semaphore wait 0.007 ms、present 0.267 ms。在途 Vulkan 峰值 193.2 MiB，首轮 221.9 MiB。第二轮故障后 Android 进程图形内存约 380 MiB，PSS 约 452 MiB、CPU 采样接近零，系统 MemAvailable 约 8.2 GiB。旧的数 GiB 过量分配未复现，因此内存枯竭并非此次设备丢失的必要条件。

Venus 对照约 22 秒，网页回调平均 103.9 fps，截图正常，未出现设备丢失。在途 Vulkan 峰值 224.9 MiB。成功调用 P95 为 acquire 0.034 ms、submit 0.085 ms、semaphore wait 3.558 ms、present 0.880 ms。Chrome 客户端 PSS 约 57–75 MiB，抽样 CPU 约 44–54%，该进程的 Android 图形内存为零，Venus 宿主进程承担实际 GPU 分配，不与 Manet 客户端记账直接比较。Manet 早期失败且窗口视口与 Venus 不完全一致，耗时仅用于定位。下一轮把最后一次成功提交的 VkSubmitInfo 信号值、等待信号值及 Manet kbase 队列 slot/seqno 对齐，区分未完成的 GPU 提交和错误的同步状态。每轮继续保留阶段耗时及资源序列。

### 2026-12-03 · Manet DEVICE_LOST 的原始子队列错误

三轮 Manet 复现均在 Zink DEVICE LOST 之前记录 kbase: CS error 0x1 on subqueue 0。Manet 源码在等待目标 seqno 时读回完成单元的 error 字段，非零时调用 vk_queue_set_lost。0x1 是此完成单元的错误值，当前日志不带原始 GPU 异常类型或地址。平板上的无权限 dmesg 返回 Permission denied，Android 可读日志没有匹配的 Mali fault 记录。

第三轮加入 Vulkan timeline semaphore 值。对同一信号量，目标 14、15 的零命令缓冲提交成功，目标 16 的下一次提交在 13 µs 内返回 VK_ERROR_DEVICE_LOST，前一行就是 CS error 0x1。目标 16 的提交也无命令缓冲，它首次观察到已发生的子队列错误，不能据此归因于该提交本身。之前两轮由 vkWaitSemaphores 首次观察到同一错误。开机阶段 CS_QUEUE_GROUP_CREATE 的 ENOTTY 在顺利提交前已出现，驱动随后回退到 early vertex shading，因此该告警不是本轮立即触发设备丢失的位置。

同时跟踪 VkDeviceMemory 峰值 205.4 MiB，故障后图形 memtrack 约 315 MiB，PSS 约 390 MiB。成功调用的 CPU 时间 P95 为 acquire 0.017 ms、submit 0.034 ms、semaphore wait 0.006 ms、present 0.027 ms，样本量分别为 6、15、4、3。后续需从 Manet 子队列错误分支额外记录已完成序号、目标序号、最后命令流地址和通知 payload。本轮仅用了临时探针，自动后端保持 AUTO。

### 2026-12-03 · Mali 文件描述符与 CSF 错误现场

用仅限诊断会话的 read／ioctl 探针跟踪正式 Manet ICD 的 /dev/mali0。再次复现 subqueue 0 的 CS error 0x1。timeline 值 7 的空提交成功，约 3 ms 后，值 8 的空提交在 9 µs 内返回 DEVICE_LOST。未捕获到故障通知载荷。可见的 ENOTTY 出现在设备初始化和能力探测，故障点没有新的失败 ioctl。

该轮 Vulkan 在途分配峰值 173.4 MiB，故障后图形 memtrack 约 281 MiB，PSS 约 355 MiB，CPU 抽样为 0–7.6%。新增 manet-kbase-csf-error-snapshot.patch，完成单元报错时记录队列目标与 ring 读写位置，并复用已有命令流快照。补丁在本地 Manet 源码快照 c6ffbdc5 上通过 git apply --check。平板实际 ICD 来自 a2a7103fc7f 构件，本轮未替换 ICD，未取得加补丁后的队列快照。

### 2026-12-03 · 与平板现用 Manet 同提交的队列快照

上游 manet-v15-magni-g2-ultra-nx 分支当前为 c6ffbdc5，平板的发布 ICD 来自 a2a7103fc7f。两个版本在 CSF 队列实现上有多处差异。诊断构建使用后者的源码归档，使用板端 ARM64 工具链独立完成 Vulkan ICD 构建。正式 APK 及其中的 ICD 未替换。补丁已通过两份源码的应用检查。诊断会话内覆盖 VK_DRIVER_FILES，Vulkan 和 WebGL 均确认使用 PanVK Mali。

同一 Three.js 页面复现后，kbase 子队列 0 报 0x1。等待目标序号 101，已完成 99，ring insert 19392、extract 19008，active=1，命令流进度 0。最后记录的第 101 项位于 ring offset 19200，命令流 GPU 地址 0x5ffb180000、长度 7600 字节；该项与 extract 对应的未完成项不一定相同。最后一次成功 submit 到首次 semaphore DEVICE_LOST 相隔约 1 ms。故障前 88 ms 有一次 acquire 耗时 21.51 ms，成功调用 P95 为 acquire 0.059 ms、submit 0.055 ms、semaphore 0.011 ms、present 0.061 ms。在途 Vulkan 峰值约 226 MiB，故障后图形 memtrack 约 329–333 MiB、PSS 约 406–410 MiB，CPU 抽样接近零。

这次取得了硬件队列尚未完成的现场，仍未取得具体硬件异常类型。继续定位时应抓 extract 所在的第 100 项和其子命令流，同时拿 c6ffbdc5 跑相同负载，对照队列实现变化能否消除故障。

### 2026-12-03 · Manet 上游 c6ffbdc5 隔离对照

通过 git ls-remote 核对 manet-v15-magni-g2-ultra-nx 指向 c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca。在小米平板独立编译同提交 Manet ICD，应用与 a2a7103fc7f 对照相同用途的 CSF 错误快照补丁，保留同一 Mesa 26.3.1 GLX/EGL/Gallium。启动脚本只为该诊断窗口指定新 VK_DRIVER_FILES；主 APK 的 ICD 仍为 a2a7103fc7f。

同一 Chrome Three.js 场景以 1050×705 视口跑约 78.4 秒，WebGL 确认 ANGLE／Zink／PanVK Mali。网页回调平均 110.0 fps、最低 5 秒均值 105.9 fps，抽样截图图形完整，整段日志未捕获 DEVICE_LOST 或 CS error。旧同提交诊断构建仍能在相同场景复现。最新版 Vulkan 在途峰值 235.8 MiB，Android 采样的进程 PSS 约 378–407 MiB、Graphics 约 301–330 MiB。P95 CPU 调用耗时为 acquire 0.034 ms、submit 0.101 ms、semaphore wait 1.048 ms、present 0.147 ms。该轮未测物理上屏率，也未覆盖 Firefox 硬解、动态缩放及多窗口。临时窗口已关，AUTO 设置保持原样。

### 2026-12-03 · Manet c6ffbdc5 合入 APK 后的回归

从 c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 构建不含 CSF 快照探针的 ARM64 ICD。APK 和平板首次图形会话部署出的 ICD SHA-256 均为 80b345cf6f43fa8de5f6c5167cd574107981ae1b280e5eed86dec6c6c05e56bf。新构件增加的 libzstd.so.1、libxcb-keysyms.so.1、libudev.so.1 已在本轮 Ubuntu 镜像中存在。安装包构建与平板覆盖安装通过，未清除已有 Ubuntu。新建 Linux 应用测试入口沿用相同的硬件会话，验证加载 Manet 并跑通 Three.js。APK 随附构件和会话部署路径已核对，未清空设备做全新初始化测试。

显式选择 Manet 时，Chrome 正式图标新标签页未见黑块。新建入口的同一 Three.js 场景运行至少 26 秒，WebGL 报告 ANGLE／Zink／PanVK Mali，未见 DEVICE_LOST。Chrome、Firefox、Mousepad 正式窗口同时存在并可切换，关闭 Mousepad 后 Chrome 和 Firefox 的任务仍在。当前窗口保持全屏，动态自由窗口缩放尚未验收。

Firefox 临时干净配置用同一 1080p60 样片，VA-API 出帧和 Android c2.xring.avc.decoder 均有日志，确认实际硬解。首次运行对话框遮住了第一次取样区域，重采对话框下方的视频区域，仍有连续两张相隔约 1.3 秒的像素校验相同，随后再变化。配合网页计数停报和掉帧，玄戒硬解卡屏仍待处理。测试后关闭临时窗口、恢复 AUTO，视频硬解兼容模式恢复关闭。

### 2026-12-03 · Mesa Venus 26.3.1 浏览器回归

Guest 从 Mesa 26.2.5 升到 26.3.1。移植补丁为 [26.3.1 vtest](../dependencies/patches/native/tools/venus/mesa-26.3.1-venus-vtest.patch)，其后应用 [缓存内存类型](../dependencies/patches/native/tools/venus/mesa-wsi-cached-types.patch)。26.3.1 已有时间线同步对象的完整释放，保留上游实现，并把 WSI 的 pNext 遍历改用新版宏。Mesa wrap 固定 venus-protocol v1.1.3。宿主保留 virglrenderer 1.3.0（ca50e008），APK 的 renderer、render server、vtest 三件套与既有 CI 构件哈希一致，构建配方含 Android 适配及 pipeline、mutex 销毁修复。

小米平板，用正式 ASL 独立窗口和同一个 Three.js 场景。各浏览器的新旧组使用各自相同视口，Chrome 1050×705，Firefox 1226×645。CPU 为进程抽样均值，100% 约一核，内存是单次 PSS，无长期内存趋势结论。时延是 Vulkan 调用成功样本 P95，单位 ms。图层数据取 SurfaceFlinger 的帧记录，包含窗口自身重绘，不能等同于唯一 Three.js 画面数。该设备未提供可信的逐帧物理呈现时间戳。

| 浏览器 / Guest ICD | Three.js FPS（首轮） | Acquire / Submit / Present / Semaphore P95 | 浏览器 / 宿主 CPU | 浏览器 / 宿主 PSS |
| --- | ---: | --- | --- | --- |
| Chrome 26.2.5 | 96.7 | 0.034 / 0.100 / 0.812 / 3.187 | 65.2% / 67.6% | 395.1 / 520.1 MiB |
| Chrome 26.3.1 | 102.0 | 0.036 / 0.109 / 0.937 / 3.616 | 72.9% / 64.0% | 395.4 / 576.9 MiB |
| Firefox 26.2.5 | 93.0 | 0.062 / 0.175 / 0.441 / 9.522 | 130.9% / 31.9% | 464.4 / 467.0 MiB |
| Firefox 26.3.1 | 92.3 | 0.068 / 0.180 / 0.556 / 9.808 | 112.4% / 31.1% | 458.2 / 435.3 MiB |

候选截图显示两款浏览器都有场景画面，Chrome 前后姿态不同。首轮截图操作造成采样间隔扩大，不用于判定停帧。无截图连续复测约 25 秒，Chrome 图层更新 76.6 次/秒，最长间隔 50.0 ms，Firefox 119.8 次/秒，最长间隔 16.8 ms。Firefox 旧版首轮有欢迎弹窗，CPU 与内存差异只能作为观察值。未测宿主命令环内部分段，以上 Vulkan 耗时只覆盖 Guest 接口边界。候选 SHA-256 为 a7ac78187ac1a085572cf13786aac96b645aadf7bc9a74fad451266309427bec，已打入 assembleDebug 正式入口 APK。

### 2026-12-03 · 正式 APK 覆盖安装与 Three.js 长跑

小米平板通过 adb 覆盖安装 assembleDebug 产物，由 Chrome 和 Firefox 的正式图标打开独立窗口，显式选 Venus，使用同一 Three.js 场景。两款浏览器进程的映射均指向正式部署的 /opt/asl-gpu/libvulkan_virtio.so，板端文件 SHA-256 为 a7ac78187ac1a085572cf13786aac96b645aadf7bc9a74fad451266309427bec，与 26.3.1 APK 构件相同。截图核实两款应用均有场景画面，连续采样未发现停帧。窗口关闭后正式测试的 render server 进程均已退出。

| 应用 | Three.js 视口 | 连续场景上报 | Three.js 平均 / 最低约 5 秒 FPS | ASL 图层更新 / 最大间隔 |
| --- | --- | ---: | ---: | --- |
| Chrome | 1364×669 | 154.0 秒 | 100.5 / 95.3 | 99.9 次/秒 / 41.9 ms |
| Firefox | 1363×727 | 97.7 秒 | 77.2 / 68.8 | 118.9 次/秒 / 41.8 ms |

图层更新包含窗口重绘，不能当作实际生成的 Three.js 帧数。Chrome 连续长跑时，宿主 PSS 在 512.9–732.6 MiB 波动，最后一个样本为 670.0 MiB。Graphics 为 298.0–518.0 MiB，主要是 EGL memtrack。Native Heap PSS 为 88.1–254.2 MiB，最后为 231.2 MiB。预热后总 PSS 多次回落，没有在这轮持续单调上涨。Firefox 宿主 PSS 约 432–470 MiB。

为追查上轮单点 PSS 多出的约 57 MiB，另用同一宿主、同参数和相同 1050×705 视口做 Chrome 旧、新 ICD 对照。第 15 秒新版多 91.4 MiB，其中 Graphics 多 158.3 MiB、Native Heap 少 66.3 MiB。第 30 秒新版反而少 216.0 MiB，第 60 秒新版多 199.9 MiB，其中 Graphics 多 203.1 MiB、Native Heap 少 3.2 MiB。较高的新版快照主要跟随 EGL memtrack 图形内存波动，未复现固定的 57 MiB 差值。缺少逐资源分配追踪，无法把峰值归到某个纹理或交换链缓冲。测试结束恢复自动图形后端，清理临时应用入口。

### 2026-12-03 · Chrome 同视口 Venus 帧率交叉对照

同一台小米平板、同一 Three.js 场景、Chrome 启动参数及 virglrenderer 1.3.0 宿主，比较隔离旧 ICD 26.2.5 和正式 ICD 26.3.1。先按旧、新、新、旧运行，首轮旧版的 Android 窗口视口为 1364×669，单独记为 102.2 FPS，补跑旧版后下表四轮均为 1050×705。每轮有效场景约 38 秒，SurfaceFlinger 图层以 120 Hz 显示周期采样。表中时延为成功调用 P95，分配峰值为探针跟踪的 Vulkan 存活分配，图层统计代表缓冲更新。

| Guest ICD / 轮次 | Three.js FPS / 最低约 5 秒 FPS | 图层更新/秒 | Acquire / Submit / Present / Semaphore P95 (ms) | Vulkan 存活分配峰值 |
| --- | ---: | ---: | --- | ---: |
| 26.2.5 / 同视口首轮 | 102.0 / 100.3 | 102.3 | 0.034 / 0.095 / 0.905 / 3.565 | 223.2 MiB |
| 26.2.5 / 补跑 | 83.6 / 81.1 | 82.9 | 0.034 / 0.102 / 0.771 / 2.742 | 221.1 MiB |
| 26.3.1 / 第一轮 | 102.0 / 101.1 | 102.4 | 0.035 / 0.092 / 0.966 / 3.559 | 232.4 MiB |
| 26.3.1 / 第二轮 | 101.3 / 96.3 | 101.0 | 0.035 / 0.094 / 0.946 / 3.552 | 219.8 MiB |

低帧在 26.2.5 也出现。页面帧率和图层更新一起下降，Acquire 时延几乎相同，Semaphore 和 Present 调用反而更短。低帧轮的 EGL 图形 PSS 约 285–460 MiB，采样附近的 4 秒图层更新持续约 81–84。高帧旧版样本图形 PSS 达 467 MiB 时仍约 103 次/秒。这轮没有证据表明内存峰值触发下降，也无法将先前一次 84.2 FPS 归因到 Venus 26.3.1。内存采样是 EGL memtrack 分类和 Vulkan 分配事件，未跟踪逐次 eglCreateImage 或浏览器任务调度，尚无更具体的慢帧归因。没有改动正式渲染代码，已清理测试入口并恢复自动后端。

### 2026-12-03 · Chrome 84 FPS 的 rAF、Viz 和设备调度对齐

通过同一 Three.js 场景和 Chrome CDP 固定 1050×705，读取 canvas.width 和 height 核实实际渲染尺寸。Chrome trace 和 SurfaceFlinger 图层记录用 MONOTONIC 对齐，Perfetto CPU/GPU 计数通过 clock_snapshot 换算到同一窗口。下表统计约 11 秒重叠区间，Mali 频率为 devfreq 核心时间加权，swap 为 SkiaOutputSurfaceImplOnGpu::SwapBuffers。

| Venus | rAF / Chrome swap / ASL 图层更新（次/秒） | swap P95 | 慢 swap 墙钟 / GPU 线程实际运行中位数 | Mali 核心 |
| --- | --- | --- | --- | --- |
| 26.2.5 | 82.3 / 82.2 / 82.2 | 25.55 ms | 23.36 / 2.29 ms | 510.0 MHz |
| 26.3.1 | 85.1 / 84.9 / 84.9 | 23.79 ms | 21.55 / 2.32 ms | 511.1 MHz |

慢 swap（大于 15 ms）内 Chrome GPU 主线程约 89%–90% 处于睡眠，可运行等待 CPU 的比例约 0%–0.1%。两轮主要承载线程的 CPU 4–7 频率范围均约 1.14–3.43 GHz。补充 CDP 轨迹中，Chromium BeginFrame 的名义节拍约 8.335 ms，Viz 反复记录 Swap throttled，pending_swaps=1、max_pending_swaps=1，未提交轮次也记录 is_waiting_on_main=false。rAF、swap 和 ASL 缓冲更新数近乎一一对应，低帧率已在 Chromium 合成提交节拍出现。观察到 swap 内等待和 Viz 回压，尚未分解到具体 WSI 等待点或栅栏对象。设备 FrameTimeline 将这一轮标为 Display not ON，图层更新不能视为物理扫描输出。保留 26.3.1 和现有实现，测试后恢复自动后端。

### 2026-12-03 · Chrome EGL、Xwayland 缓冲归还与亮屏呈现

同一 Three.js 场景固定并核验 1050×705 WebGL 画布，使用正式 Venus 26.3.1。Chrome 走 EGL/X11，Xwayland 通过 Wayland 交付 DMA-BUF，ASL 走合成拷贝。Chromium GPU trace 显示慢区间进入 NativeViewGLSurfaceEGL:RealSwapBuffers。亮屏通过 SurfaceFlinger 内置屏幕 powerMode=On 核实，实际呈现使用 SurfaceFlinger --latency 第二列的不同时间戳。

| 轮次 | rAF FPS | EGL swap P50 / P95 | 实际呈现 | 最大呈现间隔 |
| --- | ---: | --- | --- | --- |
| 正式 APK，屏幕关闭 | 83.5 | 2.41 / 23.27 ms | 无物理呈现样本 | — |
| 同一 Chrome 进程，亮屏 | 87.9 | 2.30 / 21.04 ms | 87.7 FPS | 33.36 ms |
| 亮屏协议诊断 APK | 102.6 | 2.92 / 13.61 ms | 102.4 FPS | 25.03 ms |

诊断 APK 只对测试入口开启 Xwayland 的 Wayland 日志。用 201 个连续匹配的缓冲 ID 把 Xwayland 客户端与 ASL 主机日志对齐；亮屏高帧区间配对了 1127 个 attach/release，缓冲持有时间 P50/P95/最大为 11.06/17.12/32.12 ms。正式低帧轮约 85.6 FPS 的 ASL 汇总中，合成栅栏等待均值/最大 3.45/21.42 ms，释放调度均值/最大 1.49/14.72 ms，两个统计不能按同一帧相加。平板 Perfetto 未开放请求的三个 DMA fence 内核事件，SurfaceFlinger 的显示端栅栏未提供可关联到客户端 wl_buffer ID 的标识。详细协议采样没有复现超过 20 ms 的 EGL 慢帧，尚不能把慢 swap 归到特定栅栏或缓冲归还。诊断后覆盖恢复正式 APK，SHA-256 与诊断前一致，清理入口并恢复自动后端，物理屏幕保持亮屏。

### 2026-12-03 · 亮屏轻量探针捕获 20 ms 以上 EGL swap

隔离诊断 Xwayland 只记录 Present enqueue、attach、commit、等待分支和 release，用服务端唯一事件 ID 匹配可循环使用的客户端 serial。Chrome trace 缩到 GPU 和 DevTools timeline，CDP 验证同一场景的 WebGL 画布为 1050×705。约 35 秒的亮屏样本中，EGL swap P95 13.88 ms，最长 20.81 ms，SurfaceFlinger 实际呈现 101.7 FPS，最大间隔 33.35 ms。

以最长 EGL swap 开始为 0，调用在 20.81 ms 返回。下一笔 Present 是事件 4999、pixmap 14694709、Wayland buffer 21，Xwayland 在 21.21 ms 收到，在 21.26 ms 提交，在 29.76 ms 收到归还。buffer 21 上次使用的事件 4981 在慢 swap 开始前 78.28 ms 已归还。前一笔事件 4997 在开始前 3.15 ms 提交，21.86 ms 收到归还。事件 4999 的 enqueue 到提交约 0.06 ms，归还发生在 EGL 调用返回之后。这个慢帧的主要时段在 Xwayland 收到对应请求前。ASL 同期可取得合成栅栏等待汇总，仍没有可按此 buffer ID 关联的完成时间戳，因此没有把 EGL 内部等待归因到具体 Vulkan 调用或栅栏，也没有修改释放路径。

早期的隔离探针曾在初始化 vblank 前读取字段引起崩溃，后移探针并重新编译后完成了上述验收。诊断结束覆盖恢复正式 APK，清除了临时入口和 ADB 端口，后端恢复自动，屏幕保持亮屏。

### 2026-12-03 · EGL 内部 Vulkan 与 X11 分段探针

亮屏同场景，CDP 三轮均核验 1050×705 画布，使用正式 26.3.1 Venus 及隔离诊断 Xwayland。探针以同一 MONOTONIC 记录 Vulkan queue submit、present、acquire、fence 和 semaphore，以及 XCB Present 事件、X11 reply、xshmfence 和 Gallium/Venus 条件等待。常规 Vulkan 与 X11 调用只留 0.3 ms 以上，条件等待只留 1.8 ms 以上，日志包含线程 ID。没有改变所测调用的同步语义。

| 轮次 | EGL swap 样本 | 最长 swap | 实际呈现 | 可用的物理呈现采样 |
| --- | ---: | ---: | ---: | ---: |
| Vulkan 与 X11 | 3566 | 18.17 ms | 102.2 FPS | 18.0 秒 |
| 加 Gallium/Venus 条件等待 | 3556 | 15.10 ms | 101.5 FPS | 32.8 秒 |
| 加 X11 同步 reply 和 poll | 5063 | 16.90 ms | 100.8 FPS | 29.4 秒 |

第一轮最长帧相邻 Xwayland Present 4437 在 EGL 开始后 5.21 ms 入队，5.26 ms 提交，约 6.93 ms 时前一帧归还。该 EGL 区间重叠的两个 X11 事件等待分别持续约 6.02、6.18 ms，均在另外的线程，不能相加成主线程的墙钟等待。第三轮最长帧的 X11 Present 等待和 Gallium/Venus 条件等待也发生在不同线程。三轮合计没有复现超过 20 ms 的 EGL 调用，不能把前一轮捕获的 20.81 ms 归到 Zink、Venus 或 X11 的某个同步点。保留现有渲染实现，平板恢复正式 APK、自动后端，物理屏幕亮屏。

### 暂停点 · Chrome EGL 偶发慢 swap

本项暂停，Firefox 硬解冻结验收完成后恢复。正式 APK 保留 Venus 26.3.1。亮屏 1050×705 的同一场景已确认一帧 EGL swap 用时 20.81 ms，Xwayland 在 21.21 ms 收到 Present 4999，随后约 0.06 ms 提交 Wayland buffer 21；该缓冲上次使用在本次 swap 开始前 78.28 ms 已归还。该次延迟位于 X11 Present 请求到达前。后续 Vulkan/Zink、Venus 与 X11 分段探针覆盖 12,185 次 swap，最长 18.17 ms，未能把以上 20.81 ms 与同一次等待调用对应。

恢复时先复用本轮的单调时钟、线程 ID 和唯一 Present ID 方案。针对 EGL 主线程及 Zink 提交线程保留短滚动记录，只在 swap 超过 20 ms 时保存前后窗口。记录进入和离开 Zink flush、Venus 队列提交/栅栏等待、X11 取缓冲或同步 reply 的时间，并记录唤醒关系；按同一帧关联 Present 事件、Wayland buffer ID 和物理呈现。并行线程的等待不能直接相加或据此认定主线程阻塞。确认具体同步点后再改通用实现，构建隔离候选并对照 1050×705 亮屏实际帧率与缓冲完整性，通过后才进入正式 APK。

### 2026-12-03 · Firefox 硬解冻结重新建立基线

从 Chrome 慢 swap 排查切到 Firefox。小米平板正式 APK，自动图形后端，同一段本地 1080p60 视频原速循环，硬解和软解网页视口均为 1226×645。排除 Firefox 欢迎页后，硬解路径日志确认 VA-API 交付，宿主确认 c2.xring.avc.decoder。约 25 秒硬解录屏中，同一视频区最长约 4.08 秒没有明显像素变化，网页统计一次采样为 2591 帧中丢弃 2450 帧，网页仍持续上报。软解对照约 111 秒网页回调中位 60.5 FPS，6626 帧报告丢弃 28 帧。软解录屏起段包含欢迎页，不用其整段估算真实像素帧率。问题按硬解视频停更继续跟踪。

沿用既有同帧 token、PTS 和 VideoSink 日志，先对当前正式版拆分 MediaCodec 完成到取帧、取帧到下一包提交两段。重点核对同步 dequeue 的唤醒和 VA 同步/导出的串行间隔；如果提出通用候选，隔离对照 Firefox 原速、VLC 和 FFmpeg 1200 帧 NV12 校验后再合入。此次没有改解码器，已关闭临时播放窗口及硬解兼容开关。

### 2026-12-03 · Firefox VA 回包到下一包入队的同帧分段

正式 APK 在小米平板以同一 1080p60 片源原速复现，当前 Codec2 实例有 901/901 对连续帧在上一帧取出后才提交下一包。取帧间隔中位/P95 为 20.151/24.026 ms，超过 60 FPS 每帧 16.67 ms，解码 PTS 逐步落后；此前已按 PTS 对齐到 VideoSink 主动丢弃迟帧。当前正式轮排队到 Codec2 完成中位 12.462 ms，完成到 native take 2.714 ms，take 到下一次入队 4.333 ms。

隔离 VA 驱动仅记录 token 与 CLOCK_BOOTTIME，未改变路径。主采样实例中，native take 到 VA 接到回包 1.218/2.727 ms（中位/P95，757 帧），VA 回包到下一次 VA submit 开始 2.528/5.169 ms（756 帧），提交开始到 Codec2 入队 0.383/1.108 ms（756 帧）。分项中位数来自独立分布，不直接相加。VA 桥往返只覆盖部分串行开销，驱动无法提前提交 Firefox 尚未交付的下一包。当前未证实通用修改能把串行路径压进 16.67 ms。

诊断轮约 26 秒 Android 录屏的视频区最长约 5.07 秒未检测到明显像素变化，最低约 5 秒接近零；也仍有网页掉帧，69.2 秒累计自报 3413/3521。录像 ROI 差分是画面变化指标，不能当成逐帧真实上屏 FPS。同步抽样 Firefox 主进程约 7.6–33.3%，ASL 图形进程约 37.0–65.3%，以单核为 100%，不代表全链路 CPU。VLC 在同一正式环境确认加载 vaapi 与 glconv_vaapi_x11，12 秒录屏有画面持续变化，也有迟帧警告，本轮未作逐帧呈现验收。FFmpeg 1200 帧硬解 hwdownload NV12 逐帧 MD5 与软解完全相同。未合入生产修改，已关闭兼容开关。

### 2026-12-03 · MediaCodec 异步出帧实验

[隔离实验补丁](../dependencies/runtime/codec/mediacodec-async-experiment.patch) 使用 NDK 回调接收输入槽和已完成的输出槽，由原有桥接线程执行读取、复制及回包。同步路径作为注册回调失败的兜底。产物只用于本轮真机，未合入正式构建。宿主日志确认 Firefox、FFmpeg 和 VLC 均使用 c2.xring.avc.decoder 且为 async delivery。

同一 1080p60 片源，同 token 比较同步基线与异步候选的中位数：Codec2 完成到 VA 得到帧由 3.993 ms 变为 4.020 ms（P95 7.527 → 7.646 ms），相邻输入包入队间隔由 20.260 ms 变为 20.411 ms（P95 24.039 → 23.658 ms）。异步 737 帧对齐到 VA 回复，未达到 16.67 ms；独立应用 ATrace 未产出 native take 标记，所以本轮以可验证的 VA 收帧时间作为端点。

Firefox 原速录制 47.97 秒，视频区域最低 5 秒没有明显像素变化，连续约 6.23 秒近似静止。网页 55.16 秒样本自报 2783/2935 帧丢弃。抽样 Firefox 主进程平均 21.0%、ASL 图形进程平均 54.7%，以单核 100% 计，不含全部 Firefox 子进程。录像变化率是上屏的像素观察，不能读作真实帧回调率。VLC 12 秒录像有连续画面，60 Hz 采样中 ROI 持续变化，未作逐帧物理呈现或掉帧验收。FFmpeg 1200 帧 NV12 的硬解读回和软解逐帧 MD5 完全一致。Firefox 冻结仍复现，恢复原正式 APK、关闭兼容开关。

### 2026-12-03 · Firefox 硬解低吞吐的上游交叉核对

[Mozilla #1750388](https://bugzilla.mozilla.org/show_bug.cgi?id=1750388#c22) 记录 NVDEC VA-API 约 20 ms 串行解码造成 60 FPS 卡顿，而 mpv 能保持多帧在途。Mozilla [合入的修复](https://bugzilla.mozilla.org/show_bug.cgi?id=1750388#c39) 是持续慢解时切换软件解码。[Firefox 当前源码](https://searchfox.org/firefox-main/source/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp#4193) 在创建视频图像前更新慢解统计，其 VA-API 图像构造仍先导出 PRIME2 再调用 vaSyncSurface。与 ASL 的实测相符之处是串行帧预算；需要核实的推断是当前慢解统计是否覆盖了 ASL 的同步取帧耗时。

[Rockchip VA-API](https://github.com/woodyst/rockchip-vaapi/blob/main/debian/changelog) 有独立的 Firefox 卡顿修复，把等待从 EndPicture 移到同步和导出路径；ASL 已把提交和收帧分开，不能用该改动推定 ASL 能提高吞吐。[Termux:VA 兼容表](https://github.com/lfdevs/termux-va/blob/main/doc/compatibility.md#firefox) 目前将 Firefox 的非 Snapdragon 平台列为不支持，未见可直接移植的玄戒方案。暂停继续盲调桥接，优先对照 Mozilla 慢解统计的实际边界与已有 ASL 日志，再区分软件回退修复和硬解吞吐优化。

### 2026-12-03 · Firefox 161.0 慢解回退计时与真机恢复验证

平板 Firefox 161.0 的 application.ini 标记 BuildID 20261118180411，Mozilla release SourceStamp b00bde68873aedb80bea5c3ff8eba8344b50d3b4。对应 FFmpegVideoDecoder.cpp 在每次 DoDecodeFrame 开始调用 DecodeStart；GTK 硬解在 CreateImageVAAPI 前调用 UpdateDecodeTimes 和 IsDecodingSlow，随后 CreateImageVAAPI 才调用 GetVAAPISurfaceDescriptor 内的 vaSyncSurface。当前等待发生在统计终点之后，下一次 DecodeStart 又重置起点。正式版 RDD 日志中 1623 条统计中位 1.11 ms、P95 2.52 ms，仅 2 条超过帧预算，迟帧计数最高 1，达不到超过 15 帧的回退条件。该统计日志使用 FFVPX 前缀，实际 VA-API 交付日志使用 FFMPEG 前缀。

[Firefox 161.0 Gecko 源码补丁](../dependencies/patches/firefox/0001-include-va-surface-sync-in-slow-decode.patch) 让 VA-API 的慢解统计在构造图像并完成 Surface 同步之后执行，沿用 Mozilla 已有解码错误及软解重建路径。已针对精确源码通过 git apply --check；尚未构建并部署带补丁的 ARM64 Firefox。此处没有改变 ASL 的正式 VA 驱动或其他播放器路径。

独立真机验证使用原版 Firefox 加隔离 VA 测试驱动，在观测到 16 个超过 16.666 ms 的表面后注入一次导出错误，以验证既有回退机制。日志依次确认硬解初始化、MediaFormatReader 禁用硬解、软件解码器初始化。回退后的 33.97 秒录像未见连续冻结，视频区域每秒约有 51.5 次明显像素变化，最长不变约 0.03 秒；网页视频回调中位约 60 FPS。该结果验证回退后的恢复，未验证 Gecko 补丁自动触发的时点。清理了测试窗口和兼容开关，Chrome 未纳入本轮。

### 2026-12-03 · Firefox 161.0 的 Manet 与 Venus 玄戒硬解对照

小米平板使用同一 Firefox 161.0 BuildID 20261118180411、同一 1080p60 H.264 片源原速循环，网页视口均为 1226×645。两组使用独立临时浏览器配置。隔离 VA 驱动记录公开 vaSyncSurface 入口到返回的耗时，未注入解码错误。

- Manet 在正式硬解兼容设置下确认 c2.xring.avc.decoder。计时轮有 6237 次成功同步与 6237 条 VA-API 视频帧记录，同步中位 15.614 ms、P95 19.131 ms、最大 26.267 ms。网页约 123 秒，连续多次报告视频帧回调为零，脚本仍在上报。累计报告丢弃 5832/7340 帧。日志未出现禁用硬解或重建软解码器。
- 正式 Venus 会话选中 Mali Venus，但会话脚本仅为 Manet 启用 VA 显示载体。Firefox 报 vaapitest 无法打开 renderDeviceFD，随后使用软解。
- 隔离 Venus 会话保持 Venus Vulkan ICD，仅给测试进程接上同一 VA 载体，并使用临时 Firefox 配置强制尝试硬解。宿主确认 c2.xring.avc.decoder 取出首帧。公开 vaSyncSurface 返回成功，用时 20.181 ms，随后 RDD 退出，Firefox 报 NS_ERROR_DOM_MEDIA_REMOTE_CRASHED_RDD_OR_GPU_ERR，禁用硬解并重建 H.264 软件解码器。回退后网页约 86 秒样本没有整次采样为零的视频帧回调，回调速率中位约 60.5 FPS。此速率来自网页回调，未作为物理上屏帧率。

目前无法比较两条路径持续硬解的冻结率。Venus 的失败点缩小到首次 VA 同步成功与 Firefox 交付首张 VA 视频图像之间。后续若继续，先对照该首帧的 PRIME 描述符和 Firefox 的 DMA-BUF 图像构造、导入及 RDD 崩溃栈。两组使用的是隔离计时驱动和原版 Firefox，未合入产品修复。测试后关闭临时窗口，恢复自动图形后端并关闭硬解兼容开关。

### 2026-12-03 · Venus 首帧 RDD 崩溃栈

读取平板 Firefox 161.0 RDD minidump 并与平板安装的同一份 Mesa 26.3.1 Venus 二进制反汇编对照。SIGSEGV 地址为 0，栈由 Firefox、Mesa EGL、Gallium/Zink 进入 libvulkan_virtio.so。链接寄存器落在 vn_device_memory_import_dma_buf+0x60，紧随间接调用。对应 vtest 后端声明 has_dma_buf_import=false，且 create_from_dma_buf 回调为空。崩溃发生在玄戒首帧出队和 VA 同步成功之后的 Vulkan 外部内存导入，Manet 不走这条 vtest 导入路径。

26.3.1 vtest 补丁增加能力检查，对不支持导入的渲染器返回 VK_ERROR_INVALID_EXTERNAL_HANDLE，保留支持导入的后端和既有导出路径。补丁已针对本地 Mesa 26.3.1 源码通过 git apply --check。尚未编译上机，未验证该错误返回后的浏览器行为。要持续走玄戒硬解，仍需让 vtest 实现外部 DMA-BUF 导入，或提供已验证的替代帧交接机制。此次未采集两组逐项 PRIME 描述符，也未验证 8K 吞吐。

### 2026-12-03 · Venus 导入保护上机与 Mesa 26.2.5 对照

在平板 Guest 用已有 Mesa 源码和 Ninja 增量编译 26.3.1 Venus ICD。隔离会话加载新 ICD，未替换正式 APK。Firefox 161.0 使用同一段 1080p60 H.264、1226×645 网页视口和临时 VA 配置。VA-API 初始化成功，Firefox 读取 NV12 PRIME 描述符并尝试导入第 0 平面。新建 EGLImage 返回 EGL_BAD_ALLOC，Firefox 记录普通视频解码错误并切换软解，未出现该轮 RDD 崩溃。复测样本约 53 秒，浏览器累计报告 24/3169 帧丢弃，后段视频帧回调约 60 FPS。

单独装载已留存的 Venus 26.2.5 ICD，复用相同 26.3.1 Zink/EGL、Firefox、片源和 VA 配置。旧版同样在第一次导入时使 RDD 退出。旧版 minidump 的 PC 为零，空回调上游栈同样经过 Gallium 与 EGL。此前 26.2.5 的 Three.js 验证没有覆盖导入 VA 解码器分配的外部 DMA-BUF。此对照针对 Venus ICD 版本，不代表把整个 Mesa 组件集合回滚。

当前发布的 vtest 协议只有创建与导出缓冲的相关命令。virglrenderer 有 virgl_renderer_resource_import_blob，render server 已有 IMPORT_RESOURCE，Guest vtest 仍没有外部导入请求、返回资源 ID 和能力协商。后续导入应复用现有宿主 API，在独立候选中验证发送单个 DMA-BUF FD、资源归属和失败清理，并确认宿主 Mali 能导入解码器的实际缓冲。未实现或验证持续硬解，所以本轮没有 Venus 硬解冻结、同步耗时和自动慢解回退的长跑数据。测试后关闭隔离窗口、恢复自动图形后端并关闭硬解兼容开关。

### 2026-12-03 · vtest 外部 DMA-BUF 导入与 Firefox 硬解长跑

Mesa 26.3.1 Guest 和 virglrenderer 1.3.0 Android vtest 使用版本 5 协商外部 DMA-BUF 导入。Guest 在同一个 UNIX socket 发送一份 FD，宿主调用 virgl_renderer_resource_import_blob，按会话关联资源并返回 ID。Guest 的 BO 销毁走既有 unref。宿主继续使用正式 libvirglrenderer 和 render server。两端 ARM64 已编译，使用隔离 APK 和临时 Firefox 配置验收。

小米平板 Firefox 161.0、同一段 1080p60 H.264 原速循环，网页视口 1226×645。宿主日志确认 c2.xring.avc.decoder 持续出帧，Firefox 记录 6186 次成功 vaSyncSurface 及 6186 帧 VA-API 交付。Venus 同步中位 16.201 ms、P95 19.291 ms，Manet 既有同探针结果为 15.614/19.131 ms。约 125 秒 Venus 样本，网页累计丢弃 6342/6441 帧，最长约 21 秒连续无新视频帧回调，期间页面仍上报。无 RDD 崩溃或软解回退。Manet 同样持续硬解且会停更，既有约 123 秒样本报告丢弃 5832/7340 帧。网页回调不是物理上屏帧率。

长跑中三次抽样，主要 vtest 子进程与 render server 的打开 FD 数量在 35–37 和 92–94，末次为 35/92。关闭测试窗口后确认该会话的 vtest 与 render server 进程退出。接收端随后加固为拒绝多 FD / 截断消息并关闭收到的多余 FD；重新编译上机短测至少 1546 帧 VA-API，未见导入失败或 RDD 崩溃。FD 数量是抽样，未覆盖逐个资源 ID 的配对或人为故障注入。

外部导入通过，Firefox 1080p60 播放流畅性未通过。恢复原 APK、自动后端并关闭兼容开关，保留源码补丁与隔离候选。Chrome 未纳入测试。

### 2026-12-03 · Firefox ESR 与 mpv 硬解对照

用 Mozilla 官方 Linux ARM64 Firefox ESR 153.8.0（BuildID 20261117185949），在小米平板的 Manet 会话用独立配置播放同一 1080p60 H.264。玄戒 c2.xring.avc.decoder 持续出帧，Firefox 交付 5225 帧 VA-API。同步耗时中位 17.725 ms、P95 19.441 ms。约 108 秒内网页报告 5125/5221 帧丢弃，最长约 23.2 秒没有新视频帧回调，未自动转入软解。ESR 测试视口 1226×646，先前 Firefox 161.0 为 1226×645。

mpv 在 Manet 原生 Wayland 用同一片源本地文件原速循环、关闭音频，确认 VA-API 和玄戒，不使用软解。74.76 秒收到 4457 个 VA 回包，约 59.62 帧/秒，完整 5 秒区间最低约 58 个回包/秒。3938 次公开 VA 同步中位 1.4045 ms、P95 3.527 ms。mpv 渲染掉帧计数按三次循环重置累计增加 521，解码器掉帧计数为零。回包速率与片源标称帧率均不用于推断物理上屏帧率。这轮没有验证 mpv 实际稳到 60 帧。

相同 token 的提交和取帧对齐后，ESR 5226 次提交没有一次与上一帧同时在途。mpv 4463 次提交中 4455 次与已有帧重叠，在途数中位 6、最高 7。两组共用 VA 驱动、玄戒解码器和 Manet。该结果解释了 mpv 为什么能维持接近 60 个解码回包每秒，也保留了播放端仍会丢帧的事实。

Firefox 161.0 完整官方源码已核对 SHA-512，并在平板隔离目录应用慢解计时补丁。首次 configure 的 Python 原生加速依赖存在版本冲突，使用 Mozilla 的 vendored 模式恢复。第二次 configure 已通过 C/C++ 编译器及链接器探测，定位到 Ubuntu 缺少 ALSA 开发包；已启动补装构建依赖后自动重试 configure 和 build。当前没有带补丁的 Firefox ARM64 可执行文件或 Manet/Venus 回退长跑结果。

2026-12-03 构建续查：Ubuntu 构建依赖已安装，configure 通过 ALSA 和 PulseAudio 探测，随后确认 Gecko 161.0 要求 Rust 1.95.0，Ubuntu 自带 1.93.1。Rust 1.95.0 已独立安装。用平板原生 glibc loader 直接运行 rustc 和 cargo，均能打印 1.95.0；在 ASL 会话的 Linux 路径映射加载环境中，同一 rustc 单线程停在 futex，无法完成 --version。缩小预加载库集合和开启即时符号绑定后仍未得到可用工具链。保留已应用补丁的源码及真机播放脚本，尚无可部署的 patched Firefox。自动后端与兼容模式关闭状态已复原。

### 2026-12-03 · 原版 Firefox 串行硬解的驱动侧优化范围

现有 VA 路径已经用 VDEC_RECEIVE_PENDING 在一次 socket 往返里按 token 匹配输出 surface。宿主内部先 peek 再消费已缓存的 MediaCodec 输出索引，不会为同一帧再调用 dequeueOutputBuffer。MediaCodec 已尝试标准 low-latency、实时优先级和 120 operating-rate，配置成功不证明玄戒接受这些提示。此前异步回调候选未改善实际回包延迟。

仍处在逐帧关键路径上的是 getOutputBuffer、DMA-BUF 写同步开始、NV12 拷贝、写同步结束、releaseOutputBuffer 和 socket 回包。现有真机数据只把 native take 到 VA 回包合计量到中位 1.218 ms、P95 2.727 ms，无法归因到其中某个调用。下一轮可在原版 Firefox 上把这些点按 token 分开计时；如果 releaseOutputBuffer 占比足够，可以在 DMA-BUF 写同步完成后先回包，再归还 MediaCodec 缓冲，使 Firefox 准备下一包与缓冲归还重叠。仍需验证失败处理、解码器生命周期和 NV12 逐帧校验。驱动无法替 Firefox 提前提交尚未送来的下一帧，本次只核对现有数据和源码，未部署新驱动。

### 2026-12-03 · 硬解提前回包与 1080p30 稳定性

隔离候选在 NV12 拷贝及 DMA-BUF 写同步成功后先回包，再归还 MediaCodec 输出缓冲。socket 处理线程仍在接收下一请求前完成归还。DMA-BUF 同步失败不交付帧，EINTR/EAGAIN 重试。仅 VDEC_RECEIVE_PENDING 成功交付采用提前回包。ARM64 编译、APK 安装、真机 FFmpeg 1200 帧 NV12 硬解/软解逐帧 MD5 对照通过。

原版 Firefox 161.0、Manet、玄戒硬解。原 1080p60 片源原速约 78 秒，报告丢弃 3877/4002 帧，最长约 11 秒无新视频帧回调。ATrace 约 2500 帧中，输出读取和拷贝中位/P95 0.629/1.301 ms，回包 0.034/0.131 ms，归还 0.439/1.072 ms。归还已放到回包之后，当前量级不足以消除 60 帧冻结。

同一内容转成 1080p30 H.264 原速循环，无音频。候选约 73 秒报告丢弃 3/2194 帧，旧包对照约 45 秒报告丢弃 1/1349 帧。两组均确认连续 VA-API 帧、无自动回退、无整秒视频帧回调停更。当前稳定结果适用于该 30 帧片源，不能归因于提前回包。保留源码及隔离构件，正式 APK 及自动后端已恢复，兼容模式关闭。Chrome 未测试。

### 2026-12-03 · 含 B 帧的 1080p24/30 稳定性

正式 APK、原版 Firefox 161.0、Manet，使用相同测试内容重新编码为 1920×1080 H.264，24 和 30 FPS 两组均有 B 帧，ffprobe 均报告 has_b_frames=2。两组均初始化 VA-API，随后逐帧同步约 2 秒连续超时，Firefox 转入软解。30 FPS 组第一次超时之前可见三个输入 token 且无 VA 回包。该故障与无 B 帧 1080p30 已通过的稳定性结果应分别记录。

同一 B 帧 1080p30 的 FFmpeg 硬解读回也在 Surface 0x3 同步超时，未完成逐帧校验。mpv 选择 VA-API，仍记录六次 hardware accelerator failed to decode picture。本问题涉及通用驱动路径。源片 SPS 声明 max_num_ref_frames=4、max_num_reorder_frames=2、max_dec_frame_buffering=4。当前 VA 重建以参考帧数作为重排深度。隔离诊断将该片源重建的重排深度单独设为原值 2 并重新编译，FFmpeg 仍超时，Firefox 仍回退，故该字段差异不足以解释失败。未提交硬编码修改。平板恢复自动后端并关闭兼容模式。

### 2026-12-03 · Codec2 完成到同步取帧的唤醒分段

原版 Firefox、Manet、玄戒、原速 1080p60。隔离 APK 加 ATrace，按 MediaCodec 输出 token 匹配 1200 帧，并用同线程调度事件切分。1196 帧在 Codec2 onWorkDone 标记出现前已进入 dequeueOutputBuffer。中位/P95 为：入队到 onWorkDone 标记 12.593/14.611 ms，标记到取帧线程最后一次唤醒 2.618/5.825 ms，唤醒到首次上 CPU 0.014/0.221 ms，上 CPU 到 API 返回 0.034/0.074 ms。最后一次唤醒是调度代理指标，尚未把具体 MediaCodec Handler、回调派发或 BufferChannel 的工作分开。主要可见等待发生在线程被唤醒前，提高 ASL 接收线程优先级只能影响唤醒后的少量时间。

本轮仅增加诊断探针。Firefox 仍在持续交付 VA-API 帧，但网页约 42 秒报告丢弃 2037/2157 帧。已关闭测试窗口、恢复原 APK 和自动后端，兼容模式关闭。

### 2026-12-03 · MediaCodec 输出前的框架拷贝

复用同一次 Firefox 1080p60 Perfetto 数据，在同一 token 的 CodecLooper 调用栈上匹配 1875 帧。中位/P95（ms）：onWorkDone 到取帧 2.716/5.657，sendOutputBuffers 2.423/5.256，其中框架 ImageCopy NV12→NV12 为 2.037/4.783，GraphicBlock map 为 0.220/0.310。sendOutputBuffers 返回到取帧只剩 0.182/0.684。该拷贝位于 MediaCodec 字节缓冲输出路径，早于 ASL 自己将输出拷入 VA DMA-BUF 的环节。

用同一 MP4 在平板运行独立 NDK Surface 探针，先后配置 AImageReader PRIVATE GPU 采样和 YUV_420_888 CPU 读取，两组均成功创建玄戒解码器和输出块池，均提交六个输入后停在无输出。尚无 AHardwareBuffer 或 Surface 延迟样本。探针使用容器的原始码流，未附加 ASL 重建参数，当前结果也不能确定是否为 Surface 配置本身限制。先对照相同探针的字节缓冲输出和多帧输入，确认首帧并取得可用 AHardwareBuffer，再评估 VA 导出，未改正式 APK。

### 2026-12-03 · Surface 探针的字节缓冲基线对照

同一独立 NDK 探针允许多输入包在途，对照 byte buffer、PRIVATE GPU Surface 和 CPU 可读 YUV Surface。原 MP4 和此前能在 ASL 中稳定播放的 1080p30 控制均在独立探针中入队六包后无输出，ASL 应用 UID 下的 byte buffer 和 PRIVATE 对照同样未出帧。用现有 ASL VA 路径硬解该 1080p30 控制的 120 帧成功，并抓取重建后的 H.264。将其重新封装进 MP4，或按 ffprobe 解析的 Annex B access unit 回放给独立探针，仍未复现可用的 byte buffer 基线。此处原始包的边界经过重解析，且探针调用路径和正式桥不同。

独立探针的失败不能用来判断 Surface 本身是否支持。下一次隔离对照应放到已验证出帧的 ASL MediaCodec 会话内部，保留原有提交、取帧和时序，用配置开关只替换输出目标。正式 APK、自动后端和兼容模式关闭状态已恢复。

### 2026-12-03 · 正式解码桥的 Surface 首帧

隔离诊断 APK 在已验证的 ASL VA 解码桥里只替换 MediaCodec 输出目标，保留配置、输入和 VA 取帧入口。用此前可稳定硬解的 1080p30 片源，玄戒 c2.xring.avc.decoder 在小米平板连续交付前四个输出 token。每个输出 releaseOutputBuffer(render=true) 后，PRIVATE GPU AImageReader 成功取到 AHardwareBuffer，时间戳按 token 对应，缓冲报告 1920×1088 与格式 0x23。诊断分支取得缓冲后主动返回错误，尚未向 VA 导出，FFmpeg 因此无法输出画面。独立探针之前的停顿在 MediaCodec 出队前，正式桥换 Surface 能出帧，不能据此解释独立探针具体哪项输入或调用差异导致停顿。

此前记录的 2.037/4.783 ms 框架 NV12 拷贝在 ASL 图形进程的 CodecLooper 内执行。Surface 避开应用端字节缓冲读取路径，是否确实少拷贝、是否能保留 DMA-BUF 同步和正确布局、以及 CPU 能降多少，仍需在连续交付后同片源 A/B 计时。该收益仅针对视频解码输出相关 CPU。原 APK、自动后端及关闭兼容开关已恢复。

### 2026-12-03 · Surface 连续交付与 CPU 可读路径的成本

隔离候选使用 CPU 可读 YUV_420_888 AImageReader，在正式桥中按 token 验证时间戳，读取 crop、行跨度和像素跨度，拷入原有 VA NV12 DMA-BUF。小米平板玄戒缓冲报告 1920×1088、行跨度 1920/1920/1920、像素跨度 1/2/2。FFmpeg 读回 120 帧与软解 NV12 逐帧 MD5 一致。原版 Firefox 161.0 在 Manet 以 1080p30 原速循环约 48 秒，1457 帧 VA-API，网页掉帧 4/1438，无整秒停更或软解回退。

同一原始 1080p60，约 48 秒中仍有 29 秒无新视频帧回调，网页掉帧 1752/1820。vaSyncSurface 中位/P95 26.918/50.756 ms。1590 帧 ATrace 中，renderOutputBufferAndRelease 为 0.383/1.080 ms，返回到 VA 回包为 14.348/37.940 ms。后者包含等待 AImage、读取平面以及 NV12 拷贝，目前没有把三项独立计时。候选图形进程未出现此前 Codec2 的 ImageCopy NV12 和 copyToMediaImage 标记，CPU 可读 Surface 路径把主要成本转移到后续交付，未证明 CPU 有净收益。直接导入 GPU 缓冲仍未验证。已恢复正式 APK、自动后端并关闭兼容模式。

### 2026-12-03 · Mali 直接采样玄戒解码 AHardwareBuffer

隔离 APK 延续正式 VA 解码桥的输入链路，PRIVATE GPU AImageReader 取得 1920×1088 的解码 AHardwareBuffer。宿主 Android EGL 用 EGL_NATIVE_BUFFER_ANDROID 导入，绑定 GL_TEXTURE_EXTERNAL_OES，Mali-G2-Ultra-NX MC16 通过外部纹理着色器采样。前三个 token 导入与绘制均返回无错误，16×16 诊断渲染目标均有 256 个非黑像素，哈希依次 c51c1f90、b21d94a1、7b89f3ea。探针只读回 GPU 绘制后的诊断小图，从未 CPU 映射解码缓冲。哈希证明实际采样内容变化，未做颜色精度或全帧校验。

缓冲仍由当前 AImage 持有，GPU 采样及诊断读回完成后才销毁并归还。诊断结束主动终止 VA 交付，所以没有导出给 Linux 应用、长跑延迟或 CPU 数据。待建立标准 VA PRIME 或 GPU 消费路径，验证格式、同步与跨帧寿命；Android EGL 能采样不代表 Linux VA 能直接导入。恢复原 APK、自动后端和关闭兼容模式。

### 2026-12-03 · 解码 AHardwareBuffer 的 EGL 与 Vulkan PRIME 能力

小米平板隔离 APK 对已成功导入并由 Mali 采样的玄戒解码 EGLImage 查询 Android EGL 扩展。EGL_MESA_image_dma_buf_export、EGL_EXT_image_dma_buf_import 和 modifiers 均未公布，EGL_ANDROID_native_fence_sync 已公布。因此未能从 EGL 获得可供标准 VA PRIME 使用的 FD、FourCC、跨度、偏移或 modifier。

Android Mali Vulkan 公布 AHB、external_memory_fd、external_memory_dma_buf 和 DRM modifier 扩展。对 NV12 与 RGBA8 的采样用途查询 DRM modifier，线性布局及可用 modifier 返回 externalMemoryFeatures=IMPORTABLE、exportFromImportedHandleTypes=0，只声明 DMA-BUF 导入，未声明将 AHB 转为可导出 DMA-BUF。查询是格式能力，不等于执行了 Vulkan AHB 导入或重导出。正式 APK 已恢复。保留原分配器生成 VA DMA-BUF 的方案仍可试用，即宿主 GPU 采样解码 AHB，再写入预先分配且已验证可导入的 VA 缓冲。该 GPU 转拷路径还未上机，也没有 CPU 或耗时收益数据。

### 2026-12-03 · Mali 写入 VA 同类线性 DMA-BUF

使用 Android NDK 独立 Vulkan 探针在小米平板运行。通过 ASL 解码缓冲使用的 /dev/dma_heap/system 分配 1920×1088 NV12 大小（3,133,440 字节），让 Mali-G2-Ultra-NX MC16 以外部 DMA-BUF 导入，缓冲用途为 TRANSFER_DST 与 STORAGE_BUFFER。用 vkCmdFillBuffer 交替写入 120 种已知模式，逐次等待 Vulkan fence，再按 DMA_BUF_IOCTL_SYNC READ START/END 读回校验全部 783,360 个 32 位字。首轮全部一致，提交到 fence 中位/P95 1.257/1.346 ms。该时间仅代表已知模式写入与同步，不包含采样、视频转拷、VA 回包或 CPU 校验。

这个探针验证 GPU 可以写入 ASL 同类分配并按线性字节布局交付数据。还需要把真实解码 AHardwareBuffer 的 Y/UV 连接到 GPU 源路径，向标准 VA 导出并用视频逐帧校验。未改正式 APK 和默认图形后端。

### 2026-12-03 · Mali 将玄戒解码 AHB 转写到 VA 线性 NV12

小米平板隔离 APK 用 PRIVATE AImageReader 接收 c2.xring.avc.decoder 的 1920×1088 AHardwareBuffer。Mali Vulkan 用外部格式 0x107 和 identity 采样读取 Y、Cb、Cr，由 compute shader 打包写入已有 VA 线性 DMA-BUF。等队列完成才归还 AImage 和回复 VA。解码源未走 CPU 平面读取。FFmpeg 使用同一段 1080p30 H.264 做软解和 VA-API 硬解读回，120 帧可见 NV12 数据的逐帧 MD5 全部一致。

原版 Firefox 161.0、Manet、同一视频原速循环、1226×645 CSS 视口。常规轮采样 58.25 秒，视频帧回调速率中位 29.91，预热后最低单秒 28.80，浏览器统计掉帧 2/1741，未观察到整秒停更。计时轮采样 63.34 秒，同为 29.91 帧/秒中位，最低单秒 24.98，掉帧 154/1895，未观察到整秒停更。两轮均通过 Firefox VA-API 日志或宿主解码回包确认硬解。视频帧回调为浏览器侧观测，未独立统计 SurfaceFlinger 实际呈现。

计时轮原生转写 1919 次，中位 16.286 ms，P95 21.577 ms，最大 30.973 ms。耗时包含 AHB 和 DMA-BUF 导入、逐帧 Vulkan 对象创建、提交及队列等待，不是纯 GPU 时间。Android 图形壳进程 dev.asl:x11 以 2 秒间隔采样 22 次，CPU 中位 78.75%，P95 84.5%，峰值 85.5%，100% 表示一个逻辑核。该进程同时包含图形和编解码桥。计时轮掉帧高于常规轮，目前不能归因于日志或 GPU。未验证 1080p60 稳定性。

可复现代码位于 dependencies/runtime/codec/experiments/mali-ahb-nv12。下一轮优先复用转换、管线、命令池和按生命周期管理的导入缓冲，分别量化 CPU 建对象开销和 GPU 栅栏等待，再做同条件无日志 CPU 对照。已恢复正式 APK、自动图形后端和关闭编解码兼容模式。

### 2026-12-03 · Mali AHB 至线性 NV12 资源复用

在隔离 APK 上按解码实例复用转写管线、描述符、命令池、命令缓冲和栅栏，源 AHB 和目标 DMA-BUF 分别缓存，等 GPU 完成后才归还源图像并回 VA。两边均命中的 5786 次转写中，CPU 查找与准备中位/P95 0.011/0.022 ms，命令录制与提交 0.104/0.233 ms，提交返回后等待栅栏 1.867/7.349 ms。统计来自平板 FFmpeg 与 Firefox 测试期间的原生日志。上一版整体转写中位 16.286 ms，采样范围有差异。

同一 1080p30 H.264 素材的 FFmpeg 前 120 帧 NV12 与软解逐帧匹配。将素材循环并按 passthrough 时间戳比较 1200 个帧哈希，1192 帧一致，首个循环尾部零基索引 592–599 不一致。上一版逐帧建对象的 APK 用同一命令出现完全相同的八个索引，未发现缓存引入新的不一致。尾帧原因尚未定位。

原版 Firefox 161.0、Manet、1226×645 CSS 视口，原速循环采样 152.78 秒。浏览器视频帧回调中位 29.93 帧/秒，最低单秒 28.77，掉帧 1/4577，无整秒停更。ASL 图形壳进程 58 次 2 秒 CPU 采样的中位/P95/峰值为 49.5%/52.0%/53.5%，100% 为一个逻辑核。上一轮诊断 APK 的中位为 78.75%，两轮采样时长不同。

Android 亮屏时录制近 18 秒合成输出，对避开 Firefox 欢迎浮层和网页统计文字的视频区域去重，观测到约 30.10 次画面更新/秒，最长间隔 50.94 ms。SurfaceFlinger latency 的第二列为固定旧值，Perfetto 没有收到 FrameTimeline 样本，因此录屏只验证 Android 可见输出，物理面板呈现帧率未独立测得。正式 APK、自动后端与关闭编解码兼容模式已恢复。

### 2026-12-03 · VA 解码上下文结束时排空待交付帧

小米平板使用同一段 600 帧、1080p30、无 B 帧的 H.264 素材。单轮 FFmpeg 的 600 帧软硬解校验完全一致。FFmpeg 同次运行循环两轮时，旧驱动的第一轮 PTS 592–599（以 1/30 秒为单位）失败，第二轮完全一致。软解第一轮和第二轮一致。绕过 Mali、使用正式版 MediaCodec 字节缓冲的结果在同一组 PTS 失败。

在 VA 上下文销毁时记录了仍待交付的 8 个表面，桥接 token 为 593–600。Token 是 VA 自己的提交编号，与本次输入的 FFmpeg PTS 相差 1。原实现把这些表面直接置为空闲，随后 hwdownload 对这些表面同步时得到成功，却读出旧内容。现实现仅在仍有待交付帧时排空旧 MediaCodec，在按 token 写入对应 VA 表面后保留 READY 状态。排空未能完成的表面返回解码错误。Mali 路径仍校验 AImage 时间戳、等待写入栅栏，再回复对应 token。

正式 VA 驱动源码和 APK 内 ARM64 驱动产物已更新。在复用版 Mali 候选上，FFmpeg 循环 1200 帧的 framemd5 整文件与软解完全相同，含每帧 PTS。复现参数为 `-stream_loop 1 -an -fps_mode passthrough`，软解用 `-vf format=nv12`，硬解用 `-hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi -vf hwdownload,format=nv12`。

同一素材、同一 1226×645 CSS 视口，原版 Firefox 161.0 使用 Manet 与 Mali 转写候选，原速循环 152.69 秒。VA-API 持续出帧，视频回调中位 29.94 帧/秒，最低单秒 28.83，掉帧 6/4575，未观察到整秒停更。ASL 图形壳进程 48 次 CPU 采样的中位/P95/峰值为 50.5%/52.0%/54.0%，按单核 100%。前一轮为 49.5%/52.0%/53.5%，中位增加 1 个百分点，P95 持平。

正式 APK 通过默认 VA 驱动安装路径加载新驱动，使用正式字节缓冲后端重新通过 1200 帧与 PTS 全量校验。测试窗口已关闭，保留含修复的正式 APK，恢复自动图形后端与关闭编解码兼容模式。

### 2026-12-03 · 正式 APK 启用 Mali 转写与缓冲复用

正式 APK 同时更新 Android 解码桥和 Ubuntu VA 驱动。现代 VA 会话按
Mali Vulkan、DMA-BUF 导入能力、NV12 布局和 Surface 启动结果选择
转写路径，复用管线及导入缓冲。旧协议和启动探测不通过时使用
MediaCodec 字节缓冲。活动会话转写失败会报解码错误，后续会话
在同一桥服务里使用字节缓冲。两条路径均依赖现有编解码兼容开关。

小米平板上用正式 APK 测试自动图形后端，实际选择 Manet。FFmpeg
使用正式 VA 驱动走 Mali 验证 1200 帧 PTS 与 NV12 哈希完全匹配。
同一个宿主 APK 通过旧协议显式选择字节缓冲，也通过同一校验。

从正式 Firefox 图标入口启动 /usr/bin/firefox，原有配置直接打开
同一 1080p30 测试页。Android 日志在每轮回绕后均确认
c2.xring.avc.decoder 和 Mali NV12 首帧交付。163 秒视频帧回调
中位 29.94、最低单秒 28.83 帧/秒，掉帧 2/4878，未观察到整秒停更。
图形壳 CPU 65 次采样的中位/P95/峰值为 50.5%/52.5%/53.5%，按单核
计。前次隔离构建为 50.5%/52.0%/54.0%，本次 CSS 视口为
1363×695，前次为 1226×645。测试页和窗口已关闭，保留正式 APK、
自动图形后端，恢复原来关闭的编解码兼容开关。

### 2026-12-03 · 正式 Mali 转写回归 VLC、mpv 和 Chrome

小米平板使用正式 APK、自动图形后端（选中 Manet）和同一段 1080p30 H.264 素材。静音原速循环，三款分别约 125 秒。VLC 选择 VA-API，mpv 使用 Wayland/OpenGL 与 VA-API，Chrome 使用已验证的启动参数指定 /dev/mali0 和 X11，并用隔离配置。宿主日志确认三款均创建 c2.xring.avc.decoder，并交付 Mali NV12 首帧。Chrome 日志另有 VaapiVideoDecoder 创建记录。

| 应用 | Mali 路径录像像素更新/秒 | 最长像素更新间隔 | 播放端掉帧 | ASL 壳 CPU 中位 Mali / 字节 | 播放器 CPU 中位 Mali / 字节 |
| --- | ---: | ---: | --- | ---: | ---: |
| VLC | 29.89 | 125 ms | 36 秒对照中两边播放器均报 0 | 40.0% / 49.0% | 13.0% / 13.0% |
| mpv | 29.81 | 151 ms | Mali 长跑和字节对照均为 0 渲染、0 解码掉帧 | 30.5% / 43.5% | 19.0% / 22.0% |
| Chrome | 29.97 | 91 ms | Mali 1/3715，字节 0/1172 | 30.5% / 44.5% | 27.5% / 29.0% |

每款 Mali 录像约 46 秒，字节缓冲控制录像约 26 秒，裁掉 UI 后按视频像素变化去重。两条路径均未检出黑屏或整秒停更。字节缓冲控制由旧版 VA 客户端显式选择，仍走玄戒硬解。三款的字节缓冲视频区更新分别为 29.90、30.01、30.07 次/秒。VLC 另用 oldrc 统计进行等参数的短轮 CPU 对照，长轮的 Lua CLI 空输入诊断干扰播放器 CPU，表中的 VLC CPU 来自短轮。CPU 以单核 100% 计。Chrome CPU 为采样中可见浏览器进程合计，ASL 列为图形壳，不含 Android 编解码服务。录屏表明 Android 合成画面变化，数据不等同物理面板扫描或逐帧呈现。未改代码、系统权限或正式 APK，测试窗口已关闭，恢复原来关闭的编解码兼容开关。

### 2026-12-04 · 正式 APK 的 1080p30 B 帧入口回归

同一小米平板的正式 APK、自动选择 Manet。素材 asl-stability-bframes30.mp4 为 H.264 High、1920×1080、30 fps、600 帧，ffprobe 确认 has_b_frames=2。FFmpeg 正式 VA-API 路径使用玄戒和 Mali 转写并交付首帧，但 hwdownload 在同步表面时仍报 VA_STATUS_ERROR_TIMEDOUT（38），只完成前 2 帧。旧 VA 客户端选择字节缓冲后同样超时。试了 1、4、8 解码线程均可复现。

独立探针通过同一正式宿主桥，按原始 Annex B AU 喂入，使用解码输入编号映射 FFprobe 的源 PTS，收到 600 帧，按 PTS 排序后的可见 NV12 与软解逐帧一致。直接送入时，前几个返回 token 为 1、2、4、5、3，分别在提交第 3、4、5、6、7 个 AU 后出现。导出 VA 重建候选的 600 个 VCL NAL 与原始切片逐字节一致，该候选码流软件解码的 600 个可见 NV12 哈希也一致。Android 公开的玄戒厂商参数没有发现等价于 Qualcomm picture order 的公开开关。

隔离试验分别检查了 VA 等待期间让出驱动锁、PPS 默认参考列表、传入原始 SPS/PPS 和 POC 时间戳。个别运行正确交付 596 或 598 帧，所有已交付帧都匹配，但启动或尾部同步仍可能超时。同时把 1200 帧输出上限置于第三轮输入之前做循环验证，仍未通过。当前证据范围落在标准 VA 路径的提交、重排与排空交界，还未定位唯一根因。所有试验性源码变更已撤回，正式 APK 未替换。未启动四款播放器长跑，测试结束后恢复兼容开关关闭。

### 2026-12-04 · B 帧同 PTS 的 VA、玄戒与 Mali 分段证据

解码编号以原始 FFprobe 包 PTS（时间基 1/15360）映射。正式链路的诊断构建在 VA 表面 3 等待 token 4 超时，源 PTS 1024（66.667 ms）。包 5 已成功进入 MediaCodec，超时前已提交到 16。token 1 和 2 均有玄戒输出、Mali 时间戳校验与完成标记、宿主回包和 VA READY。token 4 没有任何玄戒输出，也没有进入 Mali；X_VPU 同期报 RefPicListReordering 的 Too many reordering commands、DEC_NALU_HEADER_ERROR 和 DEC_SLICE_DATA_ERROR。该轮后续 EOS 只收到空 EOS，没有追回 token 4。原始 Annex B 直送对照在提交第 5 包后成功输出 token 4，整段 600 帧校验通过。

原始 PPS 的 L0 默认参考索引为 1，旧 VA 重建从 IDR 取到 0。只在隔离 Guest 驱动中按当前画面有效参考数重建 PPS 后，相同 PTS 的 token 4 在玄戒出帧、Mali 转写和 VA 回包均通过。单轮 596/600、两轮 1196/1200，所有已交付帧的 NV12 哈希按 PTS 对齐均一致。第一轮回绕前的 600 帧在两轮测试中全部通过。

候选剩余失败集中于最终 EOF。单轮与循环最终段都在已提交 600 包时等待 token 596（本轮 PTS 305152，19.867 秒）。FFmpeg 的 hwdownload 已经等待超时，VA context 销毁才触发 MediaCodec EOS，随后看到 token 596、598、600、599 的真实输出，Mali 转写完成且同 token 回包。VA 现有交互没有在这次同步之前把解码 EOF 传到宿主。启动 PPS 修正与最终排空是本轮分别观察到的两个问题。逐画面 PPS 候选还需覆盖多切片和参数集变化，未合入正式驱动。两种 FFmpeg 校验仍差最终四帧，按门槛未启动四款播放器长跑。平板恢复正式 APK、AUTO 后端和关闭兼容模式。

### 2026-12-04 · 通用 PPS 重建和 FFmpeg 排空边界

Ubuntu VA 驱动现在读取切片头的 PPS ID 和参考数覆盖标志。每张图先汇集各切片，只从未覆写的切片推导默认参考列表。在访问单元提交前生成对应 ID 的 PPS。IDR 同时重新生成 SPS。有效默认值冲突会报 VA 参数错误。正式 APK 的 ARM64 VA 驱动已同步更新。

小米平板经玄戒和 Mali NV12 路径，用两段各 75 帧 H.264 拼接校验。两段均带 B 帧且每帧四切片，PPS ID 为 2 和 3，参考帧配置分别为 2 和 4。trace_headers 验证了切片起点 0、2040、4080、6120 和两个非零 PPS ID。拼接后附第三段用于保持连续输入，校验前两段，共 150 帧，NV12 和 PTS 与软解完全一致，跨参数集切换成功。正式 APK 默认装载路径复测 150/150 通过，安装驱动 SHA-256 与 APK 内资产一致。无 B 帧旧素材两轮循环 1200/1200 也通过。

原有 B 帧素材的原版 FFmpeg 单轮和两轮循环分别完成 596/600、1196/1200，已交付部分 NV12 和 PTS 全部相同。最终 EOF 均仍缺四帧。FFmpeg 通用解码入口在 avcodec_send_packet 空包时进入 drain，H.264 的 h264_decode_frame 空包分支直接调用 send_next_delayed_frame，释放 H.264 自己的延迟队列。VAAPI 的 vaDestroyContext 在 uninit，hwdownload 在帧映射前调用 vaSyncSurface，现有 VA 解码接口没有对应解码 EOF 通知。可行改动点是 FFmpeg 真正知道最后一个 AU 已提交的后端 drain 回调，先向 ASL 桥传显式结束信号，然后返还延迟帧。也可以在隔离验证中从这个生命周期点提前结束 VA context 并保留已分配的输出表面，验证现有 teardown 排空契约。未加入推测 EOF 的超时逻辑。两种 B 帧完整校验未通过，未开始播放器验收。平板保留 PPS 修复 APK，恢复关闭编解码兼容模式。

### 2026-12-04 · 隔离 FFmpeg 显式 EOF 真机通过

使用独立编译的 FFmpeg 8.0.1。H.264 解码端收到空包后，在返回延迟 AVFrame 之前结束当前 ASL VA 上下文。正式 ASL APK 使用此前的 PPS 修复和现有 teardown 排空链路。FFmpeg 只在匹配 H.264 VA-API 和 ASL VA 驱动的会话调用该实验路径。

同一段含 B 帧的 1080p30 H.264，单轮 600 帧和循环 1200 帧的软硬解 framemd5 文件逐字节相同，包含 PTS。libva trace 在三个段分别记录 600 次成功 vaEndPicture，最后一次提交到 vaDestroyContext 成功返回分别为 38.888、38.741、36.976 ms。与宿主对时后，三个段的玄戒输入 EOS 分别比此前超时位置的 vaSyncSurface 早约 116、122、115 ms。玄戒日志也记录了每段的输出 EOS。首帧日志确认使用 Mali NV12 转写。三次均由 FFmpeg 明确收到 EOF 触发，未等待 VA 同步超时。

隔离补丁和复测命令保存在 dependencies/runtime/codec/experiments/ffmpeg-asl-eof。正式通用方案需将客户端 EOF 信号与 VA 上下文销毁拆开。FFmpeg 可以在硬件解码后端统一传递，驱动把显式排空映射到已有 VDEC_DRAIN，seek 或重启另走重置。四款播放器和正式 APK 未做修改，恢复关闭编解码兼容开关。

### 2026-12-04 · ASL VA 显式排空、seek 重置与正式 APK 回归

ASL VA 驱动提供通过 vaGetLibFunc 查询的 vaASLDrainDecodeV1 和 vaASLResetDecodeV1，分别调用 VDEC_DRAIN 和 VDEC_FLUSH。显式排空从 FFmpeg H.264 最后一个 AU 处理完后的空包分支进入，VA 上下文和已填充表面保持有效。排空失败返回解码状态，未交付表面失效。重复 EOF 进入同一已完成操作，宿主只收到一次 EOS。seek 独立重置，旧客户端的销毁时排空兼容路径仍保留。已显式排空的上下文在销毁时不重复排空。

隔离版 FFmpeg 8.0.1 通过可选函数查询调用两个接口。为帧线程保存的硬件后端状态加上暂停工作线程后的 flush 回调，实际进入了 VA 重置。通用驱动产物打包安装后，从正式路径装载，SHA-256 与 APK 资产相同。四款播放器的构建及启动配置未改动。

小米平板以同一带 B 帧的 1080p30 片源复测。单轮 600/600 帧与循环 1200/1200 帧的软硬解 framemd5 整文件一致。最后 AU 提交完成后，单轮、首次循环及最终尾部均有 C2X 输入 EOS 记录。单轮玄戒收到 EOS 在本地时间 14:08:32.911，此前超时帧 PTS 305152 于 14:08:33.025 进入 vaSyncSurface，间隔 114 ms。循环首轮同项 14:08:37.335 至 14:08:37.458，间隔 123 ms。

seek 探针用同一个 FFmpeg AVCodecContext，先取 80 帧，再回到 0 取完整 600 帧，EOF 后再 seek 到 10 秒取 300 帧。两次均记录显式 ASL reset 及玄戒 flush，随后 FFmpeg 可以重建原生解码上下文。三个阶段共 980 帧，软件与玄戒/Mali 的 NV12、PTS 逐条一致。正式 APK 保留，兼容开关恢复关闭。

### 2026-12-04 · 玄戒解码顺序探针与免改应用的约束

小米平板以 MediaExtractor 读入 600 帧带 B 帧的 1080p30 H.264，给 c2.xring.avc.decoder 直接提交原始访问单元。把输出时间戳映射回输入访问单元编号。默认 PRIVATE ImageReader Surface 的返回顺序开头为 1、2、4、5、3。喂完整段并等待输出稳定，只收到 598 帧。提交真实 EOS 后，最后才收到编号 600、599。探针未调用 VA-API，可区分 MediaCodec 输出与 ASL 表面匹配。

Surface 对照覆盖 Android low-latency、玄戒厂商参数 idr-output-immediately=1、num-out-dir=0 和 1。另以输出重排参数和字节缓冲加 num-out-dir=1 测试。所有对照仍按显示顺序交付，EOS 前 598 帧、之后补齐 600 帧。设备 CCodecConfig 日志识别两种玄戒厂商参数；尝试的 output-reorder-depth 与 output.reorder.depth 字符串没有 C2 映射。结论限于当前固件和已测介面，没有发现可用的逐图片提前交付开关。

设备有 /dev/xring_vdec，属 system:camera，ASL 同 UID 的 run-as 检查未获读写访问。当前配置没有标准 /dev/video* 或 /dev/media* 节点。未改设备权限、系统组件、APK 或应用。由于没有通过解码顺序的前置验证，没有引入 VA 写回改动，也没有把隔离 FFmpeg 的既有结果记作原版 FFmpeg 600/1200 或 seek 通过。用户要求正式解法限定在 ASL 自己维护的驱动和运行时，不维护通用应用补丁。

### 2026-12-04 · DroidSpaces 直通对照及 FFmpeg 临时兼容入口

DroidSpaces 通过 /dev/video32 直接使用高通 msm_vidc 的 V4L2 解码接口，设备权限由其平台提供。小米平板从实际 ASL 图形会话（untrusted_app_34，UID 10290）以 O_RDWR|O_NONBLOCK 打开相应设备。/dev/video0、/dev/video32、/dev/media0 均返回 ENOENT；玄戒私有节点 /dev/xring_vdec 返回 EACCES。当前 Manet 的 Mali-G2-Ultra MC16 枚举未见 Vulkan Video H.264 解码扩展。这些结果限制于当前固件和普通应用权限。没有修改节点权限、系统组件和播放器。

在平板 Ubuntu 把已有的显式排空 FFmpeg 8.0.1 最小构建安装到 /home/asl/.local/bin/ffmpeg-asl-eof。系统命令仍解析至 /usr/bin/ffmpeg，版本 8.0.1-3ubuntu2。没有改变默认 FFmpeg 或播放器配置。独立入口在小米平板复测同一段 1080p30 B 帧素材，单轮 600/600，循环 1200/1200，帧哈希和 PTS 与软解完全一致。相同补丁版 libavcodec 的 seek 探针 80 + 600 + 300 帧通过。日志明确显示 EOF 调用 ASL drain 和 seek reset，未依据超时触发排空。上述通过结果属于显式排空补丁版，原版 FFmpeg 的驱动免改路径尚未通过。

该入口是临时、显式选择的 H.264 验证构建。待 ASL 在普通应用权限下获得逐图片解码结果，并让原版 FFmpeg 通过相同单轮、循环和 seek 对照后退役。测试窗口退出，编解码兼容模式恢复关闭。

正式交付改为由 ASL 维护完整的 Ubuntu FFmpeg 包，替换自带包并保留标准 ffmpeg 命令。完整包通过功能覆盖和真机硬解回归后删除临时验证入口。不建议用户自行更新或覆盖 ASL 提供的 FFmpeg 及配套库。上述真机数据仍属于临时验证构建。
FFmpeg 硬解兼容构建由 ASL 维护，暂不建议用户自行更新或替换相关构建。若后续提供系统替换包，由 ASL 负责版本更新和回归验收。

## 玄戒硬件解码扩展计划

H.264 完整 FFmpeg 包的真机回归通过后，在普通 ASL 进程通过 MediaCodec 枚举玄戒硬件解码器。按 MIME、profile、level、位深和实际支持的分辨率整理能力表，并用真实码流验证。逐个格式接入 VA-API，确认解码、逐帧 NV12 或对应高位深像素校验、重排、EOF 排空、seek 和表面导出后，再公开对应 profile。复用现有 AHardwareBuffer 与 Mali 转写路径。继续保留应用的标准软件解码兜底。

## 2026-12-04 完整系统 FFmpeg 真机验收

小米平板 Ubuntu 从 `7:8.0.1-3ubuntu2` 升级到 ASL 维护的
`7:8.0.1-3ubuntu2+asl1`。沿用 Ubuntu 完整打包规则。一次 apt
事务升级 FFmpeg 和安装中的七个配套库，无包被移除，dpkg 审计无未配置包。

- 系统 `/usr/bin/ffmpeg` 的编码器、解码器、封装格式和滤镜列表与原版一致。
  合成 H.264/AAC MP4 的编码、封装与双轨解码通过。
- Manet 图形会话启用 ASL 视频编解码兼容模式，使用
  `c2.xring.avc.decoder`。带 B 帧的 1080p30 素材单轮 600 帧、两轮
  1200 帧，NV12 帧哈希与 PTS 全部和软解一致。
- 同一系统 libavcodec 的 seek 探针按 80、600、300 帧三段通过。
  软硬解结果一致，日志包含显式排空与重置。
- 删除平板临时 `ffmpeg-asl-eof` 入口和对应验证可执行文件。恢复原图形
  后端设置和视频编解码兼容开关。测试素材和结果保留供后续对照。
- 新 APK 随包携带八个 deb。平板覆盖安装后，从原版 Ubuntu FFmpeg
  重新走 ASL 自动升级入口，系统版本和初始化标记均确认是补丁版。
  全新 Ubuntu 安装也接入同一安装函数。未清空平板进行首次安装复测。

## 2026-12-04 FFmpeg 8.0.4 真机验收

复用 Ubuntu 标准版和扩展版打包配置，加入适配 8.0.4 的显式排空与
seek 重置补丁，输出 `7:8.0.4-3ubuntu2+asl1`。先用隔离包跑完
真机回归，再切换系统包。系统 `/usr/bin/ffmpeg` 保留原功能列表，
H.264/AAC 编码、封装和解码通过。Manet 会话中玄戒硬解带 B 帧的
1080p30 单轮 600 帧、循环 1200 帧，NV12 和 PTS 与软解一致。
系统库 seek 探针 80、600、300 帧三段通过。

新版 APK 随包携带八个运行包。平板覆盖安装后，实测用八个回滚包
恢复 8.0.1，再由 ASL 正式入口自动升级到 8.0.4。版本标记、FFmpeg
及 libavcodec 一致，dpkg 审计通过。首次初始化已接入同一安装函数，
未清空设备重测。构建产物及 APK 已归档，旧版归档保留供回滚。

## 2026-12-04 玄戒 MediaCodec 解码能力

小米平板 M367FC，MediaCodecList 枚举普通、非别名的硬件组件。
Profile 和 level 取自 Android SDK 常量。分辨率和帧率是
VideoCapabilities 的查询结果，吞吐以单独实测为准。

| 解码器 | MediaCodec 报告的 Profile 和位深 | 报告的 level | 1080p30/60 | 3840×2160p30/60 | 7680×4320p30/60 |
| --- | --- | --- | --- | --- | --- |
| c2.xring.hevc.decoder | Main / Main Still 8-bit，Main10 / Main10 HDR10 / HDR10+ 10-bit | High Tier 6 | 是 / 是 | 是 / 是 | 是 / 否 |
| c2.xring.vp9.decoder | Profile 0 8-bit，Profile 2 / HDR / HDR10+ 高位深，已验证 10-bit | 5.1 | 是 / 是 | 是 / 是 | 否 / 否 |
| c2.xring.av1.decoder | Main8 8-bit，Main10 / HDR10 / HDR10+ 10-bit | 6.0 | 是 / 是 | 是 / 是 | 是 / 否 |

三款解码器均未报告 8192×4320p30。VP9 Profile 2 的 12-bit、HDR
变体以及 8K 仍需独立码流验证。

### 真机码流验证

用系统 FFmpeg 8.0.4 编码 testsrc2 作为可复现输入。640×360、30
fps 的 HEVC Main/Main10、VP9 Profile 0/2 和 AV1 Main8/Main10
六组样本各 60 帧，玄戒均输出 60 帧。输出 PTS 与输入时间戳按显示
顺序一致，全部收到 EOS。另用 3840×2160、60 fps HEVC Main10
样本验证 12 帧完整输出。这一短样本证明格式可解码，尚未测 4K60
持续吞吐。

Main10 默认输出 color-format 19（8-bit 平面 YUV）。显式请求
COLOR_FormatYUVP010（54）后，三个组件在对应 10-bit 样本上都
交付 P010。HEVC Main10 的 640×360 输出 stride 为 1280 字节，
共 41,472,000 字节，与系统 FFmpeg 软解转换成 p010le 后逐字节
一致。两份文件的 SHA-256 都是
9336a0459a43a0c809741536e964422a8712445df94e835f8640439c1b9818fa。

HEVC Main 与 Main10 还通过了带内参数集测试。配置时移除 csd-0，
将原始 Annex B VPS/SPS/PPS 放在首个访问单元前。两组均正常排空
60 帧，PTS 与输出 CRC 和常规 csd-0 路径一致。

### VA-API 接入状态

通用 VA 驱动当前只发布 H.264。现有传输已有 HEVC MIME 分支，
但 VA Picture/Slice 解析、参数集重建、DMA-BUF 导出和 GPU
转写仍只覆盖 H.264/NV12。标准 VA HEVC 参数给出参考帧列表及
短期参考集的计数或位长度，原始 VPS/SPS/PPS 及引用的 SPS
短期参考集不能直接按字节转发。接入时需验证这些字段如何与
实际 slice header 一起生成正确的 HEVC 访问单元。Main10 还要在
既有缓冲交付协议内增加 P010 字节 stride、平面偏移和 DRM
格式，并对照 10-bit 输出。未发布 HEVC Profile，未进行 VA-API
seek 或 mpv 硬解上屏验收，播放器保持原样。

复测探针见
[MediaCodecDecodeProbe.java](../dependencies/runtime/codec/tests/MediaCodecDecodeProbe.java)。
`p010:` 前缀要求输出 P010，`annexb:` 前缀用于 HEVC 带内参数集测试。

### 补查全部公开硬件视频解码器

去掉 MIME 白名单后，MediaCodecList.REGULAR_CODECS 在同一台平板
共枚举到六个非别名玄戒硬件视频解码器。除上表的 HEVC、VP9 和
AV1 外，另有以下三种。

| MIME | Android 报告的 Profile 和 Level | 分辨率查询 | 实测状态 |
| --- | --- | --- | --- |
| video/avc | Baseline、Constrained Baseline、Main、High、High10，Level 6 | 4K60、7680×4320p30 | 标准 H.264 路径已验收，High10 未验收 |
| video/dolby-vision | Profile ID 32、256，Level ID 256（UHD60） | 通用尺寸接口报 4K60、7680×4320p30，单独按 Profile 测 | 未送真实杜比视界码流 |
| video/vvc | Profile ID 1、4096、8192、2、4，Level ID 1048576 | 4K60、7680×4320p60、8192×4320p30 | 未送真实 VVC 码流 |

此范围覆盖普通 MediaCodec 枚举接口公开的视频硬解，未枚举
secure/tunneled 组件，也未验证芯片的私有解码接口。

### High 10、杜比视界、VVC 和 HEVC VA-API 前端

| 实测码流 | 分辨率与位深 | 硬解输出 |
| --- | --- | --- |
| H.264 High 10 | 1920×1080p30，10-bit | 玄戒 AVC，P010 60/60，PTS 和 EOS 通过 |
| Dolby Vision Profile 5 和 8.1 | 1920×1080p24，10-bit | 玄戒 Dolby，各 P010 10/10，PTS 和 EOS 通过 |
| VVC，Android Profile ID 2 | 1920×1080，10-bit | 玄戒 VVC，P010 60/60，PTS 和 EOS 通过 |

杜比与 VVC 取自 FFmpeg FATE 的 mov/dovi-p5.mp4、mov/dovi-p81.mp4
和 vvc-conformance/SAO_A_3.bit。VVC 封装的 PTS 依据软解显示顺序
重建，直接封装曾错误地按解码顺序赋值。杜比样本只验证了帧交付。

ASL MediaCodec 桥复用 DMA-BUF 边界交付 NV12 和 P010。从原始
HEVC VPS/SPS/PPS 与切片直接提交，两种位深都在中途 reset 后重新
输出 60 帧，NV12/P010 与系统 FFmpeg 软解逐字节一致，PTS 和 EOS
通过。探针为 dependencies/runtime/codec/tests/hevc_bridge_probe.py。

实验 VA 前端用 DroidSpaces Apache-2.0 的 HEVC 参数集写入器，
通过标准 VA-API 参数和切片提交。系统 FFmpeg 在 640×360 带 B 帧
的 Main 和 Main10 样本各写出 57 帧，已写出的哈希和 PTS 全匹配。
随后同步尾帧超时。8-bit 无 B 帧样本也只写出 58/60 帧。现有系统
FFmpeg 的显式 drain/seek 钩子仅接 H.264，HEVC 尚未调用对应接口。
前端只在 ASL_EXPERIMENTAL_HEVC_VA=1 时报告 HEVC，未装入正式
VA 驱动资产。带 SPS 短期参考集、SPS 长期参考和自定义缩放表的
码流仍需覆盖。VA seek 与 mpv 上屏尚未验收。

### HEVC 显式排空、seek 和 mpv 验收

系统 FFmpeg 8.0.4-3ubuntu2+asl2 在 HEVC 接收端确认 EOF 后调用
vaASLDrainDecodeV1，再交付延迟帧。VA HEVC flush 回调通过
vaASLResetDecodeV1 重置。与 H.264 共用原有接口，不以同步超时
判断 EOF。补丁和 35 项经过 SHA-256 校验的构建产物留在项目中。

小米平板 Manet 会话，用系统 FFmpeg 对 640×360p30 带 B 帧的
Main 与 Main10 各跑单轮 600 帧和循环 1200 帧。PTS 及 NV12/P010
帧哈希与软解一致。复用同一解码上下文的 seek 探针，两种位深均
通过 80、600、300 帧三段校验，覆盖解码中及 EOF 后 seek。

系统原版 mpv 0.41.0 使用 vaapi-copy 和 GPU 输出分别播放两个
20 秒样本。日志确认 NV12/P010、硬件解码及正常 EOF，Android
截图确认视频内容上屏。该验收覆盖硬解读回后呈现。

随 APK 发布于 Manet 的视频编解码兼容模式。参数集重建目前覆盖
切片内联短期参考集的 HEVC，SPS 短期参考集、SPS 长期参考集及
缩放表的码流仍需补齐。此轮未验收直接 DMA-BUF 导入 mpv、HDR 或
4K 持续吞吐。播放器程序保持原样。

### HEVC SPS 参考集、自定义缩放表和直接 DMA-BUF 呈现

FFmpeg 8.0.4-3ubuntu2+asl3 通过可选 ASL VA 扩展把当前画面的
VPS/SPS/PPS 原始 RBSP 随画面参数交给驱动。驱动恢复 Annex B
NAL 的防竞争字节，再发给 MediaCodec。FFmpeg 只有在驱动导出
该扩展时才发送额外缓冲。不依赖参考集或缩放表的客户端仍可以使用
原有标准 VA 参数重建路径。

| FFmpeg FATE 样本 | 已确认的码流特性 | 单轮 / 循环帧数 |
| --- | --- | --- |
| RPS_A_docomo_4 | Main，416×240，SPS 11 个短期参考集 | 44 / 88 |
| LTRPSPS_A_Qualcomm_1 | Main，416×240，SPS 12 个短期参考集和 8 个长期参考项 | 500 / 1000 |
| SLIST_A_Sony_4 | Main，832×480，SPS 自定义缩放表和短期参考集 | 65 / 130 |
| DBLK_A_MAIN10_VIXS_3 | Main10，SPS 11 个短期参考集 | 8 / 16 |

原始一致性码流从 FFmpeg FATE hevc-conformance 取得。用 FFmpeg
软解获得显示顺序后为 MP4 补 PTS，码流无重编码。平板上隔离构建与
正式 APK 的系统 FFmpeg 均完成上述单轮和循环，VA 帧哈希及时间戳
与同一构建的软解对齐。四组一致性样本及已有 Main/Main10 600 帧
样本用同一解码上下文测试解码中 seek 和 EOF 后 seek。

原版 mpv 使用 x11egl、vaapi、禁止软解回退，在 Manet 会话上分别
用 NV12/P010 DMA-BUF 走 GPU 输出并收到 EOF。两种位深播放中均
取得 Android 画面。无播放器专用补丁。这个结果不包含 4K 吞吐、
HDR 呈现或所有 Main10 长期参考和缩放表的组合。

八个运行包已随 APK 下发，平板正式入口从 asl2 更新到 asl3，
保留旧版构建归档。35 个构建产物和验收用 APK 均已保存。

### Main10 同时含 SPS 长期参考项和自定义缩放表

公开 FATE 测试样本检查未找到现成组合。用
LTRPSPS_A_Qualcomm_1.bit 派生 416×240 的 Main10 测试流，
保留原有 500 个视频访问单元和长期参考语法，修改 VPS/SPS
的 profile、位深及一组 4×4 缩放系数。测试辅助脚本是
dependencies/runtime/codec/tests/hevc_main10_ltr_scaling_fixture.py。
用 trace_headers 核对 SPS 有 8 个长期参考项，至少一个实际切片
引用 SPS 长期参考项，自定义缩放表标志为 1。系统 FFmpeg
8.0.4-3ubuntu2+asl3 软解完整输出了 500 帧 P010。

系统 VA-API 单轮输出 112 帧，其中前 105 帧的 P010 与 PTS 一致，
随后同步超时。seek 探针在中途 reset 成功，重播再次在 112 帧
后失败。软解三个阶段为 2、500、253 帧。循环未获得通过结果。

绕过 VA 参数集重建，ASL 桥直接发送相同访问单元，排空后输出
495/500 帧，像素从第 106 帧开始有差异。Android 原生 MediaCodec
也只交付 495/500。去掉自定义缩放表的同源 Main10 对照仍缺同样
五个 PTS（微秒）：3833333、6233333、8633333、11300000、13966666。
原始 8-bit LTR 样本使用同一玄戒组件完整输出 500 帧。差异可以在
脱离 ASL 的 MediaCodec 路径复现。目前结果只确立这组派生码流的
限制，尚需独立 Main10 编码生成的长期参考样本作交叉验证。

4K60 Main10 测试素材已生成，3840×2160、60 fps、1200 帧。
组合测试未通过，因此未进行条件后置的 mpv 长跑，暂无上屏帧率、
掉帧或 CPU 占用数据。正式驱动、FFmpeg 和播放器保持原样。

### 独立 Main10 SPS 长期参考对照与 mpv 4K60

用 x265 直接编码 416×240、30 fps、120 帧的 10-bit 图像。
编码参数为 ultrafast、keyint/min-keyint 60、scenecut 0、closed
GOP、bframes 0、ref 1、temporal-mvp 0。测试脚本
dependencies/runtime/codec/tests/hevc_main10_coded_ltr.py 把每组首个
P 帧对前一张 IDR 的单一短期参考改写为同一张图像的 SPS 长期参考，
保留 CABAC 和 10-bit 残差。trace_headers 核对 SPS 长期参考计数
为 1 且实际切片选择该项。改写前后软解 P010 逐字节相同。

原生 c2.xring.hevc.decoder 交付 120/120 帧、PTS 有序、收到 EOS。
P010 SHA-256 与软解相同，为
7d54e82559822183da3f4ccf1b97fa4d1eb4ba847d3b28ad8b63f5b83248923d。
系统 FFmpeg 8.0.4-3ubuntu2+asl3 的 VA-API 单轮 120 帧、循环
240 帧和同上下文 seek 全部匹配软解。这个对照说明玄戒能正确处理
独立编码的 Main10 SPS 长期参考。上一轮五个缺失 PTS 局限于已知
派生样本，仍无法区分是该样本的特定参考结构、参数集改写还是芯片
对该组合的处理。此次独立样本未同时使用自定义缩放表。

完成对照后，用原版 mpv 0.41.0、x11egl、vaapi 和 P010 DMA-BUF
播放 3840×2160、60 fps 的 1200 帧 Main10 样本，关闭音频和软件
解码回退。Manet 会话，mpv 报显示约 119.97 Hz。Android 截图有
实际视频。80 秒墙钟测试未播完首个 20 秒循环。

| 4K60 指标 | 真机测量 |
| --- | --- |
| 统计窗口 | 去掉启动段，第 5.82 至 79.10 秒，共 73.28 秒 |
| 播放进度 | 1.30 至 19.08 秒，约 0.243 倍实时 |
| mpv VO 掉帧 | 增加 699，解码器掉帧计数增加 0 |
| SurfaceFlinger 缓冲就绪速率 | 230 个去重时间戳覆盖 44.53 秒，约 5.14 次/秒 |
| 实际呈现时间戳 | 此层返回的 present 列重复，无法独立统计屏幕唯一帧 |
| mpv CPU | 进程 ticks 平均 7.68%，100% 为一个逻辑核 |
| ASL 图形进程 CPU | 15 个 top 样本平均 110.7%，范围 103–118% |
| mpv 进程 RSS | 平均约 530 MiB，包含共享映射 |

播放器的 60 fps 属性代表源帧率。当前数据确认走 P010 直接导入，
播放远低于实时。ASL 图形进程 CPU 超过一核，但这轮未拆分
MediaCodec、P010 交付和合成器的耗时，无法据此定位瓶颈。
未修改播放器、正式驱动或系统 FFmpeg。

### 4K60 P010 的 Codec2 拷贝瓶颈与 Surface 对照

沿用 1200 帧 Main10 4K60 样本、原版 mpv 0.41.0、Manet、X11 EGL
和直接 VAAPI P010 导入。14 秒 Perfetto 基线中，玄戒 Codec2 输出侧
`copyToMediaImage / ImageCopy: generic` 203 次，平均 61.14 ms，
累计 12.41 秒。ASL x11 进程的 CodecLooper 累计 CPU 12.46 秒，
Wayland 合成线程约 0.04 秒。玄戒完成通知与原生 dequeue 的 trace
含同一个提交 token。无法将该 token 继续关联到 mpv EGL 导入和 Android
实际呈现。FrameTimeline 只提供了其他层，目标 BLAST layer 的
latency present 列一直重复。

ASL 改用 CPU 可读 P010 AImageReader Surface。解码器交付 AHB，
ASL 校验平面像素 stride、行 stride、UV 连续布局和帧 PTS，再按行
复制到原有线性 DMA-BUF。Surface 配置失败时回到字节缓冲。
运行中读回失败后，当前会话报错，后续同进程会话使用字节缓冲。
H.264 的 Mali NV12 和原有 VA/播放器接口沿用原路径。

Surface 对照中通用 Codec2 拷贝为 0 次，CodecLooper CPU 从
12.46 秒降到 0.16 秒。14 秒里有 736 次 AHB 获取，约 52.6 次/秒，
lockYCbCr 平均 0.026 ms。负责接收和复制的 ASL 线程仍用 11.10 秒
CPU。测试显示 CPU 压力从 Codec2 通用转换转移至 P010 交付，
尚未细分行复制和 DMA-BUF 缓存同步的耗时。

| 原版 mpv 4K60 | 字节缓冲 | P010 Surface |
| --- | --- | --- |
| 影片时间推进 | 约 0.24 倍实时 | 约 0.94 倍实时，80 秒内过 3 次 EOF |
| BLAST 缓冲就绪速率 | 5.14 次/秒 | 8.50 次/秒，532 个去重时间戳跨 62.46 秒 |
| VO 掉帧 | 73.28 秒增加 699 | 后两个完整循环最后一次采样分别为 977 和 1022，循环后清零 |
| 解码器掉帧计数 | 0 | 0 |
| mpv CPU | 7.68% | 17.02% |
| ASL x11 CPU | 110.7% | 平均 102.3%，17 个 top 样本范围 88.8–118% |
| mpv RSS | 平均约 530 MiB | 平均约 508 MiB |

CPU 百分比以一逻辑核为 100%。就绪速率仅反映 Android 收到缓冲，
不作屏幕唯一呈现帧率使用。4K 样本前 120 帧的 P010 哈希、PTS
与软解逐帧匹配。独立 Main10 SPS LTR 样本单轮、循环和 seek 也
通过。播放器原版二进制。60 fps 尚未达到。

#### P010 后续优化待办

保留已验证的 P010 Surface 交付。恢复此任务时，先把 AHB 逐行复制和
DMA-BUF CPU 缓存同步分别计时，再比较 GPU 转写或保留原始句柄的方案。
验收沿用同一个 4K60 Main10 样本，检查逐帧 P010、PTS 与 seek，并为
ASL Surface 补充可与源帧对应的实际呈现时间戳。记录掉帧及 x11 CPU。


### 2026-12-05 · Firefox 161.0 玄戒 1080p60 正式包回归

小米平板亮屏，正式 APK
`87f60042abe24abaf19a699755de730e3a89542e8c0d5e6f1f49d9e5a4f84609`，
Manet 独立会话，原版 Firefox 161.0（BuildID 20261118180411），
临时干净配置，播放原 `/tmp/asl-video-bench/clip.mp4`。
Chrome、VLC 及 Venus 未参与。日志确认 H.264 使用
`c2.xring.avc.decoder` 和 Mali NV12 Surface 转写，
Firefox 成功加载 ASL VA-API。

两分钟正式包基线中，网页最长 9.018 秒无视频帧提交回调，
报告累计丢 6544 / 6668 帧。同一窗口的 Android BLAST 层
平均实际呈现 53.9 fps、最低五秒 49.4 fps。Android 层呈现
包含窗口重绘，视频回调可在同一时段为零。

隔离诊断轮用 VA token、单调时间和 Firefox VA 交付日志配对。
每次循环 token 可重置，按输出时间择与当前 VA 同步相邻的
记录，再找同轮输入。3364 帧各阶段中位数 / P95（ms）：

| 阶段 | 中位 / P95 |
| --- | ---: |
| 玄戒 MediaCodec 入队 → 输出取到 | 11.84 / 13.87 |
| 输出取到 → Mali NV12 转写交付 | 2.91 / 6.04 |
| VA 等待表面同步 | 14.92 / 18.45 |
| 宿主完成交付 → VA 同步返回 | 0.09 / 0.24 |
| VA 同步返回 → 下一包入队 | 2.94 / 5.62 |

同步耗时包含前两阶段中的等待，不能重复相加。
约 5.076 秒视频回调停更期间，玄戒和 VA 各交付 261 帧，
ASL 仍有约 259 次合成场景记录。视频恢复回调中有 21 个
事件能用媒体 PTS 匹配到同帧 VA 记录、玄戒输出和浏览器提交
回调。ASL 合成及 SurfaceFlinger 使用单调时间对齐该窗口，
没有把普通重绘强行映射成同一视频帧。该版本的
RenderCompositor 日志没有输出独立的 WebRender 帧 ID。

多个阶段的串行工作合计超过 60 fps 预算。宿主到 VA 回包
通知开销很小，现有结果未证明可删除同步或可直接导出此
PRIVATE NV12 Surface。此次只使用隔离探针，没有提交未验证
的通用驱动改动。最后用未加探针的同一正式 APK 复测和测 CPU。

无探针复测覆盖 110 秒。网页累计丢 6067 / 6237 帧，最长
6.963 秒无新视频提交回调，至少一个五秒窗口为零。Android
实际窗口层平均 56.0 fps、最低五秒 49.6 fps。运行期间
以五秒间隔采 18 次 Android top，取每次第二个一秒采样，
按可见线程汇总。Firefox 全进程平均 / 中位 / 峰值
85.3% / 27.0% / 596.0%，ASL 图形 32.6% / 32.5% / 44.0%，
玄戒 Codec2 服务 28.3% / 29.0% / 34.0%。100% 为一个逻辑核。
Firefox CPU 波动较大。首轮瞬时采样受启动和线程采样影响，
CPU 以这组固定间隔复测为准。测试窗口关闭，正式包保留，
恢复自动图形后端与关闭视频兼容，恢复平板熄屏状态。


### Firefox 161.0 Manet 硬解停更的合成前定位（2026-12-05）

同一段 1080p60 视频，原版 Firefox 161.0、Manet 与玄戒硬解。
用 Gecko Profiler 记录媒体队列、VideoSink 和 WebRender，
通过 VA 同步日志的 UTC/单调时钟对照，与网页视频回调、
ASL Wayland 提交和合成记录对齐。以时间窗统计各层事件，
未把窗口合成次数当作视频帧数。

| 无新视频回调间隔 | VA 同步完成 | Firefox 视频入队 | VideoSink 丢帧 | Wayland 新提交 | ASL 合成记录 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 5.480 秒 | 279 | 280 | 279 | 1 | 281 |
| 5.035 秒 | 290 | 289 | 289 | 1 | 257 |
| 4.513 秒 | 230 | 229 | 228 | 1 | 235 |

最长停更窗口只出现一次 WebRender 渲染记录。窗口内一帧
结束 PTS 33.483 秒，VideoSink 判定时播放时钟已到 37.301 秒，
落后约 3.82 秒。观测到视频在提交给 WebRender 之前因迟到被丢弃。
2644 次 VA 同步中位 15.35 ms、P95 18.24 ms。此处仍需区分
硬解串行吞吐积累的迟到与媒体时钟跳变对累计迟到的影响。
下一轮应对齐连续帧的媒体时钟、PTS、VA 同步和下一包入队，
量出迟到增长的斜率及跳变点。

本轮开启 Gecko 和图形探针，瞬时 CPU 样本不用于性能比较。
无探针正式包的固定间隔样本见上节。验收后恢复正式 APK、
自动图形后端及熄屏，Firefox 已退出。

#### 迟到量逐帧对齐与关闭探针对照

用上节留存的 Gecko、VA 和 Android 日志回查，不修改 Firefox。
按同一轮 PTS 配对 Firefox 视频帧与 VA 回包，按单调时间和连续
token 配对 VA 返回与下一包入队。剔除 PTS 非连续的样本后，
两段分别剩 931 和 1045 对相邻丢帧，样本 PTS 每帧前进
16.667 ms。两段播放时钟中位分别前进 18.597 和 19.560 ms，
对应设备单调时钟 18.592 和 19.559 ms。迟到量从首次丢帧的
24.2 ms 累积到约 1.03、2.24、4.84 秒。连续片段里未发现
能解释这数秒迟到的播放时钟跳变。

VideoSink 记录的丢弃帧结束 PTS 已落在播放时钟后面。玄戒仍在
输出，但端到端串行交付速度跟不上素材。2642 个相邻 token 的
VA 返回到下一包入队中位 3.05 ms，P95 5.93 ms。该耗时在
VA 同步之外，且跨越浏览器和 VA 桥，不能全部算成驱动 CPU。
暂未验证有能回收全部帧预算的通用改动，因此保持正式实现。
后续应隔离测 NV12 Surface 获取和 Mali 转写的耗时与像素，
结合 FFmpeg 校验再判断能否减少关键路径上的同步等待。

同一视频、同一原版 Firefox 161.0 与 Manet，正式 APK 关闭
Gecko、VA 及合成诊断后复测约 128 秒，日志确认玄戒和 Mali NV12。
Firefox 网页视频回调最长间隔 10.10 秒，最低连续五秒为 0 fps，
网页累计报告掉帧 6985 / 7115（98.2%）。视频回调只统计视频更新，
未用 Android 窗口层重绘代替。播放中间 23 个固定一秒样本按
Android top 可见线程汇总，100% 为一个逻辑核。

| CPU | 平均 | 中位 | 样本峰值 |
| --- | ---: | ---: | ---: |
| Firefox 进程组 | 37.1% | 24.0% | 172.0% |
| ASL 图形进程 | 28.4% | 28.0% | 34.0% |
| 玄戒 Codec2 服务 | 27.8% | 29.0% | 39.0% |

本轮只有正式包基线，没有修复后数据。VLC 和 Venus 未参与。

### Firefox 1080p60 NV12 取帧和零拷贝（2026-12-05）

在小米平板用原版 Firefox 161.0、Manet 和同一段 1080p60
视频，对齐 MediaCodec token、Surface 处理、VA 同步返回与
下一包到达。探针统计只用于阶段定位。

| 阶段 | 样本数 | 中位 / P95（ms） |
| --- | ---: | ---: |
| MediaCodec 释放输出到 Surface | 1734 | 0.288 / 0.685 |
| AImageReader 取缓冲并校验 | 1734 | 0.015 / 0.028 |
| Mali NV12 转写，含 GPU 等待 | 1734 | 2.783 / 5.624 |
| 归还 AImage | 1734 | 0.041 / 0.074 |
| 宿主发送 VA 回包到 VA 同步返回 | 1705 | 0.027 / 0.229 |
| VA 同步返回到下一请求抵达宿主 | 1705 | 2.606 / 5.667 |
| 下一请求抵达宿主到 MediaCodec 入队 | 1705 | 0.788 / 1.656 |
| VA 同步返回到下一包在 MediaCodec 入队 | 1705 | 3.510 / 6.931 |

末三行的中位数由各自样本计算。VA 同步到宿主接收包含浏览器
排程和 VA 工作，不能全部归因于桥。host 回包到 VA 醒来很短，
可直接省掉的阶段主要是 Mali 转写。

gralloc 报告 FourCC NV12、线性 modifier、两个平面。候选包
沿用 P010 的 DMA-BUF 租约。识别到唯一可同步的 DMA-BUF 且
布局匹配时，把玄戒输出交给 VA，保留 AImage 到租约释放。
不能确认布局或达到租约上限时沿用 Mali 转写。1920×1088
缓冲的 stride 为 1920，UV offset 为 2088960，分配大小
3133440 字节。这段直出省掉玄戒输出到 VA 缓冲间的转写，
其后浏览器合成和 Android 呈现仍属于独立阶段。

候选包已用系统 FFmpeg 将同一段视频软解和 VA 硬解对照。
1200 帧的 NV12 framemd5 整文件一致，包含 PTS。
两份文件 SHA-256 均为
`ff33ff2ad7766e10f4092dee3649ca55cabab956df47d84479dfbeb7fd25dbf5`。

关探针后对照长跑约 128 秒。以下帧率按 Firefox 的视频提交
回调统计。它只计视频更新，未将 ASL 窗口合成重绘计入，
也未把浏览器回调当作 Android 的物理呈现时间戳。

| 结果 | 正式包基线 | NV12 直出候选包 |
| --- | ---: | ---: |
| 最长视频停更（秒） | 10.10 | 1.77 |
| 最低连续 5 秒视频帧率 | 0.0 | 0.6 |
| 视频回调数 | 82 | 625 |
| Firefox 报告掉帧 | 6985 / 7115 | 6805 / 7630 |
| Firefox 进程组 CPU 平均 / 中位 / 峰值 | 37.1% / 24% / 172% | 55.7% / 35% / 316% |
| ASL 图形进程 CPU 平均 / 中位 / 峰值 | 28.4% / 28% / 34% | 25.6% / 25% / 32% |
| 玄戒 Codec2 CPU 平均 / 中位 / 峰值 | 27.8% / 29% / 39% | 29.3% / 30% / 42% |

CPU 各用播放期间 23 个一秒样本，100% 为一个逻辑核。
Firefox 交付更多视频更新的同时，进程组 CPU 升高，整条链路
的 CPU 没有随 ASL 图形进程一起下降。仍不能判定 1080p60
已稳定。另一次短跑启用 VA 诊断，1430 次成功同步中 539 次
租约直出，其余 891 次同步对应的 token 未直出，记录显示此时
三份直出租约占满。后续可隔离验证限制是否能安全放宽，并同步
检查 MediaCodec 缓冲压力、客户端延迟归还与关闭后 FD 基线。

通用 NV12 改动合入正式构建，保留 Mali 转写兜底。无探针长跑包
使用同一个编译产物，正式 APK 使用去除符号后的版本。正式 APK
SHA-256 为
`3a01155d7f0fb9be5599aec82648feb0afdd89de80389a720d94351a298729ab`。
Firefox 使用原版，VLC 和 Venus 未参与。

正式 APK 已覆盖装到平板，独立复测 FFmpeg 1200 帧，
可见 NV12 和 PTS 仍全部一致。结束后恢复自动图形后端、
关闭视频兼容开关和熄屏。

### Firefox 1080p60 NV12 直出租约档位（2026-12-05）

同一小米平板、Manet、原版 Firefox 161.0 和同一段 1080p60。
逐档只改 NV12 的直出租约上限，AImageReader 多保留一槽供
转写兜底。P010 维持 3 个租约。短跑的同步统计以相邻 token
为准，跨解码会话的 token 重置不进入间隔计算。

| NV12 租约上限 | 直出 / 成功同步 | 直出比例 | 相邻同步间隔中位 / 最大 |
| --- | ---: | ---: | ---: |
| 3（前轮探针对照） | 539 / 1430 | 37.7% | 16.77 / 27.87 ms |
| 4 | 559 / 1159 | 48.2% | 16.82 / 31.03 ms |
| 5 | 551 / 1163 | 47.4% | 16.83 / 36.74 ms |
| 6 | 745 / 1175 | 63.4% | 16.61 / 28.66 ms |
| 8 | 1189 / 1189 | 100% | 16.56 / 30.09 ms |

8 档从 VA 同步完成到释放前最后一条同步记录，按同一 token
得到租约持有时间的下界，中位约 84 ms、P95 约 163 ms。
这不是逐次 release 的精确时刻。片段中同时占到 8 份租约，
玄戒仍持续出帧。隔离包超时退出一度停在安卓错误页，那个
状态的 FD 数没有作为关窗验收。后续改用浏览器正常退出，
在同一个暖 ASL 图形进程核对每次前后 FD。

8 档三次正常退出，ASL 图形进程 PID 均为 28502。第一次
启动前 243 个 FD，退出后 214 个。后两次均为 214 → 214，
两次播放中最高见 386 个。此次未见关闭后 FD 随会话累积。
正常运行中，Firefox 复用 VA 表面时，VA 驱动在
vaBeginPicture 归还旧 AImage 租约并关闭该表面的旧 FD。
销毁表面或解码上下文时也会释放对应资源。

正式包启用 NV12 8 个租约、9 个 AImageReader 槽，
仍保留转写兜底。关闭解码会话时只写一条帧数汇总，
长跑关闭逐帧和 VA 探针。正式 APK 已安装，FFmpeg 同片源的
1200 帧 NV12 与 PTS 校验全部一致。正式 APK SHA-256
`7fde901abc632bb3d695f21f51eec8491b1a25ce4680680046afc12ff6ba1d34`。

正式包关探针长跑 128.1 秒。Firefox 正常退出，宿主七个解码
会话汇总为 7733 帧直出、0 帧转写，本轮直出比例 100%。
网页报告掉帧 12 / 7706（0.16%）。3172 次视频回调，最低
连续 5 秒回调率 24.18 fps，最长回调间隔 121.08 ms，
未观察到此前的秒级冻结。该轮只记录网页回调次数，没有采集
presentedFrames，24.18 fps 不能用于判定真实视频上屏帧率。
SurfaceFlinger 独立窗口层平均呈现 88.25 fps、最低 5 秒
68.8 fps，含非视频更新，也不能用于判定视频帧率。

同一轮 CPU 以单个逻辑核为 100%。23 个固定间隔样本中，
剔除两个线程汇总超过设备十核容量的样本。其余 21 个样本的
平均 / 中位 / 峰值为 Firefox 进程组 59.7% / 60% / 72%，
ASL 图形进程 31.2% / 31% / 36%，玄戒 Codec2 服务
30.3% / 31% / 36%。Firefox 保持原版。测试结束后，平板
保留新 APK，恢复自动图形后端、关闭视频兼容开关并熄屏。

#### 补测 Firefox 累计视频提交帧数

同一正式 APK、原版 Firefox 161.0、Manet 和同一段 1080p60，
关闭驱动逐帧探针。网页每 500 ms 记录
requestVideoFrameCallback 的 presentedFrames 累计值。
128.569 秒有效区间内，累计提交平均 60.01 fps，
约 5 秒滑动窗口最低 60.00 fps。同期网页执行了 3197 次
回调，最长回调间隔 80.94 ms，未观察到秒级冻结。
Firefox 报告丢 23 / 7735 帧（0.30%）。七个玄戒会话
累计直出 7741 帧，转写 0 帧。两套计数覆盖范围及语义不同。

本轮 SurfaceFlinger 窗口层的实际呈现列没有落在采样时窗的
有效时间戳，不能报告物理上屏帧率。presentedFrames 证明
浏览器向合成器的提交速度，未证明每帧扫描到屏幕。CPU 沿用
上一轮相同 APK 的固定间隔复测，本轮未重采。Firefox 正常退出，
恢复自动后端、关闭编解码兼容开关并熄屏。

### Firefox NV12 直出绿屏复现

保持 NV12 8 租约。隔离测试为 AImageReader 的 GPU 采样 usage
增加 CPU_READ_OFTEN。真机确认 832 帧均走线性 NV12 直出，
stride 1920、UV offset 2088960，无转写。三张亮屏 Android
截图仍出现整块绿屏。视频区域多点 RGB 均为 (30,76,16)，
此时 Firefox 的累计视频提交计数仍增长。该 usage 改动撤销，
APK 保留 NV12 直出。此前的 FFmpeg 像素读回和浏览器提交率
不能作为画面验收。下一步需要用同一 VA PRIME2 描述符和 FD，
对照 CPU 读回与 Manet EGL 的 R8、GR88 纹理采样，同时检查
帧和租约的关联。FrameTimeline 采集未找到 ASL 目标图层记录。

### NV12 绿屏根因与正式包复测

Firefox 的 libva 跟踪记录多帧按 vaEndPicture →
vaExportSurfaceHandle → vaSyncSurface 调用。旧 NV12 导出在
SURFACE_PENDING 立即返回备用线性 FD。解码完成后，直接租用
玄戒输出，并将另一个 FD 设为该 VA 表面的实际内容。后续同步
不能改变 Firefox 已持有的 FD。Firefox 合成的是尚未获得该帧
内容的备用缓冲。FFmpeg 先同步再读回，因此漏掉此调用顺序。

VA 导出统一在待处理帧完成后才选择 FD，保持 NV12 八租约。
正式 APK 61b57e44f5b5ca9a4826b01fde89f86fd23a5f22e616d15b56b51fe6208af7ef
覆盖安装。亮屏用同一段 1080p60 视频复测原版 Firefox + Manet，
约 16 秒收到 952 次累计视频提交、浏览器报告 6 / 951 帧丢弃。
宿主统计 974 帧全部直出，转写 0 帧。三张亮屏截图均显示六条
色带，红、绿、黄、蓝、品红、青采样值可区分，运动图案位置变化。
本轮是颜色短测，未重新测物理呈现帧率、CPU 或长期冻结。
Firefox 已退出，恢复自动后端、关闭兼容开关和熄屏。

### NV12 导出修复后正式 APK 回归

小米平板亮屏，同一段 1080p60 H.264，Manet，正式 APK
61b57e44f5b5ca9a4826b01fde89f86fd23a5f22e616d15b56b51fe6208af7ef。
系统 FFmpeg 软硬解 1200 帧的 NV12 和 PTS 完全一致。Firefox
和 mpv 的 Android 截图都显示正常六色条，六个区域的 RGB
在采样中最多相差 1。两款均走玄戒硬解和 NV12 直出，播放期
会话的宿主输出汇总分别为 7742 和 4337 帧直出，转写均为 0。

Firefox 运行约 129 秒。presentedFrames 视频提交平均
60.01 fps、最低 5 秒 59.53 fps，最长视频回调间隔 82.6 ms，
掉帧 14 / 7735，未见秒级冻结。mpv 对照约 73 秒，
使用 VA-API 和 Wayland GPU 输出，四段状态日志的显示掉帧
计数最大值分别为 2、0、0、0，解码掉帧均为 0。
Android 窗口层的连续样本中，Firefox 呈现间隔中位 8.32 ms，
mpv 为 16.66 ms。窗口层包含重复内容，采样区间也有空档，
因此不作为逐视频帧实际物理上屏率或最低五秒的证明。

| CPU 平均 / 中位 | Firefox（50 个样本） | mpv（25 个样本） |
| --- | ---: | ---: |
| 播放器进程组 | 66.6% / 56% | 31.4% / 32% |
| ASL 图形进程 | 41.5% / 43% | 35.3% / 35% |
| 玄戒 Codec2 | 29.5% / 30% | 23.1% / 23% |
| SurfaceFlinger | 42.0% / 42% | 24.5% / 24% |

CPU 以一个逻辑核为 100%，取 top 第二个一秒采样并跳过
启动、结束和无效样本。VLC 与 Venus 未纳入。测试后两款
播放器都已退出，恢复自动图形后端、关闭兼容开关并熄屏。

### Firefox 1080p60 CPU 与呈现节拍对照

同 APK、同片、Manet 和原版 Firefox。上一轮线程采样中，
Firefox 的 SurfaceFlinger RenderEngine 平均 17.9%，mpv 10.0%。
Firefox 的 ASL 图形进程占用还包括非 UI 线程、Mali 事件线程和
Wayland 合成线程，不能全部归给 Choreographer。正式源码所用
合成器的 vsync 路径只在场景标脏时绘制，不能假设每个 tick 都
重新绘制。下一步应将 Wayland buffer commit、damage、ASL
实际送出的缓冲 ID 和 SurfaceFlinger 呈现按帧配对，量出重复提交。

| 条件 | 平均 / 最低 5 秒视频提交 fps | 掉帧 | Firefox / ASL / 玄戒 / SurfaceFlinger 平均 CPU |
| --- | ---: | ---: | ---: |
| 120 Hz 基线（40 样本） | 60.00 / 59.55 | 10 / 7734 | 72.1% / 43.0% / 30.8% / 41.1% |
| 请求系统 60 Hz（39 样本） | 57.18 / 49.97 | 101 / 7713 | 88.7% / 37.6% / 27.9% / 37.7% |
| 临时 Firefox layout.frame_rate=60（48 样本） | 60.01 / 59.52 | 10 / 7732 | 70.5% / 41.8% / 30.1% / 42.9% |

CPU 以单个逻辑核为 100%。两次 120 Hz 运行最长视频回调间隔
约 81 和 82 ms。请求系统 60 Hz 的运行中实查面板仍为 120 Hz，
窗口呈现间隔中位 8.33 ms，最长视频回调间隔约 4 秒。该轮不是
60 Hz 性能数据，也不能把卡顿直接归因于请求。Firefox 临时配置
下窗口呈现间隔中位仍为 8.33 ms，CPU 变化小且未重复证明。
不合入配置或限频变更。测试结束恢复原刷新率请求、自动后端、
关闭视频兼容开关，并退出 Firefox 和熄屏。

### Firefox 1080p60 重复场景定位

正式 NV12 修复包只替换合成器作隔离诊断，Firefox 和 VA
驱动保持相同。亮屏 120 Hz，同一视频。23.287 秒对齐窗口中，
记录 Wayland DMA-BUF 挂载 1393 次；ASL 合成 2768 次，
1391 次使用新提交，1377 次继续使用同一代缓冲。按缓冲 ID 的
最新挂载代次统计，区分同一个 ID 被客户端重用。同期 Android
窗口层收到 2768 个有效呈现时间戳。这个对照说明存在实质的
重复合成和呈现，不能用窗口层的 120 Hz 当作视频帧率。

启用标脏来源探针后，2301 次标脏来自 surface_commit。
其中主视频子 surface 有 1481 次仅请求 frame callback、
无新缓冲且无 damage 的提交，另有 793 次有缓冲和 damage。
绘制与内容提交的两个阶段需要分离，确保只请求回调时仍能
在下一显示节拍收到通知，同时不把脏标记传播给场景。

子 surface 修正版在只有 frame callback、没有附加缓冲、
damage、颜色变更、子窗口位移或呈现反馈时，按 vsync 派发回调
而不重绘。仅覆盖顶层的第一轮候选未降低重复合成。扩展到实际
产生日志的子 surface 后，28.21 秒对齐窗口中有 1691 次新挂载、
1690 次合成。记录到的 1690 次合成都对应新的缓冲提交。
Firefox 视频提交平均 60.04 fps、最低 5 秒 59.59 fps，
掉帧 3 / 2151，最长回调间隔 47.22 ms。真机截图六色条正常。

11 个探针内 CPU 样本中，ASL 图形进程中位 37%，
SurfaceFlinger 中位 24%、平均 24.5%。上次无探针正式包基线
的对应中位数为 43% 与 41%。候选的 Firefox 进程 CPU 样本有
较大尖峰，两轮的探针和采样时长不同。不能从这组短测断言
整体 CPU 降幅。窗口层呈现采样有空档，沿用视频提交率口径。
候选保留于 asl-wayland-callback-only-experiment.patch。
暂未进行菜单、缩放、切后台恢复及无逐帧探针长跑回归，
正式 APK 已装回，恢复自动后端和熄屏。

#### 合入前回归

从 ASL-Native 正式源码应用隔离补丁，构建关闭逐帧探针的
候选。小米平板 Firefox 1080p60 长跑 129.2 秒，平均提交
59.99 fps，最低 5 秒 59.75 fps，11 / 7735 掉帧，最大回调
间隔 111 ms。窗口呈现连续样本的间隔中位 16.63 ms。
48 次 CPU 样本的中位数为 Firefox 54%、ASL 图形 38%、
玄戒 23%、SurfaceFlinger 25%，原 120 Hz 正式包是
56%、43%、31%、41%。候选 Firefox 和 ASL 的算术平均受
少数尖峰影响，本轮未确认这两项的平均值下降。

临时改变屏幕有效尺寸后应用重排，恢复尺寸并从最近任务回到
原窗口后，图案和累计提交均继续推进。复测 Firefox 文件菜单
时，候选截图在标签栏和工具栏出现局部空白，正式包按相同
键盘操作的对照图未见该局部空白。两轮也都没有可靠捕获
下拉菜单，不能给菜单验收通过。当前只确认候选存在需要
解释的交互差异，未把根因归给某个具体回调。
暂缓合入，平板保留正式 APK，临时尺寸、自动后端、
编解码兼容开关和熄屏状态已恢复。

### Firefox 菜单与工具栏空白分离验证

同一台平板用正式包和去重候选分别抓 WAYLAND_DEBUG。
Firefox 发出 xdg_surface.get_popup 后，正式包约 6.75 ms、
去重候选约 9.11 ms 就收到 popup_done。两轮都没有先收到
xdg_popup.configure。当前合成器的 get_popup 实现建立对象后
直接发送 popup_done，故菜单无法留在屏幕上。这是两个包共有
的路径。

把仓库中已有的 asl-xdg-popup.patch 应用到隔离构建后，
Firefox 收到 popup.configure(0, 62, 642, 1085)，确认
xdg_surface.configure 后提交菜单缓冲。只触发一次 Alt+F，
亮屏截图确认「文件」下拉菜单原位显示，Escape 可以关闭。
此前 Alt+F 后再点「文件」会让已经打开的菜单被客户端关闭，
不能把第二次点击后的截图当作打开失败。

关闭菜单一秒后的截图仍可见标签栏和地址栏局部空白。
分别用「弹窗补丁 + 限定到已有内容的独立 DMA-BUF 子 surface
去重」以及「只含弹窗补丁，完全没有去重」两版复测，
复现了同一类工具栏异常。可以排除去重是复现该现象的必要
条件，尚未定位像素在 Firefox 提交前还是 ASL 合成中丢失。
两轮都恢复正式 APK，未把弹窗和去重候选混合合入。

#### 工具栏像素丢失位置

只含弹窗补丁的隔离合成器在接收客户端缓冲时单独读回。
两份顶层 wl_surface#45 的 SHM 是透明底层。工具栏实际像素
来自 wl_surface#41 的 3065×1825 线性单平面 DMA-BUF。
读回在导入 ASL 绘制之前，按 DMA-BUF 同步协议访问。
菜单前的缓冲能看到完整标签、返回键及地址栏。关闭菜单后，
多次提交缓冲的同一位置已经出现空白，和 Android 截图吻合。
Wayland 日志显示后续连续挂载的 damage 主要为视频区
(197, 322, 2672, 1503)，工具栏没有随视频帧重新绘制。
这将异常定位到 Firefox 向合成器交付缓冲之前，尚不能在
WebRender 局部重绘和 Manet/Mesa 交换链内容保留之间定责。

同一弹窗候选用 ASL 软件图形后端、关闭硬解兼容开关、
原版 Firefox，同一材料和 Alt+F / Escape 操作对照。
关闭菜单后截图中标签文字和可见的地址栏区域保持正常。
这组软件对照同时改变了图形后端和硬解状态，因此不能单独
归因于某个 Mesa 组件。硬件路径未修复，保持合入暂停。
正式 APK 已装回，关闭测试会话并恢复自动后端和熄屏。

### Manet 工具栏修复与合入

小米平板同一隔离合成器、Firefox 和视频，Manet 只关闭硬解
后仍复现菜单关闭后的工具栏空白。此前读回已确认空白写在
wl_surface#41 的 3065×1825 线性 DMA-BUF 内，ASL 在导入和
合成前就能看到。保留 Manet 和玄戒硬解，仅将 Zink
render pass tracking/optimizations 关闭（ZINK_DEBUG=norp），
菜单关闭后标签、地址栏和导航按钮均保留。由此验证的是
Manet/Zink 的 render pass 优化路径触发，尚未追到单条
WebRender 绘制或具体 Vulkan load/store 指令。

合并候选包括 xdg_popup 的配置、归属及位置处理，回调去重
只覆盖已有内容、独立提交的 DMA-BUF 子 surface，并保留视觉
状态变化的重绘。ASL 使用选中的 Manet 后端时默认使用 norp，
应用可以通过显式 ZINK_DEBUG 保留自己的诊断选择。
原版 Firefox 同一 1080p60 片源，关逐帧探针跑 103.7 秒，
视频提交平均 60.00 fps、最低 5 秒 59.56 fps，掉 6 / 6202 帧，
最长视频回调间隔 81.36 ms。玄戒的五轮完整解码会话均记录
1200 帧 NV12 直出、0 帧转写。24 个一秒 CPU 样本的平均为
Firefox 59.8%、ASL 38.0%、玄戒 22.6%、SurfaceFlinger 24.9%，
100% 为一个逻辑核。提交帧率不等同物理面板逐视频帧计数。

正式 APK 73808b06c2fa38b76a726162fe85b158ece99cff509d331478aa500e60942ce5
覆盖装到平板。不注入 Zink 测试参数，真机截图确认文件菜单
原位展开、Escape 关闭，标签和地址栏完整。Firefox 已退出，
恢复自动图形后端、关闭硬解兼容开关并熄屏。

### 正式 Manet 工具栏合入后的跨应用回归

正式 APK 73808b06c2fa38b76a726162fe85b158ece99cff509d331478aa500e60942ce5，
小米平板亮屏 120 Hz。Chrome 由正式图标启动，标签栏、地址栏、
主菜单显示正常。Mousepad 由正式图标启动，文件菜单原位出现，
菜单和内容区随尺寸重排。两款均经临时显示尺寸变化核对，
该操作覆盖视口缩放，未单独验证自由窗口边缘拖动。mpv 正常
切换全屏、适配尺寸，独立复测可见屏幕播放控件。Firefox 与
mpv 播放均确认玄戒 VA 硬解、NV12 直出，视频色条正常。

同片 1080p60，Firefox 播放约 112.7 秒，mpv 正式采样约
101 秒。另取其中 16 秒 Android 录屏，用原始 PTS 解码，
在视频活动区域比较相邻灰度像素，阈值 0.10 或 0.20 平均
灰度差得到相同的更新计数。以下可见内容更新率取录屏中间
12 秒。窗口层呈现来自 SurfaceFlinger 的有效时间戳，
录屏约 60 fps，无法独立逐次验证物理面板扫描。

| 指标 | Firefox | mpv |
| --- | ---: | ---: |
| Android 可见视频更新 平均 / 最低 5 秒 | 59.83 / 59.6 fps | 59.29 / 58.6 fps |
| 窗口层呈现间隔中位 | 16.67 ms | 16.67 ms |
| 播放器掉帧 | 4 / 6745 | 16 次显示掉帧，0 次解码掉帧 |
| 播放器 CPU 平均 / 中位 | 60.5% / 55% | 29.9% / 30% |
| ASL 图形进程 CPU 平均 / 中位 | 37.7% / 38% | 36.4% / 36% |
| 玄戒 Codec2 CPU 平均 / 中位 | 23.6% / 25% | 23.6% / 24% |
| SurfaceFlinger CPU 平均 / 中位 | 24.6% / 25% | 23.8% / 24% |

CPU 取录屏结束后的一秒样本，分别 21、23 组，100% 为一个
逻辑核。Firefox 浏览器合成提交平均 59.99 fps、最低五秒
59.38 fps，最长视频回调间隔 81.72 ms，未见秒级停更。
mpv 掉帧计数按循环段的最大值相加，包含开播、全屏与尺寸
操作及录屏，前两个循环占 14 帧。最后退出附近有一条
vaExportSurfaceHandle 解码错误与 EGL 映射失败，播放期间
未见重复出现，尚未验证其清理时序。正式 APK 保留，视频
测试应用已退出，临时尺寸恢复、关闭兼容开关并熄屏。

### mpv seek、退出 VA 表面生命周期与自由窗口回归

正式旧包三轮播放、前后 seek、退出，1655 次 VA 导出中有
5 次解码错误。对齐日志后发现错误也发生于旧解码上下文重建，
而非只在最后关闭。只保留已完成直出表面的 FD 后，仍能
复现。状态探针记录到出错的表面仍归旧上下文，raw_fd 未取得，
表面在 seek 的 flush 中从待输出转为失败。关闭上下文会
提前使另一类已完成的直出帧失效，故同时修正这两个生命周期。

驱动在明确收到 reset/seek 时先用有界排空收取已提交的旧帧，
再 flush。普通等待仍不发送 EOS。已完成 VA 表面在上下文关闭
后保留自身 DMA-BUF 引用，直至表面复用、销毁或 VA 终止。
重新绑定时不向新解码器释放旧租约。隔离修复版三轮共 1812
次导出全部成功，前后 seek 后继续播放。三轮活动期 ASL 图形
进程 FD 为 334、338、335，关闭后对应图形进程与 mpv 退出，
恢复无这些进程的启动前状态。这不是同一常驻进程的空闲 FD
对照。

正式 APK 16e1c06d01bca6113077d49d984bcfc9d1a2c3eb06115ed97e0b318672a34d5a
覆盖安装。用同一 1080p60 素材播放约 64 秒后再前后 seek 和退出，
日志无 VA 导出或 EGL 映射错误。Android 录屏中间 12 秒的
可见更新平均 60.00 fps、最低 5 秒 59.8 fps，帧间隔采样中位
16.67 ms。mpv 日志各段最大显示掉帧合计 12，解码掉帧 0，
该计数包含开播、录屏和 seek。12 个录屏结束后的固定一秒
CPU 样本，平均 mpv 30.2%、ASL 36.2%、玄戒 22.6%、
SurfaceFlinger 24.8%，原正式包分别为 29.9%、36.4%、
23.6%、23.8%。100% 为一核。两轮时长及样本量不同，数据
未显示明显性能回归。

Chrome 与 Mousepad 真机均进入安卓自由窗口，以实际触摸拖动
右下边缘。截图可见窗框缩小，Chrome 地址栏和 Mousepad 菜单栏
保持显示。两次 Android 任务的报告边界都从
[2288,202][3338,2077] 变到 [2288,202][3338,2069]，
这组逻辑边界不量化 HyperOS 的视觉缩放。播放器源码未改动。
平板保留正式 APK，已关闭测试会话并恢复自动图形后端和熄屏。

### 2026-12-05 · 正式 VA-API 回归：B 帧尾帧与前后 seek

小米平板使用正式 APK
`16e1c06d01bca6113077d49d984bcfc9d1a2c3eb06115ed97e0b318672a34d5a`，
图形后端 Manet，临时开启 ASL 硬解兼容。Ubuntu 系统 FFmpeg
`8.0.4-3ubuntu2+asl3` 使用 APK 提供的 VA 驱动，未替换播放器。

| 真实码流 | VA 回读 | 单轮 | 循环 | 前后 seek |
| --- | --- | --- | --- | --- |
| H.264 带 B 帧 | NV12 | 600/600 | 1200/1200 | 匹配 |
| HEVC Main 带 B 帧 | NV12 | 600/600 | 1200/1200 | 匹配 |
| HEVC Main10 带 B 帧 | P010 | 600/600 | 1200/1200 | 匹配 |

尾帧、PTS 和逐帧像素摘要与软解一致。seek 探针链接系统 FFmpeg
共享库，比较初始、前移及后移三段的软硬解输出，硬解日志记录显式
reset/drain。系统 FFmpeg 的 H.264/AAC 普通编解码烟测也通过。

同一段 1080p60 H.264 彩条，两款原版浏览器用临时配置目录。
开播 8 秒向前跳到媒体 14 秒，开播 20 秒回到媒体 3 秒。
Firefox Wayland 由解码器日志确认前后 seek 后继续交付玄戒 NV12。
Chrome X11 使用既有显式 VA 设备和 ANGLE 参数，一个玄戒解码器
贯穿本轮，关闭时报告 2306 帧直接输出、1047 帧转写。
Android 截图确认两款浏览器在两次 seek 后均有对应的彩条画面。
Firefox 首次运行提示遮住了部分画面。

| 浏览器 | 结束网页掉帧计数 | 稳态最低约 5 秒视频回调 | 后跳最长视频回调间隔 | 浏览器 / ASL / 玄戒 / SurfaceFlinger 平均 CPU |
| --- | --- | --- | --- | --- |
| Firefox | 12/2966 | 59.76 fps | 1.70 s | 130.7% / 27.7% / 25.9% / 17.3% |
| Chrome | 0/3317 | 59.20 fps | 1.06 s | 40.0% / 29.6% / 27.3% / 19.3% |

每款 15 个约一秒的 CPU 样本，100% 为一个核。帧率来自网页
视频回调，Android 截图单独确认画面，未采硬件呈现栅栏。
掉帧计数为浏览器报告，seek 的暂停应看回调间隔。

### 2026-12-05 · Chrome 预导出 VA 表面的颜色修复

上轮 Chrome 的开播截图存在整片 RGB (30,76,16) 绿画面，seek 后
截图能看见彩条但用户仍观察到错乱，因此上轮不能作为颜色验收。
独立 libva 跟踪显示，Chrome 对新建表面先调用
vaSyncSurface / vaExportSurfaceHandle，随后才第一次
vaBeginPicture / vaEndPicture。导出日志为 `token=0` 且 FD 指向
分配时的线性缓冲；玄戒后续出帧时驱动仍会租用另一块 DMA-BUF。
此前处理待完成表面的导出未覆盖预导出顺序。浏览器缓存的导入
不会随驱动内部更换 FD 自动更新。

正式修复在导出已分配的线性 DMA-BUF 成功后记录该表面仍需写回
此缓冲。VA 收帧按目标槽位将该约束交给 Android 解码桥，复用
已有转写路径并保留玄戒解码。未预导出且满足条件的表面仍能直出。
Linux VA 驱动和 Android 解码桥使用同次构建，随 APK 成对覆盖。
保留上一版二进制在构建暂存目录用于回滚。

修复 APK SHA-256
`f42fac9e59d34a0fb08322a3599fe73d786cf8c2f0be0d967e9b994a2536df39`。
平板 Chrome 真机使用 Manet + X11 与同一 1080p60 片源，开播及前后
seek 后四张样本均可区分六条色带。日志显示 22 次预导出，
玄戒完成 2829 帧，全部写回既有线性缓冲。回调稳态最低约 5 秒
59.40 fps，浏览器报告 0/2791 掉帧。12 个 CPU 样本中 Chrome /
ASL / 玄戒 / SurfaceFlinger 平均 38.2% / 32.3% / 27.7% / 23.8%，
100% 为一核。现有帧率计数来自网页回调，截图用来校验像素。

### 2026-12-05 · Venus 恢复排查

同一台平板恢复 Venus 对照，正式会话日志报告
`Virtio-GPU Venus (Mali-G2-Ultra-NX MC16)`，原版 Firefox 前后
seek 后持续交付视频。正式会话脚本仅给 Manet 和 MaliBridge
开启 VA 显示载体。给隔离 Venus 进程恢复 VA 桥接环境后，仍未
观察到玄戒出帧，因此此次对照仅完成软件解码播放。此前 vtest
外部 DMA-BUF 导入是在隔离 APK 上验证的。后续需要先核对 APK
内 Guest ICD 和宿主 vtest 是否同时支持版本 5 的导入，再用 VA
样本验证外部缓冲导入，全程保留原版浏览器。

正式包内 vtest 可执行库 SHA-256 为
`144ed26b2724fe2ea8533b4f28ca29112629788f8c9bf67f6a094609e3a23318`，
其动态符号表没有本项目协议 5 导入处理器所调用的
`virgl_renderer_resource_import_blob`。独立验收构件
`23e68a8d1c7b0fa56ac3a905d0ae32b9f487de7a1745916c3f5424b1bfff37aa`
有该符号。正式 Guest ICD 仍是先前发布的
`a7ac78187ac1a085572cf13786aac96b645aadf7bc9a74fad451266309427bec`。
因此下一轮需先在隔离包配齐 Venus Guest 和宿主两端，再验收硬解。

### 2026-12-05 · 缓冲修复后 FFmpeg 与 Firefox 复验

系统 FFmpeg 在新包重复 H.264 NV12、HEVC Main NV12、HEVC
Main10 P010 的 600 帧、1200 帧及 seek，均与软解相符，
两个验证脚本退出码均为 0。普通 H.264/AAC 编解码也通过。

原版 Firefox Wayland 的五个解码段共 2687 帧直出、0 帧转写，
前后 seek 均有彩条画面。网页报告 8/2402 掉帧，稳态最低约
5 秒 59.96 fps。后跳回调间隔最高 2.16 秒，仍有可见等待。
12 个 CPU 样本中 Firefox / ASL / 玄戒 / SurfaceFlinger 平均为
164.8% / 27.7% / 25.1% / 22.1%。本轮关闭首次运行提示以便
获取完整画面，且样本时长与旧轮不同，不能归因浏览器 CPU 差值。

### 2026-12-05 · Chrome 同帧硬解与软解颜色对照

修复包、同一 Chrome、同一 Manet/X11 窗口及同一片源，唯一改动
是对照组禁用硬解。两轮视频回调均报告 mediaTime=5.000 s 时
冻结，取得实际 Android 3408×2272 截图。硬解轮的玄戒日志有
218 帧写回，软解轮无新玄戒会话。肉眼对照六色彩条、斜线、
棋盘格和点线图案位置一致。视频区域规则网格取了 7776 点，
通道平均绝对差为 1.00/255，其中 7350 点三个通道差均不超过
3，155 点至少一个通道差超过 30。保留该误差记录，无逐像素
完全一致的结论。本轮结束关闭测试窗口，恢复自动图形后端，
关闭 VA 兼容开关并熄屏。

### 2026-12-05 · Venus 协议 5 双端重建与隔离验证

平板 Ubuntu 从已应用 DMA-BUF 补丁的 Mesa 26.3.1 源码重新编译
Venus ICD，Android 用 NDK 从已应用同一协议的 virglrenderer
1.3.0 源码重建 vtest，沿用原 render server 和 renderer 库。
构建和覆盖测试使用临时项目，正式项目构件先保留原版本。

第一次宿主构建漏了 `ENABLE_VENUS`，直接拒绝启动参数。补齐后
双方能协商协议 5，但仍没有 Vulkan 设备。用此前通过的协议 5
宿主对照，同一新 Guest ICD 能枚举 Mali。对照 ELF 发现旧宿主
使用 eventfd，新宿主漏了 `HAVE_EVENTFD_H`，从而在 vtest
最大时间线查询中返回 0。补齐该项后重新构建的隔离包能选中
`Virtio-GPU Venus (Mali-G2-Ultra-NX MC16)`。宿主日志确认
协商到协议 5 并给真实导入的 DMA-BUF 返回资源 ID。UNIX
套接字探针在旧宿主对照也收到了 (1, 11, 5) 协议回复。

候选 APK SHA-256
`cff95908e23c5da6dc692fafd2738d1a444d66e7e0a50f5844b9a516cbff803c`。
新 Guest ICD SHA-256
`ce3d087bbe95345d7909be60c55e1d7a2518b243e6f8cbfad828044c053a150c`。

两款原版浏览器在隔离包各约 44 秒，使用相同 1080p60 H.264
彩条，开播 8 秒向前跳到媒体 14 秒，开播 20 秒返回媒体 3 秒。
截图显示两个跳转后均恢复彩条，协议日志分别确认导入了 DMA-BUF。
Firefox 五段共 2688 帧直出，Chrome 2818 帧写回预导出的缓冲。
Firefox 复核临时关闭首次运行提示，第一轮允许强制尝试 VA，
随后保留默认媒体设置也确认了玄戒，Chrome 沿用先前授权的
显式 VA 设备参数及原版二进制。

| 浏览器 | 视频回调最低约 5 秒 | 网页掉帧 | 前跳 / 后跳最长回调间隔 | 浏览器 / ASL / 玄戒 CPU | vtest / render server CPU |
| --- | --- | --- | --- | --- | --- |
| Firefox Wayland | 59.58 fps | 17/2378 | 0.66 / 2.05 s | 176.2% / 23.7% / 23.6% | 6.9% / 15.5% |
| Chrome X11 | 59.40 fps | 0/2787 | 0.78 / 0.86 s | 40.1% / 33.9% / 24.1% | 3.7% / 6.2% |

CPU 为约一秒采样，Firefox 11 次、Chrome 12 次，100% 为一核。
Firefox 第一轮开启逐帧日志，CPU 含日志开销。视频回调速率和
Android 截图分别用于观测更新节拍和画面，未测物理逐帧呈现。
Firefox 后跳仍有约两秒等待，与先前 Manet 约 2.16 秒同量级。

通过隔离验收后，将去掉探针的宿主与同一 Guest ICD 一起打进
正式 APK。ASL 的视频兼容开关也为 Venus 会话配置已有 VA
驱动和 EGL 载体。正式 APK SHA-256
`6b4d1d00b6c42e00465226bd93ff60fc5fe9b505f4ddb809ba3906d56c664406`。

正式 APK 覆盖装机后，板端 APK 与 Guest ICD 哈希分别等于上述
正式 APK 和新 ICD 哈希。对运行中的正式 vtest 从其 UNIX
套接字实发协议查询，收到 `1 11 5`。再用同一视频复测两款
原版浏览器约 33 秒。Firefox 使用默认媒体设置，Chrome 使用既有
兼容启动参数。两次 seek 后 Android 截图均显示正常彩条。
玄戒日志确认 Firefox 2033 帧直出，Chrome 2158 帧写回已导出
缓冲，未见软解回退。

| 浏览器 | 视频回调最低约 5 秒 | 网页掉帧 | 后跳最长回调间隔 | 浏览器 / ASL / 玄戒 CPU | vtest / render server CPU |
| --- | --- | --- | --- | --- | --- |
| Firefox Wayland | 59.58 fps | 7/1752 | 1.92 s | 192.6% / 25.2% / 23.2% | 6.2% / 15.1% |
| Chrome X11 | 59.40 fps | 0/2122 | 1.00 s | 45.2% / 30.4% / 26.5% | 4.0% / 7.8% |

每款 8 个约一秒 CPU 样本，100% 为一个核。帧率来自视频回调，
未采物理逐帧呈现。没有修改浏览器。结束后退出测试会话、恢复
自动后端、关闭视频兼容开关并熄屏，平板保留正式 APK。

### 2026-12-05 · Firefox 后跳预滚与 CPU 分项

小米平板、正式 APK、原版 Firefox、同一段 1920×1080 60 fps
H.264 彩条。通过正式图形会话分别选择 Venus 和 Manet，临时开启
ASL 视频兼容。同一文件的关键帧从 0.000 秒起每 4.167 秒一帧。
浏览器测试页标记 seek 请求和目标视频回调，Android 录屏按标记与
视频画面变化对照。另读取目标 BLAST 图层的 SurfaceFlinger 实际
呈现时间戳。录屏只作内容对照，图层呈现可包含重绘。

| 测试 | 后端 | 解码器重建开始 | 玄戒首张 NV12 投递 | Firefox 目标帧回调 | Android 画面变化 |
| --- | --- | ---: | ---: | ---: | ---: |
| 跳到 0 秒关键帧 | Venus | 62 ms | 93 ms | 101 ms | 100 ms |
| 跳到 0 秒关键帧 | Manet | 36 ms | 53 ms | 60 ms | 67 ms |
| 跳到 GOP 内 3 秒 | Venus | 57 ms | 82 ms | 2081 ms | 2083 ms |
| 跳到 GOP 内 3 秒 | Manet | 40 ms | 58 ms | 2496 ms | 2483–2517 ms |

均从测试页的请求时间计。浏览器时间与宿主 logcat 通过同一设备
的单调时钟对齐，录屏按两次标记相差计时，精度约 17 ms。
对照轮里，目标回调后第一条可用图层实际呈现时间戳差
Venus 29.7–44.1 ms，Manet 18.0–19.3 ms。录屏和实际图层
计数共同确认，秒级停更发生在目标视频帧提交之前。

额外一轮 Venus 的 Perfetto 中，3 秒后跳用 2183 ms。
旧会话在 3 ms 仍出最后一帧，新会话第 1 帧在 55 ms 出队，
第 181 帧在 2175 ms 出队。新会话需要从关键帧顺序预滚 180 帧
才能到目标。期间 183 次 MediaCodec 出队累计 1428 ms，
出队中位 7.73 ms；182 次桥接回包累计 6.35 ms，中位 0.03 ms。
后半段出队等待更长，第 121–180 帧的两段均值约 13 ms。
当前驱动已经在提交和收帧间分离接口，并启用低延时等提示。
测到的主要等待是输出就绪和预滚节拍。没有测到可通过调整
VA 回包或额外合成步骤消除的驱动阻塞，因此本轮保持代码不变。

约 72 秒的四次跳转对照记录，Venus 后跳两次实际回调等待
1.06、2.23 秒，Manet 为 2.07、1.92 秒。通过 /proc 的
进程和各线程累计 CPU 时间差，稳态 Firefox 在 Venus 平均
54.3%、中位 42.5%，Manet 平均 55.7%、中位 42.4%。
单秒峰值分别为 195.4%、193.7%，两次最高峰均未落在后跳窗口内。
Venus 峰值主要是 Firefox 主线程 77%、IndexedDB 与 IPDL 各
21%；Manet 为主线程 63%、IndexedDB 48%、IPDL 20%。
稳态 Renderer 平均分别为 11.5%、9.6%。100% 为单核。
浏览器此前接近两核的读数在本轮只作为尖峰观察，未复现为稳态。

#### 关闭录屏及逐帧探针后长跑

各跑约 123 秒，前段重复到 0 秒及到 3 秒的两个 seek。稳定阶段
从开播后第 27 秒计，SurfaceFlinger 目标层的实际呈现序列各覆盖
约 95 秒。玄戒输出日志持续覆盖每轮循环，未观察到软解回退。

| 后端 | 图层实际呈现平均 / 最低 5 秒 | 网页累计掉帧 | Firefox 平均 / 中位 CPU | ASL 图形进程平均 CPU |
| --- | --- | --- | --- | --- |
| Venus | 59.66 / 58.6 fps | 29/7250 | 53.2% / 40.3% | 32.7% |
| Manet | 59.82 / 58.8 fps | 25/7312 | 47.2% / 36.4% | 40.1% |

常规段网页视频回调平均 59.99 / 59.98 fps；图层实际呈现间隔
最大分别 58.3 / 58.2 ms。图层呈现按 SurfaceFlinger 完成时间戳，
网页掉帧全轮计，图层可包含非视频重绘。Venus 宿主 vtest 和
render server 的平均 CPU 另为 8.1% 和 18.5%。稳态 CPU 使用
累计时间差，各有 94 和 95 个约一秒样本。仍有单秒 Firefox
峰值 183.5% 和 196.7%。同轮 GOP 内后跳分别 2.44、2.00 秒。

预滚帧的压缩包大小与出队耗时 Pearson 相关约 -0.07，未支持
以包大小解释后半段变慢。Perfetto 逐帧切片仅覆盖单轮 Venus
完整的 3 秒跳转，Manet 使用浏览器、宿主首帧日志与 Android
呈现对照。正式 APK 和播放器均保留原样，退出测试窗口，恢复
自动后端、关闭临时视频兼容开关并熄屏。

### 2026-12-05 · Firefox、Chrome 和 mpv 的 3 秒预滚队列对照

同一小米平板、同一段 1080p60 H.264、同一 Manet 图形后端和玄戒
VA 硬解桥。播放到约 8 秒后精确返回 3 秒。Firefox 用 Wayland、
Chrome 用既有 X11 / ANGLE 兼容参数、mpv 用已验证的 Wayland
GPU 输出和 `absolute+exact` IPC。浏览器通过本地 HTTP 读取，
mpv 用同一原始 MP4 本地文件。首次尝试的 mpv gpu-next 输出
未稳定进入 seek，表中数据来自改用既有 `--vo=gpu` 的复测。

隔离 APK 仅为 Android 入队及取帧、VA 表面就绪和同步边界打点，
使用桥内部的帧 token 匹配同一帧，未改播放器。每款一次完整
后跳。浏览器终点是接近目标时间戳的首个视频回调，mpv 终点
是播放恢复 IPC，均未当成物理上屏时刻。三款均有实际画面。

| 播放器 | 后跳恢复 | 常见在途帧 | 入队到取帧中位 | 阻塞 VA 同步中位 | 上一帧取出到下一包入队中位 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Firefox | 2.339 s | 1 | 7.0 ms | 7.20 ms | +4.0 ms |
| Chrome | 1.161 s | 3 | 9.0 ms | 2.85 ms | −5.0 ms |
| mpv | 0.479 s | 5 | 9.0 ms | 1.00 ms | −7.0 ms |

负值表示下一包先入队。180 个新 GOP 相邻包中，Firefox 的
下一包始终排在前一帧取出之后。Chrome 和 mpv 的相邻包均可
重叠。Chrome 同一解码上下文还收了 seek 前的尾帧，统计在途和
时延时只配对 seek 后入队的 token。入队至取帧包括等待应用
调用取帧，不能视为玄戒硬件历时。Firefox 在新一包提交后立即
发起 PRIME2 导出，导出等待同一表面就绪，接着的公开
vaSyncSurface 大多立即成功。Firefox 表面就绪到下一包入队
中位 2.74 ms；取出到表面就绪中位 1.24 ms。Chrome 和 mpv
分别以三帧和五帧在途运行，已经验证当前 VA 接口可以流水化。

额外 Firefox 对照将直出 FD 请求单独计时。181 次请求中位
0.16 ms、P95 0.31 ms、累计 31.12 ms。它只是合并该往返的
理论节省上限，仍需交付同一 FD 及布局元数据。两轮 Firefox
后跳分别为 2.339 秒和 2.223 秒，单轮波动已超过这个上限。
主要差异来自应用是否在等待当前 VA 表面时已提交后续压缩包。
驱动必须在导出前交付正确的 DMA-BUF，不能给未完成的表面
提前返回成功，也无法预提交应用还未交来的访问单元。
本轮没有实测到可稳定缩短预滚的通用驱动改动，未合入探针或协议
变更。

输出路径有差异。Firefox 与 mpv 的本轮硬解会话使用 NV12 直出，
Chrome 的已导出表面按原有通用规则写回，使其取帧到 VA 就绪
中位约 2.61 ms，高于 Firefox 的 1.24 ms 与 mpv 的 0.95 ms。
即便 Chrome 多了转写，重叠提交仍明显缩短了总预滚时间。

核验后装回先前正式 APK，板端 SHA-256
`6b4d1d00b6c42e00465226bd93ff60fc5fe9b505f4ddb809ba3906d56c664406`。
关闭两端探针后，正式 Firefox 同条件回到 3 秒仍持续玄戒硬解，
网页从 seek 请求到目标帧回调约 2.38 秒。恢复自动图形后端、
关闭临时视频兼容开关并熄屏。

### 2026-12-05 · Firefox 161.0 VA-API 多帧在途配置核对

平板 `application.ini` 确认 Firefox 161.0，BuildID
`20261118180411`，SourceStamp
`b00bde68873aedb80bea5c3ff8eba8344b50d3b4`。对照已留存的
161.0 发布源码与 2026-12-05 的 Mozilla 主线源码。

- 161.0 的 `MediaFormatReader::NeedInput()` 要求当前
  `mDecodeRequest` 完成，输入入口一次调用 `Decode(aSample)`。
  GTK FFmpeg 的 VA 路径取到一帧后，在返回该次解码结果前调用
  `CreateImageVAAPI()`，其中先导出 PRIME2，再调用
  `vaSyncSurface()`。Mozilla 主线保留这两个边界。
  [主线 MediaFormatReader](https://searchfox.org/firefox-main/source/dom/media/MediaFormatReader.cpp#4415)
  [主线 VA 表面同步](https://searchfox.org/firefox-main/source/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp#4981)
- `media.video-queue.hw-accel-size` 和 `default-size` 调的是已经
  解码的画面缓存，`send-to-compositor-size` 调的是送入合成器
  的画面上限。`force-surface-zero-copy` 调的是 DMA-BUF 表面
  是否复制。硬解开关只决定硬解是否可用。VA 的硬解初始化将
  `thread_count` 设为 1。`extra_hw_frames` 是表面池容量，
  不改变提交时序。没有找到能绕过以上等待边界的首选项。
  [Mozilla 首选项定义](https://raw.githubusercontent.com/mozilla-firefox/firefox/main/modules/libpref/init/StaticPrefList.yaml)
  [FFmpeg 表面池字段](https://github.com/FFmpeg/FFmpeg/blob/master/libavcodec/avcodec.h)
- 标准 VA-API 已允许客户端在 `vaEndPicture()` 返回后先提交
  下一表面，再按需等待前面的表面。查询状态或带超时同步也要
  客户端采用。即使导出本身提前返回，当前 Firefox 随即调用
  `vaSyncSurface()`，后续访问单元仍未提交。现有 ASL 驱动已
  由 Chrome 和 mpv 实测支持同一片源的 3 帧与 5 帧在途。
  [libva 解码与同步接口](https://github.com/intel/libva/blob/master/va/va.h)
- Mozilla #1750388 记载过 VA-API 串行和慢解现象，合入的是
  慢解回退策略。#2049301 的预滚流水线提交改的是 macOS
  VideoToolbox 路径。主线共用 FFmpeg 代码另外具备在有 seek
  阈值时先丢弃目标前的解码输出、再创建图像的路径，可能减少
  导出开销。它仍保留单次 `Decode()` 的输入边界，且当前
  161.0 留存 FFmpeg 源码没有这一段。没有把主线的变化算作
  平板可用配置或实测收益。
  [Mozilla #1750388](https://bugzilla.mozilla.org/show_bug.cgi?id=1750388#c39)
  [macOS 预滚改动](https://github.com/mozilla-firefox/firefox/commit/6a2fdf596591)
  [主线 FFmpeg 丢弃旧输出](https://searchfox.org/firefox-main/source/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp#4261)

结论是现有原版 Firefox 161.0 GTK VA-API 播放路径没有找到让
多帧同时在途的配置。没有适用候选，未重跑画面、CPU 或 3 秒
seek，沿用既有正式包真机结果。播放器、驱动和配置未修改。

### 2026-12-05 · 官方 ARM64 Nightly 的精确后跳对照

在小米平板正式 ASL APK、Manet Wayland 同一配置下，使用现有
Firefox 161.0 和 Mozilla 官方 Linux AArch64 Nightly 163.0a1
（BuildID `20261203124804`，SourceStamp
`2ed5c347edb2451fb174d838a5c9cf848dcd767a`）。按 Mozilla 发布
清单验证压缩包 SHA-512，临时解包并为每轮创建独立 Firefox
配置。未替换系统 Firefox、驱动或 APK。按该构建的 SourceStamp
检查源码，确认 `MaybeDropFrame` 在 `CreateImageForFrame` 前。
[官方构件目录](https://archive.mozilla.org/pub/firefox/nightly/latest-mozilla-central/)
[对应解码源码](https://github.com/mozilla-firefox/firefox/blob/2ed5c347edb2451fb174d838a5c9cf848dcd767a/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp)

同一段 1080p60 H.264，静音播放约 8 秒后精确返回 3.000 秒。
两版均在开播和后跳后由 `c2.xring.avc.decoder` 交付 NV12。测量
终点为目标视频帧回调，并用 Android 截图验看恢复彩条。
未开逐帧日志的初轮，161.0 两次为 2.763、2.503 秒，Nightly
首次为 0.558 秒。Nightly 另一轮启动时 Wayland 连接 Broken
pipe，未运行到测试页，该轮无有效 seek 或 CPU 数据。

独立 VA 导出跟踪轮中，161.0 从新解码上下文的 token 1 导出，
Nightly 首次导出为 token 181，正好是目标帧。此前两版先前会话均
导出到 token 483。该对照证明 Nightly 不再逐帧导出被丢弃的 180
张预滚表面，参考帧仍交给解码器。跟踪轮 seek 为 2.432 与
0.603 秒。未在 Nightly 重新测解码器最大在途深度。

补录 Android 画面的对照轮，两版分别在后跳处连续约 2.083 秒与
0.583 秒近似静止。之后的录屏中没有第二段超过约 0.1 秒的静止，
Firefox 视频回调最大间隔约 58 ms，Nightly 约 61 ms。该结论限于
本轮录像及回调窗口。录屏差分只用于检查画面停更，没有用它推导面板帧率。

含该录屏轮在内，关闭逐帧 VA 日志的有效样本为 161.0
2.763 / 2.503 / 2.085 秒，Nightly 0.558 / 0.586 秒。
中位约 2.50 秒与 0.57 秒，缩短约 77%。录屏轮通过 /proc
累计进程 CPU 时间，seek 窗口 Firefox 与 ASL 图形进程合计
约 1623 / 476 CPU 毫秒，恢复后约 3.6 秒 Firefox 平均
46.4% / 45.4%，ASL 图形平均 33.5% / 36.7%。
CPU 以一核 100% 计，独立玄戒服务与 SurfaceFlinger 不计入。
两个短窗口会受进程调度影响，稳态没有测出明确的 Firefox CPU 降幅。

关闭测试窗口和临时硬解兼容开关，恢复自动后端。正式包、
系统 Firefox 与原用户配置保留原样。

### 2026-12-05 · Nightly Wayland 断连与 1080p60 长跑

Android 16:09:49 的 Dropbox 崩溃记录与失败轮 Guest 日志（UTC
08:09:49，`x11-session-3772.log`）对应。新合成器线程已于
16:09:49.452 在 PID 22687 启动。一个 X11 Activity 销毁时，
`CompositorSession.close()` 调用 `nativeRequestStop()`，Android
链接器找不到 JNI 实现，未捕获异常让共享图形进程退出。随后 Nightly
和 Xwayland 同时丢失 Wayland 连接。16:09:20 另有一次同栈崩溃。
`llvm-nm -D --defined-only` 确认原 APK 内的合成器缺少该符号。

隔离候选 APK 只替换 ARM64 合成器，恢复仓库已有的
[会话停止与资源清理补丁](../dependencies/patches/native/asl-compositor-stop.patch)。
替换库 SHA-256
`fce42fcf99036f94201c5e516ba051efc6207c2cf2c6c48e9b3f2819992ec3ee`。
在打包和换库时用 `llvm-nm -D --defined-only` 检查
`Java_com_droiddeck_launcher_wayland_WaylandCompositor_nativeRequestStop`，
并用相邻两个窗口复测，避免新窗口与正在关闭的窗口一起退出。

原 APK 上的单窗口基线使用同一段 1920×1080 H.264 60 fps 视频、
Manet Wayland、官方 Nightly 163.0a1 独立配置。约 127 秒内交替跳
到 14 秒及 3 秒，各六次。六次后跳到目标视频帧回调分别为
653、578、514、607、570、652 ms，中位约 593 ms。Android
录屏覆盖的一次约 667 ms 恢复更新。每次后跳后的 Android
日志均记录 `c2.xring.avc.decoder` 初始化并交付 NV12，临近的
解码统计为直出且转写为零。页面报告掉帧 19 / 7291。排除开播
和主动 seek，视频帧回调最大间隔约 81 ms，最低约 57.5 fps
（约 5 秒的连续回调窗口）。录屏覆盖 25 秒，只验看该段的实际
输出，不用于推算整轮的物理屏幕帧率。

稳态 `/proc` 取样剔除录屏和 seek 区间，以一核 100% 计。
Nightly 全部进程平均 45.9%、中位 34.6%，单个约 1 秒采样峰值
217.6%。ASL 图形进程平均 37.9%、中位 38.4%、峰值 46.4%。
不含单独的硬解服务与 SurfaceFlinger。


候选包多窗口回归播放 74 秒。Nightly 合成线程和三个随后启动
的 X11 测试窗口均运行在同一 Android 图形进程 PID 32703。
三个测试窗口分别超时退出，三个合成器线程都单独结束。Nightly
返回可见时继续出帧，直到其测试会话正常退出，未新增 Android
图形进程崩溃。前两次未被测试窗口覆盖的后跳耗时 563、694 ms，
其中录屏覆盖的一次约 567 ms 恢复可见。打开其他窗口期间的前景
切换会影响视频回调，该轮 FPS 与 CPU 不用于无干扰性能比较。


候选包另跑无窗口切换的 126.4 秒。同一 Nightly、Manet 和样片，
六次回到 3 秒的目标帧回调为 530、570、536、465、541、613 ms，
中位 539 ms。Android 录屏覆盖的一次约 533 ms 恢复可见，另有
一张实机截图可见完整彩条。六次均有玄戒 H.264 硬解及 NV12
交付日志，观察到的解码摘要均为直出、零转写。视频回调稳态平均
59.95 fps，约 5 秒最低 58.64 fps，页面累计掉帧 28 / 7278。
排除开播和主动 seek，最长回调间隔约 114 ms，仅一次超过
100 ms。没有持续冻结或 Wayland 断开。25 秒 Android 录屏的
每 5 秒画面差分更新为 46.0–49.2 次/秒，该值受采集影响，
不能视为物理屏幕帧率。稳态 Nightly 平均 CPU 47.0%、中位
34.6%，ASL 图形进程平均 41.7%、中位 43.2%。与原包本次
对照相比，ASL 图形进程平均高约 3.8 个百分点，单轮不足以区分
构件影响和测量波动。

隔离候选 APK SHA-256
`d1f758e5012c64b0ff28304336d6e72cb48d5c9c92fd36278e839d1b0196a662`。
本机临时构件位于 `%TEMP%/asl-nightly-stop-qa/candidate.apk`。
结束后通过平板上已安装 APK 的 SHA-256 验证原包恢复，
后端恢复 AUTO。Nightly 二进制及隔离配置仍在，正式播放器
和它的配置未被替换。


### 2026-12-05 · 合成器退出修复合入正式 APK

将隔离验证通过的合成器库合入
`app/src/main/jniLibs/arm64-v8a/libdroiddeckwayland.so`，
用 ASL 的 `:app:assembleDebug` 重新打包。新 APK SHA-256
`d18000784820b74cea91ac7b5f923b435b9c465f5f6b7e48d45be8048ce0723`。
从成品 APK 提取 ARM64 ELF，`llvm-nm -D --defined-only` 确认
`Java_com_droiddeck_launcher_wayland_WaylandCompositor_nativeRequestStop`
为已定义的全局函数（`T`）。APK 中库的 SHA-256 与隔离验证版本一致。
旧包保留在本机 `%TEMP%/asl-stop-formal/baseline.apk` 供对照或回滚。


真机已覆盖安装，设备端 `base.apk` 的 SHA-256 与本机构建一致。
Firefox 161.0 与隔离 Nightly 同时各开独立 Android 任务。通过 Android
单任务移除双向复测，两个浏览器测试窗口分别退出，Wayland 合成器
线程各自结束，共享图形进程仍为 PID 13398，剩余浏览器的视频帧计数
继续增长。测试曾尝试点 kiosk 壳的 ×，该操作未可靠结束对应任务，
本项以 Android 单任务关闭、合成器线程退出及剩余窗口继续出帧为验收口径。

已从各独立配置的 `compatibility.ini` 核对实际加载的版本。上节
单窗口原包基线为 Nightly 163.0a1，之后隔离 Nightly 在自身目录
完成上游自动更新。上节出现 114 ms 间隔的隔离修复包轮，以及本节
换包前后两轮，均为 164.0a1、BuildID `20261204215948`。本节
两轮适合直接对照合成器构件差异。系统 Firefox 仍是 161.0，
BuildID `20261118180411`。


同轮 Nightly 164.0a1 在相同的 Manet Wayland 配置、同一 1080p60
H.264 片源下，换包前后各播放约 126 秒、后跳 3 秒各六次。
CPU 以一核为 100%，取 `/proc` 进程累计量，剔除录屏和主动 seek。
帧率是页面视频帧回调，Android 录屏只用于核对抽样实际画面及后跳。

| Nightly | 回调最低约 5 秒 | 页面掉帧 | 无主动跳转最大间隔 | ASL 图形 CPU 平均 / 中位 | Nightly CPU 平均 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 换包前 | 58.36 fps | 26 / 7313 | 81.16 ms | 37.4% / 37.6% | 46.4% |
| 正式修复包，多窗口复测后沿用图形进程 | 57.57 fps | 30 / 7279 | 81.94 ms | 46.8% / 48.2% | 42.8% |

正式包 Nightly 六次回到 3 秒的目标帧回调为 575、363、661、
450、571、445 ms。Android 录屏覆盖的一次约 583 ms 恢复画面。
未复现 114 ms 的间隔，期间仍使用玄戒 H.264 硬解和 NV12 直出。
正式包多窗口复测后这轮的 CPU 增量主要在 Mali 事件线程
（2.9% → 5.8%）、Wayland 合成线程（2.0% → 4.2%）及占用最高的
通用工作线程（11.2% → 14.4%，线程名不同，未确认职责相同）。
该轮与换包前相比有图形进程热启动的差异。


原版 Firefox 161.0 在正式修复包上播放约 120 秒。主动跳转
区间按 seek 完成事件剔除，稳态最低约 5 秒视频帧回调 59.4 fps，
页面报告 27 / 6520 掉帧，最长稳态间隔约 100 ms。六次后跳均
恢复，耗时 2.10–2.31 秒，录屏覆盖的一次约 2.33 秒；硬解仍为
`c2.xring.avc.decoder`，NV12 直出。稳态 ASL 图形进程平均 38.7%，
Firefox 平均 50.2%。Firefox 161.0 的后跳耗时与之前记录的
预滚行为一致。


补测取消 kiosk 后，Firefox 外壳 × 在一次测试中仍未在 8 秒内
结束 Android 任务。随后关闭该测试任务验证清理。此现象继续作为
窗口关闭按钮的单独问题记录，JNI 退出隔离的通过条件以实际任务
结束和另一个窗口继续更新为准。


冷启动正式包后用 Nightly 164.0a1 补测 78.6 秒。四次后跳
全部恢复，玄戒硬解和 NV12 直出仍正常。稳态视频回调的最长间隔
80.4 ms，最低约 5 秒 59.52 fps，页面报告掉帧 15 / 4836。
用三轮共同覆盖的第 33–77.5 秒比对（剔除 seek，录屏已结束），
ASL 图形进程平均 CPU 为旧包 37.3%、正式包冷启动 40.5%、
多窗口测试后的正式包 44.8%。冷启动增量约 3.2 个百分点，
多窗口后的增量约 7.6 个百分点。本轮看到 CPU 上升，尚未隔离出
多窗口进程状态、Mali 调度和其他负载对增量各自的贡献。
测试后确认平板仍安装正式修复包，恢复自动后端、关闭临时硬解
兼容开关，保留隔离 Nightly。安装后未新增 ASL 崩溃记录。


### 2026-12-05 · 多窗口退出资源与 1080p60 重复合成回归

正式退出修复包在单窗口播放亮屏时，10 秒内约 572–573 个客户
GPU 帧对应 1145–1152 次 ASL 合成及拷贝。先前同片按缓冲代次
的追踪已确认，主要多出来的是独立 DMA-BUF 子 surface 的
纯回调提交被当成视觉变更。对照 12 月 5 日装机的退出修复库
同源文件，确认这套构件缺少已经验证过的
[回调去重补丁](../dependencies/patches/native/asl-wayland-callback-only.patch)。
重新编译后保留仅请求回调时的 vsync 通知。新缓冲、damage、颜色、
位置和呈现反馈仍走原来的绘制流程。

三次顺序打开并退出 X11 辅助窗口，基线进程的三个辅助合成器
线程逐一退出。保留最终一个窗口时的 FD 快照从 338 到 331，
Mali 设备 FD 均为 8，eventfd 均为 23，sync_file 从 25 到 20，
DMA-BUF 从 59 到 58。Mali 事件线程保持 3 条，Wayland 合成线程
保持 1 条。额外保留的是四条 Java 调度工作线程与一条进程回收
线程，当前采样中没有逐轮增加的 Mali FD 或合成线程。之前多窗
后较高的 CPU 仍不能仅凭这组数据归因于关闭阶段。

同时恢复外壳关闭的顶层查找。保留有效的键盘焦点目标，缺少
该目标时查找同一会话最上方的可见顶层，通过标准 xdg_toplevel
close 请求交给应用；补丁为
[asl-close-focused-or-visible.patch](../dependencies/patches/native/asl-close-focused-or-visible.patch)。
以退出修复库原有的其余链接对象重新链接，APK 保留
`nativeRequestStop` 和 `nativeCloseFocusedToplevel` 两个 JNI 导出。
成品 APK SHA-256
`af5dffe23838b2148517792f415bbfd57e33a1078b3345b8f0c04d9468358f5a`。


回调去重候选把稳态计数从约 1145 次拷贝 / 573 个新帧降到
574 次拷贝 / 574 个新帧，确认额外合成可去除。随后 Nightly 长跑
后段出现新一轮短卡顿。多个 10 秒窗口的新内容提交本身降到
约 30–42 帧/秒，合成器的拷贝数与到达的新帧数接近。浏览器
报告 1405 / 7292 掉帧；按主动 seek 的完成事件剔除跳转区间，
最长帧回调间隔 363 ms。该轮仅凭 10 秒计数还不能定位到 VA
取帧、客户端节拍或缓冲归还。去重候选保留在本机隔离构建，
正式包仅纳入外壳关闭的通用修复并保留退出 JNI。


只合入关闭修复的正式 APK SHA-256 为
`4a4d74a3f29ce42c835fc37b4d128bc8105559d3941cdd7a57131078ef197f02`。
小米平板用原版 Firefox 161.0 和隔离 Nightly 164.0a1 双向复测，
直接点外壳 ×，未先点击浏览器内容。Firefox 任务 3768 和 Nightly
任务 3772 分别真实移除，对应合成器线程正常结束。剩余同进程
窗口继续出帧，页内计数分别为 486→542 和 478→549，
共享图形进程 PID 18041 保持存活。

只修关闭的正式包主动 seek 长跑也出现短卡顿。页面报告
1950 / 7233 掉帧，跳转之外最长帧回调间隔 364 ms，ASL 图形
进程平均 54.0%。去重候选这一轮平均 42.9%。两者的客户端新
帧到达都在后段减少，因此掉帧无法归结为是否启用去重。旧版
辅助窗口对照有前后台切换，不能与这两轮的掉帧直接比较。


一次无主动跳转的尝试发现自动化超时后仍有一个 Nightly 测试任务
存活，日志记录两个合成器实例仍在接收客户端缓冲。该轮剔除，
重新安装 APK 后各只保留一个测试窗口。旧包与只修关闭的正式包
分别播放同片约 74.9 秒，不主动 seek，期间确认玄戒 H.264 硬解。

| APK | 视频回调均值 / 最低约 5 秒 | 最大回调间隔 | 页面掉帧 | ASL 图形 CPU 平均 |
| --- | ---: | ---: | ---: | ---: |
| 旧包 | 60.01 / 59.52 fps | 80.86 ms | 63 / 4495 | 48.8% |
| 关闭修复正式包 | 60.00 / 57.94 fps | 80.70 ms | 33 / 4495 | 49.2% |

该对照未复现 114 ms 间隔，但仍有较短的帧间隔波动，正式包的
约 5 秒低谷仍未稳到 60。CPU 差 0.4 个百分点，本次未重现
之前的多百分点差异。以上为浏览器视频回调口径。现场继续保留
关闭修复正式包，已核对 APK SHA-256、恢复 AUTO、关闭临时硬解
兼容开关，且无剩余 X11 测试任务。播放器保持原版。


### 2026-12-05 · 逐帧追踪 Nightly 的短卡顿

隔离 APK 只替换合成器和 Android 解码桥，Ubuntu VA 追踪库从
临时目录加载。Nightly 164.0a1、Manet Wayland、亮屏及同一段
1080p60 H.264，日志确认 `c2.xring.avc.decoder`。以单调时间
对齐玄戒、VA 及 Wayland，Firefox 的 UTC 日志以同一进程启动时
采集的 UTC／单调时钟锚点转换。Android 实际呈现使用目标
SurfaceView 的 SurfaceFlinger 延迟记录，Perfetto 的显示帧
和 SurfaceView setBuffer 在覆盖区间互相核对。Vulkan 窗口的
RGB 缓冲没有解码 token，因此 token 到 Firefox 解码 PTS 可以
直接配对，后面的 RGB 到显示以缓冲代次和时间窗核对，保留
无法逐张判定的边界。

原包去重关闭，排除主动 seek。例一在浏览器时间约
13.547–14.111 秒发生 564 ms 的视频回调断档，期间玄戒输出、
VA 同步和 VA 导出均持续 29 次，Wayland 主 RGB surface 无新挂载。
合成器完成 37 次提交，内容代次始终为 615。目标 SurfaceView
也有 37 个实际呈现时间戳。该窗口的连续 VA 完成间隔中位
19.38 ms、VA 等待中位 14.79 ms，完成到下一包提交中位
4.65 ms。PTS 每帧只前进约 16.67 ms，因此即使有持续输出，
可交给浏览器的帧仍逐步迟到，先缺失的是客户端的新 RGB 内容。

例二在浏览器时间约 106.669–107.153 秒。该 484 ms 内，玄戒、
VA 同步与导出各 26 次，只有 1 个新 Wayland RGB 缓冲，却有
32 个合成提交、32 个目标 SurfaceView 实际呈现时间戳。Perfetto
同窗记录 32 个 SurfaceView setBuffer 及 32 个显示呈现。
其中 29 次使用上一内容代次 3470。token 634 对应 Firefox PTS
10.550 秒，在选定窗口起点后 13.46 ms 取到玄戒输出、14.49 ms
完成 VA 同步、14.51 ms 导出。该窗相邻 VA 完成中位 19.04 ms；
完成距下一包提交中位 3.57 ms。全轮 8827 个唯一配对的 token 中，
玄戒取帧到 VA 同步返回中位 0.81 ms。该段的主要现象是显示继续
重复上一帧，解码交付节拍和客户端选帧累积落后。逐帧日志与
Perfetto 本身有开销，这轮掉帧率不能用于判断正式播放性能。

这组证据没有发现某一帧在 VA 回包后被 Wayland 或 Android
丢弃，也未定位到可在驱动内消除全部 16.67 ms 超预算的单项等待。
以实测 0.81 ms 为限，缩短玄戒取帧后的桥回包本身不足以覆盖
代表窗口中约 2.4 ms 的每帧缺口。继续用关闭探针的包比较去重
开关，保持播放器、正式合成器和 Ubuntu 正式驱动原样。


#### 去重开关长跑对照（无逐帧探针）

同一 Nightly、Manet、玄戒以及 1080p60 片源，两组都关闭录屏、
逐帧日志和 Perfetto。先跑正式关闭修复包，随后临时替换成仅
增加已有回调去重的合成器。每轮按相同节奏交替到 14 秒和 3 秒，
各 6 次。播放时钟统计剔除主动跳转区间。最低约 5 秒取页面
`totalVideoFrames - droppedVideoFrames` 的增量。另列视频回调
计数，以便看出它与有效交付计数之间的差异。

| 去重 | 最低约 5 秒有效视频帧计数 | 最低约 5 秒回调计数 | 最长非主动跳转回调间隔 | 页面掉帧 | ASL 图形 CPU | Nightly CPU |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 关 | 4.60 fps | 51.15 fps | 605 ms | 2025 / 7222 | 52.6% | 48.2% |
| 开 | 2.80 fps | 45.35 fps | 807 ms | 2074 / 7218 | 44.7% | 39.5% |

CPU 为稳定采样区间的算术平均，以一核为 100%。合成次数与
新内容数量比值按每 10 秒统计窗口取中位，为 2.51 和 1.00。
去重减少重复合成和 CPU，但在这组跳转压力里两边都未稳定。
最低有效视频帧计数为浏览器质量统计；Android 的窗口呈现还
包含同一视频内容的重复显示。去重构件保留隔离，附加 Vulkan
和 VA 探针没有进入正式包。


压力对照的 Android top 每组取 35 个间隔采样。玄戒 Codec2
服务平均 20.8%／20.9%，SurfaceFlinger 平均 21.6%／12.9%
（去重关／开）。这些进程独立于表中的 ASL 图形进程。

另外去掉所有手动 seek，各播放约 77 秒。关闭轮后段显示节拍
中断，连续播放比较取两轮共同亮屏的前约 49 秒，CPU 取第
33–48 秒。去重关／开的最低约 5 秒有效视频帧计数分别
57.18／58.17 fps，最长回调间隔 80.34／80.48 ms，掉帧
63／2904 和 29／2904，ASL 图形平均 CPU 44.2%／44.5%。
该轮连续播放的改善不足以通过压力轮的稳定性要求，去重未合入。

复测结束后，设备端 `base.apk` 已核对为带关闭修复的正式 APK
`4a4d74a3f29ce42c835fc37b4d128bc8105559d3941cdd7a57131078ef197f02`，
后端恢复 AUTO、临时硬解开关关闭，测试窗口均已退出。
隔离包及追踪数据保留在本机临时目录 `asl-frame-diag`、
`asl-short-stall-hw`。未改任何播放器或替换正式 VA 驱动。


### 2026-12-05 · Nightly 单帧交付耗时与 DMA-BUF 合并回包实验

同一 1080p60 H.264 视频，Nightly 164.0a1、Manet、玄戒，
保持正式的关闭修复，合成去重关闭。按同一 token 对齐前轮的
队列提交回执、玄戒取帧、VA 同步、导出和下一提交回执。
毫秒数为各段单独计算的中位数；提交时间点在 MediaCodec
成功入队回执后，未把与回执之间的 IPC 算成芯片执行时间。

| 区间 | 入队回执到取帧 | 取帧到 VA 同步 | VA 同步到导出 | 导出到下一包入队回执 | 相邻入队回执 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 开播后 2–7 秒，298 对 | 11.755 | 0.799 | 0.009 | 3.591 | 16.556 |
| 跳转后约 13.55–14.11 秒，29 对 | 13.806 | 1.029 | 0.013 | 4.639 | 19.344 |
| 跳转后约 106.67–107.15 秒，25 对 | 13.492 | 1.017 | 0.014 | 3.485 | 18.656 |

卡顿段仍逐帧取到玄戒输出，主要增量来自取帧等待，以及部分
区间导出到下一包的间隔。浏览器报告掉帧增长时，VA 已成功
交付，但新 Wayland RGB 缓冲明显减少。Android 继续呈现旧的
合成内容，解码 token 在这段路径没有变成新的窗口缓冲。

隔离候选给 VA 桥增加一条收帧协议，将直出的 DMA-BUF FD 和
stride、UV offset、size 随帧事件一起返回，省去随后一次
`VDEC_RAW_GET`。旧消息仍由宿主支持；新消息只由这次成对的
隔离驱动使用。软件转写兜底与租约释放口径保持原样。候选的
系统 FFmpeg 同片硬解读回 NV12，全 1200 帧及 PTS 的 framemd5
与软解一致，两份 SHA-256 都是
`ff33ff2ad7766e10f4092dee3649ca55cabab956df47d84479dfbeb7fd25dbf5`。


#### 原版 Firefox 的丢帧位置与实际收益

用原版 Nightly 自带 Gecko Profiler 记录 `VideoSinkDroppedFrame`，
按 RDD 导出的 PTS 和单调时间匹配启动后的同一解码会话。旧回包
轮的 1320 条丢帧 marker 中，1190 条能匹配成功 VA 导出；这些
匹配帧的结束 PTS 全都已落后于 VideoSink 的播放时钟，落后
中位 159 ms。例一 token 184 对应 3.050 秒 PTS，VA 导出成功
约 17.65 ms 后，VideoSink 在播放时钟 3.083204 秒时丢弃该帧，
该帧结束时间为 3.066666 秒。没有匹配上的 marker 不据此定责。
这解释了先前 Wayland 只拿到一个新 RGB 画面的现象。

在同一个诊断 APK 中切换旧回包和同回包交付 DMA-BUF，按真实
`AMediaCodec_queueInputBuffer` 返回及取出时刻测量，共匹配
2537／2558 个连续 token。中位时延单位为毫秒。

| 阶段 | 分两次回包 | 同回包携带 DMA-BUF |
| --- | ---: | ---: |
| 入队完成到取帧 | 12.465 | 12.495 |
| 取帧到 VA 同步 | 0.790 | 0.664 |
| VA 同步到导出 | 0.010 | 0.010 |
| 导出到下一包实际入队 | 3.821 | 3.739 |
| 相邻实际入队中位 / P95 | 17.175 / 20.728 | 16.995 / 20.343 |

使用去重关闭、探针关闭的正式基线和隔离候选，按相同节奏各
向前跳 6 次、向后跳 6 次，比较约 127 秒的共同覆盖。最低约
5 秒有效帧率按浏览器 `totalVideoFrames - droppedVideoFrames`
增量计算，剔除主动 seek。CPU 取第 33–126 秒内不与 seek
重叠的进程样本，100% 为一个核。

| 指标 | 正式基线 | 合并回包候选 |
| --- | ---: | ---: |
| 最低约 5 秒有效视频帧率 | 4.60 fps | 4.40 fps |
| 页面报告掉帧 | 2025 / 7222 | 1957 / 7186 |
| 最长非主动跳转回调间隔 | 605 ms | 686 ms |
| ASL 图形 CPU | 52.8% | 53.6% |
| Nightly CPU | 46.5% | 44.5% |

候选减少约 0.13 ms 的取帧到同步开销，长跑最低帧率仍未通过，
协议未合入。实验源码保留于
[receive-pending-with-raw.patch](../dependencies/runtime/codec/experiments/receive-pending-with-raw.patch)，
在当前混合换行的工作区用 `git apply --check --ignore-space-change`
校验。只验收了该 NV12 片源，未覆盖 P010、其他解码客户端或
新旧协议在线切换。测后设备的 APK SHA-256 已核对为
`4a4d74a3f29ce42c835fc37b4d128bc8105559d3941cdd7a57131078ef197f02`，
为正式关闭修复版。后端恢复 AUTO，临时硬解开关关闭，测试窗口
均已退出，播放器未修改。


### 2026-12-05 · Codec2 完成事件与宿主入队的分段对照

小米平板上用同一段 1080p60 H.264、原版 Nightly 164.0a1、
Manet Wayland 和玄戒硬解。先连续播放，随后交替跳到 14 秒和
3 秒。隔离 APK 只增加宿主时间戳，VA 追踪驱动由临时路径加载。
合并回包和合成去重均关闭。Perfetto 只采 video 类别，以
Codec2 实例、进程和 token 对应 `CCodecBufferChannel::queue`
和 `onWorkDone`，再接上 ASL 的 take、回包、VA 同步和下一包
宿主收包。通过 Perfetto 的单调时钟快照换算，共严格串起
7469 个跨相邻帧的周期。Codec2 的完成时间是 Android 框架给出的
完成事件，含反馈路径，未测芯片内部的物理执行时间。

先在正常样本中选取未出现明显掉帧的采样窗，再从四次回到 3 秒
后的卡顿窗口取相同素材帧。483 对样本覆盖 144 个不同帧，
对应 H.264 POC 逐对相等。排除 seek 本身的等待。以下为毫秒，
每格是中位数／P95。各段中位数独立计算。

| 阶段 | 正常播放 | 回跳后卡顿 |
| --- | ---: | ---: |
| Codec2 入队到完成事件 | 12.01 / 13.33 | 13.82 / 15.14 |
| Codec2 完成到线程取出 | 0.21 / 0.52 | 0.24 / 0.54 |
| 取帧到宿主发出 VA 回包 | 0.52 / 1.08 | 0.63 / 1.13 |
| 宿主回包到 VA 同步返回 | 0.28 / 0.69 | 0.30 / 0.68 |
| 宿主回包到下一包抵达 | 3.00 / 5.13 | 2.71 / 4.73 |
| 下一包抵达到 Codec2 实际入队 | 0.34 / 0.79 | 0.41 / 0.87 |
| 相邻实际入队的整个周期 | 16.68 / 19.12 | 17.92 / 21.06 |

在同帧配对中，入队到完成的增量中位 1.64 ms，取帧唤醒增量
中位 0.035 ms，宿主再入队增量中位 0.067 ms。回包到下一包
抵达反而缩短约 0.35 ms。更宽的卡顿分组 3163 帧同样将主要
增量指向入队到 Codec2 完成。该轮未定位到能收回这段预算且由
ASL 自己控制的额外等待，保持现有驱动。记录保留于本机临时
目录 `asl-c2-stage-run`，包含 Perfetto 与 token 原始记录。


另以已恢复的正式 APK 和隔离 Nightly 配置关闭逐帧日志、
Perfetto、录屏，按相同节奏播放约 131 秒。以下最低约 5 秒
按浏览器 `totalVideoFrames - droppedVideoFrames` 增量计算，
最长间隔采用页面视频回调。两个指标都排除主动跳转的等待，
各阶段掉帧列保留该阶段页面上报的全部掉帧。CPU 用稳定区间
的进程累计时间计算，100% 为一核。

| 播放阶段 | 最低约 5 秒有效视频帧率 | 最长回调间隔 | 页面掉帧 | ASL 图形 CPU | Nightly CPU |
| --- | ---: | ---: | ---: | ---: | ---: |
| 首次跳转前（第 5–37 秒） | 55.96 fps | 80.56 ms | 60 / 1891 | 53.1% | 57.3% |
| 反复跳转阶段（第 39–131 秒） | 3.60 fps | 443.16 ms | 1821 / 5259 | 54.9% | 35.9% |

全轮累计掉帧 1890 / 7578。后半段 ASL 窗口仍反复呈现已有
内容，例如 10 秒内合成 880 次，新提交 122 次。窗口呈现
次数不用于推算有效视频帧数。

没有发布新驱动或合并任何候选。设备端已核对仍使用带关闭修复
的正式 APK（SHA-256
`4a4d74a3f29ce42c835fc37b4d128bc8105559d3941cdd7a57131078ef197f02`），
恢复 AUTO 和关闭临时硬解开关，测试窗口已退出，播放器保持原版。


### 玄戒原生 MediaCodec 单帧在途对照（2026-12-05）

小米平板使用同一 1920×1080 60 fps H.264 素材，文件 SHA-256 为
`d6965182b425bd96d187f34aca9b711871d7a288717588752c14d8161249a28e`。
独立 NDK 程序用 MediaExtractor 读压缩样本，把参数集附到首个 IDR，
以 `c2.xring.avc.decoder` 和 PRIVATE AImageReader 解码。
启动 Binder 回调线程池后，每次等同一 token 出队、取得 AImage
并归还，再提交下一包。首轮独立进程未启动 Binder 池时无法完成首帧，
未将那两次失败计入延迟统计。本轮没有运行 VA、Mali 转写、浏览器、
Wayland 或屏幕录制。输出核对了 token 和 AImage 时间戳。
两轮交换 flush 和重建的试验顺序，Perfetto 共核对 3360/3360 帧。

取各组源 PTS 3.000–5.483 秒的 300 帧与连续输入逐对匹配。
快预滚组在到达 3 秒前尽快提交，到达后与其他组一样目标 60 fps。
完成为 Codec2 客户端 `onWorkDone` 入口，包含解码服务及回调传递，
本轮未采厂商硬件执行开始、结束和服务线程调度时间。

| 原生对照 | 入队到完成中位 / P95 | 相对连续的同帧差值中位 | 完成到取帧中位 | 入队到取帧超过 16.67 ms |
| --- | ---: | ---: | ---: | ---: |
| 连续 | 12.93 / 13.80 ms | 基准 | 0.35 ms | 0 / 300 |
| flush 后按 60 fps 预滚 | 14.92 / 16.30 ms | +1.42 ms | 0.34 ms | 27 / 300 |
| flush 后快速预滚 | 12.93 / 13.82 ms | +0.07 ms | 0.34 ms | 0 / 300 |
| 重建后按 60 fps 预滚 | 12.89 / 13.76 ms | −0.07 ms | 0.34 ms | 0 / 300 |
| 重建后快速预滚 | 15.58 / 16.34 ms | +2.57 ms | 0.33 ms | 47 / 300 |

重建后快速预滚两轮的配对中位分别增加 2.18、2.90 ms。
flush 后按 60 fps 预滚的配对结果为 −0.01、+2.89 ms，
波动较大。flush 调用耗时 6.43–12.37 ms，重建的停机加启动
耗时 68.32–76.25 ms，另行计时。单独重建未造成持续慢帧，
保留实例也未消除所有慢帧。复现支持优先查预滚节奏与 Codec2
运行状态的交互。原生 AImage 取用和归还另占约 0.60–0.64 ms，
两种慢帧组增加的时间主要仍在 Codec2 完成之前。此次未将原因
细分到硬件、固件与宿主调度。

同片另做两轮反序的速率提示试验，逐帧匹配 2400/2400 帧。
取每组第 60–299 帧，现有 120 fps 提示为 12.98/13.80 ms，
60 为 12.81/13.73 ms，240 为 12.95/13.93 ms，恢复默认
速率且关闭低延迟提示为 12.98/13.82 ms。单独将 3 秒后帧按
PTS 配对，三组中位差分别为 −0.01、+0.06、−0.02 ms。
没有足够收益修改 ASL 的设置。

已验证的 NV12 AHardwareBuffer → DMA-BUF 直出继续用于消除
解码后的像素复制，布局、同步或租约不满足时仍走现有兜底。
此次入队到完成的耗时在该导出之前。60 fps 预算为 16.67 ms，
入队到完成达到 15.58 ms 时，仅余约 1.09 ms。
桥接已有显式 flush 接口。现有实测不足以安全改为跨 VA
上下文复用解码器，或让驱动自行延迟所有应用的预滚。
本轮没有变更正式驱动和播放器。原生探针源码、编译件、CSV
与 Perfetto 记录保存在本机临时目录 `asl-decode-single-flight`。


同一份跟踪进一步以客户端 Binder `CCodec::ClientListener-WorkDone`
划界，五组各 300 帧均唯一匹配。连续播放的入队调用、入队返回到
Binder 回调、回调到客户端 `onWorkDone` 中位分别为
0.573、12.115、0.212 ms，重建后快预滚分别为 0.608、14.648、
0.213 ms。慢帧增加的约 2.53 ms 发生在入队调用已经返回、
客户端尚未收到服务回调之间。客户端取帧线程、VA 桥及渲染
均在该边界之后。原生跟踪没有标出芯片内部完成时刻，因此
这段仍包含厂商服务处理与回调投递。

正式 APK 另用未修改的隔离 Firefox Nightly 与 Manet Wayland
连续播放及交替跳到 14 秒、3 秒，共采样 130.76 秒。
运行时不加逐帧日志、Perfetto 或录屏。玄戒解码日志确认
NV12 gralloc 直出，已结束会话汇总均为 0 帧转写。最低约 5 秒
有效视频速率采用浏览器总帧减掉帧的计数差，候选窗口排除主动
seek 等待及紧接的 0.65 秒。它衡量视频更新，未用 Android
窗口的重复呈现估算新视频帧。进程 CPU 的 100% 表示一核。

| 阶段 | 最低约 5 秒有效视频帧率 | 最长视频回调间隔 | 掉帧 / 总帧 | ASL 图形 CPU | Nightly CPU |
| --- | ---: | ---: | ---: | ---: | ---: |
| 首次跳转前 | 57.38 fps | 58.74 ms | 36 / 1890 | 52.25% | 59.69% |
| 反复跳转阶段 | 1.80 fps | 928.26 ms | 3043 / 5064 | 55.72% | 33.61% |

全轮掉帧 3084 / 7381。短冻结仍能复现。隔离复测记录保存在
本机临时目录 `asl-c2-native-followup`。测试窗口已退出，
正式 APK 哈希仍为
`4a4d74a3f29ce42c835fc37b4d128bc8105559d3941cdd7a57131078ef197f02`，
已恢复 AUTO，关闭视频兼容开关。

### 玄戒 Codec2 服务、解码 IRQ 与线程调度（2026-12-05）

同一段 1080p60 H.264，独立原生 MediaCodec 单帧在途。先采 Binder
和调度，再加解码 IRQ 复测。使用 PTS 及 Binder transaction ID 串起入队、
服务接收、回调发送和接收。第二次采集到 3360 个 xring_vdec IRQ。
源 PTS 3.000–5.483 秒各组 300 帧，均有且仅有一个 IRQ 落在服务
收到该帧到发出回调之间。

| 阶段 | 连续播放中位 / P95 | 重建后快预滚中位 / P95 |
| --- | ---: | ---: |
| 入队 Binder 发送到服务接收 | 0.095 / 0.120 ms | 0.095 / 0.118 ms |
| 服务收到压缩帧到 xring_vdec IRQ | 10.899 / 11.303 ms | 11.959 / 12.269 ms |
| IRQ 到服务发出回调 | 1.141 / 1.708 ms | 2.264 / 2.904 ms |
| 回调 Binder 传递 | 0.128 / 0.397 ms | 0.148 / 0.456 ms |
| 入队返回到客户端收到完成事件 | 12.146 / 13.017 ms | 14.404 / 15.299 ms |

第二轮追踪从 IRQ 到回调逐帧识别 XRingCodec:proc 和回调线程的
唤醒关系，连续组匹配 298/300 帧，重建后快预滚组匹配 300/300 帧。
以下为中位数，独立计算。

| IRQ 后子阶段 | 连续播放 | 重建后快预滚 |
| --- | ---: | ---: |
| IRQ 到 XRingCodec:proc 被唤醒 | 0.350 ms | 1.276 ms |
| XRingCodec:proc 就绪到上 CPU | 0.047 ms | 0.264 ms |
| 回调线程就绪到上 CPU | 0.049 ms | 0.327 ms |

线程调度确实贡献了一部分。最大的单项增量发生在 IRQ 到服务处理
线程被唤醒之间，约 0.93 ms。另有约 1.06 ms 的增量发生在 IRQ 前。
系统跟踪可采 xring_vdec IRQ，但驱动命令开始、完成及频率等六个
厂商事件配置失败，缺少实际硬件起跑时间，无法拆分 IRQ 前的服务
排队、固件等待与硬件执行。IRQ 后未唤醒段也不能据此判定为固件等帧。

已观测的慢段都位于厂商服务及其内核路径，现有数据没有支持可由
ASL 控制的通用候选。此轮未改 APK、驱动和播放器，未开展无候选
条件下的优化长跑，上一轮的正式包基线仍见前一节。原始跟踪和配对
表在本机临时目录 asl-codec-binder-sched、asl-codec-vdec-trace。


### 正式 APK 三后端回归与 Codec2 已知问题（2026-12-05）

Codec2 入队到玄戒 IRQ 的 10–12 ms、Firefox 硬解回跳卡顿均记为
已知问题，本轮暂停优化。当前真机无法读取硬件命令启动事件，
服务线程、固件和硬件的 IRQ 前耗时无法完整拆分。上节保留 Binder、
IRQ 和调度实测，可供后续重新定位。

小米平板 3408×2272，正式 APK，原版 Firefox 使用隔离配置，同一段
1080p60 H.264。每种后端播放约 42 秒，先连续播放，随后跳到 14 秒
和 3 秒。会话 GLX 探针三组均报告 Accelerated=yes，分别识别 PanVK
Mali、MaliBridge Android 专有 Mali 和 Virtio-GPU Venus Mali。
Android 彩条截图三组均有完整图像。帧率是 Firefox 报告的有效视频
帧计数，CPU 以单核 100% 计算。下表使用首跳前稳态窗口。

| 后端 | 平均 / 最低约 5 秒视频帧率 | 掉帧 / 总帧 | ASL 图形 / Firefox CPU | 本轮解码 |
| --- | ---: | ---: | ---: | --- |
| Manet | 59.01 / 57.97 fps | 21 / 1261 | 50.34% / 62.90% | 玄戒，NV12 全直出 |
| MaliBridge | 58.88 / 57.15 fps | 24 / 1261 | 31.70% / 58.01% | Firefox VA 探测未打开设备 FD，软解播放 |
| Venus | 59.14 / 56.98 fps | 19 / 1291 | 34.97% / 62.73% | 玄戒，首段 1032 帧直出、168 帧转写 |

跳回 3 秒后的首帧耗时分别约 2.31、0.21、2.25 秒。
跳回后的稳态段从发起跳转 2 秒后开始采样，最低约 5 秒有效
帧率分别为 1.60、59.95、59.94 fps，掉帧分别为 372/432、
0/480、1/481。Manet 的既有卡顿仍复现，Venus 本轮首帧慢，
随后恢复。MaliBridge 的软解回退和历史记录一致。

同一正式入口启动系统 vkcube。Manet 和 Venus 的 Android 截图相隔
约一秒，能看到立方体正常转动。MaliBridge 实际加载
libvulkan_droidbridge.so 后在 demo_prepare_texture_image 断言，
复现本文早期记录的纹理初始化失败。MaliBridge 的 GL/Firefox
播放通过，原生 Vulkan 立方体保留为已知兼容限制。

三轮均点 Android 外壳 ×，3 秒后测试窗口和 vkcube 进程已离开，
Venus 宿主进程已退出。相同暖 ASL 图形进程 FD 基线及每轮关窗后
均为 159。测试完成恢复 AUTO，关闭视频兼容开关，未改变播放器、
驱动或 APK。短回归未覆盖不同码流或长时内存趋势。原始日志、
帧率及截图保存在本机临时目录 asl-three-backend-regression。


### 1080p60 基础播放性能矩阵（2026-12-05）

小米平板，正式 ASL APK，Android 独立窗口，屏幕 3408×2272。
三种后端各用四款原版应用播放同一段 1920×1080 60 fps H.264 彩条，
不播放音轨，不跳转，临时开启 ASL 视频兼容模式。片源 SHA-256
为 `d6965182b425bd96d187f34aca9b711871d7a288717588752c14d8161249a28e`。
每次播放约 15–18 秒，预热后取约 9–11 秒有效区间，常规组合一轮，Venus 的 mpv 复测一轮。
Firefox 和 mpv 走 Wayland，Chrome 和 VLC 走 X11。Firefox 使用
隔离配置。Chrome 使用已验证的显式 Mali VA 设备和 Vulkan ANGLE
参数，以及当前环境所需的沙箱启动参数。VLC 使用 VA-API、EGL X11
输出，mpv 使用 VA-API、Wayland GPU 输出。此表对应这些测试配置。

浏览器帧率使用总视频帧减丢帧计数。VLC 使用 oldrc 显示帧计数差
除以统计间隔。mpv 按媒体时间推进及报告的丢帧估算。三者均为播放
端指标。CPU 用进程累计时间增量，100% 表示一个逻辑核，应用列含
浏览器子进程。ASL 图形和 Venus 宿主独立计数，硬件 Codec2 服务、
Android 系统合成及 Xwayland 未计入。玄戒硬解通过当轮新建
`c2.xring.avc.decoder` 及交付图像确认。按每组 Android 截图核对彩条。

| 后端 | 应用 | 平均 fps | 区间掉帧 | CPU 应用 / ASL 图形 / Venus 宿主 | 解码 | 区间 |
| --- | --- | ---: | ---: | ---: | --- | ---: |
| Manet | Firefox | 59.38 | 7 | 47.8% / 41.3% / 0.0% | 玄戒硬解 | 10.51 s |
| Manet | Chrome | 59.99 | 0 | 30.7% / 41.7% / 0.0% | 玄戒硬解 | 10.50 s |
| Manet | VLC | 59.89 | 0 | 21.7% / 53.2% / 0.0% | 玄戒硬解 | 9.00 s |
| Manet | mpv | 59.08 | 9 | 33.9% / 41.6% / 0.0% | 玄戒硬解 | 10.48 s |
| MaliBridge | Firefox | 59.20 | 8 | 58.9% / 21.8% / 0.0% | 软解 | 10.51 s |
| MaliBridge | Chrome | 60.00 | 0 | 32.2% / 41.7% / 0.0% | 玄戒硬解 | 10.50 s |
| MaliBridge | VLC | 60.00 | 0 | 20.3% / 41.5% / 0.0% | 玄戒硬解 | 9.00 s |
| MaliBridge | mpv | 60.01 | 0 | 28.2% / 35.8% / 0.0% | 玄戒硬解 | 10.48 s |
| Venus | Firefox | 59.33 | 8 | 70.1% / 32.2% / 22.4% | 玄戒硬解 | 10.50 s |
| Venus | Chrome | 60.00 | 0 | 36.5% / 37.3% / 13.8% | 玄戒硬解 | 10.50 s |
| Venus | VLC | 58.11 | 2 | 20.9% / 37.1% / 27.0% | 玄戒硬解 | 9.00 s |
| Venus | mpv | 47.84 | 132 | 31.8% / 28.9% / 46.5% | 玄戒硬解 | 10.87 s |
| Venus | mpv retry | 47.90 | 127 | 31.6% / 28.0% / 46.1% | 玄戒硬解 | 10.46 s |

MaliBridge 的 Firefox 在 VA 设备探测阶段回到软解。Venus 的 mpv
两轮均走玄戒，Wayland 输出约 48 fps，掉帧计数同步增长。
MaliBridge 和 Venus 的 VLC 首次共用测试入口时未启动播放器，
使用独立快捷方式重跑后取得有效统计，首轮未进入表格。
本轮未变更驱动或应用配置。临时入口已清理，设备恢复 AUTO，
关闭视频硬解兼容开关。截图与日志位于本机临时目录
`asl-basic-matrix`。


## 2026-12-06 QQ Venus/X11 首页黑块

- GPU 路径复现，软件渲染对照首页及「更多功能」显示和关闭正常。
- Mesa Venus WSI 等待提交栅栏后、发出 X11 Present 前，pixmap e0018d、serial 4 的线性 DMA-BUF 已有 332202 个黑色像素；同一 pixmap 的 DMA-BUF 和 X11 RGB 读回无差异，Android 可见同处黑块。
- 线性 blit 前的源图像尚未取得有效样本。恢复正式 Venus，暂缓定位。按应用渲染设置可作为临时规避，软件渲染与视频硬解是独立选项。

### AV1 网页硬解最终验收

固定正片 [The Coldest Village on Earth: Oymyakon (-71°C, -96°F)](https://www.youtube.com/watch?v=2C8zYFArnKY)。
以正片为准，跳过广告。记录实际码流 codec、位深、分辨率和帧率。此前
Chrome 选中 AV1 Main 720p，使用 Dav1dVideoDecoder。

- 先在同一台小米平板对 AV1 Main 8/10-bit 校验 NV12/P010 像素、PTS、尾帧排空和 seek。
- 原版 Chrome 分别用 Manet、Venus、MaliBridge 播放此视频。记录 Chrome 媒体诊断的实际解码器、Android 玄戒解码实例，并确认画面正确。
- 同一视频片段分别记录窗口最大化和还原后的总帧、掉帧、浏览器及 ASL 图形进程 CPU。保留 KDE 的线性 DMA-BUF 修复。
- 如果 YouTube 换成其他 codec，记录实际选择。该轮无法作为 AV1 硬解验收。

隔离验证使用 FFmpeg 8.0.4 生成 640×360、30 fps 的 AV1 Main 8/10-bit IVF
和软解参考。完整 OBU 通过标准 VA 画面与切片缓冲提交给候选驱动，显式排空
后每种位深取回 24 帧，重置后从关键帧重播再取回 24 帧。NV12/P010
两个回合的可见像素逐字节与 FFmpeg 软解一致。夹具按 IVF PTS 0–23
顺序校验，尚未覆盖系统 FFmpeg 的 AV1 VA-API seek。

同一候选驱动加载到系统 FFmpeg 后，首帧在 vaEndPicture 返回 VA 解码错误。
FFmpeg AV1 VA 前端把原始帧头交给 start_frame 后没有保留到 VA 提交，
切片缓冲仅含 tile 载荷。Chrome 上游则把包含 OBU 的整段数据提交给 VA。
候选驱动目前只处理保留原始头的完整帧，AV1 能力默认关闭，三个后端的
Chrome 正片硬解与性能仍待验收。


隔离 FFmpeg 8.0.4 加入原始 OBU 传递补丁后，小米平板 AV1 Main 8/10-bit
各通过单轮 24 帧、循环 48 帧，以及 seek 到 0.233 秒后 17 帧。输出
NV12/P010 的逐帧 MD5、PTS 和帧数均与软解一致，显式排空完成。ADB
日志确认使用玄戒 c2.xring.av1.decoder。补丁与试验驱动均保留在候选路径。

Chrome 158.0.8127.107 使用 KDE 正式图标和候选 APK 对照固定正片。
正片时长 1539.921 秒。三个后端均实际选中，正片均使用 Dav1dVideoDecoder，
kIsPlatformVideoDecoder=false。MaliBridge 的 chrome://gpu 显示 VA
初始化时 drmGetDevices2 未找到设备，且无可用视频加速 profile。Manet 和
Venus 的 Wayland DRM 枚举日志均为 Permission denied。默认 Chrome 的
设备发现发生在 VA 驱动接收首个 OBU 之前。三个后端的网页硬解均未通过，
硬解下最大化和还原的掉帧、CPU 留空。真机已装回原 APK 并恢复原偏好。


#### 2026-12-12 · DRM 设备发现及 AV1 提交隔离对照

平板宿主只有 /dev/dri/card0，ASL 普通进程读取 /dev/dri 返回 EACCES。
/dev/mali0 是 Kbase 字符设备。现有 libva-drm 只在调用方已持有此 FD、
明确选用 asl 驱动时将它用作 VA 显示载体。

隔离 APK 测试了进程内 libdrm 兼容。将 Mali 载体暴露给通用 DRM
枚举后，KDE 首轮黑屏，补齐共享库依赖后 KDE 恢复，但 Chrome GPU
进程多次以退出码 11 退出。再收窄到先计数、再取设备的 API 序列，GPU
进程可运行，Chrome VA 仍报告找不到 DRM 设备，GPU 进程内只观察到
固定容量 64 的兼容函数调用。该兼容库仅用于诊断，未进入正式构建。

在 MaliBridge 上，用原版 Chrome 自带显式 /dev/mali0 选项做隔离
诊断可越过枚举。X11/ANGLE Vulkan 对照中，固定正片先选择
VaapiVideoDecoder 并创建玄戒解码器，随后回退 Dav1d。VA 跟踪显示
Chrome 先提交整段数据缓冲，再提交引用它的 tile 参数，旧驱动在
vaRenderPicture 返回 INVALID_PARAMETER。候选驱动保留数据，等
tile 参数齐全后按最大 tile 结束偏移选取 OBU，再交付玄戒。
新版已观察到 vaRenderPicture 与 vaEndPicture 成功、MediaCodec
实际输入和输出。后续 X11 对照出现 vkbridge 对 NV12 线性 DMA-BUF
用法查询拒绝、CreateSharedImage 无 backing、GPU 上下文丢失，另一次
也观察到 vaEndPicture 解码错误。Wayland 显式设备对照有正片画面，
但没有持续使用玄戒的证据。

新版 AV1 候选驱动回归隔离 FFmpeg 单轮、循环和 seek，8/10 位均为
24、48、17 帧，NV12/P010 像素和 PTS 与软解全部一致。Manet、Venus、
MaliBridge 的正式入口硬解播放以及最大化、还原的掉帧和 CPU 仍未验收。


#### 2026-12-12 · AV1 同包多帧与不可显示参考帧

在隔离 Venus KDE 会话里用显式 Mali 载体播放固定 YouTube 页面。
VA 探针抓到同一个 2803 字节输入缓冲，两次提交所引用的 tile
末端分别是偏移 1787 和 2284。第二次提交引用第二个 Frame OBU，
旧候选会把第一个 Frame OBU 当作当前帧的头。候选驱动改为按 tile
首尾偏移选择对应 OBU，并在交给玄戒前移除已经提交的前一帧。

新版越过 vaEndPicture 的同包多帧错误。后续一轮玄戒接受 23 个输入，
产生 12 个输出，Chrome 在复用该轮第 8 个表面时等待 2 秒后返回
VA_STATUS_ERROR_TIMEDOUT。该表面对应 show_frame=0 的参考帧。
因此不能把每次 VA 提交都当成一个 MediaCodec 可出帧的表面。
Chrome 在遇到 show_existing_frame 时会复用已有 VA 表面直接输出，
参考帧的真实像素仍需保留，不能用跳过同步或返回旧像素来通过验收。
当前尚未修复此 VA 与 MediaCodec 语义差异。

隔离 FFmpeg 重新校验 8/10 位的单轮、循环和 seek，每种位深分别为
24、48、17 帧，像素与 PTS 仍全部一致。硬解测试使用显式载体，
无法作为三种正式入口的网页验收。


#### 2026-12-12 · 玄戒 AV1 隐藏参考帧的真实像素验证

用 libaom 生成 640×360、30 fps、180 张显示帧的带 alt-ref 素材。
单独的 Android MediaCodec 探针直接使用 c2.xring.av1.decoder。
按完整 temporal unit 输入 180 包，输出 180 帧。拆 OBU 后输入 268 包，
仍输出 180 帧，整体 CRC32 都是 7f847750。拆分轮的 76 张参考画面
都用 show_existing_frame OBU 的输入 token 出帧，88 个隐藏 Frame OBU
不单独出显示帧。对照素材的 76 个 show_existing_frame 各自占独立
样本，不能指望从 Chromium 提交给 VA 的相邻帧缓冲找回这些 OBU。

隔离探针为素材中 76 个可显示隐藏参考帧，按 AV1 码流内的
refresh_frame_flags 选择实际参考槽，紧跟原隐藏帧合成一次
show_existing_frame 请求。该素材没有 frame ID 或 decoder-model
定时字段。按实际参考槽和输出 token 对齐，原本 104 张直接显示帧
和提前取出的 76 张参考画面都与原始拆分播放逐帧 CRC 匹配。
之后原来的显示请求不会重复产出，驱动应复用已交付的 VA 像素。
该结果支持在受支持的码流配置中提前取回参考像素，未证明其他
AV1 序列配置同样可用。

候选驱动把已确认不可显示的隐藏帧留在 MediaCodec 内部，拒绝在同步、
映射或导出时返回旧像素。应用重新提交一个尚未请求像素的隐藏帧
表面时可回收旧 token。FFmpeg 8/10 位 24、48、17 帧像素和 PTS
通过。强制载体的 Venus Chrome 对照仍有绿屏和 vaBeginPicture
失败，未通过完整视频验收。三后端正式入口、画面和性能验收仍待完成。


#### 2026-12-12 · 候选驱动交付可显示隐藏参考帧

真机先验证将原隐藏 Frame OBU 和一条显示已有参考帧的 OBU 合入同一个
MediaCodec 输入缓冲。180 张显示画面按参考槽逐帧对齐，与未改写素材的
CRC 全部一致。候选驱动据此解析 AV1 序列头及隐藏帧刷新槽，暂支持
无时间模型、无 frame ID 的单操作点基础层，以及确实标为可显示并刷新
槽位的隐藏 inter frame。其他码流继续走原路径。FFmpeg 8/10 位
单轮、循环及 seek 六组仍与软解一致。

Venus KDE 隔离对照使用 Chrome 158 的内建显式 Mali 设备与 X11
Vulkan 诊断入口。固定正片已在平板上确认可见画面、Chrome
VaapiVideoDecoder、kIsPlatformVideoDecoder=true，宿主同期持续运行
c2.xring.av1.decoder 并出帧。广告或切回页面时存在单独的播放器实例，
统计按 1539.921 秒正片识别，忽略广告及后台标签的计数。

| Venus 隔离组 | 正片区间 | 网页交付帧率 | 区间掉帧 | CPU Chrome / ASL 图形 / KWin / Venus / Codec2 |
| --- | --- | ---: | ---: | --- |
| 最大化 | 221.06–246.04 秒 | 约 26.5 fps | 88 / 749 | 101.7% / 15.3% / 16.5% / 5.8% / 15.5% |
| 还原 | 256.06–266.06 秒 | 29.8 fps | 2 / 300 | 91.9% / 17.2% / 16.9% / 6.9% / 18.0% |

网页交付帧率由总视频帧减掉帧计数得出，未测面板实际上屏；CPU 为
top 的短区间样本，100% 为一个逻辑核。最大化采样使用 1364 CSS px，
还原宽度为 1018 CSS px。隔离组不代表默认 DRM 设备枚举已通过，
Manet 与 MaliBridge 正片、其他码流边界和正式性能验收仍未通过。


#### 2026-12-12 · Manet 正片对照及 MaliBridge 多平面导入

同一 AV1 候选驱动编入隔离测试，在小米平板上由 Chrome 显式选择
Mali VA 载体。Manet KDE/X11 Vulkan 播放固定正片，正片诊断为
854×480 AV1 Main、VaapiVideoDecoder、平台解码器 true。Android
日志同期确认 c2.xring.av1.decoder 持续出帧，正片画面可见。

| Manet 隔离组 | 正片区间 | 网页交付帧率 | 区间掉帧 | CPU Chrome / ASL 图形 / KWin / Codec2 |
| --- | --- | ---: | ---: | --- |
| 最大化 | 43.63–53.65 秒 | 26.0 fps | 39 / 300 | 105.4% / 16.9% / 18.2% / 23.0% |
| 还原 | 18.64–38.64 秒 | 29.9 fps | 2 / 599 | 100.8% / 18.4% / 20.1% / 22.6% |

与 Venus 同样使用网页计数和短区间 CPU 样本。Manet 这轮分辨率、
片段与 Venus 不同，数值不可直接用来排名。

MaliBridge X11 Vulkan 在显式 VA 载体下启动解码器，但 NV12
共享图像创建失败，Chrome 重启 GPU 进程。X11 GL 对照能创建玄戒
解码器，观察到解码初始化后退出，未持续交帧。Wayland GL 对照
也未证实正片持续使用玄戒。独立 Vulkan 探针
dependencies/runtime/codec/tests/vk_video_format_probe.c 复现了
同一设备的 NV12 和 P010 查询差异。默认创建标志下，线性 DMA-BUF
查询支持采样以及传输用途 0x4、0x5、0x7。增加颜色附件用途后，
0x14 和 Chrome 请求的 0x17 都返回 VK_ERROR_FORMAT_NOT_SUPPORTED，
纯线性 tiling 和线性 modifier 都失败，即使附加 MUTABLE_FORMAT
及 EXTENDED_USAGE 也一样。因此不能把已有的线性 modifier 回退
当成真实的颜色附件支持。MaliBridge 尚无可作为验收的掉帧和 CPU 数据，
三个后端默认 DRM 枚举仍待解决。


#### 2026-12-12 · MaliBridge 线性 NV12/P010 两平面导入

扩展 Vulkan 探针，分别验证带平面视图格式的能力查询、图像创建、
DMA-BUF 导出以及按实际 Y/UV 布局导回。旧 MaliBridge 在显式 LINEAR
导入只接受一个内存平面，连采样用途也会在 vkCreateImage 返回
VK_ERROR_FORMAT_NOT_SUPPORTED。候选 0004 补丁新增 NV12/P010 的
双平面非 DISJOINT 导入，分别校验 Y 和 UV 的偏移及行距，并返回
正确的平面布局。单平面路径沿用已有验证。

Android ARM64 候选服务已编译并打入隔离 APK。平板独立探针确认两种
格式、两组用途的测试 DMA-BUF 都可实际分配、导出、重新导入及绑定。
故意把 UV 偏移加一行后，四组均正确返回
VK_ERROR_INVALID_DRM_FORMAT_MODIFIER_PLANE_LAYOUT_EXT。通过的
导入使用 Vulkan 自己导出的测试缓冲，尚未验证 VA 实际缓冲的像素
采样或渲染写入。返回成功的创建路径仍有比采样用途更多的内存要求。
例如 640×360 NV12 在 0x04 与 0x17 下的需求分别是 345600 和
353344 字节，P010 分别是 691200 和 698944 字节。

候选仍如实保留颜色附件用途 0x17 的 Vulkan 查询失败，即使传入
对应平面视图格式也一样。Chrome 的隔离播放仍在 SharedImage
创建阶段失败。未声明未验证的附件能力，也未把候选服务器合入正式
APK。正式 DRM 枚举、MaliBridge 正片播放和性能数据仍待验收。


#### 2026-12-12 · 三后端用 ASL 私有设备映射自动枚举

对原版 Chrome 158 的启动进行系统调用跟踪，确认 GPU 进程打开
/dev/dri 被拒绝。只修改隔离进程的 nativeguest 文件映射，将可访问的
/dev/mali0 提供为虚拟 renderD128，并在私有 sysfs 目录描述这张
虚拟适配器。兼容库仅为该字符设备提供 DRM_IOCTL_VERSION，其他
ioctl 继续走正常系统路径。独立 libdrm 探针在映射外得到 -EACCES，
在映射内枚举到一个设备并打开 renderD128。浏览器和系统权限均未修改，
退出隔离命令后临时映射目录清理成功。

隔离 APK 保留上一轮 MaliBridge 双平面导入补丁和 AV1 候选驱动。
Chrome 仍用 X11 Vulkan 图形诊断配置，但三个后端均不传
hardware-video-device-path。Manet、Venus、MaliBridge 的固定正片
均确认 854×480 AV1、VaapiVideoDecoder、平台解码器 true，宿主同期
c2.xring.av1.decoder 持续出帧，平板抽查画面正常。MaliBridge 的
0x17 查询警告仍有出现，但该轮没有导致共享图像失败，不能由此
推断其他分辨率或图形配置已修复。

| MaliBridge 映射隔离组 | 正片时间 | 网页交付帧率 | 区间掉帧 | CPU Chrome / ASL 图形 / KWin / Codec2 |
| --- | --- | ---: | ---: | --- |
| 最大化 1364 CSS px | 57.07–67.10 秒 | 29.7 fps | 2 / 300 | 36.8% / 17.9% / 9.5% / 18.9% |
| 还原 1332 CSS px | 72.08–97.11 秒 | 29.6 fps | 2 / 744 | 27.6% / 18.5% / 11.0% / 20.9% |

最大化与还原的网页视口只相差 32 CSS px，Chrome 没有重选视频分辨率。
CPU 是短区间样本，未单列 MaliBridge 宿主。此前 Manet、Venus 的
窗口性能仍是显式载体的隔离对照。自动枚举版的三后端同条件指标待补。

默认 Wayland 对照在找到设备并打开 ASL VA 驱动后，Ozone 也把同一
虚拟设备用于 PRIME/GBM。只映射版本时，Zink 的 drmPrimeFDToHandle
失败。临时实现真实 DMA-BUF 的 PRIME 句柄往返后，该错误消失，但
Zink EGL 导入仍失败，并伴随 114697536 字节分配请求失败及 GPU
进程重启。这个临时 PRIME 实现未进入仓库。保留可重复验证的
X11 枚举实验脚本和版本兼容库，未启用到正式入口。


#### 2026-12-12 · Wayland PRIME 大小对照

Venus 隔离会话使用私有 DRM 映射与临时 PRIME 句柄实现。读取
PRIME 输入 FD 的 inode 和大小后，三次 GPU 重启轮次均观察到
7188480 字节的 DMA-BUF，以及同一 4096 字节对象的重复导入。
随后 Zink 请求 114697536 字节，EGL 返回 EGL_BAD_ALLOC 并重启
GPU 进程。两类大小在同一 GPU 进程内观察到，尚未按 inode 将
Zink 请求与其中一个 FD 一一关联。现有 EGL 预加载探针未捕获
ANGLE 的导入调用，本轮无法判定具体的 format、stride 或 modifier。


#### 2026-12-12 · Wayland 导入探针与 HEVC 能力发布

尝试在 ANGLE 动态解析的 EGL 入口中记录导入参数。插桩对照在启动
脚本阶段段错误，未取得与 Zink 分配一一对应的格式、stride、offset、
modifier 和 inode。该插桩只存在于诊断目录，未打包。约 115 MB 的
Wayland 请求仍待定位，三后端默认 Wayland 网页硬解和性能未验收。

将已接入的 HEVC Main 和 Main10 分别按 Android 硬件解码器报告的
profile 发布给 VA-API，替换此前会话统一开启两种 HEVC profile 的
方式。VP9 Profile 0/2 仍按硬件能力发布，AV1 保持实验开关。
ARM64 VA 驱动与 APK 重编装机。玄戒平板 VA 枚举包含 HEVC Main、
Main10 和 VP9 Profile 0/2。隔离地逐个移除 HEVC 开关，VA 枚举
只隐藏对应 profile。系统 FFmpeg 对 320×192 30 fps 的 HEVC
Main 与 Main10 各解码 48 帧，NV12、P010 及 PTS 逐帧匹配软解。


#### 2026-12-12 · VP9 正式能力回归与 VVC 真机复核

在小米平板使用按设备能力发布 VP9 的新版 APK。系统 FFmpeg 以同一份
640×360、30 fps WebM 分别走玄戒和软解，使用逐帧 MD5 对比可见像素、
PTS 和帧数。两种位深均完整交付尾帧。

| VP9 | 格式 | 单轮 | 循环 | seek 到 1.53 秒 |
| --- | --- | ---: | ---: | ---: |
| Profile 0，8-bit | NV12 | 90/90 | 180/180 | 44/44 |
| Profile 2，10-bit | P010 | 90/90 | 180/180 | 44/44 |

六组逐帧校验全部匹配。Manet KDE/Wayland 用 Ubuntu 原版 mpv
0.41.0 分别循环播放，确认 VA-API 输出 NV12 和 P010，Android
日志对应 c2.xring.vp9.decoder，实际画面显示彩条和运动图案。
保留按 Android 硬件 profile 发布的方式。测试结束恢复图形和硬解开关。

H.265/HEVC Main 和 Main10 的设备能力发布及实测见前一节。
H.266/VVC 复用 SAO_A_3 真实一致性码流，Android 公开 MediaCodec
接口再次选中 c2.xring.vvc.decoder，1080p10-bit P010 输出 60/60，
PTS 顺序与输入一致，EOS 已收到。系统 FFmpeg 的 VVC 解码器宣告
支持 VA-API，但 ASL 驱动尚未接入 VVC。现有 FFmpeg VVC VA 前端
交付 VA 参数和 slice NAL，没有通过该前端直接交付完整 VPS/SPS/PPS
与原始访问单元给 ASL，因此此结果只验证 Android 硬解能力。


#### 2026-12-12 · VVC Main10 宿主传输验证

为 ASL 解码桥增加独立的 VVC Main10 协议类型，映射 Android
video/vvc 并复用 P010 捕获、VDEC_FLUSH 和显式 VDEC_DRAIN。
Android ARM64 宿主库与 APK 已重新构建并安装。
在平板上用系统 FFmpeg 的 vvc_mp4toannexb 将 SAO_A_3 转为带
参数集的访问单元，按原 MP4 的包顺序和 PTS 交给桥接探针。
先提交半段，再 flush 重置，并从关键帧重新喂入完整片段。
玄戒输出 60/60 帧，PTS 按显示顺序匹配，收到 EOS。P010 DMA-BUF
读回与系统 FFmpeg 软解输出逐字节一致。该流程验证的是桥接
协议，系统 FFmpeg 在其中负责码流转换和软解参考。

系统 FFmpeg 的 VVC VA 前端送出 VA 参数和切片，未提交原始
参数集及独立 picture header。本轮没有实现完整的原始访问单元
恢复，VVC Main10 尚未向 VA-API 发布，系统 FFmpeg 硬解入口与
原版 mpv 上屏仍待验收。


#### 2026-12-12 · VVC 原版 VA-API 输入边界

系统 FFmpeg 对 SAO_A_3 的 trace_headers 确认，60 个切片都把
picture header 放在切片内。此样本无法覆盖独立 picture header。
补测的 VVC 长期参考样本有 20 个独立 picture header，60 个切片
均未内嵌 picture header。完整码流直接走玄戒桥时该样本输出了
20 帧，但输出 PTS 与输入排序不符，因此未作为通过。

原版 FFmpeg 的 VA 前端将 SPS、PPS、PH 和 APS 解析为 VA 结构，
切片数据缓冲保留原始切片。当前前端没有提交原始独立 PH，也没有
交付原始参数集及其中的序列 ID、参数集 ID 和 POC 位宽等语法信息。
这些字段必须与原切片相符。VVC 完整通用重组和 VA profile 发布仍
未实现，FFmpeg 的 VA/P010 强制路径复测实际输出 0 帧，原版 mpv
未取得有效 VA 硬解上屏结果。

将 VVC 加入仓库内的 HEVC/VVC 传输探针。SAO_A_3 用该探针回归，
flush 后玄戒输出 60/60、PTS 顺序正确、EOS 到达，P010 与系统
FFmpeg 软解逐字节一致。


#### 2026-12-12 · 独立 VVC picture header 的 POC/PTS 对照

原长期参考样本的 MP4 给每个包写了与 DTS 相同的递增 PTS。
原始独立 picture header 的解码顺序 POC 是
0,16,8,4,2,1,3,6,5,7,12,10,9,11,14,13,15,18,17,19。
SPS 指定 8 位 POC LSB，这组没有回绕。按 POC 重封装，只更正容器
时间戳，无重编码。复跑 ASL 桥，玄戒输出 20/20 帧，输出 PTS
按显示顺序通过，flush 后能重播，尾帧 EOS 到达。P010 读回与
同一重封装文件的系统 FFmpeg 软解逐字节一致。

VA 侧的 CurrPic/ReferenceFrames 交付的是已推导的 POC。前端没有
传递 sps_log2_max_pic_order_cnt_lsb_minus4 或独立 PH 的
ph_pic_parameter_set_id。样本的实际 PPS ID 在帧间变化，首几帧
为 9、52、26、15、47，无法用默认 ID 替代。对于内嵌头，部分字段
仍可能在切片字节中恢复。对于独立头，标准提交缺少原始 PH 以及
决定切片如何解析的参数集语法。已推导的 POC 不能唯一确定其原始
位宽，也不足以恢复原 PH 和参数集。当前没有采用按样本猜测的方式
发布 VVC profile，原版 FFmpeg VA-API 与 mpv 仍待实现和上机验收。


#### 2026-12-12 · VVC 上游接口核查

核对 [libva 公开缓冲接口](https://github.com/intel/libva/blob/master/va/va.h)、
[libva VVC 解码参数](https://github.com/intel/libva/blob/master/va/va_dec_vvc.h)、
[FFmpeg 8.1 VVC VA 前端](https://ffmpeg.org/doxygen/8.1/vaapi__vvc_8c_source.html)
及 [FFmpeg 上游切片提交](https://github.com/FFmpeg/FFmpeg/blob/master/libavcodec/vvc/dec.c)。
现有 VVC VLD 路径传递解析后的 picture、APS、slice 参数及原始切片。
原版 FFmpeg 逐个提交切片 NAL，未向 VA 驱动交付完整原始访问单元、
VPS/SPS/PPS 或独立 PH。VAEncPackedHeaderDataBufferType 属于编码接口。
FFmpeg 的 vvc_mp4toannexb 能在解码前生成 Annex B，但生成的头仍在
VVC 解码器内解析，原版 VA 前端不会把完整包交给驱动。

因此没有找到两侧已经实现、只改 ASL 即可采用的标准原始码流交接路径。
保留已经验证的玄戒 VVC Main10 桥，暂缓 VA 前端，维持 VVC profile
未发布。两段素材已通过桥接对照的记录见前文，这次没有可用于宣告
原版 FFmpeg 或 mpv 硬解通过的新结果。


#### 2026-12-12 · 原版客户端的 VVC 压缩包入口

在小米平板隔离会话中，经公开的 libavcodec `avcodec_send_packet`
入口记录 VVC 包长、PTS、extradata 大小和空包调用，随后原样转发。
系统 FFmpeg 与原版 mpv 对 SAO_A_3 和修正容器时间戳后的独立 PH
样本均解码退出 0。两客户端首包分别为 27,666 和 88,768 字节，
extradata 分别为 168 和 2,675 字节，两段均观察到 EOF 空包。
mpv 两段分别记录 61 和 21 次调用，包含 EOF。FFmpeg 两段分别
记录 62 和 22 次调用，且首包与末次空包的解码上下文地址不同。
因此原始数据在 libavcodec 输入端可见，接入时不能按进程、线程
或首个解码上下文做一对一关联。探针本轮使用软解和空输出，
没有验证 VA 硬解、同帧关联、seek 或实际呈现。

这种拦截只适用于动态链接且调用公开入口的 libavcodec 客户端。
标准 VA-API 客户端仍无法通过现有 VVC 解码缓冲传递完整原始头。
若继续验证 ASL 侧兼容桥，需用完整切片匹配访问单元，按真实解码
上下文隔离探测、EOF 与 seek，并在未匹配时安全失败。正式包
继续保持 VVC VA Profile 未发布。


#### 2026-12-12 · VVC 首次 VA 切片与原始码流对齐

小米平板上的隔离 VA 驱动临时公布 VVC Main10，仅截取首个
VASliceDataBuffer 并主动返回解码错误。系统 FFmpeg 的两段样本
都报告 profile -99，默认拒绝 VA 初始化；测试加
allow_profile_mismatch 后选择 profile 1，实际提交切片。
SAO_A_3 的 27,437 字节与 Annex B 中第 6 个 NAL 逐字节相同；
独立 PH 样本的 19,811 字节与第 134 个 NAL 逐字节相同。
两个匹配在各自全片均唯一。第二段在首切片前有独立 PH（NAL 19），
VA 切片缓冲只有 VCL 数据。此次探针验证切片定位依据，尚未覆盖
多切片整帧匹配、重复内容、并行会话和 seek 后的关联。


#### 2026-12-12 · VVC VA 表面实际硬解验证

在小米平板使用隔离 ASL 驱动，把同一画面的全部 VA 切片按顺序
逐字节匹配预生成的访问单元，再把整包交给玄戒解码，在原 VA 表面
读回 P010。用系统 FFmpeg 和 allow_profile_mismatch 验证，
SAO_A_3 读回 60/60 帧，独立 PH 样本 20/20 帧。输入端
-ss 0.233 后分别读回 53/53 和 13/13 帧。四份完整 framemd5
与各自软解对照逐字节一致，包含 PTS 和像素哈希。

未注入排空时，两段分别落盘 56 和 15 帧，尾部同步超时。
隔离对照在确认已提交测试素材全部访问单元后显式排空，四轮均退出 0。
系统 FFmpeg 的入口探针观察到 EOF 空包先于尾部同步，后续需要由
真实 EOF 驱动排空，并等待已经进入 libavcodec 的访问单元完成提交。
本轮使用测试素材索引和已知包数，覆盖了按切片回填、实际硬解和
初始定位，未覆盖运行中 seek、原版 mpv 上屏或正式会话接口。


#### 2026-12-12 · VVC 运行时访问单元桥和真实 EOF

隔离实验保存在 dependencies/runtime/codec/experiments/vvc-live。
在同一台小米平板，从系统 libavcodec 的公开入口接收压缩包，用
vvc_mp4toannexb 保留原始头，并把逐帧 VA 切片匹配到运行时访问单元。
收到真实 EOF 且当前队列已消费完才调用排空。循环时先排空上一轮，
再由 flush 回调重置玄戒。普通 seek 的重置不触发 EOF 排空。

系统 FFmpeg 单轮分别回读 60/60、20/20 帧，循环两轮分别回读
120/120、40/40 帧，P010 像素哈希及 PTS 均和软解完全一致。
原版 mpv 在 KDE Wayland 的 GPU 窗口用 vaapi-copy 播放两段素材，
分别向前和向后跳到约 0.32 和 0.10 秒，硬解模式保持，P010
进入 GPU 视频输出，四次窗口截图成功，两段均播放至 EOF。

该实验依赖隔离的 libavcodec ABI 62 桥、允许 profile mismatch
和显式选择 mpv 的 VVC 硬解测试参数。vaapi-copy 为读回再上传，
尚未验收直接 P010 DMA-BUF 呈现或物理屏呈现计数。正式接入前仍需
解决多解码上下文的归属和销毁竞态，验证 ABI 与设备能力门控。


#### 2026-12-12 · VVC P010 DMA-BUF 直接导入

原版 mpv 的 Wayland 直出路径首次调用 avcodec_send_packet 时，
hw_device_ctx 和 hw_frames_ctx 均可为空。运行时桥改为先收集
VVC 包，收到 VA 切片时从已选择 VAAPI 像素格式的解码上下文匹配。
系统 FFmpeg 双轮回归仍通过 120 和 40 帧，P010 与 PTS 一致。

在同一个 KDE Wayland 会话中，mpv 的 Manet 对照使用 Mali
MESA_PANVK。两段分别出现 62 和 22 次带非零 token 的 DMA-BUF
导出，VO 为 vaapi[p010]。前后 seek 后仍为 vaapi，四张窗口截图
均成功，且均播放到 EOF。此结果覆盖实际渲染，未测物理屏呈现计数。

MaliBridge 在 mpv 的表面格式探测阶段拒绝导入，Zink 报
VK_ERROR_INVALID_DRM_FORMAT_MODIFIER_PLANE_LAYOUT_EXT；此时导出
token 为 0，还没导入真实 VVC 帧。继续发布前需验证多会话归属与
销毁，并处理或明确限定直出后端。本次仅更改隔离工具。


同一系统 FFmpeg 进程同时硬解两段不同 VVC 视频时，两份结果均
与软解一致。同时硬解两路相同 SAO_A_3 时，仅按切片内容搜索
会有两个候选，三轮均在首帧拒绝。隔离桥加入 libavcodec 当前
调用上下文作为匹配约束后，三轮两路均通过，每路 60 帧，
P010 和 PTS 完全一致。原版 mpv 用此版重新完成 Manet 直出、
前后 seek 和 EOF。跨线程回调仍只能在候选唯一时关联。


#### 2026-12-12 · VVC VA Profile 双条件门控

ASL Android 端按硬件解码器公布的 video/vvc Profile ID 2 产生
ASL_VVC_VA_MAIN10 环境值。ID 与 Android API 37 SDK 的
VVCProfileMain10 一致，ASL 当前仍用 API 36 编译。Kotlin
编译通过。隔离驱动还要求当前进程中访问单元桥报告兼容 ABI。

平板通过 vaQueryConfigProfiles 和 vaCreateConfig 验证四个组合。
两个条件都满足时列出 Main10 并成功建立 YUV420_10 配置。
只有设备能力、只有桥、两项都缺失三种情况均不列出 Main10，
直接创建配置也返回 VA_STATUS_ERROR_UNSUPPORTED_PROFILE。
正向用系统 FFmpeg 循环两轮，120 和 40 帧均与软解 framemd5 一致。
Kotlin 改动尚未在平板覆盖安装，门控矩阵使用隔离会话注入设备标志，
正式驱动仍未开放 VVC。


门控版 mpv 在平板重复三轮，每轮两段都测试前后 seek、截图及 EOF，
均保留 vaapi 直出。ASL 图形进程 FD 在每轮关闭后均回到 279，
与测试前基线一致。此结果覆盖常规销毁，尚未覆盖并发销毁竞态。


#### 2026-12-12 · 访问单元桥按客户端 ABI 加载

桥现在从进程已加载的库解析公开 libavcodec API。动态依赖检查
只列出 libc.so.6，普通进程预加载桥后仍不会带入 libavcodec。
在平板上用相同设备标志验证，无 libavcodec 的 VA 客户端保持
VVC Profile 隐藏；存在匹配的 ABI 62 才列出并能创建配置。
非 VVC 路径用 30 帧 H.264 软解校验，预加载前后帧哈希及 PTS
一致。VVC 双轮 120/40 帧逐帧对照通过；两段在 Manet 原版
mpv 的 VA-API 直出、前后 seek 和 EOF 也通过。

此改动位于隔离实验。播放器的测试命令仍使用显式硬解和
allow_profile_mismatch，正式 APK 未注入访问单元桥。


#### 2026-12-12 · 从 VVC SPS 识别初始 Profile

系统 FFmpeg 的 VVC 解码器在调用 get_format 前设置像素格式和
尺寸，但没有发布 SPS 的 Profile。ASL 隔离桥使用 libavcodec
公开解析器检查完整访问单元，解析器成功后才补充原来为 unknown
的 Profile。这两段均解析出 VVC Main10（FFmpeg 值 1），
不再需要 allow_profile_mismatch。Android 能力筛选仍使用
Android 的 Main10 ID 2。

平板使用原版系统 FFmpeg 循环 120/40 帧，P010 像素、PTS
和尾帧均与软解对照一致。访问单元队列新增每路最多 128 包、
32 MiB 的限制，输入单包限制 8 MiB，设备标志关闭时不采集。

原版 mpv 在 Manet Wayland 直接导入 P010，两段前后 seek 和 EOF 均通过，也未使用放宽 Profile 的参数。


#### 2026-12-12 · VVC 接入 ASL APK 和正式会话

从项目主线依赖目录构建 VA 驱动和 libasl-vvc-bridge.so，作为
APK 资源随现有视频编解码兼容模式更新并解包。Manet 图形会话
只有在 Android 枚举到硬件 VVC Main10 时才预加载，驱动另核对
当前进程 libavcodec ABI 62。现有系统 FFmpeg 和 mpv 二进制与
系统权限均未修改。

小米平板覆盖安装 Debug 签名验收 APK 后，正式 Manet 桌面进程的
ASL_VVC_VA_MAIN10 由 Android 能力探测产生。安装文件 SHA-256
与编译产物一致，Android CCodec 日志确认实际创建
c2.xring.vvc.decoder。已安装的驱动通过 FFmpeg 双轮 120/40 帧、
初始 seek 后 53/13 帧的 P010 + PTS 完整 framemd5 对照。
原版 mpv 请求 vaapi，前后 seek 后继续直接导入 P010，均能到达
EOF。Android 截屏确认两个视频窗口实际合成。独立图像头测试
素材本身具有彩色块纹图案，系统软解也输出该图案。
MaliBridge 的探测导入失败，因此这一版只在 Manet 公布 VVC。


mpv 同一 PTS 的硬解直出与软解窗口像素对照，前后 seek 的四次
SSIM 为 0.999939、0.999945、0.999991、0.999984。
测试后恢复平板原来的自动 GPU 选择和兼容模式关闭设置。


#### 2026-12-12 · MaliBridge P010 直出失败定位

git ls-remote 核实 [MaliBridge 上游 HEAD](https://github.com/ASEbrahim/MaliBridge/commit/1109416b6600175a5b0dbafc7f72d0bb24bb9a96)
与 ASL 固定提交一致。平板旧轮 Android vkbridge 日志记录到
mpv 的 64×64 线性格式探测使用分开的单平面图像。VkFormat 16
的行距双方均为 128 字节，DMA-BUF 偏移 16384；VkFormat 77
的行距双方均为 256 字节，DMA-BUF 偏移 32768。Mali 原生线性
图像的相对偏移均为 0。桥当前在 vkCreateImage 比较偏移并拒绝，
还没走到实际 VVC 帧。已有多平面补丁核对完整多平面图像的布局，
这组请求走单平面路径。修复需在后续内存绑定保留偏移，同时验证
对齐和范围，避免接受错误布局或从 DMA-BUF 首地址采样。


隔离服务把单平面布局的偏移差换算为 Vulkan 绑定偏移。只在原生行距
匹配且偏移满足 Mali 对齐时接受。绑定时同时检查 Vulkan 分配和底层
DMA-BUF 长度，拒绝越界。平板诊断中，P010 UV 实际导入的两个偏移为
4177920 和 1408000，分别匹配 1920×1080 和 800×872 素材。
应用仍从原 DMA-BUF 直接采样。既有玄戒桥优先借用可直接导出的
gralloc 缓冲，本次两段命中的是 Mali GPU 转写到线性 P010 的
兜底路径，因此从解码器到屏幕之间仍有 GPU 转写。
诊断 APK 的系统 FFmpeg 120/40 帧 P010、PTS、尾帧均匹配软解；
原版 mpv 直出、前后 seek 和 EOF 均通过，四个硬软画面对照
SSIM 为 0.999939、0.999945、0.999991、0.999984。


从固定归档重建的无诊断日志候选也通过上述解码和 mpv 窗口读回。
同一 APK 下 Manet 回归通过系统 FFmpeg 循环 120/40 帧、mpv
P010 直出、前后 seek 和尾帧。另对 MaliBridge 抓 Android 合成
结果，SAO_A_3 的窗口出现颜色失真，但同次 mpv 自身窗口截图
仍与软解匹配，因此完整呈现验收失败，问题位于窗口绘制完成之后。
当前正式 VVC 门控继续只允许 Manet。绑定偏移补丁保留为待验收候选。


#### 2026-12-12 · MaliBridge 10 位窗口提交和 VVC 正式验收

用同一 MaliBridge 会话在关闭硬解时复现 SAO_A_3 上屏颜色失真。
Vulkan 交换链为 A2R10G10B10，Wayland WSI 原来把未识别的格式
当作 XR24 提交。0006 补丁按 Vulkan 交换链布局选 DRM fourcc，
日志从 XR24（875713112）变为 XR30（808669784），保持线性
DMA-BUF，软解和硬解的 Android 合成颜色均恢复。
对不提供对应格式的合成器，沿用 wl_shm 兜底并正确转换位深。
0005 补丁把单平面视图的 DMA-BUF 偏移保留到内存绑定，核对
原生行距、偏移对齐、Vulkan 分配和 DMA-BUF 的长度。

覆盖安装 ASL 构建 APK 后，正式 MaliBridge 会话自动带上
ASL_VVC_VA_MAIN10，Guest ICD 哈希与项目构件一致。
系统 FFmpeg 循环输出 120/40 帧，P010、PTS、尾帧与软解逐帧一致。
原版 mpv 两段在前后跳转后都保留 vaapi[p010] 并播到 EOF，
Android Codec2 记录确认创建 c2.xring.vvc.decoder。同一个 APK
的 Manet 会话通过相同 FFmpeg 和 mpv 回归。播放器二进制和
系统权限保持原样。Chrome Wayland 未纳入测试。


自动颜色验收使用 check-display-color.ps1。mpv IPC 在 seek 稳定后
报告采样 PTS，使用 Android 截屏裁出实际视频区域，与同会话同 PTS
的软解 Android 截屏比较。分别检查像素、局部平均 RGB 及单通道误差。
SAO_A_3 前后 seek 的局部色差 MAE 为 0.021 和 0.020/255，
独立 PH 样本为 0.017 和 0.026/255，均通过。
旧 XR24 失真截图为 81.234/255，被同一检查拒绝。
应用渲染层另外与软解作了逐帧比对，避免两张 Android 截屏都错误
却相互匹配。本轮两段样本仍使用玄戒输出到线性 P010 的 Mali GPU
转写，后续 P010 导入和 Wayland 提交走 DMA-BUF 直交，无 CPU
像素读回路径。平板恢复测试前的偏好设置。


#### 2026-12-12 · VVC P010 原缓冲未命中的原因

隔离宿主探针对两段 VVC 实际记录到 Mapper 提供标准线性 P010，
并且通过原有两平面范围检查。1920×1080 的行距和 UV 偏移为
3840 和 4147200，Mapper allocation 为 6220800。800×872
分别为 1664 和 1451008，allocation 为 2176512。两段像素
DMA-BUF 的实际 FD 长度分别为 6221824 和 2179072，恰好向上
对齐至系统 4096 字节页。第二个 FD 长度均为 65712，属于另一
缓冲。原来的严格长度比较排除了真实像素 FD，未到同步检查。
另有部分帧因为 VA 客户端需要稳定的 backing 而主动选择转写，
该路径继续保留。

候选只对 P010 接受当前设备页大小产生的确定性补齐，并向 VA
交付实际 FD 长度。原有 Mapper 平面几何、唯一 FD 和 DMA-BUF
同步检查仍决定直出是否可用。


页对齐候选上机后，两段都记录 P010 gralloc direct，FFmpeg 硬解
循环 120/40 帧与软解一致。mpv 的 800×872 样本揭示第二道门槛：
MaliBridge 将 P010 拆成单平面图像导入，R16 要求行距 1600，
原始 DMA-BUF 行距为 1664。原始帧在 EGL 报平面布局不支持，
所以此候选未通过上屏验收。需保留 1920×1080 的安全原缓冲
直出，并为已知不匹配的渲染布局在交给客户端前选择转写。


平板在解码宿主进程直接创建 Vulkan 线性单平面纹理，查询 R16 和
R16G16。800×872 的两平面行距均为 1600，确认原缓冲 1664
不能直接交给当前渲染器。1920×1080 行距均为 3840，不过宿主
原生查询返回的 Vulkan 分配需求为 4212544 和 2092096，大于按
码流可见行计算的平面大小。保守校验版因此转写两段，所有 FFmpeg
帧、mpv 前后 seek 和 EOF 通过，零拷贝未通过。需继续对齐
解码进程和实际 MaliBridge 图像创建参数及分配要求，不能仅凭
相同 stride 放宽。单轮图形进程 FD 从 282 到 285，尚不能
确认是否为首次运行缓存或持续累积。


实际 MaliBridge 导入探针确认 1920×1080 的 R16 和 R16G16
行距均为 3840，图像绑定对齐均为 64，需求分别为 4147200
和 2073600 字节。解码进程私有 VkImage 的分配更大，但
vkGetImageSubresourceLayout 的两个像素范围与实际导入完全一致。
正式候选只用平面像素范围校验共享 FD，并保留行距、偏移、绑定
对齐和同步检查。SAO_A_3 实际由玄戒 P010 原缓冲直出，
800×872 样本仍通过 Mali GPU 转写回退。mpv 完整一轮
SAO_A_3 记录 17 次原缓冲租约、14 次复用归还，关闭后
同一个宿主进程 FD 回到预热基线 281；两段均无 EGL 映射失败。
FFmpeg 循环 120/40 帧仍与软解的 P010、PTS 和尾帧一致。
原版 mpv 前后 seek 后实际 Android 合成颜色自动对照四次通过，
局部 RGB MAE 分别为 0.021、0.020、0.017、0.026 / 255。


#### 2026-12-12 · Chrome Wayland 重开基线

VVC 原缓冲验收后，用同一个小米平板的新版 MaliBridge 桌面，
从 KDE 启动原版 Chrome 隔离配置和原生 Wayland。固定 YouTube
正片可打开，但该隔离配置收到 LOGIN_REQUIRED，页面要求登录
确认，视频无帧。没有把该轮当作硬解或网络性能验收。
同一 Chrome 会话改播本地 AV1 Main10 WebM，640×360 正常播放，
CDP 报 Dav1dVideoDecoder、kIsPlatformVideoDecoder=false。
GPU 日志仍报告 drmGetDevices2 权限错误及 VA render node
初始化失败，尚未进入约 115 MB 的导入故障。隔离窗口和调试端口
已关闭。后续可先用本地样本把 DRM 发现、VA 解码和 Wayland
导入分别跑通，网站正片仍是最终回归条件。

### Chrome Wayland AV1 Profile 0 surface negotiation

On the Xiaomi tablet, Chrome with the isolated DRM mapping and experimental AV1
driver enabled created an AV1 Profile 0 VA config with RTFormat 0x1, created a
context without render targets, then created P010 surfaces with RTFormat 0x100.
The previous VA driver opened its 8-bit decoder at context creation and rejected
the first P010 surface with VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT.

The isolated VA build now defers decoder selection for AV1 Profile 0 contexts
created without render targets. The first target selects NV12 or P010, and later
targets must match that choice. In the MaliBridge desktop session, the local
640×360 AV1 10-bit WebM reached VaapiVideoDecoder with platform decoding enabled.
Android logged c2.xring.av1.decoder and Mali P010 output. Two consecutive CDP
samples moved from 941 to 1139 video frames with the cumulative drop counter
unchanged at 6. These are Chrome playback counters. Automatic browser canvas sampling at
0.564 s compared seven RGB points with adjacent FFmpeg software reference
frames. Mean absolute channel error was 0.90/255, with a maximum of 14/255
at one point. This checks the local clip in the browser. Physical Android
presentation and exact-frame color verification remain pending. The fixed YouTube video
returned LOGIN_REQUIRED in the isolated profile, so playback, maximize/restore,
and cross-backend acceptance are still open. This run did not reproduce the
114697536-byte allocation, and used a temporary private DRM mapping.

With the same isolated VA build and local AV1 Main10 file, Manet continued
from 162 to 2143 Chrome video frames, with the cumulative drop counter
unchanged at 9. The last 5-second Codec2 sample recorded 144 frames rendered
by c2.xring.av1.decoder with no decoder drops. In Venus, Chrome also selected
VaapiVideoDecoder but stopped at seven frames after three GPU-process exits.
ANGLE reported EGL_BAD_ALLOC during EGLImage creation. Zink reported failed
allocations of 92,004,612 and 8,776,972 bytes. Nearby PRIME imports had extents
of 5,763,072 and 561,152 bytes respectively. The two streams have no common
buffer identifier yet. These numbers do not establish a size conversion or a
physical memory shortage.

The Mesa Venus patch now logs the DMA-BUF inode, extent and requested size
when the existing vtest import-size check rejects a handle under VN_DEBUG=VTEST.
The diagnostic is source-only until the isolated guest driver is rebuilt.

#### Venus Wayland RGB allocation failure, same-inode Vulkan trace

A temporary Vulkan layer on the tablet correlated the export and import by
DMA-BUF inode and captured the image format, plane layout, and Vulkan result.

| Inode | Export size | Export modifier | Import image | Import modifier | Stride / offset | Import allocation |
| --- | ---: | --- | --- | --- | --- | ---: |
| 777154 | 5,763,072 B | ARM compressed layout confirmed in equivalent repeated run | RGBA8 2625×2140 | linear | 43008 / 0 B | 92,004,672 B |
| 777239 | 561,152 B | ARM compressed layout confirmed in equivalent repeated run | RGBA8 835×613 | linear | 14336 / 0 B | 8,777,024 B |

In the modifier-query run, inode 777748 exported from an RGBA8 835×613 image
with modifier 0x0820000000000101, pitch 14336 and offset zero. The FD was
561,152 bytes. The receiving Zink path used modifier zero for the window
image. The oversized allocation was rejected with
VK_ERROR_INVALID_EXTERNAL_HANDLE. The failed image is a browser RGB window
buffer. The 640×360 P010 decoder output is a separate buffer.

A Venus-only probe that explicitly requested linear allocation for the window
RGB images produced 835×613 buffers with a 3392-byte stride and a 2,080,768-byte
DMA-BUF. EGL imported that layout without the oversized allocation. Chrome
then failed exporting EGL_ANDROID_native_fence_sync. The current vtest patch
advertises external sync but can return -1 after a CPU wait, and Chrome rejects
that value when it needs a real native fence FD. Suppressing the external
semaphore FD extension in a second probe changed the failure path but still
resulted in GPU process exits. The experiments were kept out of the APK.
The next implementation needs to preserve the actual RGB modifier or select
a compatible modifier at creation, and separately provide the native fence
semantics advertised to EGL. The extent check must remain in place.

The fixed YouTube URL returned player status OK on one attempt and played a
256×144 advertisement in software after GPU process crashes. The main video
has not passed hardware decoding, color, presentation, or resize acceptance
in this run.

#### Venus vtest native fence and fixed YouTube video

An unprivileged tablet probe allocated a private DMA-BUF from the system heap
and exported its empty reservation with DMA_BUF_IOCTL_EXPORT_SYNC_FILE. The
kernel returned a real sync-file FD. SYNC_IOC_FILE_INFO reported status 1 and
poll reported POLLIN, including after closing the backing DMA-BUF. No device
permission changes were needed.

The isolated Vulkan layer supplied this object only after Venus reported a
successful already-completed sync-FD export. Combined with linear RGB window
allocation, it removed the eglDupNativeFenceFDANDROID failure. On the local
640×360 AV1 Main10 clip, Chrome reached 1120 frames with seven cumulative
drops and still reported VaapiVideoDecoder. The permanent Venus source patch
checks the vtest wait result before generating the signaled fence. It retains
Vulkan's already-signaled sentinel on systems without the export ioctl.
The vn_sync.c hunks passed git apply --check against Mesa 26.3.1. The source
patch still needs a guest-driver build and regression test.

The fixed YouTube main video 2C8zYFArnKY was confirmed after the ad indicator
cleared. Chrome reported VaapiVideoDecoder, and codec logs showed continuous
c2.xring.av1.decoder dequeues near 60 FPS. Browser frame counters at 720p60:

| Window | Viewport | Video interval | Frames counted | Dropped | Delivered FPS |
| --- | --- | --- | ---: | ---: | ---: |
| Maximized | 1363×743 | 17.290–22.299 s | 299 | 21 | 55.5 |
| Restored | 1018×727 | 23.836–28.831 s | 300 | 6 | 58.9 |

A separate one-second CPU sample during continued playback measured ASL
graphics 34%, KWin 22%, the two Venus render servers 21% and 12%, and the
XRing codec service 33%, relative to one core. This is an isolated run with
diagnostics and does not provide production CPU averages. SurfaceFlinger
returned repeated actual-present timestamps for the desktop layer. Browser
counts above do not establish physical presentation cadence. The simultaneous
reference color comparison and final three-backend regression remain open.

The next isolated run inspected the actual modifier list presented to Vulkan
before allocating the browser RGB buffers. It contained 87 candidates and
none was LINEAR. Restricting the diagnostic to select LINEAR only if present
reproduced the invalid-handle failure. KWin's Wayland legacy format events
did advertise LINEAR for AB24, AR24, XB24 and XR24. Chrome's GPU information
also listed EGL_EXT_image_dma_buf_import_modifiers. These results locate the
remaining investigation between compositor feedback selection, the GBM
allocation request and the pixmap-to-EGL handoff. They do not support a
global rule to override applications' offered modifiers.

The pinned Mesa 26.3.1 source and build dependencies were staged in an
isolated tablet directory. The vtest DMA-BUF diagnostic patch now applies
cleanly after the vtest and cached-memory patches. The X11 CPU-retry patch
must precede the linear-blit patch in this series.

The complete five-patch Mesa 26.3.1 Venus series built on the tablet in an
isolated directory. Meson used Wayland protocols 1.49 and Venus protocol
1.1.3. Ninja linked libvulkan_virtio.so after 266 steps. Candidate SHA-256:
711689dc5350b1b0c2386efdb4f429a30ef32f565c22b5ecb557f153d18e1f62.

Chrome's GPU process mappings confirmed it loaded that library. The temporary
Vulkan layer kept the linear RGB allocation experiment and no longer
intercepted Vulkan fence or semaphore FD exports. Local AV1 Main10 playback
used VaapiVideoDecoder and c2.xring.av1.decoder. A representative MediaCodec
sample recorded 144 outputs in 5.07 seconds with no decoder drops. The Chrome
log contained no fence duplication failures, oversized allocations, or GPU
process exits during the sample. This confirms the rebuilt Venus ICD handles
the completed native-fence path in the tested session.

Automatic browser-canvas sampling at 0.5646 s compared seven RGB positions
against the local FFmpeg software reference. Mean absolute channel difference
was 0.90/255, with a maximum of 14/255 at one position. The candidate still
uses a temporary layer for RGB buffer allocation and a private DRM carrier.
It has not been promoted to the APK.

A GL audit run captured the actual EGL arguments. GBM exported the correct
ARM compressed modifier and ANGLE supplied both halves unchanged to Mesa EGL
for the same inode (for example 982191, AB24, 2625×2140, pitch 43008).
At Vulkan, Venus rejected that modifier and image configuration with
VK_ERROR_FORMAT_NOT_SUPPORTED. Querying only sampled or color-attachment
usage, with no mutable-format flag or view-format list, still returned the
same error. Zink retried the imported image as LINEAR and attempted to
allocate 92,004,672 bytes for the same 5,763,072-byte FD.

Zink negotiated one modifier but passed the whole candidate list to Vulkan
when allocating a new image. In a temporary layer, restricting creation to
a candidate accepted by Vulkan caused the unsupported window surface
allocation to retry and use a LINEAR buffer. The 2625×2140 RGB window then
imported at pitch 10560. The 640×360 P010 video surface still imported at
pitch 1280. The rebuilt Venus ICD carried the sync-file fix with no fence
interception. Chrome reached 2049 video frames with seven cumulative drops,
with no GPU process exits or failed allocations in this run.

The Zink source patch retains an explicit imported modifier, rejecting the
image before allocation if that modifier cannot be supported. For newly
allocated modifier images it submits the layout negotiated for that image.
The patch passed git apply --check against the pinned Mesa 26.3.1 sources.
The runtime Zink build and post-build regression remain separate gates.

The pinned Zink candidate built on the tablet. Chrome loaded it alongside
the rebuilt Venus ICD in the isolated Wayland session. No temporary
Vulkan layer or EGL audit library was loaded for this test. CDP reported
VaapiVideoDecoder on the local 640×360 AV1 Main10 sample and advanced from
160 to 589 video frames with the same six cumulative drops. Automatic
canvas sampling at 0.5615 s compared seven RGB positions against the FFmpeg
software reference. Mean absolute channel difference was 0.19/255, with a
maximum of one code value. The private DRM carrier still supplies discovery.

Both candidate libraries are retained in build/venus-wayland-candidate.
Gallium SHA-256: e936cdc0502f9a679d711c18fe21fc411714c0164e3052aad556b7aebca21602.
Venus SHA-256: 711689dc5350b1b0c2386efdb4f429a30ef32f565c22b5ecb557f153d18e1f62.
The candidate libraries are separate from the APK assets.

The built Zink and Venus candidates also played the fixed main video
2C8zYFArnKY at 720p60 without Vulkan or EGL probes. CDP confirmed the ad
indicator had cleared, main duration was 1539.921 s, and the platform decoder
was VaapiVideoDecoder. The maximized viewport (1363×743) delivered 291 of
303 counted frames in 5.084 s, or 57.2 FPS. The restored viewport
(1018×727) delivered 290 of 302 counted frames in 5.044 s, or 57.5 FPS.
The resize transition itself increased the dropped counter from 24 to 48
while the total advanced from 487 to 580. These are Chrome counters.
Automated color comparison applies to the local Main10 fixture above.
The fixed-video run still required the private DRM carrier and temporary
PRIME mapping. It did not use the official APK entry point.

For the next isolation run the older PRIME-handle shim was removed. The
small carrier only answers DRM_IOCTL_VERSION for the actual Mali device.
The private enumeration now describes it as a platform compatibility device,
with no fabricated PCI slot or vendor IDs. In the tablet guest,
drmGetDevices2 enumerated one render node (DRM_BUS_PLATFORM, asl-va-carrier).

With the same Gallium candidate and platform carrier, Venus retained
VaapiVideoDecoder and advanced from 338 to 799 local Main10 video frames
without increasing its eight cumulative drops. Manet and MaliBridge also
selected VaapiVideoDecoder. Their seven-point automatic RGB canvas samples
at 0.5940 and 0.5942 s were within one code value of the FFmpeg reference at
all measured channels. DRM PRIME handle conversion requests on the Mali carrier
still fail in the kernel and Zink logs those failures. The tested browser
uses real exported DMA-BUF FDs and continued decoding in spite of the
warnings. The private platform carrier is still an isolated launch option.

An Android screenshot taken after restoring the Venus window showed the
fixed main video and subtitles in the Chrome window. This is a visible
output check, separate from the frame-rate counters. The platform carrier
launcher also passed a guest enumeration smoke test and removed its
temporary mapping directory when the probe exited.

The follow-up Zink patch recognizes the platform carrier by its exact
driver name and uses Zink's existing no-KMS path for it. Ordinary DRM
devices retain their existing path. The tablet rebuilt the candidate
(691ba71812985003365dcb4d981789362a8bc12aa80280f494e467f3143ab956).
Chrome loaded that binary and used VaapiVideoDecoder for the local Main10
sample. Seven-point canvas sampling at 0.5805 s stayed within one code
value at all RGB channels. The log had zero PRIME conversion failures,
GPU process exits, oversized allocations, or fence-duplication failures
in that Venus sample. No GEM handles were simulated.

The MaliBridge fixed-page session played pre-roll advertising with VA-API.
The configured watch window expired before the main video began, so this
run contributes only the separate local Main10 result.

With the no-KMS carrier build, Manet played the fixed 720p60 main video.
Both the video ID and 1539.921-second runtime were verified after pre-roll.
The browser reported VaapiVideoDecoder, the tablet logged ongoing XRing
AV1 output, and the Android capture showed main video and subtitles after
restore. A 5.094-second maximized window delivered 301 of 306 counted frames
(59.1 FPS); a 5.038-second restored window delivered 300 of 302 (59.6 FPS).
The transition added no drops. The browser log had zero PRIME conversion
failures, GPU process exits, or native-fence duplication failures.

#### Fixed YouTube main content across three Wayland backends

The same platform carrier, no-KMS Zink candidate and VA build were used
for all three backends. The main video ID and duration were confirmed,
pre-roll was excluded, and Chrome reported VaapiVideoDecoder at 720p60.
Android MediaCodec logs independently confirmed continuing XRing AV1 output.

| Backend | Maximized (1363×743) | Restored (1018×727) | Drops during restore transition |
| --- | --- | --- | ---: |
| Manet | 59.1 fps, 5/306 dropped | 59.6 fps, 2/302 dropped | 0 |
| MaliBridge | 58.0 fps, 9/301 dropped | 59.2 fps, 3/302 dropped | 10 |
| Venus | 53.7 fps, 31/300 dropped | 59.0 fps, 6/302 dropped | 17 |

Each rate is delivered frames over approximately five seconds of playback,
using Chrome's counters. The Android captures showed the main video after
restore. The automatic pixel reference is the local AV1 Main10 fixture.
These isolated runs do not establish physical-display cadence or CPU
averages. No PRIME conversion, native-fence duplication, or GPU-process
exit errors appeared in the three measured browser logs.

#### Runtime Mesa bundle build

The tablet built matching EGL, GLX, Gallium, GBM and dri_gbm from the
26.3.1 release source with the existing 0006 → 0007 → 0008 Mesa patches
and both Zink changes above. GLVND was enabled. All five binaries were
copied to build/venus-wayland-candidate/runtime and their Windows hashes
matched the tablet. This bundle is staged for isolation and has not
replaced the APK assets. It contains Zink, so the runtime checks must
also exercise the distribution's independent software rendering path.

On the tablet, the isolated Chrome Wayland session loaded the runtime
bundle's EGL, Gallium, GBM and DRI GBM libraries, and the rebuilt Venus
ICD. CDP confirmed VaapiVideoDecoder on the 640×360 local AV1 Main10
fixture. Seven RGB samples at 0.546 s stayed within one code value
of the FFmpeg software reference. No allocation failure or GPU process
exit was found at startup. This exercises the matched Wayland libraries;
GLX and software rendering still require separate checks.

The matched runtime bundle also played fixed main content on Venus at
720p60. Chrome counted 303 frames and dropped 17 over 5.036 seconds
maximized (56.8 delivered FPS), then counted 300 and dropped 17 over
5.005 seconds after restore (56.5 delivered FPS). The transition added
25 drops. This still uses the private platform carrier.

GLX smoke testing in the live Venus KDE session initialized an accelerated
Mesa 26.3.1 Zink context. Forcing software with the candidate libraries
still in the search path failed at GLX context creation. The installed
ASL Mesa bundle returned softpipe under the same software override, and
the Ubuntu library path separately returned llvmpipe. The next candidate
therefore includes both Zink and softpipe to preserve the existing ASL
fallback. No system libraries were replaced.

The Zink + softpipe candidate built successfully. In the same tablet KDE
Xwayland session, glxinfo confirmed both accelerated Venus through Zink and
softpipe with LIBGL_ALWAYS_SOFTWARE=1 while the candidate remained on the
library search path. The five files are staged in
build/venus-wayland-candidate/runtime-softpipe. The earlier Wayland browser
checks used the Zink-only candidate; the softpipe build still needs a
browser regression from the APK launch path.

An APK containing the rebuilt shared graphics assets was installed on
the tablet. KWin started, but Plasma did not reach plasmashell or KRunner.
The same failure occurred with the private carrier disabled for KDE,
so the global carrier mapping was not required to reproduce the failure.
The APK is retained under build/venus-wayland-candidate for diagnosis.
The shared assets and session changes were rolled back, the rollback APK
was installed, and both kwin_wayland and plasmashell resumed. The isolated
Chrome passes do not qualify this bundle for a shared-asset replacement.

A controlled boot confirmed that the original APK assets start Plasma with
Venus explicitly selected and codec compatibility enabled. Replacing
only libvulkan_virtio.so reproduced the missing Plasma panel with the
original EGL, Gallium and GBM. The failure persisted when the candidate
returned the original -1 sync sentinel by default, and again when both
optional X11 DRI3 patches were removed. Neither test candidate was promoted.
The Xwayland glamor software fallback appeared in both the passing baseline
and failing runs, so it does not distinguish the regression. Session logs
6118 (original), 6121 (ICD only), 6124 (sync gated), and 6127 (also without
optional X11 changes) are retained on the tablet.

The next single-variable build comparison retained the software Wayland
readback lock patch. That patch alone still left KDE without plasmashell.
After installing libudev development files in the isolated build directory
Meson detected libudev and the new ICD linked it, matching the original
binary's dependency. KDE then launched both KWin and plasmashell. A second
build with real sync-file export enabled also cold-started Plasma on Venus.
The APK now packages that ICD with the previous shared EGL/Gallium/GBM
assets. This fixes the observed KDE startup regression for the ICD
candidate, but the shared Mesa update and normal Chrome VA launch still
need device validation.

#### APK desktop launcher

With the libudev-linked Venus ICD, the complete rebuilt shared Mesa
bundle cold-started KWin and Plasma. Chrome launched from the KDE panel
with the existing video compatibility setting enabled. The generated
desktop entry runs the shared VA carrier launcher, and process maps
confirmed the carrier in Chrome with no carrier in plasmashell. The
launcher defers to a usable real render node when present. It maps Mali
only for application children and creates no kernel DRM device.
The installed build selected c2.xring.av1.decoder on the 640×360 local
fixture from the panel icon with no additional Chrome test flags.
After relocating the launcher to the standard desktop asset installer,
an APK overwrite and a second icon launch reproduced the same result.
The following measurements use the installed APK launcher and a temporary Chrome profile for CDP.

#### Installed APK fixed-video verification

The KDE panel launch verified the production entry point. A temporary Chrome
profile invoked the same installed carrier with local-only CDP for counters;
no decoder, GPU or render-node test arguments were supplied. The fixed main
video (2C8zYFArnKY, duration 1539.921 seconds, ad indicator clear) selected
720p60 on all three backends. Android independently logged continued
c2.xring.av1.decoder output for each run. A prior isolated run on each backend
also captured the Android surface showing the main video after restore.

| Backend | Maximized (1363×743) | Restored (1018×727) | Drops during restore |
| --- | --- | --- | ---: |
| Manet | 58.3 fps, 9/305 dropped | 59.9 fps, 0/301 dropped | 3 |
| MaliBridge | 59.6 fps, 3/303 dropped | 59.6 fps, 3/303 dropped | 3 |
| Venus | 55.3 fps, 22/297 dropped | 54.5 fps, 29/304 dropped | 21 |

Rates are calculated from Chrome's delivered-frame counters over about five
seconds of media time. They do not measure physical display cadence. The
720p60 comparisons do not qualify 1080p60. Venus retained more drops than
the other backends, particularly across the resize transition. CPU spot
samples are percentages of one core. On Venus the ASL graphics process was
30–34%, Codec2 31–33%, KWin 21–22%, and the combined renderer servers 31–38%.
A Manet sample showed ASL graphics at 33%, KWin at 15%, and the hottest Chrome
process at 96%. On MaliBridge, the sampled ASL graphics process was 33%,
KWin 15–20%, the Vulkan bridge 26–31%, and the hottest Chrome process 35–37%.
These are spot samples with scrcpy active, rather than process averages
across the five-second comparison windows.

The 640×360 AV1 Main10 reference was sampled automatically at seven RGB
positions on each backend from the decoded video around PTS 0.57–0.59 s.
All positions matched the reference color classes. The largest channel
delta from the software FFmpeg reference was 1/255 on Manet and Venus and
14/255 on MaliBridge. The latter was confined to one sample, next to a
moving pattern. These are browser video pixel samples; physical display
color is covered separately by the Android captures in the VVC checks.

#### Venus vs Manet Wayland cadence follow-up

A repeat of the fixed 720p60 YouTube main content with the installed APK
reproduced the gap. Venus delivered 269 of 300 frames in 5.010 s maximized
(53.7 FPS) and 284 of 300 in 4.955 s restored (57.3 FPS), with 22 additional
drops across restore. Manet delivered 301 of 301 in 5.014 s maximized
(60.0 FPS) and 301 of 301 in 5.011 s restored (60.1 FPS), with 3 across
restore. These are Chrome playback counters, not display timings.

Matched Perfetto captures of the two runs had 99 (Venus) and 100 (Manet)
AV1 Codec2 callback gaps greater than 25 ms. Mean callback gaps were 16.26
and 16.59 ms. ASL SurfaceView setBuffer gaps exceeded 25 ms 104 times on
Venus (790 gaps) and 39 times on Manet (818 gaps). The trace establishes
a larger cadence difference downstream of the codec callback. It does
not establish that DMA-BUF import caused it. FrameTimeline did not
attribute actual frames to the ASL SurfaceView in this capture. The
SurfaceView transaction counts were kept separate from physical presents;
two running scrcpy virtual displays also had independent present events.
The traces are retained locally as asl-venus-main.pftrace and
asl-manet-playing.pftrace. Per-buffer correlation still needs the VA
export token/inode, Venus import and fence timestamps, and the physical
display's completed present for the matching ASL buffer.

#### Chrome video flicker on Manet

An eight-second Android screenrecord captured 496 frames from the fixed
YouTube main content in the running Manet session. At capture frames
426–429 the video changed from a close-up to a snow scene and immediately
returned to the close-up. Strong adjacent-frame differences recurred
around frames 436–440. Browser controls, sidebar and KDE panel stayed in
place. Whole-frame black detection found no transitions. In a separate
paused capture (76 frames), no pixel in the 80×54 analysis raster changed
by more than 32 luminance levels between adjacent frames. The recording
uses Android screenrecord independently of the PC scrcpy viewer. It
confirms a video-region image alternation in the Android capture path,
but it does not identify whether the coded content, decoded surface
ordering, or a reused rendering buffer first introduced it. The playback
cadence optimization is deferred.

#### Chrome AV1 flicker software and VA pixel comparison

The same Chrome build in the same Manet KDE session played seconds
350–382 of YouTube main video 2C8zYFArnKY at 1280×720. A temporary
profile with accelerated video decode disabled reported Dav1dVideoDecoder.
Automatic Android recording analysis compared 80×54 luminance thumbnails
inside the video rectangle. With a return-to-previous-frame detector
(two adjacent mean differences above 10, outer difference below 40% of
the smaller jump), hardware recorded 268 candidates in 1945 frames and
software recorded none in 603 frames. The software run captured fewer
frames, so a second test sampled the decoded video via requestVideoFrameCallback
and a small canvas, before desktop composition. At the same media times
(350–362 s), hardware had 113 of 710 candidates and software had 0 of 204.

An isolated libva probe recorded the MediaCodec return token, VA surface
ID, DMA-BUF inode and a 16×9 luma grid when the driver marked a surface
ready. Chrome exported a pool of DMA-BUFs before decode and reused those
imports. In the 350–358 s instrumented run, 535 nearby ready samples
contained no spatially uniform luma grid. Five browser samples, including
350.283–350.317 s, were uniformly luma 97. Nearby VA samples for tokens
344 and 345, surfaces 3 and 17, inodes 1577450 and 1577514, had nonuniform
luma. These are neighboring ready samples, not proven identities of the
browser's bad frames. The artifact is already visible at Chrome video
sampling, before the KDE/Android display step. The remaining distinction
is whether a sampled cached import refers to the wrong producer
generation, whether an intermediate GPU copy is stale, or whether another
surface carries incorrect content. The traces do not establish the exact
renderer resource corresponding to the bad browser PTS. No production
driver change was made based on the incomplete correlation.

#### Chrome AV1 Vulkan resource follow-up

An isolated Vulkan layer recorded imported DMA-BUF inode, VkDeviceMemory,
VkImage binding and image-copy source/destination. It forwarded creation
and copy arguments unchanged. During a short playback run it joined 24
of 31 VA-exported inodes to 40 Vulkan images and recorded four image
copies from VA-backed images. For example, VA token 1 / surface 1 /
inode 1662102 bound to image 0x2c02622000 and was copied to 0x2c01970000.
These identities are from the early run, before the KDE compositor
restarted and Chrome lost its Wayland connection. They do not identify
the destination sampled at 350.283 s. The next isolated profile reached
YouTube LOGIN_REQUIRED (anti-bot sign-in prompt) with no playable media,
so the exact PTS capture did not complete. The local trace is retained
as asl-flash-vk-chain.log.

A separate build changed only the diagnostic VA allocation heap from
system to system-uncached. At 350–358 s of the same 720p main content, the
cached control had 85 video-sampling reversal candidates in 458 frames
and five uniform-luma samples. The uncached build had 80 candidates in
466 frames and no uniform-luma samples in that round. The different
heap did not resolve the visible reversal. This is one run per heap,
so the uniform-color difference by itself does not establish causality.
Neither diagnostic change was added to the APK.

#### Chrome flicker from the previously working profile

The existing Manet test profile was reopened after the previous Chrome
process exited; no additional profile was created. The normal launcher
played the 1539.921 s main content and reproduced the fault after seeking
to 350 s. The Chrome trace linked PTS 350283266 us from
VideoDecoderPipeline::OnFrameDecoded through VideoFrameSubmitter to
VideoResourceUpdater::ObtainFrameResource, with NV12/ExtSamplerOn.
At PTS 350333316 us the sampled image changed and returned with a mean
luma difference of 55.7 in each direction and identical outer samples.
This capture showed 67 reversal candidates in 476 browser samples.
The 350.283 s sample was not a uniform frame in this run.

The same profile was reopened with the isolated VA-only probe. The
browser trace and driver log were related by a realtime clock marker.
Around the eight-second sampling interval the VA log recorded 618
ready events on 24 inodes; the per-inode ready count distinguishes
successive writes to a reused DMA-BUF. Browser samples at 350.299950 s
and 350.316633 s again showed an immediate reversal. A subsequent
nine-second Android recording yielded 79 candidates in 553 captured
frames with the stable outside region unchanged at the listed events.
This is a baseline capture, not a post-fix validation.

Chrome's built-in trace exposes media PTS and the MailboxVideoFrameConverter
label, but it did not expose the actual mailbox value on these video
events. The VA log identifies nearby buffer generations, but temporal
proximity alone cannot identify the sampled generation. The earlier
Vulkan-layer launch with this profile terminated at startup. The same
profile launched with either the standard configuration or the VA-only
probe. An exact before/after GPU pixel pair was therefore not obtained
for the bad frame, and no production changes were applied.

#### Chrome flicker across main content and advertising

The existing Chrome process (PID 26075) stayed open. Browser-side sampling
found temporal image reversals far beyond the original range. The
1280×720 tests counted 26 of 347 samples at 60–66 s, 25 of 413 at
780–787 s and 35 of 414 at 1350–1357 s. An ad interrupted a separate seek;
its first 12 s had 4 of 282 candidates and Chrome reported platform VA
decode. None of the sampled sequences had decreasing media timestamps.
This establishes repeated image-content reversals even with forward
presentation timestamps. It does not establish the generation of the
surface actually sampled.

The isolated Mesa 26.3.1 build adds optional ASL_ZINK_FRAME_PROBE logging
to Zink's DMA-BUF import and plain R8 copy. It records inode/Vulkan image
identity and 16 luma samples before and after copying the same region.
The probe does synchronous GPU reads and can change scheduling, so it is
a diagnostic build only. On the tablet, a separate Wayland GL client on
Manet reimported no buffers between the three writes to one R8 DMA-BUF.
The import and destination Vulkan image identities stayed fixed. All
three generations had distinct luma samples matching before and after
copy, and all 230400 output pixels matched per generation. The controlled
client serialized producer and consumer and does not reproduce Chrome's
asynchronous reference-surface scheduling.

The running Chrome GPU process had already mapped the installed Mesa
library. The probe was neither hot-loaded into that process nor installed
over the shared KDE libraries. The per-PTS Chrome buffer generation and
before/after GPU pixels remain unverified. The production runtime and
browser configuration were not modified during this check.

#### Offline reproduction in the existing Chrome process

The same Chrome PID also reproduced the fault with the local six-second
640×360 AV1 alt-ref fixture altref.mp4 on loopback. Chrome reported
VaapiVideoDecoder and a platform decoder for the fixture. Of 169 browser
video samples, 22 were uniformly luma 97. The software FFmpeg decode
produced 180 frames from the file. This provides a reproducible input
independent of YouTube, ads, or its login prompt. The 48×27 browser
and FFmpeg thumbnails use different resampling, so raw per-pixel mean
differences alone are not an exact frame oracle. The uniform-luma
samples are the useful signal for this contrast.

A debugger attach to the running GPU process detached cleanly. The guest
could not read its /proc/PID/mem to insert software breakpoints. A bounded
hardware-breakpoint run at the Zink import and copy-region entry points
did not capture a matching call during the seek. It yielded no extra
resource or pixel correlation. The isolated source probe remains the
reproducible instrumentation for new test processes.

#### Live Zink sampler identity and offline reference

The local alt-ref fixture also ran with the existing Chrome process.
In a steady repeat, 180 VA-ready sample grids across 25 DMA-BUF inodes
each matched a software-decoded Y grid exactly. A first Chrome readback
pass had 22 flat samples of 169. Four subsequent local seek rounds had
zero flat samples across 696 sampled frames. The initial flat readback
is intermittent; the local file alone is not an acceptance substitute
for the repeated scene reversals on the YouTube main content.

A short-lived ASL guest-library substitution loaded the diagnostic
Gallium build in Chrome's GPU child and retained browser PID 26075,
the same profile and the open playback tab. The shared guest library
was restored to SHA-256
40380f5eac9bb2a2403c37b4628fd06f4be4922b110b7e03e5b841585d858281.
The Zink probe captured separate direct R8 and R8G8 video sampler
bindings. In the 350–358 s capture, 940 luma bind events joined by
Vulkan image and object to imported inodes and a VA-ready generation.
No instrumented plain R8 image copy or DMA-BUF blit occurred in the
video sample window. These video planes are sampled directly in this
route. Unrelated BGRA blits did appear.

For PTS 350.316633 s the closest nearby VA pixel match came from surface
14, token 562, inode 1701638, generation 30 within the retained log,
bound as Vulkan image 0x1c05226000. That bind was about 2 ms before
browser readback. Its thumbnail was 3.0 luma levels different from
the sampled browser image. The same browser sample was 63.3 levels
from the nearest software PTS, and resembled a later scene around
354.004 s. At PTS 350.233216 s, surface 20 / token 588 / inode 1701962 /
generation 9 was a similarly close candidate. These matches make a
standalone GPU copy corruption less likely. They remain pixel-and-time
correlations, without a Chrome mailbox ID for a mathematically unique
match or GPU readback at the input binding.

A further GPU-child reload disabled hardware decode for the current
Chrome instance after three controlled exits. The browser was kept
open and CDP reported Dav1dVideoDecoder for the current playback.
The one-shot synchronous sampler readback could not acquire a hardware
video frame after that fallback. No stock ASL code, browser settings,
or Android permissions were modified. The candidate still needs
readback of the bound planes and comparison of the chosen VA surface
with the expected AV1 reference before a production fix can be judged.

#### AV1 cached DMA-BUF readiness fix and tablet acceptance

The observed path binds the VA-backed NV12 planes directly for sampling.
The driver previously returned from vaEndPicture with these surfaces
pending and deferred receiving the decoder output until another VA call.
A client reusing an already exported DMA-BUF can sample it without such
a call, exposing the previous generation of that inode. This explains
the forward PTS sequence with visually old frames. The result is also
consistent with Chromium's SurfaceReady path emitting a FrameResource
without synchronizing the surface there and its AV1 show-existing path
reusing the referenced picture.

The VA driver now completes visible AV1 output, including materialized
showable reference frames, before returning a successful submission
for a pre-exported backing on the standard VA path. The limit is the
existing VA sync timeout and failures are propagated. Hidden pictures
without an output request stay asynchronous. The existing complete-OBU
path and paths without early DMA-BUF export retain their existing
submission contract. The correction is in the ASL VA-API driver and
applies without inspecting client identity.

A standalone tablet harness pre-exported 24 VA surfaces and submitted
single-frame AV1 OBUs from the existing 8-bit IVF and alt-ref fixture.
The original driver returned 24 and 180 output surfaces pending,
respectively. The candidate returned all 24 and 180 ready, with zero
output surfaces pending. The alt-ref run also submitted 12 hidden
pictures without display output. Neither run needed an artificial
end-of-stream signal.

The debug APK was rebuilt offline and installed over the existing app.
The on-device VA driver SHA-256 matched the APK asset
cc0d2dbf9130dabe2271927886b96bbf893cc4cf68272261038c74e5d20f1bc2.
The existing Chrome profile was reopened after the APK update recycled
the graphics session. No additional profile or browser changes were
made. Manet Chrome reported VaapiVideoDecoder, and Android codec logs
confirmed continuing c2.xring.av1.decoder output for the 720p60 main
content.

| Same-video region | Browser pixel samples | Reversal candidates | Uniform-luma samples |
| --- | ---: | ---: | ---: |
| 60–67 s | 413 | 0 | 0 |
| 350–357 s | 416 | 0 | 0 |
| 780–787 s | 418 | 0 | 0 |
| 1350–1357 s | 419 | 0 | 0 |

A 32-second continuous Android recording after seeking to 350 s had zero
reversal candidates in 1928 frames, versus 268 in 1945 frames with the
same recording and detection settings before the fix. The fixture
AV1 Main10 seven-point RGB check matched the software reference within
one level per channel and still used VA decoding. This acceptance
addresses image content, without making an Android physical FPS claim.

The same clip was also sampled in software decode after the diagnostic
GPU fallback. Among exact common PTS, the median luma-thumbnail
difference from that software run fell from 31.69 before the fix to
9.55 after it. The post-fix set had 0 of 102 matches above a 15-level
mean difference, versus 105 of 124 before. These are thumbnail
comparisons, not exact pixel hashes.

A post-fix advertisement at 1280×720 reported a platform VA decoder
and yielded 145 browser samples from 0.918 to 7.299 s with zero
reversal candidates and zero flat samples. Another navigation was
served no ad and was excluded. The FFmpeg VA regression with the
installed driver passed both depths for 24-frame single-run, 48-frame
loop, and 17-frame seek, with frame hashes and PTS equal to their
software references.

#### Venus and MaliBridge regression of AV1 buffer readiness

The Xiaomi tablet ran the same installed ASL build and existing Chrome
profile in fresh KDE Wayland sessions. Chrome GPU information verified
Mesa 26.3.1 Zink on Virtio-GPU Venus with Mali, and Zink on Mali through
the MaliBridge session. Both played the same YouTube main video
2C8zYFArnKY at 720p60 after seeking to 350 s, reported
VaapiVideoDecoder and a platform video decoder, and emitted continuous
c2.xring.av1.decoder output in Android logs.

| Backend | Continuous Android recording | Captured frames checked | Reversals | Black video samples | AV1 Main10 RGB max channel error |
| --- | ---: | ---: | ---: | ---: | ---: |
| Venus | 13.98 s | 842 | 0 | 0 | 1/255 |
| MaliBridge | 14.00 s | 892 | 0 | 0 | 1/255 |

The final recordings were taken with the YouTube tab visible and focused,
and thumbnails from both recordings confirm the same main-video scene.
Previous attempts that changed the foreground tab were excluded. Frame
counts refer to the screen recording only. Reversal detection is the
existing adjacent-frame luma check. Black detection covers the video
region. RGB is an automated seven-point check of the local Main10
reference with VA active, not a color reference for the YouTube stream.

The validated driver remains in the common runtime assets. The release
build completed with assembleRelease --offline. Both the release APK
and the installed debug test build package the same VA binary
(SHA-256 cc0d2dbf9130dabe2271927886b96bbf893cc4cf68272261038c74e5d20f1bc2).
The release artifact is app/build/outputs/apk/release/app-release-unsigned.apk.

#### Signed ASL 0.1.9 final-icon smoke test

The Release artifact was signed with the same certificate as the
installed ASL package and installed with Android's replace operation.
The tablet reported version 0.1.9, code 10. Chrome was launched from
the KDE panel using its regular profile and production launcher. After
pre-roll, the Android screen showed the fixed Oymyakon main video
(2C8zYFArnKY) with normal picture and subtitles. Device MediaCodec
logged repeated c2.xring.av1.decoder output during main playback.
The earlier automatic Venus and MaliBridge validations were completed
with the identical VA driver. The signed-package check was a short
picture and hardware-decode smoke test.


### 2026-12-12 · H.264 High 10 VA-API 与杜比视界边界

ASL 的 VA 驱动新增 H.264 High 10 的 4:2:0 10-bit 解码入口。驱动重建 SPS/PPS 时写入 High 10 profile，并还原 VA 客户端按位深偏移后的 PPS 初始 QP/QS。会话开启视频硬件兼容模式、Android 硬解码器公布 AVC High 10 时，ASL 发布该 profile，并沿用玄戒 MediaCodec 和现有 P010 DMA-BUF 链路。

小米平板使用此前验证过的 1920×1080p30、带 B 帧的 High 10 素材。系统 FFmpeg 的 P010 帧校验在单轮 60 帧、连续两轮 120 帧、跳到 0.5 秒后的 45 帧全部与软解一致，包含 PTS 和尾帧。原版 mpv 在 KDE/MaliBridge 的 X11 路径确认使用 vaapi 直出，宿主日志记录 c2.xring.avc.decoder 和 gralloc P010 直出。同一帧的 Android 截图对照在视频区域取样 27,090 个 RGB 通道值，平均绝对差 0.00354，最大差 1（8-bit RGB）。KDE 原生 Wayland 的 mpv 对照中，硬解和软解都出现视频区域黑屏，Wayland 呈现未通过。覆盖安装候选 APK 后，KDE 会话自动下发 High 10 能力，已部署 VA 驱动与 APK 内资源的 SHA-256 一致，X11 mpv 仍识别出 vaapi P010。

杜比视界 Profile 5 和 8.1 的原生 MediaCodec 各交付 P010 10/10 帧，PTS 和 EOS 通过。标准 libva 没有独立 Dolby Vision profile，标准 HEVC VA 参数和切片接口也不交付 Dolby 配置与 RPU。用既有 HEVC VA 路径尝试读取 Profile 8.1 时，系统 FFmpeg 在候选驱动和升级前的已安装驱动上都以段错误退出，连 HEVC 基层对照也未通过。杜比视界的 VA-API 像素、seek 和实际色彩均未验收，继续保持禁用。

参考 [libva VAProfile 和 VA 公共接口](https://github.com/intel/libva/blob/master/va/va.h) 与 [FFmpeg H.264 VA-API 参数构造](https://github.com/FFmpeg/FFmpeg/blob/master/libavcodec/vaapi_h264.c)。


#### 2026-12-12 · KDE 原生 Wayland 的 EGL 黑屏

小米平板的 KDE/MaliBridge 会话使用同一段 1080p30 H.264 High 10。在原版 mpv 的 Wayland OpenGL/EGL 路径，软硬解的 Android 视频区域都为黑色，但 mpv 在交换前读回的 960×540 窗口截图已有彩条。Wayland 协议跟踪显示，旧 EGL 路径用 wl_shm 提交窗口缓冲，XRGB8888 和 XRGB2101010 两种格式都复现。相同会话的原生 Vulkan 和 wl_shm 输出对照可以显示视频。仅替换为 ASL 已有的兼容 EGL 构建后，OpenGL 输出仍使用 Mali Zink，Wayland 跟踪改为通过 linux-dmabuf 协议创建并提交窗口缓冲，实际画面恢复。故障范围定位在旧 EGL 的 Wayland 窗口缓冲交付路径，未进一步归因到共享内存复制的具体函数。

APK 将兼容 EGL 构建移到 GPU 运行时作为唯一的 EGL vendor，图形会话统一使用这一份。VA-API 兼容开关继续控制解码相关能力。覆盖安装后用默认会话环境验证原版 mpv，无需指定额外 EGL vendor。原生 Wayland/EGL 和 X11/EGL 均在 0.700 秒开始，先 seek 到 1.400 秒，再回到 0.400 秒，三次均确认 vaapi 硬解和 P010 输出，宿主日志为玄戒 AVC 和 gralloc P010 直出。

每个时间点在 Android 截图的视频区域采样 46,710 个 RGB 通道值，与同一路径、同一 PTS 的软解截图对照。Wayland 最大绝对差分别为 2、2、1（8-bit RGB），X11 三次均为 1。杜比视界仍按上一节记录，暂未启用。


#### 2026-12-12 · v0.1.10 正式包部署回归

签名 Release APK 内只有一份 Mesa EGL，位于 assets/runtime/gpu。KDE 和融合会话共用 SessionGraphics 的暂存入口，随会话从 APK 部署，首次初始化无需依赖单独的 VA EGL。平板复测从缺少已暂存 EGL 的状态启动 KDE，重新部署的文件与 APK 资源 SHA-256 相同，并清掉旧 VA 目录里的 EGL 库和 vendor JSON。这里只验证首次图形资源部署，没有清空用户数据重跑 Ubuntu 下载。

同一平板覆盖安装签名的 v0.1.10 后，在 KDE 用原版 mpv 的原生 Wayland/EGL 播放同段 High 10 视频，Android 上屏识别到彩条，宿主日志确认 c2.xring.avc.decoder 和 gralloc P010 直出。KDE 保持运行时，从融合应用列表打开 Kate，独立窗口正常显示。杜比视界和掉帧留待后续。


#### 2026-12-12 · v0.1.10 隔离用户首次初始化

在小米平板创建 Android 测试用户 ASL-QA-0110（用户 10），使用已发布的 v0.1.10。原 Android 用户的数据未清理、未导入到测试用户；验收后切回原用户并停止测试用户，保留隔离环境。

从 ASL 初始化界面完成 292,078,287 字节的 Ubuntu 镜像下载、SHA-256 校验、展开、Xwayland 和中文支持安装、FFmpeg 安装与运行时检查。第一轮下载在 161 MB 因连接中断失败，界面重试从头下载后通过。内置终端可交互，从本机回环传入同一段 High 10 测试视频，能写入并读回，SHA-256 为 eb7091565373e680640eb9534d6b39415534d5299555e03f3f0bdc5d518ad2bf。

桌面页首次安装 KDE。Ubuntu 官方源下载较慢，在 dpkg 尚未开始前中断隔离用户的下载，使用设置页切到中国科大镜像并刷新索引，再从同一入口继续安装，复用了已下载的软件包。安装完成后实际进入 KDE。用 Ubuntu 软件源安装原版 mpv，在隔离用户开启视频硬解兼容模式并选择 MaliBridge。

KDE 原生 Wayland/EGL 和 ASL 融合 X11/EGL 分别从各自入口运行原版 mpv。进程映射均指向同一个 /data/user/10/dev.asl/files/ubuntu/opt/asl-gpu/libEGL_mesa.so.0.0.0，SHA-256 为 289bed0142ba0d6b13d95ea64db69382702be3cda9a98ba6edbeb838b62339c0。两条路径均报告 vaapi[p010]，宿主分别记录 c2.xring.avc.decoder 与 P010 gralloc 直出（stride 3840，UV offset 4177920），Android 实际截图均显示彩条。此次为首次安装与硬解冒烟测试，未重新测掉帧或 Dolby Vision。


#### 2026-12-12 · v0.1.10 Chrome 连续播放闪动仍可复现

在小米平板原 Android 用户的现有 KDE Chrome 会话连续录屏 12 秒。对视频区域按原始录屏帧序逐帧做亮度缩略图比较，184 个录屏帧中有 5 组明显 A→B→A 的逆序候选。人工复核确认不同镜头多次反复出现，包括录屏帧 19–23 在两个镜头间交替。这里的候选数不代表独立故障次数，也不是掉帧指标。

相邻宿主日志记录 c2.xring.avc.decoder 和 NV12 输出。上次连续画面验收针对 AV1，v0.1.10 的 High 10 首装验收主要验证 P010 路径与颜色。当前录屏确认 Chrome 的 AVC 播放仍有问题，故障位于 VA 旧缓冲、渲染采样或呈现顺序的哪一层尚未确认。这轮仅复现并记录，未修改浏览器、驱动或系统权限。


#### 2026-12-12 · 同一 Chrome 会话的 H.264 软硬解对照

保留 KDE 上原 Chrome 主进程 6983 和原优酷标签页，从影片约 2900 秒各连续录制约 10 秒。获得用户允许后，只重启 GPU 子进程触发回退。Chrome Media Internals 显示软件对照轮为 H.264 High、1280×694、FFmpegVideoDecoder。原始录屏帧序的亮度对照中，硬解轮 615 帧有 1 个 A→B→A 候选，软解轮 332 帧有 0 个。两个录屏文件的采样密度不同，数量仅用于复现对照，不能作为掉帧指标。

ASL VA 驱动增加默认关闭的 ASL_VA_TRACE_SURFACE=1 探针。NV12 的提交、实际取帧就绪和导出记录带有单调时钟、PID、VA 上下文、表面编号、解码 token、复用代次、DMA-BUF inode 和缓存导出状态。token 是桥内部编号，不能直接当作 Chrome 播放 PTS。平板用隔离驱动和带 B 帧的 H.264 样本完成 60 帧 NV12 读回，包含 PTS 的 framemd5 与系统 FFmpeg 软解一致。就绪日志可观察到输出重排，例如末段 token 顺序 53、59、58、60、57。因此不能直接把 AV1 的同步等待扩展到所有 H.264 提交。

现有 Chrome 主进程保持打开，正式 APK 没有带这份新增探针，且当前 Chrome 已回退软解。尚未捕获同一坏帧的 Chrome PTS、VA 表面代次与渲染采样记录，未定位第一次读到旧帧的层，也未安装或发布修复。


#### 2026-12-12 · 预导出 NV12 在 H.264 表面复用时仍可读到上一代

小米平板用 Ubuntu 内置终端独立运行 VA 探针。使用历史 854×480 H.264 Main 样本，先导出表面 0 的线性 NV12 DMA-BUF，持有同一 FD。提交 PTS 0 的第一帧并同步，记录可见 Y/UV 哈希。到第 13 个访问单元时把 PTS 440000 µs 的帧提交给同一表面，在提交返回后立即导出 DMA-BUF 预约栅栏并读取旧 FD，最后继续喂入后续包，通过 VA 同步再次读取。

同一 inode 1895467 的代次从 1 变为 2。提交返回时导出的读预约栅栏已可读（poll 返回 1，POLLIN），但 NV12 哈希仍是上一代 125bfadf525b4225。继续解码并同步后才变为 dbfa58156d75bbac。说明这条跨应用共用的 VA 路径存在可读旧帧的窗口，并且 DMA-BUF 预约对象当时没有未完成的写栅栏可挡住客户端。这个独立复现尚未对齐优酷坏帧的 Chrome PTS 与导入采样。修复需涵盖缓存导出的缓冲，并能在 B 帧需要后续包时保持异步提交。


#### 2026-12-12 · Android 原生 Vulkan 写栅栏可行性

使用 NDK 29 在小米平板直接运行独立探针，未改变系统权限或 Chrome 状态。在 Mali-G2-Ultra-NX 上查询到 timeline semaphore 和可导出的 SYNC_FD fence。提交等待 timeline 的队列工作后，导出的 sync-file 未就绪。将此 FD 以 WRITE 加入线性 DMA-BUF 预约对象，从同一缓冲导出的 READ 预约栅栏也未就绪。另一个 Vulkan 设备导入同一 DMA-BUF，用 `vkCmdFillBuffer` 写入，写入 fence 在 timeline 尚未通知时正常完成。随后 CPU 通知 timeline，读栅栏转为就绪。平板输出为 reader reservation before=0、writer fence=0、before=0 after=1 events=1。

探针见 dependencies/runtime/codec/tests/vk_dmabuf_readiness_probe.c。该实验验证可以在不依赖 DRM 或 sw_sync 的情况下建立读等待，同时写入端不会被自己的预约栅栏挡住。还需验证实际 Mali NV12/P010 转写与 Mesa/Zink 采样、乱序完成和取消信号，以及缓存表面缺少后续 VA 调用时如何持续取回解码输出。未把可行性探针视为 Chrome 修复。


#### 2026-12-12 · 写栅栏与实际玄戒解码桥候选

候选以 ASL_VA_DECODE_FENCES=1 启用，VA 只给已经导出并仍作为输出交付的线性表面建立写栅栏。独立取帧线程只在有这类待交付表面时工作，使用非阻塞的 MediaCodec 查询，避免等待 B 帧时挡住后续提交。CPU 写入先进入 DMA-BUF 缓存同步区间，再安装自己的写栅栏，写回结束后才放行读取。Mali 写入与栅栏等待的 Vulkan 队列分开。此轮未改正式 APK 默认配置。

小米平板上，用独立 Android 进程运行相同解码桥并初始化其 Binder 线程池。640×360 三 B 帧样本使用 c2.xring.avc.decoder 和 Mali NV12 GPU 写回，24 个访问单元全部带写栅栏通过。第 13 次提交复用第一块表面，读预约栅栏从 before=0 变为 after=1，前后哈希从 6c7bd0ae6c21b91a 变为 0f44e18c30097e70。原 854×480 样本走玄戒字节缓冲，复用处也通过同一检查，前一代 125bfadf525b4225，放行后读到预期 dbfa58156d75bbac。新版 VA 驱动在旧宿主关闭实验开关时，系统 FFmpeg 60 帧 NV12 与软解 framemd5 一致。尚未验证带实验开关的完整 VA 到 Chrome 链路、跨后端采样及其他硬解格式。

已编出单独的 Debug 候选 APK，SHA-256 为 0c7db3ffd5d632c48e2670a3516d3967ca8036214d617ede012ef810aef44b47。正式打包资源已恢复到原样。候选尚未覆盖安装，原 Chrome 会话保持可用。


候选 APK 随后覆盖安装到平板。覆盖安装回收了旧进程，Chrome 从原配置恢复了同一优酷标签页。宿主确认 c2.xring.avc.decoder 与 Mali NV12，安装后的 VA 驱动哈希为 8f2a6be925884c72d9758d08ca9ff6ddf8afc90939f7101a81ff0be6bd52602e。KDE Wayland 会话日志中有预导出 NV12（retained=1），同一 inode 的多代提交和异步就绪。影片从约 2900 秒开始录制的 15 秒窗口，共 977 个录屏帧，沿用此前的亮度缩略图阈值检出 0 个 A→B→A 候选。其他格式、后端和长时播放仍待回归，当前只覆盖候选包范围。


同一候选包另从约 2898 秒连续录屏 35 秒，2140 个 Android 录屏帧、824 组有变化画面，旧帧回跳阈值检出 0 个候选。VA 日志期间仍在提交并交付多代 retained=1 的 NV12。以上只覆盖当前 KDE MaliBridge 会话。

同一平板开启候选开关，系统 FFmpeg 的逐帧 PTS 和 NV12/P010 哈希与软解一致。单轮、双轮、seek 后的帧数分别为 H.264 8/10 位各 60/120/53，HEVC 8/10 位各 48/96/41，VP9 8/10 位各 120/240/113，VVC Main10 60/120/53。AV1 8/10 位的系统 FFmpeg 在上传切片阶段未出帧，改用此前通过同一测试的完整 OBU 对照构建，两种位深均以 24/48/17 帧和已有软解基线完全一致。FFmpeg 校验逐帧输出，不能替代带预导出缓冲的播放器或多渲染后端实际呈现回归。


#### 2026-12-12 · 4K HEVC 暴露写栅栏候选的设备丢失

新版候选将导出的 SYNC_FD 与 Vulkan 提交完成 fence 分开，另外增加宿主能力查询。独立进程的 640×360 H.264 与 HEVC 六轮并发栅栏测试通过。随后核对平板已安装 APK 的 SHA-256，与新版签名候选 478b99504c92a78e2927fd63b2c99b0a44f4be9798aa7625a47d94177aadbc84 相同。

在原 Chrome 配置、同一优酷页面重放时，页面实际选择 3840×2080 HEVC，走玄戒字节缓冲路径。22:18:07，token 8 的写栅栏提交返回 VK_ERROR_DEVICE_LOST（-4），随后 dev.asl:x11 的 mali-event-hand 线程报 SIGBUS。这与前一候选 22:02:36 在同尺寸和 token 的失败相符，排除了仅延后销毁 Vulkan 对象就足以修复的判断。新版录屏随会话崩溃中断，不能算 H.264 通过，需要核对为何第八个未完成写栅栏会堵住宿主提交，以及 Chrome 是否在等待前序缓冲时停止喂包。候选暂不可发布。


#### 2026-12-12 · 隔离复现 Mali 挂起栅栏超时

在平板独立原生进程中，使用新版 DecodeReadiness，仅对 4 KiB DMA-BUF 挂载未就绪栅栏。快速挂载 16 个均成功。挂载 7 个后保持未就绪 3 秒，再挂载剩余 9 个也成功。相同夹具持有前 7 个栅栏 6 秒，随后第 8 次提交复现 VK_ERROR_DEVICE_LOST（-4），退出阶段出现 Mali 驱动内部的已销毁 mutex 错误。该轮没有运行 Chrome、MediaCodec 或窗口合成，说明第 8 次失败可由长时间挂起触发，现有证据并不支持固定 7 个栅栏的容量假说。仍需定位实际 4K HEVC 中最早未完成的 token 为什么超过这段时间，并验证替代同步路径。测试使用前一轮恢复的 v0.1.10 基线环境，未再次覆盖安装。


4K 隔离对照使用 3840×2080、4 个 B 帧的合成 HEVC，玄戒字节缓冲输出。相同候选宿主的独立进程连续提交 24 个访问单元全部通过，复用缓冲的读栅栏由未就绪变为就绪，内容哈希由 f70f6d177ee99208 变为 f260c406ba52d190。只提交前 7 个访问单元、持续轮询取帧约 0.5 秒时，仍有 2 帧在途，继续提交后恢复。该隔离对照说明 4K 分辨率本身不会触发先前的崩溃，也表明暂时停止输入时不能假设全部写栅栏都会自行完成。

宿主增加按需 ATrace 事件，分别记录栅栏建立、MediaCodec 输入提交和写回后放行，沿用已有出队事件。NDK 编译通过。探针尚未装入浏览器回归包，实际网页的停顿点待时序验证。


#### 2026-12-12 · 原优酷网页上的宿主分段跟踪

签名探针构建以原配置恢复优酷页面。本轮协商的是玄戒 AVC 1920×1040 Mali NV12。12 秒 atrace 覆盖 396 次带栅栏入队，其中 393 个 token 同时捕获入队、取帧和写后放行。栅栏建立开始到输入提交开始的中位数、P95、最大值为 0.095、0.217、1.054 ms。输入提交开始到取帧为 26.086、454.806、485.415 ms。取帧到开始放行为 2.189、11.115、24.069 ms。最慢 token 379 自入队到放行开始共 491.628 ms，其中取帧前 484.630 ms。此次没有观察到长达数秒的栅栏卡死。

同一网页在约 2898 秒开始另录 18 秒，1200 个录屏帧中有 440 个画面变化，旧帧回跳检测为 0。该轮未切到此前触发崩溃的 4K HEVC，不能用于该故障的验收。


#### 2026-12-12 · 优酷 4K HEVC 故障的首个阻塞点

从原优酷标签页的清晰度菜单选中 SDR 4K，探针版稳定切到 c2.xring.hevc.decoder 的 3840×2080 NV12 字节缓冲。宿主 ATrace 显示 token 1–7 在 12.147 ms 内全部完成栅栏建立并调用 MediaCodec 入队。随后宿主取出并放行 token 1、5。540657.080770 秒进入 token 8 的栅栏建立；这次没有到达 token 8 的 MediaCodec 入队事件。约 5.136 秒后宿主恢复处理请求，日志同时报告 Vulkan 提交返回 VK_ERROR_DEVICE_LOST。随后取到的下一帧是此前已经入队的 token 4。时间点均为单调时钟，token 为桥内编号。

这次阻塞覆盖 Vulkan 栅栏建立，后续取帧也在同一宿主 socket 处理线程上，因此等待期间无法继续回收其他已完成的输出。隔离夹具已证明这种长时间未放行的 Vulkan 工作能触发设备丢失。仅以 CPU 时间上限回退仍会把未写好的缓冲交给渲染端。后续候选需把可阻塞的栅栏建立和 MediaCodec 的继续入队、取帧解耦，再验证不同代次的可见顺序与失败回收。


#### 2026-12-12 · 多 Vulkan 队列对照

普通 Android 进程枚举到 Mali queue family 0 有 4 条队列。隔离候选启用这 4 条队列，将新写栅栏分配给当前未完成提交最少的队列。原优酷标签页仍选择 SDR 4K，实际走玄戒 3840×2080 HEVC 字节缓冲。多队列能继续到 token 11，随后写栅栏提交仍返回 VK_ERROR_DEVICE_LOST，Chrome 和 ASL 图形进程退出。单纯分散到多队列未通过，实验包未发布。真机已恢复 v0.1.10 基线。


#### 2026-12-12 · 4K HEVC 栅栏建立分段定位

在同一优酷标签页再次确认 3840×2080 玄戒 HEVC 字节缓冲路径。token 10 的建立耗时 7717.126 ms，其中 CPU 进入 DMA-BUF 写缓存同步（DMA_BUF_IOCTL_SYNC START）耗时 4420.943 ms，回收前序 Vulkan 栅栏对象耗时 3286.382 ms，最终 vkQueueSubmit 耗时 8.246 ms 并返回 -4。优先故障发生在 CPU 进入目标缓冲写区间，设备丢失随后出现。多队列无法消除这个 CPU 等待。后续验证应把缓存同步从 VA 提交的必经路径移开，同时保留写端缓存一致性及对上一代读端的保护；不能直接删除 DMA-BUF 同步。

分段探针在 NDK 与 Debug APK 构建通过，已在平板获取样本后恢复 v0.1.10 基线安装。该轮为定位实验，未发布改动。

#### 2026-12-12 · HEVC Main 改用 NV12 Surface 的隔离对照

HEVC Main 复用 H.264 已有的 MediaCodec Surface、Mali NV12 转写和字节缓冲兜底。Debug APK 编译并覆盖安装后，原优酷标签页选 SDR 4K，日志确认 3840×2080 由 c2.xring.hevc.decoder 解码，Mali NV12 首帧成功交付。采集了 30 秒连续 Android 录屏，同一进程在采集结束时仍在运行，该轮未记录新的 VK_ERROR_DEVICE_LOST 或交付失败。录屏逐帧校验及其他格式的回归仍待完成，本包仅用于隔离验证。
30 秒 HEVC 录屏使用视频画面内部区域（752×370，起点 80、236）逐帧检测，1337 个录屏帧中 406 个画面变化，检出 0 个明显 A→B→A 候选。同一 Chrome PID 所在 ASL 图形会话保持运行，切换同一标签页至 720p 后，日志确认 1280×704 c2.xring.avc.decoder 和 Mali NV12。另录 35 秒，2165 个录屏帧中 686 个画面变化，检出 0 个明显回跳候选。结果仅表示这些样本未检出明显回跳，不用于计量视频掉帧或证明色彩正确。代码另补齐 HEVC NV12 运行期失败标记，避免误禁用 P010 的 Surface 路径，NDK 编译通过，尚未装机验证故障回退。

#### 2026-12-12 · CPU 写入前先检查缓冲预约状态

候选只在 CPU 写入路径检查 DMA-BUF 的 POLLOUT。若前一代仍有读者，先请 VA 客户端回收已完成的输出，再尝试提交。检查放在申请 MediaCodec 输入槽和进入缓存同步区间之前。NDK、Debug APK 和覆盖安装通过。

在平板用此包的玄戒桥复测，系统 FFmpeg 硬解读回逐帧 PTS 和像素哈希与软解相同。单轮、循环、seek 分别为 H.264 8/10 位各 60/120/53，HEVC 8/10 位各 48/96/41，VP9 8/10 位各 120/240/113，VVC Main10 60/120/53。系统 FFmpeg 的 AV1 仍在上传切片阶段返回 23，已有完整 OBU 对照构建的 AV1 8/10 位各 24/48/17 帧，与软解基线逐帧一致。此矩阵覆盖读回及帧序，Chrome 的预导出渲染仍单独验收。
同一个仅对 CPU 写入检查预约状态的 APK，从原 Chrome 配置恢复优酷标签页。关闭页面的暂停广告后播放 720p，宿主确认 c2.xring.avc.decoder（1280×704）和 Mali NV12。连续录制 18 秒，1102 个录屏帧、411 个画面变化，检出 0 个明显回跳候选。暂停广告遮盖时截取的样本不计入播放验收。

#### 2026-12-12 · 4K 回跳与顿挫分开验收

最终隔离候选用原 Chrome 标签页的 SDR 4K 播放 3840×2080 HEVC，确认 c2.xring.hevc.decoder 和 Mali NV12。40 秒录屏共 1688 帧，554 次画面变化，未检出明显 A→B→A 回跳。画面内部的冻结检测仍报 10 段约 0.409–0.491 秒的近静止区间，与用户观察的顿挫相符。18 秒 720p 对照未超过同一停更阈值。录屏静止检测不能区分片源静止、采集间隔与实际显示丢帧，不能用来计算真实掉帧数。

独立 14 秒 ATrace 同一 4K 解码会话捕获 342 次入队、341 次取帧和 341 次发布。按 338 个相同 token 对齐，入队到取帧的中位数、P95 和最大值为 127.332、541.276、759.320 ms。完成栅栏建立到开始入队这段对应约 0.162、0.358、0.965 ms，此轮未重现先前秒级栅栏建立阻塞。最长入队空档约 292 ms，取帧空档约 333 ms，发布空档约 334 ms。暂不能区分 Chrome 供包节拍、已满的输出池反压和解码停顿，需同一时间轴的 Chrome 媒体与 Android 呈现数据。

同一 APK 另用 854×480 H.264 VA 预导出探针，保留同一 inode 2001389，经过 token 1 和 13、代次 1 和 2。第二次提交返回后 READ 预约栅栏尚未就绪，继续喂包后取得预期的新 PTS 440000 像素哈希 dbfa58156d75bbac，上一代 PTS 0 哈希为 125bfadf525b4225。该探针与浏览器录屏是两次独立采样。

4K 顿挫进一步按相同宿主线程检查。最慢八段发布空档为 301–334 ms，各段开始时至少有 3 个本次追踪已观察到的尚未发布 token，期间仍有 5–6 次输入入队和 117–132 次 MediaCodec 出队查询。空档内只取到一帧，随后只进入一次 Mali 转写栅栏。该结果把主要停顿收窄到 MediaCodec 输出可用之前，排除整段时间没有收到输入和整段都在等待 Mali 转写。下一步对照同一片段的 MediaCodec 低延迟配置，并保留同样的输入、输出、发布和录屏指标。

#### 2026-12-12 · HEVC Surface 低延迟配置对照

隔离构建只把 HEVC Main 的 Surface 配置切到已有的非低延迟参数，保留硬解、栅栏和 Mali NV12。原 Chrome 配置恢复同一优酷标签页，宿主确认 c2.xring.hevc.decoder 3840×2080。14 秒追踪仍有最长 326 ms 的发布空档，入队到取帧的中位数与 P95 为 136.551、545.901 ms，之前为 127.332、541.276 ms。最长建立栅栏到入队仍约 1.3 ms。同步录屏 705 帧，未检出 A→B→A，有两段近静止约 0.492、0.708 秒。两轮为同一片源不同时间窗，足以确认关闭此配置仍会停顿，不能用来比较整体掉帧率。实验改动已恢复，平板已重新安装上一个候选 APK，保留数据。

#### 2026-12-12 · 排空错误和 seek 释放写栅栏

显式排空出错时，VA 驱动先冲刷宿主，再把待交付表面置为失败，避免取帧线程跳过这些表面后遗留未放行的写栅栏。宿主冲刷仍尝试释放全部表面，任一释放失败通过协议返回错误。两端重新编译并装入隔离 APK，平板 VA 驱动 SHA-256 为 73bbef40d74485aa1f167338d94758d5fbaf5b05b7ea06e5744dcb6f341b01df。

用重排 H.264 样本向同一缓存表面提交第 13 个访问单元，持有 READ 预约栅栏，没再喂后续包，直接调用桥的 flush。轮询从未就绪变为 POLLIN，证明取消能解除这个悬挂的读取等待。此探针直接覆盖宿主冲刷；尚未在浏览器故障注入整条 VA 排空错误路径。

同一 APK 真机重新跑了像素、PTS、尾帧、循环和 seek。H.264 8/10 位各 60/120/53，HEVC 8/10 位各 48/96/41，VP9 8/10 位各 120/240/113，VVC Main10 60/120/53，全部与系统 FFmpeg 软解逐帧一致。AV1 8/10 位在已有的完整 OBU 对照构建中各 24/48/17 帧，与软解基线一致，系统 FFmpeg 的 AV1 上传切片失败仍可复现。

排空清理候选 APK 的本地与平板 SHA-256 一致（04cb27ce09b663c5691ef767be7c7997dcfa8724a40e7f5a2decd91d3b7cb9b9）。保留 Chrome 原配置，恢复原优酷标签页，切为 720p 并跳转后真机复测。玄戒 c2.xring.avc.decoder 实际解码 1280×704，Mali NV12 确认首帧交付。30 秒连续录屏中有 1844 个录屏帧、711 次画面变化，画面内区的回跳检测为 0，近静止检测无超过 0.4 秒的结果。平板会话日志未检出栅栏建立或交付失败。该轮通过 Chrome 短测功能门槛，仍缺浏览器实际视频 PTS、VA DMA-BUF 和 Android 呈现的同帧关联。前述 4K 顿挫独立保留。

#### 2026-12-12 · Chrome 的 VA 缓冲与 Mali 写后放行按帧对齐

隔离包启用 VA 诊断，宿主 ATrace 仅在 tracing 开启时向写后放行事件追加 DMA-BUF inode。小米平板保留 Chrome 配置，继续播放原 720p 优酷视频，日志确认 c2.xring.avc.decoder 1280×704 和 Mali NV12。10 秒同步采集将 250 次宿主放行与 VA 的 submit/ready 唯一配对，涉及 15 个 inode，全部为代次大于 1 的复用帧。例如桥 token 406 对应 inode 2016933、VA 代次 25，两个端点均记录同一 inode。10 秒录屏 651 帧，逐帧检测未检出明显回跳。Chrome 媒体 PTS 和 SurfaceFlinger 的最终输出帧仍需单独关联，桥 token 本身不是媒体 PTS。

#### 2026-12-12 · Chrome 媒体时间戳的可观测边界

复查既有 Chrome asl-chrome-flash-reused-va-trace.json 原始追踪。解码回调 856 个、VideoFrameCompositor 设置帧 527 个、VideoFrameSubmitter 提交 943 个，分别按记录时间排序读取媒体 PTS，三处各自均无倒序或 A→B→A。该旧采样捕获的是 1280×720 NV12 Opaque 帧，不能替代当前 1280×704 优酷候选验收。当前 Chrome 启动参数无远程调试端口，默认配置目录也无调试端口记录。旧追踪的 FramePresented 事件没有视频 PTS，必须另通过渲染资源和合成帧标识关联。现有宿主 token、VA inode 和 Android 录屏证据尚未达到视频 PTS 的同帧关联。

#### 2026-12-12 · 缓存表面回归探针固化

dependencies/runtime/codec/tests/va_h264_cached_surface.c 使用 854×480 H.264 Main PRIME2 夹具，保留一个导出的 NV12 FD，验证复用提交当下 READ 预约栅栏未就绪，继续提交后同一 FD 才返回新内容。输入为已带 PTS 的访问单元序列。在平板同一个隔离包和宿主 socket 上，开启 ASL_VA_DECODE_FENCES 的正向运行通过，PTS 0 和 440000 us 的像素哈希分别为 125bfadf525b4225 和 dbfa58156d75bbac。关闭开关的负向对照在提前可读的断言处失败，确认探针能识别原缺陷。
夹具 SHA-256 为 ea455905998adf7c0f1838abf64a081ee8bcbb09ae2e1666a1c86f10eb01f8f5。

#### 2026-12-12 · 原 Chrome 标签页实测媒体 PTS

原优酷标签页启动的 Chrome 内置开发者工具中，临时注册 requestVideoFrameCallback，只读回媒体时间戳，无浏览器重启或播放器设置修改。720p 视频回调采集 240 帧，媒体时间从 3392.333333 秒到 3402.375 秒，无 PTS 倒退。该回调验证浏览器选帧顺序，不能替代 Android 呈现栅栏或映射到具体 DMA-BUF inode。采样结束后移除了临时变量，并关闭开发者工具。

尝试在原标签页放入临时 PTS 标记以配合同步录屏。ADB 键入较长的探针代码时出现大小写与字符丢失，录屏未得到可解码的标记，不能计为 PTS 与输出帧逐帧对应。随后移除了临时画布并关闭开发者工具。录屏仍可用于回跳检测，12 秒取得 708 帧，284 次画面变化，检出 0 个明显回跳。

#### 2026-12-12 · 连续录屏同时读取 Chrome 媒体 PTS

通过 KDE 剪贴板将临时只读探针交给原 Chrome 标签页的内置开发者工具。每次视频回调把毫秒 PTS 编成浏览器顶部的条形标记，视频区域不被覆盖。关闭开发者工具后录屏 12 秒，784 个录屏帧读到 287 个不同的媒体时间戳，3820.292 至 3832.208 秒，记录顺序无倒退。对同一批帧的独立视频区域运行像素回跳检测，共 178 次显著画面变化，0 个明显回跳。播放仍使用原配置；测试后移除临时标记并恢复原剪贴板文本。

这份录屏将浏览器选帧 PTS 与 Android 录屏中的像素放在同一录屏帧内。标记属于浏览器合成内容，可能与视频子层存在提交相位差，也没有绑定 VA inode 或物理屏呈现栅栏，故仍不能把它当作逐帧端到端的缓冲归因。

#### 2026-12-12 · 默认关闭诊断的候选构建

把通过上述真机验证的 VA 驱动和当前源码的 Android 解码桥同步到 APK 常规资源。Gradle 离线构建并核对包内件，VA 驱动 SHA-256 为 73bbef40d74485aa1f167338d94758d5fbaf5b05b7ea06e5744dcb6f341b01df，宿主桥为 72ea97d64c51a30d54de984f9d2678fcc967d6b1f505f0bb146a3f22f9df734c。默认关闭逐帧 VA 日志，Android inode 采集只在系统 trace 开启时运行。Debug 候选 SHA-256 cd29ad9ee3a84a8d9dffd46c4ca84640050fbf998b1ba02c12d3413a9d64064c，已在平板保留数据覆盖安装。Mesa 已有的采样构建可读取视频平面 inode，但未替换正在运行会话的共享 Gallium。仍缺新构建在当前优酷的渲染资源及物理呈现对应。

默认关诊断的 APK 已通过同一优酷页面的 720p 短测。Chrome 复用原配置，宿主进程 6936 日志确认 c2.xring.avc.decoder 1280×704 与 Mali NV12。34.95 秒录屏共 2312 帧，787 次画面变化，0 个明显回跳，无超过 0.4 秒的近静止区间。这轮未记录栅栏建立、提交或交付错误。

同时从 SurfaceFlinger 取 KDE SurfaceView 的实际呈现时间，屏幕刷新周期 8.333 ms。三次滚动采样各有 127 个去重有效呈现时间，最大相邻间隔约 25 ms。样本是整个桌面的提交，无法将其视为视频帧率，仍没有把单个媒体 PTS 或 VA inode 绑定到物理呈现。该 APK 未发布。

#### 2026-12-12 · 录屏帧与 Android 单调时钟对齐

从上一轮带 PTS 标记的 screenrecord MP4 提取 Winscope 时间元数据轨。784 项硬件录屏时间与 784 个可解码画面按顺序相符，归一化后的相对时间和 FFmpeg 画面 PTS 最大偏差约 0.115 ms。绝对时间 543643.344606072 至 543655.322319072 秒，与同时保存的 ATrace 单调时间同域。287 次媒体标记变化均可定位到 Android 录屏时间轴，期间捕获 298 次带 inode 的宿主放行。最近的前序放行与标记录屏帧的间隔中位数为 51.947 ms，P95 为 181.767 ms；它只表示时间邻近，不能当作同一视频帧的渲染延迟。录屏走虚拟显示，物理呈现和具体资源代次仍需独立标识。

#### 2026-12-12 · 同步采集物理桌面图层与录屏时间

在默认关闭 VA 诊断的候选包上，从原优酷播放会话并行获取 Android screenrecord 元数据和 SurfaceFlinger 目标桌面 BLAST 图层的实际呈现列。平板直接测得 CLOCK_BOOTTIME 相对 CLOCK_MONOTONIC 的偏移约 1815.906497 秒。换到同一时钟后，642 个录屏样本全落在物理呈现采样覆盖区间，样本区间内有 639 个去重的桌面实际呈现。每个录屏画面距最近物理呈现时间的中位数 4.427 ms、P95 7.034 ms、最大 12.476 ms。同期画面 236 次显著变化，未检出 A→B→A。录屏与物理图层无共享帧编号，时间邻近不能确认视频平面的具体资源代次。

#### 2026-12-12 · 渲染端持有栅栏时异常断开

默认关闭诊断的候选 APK，在原 Chrome 会话继续播放时，通过平板内的独立 H.264 重排夹具向同一宿主发起额外解码会话。每次复用后观察 READ 栅栏未就绪，保留测试端栅栏 FD，随即关闭客户端连接，省略 flush、drain 和后续访问单元。连续两组各 12 次，全部在 1 秒轮询窗口内转为 POLLIN。第二组宿主 FD 在释放后为 430→430，同一宿主进程持续存活。这覆盖了客户端意外消失后的写栅栏释放，FD 数据是两个快照。

#### 2026-12-12 · 原优酷 H.264 硬解的 Zink 采样与 DMA-BUF 关联

KDE 会话使用已有的 Mesa 26.3.1 诊断构建，只临时重建 Chrome GPU 子进程。浏览器主进程 7904、配置和优酷标签页保留。采样绑定仅记录图像和对象标识，未开启同步像素读回。10 秒同步 ATrace 和录屏中，按 Vulkan 图像与对象将 Zink R8 平面绑定映射到导入的 DMA-BUF inode，再按同 inode 关联宿主写后放行。宿主记录 251 次放行、15 个 inode。1019 次 R8 绑定里，984 次在样本内有同 inode 的前序放行，覆盖 237 个不同的 inode/token 组合。该匹配能确认采样的是哪块共享缓冲，并给出最近一代放行记录，不能代替 GPU 实际执行时的资源版本。同期 659 个录屏帧，287 次明显画面变化，0 个 A→B→A 候选。

采样后已恢复共享 Gallium 的原 SHA-256 40380f5eac9bb2a2403c37b4628fd06f4be4922b110b7e03e5b841585d858281，再重建 GPU 子进程卸载诊断库。原浏览器主进程仍是 7904，玄戒 1280×704 AVC 和 Mali NV12 首帧重新确认。Chrome 的媒体 PTS 与 GPU 实际采样、物理屏呈现仍无统一帧 ID。

尝试在同一 Chrome 会话短时打开 Zink 输入平面的实际亮度读回。第三次 GPU 子进程重建后，追踪未见新的玄戒解码或带 inode 的写后放行，亦无有效的硬件亮度采样。该段录屏不计入硬解验收。已关闭读回开关并核对共享 Gallium 已恢复原哈希，之后通过 Chrome 内置重启入口恢复原配置和标签页。

#### 2026-12-12 · Zink 输入像素读回复测

覆盖安装同一候选包并从 ASL 原入口恢复优酷标签页，玄戒重新输出 1280×704 AVC。新 Chrome 会话中，诊断构建捕获 210 个 R8 亮度网格，72 个不同网格能按 inode 关联到本次采样窗口的前序写入。但所有网格均同时含有 0 和 255，与时间相近的 Android 录屏画面中心像素无法吻合。现有 texture_map 诊断读回尚不能作为该进口图像的像素真值，不据此断定 Chrome 渲染画面异常。同步录屏 512 帧，138 次显著变化，未检出回跳。

结束后已撤掉读回开关、恢复共享 Gallium 原哈希，并重建一次 GPU 子进程。最新宿主日志重新确认玄戒 AVC 和 Mali NV12 正常交付。

#### 2026-12-12 · 平板 FrameTimeline 数据源复核

设备 perfetto 可枚举 SurfaceFlinger 的 frame、frametimeline 和 layers 数据源。9 秒 FrameTimeline 采集记录 509 个显示级事件（470 按时、38 迟到、1 丢弃），图层级事件仅有状态栏，未有 ASL DesktopSessionActivity 的 BLAST 图层帧。再同时启用 frame、frametimeline、layers 采集 4 秒，仍只有显示级与单条状态栏帧，layers snapshot 表为空。普通 shell 权限下，这两次采集无法提供视频画面到桌面 BLAST 及物理显示帧的共享 ID。此前读到的 BLAST 实际呈现时间继续作为独立验证，两个系统级计数不得视为优酷视频掉帧。

#### 2026-12-12 · ASL Vulkan 呈现时间探针的可用接口

用 NDK 编译独立设备扩展查询，在小米平板 Mali-G2-Ultra-NX MC16 上实测支持 VK_GOOGLE_display_timing、VK_EXT_present_timing、VK_KHR_present_id 和 VK_KHR_present_wait2。回查当前 ASL 原生合成器，普通桌面路径直接走 Vulkan QueuePresentKHR，尚未为该交换链加入带自定义 present ID 的 VkPresentTimesInfoGOOGLE。可在隔离合成器以此关联自己的交换链提交与驱动返回的 actualPresentTime，补足 FrameTimeline 缺少目标 BLAST 图层的缺口。本轮只验证扩展枚举，尚未查询真实交换链时间，更未跨 KWin 建立视频帧 ID。

#### 2026-12-12 · ASL 交换链的提交 ID 与实际呈现

用已验证的原生合成器源构建临时探针，为普通 Vulkan QueuePresentKHR 加入 VkPresentTimesInfoGOOGLE，并读取同一交换链的 vkGetPastPresentationTimingGOOGLE。诊断 Debug APK 独立构建，临时跳过正式合成器哈希校验，正式源码、二进制与构建清单未保留此探针。

在小米平板的原 KDE Chrome 会话配置中复播优酷，确认 c2.xring.avc.decoder 1280×704 和 Mali NV12。诊断进程记录 2114 个交换链提交 ID 和 2112 个带同一 ID 的实际呈现时间，两端匹配 2112 个。提交到实际呈现中位数 14.852 ms，P95 17.289 ms，最大 31.638 ms。统计窗口包含进入桌面和播放，呈现时间属于 ASL 整个桌面，没有赋予视频 PTS 的含义。已移除诊断 APK，覆盖恢复默认关闭诊断的候选 APK并保留数据；Chrome PTS、KWin 合成图像及这个 Vulkan 呈现 ID 之间的映射仍待验证。

#### 2026-12-12 · Chrome 媒体标记与 Vulkan 实际呈现的同步对照

在同一已确认玄戒 720p AVC 与 Mali NV12 的播放会话，同时采集媒体标记录屏、screenrecord 单调时间元数据、Vulkan 交换链提交 ID 与驱动返回的实际呈现。732 个录屏样本读出 287 个不同的媒体时间戳（3376.833–3388.833 秒），无倒退；视频区域 224 次明显画面变化，未检出 A→B→A。287 次媒体标记变化都落在物理呈现记录的覆盖区间，并各有一个不同的最近呈现 ID，时间距离中位数 4.333 ms、P95 5.923 ms、最大 12.464 ms。标记是在虚拟显示读到，实际呈现 ID 属于物理交换链，最近时间配对仍不是两路共享缓冲的标识，不能据此声称视频 PTS 唯一关联到了一个 VA inode 或物理提交。

测试后清除临时标记、恢复剪贴板文本，用常规候选包保留数据覆盖安装。

#### 2026-12-12 · 同一画面读出媒体 PTS 和物理呈现 ID

在隔离合成器把 Vulkan present ID 编入提交的交换链图像边缘，Chrome 原页的媒体标记保持在视频区之外。每张录屏画面直接读取两种标记，再以 ID 查询 Vulkan 返回的 actualPresentTime。小米平板实际走 c2.xring.avc.decoder 的 1280×704 玄戒硬解，采集 755 个录屏帧，全部识别到驱动记录的实际呈现 ID，共 752 个不同 ID 和 284 个不同媒体时间戳。呈现 ID 无倒序，视频区域 283 次显著画面变化，未检出 A→B→A。虚拟录屏样本和物理呈现记录使用同一编号关联，不依赖最近时间配对。呈现图像里仍没有 VA DMA-BUF 或复用代次标记，因此尚不能将一个物理呈现 ID 直接关联到实际采样的 VA 代次。

该合成器只用于隔离 Debug APK，测试后清理浏览器标记，恢复剪贴板，并保留数据覆盖安装正常候选。正式合成器资产和校验清单未改变。

#### 2026-12-13 · 同一录屏帧读出 VA 代次、Chrome PTS 标记和实际呈现 ID

隔离候选在 Mali NV12 写回之后、写栅栏放行之前，将桥 token 编入视频平面。与 Chrome 回调的独立媒体时间标记、交换链图像的实际呈现编号一同录制。真机 1280×704 玄戒 AVC 的 622 个录屏样本，全部读出三项标记。共覆盖 239 个解码 token（各自唯一映射到 VA 就绪记录的 inode 与复用代次）、239 个不同媒体时间戳、620 个实际呈现 ID。媒体标记未倒退，避开标记区域的画面检测为 0 个回跳。169 个媒体标记值在不同桌面呈现中与多个解码 token 同时出现，证实页面回调画布与视频平面存在合成相位差。因此可以直接判定物理呈现图像中的 VA 代次，但不能以同屏的页面标记作为该 VA 代次的精确媒体 PTS。临时标记已清除，恢复剪贴板文本，常规候选覆盖安装成功。

#### 2026-12-13 · H.264 回跳验收结论

对同一份三标记录屏按从画面读取的解码 token 去重，622 帧包含 239 段连续 token，每个 token 只出现一段。切到新 token 后没有再显示已退场的 token；同一实际呈现编号的重复录屏样本里，token 完全一致。239 个 token 均映射到复用代次大于 1 的 VA 表面。结合原配置下 34.95 秒无标记录屏的零回跳、玄戒 AVC 和 Mali NV12 实际交付，以及缓存表面探针关闭修复时能复现提前可读，确认此候选消除了已复现的旧帧回跳。页面 PTS 单独通过顺序校验；页面画布与视频层相位不同，精确媒体 PTS 不用于给 VA 缓冲分配身份。

H.264、HEVC、VP9、VVC 的系统 FFmpeg 回归与 AV1 完整 OBU 对照结果见上文。系统 FFmpeg 的 AV1 切片上传兼容和 4K HEVC 顿挫保留为独立问题。平板保留常规候选，未发布。

#### 2026-12-13 · 4K 顿挫复测

防回跳修复已进入本地 main（d7e526c）。平板同一 Chrome 配置恢复原优酷标签页，切至 SDR 4K，宿主确认 c2.xring.hevc.decoder 3840×2080 与 Mali NV12。稳定播放约 10.3 秒的 ATrace 中，249 次入队、246 次取帧和放行。入队到取帧中位数 146.986 ms，P95 573.716 ms；最大放行空档 340.9 ms。Mali 转写栅栏中位数 3.010 ms、P95 6.793 ms、最大 19.574 ms，单次转写等待不足以解释该空档。录屏 461 帧，176 次明显画面变化，零回跳。全桌面录屏画面数不能当作视频上屏帧率；后续需要对齐 Codec2 输出与 Surface 缓冲池归还，再区分解码节拍和反压。

长任务启动后复查同一原始 ATrace。Codec2 的 onWorkDone 媒体桥 token 与宿主取帧 246/246 匹配，回调到取帧中位数 1.912 ms、P95 9.043 ms、最大 21.616 ms。最慢五段放行空档每段都有 4–6 次入队，约 128–133 次查询。需要结合 Codec2 服务端状态与实际释放事件确认回调为何成簇；已排除取帧线程自身等待数百毫秒。

ImageReader 队列深度峰值为 1。最长 Codec2 回调间隔 340.27 ms（token 534→527），前一帧进 ImageReader 后约 0.13 ms 即从队列取走，直到下一次 Codec2 回调期间队列一直为 0。其余四个超过 318 ms 的回调空档也呈现同样的 1→0 后空队列模式。队列深度只代表尚未获取的缓冲，仍需按 buffer slot 核对已获取缓冲的 releaseBuffer 和释放栅栏。

进一步核对最长空档的同一 ImageReader slot 7。token 534 的取走事件在 546763.439009 秒，slot 7 的 releaseBuffer 在 546763.441292 秒进入，约 2.28 ms 后即归还；该会话随后到 546763.776555 秒才收到下一次 Codec2 完成回调（token 527）。因此这 340 ms 的空档与 ASL 长时间占住上一帧不符。另已在当前会话采集 video、hal、binder_driver 的 9 秒追踪，能看到 Codec2 服务进程的 VPU 缓冲线程，用于继续检查回调前的工作提交和分配节拍。

#### 2026-12-13 · Codec2 服务分配及桥时间戳对照

原 4K 会话的 9 秒服务端追踪中，VPU 缓冲线程 485 次 fetchLinearBlock 中位数 0.064 ms、最大 0.666 ms。最长的五个 Codec2 回调空档为 292–312 ms，期间仍有 5–6 次 Codec2 入队和 4–7 次线性块分配。已观测到的分配耗时不能解释空档。

隔离包把 HEVC 的桥 token 在送入 MediaCodec 时按约 24 fps 的间隔编码成时间戳，收到解码输出后还原 token，保留对 AImage 原始时间戳的校验。使用同一 Chrome 配置与优酷 4K 档，确认实际走玄戒 3840×2080 与 Mali NV12。8 秒追踪中 196 次入队和放行，最长放行空档仍 336.3 ms，入队到取帧 P95 为 525.1 ms。说明 1 微秒递增的桥 token 间隔不是该空档的充分解释。实验源码已恢复，平板已恢复常规防回跳候选 APK。

#### 2026-12-13 · 最慢空档对应同一种 HEVC 回调顺序

将 9 秒 Codec2 追踪按桥 token 对齐入队与完成回调。最大的五个回调空档为 292–312 ms，每次都从 token N 跳到 N−7。空档后的那帧在前一个回调到来时已经入队 318–420 ms，空档内另有 5–6 个更新的 token 入队。例如 6175→6168 间隔 311.7 ms，6168 在空档开始前已入队 392.5 ms，期间 6178–6182 继续提交。这将现象收窄到较早提交的图像迟迟未完成或未由 Codec2 发布，并为对照重排提供可重复的事件特征。桥 token 是解码提交序号，降低约束或强改显示顺序不能据此视为正确修复。当前 ASL 用 DPB 上限重建 HEVC 的 reorder 字段，历史小样的像素校验并未覆盖这段 4K 的回调节拍。

#### 2026-12-13 · HEVC 重排提示的隔离对照

仅在隔离 VA 构建中，将重建 VPS/SPS 的 max_num_reorder_pics 上限设为 3，保留原 DPB 容量。构建件与平板加载的驱动哈希一致。原 Chrome 配置的同一优酷页面仍实际走 3840×2080 玄戒 HEVC 和 Mali NV12。9 秒 ATrace 收到 221 次 Codec2 完成回调，最长六次间隔 270.2–283.5 ms，六次均为 N→N−7。最长放行空档仍为 289.1 ms。压低重排提示未消除重复长空档，且对照不是同一时间段，不将空档数值差异视为性能收益。实验没有改动正式驱动，正常候选已恢复。

#### 2026-12-13 · HEVC 空档与访问单元大小

临时宿主追踪只在入队事件中附带字节数。原优酷 4K 玄戒会话采集 246 个输入，访问单元大小中位数 3052 字节、最大 101073 字节。最大的八个有输入样本的 Codec2 回调空档均为 N→N−7，恢复帧输入为 9703–38436 字节。按连续提交 token 对 8 取余分组，本段所有长空档后的帧都在余数 2 组。该组 29 帧的输入大小中位数 22799 字节、入队至回调中位数 535 ms，其他组的入队至回调中位数最高 272 ms。现象与码流每八个输入的结构相关，最长等待不能仅由包字节数解释。下一条诊断应在 VA 提交同时记录实际 HEVC picture order count 与当前参考帧关系，验证这一组在 GOP 中的角色。临时构建已撤下。

#### 2026-12-13 · 按 HEVC 显示顺序定位 4K 完成空档

用隔离 VA 驱动记录成功提交的 token、POC、DPB 和当前参考帧。原优酷 4K 玄戒会话的 198 个 Codec2 回调全部唯一对应输入记录。最长六段为 270.5–341.2 ms，均从 POC 8n−1 到相邻的 POC 8n，每次桥 token 向前跳 7。六段中每个前序 POC 的参考列表均含下一张 POC 8n。因此长空档后的画面在解码顺序上已先送入，也是此前已输出画面的参考，显示顺序本身没有跨帧。证据指向参考图像在完成回调层的延迟交付，不能从参考表单独推定具体固件队列。隔离驱动已移除，保留防回跳候选和用户数据。

#### 2026-12-13 · 玄戒输出方向设置的 4K 实测

对照此前 AVC 的厂商参数实验，在隔离宿主仅为 HEVC 设置 vendor.x.vdec.num-out-dir.value=1。平板 CCodecConfig 确认该参数实际写入。原优酷 SDR 4K 标签页仍走玄戒和 Mali NV12，8 秒记录 193 次入队和取帧，最慢取帧间隔 342.8 ms，最慢放行间隔 344.3 ms。该参数未解决周期性长空档，实验已撤回，常规候选已重新安装。

#### 2026-12-13 · 写栅栏与 4K 交帧对照

隔离包仅关闭 ASL 的复用写栅栏，用原优酷 4K 标签恢复同一 Chrome 配置，确认 3840×2080 玄戒 HEVC 与 Mali NV12。8 秒 195 次 Codec2 回调，最长空档 176.5 ms，仍发生在 token N→N−7。该轮比多次开启栅栏时的 270–344 ms 空档短，仍有明显节拍波动。采样时间段未完全对齐，不能认定差值全部来自栅栏。已恢复开启栅栏的候选，拒绝将关闭防回跳保护当作交付修复。
按 N→N−7 单独统计，关栅栏中位数 117.8 ms，开启栅栏的两轮为 117.2 和 129.6 ms。差异主要在长尾。关栅栏轮最长入队空档 141.8 ms，开启轮为 285.0 和 295.6 ms。此结果提示先检查输入侧节拍与缓冲同步的长尾反馈。

#### 2026-12-13 · 正常候选 4K CPU 对照基线

防回跳栅栏开启，恢复同一 Chrome 配置与优酷 4K，确认 3840×2080 c2.xring.hevc.decoder 与 Mali NV12。去掉 top 首个样本之后的 8 个 1 秒区间，CPU 均值以单核 100% 计，Chrome 全部进程 59.9%，ASL 图形及解码桥 29.9%，MaliBridge 33.0%，KWin 18.5%，玄戒 Codec2 服务 17.6%。独立录屏 462 帧，视频区 175 次显著变化，未检出明显回跳。两项采样先后进行，不用这组录屏估算视频上屏帧率或对齐每秒 CPU。VA 取帧线程每轮尝试一次后以条件变量让出全局锁，此处没有改动，需优先区分批量回调之前的供包空档。

#### 2026-12-13 · 字节缓冲对照

只让 HEVC 绕过 Surface 输出分支，保留正式候选的防回跳写栅栏和 CPU 写前预约检查。原优酷配置先后启动两次 3840×2080 玄戒 HEVC 字节缓冲会话。两次都只提交了 9 个正常输入便停住，约 2.07 秒后才提交带 token 0 的排空输入，随后关闭 HEVC 会话，网站降到 1920×1040 玄戒 AVC。字节缓冲没有达到可用的 4K 稳态，不作为交付方案。已恢复正式候选的 Surface 路径。

#### 2026-12-13 · Binder 交付延迟排除

从同一优酷 4K 追踪中筛选玄戒服务进程 1691 到 ASL 宿主 24800、对应 Codec2 listener 节点的单向 Binder 事务，按 transaction ID 唯一配对。218 次发送均有接收记录，发送到接收中位数 0.0575 ms、最大 1.268 ms，和该窗口 Codec2 完成回调同为 218 次。最大的五个完成回调空档中，首个服务端同节点事务在空档开始后 257–278 ms 才发出。其后事务约隔 16 ms，接收仍不到 0.6 ms。证据将长停顿定位在 Binder 发送前，排除 Android 客户端 Binder 调度把数百毫秒耗掉。事务没有视频 token，不能把单个事务直接认定为后续某张 POC 的完成事件。

#### 2026-12-13 · 玄戒服务线程调度对照

在常规候选、同一优酷 SDR 4K 玄戒播放中采集 sched/freq/video/Binder，199 个 HEVC 完成回调。最长三段分别为 320.949、315.509、315.372 ms，均为 token N→N−7。最长段中，本次会话的三条 XRingCodec 工作线程和 VPU 缓冲线程各有 313–320 ms 处于非运行且非可运行态，每线程排队等 CPU 最长约 2.50 ms。其他两段每线程 CPU 等待也不超过 1.11 ms。长停顿期间这些线程主要在阻塞，CPU 调度饥饿解释不了现象。trace 未公开固件内部的任务及等待对象，当前仍不能区分固件依赖等待、服务的输出重排门控与生产端资源等待。

#### 2026-12-13 · 玄戒 HEVC 后处理对照

通过 MediaCodec 在设备实际枚举 c2.xring.hevc.decoder 的 vendor parameters，组件公开低延迟及 VPP 关闭开关。隔离构建设置 vendor.x.ext.vdec.vpp.disabled.value=1，CCodecConfig 确认值生效。相同原优酷 SDR 4K 仍走玄戒和 Mali NV12，8 秒追踪中 196 次入队、194 次取帧，最长取帧间隔 339.5 ms，最长放行间隔 340.5 ms。关闭玄戒的 VPP 功能没有消除长空档。试验源码已还原，常规防回跳候选已覆盖恢复。

#### 2026-12-13 · HEVC 重排延迟声明对照

隔离版仅将重建的 VPS/SPS 中无限制的最大延迟声明改为有限值，保留原参考帧及重排容量。优酷原 Chrome 配置仍实际启用 3840×2080 玄戒 HEVC，输出 NV12。8 秒内采到 188 个 Codec2 完成回调，最长空档 382.46 ms，其次 358.85、358.65 ms，均为 token N→N−7。有限延迟声明未解决周期性顿挫，未合入。现有记录定位到玄戒服务发送完成通知前，但未识别固件内部等待条件。下一步用相同访问单元与顺序独立喂给原生 MediaCodec，做匀速入队与浏览器实际入队节奏的对照，并控制输出缓冲归还时间。

#### 2026-12-13 · 原生投喂对照与正片入队对齐

独立原生 MediaCodec 使用同一份本地 3840×2080 HEVC B 帧夹具，在玄戒上直接渲染至 PRIVATE ImageReader，无 VA 或 GPU 合成；这不是优酷正片的压缩样本。匀速 25 fps、匀速 60 fps，以及重放优酷捕获的入队时间间隔均完整产出 36/36；另测立即、2 ms 和 12 ms 归还 ImageReader 缓冲。分析稳态时排除测试程序在最后入队后刻意等待 400 ms 再提交 EOS 的空档。25 fps 匀速轮最大前 EOS 输出间隔为 42.58 ms；重放浏览器节奏的前 EOS 输出间隔达 257.26 ms，对应输入空档 257.61 ms。

重新对齐优酷正片六个最长 N→N−7 回调空档（270–341 ms）。每个空档期间仍成功入队 4–6 包。恢复输出的 token 已入队 666–749 ms，距最新入队还有 40–80 ms，且该最新 token 比恢复输出的 token 大 13–15。本地夹具证明供包空档可以传递到输出，但正片空档并非简单的逐帧等下一包。两组结果不能区分正片独有的参考结构与玄戒内部输出等待；再现该因果链需要与正片相同的访问单元及提交顺序。
60 fps 匀速轮按相同的 EOS 界线筛选，缓冲保持 0、2、12 ms 时最长输出间隔分别为 19.23、20.74、20.49 ms。短夹具仅用于回放器校验，不能代表正片长跑。

#### 2026-12-13 · 4K 七 B 帧原生对照

用 libx265 生成 192 帧 3840×2080 8-bit HEVC（25 fps，固定七 B 帧、B-pyramid），原生玄戒 MediaCodec + PRIVATE ImageReader 对照 40 ms 匀速投喂和正片日志中记录的投喂间隔，两轮均完整产出 192/192，ImageReader 保持 2 ms 后归还。以最后一次输入前的输出为稳态范围。匀速轮 N→N−7 最大 40.63 ms，按正片时序投喂轮的同类最大 53.66 ms。正片 270–341 ms 的空档未在这一重排结构对照中复现，不能归因于七 B 帧层级结构本身。仍需辨别正片的实际访问单元、VA 重建的参数集和厂商解码行为。
两轮稳态各观察到 22 次 N→N−7。所有相邻输出的最大间隔分别是 67.00 和 285.68 ms；后者的长间隔出现在其他 token 转换上。

#### 2026-12-13 · 正片同访问单元原生回放

隔离包在 Chrome 正片会话内采集从 IDR 开始的 240 个送给玄戒的 HEVC 访问单元，采集期间保留防回跳栅栏。随后恢复常规 APK。独立原生 MediaCodec 将相同访问单元按相同解码顺序提交给 c2.xring.hevc.decoder，使用 PRIVATE ImageReader，缓冲采集后 2 ms 归还。无 VA、浏览器、Mali 转写或 Android 呈现参与原生回放。三种固定入队间隔均输出 240/240。按最后一次入队前的输出统计：

| 入队间隔 | 最大输出空档 | N→N−7 最大空档 |
| --- | ---: | ---: |
| 40 ms | 199.23 ms | 121.63 ms |
| 20 ms | 98.29 ms | 61.87 ms |
| 8 ms | 38.36 ms | 27.48 ms |

240 个包所带 VPS/SPS/PPS 各自逐字节相同。每包重复发送改成只在首个 IDR 发送后，40 ms 入队轮仍输出 240/240，两个最大空档分别为 199.27 ms 和 121.14 ms。由此排除重复参数集导致的重新配置。固定节拍原生回放仍复现以输入包数计的停顿，且长空档随投喂间隔变化，表明解码输出存在与输入推进相关的门控。该回放包含 VA 重建的参数集，因此仍无法区分重建语法与厂商解码器自身策略。临时正片包已从手机和开发机删除，保留时间统计。

#### 2026-12-13 · Chrome 长空档中的输入反压

隔离包给宿主解码入口的 DMA-BUF reservation 未就绪和 MediaCodec 无空闲输入槽两种重试分别加 ATrace。原 Chrome 配置播放同一优酷 SDR 4K，实际走 3840×2080 玄戒 HEVC + Mali NV12。10 秒匹配 240 次写栅栏设置、240 次 Codec2 入队及 240 次完成回调，两类重试均为零。写栅栏设置起点到实际入队的中位数 0.164 ms，最大 1.559 ms。最长六次 Codec2 回调空档为 303–364 ms，均为 N→N−7。每段最大供包空档比回调空档起点早约 17–19 ms 开始，重新入队后约 37–55 ms 出现首个恢复的回调。这一轮的差距出现在宿主收到提交请求之前，未观察到宿主输入槽或复用写栅栏把待提交的包拦住。需继续测 Guest vaEndPicture 入口与 RPC、同步和锁等待，以区分调用端未交包与 Guest 内滞留。探针未纳入正式包，已恢复保留防回跳的 APK。

#### 2026-12-13 · Guest VA 入口与宿主入队对齐

同一优酷 3840×2080 玄戒 HEVC 会话，在隔离驱动记录 vaEndPicture 入口、锁取得、RPC 开始及应答，并追踪 vaSyncSurface 路径。使用同 token 的 RPC 开始、应答约束两个时钟，偏移交集宽 0.435 ms。共匹配 244 次。vaEndPicture 入口到锁取得中位数 0.054 ms、最长 10.187 ms，持锁后至 RPC 开始中位数 0.012 ms、最长 0.120 ms，RPC 中位数 1.218 ms、最长 3.927 ms，无提交重试。六个最慢宿主入队间隔 267.57–284.15 ms，其中 266.46–283.05 ms 位于上次 RPC 应答和下次 vaEndPicture 入口之间。这一轮 Guest 的提交锁、语法重建和 RPC 未造成数百毫秒空档。已恢复保留防回跳的常规 APK。
这六段 Guest 提交间隔内也没有在途的 vaSyncSurface 路径调用。该结果排除本轮的 Guest 提交链阻塞，下一处观测点是 Chrome 解复用供包和 VA 解码任务的调用前等待。

#### 2026-12-13 · Chrome 供包空档的线程调度

用恢复后的常规 APK、原 Chrome 配置与同一优酷 4K 正片采集 sched/video/Binder，记录 192 次玄戒入队及 191 次完成回调。最长四次提交空档 273–285 ms 内，播放器进程的 Media 线程累计上 CPU 约 2.77–3.87 ms，VideoFrameCompositor 约 1.23–1.39 ms，VizCompositorThread 约 6.20–8.27 ms。四次恢复提交前约 2.2–2.6 ms 都看到同一个 Media 线程运行并伴随 VideoFrameCompositor 和 Chrome_ChildIOT 活动。这里的线程名和调度事件只能把观察点定位到媒体任务调度，不能识别 Chrome 正在等解复用数据、解码额度还是呈现反馈。原会话未开放 CDP，未为采集而切换配置。待用当前实例的浏览器原生媒体跟踪补齐任务名称与流事件。

#### 2026-12-13 · Chrome 内置媒体日志

从原 Chrome 实例的同一优酷播放器保存 Media Internals 日志，确认播放器使用 MSE ChunkDemuxer、平台 VaapiVideoDecoder、HEVC Main 3840×2080、未加密路径，Chrome 报告低延迟渲染。日志中视频缓冲状态仅有一次 DEMUXER_UNDERFLOW，从 HAVE_NOTHING 到恢复 HAVE_ENOUGH 的两个浏览器事件相差约 0.60 ms。此日志没有逐帧解复用、解码配额或帧归还事件，不能把这次状态切换绑定到任一次 Codec2 长空档，也没有显示与重复 270–340 ms 空档数量相当的 underflow 状态切换。当前实例的 chrome://tracing 页面只有加载与查看入口，未启动录制；临时开启的内部调试页已恢复为禁用。保留原正片标签和 Chrome 配置。

#### 2026-12-13 · 4K 画面与 GPU 写栅栏长跑基线

常规防回跳构建在一次原优酷 4K 播放中，于 token 1343 的写栅栏 vkQueueSubmit 返回 VK_ERROR_DEVICE_LOST，其后约 17 ms 同一 dev.asl:x11 进程的 mali-event-hand 线程因厂商库访问已销毁 mutex 而中止。栈只证明厂商线程终止与设备丢失相邻，无法判定 GPU 首次故障原因。用隔离 APK 给待发布栅栏记录年龄，同一正片稳定采到 907 条超过 450 ms 的年龄记录，最大 792 ms（token 890，提交至 903 时仍未放行）。探针轮运行超过 80 秒，未在同一进程复现设备丢失。约 0.8 秒的正常长尾不能直接等同此前独立夹具保持 6 秒触发的看门狗失败。

隔离运行的 11.95 秒 Android 录屏有 548 个录制帧，视频区域检测到 189 次显著图像变化，未检出 A-B-A 回跳候选。画面变化计数受阈值和录屏采样影响，不能当作物理上屏帧率或真实掉帧。SurfaceFlinger 层的实际呈现列重复同一个时间戳，这个采样亦未用于算物理呈现。并行 top 的 12 个有效样本，以单核为 100%，Chrome 51.17%，ASL 图形与桥 30.25%，MaliBridge 24.75%，KWin 14.58%，玄戒 Codec2 服务 19.33%，录屏进程 4.58%。该 CPU 样本包含录屏、探针和正在运行的 scrcpy，单列为测试条件。录屏已清理，恢复常规 APK。

#### 2026-12-13 · Chrome 4K NV12 缓冲直出条件

同一 Chrome 配置、原优酷 4K、玄戒 HEVC + Mali NV12。隔离探针按原因统计前 240 帧，全部已经保留原 VA DMA-BUF backing，未遇到布局、有效性或租约容量拒绝。对前 32 个 retained 帧独立核验源 AHardwareBuffer 的 gralloc 元数据，全部满足线性 NV12 导出条件。Chrome 在解码前已经导出并缓存 VA backing，替换为源缓冲 FD 不会改变既有导入，可能重新引入旧代画面。因此此路径仍需把当前代像素写进同一 backing，再解除预约栅栏。提高直出租约容量对此无效。最初的诊断版误关闭从 AHardwareBuffer 借用的 FD，导致 GPU 导入失败；该试验结果弃用，修正探针后再采集上述数据，未改正式源代码。已恢复常规 APK。

#### 2026-12-13 · 正片 HEVC 时间层核对

隔离包只计数同一优酷 3840×2080 玄戒 HEVC 的实际入队 NAL 头，不保存压缩内容。480 个访问单元累计有 480 个 VCL NAL，全部 nuh_temporal_id_plus1=1（TemporalId 0），类型为 232 个 TRAIL_N、243 个 TRAIL_R 和 5 个 IDR_W_RADL。重建 VPS/SPS 中 max_sub_layers_minus1=0 与本段实际切片相符。分层 B 帧的参考结构并不意味着码流声明了多个时间子层，不需要为本段修改该声明。保留现有防回跳写栅栏，已恢复常规 APK。

#### 2026-12-13 · DMA-BUF 栅栏真实信号与双设备隔离对照

用导出的 sync_file 的 SYNC_IOC_FILE_INFO 读取内核实际信号时间。以同 token 的 vkSignalSemaphore 调用前时刻为起点，统计优酷正片 3840×2080 HEVC 会话各 408 帧（token 72–479）。四队列单逻辑设备的中位/P95/P99/最大值为 11.42/211.05/524.09/596.66 ms，48 个栅栏超过 100 ms。例如同一队列的 token 968 与 972 几乎同时对外放行，两帧的 CPU 信号却相差约 279 ms，确认已解码像素可因旧提交等待滞留。

只在隔离宿主加一个独立 Vulkan 逻辑设备（各 4 队列），新任务优先给待完成任务较少的一侧。仍保留 DMA-BUF 预约栅栏，确认同一正片实际使用玄戒 HEVC 和 Mali NV12。双设备信号延迟为 2.26/19.62/30.84/123.92 ms，只有 1 个超过 100 ms。10 秒 ATrace 得到 241 入队和 238 完成，最长入队空档 116.17 ms、Codec2 回调 149.64 ms、VA 发布 148.18 ms。前面常规 APK 见过 270–364 ms 回调空档。对照使用同一正片而非相同起止 PTS，因此这是能力和链路证据，仍需同起点交叉重复。

隔离包录屏 11.99 秒、730 个录制帧、243 次显著视频区域变化，0 个 A-B-A 候选。之前隔离基线为 11.95 秒 189 次变化，内容时间和录制帧数不同，只用于检查回跳。仍需取得物理呈现、真实掉帧、无探针 CPU 和资源回收结果，检查两个设备的开销和多会话，隔离包尚未合入。

#### 2026-12-13 · 按需扩展解码就绪栅栏队列

将隔离对照整理为解码桥共用实现。主设备待完成任务达到其队列数才尝试建立第二个 Vulkan 逻辑设备，失败则继续用主设备；会话关闭先释放两边栅栏再销毁设备。无逐帧诊断日志的候选 APK 编译并装机，同一原版 Chrome 优酷正片仍走 3840×2080 玄戒 HEVC 和 Mali NV12。12 秒 ATrace 观察到 287 次入队、288 次 Codec2 完成与发布，最长入队/完成/发布空档为 117.67/167.19/160.27 ms（追踪边界可含上一窗口输入的输出）。完成空档仍有 28 次超过 100 ms，顿挫未完全消失。同期 top 12 个有效样本以单核为 100%：Chrome 80.08%、ASL 图形与桥 30.83%、MaliBridge 34.00%、KWin 19.50%、Codec2 17.92%。与旧轮只是同正片，未匹配起始 PTS，不能把 Chrome CPU 差值认定为回归。

独立真机探针对同一解码栅栏实现连续创建、销毁 12 次，每轮挂载 8 个 DMA-BUF 栅栏。第 5 项先交付时第 1 项仍未就绪，销毁时剩余各项均解除等待，进程每轮回到 9 个 FD。候选仍为隔离 APK，正式 APK 内二进制未更新，物理呈现、同起点掉帧及 Chrome CPU 对照未通过验收。

#### 2026-12-13 · 浏览器回调与 Android 呈现口径

双设备候选在原优酷播放实例通过 DevTools 取得一段连续的 requestVideoFrameCallback 记录，首尾媒体时间 1700.791667–1712.791667 秒，浏览器 presentedFrames 7121–7405，共收到 284 次回调，首尾单调时间跨度 12.0072 秒，最大回调间隔 95.20 ms。这是 Chrome 视频帧提交统计，未匹配单设备同起点，getVideoPlaybackQuality 属性未正常序列化，这一轮不报告掉帧。已关闭 DevTools 并恢复桌面前台。另采一段 14 秒 SurfaceFlinger FrameTimeline，解析得到 837 个唯一的显示 token，但该 trace 没有标注 ASL 桌面 SurfaceView 的 layer 条目，不能把显示 token 分配到视频帧或算真正的视频上屏帧率。后续对照应以可验证的视频帧标识对齐物理呈现，不能拿面板刷新计数替代。

#### 2026-12-13 · 同一进度条位置的单设备和双设备对照

从同一原版 Chrome 标签的同一进度条坐标跳到约 26:35，刷新原标签并自动续播，固定等 5 秒再开始采样。直接 seek 轮曾降到 1920×1040 AVC，该轮弃用。刷新后两版均由宿主日志确认 3840×2080 玄戒 HEVC 和 Mali NV12。进度条坐标和等待时间一致；网站续播点可能有秒级差异，未声称逐 PTS 完全对齐。

| 12 秒追踪或同期 CPU | 单设备 | 双设备候选 |
| --- | ---: | ---: |
| 入队 / 完成 / VA 发布 | 293 / 293 / 293 | 292 / 291 / 291 |
| 最长入队空档 | 326.36 ms | 123.48 ms |
| 最长 Codec2 完成空档 | 381.76 ms | 206.29 ms |
| 最长 VA 发布空档 | 383.60 ms | 183.93 ms |
| VA 发布空档超过 100 ms | 22 | 28 |
| Chrome CPU | 80.42% | 92.75% |
| ASL 图形和解码桥 CPU | 30.17% | 29.42% |
| MaliBridge CPU | 27.08% | 39.42% |
| KWin CPU | 15.67% | 21.33% |
| 玄戒 Codec2 服务 CPU | 16.42% | 19.00% |

单核为 100%。另以同一 seek 和刷新操作录制两段约 11.98 秒的 Android 画面，固定视频中部 ROI。单设备 540 个录制帧、185 次显著视频区域变化，双设备 712 个录制帧、232 次变化。两段都没有检出 A-B-A 回跳候选。CPU 与录屏为分开运行，不能据此计算每帧 CPU。最长停顿缩短，同时较短的停顿与 Chrome/MaliBridge CPU 上升仍需处理。物理呈现、浏览器真实掉帧计数尚未验收。录屏已清理，平板留在无逐帧探针的双设备候选。

#### 2026-12-13 · 第三组写栅栏队列对照

隔离版只有已建队列的待处理量达到总队列数才创建下一设备，最多三台逻辑设备、12 条队列。用同一约 26:35 的进度条位置、刷新与 5 秒稳态等待，宿主确认 3840×2080 玄戒 HEVC + Mali NV12 且第三组确实创建。12 秒内入队/完成/发布为 291/287/287，最长 116.22/167.43/162.17 ms，VA 发布空档超过 100 ms 有 31 次。前一双设备轮相应最长为 123.48/206.29/183.93 ms，发布超 100 ms 有 28 次。第三组缩短了单个最差空档，但本轮较短停顿更多，未证明整体更流畅。

同条件 12 个 CPU 样本以单核 100% 计，Chrome 88.17%，ASL 30.75%，MaliBridge 39.33%，KWin 21.25%，Codec2 19.33%。双设备轮 MaliBridge 39.42%，第三组未降低相关占用。三设备会话运行中快照 ASL 400 个 FD、PSS 641113 KiB；不同会话取样不能直接用来判定资源差值或泄露。第三组隔离改动未合入，平板已恢复无逐帧探针的双设备候选。残余停顿需从双设备的 Codec2 输出和浏览器提交/实际呈现继续对齐，不能用扩大队列数代替验收。

#### 2026-12-13 · 4K 视频缓冲与交换链 ID 同屏校验

在双设备隔离宿主用 Vulkan 在 NV12 转写后、写栅栏放行前给正片写 token 标记，合成端继续用已验证的交换链 ID 标记。宿主确认 3840×2080 玄戒 HEVC 和 Mali NV12。Android 录屏 701 帧全部识别两种标记，697 个交换链 ID 的同 ID 重复样本没有视频 token 冲突。约 11.95 秒观测到 287 个不同视频 token，已退场 token 未重新出现；以虚拟录屏时间戳计，最长视频缓冲不更新 92.0 ms，最低完整 5 秒窗口约 23.6 次更新/秒。这个计数是虚拟录屏采得的内容更新下界，不计算源片精确丢帧，也不当作物理呈现。

同一进程日志的 50123 个交换链呈现记录全部返回同一 actualPresentTime（547103040565184 ns）。系统报告屏幕 ON，桌面在物理 display 0，同时有 scrcpy 虚拟显示。即使画面标记能对齐，也不能用重复时间戳通过物理呈现验收。正式资源和校验清单保留，隔离标记版已替换回无标记双设备候选，临时录屏和像素切片已删除。

#### 2026-12-13 · 物理呈现时间戳的跨图层核对

保持原 scrcpy 连接，用其屏幕开启快捷键请求亮屏，系统报告内置显示状态为 ON，ASL 桌面仍位于 display 0。重新打开同一优酷正片，宿主确认 3840×2080 玄戒 HEVC 和 Mali NV12。SurfaceFlinger 对新建的 ASL BLAST 图层三次采样中，每次有 127–128 条有效行，但实际呈现列仍全为 547103040565184 ns。另取 ASL 的 126 条记录有 126 个不同 ready 时间，Android 系统状态栏的两条不同 ready 记录也返回该同一 present 时间。Vulkan actualPresentTime 与 SurfaceFlinger 的跨图层证据一致，重复时间戳并非视频标记、ASL 层选择或 Vulkan 交换链编号解码错误。系统报告 PresentFences=true，仍缺少可用的物理呈现时间源，不能用 ready 或浏览器回调替代。当前仍为无标记的双设备候选，保留原 Chrome 配置和页面。

#### 2026-12-13 · 显示调用、栅栏与视频空档并行追踪

通过 scrcpy 发送熄屏再亮屏快捷键后，ASL BLAST 图层仍返回 127 条同值 actualPresentTime，未恢复物理呈现时间。保持双设备候选、原优酷 4K 会话，6 秒 gfx/video/hal/sync 同步追踪记录到 367 次物理 display 0 的 presentFrameAndReleaseLayers 调用和 368 次 addPresentFence。内核信号记录只有 Mali、stub 和 dma_fence_array，未观察到可按帧关联的物理面板完成栅栏。不能将 present 调用起点或返回时间视为上屏。

同期 144 次视频发布、364 次 ASL QueuePresentKHR。桌面提交中位间隔 16.64 ms、最长 33.70 ms；视频发布中位间隔 34.25 ms、最长 151.07 ms。最长五段视频空档 131–151 ms 内仍各提交 7–14 次桌面画面，桌面合成线程没有随着视频断档停住。剩余顿挫应继续查视频交付和浏览器视频层选择，不能靠提高桌面刷新率解决。仍保持当前浏览器数据、原正片和无标记候选。

#### 2026-12-13 · 双设备候选的残余帧序与 VA 像素回归

同起点用户操作对照中，单设备 N→N−7 的 33 段回调间隔中位数 112.54 ms、最大 381.76 ms，双设备对应 34 段的中位数 109.31 ms、最大 157.51 ms。两组的主体停顿仍约 110 ms，双设备主要消除了这一重排边界的最长尾部。另一次双设备稳态 32 段中位数 115.03 ms、最大 151.52 ms。对双设备另外两次稳态追踪各按 token 配对，Codec2 回调至 VA 发布中位数 5.62–5.71 ms，最大 19.22–28.85 ms。剩余的大部分时间位于 Codec2 输出通知之前，不能靠合成提交节拍或减少回包后几毫秒消除。

在平板用无标记双设备候选的宿主和已安装系统 FFmpeg 跑 VA 回归，H.264 8/10 位各 60/120/53、HEVC 8/10 位各 48/96/41、VP9 8/10 位各 120/240/113、VVC Main10 60/120/53（单轮/循环/seek），共 21 个用例的像素校验和与 PTS 全部等同软解。系统 FFmpeg 的 AV1 8/10 位六个用例仍在 VA 切片上传返回 23，和单设备既有失败一致。本轮未跑完整 OBU 版 FFmpeg。FFmpeg 读回不代表缓存 backing 的 GPU 消费，不能替代 Chrome 物理呈现与实际掉帧验收。

#### 2026-12-13 · 已完成 Vulkan 栅栏对象的复用对照

隔离候选按设备缓存已经完成的 timeline semaphore、导出 binary semaphore 和提交 fence，复用时递增 timeline 值并重置 fence。仅在同步 FD 成功导出并导入、旧提交完成后归缓存。原生同一池 12 轮每轮 8 帧逆序放行检查通过，新一代仍保持未就绪直到对应 release，FD 稳定 23。使用同一优酷正片、同一进度条和刷新流程，确认 3840×2080 玄戒 HEVC + Mali NV12。相比之前的双设备，栅栏建立中位值从 0.166 降到 0.152 ms、P95 从 0.351 降到 0.305 ms；最长 VA 发布空档 183.93→187.94 ms，超过 100 ms 的空档 28→29，ASL 图形与桥 CPU 29.42→30.08%。Chrome 92.75→90.00%、MaliBridge 39.42→38.75%（单核为 100%）。单轮未证明稳定收益，未增加生命周期复杂性到正式代码。平板已经恢复无标记、无栅栏对象复用的双设备候选。

#### 2026-12-13 · 同一优酷片段的 Chrome 掉帧计数

在同一原版 Chrome 配置和相同侧栏 DevTools 视口，读取 HTMLVideoElement.getVideoPlaybackQuality() 的累计计数差。两端采样均为 3840 宽，宿主均确认 3840×2080 玄戒 HEVC + Mali NV12。双设备有效窗媒体时间 1862.040811–1873.015384 秒，墙钟约 10.91 秒，total 3097→3360，dropped 41→45，差为 263 总帧、4 掉帧（1.52%，非掉帧计数约 23.74/s）。单设备有效窗 1862.287580–1873.288793 秒，墙钟约 10.96 秒，total 1860→2126，dropped 81→103，差为 266 总帧、22 掉帧（8.27%，非掉帧计数约 22.26/s）。媒体起点差约 0.25 秒。单设备另一短窗 1838.307803–1849.378681 秒为 271 总帧、16 掉帧。以上是浏览器自己的计数，仍不用于认定物理面板帧率。采样期间未并行获取可比 CPU，已有 CPU 对照在无 DevTools 的独立运行中。关闭 DevTools，平板已恢复无标记的双设备候选。

#### 2026-12-13 · 按单条队列积压调度的对照

隔离版先回收已结束的提交，再比较两个 Vulkan 逻辑设备内积压最小的单条队列，优先空闲队列；仅当主设备没有空闲队列才创建第二个设备。用原 Chrome 配置在同一优酷正片、约 26:35 进度条和刷新流程复测，确认 3840×2080 玄戒 HEVC + Mali NV12。12 秒有 290 入队、291 回调和 291 发布。相比现有双设备候选，最长 VA 发布间隔 183.93→193.67 ms，超过 100 ms 的发布间隔 28→27 次；Chrome CPU 92.75→94.83%，ASL 图形和桥 29.42→30.33%，MaliBridge 39.42→39.17%（12 个样本、单核为 100%）。这轮未证实单条队列选择能缓解残余顿挫，暂未纳入候选源代码，平板恢复原无标记双设备候选。

#### 2026-12-13 · 候选构建与栅栏回归复现

将真机 DMA-BUF 独立放行和释放检查保存在 dependencies/runtime/codec/tests/decode_readiness_pool_probe.cpp。NDK 29.0.14206865 用 aarch64-linux-android35-clang++ 编译该文件（-std=c++17 -O2 -static-libstdc++ -I dependencies/runtime/codec -landroid -llog -lvulkan），在平板直接运行。12 轮均验证后一个设备可先放行、首个旧栅栏仍保持等待、析构后所有栅栏放行、FD 每轮回到 9。用同 NDK 重新从当前源码编译宿主桥，和双方掉帧对照时的隔离 APK 内 libaslcodec.so 逐字节相同，SHA-256 为 55d1e56dd5a83cee88e2786a213f88565370e81a76d99ed4e72ab204e85001fe。正式 APK 资产尚未替换，物理呈现和持续短顿挫验收仍待解决。

#### 2026-12-13 · 无标记候选 60 秒长跑

原优酷正片在无标记双设备候选用玄戒 3840×2080 HEVC 和 Mali NV12 连续播放。约 60 秒 ATrace 记录提交 1440、Codec2 完成 1440、VA 发布 1439（追踪窗口边界不同）。最长空档分别 134.17、215.22、197.78 ms，VA 发布超 100 ms 有 151 次。60 个有效 CPU 采样以单核 100% 计，Chrome 68.42%，ASL 图形/桥 31.32%，MaliBridge 37.52%，KWin 20.82%，玄戒 Codec2 18.67%。同一 ASL 进程在采样首尾存活，FD 395→396；此单次快照不用于证明无泄漏，采样未见设备丢失或交付失败。在同一运行另取 29.98 秒录屏，1857 个录制帧、557 次明显画面变化、0 个回跳候选。录屏是独立窗口，CPU 与其不并行，不以变化次数换算物理上屏帧率。

另采 Perfetto 尝试标准 DRM vblank 及 atomic commit 事件，四个请求均产生 ftrace_setup_errors，trace 中有 285 个 SurfaceFlinger presentFrameAndReleaseLayers 调用，但没有 DRM 事件。因此该路径无法提供本机的物理呈现时间。视频短顿挫仍可在无标记候选中复现。

#### 2026-12-13 · 常规 Debug 构建纳入已验证的双设备解码桥

将从当前候选源码可重复构建的 libaslcodec.so 同步到常规 APK 资产，使用 Gradle assembleDebug --offline 完整构建并运行普通合成器校验。包内和覆盖安装后宿主库的 SHA-256 均为 55d1e56dd5a83cee88e2786a213f88565370e81a76d99ed4e72ab204e85001fe，VA 资产保留 d7e526c 的实现。装机从正式图标打开原版 Chrome，恢复原优酷标签，确认 3840×2080 玄戒 HEVC 与 Mali NV12 实际工作。15 秒录屏有 988 个录制帧、346 次明显视频区域变化，回跳检查为 0，测试结束后同一图形进程继续运行。未发布版本。此集成只交付已验证的缓解措施，剩余的解码停顿及物理呈现指标仍在任务范围内。

#### 2026-12-13 · 4K 播放验收与后续事项

用户在平板观察后确认肉眼已几乎看不到顿挫，同意以此作为本轮验收并将残余问题留待后续。交付以常规构建中的双设备写栅栏修复为准，保留 d7e526c 的防回跳保护。记录仍保留约 100 ms 级别的解码交付空档及系统重复返回的物理呈现时间戳。浏览器掉帧、录屏内容更新、CPU 和物理呈现分别按各自口径记录。线性 NV12 的 GPU 直接复制仅在隔离包验证到路径启动，首版因 command buffer 初始化不全退出，修正后成功交付首帧，尚未完成逐像素与性能验收，未并入；平板已恢复常规构建。
用户反馈到达时平板正在运行线性复制隔离包。该包 12 秒内实际复制并发布 287 帧，最大 VA 发布空档 187.41 ms；常规双设备包曾在近似同进度对照记录 183.93 ms。两者未证实线性复制额外缓解顿挫。反馈后恢复的常规包 SHA-256 已现场核对，用户肉眼反馈与此前常规包自动和浏览器指标分别保留。

## 2026-12-13 Blender 5.0.1 on isolated KDE

- On the Mali-G2-Ultra tablet, MaliBridge and Manet both expose Vulkan vertexPipelineStoresAndAtomics=false. Zink consequently exposes GL_MAX_VERTEX_SHADER_STORAGE_BLOCKS=0. Blender's OpenGL shader needs 7 blocks, so the default desktop launch exits. Keep capability reporting accurate.
- With the candidate early readlink fix, starting the unchanged executable directly with --factory-startup --gpu-backend vulkan --debug-gpu opened the 3D viewport and displayed the default cube. The previous failed diagnostic launch printed an invalid UTF-8 argument error. An unchanged desktop launcher still uses the default OpenGL path.
- The same 512x512 EEVEE scene rendered offline via Vulkan on Mali in 3.916 s, with 20% process CPU (one core = 100%) and 262.6 MiB peak RSS in that run. The default launcher has not passed acceptance, so the candidate remains isolated.

### Mali-G2 PanVK hardware probe

The tablet reports kbase CSF 1.39. The ARM64 Linux headless build of [G2 PanVK at 6c81aa8](https://github.com/freefrank/mali-g2-panvk/tree/6c81aa8c8fc631467591caa1a2d6467f1acb86a2) enumerated Mali-G2-Ultra-NX MC16 from the isolated KDE session. The upstream draw and readback probe returned 256/256 correct pixels and VERTEX_STORE_ATOMIC_PASS with mask 0x7 and values 7,8,11. The Lavapipe control returned the same expected data. This test covers vertex stores and atomics with GPU completion and CPU readback. Desktop presentation and Blender qualification are pending.

The WSI candidate was built using the missing Mesa loader sources and platform headers from mesa-mirror commit cad5ef5553b83009f6e5c805011b653bd72a46db. Both Wayland and XCB vkcube selected PanVK Mali but exited 134 after kbase queue-group exception 0x88. The Wayland attempt visibly corrupted desktop composition until restarting the isolated ASL session. The same 90-frame XCB test with MESA_VK_WSI_DEBUG=sw selected PanVK Mali and exited 0. That control changes the presentation path and does not qualify the normal DMA-BUF path.

With the WSI candidate, default XCB and XCB forced-linear failed with exception 0x88. Passing vkcube --use_staging alone completed 30 frames on both XCB and Wayland while selecting the Mali PanVK device. This vkcube flag changes the sampled texture upload from a directly mapped linear image to a staging upload into an optimal image. It does not select a different swapchain. The contrast points to direct linear texture use, rather than establishing a DMA-BUF presentation defect. The existing Zink build segfaulted in glxinfo with the candidate ICD, and the Blender Vulkan EEVEE run hit EGL_BAD_MATCH in context setup. These are separate qualification failures. No candidate driver is enabled for production.

Follow-up: on the original candidate, PANVK_DEBUG=sync did not prevent exception 0x88 in XCB, while independent no_crc and no_wb_mmap runs exited zero. A compiled experiment disabled transaction-elimination CRC only on G2 kbase swapchain images. Default XCB vkcube ran to exit 0 with that experiment, but Wayland still exited 134. With the broader no_crc switch, Wayland displayed a dark cube with incorrect transparency during the run. Exit status alone is insufficient for presentation qualification. GDB reproduced the Zink SIGSEGV but could not unwind a useful backtrace.

The Zink glxinfo fault was symbolized in the candidate ICD at wsi_x11_get_connection (ELF offset 0x521798). A candidate fix handles missing Present and XFixes version replies before dereferencing them. With that guard, glxinfo reported swapchain VK_ERROR_INITIALIZATION_FAILED and X11 BadLength for GLXCreateContext instead of SIGSEGV. X11 CPU presentation did not remove the GLX failure. Unmodified Blender's default Wayland launch separately created an xdg-toplevel but encountered EGL_BAD_MATCH and destroyed the surface. Both paths remain unqualified.

A surfaceless EGL probe removed X11, Wayland and swapchains from context creation. With the baseline Mali ICD it created OpenGL 4.6 core and reported zero vertex SSBOs. With G2 PanVK plus existing Zink 26.3.1 it created an OpenGL 2.1 context and reported 16 vertex SSBOs, but requests from 3.0 through 4.6 returned EGL_BAD_MATCH at eglCreateContext. G2 PanVK gates VK_EXT_transform_feedback and its feature off on arch 15 and Zink derives stream-output support from that extension. Mesa requires transform feedback for GL 3.0, so at least one independent capability is missing. JimVulkan/mali-panvk at 58f2c55 implements transform feedback, but its target architecture list stops at v14. Porting and validating it on G2 is separate from the WSI work.

Native Android GLES control on the same tablet used a 16x16 pbuffer and reported Mali-G2-Ultra-NX MC16, GLES 3.2, four transform feedback attributes and zero vertex SSBOs. A vertex shader with a single SSBO atomic compiled but program linking rejected it because one storage block exceeds the limit of zero. The existing VirGL server uses the system EGL/GLES stack, so forwarding that stack alone cannot supply this shader capability. The pinned JimVulkan reference includes actual CSF transform-feedback command handling, but G2 PanVK has these entry points only in the JM files. The CSF implementation must travel with its shader lowering, device state and query handling when bringing it to v15.

The isolated Vulkan transform feedback regression probe builds from G2 PanVK 6c81aa8 using the patch and vertex shader under dependencies/runtime/gpu/diagnostics. It requests VK_EXT_transform_feedback, draws a triangle, waits on the GPU fence and compares the three captured words with 7,8,11. On the tablet Lavapipe passed both the 256-pixel check and captured output. Current G2 PanVK rejected device creation with VK_ERROR_EXTENSION_NOT_PRESENT. A dry run of JimVulkan commit 6dc24ce against G2 failed in the CSF draw/dispatch, shader, device and kbase code. That changeset mixes multiple features across 62 Panfrost files, so it cannot be imported as a single transform feedback patch.

A three-way trial against the parent of JimVulkan 6dc24ce replayed 36 non-JM Vulkan/libpan files cleanly and found 15 conflict regions in nine files. The scratch merge is asl-g2-xfb-merge-siS0xG. In particular the draw conflicts intersect G2 BDA constant promotion and IDVS varying setup. The merged draw_helper.cl and draw_helper.h compiled on the tablet into v15 SPIR-V and the generated libpan shader target. Generated symbols include XFB scan, copy and counter kernels. The trial restored those two source files after compilation and did not link or expose the extension. Device state, draw submission, shader lowering and query integration still need to be reconciled before the readback test can run on Mali.

The staged CSF integration now compiles the v15 objects and links a separate experimental ICD, libvulkan_panfrost-xfb-unqualified.so. The build repaired shared JM call sites without importing the reference kbase queue ABI. It restored the prior source and ICD after linking. On G2 the linked candidate passed the ordinary triangle and vertex SSBO atomic readback (256/256 pixels, mask 0x7, values 7,8,11). The transform feedback probe reached drawing and GPU completion but produced 0/256 correct pixels and captured 0,0,0. Surfaceless Zink reported OpenGL 4.2 and 16 vertex SSBOs with the experimental ICD, but EGL rejected OpenGL 4.3 and above. Its advertised transform-feedback capability is therefore unqualified and the ICD is candidate-only.

An isolated GPU-side XFB scan probe was compiled and run on G2. Its marker 0x58464231 was written after the pre-raster pass. Scan saw one emitted primitive and capacity for one, with three vertices per primitive and one captured dword per record. The first index was 0 and the first staging value was 0, where the test shader emits 7. Final XFB values were 0,0,0 and the triangle had 0/256 matching pixels. The first observed data mismatch is already in the staging record when scan reads it. This rules out a missing scan dispatch or exhausted XFB buffer in this test and gives the next probe boundary between vertex records and the pass-through shader. The trace build and scratch sources stay in the isolation environment.

The extended G2 trace captured input and output position alongside XFB staging. The first vertex input position was 00000000,00000000,00000000,00000000 instead of (-1,-1,0,1); its input user value was 0 instead of 7, and the pass-through output position was also all zero. The GPU scan still reported one emitted triangle. Disabling host write-back mappings alone produced the same result. This places the first observed failure at production or visibility of the vertex records, before the pass-through shader consumes them. The ordinary IDVS draw control previously passed, so the next distinct route is the non-IDVS vertex shader dispatched by vt_run_compute.

Sentinel and cache-flush comparison on G2: the first position and varying records retained their initialized A5 and B6 patterns even with explicit L2/LSC clean and invalidate after dispatch. A separate diagnostic configured the non-IDVS vertex shader descriptor as COMPUTE and supplied the v15 compute register allocation in the dispatch pointer. With this setting and the explicit flush disabled, Vulkan readback passed 256/256 pixels and XFB captured 7,8,11. The position record was (-1,-1,0,1) at both trace points. This qualifies the direct triangle probe only. GL 4.3, presentation and the Blender workload remain to be validated.

With the experimental compute shader descriptor fix enabled, the EGL extension probe found ARB_compute_shader to be the only missing extension in Mesa's GL 4.3 checklist. The vertex uniform block limit was 15. PanVK reports maxComputeWorkGroupInvocations=256 and workgroup dimensions 256/256/256, sourced from kbase properties. The production Mali Vulkan ICD reports 1024 on the same device, confirmed independently by Android cmd gpu vkjson. Mesa requires at least 1024 threads per compute block to enable ARB_compute_shader. A hardware readback test at 1024 with workgroup barriers and shared memory is needed before changing capability reporting.

The G2 compute probe exercised 256 and 1024 threads in one workgroup using shared memory, a barrier, and reversed-lane readback. PanVK matched every word in both sizes, as did Lavapipe. With the experimental 1024 invocation limit enabled, the isolated PanVK/Zink candidate created a surfaceless OpenGL 4.6 context and exposed 16 vertex SSBOs. The unchanged Blender 5.0.1 executable, started with that ICD and its default OpenGL backend, displayed the first-run UI in KDE. This used a diagnostic shell launch with candidate environment variables. The normal desktop launcher, scene rendering, and the broader workgroup limit and graphics regression gates remain pending.

The first OpenGL EEVEE trial saved a PNG but logged a geometry shader compilation error: the imported CSF feature was enabled while the v15 geometry limits still reported zero. A second isolated build used the reference implementation's geometry limit table. The unchanged Blender 5.0.1 completed the same 512x512 EEVEE scene in 9.194 s, 132.4% process CPU, and 2578.8 MiB peak RSS. This run had zero ERROR matches in Blender's render log. FFmpeg measured output luma min 60, mean 71.0413, max 163, confirming nonblack image content. This has not yet been compared to the Vulkan reference image, and the geometry limits require broader validation before release.

Before end-to-end qualification, the same 512x512 scene was rendered again with the isolated KDE's baseline MaliBridge Vulkan environment. It wrote a nearly black image, even though Blender reported Mali and no render failure at the command level. The GPU metrics for that run were 3.937 s, CPU 22.4%, and peak RSS 268.0 MiB, with 11.605 dB RGB PSNR against the candidate OpenGL image. A separate llvmpipe OpenGL reference showed 52.339 dB against the candidate (19.001 s, CPU 383.4%, peak RSS 1763.1 MiB). Visual inspection confirmed the candidate OpenGL image contains the lit cube. These results reject using the baseline Vulkan image as ground truth and leave the Vulkan rendering discrepancy open.

The isolated KDE shell was restarted with the candidate ICD environment. Its process environment contained VK_DRIVER_FILES, and the stock Blender entry was visible in the application menu. Selecting the entry produced no visible window or surviving Blender process in the 13-second check. The desktop and Konsole remained visible. The stock entry uses Exec=blender %f, so this test did not establish that it resolved to the same Blender 5.0.1 executable used in the shell trial. The user systemd bus was unavailable for launch diagnostics. Normal launcher qualification and production enrollment remain open.

The previous launcher test used a malformed diagnostic script: a grep command and exec plasmashell were concatenated, so the replacement shell did not run. After fixing the script in Android user 11 and verifying the replacement shell's ICD environment, the unmodified KDE Blender icon opened Blender 5.0.1 and displayed the 3D viewport. F12 rendered the startup scene in 7.31 s and displayed the lit cube in the render window. The live process was /usr/bin/blender and mapped libvulkan_panfrost-xfb-unqualified.so from the isolated candidate directory. Its VmHWM was 3101964 KiB (2.96 GiB). This interactive run used the startup scene's own render settings and is separate from the controlled 512x512 timing above. Default PanVK/Vulkan WSI and general stability remain release gates.

Retest with the same PanVK ICD used by the successful interactive Blender run: both 90-frame native Wayland vkcube variants selected Mali-G2-Ultra-NX MC16 and exited 134. The direct texture variant reported kbase queue-group fault 0x88. The staging variant instead logged a sync-file import failure (EINVAL). A black cube appeared and the isolated desktop retained its last rendered window after the process exited. Restarting only the isolated ASL session restored KDE and allowed log collection. Staging changes the observed failure, but neither variant qualifies default Vulkan WSI. The staging error gives a separate synchronization boundary to inspect.

The kbase sync provider returns -1 for a completed semaphore export. Mesa WSI passed that value into DMA_BUF_IOCTL_IMPORT_SYNC_FILE on present, where the kernel requires a real file descriptor. The isolated patch panvk-wsi-signaled-fence.patch handles this completed case before the ioctl and leaves live fence import and its errors intact. The baseline WSI branch rebuilt successfully on the tablet with the patch. Its 90-frame Wayland staging run logged kbase fault 0x88 and exit 134, with no EINVAL diagnostic. This build is separate from the Blender XFB ICD. The remaining GPU fault still disqualifies Vulkan WSI and the test does not prove a passing frame.

Linux Panthor and Arm kbase name exception 0x88 GPU_SHAREABILITY_FAULT. In the fence-fixed isolated build, setting DMA-BUF imports to memory group 10 still failed the 90-frame Wayland staging run with 0x88. Clearing COHERENT_LOCAL on ordinary read-write BO allocations allowed the separate 90-frame staging run to exit zero. The batch included a black-cube frame, which could not be assigned to the successful staging run, so its visual result remains unverified. Clearing the same flag without staging reproduced 0x88 and exit 134 in the 900-frame trial, and the desktop briefly showed black with stale panel pixels. Restarting the isolated session restored the desktop. The flag is an experimental control and is not a production workaround. Separate the locally allocated texture and its CPU mapping from the exportable render target in the next GPU pixel-readback test.

The offscreen texture-memory probe (panvk-texture-memory-probe.patch against G2 PanVK tools/vulkan_draw.c) verified 256/256 pixels from both a staging upload and a directly mapped linear texture on Mali-G2 and Lavapipe. A staged run also passed 90/90 frames on both. The linear probe uses one frame to avoid replaying the PREINITIALIZED layout and to match its one CPU upload. On Mali, even an exportable linear DMA-BUF render target passed 256/256 pixels for both texture sources with the file descriptor successfully exported before rendering. Lavapipe did not allocate that exportable target. These pass results cover internal GPU sampling, rendering and transfer readback, without giving the DMA-BUF to another context. The next discriminating test is cross-context import, reservation fence and pixel readback for the exported target, which brings the test closer to Wayland without conflating it with texture upload.

Cross-context follow-up: the expanded probe releases the linear render target to external ownership, waits for the producer fence, round-trips a completed reservation sync-file FD through DMA_BUF_IOCTL_EXPORT_SYNC_FILE and DMA_BUF_IOCTL_IMPORT_SYNC_FILE, then imports the image into a second VkDevice and copies it for CPU comparison. Both texture upload methods passed 256/256 pixels on Mali-G2 under the fence-fixed WSI ICD, with the reservation FD polling readable. This uses two Vulkan device contexts and a completed fence. The KWin consumer, pending producer fence, and repeated acquire/release remain distinct from this passing control.

A diagnostic WSI build waits up to five seconds on the submitted image fence before exporting the presentation semaphore or calling queue_present. On Mali-G2, the 90-frame direct-upload Wayland vkcube still reported 0x88 and exit 134. The staging control exited zero at 90 frames, but a separate 600-frame staging invocation showed a black cube and black regions in the KDE output during capture, so visual qualification failed. Waiting on the producer fence alone is insufficient. This diagnostic uses the baseline WSI ICD plus the signaled-fence fix and does not change the release configuration.

Wayland protocol traces from the fence-wait build showed that both normal and forced-linear swapchains sent XR30, modifier 0, plane 0, offset 0 and stride 2560 for the 640x360 window. In this 60-frame staging comparison the normal run faulted after 12 buffer releases, while forced-linear exited zero with 56 releases; the compositor-facing layout was identical. A separate test build filtered the advertised Wayland surface formats to BGRA8, producing XR24 with the same plane layout. In its paired 60-frame staging comparison, XR30 faulted after 10 releases and XR24 exited zero with 56 releases. A standalone 600-frame XR24 staging invocation still displayed a black cube and black regions outside the window. The 8-bit filter and forced-linear experiments do not qualify the desktop. The logged releases are protocol events, not presentation counts.

The native Wayland SHM control kept Mali-G2 rendering and used wl_shm_pool.create_buffer (640x360, stride 2560) to deliver the result. The 600-frame PanVK staging run exited zero and showed a black cube; the same vkcube and SHM transport with Lavapipe exited zero and displayed the textured LunarG cube. A separate PanVK diagnostic build dumped frame 16 from the SHM mapping immediately after the WSI copy and before attaching it to the surface. Its 921600 bytes contained only gray background (194978 pixels) and black (35422 pixels). With direct texture upload the pre-attach dump was also gray and black (194161 and 36239 pixels) and the process exited zero. This independently locates missing texture color upstream of KWin for the SHM case, while the 0x88/desktop black blocks in the DMA-BUF case remain separate. The small 2x2 texture probe cannot reproduce the missing vkcube color; the next producer-side comparison should match vkcube sampling and pipeline state and distinguish wrong render output from the GPU-to-host WSI blit.

Compared two producer pipeline properties from vkcube with a GPU readback control: VK_FORMAT_R8G8B8A8_SRGB sampling, and a descriptor set with an active vertex UBO at binding 0 plus the fragment combined sampler at binding 1. Isolated PanVK and Lavapipe each matched 256/256 pixels with sRGB alone, the mixed descriptor set alone, and both together. The small probe uses endpoint channel values, so this checks missing-texture behavior rather than precision of sRGB conversion. It leaves the vkcube-specific render setup and WSI blit distinct; the raw pre-KWin SHM observation remains the earliest bad boundary measured for vkcube itself.

The installed vkcube fragment SPIR-V was extracted from the tablet binary and replayed in the offscreen probe. After supplying initialized UV and position varyings, Lavapipe produced colored quadrants (for example db0000b4), while PanVK produced 00000000 at all four positions. Independent shader controls on the same setup localized the failure to derivatives: interpolated position matched at all four samples and sampled texture with a pow operation matched, but dFdx/dFdy read zero on Mali for both a varying and gl_FragCoord. Lavapipe returned 202000ff for the varying test and ffff00ff for gl_FragCoord. The larger 256x256 sRGB texture with separate upload submission and non-dedicated memory passed its plain sampling control on both drivers. This reproduces the missing lighting before any WSI blit and gives a direct regression test for the v15 derivative lowering. DMA-BUF 0x88 remains a separate qualification item.

The derivative defect now has a minimal fragment shader under dependencies/runtime/gpu/diagnostics/panvk-fragment-derivative.frag. The compiler currently emits CLPER with quad subgroup size for fine derivatives and repacks the instruction through the v14-to-v15 encoder. The first scratch subgroup-width rebuild exposed mixed source revisions in the accumulated build tree: CSF queue objects referenced BC emulation symbols compiled only for pre-CSF architectures. Restoring the pinned CSF queue source produced a linked library, but it crashed even with the unchanged four-lane setting and on the plain texture control. The retained baseline ICD still reproduced the zero derivative. A clean headless compiler build from the pinned archive was started so that subgroup experiments can be compared without the mixed build tree.

The clean pinned build reproduced zero derivatives with CLPER subgroup widths 4, 8 and 16. Logging the hardware-bound instruction exposed the relevant translation error: v14 CLPER chose packed-immediate bytes b3 and b2 for the X/Y selectors, while v15 defaulted the renamed lane1 field to b0. Mapping v14 lanes1 to v15 lane1 through the ISA enums preserves the selected byte and its renumbering. The four-selector encoder unit test passed. The fixed headless ICD on Mali matched Lavapipe for gl_FragCoord derivatives (ffff00ff), interpolated derivatives (202000ff), and all four color samples from the installed vkcube fragment SPIR-V (db0000b4, 00db00b4, 0000dbb4, dbdbdbb4). The headless build does not cover the separate window DMA-BUF fault. A clean WSI build with the encoder and already-signaled fence fixes was started on the tablet.

The clean WSI build with the CLPER and signaled-fence fixes completed on the tablet. The unmodified vkcube selected Mali-G2-Ultra-NX MC16 and displayed the textured LunarG cube in a 600-frame Wayland SHM run that exited zero. Both default Wayland DMA-BUF and XCB showed a correctly textured cube before reporting 0x88 and exit 134, leaving the last window image on the isolated desktop. A separate Wayland DMA-BUF run with PANVK_DEBUG=no_crc also displayed a correctly textured cube first and subsequently reported 0x88. This confirms the shader fix on Android screen and preserves the DMA-BUF queue fault as a separate release gate.

With the derivative-fixed WSI build, disabling the kbase frame-fence notification still produced 0x88. Changing the trailing cache flush to clean-only or to L2/LSC clean+invalidate each allowed a 120-frame run to exit zero, but a separate 600-frame L2/LSC run reproduced 0x88 and an abnormal exit. Using Mesa WSI buffer blit instead, PanVK rendered to a private image and copied on the GPU into an exportable DMA-BUF. Protocol trace confirmed linux-dmabuf submission, and the 600-frame Wayland run showed the correctly textured cube and exited zero. Independent 2400-frame Wayland and XCB runs with the same buffer-blit option also exited zero. The candidate device policy selects the same GPU copy path for arch 15 kbase without a debug environment variable. Its build and default-path retest are separate from these opt-in controls.

The arch-15 kbase device-policy candidate built successfully. Unmodified vkcube on the new ICD, without WSI debug flags, showed correct texture in separate Wayland and XCB runs of 2400 application frames each, selected Mali in both logs and exited zero in both. KDE returned to the terminal after each run. This enables testing the combined kernel/driver candidate with the OpenGL capability implementation. It does not measure physical display cadence or qualify the combined XFB, Blender, and runtime enrollment build.


The combined XFB, CLPER, and WSI candidate built on the tablet. In Android user 11, the isolated ICD returned transform feedback values 7, 8, 11, matched all 256 draw pixels, and exposed 16 vertex SSBOs via surfaceless Zink OpenGL 4.6 on Mali. The XFB and large-workgroup test switches were still enabled. After restarting plasmashell with the combined ICD, the stock KDE Blender entry did not leave a running Blender process. A diagnostic launch of /usr/bin/blender with the same ICD reported Mali OpenGL 4.6, two Zink swapchain creation errors, and a broken Wayland connection before an interactive viewport was available. The first failing Wayland request and the relationship to plasmashell exiting remain undetermined. This candidate has no qualified interactive EEVEE measurements and is not enrolled in first setup or upgrades.


A fresh isolated KDE session reproduced the combined-driver failure and retained KWin. The Wayland client and Android Vulkan bridge logs agree on the first rejected layout: the 1363x802 RGB10 window buffer had offset 0 and pitch 5632, while the Mali bridge's underlying LINEAR image had offset 0 and pitch 5504. The XFB-only control exported pitch 5504 on the same compositor, continued committing window buffers (including after maximize), and survived until the eight-second harness timeout. The generic PRIME copy path rounds rows to 256 bytes. The revised arch-15 kbase device policy requests 64-byte row alignment for its GPU-copy buffers, keeping the existing default on other devices. The patch applies to the pinned driver checkout. The tablet rebuild was started for end-to-end verification.


The stride-corrected build completed. The Wayland trace from stock Blender reached 17 commits and 8 buffer releases and remained alive until the 10-second harness timeout. The stock KDE Blender icon then opened Blender 5.0.1, showed its 3D viewport, and F12 displayed the fully lit startup cube in 9.84 s. The running /usr/bin/blender mapped libvulkan_panfrost-combined-stride.so, with VmHWM 3534000 KiB and VmRSS 2704092 KiB measured after rendering. The separate controlled 512x512 OpenGL EEVEE scene completed in 6.603 s, at 105.3% process CPU (one core is 100%) and 2175.4 MiB peak RSS. The controlled render and the interactive F12 timings describe different scenes. All interactive tests still used the two candidate switches. Without them the candidate exposes 16 vertex SSBOs but tops out at OpenGL 4.2 on this tablet, so enrollment still depends on qualifying the real hardware feature limits.


The Mali hardware returned all expected shared-memory/barrier words for workgroup layouts 1024x1x1, 1x1024x1, 32x32x1, 16x1x64, 16x16x4, 4x1x256, 1x4x256, and 1x1x256. The default candidate scopes the 1024 invocation limit to G2-Ultra-NX (product 15.8.0) on kbase and uses the corrected CSF shader descriptor for v15 transform feedback without an environment override. It reported OpenGL 4.6 core and compatibility profiles and 16 vertex SSBOs with both test switches unset. Transform feedback returned 7, 8, 11 and draw readback matched 256/256 pixels. Unmodified vkcube completed 2400 application frames and exited zero on both Wayland and XCB on this ICD. The KDE Blender 5.0.1 icon opened the 3D viewport and F12 presented the lit startup scene in 9.67 s. The process mapped the default candidate ICD and reached 3712096 KiB VmHWM. The controlled OpenGL EEVEE run completed in 6.616 s at 104.8% CPU and 2173.9 MiB peak RSS.

The diagnostic patch stack replayed in this order against the G2 PanVK 6c81aa8 driver sources: panvk-g2-xfb-integration, panvk-v15-clper-lane-selector, panvk-wsi-signaled-fence, panvk-g2-dmabuf-present-blit, and panvk-g2-qualified-device-defaults. The transform-feedback implementation adapts Mesa/Panfrost code from [JimVulkan/mali-panvk](https://github.com/JimVulkan/mali-panvk/commit/6dc24ce) and retains upstream copyright and MIT SPDX notices. The build and tablet tests ran in the isolated KDE session. First setup and existing-system upgrade packaging are still pending.


### APK and existing-environment upgrade

The ARM64 build completed all 1212 Ninja steps from the SHA-256-pinned G2 and Mesa platform archives. ASL packages the resulting ICD with the build-only RUNPATH removed. The APK asset and the staged file after upgrading Android user 11 both hashed to a388bc9927913d2da9446b160f486129a11950a2a6d16f4a75f87508d5995488. The package also includes the early NativeGuest readlink fix for both runtime variants, verified by the Android build's asset manifest task.

The initial integration incorrectly put the G2 candidate through an outer Xwayland GTK GLX probe. In KDE desktop geometry mode it failed with VK_ERROR_INITIALIZATION_FAILED and GLX BadLength, and the remaining candidates fell through to a black software KDE session. Forcing the G2 ICD for KWin also left Plasma at its splash screen. The revised desktop route keeps the verified MaliBridge compositor on this hardware while providing the G2 ICD to desktop applications through the common launcher. Fusion sessions use their existing path. Under AUTO on the same tablet, KDE drew its panel and wallpaper, its stock Blender menu entry opened Blender 5.0.1, and /proc maps confirmed the installed asset was loaded. F12 displayed the lit cube in 2.48 s in this warm run, and Dolphin opened from the taskbar while KWin and Blender remained alive. The warm result is separate from the controlled scene and the earlier cold render.


### First initialization

Android user 12 started with empty ASL application data. The normal UI downloaded and verified the 292 MB Ubuntu image, extracted it, configured the runtime, and installed the optional KDE components through the desktop page. Both installed NativeGuest libraries matched the APK hashes. The first KDE session used MaliBridge for KWin and automatically staged the same G2 PanVK binary for its client launcher. An interactive Konsole under the asl account wrote and read a test file. The shared launch path created OpenGL 4.6 core and compatibility profiles on Mali with 16 vertex SSBOs. Running the upstream vertex-store shader against the APK asset completed on Mali with all 256 pixels correct and VERTEX_STORE_ATOMIC_PASS (mask 0x7, values 7, 8, 11). No capability override variables were set.

Debug and Release builds passed. The unsigned Release APK contains the same driver and NativeGuest assets verified on the tablet with the signed Debug APK. The tests preserved the existing Ubuntu installations and Android permissions. PanVK still reports its experimental Vulkan implementation status.

### G2 PanVK native-fence export during VA playback

Isolated stock Chrome runs used the same local 60 fps H.264 clip, KDE session, and ASL VA discovery carrier. Both backends initialized the ASL libva driver, initialized the VA output pool and produced XRING AVC frames. Original G2 PanVK then reported eglDupNativeFenceFDANDROID duplication failure (-1), followed by GPU-process exit 5 and stale shared-image mailbox errors. Playback stopped advancing at 1.6574 seconds and 93 decoded frames. MaliBridge continued advancing at about 60 decoded fps. This reproduces a failure after successful VA initialization and decode, distinct from the software selection recorded at the start of the original Youku session.

The kbase sync provider exported -1 for a completed sync payload. Vulkan accepts that sentinel, while the EGL native-fence consumer needs a real sync-file descriptor. The patch exports the empty reservation of a private DMA-BUF for completed payloads and preserves the existing pending-fence path. The isolated candidate advanced from 109 to 709 decoded frames in 10 seconds, without the previous EGL error or GPU-process exit in the observed log. The rebuilt APK restored the generic desktop PanVK route for video compatibility clients and shipped the fence fix. The installed ICD hash matched the asset and Chrome loaded it from /opt/asl-gpu.

The same Youku main video at 1080P (1920x808 H.264 High, 24 fps) reported VaapiVideoDecoder, with Android c2.xring.avc.decoder continuing to output frames. During a 12.02-second fullscreen browser sample with comments enabled, Chrome counted 287 video frames and 2 dropped frames (0.70%). Of 1099 page animation callbacks, 6 gaps exceeded 33 ms. These are browser counters, not physical Android display events. The earlier software sample ran in windowed mode with DevTools and is not a controlled comparison.

### YouTube desktop device loss on v0.1.14

The original KDE and Android logs were saved before restarting the desktop. Chrome reported vaBeginPicture errors from 20:05:34 through 20:06:14.720. At 20:07:13.958 ASL recorded DD_PRESENT_FAULT (VK_ERROR_DEVICE_LOST in present), and at .966 the KWin bridge reported VK_ERROR_DEVICE_LOST from vkQueueSubmit. The bridge vendor fault record at .971 identified GPU_SHAREABILITY_FAULT (0x88). PanVK also logged a queue-group 0x88 in the KDE session log immediately before Chrome's timestamped EGL fence export error, but its line has no timestamp. The logs therefore do not establish which GPU submission first caused the fault. XRING AV1 output continued after the display loss.

Restarting the ASL desktop restored KDE. YouTube Home was visible and the 2160p fullscreen Manhattan Evening Walk video (1aedKShR1rA, selected as a representative 4K workload) reached XRING AV1 decode. A vaBeginPicture error recurred at 20:12:29 during the navigation sequence without an immediate desktop loss. The original 4K URL has not been identified. This is an initial reproduction attempt and does not qualify a driver fix.

### YouTube homepage and 4K reload stress

The isolated PanVK browser completed 12 switches with the same playing document. After adding alternating page reloads, the fourth round reproduced 0x88 and desktop device loss. There were no vaBeginPicture or begin-failed lines in the captured browser log. The last VA ready event before PanVK reported the fault was context 1, surface 22, token 451, generation 21, inode 174921, at monotonic 40151.378271104 s. This establishes VA completion, not which client sampled the buffer or with which memory attributes. ASL logged DD_PRESENT_FAULT at 20:39:29.294, KWin's bridge reported lost on vkQueueSubmit at .301, and Chrome logged the EGL fence failure at .308551 and GPU process exit at .482845. PanVK's own fault line is between the VA event and the EGL error in the browser log, without an independent timestamp. An ATrace capture and both logs were retained locally. KDE was restarted and an isolated MaliBridge comparison was started with the same reload harness.

The MaliBridge client control completed 16 homepage/fullscreen rounds, eight with a measured 3840×2160 video. The PanVK client with Mesa's `MESA_VK_WSI_DEBUG=sw` completed 16 rounds, four with measured 3840×2160. The latter loaded `libvulkan_panvk_g2.so` in the Chrome GPU process, and Android logged `c2.xring.av1.decoder` output. The VA driver logged 5,018 and 5,417 ready events respectively, with zero `begin-failed` events in either run. No queue fault or device loss was observed in these controls. The environment flag alone does not confirm that Chrome used SHM for the final Wayland surface, since it can submit buffers through its own Wayland path. These controls narrow the comparison but do not establish the first faulty submission or qualify a production change.

A short protocol capture under the same PanVK SHM flag showed 2625×2223 DMA-BUF buffers 64, 66 and 72 created by Chrome, with buffers 72 and 64 attached to the active Wayland surface. The small SHM pools in that capture were separate. Treat the SHM-flag run as repeated PanVK coverage, not a controlled removal of Chrome's final DMA-BUF transport.

The next isolated PanVK build logs kbase DMA-BUF imports (inode, size, mapping and flags), CSF queue kicks (group, sequence and mask), and queue faults on the same monotonic clock as the VA trace. The tablet build completed. An initial capture matched 37 exported VA buffer inodes to PanVK imports in the Chrome GPU process. This identifies resources shared with the driver; it does not identify a particular resource as the cause of a fault.

At 20:59 the instrumented PanVK client reproduced the fault on the homepage reload after four completed switches. On the shared monotonic clock Chrome GPU process 30060 kicked queue group 0, sequence 4936, at 41325.397886400 s. The group reported 0x88 at 41325.399636704 s with sideband 0xffffffffffffffff. ASL logged display loss at 41325.401 s and KWin reported queue submission loss at 41325.408 s. The last VA ready event was token 552, inode 211807, generation 23, about 37 ms before the GPU fault. No raw release or vaBeginPicture failure was logged. Chrome reported vaEndPicture VA internal decoding error about 0.43 seconds after PanVK's fault. Of 92 VA export events, 82 distinct export inodes matched instrumented imports. The fault record supplied no GPU address, so the last kick and buffer are correlation points, not proof of the exact command or mapping that caused 0x88. This run reproduced below 4K.

Changing only PanVK's private allocation group from its default 10 to 0 did not prevent the fault. The run reached 3840×2160 fullscreen and subsequently reported PanVK 0x88 at 41520.997531744 s, ASL display loss at 41520.999 s and the KWin bridge fault record at 41521.011 s. It recorded 2,292 ready events and no vaBeginPicture failure. An additional PanVK control bypasses ASL VA discovery to test whether the same browser scene can trigger the fault without decoding through VA.

Removing the DRM discovery carrier also prevented normal playback in the control and therefore did not isolate VA. Keeping the carrier and pointing libva to an empty driver directory retained PanVK rendering and allowed software video playback. This stricter control reached 3840×2160, logged vaInitialize failure and zero ASL VA ready events, then reproduced the same PanVK queue 0x88 at 41722.801170208 s and Android present loss at 41722.802 s. KWin recorded the same vendor fault. The failure can occur without XRING output, a VA surface or its release. The desktop candidate removes the automatic PanVK override for applications in the affected Mali-G2 nested desktop; applications inherit the selected MaliBridge backend and its synchronization settings. The underlying PanVK GPU fault still requires a driver fix before restoring that default.

The candidate Debug APK built and was installed over the existing ASL instance with user data retained. The installed session asset hash matched the source. On launch the Chrome GPU process mapped libvulkan_droidbridge.so. The isolated YouTube player later required login verification, so empty player rounds were discarded. A generated 3840×2160 AV1 clip at 30 fps then completed 24 fullscreen switches against the YouTube homepage in roughly four minutes. The capture showed the clip on the tablet, Android logged 3840×2160 from c2.xring.av1.decoder, and the diagnostic VA driver logged 7,509 ready events with no vaBeginPicture failures. Chrome recorded 5,985 video frame callbacks during the measured spans, and counted 127 dropped among 6,679 total frames across the cycles. The device log contained no display or KWin device loss during this candidate run. Browser callbacks and decode counters are separate from physical display frame-rate measurements.

Chrome launched from its normal KDE icon with its existing profile, and the same Manhattan Evening Walk video played at the selected 2160p. Its GPU process loaded libvulkan_droidbridge.so. MediaCodec session 16 reported 3840×2160 on c2.xring.av1.decoder and 42 output-stat intervals during approximately 218 seconds of switching. The test completed 18 homepage/fullscreen switches, including six with homepage reloads, with no new device-loss records and the same KWin process (PID 9015). A terminal capture of the Android display showed the video still presenting. Brief buffering occurred after selecting 2160p. The formal Chrome test used the APK's normal runtime, and the earlier isolated local test used the VA trace driver.

The original Chrome messages at 20:05 and 20:06 said “unknown libva error / description missing”. On the tablet, Chrome maps libva.so.2.2300.0 and that library returns the same string for 0x26, VA_STATUS_ERROR_TIMEDOUT. Comparing the v0.1.14 driver source with strings returned by the installed library, every direct error from the ASL vaBeginPicture implementation has a distinct description. For an AV1 context, the only reachable return with this text is the timeout propagated from sync2 while reusing a pending surface. This identifies the likely return code and branch from archived evidence. The original message did not contain the numeric status, and the timed-out surface and codec token were not preserved.

A further isolated MaliBridge run used the verified 4K AV1 fixture and 120 forward/back seeks across 30 homepage/fullscreen switches. It logged 6,247 VA ready events with no vaBeginPicture or vaEndPicture error and no device loss. This covers rapid surface turnover on the candidate but does not reproduce the original timeout. An updated diagnostic driver built on the tablet and now prints the process ID with the numeric begin status and emits the pending token, generation and inode if a reuse wait fails.

Source inspection shows that the two-second reuse deadline is checked between decoder bridge replies. A blocking receive asks MediaCodec to wait up to 20 ms for output per dequeue, while the underlying Unix socket uses a five-second receive timeout. A stalled bridge request can therefore exceed the VA deadline and a socket error is returned as VA decoding error separately. The wait holds the VA driver's recursive mutex, shared by decode contexts within that driver instance. Other processes have their own driver instances. The archive is consistent with an ordinary reuse deadline, but contains no evidence of a stalled bridge request or a blocked second context.

The numeric status was subsequently reproduced twice with the installed candidate and isolated YouTube profile. Each failure was 0x26, wait-for-reuse, on surface 28, generation 1, token 2 in VA context ID 1 (logged as owner 2 in the surface trace). In the first failure the buffer inode was 295359. It was submitted at 43302.402039328 s, reused at 43302.518024160 s and timed out at 43304.537197536 s. Later output tokens, including 14, had already reached ready. Token 2 never reached ready before its context was detached and the surface destroyed. The other context resumed submitting immediately after the timeout released the driver mutex. The subsequent failure had inode 302390. The MaliBridge desktop remained running through both failures. The VA reproduction thus confirms the archived status and remains separate from the PanVK device loss. An additional first-frame AV1 header trace was built to distinguish normal hidden references from frames the driver expected MediaCodec to deliver.

The first 0x26 sample coincides with a separate XRING VP9 decoder starting at 43302.359 s, 43 ms before the failed context submitted token 2. Its input was 426×240. The AV1-header follow-up reproduced another token-2 timeout on VA context 1, surface 18, without an AV1 header event for that submission. This shifts the investigation from the 4K AV1 stream to the concurrent smaller decoder. The follow-up diagnostic build records the first four VP9 packet headers per context so the next timeout can be correlated with the exact frame visibility bits. No decode behavior was changed in that build.

A 1280×720 two-pass VP9 test stream verified to contain hidden frames reproduced the failure locally in stock Chrome. Token 2 carried header 0x84 (hidden inter frame), was submitted to XRING, and timed out with 0x26 when Chrome reused the surface. Ordinary 720p VP9 completed eight switches and matched software NV12 in FFmpeg. The isolated driver candidate asks MediaCodec to output a hidden reference by appending a show-existing command for its refreshed slot in a VP9 superframe. The first candidate recapture returned the formerly missing token in 21.1 ms and the surface was ready when Chrome requested reuse. The user's normal Chrome config and ASL's installed driver were left in place while testing this candidate.

The candidate completed eight repeats of the hidden-frame stream in Chrome, with 3,046 VA ready events and no begin timeout. System FFmpeg matched the software decode frame by frame in NV12 on the same stream. ASL's Debug APK was rebuilt with the candidate VA driver and installed over the tablet's existing app. The packaged and installed driver SHA-256 hashes matched. An additional eight Chrome runs loaded the installed VA driver and reported 2,983 ready events with no VA failure. Hidden token 2 returned before reuse, including a 16.0 ms result on the first installed run. VP9's display semantics follow the WebM bitstream spec, and Chromium's VP9 decoder uses the existing VA surface for show-existing pictures. [VP9 specification](https://storage.googleapis.com/downloads.webmproject.org/docs/vp9/vp9-bitstream-specification-v0.7-20170222-draft.pdf#page=115) [Chromium VP9 decoder](https://chromium.googlesource.com/chromium/src/media/+/13089e7e151c4590fa8ea6d382250a1b91874a5c/gpu/vp9_decoder.cc)

The installed VP9 Profile 2 driver also passed the P010 and PTS frame-by-frame comparison on a separate two-pass 10-bit VP9 stream containing hidden frames. Its hidden token 2 had header 0x94 and reached ready. The change targets hidden inter frames, which the reproduction used. Hidden intra-only headers still follow the original path and were outside this verification.

After installing the combined APK, Chrome's normal KDE icon opened the same Manhattan Evening Walk YouTube video. Android reported 3840×2160 XRING AV1 for the main stream and XRING VP9 activity in parallel. The tablet completed 12 homepage/fullscreen switches including six homepage reloads in 136 seconds. The Android log contained 34 AV1 and 22 VP9 output-stat intervals, with no new GPU device loss. The desktop log contained no VA begin/end failure or GPU-process exit, and KWin stayed on PID 13384. The PanVK faulting command remains unverified because this installed configuration routes the affected desktop through MaliBridge.

A separate Android QA user reproduced the PanVK fault with VA disabled, the DRM discovery carrier active and Zink synchronous flushes enabled. Queue group 0 last reported kick 2906 at 61172.817483552 s and fault 0x88 at 61172.819980416 s. ASL presentation loss followed at 61172.821 s and KWin queue loss at 61172.832 s. Synchronous flush at the Zink boundary did not prevent this fault. The comparison uses the same Chrome workload and the same PanVK ICD in the QA environment. [Mesa Zink debug options](https://docs.mesa3d.org/drivers/zink.html#debugging)

In the same isolated setup, changing only the diagnostic boundary to PanVK's own synchronous submission mode completed 16 switches at measured 3840×2160, with 12,548 queue kicks and zero reported queue faults or submission timeouts. This mode waits after each CSF submission. The result supports investigating the lifetime or ordering of concurrent submissions below the Zink flush boundary and does not identify an individual GPU command. A fault-only kbase snapshot was prepared to retain per-subqueue completion counters and ring pointers before the failed group is retired.

The fault snapshot build reproduced asynchronous 0x88 during a homepage reload after 14 completed 4K switches. PanVK reported the fault at 61734.880882528 s, ASL present failed at 61734.881 s and KWin recorded the vendor fault at 61734.889 s. The first outstanding PanVK submission was sequence 12146. All three subqueues had completed 12143 signals against target 12144 and stopped at the same extract cursor, 1576744, with 88 bytes between extract and insert. None exposed a subqueue error or a fault address by notification time. The equal cursors establish a group-wide stop with command bytes outstanding. A follow-up trace reads the published ring words around extract only when the fault occurs so the opcode can be identified without slowing the ordinary submit path.

The raw-opcode snapshot build compiled and loaded in the same QA desktop with the carrier active. The isolated YouTube profile then received LOGIN_REQUIRED and provided no playable video, so these online samples were excluded. The local 4K AV1 fixture completed at least 16 homepage/fullscreen switches with asynchronous PanVK and no device fault, so no opcode was captured in that run. The next run adds the homepage pointer hover used in the original reproduction.

The local 4K fullscreen and YouTube homepage hover test reached 16 completed switches with no 0x88. The same fault-instruction ICD was then exercised with vkcube on Wayland and XCB, at 640×360 and 2560×1440. All four 1,200-frame runs exited zero. These controls did not reproduce the failure with basic WSI presentation or with the local video and homepage hover. A final offline control alternates the local 4K fullscreen clip with an active WebGL canvas that reallocates at 480p, 1080p and 2160p, to exercise presentation buffer turnover independently of YouTube playback access.

The resizing WebGL canvas and local 4K fullscreen test completed 12 switches with 8,843 PanVK queue kicks. Every sampled canvas remained active and there were no 0x88 or device-loss events. This supplies another negative control for buffer-size churn. The isolated browser was closed and Android returned to the original user. The diagnostic ICD remains available in the QA user, and the installed MaliBridge/VP9 fix was not replaced.

The fault snapshot is now reproducible from the ASL source tree. ASL_PANVK_FAULT_TRACE=1 applies the opt-in panvk-kbase-fault-trace.patch during the pinned G2 build, and PANVK_G2_DIAGNOSTICS=1 enables the logs in the isolated process. Raw command words carry the process, group, oldest pending sequence and subqueue so concurrent fault logs can be correlated without mixing processes. The snapshot reports the published insert cursor instead of the host cursor still being assembled. The patch applied after the shipped native-fence fix, the G2 driver rebuilt on the tablet, and isolated Chrome loaded it and issued instrumented PanVK kicks. The spare Android profile again returned LOGIN_REQUIRED for the original video, so the run was excluded from playback results. The normal user's installed APK was preserved and Android returned to that user.

The diagnostic now records each pending CSF submission's per-subqueue ring range. At a fault it reports the oldest pending sequence and the separate cursor_seq that actually contains the firmware extract cursor. A zero cursor_seq means no published pending range matches. Command sampling is bounded to the resident portion of the ring. This prevents assigning later command words to an older submission when several batches are in flight. The patch applies after the shipped native-fence fix on the pinned source.

The range-aware diagnostic rebuilt in the tablet QA environment and loaded the instrumented ICD in vkcube. The 1280×720 Wayland test completed 600 frames and 1,207 queue kicks with exit zero. This verifies loading and ordinary submission on the modified path. No fault occurred to exercise cursor_seq on hardware. The tablet returned to the original Android user after the check.

A persistent profile in the spare Android user restored playback of the original YouTube video without sign-in. With VA disabled and Zink synchronous flush enabled, the range-aware build completed ten measured 3840×2160 switches, then caught 0x88 at 63238.611245024 s. All three extract cursors resolved to submission 5173, offset 671848, opcode 32 (CALL). The preceding MOVE48 and MOVE32 identify different called streams for queues 0, 1 and 2. The outer FLUSH_CACHE2 is at 671864, 16 bytes after extract. ASL presentation loss was logged at 63238.612 s and KWin posted the vendor fault at 63238.621 s. The cursor reports the outer ring CALL boundary. It supplies neither the faulting instruction inside the indirect stream nor proof about which subqueue first faulted. The raw and decoded captures and Android logs were saved together.

#### Release scope and deferred PanVK investigation

Ship the VP9 hidden-reference handling and the nested Mali-G2 desktop's MaliBridge routing. Tablet validation of the combined build completed 12 YouTube homepage/fullscreen switches with XRING AV1 and VP9 activity, without a new VA submission error or GPU device loss. MaliBridge routing mitigates desktop loss on this device. The PanVK fault itself remains open.

Keep the indirect-command trace opt-in for isolated builds. The verified reproduction without VA points to the outer CALL for submission 5173. When work resumes, align the first fault with the bounded root-command snapshots for the matching submission and subqueue. A captured root command stream can narrow the investigation but cannot identify the inner firmware instruction by itself. Repeat the same online playback with VA disabled to isolate the GPU fault, then with VA enabled to qualify any fix. Keep the MaliBridge routing until the PanVK path passes.

#### 2026-12-15 — PanVK indirect command capture

With the isolated VA-disabled Chrome session on the original YouTube page, GPU PID 27399 reported group 0 exception 0x88 at monotonic 180318.019050208 s. ASL present failed at 180318.025 s, followed by KWin PID 26923 queue submission failure at 180318.033 s. The vendor reported GPU_SHAREABILITY_FAULT without a fault address. The three extract cursors resolved to submission 27363. The command capture contains 4096 of 5600 bytes on queue 0, 4096 of 6544 on queue 1 and all 360 on queue 2. The first two snapshots are truncated. Neither the subqueue that initiated the fault nor the specific instruction has been established.

The first three player samples after the network switch showed zero frames and the video requests included HTTP 403. Exclude these rounds from 4K validation. The GPU fault occurred even while the player was failing to start. After preserving the logs, the isolated desktop was restarted with the same browser profile. The follow-up video is https://www.youtube.com/watch?v=G5RpJwCJDqc. Exclude ads and record actual decoded dimensions separately from advertised quality.

The replacement video reproduced 0x88 with VA disabled. All nine completed samples were fullscreen 1920×1080 ads. The last sample reached 116.56 s and 2800 frames. No main-video 4K playback was confirmed before the control connection failed. GPU PID 32068 reported 0x88 at 180560.727407424 s on submission 5379. ASL present failed at 180560.728 s and KWin PID 31405 lost its device at 180560.739 s. Root command lengths were 10120, 12200 and 360 bytes. The isolated trace limit was raised to 16384 bytes per call to cover all observed lengths on the next build. These timestamps establish reporting order only.

The 16 KiB diagnostic reproduced 0x88 at 180906.905737344 s on submission 4054. ASL presentation failed at 180906.906 and KWin submission at 180906.913. Offset validation found all 10824 bytes for queue 0 and only 2288 of 12200 bytes for queue 1. Queue 2 was absent. The isolated diagnostic now emits blocks of 32 words to reduce time spent printing during device loss.

The next control set PANVK_DEBUG=no_wb_mmap, confirmed in GPU PID 8961. This disables PAN_KMOD_BO_FLAG_WB_MMAP via panvk_device_adjust_bo_flags. The first 16 switches included eight nonempty 1080p ad samples and zero nonempty main-video samples. Do not qualify the switch from this run. The player state was -1 despite playability status OK. A follow-up reloads the watch tab every other round.

The no_wb_mmap control subsequently failed at 181381.922870080 s. All three root streams for submission 18129 passed byte-offset coverage checks (6336, 6544, 360 bytes). KWin reported GPU_SHAREABILITY_FAULT at 181381.928 and ASL lost submission at 181381.929. Inode 520342 was imported at VA 0x79e9078000 and later at 0x79e71cc000. The latter import occurred after kick 18129. The player reported auth errors. This control rules out disabling write-back mappings as a sufficient fix.

A separate import group 12 control confirmed returned flags 0x300500f and reproduced 0x88 at 181513.214712800. ASL's millisecond log showed present loss at 181513.214, so the relative order within that millisecond is unresolved. KWin reported submission loss at 181513.222. The newest kick was 559 but all three extract cursors were at the start of 558, before its CALL. The last imported inode was seen twice in each of four earlier captures. kbase creates a new BO per import. The next probe records munmap completion by inode and VA to distinguish simultaneous mappings from sequential reuse.

The default import path with lifecycle tracing reproduced 0x88 in PID 17386 at 181821.853579744. Of 262 imports, 130 overlapped another mapping of the same inode. All 244 observed unmaps succeeded. The last unmap was 37.61 ms before the fault, with two imports afterward. Overlapping mappings also occurred during ordinary startup. The last recorded kick was 2469 at 181821.850519296. No pending ring snapshot was logged. ASL present failed within the same millisecond and KWin reported device loss at 181821.857. The lack of a ring snapshot requires direct verification of queue progress and successful retirements, including when the pending list is empty. No attribution to a particular GPU access can be made from the import count alone.

#### Queue retirement and image-region serialization control

The default runtime logged successful retirement of submission 5535 and a kick for 5536 at 182194.362515104. At 182194.363979552, GPU PID 21807 reported 0x88. Each queue had one pending submission. Submission 5536 retired with ok=0. ASL reported submit loss at 182194.368 and KWin reported loss at 182194.869. This was a VA-disabled control. The new video had returned an auth error, so the same watch tab had been navigated to the earlier Manhattan video, whose media requests also included 403s. No 4K playback qualification.

The three snapshot lengths were 11192, 12200 and 360 bytes, all recovered. Matching MOVE48 immediates against still-mapped imports identified fragment register 6 at offsets 64, 5848 and 11504, all pointing to VA 0x7374800000, inode 526152, 30986240 bytes. Both mappings of that inode remained live. The instruction pattern corresponds to g2_emit_ird_state. This identifies a recorded operand, not a hardware fault address. Indirect descriptor contents are outside this check.

With PANVK_G2_IRD=0, switching from a 1080p ad on G5RpJwCJDqc reproduced 0x88 at 182314.907679040. GPU PID 24219 retired 471 successfully and 472 and 473 with ok=0. All three extract cursors pointed to the initial MOVE48 before the CALL in 472. ASL lost present at 182314.908 and KWin lost submission at 182314.911. Disabling IRD is insufficient. Capture all CALLs belonging to the pending submission even when the extract cursor is at its preamble, preserving their offsets separately from the observed cursor.

#### Multiple CALL capture and outer cache maintenance

With default PanVK settings the failure at 182524.214485568 had only submission 831 pending. Queues 0 and 1 reached target 829 and consumed their published rings. Queue 2 reached 828 of 829 and its extract cursor was at ERROR_BARRIER (108936) after WAIT and before SYNC_ADD64. Its two captured roots at 108880 and 108904 covered 312 and 296 bytes. Neither contained a MOVE48 immediate pointing into the 18 active imports. This does not inspect indirect references. ASL reported submit loss at 182524.216 and KWin at 182524.227.

The isolated PANVK_KBASE_FLUSH_MODE=2 control retained L2/LSC clean and invalidate and omitted the outer other-cache invalidation. It reproduced 0x88 at 182747.538096032. Two submissions were pending. The three extract cursors pointed to the second CALL in submission 4066. All six streams passed offset coverage checks. The second fragment stream referenced inode 529368 at bytes 96 and 5280. ASL reported device loss within the same millisecond and KWin at 182747.541. All 11 player samples had zero frames. The different extract positions across runs exclude treating any one reported cursor as an instruction-level diagnosis.

#### Homepage versus document fullscreen

With VA disabled, the same GPU process (32278) survived 24 switches between the homepage and about:blank, 24 more with the blank document fullscreen and 24 with pointer hover restored. Sampled homepage video elements returned zero decoded frames. Twelve switches to the windowed G5RpJwCJDqc watch page also passed without device loss, with the player clock at zero. The first document fullscreen round on the watch page reproduced 0x88 at 183298.957471296. ASL lost presentation at 183298.958 and KWin reported loss at 183298.964. This isolates a reproduction without requiring confirmed 4K playback. The controls differ in timing and page contents.

Submission 15637 had six complete root streams. Its second fragment stream and that of 4066 both contained 747 words, with identical opcodes. Differences were 79 MOVE48 and four MOVE32 values for dimensions. Fragment offsets 96 and 5280 referenced the live 39321600-byte import inode 536657 mapped at 0x72fae00000. The previous inode 535105 at that address was unmapped successfully about 396 ms before reuse. Among imports of at least 20 million bytes, 400 of 591 reused a previously seen base address before this fault. The corresponding counts for 5536 and 4066 were 63/192 and 45/156. Reuse alone is not enough to infer causality.

In the isolated address-reuse control, successful unmaps of imports of at least 20 million bytes were followed by a bounded PROT_NONE virtual address reservation with MAP_FIXED_NOREPLACE. All 24 reservations succeeded before the fault. All 30 large imports had distinct base addresses. The third document fullscreen round still triggered 0x88 at 183491.308864192. GPU PID 8450 retired 994 successfully at 183491.307688768, kicked 995 at 183491.308544704, and all three extract cursors were at 130176, before the first CALL at 130192. ASL lost submit at 183491.311 and KWin at 183491.317. Inode 537332 had two concurrent mappings and the second address occurred in the captured fragment commands. A previously used large import base address is not necessary to reproduce. This experiment did not eliminate concurrent aliases of one inode. The address reservation was isolated to this test process and excluded from the source patch.

### 2026-12-15 — G2 PanVK export and reimport controls (isolated user 11)

VA disabled, same G5RpJwCJDqc document fullscreen / homepage alternation. PID 11231 reported group fault 0x88 at 183748.616628576, 273 us after retirement of 1678. All three queues reported pending=0 and extract=published=219520. A registration experiment limited to external imports had zero hits because the first mapping also occurs inside heap allocation.

Registering heap BOs at export under the per-device handle lock produced 78 reuse hits for 78 exports and 78 mappings, with 72 unmapped before fault. PID 13797 still reported 0x88 at 183968.396440288, with 1306 and 1307 pending. The KWin bridge observed a failed wait at .398 and ASL failed submit at .401. Adding MESA_VK_WSI_DEBUG=sw produced 72 mappings and 70 reuse hits. PID 15349 reported group fault at 184051.929185024, ASL present failed at .930 and KWin submit at .933. This flag did not remove DMA-BUF imports. Neither run verifies actual 4K playback.

The notification is group-wide (type 0, sideband 0xffffffffffffffff). Queue 0 in the default message is a placeholder for this type. It identifies neither the failing command nor the fault address. Duplicate mappings within this device are unnecessary for reproduction. Do not ship the diagnostic registry or infer which GPU client initiated the fault from userspace observation order.

### Attribution of group error 0x88

Upstream comparison at Google Mali KBase 3372cb0ffe779efd9b7507174c61d0e48822b5e2 (not a verified match for the installed vendor kernel):
- [GPU fault worker](https://android.googlesource.com/kernel/google-modules/gpu/+/3372cb0ffe779efd9b7507174c61d0e48822b5e2/borr_mali_kbase/mmu/backend/mali_kbase_mmu_csf.c) queues the fault for all scheduled non-MCU address spaces when no valid address space is available or the MCU owns it.
- [CSF handling](https://android.googlesource.com/kernel/google-modules/gpu/+/3372cb0ffe779efd9b7507174c61d0e48822b5e2/borr_mali_kbase/csf/mali_kbase_csf.c) propagates fault status and address to group notifications. A recipient can be idle. No origin can be inferred from the first userspace timestamp for status 0x00000088 and sideband all ones. The diagnostic event now records kind and sideband together with the timestamp and uses cs=-1 when no queue index is supplied.

### Matching Chrome profile, direct vs nested Wayland (VA disabled)

KWin --virtual with QPainter completed 12 document fullscreen rounds, but CDP reported gpu_compositing disabled_software despite the ANGLE PanVK renderer string. Forcing O2 on this platform fell back to defaults. Excluded this control from GPU comparisons.

Same physical desktop session, same diagnostic BO reuse driver, same Chrome profile and G5RpJwCJDqc navigation. CDP confirmed GPU compositing enabled and ANGLE Zink PanVK in both runs. Direct wayland-0 completed 12 rounds, PID 21697, 3674 kicks, 174 import records, no fault. Only three imports above 15 MB, all 30986240 bytes. Switching to KWin wayland-1 produced group fault 0x88 after seven fullscreen samples. PID 22874 imported 21 x 29421568, 9 x 30986240 and 18 x 34897920 bytes before its replacement. The 39321600-byte allocation seen in earlier failures is not necessary. Chrome retired 2318 successfully at 184681.756422368. All three queues were empty with extract=published=306176 at fault 184681.756955232. ASL reported present loss at 184681.756 (millisecond resolution, order unresolved) and KWin lost submit at 184681.762. Do not mix in the replacement GPU process 23592.

The direct path lacks the repeated large allocation size changes seen under KWin. Control window state before attributing fault to the consumer. These are page transitions, not decoded 4K validation.

### G2 window size and inner-shareable import control

PID 26946 reproduced 0x88 at 184794.403403168 after leaving maximized state without entering fullscreen. PID 28860 started at 1100 x 760 and completed 12 fixed-window and 12 alternating-size rounds with 105 imports above 10 MB. The same process then faulted at 185016.296465568 after seven document fullscreen samples. ASL present failed at .297 and KWin submit at .303. Allocation turnover alone did not reliably trigger the error.

With the same experimental BO reuse registry, adding COHERENT_LOCAL to imports changed returned flags from 0x500f to 0x580f. PID 735 completed 12 homepage / document fullscreen rounds with periodic reloads, then 16 without scripted reloads, reaching submission 5620 with 678 import records and no group fault. This is a candidate only. Test the import flag independently without the registry. YouTube returned LOGIN_REQUIRED before and after clearing the isolated profile HTTP cache and reloading with ignoreCache. Video width was zero. No 4K playback or decoding claim.

### 2026-12-15 — isolated G2 minimal import change, hardware decoding restored

Removed the experimental BO registry and ZINK_DEBUG=flushsync. The trace build requested BASE_MEM_COHERENT_LOCAL for kbase imports, returning 0x580f. The isolated desktop provided the real codec socket and driver directory. Chrome GPU PID 8508, ASL host 7655 and KWin 7977. No application source change.

- The radio playlist advanced to another ID. Testing the direct watch URL https://www.youtube.com/watch?v=G5RpJwCJDqc preserved the requested ID. At 185987.233 s Android reported c2.xring.av1.decoder output 3840x2160. The first 20 homepage/fullscreen samples all showed 3840x2160 and no ad. The media clock advanced only from 9.84 to 39.95 s, with several unchanged intervals. Browser totals reached 2283 frames, 1296 dropped. This includes background transitions. Do not treat this as steady state FPS.
- In the same GPU process, the local 3840x2160 30 Hz AV1 fixture completed 12 fullscreen cycles alternating with the homepage. Each 4.4 s sample recorded 97–129 video callbacks. Final counters 2169 total, 147 dropped. These callbacks do not measure physical presentation.
- A further 12 online cycles held fullscreen for 14 s. All samples matched ID, dimensions and non-ad state. Nine ended in player state 3 (buffering). The clock reached 107.32 s and counters reached 6381 total, 3003 dropped. No group fault or begin failure during these three tests. This does not establish smooth online playback.
- Youku served an 864-pixel-wide preview. Subsequent Bitmovin demo playback hit a distinct failure. XRING AVC started at 186489.780 (1920x800). Tokens 1–11 were submitted by .816, token 9 ready at .903, token 6 still outstanding. At 186498.672 the host decode readiness queue returned VK_ERROR_DEVICE_LOST while arming token 12. Token 6 became ready at 186498.721. A second AVC session started at 186501.562 (3840x1600). At 186503.393 host mali-event-hand TID 11468 crashed inside vendor libGLES_mali.so at 0x28bb5dc. VA surface 4 wait-for-reuse returned 0x26 at 186503.590618, after the signal. PanVK retired 92699 successfully at 186504.254. No 0x88 notification in this capture. Investigate the earlier decode queue loss independently of the display import change.

### 2026-12-15 — G2 clean build and isolated packaging check

Rebuilt all 1212 Ninja targets from the repository archives with panvk-kbase-local-import applied and the fault trace disabled. The isolated rootfs lacks CMake. Applied the same file(RPATH_REMOVE) operation with host SDK CMake 4.1.2 and verified no RPATH/RUNPATH with llvm-readelf. SHA-256 a6fd47bcd6ee1008297a741b5d8f4a0d45a81079e6c8661d21d3357b8ff156f7 matched the isolated ICD file, repository GPU asset and extracted assembleDebug APK asset. Chrome GPU PID 22315 mapped that isolated file. APK installation was not changed across users.

KDE host 20341 and KWin 20766. Initial online run interrupted by reloading a stalled page. In the completed repeat of 20 switches on G5RpJwCJDqc, twelve fullscreen non-ad samples reported 3840x2160, four had both clock progress and new video callbacks. XRING VP9 started at 187451.955 s, with 3840x2160 output at 187452.032. At 19.9935 s only 20.001 s was buffered. Seeking to 75 s initially kept the old buffered interval. Treat stalled samples as inconclusive for rendering.

The same GPU process then alternated the YouTube homepage with a 3840x2160 30 fps local fixture for 20 cycles. XRING AV1 started at 187593.836. All 20 fullscreen samples produced callbacks (minimum 104 over 4.4 s, average 28.34/s, max callback gap 219.7 ms). Browser cumulative counters including transitions were 3532 total and 184 dropped. The same Chrome GPU process and KWin survived, ASL still reported presentations and the Chrome log had no vaBeginPicture, 0x88, device lost or GPU process exit. No physical display pixel check was performed. The independent AVC readiness crash is still open. A standalone pool holding tokens 6, 10 and 11 for 8857 ms before submitting 12 did not reproduce it.

### 2026-12-15 — G2 导入修复，隔离 KDE 复测 YouTube 首页与 4K 全屏

- 同一 Chrome 会话、原片 G5RpJwCJDqc。先前三轮实际为 720p，已排除。读取播放器缓冲区后，反复播放已加载的 75–94 秒区间，每轮先切首页，再回正片全屏。20/20 轮均为非广告、3840×2160，播放时钟前进且结束时处于播放状态。每轮采样 8.1 秒，最少 367 次视频帧回调，回调开始后最大间隔 72 ms。浏览器计数差合计 10189 帧，掉 3 帧，包含跳转，不代表物理屏呈现率。
- 宿主 20341 在单调时钟 188089.678 s 配置 c2.xring.vp9.decoder，随后连续有输入和输出。结束时 188334.355 s 有 discarded an unknown buffer 记录。KWin 20766、Chrome GPU 22315 和宿主 PID 未变。Chrome 日志未匹配 vaBeginPicture、0x88、DEVICE_LOST 或 GPU 进程退出。实机加载的 G2、VA 及 libaslcodec 与工作区哈希一致。仅在用户 11 部署 G2 库，测试结束切回用户 0。
- Android 合成画面抽查 9 次，另有 6 次在采样前确认正片可见、全屏且宽 3840。后者中每次中央区域 192 个采样点有 191–192 个亮度超过 0.05，平均亮度 0.285–0.46，未见持续黑屏。抽样不排除单帧闪烁。
- 此轮支持保留 G2 导入内存的本地共享属性修复。旧版关闭 VA 仍能触发共享性故障，VP9 隐藏帧的复用超时 0x26 单独处理。故障广播没有给出具体访存指令。其他站点 AVC 就绪队列异常仍单独跟踪。

### 2026-12-15 · v0.1.15 正式包 4K HEVC 周期性停顿抽查

平板主用户覆盖安装 Release，APK SHA-256 为 bd74c3c55520ee678f164069f09ec37d3acadc41fd9c7cc93b40027127cb41d5。安装后进入桌面入口。首次初始化与覆盖升级共用 installWindowComponents，在写入版本标记前原子替换 PanVK G2 和 VA 驱动。未清空主用户复测首次安装。

当前 Chrome 播放 3840×2080 HEVC，宿主 5161，c2.xring.hevc.decoder 实例 4。122 个约 5 秒统计窗均为 Drop=0，平均每窗 119.51 帧。仅相邻两窗低于 112 帧，单调时间 189504.804 和约 189509.8 秒分别入队 87、79 帧，输出 88、76 帧。不能区分上游断供与反压，未见等周期反复降速。

189429.28 至 189489.54 秒录屏，邻近 12 个解码统计窗共 1442 帧。960×640 录屏 59.96 秒共 3825 帧，PTS 间隔中位数 14 ms、P99 36 ms、最大 53 ms。中央 576×210 降采样至 80×32 灰度，前后差均值超过 0.15 的变化共 1440 次。超过 99 ms 的变化间隔集中在 6.32–12.50 秒，最长两段仍检测到低幅度变化。连续运动筛选（两端差值大于 0.6，中间小于 0.25）未发现超过 97 ms 的间隔。录屏不覆盖上述两窗降速，无法排除偶发短顿挫。录屏采样和解码计数都不能替代浏览器实际丢帧统计或物理屏呈现时间。

## 2026-12-16 · Mesa 26.3.2 隔离回归

小米平板 Android 用户 11，Release APK SHA-256 为 1b6dc81bb3bf8d2b383e95098f9e9fdcfc0835fe24254d38af1f9cea7e337b93。干净源码打包与实测 APK 一致。

- EGL、GLX、GBM、Zink 和 Guest Venus 同步更新。保留 vtest 协议 5、DMA-BUF modifier、无 DRM 设备兼容和 MaliBridge 单独的 WSI 同步补丁。首轮未启用 GLES，浏览器 WebGL 失败，重编开启 GLES1/2 后复测通过。未启用全局 CPU 呈现。
- KDE 的 Chrome 和 Firefox 均读到预期 WebGL2 蓝色像素，1080p60 H.264 均收到 120 次视频帧回调，日志出现 c2.xring.avc.decoder。Firefox 第 120 次回调媒体时间为 4.75 秒，旧库对照 4.77 秒，Chrome 为 2.05 秒。回调不能替代物理屏帧率。
- Venus GLX 和 Wayland EGL 均报告 Zink / Mali-G2-Ultra-NX / OpenGL 4.4 Mesa 26.3.2。mpv 播放 180 帧，Wayland DRM 设备查询有警告，随后 VA-API NV12 硬解成功，直出 185、转写 0、持有 0。
- Blender 打开 1110×640 的 3D 视口，EEVEE 渲染 480×270 测试图，亮度范围 60–163。融合模式 Kate 独立窗口有缓冲挂载和释放，KWin 和 Plasma 同时存活。
- 首次部署及已有环境刷新共用 installMesa，七个文件到位后清理旧 Gallium。未清空正式用户重跑首次初始化。G2 PanVK ICD 与基线逐字节一致，独立 GLX 探测出现的 BadLength 留到下一轮排查。

## 2026-12-16 · G2 PanVK 927435d

- [上游变更](https://github.com/freefrank/mali-g2-panvk/compare/6c81aa8...927435d)。适配 XFB 补丁，保留 ASL 的精度控制、BC 纹理刷新、kbase 栅栏和 DMA-BUF 补丁。队列容量覆盖刷新命令及 u_trace 克隆。没有手动跳过 GPU 等待。
- 用户 11 同一 KDE 会话交替三轮，原 ICD 均先报 CreateSwapchainKHR / VK_ERROR_INITIALIZATION_FAILED，再报 X_GLXCreateContext / BadLength。新 ICD 三轮均通过。未定位到单一上游提交。移除诊断输出后重新链接验证。
- mpv 的 x11egl 和 wayland 各播放 120 帧 1080p60，均报告 MESA_PANVK 和 VA-API NV12，正常结束。Blender 3D 视口及 EEVEE 渲染通过。Chrome 和 Firefox 的 WebGL2 读回均为 RGBA 51/178/255/255，均收到 120 次视频回调。浏览器未逐进程确认 ICD，未测试长期设备丢失。
- 覆盖安装后 /opt/asl-gpu/libvulkan_panvk_g2.so 的 SHA-256 与构建清单一致。desktop-client 默认 GLX 返回 Zink / MESA_PANVK，KDE 与融合模式 Kate 同时运行。首次安装和升级共用 installWindowComponents，未清空环境实测新装。

## 2026-12-16 · G2 927435d · YouTube 4K60 切换

小米平板正式用户，Chrome 独立测试配置，ANGLE 报告 Zink / MESA_PANVK，KWin 会话使用 MaliBridge。播放 [Japan in 8K](https://www.youtube.com/watch?v=G5RpJwCJDqc)，指定 2160p，首页标签页 → 正片 → 网页全屏 → 还原共 20 轮，约 5 分 15 秒。每轮全屏段采样约 10.6 秒，两端均为非广告、3840 宽、前台全屏。切换瞬间未计入掉帧分母。

- Android 日志未见 VK_ERROR_DEVICE_LOST、0x88 或 vaBeginPicture 失败。KWin 18477 和 Chrome GPU 19252 进程保持。c2.xring.av1.decoder 硬解，NV12 会话退出 direct=0、transferred=19300、held=0，本次为转写路径。
- 全部窗口 11911 帧掉 236（1.98%）。第 1、7 轮媒体时间仅前进 6.03、1.81 秒，结束 readyState=2，共掉 185 帧，无法单凭此判定网络或驱动。其余 18 轮 11473 帧掉 51（0.44%）。后半程另按秒取连续可见全屏区间，97.247 秒内 5834 帧掉 36，约 59.62 fps，浏览器统计不代表物理呈现。
- 20 轮全屏段 CPU 均值（单核 100%）Chrome 进程组 61.0%、KWin 20.9%、ASL 图形进程 37.4%。按窗口起止均存在的 PID 统计。还原后 dumpsys meminfo Graphics 首轮/峰值/末轮 MiB，Chrome GPU 702/736/713，ASL 图形进程 628/665/628，关浏览器后 ASL 349。KWin 独立统计为 0，无法量化，共享内存不可直接相加。

## 2026-12-17 · 隔离 KDE 的 KWin 原生 G2 对照

小米平板用户 11，沿用已安装的 0.1.16 测试环境，G2 ICD 与 0.1.17 APK SHA-256 一致。保留外层启动和 GBM 设置，仅在 Plasma 会话环境选择 ICD。这里的原生指 KWin OpenGL 经 Zink 直接使用 PanVK，仍有外层 ASL 合成。通过 /proc 映射和 KWin supportInformation 区分 MESA_PANVK 与 ARM_PROPRIETARY。

- 仅换成 aef52ed 的历史 G2 库，复现停在启动页。KWin 主线程 do_sys_poll，ksplashqml 在，plasmashell 未启动。会话日志依次出现 zink: could not create swapchain、X11 Unsupported extension、XIO :0。日志共享，尚不能指定失败的是哪个进程或单一上游提交。
- 927435d 多轮进入桌面，去掉额外 ZINK_DEBUG=norp 也成功。G2 两次录屏 600、599 帧，MaliBridge 319 帧，缩至 180×120 的全图平均灰度 87–88，任务栏左侧采样无突变。短测日志未发现 0x88 或 VK_ERROR_DEVICE_LOST，不覆盖所有局部闪烁。
- 同一 G2 客户端 vkcube --wsi wayland --width 1050 --height 705 --c 2100。关闭录屏，CPU 按约 12 秒 /proc/stat 进程时钟差值，单核 100%。桌面层按 SurfaceFlinger --latency 第二列去重计时，非逐帧物理屏校验。Graphics 为 dumpsys meminfo 单次快照，不能直接累加为独占显存。

| KWin 后端 | 客户端 fps | 桌面层更新/s | KWin / 桥服务 / ASL x11 CPU | 对应 Graphics MiB |
|---|---:|---:|---|---|
| G2 | 89.48 | 73.39 | 41.9% / 0.1% / 39.2% | 269 / 0 / 354 |
| MaliBridge | 109.83 | 97.29 | 30.8% / 25.6% / 43.1% | 0 / 366 / 355 |

另一次带短录屏的窗口测试，桌面层分别为 73.69 和 91.01。原生 G2 更新率回退，保留正式版 KWin 使用 MaliBridge，应用使用合格 G2 的策略。后续对齐 KWin 的 Zink WSI blit、提交栅栏与外层采样，不跳过同步。已移除隔离启动脚本和历史库。

## 2026-12-17 · GPU API 对照与顶点存储

隔离用户 11，G2 Ultra MC16，Manet c6ffbdc5 与 G2 927435d，Zink 26.3.2。通过 ADB 部署启动脚本片段与 desktop-client，未覆盖正式 APK。测试代码见 [vertex-storage.c](../dependencies/runtime/gpu/diagnostics/vertex-storage.c)。在 KDE 的 Xwayland 编译运行，附加 visible 参数保留光栅化。

- Manet 默认 vertexPipelineStoresAndAtomics=false，GL_MAX_VERTEX_SHADER_STORAGE_BLOCKS=0。仅在识别到已验证设备的 Manet 路径使用驱动的 pan_enable_vertex_pipeline_stores_atomics 选项，保留 PAN_ARCH >= 13 限制和显式关闭值。开启后 Vulkan 返回 true、Zink 返回 16。8 次各 1024 点的 SSBO 写回逐值一致，原子计数 8192。手动 MANET 桌面客户端和融合配置函数均通过，未覆盖完整融合应用启动。KWin 维持 MaliBridge。
- AUTO 桌面客户端仍为 G2。单次 1024，8 次无中间屏障 8192，带屏障连续三次 15360，每次 glFinish 为 16384。数值写回正常。调用次数仅作诊断，需 Vulkan 原生对照确认是否为重复执行及规范影响。未跳过同步。
- 两驱动枚举差异待逐项功能验证，不能用扩展数推断。Manet 缺少 transformFeedbackDraw、transformFeedbackQueries、geometryStreams、pipelineStatisticsQuery、robustImageAccess2 和 descriptor heap。MSRTSS 因历史队列故障保持禁用。G2 未暴露 Manet 枚举的加速结构、光追管线、光线查询、片段着色率和 shader object。以上仅为候选缺口，不代表硬件都支持。

## 2026-12-17 · G2 延迟顶点着色重复写入与 API 功能验收

小米平板用户 11，KDE，应用 ICD 分别指定 G2 927435d + ASL IDVS 修复、Manet c6ffbdc5 + 顶点存储开关。KWin 继续用 MaliBridge。使用已安装的隔离系统及独立 ICD，未替换主用户 APK。

- 旧 G2 原生 Vulkan 单渲染区、逐次拆分、绘制间屏障、含尾屏障四组都是 8 × 2048。每个顶点有独立计数槽，8192 个槽均重复写入。Zink 分绘制计数为前七次各 2048、最后一次 1024。单独去掉屏障不能解决原生问题。
- G2 在 v15 无条件选 deferred IDVS。参考 [Manet 的 idvs_shading_mode](https://github.com/DsoTsin/mesa-manet/blob/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca/src/panfrost/vulkan/csf/panvk_vX_cmd_draw.c#L4931-L4950) 的写入限制，按实际执行变体的 writes_global 选择 early IDVS，覆盖直接与间接绘制。补丁沿用 Mesa 源文件的 MIT 许可。无全局写入的着色器保留原路径。未删屏障。对照重编只改变该条件，原生四组均 8192，缺失和重复均 0，Zink 八次各 1024。尚未单独追踪 Zink 最后一次的内部批次边界。
- 隔离工具链的共享库链接不完整时，静态 XCB 组合可打开原生 XCB 窗口，但 GLX 交换链失败并报 BadLength。相同目标文件动态重链后通过。正式脚本校验共享库依赖，错误时停止打包。
- 干净重编 SHA-256 为 9948ea5e62209c5b8aa4dc0a3245709b6538e44d4a182d9e2c309c527092dbe1。两套驱动各重复 3 次原生测试，均无重复或缺失，GLX 交换及 vkcube Wayland、XCB 各 90 帧退出码 0。Manet 仍有旧 kbase ioctl 警告。Gradle assembleRelease 通过，解包核对 ICD、x11-session、desktop-client 一致。更新图形安装标识，未重跑完整初始化或覆盖升级。

| 接口 | 实测驱动 | 检查与结果 |
|---|---|---|
| 顶点 SSBO 和原子操作 | 两者 | 16 个存储块，8 × 1024 计数正确 |
| 管线统计 | G2 | IA 顶点数及 VS 调用均为 8192 |
| 变换反馈、流查询、按字节数间接绘制 | G2 | 查询 3/3，12 字节，首次和间接均 7、8、11 |
| 几何着色器非零输出流 | G2 | stream 1 查询和捕获通过 |
| robustImageAccess2 | G2 | RGBA32UI 有效位置正确，左右越界都读零 |
| Descriptor Heap | G2 | 存储缓冲描述符写入、绑定、着色器映射和四组读回通过 |
| MSRTSS | G2 | 4× 解析至单采样图像，256 个像素全部匹配。Manet 仍禁用 |
| 可变着色率 | Manet | 16×16 画面 1×1 和 2×2 分别执行 256 和 64 次片段着色 |
| 加速结构、Shader Object、光线查询 | Manet | 三角形 BLAS 和 TLAS 创建，计算着色器对象查询分别命中、未命中 |
| 光追管线 | Manet | 光线生成、最近命中、未命中、着色器绑定表及 vkCmdTraceRaysKHR 返回 1、2 |

这些是按驱动验收的功能子集。没有跨驱动拼接单个逻辑设备，也没有把另一驱动独有的能力位强行打开。未做 CTS 认证。参见 [复测脚本](../dependencies/runtime/gpu/diagnostics/check-graphics-api.sh)。

### 2026-12-17 · V15 两套 ICD 交叉验收

小米平板隔离用户 11，KDE 保持原合成后端。每次显式指定一个候选 ICD，运行 [check-graphics-api.sh](../dependencies/runtime/gpu/diagnostics/check-graphics-api.sh)。测试针对应用侧 Vulkan 和 Zink，未切换 KWin 本身，未做性能对比或完整 CTS。

| 核对项 | G2 927435d + ASL | Manet c6ffbdc5 + ASL |
|---|---|---|
| 着色器对象，SPIR-V 与二进制重载 | 新增，通过 | 通过 |
| 管线分片率，16×16 区域 | 新增，通过 | 通过 |
| robustImageAccess2，1×1 RGBA32UI | 通过 | 新增，通过 |
| 变换反馈查询，流 0 | 通过 | 新增，通过 |
| 字节计数间接绘制 | 通过 | 新增，通过 |
| 几何流（点输出） | 通过 | 新增，通过 |
| 管线统计 | 直接、间接和混合查询通过，阶段覆盖有限 | 未开放 |
| 描述符堆 | 存储缓冲通过 | 存储缓冲与加速结构通过 |
| MSRTSS | 按需分配，2/4/8/16× 通过 | v15 按需分配，2/4/8/16× 通过 |
| 加速结构、光线查询和追踪管线 | 缺少 BVH 构建、遍历和命令实现 | 命中、未命中均通过 |

G2 首次加入管线速率时，Bifrost 遇到 load_frag_shading_rate 崩溃。实现 primitive flags 位 11 到 8 的读取后，1×1、1×2、2×1、2×2 的实际执行次数依次为 256、128、128、64，速率码为 0、1、4、5。仅新增管线级速率，未开放图元和附件速率。两侧顶点原子四种屏障组合各 8192，漏算和重复均为 0。图像左右越界写后中心仍为 (1,2,3,4)，越界读取为零。反馈查询为 3/3，12 字节，值为 7、8、11。查询单测跳过间接绘制，两套 ICD 另测间接绘制通过。

两侧 Wayland 和 XCB 各跑 vkcube 45 帧，四次退出码均为 0。Manet 仍有 CS_QUEUE_GROUP_CREATE ioctl 警告。未逐帧检查窗口像素。Release 未签名包内两份 ICD 的 SHA-256 与隔离测试及 mesa-assets.json 一致。G2 通过 graphicsBuild 更新，Manet 由 GraphicsBackend 按 APK 更新时间重新部署。未覆盖主用户。当前仍需保留两份 ICD。

#### Manet 字节计数间接绘制

隔离用户 11 在同一条命令缓冲中捕获、同步并调用 vkCmdDrawIndirectByteCountEXT。Manet 用计算队列在 GPU 上转换字节计数，再把完整绘制命令交给顶点队列。两套 ICD 的计数均为 12 字节，步长 4，偏移 0、4、12 的二次捕获分别为 (7,8,11)、(7,8,0)、(0,0,0)。写入与生成的图元查询均为 3。两套完整探针返回 0。Manet 本次变更仅在 v15 启用。

几何着色器的流 0 另测 gs0。原 Manet 间接几何绘制跳过反馈，新版在 GPU 的光栅参数块就绪后读取索引地址和数量，直接和间接捕获均为 (7,8,11)。隔离试开 geometryStreams 时，去掉间接绘制仍观察到流 1 查询 0/0，G2 对照为 3/3。Manet 的 poly_nir_lower_gs.c 在 lower_vertex_output_instr 中丢弃非零流，查询状态也只保留一份。该轮正式构件限制为单流，后续复测见下。未单独验证细分后接几何着色器的组合。

#### Manet v15 多流点输出

G2 对照，隔离用户 11。为每条流分配独立的索引区，保留原交错顶点编号，流 0 供光栅化。按变换反馈缓冲所属流选择写入目标，分别累计查询和偏移。直接、间接流 1 均捕获 7、8、11。一次绘制同时输出流 0 和另一条流（逐次使用 1、2、3），流 0 始终 3/3、12 字节，另一条 2/2、8 字节、101 和 103。流 1 容量限制为 4 字节时，查询 1/2，只有 101 写入，流 0 仍为 3/3。两个 ICD 的完整功能脚本返回 0。不声明多流线、三角形或可选光栅化流。未覆盖完整 CTS。

#### 2026-12-17 隔离用户 11，Vulkan API 互补

- G2 开启统计后直接绘制返回 8192/8192，原间接绘制返回 0/0，着色器实际执行 8192 次。修复后在 GPU 上读取间接记录，四种屏障组合均为 8192/8192，漏写和重复均为零。混合查询的计算调用数和原子写入分别为 56/56、104/104、152/152、200/200。仅覆盖非索引点绘制和计算，未据此声明索引复用、重启、几何输出、裁剪和片段统计准确。
- 两侧按图像、采样档位共享内部缓冲，在首次录制对应附件时绑定，销毁图像时释放。1364×669 RGBA8 的 G2 对照组预估与创建后查询均为 115388416 字节，修复后两侧均为 4427776，与未加 MSRTSS 标志的基线一致。16×16 从 36864 降至 4096 字节。以上为初始需求，不含使用后追加的缓冲。2×、4×、8×、16× 各三次解析，每次 256 像素全部匹配。未解除 Zink 独立保护。
- Manet v15 描述符堆存储缓冲四组各 8192 次，普通查询、堆内 TLAS 地址查询、光追管线均返回 1,2（命中、未命中）。两侧 check-graphics-api.sh 返回 0。未做完整 CTS，未覆盖所有图像与采样器组合。Manet 仍缺管线统计，G2 仍缺光追，不能删除任一 ICD。

#### 管线统计的独立负例

在 check-graphics-api.sh 的编译目录内运行以下附加用例，需选中相应 ICD。主脚本通过不代表这两项通过。

- G2 的 `./probe stats-fragment` 返回 1。16×16 满覆盖下 1×1、1×2、2×1、2×2 的片段着色器原子写入为 256、128、128、64，四个片段查询均返回 0。未将估计值移植给 Manet。
- Manet 的 `./probe region` 固定 1×1 着色率，1、3、5、7 边长的正方形原子写入分别为 1、9、25、49。ARM 区域计数器 0x10024 分别为 1、4、9、16，与光栅四像素组数相同。本用例返回 0 只验证实际写入量。不能用固定乘数还原有效写入，也未验证查询区间跨越渲染批次、辅助调用或提前深度测试的统计语义。
- 本地未签名 Release 的 Manet SHA-256 为 `10574fd044c73956e0926b979e877ec4434238c0850a6113d71da5c50a78e334`，G2 为 `c6094f8c2cecce22549aa6f8c99f5aa07c7dab48f08763cfb347013d4086511e`。两者与隔离实测文件及资源清单一致。Manet 的七个补丁对固定上游源码按构建顺序逐个零模糊应用通过。

### 2026-12-17 · Manet / G2 流水线统计隔离验收

平板用户 11，关闭 Mesa 着色器缓存，分别指定单个 ICD。候选补丁位于
`dependencies/runtime/gpu/diagnostics/experimental-{manet,g2}-stats.patch`，
以当前两套已打补丁的驱动为基线。Manet 的 GPU 查询拷贝参考 JimVulkan/mali-panvk
6dc24ce 的 csf/panvk_vX_cmd_query.c（Mesa MIT）。未接正式构建。

- QA270 → 271：渲染过程中结束片段查询时，CPU 读回正确，但 GPU WAIT 拷贝可能读到 0。
  两端在复位及等待拷贝前同步片段队列的延迟发布，32/64 位拷贝及 CPU 结果一致，可用位均为 1。
- QA276 → 277：Manet 预处理后插入顶点统计得到 16384，应用计数为 8192。
  改在 pan_postprocess_nir 前插入，直接、间接及混合查询的 IA 顶点与 VS 调用均为 8192，
  计算调用依次为 56、104、152、200。候选库 SHA256 为 78a320221c7689e950647f3e6c3de62bfe780c93808a3488fbd4bba8fba63b19。
- QA279：两端运行 `ASL_TEST_PIPELINE_STATS=1 bash check-graphics-api.sh manet` 或将最后参数换成 g2 均通过。
  16×16 区域四档片段着色率得到 256、128、128、64。渲染内只统计第一次绘制得到 1、9、25、49。
- 尚缺几何、裁剪、细分阶段完整统计及索引重启等边界验证。需验证未开启查询的着色器行为和缓存复用。
  G2 光追仍缺失。以上结果不能作为完整 Vulkan 一致性或单驱动替换依据。

#### QA280–284 · 索引图元重启

在各自的 experimental-*-stats.patch 后应用同目录的 experimental-*-restart.patch。
平板用户 11 上，stats-restart 每次绘制从 firstIndex=1 开始，两个 512 顶点的三角带中间插入一个重启索引，重复绘制 8 次。
原先两端按原始索引数量统计为 8200 顶点、8184 图元。改为读取索引并分段后，16/32 位直接和间接绘制均为
8192 顶点、8160 图元，顶点写入无缺失、无重复。QA284 打开 ASL_TEST_PIPELINE_STATS 后两端完整脚本通过。
仅隔离验证。未覆盖 8 位索引、大规模索引缓冲和间接计数绘制。当前单线程分段扫描在大绘制下有长时间占用 GPU 的风险。

#### QA288–294 · 几何着色器调用和输出图元统计

隔离用户 11，在 experimental-*-stats.patch 和 experimental-*-restart.patch 之后依次应用对应驱动的 experimental-*-geometry.patch。
Manet 在 Poly 克隆动态输出计数着色器后记录主阶段的调用与有效图元，避免辅助执行重复统计。
G2 在排除超出实际绘制范围的线程后计数，按发射点或有效条带长度累加，查询结束保留 GPU 写入的两个槽位。

| 实测项目 | Manet | G2 |
| --- | --- | --- |
| stats-geometry 动态点输出 | 3 次调用，4 点 | 3 次调用，4 点 |
| 变换反馈回读 | 16 字节，7、9、10、11 | 16 字节，7、9、10、11 |
| stats-strip 无变换反馈，三角带分别发射 4、5、4 顶点 | 3 次调用，7 个三角形 | 3 次调用，7 个三角形 |
| QA294 关闭着色器缓存并启用 ASL_TEST_PIPELINE_STATS=1 | PASS | PASS |

QA293 测试部署通配符未展开，未运行新增着色器，QA294 使用显式文件名重新部署。
尚未覆盖多流几何统计、间接绘制、与曲面细分联用或缓存跨版本复用。候选补丁未进入正式构建。

#### QA295–302 · 曲面细分流水线查询

在对应 experimental-*-geometry.patch 后应用 experimental-*-tess.patch。平板隔离用户 11。
测试在控制着色器每个面片的第 0 次调用累加一次，在求值着色器每次执行时累加一次，独立读回 SSBO 对比 Vulkan 查询结果。

- QA295/296：Manet 两个统计槽均为 0。G2 按输入控制点数估算求值次数，等级 1 刚好吻合，等级 2 单面片查询为 3，着色器实际为 18。
- QA301：按面片序号循环设置等级 1、2、3，依次绘制 1–4 个面片。Manet 求值次数为 3、10、22、25，G2 为 3、21、60、63。两端面片数与求值次数逐项等于各自着色器 SSBO。G2 按细分索引执行，Manet 的执行次数不同，此项未比较光栅化像素。
- QA302：ASL_TEST_PIPELINE_STATS=1，禁用着色器缓存，Manet 和 G2 的 check-graphics-api.sh 均返回 0。仍须验证裁剪计数、组合查询及缓存兼容，暂不发布。

#### QA303–309 · 组合查询和磁盘缓存

平板用户 11。在 G2 的 experimental-g2-tess.patch 之后应用 experimental-g2-stats-sync.patch。
stats-packed 将 IA 顶点、IA 图元、TCS 面片、TES 调用放入同一次查询，对照 CPU 64 位读回和 GPU 32/64 位拷贝与可用位。
stats-geometry、stats-strip 同步增加了 GPU 拷贝检查。

- QA303–305：G2 可用位为 1，CPU 读到 63 次求值，GPU 两种拷贝都为 0。单独等待计算队列未解决。Manet 通过。
- QA306–307：G2 在发布几何和细分统计前加入顶点队列到计算队列的依赖。两端三项测试均通过，首轮与缓存命中复跑结果一致。G2 更新后首次组合查询 0 命中、6 未命中，再跑 6 命中、0 未命中。
- QA309：同一隔离缓存目录连续两轮运行 ASL_TEST_PIPELINE_STATS=1 的 check-graphics-api.sh，Manet、G2 各两次返回 0。未验证任意旧版本缓存迁移。
- 候选库 SHA256 为 Manet c85f82ad7dcf20bcf9da0972811a5c97693fa3ccb0c4dc8536f5ba68625c14d3，G2 98b72e9bee967af20009045fd7250a3f63c0cf03ae6718715118253b9a613c31。未进入正式构建。

#### QA311–315 · 正式库到候选库的缓存兼容与裁剪负例

隔离用户 11，显式指定单个 ICD，使用同一临时 MESA_SHADER_CACHE_DIR 和相同 vertex-storage.spv。
旧库执行 `./probe plain - old.bin`，再用候选库执行 `./probe stats old.bin next.bin`
和 `./probe stats next.bin repeat.bin`，每次校验输出缓存头 UUID、四种屏障下的逐顶点写入和计数。

| 驱动 | 正式库 UUID | 候选库 UUID | 旧缓存大小 |
| --- | --- | --- | --- |
| Manet | 840786843b4cbba1adb4da72153755b5 | f8dbc1c4c83e78804dfc58132c515f3c | 11932 B |
| G2 | c637fa94e1502a4e71555d8899f224f3 | 6b11addfb269a76be41757d54e5f76ed | 23892 B |

两端首次传入旧缓存均有 2 次磁盘未命中，复跑无磁盘查询。两次测试各 24 组顶点写入均无遗漏、无重复，候选库计数均为 8192/8192。只覆盖当前正式资产到 QA309 候选库的这条升级路径。

QA312 新增 ASL_TEST_CLIPPING=1 单独验收项，当前两端均失败。可见三角形 66 个片段，近面外、远面外、右侧外各 0 个片段。
Manet 四轮裁剪输入/输出均 0/0，G2 均 1/1。片段计数仅用来核对场景，不用于推算裁剪数量。
未发现可直接复用的逐查询裁剪计数接口，不将全局性能计数器当成查询结果。暂不启用候选统计补丁。

#### QA317–326 · 直接绘制的裁剪统计（隔离候选）

在 QA309 的补丁序列后使用对应的 experimental-*-clip.patch。着色器保留裁剪前位置，
顶点队列完成后由计算队列对齐次坐标做六平面裁剪。测试通过 ASL_TEST_CLIPPING=1 和 ASL_TEST_PIPELINE_STATS=1 一起运行。

| 场景 | 两端输入/输出图元 | 两端片段写入 |
| --- | --- | --- |
| 完全可见 | 1/1 | 66 |
| 近面外、远面外、右侧外 | 各 1/0 | 各 0 |
| 一个顶点在近面外 | 1/2 | 51 |
| 两个顶点在近面外 | 1/1 | 15 |
| 三实例，中间实例在外 | 3/2 | 132 |
| 三实例，末实例切成两片 | 3/4 | 183 |

QA318 Manet 的 Kraid 拒绝 load_vertex_id_zero_base，改用顶点 ID 减 firstVertex。
QA323 两端原有 XFB 测试崩溃。QA325 排除 XFB 与非 IDVS 变体后，平板用户 11 开缓存连续两轮两端均 PASS。
Manet SHA256 为 11f30c64c8a2178fa7a61ab305a3eb27e4c127c29ab4ce073744f03ba70be810，G2 为 5252293d4f66e3e2f9d1ad64c09a37676801dca2b8cdfd5b0c419c81f653a572。

仅验证直接非索引三角形列表。仍缺索引、间接、条带、GS/TES、用户裁剪面和非默认深度裁剪等路径。
排除变体未写入位置时不能消费暂存区。单线程裁剪和大绘制临时分配需处理，禁止按完整能力发布。

### QA328–331 直接索引裁剪统计（隔离验证）

在两端 experimental-*-clip.patch 之后应用对应 experimental-*-clip-indexed.patch。
按索引数量建立 GPU 查找表，位置写入使用首次出现的槽，裁剪按原始顺序重放。重启标志独立处理。
ASL_TEST_CLIPPING=1 新增 stats-clip-indexed，使用 firstIndex=1、负 vertexOffset、firstInstance=5、
16/32 位稀疏索引、哈希碰撞及重启后复用同三个顶点。八组输入/输出图元计数分别为
2/2、2/0、2/0、2/0、2/4、2/2、6/4、6/8，最后一组两端均有 366 个片元调用。
用户 11 实机 QA329 单项通过，QA330 两轮图形检查均通过，QA331 核对两端日志。
Manet SHA256 60c60c4c3e4be1707794c2c27e3615833eb6d3655d48c3c3e49a07f51c2e9c3f，
G2 SHA256 9d370f86e0671193b84b022869a48ec30398faa9863ad257dc959e84c0dbb1f4。

仅覆盖每个重启段一个三角形。未验证长条带和 8 位索引。间接绘制、GS/TES、
未插桩变体的暂存区保护、计算预处理与索引生产者的同步仍待处理。保留隔离补丁，正式包不启用。

### QA332–336 着色器变体与长条带（平板用户 11）

在两端 experimental-*-clip-indexed.patch 后应用 experimental-*-clip-variant.patch。
编译时只在插入位置写入时标记硬件变体，序列化该标志并更新缓存 UUID。未标记的变体不分配裁剪暂存区。
ASL_TEST_CLIPPING=1 增加 8 位索引的 130 顶点条带。三种绘制各 8 组，同时核对统计和片元计数。
QA334 两端各两轮 check-graphics-api.sh 通过，包括 XFB 和 Zink 原子累加 8192。
长条带最后一组为 384/512、23424 次片元调用。QA336 两端各两次单测均命中磁盘缓存 4 次，未命中 0 次。
Manet 仍报告 CS_QUEUE_GROUP_CREATE 0xc078803f 返回 ENOTTY，测试未中断，尚未核对回退路径。
Manet SHA256 3fc01eb916a76bbd8ba8d290e12e8f7b716e860518fa633b26866f88830ccb0a，
G2 SHA256 13ac915635e5c21c11d8bf3290a166a6ff8876ab7e70d1b02ae59a373da3b9df。
仍需验证设备端生成索引的同步、间接绘制、GS/TES 及 XFB 同时启用裁剪统计。未合入正式驱动。

### QA337–342 GPU 生成索引与跨队列同步（隔离）

在 experimental-*-clip-variant.patch 之后应用 experimental-*-index-sync.patch。
目标索引区先填重启标记，再由计算或片元着色器写入真实索引。应用仅声明写入到索引读取的屏障。
QA337 计算生产者两端通过。QA338 测试程序重复销毁模块，修正后 QA339 仍复现两端首组
裁剪统计 0/0、片元 132，期望 2/2。顶点队列已等到片元写入，计算预处理未继承该依赖。
QA340 在计算读取前接入顶点队列等待后，两端均通过。QA341 单独查询输入装配，
Manet 首组 0/0，G2 为正确的 6/2。Manet 补齐重启索引统计的独立等待，裁剪预处理已有等待时复用。

QA342 用户 11，ASL_TEST_CLIPPING=1 和 ASL_TEST_PIPELINE_STATS=1，连续两轮两端通过。
三实例末组裁剪 6/8、输入装配 18/6，片元 366。Manet 的队列创建 ENOTTY 警告仍在。
Manet SHA256 287c557c38d981d541ddbe492a28e7999da8d803aee91731ab5500e0998ec1f0，
G2 SHA256 8f11fd907025385ba1ff67c55aafec057442723e669b03a228bbf29f8a7e465a。
覆盖同一命令缓冲内的直接索引绘制。间接、跨提交和 GS/TES 等组合仍未验收，未发布。

### QA343–346 同队列跨提交和单条间接绘制（隔离）

QA343 片元着色器写索引并在第一次提交发出二值信号量，第二次提交只在 VERTEX_INPUT 阶段等待。
两端直接绘制均通过。QA344 换成单条索引间接绘制后，输入装配和片元正确，裁剪统计全为 0/0。
原因是录制时直接跳过间接命令。两端在 experimental-*-index-sync.patch 后应用
experimental-*-clip-indirect.patch，GPU 执行时读取记录的数量、实例数及 firstIndex，生成位置缓冲头和索引映射。
QA345 末组输入装配 18/6，裁剪 6/8，片元 366。QA346 非索引间接命令后追加零实例绘制，
末组裁剪 3/4，片元 183。用户 11 两轮 check-graphics-api.sh 两端均通过，Zink 原子累加 8192。
Manet SHA256 59c9b8fd0775f8669078e5020460665d4500c78396cebf35dc6d3d60f3270785，
G2 SHA256 deeb4477e80022b8292bba241f32cb6ec1848e7361158e38902c74cbefde977a。

间接命令由 CPU 填写，GPU 生成索引。仅验证同队列、单条命令。每条间接命令固定预留 16384 个位置，
顶点或索引数乘实例数超过容量时漏计，多记录、动态计数、跨队列、GS/TES 未验收。不得作为完整能力发布。

### QA347–351 多记录间接绘制与动态计数（隔离）

两端在 experimental-*-clip-indirect.patch 后应用 experimental-*-clip-multi.patch。
保持一次多记录绘制，计算队列为各条记录生成位置偏移和索引表，顶点阶段按 DrawID 读取。
QA348 用 CPU 填写命令，QA350 改为先由片元着色器写入索引、四条 24 字节步长的命令及计数。
后一次提交在 DRAW_INDIRECT 和 VERTEX_INPUT 等待。中间空记录仍占用 DrawID，第三条以
DrawID=2 和 InstanceIndex=8 控制输出。两端固定三条命令首组 3/3、198 片元；
计数 12 限制到 4 时 4/4、264 片元，计数零时 0/0、零片元，计数 3 末组 7/9、432 片元。
用户 11 上 QA351 两端各两轮 check-graphics-api.sh 通过，Zink 原子累加 8192。
Manet SHA256 09814f6e2529fc449b8fd27e72c6fd1afc4e43248cddd7d7739e359a4f325e14，
G2 SHA256 a6cb41b2cd45e8f5b7b4955c5de5169b779e88b24281306d5d3b5e90876360a2。
当前 16384 个位置由一次间接绘制的所有记录共享，超过剩余容量的记录会漏计。
未验证跨队列、GS/TES 裁剪及完整 CTS，禁止按完整查询能力发布。

### QA352–359 双图形队列（仅此项合入正式构建）

用户 11 实机 QA352 枚举图形队列族 0，Manet 为 2，G2 为 1（flags=7）。
G2 原有 alloc_wls 在设备只有一条队列时共享工作组内存，多队列时使用各命令缓冲的分配。
panvk-g2-dual-queue.patch 移除 v15 kbase 的单队列特例，按原有 v10+ 分支提供两条队列。

QA353–355 两端各创建两个独立 VkQueue。队列 1 写索引、绘制记录和计数，队列 0 等待二值或
时间线信号量并绘制。时间线也覆盖先提交等待再提交信号，逐轮核对计数器。
两队列不相互等待的计算测试交替提交顺序，每轮核对 8192 个结果，共 32 轮。
这验证了读写正确性，未测量硬件是否并行执行。

QA357 从正式归档和正式补丁清单干净构建，未加入 experimental-*。
QA358 ASL_TEST_DUAL_QUEUE=1，两轮 G2 图形回归通过，双队列三个绘制用例末组均为 432 片元。
正式资产 SHA256 ecc4c19754261cd7f0b39a1e301589c753ff74a911ada331ab62039659545fa8。
更新 mesa-assets.json 和 graphicsBuild api4，沿用 sharedRuntimeFiles 安装路径。未重装主用户。
QA359 隔离版另开 ASL_TEST_CLIPPING=1 ASL_TEST_PIPELINE_STATS=1，两端各两轮通过。
只验证同一队列族的跨队列提交，未覆盖不同队列族所有权转移或完整 CTS。

### QA360–364 曲面细分后裁剪统计（隔离）

QA360 两端均绘制 28、56、84、112 个片元，裁剪查询却全为 0/0。
在 experimental-*-clip-multi.patch 后应用 experimental-*-clip-tess.patch。
G2 在顶点队列使用 TES 按索引顺序生成的位置，按实际生成数量排除填充槽。
Manet 在 TES 转为硬件顶点阶段后使用细分器输出的索引和间接绘制记录，复用裁剪前后处理。
两端 TES 评估次数不同，不能按评估次数统一推算三角形数。

QA361–363 三角形等距细分，等级循环 1、2、3，累计 1、7、20、21 个图元。
奇数编号曲面移出近裁剪面后，输出为 1、1、14、14，末组片元由 112 降至 56。
用户 11 QA364 两端各两轮图形检查通过，开启管线统计、裁剪和双队列测试。
Manet SHA256 7dc144b28081d06ea6b6ea24f19d299f77793e1b9bf03362c2d0b80a9d968a53，
G2 SHA256 9fe1cec8e2fbfa57bfb52abb138fe816a56088ae2bc463ab0cd76962655cf243。
尚未覆盖 GS、四边形、等值线、超容量和非默认裁剪状态，未合入正式驱动。

### QA365–370 · 隔离用户 11 的几何与细分裁剪统计

QA366 两端均有片元输出，几何着色器裁剪计数却始终为 0/0。Manet 改为使用视口变换前的坐标及实际索引数，G2 从生成的列表读取位置并跳过重复索引填充。补丁 experimental-{manet,g2}-clip-geometry.patch 接在 clip-tess 后，仅用于隔离构建。
QA369 三角形条带可见、完全裁掉、无输出、部分裁剪四组累计结果均为 1/1、2/1、2/1、3/3，片元数 66、66、66、117。QA365 四边形末组 30/20，等值线末组 15/10。
QA370 两端各两轮通过，包括双队列和 Zink 原子累加 8192。Manet SHA256 dea985009ed8db7ec8251ffe594d45e79c613fcb31978a9d80361d6d6b608203，G2 SHA256 1acc8a61f63c653b26eb1d5fc9cc72f11e70c026e7704d594ebb18b3c7b3f49a。
仍需验证 GS 点和线、间接绘制、TES 串联 GS、超容量及非默认裁剪状态。G2 当前跳过 GS 点统计。未启用正式版管线统计。

### QA371–377 · G2 几何着色器点列表填充修复

平板隔离用户 11。QA371 声明最多 5 个点、实际只发射 1 个时，G2 的片元原子计数为 5，Manet 为 1。未使用槽指向首个点，该点被写入后填充也参与光栅化。G2 在生成的点列表中使用重启索引跳过空槽，普通应用索引不变。
QA372 两端点和线统计均通过。QA373 两轮包含空输出、完全裁掉、单点与满 5 点输出，累计裁剪 7/6，片元 6。额外统计补丁 experimental-g2-clip-points.patch 在 clip-geometry 后应用，仅供隔离验证。
QA376 从正式源码包重编，仅加入 panvk-g2-point-padding.patch。QA377 两轮关闭实验性统计，raster-points 均得到 1、1、1、6，双队列 WLS、图形同步、原子累加 8192 和 G2 基础回归通过。正式资产 SHA256 58450185a66e8105ecdc0afcea9c40c81b1531a3bd2b763bd8c539d5e3da0758，graphicsBuild api5。仍需验证间接及细分串联几何输出，未宣称完整 CTS 通过。

### QA378–384 · 间接绘制、细分串联几何与深度钳制

隔离用户 11。QA378 单阶段间接绘制两端共 12 组通过，QA379 细分串联透传几何着色器的直接和间接绘制共 16 组通过。通过 vkCmdUpdateBuffer 在命令流中写入绘制参数，核对裁剪前后数量和片元原子计数。QA380 复制着色器时通配符未展开，改用显式路径后 QA381 两端各两轮通过。
QA382 深度钳制开启时两端仍按六个面计算，索引绘制实际 132 个片元却报告 2/0。experimental-{manet,g2}-clip-depth.patch 跟随当前深度裁剪状态，关闭深度裁剪时保留 XY 四个面。QA383 非索引及索引均通过，QA384 扩展至间接绘制，常规检查两端各两轮通过。
单独失败项 ./probe stats-clip-capacity depth-clamp 在两端分别得到 5461/5461、0/0、1/1，片元 360426、360492、66。第二项需 16386 个位置，超过 16384 时 helper 跳过整条记录，期望 5462/5462。该失败用例单独执行，未计入通过项。管线统计仍仅在隔离版启用。

### QA385–387 · 间接绘制裁剪统计容量

隔离用户 11。experimental-{manet,g2}-clip-heap.patch 接在 clip-depth 后。首次遇到需要间接裁剪统计的绘制时，按命令缓冲区申请 128 MiB 地址空间，请求 ALLOC_ON_FAULT，在 reset 和销毁时释放。GPU 按实际有效记录计算位置总数，再紧凑排列索引表。没有测量实驻页数。
QA386、387 原失败项 5462/5462、360492 片元，两端一致。QA387 新增 32/16 位索引和重启，三次依次 10922/10922、10924/10924、2/2，片元 720852、720984、132。两项已加入 ASL_TEST_CLIPPING。含深度钳制、阶段组合、双队列的检查两端各两轮通过。
Manet SHA256 2db8ac370b35d591747ab9016755f1d23134f1950993141aa919d79447a485fb，G2 SHA256 d9b842f9c10ddb5aead71bd9e52dd88f760dcbd188b487d9e92556fb574cbdc6。
仍有上界：扣除命令头和裁剪暂存后每位置预留 16 字节，有索引时按 36 字节估算。超出堆上限的记录仍会跳过。尚未验证同时提交同一命令缓冲区的隔离性、用户裁剪面和超大批次；统计补丁暂不进入正式构建。

### QA388–399 · 整数指令与 maintenance11

用户 11 隔离环境，两套实验 ICD 的 vulkaninfo 枚举差集显示 G2 多报 VK_INTEL_shader_integer_functions2 和 VK_KHR_maintenance11。枚举差集仅作定位。Manet 还独有光追、张量、部分着色率等能力。
QA393 Manet 只打开整数功能位时 Kraid 在 imul_32x16 崩溃，G2 通过。QA395 在 Kraid 启用 Mesa 的 lower_mul_32x16，按有无符号提取低 16 位后相乘。QA396 从 c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 加正式八个补丁独立构建，不含实验统计。QA397 两端正式配置各两轮，通过 spirv-as、spirv-val 后对照 CPU 检查 14 条指令、9 组输入的标量与四分量向量，每轮 630 个值，双队列 WLS 和基础图形回归通过。
Manet 仅 v15 开放整数扩展，资产 SHA256 6b5489dbffa651baf53d222e6547dcec5b9156280ad745a2c17014e429006db2，graphicsBuild api6。参考 [Khronos 整数扩展规范](https://github.khronos.org/SPIRV-Registry/extensions/INTEL/SPV_INTEL_shader_integer_functions2.html)。
QA399 使用 Mesa 自带头文件编译，实验 Manet 增加队列属性回填，两端首队列族最小和最优传输粒度均为 1×1×1。单队列族并发缓冲、图像和单层数组视图供非数组着色器读取通过。反向视图、独立描述符集等尚未验证，maintenance11 未纳入正式构建。[扩展要求](https://docs.vulkan.org/refpages/latest/refpages/source/VK_KHR_maintenance11.html)

### QA400–403 · 单层视图和独立描述符集

QA400 在平板用户 11 验证单队列族并发缓冲和图像、最小及最优传输粒度 1×1×1、单层数组与非数组视图双向读取、独立描述符集跳过第 0 组绑定第 1 组。原子写回每组 8192 个结果，无漏写或重复。
QA401 在 QA396 源码基础追加第九个补丁。QA402 两端正式配置各通过两轮，未启用实验统计。复测用 ASL_TEST_MAINTENANCE11=1 和固定 Mesa 源码的 include 目录。Manet SHA256 fe7ba1355b39f98427a8e5a60554ec0969a59749b58ac92904c9aaa0b8253ee1，graphicsBuild api7。
QA403 vulkaninfo 设备扩展名 Manet 208 个、G2 192 个，G2 独有 0 个。Manet 独有 16 个，涉及视口索引、低精度浮点、光追、张量及工具等。名称覆盖不保证功能位、限制和行为相同，以上为抽测，未跑完整 CTS。

### QA404 · 顶点着色器选择视口

隔离用户 11，沿用 QA402 两份 ICD。ASL_TEST_VIEWPORT_INDEX=1 开启回归。两个实例分别写 ViewportIndex 0 和 1，片段着色器按索引输出洋红和绿色，4× MSRTSS 后读取 16×16 RGBA8 图像。两份 SPIR-V 已校验。Manet 三次各 256 像素无差异。G2 的 multiViewport=1、shaderOutputViewportIndex=0，返回 77，未绘制，不能计为通过。现有 G2 的几何着色器视口变换不能直接覆盖无几何着色器的管线。

### QA405–420 · G2 视口索引隔离验证

- QA406–408 顶点阶段存在 ViewportIndex 变量，outputs_written 尚未反映该变量，右半屏缺 128 个像素。QA409 直接加载输出触发编译器 Unhandled intrinsic load_output，QA413 改用 nir_lower_io_vars_to_temporaries 和 nir_lower_var_copies 后恢复。
- QA415 曲面细分求值阶段选择视口时，视口表未分配，出现 0xc1 及 VK_ERROR_DEVICE_LOST。QA416 同时考虑 TES 后不再报错，但右半屏颜色仍为索引 0。QA419 保留 TES 记录阶段的标志，避免被光栅化变体清零。
- QA420 平板用户 11，Manet stable401 与 G2 实验版。顶点双实例正序、反序、固定右侧及 TES 单独选择左右，各三次，共 30 次 16×16 RGBA8 读回，含空白背景，全部零差异。测试配置为 4× MSRTSS。
- experimental-g2-viewport.patch 保持隔离。尚需独立着色器对象、动态裁剪、几何着色器及正式配置回归，未在正式版声明扩展。

### QA421–434 · G2 v15 视口索引合入

QA421 两次绘制交换左右视口，上下各保留一圈空白，检查 16×16 每个像素。QA422 G2 的独立片段着色器没有前级编译信息，漏掉裁剪和索引传递，每轮错 96 个像素。QA423 在无法获知前级时按需传递索引，在访问裁剪表之前判断非空。QA424 几何着色器双调用通过。
QA428 干净构建暴露 v7 编译时共享函数不可见，调整条件编译后 QA430 完成 1212 步。仅 v15 新开 VK_EXT_shader_viewport_index_layer。QA431 用户 11 两个正式配置 ICD 各通过两轮 check-graphics-api.sh，设置 ASL_TEST_VIEWPORT_INDEX=1、ASL_TEST_DUAL_QUEUE=1、ASL_TEST_MAINTENANCE11=1，未启用实验统计。脚本包含静态、动态及独立着色器视口测试。
QA433 两端分别复测顶点正序、反序、固定右侧、TES 左右、几何着色器和不写索引的默认视口，每项三轮，42 次 RGBA8 读回全部匹配。QA434 核对 shaderOutputViewportIndex、shaderOutputLayer 均为 true，Manet 208 个设备扩展，G2 193 个，差 15 个。以上为隔离实机抽测，未跑完整 CTS。
正式构建末尾追加 panvk-g2-viewport.patch，graphicsBuild api8，G2 SHA256 a56a8faa4e14459e5c6fdd36f885e60cb3b5ab7177cf6ab988a4b65fd7f7fb32。

### QA435–444 · BF16 转换与点积

G2 的 SPIR-V 前端已解析 BF16。移植 Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 的 src/panfrost/compiler/pan_nir_lower_bf16.c（Pix Philosophy (HK) Limited，MIT，保留版权及 SPDX），在 G2 v15 编译前转换为 FP32 运算。两端的 FP32 转 BF16 均使用最近偶数舍入，单独处理 NaN。
QA440 Manet 原转换截断时 0x7f800001 变为无穷，0x3f818000 变为 0x3f810000。QA441 修正后与 G2 均通过标量对照。QA442 G2 由正式源码和补丁独立重编。QA443 平板隔离用户 11，ASL_TEST_BFLOAT16=1，两套驱动各两轮，2/3/4 分量转换及点积各 16 组，合计 192 组。普通数值对照位模式，NaN 仅检查类别。视口、整数、双队列和 maintenance11 用例同时通过。
QA444 Manet 208、G2 194 个设备扩展。G2 shaderBFloat16Type 和 shaderBFloat16DotProduct 开启，shaderBFloat16CooperativeMatrix 仍关闭。此项使用 NIR 转换，未验证原生 BF16 吞吐。graphicsBuild api9，资产哈希见 mesa-assets.json。

### QA445–453 · G2 v15 FP8

G2 具备 SPIR-V 解析和 NIR 操作码，本次补上 E4M3、E5M2 与 FP32 的双向转换和饱和输出。QA449 未请求保留符号零时 Manet 两个格式的 -0 均输出 +0，G2 保留符号。QA450 使用 SignedZeroInfNanPreserve 32 后均通过。
QA451 正式配置从源码重编。QA452 隔离用户 11，ASL_TEST_FLOAT8=1，两套驱动各两轮，分量交错读取全部 256 个编码，写回核对有限值、中点及中点相邻的两个 FP32 值，同时核对饱和输出。NaN 只检查类别，未要求载荷一致。两种格式均无差异，BF16、视口、整数、双队列和 maintenance11 回归通过。
QA453 G2 195、Manet 208 个设备扩展。shaderFloat8=true，shaderFloat8CooperativeMatrix=false。G2 的矩阵乘加仍按位宽区分整数与浮点，暂不启用低精度矩阵。graphicsBuild api10，G2 SHA256 d8e682706e7740adbd5363801f26ab2decb2805234a3d2e2e3b4adbe0644f14c。

### G2 v15 协作矩阵隔离验证（QA455–461）

平板用户 11，原生 Vulkan，子组 16。QA455 Manet 通过 BF16、E4M3、E5M2 各两种尺寸。G2 首次失败在矩阵展开后生成的转换未降低，补齐后发现 v15 编码器拒绝 MMUL.f32。隔离补丁在计算着色器后处理补做转换，v15 使用 4×4 子组交换与乘加，低精度浮点在分块前扩为 FP32。未关闭指令校验。

| G2 输入 | M×N×K | 三轮置换与非零累加 |
| --- | --- | --- |
| BF16 | 4×4×4、16×16×16 | 通过，大矩阵创建管线约 28 秒 |
| E4M3、E5M2 | 4×8×8 | 两者通过 |
| E4M3、E5M2 | 16×32×32 | 各 150 秒超时，未从 vkCreateComputePipelines 返回，未提交 |
| 有符号、无符号 INT8 | 4×16×16 | 两者通过，32 位累加 |
| FP32 | 4×4×4、16×16×16 | 通过，大矩阵创建管线约 27 秒 |

诊断目录下 experimental-g2-cmat-v15.patch 仅供隔离构建。选定试验 ICD 后执行 sh check-cmat.sh，需新版 Vulkan 头文件与 SPIR-V Tools。输入覆盖稀疏置换、正负单位值和零，未验证通用精度、列主序或 FP16 混合累加。继续定位大矩阵编译停留阶段，验证通过前不修改正式包的协作矩阵能力。

### G2 v15 固定通道矩阵读取（QA463–471）

QA463–467 将 16×32×32 E4M3 超时定位到后端 SSA 预溢出处理。寄存器峰值需求 149，SSA 编号数 31664。将预留改为 24、复用入口数组分别仍在 60、90 秒超时，均未纳入候选。动态 shuffle 在该后端产生大量控制流。改用固定通道 read_invocation 和行列选择后，QA468–469 通过，未修改编码器检查。

QA470 从干净源码编译，不含调试计时和临时分配改动。G2 SHA256 0d4e2aa34a350fec58815a6e505ba4f82bcdb52819f7232a8b1089afc58903bf。QA471 用户 11，Manet stable441 与 G2 stable470 各 12/12 通过，覆盖前表全部尺寸及 FP16 输入 FP32 累加的 4×8×8 和 16×32×32。每组 3 次提交，CPU 逐元素核对。此前两项 150 秒超时已消除。仅计入隔离验证。尚需补测 FP16 累加、BF16 与 FP32 双向混合、列主序及舍入边界。

### G2 v15 与 Manet 协作矩阵对照（QA472–474）

QA472 在隔离用户 11 干净构建，G2 SHA256 0ce27792db40de98c7b659c09a290d57ceaa58f9f9af2e811140a0837af0617d。补齐 FP16 输入和累加、BF16 输入 FP32 累加、FP32 输入 BF16 累加各两种尺寸。只对 v15 开启固定通道与扩精度路径。

QA473 运行 diagnostics/check-cmat.sh。Manet stable441、G2 stable472 各 18 个配置，分别行主序和列主序，合计 72/72 通过。每项三组置换，16 位输出另测对 1 和其下一表示值加半个 ULP 的偶数舍入。未覆盖所有异常值和混合布局，不能据此认定 Vulkan 一致性通过。
QA474 两套驱动各两轮回归通过，G2 的 shaderFloat8CooperativeMatrix 已实际报告 true。设备扩展名 Manet 208、G2 195，G2 仍缺 13 个扩展。矩阵补丁现名 panvk-g2-cmat-v15.patch，接入正式构建、资产校验与 graphicsBuild api11，本次未覆盖主用户。

### VK_KHR_deferred_host_operations（QA475–477）

G2 复用已链接的 Mesa Vulkan runtime，两个驱动统一修正同步完成后并发数为 0，依据 [Khronos 的并发数定义](https://docs.vulkan.org/refpages/latest/refpages/source/vkGetDeferredOperationMaxConcurrencyKHR.html)。只覆盖同步完成语义，未验证异步任务、光追管线或加速结构。
隔离用户 11 编译 diagnostics/deferred-host.c（cc deferred-host.c -lvulkan），用 VK_DRIVER_FILES 分别选择单个 ICD。原 Manet 256/256 次并发数不符，原 G2 创建启用扩展的设备返回 -7。候选两边均能找到全部五个入口，注入分配失败返回 VK_ERROR_OUT_OF_HOST_MEMORY，随后交替使用默认和自定义分配器各 128 次，查询、join 和销毁均通过，测试分配器存活计数归零。
QA477 两套各两轮图形回归通过。G2 196、Manet 208 个设备扩展，G2 独有 0，Manet 独有 12。产物哈希已核对，接入两套构建脚本及 graphicsBuild api12，未覆盖主用户。

### G2 分区性能计数器（QA480–482，api13）

- 从 Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca（Pix Philosophy，MIT）移植 VK_ARM_performance_counters_by_region，覆盖 v15 命令、动态渲染和传统 render pass。隔离用户 11 从源码重建，G2 SHA-256 为 5ded977f4197ced08b40c42e250a414658b960c71818991028c961bbf48c6992。
- 两驱动分别执行 vertex-storage-vk region dynamic 和 region classic，均枚举 128 项，短数组返回 VK_INCOMPLETE。边长 1/3/5/7 的片元写入为 1/9/25/49，四格计数为 1/4/9/16。VRS 四档为 256/128/128/64。未覆盖全部计数器或多层渲染。
- 两驱动各两轮回归通过，含双队列 WLS、FP8、BF16、整数函数和 MSRTSS。Manet 有队列创建 ioctl 兼容告警，实测命令完成。G2 的 197 个设备扩展名均在 Manet 的 208 项内。剩余 11 项涉及着色器插桩、张量、光追及微映射，扩展名对齐不代表所有功能位一致。此轮仅验证隔离驱动，未覆盖正式用户。

### G2 着色器插桩（QA485–490，隔离候选）

- Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 的对象、读回及命令状态实现按 MIT 移植。G2 包只有 Kraid 头文件，采用 NIR 着色器入口原子计数，实际报告一个 invocations 指标。Manet 的六类指令指标尚未等价实现。
- experimental-g2-instrumentation.patch 放在 panvk-g2-region 后。计算测试把 instrumentation.comp 编到 instr.spv，与 instrumentation-compute.c 生成的程序放在同目录。图形测试仅在临时目录给 vertex-storage-vk.c 应用 experimental-g2-instrumentation-test.patch，运行 vrs。
- 隔离用户 11，QA487/489 两次运行分别得到 96、224，重提交为 192、448，清零重提为 96、224。结束插桩后的 11 组没有进入结果。启用磁盘缓存，但未单独确认缓存命中。
- QA488 每个三角形误计 6 次顶点。插入写操作后补上 nir->info.writes_memory，使编译器执行 IDVS 原子写处理。QA489 两轮每次 3 个顶点，四档片元 256、128、128、64，符合着色器独立写回。QA490 Manet 和 G2 各两轮回归通过，候选 G2 SHA-256 3e294174f5c95a090d6421309f1a59f2e9edc139cda130233e18c6b5bc078950。扩展名 198 对 208，仍差张量两项及光追相关八项。
- 未启用正式构建。仍需验证间接命令、图形辅助调用、缓存反序列化，以及无插桩区间的安全性。不能以一个指标代替六类指令计数。

### G2 插桩第二轮（QA491–500）

- QA491 在禁用磁盘缓存后销毁管线并从序列化数据创建新缓存。两轮均收到 feedback=3，直接提交和间接提交为 96、224，重提后翻倍，清零后恢复。
- QA495 将 Bifrost 的执行单元分类接入基本块常量表，增加 FMA、CVT、SFU、访存、纹理、插值六项。QA496 和 QA497 显示一旦 VS 输出插值，前版仍将 3 个顶点计为 6 个。原因是插桩晚于 IDVS 原子操作处理。QA498 改在 pan_postprocess_nir 前插入，用 load_sysval 交给后续统一处理，顶点恢复为 3。
- QA499 在隔离用户 11 测带纹理采样的直接和间接 dispatch。每轮 3 次提交，每次检查 672 个结果，含区间外 352 个，全部正确。应用管线缓存 9268 字节，feedback=3。96 次调用时 FMA 96、CVT 1248、访存 96、纹理 96。图形 VRS 四档片元分别为 256/128/128/64，插值与 SFU 各一次每片元。两轮无失败。
- 复现时先将 src/compiler/nir/nir_intrinsics.py 转为 LF，在 panvk-g2-region 后应用 experimental-g2-instrumentation.patch。使用 instrumentation.comp 生成 instr.spv，运行 instrumentation-compute.c；临时复制 vertex-storage-vk.c 后应用 experimental-g2-instrumentation-test.patch，用 instrumentation.vert/frag 生成 vrs.vert.spv 和 vrs.frag.spv，执行 vrs。
- QA500 两驱动各两轮回归通过，G2 候选 06603ee7c944f6753c3ea2dded78877081781ce90d48b8d9760c1e84ba4bebfe，198 项，Manet 208 项。暂不推入正式驱动。还需核查分支循环的动态计数和 IDVS 克隆后的基本块表项归属。不同编译器的指令数不能按同值验收。
- QA501 动态循环两轮通过。给计算着色器和 C 探针同时定义 TEST_LOOP，每组线程分别采样 0/1/2/3 次。96 和 224 次调用对应 144 和 336 次采样，重提为 288 和 672，清零恢复，输出逐个校验正确。

### G2 IDVS 分阶段计数及本地合入（QA502–507，api14）

- QA502 只改变位置或插值输出中的反平方根计算。未增加、只加位置、只加插值、同时增加四组特殊函数计数为 0/0/3/3。IDVS 克隆的基本块共用同一行常量表，后写的插值指令覆盖了位置统计。
- QA504 为位置、属性和插值分别保留表项，位置阶段单独记顶点调用次数。四组恢复 0/3/3/6。QA506 从干净源码重建 panvk-g2-instrumentation.patch，取代前述单指标实验补丁。QA507 在平板用户 11 运行两轮 check-instrumentation.sh，四组各四档的 32 次绘制均符合预期，每次 3 个顶点。直线与循环采样各两轮，显式管线缓存重建反馈 3，直接、间接、重复提交、清零、区间外写回均通过。Manet 和 G2 基础回归各两轮通过。
- 本地 G2 资产 SHA-256 492098b060c30823cf84c7920a50f2cadffa1897b8f964fbbe458a303a1aabc7，构建脚本、清单与 graphicsBuild 同步。未发布 APK。仅验证上述用例，不代表完整 Vulkan CTS。剩余扩展名差异 10 项，包括张量两项、光追和微映射等八项。

### Manet 张量基线（QA508–511）

- 隔离用户 11，系统 Vulkan loader，Manet SHA-256 a9ddfff72ef0175db027cb063274ef78d7002b0082b359a055eaeadeb7382d75 与应用资产匹配。tensor、shader、nonpacked 均为 1，未开启 data graph。
- 选定目标 ICD 后执行 `sh dependencies/runtime/gpu/diagnostics/check-tensors.sh /path/to/manet`。编译 Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 的 tensor-device.c 和 tensor_cases.py 生成的着色器，测试用补丁仅用于临时副本。
- 91 组普通访问、91 组越界填充、28 组复制，共 25270 个元素，并核对目标内存、填充和保护区。补测一维线性滚动源，长度 19，元素 1/2/4/8 字节，窗口 1/7/8/19，按索引取模检查 304 个结果。QA511 统一脚本 226 组通过。窗口约束参照 [Khronos 滚动存储定义](https://docs.vulkan.org/refpages/latest/refpages/source/VkTensorRollingBackingCreateInfoARM.html)。
- 未覆盖非线性布局或多维滚动。G2 927435d 的 spirv.h 有操作码，但 spirv_to_nir.c 缺少 TensorReadARM、TensorWriteARM 和 TensorQuerySizeARM 处理，PanVK 也缺张量对象与描述符实现。本次未向 G2 宣告这两项扩展。

### G2 张量对象和 GPU 复制（隔离 QA512–516）

- 小米平板用户 11，G2 927435d 加 ASL 补丁。候选驱动 SHA256 为 `b1e1cf0d696fd7933c61f87f7766999c570d1638e62a7531b3b5f25f062e3fe3`。正式驱动未启用。
- `dependencies/runtime/gpu/diagnostics/experimental-g2-tensors.patch` 移植 Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 的 MIT 张量对象代码。复制使用 G2 的 CmdCopyMemoryKHR。仅隔离 ICD 设置 `ASL_TEST_TENSOR_OBJECTS=true`。
- 64 个对象完成内存需求对照、分配、绑定、视图创建、映射和销毁。整张量复制 28/28，局部复制 28/28（最内维源偏移 1、目标偏移 3、长度 13）。覆盖 1–4 维、1/2/4/8 字节、紧密及带填充布局，逐字节比较目标、填充和保护区。
- 复测时对上述 Manet tests/tensor-device.c 的临时副本应用 `tensor-copy-only.patch`，使用 Manet include 和 -ldl 编译，运行 `./test system - rank bytes width padded 2`，width 取 1（全部）或 2（局部），一维跳过 padded=1。
- shaderTensorAccess 仍为 0。描述符绑定、SPIR-V 张量读写、越界行为和滚动存储还需在 G2 上验收。不能据复制测试宣称完整支持。

### G2 张量描述符（隔离 QA518–519）

候选 SHA256 为 `1b0f4c1a877b508c419efde0d6ea8b5dea2ba6a87286dd6595265f2db470f130`。更新上述实验补丁和同名诊断补丁，沿用相同命令。按 64 字节对齐张量描述符并扩充池和推送存储。真机创建布局和描述符池，写入两个视图并绑定计算描述符集后，整张量和局部复制共 56/56 通过。复制命令直接读取张量句柄，尚未验证着色器读取描述符、模板更新或推送描述符，正式包保持关闭。

### G2 着色器张量访问（隔离 QA522–525）

- 基于上述 Manet 提交移植 SPIR-V 前端和 NIR 张量指令。G2 通过两个连续描述符槽读取基址、尺寸、跨度和滚动长度，按维度做边界检查后使用全局内存读写。仅开启计算着色器。optimal 使用线性存储，未声明砖块、Block U、图像别名或非一致索引。
- 隔离补丁应用前按正式构建规则清理换行，并额外将 src/compiler/spirv/meson.build 转为 LF。使用 ASL_TEST_TENSOR_OBJECTS=true 和候选 ICD 运行 check-tensors.sh 与 check-tensor-indexing.sh，均传入 Manet 源码根目录。
- QA523、QA524 各通过 91 组尺寸查询及读写、91 组越界、28 组复制（25270 个元素）和 16 组滚动窗口。QA524 的驱动 SHA256 为 `359a36b19a94c81ccfc5bd70dc6245485566f6b8086ca370e2a65cd137c49eae`。QA525 校验格式查询和动态一致索引，SPIR-V OpAccessChain 使用运行时下标，四种元素大小共 76 个元素通过。
- 尚需从干净源码复建并回归现有图形 API，验证模板更新、推送存储边界及更多类型。未进入正式包。

### G2 张量干净构建和绑定回归（隔离 QA527–529）

QA527 从归档和补丁重新构建，SHA256 与 QA524 一致。210 项基础用例、16 项滚动、4 项动态索引再次通过。QA528 在 32 项数组的第 30、31 号槽读写，四种字宽分别测试直接写入、模板更新、描述符复制和推送，16/16 通过。双驱动图形回归各 2 轮、G2 插桩 2 轮通过。G2 枚举 200 项、Manet 208 项，剩余 8 项涉及加速结构、光追和不透明度微映射。扩展数未反映功能位差异。

QA529 另测有符号 8/16/32/64 位、FP16/32 和布尔值共 7 组，每组 19 元素，检查输出和保护区，全部通过。复测脚本为 check-tensor-bindings.sh 和 check-tensor-formats.sh，参数与 check-tensors.sh 一致。以上为隔离构建结果。

### G2 默认张量能力（QA530–531，api15）

隔离用户 11 从原始归档重建，清除 ASL_TEST_TENSOR_OBJECTS 后运行，SHA256 为 `1ead9662b185ebb0df2436b35832ec85da93066c6187291725da3149dab10149`。210 组基础、16 组滚动、4 组索引、7 组格式和 16 组绑定共 253 组通过。Manet 和 G2 原有回归各两轮，插桩两轮通过。正式构建改用 panvk-g2-tensors.patch，更新资产清单和 graphicsBuild。仅 v15，计算阶段，线性布局，不发布 BF16/FP8 张量或图像别名。此处为针对性验证，未运行完整 Vulkan CTS。Manet 独有 8 项光追相关扩展，功能位另计。

### G2 加速结构首轮（QA532–537，仅隔离）

从同一 Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca 移植 BVH 公共运行库、构建着色器和命令，沿用源文件 MIT 声明。隔离工作树基于 QA524 实验分支。将根 meson.build 转为 LF，按 runtime、objects、commands、device 顺序应用 experimental-g2-bvh 系列补丁。G2 设置 ASL_TEST_BVH=true。诊断程序 bvh-build.c 以 -lvulkan 链接，单个参数指定三角形数量，直接检查 PanVK 私有头部。

真机 Manet 和 G2 分别构建 1、2、31、32、33、65、129、1025 个三角形，均通过。节点数依次为 1、1、10、11、11、28、51、359，包围盒、图元数、几何数和原始顶点一致。未验证 TLAS、实际相交、复制、重建或微映射。此测试不能证明完整光追功能。未纳入正式构建。

### G2 顶层实例同步（QA538–541，仅隔离）

bvh-instances.c 对每份 BLAS 构建三个平移实例。QA538 一组三角形使用标准 AS 构建写到 AS 构建读屏障，Manet 返回正确，G2 的 TLAS 仅有平移向量的范围 (0,-6,2) 至 (20,-6,2)，应为 (-1,-8,-1) 至 (23,-2,3)。QA539 全命令及内存屏障对照两边均通过。

QA540 只补计算子队列阶段映射，恢复原始标准屏障后 Manet 8/8、G2 24/24。QA541 再加入只读缓存失效处理，用 bvh-clone-instances.c 克隆 BLAS，比较头部前 48 字节并以副本构建 TLAS，Manet 8/8、G2 24/24。两个测试均以 -lvulkan 链接，参数沿用 QA537。补丁 experimental-g2-bvh-sync.patch 在 device 之后应用。以上不包含光线查询或管线测试。

### 光线查询基线和 G2 编译前端（隔离）

QA542 在 Manet 上通过设备地址传入 TLAS，bvh-query.comp 的八条射线中三条分别命中实例 11、12、13，距离约 8.667，其余五条未命中，覆盖掩码为零、距离不足和场景外。QA543 在 G2 上编译通过查询降级、遍历和推送常量三个对象。experimental-g2-bvh-query-nir.patch 接在 sync 之后，仅供隔离构建。尚未验证 G2 指令生成和运行结果，正式包不开放该能力。

### G2 原生光线查询与跨进程缓存（隔离，未发布）

- QA550 两组 Manet 对照通过，G2 普通查询的八条记录保留 0xcd。QA554 在 RT_TRACE 前的标记可见，后续标记缺失。QA558–559 的状态缓冲为 4 MiB，线程间距 128 字节。QA560–562 改等待位置、寄存器位置、全屏障均未解决。两份 BLAS/TLAS 共 728 字节，只有三个实例的 BLAS 地址随分配变化。
- QA566 队列请求掩码 0x1d、0x12、0x11，实际命令只有 0x0d、0x02、0x01。旧的 PAN_ARCH >= 11 分支覆盖了 v15 的 RT 位。QA567 改为互斥分支后，三个掩码与命令一致。BEGIN、BEGIN + RESUME 两种查询均通过。
- QA568 第一次成功，第二次缓存命中时触发 0x009003c1，vkQueueWaitIdle 返回 -4。v15 的查询槽位序列化误放在 PAN_ARCH < 9 内。修正后 QA569 G2 与 QA570 Manet 分别通过 9/9 个独立进程、72/72 条射线。每次检查实例 11、12、13、图元 0、距离 8.665–8.668，五条未命中及尾部哨兵。G2 每组仅首轮打印编译指令。
- 将 bvh-query-check.sh 与同目录下的 bvh-query.c、bvh-descriptor.c、三份 comp 文件一起运行。分别选择隔离 ICD 和独立的 MESA_SHADER_CACHE_DIR，G2 设置 ASL_TEST_BVH=true，不能禁用着色器缓存。包含设备地址、非不透明候选确认、常规描述符集，尚未覆盖描述符堆、图形阶段和完整光追管线。
- experimental-g2-bvh-query-nir 后依次应用 query-backend、query-resources、query-descriptors（同前缀）。归一化 meson.build 和 src/panfrost/compiler/bifrost/IR_pseudo.xml 的换行。此处测试不代表正式包开放扩展。

QA572 用 927435d 源码归档和正式张量补丁重新构建，通过前三组 9/9。QA573–575 增加 bvh-position，BLAS 设置 ALLOW_DATA_ACCESS，逐顶点比较 (-1,-2,0)、(3,0,1)、(0,4,-3)。QA575 使用统一脚本，Manet 和 G2 各通过 12/12，共 192 条射线。位置读取已在隔离版按查询路径验证，光追管线仍未验证。

### QA576–584 · G2 不透明度微映射和属性查询（隔离验证）

- 小米平板用户 11，Manet 与 G2 stable582 分别运行 `dependencies/runtime/gpu/diagnostics/bvh-omm-check.sh`，G2 使用 ASL_TEST_BVH=true。QA584 两端各通过 16/16，覆盖直接构建、克隆、二状态与四状态、混合透明度以及未知值强制转二状态。每例检查 8 条射线。混合样本中心未命中，角部命中距离 8.25。
- 从查询槽 1 开始写入，微映射和加速结构的可用位分别为 010 和 011。槽 0 未写入，整组返回 VK_NOT_READY。当前样本微映射序列化 152 字节，BLAS/TLAS 分别为 352/488 字节。这些大小只用于当前 PanVK 样本回归。
- 候选补丁 experimental-g2-bvh-omm.patch 依赖前序 BVH 补丁。未验证完整光追管线及其管线库，未在正式包开放此组扩展。

### QA585–600 · G2 光追管线与寄存器分配（隔离候选）

- 复用 Manet 的 NIR 合并路径，将各光追阶段链接成计算着色器，G2 继续使用原有编译器。仅在 v15 同时设置 ASL_TEST_BVH=true 和 ASL_TEST_RT_PIPELINE=true 时枚举候选管线。未引入 Kraid 原生二进制执行。
- QA591 同一组 8 条射线 Manet 命中 3 条，G2 全部未命中。QA592 禁用 Manet 原生链接仍通过。QA593–596 验证未命中着色器、起点和掩码，分别关闭五项优化及遍历前后增加等待都无效。QA598 编译结果显示 8 字向量占用 r46–r53，与 r48–r57 暂存区重叠，先写的 r48/r49 覆盖后续源值。
- QA599 在按分量偏移右移寄存器可用掩码前先限制寄存器上界。撤除诊断等待和诊断着色器后，命中 11、12、13，距离 8.666666–8.666667，其他 5 条未命中。QA600 Manet 与 G2 直接调用、间接调用、间接调用 2 共 6/6，通过输出边界检查。
- 复测入口为 diagnostics/bvh-rt-check.sh，使用当前选定 ICD。覆盖三角形最近命中、未命中、射线掩码和长度限制。尚不能据此认定所有光追功能符合规范。

### QA601–612 · 光追管线、间接构建与功能位对照

- QA601 从干净源码构建（1249 步），候选 SHA-256 为 1f87dc1f2f656b0040d47c3e078a4aceca914bdf324f798a4248d8fb0f4d8cb9。查询 12、微映射 16、管线调用 3×2 合计 34/34。此哈希早于下述增量改动。
- QA602 在 Manet 和 G2 上先创建包含 miss 与 closest-hit 的库，链接后销毁原库，核对句柄，再进行三种调用。加上带微映射的管线测试共 18/18。QA603 以无微映射的普通三角形验证 [ARM 禁用微映射标志](https://docs.vulkan.org/refpages/latest/refpages/source/VK_ARM_pipeline_opacity_micromap.html)，两端通过。
- QA604 运行张量、统计、渲染及插桩回归。选定隔离 ICD 下设备扩展名均为 208，名称差集为空。QA606 以 LC_ALL=C 排序比较 vulkaninfo 的 true 字段，G2 独有 pipelineStatisticsQuery，Manet 另有 9 个字段。此方法只用于定位差异，不等于完整功能或一致性认证。
- QA607 销毁光追管线后用捕获的着色器组句柄重建，验证句柄一致和跳过三角形、跳过 AABB 标志。QA608 间接构建 BLAS/TLAS，实例数据偏移 16 字节。QA610 在命令录制结束后更新加速结构描述符。QA611 运行 diagnostics/bvh-rt-check.sh，Manet 与 G2 stable610 各 18/18，合计 36/36。QA611 为增量候选，合并整理后的补丁仍须干净重建。
- 余项为 G2 的 bufferDeviceAddressCaptureReplay、accelerationStructureCaptureReplay、micromapCaptureReplay、attachmentFragmentShadingRate、primitiveFragmentShadingRate，以及 Manet 的 pipelineStatisticsQuery。QA612 已核对 G2 kbase_kmod.c 的普通 MEM_ALLOC 和 Manet kbase-rs 的 MEM_ALLOC_EX 差异。固定地址尚未实测，不能仅开启枚举。正式包暂未启用这批隔离扩展。

### QA613 · 整理补丁后干净重建

- 隔离用户 11 从源码重编 1249 步，产物 SHA-256 为 70b19bc8921e663ec57f75780cdb348361584e3fff69d887a42b91e3a774f7c9。射线查询 12 项、微映射 16 项、完整管线脚本 18 项两轮，合计 64/64。后续张量回归完成，Manet 和 G2 渲染回归各两轮，插桩两轮通过。
- 两端各 208 个设备扩展。隔离候选进一步确认 G2 尚缺缓冲、加速结构、微映射的地址捕获重放和两项片段着色率。Manet 尚缺 pipelineStatisticsQuery。已通过的着色器组句柄捕获重放不代表缓冲地址捕获重放。

### G2 地址捕获与回放（隔离 QA614–616）

- 在小米平板隔离用户下，对照 Manet 和 G2。两端均通过 4096 和 262144 字节缓冲各 5 轮分配、GPU 填充、逐字校验和地址回放。
- QA615 第二轮录制崩溃源于测试程序复用了已销毁的查询池。QA616 将销毁移到所有轮次之后，两个驱动分别通过 2/2、4/1、4/2 三种微映射克隆组合，每组 3 轮，核对 BLAS、TLAS 地址和射线结果。
- 候选补丁 experimental-g2-bvh-capture.patch 依次应用在 RT 管线补丁之后，隔离开关 ASL_TEST_BVH=true、ASL_TEST_CAPTURE=true。完整矩阵入口 bvh-capture-check.sh。上述结果不覆盖地址冲突和其他内核，正式包暂不启用。

- QA617 完整矩阵在隔离用户熄屏跑完。Manet 和 G2 各通过 8 组直接创建和 8 组克隆，32/32 组、96 轮。两端缓冲地址测试再次通过。
- QA618 对照两种大小，每个驱动分别两次申请仍被占用的回放地址，均返回 VK_ERROR_INVALID_OPAQUE_CAPTURE_ADDRESS (-1000257000)。原缓冲 GPU 填充和释放后重新分配均通过。

### G2 图元着色率（隔离 QA620–621）

- 候选 experimental-g2-primitive-rate.patch，ASL_TEST_PRATE=true。check-primitive-rate.sh 在两个 ICD 分别运行。16×16 像素区域中，REPLACE 的 4 个图元值与 4 个管线值交叉，分别得到 256、128、128、64 次片元执行，速率编码 0、1、4、5。
- 加上未写图元值的 REPLACE 和普通 KEEP，各 24 项，合计 48/48。尚未覆盖附件速率，暂不作为完整扩展验收。


### G2 附件着色率（隔离 QA622–625）

- QA622 接入 R8_UINT 最优平铺速率图、片元队列同步、VRS_IMAGE 寄存器与中间渲染状态。原有 48 项图元与管线检查完成。QA623 用四象限速率图对照，Manet 的 8、16、32 三档通过，G2 三档均为队列 0 的 0x008702c0，vkQueueWaitIdle 返回 VK_ERROR_DEVICE_LOST。
- v15.xml 的 VRS Image Plane 字段从第 5 位开始。原定义没有在打包前将对齐地址右移 5 位，导致硬件读取错误地址。QA624 仅补 modifier="shr(5)" 后两套驱动全部通过。该结论限于本次附件访问，不能用来解释其他设备丢失。
- QA625 两端分别运行 check-attachment-rate.sh 等价测试。16×16 渲染区按四象限验证调用数和 gl_ShadingRateEXT，4 帧轮换速率值、第 5 帧撤下附件、第 6 帧重新绑定，双驱动 × 3 档 × 6 帧 × 4 区域，144/144。候选 experimental-g2-attachment-rate.patch 依赖图元补丁，ASL_TEST_ARATE=true。尚未声明分层附件或非平凡组合运算。


### G2 正式构建接入（QA626–629，api16）

- 小米平板隔离用户 11。QA626 从干净源码构建隔离候选。QA628 将经验证的 Manet 移植和 G2 修复整理为 panvk-g2-rt.patch、panvk-g2-vrs.patch，移除实验开关、RT 调试打印和变体环境变量，再从原始归档完整构建。来源 Manet c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca，MIT。仅在 G2 v15 声明新增接口，固定地址回放要求 KBase CSF 1.9 及以上的对应分配接口。
- QA628 未启用光追、张量、回放及着色率测试开关。通过射线查询、图元和附件着色率、占用地址拒绝、地址回放、微映射和两轮光追管线测试。张量脚本完成，Manet 与 G2 既有图形回归各两轮 PASS，插桩两轮 PASS。图形脚本保留既有顶点原子操作环境参数。
- QA629 单独取消 pan_enable_vertex_pipeline_stores_atomics 和 ASL_TEST_*，以 vulkaninfo 按结构名及字段比对。两端各 208 项设备扩展，名称及修订号差集为空。Manet 启用字段 255，G2 为 257，Manet 独有 0，G2 独有 vertexPipelineStoresAndAtomics 与 pipelineStatisticsQuery。ASL 会话对已验证 Manet 启用前者，因此 QA628 会话差集只剩后者。此项枚举不证明属性上限相同、所有格式可用或通过 Vulkan CTS。
- 正式构建脚本、Android 内置资产、mesa-assets.json、UbuntuRuntime.graphicsBuild 已在本地同步为 api16。实测库 SHA-256 为 083980df994b5d2e65333f630a4b4a3c967fb6aac1539c39fc3ab73d5ce449a0。本轮未覆盖安装主用户 APK。未开放 Manet 实验裁剪统计，仍需处理 QA393 前记录的大批次和并发提交限制。未做性能优化。


### Mali-G2 Ultra MC16 隔离验收 QA630–641（api17）

- Manet 新增流水线统计。QA632 索引重启和实例组合跨旧分配阈值，裁剪输入和输出分别为 7280/7280、7282/7282。间接绘制共享索引表，按需使用 128 MiB 工作区。超过工作区的绘制仍有漏计风险。
- QA634 复现用户裁剪后统计错误。QA636–637 顶点着色器 1、4、5、8 个裁剪面，直接、索引及间接绘制共 96 组通过。整套图形检查连续通过两轮，包含信号量排序的重复提交。QA638 光追查询、地址回放、微映射、光追管线通过。
- QA639–641 两个驱动均枚举 208 项扩展，版本一致。裸 ICD 的真值特性 Manet 256、G2 257。ASL 会话启用 pan_enable_vertex_pipeline_stores_atomics 后两者 257 项集合相同。未修改裸 ICD 默认策略。枚举相同不等于 CTS 通过，几何及细分阶段的用户裁剪面未覆盖。
- 复核 15 个编译源文件，包括先应用 manet-g2-streams 再应用 manet-pipeline-stats。合入本地构建及运行时资产，Manet SHA256 9637f4304a42be32203ed84f2166990873d84ecd3326a68414bc9f979f2f2535。仅隔离用户 11 验证，未覆盖主用户。

### G2 PanVK exp209 隔离回归（QA642–655，api18）

小米平板用户 11，Mali-G2-Ultra-NX MC16。[上游 927435d 到 3c468a7](https://github.com/freefrank/mali-g2-panvk/compare/927435d...3c468a7) 共 36 个提交。逐个核对 13 个 driver 源文件 Git blob。WSI 保持 cad5ef5。保留 exp209 五项新默认值，不开启跳过屏障实验。

| 同机比较 | 旧版 927435d | exp209 去掉本地 IDVS 规则 | exp209 最终版 |
|---|---:|---:|---:|
| 原生 Vulkan 每轮原子计数（预期 8192，四种提交） | 8192 | 16384 | 8192 |
| Zink 可见绘制计数 | 8192 | 15360 | 8192 |
| 1920×1080 离屏着色每帧中位耗时（微秒） | 1646 | 1455 | 1626 |

QA646 在同一套 ASL API 补丁上仅切换 panvk-g2-idvs-global-writes。三版轮换 6 轮，GLX/Zink 离屏全屏三角形，14 次正弦迭代，预热 24 帧后 240 帧逐帧 glFinish，中心像素一致。非桌面上屏帧率。去掉规则导致每个顶点重复写入，不能由上游位置副本裁减代替。保留写全局内存的顶点着色器走 EARLY，其他着色器继续用上游策略。空闲子队列跳过 clean，非空闲遵守上游 kbase FINISH_NOFLUSH。QA643 发现 IDVS 分阶段特殊函数计数变成 0，给各分支独有的统计原子操作标注 ACCESS_INSTRUMENT_PAN。QA645 三轮插桩通过，预期 0/3/3/6。光追查询、捕获回放、微映射、光追管线、可变速率、张量 210 例 25270 检查及两轮图形与流水线统计通过。QA651 对比 208 扩展含版本、257 项已启用字段无差异。

原子微基准每模式预热 12 次，计时 120 次提交及等待，每次复核计数。QA644 首版基准额外提交前未清零，计时作废。QA646、651 候选带屏障耗时有波动，QA651 模式 3 中位数 433→514 微秒。QA652 轮换 8 轮同模式旧版 513、候选 498、恢复旧提交选项 510、恢复旧编译选项 514 微秒，未见可重复收益支持撤回上游默认。QA653 旧版模式 0 一次出现 9378，中断轮不计成绩。QA654 最终版独立连续 24 轮四模式通过。测试受屏幕电源状态、调频和调度影响，不能据此宣称稳定提速。

正式 KDE 使用 MaliBridge 合成，mpv 进程映射候选 G2。QA648 原版 mpv Wayland 输出 1080p60 H.264，日志确认 c2.xring.avc.decoder、vaapi[nv12]。两次窗口取样 YLOW 49、YHIGH 202，SATAVG 约 105。QA650 关闭 mpv 取样，亮屏按旧新新旧播放各 5 秒，末次读取 frame-drop-count 71、40、66、71，decoder-frame-drop-count 均 0。短测仍有呈现掉帧，不等同物理显示计数。QA648/655 额外嵌套 KWin 两版均出现 DRM 节点不可用和 Zink swapchain 错误并回退，未验收原生 G2 作为 KWin 合成器。保留正式后端策略。

构建库 SHA-256 为 aee9b4933ca887becf6d360d2857d4e31377929a151c855aefe990a9a9e3f1cd。首次准备和已有环境图形标记失效后都调用 installWindowComponents，安装同一内置资产。未重置主用户或在主用户覆盖安装。

### KWin 6.6.7+asl3 的 G2 渲染节点回归

隔离用户 11 安装四个 arm64 KWin Debian 包。不设置 DROIDDECK_NESTED_SCALE，使用 G2 exp209 和 KWIN_RENDER_NODES=/dev/mali0 启动嵌套 KWin。日志确认选择 /dev/mali0，mpv 以 VA-API NV12 播放 1080p60 H.264，Android Codec2 选择 c2.xring.avc.decoder。未出现此前的交换链创建失败。独立 X11 测试窗口打开，常规 KDE 桌面重启后 Plasma 和 KWin 运行，并提交 GPU 帧。

构建使用 Ubuntu KWin 6.6.7 源包、现有 KWin 补丁和保留的 EGL 写入栅栏补丁。打包时在 debian/shlibs.local 指定 libgbm 1 libgbm1 (>= 26.3.2)，使用 Clang 和 LLD。构建使用 Ubuntu 的成套 PipeWire 开发依赖，测试前恢复 ASL 的 1.6.12 运行包。首次安装 KDE 和已有 asl2 桌面升级共用 APK 内同一组 asl3 包。

### G2 与 MaliBridge 嵌套 KWin 对照（QA683–686）
隔离用户 11，正式 v0.1.18。独立 KWin 进程的 maps 确认加载各自的正式 ICD。两端均在不设置 DPI 变量时选中 /dev/mali0，第二轮 Wayland socket 就绪约 124–125 ms。两端 mpv 均输出 VA-API NV12，Codec2 确认玄戒 AVC。第一轮 MaliBridge 对照缺少 VKBRIDGE_SOCKET，补齐正式会话变量后通过。

打开 Wayland 协议日志后，对齐主 surface 的 DMA-BUF 创建、提交和 release。两端输出样本 modifier 均为 0（LINEAR），首次尺寸从 1280×720 协商到 3200×1800。MaliBridge 提交 49.93 帧/s，归还中位数 28.87 ms，配对 359；G2 提交 38.46 帧/s，归还中位数 34.13 ms，配对 282。两端在该日志窗口内均无同一 Wayland ID 未归还就再次提交。熄屏且有协议探针，提交率不等于屏幕实际呈现率。获取栅栏、亮屏休眠恢复、同负载无探针性能及完整 KDE 登录仍需验证。

QA689–691 补抓 KWin sendmsg 的 SCM_RIGHTS，按发送 FD 关联 Wayland 缓冲 ID 及 DMA-BUF inode。两边各 8 个创建全部可关联、modifier 均为 LINEAR。主 surface 的归还事件 411（MaliBridge）和 294（G2）全部匹配已有成功发布的写栅栏，未观察到归还前复用。归还中位数分别为 24.60 ms 和 34.26 ms。此项测得发布和协议归还，ASL 采样前的获取栅栏及真正 GPU 取样结束时刻仍需宿主侧探针确认。

QA695–696 关闭协议和栅栏探针，在物理屏亮屏下播放同一 1080p60 H.264，短暂熄屏 3 秒后唤醒。隔离 KWin 进程保持运行，两端完成 mpv VA-API NV12 测试。按 DesktopSessionActivity BLAST 层去重后的实际呈现时间（每段 127 个样本）计算，G2 唤醒前后 54.78/55.79 帧/s，MaliBridge 59.76/59.76 帧/s。最长帧间隔分别为 G2 25.11/33.29 ms、MaliBridge 25.09/25.03 ms。每段约 2 秒，仅反映桌面层的合成呈现，不能替代视频逐帧验证、最低五秒或系统深度休眠验收。

QA697–698 连续轮询亮屏 DesktopSessionActivity BLAST 层的呈现时间戳，去重后保留约 15.5 秒。1080p60 硬解，G2 平均 55.70 fps、最低 5 秒 55.0 fps，MaliBridge 平均 59.35 fps、最低 5 秒 58.4 fps。未开 Wayland 或栅栏探针。本轮两套嵌套 KWin 各自选择图形驱动，mpv 也分别随其后端。4K 复测则固定 mpv 的 G2 ICD，仅切换嵌套 KWin。

QA703–704 使用原 3840×2160 HEVC 120 fps 三秒样本循环。mpv 两边均强制相同 G2 ICD 和 VA-API NV12，仅切换额外嵌套的 KWin，输出 3200×1800 经过现有 KDE。去重 BLAST 实际呈现，排除头一秒，约 14.5 秒。G2 平均 50.09、最低 5 秒 49.4 fps，MaliBridge 46.51、44.4 fps。循环受测试超时主动结束，日志有正常 EOF/重播和玄戒解码。这个额外嵌套路径和此前单层 KDE 测试不可直接比较。

QA707–711 单层桌面对照。隔离用户 11 临时只在 desktop-session 内覆盖 KWin ICD，保持 ASL 外层和播放器 G2 路径。完整 Plasma 冷启成功，KWin maps 和 GPU 提交日志确认使用正式 G2 库，3408×2273 AB24 LINEAR。恢复脚本后重新冷启 MaliBridge，输出 AR24 LINEAR。单轮 1080p60 播放期间，G2 平均 57.42、最低 5 秒 56.4 fps，MaliBridge 平均 53.53、最低 5 秒 52.6 fps（各约 11 秒 BLAST 采样）。G2 轮 mpv 确认 VA-API NV12。需交叉重复排除顺序差异。隔离脚本已恢复，正式包未更改。

QA712–715 单层 KDE 4K120 HEVC，使用同一三秒样本循环和同一全屏 mpv G2 ICD，冷启切换 KWin。进程映射证实先 MaliBridge 后 G2，mpv 两边均为 VA-API NV12。亮屏 BLAST 实际呈现各约 13 秒，MaliBridge 平均 49.87、最低 5 秒 47.2 fps，G2 平均 51.19、最低 5 秒 49.8 fps。短循环的 EOF 和重建仍计入稳态窗口，单轮不能确认性能差异可重复。启动脚本已恢复。

QA716–717 单层 G2 会话。进程映射确认正式 PanVK，KScreen 在 3408×2273@120 Hz 下从 250% 切到 200%，逻辑尺寸变为 1704×1137。短暂熄屏并唤醒后，桌面 Activity 回到前台，KWin PID 未改变，缩放仍为 200%。随后恢复 250%。此轮覆盖配置与进程存活，画面闪烁和逐帧栅栏仍需独立验证。

QA718–720 单层 G2 1080p60，首次命令缺会话 ICD 导致 Zink 初始化失败，该轮作废。使用完整会话变量重测，确认 KWin 进程映射 G2、mpv VA-API NV12。熄屏 3 秒，唤醒后约 1 秒开启 960×640 screenrecord。录制 6.955 秒共 377 帧，FFmpeg blackdetect 在中心 70% 区域未命中黑帧（像素阈值 0.08、面积阈值 0.97）。不覆盖唤醒首秒及局部闪烁，录制帧率不作为显示性能数据。

QA721–723 单层 G2 唤醒边界补测。物理屏关闭后启动 screenrecord 返回 UNASSIGNED_LAYER_STACK，改为亮屏时启动，再熄屏约 2 秒并唤醒。517 帧中，中心区域只命中一次连续黑段 1.959567–3.977667 秒，与计划的熄屏时段吻合。独立 SurfaceFlinger 采样在唤醒命令后约 948 ms 首次观察到有效桌面呈现时间戳，之前两次轮询只有刷新周期。两项数据来自不同轮次，不能用来确认毫秒级黑屏时长或局部闪烁。mpv 1080p60 VA-API NV12，KWin 映射正式 G2 ICD。

QA724–725 临时诊断 APK 跑单层 KWin 冷启动，ASL 获取栅栏探针以 DMA-BUF inode 记录 poll，另记录 compositor Vulkan fence wait 和 Wayland release。MaliBridge 进程 3923 的 192 个获取样本中 88 个暂未就绪、104 个已就绪，记录 192 次成功 GPU wait 和 192 次 release。G2 进程 6159 捕获 165 个获取样本均已就绪，捕获 172 次成功 GPU wait 和 192 次 release，首段日志有部分丢失。独立计数尚不能按同一次提交关联，应补消费者提交序号和归还 inode。已还原隔离启动脚本和正式 v0.1.18 APK。

QA726–727 单层 G2 冷启动，ASL 诊断包按 Wayland buffer ID、DMA-BUF inode 和渲染序号关联获取栅栏及 GPU 完成。175 个获取样本全部就绪，192 次归还中 163 次匹配同一缓冲的前次 GPU 完成，匹配样本未见提前归还。29 次无匹配记录，限量探针和非普通合成路径尚未区分。此轮不覆盖缩放及唤醒时的归还。测试后恢复启动脚本和正式 APK。

QA728–731 延长单层 G2 栅栏追踪，250%→200%→250%，中途物理屏熄灭 3 秒后唤醒，KWin PID 保持。缩放起点后 33 次获取均已就绪，32 次归还中 19 次能对到成功的 GPU 完成，7 次有获取无同场景完成记录，另 6 次无获取配对。尚需区分渲染早退及其他呈现路径。没有将缺失记录计为提前归还或通过。已恢复正式 APK 和启动脚本。

QA730 复核跨缩放边界的缓冲历史后，32 次归还中有 20 次匹配 GPU 完成、7 次有获取无完成、5 次无获取配对。7 次无完成集中在 scene 192–198。宿主记录 1797576272.026 surface gone、1797576274.064 surface attached，7 次归还均发生于该区间。普通合成先检查 DMA-BUF 栅栏，Vulkan render_impl 再处理 Android Surface 请求，Surface 缺失在 acquire_image 和 QueueSubmit 前退出。这为缺少 GPU 完成记录提供解释，但当前日志未逐场景标出无提交早退，不能直接用时间区间替代逐帧证明。

QA732–734 加入场景级 QueueSubmit 和无 Surface 早退探针，单层 G2 同时测试缩放与熄屏唤醒。缩放起点后 34 次归还中，20 次匹配 GPU 完成，7 次匹配 window=0 的明确未提交记录，另 7 次仍无获取或完成配对。确认无 Surface 时没有把这些场景送去 GPU。恢复正式 APK 和启动脚本。

QA735–737 对归还路径记录调用位置与挂载时角色。单层 G2 缩放和唤醒期间共 30 次归还：18 次有 GPU 成功完成，6 次因无 Android Surface 明确未提交，5 次为 ROLE_NONE 的 idle_buffer 被替换并在 surface_drop_idle 中归还，另 1 次为 ROLE_SUBSURFACE 的延迟归还队列，尚无逐帧完成配对。已恢复正式 APK 和启动脚本。

QA736 最后一条子 surface 延迟归还，Wayland id=51、inode=1002532。上一代 6692.214 已归还，新一代 6692.306 挂载，6692.314 延迟队列归还，下一代 6692.345 再挂载。新一代持有窗口内唯一记录的普通渲染为场景 176，取的是 id=48、inode=1002552，因 Android Surface 缺失也没有提交。该子 surface 在这次挂载后被替换，未见参与普通 Vulkan 渲染。此结论限于捕获窗口和普通合成路径。

QA738–739 签名 Release 候选由常规桌面入口启动。AUTO 下只在已有 G2 型号探测通过且会话选中桥接路径时给 KDE 设置 G2 compositor ICD。进程 23312 映射正式 G2 库，Plasma 启动，ASL 收到 3408×2273 线性 GPU 帧。原版 mpv 1080p60 输出 VA-API NV12，融合独立 X11 窗口正常进入前台。独立窗口不继承 KDE 的 compositor ICD。手工模式沿用现有选择。此轮未重新采集 Codec2 活动日志，硬件型号证据见此前同一驱动的隔离测试。

QA740–742 正常入口签名 Release 候选，G2 KWin 和 mpv 1080p60 VA-API NV12 同时运行。应用 200% 缩放期间熄屏约 2 秒并唤醒，KWin PID 保持，测试结束恢复 250%。亮屏开始录制，取得 532 帧，中心及四块 320×192 区域都只检出计划熄屏段，没有后续全黑段。该检测覆盖所测区域的黑闪，不等同任意图案或色彩闪烁检测。候选留在隔离用户，未发布。

QA743–745 用正式 v0.1.18 MaliBridge 重复单层 KDE 1080p60、200% 缩放、熄屏约 2 秒再唤醒。KWin 映射 droidbridge，mpv 为 VA-API NV12。523 帧的四块局部区域均只检出约 2 秒的计划熄屏黑段，与 G2 候选对照一致。复测后隔离用户恢复签名 G2 候选。

### v0.1.19 真机确认 KDE 默认合成后端

小米平板隔离用户 11 从正常桌面入口启动 v0.1.19。KWin 进程 6714 的 maps 确认加载 libvulkan_panvk_g2.so，会话 ASL_GPU_MODE=AUTO，VK_DRIVER_FILES 指向 panvk_g2.json。本次确认覆盖该设备上 KDE 的默认合成后端。4K120 性能优化留待后续，本轮未重测。

- 小米平板隔离 KDE 构建 48 实测 Ubuntu ARM64 vkmark 2025.01，Mali-G2-Ultra-NX MC16（PanVK），XCB FIFO 1704×1136，cube:duration=22。vkmark 报告 58 FPS、17.241 ms、Score 58。单次 top 快照为 vkmark 3.4%、内层 KWin 27.5%、内层 Xwayland 13.7%。未采集 Android 物理呈现时间。

- 同一隔离 KDE、PanVK 与 vkmark 2025.01，XCB Mailbox 的 1704×1136 cube 为 365 分、2.740 ms。XCB 默认全套（默认 800×600、Mailbox）13 个场景完成，分数 479，场景 416–503 FPS。运行中进程持有两个 /dev/mali0 FD。SurfaceFlinger 可读到 8.333 ms 显示周期，目标层没有返回有效呈现时间戳，不能据此统计实际掉帧。

### G2 PanVK 079c7bf 隔离候选

正式对照为 v0.2.2 内置 exp209。隔离工作树先用同一份 WSI overlay 和 25 个本地补丁重建 3c468a7，再与 079c7bf1943664e51113082fd2f82b323be2ea16 合并。首次直接重放有 13 项需要重新适配，三方合并后有 8 个冲突文件。候选保留 ASL 的 DMA-BUF 同 VA 导入约束、缓冲捕获回放注册、间接绘制统计和 BC 刷新生命周期，用上游队列顺序、空提交栅栏、缓存 flush ID 和选择器映射。上游 LOR 与 TOTK 的默认配置仍限于对应进程，没有为 KDE 全局开启。游戏实测待做。

验收优先保证稳定性和接口行为。达到相同条件后选可重复的高性能方案，差异在测试波动内时选择上游实现。仅在等效且真机通过后移除本地补丁。

隔离真机 A/B/A/B 使用构建 51–54，同一平板、同一 KDE 环境。两个版本均启动 KWin 原生 G2，亮屏恢复后保持原 KWin 进程。覆盖升级后核对了装入 Ubuntu 的 ICD SHA-256 和 KWin maps。候选 SHA-256 为 51c6c6e55ad704dd55bb45bbbc171eccb66cc5ddaeae182ef78628b0f417bbc5。

| 项目 | exp209 | 079c7bf + ASL |
| --- | ---: | ---: |
| XCB FIFO，vkmark cube，1704×1136，两轮 | 72 / 64 FPS | 66 / 66 FPS |
| XCB Mailbox，同场景，两轮 | 456 / 454 FPS | 448 / 465 FPS |
| Wayland FIFO，同场景，单轮 | 76 FPS | 80 FPS |
| Wayland DMA-BUF 挂载 / wl_buffer.release | 919 / 916 | 966 / 963 |
| FIFO KWin / 内层 Xwayland 瞬时采样中位数 | 32.1% / 17.8% | 32.1% / 14.2% |
| Chrome 本地 HEVC 3840×1616、25 fps、300 帧，3 倍速 | 72 掉帧 | 71 掉帧 |

Chrome 两侧启用了 c2.xring.hevc.decoder。候选在 1 倍和 3 倍速各记录 300 次 NV12 交付，结束时持有缓冲为 0。vkmark 是应用侧吞吐，Chrome 掉帧来自浏览器计数。Android 物理呈现帧率未采集。两轮 XCB 未显示可重复的性能优势，因此选用上游候选。同名 ICD 资产已接进正式源码，首次初始化与覆盖升级沿用同一部署路径。本轮真机验证了覆盖升级和新桌面会话部署，未另跑一次完整首次下载。游戏专项和可选故障探针仍待验证。

复核时另构建 dev.asl.g2079qa（构建 54）作为全新环境。小米隔离用户 12 的流式与非流式安装均由 PackageInstaller 返回 INSTALL_FAILED_USER_RESTRICTED，包未安装，故本次未获得完整首次初始化证据。隔离用户也未安装两个上游游戏目标。平板已切回主用户。

后续首次安装验收通过：小米平板隔离用户 12 新装 dev.asl.g2079qa 构建 54，通过界面完成约 293 MB Ubuntu 镜像下载、SHA-256 校验、展开、图形组件、中文支持、密钥环、FFmpeg、npm 和运行时检查。内置终端实际执行 touch 创建测试文件，并从该隔离环境核对文件存在。独立 KDE 组件安装完成后桌面正常出画，KWin PID 19102 的 maps 指向该新环境的 /opt/asl-gpu/libvulkan_panvk_g2.so，其 SHA-256 与上文候选一致。正式用户没有安装该候选。本轮不发版。LOR 和 TOTK 的游戏专项已记录，留待后续实测。