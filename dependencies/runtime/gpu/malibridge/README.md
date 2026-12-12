# MaliBridge 实验后端

上游 https://github.com/ASEbrahim/MaliBridge ，固定提交
1109416b6600175a5b0dbafc7f72d0bb24bb9a96。完整源码归档、LICENSE
和 NOTICE 保留在本目录。桥接组件采用上游 GPL-3.0，第三方声明随
源码保留。发布包含这两个组件的 APK 时，应同时提供对应源码和许可
声明。

APK 中的 Android arm64 PIE 服务位于 jniLibs，Ubuntu glibc arm64
ICD 位于 runtime/gpu 资产。服务由 ASL 为每个独立图形会话启动，
通过私有 Unix socket 与 ICD 通信，结束时跟随会话退出。

## 复建

- Android 侧用 NDK 29.0.14206865、ARM64 API 31、上游 CMake 的
  vkbridge_server 目标。可执行文件名使用 libvkbridge_server.so，
  页对齐 16 KB。链接 dl、m、log。构建服务前应用
  0005-bind-linear-dmabuf-plane-offset.patch，支持线性 DMA-BUF 的非零平面偏移。
- Ubuntu 侧在 ARM64 glibc 环境构建 vulkan_droidbridge 共享库目标，
  使用上游自带 Vulkan-Headers。构建前应用本目录的
  0001-overlap-x11-copy-present.patch、0002-x11-dri3-copy-area.patch、
  0003-x11-dri3-present.patch（需要 XCB Present 开发头文件）。
  再应用 0006-wayland-swapchain-drm-formats.patch，按交换链真实格式提交 Wayland 缓冲。
  构件暂存到 APK 的 runtime/gpu。
- 本轮没有构建 Steam、Wine 或兼容 Vulkan Layer。现有 ASL
  Wayland/Xwayland 负责 Linux 窗口。

## 验收

正式 ASL 独立窗口选择 MaliBridge 实验后端，系统 vulkaninfo
报告 Mali-G2-Ultra-NX MC16，r56p0 Android 驱动。上游 smoke
13/13，包含计算、离屏绘制和准确像素读回。平板截图验证
vkcube --use_staging 能在正式窗口显示。默认 vkcube 的线性
采样纹理分配断言失败，服务日志记录 RGBA SRGB 线性 DMA-BUF
被宿主拒绝。通用 Vulkan 应用和浏览器仍待验证。

### 2026-12-04 小米平板复测

- Wayland vkcube 使用 staging，按 3408×2272 启动。MaliBridge 服务加载 Mali-G2-Ultra-NX MC16，3600 帧耗时 30.07 秒，应用提交 119.73 帧/秒。Android BLAST 层连续 25.85 秒记录约 120 次缓冲就绪/秒。实际呈现列未提供可用于去重计数的有效时间戳。
- 立方体期间 Android top 采样 14 次，ASL 图形进程平均 43.6%，MaliBridge 服务 5.4%，vkcube 7.9%。100% 表示占满一个逻辑核心。未测 GPU 利用率。
- 正式 MaliBridge 会话下 VA-API 初始化失败。隔离会话恢复 ASL VA-API 后，用 mpv 同一段 3840×2160 HEVC Main10 60 fps 视频确认玄戒 MediaCodec 硬解和 P010 交付。X11 EGL 输出两次抽样为黑屏，按播放器时钟和掉帧计数估算约 6.1 帧/秒通过播放器输出筛选。12 次 top 采样显示 ASL 图形进程平均 102.9%，MaliBridge 服务 5.5%，mpv 5.5%。
- 原生 Wayland EGL 隔离会话的 Android 截图可见彩色视频测试图。约 14.86 秒采样期间视频时钟前进 13.28 秒，mpv 记录 676 次输出掉帧，解码掉帧计数未增加，按视频时钟与掉帧估算约 8.1 帧/秒通过播放器输出筛选。同期 mpv 进程 CPU 约 11.0%，末次 RSS 175.5 MiB。播放器计数不能用于确认 Android 实际呈现帧率。
- 实验结束恢复自动后端，关闭硬解兼容模式，移除本轮测试入口。


### 同日正式会话 VA-API 对照

开启 ASL 的视频编解码兼容模式后，MaliBridge 会话加载内置
VA-API 和玄戒桥，保留正式 MaliBridge Vulkan ICD 与 EGL 配置。
X11 EGL 的 P010 黑屏可通过 Zink 的 LIBGL_KOPPER_DRI2=1 消除，
已把该设置接到会话层并重新打包安装。用原版 mpv 和同一段
4K60 HEVC Main10 测试图复测，Android 截图可见彩色条纹，
MediaCodec 日志记录 c2.xring.hevc.decoder 及 P010 Surface 首帧交付。

| 采样 | 原生 Wayland | X11 EGL 修复后 |
| --- | ---: | ---: |
| 源时间推进覆盖的帧数 | 908 | 913 |
| mpv 输出掉帧 | 760 | 559 |
| 通过 mpv 输出筛选的估算速率 | 7.8 帧/秒 | 23.3 帧/秒 |
| mpv 进程 CPU | 10.0% | 78.3% |

Wayland 正式包另一次采样记录 BLAST 缓冲就绪 7.73 次/秒，
ASL 图形进程平均 CPU 96.7%，MaliBridge 服务 5.1%（各 6 个 top
样本，100% 为一个逻辑核心）。玄戒在同轮的两段约 5 秒统计中
分别出帧 265 和 281 帧，未报解码丢帧。掉帧主要发生在解码之后；
现有 trace 缺少 P010 交付至 EGL 导入及 Android 呈现的一对一帧标识，
无法区分具体等待阶段。目标 BLAST 层呈现时间戳重复，仍无可靠的
实际面板呈现帧率。两路均未达到 60 帧/秒。


### 4K60 Main10 P010 分段追踪

沿用小米平板、正式 MaliBridge APK、原版 mpv 及同一个 4K60 Main10
样本。宿主 ATrace 用解码帧 token 和 DMA-BUF inode 标记 P010 交付，
分别记录 AHB 映射、同步、复制和解锁。隔离 EGL 探针按 inode 对照
Y/UV 纹理导入。Wayland 和 X11 各有 11 个 P010 缓冲能与宿主标记
关联。inode 会随捕获槽复用，Android 最终合成缓冲有独立编号，尚缺
可靠的逐帧关联及唯一呈现时间戳。

优化前 Wayland 的 492 次复制平均 15.21 ms，P95 为 34.74 ms。
同步开始和结束分别约 0.005 和 0.004 ms，AHB 映射约 0.033 ms。
整次 P010 交付平均 15.70 ms。复制占据该阶段绝大部分耗时，
与 ASL 图形进程约占一核吻合。采用 ARM64 对齐行的成批读取，
保留通用 memcpy 和 DMA-BUF 同步。FFmpeg 前 120 帧的 P010
SHA-256 和时间戳与软解逐帧一致。

| 优化后同源视频 | 原生 Wayland | X11 EGL |
| --- | ---: | ---: |
| P010 复制平均 / P95 | 13.69 / 21.20 ms | 10.56 / 12.38 ms |
| EGL 单平面导入平均 | 1.74 ms | 1.58 ms |
| EGL P010 两平面导入成功数 | 564 / 564 | 682 / 682 |
| mpv 输出掉帧 | 548 / 633 | 500 / 786 |
| 通过 mpv 输出筛选的估算帧率 | 7.4 fps | 21.8 fps |
| BLAST 缓冲就绪（另一轮，含 EGL 探针） | 8.27 次/秒 | 45.42 次/秒 |
| ASL 图形进程 CPU（3 次 top 采样） | 96.3% | 88.9% |
| MaliBridge 服务 CPU（同上） | 5.6% | 12.2% |
| mpv CPU（进程累计 CPU 对墙钟时间） | 11.4% | 77.1% |

100% 为一个逻辑核心。两条路径的 Android 截图均可见彩色测试图。
复制尾延迟下降，尚未测到可靠的播放帧率提升。两条路径的目标 BLAST
实际呈现列各只有一个不同值，不能换算真实上屏帧率。BLAST 更新也
可能包含重复视频内容。下一步需要把 EGL 绘制、Wayland 提交及显示
反馈关联到视频帧，再验证转写能否避开 CPU 逐行复制。


### 4K60 Main10 三后端呈现对照

在小米平板沿用同一段 HEVC Main10 4K60 视频和原版 mpv，分别
启动正式 Manet、MaliBridge 和 Venus 会话。Wayland 日志按
surface、附着的 buffer ID 和 feedback 对象对齐 commit、release
及 presented。在 EGL 侧用同一 monotonic 时钟记录绘制调用和 swap。
Wayland feedback 表示合成器绘制反馈，携带 VSYNC 标志，未提供
硬件完成标志或物理显示完成时间。

| 后端及路径 | mpv 输出掉帧 | mpv 输出估算帧率 | ASL 图形进程 CPU | mpv CPU |
| --- | ---: | ---: | ---: | ---: |
| MaliBridge Wayland | 693 / 822 | 8.7 | 96.1% | 11.3% |
| MaliBridge X11 EGL | 568 / 909 | 22.5 | 90.2% | 78.9% |
| Manet Wayland | 711 / 826 | 7.4 | 93.0% | 16.5% |
| Manet X11 EGL | 757 / 883 | 8.5 | 96.7% | 19.0% |

四轮均确认 VA-API P010 硬解并抽查 Android 彩色画面。CPU 以一核
100% 计，ASL 图形进程使用 4 个 top 样本，mpv 用进程累计 CPU。
输出掉帧以源时间推进估算的应播帧为分母。Venus 正式会话两种路径
都未创建 VA display。隔离恢复内置 VA 驱动后，两路都能初始化
libva，均停在独立的表面格式探测，未进入连续 P010 播放。

全轮 MaliBridge 原生 Wayland 提交 11.85 次/秒，合成器反馈
11.86 次/秒；Manet 为 9.73 和 8.41。全轮计数包含启动阶段，
稳态输出见上表。MaliBridge 在新缓冲提交后约 0.70 ms 就收到
旧缓冲的 release，遮挡或缓冲一直无法归还不能解释该轮低帧率。
Manet 的缓冲持有时间更长，仍需区分其排队和发布策略。

独立绘制探针复测中，从一次 swap 返回到下一帧第一次 GL 绘制，
MaliBridge 平均 78.60 ms、P95 181.82 ms，Manet 平均 94.60 ms、
P95 192.55 ms。第一次 GL 绘制到 swap 开始分别平均 1.09 和
3.46 ms。这些为 CPU 侧时序，不能推算 GPU 着色执行时间。
swap 自身分别平均 9.96 和 4.24 ms。主要帧间空档出现在下一次
绘制之前。仅为隔离验证，在 MaliBridge 原版 mpv 禁用丢帧时，
提交和 Wayland 反馈均约 28.84 次/秒、掉帧计数为零，影片时钟
只有约 0.46 倍实时。说明实时迟帧淘汰放大了低吞吐，关闭掉帧
不能恢复原速。现阶段证据支持继续优化共享 P010 交付及提交前
的等待，未将诊断参数加入正式配置。


