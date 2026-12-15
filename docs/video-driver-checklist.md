# ASL 视频驱动验收清单

更新于 2026-12-15。每项分别核对接口实现、设备能力和真机结果。✅ 表示列明的范围已有实现与验证记录，🟡 表示部分支持或依赖扩展，❌ 表示当前 ASL VA 驱动未接入。后续更改状态时，在最后一列补上日期、设备、样本和验证记录。

## 标准接口覆盖情况

| 功能 | 状态 | 已覆盖范围与下一项验收 |
|---|---|---|
| VA-API 设备及能力枚举 | ✅ | 标准 Profile 和入口查询。新增动态尺寸及速率另见下方候选记录 |
| 解码上下文管理 | ✅ | 创建、销毁和复用。继续回归多实例及退出释放 |
| 标准 VLD 硬件解码 | ✅ | vaBeginPicture、vaRenderPicture、vaEndPicture |
| DMA-BUF 导出 | ✅ | DRM PRIME 2，分层及组合描述符。外部表面导入另验 |
| NV12 / P010 | ✅ | 8 位和 10 位。不同分辨率分别对照软解颜色 |
| 表面同步、缓冲复用 | ✅ | vaSyncSurface、vaSyncSurface2、表面状态。持续回归隐藏参考帧和 seek |
| vaDeriveImage / vaGetImage | ✅ | 图像映射及读回。继续检查不同 stride 和偏移 |
| 零拷贝 | 🟡 | 部分布局可直出，其他路径需转写或复制。按格式验证栅栏、租约和 FD 归还 |
| EOF 排空、seek 重置 | 🟡 | 部分路径依赖 ASL 扩展。用 B 帧单轮、循环及前后 seek 检查 PTS 和尾帧 |
| VA-API 硬件编码 | 🟡 | H.264 High、HEVC Main / Main10 已通过 CBR，其他编码格式待验 |
| VPP 视频后处理 | ❌ | 待接视频处理入口、缩放与颜色转换 |
| vaPutImage、字幕叠加接口 | ❌ | 待实现图像上传和子图像关联。播放器自绘字幕不算此接口通过 |

## 编解码格式

| 格式 | VA 硬解 | 已覆盖范围与下一项验收 |
|---|---|---|
| H.264 8/10-bit | ✅ | Constrained Baseline、Main、High、High 10 |
| H.265 8/10-bit | ✅ | Main、Main10。高分辨率验收见下方 |
| H.266 Main10 | 🟡 | 依赖 VVC 桥接传递原始头和访问单元。保留独立 picture header 样本 |
| VP9 8/10-bit | ✅ | Profile 0、2。已验隐藏 inter 帧，隐藏 intra-only 帧另验 |
| AV1 8/10-bit | ✅ | Main 8/10 位，按宿主能力启用 |
| 杜比视界 | ❌ | 玄戒有独立组件，尚未接入 VA。HEVC 基础层播放不能证明动态元数据生效 |
| AVS2、AVS3 | ❌ | 玄戒 O3 当前固件的 MediaCodec 全量枚举和厂商配置均未发现解码器。更换固件时复核 |

## 4K60 VA 编码 Surface 自动选路（2026-12-15）

小米平板玄戒 O3，隔离用户 11，系统 FFmpeg 8.0.4+asl4。3840×2160 动态图案 360 帧，60 Hz，CBR 40 Mb/s，GOP 60，无 B 帧。Main10 使用同一图案的 10 位版本，未测试 HDR。以下为解码到编码的全程吞吐，含启动与排空。

| 指标 | H.264 High | HEVC Main | HEVC Main10 |
|---|---:|---:|---:|
| 原单次 CPU 复制 fps | 23.30 | 22.00 | 12.38 |
| 默认 Surface 首轮 fps | 48.73 | 44.87 | 40.02 |
| 默认 Surface 复测 fps，三档均 360/360 归还 | 47.99 | 45.46 | 36.56 |
| 默认首轮 FFmpeg CPU（单核 100%） | 11.4% | 10.6% | 10.3% |
| 强制 Surface 对照 fps | 53.59 | 47.23 | 38.07 |
| 强制 Surface 对照 FFmpeg / ASL 图形进程 CPU | 10.3% / 34.3% | 9.4% / 31.0% | 9.2% / 35.5% |
| 强制 Surface 对照 FFmpeg / ASL 峰值 RSS（MiB） | 238 / 319 | 245 / 321 | 249 / 324 |
| 回解 YUV 平均 PSNR（dB） | 46.51 | 48.44 | 48.08 |

- VA 根据设备编码器的 Surface 能力分档选择。Mali 将 VA 的 NV12/P010 复制到独立 ImageWriter 缓冲，等待完成后提交玄戒。CPU 无整帧复制，GPU 仍搬运一次，保留原 VA 表面所有权。配置或输入不兼容时保留单次复制路径。
- 实测 c2.xring.avc.encoder 和 c2.xring.hevc.encoder。默认、强制复制、默认各三档共九次短测，均 12/12 归还，stop/delete 为 0。未故障注入中途 GPU 失效。
- 在 Guest 用 bash baseline.sh copy 和 bash baseline.sh va 分别测旧路径与默认路径，再用 bash validate.sh copy va 检查。脚本位于 dependencies/runtime/codec/tests/surface-encode，预先准备可写输出及对应源文件。
- 同源输出归一化 PTS 误差 0，360 帧每帧 Y/U/V 均通过 30 dB 门槛。源未指定矩阵，默认输出为有限范围 BT.709，旧路径部分标签不同。候选轮软件回解的原始像素 CRC 与单次复制一致。以下早期直连测试仅作历史对照。

