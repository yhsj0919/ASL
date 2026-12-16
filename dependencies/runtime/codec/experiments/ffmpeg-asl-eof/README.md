# FFmpeg 8.1.4 与 ASL VA-API

在 Ubuntu Resolute ARM64 中安装 Ubuntu FFmpeg 构建依赖和 glslang-tools。
运行 `sh build-ubuntu-8.1.4.sh`。source 中的 FFmpeg 8.1.4 来自
[上游 n8.1.4](https://github.com/FFmpeg/FFmpeg/commit/b591b1fc0f69af869a2462963b96ef8aeeb456b6)
的 Git 归档。Ubuntu 8.0.1 源码包仅用于提取、校验 debian 打包规则。
完整构建包含开发包、文档、扩展版和调试符号，APK 只打入标准命令行包和七个配套运行库。

补丁保留 HEVC 参数集、AV1 原始 OBU 和显式排空。H.264 有帧重排且驱动提供
vaASLDrainDecodeV1 时，输出队列额外预留两帧，受 H264_MAX_DPB_FRAMES 限制。
这样同步读回第一帧前能提交足够的输入。可能增加最多两个帧周期的输出延迟。
软解、无重排流和未提供该扩展的驱动沿用原逻辑。

## 显式排空与重置接口

正式 ASL VA 驱动提供 `vaASLDrainDecodeV1` 和 `vaASLResetDecodeV1`。
客户端用 libva 的 `vaGetLibFunc` 在已初始化的 VADisplay 上查询，
两个函数的签名均为 `VAStatus (VADisplay, VAContextID)`。调用方在
完成全部图片提交后通知排空。驱动通过 VDEC_DRAIN 排出剩余图像，
保留已填充的表面供客户端同步与读取。在解码再次提交前，客户端需要
显式重置或创建新的上下文。重复 EOF 请求返回第一次的结果。

seek 在暂停当前提交后走重置，映射到 VDEC_FLUSH。已经交付的表面
仍可供持有者读取，seek 前还在等待的表面会失效。上下文销毁独立
释放资源。未使用扩展的旧客户端仍使用原来的销毁时排空兼容行为。

`ffmpeg-8.0.1-explicit-drain.patch` 是基于同一官方归档的替代补丁，
它替代本页前述实验补丁。FFmpeg H.264 的空包分支在交付延迟帧前
调用显式排空。VA-API flush 回调调用重置。帧线程暂停后，也要对
线程池保存的硬件后端状态执行 flush 回调。补丁不需要写死驱动厂商
字符串。上面的 FFmpeg 构建和单轮、循环校验命令均适用。

同目录的 `seek-probe.c` 使用同一个 AVCodecContext，先读取 80 帧，
在有帧在途时 seek 到 0，取完 600 帧触发 EOF，再 seek 到 10 秒并
读取 300 帧。把探针源文件复制到 FFmpeg 源码树后，可用下列命令
构建和对照。校验日志含每个阶段的 PTS 与可见 NV12 MD5。

```sh
cc -O2 -Wall -Wextra -I. seek-probe.c -o seek-probe \
  -Wl,--start-group libavformat/libavformat.a libavcodec/libavcodec.a \
  libswresample/libswresample.a libavutil/libavutil.a -Wl,--end-group \
  -lva -lva-drm -lm -pthread -latomic -ldl
./seek-probe "$video" > seek-soft.txt
./seek-probe "$video" /dev/mali0 > seek-hard.txt
cmp seek-soft.txt seek-hard.txt
```


## 回归

升级前保存 ffmpeg -hide_banner 的 -encoders、-decoders、-formats、-filters 列表，
文件名去掉前导横线。升级后用新版开发头文件和系统库编译 seek-probe.c，
执行 `bash validate-system-ffmpeg.sh 600帧B帧视频 基线目录 探针路径`。
再用 validate-av1.sh 对比两个位深的样本。测试前开启 ASL 视频兼容。