补采 Android BLAST 图层缓冲就绪速率。MaliBridge Wayland / X11
为 13.55 / 44.96 次/秒，Manet 为 12.77 / 12.44 次/秒。不同采样窗
包含启动和重复内容，不能与表中的视频帧计数相加。四个活动图层的
实际呈现列都只有一个去重值，无法确认实际面板帧率。本轮清理诊断
入口并恢复自动后端，关闭硬解兼容开关。


### 玄戒完成通知、VA 同步与 GPU P010 转写

沿用小米平板同一 4K60 Main10 样本、原版 mpv 和原速播放。
隔离 VA 探针按提交 token 对齐 Codec2 完成通知、ASL dequeue、
P010 交付及 vaSyncSurface，用 DMA-BUF inode 对齐 VA 导出、
两张 EGL 纹理和 GL 首次绘制。MaliBridge Wayland 对齐 209/210 次
交换，Manet Wayland 对齐 187/188 次。同步、导入和绘制观察如下。

| CPU 复制基线，Wayland | MaliBridge | Manet |
| --- | ---: | ---: |
| Codec2 完成通知到 ASL 取帧，均值 / P95 | 77.48 / 112.28 ms | 92.94 / 163.79 ms |
| 单帧 P010 交付 RPC 均值 | 13.69 ms | 13.63 ms |
| vaSyncSurface 均值 | 26.30 ms | 20.91 ms |
| P010 EGL 单平面导入均值 | 1.66 ms | 1.80 ms |
| 被选中表面交付到首次绘制均值 | 3.59 ms | 7.24 ms |

较长的 swap 到下次绘制空档内，桥平均仍交付约八张 P010 表面。
等待主要集中在 Codec2 已完成的帧排队及 CPU 逐帧交付。VA 同步
涵盖这些等待的一部分，各阶段存在重叠，不能直接相加。

将现有 Mali NV12 转写器扩展到 P010，按 10-bit 采样、以 P010
的高 10 位布局写入原线性 DMA-BUF，栅栏完成后交付。GPU 读图或
转写不可用时保留 CPU P010 路径。候选包的前 120 帧 P010 哈希与
PTS 对照软解一致，两种 Wayland 候选轮均各采 539 帧，单帧 P010
Surface 交付均值分别 5.38 和 5.43 ms。GPU 转写与播放器解耦。


正式 APK 覆盖安装，无 VA/EGL 探针，用相同视频按以下四条路径
复测。再次通过 FFmpeg 前 120 帧逐帧哈希、PTS 检查。四个 Android
截图核对均有彩色画面，未见黑屏。CPU 以单核 100% 计。箭头前是
CPU 转拷基线（带轻量探针），箭头后是正式 GPU 包。

| 后端及路径 | mpv 输出估算 fps | 正式包输出掉帧 | ASL 图形 CPU | 正式包 mpv CPU | Android 缓冲就绪/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| MaliBridge Wayland | 8.7 → 32.7 | 465 / 1024 | 95.8% → 36.2% | 18.9% | 29.29 |
| MaliBridge X11 EGL | 22.3 → 17.4 | 730 / 1027 | 94.8% → 31.1% | 76.6% | 34.25 |
| Manet Wayland | 7.9 → 28.9 | 532 / 1024 | 94.8% → 33.3% | 45.2% | 28.02 |
| Manet X11 EGL | 10.6 → 35.3 | 420 / 1021 | 97.7% → 34.3% | 57.6% | 34.41 |

MaliBridge X11 的 mpv 输出速率下降在隔离候选和正式包都出现，
该路径的进程 CPU 仍约 77%，具体瓶颈尚未定位。BLAST 时间戳的
实际呈现列每轮只有一个不同值，无法从本轮数据确认物理上屏 fps。
Venus 未纳入本轮。测试结束恢复设备自动后端及关闭硬解兼容。

### MaliBridge X11 GPU P010 回落与异步上传

小米平板使用同一段 4K60 Main10、原版 mpv 和原速播放，按
CPU → GPU → CPU → GPU 顺序交替测试。CPU 复制时 mpv 输出约
22.5 / 20.9 fps，GPU 转写时约 17.7 / 17.6 fps。GPU 路径中
P010 交付 RPC 从约 10.6 ms 降至约 4.1 ms，VA 同步从约
22.9 ms 降至约 8.5 ms。两轮 EGL swap 均值则从约 10.9 ms
增至约 32.5 ms。

该 MaliBridge ICD 的 X11 WSI 做渲染等待、整帧读回和 X11 PutImage。
本次未抓到 X11 Present 请求或完成事件。独立 ICD 探针测得
CPU / GPU 转写时，渲染栅栏和读回段分别约 1.74 / 2.35 ms，
PutImage 上传段（含转换及 flush）约 30.40 / 37.39 ms。各轮
采样存在波动，这些耗时不与其他轮的 swap 上下界相加。证据
指向同步的 X11 上传阻塞更多，未支持把回落归因于 GPU 转写
抢占渲染栅栏。MIT-SHM 候选被排除，当前 Xwayland 明确禁用该
扩展，尝试使用时 X11 连接退出。

实测只保留一张待上传缓冲的上游工作线程。将 Vulkan WSI 的 X11
默认阻塞等待设为 0 ms，复用 fence、缓冲占用和回收机制，在
上传上一帧时应用可准备下一帧。对照 0 / 2 / 4 ms 的输出估算
为 24.4 / 22.2 / 17.9 fps。正式补丁仅改变 X11 默认值，保留
VKBRIDGE_PRESENT_HOLD_MS 覆盖，Wayland 默认值保持不变。


正式 APK 已覆盖安装，X11 绘制窗口两轮均为 3408×2030。
GPU P010 每帧栅栏等待按帧 token 关联，X11 两轮均值 3.71 /
3.64 ms，P95 为 6.57 / 6.42 ms；Wayland 栅栏均值 4.94 ms。
X11 新路径的 EGL swap 均值为 1.73 / 1.64 ms。上传仍需完成，
其等待有一部分转移到下一帧，故吞吐没有提高到 60 fps。

| 正式包复测 | mpv 输出估算 fps | 输出掉帧 | ASL 图形 CPU | mpv CPU | Android 缓冲就绪/s |
| --- | ---: | ---: | ---: | ---: | ---: |
| X11 第一轮 | 23.8 | 542 / 900 | 36.2% | 92.9% | 47.27 |
| X11 第二轮 | 23.7 | 545 / 902 | 36.2% | 92.9% | 48.84 |
| Wayland | 30.8 | 438 / 902 | 35.7% | 19.8% | 29.55 |

X11 相较 GPU 同步上传恢复约 6 fps，mpv CPU 从约 77% 升至
约 93%，ASL 图形进程仍显著低于 CPU 复制基线。三轮均确认 Android
彩色画面，未见黑屏。实际呈现列仍只有一个去重值，BLAST 就绪速率
包括可能的重复画面，不等同物理上屏。CPU 以一逻辑核为 100%。
验收后恢复自动后端并关闭硬解兼容。Venus 未纳入本轮。

### MaliBridge X11 标准 DRI3 上传

同一小米平板、4K60 HEVC Main10 样本、3408×2030 X11 窗口及原版
mpv。诊断 ICD 在异步 PutImage 路径记录 277 个上传。渲染栅栏和
整帧读回段平均 17.84 ms（含等待上一次异步上传释放 staging），
BGRA 无通道转换，转换计时低于 0.01 ms。PutImage 请求排入队列
平均 33.74 ms，单独的 flush 低于 0.01 ms。同期 top 显示 mpv
约 93.3%、Xwayland 约 45.7%、ASL 图形进程约 35.9%，单核为 100%。
请求排队计时包含可能的 socket 背压，不等同于 Xwayland 内部执行
的墙钟时间。

Xwayland 宣告 DRI3。真机以标准 DRI3 PixmapFromBuffers 成功导入
MaliBridge Vulkan 导出的单平面线性 DMA-BUF，3408×2030 的 stride
为 13632，offset 和 modifier 均为 0。正式方案为每张兼容 BGRA
交换链图像保留一个 DRI3 pixmap，通过 checked CopyArea 更新窗口。
渲染 fence 完成且 Xwayland 处理完 CopyArea 后才复用源缓冲。
该路径适用于 ASL 启动的软件 Xwayland，分配或导入不支持时退回
原 PutImage。它省去客户端读回 staging 和经 X11 socket 传整帧，
Xwayland 仍做 pixmap 到窗口复制。现有 Wayland 路径沿用原实现。


正式 APK 覆盖安装后，以正式 ASL 会话和相同原版播放器原速复测。
两条路径均确认 VA-API P010 硬解，截图有正常彩色画面。

| 正式包 | mpv 输出估算 fps | 输出掉帧 | mpv CPU | Xwayland CPU | ASL 图形 CPU | Android 缓冲就绪/s |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| MaliBridge X11 DRI3 | 59.9 | 2 / 1021 | 22.7% | 88.7% | 34.2% | 49.18 |
| MaliBridge Wayland | 32.0 | 477 / 1023 | 18.4% | 0% | 35.8% | 30.89 |

X11 的 Xwayland CPU 按播放器输出估算约 14.8 CPU-ms/帧，含整个
Xwayland 进程处理。BLAST 实际呈现列仍只有一个去重值，屏幕实际
帧率无法确认。测试结束恢复自动后端及原有硬解设置。Venus 未参与。

### MaliBridge X11 DRI3 pixmap 直接呈现

ASL 的软件 Xwayland 会话优先用标准 X11 Present 提交已导入的线性
DRI3 pixmap。通过 Vulkan 栅栏确认内容写完，使用 Present IdleNotify
归还交换链图像，避免 Xwayland 或合成器仍持有时重画。用于 X11 的
DMA-BUF 交换链销毁时不进入图像复用池。无法初始化 Present 时保留
CopyArea，无法导入 DRI3 时保留 PutImage。其他后端及播放器沿用
现有入口。Present 完成事件的 Flip 模式表明 Xwayland 将 pixmap
关联的 Wayland buffer 直接提交；Android 合成和面板扫描仍是后续阶段。


正式 APK 在小米平板上以原版 mpv 原速循环同一段 4K60 Main10。
约 85 秒采样跨四次循环，记录 4813 条 Flip 完成事件和启动时
1 条 Copy 完成事件。按 Flip 的去重 UST 计算平均 55.4 次/秒，
最低完整 5 秒窗口 46.8 次/秒。mpv 掉帧计数跨循环重置，按采样
累加至少 255 帧（约 5041 帧源时间覆盖），mpv CPU 27.7%。
8 次 top 样本中 Xwayland 平均 1.9%，上版 CopyArea 对照为 88.7%，
ASL 图形进程为 37.0%。CPU 按单逻辑核 100% 计。

Android BLAST 短窗约 60.0 次/秒缓冲就绪，实际呈现时间列仅一个
不同值，无法核实面板持续 60 fps。Wayland 回归估算 32.4 fps，
掉帧 471 / 1023，mpv CPU 18.7%，ASL 图形 CPU 35.7%。
两路确认玄戒硬解，Android 截图显示正常彩条，未复现黑屏。
Venus 未纳入测试。平板恢复自动后端及关闭硬解兼容。