## 4K60 编码 Surface 输入试验（2026-12-15）

**隔离试验，未切换正式 VA 路径。** 玄戒 O3，用户 11，同一 3840×2160 动态图样 360 帧，40 Mb/s CBR，GOP 60，无 B 帧。原 asl-3840x2160.mp4 是 120 fps，以 -itsscale 2 重封装为 asl-surf60.mp4，PTS 按 60 Hz 递增。Main10 对同一素材用 libx265 生成 asl-surf60-ten.mp4（10 位容器，源为 8 位，不代表 HDR 或原生 10 位精度）。每个 Profile 的三条路径读取完全相同的输入。

| 输入路径 | H.264 High | HEVC Main | HEVC Main10 |
|---|---:|---:|---:|
| 系统 FFmpeg VA 单次复制，fps | 23.30 | 22.00 | 12.38 |
| 单次复制 CPU，FFmpeg + ASL 图形进程 | 4.3% + 74.7% | 4.2% + 73.1% | 2.6% + 79.9% |
| 单次复制峰值 RSS，FFmpeg / ASL，MiB | 236 / 342 | 245 / 343 | 249 / 394 |
| 原生解码器直连编码 Surface，fps | 159.57 | 159.43 | 152.09 |
| 直连探针 CPU / 峰值 RSS MiB | 79.6% / 113 | 77.7% / 113 | 76.1% / 113 |
| PRIVATE ImageReader → ImageWriter，fps | 71.29 | 79.89 | 50.52 |
| 中转探针 CPU / 峰值 RSS MiB | 31.9% / 112 | 37.8% / 113 | 24.5% / 113 |
| 三路径各自对源 PSNR 平均 / 最低，dB | 46.51 / 44.78 | 48.44 / 46.03 | 48.08 / 44.37 |

