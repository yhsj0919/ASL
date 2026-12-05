# Mali AHardwareBuffer → NV12 真机候选

此目录保留正式集成前的 Android 诊断代码。正式实现及构建说明见上级 codec 源码与 runtime README。以下构建步骤针对引入该补丁前的源码基线。

在临时检出或复制的 ASL 源码中，从仓库根目录执行
`git apply dependencies/runtime/codec/experiments/mali-ahb-nv12/venc-server.patch`。
用 Android NDK 的 glslc 编译 `ahb-to-nv12.comp`，指定
`-O -fshader-stage=compute --target-env=vulkan1.1`。将 SPIR-V 按小端
32 位字转换为名为 `nv12_shader` 的 C++ 常量数组，存为
`ahb_nv12_spv.h`。例如使用 Python 3 在 shader 目录下执行以下命令。

```sh
python -c 'import struct; b=open("ahb-to-nv12.spv","rb").read(); print("static const uint32_t nv12_shader[] = {"+",".join(hex(x[0]) for x in struct.iter_unpack("<I",b))+"};")' > ahb_nv12_spv.h
```

编译 `venc_server.cpp` 时将本目录加入 include 路径，并增加
`-lvulkan` 链接。使用 Android arm64 API 31 目标和 16 KiB ELF 段对齐。
隔离 APK 使用生成的 `libaslcodec.so`。启用 ASL 的视频编解码兼容模式，
从正式图形会话启动 FFmpeg。用同一源分别输出软解的
`format=nv12` 与 VA-API 硬解的 `hwdownload,format=nv12` 帧校验，
确认匹配后再运行浏览器。

候选只接受左上起点为零、可按四字节打包的 8 位 NV12 布局。由同步
AImageReader 取得解码缓冲，Android Vulkan 以外部格式和 identity
采样，Mali 写入原有 VA 线性 DMA-BUF。等待 Vulkan 队列完成后才归还
AImage，并允许原协议回复 VA 调用方。

每个解码实例复用一套转换、管线、描述符、命令池、命令缓冲和栅栏。
源图像用 AHardwareBuffer ID 查找，目标缓冲用 DMA-BUF 的设备和
inode 加长度查找，避免把重复使用的 FD 数字当作同一分配。两个
缓存均有上限，淘汰与销毁发生在上一笔 GPU 工作完成后。日志分别
记录对象准备（包括冷启动和缓存未命中）、录制加提交以及栅栏等待。
