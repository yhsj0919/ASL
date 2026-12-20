# ASL 视频驱动验收清单

更新于 2026-12-17。每项分别核对接口实现、设备能力和真机结果。✅ 表示列明的范围已有实现与验证记录，🟡 表示部分支持或依赖扩展，❌ 表示当前 ASL VA 驱动未接入。后续更改状态时，在最后一列补上日期、设备、样本和验证记录。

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
| 零拷贝 | 🟡 | 部分布局可直出。12 月 17 日隔离版 4K120 直出 99.44%–99.54%，归还通过。先建解码池可达约 149 fps，常规 KDE 冷启仍未稳到 120 fps。见文末 |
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

## 4K120 转码并行验收（2026-12-16，隔离候选包）

小米平板 user 11，系统 FFmpeg 8.0.4+asl4，HEVC 3840×2160 120 fps 360 帧循环十轮，玄戒 H.264 High 40 Mb/s CBR、GOP 120、无 B 帧。两轮都开启 ASL_VA_ENCODE_BORROW=1，先异步后同步。测试脚本见 dependencies/runtime/codec/tests/surface-encode/pipeline-4k120.sh。

|在途深度|耗时|转码 fps|FFmpeg CPU / 峰值 RSS|宿主 :x11 CPU / 采样峰值 RSS|原缓冲 / 转写|归还 / 残留|
|---|---:|---:|---:|---:|---:|---:|
|1，ASL_VA_ENCODE_ASYNC=0|64.597 s|55.73|7.71% / 260.9 MiB|34.0% / 312.7 MiB|3526 / 74|3600 / 0|
|2，启用借用后默认|48.353 s|74.45|9.97% / 259.8 MiB|39.7% / 312.0 MiB|3485 / 115|3600 / 0|

CPU 按单核 100% 计，未含 Codec2 服务。异步宿主采样覆盖约 42.3 s。两轮均为 3600 帧，BT.709，40.02 Mb/s，相对 PTS 最大误差 0，软件回解与源逐帧 PSNR 平均 42.73 dB、最低 41.31 dB，每帧 Y/U/V 均通过 30 dB。转写来自解码图像持有上限，未放宽安全限制。

启用 ASL_VA_TRACE_SURFACE=1 的独立短测用 pipeline-timing.py 读取同名前缀 .trace 和 .host，按 surface/token/gen 和 120 fps PTS、请求时间窗匹配。180 帧取中间 165 帧，中位数如下（ms）。

|路径|解码提交到 VA 收帧（含排队重排）|VA 同步|宿主提交|提交到编码输出|提交到输入槽归还|相邻编码请求|
|---|---:|---:|---:|---:|---:|---:|
|同步|171.067|0.826|0.601|14.957|14.575|18.316|
|异步|120.336|0.821|0.599|22.227|21.890|12.712|

串行时每帧都等编码输出及输入归还。改为有界提交，按 PTS 和输入槽确认完成，VA 同步、读回与复用时收取结果。双帧允许等待重叠，单帧延迟增加。四帧短测间隔 13.201 ms、编码输出延迟 48.781 ms，不默认加深。距离实时 120 fps 所需 8.33 ms 仍有差距。

H.264 High、HEVC Main/Main10 各 12 帧延迟读回与双消费者测试通过，关闭借用 H.264 回解 32 帧通过。HEVC Main 360 帧耗时 5.272 s，转写 6 帧，PSNR 44.30 dB。Main10 用 60 fps 样本按 120 fps 重定时，360 帧耗时 9.434 s，转写 165 帧，PSNR 43.95 dB。两组均归还 360 帧且 PTS、位深与逐帧颜色检查通过。借用仍为候选功能，测试后恢复 v0.1.16。

## 通用 VA 跨会话 AHB 编码（2026-12-16，候选包）

小米平板玄戒 O3，隔离用户 11，系统 FFmpeg 8.0.4+asl4，VA-API 解码到 VA-API 编码。候选包中 ASL_VA_ENCODE_BORROW=1 开启，默认沿用原 Surface 转写。只在原始 DMA-BUF 仍由解码器持有且设备号、inode、尺寸、位深、stride、UV 偏移和大小一致时借用。共享读锁保护多个消费者，回收前先撤销注册，再等待借用结束。等待输入生产栅栏、匹配 PTS 输出和同一输入槽归还。缺原图时逐帧转写，编码器初始化或提交不兼容时回原路径。没有测量厂商内部复制。

| 4K120 HEVC → H.264 High 40 Mb/s | 原 GPU 转写 | 借用，最终 BT.709 版 |
|---|---:|---:|
| 3600 帧耗时 / fps | 68.104 s / 52.86 | 62.007 s / 58.06 |
| FFmpeg CPU / 峰值 RSS | 10.3% / 240 MiB | 8.1% / 240 MiB |
| ASL 图形进程 CPU / 采样峰值 RSS | 43.5% / 314 MiB | 35.8% / 314 MiB |
| 回解平均 PSNR | 42.73 dB | 42.73 dB |

- 360 帧循环十遍，无 B 帧，全程吞吐。两组各 3600 帧，归一 PTS 最大偏差 0，逐帧各平面 PSNR 均 ≥30 dB。初版借用输出标错 GBR，最终版在本组 SDR 输入下明确 BT.709 有限范围。未验 HDR。FFmpeg 取 benchmark，ASL 从 /proc 采样，100% 为单核，不含 Codec2 服务。分轮测量，频率和温度未固定。
- 最终版 3550/3600 直接借用（98.61%），50 帧达到 8 张 NV12 原图租约上限，解码转写和编码暂存各 50 次，keep/busy/layout 计数均 0。编码 3600 张归还，解码 held=0。未放宽池上限。VA 同步提交吞吐仍未达实时 120 fps。
- 另测 360 帧 HEVC Main 50.83 fps，355 借用、5 暂存，PSNR 44.30 dB。Main10 以同源 60 Hz 素材按输入输出 -r 120、-enc_time_base 1:120、-fps_mode cfr 重计时，34.14 fps，264 借用、96 暂存，PSNR 43.95 dB。均归还 360 张，BT.709，位深及 PTS 检查通过。单独使用 -itsscale 0.5 未改变名义帧率，已剔除该轮。
- [延迟读回](../dependencies/runtime/codec/tests/surface-encode/late-read.sh) 三档各 12 帧，倒序读回 surface、token、代次及 inode 一致，framecrc 对齐软解。[双消费者](../dependencies/runtime/codec/tests/surface-encode/dual.sh) 每张表面两次编码完成再读回，H.264 和 HEVC 各 12 帧，读回 CRC 一致。未验证强制杀死编码服务期间的回收。
- [长测脚本](../dependencies/runtime/codec/tests/surface-encode/borrow-4k120.sh) 在隔离目录运行。候选 APK 内 VA 驱动 SHA-256 a207ea8b6a3457d85a6b4b47bf62c22e22ddf4128f9f1b9f55d71e6c8d55a60d。装机确认同一哈希，双消费者通过，关闭借用后 Surface 32/32。已恢复主用户 v0.1.16。

## 玄戒 O3 编码零拷贝隔离验证（2026-12-16）

原生 app_process 进程使用 c2.xring.hevc.decoder 与 c2.xring.avc.encoder / hevc.encoder。每轮 360 帧，CBR 40 Mb/s，无 B 帧。60 Hz 沿用上次样本，120 Hz 的 High、Main 读原 asl-3840x2160.mp4，Main10 对同源十位文件的输入 PTS 除二。无原生 HDR 验证。下表是无节流吞吐，不代表持续实时服务。每格按 fps / 进程 CPU 百分比（单核 100）/ 峰值 RSS MiB 记录，不含独立 Codec2 服务和全部图形内存。GPU 和直连取两轮均值及最高 RSS，借用各一轮。

| 路径 | H.264 High | HEVC Main | HEVC Main10 |
|---|---|---|---|
| 60 GPU 转写 | 145.2 / 77 / 145 | 144.8 / 76 / 145 | 118.1 / 67 / 146 |
| 60 Surface 直连 | 163.2 / 80 / 110 | 153.6 / 78 / 110 | 150.0 / 76 / 110 |
| 60 借用 VIDEO_ENCODE | 137.6 / 72 / 107 | 141.6 / 75 / 107 | 56.6 / 32 / 108 |
| 60 借用 GPU_SAMPLED_IMAGE | 146.6 / 80 / 107 | 146.1 / 79 / 107 | 64.7 / 36 / 108 |
| 120 GPU 转写 | 147.6 / 73 / 145 | 143.5 / 70 / 144 | 119.6 / 64 / 147 |
| 120 Surface 直连 | 163.8 / 77 / 109 | 161.4 / 77 / 109 | 150.7 / 73 / 110 |
| 120 借用 VIDEO_ENCODE | 139.4 / 70 / 107 | 141.8 / 72 / 107 | 78.9 / 38 / 107 |
| 120 借用 GPU_SAMPLED_IMAGE | 152.7 / 77 / 107 | 143.5 / 73 / 107 | 73.7 / 34 / 107 |