- 测的是不限速转码吞吐。VA 基线一次，系统 FFmpeg 8.0.4+asl4 的 benchmark 加宿主 /proc/PID/stat 进程采样（约 140 ms），ASL 包含桌面负载。原生两组各三轮取中位数，进程 CPU 时间除以处理耗时，RSS 为 VmHWM。100% 为单核。均不含厂商服务和完整图形内存。原生测试绕过 VA，含不同的排队方式和封装开销，不能用两组差异推算消除一次复制的净收益。
- [原生探针](../dependencies/runtime/codec/tests/surface-encode/SurfaceEncode.java) 使用 Android SDK 编译，d8 转 dex 后在平板以 app_process 运行，参数依次为 direct 或 writer、high 或 main 或 main10、轮数。输入与输出位于 /data/local/tmp，需保证测试文件可读写。[VA 基线](../dependencies/runtime/codec/tests/surface-encode/baseline.sh) 和 [逐帧校验](../dependencies/runtime/codec/tests/surface-encode/validate.sh) 在 Guest 内用 bash 运行。解码器为 c2.xring.hevc.decoder，编码器为 c2.xring.avc.encoder 和 c2.xring.hevc.encoder。
- 九份输出各 360 帧，归一化首帧后逐包 PTS 误差 0，Y/U/V 各帧 PSNR 均高于 30 dB。源未指定矩阵，Surface 输出为 BT.709 / IEC 61966-2-1，单次复制的 H.264 报 gbr。统一标签后比较原始 YUV，不代表播放器色彩管理已通过。初测 H.264 未统一标签时 PSNR 仅 23.78 dB。
- VA 每轮 360 个输出均归还，输入映射解除 360 次，输出映射解除 1 次。原生两组均完成 360 次输出释放和显式销毁。首版 app_process 未退出，改为销毁后同进程重复跑，最后显式退出。H.264 连续 8 轮，直连 FD 为 76、80、84 后持平，中转为 76、80 后持平，增量为 memfd。ImageWriter 输入释放回调 H.264 8 轮、HEVC 各 3 轮均 360/360。直连只有输出计数和销毁后 FD 观测，未获得独立输入释放回调。
- 两种原生方案省掉应用侧像素复制，未证明驱动内部零搬运。直连要预先绑定解码输出，通用 VA 应用能在解码后才选择编码器，也可复用或导出同一表面。[ImageWriter 契约](https://developer.android.com/reference/android/media/ImageWriter#queueInputImage(android.media.Image)) 要求交付后放弃原 Image，现有 VA 输入只携带 DMA-BUF 和布局，没有独占转移权。Main10 中转低于 60 fps。保留现有单次复制，后续只对能证明独占且匹配格式、颜色和释放时序的输入评估启用。

### 编码输入表面生命周期补测（2026-12-15）

- 玄戒 O3，隔离用户 11，KDE 覆盖安装候选包。会话默认驱动 SHA-256 为 ea0350f24e1f055bff7b0b35ba345403fdb613846f6f077d405153379aafd0a8。新增编码借用期间的销毁与写入保护，允许多编码器并发借用。vaDeriveImage 先同步再选择实际分配。
- [驱动并发使用测试](../dependencies/runtime/codec/tests/surface-encode/ownership.c) 在隔离库通过。两个编码上下文持有同一表面时，销毁及解码写入返回 SURFACE_BUSY。一次失败结束和另一个上下文销毁后可写，反向写入中也拒绝编码。
- 系统 FFmpeg 分流硬解帧，普通读回三组各 40 帧通过。再用 [延迟读回测试](../dependencies/runtime/codec/tests/surface-encode/late-read.sh) 在另一分支倒序读取。安装后 H.264 High、HEVC Main、Main10 每组 12 帧均在编码完成后读回，surface、token、代次和 DMA-BUF inode 一致，NV12/P010 framecrc 与软件参考一致。最大间隔分别为 567、813、1250 ms，包含人为倒序缓存，不能当作正常转码延迟。每轮宿主输出归还 12/12。
- 编码结束只代表编码器已读完，不能证明应用已放弃表面。保持 VA 单次复制，未对通用输入启用破坏性所有权转移。

## HEVC 与 H.264 硬件编码复测（2026-12-15）

小米平板玄戒 O3，隔离用户 11，KDE，Release 候选包覆盖安装。系统 FFmpeg 8.0.4-3ubuntu2+asl4，使用会话默认 VA 驱动。按 [编码回归脚本](../dependencies/runtime/codec/tests/avc_encode.sh) 分别传入 main、main10、high。每项 5 次独立启动，每次使用 testsrc2 1920×1080、30 fps、150 帧、CBR 8 Mb/s、GOP 30、无 B 帧、MPEG-TS。

| Profile | 玄戒组件 | 输入与回读 | 视频净码率 | 逐帧 PSNR 平均 / 最低 | 软硬回解 CRC |
|---|---|---|---:|---:|---|
| HEVC Main | c2.xring.hevc.encoder | NV12 | 8.039 Mb/s | 47.06 / 46.25 dB | 150/150 |
| HEVC Main10 | c2.xring.hevc.encoder | P010 | 8.021 Mb/s | 46.38 / 43.34 dB | 150/150 |
| H.264 High | c2.xring.avc.encoder | NV12 | 8.028 Mb/s | 46.15 / 45.42 dB | 150/150 |

- 每轮检查 150 包，首尾 PTS 为 126000 和 573000，90 kHz 下每帧递增 3000。关键帧为 0、30、60、90、120。每种格式末轮以源图逐帧比较 Y/U/V，并用玄戒和软件解码同一码流，比对 framecrc 含时间戳。Main10 输出经 ffprobe 确认为 yuv420p10le。
- 宿主按 MediaCodec 硬件组件、Profile、输入格式、CBR 和尺寸发布能力，未添加播放器规则。独立能力对照中，取消 Main10 解码声明后仍能编码 640×480 的 10 帧，继续移除 Main10 编码组件声明后 FFmpeg 报无可用编码 Profile。每轮宿主 150 个输出全部归还，150 次输入映射解除，1 个共享输出映射解除，stop/delete 均返回 0。未统计进程总 FD。
- 三条路径均经 SCM_RIGHTS 直接传递输入 DMA-BUF，按实际 stride 和 UV 偏移读取，保留 DMA_BUF_IOCTL_SYNC 读同步。已移除 Guest 端整帧暂存，宿主仍需复制到 MediaCodec 输入缓冲。当前字节缓冲接口不能直接入队任意外部 FD，Surface 输入还需验证图形缓冲来源、布局、同步与生命周期，未宣称端到端零拷贝。
- 仅验证上述 1080p30 组合，未验 4K、其他设备、动态码率和其他封装。下方 H.264 初验记录保留旧路径的双映射数据。

## H.264 8 位硬件编码验收（2026-12-15）

小米平板玄戒 O3，隔离用户 11，KDE，候选 Release APK 覆盖安装。系统 FFmpeg 8.0.4-3ubuntu2+asl4 直接调用 h264_vaapi。未改播放器。使用会话默认驱动目录，未手填编码器名称。驱动资产 SHA-256 为 2ebedcd35664c5b104f965288a804cf7b8684c877e43991db7cd94554b41218a。

- 启用条件为视频兼容桥已启动，MediaCodec 枚举到非别名硬件 AVC High 编码器，同时支持 NV12 和 CBR。按组件名称创建，编码尺寸独立查询。移除编码组件声明后 FFmpeg 报无可用编码入口，未转软编。
- [真机复测脚本](../dependencies/runtime/codec/tests/avc_encode.sh) 用 bash 执行。testsrc2 1920×1080、30 fps、GOP 30、无 B 帧、目标 8 Mb/s，MPEG-TS。5 次独立启动均为 150 包，视频净码率 8.0283616 Mb/s，关键帧序号 0、30、60、90、120。90 kHz 时间基下首尾 PTS 126000、573000，逐包步长 3000。
- 末轮回解为 High、yuv420p。对照源图 150 帧 PSNR 平均 46.15 dB，最低 45.42 dB，Y/U/V 分别 46.51、45.35、45.66 dB。玄戒 c2.xring.avc.decoder 与软件回解的 NV12 framecrc 含时间戳逐帧一致。
- 宿主日志 5 次均为 c2.xring.avc.encoder，每轮 frames=150、returned=150、stop=0、delete=0、unmapped 2/2。确认输出归还和两块共享映射解除，未统计整进程 FD。
- 当前同步编码，经 CPU 复制 NV12，码率下限 500 kb/s。未验其他设备、4K 编码、动态改码率及其他封装。其他编码格式、B 帧、VBR、零拷贝编码均未发布。

## 候选驱动与复测入口

- [通用解码驱动](../dependencies/runtime/codec/va_driver.c)、[宿主能力](../app/src/main/kotlin/dev/asl/codec/HostVideoCodecs.kt)、[历次真机记录](graphics-validation.md)。
- 玄戒 O3 非安全解码器的 MediaCodec 尺寸查询显示，AVC、HEVC 和 AV1 为 4K120、8K30。VP9 在 3840×2160 报约 70.92 FPS，不支持 7680×4320。VVC 报约 242.73 和 60.68 FPS。这些是 API 报告值，不代表持续出帧或物理屏呈现速率。
- 每次复测注明运行版本、像素格式、输入码流、解码器名称、帧数、PTS、色彩校验、排空与 seek。把单独解码、带读回和播放器上屏分开记录。

### 2026-12-15 · 小米平板玄戒 O3，8K 候选包

驱动 SHA-256 为 `2bd64b955bc4154f4cf63d675054278350ae246a45157e372aa9702188946ed5`。这是 v0.1.15 发布后的候选构建，尚未发版。未改播放器。

- 首版在 vaCreateSurfaces 解析宿主能力时崩溃。改为逐字段检查范围和分隔符。覆盖安装后在 QA 用户 11 的 KDE 中从默认 /opt/asl-codec 加载驱动，复测通过。
- 按 MIME 将宽度对应的最大高度和常用尺寸的帧率上限传入会话。ASL_VA_CAPS_* 中的整数帧率向下取整。VAConfigAttribProcessingRate 与 vaQueryProcessingRate 按 [libva 接口](https://github.com/intel/libva/blob/master/va/va.h) 提供采样点估算的宏块吞吐量，不承诺每个分辨率的播放 FPS。HEVC 报 3888000 宏块/秒，VP9 报 2296800。仅旧宿主无元数据时保留旧尺寸兜底。HEVC 8192×8192、VP9 7680×4320 均被拒绝，状态 18。
- 测试源用 FFmpeg testsrc2 和 libx265 编码，HEVC Main 8 位，3 秒，ultrafast，bframes=0，keyint=30。解码端为 c2.xring.hevc.decoder。驱动单独测试时 FFmpeg 输出到 null，8K30 的 90 帧用时 2.944 秒，4K120 的 360 帧用时 2.092 秒。仅代表短片提交及排空耗时。
- 原版 mpv 参数为 `--no-config --no-audio --hwdec=vaapi --vo=gpu --gpu-context=wayland --fs --osd-level=0`。两段均显示 VA-API 硬解，存在 Wayland DRM 设备查询警告，实际 DMA-BUF 导出成功。候选库测试的 Android 画面抽样中，8K 六次、4K 三次均按红绿黄蓝品青排列。逐帧颜色依据 NV12 全平面 framecrc 与软件参考比较，未验证 HDR 或屏幕色准。

| 片源 | 默认路径 FFmpeg 读回、PTS 与尾帧 | mpv 单轮报告掉帧 | 后续 |
|---|---|---|---|
| 7680×4320 30 FPS | 90/90 一致 | 4 | 启动阶段掉帧，补长片 |
| 3840×2160 120 FPS | 360/360 一致 | 238 | 未达到实时播放目标，分解导出、采样与合成耗时 |

本轮未测 8K P010、B 帧和 seek。8K NV12 每帧约 47.5 MiB，P010 每帧约 94.9 MiB，需额外验证多表面内存峰值和回收。

### 2026-12-15 · 4K120 解码与 KDE 显示分段

在 QA 11 继续使用同一段 360 帧 HEVC。系统 FFmpeg VA 输出到 null 重测耗时 1.964、1.961 秒，约 183 帧/秒。此前 172 帧/秒同属批量解码吞吐，均不含上屏。ASL 缩放 250%，KWin WL-0 输出 3408×2273，逻辑 1364×910，Android 物理屏 3408×2272、120 Hz。

终端继承 MaliBridge。两个双轮样本均收到 720 次 VA ready，但只导出 228、232 帧。首轮去掉前 7 次导出后，同帧双平面 EGL 导入中位 2.88 ms，导入结束至 swap 入口 0.48 ms，swap 内 10.19 ms，返回到下一次导出 9.17 ms，两次返回相隔 24.06 ms。各阶段中位数不可直接相加。桌面客户端启动器使用 PanVK，双轮仅导出 135、148 帧，不能用切后端作通用优化。

样例按 token 546、surface 4、代次 77、inode 712210 关联。以提交为零，VA 收帧 +13.82 ms，导出 +35.85 ms，双平面导入结束 +37.86 ms，交换开始 +38.15 ms，返回 +48.16 ms。按交换序号与 wl_surface 挂载及反馈对象关联，KWin 报告呈现约 +60.16 ms。VA 收帧含线程取帧，非芯片时间戳。GL 栅栏在交换返回后零等待查询已就绪，不能据此给出纯 GPU 执行时长。

三轮循环共 1080 帧，按每轮重置累计 mpv Dropped。CPU 取进程 stat 采样差，100% 为一个核。渲染区对照只改变播放器窗口，KDE 输出保持原生。带诊断开销，窗口与全屏也可能有不同的调度。

| 播放器缓冲 | KWin 去重呈现反馈 FPS | mpv 掉帧 | mpv CPU | KWin CPU | ASL 图形 CPU | MaliBridge CPU |
|---|---:|---:|---:|---:|---:|---:|
| 3408×2273 全屏 | 35.53 | 743 | 32.7% | 13.2% | 44.0% | 32.7% |
| 2555×1438 窗口 | 44.39 | 659 | 34.6% | 15.3% | 42.6% | 39.7% |
| 1705×960 窗口 | 48.00 | 635 | 35.6% | 16.1% | 40.9% | 42.9% |

Android FrameTimeline 未给出对应 SurfaceView 的逐帧映射，SurfaceFlinger 延迟接口重复同一呈现时间戳。上述为嵌套 KWin 的反馈，不能当作物理帧率。无探针全屏单轮掉 248、265 帧，mailbox、immediate、norp、glthread 分别掉 264、246、260、266 帧。无稳定收益，未改默认值。后续优先拆分交换中 GPU 完成与缓冲可用等待、交换返回至下一次导出之间的调度，并评估独立的桌面输出分辨率控制。

### 2026-12-15 独立渲染分辨率

默认原生。按显示长边每 10% 生成一档，最低约 800 像素，相距不到 5 个百分点的末档合并。短边随窗口比例计算，DPI 同比调整，桌面结束会话重开生效。3408×2272 平板共 9 档。最低档 X11 收到两处触摸坐标 (200,133)、(600,399)，对应 Android (852,568)、(2556,1704)。

隔离用户 11，KDE 120 Hz，MaliBridge，原版 mpv Wayland 全屏 VA-API，玄戒 c2.xring.hevc.decoder。使用同一 3840×2160 HEVC 120 fps 样本，每档两轮，每轮 1080 帧，开启 WAYLAND_DEBUG。原生为装候选前的基线。CPU 按单核 100% 计算，列出两轮平均。

| 档位 | KWin 模式 / 缩放 | KWin 反馈 fps 两轮 | mpv 掉帧两轮 | mpv CPU | KWin CPU | ASL 图形 CPU | Vulkan 桥 CPU |
|---|---|---|---|---|---|---|---|
| 原生 | 3408×2273 / 250% | 34.40、39.38 | 754、707 | 30.9% | 12.8% | 42.8% | 34.0% |
| 70% | 2385×1591 / 175% | 43.20、40.99 | 681、691 | 32.6% | 14.2% | 43.3% | 36.0% |
| 40% | 1363×909 / 100% | 41.90、48.81 | 692、634 | 32.7% | 15.4% | 42.9% | 38.0% |
| 800 长边 | 800×533 / 58.33% | 47.48、46.27 | 646、657 | 33.2% | 15.4% | 42.8% | 38.8% |

KWin 分数缩放取整与设置预览可能差 1 像素。反馈不能代表 Android 物理上屏。降低分辨率改善吞吐，但 CPU 未下降，仍有明显掉帧。未修改 GPU 驱动或播放器。

### 2026-12-15 双设备解码栅栏故障处理

| 检查项 | 结果 | 验证范围 |
|---|---|---|
| 未完成与设备错误分开处理 | 通过 | 仅 VK_NOT_READY 保留等待。任一设备检查失败后停止向该池提交，记录首个错误的操作、队列、token 和待处理数量 |
| 双设备乱序放行与退出释放 | 通过 | 玄戒 O3 平板独立探针 12 轮，每轮 8 个 DMA-BUF。先放行第 5 帧，第 1 帧保持等待。退出后全部可读，FD 每轮回到 9 |
| 次设备故障注入 | 通过 | 其中 6 轮在探针中让 vkGetFenceStatus 返回 VK_ERROR_DEVICE_LOST，故障当次和随后一次提交都被拒绝 |
| 真实驱动丢失与 4K 播放 | 待验 | 模拟返回值未制造真实 GPU 故障，不能证明 AVC 失效或 PanVK 0x88 的根因已解决。后续对照原版 Chrome 首页与全屏切换、播放器退出和重建 |

探针位于 dependencies/runtime/codec/tests/decode_readiness_pool_probe.cpp，故障注入只在独立测试中编译。正式库不注入故障。

候选 APK 覆盖安装后，隔离用户 11 原生分辨率 KDE 单轮 4K120 HEVC 复测。宿主 23526 使用 c2.xring.hevc.decoder，1080 帧中 mpv 掉 713 帧，KWin 反馈 39.67 fps，最大间隔 125 ms。正常播放未见栅栏报错。PID 21836 的 -4 来自此前独立注入测试。


### 2026-12-15 KDE 与外层 Wayland 合成对照

隔离用户 11，原生分辨率、250%、120 Hz，MaliBridge。同一 HEVC 4K120 样本，原版 mpv 全屏 VA-API，WAYLAND_DEBUG，单轮 1080 帧。仅使用临时命令行参数，无持久更改。帧率为各自合成器去重的 wp_presentation 反馈，两层反馈口径和格式不同，不能直接推算 Android 物理屏帧率或 KWin 本身的耗时。

| 路径（按 A B B A 顺序） | 反馈 FPS | mpv 掉帧 | KWin CPU | ASL 图形 CPU | 挂载至归还中位 ms |
|---|---|---|---|---|---|
| KWin XR30 | 37.03 | 722 | 12.2% | 40.9% | 28.05 |
| 外层 XR24 | 33.16 | 745 | 0% | 46.4% | 25.34 |
| 外层 XR24 | 33.98 | 729 | 0% | 48.1% | 24.59 |
| KWin XR30 | 35.75 | 737 | 12.2% | 41.1% | 29.77 |

单独关闭 mpv Wayland 内部同步，提交间隔中位从 25.50 降至 17.92 ms，反馈仅从 35.61 升到 36.78 FPS，discarded 从 2 增到 43。gpu-next 配 Vulkan 提交 484 次但只请求 369 次反馈，不能用作完整帧率对照。

同一 KWin 内测试窗口格式。首轮默认 XR30 为 34.72 FPS、RGBA8 为 46.26 FPS。交替复测如下。

| EGL 格式 | FPS | 掉帧 | mpv CPU | KWin CPU | ASL 图形 CPU | Vulkan 桥 CPU |
|---|---|---|---|---|---|---|
| 默认 XR30 | 36.39 | 734 | 30.7% | 12.8% | 41.7% | 38.3% |
| RGBA8 AR24 | 37.33 | 741 | 32.9% | 4.6% | 46.0% | 32.1% |
| RGBA8 AR24 | 41.11 | 705 | 34.3% | 4.8% | 46.0% | 34.6% |
| 默认 XR30 | 38.11 | 715 | 31.1% | 12.6% | 41.7% | 38.3% |

KWin CPU 下降可重复，性能提升幅度波动，掉帧合计仅差 3 帧。保留默认精度和同步。下一步按 XR30 与 AR24 比较 KWin 嵌套输出是否直接转交、是否发生额外绘制，拆分 MaliBridge 等待和实际执行。


### 2026-12-15 MaliBridge Wayland 提交与等待

隔离用户 11，原生 3408×2272、120 Hz、自动缩放 250%，KWin 报 3408×2273。同一 4K120 HEVC，每轮 1080 帧，原版 mpv 从 Konsole 启动，Wayland、XR30、玄戒 VA-API。记录来自 WAYLAND_DEBUG，按 wl_surface.attach、对应回调和 KWin wp_presentation 去重。未覆盖所有提交的反馈，不能当作 Android 物理屏帧率。CPU 取各轮采样均值，100% 为一个逻辑核。

- 旧版 x11-session 已设 ASL_MALIBRIDGE_WSI_SYNC=1，desktop-session 却将通用 Mesa 放回 LD_LIBRARY_PATH 首位。实际映射通用 Gallium 40380f5e。临时 ICD 回溯显示 vo 在 kopperSwapBuffers 内无限期等待 Vulkan 栅栏，单秒样本中 42 次等待累计 316.1 ms，vkb-present 同期 12.9 ms。桥接原本就会在提交 Wayland 前等待 GPU 完成。
- 保留 x11-session 的库顺序。切换到独立客户端 ICD 时优先通用 Mesa 并清除专用同步变量。安装候选包重开 KDE 后从 maps 确认 KWin 和终端启动的 mpv 加载专用 Gallium 6558b6c4，desktop-client 启动的 PanVK mpv 加载 40380f5e。两者均为 vaapi[nv12]。新会话 vo 的主要等待变为 vkAllocateMemory（两秒样本各 152.5 和 180.5 ms）。不改变融合模式，不绕过真实 GPU 完成等待。

| 条件 | KWin 反馈 fps | 挂载间隔中位 ms | mpv 掉帧 | KWin discarded | mpv / KWin / ASL 图形 / 桥 CPU 均值 |
|---|---|---|---|---|---|
| 旧桌面，交替对照首尾两轮 | 32.61、36.08 | 27.15、24.77 | 776、745 | 2、1 | 28.8 / 11.8 / 41.0 / 38.1% |
| 旧桌面，仅客户端修正库顺序 | 42.90、37.64 | 16.68、15.92 | 583、538 | 42、85 | 34.9 / 15.3 / 40.1 / 49.7% |
| 新桌面，默认配置连续四轮 | 31.12、37.89、43.68、41.68 | 19.41、16.46、17.22、17.96 | 662、595、593、625 | 60、59、35、31 | 32.2 / 14.1 / 39.3 / 47.6% |

四轮反馈平均 38.59 fps，最长反馈间隔 153 ms。两次 Android 截屏采样六条色带，红绿黄蓝品红青顺序正确，未做逐帧校色。每轮宿主 direct=0 transferred=1080，原始 NV12 未直出。仍有提交被合成器丢弃，未达到稳定 60 fps。

单帧队列对照将 discarded 从 71、58 降至 1、1，但反馈均值从 41.23 降至 38.97，未启用。独立 ICD 实验补丁 experimental-cache-drm-image-format-queries.patch 仅缓存格式查询。每轮同步查询从 2127、2083 降到 42、42，桥 CPU 从 51.7% 降到 47.8%，反馈从 42.57 降至 40.37，未打入 APK。下一步先核对 keep_backing、gralloc 布局及平面导入成本，保留缓冲归还和跨设备栅栏约束。

## 2026-12-15 小米平板 4K120 HEVC NV12 直出复测

隔离用户 11，KDE 3408×2273 @ 120 Hz，缩放 250%，MaliBridge，c2.xring.hevc.decoder。沿用 /data/local/tmp/asl-3840x2160.mp4，每轮 360 帧播放三遍。原版 mpv --no-config --no-audio --hwdec=vaapi --vo=gpu --gpu-context=wayland --fs --osd-level=0 --loop-file=2，WAYLAND_DEBUG=client 记录去重的 wp_presentation 反馈。KWin 反馈不能证明 Android 物理屏逐帧呈现。CPU 取各进程存活采样区间的用户态与内核态时间，100% 为一核。

首帧 keep_backing=0、held=0，线性 NV12 stride 3840，UV 偏移 8294400。mapper 报告 12441600 字节，DMA-BUF 文件为 12443648 字节，比有效范围多 2048 字节。旧版仅允许 P010 的页尾填充，NV12 首帧按大小筛选时被拒。现在只接受精确或按系统页对齐的唯一数据 FD，保留格式、布局、绑定对齐、两平面跨度、同步、固定 backing 与租约限制。不满足直出条件仍走转写。零拷贝范围是解码输出到 VA 导出。

GPU NV12 输出省去目标 CPU 映射。每个解码上下文最多留一块 256 KiB 以内的已释放切片存储，切片描述数组按需增长。360 帧实测分配 5 次、复用 355 次。Y 和 UV 的 Vulkan 导入各自绑定不同的专用图像，不能仅按 inode 复用。

| 条件 | KWin 反馈 fps | mpv 掉帧 / 4320 | 直出 / 转写 | mpv / KWin / ASL 图形 / 桥 CPU 均值 |
|---|---|---|---|---|
| 原基线 | 38.59 | 2475 | 0 / 4320 | 32.2 / 14.1 / 39.3 / 47.6% |
| 仅修正直出 | 66.69 | 1676 | 4320 / 0 | 38.9 / 20.8 / 37.5 / 41.3% |
| 加入切片复用和省去映射 | 70.90 | 1464 | 4320 / 0 | 40.0 / 21.3 / 37.3 / 43.0% |

最终四轮反馈 62.57、67.38、73.67、79.98 fps，最长间隔 69、49、62、69 ms。mpv 掉帧 437、375、334、318，KWin discarded 27、35、26、12，分开统计。轮间波动较大，不能把后两组差值全部归因于分配优化。

- [x] FFmpeg 下载 NV12，硬解与软解 framemd5 数据行 360/360 一致，末帧 PTS 359。硬解直出 348 帧、转写 12 帧，退出 held=0。
- [x] mpv 五遍播放，Android 截屏 5 次，每次六色带按 RGB 主通道 >155、其余 <135 验证通过。抽样不覆盖每帧闪烁。
- [x] 独立跟踪按 surface、token、代次和 inode 配对 360 帧，353 次 release，7 次销毁归还，无未配对租约。性能四轮分别 held=0。未测整个进程 FD 总数。
- [ ] 稳定 120 fps 仍未达标。挂载间隔中位数 11.52–14.28 ms，超过 8.33 ms 预算。下一步按图像生命周期拆分专用内存导入、绘制和回调等待，并对齐 Android 物理呈现。

## 2026-12-15 4K120 导入、绘制与物理屏呈现复测

隔离用户 11，原版 mpv，沿用上节片段和三遍循环参数。首次抓取时 scrcpy 关闭了物理屏，FrameTimeline 报 Display not ON，丢弃此轮。重新亮屏，物理屏与 scrcpy 虚拟屏同时开启。Perfetto 采集 gfx 和 android.surfaceflinger.frametimeline。用 dependencies/runtime/codec/tests/kde_desktop_present.sql 将桌面 BLAST 缓冲锁存所属的 commit 编号与实际显示帧 token 关联，去重显示完成时间，取连续活动起点后第 1 至 9 秒。结果统计 Android 桌面层更新，可能含光标、面板等变化，不能当作视频独立帧数。mpv 掉帧由三遍播放的计数累计，未叠加 KWin discarded。

### 分段诊断

亮屏原路径一轮 Android 层约 72.6 fps。另开计时轮，VA export token 和 inode 匹配 Y、UV 两次 EGL 导入，再按 swap 与 Wayland 提交顺序匹配 presentation feedback。排除启动探测导入、首尾预热和未匹配项。826 帧 CPU 侧中位 / P95（ms）如下。

| 阶段 | 中位 | P95 |
|---|---:|---:|
| 两平面 EGL 导入，含 Zink 到 Vulkan 调用 | 1.394 | 1.863 |
| 导入结束到 swap 入口 | 0.544 | 0.911 |
| eglSwapBuffers | 2.496 | 7.580 |
| swap 返回到下一次 VA 导出 | 4.722 | 9.961 |
| swap 返回到 KWin 呈现反馈时间 | 6.990 | 11.790 |
| 第二平面导入后到交换前的 GPU 时间戳区间 | 7.553 | 11.911 |

GPU 区间含队列相关等待，不等于着色器独占时间。各阶段可重叠，不相加。跳过启动多出的一对导入后按 inode 验证 824 对，下一次 swap 入口仍有 511 次前帧栅栏未就绪，对应 GPU 区间中位 7.98 ms。另 313 次已就绪时相邻 swap 入口仍隔 12.89 ms。120 Hz 预算为 8.33 ms，存在 GPU 在途和交帧节奏两种限制，单靠减少导入无法保证 120 fps。没有证据将全部空档归因于 KWin。诊断探针未打包。

### 通用调整及候选包

按解码器实例、AHardwareBuffer 唯一 ID、尺寸、位深缓存最多 32 份固定平面布局，无 ID 时重新解析。每帧重新验证当前句柄 FD、大小、同步和租约。两平面的专用 Vulkan 内存绑定不同图像，未按 inode 跨代复用 VkImage 或 VkDeviceMemory。每轮命中 1067 次、解析 13 次。三个 1080 帧会话均为 1080 直出、0 转写、退出 held=0。

| 轮次 | Android 桌面 fps | 最长间隔 ms | KWin fps | mpv 掉帧 | mpv / KWin / ASL 图形 / 桥 CPU % |
|---|---:|---:|---:|---:|---|
| 1 | 76.08 | 41.62 | 71.46 | 302 | 41.5 / 22.0 / 39.4 / 46.5 |
| 2 | 66.94 | 33.34 | 62.89 | 444 | 36.6 / 20.1 / 38.1 / 38.4 |
| 3 | 83.17 | 24.99 | 78.89 | 249 | 43.0 / 23.8 / 39.4 / 50.0 |

CPU 为进程内约 6.6 秒采样，100% 为一核。Android 均值 75.40，mpv 共掉 995/3240。基线和候选探针负载不同且轮间波动大，无法确认缓存带来稳定帧率提升。独立 360 帧跟踪按表面、token、代次、inode 核对，352 帧播放中归还、8 帧销毁归还。FFmpeg NV12 360/360 与软件参考像素和 PTS 相同，含末帧。Android 取 5 张画面各检查 6 条色带全部通过。

### 其他格式直出检查

- VP9 Profile 0、AV1 Main 8 原本被宿主 NV12 格式白名单排除。改为已知解码格式按位深分流，Surface 失败标志按会话和格式隔离。VP9 从字节缓冲切为 59 帧直出、1 帧转写，FFmpeg 独立校验 60/60 像素、PTS 及尾帧一致。
- 玄戒 H.264 8 位抽测 65 帧直出。HEVC Main10、H.264 High 10、VP9 Profile 2、VVC Main10 分别观察到 29、54、20、13 次 P010 租约。只确认路径命中，不代表全片零拷贝。SAO_A_3 用默认硬解白名单仍为软解，诊断用 --hwdec-codecs=all --vd-lavc-check-hw-profile=no 才验证 VVC，未改启动默认值。
- AV1 8/10 位 mpv 仍回退软件。8 位已能配置 Mali NV12，10 位配置 Mali P010，但系统 libavcodec62 8.0.4+asl3 上传切片报 23，尚未到直出阶段。驱动暴露 vaASLAv1ObuV1，当前系统库缺少该调用标识。与前次已知限制一致，没有替换播放器或系统 FFmpeg。

## 2026-12-15 AV1 完整 OBU 与系统 FFmpeg 8.0.4+asl4

- 原版 8.0.4+asl3 没有请求 vaASLAv1ObuV1，驱动只收到不完整切片，上传失败 23。合入完整 OBU 后，隐藏参考帧在 FFmpeg 后续直接显示时不再提交 VA 请求，MediaCodec 没有为其返回像素，同步失败 38。已让原始 OBU 输入复用受序列语法和刷新槽约束的显示请求逻辑，未放宽多层、帧 ID 和计时限制。
- 隔离用户 11，ARM64 Ubuntu，8.0.4 上游源码及 H.264 排空、HEVC 排空和参数集、AV1 完整 OBU 四个补丁。构建依赖按 Ubuntu 索引哈希校验后独立解包。因 dpkg-buildpackage 依赖求解失败，本次候选按原包 ffmpeg -version 的配置重新编译程序和共享库，禁用文档和静态库，用 asl3 二进制包文件布局和控制信息重打 8 个版本一致的 deb。保留原文档和 qt-faststart。标准构建脚本已同步补丁和版本，未在本轮跑通标准 dpkg-buildpackage 全流程。
- UbuntuRuntime.installFfmpeg 在 staging 首次初始化和已有环境升级读取同一资源目录，按版本标记校验。隔离用户从 asl3 覆盖升级，确认系统 ffmpeg、dpkg、版本标记为 7:8.0.4-3ubuntu2+asl4。没有重置用户或重跑首次初始化。
- 系统 FFmpeg 复测 asl-probe-av1.mp4 与 asl-probe-av110.mp4，640×360，30 fps。NV12、P010LE 均通过单轮 60、循环 120、跳到 0.3 秒后 51 帧的 framemd5 数据行和时基对照，末帧 PTS 分别为 59、119、50。复测脚本在 dependencies/runtime/codec/experiments/ffmpeg-asl-eof/validate-av1.sh。
- 原版 mpv 的 0 → 0.6 → 0.1 秒及 EOF 1.966667 秒均保持 vaapi，宿主为 c2.xring.av1.decoder。8 位直接租约 67 次、转写 22 次、退出 held=0。10 位直接租约 14 次，未统计总转写数。六次 mpv 视频截图与软解同位置按 160×90 RGB 比较，各通道平均绝对误差 2.96–6.41 / 255，阈值 12。该对照检查视频颜色，不覆盖屏幕 HDR。

### 补测 AV1 与 4K120 呈现策略

系统 FFmpeg 的 asl-av1-altref.mp4、asl-av1-combined.ivf、asl-kde4k-av1.webm 分别得到 180、256、150 个显示帧，NV12 framemd5 数据行和时基均与软解相同。原版 mpv 三段都走玄戒 VA-API 到 EOF。前两段各有 180 次直接租约，组合流的显示帧数不等于租约次数。4K30 实播为 139 次直出、11 次转写，三个会话退出 held=0。

4K120 另用 HEVC 同片对照。只切换 mpv 到 G2 PanVK，KWin 保持 MaliBridge。PANVK_G2_DIAGNOSTICS=1 取图像记录，默认 3408×2273 私有目标 modifier 0x0800000000000072，关闭 AFBC 后为 0。Y、UV 输入与 Wayland 窗口共享缓冲均为线性，窗口 stride 13632。G2 的 force_drm_buffer_blit 用于避免直接渲染到导出图像时的设备丢失，保留。物理屏 SurfaceFlinger 观察到三层 DEVICE（悬浮入口、ASL 窗口、SurfaceView），最终 SurfaceView 为 3408×2272，modifier 0x0800000000000071，compressed=true。没有测到 KWin 向 ASL 输出的独立 modifier。

亮屏同片开、关、关、开顺序。Android 桌面层更新分别 43.56、37.07、37.12、42.88 fps，mpv 分别掉 681、740、741、687 帧（每轮 1080）。AFBC 开启时桌面层均值高约 16.5%，保留默认。另轮 KWin 反馈开启 22.12、22.49，关闭 18.63、18.15 fps。Perfetto 未开放独立 GPU 流量源，ddrBandwidth 无单位且部分轮无样本，sysfs 读取被拒，不能量化 GPU 带宽或推断搬运次数。依据 Linux 内核 AFBC 文档 https://docs.kernel.org/gpu/afbc.html ，不将线性缓冲改标为 AFBC。

切回 MaliBridge，VKBRIDGE_FRAME_QUEUE 取 0、2、2、0，KWin 反馈 66.80、68.59、77.10、70.02 fps，mpv 掉 375、416、262、247 帧。双帧限制合计多掉 56 帧，未设为默认。最后一轮 Android 桌面层 74.70 fps，最长间隔 33.34 ms。尚未稳定达到 120 fps。


### FFmpeg 首次初始化补验

小米平板用户 12 使用独立测试包 dev.asl.initqa，从空数据通过界面开始初始化。镜像下载、校验、解包、图形组件、中文支持、FFmpeg 安装和运行时检查完成。安装生成 .asl-ready，.asl-ffmpeg-version 为 7:8.0.4-3ubuntu2+asl4。核对 dpkg 数据库，ffmpeg 和七个配套库均为相同版本且状态为 install ok installed。原有 ASL 环境未清空。
