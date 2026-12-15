# FFmpeg 8.0.1 与 ASL 显式 EOF 验证

补丁基于 FFmpeg 8.0.1 官方归档，SHA-256 为
`05ee0b03119b45c0bdb4df654b96802e909e0a752f72e4fe3794f487229e5a41`。
在独立源码树内执行 `patch -p1 < ffmpeg-8.0.1-asl-eof.patch`。
需安装 ARM64 Ubuntu 的编译工具和 libva 开发头文件。如下构建只用于验证。

```sh
./configure --disable-everything --disable-autodetect --disable-doc \
  --disable-debug --disable-ffplay --disable-ffprobe --disable-avdevice \
  --enable-vaapi --enable-hwaccel=h264_vaapi --enable-decoder=h264 \
  --enable-encoder=rawvideo --enable-demuxer=mov --enable-muxer=framemd5 \
  --enable-parser=h264 --enable-protocol=file \
  --enable-filter=hwdownload,format,scale,fps
make -j6 ffmpeg
```

在启用了 ASL 视频编解码兼容模式的 Linux 图形会话中，用同一素材运行。
分别以 `loop=0` 和 `loop=1` 复测。

```sh
./ffmpeg -stream_loop "$loop" -i "$video" -an -fps_mode passthrough \
  -vf format=nv12 -f framemd5 "soft-$loop.md5"
LIBVA_TRACE="va-$loop" ./ffmpeg -loglevel datetime+verbose -stream_loop "$loop" \
  -hwaccel vaapi -hwaccel_device /dev/mali0 -hwaccel_output_format vaapi \
  -i "$video" -an -fps_mode passthrough -vf hwdownload,format=nv12 \
  -f framemd5 "hard-$loop.md5"
cmp "soft-$loop.md5" "hard-$loop.md5"
```

隔离补丁只在 H.264 VA-API 且驱动厂商字符串为 ASL 时，
在 FFmpeg 收到空包并交付延迟帧之前结束当前 VA 解码上下文。
ASL 已有的上下文销毁路径向 MediaCodec 发送 EOS，已完成的表面
仍可读回。该实验验证排空时序。通用接入需要客户端可靠传递 EOF，
并将仅排空与销毁、seek 重置分开，避免依赖特定 VA 厂商字符串。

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

## 平板上的临时兼容入口

小米平板无普通应用可用的 V4L2 设备节点，普通 ASL 图形进程打开玄戒
私有解码节点返回 EACCES。当前验证改用上面的显式 EOF 补丁版 FFmpeg，
独立放在 ASL Ubuntu 的 `~/.local/bin/ffmpeg-asl-eof`。系统的
`/usr/bin/ffmpeg`、播放器及其动态库继续使用原来的安装。这个最小
构建只覆盖本次 H.264、VA-API 和帧校验场景，使用时需要开启 ASL
视频编解码兼容模式。

## 正式交付

ASL 用完整的 Ubuntu FFmpeg 包替换自带包，默认入口是
`/usr/bin/ffmpeg`。补丁和匹配的 FFmpeg 库由 ASL 一起构建、更新和验证。
不建议用户自行用 apt 或第三方包单独更新或覆盖 FFmpeg，以免丢失硬解排空补丁
或导致库版本不匹配。

使用 `sh build-ubuntu-packages.sh /path/to/ffmpeg_8.0.1-3ubuntu2.dsc`
在 ARM64 Ubuntu 构建环境中生成完整包。准备同目录下的 Ubuntu 源码包文件、
源码构建依赖。原始源码归档及 Ubuntu 打包文件保存在 source 目录。脚本沿用 Ubuntu 的打包配置及补丁，追加 ASL
显式排空补丁，以 `7:8.0.1-3ubuntu2+asl1` 生成与库配套的包。

正式包需在平板验证常规音视频功能、编码器/解码器/封装/滤镜覆盖，以及
带 B 帧的硬解单轮 600 帧、循环 1200 帧和 seek 回归。通过并安装正式包后，
删除临时的 `~/.local/bin/ffmpeg-asl-eof` 入口。等待超时不得用于判定 EOF。

## FFmpeg 8.0.4 构建

在 ARM64 Ubuntu 环境运行 `sh build-ubuntu-8.0.4.sh`。脚本读取
`source` 中的 8.0.4 上游源码及 Ubuntu 8.0.1 打包基线，校验
8.0.4 归档 SHA-256，应用 H.264 和 HEVC 排空、HEVC 参数集和 AV1 完整 OBU 补丁。
+asl4 使用 vaASLAv1ObuV1 协商原始 OBU 输入，需配套支持隐藏参考帧显示的 ASL VA 驱动。
运行 bash validate-av1.sh main8.mp4 main10.mp4 比较两种位深的单轮、循环和 seek。
APK 资源位于 app/src/main/assets/runtime/ffmpeg，版本和所有包必须一致。+asl3 预构建包留作回滚。
