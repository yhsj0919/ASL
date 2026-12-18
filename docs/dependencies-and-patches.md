# 依赖版本与补丁清单

这份清单对应自研 ASL（Android 包名 `dev.asl`）。初版核对日期为 2026-12-03，最近复核见下文 2026-12-16。正式 APK 里使用的构件、预编译的来源、板端实验版本分别记录。上游入口用于核对新增版本。没有逐个实时检查的组件标为待核对。

## 当前构件

| 组件 | ASL 当前版本或来源 | 升级对照和落点 |
| --- | --- | --- |
| Xwayland | **24.1.15**，固定上游源包和 ARM64 预编译构件。 | [固定版本源码](https://www.x.org/releases/individual/xserver/xwayland-24.1.15.tar.xz) · [上游源码发布索引](https://www.x.org/releases/individual/xserver/) · [构建和校验说明](../dependencies/xwayland/README.md)。 |
| Mesa EGL / Gallium / GLX（Zink） | **26.3.2**，与 GBM、Venus 同一构建，由 [MesaPackages](../app/src/main/kotlin/dev/asl/runtime/MesaPackages.kt) 安装系统包。 | [固定版本源码](https://archive.mesa3d.org/mesa-26.3.2.tar.xz) · [Mesa 发布索引](https://archive.mesa3d.org/) · [构件目录](../app/src/main/assets/runtime/gpu/) · [会话加载代码](../app/src/main/kotlin/dev/asl/runtime/GraphicsBackend.kt)。[ARM64 构建脚本](../dependencies/runtime/gpu/build-mesa.sh) · [构件 SHA-256](../dependencies/runtime/gpu/mesa-assets.json)。 |
| Manet Vulkan ICD | 正式 APK 使用 **c6ffbdc5**，ARM64 ICD 包含 [Android kbase MSRTSS 兼容修复](../dependencies/patches/native/tools/ubuntu/patches/mesa/manet-kbase-disable-msrtss.patch)。旧正式构件为 **a2a7103fc7f**，同提交诊断构建能复现队列故障。 | [旧构件的上游提交](https://github.com/DsoTsin/mesa-manet/commit/a2a7103fc7f) · [跟踪分支](https://github.com/DsoTsin/mesa-manet/tree/manet-v15-magni-g2-ultra-nx) · [最新核对的分支提交 c6ffbdc5](https://github.com/DsoTsin/mesa-manet/commit/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca)。c6ffbdc5 已完成隔离对照及正式 APK 打包。APK 内 ICD SHA-256 为 da0a3afe821d72d6ce7ac69806c180c96d51f40733a74193254b6c07a6fc5cdf。首次硬件会话由 ASL 从 APK 部署，同一机制覆盖后续安装的 Linux 应用。 |
| Venus ICD、virglrenderer 和 vtest/render server | Guest APK 使用 **Mesa Venus 26.3.2**，沿用 26.3.1 vtest 移植与缓存内存类型补丁。宿主使用 **virglrenderer 1.3.0**。Guest ICD 和宿主 vtest 均包含外部 DMA-BUF 导入协议 5，沿用原 renderer 和 render server。 | [Mesa 26.3.2 源码](https://archive.mesa3d.org/mesa-26.3.2.tar.xz) · [virglrenderer 上游标签](https://gitlab.freedesktop.org/virgl/virglrenderer/-/tags) · [平板回归](graphics-validation.md)。 |
| libva 和 MediaCodec 桥 | **libva 2.24.1** 配套 ASL VA 驱动。Android MediaCodec 桥来自 DroidDeck 本地基线，已扩展为按捕获槽收帧和回传 PTS。 | [libva 2.24.1](https://github.com/intel/libva/tree/2.24.1) · [libva 发布页](https://github.com/intel/libva/releases) · [桥接和协议说明](../dependencies/runtime/README.md)。上游发布页标记最新为 2.24.1。 |
| Ubuntu ARM64 | ASL 自有基础镜像 ubuntu-r1-asl-kwin1-xwayland1，KDE 单独安装。 | [APK 固定清单](../app/src/main/assets/runtime/ubuntu-image.json) · [ASL-Runtime](https://github.com/yhsj0919/ASL-Runtime/releases/tag/ubuntu-r1-asl-kwin1-xwayland1) |
| 原生合成器、Linux 启动 hook、PulseAudio | 源自本地 **DroidDeck 0.7.11 / c6169cba808d82f4d247b00bf01827506c1db54d** 验证基线。宿主 PulseAudio 已更新至 **17.0**。 | [DroidDeck 基线](https://github.com/Droid-Deck/DroidDeck/commit/c6169cba808d82f4d247b00bf01827506c1db54d) · [DroidDeck 发布页](https://github.com/Droid-Deck/DroidDeck/releases) · [ASL 基础依赖说明](../dependencies/README.md)。 |
| Android 终端、解压与 UI | Termux **0.118.3**，终端 JNI 另做 ARM64 16 KB 对齐构建；zstd-jni **1.6.0-2**；Miuix **0.8.8**；Compose BOM **2026.12.00**；Activity Compose **1.13.0**；Commons Compress **1.28.0**。 | [Termux 固定版本](https://github.com/termux/termux-app/tree/v0.118.3) · [zstd-jni 发布页](https://github.com/luben/zstd-jni/releases) · [Miuix 发布页](https://github.com/compose-miuix-ui/miuix/releases) · [Compose BOM 版本表](https://developer.android.com/develop/ui/compose/bom/bom-mapping) · [Activity 发布记录](https://developer.android.com/jetpack/androidx/releases/activity) · [Commons Compress 发布记录](https://commons.apache.org/proper/commons-compress/changes.html) · [实际 Gradle 版本声明](../app/build.gradle)。 |

## 2026-12-16 · 第二批实际合入

- [libva 2.24.1](https://github.com/intel/libva/tree/710eb465c6277ee2cac3e6948767b01eebe7e77a) 按编号应用 dependencies/patches/libva 两个补丁。Ubuntu ARM64 用 Meson release、with_x11=no、with_wayland=yes、prefix=/usr 构建，移除三个库的构建 RUNPATH。VideoCodecBridge 在启用后统一部署核心、DRM 和 Wayland 库。系统 FFmpeg 对同一 H.264 片段前 120 帧硬解读回与软解的 NV12 framemd5 相同。覆盖安装后 KDE 原版 mpv 报 VA-API 1.24，硬解播放 120 帧并退出，125 个 NV12 直出，held=0。
- [Termux 0.118.3](https://github.com/termux/termux-app/tree/5b657c6adf4304e5198951ce815fe0205dcac29c) 两个库从对应模块源码构建，JNI 通过 termux-native/rebuild.py 使用 NDK 29 重编。平板执行 APK 类及原生库的独立测试，PTY 从 24×80 调为 35×109，子进程退出码 0。zstd-jni 1.6.0-2 和 Commons Compress 1.28.0 成功读取随包音频归档 78 项，拒绝损坏输入。未重装完整 Ubuntu。
- Compose BOM 2026.12.00、Gradle 9.9.4、AGP 9.5.3、内置 Kotlin 和 Compose 编译插件 2.5.0。编译 API 37.2，最低和目标仍为 35。平板 QA 用户 11 验证 KDE 启动和融合模式 Kate 独立窗口。
- 当前维护线核对结果为 MaliBridge 1109416、virglrenderer 1.3.0、Xwayland 24.1.15、KWin 6.6.7、FFmpeg 8.0.4。Xwayland 26.0.99.904 为预发布。Plasma 跨版本升级、FFmpeg 8.1 系列和宿主私有原生库不在本批验收范围。Android 宿主二进制中能确认 PulseAudio 13.0 和 libsndfile 1.0.31。

## 2026-12-16 上游复核（ASL v0.1.16，9c85b43）

以下是源码与发行仓库对照，未修改运行代码或实测新版。范围为 ASL 直接依赖和随包组件，不含 Ubuntu 全部间接依赖和用户安装的应用。

| 组件及来源 | 同步建议 |
| --- | --- |
| [DroidDeck 0.7.11 → 0.8.0](https://github.com/Droid-Deck/DroidDeck/compare/0.7.11...0.8.0) | 优先审查 [posix_spawn](https://github.com/Droid-Deck/DroidDeck/blob/0.8.0/tools/nativeguest/hook/exec.c) 在 fork 后绕开持锁包装函数的处理，验证路径映射、保留 FD、WPS 和 IDE 子进程。另查 [音频](https://github.com/Droid-Deck/DroidDeck/blob/0.8.0/app/src/main/java/com/droiddeck/launcher/audio/PulseAudioComponent.java) 启动失败退避和普通 AAudio 回退，测切耳机和后台恢复。 |
| DroidDeck 开发分支 12 月 15 日 | [KWin 分工](https://github.com/Droid-Deck/DroidDeck/pull/3939) 与 ASL 一致，参考实际加载确认。[崩溃归因](https://github.com/Droid-Deck/DroidDeck/pull/4266)、[页缓存回收](https://github.com/Droid-Deck/DroidDeck/pull/4335)、[BC 纹理上传](https://github.com/Droid-Deck/DroidDeck/pull/3513) 分开评估。Components 的 FEX、DXVK、VKD3D 更新不进入默认 ARM64 镜像。 |
| [Mesa 26.3.1 → 26.3.2](https://docs.mesa3d.org/relnotes/26.3.2.html) | 优先隔离构建 EGL、GLX、Gallium、GBM 和 Venus，关注 Wayland 分配失败清理、Zink 单采样 resolve、WSI 图像类型。独立 G2 ICD 另查 AFBC 对齐与描述符修复。 |
| [G2 6c81aa8 → 927435d](https://github.com/freefrank/mali-g2-panvk/compare/6c81aa8...927435d) | 133 个提交含实验及文档。[CRC](https://github.com/freefrank/mali-g2-panvk/commit/c1a4485)、[着色器](https://github.com/freefrank/mali-g2-panvk/commit/1c73efc)、[u_trace](https://github.com/freefrank/mali-g2-panvk/commit/c74e90a) 分开验证。保留共享性和栅栏补丁，不启用跳过等待的实验。[JimVulkan 1.5 → 1.6](https://github.com/JimVulkan/mali-panvk/commit/67f3b1d) 参考别名写入后旧瓦片和查询忙等修复，ASL 只借用其部分实现。 |
| Manet c6ffbdc5、MaliBridge 1109416、virglrenderer 1.3.0 | 对应上游分支或稳定标签未发现更新。 |
| KWin 6.6.7+asl2、Xwayland 24.1.15+asl1 | 保留。KWin 6.8.4 随 Plasma、Qt、KF 整体验证，Xwayland 26.0.99.904 为预发布。 |
| FFmpeg 8.0.4+asl4、libva 2.23.0 | 8.0 分支保留。8.1.4 另测排空、seek、AV1、VVC 和编码。libva 2.24.1 评估见后文。 |
| 终端和解压 | Termux 0.118.0 → 0.118.3 先比较两个终端模块，保留 16 KB 对齐。zstd-jni 1.5.7-4 → 1.6.0-2、Commons Compress 1.27.1 → 1.28.0 单测首次解包和损坏包处理。 |
| UI 和构建 | Compose BOM 2026.03.01 → 2026.12.00。Activity Compose 1.13.0、Miuix 0.8.8、AndroidSVG 1.4 在现用坐标下未见更高稳定版。AGP 8.13.2 → 9.5.3、Kotlin 2.3.20 → 2.5.0、Gradle 8.13 → 9.9.4 各为独立候选，组合待验。 |
| 原生库 | 宿主 PulseAudio 17.0、Wayland server 1.26.0、libffi 3.8.3、libepoxy 1.5.10、libsndfile 1.2.2、libltdl 2.6.2。libc++_shared 的 ELF Build ID 与 NDK 30.0.16248370 一致（48896bc02543d915439f872cc76d2a751e62fd98）。Ubuntu KDE 的 PipeWire 见下文。 |

### 2026-12-16 同步进度

上表为初次盘点。DroidDeck 启动、音频恢复和页缓存补丁，Mesa 26.3.2、G2 [exp209 3c468a7](https://github.com/freefrank/mali-g2-panvk/commit/3c468a7)、FFmpeg 8.1.4+asl2、libva、终端、解压与构建工具链已分批合入。暂缓两组版本迁移，KWin 6.8 随 Plasma/Qt/KF 整体验证，Xwayland 26 等稳定版。JimVulkan 和 DroidDeck 开发分支仅供逐项参考，不代表全部移植。

### PipeWire 1.6.12

[上游 1.6.12](https://github.com/PipeWire/pipewire/tree/d3069f761fe7d6e54980d55d59de22ce8cdf6bb4) 主要采用 MIT，例外见上游 LICENSE 及包内 copyright。[Ubuntu 打包配置](https://ports.ubuntu.com/pool/main/p/pipewire/pipewire_1.6.2-1ubuntu1.4.debian.tar.xz) 保留 BlueZ MIDI 代理析构补丁，补充线程循环符号清单和 nodoc 构建条件。[构建脚本](../dependencies/runtime/pipewire/build.sh) 用于已装构建依赖的 Ubuntu 26.04 arm64。平板隔离编译使用单独解出的构建依赖，未运行完整上游测试。

KDE 安装和已有桌面升级共用七个 1.6.12-0ubuntu1+asl1 包，交由 APT 一次处理，禁止移除其他包。仅处理已知的 Ubuntu 1.6.2-1ubuntu1 系列及本版本，保留手动锁定的其他版本。不随基础 Ubuntu 强装。已自行安装额外且严格绑定版本的 PipeWire 插件可能阻止升级，需要同版本配套包。

隔离用户 11 实测覆盖。Ubuntu 签名源当时提供 1.6.2-1ubuntu1.3。预演升级 7、新增 0、移除 0，APK 安装后七包版本一致，dpkg --audit 无输出，旧库和安装暂存目录已清除。KDE Konsole 下 ASL 摄像头兼容库和 GStreamer 插件加载系统 PipeWire 1.6.12。[合成视频测试](../dependencies/runtime/pipewire/verify.sh) 读回 320×240 YUY2 红帧 12 帧，1843200 字节逐字节一致。融合 Kate 和 KWin 同时运行。未开启实体摄像头，未清空环境重装 KDE。

### Ubuntu 软件包管理入口（2026-12-16）

自建镜像沿用了部分 DroidDeck 组件。KDE 的普通进程设置 DDNATV_REAL_IDENTITY=1。镜像的 apt 和 apt-get 写操作经 sudo 转交，su 也委托 sudo。原 sudo 与 pkexec 调用的 /usr/local/bin/droiddeck-root 不存在，导致操作在 APT 启动前失败。

首次初始化和覆盖升级部署 [asl-admin](../app/src/main/assets/runtime/asl-admin)，迁移引用旧入口的 Bash 包装器，保留 sudoedit 链接。应用内安装和终端写操作共用这个入口，仅在子命令中恢复 Guest 的管理身份，不改变 Android 凭据。保留参数边界、退出状态、APT 锁等待和 udev 兼容目录。KWin 的 DROIDDECK_NESTED_SCALE 是已有二进制协议，不能单改环境变量名称。本地 APT 源、包版本后缀和 JNI 名称仍沿用旧标识。

隔离用户 11 覆盖安装后，Konsole 调用 sudo、pkexec、su 均得到 Guest UID 0，调用前后终端 UID 1110293。测试退出码 37 和含空格、分号的参数原样传递。独立索引 apt-get update、apt-get install ./test.deb、sudo apt-get purge asl-admin-qa 成功，dpkg --audit 无异常。应用内商店完成检索与预演，主用户手动确认后页面显示「pipewire 已安装」。该状态不区分原本已装和本次新装。未重装根镜像。

### DroidDeck 首批移植验收（2026-12-16）

- 来源为 [DroidDeck 0.8.0 的 exec.c](https://github.com/Droid-Deck/DroidDeck/blob/f51233cd51e9273fecdba75f6f595bb5aad51882/tools/nativeguest/hook/exec.c)、[音频恢复](https://github.com/Droid-Deck/DroidDeck/blob/0.8.0/app/src/main/java/com/droiddeck/launcher/audio/PulseAudioComponent.java) 和 [PageCacheTrim](https://github.com/Droid-Deck/DroidDeck/blob/aeee93a/app/src/main/java/com/droiddeck/launcher/session/PageCacheTrim.kt)，许可证见 [DroidDeck-LICENSE](../dependencies/runtime/DroidDeck-LICENSE)。
- 两套 hook 保留 c6169cba 基线和 ASL 补丁，最后追加 nativeguest-spawn-shell.patch。只迁移 system/popen 通过已有 posix_spawn 执行的路径，未引入上游游戏进程交接。首次初始化、覆盖升级及窗口启动复用 installWindowComponents，Gradle 打包前核对 SHA-256。
- 音频保留原输出模块，启动期失败按 250、1000、2000、4000 ms 退避，输出改为普通模式。稳定运行后退出直接重启。超过重试次数等下次启动或设置变更。隔离用户 11 的正常运行退出和启动 503 ms 后退出均恢复，pactl 确认 performance_mode=0，pacat 写入 1 秒静音流成功，关闭开关后宿主退出。没有验收扬声器听感或蓝牙路由。
- 相同图形进程内共享页缓存监控，跟踪 Linux 子进程存活，不随显示断开重启。按上游 500 ms 采样、120 秒重扫，文件缓存增长 256 MiB 或 MemFree 低于 1 GiB 且增长 128 MiB 时，仅对两个私有目录 home/asl/.cache 和 var/cache/apt/archives 内至少 8 MiB 的普通文件执行 POSIX_FADV_DONTNEED。NDK 构建见 build-page-cache.ps1。实测增长 258 MiB 时系统接受 141/141 次建议，实际回收量和低内存退出改善待测。
- 平板隔离用户覆盖后两份库哈希与打包清单一致。KDE 内 Konsole 完成四线程共 32 次 popen 输出和 32 次 system 退出码校验。融合模式 Kate 打开后有缓冲提交和释放，原 KWin、Konsole 仍在。未清空系统重做首次初始化。

## 关键补丁和顺序

### Xwayland 24.1.15

[正式构建脚本](../dependencies/xwayland/build.sh) 的顺序为 **0001 → 0003 → 0004 → 0005 → 0006 → 0007 → 0008 → 0009 → 0010**。

| 补丁 | 改动 |
| --- | --- |
| [0001](../dependencies/xwayland/patches/0001-linear-dri3-prototype.patch) | 建立线性 DMA-BUF 的 DRI3 导入路径。 |
| [0002](../dependencies/xwayland/patches/0002-benchmark-legacy-linear-opt-in.patch) | 旧式线性协商对照，供基准测试使用。 |
| [0003](../dependencies/xwayland/patches/0003-advertise-dri3-linear-modifiers.patch) | 公布支持的线性 modifier，管理 pixmap 导入、导出的 DMA-BUF FD。 |
| [0004](../dependencies/xwayland/patches/0004-rootless-xdg-prototype.patch) | 在 rootless 模式将 X11 顶层窗口映射成 xdg 窗口。 |
| [0005](../dependencies/xwayland/patches/0005-rootless-toplevel-events.patch) | 补齐独立顶层窗口的事件与窗口操作。 |
| [0006](../dependencies/xwayland/patches/0006-asl-rootless-transient-surfaces.patch) | 传递菜单浮层归属、父窗口和原始坐标。 |
| [0007](../dependencies/xwayland/patches/0007-asl-x11-startup-dialog.patch) | 标记没有父窗口的启动对话框，配合 ASL 合成器按自身尺寸显示。 |
| [0008](../dependencies/xwayland/patches/0008-bind-dmabuf-for-linear-dri3.patch) | 在线性 DRI3 的共享内存会话中也绑定 linux-dmabuf，允许客户端提交线性缓冲。 |
| [0009](../dependencies/xwayland/patches/0009-flip-rejection-trace.patch) | 按原因限频记录 Present Flip 拒绝。 |
| [0010](../dependencies/xwayland/patches/0010-experimental-child-subsurface-present.patch) | 线性 DRI3 子窗口直交，保留当前帧读回，Composite 命名 pixmap 后回退 Copy。 |

### Mesa、Manet 与 libva

Mesa 26.3.1 的常规构建记录为 **0006 → 0007 → 0008**。0004、0005、0009 的同类修复已经存在于该源码基线，升级时先核对源码等价实现。VA 兼容 EGL 与常规 EGL 分开验收。源码基线和构件测试以[迁移记录](alr-migration.md#2026-12-02--mesa-2631-wayland-黑屏修复)及[硬解验证记录](graphics-validation.md)为准。

| 补丁 | 改动和用途 |
| --- | --- |
| [Mesa 0001–0003](../dependencies/patches/native/tools/ubuntu/patches/mesa/) | Turnip/KGSL 的 KHR display、UBWC 布局和 WSI 设备号。当前 ASL 的 Mesa 26.3.1 构建未启用 Turnip。 |
| [Mesa 0004–0005](../dependencies/patches/native/tools/ubuntu/patches/mesa/) | Zink 重新绑定时重建采样视图；创建深度/模板视图前校验相应 aspect。 |
| [Mesa 0006–0008](../dependencies/patches/native/tools/ubuntu/patches/mesa/) | 在没有标准 DRM render node 时正确标识硬件 Zink、保留 Wayland Kopper，并在线性 modifier 上重试共享图像。 |
| [Mesa 0009](../dependencies/patches/native/tools/ubuntu/patches/mesa/0009-zink-disable-msrtss-on-panvk.patch) | 在 PanVK 禁用 Zink 的 MSRTSS，避免单采样图像分配大量多重采样影子缓冲。正式 APK 另统一 GLX/EGL/Gallium 版本，避免 GLX 绕开该规避。 |
| [Mesa 0010–0011](../dependencies/patches/native/tools/ubuntu/patches/mesa/) | 0010 为 Wayland 无 DRM 的 Zink 初始化重试；0011 只在显式硬解兼容会话使用 Mali VA 显示载体。 |
| [Manet CSF 快照](../dependencies/patches/native/tools/ubuntu/patches/mesa/manet-kbase-csf-error-snapshot.patch) | 在 kbase 完成单元报错时记录目标/完成序号、ring 读写位置和最后命令流。用诊断 ICD 验证；正式 APK 未打包该探针。 |
| [libva 0001](../dependencies/patches/libva/0001-wayland-explicit-asl-driver.patch) → [0002](../dependencies/patches/libva/0002-drm-opt-in-mali-video-carrier.patch) | 在 DRM 发现失败时支持显式选择的 ASL Wayland VA 驱动，再提供默认关闭的 Mali VA 显示载体。 |

### 原生会话与 Venus

- [原生 ASL 窗口补丁](../dependencies/patches/native/)的已记录链路为 `asl-xdg-popup` → `asl-floating-effects` → `asl-x11-startup-dialog` → `asl-wayland-startup-dialog` → `asl-close-visible-toplevel`。焦点、运行时路径和停止补丁见逐项索引。多个时期的构件如未记录哈希与补丁组合，不推定为全部生效。对应[基础依赖说明](../dependencies/README.md)。
- [普通用户 hook](../dependencies/runtime/nativeguest-ordinary-user.patch) 只给 Linux 图形会话透传非零用户身份，安装和更新仍走原本的管理入口。
- [Venus 构建与诊断补丁](../dependencies/patches/native/tools/venus/)覆盖 vtest/Android 宿主、WSI 内存类型缓存、读回互斥、对象销毁及环、Acquire、Present 计时。单个诊断 APK 用到的组合见[性能验证记录](graphics-validation.md)，不能由目录反推正式包打入了所有补丁。

## 升级检查

1. 先从 APK 资产、构建脚本或安装记录核对正式构件的源提交、版本、SHA-256 和补丁顺序。
2. 查表中的上游分支、标签或发行清单。将上游新增版本和已验收 ASL 版本分别记下，再查看相关源码差异。GPU ICD 的 manifest API 版本仅供 Loader 使用，不能作为源码提交标识。
3. 在隔离目录构建新版，确认每个补丁是已被上游吸收、仍需应用，还是需要改写；用正式入口回归渲染、缩放、资源释放和硬解，之后再替换 APK 资产。
4. 更新本表和[图形验证记录](graphics-validation.md)，补上构建状态、样片或探针、帧率、错误、资源消耗和回退版本。

[全量补丁索引](patch-index.md)包含仓库里保留的历史补丁。旧 PRoot、FEX、Gamescope、DXVK 等条目以迁移参考保存，当前是否纳入某个 APK 以构建入口和构件证据为准。

#### Venus 外部 DMA-BUF 导入

- Guest Mesa 26.3.1 先应用现有 vtest 移植、导入崩溃保护及缓存内存补丁，再应用 [DMA-BUF 导入补丁](../dependencies/patches/native/tools/venus/mesa-26.3.1-vtest-import-dmabuf.patch)。
- Android vtest 使用 virglrenderer 1.3.0 及既有 Android 补丁，再应用 [宿主导入补丁](../dependencies/patches/native/tools/venus/virglrenderer-vtest-import-dmabuf.patch)。沿用宿主 libvirglrenderer 与 render server 的既有资源导入命令。
- 两端通过协议版本协商导入能力。协商到旧版协议时保留现有渲染与导出行为。新协议在 UNIX socket 传递一个 FD，成功后使用普通资源 ID 和 unref 生命周期。
- 2026-12-05 隔离验证通过后，将两端构件一起编入正式 APK。宿主 vtest 构建须启用 `ENABLE_VENUS` 和 `HAVE_EVENTFD_H`，后者提供 Vulkan 时间线能力。冻结对照与真机结果见[图形验证](graphics-validation.md)。

#### Chrome Wayland 硬解隔离构建

- [Mesa 26.3.1 源码归档](https://archive.mesa3d.org/mesa-26.3.1.tar.xz)的 SHA-256 为 `4e4e438eac7b840a9383988cbb7c08dad8041da544b9319fc26d319fa7348961`。Venus 协议固定为 1.1.3，Wayland 协议固定为 1.49。
- Guest Venus 构建依次应用 [vtest 与同步栅栏](../dependencies/patches/native/tools/venus/mesa-26.3.1-venus-vtest.patch)、[缓存内存类型](../dependencies/patches/native/tools/venus/mesa-wsi-cached-types.patch)、[外部 DMA-BUF 导入](../dependencies/patches/native/tools/venus/mesa-26.3.1-vtest-import-dmabuf.patch)、[X11 CPU 重试](../dependencies/patches/native/tools/venus/mesa-26.3.1-x11-dri3-cpu-retry.patch)和 [X11 DRI3 线性转写](../dependencies/patches/native/tools/venus/mesa-26.3.1-x11-dri3-linear-blit.patch)。
- Zink 候选应用 [保留导入布局](../dependencies/patches/native/tools/venus/mesa-26.3.1-zink-preserve-dmabuf-modifier.patch)和 [发现载体不启用 KMS](../dependencies/patches/native/tools/venus/mesa-26.3.1-zink-va-carrier-no-kms.patch)。[DRM 载体实验入口](../dependencies/runtime/codec/experiments/drm-carrier/launch.sh)只在子进程内提供平台类型的 render node 枚举。
- 隔离构件保存在 `build/venus-wayland-candidate`。Zink 候选仅构建了 Zink，正式资产包含的其他驱动和既有补丁需随正式版本一起重编和复测。[真机记录](graphics-validation.md#venus-vtest-native-fence-and-fixed-youtube-video)
## FFmpeg 与 VA-API 排空

- 上游基线为 Ubuntu Resolute ARM64 FFmpeg `7:8.0.1-3ubuntu2`。原始
  FFmpeg 归档、Ubuntu 打包归档、.dsc 和上游签名均保存在
  [源码目录](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/source/)。
  [Ubuntu 源码包目录](https://archive.ubuntu.com/ubuntu/pool/universe/f/ffmpeg/)
- ASL 补丁为 [显式排空和重置](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/ffmpeg-8.1.4-asl.patch)。
  H.264 的 VA-API 空包路径在交付延迟帧前通知 ASL 排空，seek 显式重置。
- 用 [完整包构建脚本](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/build-ubuntu-8.1.4.sh)
  生成同版本软件包。真机验收后，把 ffmpeg 及其匹配的运行库 deb 连同
  写有完整 dpkg 版本号的 version 文件打入 APK 的 runtime/ffmpeg 资产目录。
  初始化及已有 Ubuntu 的升级使用同一次 apt 事务。后续更新由 ASL 提供。

### 2026-12-10 · 桌面组件升级核对

- KDE 的 EGL、GBM、Gallium 已从 APK 成套加载 Mesa 26.3.1。真机确认 KWin 仍以 MaliBridge 进行 OpenGL 合成。
- 平板 Ubuntu 定向更新 21 个包，包括 D-Bus 1.16.2-2ubuntu4.1、OpenSSL 3.5.5-1ubuntu3.8、Expat 2.7.4-1ubuntu0.5、SQLite 3.46.1-9ubuntu0.5、zstd 1.5.7+dfsg-3ubuntu0.1、libXi 2:1.8.2-2ubuntu0.26.04.2 和 CA 证书。APT 无新增或移除包。
- Xwayland 24.1.15 已迁移 0001 和 0003–0015。0009 保留上游对 drawable 和 pixmap 尺寸的双重检查，并保留 ASL Present 拒绝原因追踪。
- 小米平板真机对照：ASL 外层 24.1.10 和 24.1.15 使用相同会话和启动参数均能启动。EGL 初始化失败、glamor 回退来自 KDE 内层发行版自带的 24.1.10，升级前后的 KDE 日志均有这条提示。初始化和图形组件更新通过 dpkg-divert 将 Ubuntu 原包落到 /usr/bin/Xwayland.distrib，由 /usr/bin/Xwayland 链接到 /opt/asl-x11/Xwayland 24.1.15。平板覆盖升级验证了两个入口版本、KDE 内层 xmessage 可见和融合模式 xterm 正常映射。全新初始化与更新共用此安装函数，本轮未重置平板。新版仍回退软件，KWin 的 linux-dmabuf 反馈无法解析主 DRM 设备，宿主 /dev/dri 只有 card0，没有 renderD*，ASL 可用的 /dev/mali0 是 Mali 字符设备。Xwayland 的 GBM 初始化在创建 EGL display 前就要求有效的 DRM render node。内层公布 Present，未公布 DRI3，KWin 本身仍以 Mali/Zink 做 OpenGL 合成。 独立探针复用了 KDE 会话的 Mesa/Zink 和 MaliBridge，验证 /dev/mali0 上能创建 GBM 设备、初始化 EGL 1.5 并导出 RGB DMA-BUF。若实现兼容，应只在可验证的 Mali 会话中补足 Xwayland 的 GBM 设备选择，并继续验证 KWin 导入、同步和缓冲归还。此探针尚未验证完整的 glamor 初始化或 DRI3 设备语义。
- KDE 内层 24.1.15 隔离验证：只在 KDE 测试进程打开 /dev/mali0，初始化 EGL 1.5 和 Mali/Zink glamor。标准 linux-dmabuf v4 反馈因 DRM 设备无法解析而丢弃 tranche，首轮虽初始化成功，但没有提交窗口缓冲。隔离版用 v3 已发布的格式列表选择显式线性 RGB 后，确认 KWin 接收 create_immed/attach，并归还同一组 wl_buffer（滚动测试中 #34、#35、#36 循环）。xmessage 为 IsViewable，恢复正式配置后融合模式 XTerm 正常打开。
- KWin 6.6.7 释放探针以 Wayland 缓冲 ID 和 DMA-BUF inode 对齐 create_immed 与 release。例：缓冲 #35（inode 215709）收到 release 时，内核 reservation 导出的 sync_file 有 1 个未信号的栅栏。单独的 EGL 调用插桩未取得采样时间，最终以同一 DMA-BUF 的 kernel sync_file 信号作为允许复用的依据。
- [0016 KDE Mali GBM 与释放栅栏](../dependencies/xwayland/patches/0016-asl-kde-mali-gbm-release-fence.patch) 已接入初始化和图形组件更新。仅 KDE MaliBridge 会话尝试该路径。生产端提交前等待 GPU 完成，消费者释放时用 DMA_BUF_IOCTL_EXPORT_SYNC_FILE 导出同一缓冲的栅栏，异步等待成功才归还可用队列。保留软件回退，不把 /dev/mali0 当成 DRI3 render node。
- 隔离待合入版滚动和窗口复制测试共记录 104 次栅栏等待和 104 次成功，未见同一 ID 在等待期间重新挂载。覆盖安装的融合回归发现软件路径访问了尚未初始化的 glamor 私有键，已把判定移到访问之前。最终正式 APK 上 KDE 内层确认 EGL 1.5/Mali，xmessage 为 IsViewable，融合 XTerm 正常映射。首次初始化和覆盖更新共用这些构件，本轮实测覆盖更新。
- ASL 外层保留 24.1.15。mpv 通过 X11 EGL 使用 MaliBridge 和 VA-API 硬解播放 H.264 短片至 EOF，连续收到 Present Flip 完成事件（mode=1）。结果用于启动、直交和短片播放冒烟验证。
#### KDE X11 mpv 短片对照

正式 APK 在小米平板上播放同一段 1920×1080、60 fps、20 秒的 H.264 彩条样片（1200 帧）。两轮分别冷启动 KDE，使用全屏 mpv `--vo=x11 --hwdec=no --framedrop=vo`，只对软件对照轮的 KDE 子会话设置 `XWAYLAND_NO_GLAMOR=1`。两轮均播到 EOF，播放中 Android 抽帧显示正常彩条。

| 指标 | Mali glamor | Xwayland 软件兜底 |
| --- | ---: | ---: |
| mpv X11 输出估算帧率，约第 1–20 秒 | 60.0 fps | 60.0 fps |
| 约第 19.8 秒记录的输出掉帧 / 解码掉帧 | 3 / 0 | 2 / 0 |
| CPU（mpv / 内层 Xwayland / KWin / ASL 图形进程，单核=100%） | 308% / 33% / 4% / 11% | 296% / 39% / 25% / 11% |
| ASL 图形进程 Graphics，基线 / 播放中最高采样 / 关闭后（MiB） | 258.8 / 287.9 / 285.4 | 287.3 / 287.3 / 285.6 |
| 内层 Xwayland FD，基线 / 播放中 / 关闭后 | 20 / 24 / 23 | 14 / 15 / 14 |
| KWin DMA-BUF 数，基线 / 播放中最高采样 / 关闭后 | 26 / 36 / 26 | 24 / 24 / 29 |
| ASL 图形进程 FD，基线 / 播放中最高采样 / 关闭后 | 267 / 278 / 269 | 268 / 266 / 272 |

帧率来自 mpv 的帧序号和输出掉帧计数，未测 Android 逐帧呈现。CPU 取播放中约 8.3 秒的进程时间差。Graphics 取 Android meminfo，DMA-BUF 数来自进程 fdinfo，同一 DMA-BUF 可能在多个进程持有。mpv 两轮均退出，但图形内存和整个会话的 FD 未完全回到各自基线。暖机预跑的 Mali glamor 也曾在约第 19.8 秒记录 146 次输出掉帧，本次短测不能判断波动原因或资源是否持续累积。对照结束已恢复正式 KDE 配置，融合模式 XTerm 正常打开。
#### KDE X11 mpv 反复开关和 Android 呈现

沿用正式 APK 和 1080p60 的 20 秒样片，在同一个 KDE 会话内独立启动 mpv 七次，每轮播至 EOF 并退出，关闭约 2 秒后采样。前四轮物理屏关闭但 scrcpy 镜像仍运行，后三轮通过 SurfaceFlinger 确认内置屏幕为 On。

| 关闭后的指标 | 前四轮基线 → 各轮 | 亮屏后三轮基线 → 各轮 |
| --- | --- | --- |
| Xwayland FD 数 | 20 → 23 / 23 / 23 / 23 | 23 → 23 / 23 / 23 |
| KWin DMA-BUF 数 | 25 → 31 / 34 / 36 / 37 | 37 → 37 / 37 / 37 |
| ASL 图形进程 Graphics（MiB） | 524.8 → 525.1 / 525.2 / 525.4 / 525.4 | 434.1 → 434.1 / 434.1 / 434.1 |
| mpv 输出掉帧，近片尾采样 | 3 / 3 / 2 / 2 | 2 / 5 / 2 |

Xwayland 的额外 FD 采样为 socket，关闭后没有积累 DMA-BUF 或 sync_file。KWin 与 ASL 持有 34 个相同 inode 的 29,310,976 字节输出缓冲，说明 FD 显示的是同一批共享对象，不能相加当作独占显存。KWin 6.6.7 的 EGL swapchain 会在所有槽忙时追加可复用槽，且没有每次关闭 X11 应用时清空槽的路径。实测留存池随后进入平台期，未定位到持续增长的泄漏，因此本轮没有修改合成器或栅栏逻辑。

实际呈现使用亮屏时目标 BLAST 图层的 SurfaceFlinger latency 第二列，并用 Perfetto 的时钟快照对齐宿主 `QueuePresentKHR`。亮屏第 2 轮采到末段 3.27 秒为 59.69 次/秒，最长帧间隔约 25.14 ms。亮屏第 3 轮稳态 18.47 秒为 59.49 次/秒，最长 33.42 ms。另有 83.35 ms 和 75.01 ms 的间隔，都紧邻 mpv EOF、从视频切回桌面，对应宿主连续约 75.5 ms 没有提交新缓冲。亮屏第 2 轮的 5 个 mpv 掉帧在首次一秒采样时已产生，采到的实际呈现末段没有再次累积。此前 146 帧的高掉帧轮未复现，无法把它归因到 mpv、Xwayland 或 KWin 的单一阶段。软件兜底 mpv 短片回归正常，已恢复正式 Mali glamor 配置并复测融合 XTerm。
- [libva 2.24.0](https://github.com/intel/libva/releases/tag/2.24.0) 增加 H.264 缺失参考图像标志、调整 X11 环境变量读取并补充受保护会话跟踪。[2.24.1](https://github.com/intel/libva/releases/tag/2.24.1) 补齐 secure_getenv 兼容实现所需的头文件。现有玄戒尾帧排空、seek 和 DMA-BUF 交付由 ASL 驱动和桥接链路处理，保留 libva 2.23.0 与 ASL 的 Wayland、DRM 补丁。系统 FFmpeg 使用 VA-API 1.23 和 ASL MediaCodec 驱动，将带 B 帧的 H.264 样片读回为 NV12，全片 600 帧、零解码错误。mpv 短片验证也使用现有库。

## Mesa 单版本验收

ASL ARM64 使用 26.3.2-0ubuntu0+asl1。[打包脚本](../dependencies/runtime/gpu/package-mesa.sh) 保留 Ubuntu 的七个包名以满足反向依赖。libgbm-dev 与 libgbm1 同版本，KDE、融合模式和 MaliBridge 共用系统 Gallium。首次初始化和覆盖升级都经 installWindowComponents 批量安装，核对 dpkg 状态和文件后才移除旧私有库。APT 对该版本设优先级 1002。

该构建只覆盖 ASL 使用的驱动。mesa-vulkan-drivers 提供 Venus 和 Lavapipe，未打包 Intel、Radeon 等桌面 ICD。独立的 Android GPU 后端继续保留。

小米平板隔离用户 11 的已有环境升级通过，未重装基础镜像。dpkg 审计无异常，两个 GBM 包的 APT 候选版本一致。KWin、Plasma 和两层 Xwayland 加载系统 GBM。融合模式 Kate 独立窗口收到并释放缓冲。Zink 在 MaliBridge、G2 PanVK 和 Venus 可用，软件渲染识别为 llvmpipe。

H.264 经 FFmpeg VA-API 解码的 120 帧 NV12 与软件参考逐帧校验值和 PTS 一致。mpv 在 X11 EGL 和 Wayland 各播放 120 帧，均使用 VA-API 并正常结束，玄戒解码器关闭后持有缓冲为 0。

## FFmpeg 8.1.4 隔离构建

固定 n8.1.4（b591b1fc0f69af869a2462963b96ef8aeeb456b6），[候选构建脚本](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/build-ubuntu-8.1.4.sh) 接受 Ubuntu 源码目录和 FFmpeg Git 目录。ASL 排空、重置、HEVC 参数集与 AV1 完整 OBU 改动合成一份补丁。

平板隔离用户 11 用 Clang 和独立开发库构建共享库及命令行程序。七个共享库与系统版对比未发现缺失的动态导出符号。H.264 1080p60 前 120 帧与已有软解参考一致。asl-probe 的 AV1、HEVC、VP9 各 8/10 位共六组，每组 60 帧，VA-API 下载 NV12 或 P010 后与同版软解的 framemd5 数据行一致，含时间戳。

### 2026-12-16 正式包候选验收

隔离用户 11 补齐 Ubuntu 构建依赖和 glslang-tools。生成 7:8.1.4-3ubuntu2+asl2，
22 个 deb、11 个 ddeb 和 buildinfo 均通过 changes 中的 SHA-256 核对。
安装后 dpkg 审计无异常。首次初始化和已有环境升级共用安装函数，八个包状态与版本一致后写完成标记。
本轮验证覆盖升级和 APK 资源，未重装基础镜像。

- H.264 1080p30 带 B 帧，第 4 包后同步首帧会阻塞后续输入。仅对提供 ASL 排空扩展的 H.264 VA-API 重排流预留两帧后，600 帧和循环 1200 帧 NV12 数据、PTS 及尾帧一致。进程内 seek 三阶段输出 80、600、300 帧，软硬解一致。
- AV1、HEVC、VP9 的 8/10 位各 60 帧和进程内 seek 均通过。普通 H.264/AAC 和旧功能清单通过。玄戒 H.264 High、HEVC Main/Main10 各编码并回解 60 帧。
- VVC SAO 样本 60 帧通过。长期参考 MP4 的原始时间戳软硬解不同，8.0.4 同样复现。忽略编辑列表并按帧序归一后 20 帧像素一致，原始 PTS 未通过。直接输入 Annex B 裸流仍有 unmatched slices，未启用新的裸流路径。
- [libsndfile 1.2.2](https://github.com/libsndfile/libsndfile/tree/72f6af15e8f85157bd622ed45b979025828b7001) 替换 1.0.31。NDK r29，LGPL 2.1，构建脚本、许可证和 [读写探针](../dependencies/runtime/android/libsndfile/verify.c) 同目录。40 个 sf_ 导出一致，LOAD 对齐 16 KiB。平板 Android 原生探针验证 48 kHz 立体声 PCM16 WAV 480 帧逐样本一致，未实测扬声器。

## Android 宿主 Wayland 与 libffi（2026-12-16）

- [Wayland 1.26.0](https://gitlab.freedesktop.org/wayland/wayland/-/tree/87cc8a8728a923fc57938faa81ba0e74f34ecdc7) 使用同版 scanner 生成协议。[libffi 3.8.3](https://github.com/libffi/libffi/tree/0051b11c99779f8aa9ea912919c8421dea3e7a24) 使用 AArch64 调用约定。构建脚本和许可证见[构建目录](../dependencies/runtime/android/wayland/)。在 ARM64 Ubuntu 空目录执行 generate.sh，在 Windows 同一构建目录用 NDK r29 执行 build.ps1。将 gen 下的两份 so 放入 arm64-v8a 并更新 nativeguest-build.json。
- 两种模式使用同一个宿主合成器，原有 DMA-BUF 栅栏及窗口补丁保留。首次安装和覆盖更新由 Android 安装 APK 原生库，构建前校验两库 SHA-256。Ubuntu 内部的 glibc 库使用独立 ABI，未添加私有副本和切换脚本。
- 平板隔离用户 11 覆盖安装。KWin、Plasma、内外 Xwayland 启动，Konsole 命令可用，glxinfo 报 Zink Mali-G2。融合 Kate 通过 Wayland 连接，Ctrl+N 标题变为无标题，观察到缓冲挂载与释放。切回 KDE 后 KWin PID 未变，Konsole 再次接收命令。两库原有导出符号均保留，设备安装目录文件与 APK 解包哈希一致。未清空重装。

## PulseAudio 模块加载器（2026-12-16）

宿主 libltdl.so 来自 [GNU Libtool 2.6.2](https://ftp.gnu.org/gnu/libtool/libtool-2.6.2.tar.xz) 的 libltdl 子目录，子目录 configure.ac 保留上游版本字符串 2.4.3a。沿用 PulseAudio 13 私有 ABI。见[构建脚本、配置与许可证](../dependencies/runtime/android/libltdl/)。ARM64 Ubuntu 在 libltdl 目录执行 configure --host=aarch64-linux-android CC=gcc --disable-static，保留生成的预加载表，将 libltdlc 名称统一为 libltdl。Android 缺少 glibc 的 argz，移除 HAVE_*ARGZ* 宏并编译上游自带实现。71 个原有导出符号均保留。

隔离用户 11 新旧版本均加载 module-native-protocol-unix 和 module-aaudio-classic-sink。新版播放 44.1 kHz 测试音时输出端进入 RUNNING，paplay 返回 0，未做听感确认。KDE 和融合 Kate 并行运行，关闭音频输出后音频进程退出，测试开关恢复为关闭。宿主库随 APK 安装与更新，无需向 Ubuntu 另装副本。

Venus 的 ASL-Native/tools/venus/ci-build.sh 固定 [libepoxy 1.5.10](https://github.com/anholt/libepoxy/tree/c84bc9459357a40e46e2fec0408d04fbdde2c973)，本轮未替换该库。

## Android PulseAudio 17.0

2026-12-16。宿主服务、libpulse、common、core 和四个模块文件统一为 17.0。首次启用与覆盖升级都由 LinuxAudioOutput 在启动服务前解包。版本标记缺失或文件不齐会重新安装，只有完整解包才写入标记。Ubuntu 客户端沿用系统包。

- [PulseAudio v17.0](https://gitlab.freedesktop.org/pulseaudio/pulseaudio/-/tree/1f020889c9aa44ea0f63d7222e8c2b62c3f45f68) 按上游 LICENSE 和 LGPL。AAudio 源码来自 [DroidDeck tools/aaudio-sink](https://github.com/Droid-Deck/DroidDeck/tree/c6169cba808d82f4d247b00bf01827506c1db54d/tools/aaudio-sink)，LGPL-2.1-or-later。
- 在 build/pa17 检出上述版本，Windows 可排除 src/modules/alsa/mixer/samples。准备 build/snd122/include/sndfile.h、build/libtool-2.6.2/libltdl 和 Android NDK 29.0.14206865。仓库根目录用 Python 3.14 运行 [build.py](../dependencies/runtime/android/pulseaudio/build.py)。将 build/pa-out/libpulse*.so 和 pulseaudio.tzst 分别同步到 app/src/main/jniLibs/arm64-v8a 和 app/src/main/assets/runtime。
- 隔离用户 11 首轮应用进程在 setresgid 收到 SIGSYS。构建时让 caps.c 对普通应用检查真实、有效、保存的 UID 和 GID，各自一致时跳过重复设置。其他情况保留上游处理。
- 小米平板覆盖后 KDE Konsole 读到服务端 17.0、协议 35。paplay 播放 1 秒测试音时 ASL 为 RUNNING，退出码 0。管道输入回读 96000 字节（48 kHz 单声道 s16le，峰值 −48.5 dB），卸载后 FIFO 消失。融合 Kate 和 KWin 同时运行，服务 PID 保持 16492。关闭输出后服务退出。未测试实体麦克风或人工听音，未清空环境重跑首次初始化。