- [SurfaceEncode](../dependencies/runtime/codec/tests/surface-encode/SurfaceEncode.java) 参数为模式、档位、轮数、60 或 120。direct 让解码器直接输出到编码器，ASL 无 CPU 或 GPU 转写，厂商内部是否复制未知。gpu、writer 共 24 轮输入释放回调均 360/360。direct 只能核对 360 次提交和输出及销毁，拿不到独立归还回调。每组两轮销毁后 FD 76、80，不能据此确认长期稳定。
- [BorrowEncode](../dependencies/runtime/codec/tests/surface-encode/BorrowEncode.java) 参数为档位、帧率、可选 sampled。使用 [QueueRequest.setHardwareBuffer](https://developer.android.com/reference/android/media/MediaCodec.QueueRequest#setHardwareBuffer(android.hardware.HardwareBuffer))，等待获取栅栏，按输出 PTS 重查持有 Image 的硬件缓冲 ID。12 轮均输出 360 帧，未结项为 0。这是应用持有计数，不等价于厂商释放栅栏。sampled 仅作设备对照。初测仅配置 Surface 导致 Main10 实际为 8 位，显式指定 P010 及 BT.709 后复测通过。
- RATE=120 bash validate.sh direct gpu writer borrow sampled，另跑 RATE=60。30 个最终文件各 360 帧，归一化 PTS 误差 0，逐帧 Y/U/V PSNR 均不低于 30 dB。直连传递函数为 IEC 61966-2-1，转写和借用为 BT.709。校验统一标签后的样本值，未验最终显示色彩管理。
- 保留正式 VA 的 GPU 转写和 CPU 兜底。直接绑定要求预先确定目标，无法满足一般 VA 下多消费者及编码后读回。借用需要跨会话传递原 AHB 租约，按实际释放时机归还，回归反向读回和多消费者。当前 VA 输入只有 DMA-BUF 与布局，不能把上述原生结果作为 FFmpeg VA 4K120 通过。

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

## 2026-12-16 小米平板隔离验收，4K120 转码与 G2 AV1

系统 FFmpeg 8.1.4+asl2，asl-3840x2160.mp4 HEVC NV12 360 帧循环十轮，玄戒解码至玄戒 H.264 High，CBR 40M、GOP 120、无 B 帧，时间戳透传。开启 ASL_VA_ENCODE_BORROW、ASYNC、SURFACE 三个实验选项（均带 ASL_VA_ENCODE_ 前缀），async_depth=2。候选仅对无初值的 VAEncCodedBufferType 用 calloc 延迟分配物理页。未改变播放器或正式默认值。

|3600 帧|秒|fps|FFmpeg CPU / 峰值 RSS MiB|宿主 x11 CPU / 采样峰值 RSS MiB|直出 / 转写|
|---|---:|---:|---|---|---|
|原路径|53.602|67.16|9.30% / 253.49|38.85% / 293.47|2805 / 795|
|单换 VA 库|45.688|78.79|10.75% / 204.63|40.11% / 281.94|3470 / 130|
|候选 APK|47.555|75.70|10.10% / 207.59|缺采样|3487 / 113|
|候选 APK 重复|47.495|75.80|9.95% / 206.98|39.55% / 329.91（部分时段）|3522 / 78|

CPU 按单核 100%。四轮 TS SHA256 均为 e48fe20acacc85d7096b515d19fc774827a35fb8594c7ae04cf1754eb427e624。3600 帧 PTS 最大误差 0 tick（90 kHz），BT.709，视频载荷 40.0203 Mb/s。回解对源 PSNR Y/U/V 43.80/42.01/40.46 dB，平均 42.73，最低帧 41.31。末轮仅租约上限触发转写，returned=3600、held=0、unmapped=1/1。直出比例有波动，不能把全部收益归给内存优化，宿主峰值也未证实下降。

独立 360 帧探针，pipeline-timing.py 对齐 345 个稳态样本。P50/P95 毫秒依次为 VA 同步 0.825/1.314，发送到宿主 0.118/0.202，输入槽 0.004/0.005，锁 0.007/0.011，入队 0.604/0.835，提交到输出 16.717/22.075，提交到归还 16.437/21.619，输出到完成 0.327/0.558，完成到 VA 0.201/0.376。输出和归还重叠。连续输出间隔中位 10.163 ms，超过 120 fps 的 8.33 ms。深度 4 时输出延迟 43.906/49.732 ms，间隔中位 11.881 ms。暂不加深队列。编码服务内部执行与调度仍未分离，未达到实时 120 帧。

G2 对照用 KDE 下原版 mpv Wayland Vulkan，进程选 G2 ICD，确认 VK_DRIVER_ID_MESA_PANVK 和 c2.xring.av1.decoder。旧统计只覆盖 NV12，现按格式记录 P010。候选 AV1 8 位 asl-kde4k-av1.webm 直出 126/150，保留原 backing 23、租约上限 1。10 位 asl-probe-av110.mp4 直出 8/60，保留 45、上限 7。两轮 held、layout、busy 均为 0。提前导出后需保持消费者缓存的缓冲身份，不能强换 FD。未复现持续零直出，历史零值原因未完全确定。已恢复原 APK 和主用户。

### 2026-12-16 原生 MediaCodec 与 VA 转码复核

同机同源 3840×2160 HEVC 120 Hz，360 帧重复十轮，玄戒 HEVC → AVC High 40M CBR，GOP 120，无 B 帧。原生 BorrowEncode high 120 borrow 2 10 /data/local/tmp/n1216-2，最后一项为输出前缀。限制的是正在编码的输入数，与 FFmpeg async_depth 语义不同。时间采自输出回调入口，CPU 为各自进程单核百分比，不含系统服务。

|路径|fps|输出间隔 P50 / P95 ms|CPU %|峰值 RSS MiB|
|---|---:|---:|---:|---:|
|原生 VIDEO_ENCODE 2|124.72|6.38 / 14.69|60.72|122.89|
|原生 VIDEO_ENCODE 4|123.33|6.37 / 15.21|59.50|122.61|
|原生 VIDEO_ENCODE 8|122.03|6.44 / 15.64|59.95|122.86|
|原生 GPU_SAMPLED_IMAGE 2|129.25|6.44 / 14.30|62.88|122.87|
|系统 FFmpeg VA 重跑|79.75|本轮未采集|11.07 + 宿主 43.46|205.36 + 宿主 324.00|

原生四轮各 3600 帧，ids=pending=0。第一轮逐帧回解 PTS 偏差小于 0.1 ms，每 30 帧及各段尾帧缩至 320×180 校验有效像素，Y/U/V 最低 PSNR 59.53/50.47/51.54 dB。VA 以 45.142 秒完成，流哈希与上节完全一致，直出 3520、转写 80、归还 3600、held=0。宿主采样 42.75 秒。原生平均吞吐可超过 120，但 P95 超过单帧预算。排除 10.16 ms 为硬件固定下限，未分离 FFmpeg 调度、跨进程等待和服务调频。不可据此认定单一函数耗时。LinuxHub a7fc13c 的 RemoteH264Encoder.kt 使用输入 Surface，未直接复用其代码。

### G2 PanVK AV1 Main10 租约对照（隔离 APK）

mpv gpu-next Wayland Vulkan，VK_DRIVER_ID_MESA_PANVK，c2.xring.av1.decoder，asl-probe-av110.mp4 640×360，--untimed --loop-file=59。每轮 3600 帧，以下为处理吞吐，不是物理屏帧率。

|P010 上限|直出|保留 backing / 超限|fps|mpv / 宿主 CPU %|采样峰值 RSS MiB|
|---|---:|---:|---:|---:|---:|
|3|1001 (27.8%)|2591 / 8|82.95|32.33 / 42.05|142.72 / 335.80|
|8|2578 (71.6%)|1019 / 3|88.90|33.14 / 41.17|140.00 / 328.31|

CPU、RSS 分别采样 36.84 和 27.91 秒。候选另三轮 439、429、435 / 600。全部 held=0、busy=layout=0。FFmpeg 60 帧 P010 软硬解 framemd5 文件 SHA256 均为 d84a44500a875e0344b15956c9e812c76076969e5fccf6dfbb4d843c7b58b00f。首次转写后导出会固定 backing，少量超限可影响后续多帧。候选按 stride × rows 不超过 1920 × 1088 × 2 字节放宽，16 槽留一半，较大 P010 仍为 3。保留导出身份和布局校验。仅验证上述尺寸，未发布，已恢复原包和用户 0。

### 2026-12-16 复核 4K120 提交节拍和跨进程等待

修正上节的对照口径。此前 129.25 fps 为不同运行条件的峰值。KDE 前台同一原生 GPU_SAMPLED_IMAGE 两帧在途 3600 帧为 86.12 fps，输出间隔 P50/P95 为 11.67/15.07 ms。1440 帧交替前台 80.24/90.68，退后台 87.17/81.38，停止 KDE 后同一用户 103.17/114.69，主用户 92.39。没有证据将全部差异归给 FFmpeg 或 IPC。KDE 前台原生额外请求等待 2500 微秒的 ABBA 为 79.86/74.94/75.84/78.23 fps，包含线程唤醒误差，仅模拟节拍。

pipeline-timing.py 用进程、表面、token、代次及 PTS 对齐。每组 360 帧取 345 个相邻发送区间，单位 ms，均值。发送至宿主入口中位 0.125 ms，与等待上一帧重叠，未重复相加。

|阶段|原路径|预取|
|---|---:|---:|
|发送到进入等待|0.081|0.060|
|等上一任务宿主完成（含并行工作）|8.350|10.609|
|回包和调用方取结果|0.233|0.202|
|调用方调度及解码提交|1.662|1.594|
|解码同步|0.902|0.031|
|准备下一次发送|0.035|0.010|

在异步借用编码等待期间尝试读取一个已就绪解码输出，有限超时和排空期间跳过。ASL_VA_ENCODE_PREFETCH=1 为实验开关，默认关闭。关闭探针 1080 帧 ABBA 分别耗时 13.334/13.999/13.550/14.182 秒，无稳定提速。

|3600 帧|秒|fps|FFmpeg CPU / RSS MiB|宿主 CPU / RSS MiB|直出 / 转写|
|---|---:|---:|---:|---:|---:|
|默认|47.367|76.00|10.52% / 204.46|42.53% / 314.71|3529 / 71|
|预取|47.111|76.41|9.82% / 202.73|40.51% / 320.05|3478 / 122|

宿主分别采样 36.87、41.69 秒，RSS 为峰值。两轮返回 3600，held=0，unmapped=1/1，TS SHA256 与上节基线相同。预取回解 3600 帧，PTS 最大误差 0，BT.709，平均 PSNR 42.733 dB，最低 41.308 dB，各分量低于 30 dB 的帧数为零。未达到稳定 120 fps。仍需区分 Codec2 服务调度、设备频率及并发负载。已恢复主用户原包。

### 2026-12-16 KDE 与 Codec2 同机对照

隔离用户 11，同一段 HEVC 4K120 → H.264 High 40M，3600 帧。scrcpy 4.1 投屏占用另一条 c2.xring.avc.encoder，关闭 KDE 时投屏开/关原生分别为 82.27/158.26 fps，关闭投屏同时改变物理屏状态，无法单独归因。之后所有轮次都停投屏。原生 GPU_SAMPLED_IMAGE、两帧在途，KDE 前台 81.02 fps。两轮原生关/开 KDE 的 CPU 分别为 82.70%/34.41%，峰值 RSS 123.13/122.67 MiB，输出间隔 P95 为 6.73/15.41 ms，ids=pending=0。

FFmpeg 在同一融合 Konsole 和宿主 PID 5399 运行，显式继承该实例的 VA 环境，切换 KDE 会话，未改变编码参数。下表 CPU 按单核 100%，进程 RSS 峰值单位 MiB，宿主和服务为区间采样。宿主包含图形服务。

|KDE|秒|fps|FFmpeg CPU / RSS|ASL CPU / RSS|Codec2 服务 CPU|直出 / 转写|
|---|---:|---:|---:|---:|---:|---:|
|关闭|30.786|116.94|17.34% / 205.1|54.03% / 414.4|96.32%|3530 / 70|
|前台|43.783|82.22|11.32% / 204.8|39.01% / 479.0|88.31%|3523 / 77|
|再关闭|31.835|113.08|17.32% / 116.3|49.00% / 429.9|96.79%|3589 / 11|

独立启动 KDE 77.81 fps、融合 115.21 fps。KDE 慢轮 KWin 0.02%、Plasma 0.49%。CPU 4–7 频率采样均值按三轮为 1296/805/1087 MHz。Codec2 AVC 线程 runnable 等待占墙钟 0.55%/0.76%/0.49%，不足以解释差异。无 VPU 频率读数，DDR cur_freq 被拒，CPU 频率不代表硬件编解码时钟。可复用采样脚本 dependencies/runtime/codec/tests/surface-encode/codec-sched.sh。

仅隔离包试用 Android 性能提示，系统接受 8333333 ns 目标，KDE 前台 77.06、退后台 82.49 fps。未取得稳定收益，不合入。七次 FFmpeg 输出 SHA256 与上节相同，逐轮自动核对直出加转写为 3600、归还 3600、held=0。最后一轮逐帧回解，BT.709，PTS 误差 0，PSNR 平均 42.733 dB、最低 41.308 dB，3600 帧均通过。未达到稳定 120。已恢复原包、主用户和投屏。

### 2026-12-16 隔离包核心亲和性与空闲 KDE 对照

小米平板用户 11，KWin 6.6.7，系统 FFmpeg，同一终端和 ASL 编解码宿主，未投屏。测试补丁在 dependencies/runtime/codec/tests/surface-encode/affinity-qa.patch，仅应用于隔离构建。按 cpu_capacity 与原有允许范围选核，仅读取和修改 ASL 编解码 Session 自身线程的掩码。测试开关为 Guest /tmp/asl-affinity-1216，0 默认、1 排除最低容量档、2 请求最高档。退出即销毁线程。设备三档容量 479、825、1024。请求 8–9 后实际仍为 4–9，不能当作仅超大核结果。

|3600 帧|实际 CPU|fps|FFmpeg CPU / 峰值 MiB|宿主 CPU / 采样峰值 MiB|结束 CPU / GPU °C|
|---|---|---:|---|---|---|
|关闭 KDE|0–9|152.62|23.16% / 204.5|69.55% / 410.6|30.13 / 32.75|
|关闭 KDE|4–9|132.83|20.38% / 205.0|84.52% / 415.6|30.37 / 32.50|
|KDE|4–9|89.42|13.21% / 204.2|61.36% / 478.7|30.25 / 31.50|
|KDE|0–9|89.86|12.68% / 204.5|41.62% / 471.6|30.32 / 32.75|
|KDE 最高档请求|4–9|94.83|14.06% / 204.5|73.69% / 482.2|30.60 / 32.25|

默认调度 7200 帧复测。关闭 KDE 47.439 s，151.77 fps，FFmpeg 23.54%、205.0 MiB，直出 7092。开启 KDE 87.321 s，82.45 fps，FFmpeg 11.21%、204.6 MiB，宿主 38.1%、520 MiB，直出 6938。由每秒进度近似反推最低 5 秒吞吐分别为 147.8 和 76.1 fps。此前关闭桌面也有 113–117 fps，跨轮不能保证实时。七轮均核对直出+转写=归还且 held=0。长跑两文件 cmp 一致，PTS 误差零，PSNR 平均 42.73、最低 41.31 dB，BT.709，无低分帧。

20 秒 Perfetto 对照（codec-clock.pbtxt），开/关时 ASL UID GPU 活跃 114/141 ms，DDR 时钟采样均值 2825/2801，不能换算实际流量。VPU clk 事件报告 unknown_ftrace_events。KWin CPU 0.02%。另起隔离包 720 帧依次测试无桌面、桌面、单独暂停 plasmashell、kwin_wayland、内层 Xwayland、恢复，分别约 100、82、77、83、78、80 fps，码流相同。暂停不能释放图形上下文，未定位到可删除的逻辑。未合入绑核。主用户和原包已恢复。

上游相关反馈 [KWin 518206](https://bugs.kde.org/show_bug.cgi?id=518206)、[525658](https://bugs.kde.org/show_bug.cgi?id=525658)、[527582](https://bugs.kde.org/show_bug.cgi?id=527582) 分别涉及高 CPU、播放合成和独显唤醒，未找到同条件离屏编码复现。

### 2026-12-16 隔离用户，桌面启动阶段拆分

同一融合 Konsole 启动 FFmpeg，3840×2160 HEVC → H.264 High 40M，3600 帧。CPU 按一核 100%，RSS 为采样峰值 MiB，宿主列仅 dev.asl:x11，不含桥进程与图形分配。

|启动条件|fps|FFmpeg CPU / RSS|宿主 CPU / RSS|KWin RSS|
|---|---:|---:|---:|---:|
|未开桌面|152.3|22.5 / 204|69.0 / 410|—|
|默认 O2|91.0|12.5 / 204|42.8 / 478|221|
|请求 QPainter|119.8|17.7 / 204|56.1 / 605|289|
|取消 ASL_XWAYLAND_MALI_GBM|79.4|10.6 / 204|37.8 / 544|221|
|仅 kwin_wayland --xwayland|110.2|16.0 / 204|50.9 / 570|155|
|关闭桌面后|145.0|22.9 / 116|64.7 / 514|—|

六轮输出逐字节哈希与 3600 帧基准一致。仅 KWin 轮未见 Plasma 和内层 Xwayland 常驻，不能当成只去掉 Plasma。取消 GBM 开关仅针对内层 Mali 路径。AUTO 每会话另起 MaliBridge、vtest 及渲染进程，Q 轮仍加载 Vulkan 桥，不能当成完全无 GPU。

7200 帧长跑，最低 5 秒为 FFmpeg 每秒进度估算，非呈现帧率。三轮输出 SHA256 与已逐帧验证的基准 b7c04d10abbdb0a2703b4638b8f36f846fa19b9801d6b51d7492e05bb6e2c56f 相同，覆盖画面及封装 PTS，每轮 returned=7200、held=0。

|条件|平均 / 最低 5 秒 fps|FFmpeg CPU / RSS|宿主 CPU / RSS|直出 / 转写|
|---|---:|---:|---:|---:|
|Q|105.4 / 102.0|15.1 / 204|48.5 / 685|7060 / 140|
|O2 桌面前台|70.0 / 65.6|9.3 / 204|34.3 / 620|5798 / 1402|
|同一 O2 桌面后台|109.2 / 104.3|16.3 / 204|52.2 / 615|7081 / 119|

同一 KWin PID 24763 再回前台 3600 帧 112.3 fps，3530 直出、70 转写，全部归还，哈希一致。70 fps 轮中间 CPU 簇均频约 687 MHz，后两轮 1269、1327 MHz。前后台、频率及转写比例均未证实因果，79.4 fps 轮仅 103/3600 转写。未证明 GPU 降频，不关闭硬件合成。下一步按帧记录借出深度、归还等待、转写原因与 Codec2 实际完成间隔。

### 2026-12-16 编码输入归还与转写排队

隔离用户，沿用上面同一片源、编码设置和基准。每轮 7200 帧，按唯一 PTS 合并 CLOCK_MONOTONIC 与 System.nanoTime。policy4 取进入编码桥时的 scaling_cur_freq。输出时间为 MediaCodec 回调内映射后、写出前，输入归还为 onInputBufferAvailable，两者均非固件时间。

* 原版诊断轮无桌面 86.6 fps，KDE 76.6 fps。124 / 319 次转写均由 8 个直出租约满触发。KDE 直出帧提交到输出平均 21.29 ms（有重叠），相邻低频直出输出间隔 12.46 ms。归还平均早于输出 0.335 ms，7200 帧仅 2 次归还晚于输出超过 2 ms。没有观察到普遍的输出后归还阻塞。
* 前 8 帧无转写的 KDE 回退起点共 134 组（去边界），回退前一帧输出间隔 13.80 ms，回退帧 22.30 ms，提交间隔 13.15 → 30.05 ms。回退前已超过 8.33 ms 预算。此前四帧 policy4 均值约 573–591 MHz，未见统一降频先兆。无桌面也有提前变慢，无法据此断言 KDE 或频率调度是根因。
* 原路径每逢转写就排空在途帧。先让直出与转写并行，KDE 回退起点等待从 7.28 降至 0.005 ms，但连续转写仍需等待单槽。最终按需借第二个转写缓冲，每个槽按 FIFO 完成后复用，双槽均占用才等待，第二槽不可用时可等首槽。未放宽解码租约。

|双槽关逐帧探针|平均 / 最低 5 秒 fps|FFmpeg CPU / 峰值 RSS MiB|宿主 x11 CPU / 峰值 RSS MiB|直出 / 转写|
|---|---:|---:|---:|---:|
|无桌面|102.0 / 98.0|14.9% / 204.5|47.6% / 384.3|7064 / 136|
|KDE|82.0 / 79.7|11.0% / 204.2|39.2% / 451.6|5720 / 1480|

六轮各 7200 帧 TS 均匹配上节 SHA256（画面、PTS 字节一致），returned=7200、held=0。最低 5 秒按进度估算。KDE 仍有 20.6% 转写，未达 120 fps。跨轮频率、转写比例和探针开销不同，不能将总吞吐差值视为净收益。后续对齐解码租约释放与 VA 侧持有者。未发布，主用户原 APK 已恢复。

### 2026-12-16 KDE 4K120 转码租约与 VA 表面复用

系统 FFmpeg，沿用上述 360 帧 HEVC 循环 20 轮转 H.264。单解码上下文开启 ASL_VA_TRACE_SURFACE=1、ASL_VA_TRACE_RAW=1，可用 [lease-pressure.py](../dependencies/runtime/codec/tests/surface-encode/lease-pressure.py) trace.va --frames 7200 --loop-size 360 复核。按 PID、表面、token、代次配对。上次 1480 帧只有 limit 汇总，无法追溯每帧持有者。

8 槽诊断轮 85.7 fps，7063/7200 直出。137 次回退全部出现在每轮第 354–360 个解码 token，尾部同时有效表面峰值 15。触顶时已有 3–5 张直出表面编码完成，但 VA 未请求复用。编码完成至复用请求中位 22.517 ms，请求至归还中位 0.063 ms。不能在编码完成时作废仍可读的 VA 表面。16 槽在第七轮尾部排空报错，已排除。12 槽诊断轮 78.3 fps，7142/7200 直出，58 次回退全部在第 358–360 个 token。减少转写未证明编码吞吐必然提升。

候选在 NV12、stride × rows 不超过 UHD 时先尝试 13 图像 reader，创建失败重试原容量。普通解码租约保持 8，检测到真实跨会话借用后才允许最多 12，留一张供转写。额外 4 帧按当前布局约 47.5 MiB，不包含在 RSS 统计中。P010 未改。以下关闭逐帧探针，CPU 以一核 100% 计，RSS 为采样峰值 MiB。

|轮次|平均 / 最低约 5 秒 fps|FFmpeg CPU / RSS|ASL x11 CPU / RSS|直出 / 转写|直出率|
|---|---:|---:|---:|---:|---:|
|1|96.8 / 94.0|13.8% / 202.8|44.4% / 477.5|7164 / 36|99.50%|
|2|110.8 / 104.2|15.7% / 203.2|54.0% / 478.2|7133 / 67|99.07%|

两轮均匹配上文 7200 帧 TS 基准 SHA256，覆盖画面与 PTS，returned=7200、held=0。仍未稳到 120 fps。未修改播放器或系统权限，已恢复主用户原包。

### 2026-12-16 Codec2 提交、完成与唤醒

同一 KDE 会话，系统 FFmpeg，4K120 HEVC → AVC，7200 帧/轮。使用 [Perfetto 配置](../dependencies/runtime/codec/tests/surface-encode/codec2-sched.pbtxt) 和 [分析脚本](../dependencies/runtime/codec/tests/surface-encode/codec2-timing.py) trace.pf --host raw-ASL-VENC.log，单会话亮屏，按时钟快照转换 BOOTTIME 至 MONOTONIC 后匹配 PTS。固件事件 venc_start/venc_done 报 unknown_ftrace_events，不能分离服务排队、固件执行和回传。

逐帧日志轮 80.6 fps，5.5 秒轨迹配对 441 帧。输入槽等待、获取后到 CCodec queue、queue 至提交返回、返回至 onWorkDone、onWorkDone 至 Java 输出映射后、映射后至发布前平均分别 0.004、0.181、0.482、20.043、0.449、0.359 ms。434 次入队达到双帧在途，完成间隔均值 12.337 ms。434 个超过 8.33 ms 的完成间隔内，服务编码线程与 ASL 回调线程的累计唤醒等待均值 0.114、0.131 ms（按唤醒起点归组，不代表单帧独占耗时）。未发现持续的唤醒瓶颈。

关闭逐帧日志，每轮保留短 Perfetto 窗口。CPU 按单核 100%，峰值 RSS MiB，最低 5 秒为进度估算。

|async_depth|平均 / 最低 5 秒 fps|FFmpeg CPU / RSS|ASL x11 CPU / RSS|直出率|采样 queue → 完成 / 完成间隔 ms|
|---|---:|---:|---:|---:|---:|
|4|107.1 / 101.6|15.7% / 209.6|50.9% / 471.7|98.68%|33.87 / 9.62|
|2|106.8 / 103.0|15.1% / 211.3|51.1% / 471.6|99.44%|14.87 / 9.24|
|4|114.2 / 108.6|16.2% / 211.1|57.0% / 472.3|98.46%|32.07 / 9.12|

四轮 TS SHA256 均匹配上文逐帧基准，画面、PTS、尾帧相同，全部 returned=7200、held=0。增加深度明显增加延迟，未稳定达到 120 fps。未强制修改队列或线程优先级。

### 2026-12-16 玄戒编码性能参数原生对照

隔离用户 11，同一 KDE 会话与上述 4K120 HEVC，c2.xring.hevc.decoder → c2.xring.avc.encoder，AVC High 40M CBR，GOP 120，无 B 帧。原生 [BorrowEncode](../dependencies/runtime/codec/tests/surface-encode/BorrowEncode.java) high 120 sampled 2 5 输出前缀 0 120 1 inspect，最后三项为 operating-rate（0 省略）、latency（负数省略）、inspect 或厂商整数键和值。原生使用 shell 身份，FFmpeg 由 ASL 运行，MP4/TS 封装不同，不能把吞吐差全部归于桥开销。

设备报告 7680×4320@30、3840×2160@120、1920×1088@240。输入格式回显 priority=0、latency=0（请求 1）、num-slots=4，未回显 operating-rate。每轮 1800 帧，120/1 两轮 88.56、95.83 fps，省略速率 82.95，240/1 为 84.04，120/省略延迟 87.00。vendor.xiaomi-hyperos.codec.boost.value 回显 1/0/1，对应 85.71/93.10/91.07 fps。八轮 H.264 包负载哈希一致，PTS 误差小于 0.1 ms，ids=pending=0。未发现稳定增益，未改正式参数。

|7200 帧|平均 / 最低约 5 秒 fps|客户端 CPU / 峰值 RSS MiB|ASL x11 CPU / 峰值 RSS MiB|原缓冲|
|---|---:|---:|---:|---:|
|FFmpeg A|81.3 / 79.0|11.0% / 205.7|40.8% / 442.2|7094，98.53%|
|原生 MediaCodec|87.1 / 未采集|37.4% / 130.3|未采集|7200 次原 AHB 提交，逐帧 ID 配对|
|FFmpeg B|83.2 / 81.4|11.8% / 205.0|43.1% / 441.9|7102，98.64%|

原生与 FFmpeg B 的 5.5 秒 Perfetto 窗口分别配对 476/463 帧，queue 到 onWorkDone 均值 21.59/19.37 ms，完成间隔 11.45/11.75 ms，编码服务唤醒等待 0.056/0.057 ms。采样 Thermal Status 0，不能排除固件调度。原生逐帧回解 PTS 通过，每 30 帧及段尾缩至 320×180 对比 Y/U/V，最低 PSNR 59.53/50.47/51.54 dB，ids=pending=0。两轮 TS 与基准 SHA256 一致，returned=7200、held=0。均未稳定达到 120 fps。

### 2026-12-16 原生 4K120 编码与并行解码隔离

[BorrowEncode](../dependencies/runtime/codec/tests/surface-encode/BorrowEncode.java) high 120 sampled 2 20 输出前缀 0 120 1 pure（或 parallel、live）。隔离用户 11，shell 身份，玄戒 AVC High 40M CBR，无 B 帧，8 张原片解码图像等待 fence 后保留，释放 HEVC 解码器，再计时循环向编码器提交，包含 MP4 写出。parallel 另起解码线程，先给 12 帧预算再按编码提交逐帧补充，编码不等解码。两次编码结束时解码已达 7200 帧。运行中通过 media.resource_manager 核对纯编码仅 AVC，双路为 AVC + HEVC。live 为正常逐帧转码。CPU 及 VmHWM 仅测试进程，不含系统服务和全部 GPU 分配。

|条件，按实测顺序|平均 fps|最低 5 秒|CPU %|峰值 RSS MiB|
|---|---:|---:|---:|---:|
|KDE 纯编码 A|77.29|75.8|18.30|124.8|
|KDE 并行 B|78.91|77.0|38.99|130.0|
|KDE 并行 C|77.97|76.4|38.39|130.4|
|KDE 纯编码 D|77.46|75.4|16.99|124.8|
|KDE 实际转码|79.91|78.2|33.35|130.4|
|关闭 KDE 纯编码|92.22|90.2|24.61|124.9|

每轮 7200 帧，所有输出 PTS 误差 <0.1 ms，AHB ID 一致，ids=0、pending=0。五次预备图像输出视频包负载哈希相同。回解首八帧、每 29 帧及各段尾帧缩至 320×180 抽检，预备图像 Y/U/V 最低 PSNR 59.43/51.58/51.62 dB，实际转码 58.90/50.55/51.45 dB。复核工具 [check-prepared.py](../dependencies/runtime/codec/tests/surface-encode/check-prepared.py)，实际转码用 --period 360。KDE 四轮纯编码与并行编码未见竞争降速。关桌面单轮提升约 19%，仍不足 120，不能单凭一次切换认定具体调度原因。保留测试工具，不修改运行时。

### 2026-12-16 玄戒 4K120 纯编码与 Android 调度

隔离用户 11 亮屏，原生 BorrowEncode pure，先取同一 HEVC 片源的 8 帧 AHB，关闭解码器，再循环送入 c2.xring.avc.encoder。长测均以前台 ASL 控制页对照。CPU 按测试进程单核百分比，内存取其 VmHWM，不含独立 Codec2 服务。吞吐不代表实时转码或屏幕帧率。

|场景|帧数|fps|最低 5 秒|CPU %|峰值 KiB|
|---|---:|---:|---:|---:|---:|
|无 KDE|3600|143.19|141.6|47.55|123992|
|KDE 后台|3600|77.17|75.4|17.68|124000|
|KDE 前台|3600|78.04|76.6|18.60|123928|
|关闭 KDE 后|3600|150.43|148.6|48.92|123880|
|无 KDE，IdleContext 保留 Mali GLES 空闲上下文|3600|150.08|146.8|48.23|153108|
|无 KDE|7200|150.70|148.6|47.08|127932|
|KDE 后台|7200|76.70|75.6|18.00|127836|

长测输出间隔中位数 6.56 → 12.84 ms。启动 3 秒后采 18 秒 Perfetto。小核簇时钟事件范围 417–2246 → 672–2246 MHz，GPU0 均 0–652 MHz，ASL UID GPU 活跃 0 → 5 ms。慢轮 44 次 CPU 上限读数均为 2246/2669/2707 MHz，快轮 22 次中仅一次上限更低。CPU 30.77–31.47°C，GPU 32.12–34.50°C，壳温 35°C，Thermal Status 0，CPU/GPU BCL 标志 0。DDR 事件快轮仅见 2750 MHz，慢轮 1672–2750 MHz，短测快轮也见 1672 MHz，事件样本不能证明带宽不足。系统未提供可读 VENC/VDEC 时钟事件，VPU 限频未证实。

check-prepared.py 分组验证，同帧数各轮编码负载哈希相同，逐包 PTS 误差 <0.1 ms，抽检最低 Y/U/V PSNR 59.43/51.58/51.62 dB。七轮 ids=0、pending=0。空闲 GLES 上下文单独不足以复现，尚需分离 Vulkan 服务与桌面其他资源请求。未改运行时，KDE 下 120 fps 未达标。

### 2026-12-16 分阶段启动与核心选择复核

同上 4K120 预备 8 帧纯编码，固定 ASL 控制页前台。隔离环境分别启动，按实际进程核验。独立 Vulkan 服务以 ASL UID 启动，确认监听，无 KWin、Xwayland、vtest。图形服务组含 vtest 和外层 Xwayland。仅 KWin 组没有常驻内层 Xwayland。最小 Plasma 组用 kwin_wayland --xwayland --exit-with-session /usr/bin/plasmashell，复跑保持原 PID。完整会话使用 startplasma-wayland。

|场景|帧数|fps|最低 5 秒|进程 CPU %|峰值 KiB|
|---|---:|---:|---:|---:|---:|
|无桌面|3600|149.59|148.8|49.09|124292|
|独立 Vulkan 服务|3600|147.96|146.6|48.61|123796|
|宿主图形服务组|3600|148.61|147.2|48.77|123912|
|加 KWin|3600|149.54|148.0|47.67|124040|
|最小 Plasma 首轮|3600|78.72|77.4|19.05|123628|
|原会话默认复跑|3600|151.85|150.6|48.35|124184|
|复跑后仅提交线程第 3 秒起限定 8–9|3600|149.18|145.2|64.61|124024|
|完整 KDE 默认|7200|102.31|99.4|28.00|127792|
|同会话测试进程限定 8–9|7200|143.25|137.8|55.42|127656|
|恢复默认|3600|152.52|149.4|43.39|123976|

另一完整会话先后为默认 102.87、限定 8–9 142.65、限定 8–9 长跑 140.66、默认长跑 150.25、限定 4–7 146.04 fps。CPU 0–3/4–7/8–9 的 capacity 为 479/825/1024。用 /proc 核验掩码，快轮默认主线程也采到小核。codec-placement.sh 可按 PID 记录允许列表、最近执行核及累计 CPU ticks。仅测试进程受限，系统 Codec2 未绑核。

最小 Plasma 首轮和复跑 DDR 时钟事件均值 1778/1791 MHz，ddr_vote_dev_dmd_ch5 均值均 1598，小核簇事件均值 905/553 MHz。DDR 带宽和投票 sysfs 拒绝读取，事件均值不代表实际吞吐。首次慢轮出现在 Plasma 加入后，同进程不绑核也能恢复，尚无法区分 Plasma 启动负载、图形客户端和宿主调度。未固定亲和性。15 轮按长度分组负载哈希相同，PTS 逐包通过，抽检 Y/U/V 最低 59.43/51.58/51.62 dB，全部 ids=0、pending=0。隔离启动脚本已恢复并 cmp 验证。

### 2026-12-16 完整 Plasma 启动后系统 FFmpeg 对照

隔离用户 11，读取桌面进程的 VA 能力及桥接地址。系统 /usr/bin/ffmpeg，HEVC 4K120 360 帧循环 20 次转 H.264 High 40M。已安装的 VA 库未包含 AHB 借用开关，实际为玄戒解码、Surface 输入转写、玄戒编码。不能直接与预备 8 帧的纯编码 78→152 对比。CPU 以单核 100% 计。

|7200 帧|耗时 s|fps|FFmpeg CPU / 峰值 KiB|ASL x11 CPU|Codec2 服务 CPU|Plasma CPU|解码直出 / 转写|
|---|---:|---:|---:|---:|---:|---:|---:|
|首轮|134.676|53.46|20.06% / 176720|31.88%|31.23%|0.46%|6922 / 278|
|复跑|124.741|57.72|15.65% / 176848|28.68%|28.89%|0.40%|7096 / 104|

按 Android BOOTTIME 对齐。FFmpeg 首次采到 304953.2 / 305088.2 秒。自各轮约第 7 秒采集 5.5 秒，Codec2 完成间隔平均 20.665 / 15.166 ms，P95 27.784 / 29.748 ms。超过 8.33 ms 的间隔内，编码线程 runnable 等待合计平均 0.112 / 0.105 ms。Surface 未发逐 PTS queue 事件，新增 codec2-timing.py --surface 仅分析完成事件。CPU 4–7 频率采样均值 945 / 1367 MHz。未定位到持续占用 CPU 的 Plasma 任务，未证实绑核有效。

两轮编码均归还 7200/7200，解码 held=0。TS 逐字节相同，BT.709，40.012 Mb/s，7200 帧 PTS 最大误差 0。未更改运行时。
逐帧回解 PSNR 平均 42.73 dB，最低 41.31 dB，Y/U/V 分量低于 30 dB 的帧数为零。

### AHB 编码 Release 覆盖升级复测

原装 0.1.16 APK 的 VA 库 143776 字节，无借用开关，宿主库 110336 字节，无 AHB 归还日志。工作树的新库未随该 APK 交付，Java 回调与 borrowed_input.h 尚未入索引，VideoCodecBridge 也未发布借用开关。构建增加双端检查，更新图形组件标识，初始化及升级共享安装资源，会话加载校验驱动内容。未清数据，隔离用户覆盖安装，未重跑完整首装。平板 /opt/asl-codec/asl_drv_video.so 与 APK SHA-256 均为 adf050c9ecca5938f2acd549033942e1833c964162420e2d869669866f16fcb7。KDE 自动发布 ASL_VA_ENCODE_BORROW=1。

|系统 FFmpeg 4K120 转码|fps|原缓冲直出|转写|FFmpeg CPU / 峰值 MiB|ASL x11 CPU|Codec2 服务 CPU|
|---|---:|---:|---:|---:|---:|---:|
|Plasma 冷启动|73.02|5974/7200 (82.97%)|1226|25.29% / 193.2|34.01%|76.20%|
|复跑|72.33|5797/7200 (80.51%)|1403|27.00% / 193.6|33.69%|79.01%|

转写均触发租约上限，归还各 7200、held=0。两轮 TS 哈希一致，匹配之前借用基准。PTS 最大误差零，BT.709。Perfetto 约 5.5 秒采样，Codec2 出帧间隔均值 14.14 / 13.79 ms，编码线程唤醒均值 0.056 / 0.058 ms。Plasma CPU 0.48% / 0.35%。未复现预备缓冲纯编码 78→152，未证明 Plasma 为根因。未强制绑核或改变安全归还条件。目标 120 fps 未通过。
逐帧比对 PSNR 平均 42.73 dB，最低 41.31 dB，7200 帧无低分帧。

### Release 原生编码复核与队列间隔

隔离用户同一 Plasma PID 13425、KWin PID 13159，预备 8 帧纯编码各 3600 帧。首轮 / 复跑平均 128.11 / 150.83 fps，最低 5 秒 126.4 / 149.4 fps，进程 CPU 37.47% / 48.46%，VmHWM 123564 / 124112 KiB。PTS 通过，编码负载哈希一致，抽检 Y/U/V 最低 59.43/51.58/51.62 dB，ids 和 pending 均清零。

约 5.5 秒 Perfetto 样本，按 PTS 匹配首尾完整的 queue 和 onWorkDone。首轮 / 复跑，下一输入晚于上一完成仅 2/710、3/815，编码线程唤醒均值 0.062 / 0.063 ms，完成间隔中位数 6.576 / 6.583 ms，P95 15.748 / 7.908 ms。Plasma CPU 约 0.48% / 0.46%。本轮差距集中在长尾，未重现减半。

复算系统 FFmpeg cold29 / warm29，下一输入晚于上一完成 153/384、165/395，每间隔平均空档 1.639 / 1.181 ms，扣除空档仍有 12.501 / 12.608 ms。此统计不能等同固件执行时间，不能按回退总量推断逐帧因果。尚未达到持续 120 fps。

### 宿主重编与 KDE 单变量对照

旧 APK 虽有 AHB 借用接口，但预编译宿主早于动态租约源码。由当前源码使用 NDK 29、API 35、静态 libc++、16 KiB 对齐重编，加入容量日志与 Gradle 宿主输入校验。新库 SHA256 7a78f5d564dbdc5c295cffa1bd34a1678878ce62e419cbc5e7ae4226b5964021。两版均固定融合 Konsole 提供的同一组 VA 配置，启动系统 FFmpeg，先关桌面再开 KDE，使用同一 4K120 片源、同一会话桥，每轮 7200 帧。

|宿主|KDE|fps|原缓冲直出|转写|FFmpeg CPU|峰值 MiB|
|---|---|---:|---:|---:|---:|---:|
|重编前|关|71.29|5505|1695|21.87%|194.3|
|重编前|开|67.05|5585|1615|19.77%|194.1|
|重编后|关|94.76|7177 (99.68%)|23|24.00%|193.5|
|重编后|开|80.28|7160 (99.44%)|40|21.39%|193.4|

新宿主两轮 NV12 capacity=12、borrowed=1，全部归还 7200、held=0。新旧四轮与已验证 TS 哈希完全一致。Perfetto 重编后关/开桌面分别有 17/526 和 3/429 间隔下一输入晚于上一完成，均摊空档 0.087/0.106 ms，扣除后完成间隔仍为 10.22/12.52 ms。ASL x11 41.83%/38.01%，Codec2 服务 85.78%/88.52%。该次桌面差距仍约 15%，不能归因于缺少输入，未达到 120 fps。
新宿主重新逐帧校验 7200 帧，PTS 最大误差零，PSNR 平均 42.73 dB、最低 41.31 dB，无低分帧。

### 重编宿主后 Plasma 冷启动与同会话复跑

系统 FFmpeg 各 7200 帧，与前述 4K120 对照保持参数一致，读取 Plasma 进程的 VA 配置。用 check-transcode.py 核对已逐帧校验的 TS SHA256、AHB 归还和 NV12 直出计数。两轮与参考文件逐字节哈希一致，均直出 7160 帧（99.44%），转写 40 帧，归还 7200，held=0。负例指定 7199 帧会拒绝。

|轮次|fps|FFmpeg CPU|峰值 MiB|ASL x11 CPU|Codec2 服务 CPU|Plasma CPU|
|---|---:|---:|---:|---:|---:|---:|
|首轮|79.11|22.28%|192.47|35.20%|88.91%|0.46%|
|同会话复跑|81.81|25.84%|193.55|37.64%|89.88%|0.39%|

Perfetto 约 5.5 秒样本，完成间隔 12.495 / 12.083 ms，未覆盖空档均摊 0.091 / 0.111 ms。sched_switch 片段显示两轮和此前原生 150.83 fps 快轮编码服务线程均运行在 CPU 0–3。不能据此认定核心识别反向。此轮差约 3.4%，未复现减半。完整转码 120 fps 仍未通过。

### 正式构建与上游核对

从平板用户 11 拉回的 base.apk 与本地签名 Release 测试包 SHA256 一致（be1fd2828dbcb10c619186bafe39d5cbbad92e6f22dfa5eca667cbe4a02f26ff）。包内 VA 与 JNI 库逐字节匹配工作树。新建 staging 和覆盖升级共用 installWindowComponents，检查 codec/asl_drv_video.so 并安装到 /opt/asl-codec。已验证覆盖安装及本机空目录和旧文件替换模拟，未清空平板重新安装 Ubuntu。

未查到 KDE 上游针对玄戒 Plasma 首轮编码减半的对应修复。[Android 性能点说明](https://developer.android.com/reference/android/media/MediaCodecInfo.VideoCapabilities#getSupportedPerformancePoints()) 按单实例定义，并行编解码要考虑合计帧率。预备好输入的原生纯编码峰值不能直接当作解码加编码的可持续性能。尚缺 VPU 频率和内存带宽实测，保留冷启动偶发降速待查。

### 4K120 同桥关、开、关交叉复测（用户 11，34 轮）

系统 FFmpeg HEVC → AVC 40M，连续三次各 7200 帧，保留同一融合 Konsole 和编码桥。KDE 轮包含 Plasma 启动后的运行阶段及切回控制页。帧率按总帧数除以 benchmark rtime，CPU 按单核 100%，内存为 FFmpeg 峰值 RSS。

|KDE|fps|FFmpeg CPU|峰值 MiB|ASL x11 CPU|Codec2 服务 CPU|
|---|---:|---:|---:|---:|---:|
|关|81.48|21.29%|194.88|34.20%|88.31%|
|开|78.20|23.30%|191.70|34.64%|87.73%|
|再关|82.51|22.94%|193.42|35.40%|89.39%|

三份 TS 的 SHA256 与此前逐帧核过画面和 PTS 的参考完全一致。每轮原缓冲 7160/7200（99.44%），租约上限触发 40 次转写，归还 7200，held=0。开桌面较前后均值低 4.6%，未重现 95→80 全部差距。

开 / 再关各取 5.5 秒 Perfetto。无下一输入的空档均摊 0.128 / 0.080 ms，扣除后 Codec2 完成间隔 12.521 / 12.035 ms。入队时两帧在途 423/431、445/449。power/clock_set_rate 中 ddr cur 原始值 1672、2750、4200 分别出现 164/58/1 和 145/77/2 次。事件计数不能等同驻留时间或带宽。venc_clk_config_rate 和 venc_clk_get_rate 被 Perfetto 标为 unknown，未取得实际 VPU 时钟及 DDR 字节吞吐。当前只定位到 Codec2 内部完成节拍，未证明降频或带宽饱和。未改生产调度，120 fps 未通过。

### 4K120 编解码并发对照（35/36 轮）

隔离用户 11，沿用 release31，不改生产参数。原生 BorrowEncode 取同一 HEVC 视频，AVC High 40M CBR、深度 2、operating-rate 120。每轮 1800 帧。纯编码反复使用预备的 8 张 AHB，并行组额外独立解码同源 1800 帧，按纯、并、并、纯顺序执行。另跑逐帧消费解码输出。全部 pending=0，并行组在编码完成时均已解完 1800 帧。

|KDE|纯编码 fps|并行 fps|逐帧 fps|Codec2 完成间隔 ms（纯 / 并 / 逐帧）|
|---|---:|---:|---:|---|
|关|158.05、161.03|162.72、164.87|157.83|6.316、6.209 / 6.133、6.068 / 6.289|
|开|148.00、146.16|154.16、154.12|153.81|6.821、6.861 / 6.490、6.463 / 6.450|

Perfetto 每段 5.5 秒。ddr cur=2750 的事件数占比，关桌面纯编码 60/452、并行 315/448，开桌面纯编码 44/452、并行 263/446。并发时较高频率事件增加，编码未降速。事件占比不能推算实际带宽或证明调频因果。未取得 VPU 实际时钟。

系统 FFmpeg 同源各 7200 帧，KDE 启动后切回控制页，随后结束桌面复跑。最低 5 秒用 minimum-progress.py 对每秒进度按累计帧数和舍入后的 fps 估算，允许 ±50 ms，包含启动。CPU 单核为 100%。

|KDE|fps|最低约 5 秒|FFmpeg CPU / 峰值 RSS|ASL x11 / Codec2 CPU|直出 / 归还|
|---|---:|---:|---|---|---|
|开|147.43|128.76|26.41% / 192.05 MiB|69.71% / 69.44%|7160 / 7200|
|关|151.83|142.93|24.87% / 193.69 MiB|76.18% / 69.29%|7161 / 7200|

两轮 held=0，check-transcode.py 验证两份 TS 均与已通过逐帧像素和 PTS 校验的参考 SHA256 完全相同。Codec2 完成间隔 6.762 / 6.678 ms，DDR 2750 事件 108/224、121/225。相同构建上轮只有 78–83 fps，本轮超过 120，未证明跨会话稳定。没有证据表明编解码并发必然减半，不加入强制提频或预热。

### KDE 冷启动与重启交叉对照（37/38/40 轮）

平板隔离用户 11，未重启整机。固定 release31、同一 Konsole、同一宿主桥、同一 3840×2160 HEVC 视频及系统 FFmpeg AVC High 40M、120 fps、无 B 帧，每次 7200 帧。首次启动 KDE 后结束并重启桌面两次，确认 Plasma PID 31235 → 1996 → 6160，转码时 ASL 控制页在前台。最低 5 秒由 FFmpeg 每秒累计进度估算，包含启动。CPU 按单核 100%，RSS 为 FFmpeg 峰值。

|条件|fps|最低约 5 秒|FFmpeg CPU|RSS MiB|直出 / 归还|
|---|---:|---:|---:|---:|---:|
|KDE 冷启动|102.07|94.39|23.58%|193.69|7160 / 7200|
|重启一|101.70|93.94|22.92%|193.77|7186 / 7200|
|重启二|90.89|77.75|25.68%|193.35|7161 / 7200|
|同 PID 原生转码 1800 帧后|131.14|118.14|23.19%|193.39|7160 / 7200|
|原生转码后再重启 KDE|105.66|94.93|22.59%|193.74|7166 / 7200|

五轮共 36000 帧，全部 held=0。check-transcode.py 核对每份 TS 均逐字节哈希匹配此前已校验画面、PTS 和尾帧的参考。第 39 轮自动脚本误替换路径，未打开片源，排除后用第 40 轮重做。第 38 / 40 轮原生逐帧分别为 155.57 / 154.67 fps，后一轮重新启动 Plasma PID 11877。重启同时引入时间间隔和启动负载，不能证明 KDE 重置了编码器。

同构建历史慢 / 快样本（on34 / ffon35）分别在 386/430 和 16/806 个 Codec2 完成间隔出现 ddr_vote_dev_min_ch12 归零。为避免长间隔天然有更多机会命中，用 codec2-timing.py 只看完成后头 2 ms，分别为 257/430、16/806。本轮 c371 早期归零组平均间隔 13.37 ms，未归零组 9.77 ms，d381 分别 11.55、7.41 ms，d401 分别 14.04、8.75 ms。三者输入空档均摊 0.204、0.102、0.184 ms。采样 CPU 三簇 t-limit 均 3148/3532/4195，CPU/GPU BCL 标志为零，未见热状态告警。通道归属及 VPU 实际频率不可见，归零可能为工作间断的结果，不能认定因果。

本批未重现此前完整 78/147 fps 两极，最低 5 秒均未达标。未采用预热或更改生产调度。需在能采集 VENC 时钟及请求来源的设备上核验。

### Codec2 入队与 DDR 通道撤销时序（41 轮）

隔离用户 11，release31 同桥同源 HEVC → AVC 4K120 40M。KDE 冷启动和两次结束再启动，Plasma PID 16211、19428、22559，未重启整机。FFmpeg 各 7200 帧。CPU 单核 100%，最低 5 秒为进度估算。

|条件|fps|最低 5 秒|FFmpeg CPU / 峰值 MiB|ASL x11 / Codec2 CPU|
|---|---:|---:|---:|---:|
|冷启|80.42|77.52|22.02% / 194.31|37.72% / 88.20%|
|重启一|80.74|78.56|22.26% / 194.30|37.57% / 88.63%|
|重启二|84.08|75.96|23.00% / 193.36|40.94% / 88.81%|

check-transcode.py 验证三个 TS 的 SHA256 与已逐帧核对像素和 PTS 的参考一致。每轮直出 7160（99.44%），转写 40，归还 7200，held=0。120 fps 不通过。

用 codec2-timing.py TRACE --timeline FILE.csv，按 TID 和时间排序，匹配嵌套 ATrace 的 queue 起止及同 PTS onWorkDone。每轮两段 5.5 秒，共 2706 个相邻完成间隔。2199 个出现 ddr_vote_dev_min_ch12 归零，取每个间隔首次。2115 个（96.2%）下一帧 queue 已于上一帧完成前结束，提前量中位数约 6.97 ms（全部归零间隔）。另 27 个在完成后归零前结束，9 个归零时仍在调用，48 个尚未调用。200 个间隔同时采到 ddr cur 下行，其中 172 个首次下行采样晚于归零。采样点不是物理切频时刻。

归零上下文主要为 kworker，1672 请求来自 XRingCodec:proc。归零至恢复请求各段中位数 3.86–4.89 ms。旧慢轮 377/386 个归零间隔已提前返回，旧快轮仅 5/16，快轮归零样本少。慢轮主要不是 ASL 断供。不能从请求推断硬件休眠，VENC 上下电、时钟、工作队列事件均被 Perfetto 标记 unavailable，未改生产调度。

采样时 Thermal Status 0、shell-thermal 35°C。接入 AC，android.power 电池净电流范围 -8 至 25 mA，energy_data 条数为 0，无法报告整机或编码功率。未把充电电流或功耗模型常数当作实际负载。
### 玄戒 AVC 厂商参数与延迟（42、43 轮）

隔离用户 11，原生 MediaCodec Block Model 直接转码同源 HEVC 4K120 → AVC High，40M CBR、深度 2、每轮 1800 帧。归零比例为 5.5 秒 Perfetto 内出现至少一次 ddr_vote_dev_min_ch12 归零的相邻出帧间隔占比，不表示物理 DDR 降频率。

|按测试顺序|fps|归零间隔 / 总间隔|
|---|---:|---:|
|默认 latency=1|80.80|325/429|
|latency=0|83.01|276/453|
|vendor.x.venc.priority.value=1|138.24|55/759|
|同项 0|121.51|148/661|
|vendor.x.venc.no-reorder.value=1|121.29|142/659|
|vendor.xiaomi-hyperos.codec.boost.value=1|128.29|101/695|
|latency=0|131.41|102/721|
|默认|116.68|131/636|

优先级 1 在首次筛查中看似有效。用 compare-encoder-parameters.sh 所列顺序交替复测，默认三轮 124.96 / 114.52 / 140.53 fps，平均 126.67，归零 268/2075（12.92%）。优先级 1 三轮 114.58 / 127.09 / 127.47 fps，平均 123.05，归零 318/2025（15.70%）。最后 latency=0 为 130.74 fps，96/719。七轮编码器输出均回显 latency=0，厂商优先级在输入端回显。参考 [Android MediaFormat](https://developer.android.com/reference/android/media/MediaFormat#KEY_LATENCY)，编码使用 latency，low-latency 用于解码。没有稳定收益，未把试验参数写入生产驱动。

15 轮均 1800 帧，pending=ids=0。ffprobe 核对 BT.709、分辨率与 PTS，最大误差为零。14 轮编码包哈希一致，仅 no-reorder 不同。对两种输出回解至 320×180，抽检前 8 帧、每 29 帧及循环尾帧，Y/U/V 最低 PSNR 均超过 50 dB。

### 正式配置回归（44 轮）

同一 release31 未改驱动。隔离用户 11 原生参数试验结束后重建 KDE，随后再重启两次（Plasma PID 32384、3660、7135）。未重启整机。保留同一 Konsole 和编码桥，ASL 控制页前台。系统 FFmpeg 每轮 7200 帧，最低 5 秒按进度估算，CPU 单核 100%。

|KDE|fps|最低 5 秒|FFmpeg CPU / RSS 峰值 MiB|ASL x11 / Codec2 CPU|直出|采样归零间隔|
|---|---:|---:|---:|---:|---:|---:|
|冷启|122.37|111.97|22.39% / 193.88|57.73% / 75.72%|7160|245/1287|
|重启一|81.71|76.94|23.88% / 194.14|37.95% / 87.01%|7162|731/879|
|重启二|80.51|76.97|22.14% / 194.04|38.08% / 89.13%|7160|714/892|

两次重启采样合计 1445 个归零间隔，1384 个在上一帧完成前下一帧 queue 已返回。未证明重启是直接原因。三份 TS 均与此前逐帧核过画面和 PTS 的参考文件 SHA256 一致。每轮 returned=7200、held=0。均未通过最低 5 秒 120 fps。

### 玄戒工作线程与 Android 前台调度组（45 轮）

隔离用户 11，同一 release31、同一桥。启动 KDE 后两次结束再重开，Plasma PID 13231、16228、19108。每轮系统 FFmpeg HEVC → AVC 4K120 40M，7200 帧。控制页前台 → KDE 前台 → 控制页前台，各采 Perfetto 5.5 秒。最低 5 秒由进度估算，CPU 按单核 100%。

|条件|平均 / 最低 5 秒 fps|FFmpeg CPU / 峰值 RSS MiB|ASL x11 / Codec2 CPU|原缓冲帧|三段 Codec2 完成间隔 ms|
|---|---:|---:|---:|---:|---|
|冷启|80.09 / 65.14|22.68% / 192.64|36.90% / 88.35%|7160|12.37 / 12.19 / 12.36|
|重启一|112.42 / 103.77|22.97% / 192.54|52.20% / 76.12%|7173|9.49 / 8.82 / 9.02|
|重启二|81.39 / 76.15|21.56% / 191.88|35.72% / 85.96%|7162|12.44 / 12.39 / 12.63|

三轮输出 TS SHA256 均与已逐帧校验像素、PTS 和尾帧的参考一致，均 returned=7200、held=0。没有稳定达到 120 fps。

控制页前台时 FFmpeg 为 top-app、ASL-encode 为 foreground，KDE 前台两者交换。玄戒 XRingCodec:proc 一直为 foreground、nice -16。切换没有重现跨轮差距。codec2-timing.py 按 TID 重建 sched_switch 运行片段，与通道 12 归零窗口求交。历史 on34 / ffon35 最忙工作线程分别 6.90 / 1.11 ms CPU 每帧，唤醒至上 CPU 累计 0.077 / 0.047 ms 每帧。DmaFreeInner 含嵌套解除映射约 0.116 / 0.080 ms。归零期间该线程占用 CPU 的时间比例分别为 95.1% / 18.4%，不代表硬件活跃时间。

本批三轮 Codec2 服务进程 stat 采样差值按总帧数折算，用户态约 1.91 / 1.76 / 1.89 ms，内核态约 8.87 / 5.00 / 8.43 ms，采样首尾不完整。第三轮 TID 19523 的 62 秒片段用户态增加 85 ticks，内核态增加 3158 ticks，内核态占 97.4%。确认额外 CPU 时间集中于厂商服务内核执行路径。Perfetto 未提供 ioctl、DMA 同步、IOMMU、SMMU 及 VENC 内部事件，不能确定具体内核函数或重启触发条件。未调整正式调度、系统权限或厂商服务。

### 玄戒输入缓冲分配顺序与 4K120 转码（2026-12-17，46–66 轮）

小米 M367FC，Android 隔离用户 11，系统 FFmpeg，原 HEVC Main 3840×2160 120 Hz 片段循环 20 次，玄戒 AVC High 40 Mb/s CBR，无 B 帧。KDE 启动后回到 ASL 控制页，每次确认 plasmashell PID 改变。冷启指重新启动完整 KDE 会话，未重启平板。此处测编码吞吐。最低 5 秒用约一秒一次的 FFmpeg progress 估算，含启动。CPU 按单核 100% 计，FFmpeg 用 benchmark 用户态加内核态除以墙钟时间，峰值为 maxrss。另两进程用 /proc/<pid>/stat 的计数差，Codec2 为整个服务。RSS 不含所有图形和共享内存。

|驱动 / Plasma PID|平均 / 最低 5 秒 fps|FFmpeg CPU / 峰值 RSS MiB|ASL x11 / Codec2 CPU|
|---|---:|---:|---:|
|原版 47 冷启 32685|82.09 / 79.76|22.16% / 192.08|38.23% / 87.40%|
|原版 47 重启一 4778|79.62 / 76.14|21.22% / 192.30|36.14% / 88.25%|
|原版 47 重启二 8127|78.12 / 50.58|23.58% / 189.07|34.17% / 86.57%|
|候选 59 冷启 19030|79.93 / 76.17|26.50% / 144.30|34.13% / 84.30%|
|候选 59 重启一 22225|77.68 / 74.53|20.77% / 143.91|33.71% / 89.31%|
|候选 59 重启二 25114|79.13 / 77.96|20.47% / 143.22|36.05% / 89.38%|

- 每轮 7200 帧，7160 帧原 AHB、40 帧达到租约上限后走转写，returned=7200、held=0。check-transcode.py 核对 6 份 TS 的 SHA-256 均为 b7c04d10abbdb0a2703b4638b8f36f846fa19b9801d6b51d7492e05bb6e2c56f。复用已全片回解的同字节参考，逐帧 Y/U/V PSNR 均达 30 dB，BT.709，PTS 误差不超过 1/90000 秒，含尾帧。这六轮没有各自重复回解。
- 三轮平均 79.94 → 78.91 fps，FFmpeg 峰值 RSS 平均 191.15 → 143.81 MiB。独立短测原版 / 候选 / 候选 / 原版约 78 / 89 / 94 / 92 fps，原版同一桌面复跑也有 92.80 fps。当前可复现收益是减少预分配和进程峰值内存，帧率与 CPU 暂无稳定提升。
- VA 候选把未使用的重建表面延后分配。每个解码上下文只给尚未公开的待收槽位预留一个备用 DMA-BUF，持锁逐次接收。发生转写时把它独占交给对应表面，其余槽下一次写入前重新绑定。已导出、上传、读回及使用写栅栏的私有缓冲保持独立。独立计数版转 720 帧，asl_nv12_allocate 成功数 18 → 5，输出 TS 相同。计数含整个进程的分配，不代表同时驻留的物理页数。
- 候选 seek 到 0.2 秒后的 NV12 / P010 各 30 帧与软解 framemd5 一致。强制全部回退转写时 4K NV12 360 帧、640×360 P010 60 帧全片匹配。软件源 hwupload 编码输出 60 帧。va_h264_cached_surface.c 预导出同一 FD，复用后先等待栅栏，再从 125bfadf525b4225 更新到 dbfa58156d75bbac，两版一致。候选仅在隔离环境通过 LIBVA_DRIVERS_PATH 加载，未替换正式 APK 的资产。

#### 约 5.8 ms 在哪一段

on34 与 ffon35 的最忙 XRingCodec:proc 每帧运行 6.898 / 1.107 ms，差 5.791 ms。按线程配对嵌套事件，DmaFreeInner 含解除映射占 0.115 / 0.080 ms，区间外 6.783 / 1.027 ms。差值中约 5.76 ms 在释放区间外。连续运行至少 2 ms 的片段贡献 5.701 / 0.012 ms，这一口径与释放区间重叠。调度片段包含用户态和内核态，结合前一轮线程 stat 只能判断以内核执行为主。候选 6 段跟踪中释放仅 0.110–0.115 ms，区间外 6.684–7.003 ms。

原生对照固定 8 个已解码 AHB，关闭解码器后向 c2.xring.avc.encoder 提交，深度 2。第 46 轮额外做一次 DMA_BUF_IOCTL_SYNC READ START/END 每帧约 9.6–10.0 微秒，Parcel 重新导入相同 ID 约 156–167 微秒。两者均未重现毫秒级差距。Parcel 导入不能保证触发设备重新映射。

为排除画面复杂度，62、64、66 轮使用同一个 HEVC 同步访问单元生成 8 个不同 ID 的 AHB。每槽连续编码 24 次，循环使用。下表为 66 轮每组 1080 帧。对相邻两次释放之间只有一次同线程正向 ddr_vote_dev_min_ch12 请求的区间，分开计算请求前后 CPU 和请求后到下次释放的墙钟时间。请求是软件事件，快轮只有部分帧发出新请求。

|分配顺序|fps|有效区间|请求前 / 后 CPU ms|请求后墙钟 ms|
|---|---:|---:|---:|---:|
|无额外分配|134.98|134|1.610 / 0.488|6.460|
|提前分配 4 个 system DMA-BUF，计时前释放|106.21|261|5.607 / 0.425|6.470|
|提前分配 16 个，计时前释放|71.84|369|7.478 / 0.409|6.395|
|解码池就绪后再分配 10 个 AHB 并持有|136.67|78|1.636 / 0.483|6.451|

- 相同画面、相同会话的 4 个预分配组，按下一输入 PTS 对齐，槽 0–4 的工作线程 CPU 为 1.09–1.63 ms，槽 6、7 为 7.23 / 7.80 ms。9 次只读 CPU mmap 中位数分别约 26–27 和 145 / 233 微秒。四组所有槽只读同步中位数 0.70–2.05 微秒。映射测试不访问像素。早期分配后再释放仍会改变已建池的表现。62 轮同样 10 个 AHB，提前分配并在计时前释放 71.97 fps，延后分配并持有 136.62 fps。原动态 8 帧的 55 轮也重现约 72 / 122 fps。49 轮置换提交顺序后，长耗时仍跟随特定输入槽。
- 62、64 轮共六组各 1440 帧，66 轮四组各 1080 帧。每个长度组的输出包哈希相同，逐包 PTS、末帧、缩小抽样最低 Y/U/V PSNR 59.53 / 51.94 / 51.77 dB，pending=ids=0。纯编码控制组不能代表完整转码吞吐。
- 慢轮多出的时间集中在玄戒工作线程下一次请求前，且随输入缓冲的分配顺序变化。普通只读缓存同步和已观测到的解除映射不足以解释差值。设备未开放对应的设备端 map_sg、IOMMU、厂商 ioctl 或轮询栈，CPU mmap 只作相关指标。仍需厂商按同一 DMA-BUF 提供映射段数、映射耗时及 VENC 等待事件，才能区分映射和内部轮询。保留必要同步和安全回退，未按 mmap 时间强制转写。

复测入口在 dependencies/runtime/codec/tests/surface-encode。编译 BorrowEncode.java、SurfaceEncode.java 与 read-sync.c，测试端加载 /data/local/tmp/libasl_read_sync.so。原生参数为 BorrowEncode high 120 MODE 2 3 OUTPUT 0 120 1 blocks-idr，MODE 依次为 borrow、heap4、heap、late。check-prepared.py 传 --order blocks-idr --frames 1080，codec2-timing.py 传 --pool-order blocks-idr。真实转码按 check-transcode.py 和 minimum-progress.py 核验。

### 解码缓冲优先与 KDE 冷启动（2026-12-17，67–74 轮）

小米 M367FC 的 Android 隔离用户 11，沿用上节的 HEVC 4K120 → AVC High 40 Mb/s 转码。每轮 7200 帧，系统 /usr/bin/ffmpeg，VA 驱动用 LIBVA_DRIVERS_PATH 隔离加载。每次冷启都退出旧桌面再启动 Plasma，未重启 Android，ASL 图形服务 PID 10034 和 Codec2 服务 PID 1693 不变。Plasma 启动后返回 ASL 控制页，桌面在后台。表中为离线转码吞吐，最低 5 秒是包含启动的 FFmpeg progress 近似值。CPU 和 RSS 口径同上节，宿主和 Codec2 为转码区间整个进程的采样峰值，不能相加当作独占内存。

|分配顺序 / Plasma PID|平均 / 最低 5 秒 fps|FFmpeg CPU / 峰值 MiB|ASL :x11 CPU / 峰值 MiB|Codec2 CPU / 峰值 MiB|原 AHB / 转写|
|---|---:|---:|---:|---:|---:|
|桌面先开，68 / 5658|81.87 / 77.35|23.06% / 147.15|38.22% / 953.3|87.58% / 18.0|7160 / 40|
|桌面先开，59 / 8570|80.17 / 77.14|24.09% / 145.43|35.38% / 978.8|85.77% / 17.9|7160 / 40|
|桌面先开，68 / 11770|81.34 / 76.97|21.94% / 144.93|37.43% / 1081.8|88.45% / 17.9|7163 / 37|
|桌面先开，59 / 14485|80.38 / 71.37|22.55% / 145.15|37.40% / 1029.6|88.44% / 17.8|7160 / 40|
|桌面先开，68 / 17300|82.19 / 78.94|22.48% / 145.25|38.34% / 1054.8|88.29% / 17.9|7160 / 40|
|先转码再开桌面，68 / 21458|148.54 / 140.16|24.19% / 145.88|69.14% / 1105.2|68.15% / 18.0|7160 / 40|
|同桌面重开 FFmpeg，68 / 21458|148.96 / 146.37|24.75% / 145.68|73.71% / 1075.2|69.60% / 19.4|7167 / 33|
|先转码再开桌面，68 / 24487|148.83 / 141.55|24.33% / 145.68|69.50% / 1129.5|68.18% / 17.9|7162 / 38|
|启动时临时预留，68 / 4893|138.82 / 130.76|23.78% / 148.08|65.33% / 1246.4|71.74% / 17.6|7162 / 38|
|启动时临时预留，68 / 7299|144.36 / 103.15|27.27% / 144.36|70.20% / 1271.1|68.18% / 17.9|7160 / 40|
|启动时临时预留，68 / 9509|97.76 / 55.97|26.01% / 142.54|47.76% / 1296.1|80.84% / 17.9|7160 / 40|

**结论**　同样的完整转码有能力超过 135 fps。桌面先开时，59 版两轮均值 80.28 fps，68 版三轮均值 81.80 fps，差约 1.9%，样本不足以认定稳定提升。先让 FFmpeg 建好解码池，约 15 秒后再启动 KDE，两轮和一次同桌面重开都超过 148 fps，最低 5 秒超过 140 fps。重新按普通顺序冷启桌面仍可掉回 80 fps，默认使用方式暂不通过持续 120 fps 验收。

- 通用 VA 改动沿用 59 版每个解码上下文的共享备用槽。缺少备用 DMA-BUF 且允许阻塞时，先用现有 VDEC_PEEK 确认有实际输出，宿主保留原输出，后续按 token 接收。67 轮诊断记录首个 token 为 2，已提交 7 包，此时才准备备用槽。此顺序仅保证首个可用输出先于备用分配，不能保证 Android 一次分配完整池。轮询、预导出私有缓冲和栅栏路径保持原行为，未给所有帧增加一次等待。改动在 VA 源码和隔离版验证，未覆盖正式 APK。
- 67 轮同一 Plasma 交叉短测 1080 帧，59 / 诊断 / 诊断 / 59 版约 76 / 138 / 131 / 141 fps。旧版复跑同样能快，故单看短测无法归因。
- 68 轮 Perfetto 的编码完成平均间隔 11.92–12.56 ms。70 轮两次先转码，启动桌面前约 6.85 ms，启动后约 6.72 ms。最忙 XRingCodec:proc 在 DmaFreeInner 内的每帧 CPU 从约 0.11 降至 0.08 ms，区间外从 6.07–6.71 降至约 1.00–1.09 ms。现象与建池时机有关，无法用持续的桌面负载或缓冲归还解释全部差距。
- 71 轮在隔离版对每个原缓冲 inode 做 9 次只读 mmap / munmap，不读取像素。按编码 PTS 对齐相邻释放间隔中唯一的完成事件及下一输入，跳过缺帧、转写和无匹配记录。快轮 14 个 inode 的 mmap 中位数 31.97–76.13 微秒，对应工作线程 CPU 均值 0.88–1.11 ms。再次正常重启 KDE 后两轮约 82 / 79 fps，同池个别槽低至 0.81 ms，其他槽达到 8–10 ms，最大映射中位数超过 570 微秒。CPU 映射时间与工作线程耗时并非一一对应，不能据此认定设备端 IOMMU 是根因或强制复制。
- 72 轮在 KDE 启动前通过 /dev/dma_heap/system 临时持有 0 / 8 / 16 / 0 个 3840×2160 NV12 等大缓冲，Plasma 出现约 5 秒后退出辅助进程，再启动 FFmpeg。每次重建桌面，1440 帧短测依次约 77 / 109 / 144 / 107 fps。73 轮固定 16 个，约 189.84 MiB 额外启动内存，在 FFmpeg 计时前释放。三轮最低 5 秒只有一次通过，临时占位不能保证解码器取回同一批内存。只保留隔离测试，不默认预留，也不为提速自动关闭用户桌面。
- 11 轮长测共 79200 帧。每轮 returned=7200、held=0、转写数与 staged 一致，所有 TS 与上节 7200 帧参考 SHA-256 相同。对照一份新输出逐帧回解，BT.709，40.015 Mb/s，PTS 相对首包最大误差 0，含尾帧。Y/U/V 平均 PSNR 43.80 / 42.01 / 40.46 dB，最低整帧 41.31 dB，所有帧各通道均 ≥30 dB。另测 0.2 秒 seek 后 NV12 / P010 各 30 帧，强制转写 360 / 60 帧，均与软件解码 framemd5 一致。hwupload 输出 60 帧，H.264 预导出的同一 FD 等待写栅栏后可读到新图像。
- 多轮重启后，:x11 转码采样峰值从 953.3 到 1296.1 MiB。最后一轮结束后 ps RSS 为 1307632 KiB，退出 KDE 约 6 秒后为 1105204 KiB。同期 dumpsys meminfo 的 PSS 从 365432 到 332293 KiB，Graphics 从 262388 到 230332 KiB。统计口径不同，暂不能判断是否泄漏。下一步在不启动编解码器的情况下对照桌面启停的 PSS、共享映射与 GPU 分配。
- 复现工具位于 dependencies/runtime/codec/tests/surface-encode。在隔离的 codec 源码副本内用 patch -p1 应用 va-input-map.patch 后重编，单次 FFmpeg 4K120 无 B 帧的 stderr 搭配 codec2-timing.py TRACE --input-map LOG。heap-order.c 用 cc 编译，隔离环境可用内存超过 2000000 KiB 时运行 heap-order 16 RELEASE_MARKER，等待 held 后启动桌面。创建该轮独有的空标记文件并等辅助进程成功退出后再跑转码。超时或失败时进程退出释放文件描述符。74 轮用 -Wall -Wextra -Werror 编译，验证越界数量、已有标记拒绝与正常释放。性能数据来自原型，未在正式桌面启动时加载探针或预留工具。

### KDE 会话回收与 FFmpeg 启动顺序（2026-12-17，75–77 轮）

小米 M367FC，Android 隔离用户 11。先不启动编解码器，保留一个融合模式 Konsole，按「打开桌面 → 返回控制页 → 结束桌面会话」循环六次。每次确认新 plasmashell PID，退出后等待约 8 秒再读 dumpsys meminfo。76、77 轮使用同一隔离探针，在 :x11 进程内每 2.5 秒读自己的 fdinfo 和 maps。下表每项按第 1 至第 6 次退出排序，单位 KiB。

|退出后的指标|修复前，PID 23602|生命周期修复后，PID 6338|
|---|---|---|
|遗留 startplasma-wayland 与 plasma_session 对数|1 / 2 / 3 / 4 / 5 / 6|0 / 0 / 0 / 0 / 0 / 0|
|加载的合成器 .so 副本，含 Konsole|2 / 3 / 4 / 5 / 6 / 7|2 / 3 / 2 / 3 / 4 / 3|
|APK 映射 RSS|67216 / 91208 / 115264 / 139256 / 163248 / 187304|67104 / 91096 / 67168 / 91160 / 115152 / 91224|
|整个图形进程 PSS|359672 / 358999 / 365098 / 363160 / 370571 / 368851|343453 / 346603 / 348075 / 347320 / 353069 / 347995|
|Graphics|228748 / 228788 / 228828 / 228868 / 228908 / 228948|229856 / 229896 / 229936 / 229976 / 230016 / 230056|
|可读 FD|217 / 217 / 217 / 221 / 221 / 221|219 / 219 / 219 / 219 / 219 / 219|

- 两组每次退出均回到本组初始的 7 个可见 DMA-BUF，按 inode 去重合计 177840 KiB，集合指纹不变。Mali 设备 FD 为 2，sync_file 为 7。采样排除遍历过程中已经关闭或无法读取的 FD。此口径不能覆盖内核内部的所有 GPU 分配。Graphics 每轮仍有约 40 KiB 增量。
- 旧会话中曾同时看到 46 对休眠进程。76 轮重新启动 ASL 后独立复现，6 对残留进程在随后转码的 86 个采样点之间各自 utime、stime 合计增量均为 0 tick。RSS 包含共享文件，不能把各进程的 RSS 相加当作实际内存占用。
- 桌面启动脚本去掉多余子 shell，启动器只给桌面任务创建独立进程组。显式退出时终止这个组，保留融合应用与单纯断开显示的后台任务。六轮中 Konsole PID 6711 未变。
- 合成器停止通过每个会话的 eventfd 唤醒。后台等待原生线程及 SurfaceControl 回调结束后解除 JNI 对桥接类的全局引用，类加载器可随 ART 回收。未在正式路径强制 GC。修复前 APK 映射从启动前的 42584 增至 187304 KiB，映射增长大于 PSS 增量。修复后可观测到回落，未要求每次退出立即卸载。

#### 同一驱动的启动顺序对照

固定系统 /usr/bin/ffmpeg 和 68 轮 VA 候选驱动（SHA-256 前缀 802e5cc5）。每轮 HEVC 3840×2160、120 fps、360 帧，循环 20 次，输出 7200 帧 H.264 High、无 B 帧、40 Mb/s。表中最低 5 秒由 FFmpeg 每秒 progress 的累计帧数和 fps 估算，包含启动阶段。CPU 100% 代表一个逻辑核。FFmpeg 取 benchmark，宿主和 Codec2 取编码线程存在期间 /proc 计数差及采样 RSS 峰值。内核毫秒数是整个 Codec2 服务的 stime 增量折算，包含编解码，不能当作 VPU 执行时间。

|顺序及 Plasma PID|平均 / 最低 5 秒 fps|FFmpeg CPU / 峰值 MiB|:x11 CPU / 峰值 MiB|Codec2 CPU / 峰值 MiB|Codec2 内核 ms/帧约值|直出 / 转写|
|---|---:|---:|---:|---:|---:|---:|
|旧版 6 对残留，926|83.68 / 78.34|15.51% / 146.25|36.85% / 624.0|81.93% / 18.0|8.26|7160 / 40|
|清理后先开桌面，14969|80.27 / 78.56|20.72% / 145.04|38.39% / 506.1|86.50% / 18.0|8.82|7160 / 40|
|同桌面重开 FFmpeg，14969|113.72 / 99.30|23.92% / 145.17|50.67% / 499.4|77.56% / 19.1|5.09|7160 / 40|
|FFmpeg 进程先起，桌面就绪后读源，23377|82.43 / 79.57|21.46% / 144.43|40.14% / 530.3|86.67% / 17.8|8.58|7161 / 39|
|先转码 15 秒再启动桌面，30820|121.98 / 111.55|19.96% / 144.47|54.39% / 579.7|71.18% / 17.7|4.21|7164 / 36|
|同桌面重开 FFmpeg，30820|138.93 / 131.73|23.08% / 144.36|63.55% / 547.7|69.10% / 19.0|3.22|7160 / 40|
|重启桌面，6160，停留约 100 秒再转码|83.77 / 76.96|27.54% / 143.96|39.13% / 575.3|86.95% / 17.8|8.33|7162 / 38|

- 通过 FFmpeg 自带的 -progress FIFO 延后打开输入。PID 22609 在 Plasma PID 23377 前出现，约 12 秒后才观察到该轮 Codec2 编码线程和新的 HEVC 解码日志。等待时间不计入转码吞吐。只提前创建 FFmpeg 进程未带来加速。最后一次重启后测试控制进程中断，保留已启动的桌面与终端，恢复后才放行 FFmpeg，单独标注该轮。
- 提前开始转码的第 2–14、16–24、30 秒至结束分别为 122.04、126.21、121.07 fps。未观察到 Plasma 上线立即使正在运行的转码减半。同一会话重开 FFmpeg 可快可慢，进程启动先后不足以预测表现。慢轮仍集中在 Codec2 服务内核 CPU 时间增加，不能据此认定具体是 IOMMU、缓存同步、VPU 调频或 FFmpeg 自身缺陷。
- 以上 7 份 TS 两两与参考输出逐字节比较一致，SHA-256 为 b7c04d10abbdb0a2703b4638b8f36f846fa19b9801d6b51d7492e05bb6e2c56f。每轮 AHB 归还 7200、held=0，转写数与 staged 一致。重新回解 A77a，BT.709，40.015 Mb/s，相对首包最大 PTS 误差 0，含尾帧。全 7200 帧逐通道 PSNR 均 ≥30 dB，Y/U/V 平均 43.80 / 42.01 / 40.46 dB，最低整帧 41.31 dB。

#### Vulkan 资源清理复验（81 轮）

补齐透明混合管线在正常退出时的图像视图、帧缓冲、渲染通道、管线及共享对象销毁。使用同一设备、PID 11455、同一融合 Konsole PID 11960，先空载重启六次，六次都记录了透明混合初始化。退出后各轮 GL mtrack 均为 50872 KiB，EGL mtrack 均为 177840 KiB，Graphics 均为 228712 KiB。前一组的每轮 40 KiB 增长消失。各轮可读 FD 219、Mali 设备 2、同步栅栏 7、DMA-BUF 7，未见旧 Plasma 会话。PSS 依次为 360857、359391、363131、367455、360253、365027 KiB。APK 映射 RSS 第四次退出为 138660 KiB，第五次降至 90676 KiB，第六次为 114796 KiB。内存仍有波动，初次启动后的常驻开销和延迟回收应单独计算。

同一候选驱动再次长测，三轮均为相同的 7160 帧直出、40 帧转写，直出率 99.44%。每轮 AHB 归还 7200，held=0。三个文件的 SHA-256 均与上面逐帧校验过的 TS 相同。

|最终顺序及 Plasma PID|平均 / 最低 5 秒 fps|FFmpeg CPU / 峰值 MiB|:x11 CPU / 峰值 MiB|Codec2 CPU / 峰值 MiB|Codec2 内核 ms/帧约值|
|---|---:|---:|---:|---:|---:|
|先开桌面，19411|86.63 / 83.36|22.82% / 147.07|45.80% / 549.4|87.82% / 17.7|8.08|
|转码 15 秒后启动桌面，23038|149.41 / 142.49|23.94% / 147.16|71.59% / 613.5|67.38% / 17.8|2.70|
|同桌面重新启动 FFmpeg，23038|151.15 / 141.77|25.37% / 145.73|76.00% / 540.4|67.74% / 19.1|2.63|

提前转码的第 2–14、16–24、30 秒至结束分别为 145.60、153.70、150.17 fps。慢轮的宿主 RSS 峰值低于提前转码的快轮，清理后仍能复现 86.63 fps。旧会话资源残留已经独立修复，未证实它是持续慢帧的主因。启动顺序对本机影响显著，尚未实现每次均稳定 120 fps。没有强制改变用户启动顺序、预占内存或修改 FFmpeg。后续应追踪相同输入缓冲对应的厂商服务映射与提交耗时。

断开显示后回到 Android 桌面，从 ASL 重新打开，KWin 22678、Plasma 23038、融合 Konsole 11960 和 :x11 11455 均未变化。选择结束桌面会话后，前两者退出，后两者继续运行。Graphics 仍为 228712 KiB。转码并断开、重接后第一次退出观察到 228 个可读 FD，追加三轮 360 帧独立转码，各轮退出约 6 秒均为 224 个。相比未运行编解码器时多 2 个 memfd 和 3 个未分类 FD，未逐轮增加，具体归属未验证。三轮均释放 360 个租约，held=0，DMA-BUF、Mali 与同步栅栏仍为 7、2、7。

首次安装和覆盖升级沿用 installWindowComponents。隔离用户覆盖安装后实读 /opt/asl-x11/session 与 desktop-session 的 SHA-256 与源码一致。普通 Release 编译通过，包内已剥离调试符号的合成库与 81 轮隔离版一致（SHA-256 前缀 3f5e075b），包含 nativeFinish，未包含测试 Provider。未重新执行空白环境初始化。原生最终回收仍依赖系统交付事务回调和释放栅栏，设备永久不响应时，后台回收线程可能等待，不能提前卸载仍可能被调用的库。

### 玄戒 4K120 的输入 DMA-BUF 与 Codec2 内核时间（2026-12-17，84–93 轮）

**KDE 先启动仍未稳定通过 120 fps。** 三组各重建两次 Plasma，共 9 轮 7200 帧转码。先开桌面时最低 5 秒约 83.43–97.36 fps。先建解码池再开桌面及在该桌面重开 FFmpeg 时，六轮最低 5 秒均超过 140 fps。混合快慢缓冲时，耗时与同一输入的映射特征有关。没有证据支持按固定等待时间、进程名或 CPU 映射时间强制走其他路径。

小米 M367FC，Android 用户 11，mem81 隔离包，ASL 图形进程 PID 3856，Codec2 服务 PID 1693。保留融合 Konsole，KDE 启动后回到 ASL 控制页。A 为先开 KDE，P 为 FFmpeg 先启动，约 15 秒后开始启动 KDE，R 为保持 P 的桌面重开 FFmpeg。85 用 68 版 VA，87 增加输入 inode 和整块只读 mmap 计时，90 再加单页对照。系统 FFmpeg 使用同一 360 帧 HEVC 3840×2160 120 Hz 样本循环 20 次，转 AVC High 40 Mb/s、无 B 帧、GOP 120。下表是离线吞吐，最低 5 秒由 progress 估算，含启动。CPU 按单核 100%，FFmpeg 取 benchmark，另两列是编码线程存活期间的进程 CPU 和采样峰值 RSS。各进程 RSS 有共享页。

|轮次 / Plasma PID|平均 / 最低 5 秒 fps|FFmpeg CPU / MiB|ASL :x11 CPU / MiB|Codec2 CPU / MiB|原 AHB / 转写|
|---|---:|---:|---:|---:|---:|
|A85a / 5858|87.45 / 83.43|22.45% / 144.87|45.05% / 464.6|87.91% / 17.8|7196 / 4|
|P85d / 9415|149.18 / 142.96|23.93% / 145.07|71.02% / 534.1|67.22% / 17.7|7161 / 39|
|R85e / 9415|150.17 / 143.37|24.72% / 145.64|73.31% / 471.6|68.23% / 19.1|7162 / 38|
|A87a / 12777|88.77 / 85.18|23.64% / 145.48|46.58% / 497.7|87.51% / 18.0|7174 / 26|
|P87d / 16169|149.57 / 142.34|23.96% / 145.34|71.88% / 540.5|66.92% / 17.9|7161 / 39|
|R87e / 16169|148.21 / 141.95|25.77% / 145.59|73.13% / 501.1|68.62% / 18.9|7160 / 40|
|A90a / 31670|103.21 / 97.36|15.91% / 149.64|47.72% / 503.9|77.60% / 17.6|7165 / 35|
|P90d / 5066|161.48 / 153.13|18.40% / 146.20|56.81% / 567.3|54.98% / 17.6|7160 / 40|
|R90e / 5066|156.85 / 151.17|18.67% / 146.34|72.21% / 494.3|62.36% / 18.8|7160 / 40|

#### 拆分此前每帧多出的约 5.45 ms

81 轮未取整的服务内核 CPU 差值约 5.46 ms/帧。旧脚本只筛 encoder、decoder 等名字，漏掉同名 XRingCodec:proc。新测按 TID 和启动时刻区分这些线程，按 AVC 完成数与 DmaFreeInner 数量核对主工作线程。将 /proc/uptime 与 Perfetto 时钟快照对齐，用跟踪区间内首末两次 stat 的 stime 差值除以对应的完成帧数。实测 CLK_TCK=100。进程和线程分别采样，端点可能差一帧。服务与线程数据有包含关系。释放区间为 sched_switch 统计的用户态与内核态合计。所有时间均为每帧 ms，取转码中约 5.5 秒的跟踪，不能等同于单个 ioctl 墙钟耗时。

|轮次|编码线程 TID / 样本完成数|服务内核|主工作线程内核|其余四条同名线程内核之和|主线程释放区间 CPU|释放区间外 CPU|
|---|---:|---:|---:|---:|---:|---:|
|A85a|6320 / 325|8.252|5.477|1.446|0.120|5.727|
|R85e|10556 / 735|2.680|0.762|0.789|0.075|0.912|
|A87a|13227 / 439|8.242|5.330|1.367|0.119|5.463|
|R87e|17112 / 714|2.867|0.882|0.784|0.080|1.028|
|A90a|32163 / 488|6.352|4.201|1.066|0.107|4.293|
|R90e|6339 / 735|2.476|0.748|0.680|0.070|0.870|

85 轮服务差 5.572，其中编码主工作线程差 4.715，其余四条同名线程合计差 0.657。87 轮分别差 5.375、4.448、0.583。六个主工作线程采样区间的次缺页增量都为 0。释放含可见的 IOVA 解除映射，两组释放 CPU 差只有 0.045 / 0.039。A85a 的 468 个完成间隔中仅 9 个缺少已排队的下一帧，扣除空档仍需 11.447 ms。只取恰有一次正向 DDR ch12 请求的周期，A85a / R85e 各有 365 / 12 个，请求前 CPU 5.968 / 1.301，请求后到下一释放墙钟 5.813 / 5.887。快轮很少重新请求频率，不能把这个子集外推为全片硬件执行时间。

#### 同一帧的输入缓冲与映射

按 VA 编码输入 PTS 关联 DMA-BUF inode、Codec2 queue 和 onWorkDone。仅对这个无 B 帧样本，用相邻完成事件匹配释放之间的工作时间。跳过不连续 PTS 和归属不明确的周期。87 轮只测整块只读映射。89、90 轮每个新 inode 再交替映射首尾各一页，重复 15 对，记录线程 CPU 中位数，不读像素。Android 通用内核的 [system_heap_mmap 实现](https://android.googlesource.com/kernel/common/+/refs/heads/android-mainline/drivers/dma-buf/heaps/system_heap.c#293) 会沿散列表定位偏移，这给出了同尺寸首尾对照的依据。该源码只作参考，未验证平板内核实现与它完全相同。

- A90a 相同解码池的 14 个 inode 中，首尾映射耗时比（尾 / 首）低于 2 的 4 块，146 个匹配周期，工作线程平均 0.866 ms。其余 10 块有 411 个匹配周期，平均 5.50 ms。2 是本轮事后分组值，不作为驱动阈值。两组都在相同分辨率和码流下复用。P90d、R90e 各 14 块，全部在 1.13–1.21，工作线程平均 0.831 / 0.866 ms。
- A90a 取前后帧均有输入记录的 555 个周期，映射比与工作线程 CPU 的 Pearson r 在前一帧、当前帧、后一帧分别为 −0.158、0.785、−0.095。89 轮四次有快慢差异的样本，当前帧 r 为 0.635–0.935，错一帧后绝对值不超过 0.269。P90d、R90e 缓冲间差别很小，当前帧 r 也只有 0.015、0.041。重复使用同一 inode 的周期不独立，本对照只验证时间对齐和关联性。
- 重放第 66 轮原生同图对照。固定每块 AHB 连续交 24 次，剔除带周期关键帧的块，只看第 3–23 次。无预分配、提前占 4 块、提前占 16 块、解码池建好后再占 10 块的工作线程 CPU 分别为 1.443、3.514、7.700、1.326 ms。慢耗时在重复提交时持续。十份历史跟踪的 3780 个重复区间各见一次嵌套解除映射，事件不带 inode，不能判定解除的是哪块缓冲。
- 缓冲在建池时取得的内存分布及后续设备映射是重点嫌疑。试采的 iommu/map、dma_map_sg、DMA-BUF attachment、raw_syscalls 和 VENC 命令事件不可用，mm_page_alloc 也未能启用。未获得厂商 IOVA 映射函数栈、实际散列表长度或设备映射次数。只读 CPU mmap 本身只在诊断时为每块缓冲测一组，与持续内核时间分开。下一步需要能提供按缓冲标识记录 map、同步和提交耗时的厂商跟踪，再判断能否安全保留映射。

#### 隔离改动及结果

- 88 轮只在固定样本上把解码输入容量改为 1 MiB，编码输出及越界检查不变。新开 KDE 后按 1 / 8 / 1 MiB 连续重开 FFmpeg，1440 帧分别 96.83 / 121.78 / 152.91 fps。再次重建 KDE 用 8 MiB 为 91.12 fps。容量变化和复跑顺序混杂，未读到 Codec2 内部分配的实际容量，缩小输入也有大包失败风险，保留 8 MiB。
- 89 轮沿用 8 MiB，立即首跑 / 同桌面复跑 84.84 / 96.03 fps。重新启动桌面并多等 37 秒后首跑 / 复跑 117.07 / 142.96 fps，延后首跑最低 5 秒仍约 111.16 fps。未向正式路径加入延时、预占内存、丢弃缓冲或强制转写。
- 91 轮对各自产物做逐字节比较，9 份长片完全相同，8 份短片完全相同。各回解一份，7200 / 1440 帧，BT.709，码率 40.015 / 40.036 Mb/s，相对首帧 PTS 最大误差均为 0，逐帧 Y、U、V 全部达到 30 dB，平均 PSNR 42.733 / 42.736 dB，包含末帧。17 轮共 76320 帧，每轮 returned 等于帧数、held=0，转写与 staged 计数相符。测试前后宿主探针均见 7 个唯一 DMA-BUF、177840 KiB、2 个 Mali FD、7 个同步栅栏，可读 FD 总数 216 → 232，未据此判定所有 FD 已回到基线。按摘要清理 17 份测试 TS，释放 3261633056 字节。已恢复测试前 v0.1.16 并核对 APK 摘要，切回用户 0。

复测工具位于 dependencies/runtime/codec/tests/surface-encode。仅对隔离 VA 应用 va-input-map.patch，保留单次转码的 qa-in、qa-map、qa-page 行。codec-sched.sh 现在同时采样服务与同名工作线程，配合 codec2-sched.pbtxt 使用。将同一份日志同时传给 --task-stat 和 --service-stat，并传 --service-pid 及设备 getconf CLK_TCK 的值。用 codec2-timing.py TRACE --input-map MAPS 分析真实流，原生同图对照用 --pool-order blocks-idr --block-reuse。首尾映射和额外输出均只用于隔离探针，正式包未加逐帧开销。

### KDE 先启动时的缓冲分配顺序（2026-12-17，94–99 轮）

小米 M367FC 隔离用户 11，使用第 90 轮相同的 HEVC 4K120 片源、系统 FFmpeg、AVC High 40 Mb/s 参数和诊断采样。每次结束旧 KDE 会话，启动新的 Plasma，回到控制页再开始转码，每轮 7200 帧。CPU 按单核 100%，内存为各进程峰值 RSS（MiB），FFmpeg 取 benchmark，其他进程按秒采样。最低 5 秒含启动，由 progress 估算。映射分组按同一 inode 末页与首页的单页映射 CPU 中位数之比，低于 2 只作为本机统计分组。只统计跟踪窗口内能匹配到输入的缓冲。

|轮次 / Plasma PID|条件|平均 / 最低 5 秒 fps|FFmpeg CPU / MiB|ASL :x11 CPU / MiB|Codec2 CPU / MiB|低开销块 / 已匹配块|编码工作线程内核 ms/帧|
|---|---|---:|---:|---:|---:|---:|---:|
|A94a / 13946|不预留|87.79 / 73.38|24.10% / 147.12|46.52% / 462.8|88.02% / 17.7|0 / 11|5.166|
|A94b / 17009|配置后释放|111.08 / 69.99|18.06% / 144.07|50.88% / 495.1|72.01% / 18.0|9 / 14|2.860|
|A94c / 20375|配置后释放|127.43 / 119.76|16.76% / 146.29|56.86% / 518.5|70.72% / 17.6|10 / 14|2.222|
|A94d / 23431|不预留|104.15 / 95.37|16.08% / 145.33|47.24% / 578.0|77.99% / 18.0|1 / 14|3.913|
|A97a / 31573|配置后预分配提示|84.15 / 70.56|24.26% / 147.84|42.86% / 442.3|87.40% / 18.0|1 / 16|5.881|
|A97b / 4182|配置后预分配提示|80.81 / 72.94|23.85% / 148.15|39.37% / 476.5|87.05% / 17.9|2 / 16|6.050|
|A97c / 8289|配置后预分配提示|89.52 / 85.51|24.35% / 147.71|45.47% / 501.3|86.48% / 17.9|5 / 15|5.150|

**预留和归还时机。** 在 KDE 启动前用 heap-order.c 临时持有 0、16、16、0 块 system DMA-BUF。在隔离 VA 的 asl_decoder_open 收到配置成功回包后通知辅助进程退出，确认退出后才提交第一包。16 块额外占用约 189.84 MiB，未计入表中三个进程的 RSS。辅助进程只向系统归还内存，不能指定下一个分配者，也未将这批 FD 传给解码器。

两轮预留在采样中各留下 184 个高开销周期。对应每周期工作线程 CPU 为 8.253 / 6.266 ms，低开销周期为 0.870 / 0.863 ms。零拷贝率相同仍有明显差别。预留改善了这次分配结果，但平均吞吐和低谷都不够稳定，且桌面启动会增加显著内存开销。

**原生对照。** BorrowEncode 在 4K120 同图 blocks-idr 测试中，先配置 MediaCodec，再在首次送包前额外分配 16 块同尺寸缓冲，8 块 AHB 准备完就解除压力。每组编码 1080 帧，仅计准备后的纯编码阶段。依次运行 sampled-base、sampled-configure、sampled-start，再反向运行。无提示 85.72 / 89.71 fps，configure 成功后且 start 前调用 ANativeWindow_tryAllocateBuffers 为 127.36 / 133.19，start 后为 105.54 / 112.85。六份编码包摘要一致，抽查 Y / U / V 最低 PSNR 为 59.53 / 51.94 / 51.77 dB，pending 均为 0。测试 JNI 需要链接 -landroid -lnativewindow -ldl。该对照在解码器配置后主动引入竞争，不能外推到已经启动的 KDE。


**完整转码。** 在隔离包应用 tests/surface-encode/decoder-preallocate.patch，不额外预留内存。三次 [ANativeWindow_tryAllocateBuffers](https://developer.android.com/ndk/reference/group/a-native-window#anativewindow_tryallocatebuffers) 调用分别耗时 57.56、45.76、37.35 ms，窗口格式 34。该提示不能选择物理页。即使排除启动前 5 秒，A97a–c 最低 5 秒仍只有 81.75、78.62、85.51 fps，A94a–d 对应 85.71、109.14、119.76、102.78 fps。慢组每周期工作线程 CPU 为 6.415–7.705 ms，快组为 0.772–0.891 ms。采样支持缓冲分配影响编码开销，无法由此拆出 IOMMU 映射和缓存维护各占多少。

**自动校验。** 七轮逐字节一致，输出 SHA-256 为 `b7c04d10abbdb0a2703b4638b8f36f846fa19b9801d6b51d7492e05bb6e2c56f`。对相同输出软件回解 7200 帧，3840×2160 BT.709，视频 40.015 Mb/s，按首帧归零后 PTS 与 n/120 最大偏差为 0。PSNR 平均 42.73 dB、最低 41.31 dB，各帧 Y/U/V 均通过 30 dB 检查。每轮原缓冲 7160、转写 40、归还 7200、未归还 0。A97 的图形进程 RSS 峰值逐轮上升，租约清零只能验证这批视频缓冲，不能排除其他图形资源滞留。

**结论。** 未通过每轮稳定 120 fps 的目标。保留隔离测试工具和补丁，不在正式版预占内存或默认请求提前分配。下一步应验证解码输出池能否直接复用已测得低开销的缓冲并满足格式、同步及所有权约束。

### 解码输出池生命周期（2026-12-17，第 100 轮）

隔离 app_process 运行 tests/surface-encode/DecoderPool.java，单个 PRIVATE ImageReader，三个 c2.xring.hevc.decoder 实例依次使用同一 Surface。每实例两次完整解码 360 帧 HEVC 4K120，排空到 EOS 后 flush 再从首个同步帧送包。每帧等获取栅栏、检查时间戳、记录 HardwareBuffer ID 并关闭引用。三次 flush 前后均保留 10/10，两次重建后均为 0/10。初版进程在输出后超时，补充资源关闭标志并显式退出测试进程后返回 0。

venc_server.cpp 的 VDEC_RESET 已使用 AMediaCodec_flush。保留消费者不足以让新解码器使用旧池，flush 也会保留慢块。这一轮仅验证生命周期，没有按映射成本选择块，也没有经过编码消费者。

### 慢块筛选（101–106，2026-12-17）

隔离测试 DecoderPool.java 和 read-sync.c（libpool101.so），同一 360 帧源，首尾各七次只读单页映射取线程 CPU 中位数，拒绝无效中位数。每段略过前 60 帧。KDE 启动后仅暂扣 4 块，池从 10 扩至 14，归还后仍保留全部 14 块。两组定向暂扣的高成本帧为 300→180→213、270→270→278（每段 300 帧），收益不稳定。

第 106 轮 Plasma 20298 使用标准 ImageWriter.queueInputImage 转移已等待获取栅栏且不再读取的慢块，第二个 ImageReader 核对 AHB ID 后释放。基线 60/300，定向转移 3 块后 0/300，再 flush 后 0/300，池回到 10 块。随后两次重建初始均为 0/300。单次有效样本，尚不能推断完整转码性能。正式宿主使用 NDK AImageReader，需要在编码及其他消费者全部归还后才能转移，不能混用 Java Image 与 AImage。

### 编码完成后筛选解码缓冲（107–109，2026-12-17）

隔离用户 11，每轮重启 Plasma 回到控制页。用原生 MediaCodec Block Model 跑玄戒 HEVC → AVC High，4K120、40 Mb/s、在途 6，360 帧循环 20 次。编码回调按 PTS 查找输入，核对 AHB ID 后移出高开销块。这里只测试单消费者，未经过 FFmpeg 和 VA。最低五秒按编码回调滑窗计算，CPU 单核 100%，内存 MiB。测试进程取 CPU 时间和 VmHWM，其他进程按秒读 stat 计算 CPU 和峰值 RSS。

|轮次|策略|平均 / 最低五秒 fps|测试 CPU / 内存|Codec2 CPU / 内存|:x11 CPU / 内存|移出块数|前120帧后慢块帧数|
|---|---|---:|---:|---:|---:|---:|---:|
|108a|只观察|97.33 / 95.4|48.27% / 136.1|98.08% / 17.6|1.53% / 385.3|0|4364|
|108b|集中|86.44 / 84.8|41.12% / 136.0|99.23% / 17.9|2.69% / 411.4|32|4901|
|108c|集中|151.87 / 150.6|82.91% / 136.5|95.55% / 18.0|1.74% / 438.1|28|0|
|108d|集中|92.99 / 91.0|44.39% / 136.7|97.55% / 17.4|2.56% / 463.0|32|4361|
|109b|分散|150.34 / 140.0|82.57% / 136.2|93.59% / 17.5|0.84% / 490.2|17|36|
|109c|分散|154.54 / 146.8|83.61% / 136.3|94.63% / 17.6|1.17% / 513.8|15|16|
|109d|分散|134.89 / 127.8|73.72% / 135.8|98.04% / 17.2|1.79% / 538.1|15|16|

108 只在前 120 帧移出最多 32 块。109 前 8 块连续移出，之后至少间隔 24 帧，最多 96 块。三轮均过线，未随机交叉，不能排除系统内存状态变化。:x11 RSS 峰值仍增加。七轮每轮 7200 帧，ids 和 pending 全部为零。check-prepared.py --period 360 校验每包 PTS 误差小于 0.1 ms，编码包摘要一致，按摘要去重回解，缩小抽样 Y/U/V 最低 PSNR 58.90/50.55/51.45 dB。编译 BorrowEncode、SurfaceEncode、DecoderPool 和 read-sync.c，运行 BorrowEncode high 120 screen 6 20 OUTPUT 0 120 1，observe 仅观察。

### 分散换块经系统 FFmpeg 和 VA 桥验收（110–112，2026-12-17）

隔离包使用 tests/surface-encode/decoder-retirement.patch，KDE 每轮重启，Plasma PID 18639、22381、25152。与 97 相同的 map89 诊断 VA 和 7200 帧 4K120 码流，系统 /usr/bin/ffmpeg。宿主 UHD NV12 改用 Java ImageReader，先等 acquire fence，VA 释放时撤销注册并等编码读锁退出，再对已发生借用的会话分散移出慢块。只验证单路转码，不保证未登记的外部消费者。CPU 单核 100%，内存峰值 RSS MiB，最低五秒来自 progress 估算。

|轮次|平均 / 最低五秒 fps|略过20秒后最低五秒|FFmpeg CPU / 内存|ASL :x11 CPU / 内存|Codec2 CPU / 内存|移出|低成本块 / 匹配块|
|---|---|---:|---:|---:|---:|---:|---:|
|110a|87.45 / 77.56|85.55|26.05% / 152.88|46.93% / 350.8|88.05% / 17.7|96|1 / 110|
|110b|134.74 / 85.15|140.51|27.24% / 149.91|70.12% / 382.3|72.25% / 17.3|44|13 / 58|
|110c|93.29 / 79.54|86.94|26.49% / 149.10|48.72% / 382.4|86.03% / 17.2|96|5 / 110|

每轮直出 7160，转写 40，VA 与读取器均归还 7200，held=0。三份输出逐字节一致，SHA-256 与 98 轮相同。软件回解其中一份全 7200 帧，BT.709，40.015 Mb/s，PTS 相对误差 0，PSNR 平均 42.73、最低 41.31 dB，各帧三通道均过 30 dB。最后 4760 次匹配中低成本分别占 485、4410、1591 次。分散换块可以留下低成本块，无法指定重分配所得的物理布局，两次耗尽 96 次替换预算。没有一轮最低五秒达到 120 fps，不默认启用。恢复 v0.1.16 原包，核对哈希后切回主用户。

### 玄戒解码输出来源与分散替换（113–119，2026-12-17）

M367FC，先用独立 app_process 和真实 HEVC 4K120 码流测试。分别在 DecoderPool.java 原版上应用 pool-source-N.patch，与 BorrowEncode、SurfaceEncode 一起编译，使用 read-sync.c 生成 libpool101.so。每次 360 帧，按 AHB ID 去重，从本进程 fdinfo 读 exp_name。

- 113，PRIVATE 使用 256、65536、65792。114，YUV_420_888 使用 3、259、65795。AHB 实际 usage 随之变化。116，固定 PRIVATE 和 256，另传公开枚举的整型 vendor.x.ext.vpu.surface.info.tuner.surfaceUsage 为 3、65536、65792，实际 usage 均为 541065472。上述九次各 10 块全部为格式 35、system-uncached。仅说明所测参数未切换导出器，无法据此认定物理页连续。
- 115，先把另一个解码器的 6 块低成本图像通过 ImageWriter 注入目标队列，接收端核对每个 AHB ID，再关闭注入端并连接目标解码器。两次目标 usage 分别为 256、65536，均为 0/10 命中。未发现可通过这些接口指定解码堆或预置目标池的可靠方法。未改系统权限。
- 117，隔离包先应用 decoder-retirement.patch，再应用 retirement-spacing.patch。新低成本块出现时重置连续失败计数，连续换到高成本块则按 1、12、48、96 次直接归还的间隔重试，最多移出 144 块。延续 110 的系统 FFmpeg 参数和统计口径。每次启动新的 KDE 会话，CPU 单核 100%，RSS 峰值 MiB。

|Plasma PID|平均 / 最低五秒 fps|跳过20秒后最低五秒|FFmpeg CPU / RSS|ASL :x11 CPU / RSS|Codec2 CPU / RSS|直出率|移出块数|
|---|---|---:|---:|---:|---:|---:|---:|
|7004|103.25 / 78.98|97.96|23.62% / 146.23|53.27% / 348.4|81.64% / 17.6|99.64%|63|
|10073|102.43 / 69.37|89.35|28.35% / 150.09|53.92% / 375.3|82.22% / 17.7|99.44%|77|
|13356|125.01 / 72.35|142.72|28.26% / 147.70|64.55% / 374.8|74.87% / 17.6|99.46%|44|

三轮的前 120 次直出输入分别有 13、44、12 次命中低开销组，第 2401 次起分别为 2814/4774、3088/4760、4536/4761。每轮 7200 帧，读取器及 VA 均归还 7200，held 为零。三份输出逐字节相同且与 98 轮摘要一致，回解一份全部帧，BT.709，40.015 Mb/s，PTS 最大相对误差为零，平均 PSNR 42.73 dB，最低 41.31 dB，各帧 Y/U/V 均通过 30 dB。第一轮部分工作线程在读取退出时统计前已经消失，表中使用进程采样。仍未每轮达到 120 fps，保留隔离补丁，恢复 v0.1.16 原包和主用户。

### 最后一轮输入复用与 Release 选择（120–125，2026-12-17）

系统 FFmpeg，HEVC 4K120 → AVC High 40 Mb/s，每轮 7200 帧，先重启 KDE。直接借用时，输入侧通过 fstat 匹配活跃租约，再等 DMA-BUF 就绪并把已有 AHB 提交给 MediaCodec。逐帧 mmap 在未命中借用且走 CPU 复制的分支。输出 LinearBlock.map() 读取压缩包。先前的 qa-page 为主动测量，不是 Codec2 内部映射次数。无证据表明每帧重新建立 IOMMU 映射，不能从用户态缓存驱动私有地址。

120 只在隔离版借用编码会话按 AHB ID 缓存最多 16 个 Java HardwareBuffer 引用，不跨帧复用锁或完成信号。三轮各命中 7184 次、新建并最终释放 16 个引用。平均 90.37、114.02、81.88 fps，跳过 5 秒后最低五秒约 88.80、105.75、80.78 fps。低成本输入分别 1/14、10/14、1/14。FFmpeg CPU 24.16%、22.72%、23.03%，RSS 151.09、150.66、150.07 MiB。相同命中率仍有差距，不保留额外句柄。

选择 117 的动态间隔方案。按三轮平均帧率中的最低值，110 为 87.45，117 为 102.43，120 为 81.88。跳过前五秒后各组最低滑窗分别为 83.17、82.14、80.78，117 并未在所有指标上胜出。非随机顺序，受设备内存状态影响。正式代码在 UHD 像素数 NV12 会话使用 PoolReader，只有对应帧被编码器借用并撤销登记、等全部登记读者退出后才筛选，限 144 次，最多记录 256 项。初始化失败仍可用 NDK 读取器，转移失败停用筛选。110 和 117 的补丁仅为历史实验，不在新源码上重复应用。

Release，内置 VA 与 /opt/asl-codec/asl_drv_video.so 的 SHA-256 均以 adf050c9 开头，无 map89 探针。CPU 单核 100%，峰值 RSS 单位 MiB。五秒值为 FFmpeg progress 估算的转码吞吐，非屏幕帧率。

|Plasma PID|平均|最低五秒含启动 / 去前5秒 / 去前20秒|FFmpeg CPU / RSS|ASL :x11 CPU / RSS|Codec2 CPU / RSS|直出率|移出|
|---|---:|---|---|---|---|---:|---:|
|5895|120.84|82.97 / 90.36 / 104.96|24.82% / 198.61|60.09% / 356.5|78.11% / 17.8|99.56%|67|
|8749|144.58|97.18 / 146.74 / 146.74|26.86% / 198.40|73.19% / 384.2|69.22% / 17.7|99.44%|31|
|11423|116.29|85.97 / 107.97 / 114.36|23.88% / 197.84|57.69% / 404.6|76.74% / 17.7|99.50%|118|

两组各三轮 TS 均与 98 轮参考摘要一致，每组回解一份 7200 帧，BT.709，40.015 Mb/s，PTS 相对首帧误差为零，PSNR 平均 42.73、最低 41.31 dB，各帧三通道均通过 30 dB。每轮 VA 归还 7200，held=0，正式版读取器亦全部归还。仅第二轮去前五秒后始终过线。剩余稳态波动、图形进程 RSS 上升留待后续。正式 APK 为 0.1.16 Release 测试签名，SHA-256 14d6ac97c771fb4fd8b29a9fa01d9670977b471e565a673eecd0a3ff3113adbe。

### v0.1.19 Chrome 默认 Wayland 三后端回归（QA748–752）

小米平板隔离用户 11。固定正片 G5RpJwCJDqc，正常 ASL 桌面启动链，未强制 Ozone 平台或视频硬解。Manet 新隔离配置与 Venus 已有隔离配置均遇 YouTube 登录验证，视频尺寸及帧数均为 0。MaliBridge 页面也未进入正片，播放器尺寸及帧数为 0，页面标题仅为 YouTube。三组正片的硬解、窗口切换和 seek 尚未取得有效样本。独立本地对照中，MaliBridge 播放 1080p60 H.264 四秒约 240 帧，但 Chrome Media 域报告 FFmpegVideoDecoder、kIsPlatformVideoDecoder=false。该结果仅代表本地对照，尚需核对实际 Ozone 平台和 VA 初始化。没有据此修改浏览器或判定固定正片的硬解结果。

后续本地对照（QA753–764）：首轮脚本漏继承 KDE 的 XDG_SESSION_TYPE，连接追踪显示走 X11，该轮不能作为 Wayland 验收。补齐会话环境并保持 Ozone 自动选择后，QA760 确认 Chrome 成功连接 Wayland socket。使用同一 1080p60 H.264 文件，Manet QA762 的 Chrome Media 域报告 VaapiVideoDecoder、kIsPlatformVideoDecoder=true。Venus QA763 记录 VA 预初始化未找到合适 render node 的警告，CDP 连接中断，解码结果待复测。MaliBridge QA764 日志进入 VA 解码初始化，但播放器最终报告 FFmpegVideoDecoder、kIsPlatformVideoDecoder=false，回退原因未定。当前没有成功关联故障帧的 DMA-BUF inode、布局和栅栏，也没有完成正片的最大化、还原和前后 seek。上述本地结果不能替代正片验收。

#### 发布验收门槛：Chrome 默认 Wayland 视频硬解

涉及图形后端、EGL、DMA-BUF、VA-API 或桌面启动环境的改动，发布前在真机用正式入口分别验证 Manet、Venus 和 MaliBridge。记录实际 Wayland 连接、实际加载的图形后端、Chrome Media 报告的解码器，以及可按同一会话对齐的玄戒 Codec2 解码组件和输出活动。能力枚举和 VA 初始化只作为诊断信息。固定正片须实际起播，并检查最大化、还原及前后 seek 后画面正常且仍为硬解。遇站点验证时使用本地样片继续定位，但保留正片验收未通过状态。

QA763 补查发现，Chrome 的 VA render node 警告之前已出现 Venus 的 Vulkan 物理设备枚举失败和 EGL 初始化失败。该轮诊断脚本只更换 ICD，未携带桌面选择 Venus 时设置的 VN_DEBUG，也未提取 VTEST_SOCKET_NAME，故不能据此判定正式 Venus 的 VA 设备枚举有回归。下一轮应通过正式后端设置重启隔离 KDE，再核对真实 vtest 服务、socket 和 ICD。

QA767 从 KDE 会话继承真实 VTEST_SOCKET_NAME、使用 virtio ICD 和 VN_DEBUG=vtest。Chrome 建立 VaapiVideoDecoder；同一时段宿主创建 c2.xring.avc.decoder，首段入队 15、输出 14，证明已进入玄戒硬解。约 0.38 秒后 Chrome 进程出现 Crashpad 错误，CDP 断开，持续播放与呈现未通过。早先 QA766 复用了未关的 QA765 调试端口，其 CDP 数据排除。QA764 同时有玄戒持续出帧和 CDP 软解记录，需先按浏览器 PID 和 Media player ID 对齐，尚不能断言同一路回退。正片仍未验收。

QA770–771 复现 Venus 硬解刚开始后断开。QA770 Chrome 报 Wayland connection reset，隔离 KDE 的 KWin/Plasma 和宿主 vtest 服务仍存活。QA771 的 Wayland 协议确认 KWin 对 zwp_linux_buffer_params_v1.create_immed 返回 wl_display.error code 7（importing the supplied dmabufs failed）。请求为 AB24 RGB 窗口缓冲，2625×2223，plane 0 offset 0，stride 2640，modifier 0x0800000000000061（ARM AFBC），Chrome 本地 FD 191。该失败发生在 RGB 窗口缓冲交接，已确认早于浏览器连接断开。FD 191 只在发送进程内有意义，尚未获取其 inode、KWin 导入参数或获取栅栏。没有据此修改驱动。下一次对照应从生产 KWin 的 DMA-BUF 导入和格式反馈入手，检查为什么向 Venus 提供的布局在实际导入时被拒绝，并验证只反馈可导入布局能否避免断开。

QA772–775 确认接收方实际是默认 G2 PanVK KWin（panvk_g2.json，/dev/mali0），发送方为接入 vtest 的 Venus。生产手动 Venus 会话可能选择不同的合成器，当前结果适用于 Venus 客户端到 G2 KWin 的组合。QA775 的通用 SCM_RIGHTS 探针用 fstat 将 zwp_linux_buffer_params_v1#67 的 fd 191 关联到 inode 1008924。相同 AFBC modifier 和 stride 2640 的窗口缓冲在发送后约 7.84 ms 收到导入失败。已得到同一失败缓冲的发送端 inode，KWin 内部导入返回和获取栅栏仍待采样。

QA777 嵌套 KWin 接收端对照（G2、/dev/mali0）复现了同一失败类型。Venus 发送 fd 190、inode 1009169 的 AB24 6563×5558 窗口缓冲，AFBC modifier 0x0800000000000061、stride 6576、offset 0。KWin 日志首先出现 G2 的 WSI pitch too small，随后 Zink vkCreateImage 返回 VK_ERROR_INITIALIZATION_FAILED，KWin 报 DMA-BUF 导入失败；Chrome 收到 Wayland code 7。该嵌套窗口受会话缩放影响，尺寸不同于 QA775。两个尺寸下提交的 pitch 都接近宽度按 16 像素对齐的数值。G2 PanVK 的 AFBC 显式布局校验按像素格式和超块尺寸从 pitch 计算可容纳的宽度。现有证据不能证明直接把 stride 乘四就能完整描述该 FD 的布局。下一轮隔离对照应在 KWin 的 DMA-BUF 能力公布或客户端分配协商处过滤不可互导的 modifier，并验证线性窗口缓冲，同时保留 VA 视频缓冲的硬解路径。

QA778–780 隔离对照只在嵌套 G2 KWin 的 EGL 能力查询处过滤非线性 modifier，未改 Chrome、VA 驱动或玄戒桥。前两次未截获 KWin 实际的 libepoxy 调用，都继续提交 AFBC 并遭拒绝。QA780 拦截到实际查询后，Chrome 以原尺寸 2625×2223 提交 AB24，modifier 0、stride 10560。约 20 秒对照中记录 329 个 wl_buffer.release，同时玄戒解码日志中连续两个五秒窗口分别输出 310、303 帧，解码器报告 Drop=0。没有再录到 pitch too small 或 Wayland code 7。Wayland release 不等于 Android 实际呈现。此次过滤为隔离试验，未验证对所有格式过滤的性能与功能影响。正式实现应在桌面 DMA-BUF 公布处按接收端兼容条件限制布局，继续验证回退范围、视窗操作和固定正片。

QA781/782 单变量收窄过滤范围。仅排除 AFBC 0x0800000000000061 时，AB24 改选 0x0800000000000041，仍报 pitch too small 并断开。排除 ARM AFBC 类型后，AB24 从八个候选缩为一个，提交 LINEAR、stride 10560，记录 324 次 wl_buffer.release；玄戒日志首个约五秒窗口输出 314 帧，解码器 Drop=0。其他厂商 modifier 和非 AFBC ARM 类型保留。已准备 KWin 候选补丁 0007，把过滤移到客户端 DMA-BUF feedback 并用 ASL_KWIN_FILTER_AFBC_FEEDBACK=1 显式启用；对 KWin v6.6.7 源文件通过 git apply --check。这个定点实现尚未编译上机，隔离结果来自临时 EGL 查询对照。默认启动、网页操作和固定正片仍待回归。

QA785–787 在隔离用户的 Ubuntu KWin 6.6.7+asl3 既有构建目录应用 0007，增量编译并链接 libkwin.so.6.6.7，构建退出码 0。嵌套 G2 KWin 的 /proc/maps 确认实际加载候选库，只有该 compositor 设置 ASL_KWIN_FILTER_AFBC_FEEDBACK=1，未使用早先的查询拦截器。Chrome Venus 对本地 H.264 正常提交 LINEAR/stride 10560，24 秒测试窗口内记录 916 次 wl_buffer.release，未出现 WSI pitch too small、DMA-BUF 导入拒绝或 Wayland fatal。玄戒连续三个约 5 秒窗口输出 314、296、302 帧，MediaCodec Drop 均为 0。这些是宿主输出及协议归还数据，未测 Android 实际呈现。系统 KWin、APK 和正式启动配置未替换。正片、最大化/还原和前后 seek 仍待候选的三后端验收。

QA788–790 加载已编译候选 KWin，浏览器默认 Wayland，用同一 1080p60 H.264 文件。按还原 1030×869、最大化 1050×889、再还原顺序，对应跳转至 2、12、3 秒。三个后端均报告 VaapiVideoDecoder、kIsPlatformVideoDecoder=true，同期宿主玄戒会话分别为 mId 14/15/16，窗口切换与前后 seek 后媒体 readyState=4 且继续产帧。累计 Chromium 总帧/掉帧为 Venus 1353/71、Manet 1341/29、MaliBridge 1363/22，含启动、seek 和窗口切换，不能用作稳态数据。以上是媒体状态与帧增长，未执行最终画面像素校验。QA790 的协议日志因测试脚本输出名复用写入了 qa789，解码器和窗口数据来自各自独立浏览器端口。固定 YouTube 正片三轮仍均为 0 帧，Manet/MaliBridge 明确要求登录验证，Venus 页面未起播。桌面启动脚本已接入候选开关，仅实际 KWin ICD 为 G2 时启用过滤。尚未组装或覆盖安装正式 APK，未将固定正片标为通过。

QA791–795 完成 KWin 6.6.7+asl4 四个 Debian 运行包。dpkg-buildpackage 退出码为 0；Lintian 的 nproc 子进程调用报错，独立包检查和实际安装继续完成。隔离用户 11 在已有 asl3 环境通过 dpkg 升级，四包均为 asl4、hold ok installed。使用包安装后的 /usr/lib/aarch64-linux-gnu/libkwin.so.6.6.7 启动嵌套 G2 KWin，无加载替换库。Venus Chrome 默认 Wayland 本地样片验证线性布局 stride 10560，870 次缓冲归还，未见 Wayland 导入错误；玄戒连续四个约五秒窗口输出 312、300、301、287 帧，MediaCodec Drop 均为 0。Gradle Release 构建成功，解包校验四个 Debian 包 SHA-256 与构建产物一致，正式启动脚本包含 G2 开关且已通过真机 bash -n。APK 目前未签名或覆盖安装，首次安装和应用内自动升级仍未真机验证。固定 YouTube 正片依旧缺少起播样本。

QA796 使用与 v0.1.19 相同证书签名候选 APK，SHA-256 13f8f9e1e558f880bf872beaa088eb8e00b07b51eda67166bb749a3683864fdb。平板隔离用户 11 覆盖成功，从 ASL 正式入口打开 KDE。实际 KWin 使用系统 libkwin 6.6.7+asl4、G2 ICD、启动脚本自动设置 ASL_KWIN_FILTER_AFBC_FEEDBACK=1。该 KDE 会话中用 Venus 客户端复测默认 Wayland 本地 H.264，Chrome Media 和宿主一致确认玄戒硬解。正常、最大化、还原的窗口尺寸为 1050×889、1363×863、1050×889，跳到 2、12、3 秒后均继续产帧。Chrome 累计 1137 帧、277 掉帧含打开桌面、切前后台和 seek，记录供后续拆分，不作稳态结论。固定正片仍为 0 帧。隔离 Guest 在覆盖前已装 asl4，因此这里验证 APK 覆盖和正式启动，首次初始化和应用内从 asl3 自动升级仍未取得真机证据。

QA797–798 在同一候选 APK 正式 KDE 会话中补测 Manet 和 MaliBridge。KWin 加载 G2 ICD 和系统 asl4 库，开关由正式入口设置；Chrome 测试进程分别选用两个客户端 ICD，Ozone 默认。两轮 Media 域报告 VaapiVideoDecoder、kIsPlatformVideoDecoder=true，宿主玄戒分别为 mId 1、2，恢复 1050×889、最大化 1363×863、再恢复 1050×889，向前和向后 seek 后均继续产帧。Chrome 累计总帧/掉帧分别 1099/72 和 830/62，含启动和 seek。MaliBridge 恢复后相隔一秒的同一视频区域两张 CDP 采样哈希不同，证实浏览器合成内容继续更新；未进行全画面颜色比对，也未测物理屏帧率。两轮没有捕获 Wayland fatal 或 pitch too small。与 QA796 合计覆盖三个客户端的本地回归，固定线上正片再次未起播，仍保留该项待验证。

QA799 正式 KDE 的 Venus 客户端再次通过本地最大化、还原和前后 seek，Chrome 显示 VaapiVideoDecoder，累计 739 帧、110 掉帧（含启动及跳转）。还原后采集两张相隔一秒的同一视频中心区域，分别有 24 和 3 种像素颜色且 SHA-256 不同，说明该区域持续更新且非单一黑帧；这不等同于全屏颜色校验。随后直接打开固定正片，网页明确显示「请登录，以便我们确认你不是聊天机器人」，视频尺寸和帧数为 0。候选 APK 的本地三后端回归已完成，固定正片硬解验收须待隔离会话能够通过 YouTube 的正常登录验证后恢复。

### Firefox 161.0 发布回归（QA800–802）

小米平板隔离用户，签名候选 APK，原版 Firefox 161.0，G2 KWin，1080p60 H.264。QA800 停在 ASL 控制页，帧回调仅 5 次，因此排除为前台验收。QA801 将 KDE 切到 Android 前台并核对 topResumedActivity，视频维持 1920 宽、seek 后帧回调恢复，玄戒 c2.xring.avc.decoder 持续出帧。后跳有约 2.8 秒等待，Chrome 修复前后须单变量对照。QA802 用相同 KWin、相同 Firefox 配置来源和同一视频，仅关闭/开启 AFBC feedback 过滤，前跳至 13 秒、后跳至 3 秒均恢复。关闭/开启后跳约 2.7/2.8 秒，采样约第 22 秒累计掉帧 90/1142 与 37/1098，视频回调约 25 次/秒，两轮均继续更新。此短测未观察到过滤导致 Firefox 回退或冻结，原有后跳延迟与显示节拍仍留待优化。候选未获得固定 YouTube 线上样本，发行范围为本地真机硬解和窗口操作回归。

### TestUFO HDR 与广色域基线

小米平板正式 KDE、Chrome 前台临时配置访问 https://testufo.com/hdr。浏览器 dynamic-range: high、color-gamut: p3 和 rec2020 均为 false。45 个 rAF 样本约 76 次/秒，样本短且不是物理呈现或面板刷新率。Android 内屏的显示模式公布四种 HDR 类型。APK 原生合成器已有 HDR 能力设置和输出入口，ASL 桌面启动此前未向该接口传当前屏幕能力。候选在每个桌面 compositor 独立会话中传入 Android 显示能力，只有系统报告支持 HDR10 才启用 HDR 输出。Kotlin 与 Java 编译通过。KWin 下游公布能力、浏览器 HDR 以及实际屏幕 PQ 输出仍待真机验证。

HDR 候选采用单独 QA APK 覆盖用户 12，保留其 Ubuntu。Android 合成器日志确认 HDR gate OPEN、Android HDR 类型 1/2/3/4、峰值报告 420 nit，Vulkan 能列举 HDR10/HLG swapchain 格式及元数据扩展。TestUFO 同条件实测，Chrome 绑定 KWin 公布的 wp_color_manager_v1，但 dynamic-range: high、video-dynamic-range: high、P3 和 Rec.2020 仍全为 false。Android HDR 能力已接入宿主，Linux 客户端尚未获得 HDR 输出描述。下一步核对内层 KWin 当前输出颜色配置、Wayland image description 及 Chrome 实际收到的 luminance/primaries。尚无物理 HDR 呈现或 SDR 回归验收。已恢复 Android 正式用户。

HDR 下游诊断：Chrome 的 Wayland 日志显示 KWin 首选描述为 BT.709/sRGB、80 nit，目标与参考亮度均为 80 nit。对照 KWin v6.6.7 的 Wayland 后端，创建宿主 surface feedback 要求宿主声明 GAMMA22；ASL 当前宿主只声明 ST2084_PQ，参数处理也只接受 PQ。这个能力交集为空，KWin 的现有检查会跳过宿主色彩反馈。即使建立反馈，上游 updateColor() 也会重建 Gamma 2.2 输出描述。候选方向是让嵌套后端协商真实支持的传递函数，并核对渲染目标、缓冲格式和提交描述是否一致。真机尚未验证完整链路。

HDR 隔离复测：第一版 KWin PQ 协商补丁在小米平板成功编译链接，已核对进程映射 inode 与候选库一致。宿主记录 KWin 绑定 wp_color_manager_v1，实际 TestUFO 仍报告 HDR、视频 HDR 和 P3 为 false，Chrome 仍读到 sRGB、80 nit。进一步对照实现发现 KWin 只在收到 preferred_changed 后发起查询，而 ASL 的 surface feedback 创建只注册请求处理。已补上首次主动查询，第二版在隔离用户 11 开始增量编译。物理 HDR 呈现、SDR 颜色和物理刷新率仍未验收。

HDR 第二版真机：隔离用户 12 使用 KWin 候选库 SHA-256 690a742b0f2387a088170242303b759d5b23765cec948f71e35c3b22afe60bfa，已核对 KWin 映射及 Chrome 在 TestUFO 前台的协议。KWin 返回 BT.2020/PQ、目标峰值 420 nit，Chrome CSS dynamic-range: high 和 color-gamut: p3 变为 true，video-dynamic-range 和 Rec.2020 CSS 查询仍为 false。TestUFO 10 秒窗口 599 次 rAF，59.80 次/秒，间隔 P95 为 16.67 ms；面板当时为 120 Hz，未取得物理呈现帧率。ASL 日志报告合成 RGBA1010102，SurfaceFlinger 识别一层 HDR 及 BT2020_PQ 输入。Android 报告 desiredRatio=1.00、hdrSdrRatio=1.0，暂无亮度扩展证据。测试页 Standard RGB 控件可正常切换到 Rec.2100 PQ；SDR 色彩准确性仍待独立回归。KWin 运行仍可见连续生成重复 PQ 描述。Android 自带浏览器在隔离用户显示首次使用协议，未代用户同意。已切回正式用户。

HDR 亮度定位：宿主原生日志明确报告按 mastering max 203 nit / SDR white 203 nit 请求 1.0×，SurfaceControl 调用已接通。隔离环境生成 100、203、420 nit 三条灰阶的 10-bit AV1，ffprobe 确认 BT.2020、BT.2020 非恒定亮度矩阵及 ST 2084。Chrome 进入 readyState 4 并实际解码 410 帧，video-dynamic-range 仍为 false。这一轮 Chrome 对 Wayland 窗口描述发送 PQ，MaxCLL 为 203 nit；同期 KWin 的首选描述 MaxCLL 为 420 nit。另一个 HEVC Main10/PQ 样本在同一 Chrome 返回 DEMUXER_ERROR_NO_SUPPORTED_STREAMS，未参与亮度比较。待用带明确内容亮度元数据的真实 HDR 样本，对比浏览器提交和原生播放；现有证据不足以修改宿主的 headroom 上限。KWin 的色彩 SharedPtr 已有按内容比较，重复描述仍需对照逐帧元数据。

HDR 原生对照与物理节拍：隔离用户 12 在小米原生媒体查看器通过本地文件播放带 mastering/MaxCLL 420 nit 的 HEVC Main10 灰阶，确认 c2.xring.hevc.decoder 输出 HDR dataspace，面板 hdrSdrRatio 达到 1.2137997，SurfaceFlinger 识别一层 HDR。另一份 AV1 样本在码流中明确写入 MaxCLL 420、MaxFALL 203，ffprobe 解码首帧验证元数据，Chrome 播放累计 452 帧且 readyState=4，但其 Wayland 窗口输出描述为 MaxCLL/MaxFALL 203。ASL 实际位于 Android 前台时请求 1.0×，面板也报告 1.0×，可排除设备在当前条件完全不能 HDR 提亮。该测试尚未确认 Chromium 的视频叠层是否单独提交 HDR 元数据。ASL 同会话切至 TestUFO Refresh Rate 页面，SurfaceFlinger droiddeck_wayland_game 层对 actualPresent 时间戳去重，8.32 秒 574 次实际呈现，约 68.90 fps。此后相邻的网页 10 秒 rAF 约 66.99 次/秒，P95 25.00 ms；不是稳定 120 帧。未校准光学亮度，也未验收 SDR 色彩。

SDR 回归未通过。隔离用户 12 在同一 APK 下分别加载 KWin HDR 候选和原版 KWin，使用同一 Chrome 诊断配置显示全屏 sRGB 色块，分别取 Android 3408×2272 截图的相同坐标。输入 #202020、#808080、#ff0000、#00ff00，在画面 35% 高度处，候选读回 #131313、#545454、#9d2015、#4ca831，原版读回 #252525、#7c7c7c、#e53222、#75fb4c。差异在 25%、45% 高度重复出现。结果表明 Android SDR 截图链路读回发生变化，不能用作面板绝对亮度测量。该差异与候选让 SDR 桌面也经 PQ 合成一致，候选不能直接合入。另核对 Chrome 的 AV1 播放日志，播放过程只有主 surface 提交 PQ/203 nit；随后创建的子 surface 出现在切换刷新率页时且复用相同描述。当前未见独立视频叠层提供 420 nit。已把隔离用户的 KWin 恢复为原版，保留候选构建。

HDR/SDR 路径候选：ASL 普通合成仍公布真实 PQ 能力。当已声明的场景峰值不超过 SDR 参考白时，按 SDR 输出，亮度范围内保持线性映射；高峰值场景继续走 HDR。隔离用户 12 使用新 APK 和 KWin 候选复测，Android 确认 SDR 帧走未标记的 sRGB 8 位缓冲。相同色块与采样位置读回 #222222、#7D7D7D、#E53324、#75FB4D，原版为 #252525、#7C7C7C、#E53222、#75FB4C，最大通道差 3。Chrome TestUFO 网页 HDR/P3 仍为 true，视频 HDR 和 Rec.2020 CSS 仍为 false；10 秒 rAF 57.85 次/秒，P95 25.01 ms。路径日志文字随后按实际 SDR 决策修正。需要继续用明确超过 SDR 白的 ASL Wayland 客户端验证高峰值分支仍有 Android 亮度增益。

高亮分支真机验收：隔离 KDE 运行 Wayland 对照客户端，使用标准 wp_color_manager_v1 向 KWin 提交 1363×909 XRGB2101010、BT.2020/ST 2084、MaxCLL 420 nit、MaxFALL 203 nit 的三档灰阶（对照二进制 SHA-256 f9abc2cc959d775590badcc2202359019485b754540ecbc510bc8d76af5ec0f5）。ASL 报告 10 位 RGBA1010102 合成输出和 2.1× headroom 请求；SurfaceFlinger 当帧识别一层 HDR、desiredRatio=2.07。Android 内屏 HDR/SDR 比从 1.0 升至 1.512 再至 2.069，客户端退出后回到 1.0 且 numHdrLayers=0。此为 Android 遥测，未做光学测量。最终日志文字修正版 native clean build 通过；该日志调整没有改上述分支。Chrome 视频测试仍只提交 MaxCLL 203 nit，尚未证实 TestUFO 图形引擎可从浏览器提交超过参考白的高亮内容。

TestUFO 图形引擎检查：隔离 Chrome 前台分别选择 Canvas 2D、WebGL 和 WebGPU 与 Rec.2100 PQ 下拉设置，三轮 Android 均为 hdrSdrRatio=1.0，SurfaceFlinger 没出现新的 HDR 图层事件。页面选择值只证明控件已切换。另尝试 WebGPU extended tone-mapping 对照时，navigator.gpu 存在但 requestAdapter() 返回 null，未创建 HDR canvas。Chrome SystemInfo 显示 2D、WebGL 和 GPU 合成启用，实际 renderer 为 ANGLE/OpenGL，经 Mesa Zink/G2 PanVK；Chrome Vulkan 路径 disabled_off，WebGPU 特性栏 enabled 但与 adapter 实测有差异。未加浏览器参数。该限制与已验证能提亮的标准 Wayland PQ 路径分开记录。

Chrome 视频全屏复测：Chromium 上游问题 577131189 同样记录了把显示器参考白写成视频 MaxCLL 的现象；上游透传改动有 KWin、PQ 支持以及单一全屏 HDR 视频等启用条件。平板原版 Chrome 158.0.8127.107 在协议日志中确实识别 KWin appmenu global；通过标准 DOM fullscreen 让居中的 AV1 视频进入真正全屏，readyState=4、累计 514 帧，仍只向 KWin 提交 MaxCLL/MaxFALL 203，Android 维持 1.0。把 420/203 同时写进 AV1 OBU 和 WebM Colour 并附 mastering 元数据，再次全屏解码 103 帧，仍无新的高亮描述。不能据此断定实机 Chrome 分支是否包含上游 CL；这也不是 ASL 能从 Wayland 窗口描述恢复的源亮度。上游：https://issues.chromium.org/issues/577131189；修复重提：https://chromium-review.googlesource.com/8855943。

官方 Chrome 159 隔离 A/B：确认 Chrome 158.0.8127.107 实际修订 03768130ff041b65ae5b9ec12e4f1902756ffb44 的源码没有 HdrVideoMetadataPassthrough，浏览器二进制有 WaylandWpColorManagerV1、没有该透传特征名。官方 ARM64 DEB 159.0.8154.112-1 的 SHA-256 为 532edb79c34742f2c1a474581ac519c0bcb9fa0a9428e69aa581334e52646d5b，解包到隔离 Guest 的临时目录并使用独立 profile，不替换任何浏览器安装。159 的实际修订 320e043c27115e490236803d38a3bac84239eff5。用同一 10 位 AV1/WebM 样本，以覆盖整个窗口的居中视频播放，Chrome 提交 mastering 420 nit、MaxCLL 420、MaxFALL 203；ASL 10 秒内记录 300 帧以 10 位 PQ 合成，Android 内屏亮度比从 1.0 升至 2.069，窗口切换曾短暂撤销 HDR 图层，离开视频进入 TestUFO 后回到 1.0。159 的 TestUFO 前台网页 HDR/P3 仍通过、视频 HDR CSS 与 Rec.2020 CSS 仍为 false，约 60.70 次/秒 rAF（10 秒 607 次，P95 25.01 ms）。因此媒体查询不能用于否定已实测的该视频播放路径；未验证所有窗口模式、编解码器和站点。亮度为 Android 遥测，未做仪器校准。官方发布说明 https://chromereleases.googleblog.com/2026/12/stable-channel-update-for-desktop_01147941507.html。

TestUFO 实际色块诊断（Chrome 159，隔离 KDE）：测试画布原先部分超出视口，复测已滚动至完整可见；切换设置会替换 canvas 节点，每轮在替换后读取新节点。Canvas 2D 的 Standard RGB 输出为 sRGB/unorm8/standard，816,800 像素中 0 个超出 sRGB。Display-P3 输出为 Display-P3/unorm8/standard；将画布浮点读回转换至线性 sRGB 并以 0.005 为容差，113,618 像素超出 sRGB，证明浏览器确实生成了 WCG 色块。Canvas 2D 选择 Rec.2100 PQ 后实际创建 sRGB/unorm8/standard，画布没有大于 1 的颜色值，Chrome 日志也只有 203 nit 描述；不能以该模式验证硬件高亮。ASL 此前的 203 nit SDR 回归候选将 PQ 解码后固定转 BT.709，且按未标记的 sRGB 输出，会剪掉 WCG。下一轮需让有广色域能力的 Android 输出走 Display-P3 SDR，并用真实画布色块比较到 Android 呈现；HDR 另核对哪种 TestUFO 引擎实际能生成高亮。

WCG 候选真机：新增 ASL 普通合成的 Display-P3 SDR 路径，只在桌面宿主报告广色域、SurfaceControl 可标记颜色空间且当前 PQ 场景峰值在 SDR 参考白内时选择；高亮场景保持 PQ。原生 clean build、SPIR-V 验证、隔离 APK 构建与覆盖安装均通过。在 Android 前台的官方 Chrome 159 上完整显示 TestUFO 同一红色测试区。标准模式画布超出 sRGB 的像素为 0，P3 模式为 126,130。物理屏 SurfaceFlinger 输出树的 ASL droiddeck_wayland_game 层输入标为 DISPLAY_P3，内屏输出模式也是 DISPLAY_P3；相同五个红色色块坐标的 Android 原始屏幕读回（3408×2272 RGBA8888，色域标记 0x2）从 RGB(234,52,37) 变成 RGB(255,5,9)，另一半红块保留在 RGB(235,49,32) 左右。HDR/SDR 亮度比为 1.0。单独四格 SDR 参考图在同坐标读回 #1C1C1C、#818181、#EA3425、#75FB4D，原版 KWin 参考 #252525、#7C7C7C、#E53222、#75FB4C。最大通道差仍为 9，先留在隔离环境，继续核对 SDR 暗部误差与 HDR 画布生成。没有用屏幕读回推断光学校准值。

TestUFO HDR 渲染边界：WCG 候选进程 25643 的日志确认 KWin 中间缓冲为 AB30 线性 10 位，SDR 读回偏差不能归因为 8 位 PQ 中间缓冲。Chrome 159 默认 EGL/ANGLE 路径下，chrome://gpu 的 Dawn 枚举能看到 Mali-G2 Vulkan，网页的默认、兼容和高性能 requestAdapter 均返回 null；Chrome 禁用了 Linux GL/Vulkan WebGPU 互操作，源码软件渲染清单项 186 有相同条件。隔离诊断切到 Chrome 自带 Vulkan 选项后，网页可获取 adapter。实际拦截 TestUFO 的画布 API 入参确认 Canvas 2D 的 Rec.2100 PQ 选项尝试传入 Chrome 不支持的 PredefinedColorSpace，WebGPU 即使成功获取 adapter，也在 rgba16float configure 时因 Rec.2100 PQ 枚举被拒绝。随后网页退到未指定色彩空间和扩展 tone mapping 的配置，前台亮度比保持 1.0，Wayland 只提交 203 nit。该诊断没有绕过 Chrome 安全开关，也未把临时 Vulkan 参数纳入修复。用户反馈原生浏览器同样无法运行这个测试。底层不能恢复应用从未交付的高亮像素，后续应保留真实 HDR 视频对照，并继续在同一原版 Chrome 159、同一采样条件下对照 WCG 候选与原版 SDR。

SDR 同版本 A/B：同一隔离 APK、同一官方 ARM64 Chrome 159 临时配置和同一 24 色块全屏文件。比较候选 KWin + ASL P3 路径与原版 KWin；两份 Android raw 抓取均为 3408×2272、RGBA8888、色域标记 2。12 个灰阶和 12 个彩色色块按相同坐标取样，多个行高的最大单通道差为 5–6（8 位）；纯黑由原版 #000000 变为候选 #050505，白色均为 #FFFFFF。已排除原先不同浏览器版本造成的比较偏差；黑位差仍需解释。用户补充 Windows 和原生浏览器同样不画 TestUFO HDR 色块，并明确验收看实际显示功能，网页是否画出 HDR 色块不作要求。仍需保持实际 WCG、HDR 视频及 SDR 验证，正式包暂不覆盖。

黑位与新版包：KWin 感知色彩转换会把黑位对齐到目标最小亮度。ASL 现在在 surface preferred description 公布 PQ 信号下限 0.005 nit，由 Android 呈现阶段应用面板黑位；物理输出描述仍用真实面板亮度。原版 Chrome 159 同图复测黑、白恢复 #000000/#FFFFFF，12 个灰阶保持严格递增；彩色色块最大单通道差 2，最暗灰阶最大差 9，未宣称逐像素一致。完整 KWin 四个 asl5 Debian 运行包构建并核对哈希。隔离 APK 的既有环境升级完成，四包均为 4:6.6.7-0ubuntu0.1+droiddeck1+asl5、hold ok installed。该环境用无 Vulkan 实验参数的官方 Chrome 159 复测 TestUFO P3 126,130 个超 sRGB 像素，同屏红色采样 RGB(255,1,4)，SurfaceFlinger 的输入与物理输出均为 Display-P3。随后播放本地 10 位 AV1，Chrome 提交 MaxCLL 420 nit、Android 内屏遥测达到 2.068966。TestUFO HDR 色块限制仍按网页行为记录，未作为实际设备能力验收的条件。

正式 APK 覆盖验收：ASL-v0.1.20-HDR-WCG.apk SHA-256 4ec2abb0df9b95cc61fa92730c7bfc6c803b8f330f540fbe3e9a0659dc251ca8，与原装签名一致，使用 install -r 覆盖用户 0，原 ceDataInode 1089226、deDataInode 1089242 均保留。正式 KDE 正常启动，四个 KWin 运行包都更新到 asl5。临时解包的官方 Chrome 159 在正式会话的 TestUFO P3 画布生成 113,618 个超 sRGB 像素，Android 实际 Display-P3 层的红块读回 RGB(255,1,4)。使用标准 Wayland 客户端在同一正式会话提交 420/203 nit、10 位 XRGB2101010，ASL 申请 2.1×，本轮在提亮过程中采得内屏 1.813×，验证正式 APK 的实际 HDR 能力。正式会话临时 Chrome 159 的 AV1 对照这一轮仅发送 203 nit，未复现隔离 Chrome 159 的 2.069×，所以正式环境的浏览器视频 HDR 未作通过结论。用户已明确不要求测试页实际绘出 HDR 色块。未发布或推送。

### 正式构建 49 的优酷 4K HEVC 倍速复查

重新从 KDE 启动正式 Chrome 158 并打开同一优酷主片。网页仍可报 0502-36103，重建后可取得 1920×808/816 H.264 而未取得可供对照的新 4K HEVC 流。Chrome 所报为 VaapiVideoDecoder，宿主为 c2.xring.avc.decoder。原 4K HEVC 记录中的最后结果仍是播放器停止，未发现接管的软件视频解码器。

本地对照使用同分辨率 3840×1616、HEVC Main、25 fps、带 B 帧、300 帧样本。正式 Chrome 普通配置直接播放时，1× 掉 3/300，3× 掉 94/300，均完成。打开通用 LIBVA_TRACE 的临时测试配置复测直接播放，分别掉 3/300 和 93/300；累计 vaBeginPicture、vaRenderPicture、vaEndPicture 各 600 次，vaSyncSurface 与 vaExportSurfaceHandle 各 49 次，已捕获的返回码均为 VA_STATUS_SUCCESS。临时配置不改变原 Chrome 用户资料。

用同一分片 MP4 经 MSE 投喂，1× 掉 2/300，3× 掉 97/300，均完成。两轮玄戒 c2.xring.hevc.decoder 均交付 300 个 NV12 缓冲，ASL 转写计数为 300，busy、limit、layout 都为 0。Chrome 媒体日志确认 3× 仍是 VaapiVideoDecoder 且 kIsPlatformVideoDecoder=true。掉帧为 Chrome 的播放质量统计，未测量 Android 实际上屏。由于重试未恢复原 4K 流，未复现原错误的 VA 失败返回码，未归因到特定驱动层，未更改或装机部署驱动。

- v0.2.2 保留已验收驱动制品。此项随 Mesa/PanVK 和相关组件的上游更新复测，ASL 专有兼容修补继续以可单独追踪的补丁维护。