### 4K60 Main10 直接呈现最低 5 秒追踪

沿用小米平板、原版 mpv、正式 MaliBridge X11 和同一段 4K60
Main10。第一轮跟踪覆盖约 83 秒，X11 Flip 的去重 UST 平均
54.9 次/秒。最低窗在第一条 Flip 后 50–55 秒，该窗只有
224 次 Flip（44.8 次/秒）。相邻 55–60 秒窗有 300 次 Flip。
用平板实测的 CLOCK_BOOTTIME 与 CLOCK_MONOTONIC 偏移对齐。
Codec2 与 ASL 按解码 token 对照。两窗的完成通知和取帧各约
300 帧，最低窗 301 对同一 token 从完成通知到取帧平均
69.0 ms、P95 81.8 ms，相邻满帧窗平均 70.5 ms、P95 76.7 ms。

| 第一轮 5 秒窗 | 最低 Flip | 相邻满 Flip |
| --- | ---: | ---: |
| Codec2 完成 / ASL 取帧 | 301 / 301 | 300 / 301 |
| P010 Surface 交付平均 / P95 | 6.39 / 11.46 ms | 4.07 / 4.88 ms |
| Mali 转写栅栏平均 / P95 | 5.77 / 10.85 ms | 3.38 / 4.11 ms |
| X11 Flip | 224 | 300 |

第二轮用隔离 VA/EGL 探针复测。一个 222 Flip 的低谷窗，
P010 交付 302，VA 导出 222，EGL swap 221，Flip 222；
满 60 的对照窗四项均为 300。低谷中的 VA 同步平均 9.52 ms，
P95 16.61 ms，满帧窗为 4.55 / 5.89 ms。EGL swap 平均
2.87 / 2.40 ms。减少的帧主要在 VA 交付后到渲染提交前已被
实时播放调度淘汰，进入 swap 的帧大体都有 Flip。栅栏和同步
的尾延迟与丢帧同时出现，仍需隔离 GPU 排队与具体提交调度的
因果关系，再决定通用优化，暂未调整同步或缓冲策略。

SurfaceFlinger latency 的实际呈现列仍只有一个去重值。
另采 Android FrameTimeline 可见系统层事件，目标 ASL BLAST
层没有相应实际切片。当前可核实到 X11 Flip，仍无法把该帧
对齐到面板扫描时间。


第二轮的 DMA-BUF inode 对照把 2444 次交换中的 2443 次关联
到相应 VA token。8 次 CPU 采样中 Xwayland 1.5%、ASL 图形
35.8%、mpv 30.0%。原生 Wayland 回归的 mpv 输出估算 31.0 fps，
掉帧 496 / 1028，mpv CPU 18.3%，ASL 图形进程 35.0%。
两路 Android 截图均见彩条。CPU 以单核心 100% 为基准。
结束后恢复自动后端及关闭硬解兼容，未测试 Venus。


### 4K60 P010 GPU 排队、执行与栅栏返回

同一小米平板、同一段 Main10 视频、原版 mpv 和正式 X11
Present 路径。隔离 APK 使用 Vulkan GPU 时间戳包围转写命令，
并用 VK_EXT_calibrated_timestamps 将设备时钟换算到宿主
CLOCK_MONOTONIC。硬件时钟校准的最大偏差 P95 为约 0.015 ms。
GPU 结束到等待返回包含栅栏信号和调度，不能单独算成线程唤醒耗时。

| 校准包的 5 秒对照 | 48.8 Flip/s | 60.0 Flip/s |
| --- | ---: | ---: |
| P010 交付 / VA 导出 / EGL swap / Flip | 298 / 244 / 244 / 244 | 300 / 300 / 300 / 300 |
| CPU vkQueueSubmit 平均 / P95 | 0.082 / 0.159 ms | 0.079 / 0.152 ms |
| 提交开始到 GPU 起跑平均 / P95 | 1.45 / 8.48 ms | 0.81 / 2.21 ms |
| GPU 命令执行平均 / P95 | 4.38 / 9.07 ms | 2.90 / 5.01 ms |
| GPU 结束到栅栏返回平均 / P95 | 0.17 / 0.37 ms | 0.20 / 0.40 ms |
| VA 同步平均 / P95 | 8.05 / 17.93 ms | 5.00 / 7.24 ms |

另一次不调用时钟校准的 GPU 时间戳对照也测到 GPU 执行变长。
低谷里每秒交付仍约 60 张表面，临近播放期限的帧已在导出前
被丢弃。GPU 排队和执行的尾延迟均增大，CPU 提交和栅栏返回
没有同量级回退。各指标的 P95 来自各自分布，不能直接相加。


用相同校准方式对照 16×4 的 P010 compute 工作组候选
（正式为 8×8）。候选最低 5 秒 46.2 Flip/s，GPU 执行平均
4.50 ms、P95 8.66 ms，提交到 GPU 开始 P95 10.30 ms。
对照正式布局的隔离校准轮最低 48.8 Flip/s。候选未显示稳定
收益，未合入正式驱动。两轮低谷不在同一播放位置，不能将
帧率差直接归因于工作组尺寸。


恢复正式 APK 后，X11 原速循环约 85 秒，四次回到片头。
Flip 去重完成时间覆盖 85.32 秒，平均 54.35 Flip/s，最低
完整 5 秒 40.8 Flip/s。按源时间覆盖约 5041 帧，mpv 掉帧
跨循环会清零，逐次采样累加至少 342。mpv CPU 27.0%，6 次
top 样本的 Xwayland 平均 2.0%、ASL 图形进程 37.1%。
窗口截图为正常彩条。CPU 以单核 100% 计。


原生 Wayland 回归约 32.9 fps（mpv 输出估算），掉帧
461 / 1022，mpv CPU 18.8%、ASL 图形 CPU 34.6%。
两条路径截图均有正常彩色画面。测试结束恢复自动 GPU 后端，
关闭原先关闭的硬解兼容开关。未测试 Venus，未改播放器。


### 玄戒 P010 AHardwareBuffer 直出 VA-API 实验

小米平板同一段 3840×2160 HEVC Main10 样本。玄戒输出的
P010 AHardwareBuffer 含两个 FD，像素 FD 长度 24,883,200 字节，
另一 FD 是 gralloc 元数据。Y/UV stride 均为 7680，UV 偏移
16,588,800，逐行比较连续 16 帧的原始 DMA-BUF 映射与公共
AHardwareBuffer 平面读取，Y/UV 均一致。

隔离宿主与 VA 驱动使用 Unix SCM_RIGHTS 传原始像素 FD。
AImageReader 的同步 acquire 和 AHB 锁定完成后才发布给 VA，
持有 AImage 至对应 VA 表面重用或销毁。首次验证系统 FFmpeg
的 120 帧 P010 哈希与 PTS 匹配软解。VA 的固定分配仍供
不符合本次布局或达到 12 张原始缓冲占用上限的帧转写。

首次 mpv 实验发现 vaExportSurfaceHandle 可先于 vaSyncSurface，
若直接回旧的固定 FD，后续直出帧不会写入该缓冲，出现偏色。
该轮数据排除。修正隔离驱动使 P010 导出在当前表面就绪后
选定句柄，仍支持沿用标准 VA-API 的原版播放器。


| 隔离原型真机复测 | X11 | 原生 Wayland |
| --- | ---: | ---: |
| 播放器输出估算 | 59.48 fps | 54.43 fps |
| 播放器输出掉帧 | 至少 2 / 约 5038 | 94 / 1022 |
| X11 Flip 均值 / 最低完整 5 秒 | 59.69 / 58.4 次/秒 | 不适用 |
| 原始 DMA-BUF 导出 / 总导出 | 5098 / 5100 | 1941 / 1943 |
| VA 表面复用时的归还请求 | 5099 | 2099 |
| mpv CPU | 37.4% | 29.7% |
| Xwayland CPU | 2.1% | 0% |
| ASL 图形进程 CPU | 44.8% | 43.6% |

X11 循环约 85 秒，四次回片头。Wayland 输出统计为首轮稳态
17.05 秒，导出与归还统计覆盖整轮约 35 秒。CPU 单逻辑核为
100%。两路均观察到最多 10 个 VA slot 同时持有 AImage，
同一 slot 未见重复占用或 token 错配。关闭前各剩 3 张，归还
计数不含会话销毁时宿主回收。Android 两张样本截图颜色正常。
Flip 为 Xwayland 完成反馈，面板实际呈现仍未独立测量。

隔离补丁保存在 dependencies/runtime/codec/experiments/p010-direct-ahb.patch。
原型使用本机原生句柄布局，只覆盖已验收的 4K 格式。尚需通用
gralloc 元数据查询及覆盖更多尺寸、设备和驱动的生命周期测试，
未接入正式会话。测试后恢复正式 APK、自动 GPU 后端和关闭
硬解兼容，Venus 未参与。


### P010 gralloc 元数据直出验收

隔离版在 ASL 普通 Android 进程里通过系统声明的 Mapper 5
读取 FourCC、DRM modifier、allocation size 和 plane layouts。
只有标准 P010、线性、布局长度和范围一致且能识别唯一像素
DMA-BUF 时才直出。VA 驱动随 FD 接收 stride、UV offset 和
size。未确认布局的帧继续走现有 Mali 转写。Mapper API 的
原始头文件来自 AOSP android-16.0.0_r4，保留 Apache-2.0
文件头与许可声明。候选源码位于
dependencies/runtime/codec/experiments/p010-gralloc。独立重建时
从项目根目录应用该目录的 p010-gralloc.patch，宿主编译加入
该目录的 include 路径，同时用 Ubuntu ARM64 重编 VA 驱动。

系统 FFmpeg 的硬解校验覆盖 640×360 的两个样本及 3840×2160，
每轮 60 帧，含 4K 从 8 秒及 13 秒起解码。六轮 P010 像素哈希
和 PTS 均匹配软解。另一次 4K 首 120 帧校验也匹配。4K 日志确认
来自 Mapper 的 stride 7680、UV offset 16588800、size 24883200，
低分辨率样本通过转写兜底。原版 mpv 的同会话向前 seek 到 12 秒、
向后 seek 到 3 秒后均保持 VA-API，视频时间继续前进。


启停验收时，隔离版的同一个 ASL 图形进程在三次会话关闭后
分别剩余 275、319、361 个 FD。最后等待空闲并检查 FD 列表，
未见 ImageReader 的像素 DMA-BUF 或元数据 memfd。恢复正式
APK 的同类三轮对照仍累积 198、241、283 个 FD，增量与候选包
接近，涉及匿名 FD、memfd、pipe、socket 和普通 DMA-BUF。
因此现有证据指向原有图形会话清理，尚未定位具体持有者。
FD 回收验收未通过，本轮只保留隔离补丁，未发布直出候选，
未执行以此候选为正式 APK 的 4K60 长跑及 Wayland 回归。

### 窗口关闭后的 FD 对照（2026-12-04）

