# 依赖版本与补丁清单

这份清单对应自研 ASL（Android 包名 `dev.asl`）。版本核对日期为 2026-12-03。正式 APK 里使用的构件、预编译的来源、板端实验版本分别记录。上游入口用于核对新增版本。没有逐个实时检查的组件标为待核对。

## 当前构件

| 组件 | ASL 当前版本或来源 | 升级对照和落点 |
| --- | --- | --- |
| Xwayland | **24.1.10**，本地源包和 ARM64 预编译构件均入库。 | [固定版本源码](https://www.x.org/releases/individual/xserver/xwayland-24.1.10.tar.xz) · [上游源码发布索引](https://www.x.org/releases/individual/xserver/) · [构建和校验说明](../dependencies/xwayland/README.md)。官方索引已有 [24.1.15](https://www.x.org/releases/individual/xserver/xwayland-24.1.15.tar.xz)，另有 26.0 预发布。 |
| Mesa EGL / Gallium / GLX（Zink） | **26.3.1**，三者按同一构建打包。主目录中的 GLX 已验证消除旧 Manet 路径的 MSRTSS 内存膨胀。 | [固定版本源码](https://archive.mesa3d.org/mesa-26.3.1.tar.xz) · [Mesa 发布索引](https://archive.mesa3d.org/) · [构件目录](../app/src/main/assets/runtime/gpu/) · [会话加载代码](../app/src/main/kotlin/dev/asl/runtime/GraphicsBackend.kt)。核对时官方归档的 26.3 系列最高为 26.3.1。 |
| Manet Vulkan ICD | 正式 APK 使用 **c6ffbdc5**，ARM64 ICD 已去掉诊断补丁。旧正式构件为 **a2a7103fc7f**，同提交诊断构建能复现队列故障。 | [旧构件的上游提交](https://github.com/DsoTsin/mesa-manet/commit/a2a7103fc7f) · [跟踪分支](https://github.com/DsoTsin/mesa-manet/tree/manet-v15-magni-g2-ultra-nx) · [最新核对的分支提交 c6ffbdc5](https://github.com/DsoTsin/mesa-manet/commit/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca)。c6ffbdc5 已完成隔离对照及正式 APK 打包。APK 内 ICD SHA-256 为 80b345cf6f43fa8de5f6c5167cd574107981ae1b280e5eed86dec6c6c05e56bf。首次硬件会话由 ASL 从 APK 部署，同一机制覆盖后续安装的 Linux 应用。 |
| Venus ICD、virglrenderer 和 vtest/render server | Guest APK 使用 **Mesa Venus 26.3.1**，合入 26.3.1 vtest 移植与缓存内存类型补丁。宿主使用 **virglrenderer 1.3.0**。Guest ICD 和宿主 vtest 均包含外部 DMA-BUF 导入协议 5，沿用原 renderer 和 render server。 | [Mesa 26.3.1 源码](https://archive.mesa3d.org/mesa-26.3.1.tar.xz) · [virglrenderer 上游标签](https://gitlab.freedesktop.org/virgl/virglrenderer/-/tags) · [平板回归](graphics-validation.md)。 |
| libva 和 MediaCodec 桥 | **libva 2.23.0** 配套 ASL VA 驱动。Android MediaCodec 桥来自 DroidDeck 本地基线，已扩展为按捕获槽收帧和回传 PTS。 | [libva 2.23.0](https://github.com/intel/libva/tree/2.23.0) · [libva 发布页](https://github.com/intel/libva/releases) · [桥接和协议说明](../dependencies/runtime/README.md)。上游发布页标记最新为 2.24.1。 |
| Ubuntu ARM64 | 从 DroidDeck-Components 的可变发行清单解析下载地址和 SHA-256。历史验收镜像和本次上游清单均为 **ubuntu-r1-rc6（Ubuntu 26.04 LTS）**，清单可随上游更新。 | [当前发行清单](https://raw.githubusercontent.com/Droid-Deck/DroidDeck-Components/main/linuxfs-ubuntu.json) · [清单读取和安装逻辑](../app/src/main/kotlin/dev/asl/runtime/UbuntuRuntime.kt)。检查平板现有安装时以该设备的安装记录为准。 |
| 原生合成器、Linux 启动 hook、PulseAudio | 源自本地 **DroidDeck 0.7.11 / c6169cba808d82f4d247b00bf01827506c1db54d** 验证基线。PulseAudio 组件记录为 **13.0**。 | [DroidDeck 基线](https://github.com/Droid-Deck/DroidDeck/commit/c6169cba808d82f4d247b00bf01827506c1db54d) · [DroidDeck 发布页](https://github.com/Droid-Deck/DroidDeck/releases) · [ASL 基础依赖说明](../dependencies/README.md)。 |
| Android 终端、解压与 UI | Termux **0.118.0**，终端 JNI 另做 ARM64 16 KB 对齐构建；zstd-jni **1.5.7-4**；Miuix **0.8.8**；Compose BOM **2026.03.01**；Activity Compose **1.13.0**；Commons Compress **1.27.1**。 | [Termux 固定版本](https://github.com/termux/termux-app/tree/v0.118.0) · [zstd-jni 发布页](https://github.com/luben/zstd-jni/releases) · [Miuix 发布页](https://github.com/compose-miuix-ui/miuix/releases) · [Compose BOM 版本表](https://developer.android.com/develop/ui/compose/bom/bom-mapping) · [Activity 发布记录](https://developer.android.com/jetpack/androidx/releases/activity) · [Commons Compress 发布记录](https://commons.apache.org/proper/commons-compress/changes.html) · [实际 Gradle 版本声明](../app/build.gradle)。 |

## 关键补丁和顺序

### Xwayland 24.1.10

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

## FFmpeg 与 VA-API 排空

- 上游基线为 Ubuntu Resolute ARM64 FFmpeg `7:8.0.1-3ubuntu2`。原始
  FFmpeg 归档、Ubuntu 打包归档、.dsc 和上游签名均保存在
  [源码目录](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/source/)。
  [Ubuntu 源码包目录](https://archive.ubuntu.com/ubuntu/pool/universe/f/ffmpeg/)
- ASL 补丁为 [显式排空和重置](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/ffmpeg-8.0.1-explicit-drain.patch)。
  H.264 的 VA-API 空包路径在交付延迟帧前通知 ASL 排空，seek 显式重置。
- 用 [完整包构建脚本](../dependencies/runtime/codec/experiments/ffmpeg-asl-eof/build-ubuntu-packages.sh)
  生成同版本软件包。真机验收后，把 ffmpeg 及其匹配的运行库 deb 连同
  写有完整 dpkg 版本号的 version 文件打入 APK 的 runtime/ffmpeg 资产目录。
  初始化及已有 Ubuntu 的升级使用同一次 apt 事务。后续更新由 ASL 提供。