正式版同一图形进程三次关闭后的 FD 数为 198、241、283。
关闭日志已经记录合成线程退出。关闭后仍可按会话目录找到成对的
test-input FIFO，并看到各轮留下的 Wayland 定时器、DMA-BUF 格式表
memfd，以及 SurfaceView/BLAST 缓冲和同步 FD。未发现新增的
ImageReader 像素 FD 随轮次积累。

合成器停止补丁补齐了测试 FIFO、相关 Wayland 事件源和 DMA-BUF
格式表的清理，可在本地原生源码上通过 git apply --check。仍需
编译上机，核对 Vulkan 设备和 Android 呈现资源的退出顺序，并确认
每次关闭和 seek 后 FD 能回到基线。P010 直出仍用隔离包验证，
正式 APK 的 4K60 最低 5 秒 Flip、掉帧、CPU、Wayland 和黑屏
回归待完成。

### 合成器 FD 修复与正式 P010 直出验收（2026-12-04）

关窗时在合成线程先解绑 Android Surface，销毁交换链并释放
Vulkan 会话资源，再清理 Wayland 事件源和缓冲服务。套接字探针
确认两枚同 inode 的 FD 都指向 droiddeck-display-buffers，分别
由监听器和 Wayland 事件源持有。关闭时销毁监听源、接受的连接
以及它们的缓冲。输入、文本和 AHB 释放管道也在各自所有者处关停，
迟到的 AHB 回调直接归还栅栏。GPU 完成状态不明时保留原有隔离行为。

小米平板上原有约 42 FD/轮的线性增长消失。首次修复构建仍有
166、179、190 个 FD。补齐管道和缓冲服务后，同一个进程四轮
前后 seek（12 秒、3 秒）再退出的 FD 为 156、157、157、157。
P010 直出 APK 的长跑后基线为 155，后续六轮为 155、157、157、155、157、157。
两枚波动项均为同名 ashmem，采样时不再残留前一窗口对应的
SurfaceView DMA-BUF、同步栅栏、测试 FIFO 或显示缓冲监听 socket。

正式 APK 打包的 Android 解码桥和 Ubuntu VA 驱动都包含 gralloc
直出。原版 mpv 使用 c2.xring.hevc.decoder，4K 日志确认 P010
直出 stride 7680、UV offset 16588800、size 24883200。
同一 3840×2160 HEVC Main10 60 fps 样本，平板亮屏 120 Hz：

| 路径 | 呈现 | mpv 掉帧 | CPU（100% 为一核） |
| --- | --- | --- | --- |
| X11 | 4919 次 Present Flip / 82.23 秒，平均 59.81 fps，滚动最低 5 秒 58.8 fps | 首轮观测 3，后续完整轮观测 0；解码计数 0 | mpv 38.0%，ASL 图形进程 39.2%，Xwayland 1.5% |
| Wayland | 合成器连续三段 10 秒为 51.2、57.4、54.8 fps | 两段片段末次采样分别为 66、47；解码计数 0 | mpv 29.9%，ASL 图形进程 37.1% |

两条路径各采三张 Android 实际输出截图，均有视频颜色。截图
覆盖抽样点，黑屏验收范围为这六个时刻。X11 Flip 与 Wayland
合成器呈现统计口径不同。未改播放器、系统权限或 Venus。

源代码在 dependencies/runtime/codec，合成器变更保留在
dependencies/patches/native/asl-compositor-stop.patch。此 APK
使用本地 ASL-Native 工作树编译并复用已有对象，没有全量重建
上游原生依赖。回归覆盖本节所列媒体和启停路径。

### Wayland 4K60 提交节拍对照（2026-12-04）

使用正式 P010 直出 APK、原版 mpv、小米平板亮屏 120 Hz 和同一
3840×2160 HEVC Main10 60 fps 样本。用 Wayland 缓冲 ID 对齐
attach/release，用 presentation feedback 对象 ID 对齐 attach 和
呈现反馈。以下统计剔除首两秒，最低值用完整的滚动五秒窗计算。

| 路径 | Wayland attach 平均 / 最低 5 秒 | 呈现反馈平均 / 最低 5 秒 | attach 到同帧反馈中位 / P95 | 反馈到下次 attach 中位 / P95 |
| --- | ---: | ---: | ---: | ---: |
| 正式版 | 54.62 / 38.4 fps | 54.28 / 36.4 fps | 16.57 / 22.04 ms | 0.32 / 16.90 ms |
| 提交后提前合成试验包 | 28.90 / 26.0 fps | 28.90 / 26.0 fps | 5.76 / 6.63 ms | 29.54 / 36.85 ms |

正式版的同一缓冲从 attach 到 release 中位约 17.55 ms、P95
27.09 ms，归还帧率随提交一起下降。该轮 mpv CPU 31.35%，
各轮末次采样的播放掉帧为 51、95、33，解码掉帧计数始终为 0。
协议日志能看到 P010 导出 token，但当前跟踪缺少把 token 绑定到
EGL swap 和 Wayland 缓冲 ID 的记录。不能据此区分 mpv 等下一帧
时钟、EGL 等可用缓冲和导入或绘制耗时。

隔离试验只把无帧率限制时的合成提前到提交后的 idle 调度，保留
原有 release 策略。合成器约 65 秒测试中，稳定段的 10 秒计数
为 27.3–28.9 fps。Android BLAST 层取到 127 个不同的实际呈现
时间，短窗为 28.69 fps，证实播放器提交变慢确实反映在 Android
呈现。mpv/ASL 图形 CPU 为 25.21%/39.44%，解码掉帧计数仍为 0。
试验包 X11 短回归为 59.64 Flip/s，最低五秒 59.2，退出后
Wayland 和 X11 都为 155 个 FD，未见测试 FIFO、SurfaceView
缓冲或栅栏残留。两条路径各抽查一张 Android 截图，均有视频颜色。

提前合成扩大了反馈到下一帧提交的空档，未将其合入正式版。
平板和构建输出恢复原有 P010 直出 APK。后续需用轻量 EGL swap
入口/返回、VA 导出 token 与 DMA-BUF 标识，加上同一 Wayland
缓冲的提交和反馈时间，避免用逐条协议日志给性能测量额外加负载。

### Wayland 4K60 逐帧跟踪与零拷贝边界（2026-12-04）

使用同一段 HEVC Main10、原版 mpv、正式 MaliBridge 和小米平板
120 Hz。隔离 EGL 探针记录单调时钟、DMA-BUF inode 和 swap 序号；
用 VA 已有 token 日志、Wayland 对象 ID、MaliBridge 内置
VKBRIDGE_LATLOG 和 Android SurfaceFlinger BLAST 实际呈现时间对照。
Ubuntu ARM64 可用 cc -shared -fPIC -O2 egl-frame-probe.c -ldl
-o egl-frame-probe.so 构建，通过 LD_PRELOAD 启用。诊断运行才
打开 WAYLAND_DEBUG=1 和 VKBRIDGE_LATLOG=1。

第一轮 2451 次成功 swap 对应 2451 次顺序 attach，归还 2450 次，
剩下一张是退出前正在显示的缓冲。除了第一帧，进入 swap 时始终
只持有三个输出 DMA-BUF 中的一个，未观察到 Wayland 缓冲耗尽。
低谷五秒窗 207 帧均能对上 P010 导出 token 和 EGL import。
第二轮 1208 次 swap 中有 1207 次能按同一时钟唯一匹配
MaliBridge 的 vkQueuePresentKHR。两个五秒窗如下，耗时为中位/P95：

| 阶段 | 40.8 帧低谷 | 47.0 帧对照 |
| --- | ---: | ---: |
| EGL import 合计 | 3.63 / 5.78 ms | 3.57 / 5.55 ms |
| EGL swap 入口到 vkQueuePresentKHR | 14.04 / 19.19 ms | 12.78 / 17.61 ms |
| vkQueuePresentKHR 到 EGL swap 返回 | 0.05 / 0.09 ms | 0.05 / 0.08 ms |
| Vulkan Present 入队到 GPU 完成 | 0.47 / 1.09 ms | 0.40 / 0.78 ms |
| GPU 完成到 Wayland 提交 | 0.10 / 0.20 ms | 0.10 / 0.17 ms |

本轮主要时间花在 Mesa EGL/Zink 调用 Present 之前。长尾仍需拆到
Mesa flush、队列同步和获取图像。probe 能联结 token、swap、
Wayland 缓冲与反馈。SurfaceFlinger 的采样用来独立核对实际呈现，
目前还没有能连到 Android 单帧的 buffer/frame ID。

关闭逐帧日志后的平板对照：

| 路径 | 实际呈现 | 最低 5 秒 | mpv / ASL 图形 CPU（单核 100%） | mpv 完整轮末次观测掉帧 |
| --- | ---: | ---: | ---: | --- |
| Wayland 默认 | 47.25 fps / 63.75 秒 | 40.2 fps | 29.63% / 45.42% | 230、235、250 |
| Wayland 请求 VKBRIDGE_FRAME_QUEUE=2 | 46.82 fps / 62.60 秒 | 40.2 fps | 29.24% / 44.20% | 203、281、257 |
| X11 默认 | Present Flip 59.14 fps，Android 短窗 60.0 fps | Flip 56.8 fps | 33.65% / 44.48% | 4 |

各轮解码掉帧计数为 0。两条默认路径的 Android 截图抽样均有视频
颜色。三轮关闭后 FD 为 155、157、157，无前一窗口的 SurfaceView
缓冲、栅栏或测试 FIFO 残留。加队列深度未见收益，正式配置未变。

P010 解码缓冲已直接交给 EGL 两个平面，协议同时确认窗口使用
三个 XRGB DMA-BUF，未用 wl_shm。当前仍把播放器绘制出的 RGB
窗口再合成到 Android swapchain，日志为 copy scene，直接显示
计数为零。可以验证现有 droiddeck_ahb_v1 到 SurfaceControl 的
RGB 窗口直显路径。需要协商匹配的 gralloc RGB 缓冲、正确传递
acquire/release fence，并在有叠层或格式不支持时回到现有合成。
原版播放器用 P010 作为内部 GL 纹理，直接显示其 P010 解码缓冲
无法保留播放器的字幕、控件和合成结果。

### Wayland RGB AHardwareBuffer 直显实验（2026-12-04）

MaliBridge 识别 banner_ahb_v1，原生合成器已有的同布局
droiddeck_ahb_v1 使用不同的全局名称。试验包在现有 v2 实现上
添加兼容名称，复用同一套接收句柄、合成和释放逻辑，不需要更改
播放器或重建 Guest ICD。平板实测协商到三个 3408×2030 线性
XR24 缓冲，AHardwareBuffer 格式为 BGRA8888（0x5）。单一不透明
表面通过 droiddeck_wayland_game SurfaceControl 层呈现。原生
日志在稳态记录连续零次 copy，没有对这些窗口帧做 ASL 二次合成。

原有隐式同步仍生效。合成器从 DMA-BUF 导出 acquire sync_file，
用 SurfaceControl 上一个缓冲的 release fence 决定归还。短轮
协议记录收到 634 次对应 wl_buffer.release，attach 到 release
为 52.69 / 59.72 ms（中位 / P95），之前的合成对照为
21.00 / 36.64 ms。试验移除显示 release fence 之后额外的软件
定时，直显仍约 25 fps。该结果只定位到显示缓冲归还时间明显
延长，未拆分 Android 事务、显示栅栏和客户端节拍各自的份额。

直显时 Android 截图可见视频、SRT 字幕和原版 mpv 播放 OSD。
启动同会话的 X11 xmessage 后，日志记录两个表面及软件窗口，
场景回退到 Vulkan 合成；弹窗退出后 SurfaceControl 重新显示。
此轮覆盖软件缓冲与多表面回退，未遍历所有 DRM 格式，也未验收
鼠标逐个点击播放器按钮。X11 和 Wayland 关窗后分别采样 157
和 155 个 FD，弹窗试验后为 157，均未残留窗口 DMA-BUF、
栅栏或测试 FIFO。黑屏检查采用 Android 实际截图抽样。

长跑使用同一段 3840×2160 HEVC Main10 60 fps、亮屏 120 Hz。
直显 66.07 秒内实际呈现 1684 帧，平均 25.47 fps、最低
5 秒 24.2 fps，EGL swap 中位/P95 为 25.73 / 29.76 ms。
完整循环末次采样的播放器掉帧为 645、668、668，解码掉帧计数
为 0，mpv/ASL 图形 CPU 为 23.15%/36.92%（单核 100%）。
X11 回归实际呈现 59.87 fps、最低五秒 59.4，Present Flip 为
59.83 fps。X11 完整轮末次采样掉帧 3，解码掉帧 0，
mpv/ASL 图形/Xwayland CPU 为 34.88%/44.08%/1.44%。

直显降低 CPU，但播放掉帧增加，试验未作为正式默认功能发布。
平板已恢复正式 P010 APK。实验补丁
experimental-wayland-ahb-layer.patch 叠在 ASL 合成器停止等
本地补丁之后；experimental-wayland-ahb-release.patch 是其上
去掉额外软件定时的独立对照。两份均是隔离验收代码，直显模式只在
试验构建全局启用。播放器、系统权限和 Venus 未改动。

恢复正式版后，按同样的 EGL 探针和 SurfaceFlinger 采样脚本重跑
66 秒，得到下表。两轮均用内部 P010 直出硬解。

| Wayland | 实际呈现平均 / 最低 5 秒 | EGL swap 中位 / P95 | 完整轮末次观测掉帧 | mpv / ASL 图形 CPU |
| --- | ---: | ---: | ---: | ---: |
| 正式合成 | 46.80 / 41.6 fps | 13.09 / 18.22 ms | 226、250、251 | 30.03% / 44.64% |
| AHardwareBuffer 直显（栅栏后无额外软件定时） | 25.47 / 24.2 fps | 25.73 / 29.76 ms | 645、668、668 | 23.15% / 36.92% |

最后的正式版关窗采样为 155 个 FD，恢复自动 GPU 后端并关闭
测试用视频兼容开关。试验采用本地 ASL-Native c6169cb 工作树
和已验证过关窗的编译对象增量构建。

### Wayland 直显释放栅栏和三／六缓冲对照（2026-12-05）

在上一轮直显与取消额外软件归还定时的两个实验补丁之上应用
experimental-wayland-ahb-fence-probe.patch。SurfaceControl 事务
记录当前 token 和 compositor latch，事务完成回调同时记录上一
张缓冲的 release fence，Wayland 记录同 token 对应的 wl_buffer
ID。单独的信号轮用 dup 后的 fence FD 观察可读事件，原归还路径
照常导入栅栏，诊断 FD 在事件处理或会话退出时关闭。

同一段 4K60 HEVC Main10，亮屏 120 Hz，三与六缓冲由同一版隔离
ICD 提供。六缓冲在 Wayland CreateSwapchain 时将实际分配数
下限临时改为 6，三缓冲用原下限。两轮实际协商到的三个或六个
BGRA8888 缓冲均为 3408×2030，完成对照的缓冲 ID 均为
46、48、50，六缓冲另分配的三个未进入显示轮转。

| 指标 | 三缓冲 | 六缓冲 |
| --- | ---: | ---: |
| Android 实际呈现平均 / 滚动最低 5 秒 | 25.82 / 24.8 fps | 25.69 / 24.4 fps |
| EGL swap 中位 / P95 | 24.79 / 28.28 ms | 24.89 / 28.78 ms |
| 提交到 latch 中位 / P95 | 4.36 / 5.06 ms | 4.38 / 5.05 ms |
| 提交到 Wayland 归还中位 / P95 | 50.42 / 51.53 ms | 50.49 / 51.52 ms |
| 本帧完成回调到收到上一缓冲栅栏所对应的后继回调，中位 | 41.54 ms | 41.58 ms |
| 完整轮末次采样的 mpv 掉帧 | 644 | 643、669 |
| mpv / ASL 图形 CPU（单核 100%） | 23.30% / 35.83% | 23.39% / 35.76% |
| 关闭后 FD | 155 | 157 |

基准与六缓冲分别有 985、1368 个相同 token 的完整链路样本。
后继事务的完成回调到 Wayland 归还合计不到 1 ms（按两段的中位
值）。旧缓冲主要占用在等待后继帧接替期间，扩大缓冲池未提升
提交速率。显示端回调时 release FD 可以尚未可读，原路径会先把
release fence 导入 DMA-BUF，再发 wl_buffer.release。独立
信号轮观察到 625 个可读事件，归还通知到可读中位 6.32 ms、
P95 9.30 ms。623 个同 token 后续提交全部发生在可读之后，
最短间隔 8.86 ms。该时间为事件循环观测时间，内核未通过
SYNC_IOC_FILE_INFO 提供可用信号时刻。

Android 实际呈现从 SurfaceFlinger 的直显层采样。信号轮 605 个
事件可在 ±5 ms 找到最近的实际呈现，信号观测中位比该时间晚
1.18 ms。SurfaceFlinger 采样没有同一 token，不能将这个最近
时刻当成严格的一对一配对。

回归：X11 实际呈现 59.53 fps，最低五秒 58.2，常规 EGL swap
中位 2.42 ms。X11、独立软件弹窗回退和直显恢复均抽样有画面；
回归后 FD 155、157，未见窗口缓冲、栅栏或测试 FIFO 残留。
所有轮次解码掉帧计数均为 0。没有证据支持增加默认缓冲数，
探针和六缓冲都只用于隔离验证，已恢复正式 P010 APK 和自动
GPU 后端。播放器和 Venus 未改动。

### Zink Wayland Present 重复等待（2026-12-05）

在同一个直显试验 APK 上用 VKBRIDGE_WSI_AHB=0 走普通 Vulkan
合成，和 RGB AHardwareBuffer 直显作对照。隔离 ICD 用
CLOCK_MONOTONIC 给取图像、等待可用图像、vkQueueSubmit、
vkWaitForFences、渲染完成等待和 Wayland FIFO callback 分段，
只写超过 0.1 ms 的事件，以 EGL swap 入口和返回归并。

| 修复前分段，中位 / P95 | 普通合成 | 直显 |
| --- | ---: | ---: |
| EGL swap | 11.98 / 14.10 ms | 13.70 / 17.73 ms |
| swap 内 vkWaitForFences | 9.22 / 11.66 ms | 10.36 / 14.72 ms |
| 取图像超过 0.1 ms | 13 / 1398 次 swap | 33 / 1229 次 swap |
| MaliBridge Present 后的工作线程渲染栅栏 | 0.26 / 0.46 ms | 0.26 / 0.47 ms |

没有记录到超过 0.1 ms 的 Wayland FIFO callback 等待。Zink
kopper_present 在隐式同步分支先提交一个等待渲染信号量的空
批次，再在 queue_lock 内同步等 fence，随后把等待信号量从
Present 请求中移除。MaliBridge Wayland 的 DMA-BUF 路径本身
接受 Present 信号量，在工作线程上等渲染完成才 attach；非异步
分支同样通过 vkb_wsi_wait_rendering 消费该信号量。

experimental-zink-malibridge-wayland-present-sync.patch 在
ASL_MALIBRIDGE_WSI_SYNC=1 且 KOPPER_WAYLAND 时将同步责任
交给 MaliBridge。保留 Vulkan Present 的等待信号量，不提前
交付缓冲。X11 保留原同步分支。该开关仅用于显式选中 MaliBridge
的隔离试验，正式 APK 尚未设置。使用 Ubuntu 现有 Mesa 26.3.1
构建的 gallium 目标，已验证编译和应用补丁，已构建库保留在
build/malibridge-wayland/libgallium-26.3.1.so。

同一段 4K60 Main10 原版 mpv 长跑，候选使用正式 MaliBridge ICD、
轻量 EGL 探针和 Android SurfaceFlinger 采样：

| 修复后 | EGL swap 中位 / P95 | 缓冲就绪平均 / 最低 5 秒 | 完整循环末次观测掉帧 | mpv / ASL 图形 CPU |
| --- | ---: | ---: | ---: | ---: |
| Wayland 直显 | 2.44 / 4.12 ms | 59.76 / 58.8 fps，61.84 秒 | 3、0、0 | 32.12% / 36.10% |
| Wayland 普通合成 | 2.57 / 3.98 ms | 59.83 / 59.0 fps，36.72 秒 | 2 | 33.76% / 42.60% |
| X11 | 2.49 / 3.96 ms | 59.78 / 59.0 fps，22.52 秒 | 4 | 38.05% / 37.00% |

本轮 SurfaceFlinger 实际呈现列只提供一个不同值，表中使用
第三列的缓冲就绪时间。X11 Present Flip 平均 59.47、最低
五秒 58.0 fps。解码掉帧计数为 0。直显长跑启动阶段截图尚无
画面，补充测试的稳定播放截图和关闭测试弹窗后的截图有视频。
测试弹窗出现回退合成，关闭后恢复直显。普通合成和 X11 的
抽样画面也正常。三条路径及弹窗测试关窗后 FD 为 155–157，
未见窗口缓冲或同步栅栏残留。平板已恢复正式 APK，播放器、
系统权限和 Venus 未改动。

### 真实呈现验收与正式 MaliBridge 集成（2026-12-05）

在小米平板亮屏、窗口报告 120 Hz（X11 测得 119.97 Hz）时，
用 experimental-wayland-ahb-actual-present-probe.patch 采集
ASurfaceTransactionStats_getPresentFenceFd。该补丁叠在上一轮
直显和 fence 探针后，诊断端异步等待每个带缓冲标识的 Android
呈现栅栏可读，记录 CLOCK_MONOTONIC。此处取的是显示事务呈现
栅栏信号的观测时刻，未使用 SurfaceFlinger 缓冲就绪列。
按 4 ms 合并相邻信号的复算得到同一帧数和最低五秒结果。

使用同一 3840×2160 HEVC Main10 60 fps 视频、原版 mpv、玄戒
P010 和 Zink 修复。排除前两秒，71.27 秒内采得 4261 次有效
呈现信号，平均 59.77 fps，滚动最低五秒 58.8 fps。三个完整
循环最后一次采样的播放器掉帧为 1、0、0，解码掉帧计数为 0。
EGL swap 中位/P95 为 2.44/4.37 ms，mpv 和 ASL 图形进程 CPU
为 33.59% 和 37.83%，以一逻辑核为 100%。统计来自带探针的
验收 APK，正式 APK 不带逐帧探针。

正式 APK 单独打包修复版 MaliBridge Gallium。图形会话只有在
运行时探测实际选中 MaliBridge 后才设置 ASL_MALIBRIDGE_WSI_SYNC，
Mesa 仅在 KOPPER_WAYLAND 将同步交给桥接。Android 窗口同一个
后端快照开启零拷贝，只有协商到受支持 BGRA8888 且场景为单一
不透明窗口时走直显。原生补丁
dependencies/patches/native/asl-malibridge-wayland-direct.patch
叠在 ASL 合成器关停补丁之后。

正式 APK 覆盖安装后，走正常应用入口回归。mpv 的 maps 指向
opt/asl-gpu/malibridge/libgallium-26.3.1.so，原生日志确认直显。
40 秒视频回归中稳态三个 10 秒内提交到直显层分别为
600、595、600，播放器完整轮观测掉 1 帧，后续为 0。
正式 X11 模式平均 59.80 Flip/s、最低五秒 59.4 Flip/s。
同一会话打开软件弹窗时回到合成，关闭后恢复直显。两条路径与
弹窗恢复均有视频截图，未见黑屏。关闭后 FD 为 155、157、157，
未见窗口缓冲、栅栏或测试 FIFO 继续持有。测试结束关闭窗口，
恢复自动 GPU 后端和关闭视频兼容开关。播放器和 Venus 未改动。

### 正式 APK 播放器与浏览器回归（2026-12-05）

小米平板亮屏，正式 APK SHA-256 4C28E26B924C8A36EF8B97317D2A109B79B7C4EEA544AF329EDC196E3CEC5F42。
显式选择 MaliBridge 并打开编解码兼容。三款应用各运行约
一分钟，VLC 使用同一 3840×2160 HEVC Main10 60 fps，Firefox
及 Chrome 使用原 /tmp/asl-video-bench/clip.mp4（1080p60 H.264）。
沿用 VLC 的 X11 EGL/VA-API 选项、Chrome 原有硬解启动参数，
Firefox 使用干净临时配置和默认渲染路径。应用二进制未改。

| 应用 | 渲染 / 解码 | 掉帧和画面 | 应用 / ASL 图形 / Xwayland CPU |
| --- | --- | --- | --- |
| VLC 3.0.23 | Mali EGL X11，glconv_vaapi_x11，c2.xring.hevc.decoder 和 P010 gralloc 直出 | 约第 50 秒的轮内快照显示 680、丢失 37，循环重置统计。多次缺失 POC 参考帧、硬解提交失败和超过 5 秒迟帧，流畅性未通过 | 7.69% / 26.68% / 57.67% |
| Firefox | MaliBridge 的 Renderer 线程使用 Mali。VA-API 探测报 failed to open renderDeviceFD，本轮未启动玄戒 AVC 解码 | 页面计数 3836 帧、掉 26，未发现秒级视频停止 | 115.85% / 25.48% / 原生 Wayland |
| Chrome | MaliBridge GPU 进程和 c2.xring.avc.decoder，日志确认 Mali NV12 首帧 | 页面计数 3892 帧、掉 7，未发现秒级视频停止 | 34.88% / 41.56% / 2.73% |

CPU 由 Android top 样本统计进程组，100% 为单逻辑核，短时、未上榜
进程可能未计入。Android 九张播放抽样截图均有视频内容。
浏览器检测逐秒读取视频时间和帧计数，仅用于确认浏览器内部进度，
不用作实际呈现。三款应用的 SurfaceFlinger latency 实际呈现列
都只有一个旧时间值。另独立抓 145 秒 Perfetto，Firefox 与
Chrome 的目标 BLAST 层各记录 3072 条 PresentFenceSignaled，
但每层时间戳全相同，FrameTimeline 也没有持续的目标层实际帧
事件。因此三款的最低 5 秒真实上屏帧率均不能从本轮数据确认。
平板已恢复原 GPU 与视频兼容设置，测试窗口关闭，Venus 未参与。


### VLC 和 mpv 的 4K60 Main10 X11 对照（2026-12-05）

小米平板亮屏 120 Hz，MaliBridge X11，同一个
`/tmp/asl-codec-capabilities/hevc-main10-4k60.mp4` 循环播放。
使用系统 FFmpeg 8.0.4-3ubuntu2+asl3、原版 VLC 及 mpv，无音频。
两款均走玄戒 HEVC 硬解和 VA P010，播放器二进制保持原样。

- 原版驱动在 VLC 中持满 12 个 P010 直出租约。VA token 35
  成功入队后，下一次 `vaEndPicture` 返回 38
  （`VA_STATUS_ERROR_TIMEDOUT`），约 2.1 秒后 token 37 才能提交。
  随后出现缺参考帧和迟帧。30 秒对照中记录 13 次提交失败、
  23 次缺参考帧、最长迟帧 23.87 秒。同期 mpv 峰值持有 10 个租约，
  无提交失败或缺参考帧。
- ASL 宿主驱动把每个解码会话的 P010 直出租约上限从 12 调到 3。
  超额帧走已有的缓冲转写路径，转写后立即归还 `AImage`。
  VLC 和 mpv 都用同一预算，VA API 和播放器无需改动。
  此对照验证了放宽缓冲回收压力能消除秒级提交停顿。日志通过
  VA token 关联提交、租约、导出和释放，X11 Present 以 serial
  计数，尚无跨 VA token 和 Present serial 的逐帧关联。
- Xwayland 的 Present Copy 调用 `present_copy_region` 和
  `CopyArea`。同一 APK 内对照，VLC 的 3429 个完成事件全走
  Copy，mpv 为 3714 次 Flip 和 1 次 Copy。VLC 播放时，simpleperf 测到 Xwayland 使用 0.779 核，
  671 个 CPU 采样中约 94.8% 周期集中在 pixman 的三个相邻指令
  （+0x6fdb4、+0x6fdb0、+0x6fdac）。mpv 的 Xwayland
  为 0.019 核。上游 Flip 检查要求目标区域和顶层窗口匹配，
  VLC 日志显示 Qt 嵌入视频窗口。本轮未逐项标记 Flip 拒绝条件，
  保留该检查和 Copy 回退，避免遮挡、控件和浮层被错误绕过。

正式 APK SHA-256
`AD9ED80E9DDEE3FC0A582A8CF54FEAAA71F45E291C120901AFF81AE11CF7B022`。
每款约 60 秒，SurfaceFlinger 轮询对应独立窗口的 BLAST 层，
合并实际呈现时间列并去重。滚动五秒包含启动，括号为跳过前
两秒后的最低值。CPU 为 top 可见线程按进程组求和，100% 为
一逻辑核。VLC 统计会随循环重置，表格保留每轮最后一次快照。

| 播放器 | Android 实际层呈现平均 / 最低五秒 | 掉帧与解码错误 | 播放器 / ASL 图形 / Xwayland CPU |
| --- | --- | --- | --- |
| VLC | 57.44 / 52.8 fps（53.0） | 三轮快照分别丢 36、49、31 帧。播放期无 VA 提交超时，退出阶段 1 次 POC 1199，最长迟帧 220 ms | 14.1% / 66.5% / 73.0% |
| mpv | 58.74 / 48.8 fps（58.6） | 所有采样解码掉帧为 0，轮内播放掉帧最高 5，末次为 0 | 29.9% / 33.4% / 2.1% |

VLC 的秒级停顿已消失，距离持续 60 fps 仍受 Xwayland 像素复制
限制。后续应先记录实际 Flip 拒绝分支，再验证 X11 子窗口能否
用独立 Wayland subsurface 保留遮挡、字幕、控件和回退语义。
本轮范围限定在 MaliBridge X11，Firefox 和 Venus 未参与。



### Xwayland Flip 拒绝条件真机对照（2026-12-05）

小米平板亮屏 120 Hz，MaliBridge X11，沿用
`hevc-main10-4k60.mp4` 和上一轮 P010 租约修复。Xwayland
诊断 APK 只打开新探针。探针按每种原因的第 1、2、4、8……
次拒绝记录日志，避免逐帧输出干扰。补丁为
[0009](../../../xwayland/patches/0009-flip-rejection-trace.patch)，
已在平板 Ubuntu ARM64 从源码编译。

VLC 的视频子窗口 XID `0x800001` 为 3408×1710，顶层
`0x600005` 为 3408×1926。启动期一次 `pixmap-size`，
播放期从第 1 到第 2048 次采样均为 `toplevel-region`，对应
`RegionEqual(present_window->winSize, toplvl_window->winSize)`。
此处后续 Flip 会把整个 pixmap 挂上顶层 Wayland surface。
保持 Copy 才能继续用原有 X11 裁剪和合成处理控件和遮挡。
异尺寸子窗口的直交需要独立 surface，并验证裁剪、叠层、
重叠时回退、缓冲归还和 X11 像素读回。参考
[Xwayland Present 实现者的 XDC 说明](https://xdc2018.x.org/slides/presentation_gsoc_project.pdf)。
这轮只新增探针并验证已有的 Copy 保护，无新的直交路径。

| 播放器 | X11 Present 完成 | Android 实际呈现均值 / 最低 5 秒（稳态） | 播放器掉帧 | 播放器 / ASL 图形 / Xwayland CPU |
| --- | --- | --- | --- | --- |
| VLC | 3433 Copy | 57.57 / 51.4（53.4） fps | 各轮末次快照 53、23、32 | 16.0% / 51.7% / 74.6% |
| mpv | 3715 Flip | 58.91 / 50.0（59.0） fps | 解码 0，轮内播放最多 4 | 28.8% / 33.8% / 3.3% |

两款各运行约 60 秒。VLC 本轮无 VA 超时或缺参考帧错误，
最长迟帧 196 ms。mpv 的两个拒绝只出现在启动期，
原因为 `pixmap-size` 和 `no-shell-surface`。
面板统计来自 SurfaceFlinger 独立 BLAST 层实际时间戳去重，
稳态排除首个有效呈现后的两秒。CPU 为 Android top 线程汇总，
100% 为一逻辑核。Firefox、Venus 及播放器二进制未参与改动。


补做 VLC 全屏正对照。启动期视频与顶层高度分别为 2031 和
2030，出现两类拒绝各一次。布局稳定后记录 667 次 Flip、
0 次 Present Copy，复现同一播放器在窗口覆盖条件满足时的
既有直交路径。测试完成关闭窗口，恢复正式 APK 和原设置。


### 窗内 DMA-BUF 子 surface 试验（2026-12-05）

[0010](../../../xwayland/patches/0010-experimental-child-subsurface-present.patch)
在 Xwayland 进程设置 `ASL_XWAYLAND_CHILD_FLIP=1` 时允许不占满
顶层的 X11 子窗口走 Wayland subsurface。只接收已导入的线性
24 位 DMA-BUF，要求子窗口为叶节点、完整可见、边界位于顶层内部，
且与顶层使用同一 X11 backing pixmap。遇裁剪或无法提交时销毁
子 surface 并走原 Present Copy。子 surface 使用自己的 frame
callback，Wayland 归还后才让运行中的 Present 事件返还 pixmap。
已有顶层 Flip 保留原路径。

平板 ARM64 原地构建实验 APK，亮屏 120 Hz 后在 MaliBridge X11
用同一段 4K60 Main10 无音频循环，各约 60 秒。实际呈现来自目标
BLAST 层去重后的 SurfaceFlinger 实际时间，稳态跳过首个有效时间后
两秒。CPU 为 top 可见线程按进程组求和，100% 为单逻辑核。

| 播放器 | X11 Present | Android 实际呈现均值 / 最低五秒（稳态） | 掉帧 | 播放器 / ASL 图形 / Xwayland CPU |
| --- | --- | --- | --- | --- |
| VLC | 3395 Flip，0 Copy | 57.57 / 52.0（53.4）fps | 三轮末次快照 37、46、42 | 16.9% / 52.7% / 2.9% |
| mpv | 3715 Flip，0 Copy | 58.84 / 49.4（58.2）fps | 解码为 0，轮内播放最高 4 | 34.3% / 36.9% / 2.7% |

VLC 无 VA 超时或缺参考帧，最长迟帧 218 ms。对上一轮 Copy，
实际帧率仍约 57.6 fps，Xwayland 平均 CPU 从 74.6% 降到 2.9%。
首次跑分时 scrcpy 关闭了物理显示，实际时间列只有单一历史值，
因此亮屏重跑，废弃首轮呈现统计。

单独启用 Wayland 协议跟踪并加载外部 SRT。用同一顶层内的 X11
兄弟窗口遮住部分视频，Present 完成顺序为 Flip → Copy → Flip，
共 853 Flip、286 Copy。遮挡前、遮挡中、移除后截图确认字幕与
VLC 菜单栏和播放控件均可见。两次子 surface 生命周期内统计到
855 次 DMA-BUF 挂载、855 次对应的 `wl_buffer.release`。
关闭测试后恢复上一版正式 APK。Firefox、Venus 和播放器程序
没有参与修改。

补测 X11 读回。对 VLC 视频对应的 Qt X11 容器 `0x600014`
间隔约 1.5 秒执行两次 `xwd`，期间视频继续 Flip，16 MB
图像负载逐字节相同。实验路径绕开了 X11 backing pixmap 的
更新，X11 截图可读到旧帧。现阶段保持默认关闭。后续验收需
给读回提供一致的像素和缓冲所有权，并覆盖 Composite 捕获，
再纳入正式 APK。



### 子窗口直交的 X11 截图与 Composite 捕获（2026-12-05）

Xwayland 0010 保留最近提交的子窗口 DMA-BUF。Wayland 提前发出
release 时，活动帧仍保留读回引用。帧被替换或退出直交后，且
compositor 已归还缓冲，才通知 X11 客户端复用。GetImage 读取
正在直交的 X11 backing pixmap 时，先同步最近一帧，再在当前独立
X11 会话持续走 Copy。Composite NameWindowPixmap 也触发此回退，
同一个命名 pixmap 可持续异步读取。普通未捕获会话可直交。

中间实验版允许普通截图后继续直交。两次截图像素不同，Composite
三次读取也分别得到不同图像。Wayland 协议分别记录 659/659 和
355/355 次子窗口挂载与释放，两组均未发现 release 前重复挂载。
不过，亮屏测试把截图和遮挡组合时，VLC 两次抽样出现块状花屏。
旧 Copy 路径的同条件抽样未出现。最终版收紧为捕获后持续 Copy，
VLC 最终版截图像素继续更新，字幕、控件和遮挡前中后抽样正常。
初步结论只覆盖本轮所用码流、播放器和平台。

正式 APK SHA-256
`9d1d13d16c30e1aabe8e90643b3a2fae9bae15f64c328c9189a414cd27e160f3`，
预编译 Xwayland SHA-256
`0c7f101d154b41a97b308207ea342c8333e3f4e74e3f1dc3e8cccd6bb35b5ad5`。
ADB 已核对平板实际启动所用的 Xwayland。正式入口只在显式
MaliBridge X11 会话打开子窗口直交。

同一段 4K60 HEVC Main10，平板亮屏 120 Hz。两款各循环约
一分钟，实际呈现取目标 BLAST 层的 SurfaceFlinger 实际时间戳。
最低五秒包含启动，括号为排除首两秒后的稳态。Android top 按
可见线程聚合，100% 为一逻辑核，Xwayland 的低占用样本未必上榜。

| 播放器 | Present | Android 实际帧率平均 / 最低五秒（稳态） | 掉帧 | 播放器 / ASL 图形 / Xwayland CPU |
| --- | --- | --- | --- | --- |
| VLC | 3415 Flip | 58.49 / 55.2（55.2）fps | 三轮末次快照 30、46、45，无 VA 超时或缺参考帧 | 17.6% / 50.6% / 3.0% |
| mpv | 3717 Flip、1 Copy | 58.99 / 51.0（58.8）fps | 解码 0，轮内播放最高 3 | 29.3% / 32.8% / 3.5% |

额外测试 mpv 时，两次 X11 截图的像素负载不同，遮挡前中后字幕
可见，Present 走 Flip → Copy → Flip。VLC 无捕获的亮屏遮挡
抽样也确认字幕、菜单栏、播放控件及遮挡正常。播放器、Firefox
和 Venus 保持原版。


最终版 VLC 在无捕获遮挡组记录 859 Flip、295 Copy，遮挡
移开后恢复 Flip。Composite 捕获组在 385 次 Flip 后进入
761 次 Copy，同一命名 pixmap 三次读回像素哈希均不同，亮屏
抽样字幕、控件和遮挡正常。测试窗口均已退出，恢复 AUTO 和
关闭视频兼容，正式 APK 保留在平板。



### VLC 子窗口 Flip 的低谷与 ASL CPU（2026-12-05）

正式 MaliBridge X11，亮屏 120 Hz，VLC 和 mpv 各用同一段 4K60
HEVC Main10 循环约一分钟。SurfaceFlinger 采用目标 BLAST 层的
实际呈现时间，最低五秒稳态从首两秒后计算。

旧版 VLC 最低稳态五秒为 54.4 fps，窗口内 Android 呈现 272 次，
X11 Present 完成 268 次，VA 提交 286 次。第一轮 token 1200
到下一轮 token 1 相隔 810.4 ms，这段时间仍在交付和显示已在途
的帧。该五秒内最大实际呈现间隔 200.0 ms。新版最低稳态五秒
出现同一类循环空档，VA 间隔 785.1 ms，最长面板间隔 166.7 ms。
mpv 最低稳态五秒相应有 293/294 个帧事件。

对照诊断 APK 记录 MediaCodec 成功出帧的 token 和单调时钟。
两轮分别把 1200 和 1199 个输出匹配到同 token 的 VA 提交。
硬解 dequeue 阻塞中位数约 0.09～0.10 ms，P95 为 0.35～0.37 ms。
从 VA 提交到取出同 token 的中位数约 286 ms，包含重排、在途
队列和回收节拍。循环空档 792.1 ms。Wayland 协议侧独立按缓冲
ID 关联 attach 与 release。22 秒日志为 1154/1154，归还耗时
中位数 16.9 ms、P95 26.5 ms。42 秒跟踪为 2279/2278，截点保留
一帧。无同一缓冲 release 前重复挂载。提交 token、X11 serial、
Wayland buffer ID 及 SurfaceFlinger frame number 各自独立。
提交到编解码输出和挂载到归还可逐帧配对，其余阶段以同一单调
时钟窗口对齐，未声称跨这两组获得同一帧像素的完整时间线。

Flip 后的合成器统计仍为每 10 秒约 1200 个系统节拍、约 588 个
合成场景，均走 ASL 合成，原生栅栏等待平均 4.0 ms。Android top
的 VLC 图形进程中，部分解码桥线程继承 DefaultDispatch 名称，
该线程组可见负载约 26%，原生渲染线程约 7%，主线程约 5%。
simpleperf 的主线程样本包含 ART 反射查找。把 VSync 的 JNI 方法
查找和长整型参数装箱移到会话启动时，以绑定的 MethodHandle
派发，保留窗口类加载器隔离和关停锁。初版 Java lambda 被父类
加载器解析导致 JNI 绑定错误，已用 MethodHandle 替代并真机回归。

| 播放器 | 平均实际帧率 旧 → 新 | 最低五秒 含启动 / 稳态 旧 → 新 | 新版掉帧 | 播放器 / ASL 图形 / Xwayland CPU 旧 → 新 |
| --- | --- | --- | --- | --- |
| VLC | 58.24 → 58.28 | 54.4 / 54.4 → 51.8 / 55.2 | 轮内采样最高 39 帧 | 17.3 / 53.0 / 2.6% → 17.1 / 49.4 / 3.1% |
| mpv | 58.83 → 58.85 | 49.8 / 58.6 → 50.4 / 58.8 | 轮内播放最高 4，解码 0 | 30.9 / 33.1 / 2.2% → 30.4 / 35.6 / 2.3% |

这一对照没有证明整体帧率或两个播放器的图形 CPU 一致改善。
合成器仍需绘制 VLC 的父窗口控件和视频子层。正式 APK
SHA-256 `8A10924689124569D472494289360951B0A040C127AFEFD53EF4ED04FA406591`。
播放器、Firefox 和 Venus 未改。

最终 APK 的截图回归再次执行两次间隔约 1.2 秒的 X11 读回，
像素哈希不同，截图触发会话级 Copy。亮屏抽样中 VLC 字幕、
菜单栏、控制条和遮挡均正常。



### VLC 循环交接与 P010 转写缓存（2026-12-05）

在小米平板用同一段 4K60 HEVC Main10、MaliBridge X11 和玄戒
硬解测 VLC 两个完整的循环边界。VA 入口、MediaCodec 宿主线程
和首包使用同一单调时钟。下表为两个边界实测范围，单位 ms。

| 切换阶段 | 32 个目标上限 | 按活动捕获槽位缓存 |
| --- | ---: | ---: |
| 末包至下一轮首包成功提交 | 778.8–784.7 | 808.5–818.9 |
| 显式 EOS 排空 | 159.2–228.8 | 63.9–72.1 |
| 排空完毕到 VLC 请求销毁旧 VA 会话 | 463.3–533.5 | 629.6–637.2 |
| Guest VA 会话销毁 | 0.20–0.36 | 0.15–0.20 |
| Guest 销毁完成到开始初始化 | 20.7 | 20.5–21.2 |
| 新 VA 会话初始化 | 62.4–66.5 | 81.0–93.8 |
| 新 VA 会话初始化完成到首包提交成功 | 2.8–5.0 | 2.7–4.8 |

旧宿主异步释放耗时 76.5–79.6 ms，新版两轮 84.1–94.1 ms。
释放与新宿主初始化重叠，不能重复计入总耗时。尾帧排空缩短后，
VLC 仍等到本轮结束才请求销毁。两次结果不足以说明初始化
时间的差异由缓存改动引起。

VLC 每轮用 42 个转写目标 inode，原缓存仅保留 32 个，两轮
2092 次转写重新导入 2075 次。调整后两轮 2096 次转写共导入
84 次，每轮每个目标只导入一次。由同一解码桥线程的线程 CPU
时钟测量，P010 转写 CPU 中位数从约 4.88 ms 降至约 0.14 ms，
墙钟中位数从约 8.4 ms 降至 3.2–3.4 ms。缓存以现有捕获槽位
上限为界，槽位替换或释放时移除对应 Vulkan 导入，结束会话时
释放全部资源。缓存身份仍由 DMA-BUF 设备号、inode 和大小确定。
此路径服务所有使用该通用驱动的播放器。



正式 APK 亮屏 120 Hz，VLC 和 mpv 各循环约一分钟。
实际呈现取目标 BLAST 层的 SurfaceFlinger 时间戳。稳态五秒
排除前两秒。CPU 是播放器仍在运行时按 Android top 可见线程
汇总的样本，100% 为一逻辑核。VLC 结束后另有一次无播放器的
MediaCodec 线程瞬时样本，不计入播放均值。

| 播放器 | 实际帧率均值 | 最低五秒 含启动 / 稳态 | 掉帧 | 播放器 / ASL 图形 / Xwayland CPU |
| --- | ---: | ---: | --- | --- |
| VLC | 59.79 fps | 52.4 / 57.2 fps | 轮内快照最高 13，无 VA 提交超时或缺参考帧 | 20.3% / 32.6% / 2.9% |
| mpv | 58.89 fps | 50.4 / 58.6 fps | 轮内播放最高 4，解码 0 | 28.8% / 33.2% / 2.7% |

VLC 对上一版平均 58.28 fps、稳态低谷 55.2 fps、最高丢 39，
ASL 图形进程由 49.4% 降至 32.6%，继承 DefaultDispatch 名称的
解码桥线程占用从约 26% 降到约 5%。单独命名后的诊断线程
采样主要落在 MediaCodec 入队/消息回复、recvmsg 和系统库开销，
诊断线程仅有 63 个周期样本。VLC 仍全部走 Present Flip，循环
间空档依然存在。播放器、Firefox 和 Venus 未改动。
APK SHA-256 `896BCAE8A701DBA8BDCAC42BC28C97F0F6E7430B9C3E80EC9F6AEC31D6D54683`。


正式 APK 截图回归确认 VLC 两次 X11 读回像素哈希不同，
读回后切到会话级 Copy。遮挡前、中、后抽样字幕、菜单和控件
正常，未观察到块状花屏。测试关闭窗口，恢复 AUTO 和原视频
兼容设置，正式 APK 保留在平板。


### VLC 短片循环与无重编码连续播放（2026-12-05）

小米平板亮屏 120 Hz，正式 MaliBridge X11 APK
`896BCAE8A701DBA8BDCAC42BC28C97F0F6E7430B9C3E80EC9F6AEC31D6D54683`。
用系统 FFmpeg 的 concat demuxer 和 `-c copy` 将原始
3840×2160 HEVC Main10 60 fps、20 秒、1200 帧拼接五次，
得到单文件 100 秒、6000 帧。逐包 SHA-256 核对结果等于原来
的 1200 个哈希按顺序重复五次。VLC 用同一硬解和输出设置，
音频关闭，每组观察约 80 秒。通过隔离 VA 探针读取
`CLOCK_MONOTONIC`，X11 Present UST 与 Android BLAST 层
实际呈现时间放到同一时间轴。

| 短片边界 | 排空后 → 销毁 VA | 期间完成的 X11 Flip | 最后 Flip → 销毁 VA | 跨循环实际呈现间隔 |
| --- | ---: | ---: | ---: | ---: |
| 第一处 | 641.8 ms | 38 | 7.2 ms | 158.4 ms |
| 第二处 | 628.1 ms | 37 | 16.2 ms | 183.3 ms |
| 第三处 | 580.7 ms | 35 | 5.9 ms | 141.7 ms |

排空完成表示硬解结果已可用。之后呈现队列仍按原速送出视频，
直到 VA 销毁前 6–16 ms。约 0.6 秒主要对应尾段播放。
从最后一张 X11 Flip 到下一轮首包有 102–131 ms，包含
窗口/输入流循环交接和新 VA 初始化。Android 层在最后视频
Flip 之后还可能呈现控件更新，其事件计数不能逐个归给视频帧。

| 模式 | Android 层实际呈现均值 | 最低五秒 含启动 / 稳态 | VLC 掉帧 | VLC / ASL 图形 / Xwayland CPU |
| --- | ---: | ---: | --- | --- |
| 20 秒短片循环 | 59.92 fps | 56.2 / 56.2 fps | 轮内快照最高 14 | 20.0% / 33.3% / 5.3% |
| 100 秒拼接长片，观测约 80 秒 | 60.58 fps | 54.4 / 59.6 fps | 80 秒快照累积 17 | 18.0% / 29.5% / 2.7% |

稳态排除首两秒。Android 层呈现包含窗口控件等更新，均值
超过 60 不代表该码流解出更多视频帧。VLC 循环会重置掉帧统计，
不能直接与长片累计值相比。拼接的第 20、40、60 秒接缝附近，
两秒内分别有 120、121、121 次实际层呈现，最长间隔约 33.4 ms。
连续 VA token 1200、2400、3600、4800 到下一包的间隔分别为
16.3、13.7、18.6、18.7 ms。全段只有一个 VA 会话，无提交错误。



#### 正式包关闭逐帧日志复测

旧正式包关闭额外 VA 计时和 Present 探针后仍输出 P010 租约、
导出和释放日志。约 90 秒连续播放的平均层呈现 60.74 fps，最低
五秒 58.4 fps（稳态 59.2），播放器 90 秒累计掉 40 帧。
VLC / ASL 图形 / Xwayland CPU 约 18.2% / 29.7% / 2.9%。

把常规 VA 逐帧日志改成仅在 `ASL_VA_TRACE_RAW=1` 时启用，
ARM64 真机构建后接入正式 APK。实际加载的
`/opt/asl-codec/asl_drv_video.so` 与 APK 构件 SHA-256 一致。
最终 APK `87F60042ABE24ABAF19A699755DE730E3A89542E8C0D5E6F1F49D9E5A4F84609`。
正式会话日志确认不存在 P010 逐帧日志、VA 计时或 Present 日志。

同一长片再播放约 90 秒。平均 Android 层呈现 60.69 fps，
最低五秒 59.4 fps（排除首两秒仍为 59.4，排除首五秒为
59.8）。VLC 在 80 秒累计掉 19 帧，90 秒累计掉 20 帧，
测试主动停止后出现一次缺参考帧，播放期间无该错误。
VLC / ASL 图形 / Xwayland CPU 为 15.4% / 31.9% / 2.8%，
18 个播放采样中 Xwayland 有 15 次进入 top。多轮结果
未显示关日志能稳定提高帧率或降低 ASL 图形 CPU。

同一次 SurfaceFlinger 采样保留 frameReadyTime 和
actualPresentTime。最低五秒内最长呈现间隔 66.66 ms，
对应缓冲就绪间隔 68.00 ms，间隔两端就绪到呈现分别为
11.93、10.59 ms。该断档在缓冲就绪前形成。覆盖这段的
ASL 统计报告合成平均 4.12 ms，最长 16.66 ms，约 120 Hz
节拍，无缓冲池丢帧。未定位到可单独修复的驱动瓶颈，
现有 GPU 同步、解码和窗口路径保持原配置。关闭测试窗口，
恢复 AUTO、原视频兼容设置及物理屏幕关闭状态。



### VLC 最终一次帧间隔定位（2026-12-05）

用同一 100 秒、无重编码 4K60 Main10 长片，平板亮屏 120 Hz。
隔离诊断 APK 在 Xwayland 记录 Present 请求进入服务端的时间、
serial 和子 surface 的 wl_buffer ID，并在 ASL 记录相同 ID
的 commit、合成开始结束，以及 Vulkan 栅栏等待。SurfaceFlinger
保留同一独立窗口层的就绪与实际呈现时间。可核对的帧以缓冲 ID
和单调时钟关联，Android 层用对应的就绪时间匹配，控件帧无子
surface ID 时不强行归属。诊断库、Xwayland 和日志只用于隔离 APK。

先前约 66.7 ms 的稳态断档在本次诊断轮未复现。最长实际呈现
间隔为 50.01 ms，出现在首个有效呈现后约 6.98 秒。它与前后
两个连续 X11 serial 355、356 的 40.38 ms 请求间隔相邻。
两个请求到子 surface 挂载均约 0.01 ms。后一个子 surface
挂载到 ASL 处理 commit 用了 13.01 ms。该窗口中靠近
下一次 Android 帧就绪的 GPU 栅栏等待约 1.46 ms。
下一次 Android 层更新缺少可关联的子 surface 合成记录，
因此这条只作时间窗口证据。

另有四处约 41.7 ms 的断档可以完整关联到视频子 surface：

| X11 serial | Android 实际间隔 | X11 请求间隔 | 子 surface 挂载间隔 | ASL 合成开始间隔 | 后帧合成 / 栅栏 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 286 → 287 | 41.67 ms | 36.05 ms | 36.03 ms | 41.40 ms | 4.56 / 3.80 ms |
| 3338 → 3339 | 41.68 ms | 38.08 ms | 38.11 ms | 41.29 ms | 5.10 / 4.28 ms |
| 3386 → 3387 | 41.69 ms | 33.34 ms | 33.39 ms | 41.65 ms | 4.44 / 3.68 ms |
| 4827 → 4828 | 41.69 ms | 37.21 ms | 37.21 ms | 41.96 ms | 4.07 / 3.36 ms |

四处间隔主要在 Xwayland 收到下一次 Present 请求前形成。
随后等待一次合成节拍会拉长间隔，GPU 栅栏只用约 4 ms。
服务端时间戳无法进一步区分 VLC 自身准备、Mesa 提交或 X11 客户端
传输。没有确认可修复的驱动瓶颈，正式 APK 保留现有优化。



正式 APK（SHA-256
`87f60042abe24abaf19a699755de730e3a89542e8c0d5e6f1f49d9e5a4f84609`）
关闭探针复测 91 秒。Android 层呈现均值 59.99 fps。最低五秒
含启动为 52.2 fps。去掉前两秒，用完整采样尾部计算为 58.0 fps，
最慢窗口始于 85.99 秒。用前 80 秒与上一轮等长稳态区间比较，
最低五秒为 59.6 fps。90 秒 VLC 快照累计丢 23 帧，无解码错误。
VLC / ASL 图形 / Xwayland 分别为 19.0% / 30.0% / 2.8% 的
单核 CPU。尾段 75.04 ms 间隔对应就绪时间相隔 77.71 ms。
正式包下该事件没有帧级探针，无法进一步归因。

MaliBridge 的 10 秒合计记录显示外部图像分配、格式查询和
客户端栅栏均产生桥接往返。合计记录无法定位到上述单帧，
本轮不改变缓冲、同步或导入语义。播放器、Firefox、Venus
保持原样。关闭测试窗口，恢复 AUTO、原视频兼容设置和熄屏状态。
VLC 基础优化到此暂停。

