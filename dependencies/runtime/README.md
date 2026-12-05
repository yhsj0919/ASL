# Ubuntu 与终端构件

运行时发行目录和原生启动环境取自 ASL-Native 的 LinuxRuntimeInstaller 和 NativeGuest。APK 内含同一验证构建的 ARM64 libddexec.so、Ubuntu 内用的 libddnatv-hook.so，以及迁入的 ElfSeccompPatch。ddexec.c 与 DroidDeck-LICENSE 随此目录存档。原生 hook 源码来自 DroidDeck tools/nativeguest，ASL-Native 本地基线为 c6169cba808d82f4d247b00bf01827506c1db54d。

android 目录收录 Termux terminal-view / terminal-emulator 0.118.0 与 zstd-jni 1.5.7-4，沿用 ASL-Native 使用的发布包。当前测试 APK 在小米平板显示一次 16 KB ELF 对齐兼容性提示，本机 getconf PAGE_SIZE 为 4096。还需把 16 KB 构件兼容性纳入正式发布验证。

### 16 KB ELF alignment

ASL keeps the Termux 0.118.0 terminal Java code and rebuilds its stock JNI source for ARM64 using NDK 29 and -Wl,-z,max-page-size=16384. Run termux-native/rebuild.py with the NDK clang path, terminal-emulator-0.118.0.aar and terminal-emulator-0.118.0-asl-arm64.aar. The source is from the Termux v0.118.0 tag and its license is kept alongside the build script. ASL packages ARM64 only, matching the Ubuntu runtime.

APK checks passed for all four ARM64 libraries. After dismissing the existing warning and cold launching the replaced APK, the Xiaomi tablet opened the Ubuntu terminal with no repeated warning and an in-terminal touch command created a file. The tablet's kernel uses 4 KB pages. A full Ubuntu session on a kernel using 16 KB pages has not been verified.

### Linux 图形应用翻译

Ubuntu 初始化保留中文 gettext 目录，在现有 APT 缓存包含对应版本时恢复被旧镜像过滤的中文翻译。X11 会话使用 libasl-gettext.so，把标准 gettext 翻译目录映射到 Ubuntu 根目录，供 glibc 的内部文件读取使用。此映射适用于调用 bindtextdomain 的应用。Mousepad 0.7.0-1 已在小米平板确认显示简体中文菜单。

从仓库根目录重编译 ARM64 构件：

```sh
clang --target=aarch64-linux-gnu -fPIC -O2 -shared -nostdlib -fuse-ld=lld \
  -Wl,-z,max-page-size=16384 -o app/src/main/assets/runtime/libasl-gettext.so \
  dependencies/runtime/gettext-path.c
```

### 纯 X11 中文输入

中文初始化安装 IBus、GTK 3 输入模块和 Python GI。X11 会话使用独立的 IBus 引擎及 XIM 服务，将编辑焦点传给 Android，并通过标准输入上下文发送 UTF-8 预编辑和确认文本。Android 与引擎之间使用独立的同 UID 本地连接。Wayland 客户端继续走现有文本输入协议。

2026-12-01 小米平板用 GDK_BACKEND=x11 启动 Mousepad，点击编辑区自动显示小米输入法，正文两行均写入中文。「另存为」中文文件名输入和退格通过，未保存文件。自由窗口调整至 2040×1470 后，用临时长文档确认触控从第 1 行滚到第 34 行附近，注入两个触点轻点后在触点附近显示右键菜单。测试后恢复设备原显示模式。

图形会话使用 libddnatv-graphical.so，通过 nativeguest-ordinary-user.patch 从上述基线构建。DDNATV_REAL_IDENTITY=1 使用 Android 分配的非零 UID/GID，停止对应用文件、进程和 Unix 套接字凭据的 root 转译。ASL 在 Ubuntu passwd/group 注册对应的 asl 账户。APT 和运行时安装继续使用原 hook。普通用户模式与 Android 应用本身的权限边界一致。

### MediaCodec 协议

codec/ 下的 venc_server.cpp 与 venc_proto.h 来自 DroidDeck 本地基线 c6169cba808d82f4d247b00bf01827506c1db54d，许可证见 DroidDeck-LICENSE。保留旧的 VDEC_PACKET/VDEC_RESULT，并加入独立提交、按捕获槽收帧、EOS 与 flush。新协议通过 VDEC_EVENT 回传 MediaCodec 输出 PTS。接收超时返回重试，客户端可在输入队列暂不可用时先收帧。捕获缓冲布局与原协议相同，仍需在 Linux 客户端接入标准 VA-API。

codec/decode_client.h 提供 Linux H.264 客户端 API。每个解码器连接由单一调用线程持有。输入为带 PTS 的 H.264 访问单元，输出为调用方选定捕获槽的线性 NV12 DMA-BUF。客户端返回独立 FD、可见尺寸、stride、行数、UV 偏移和总字节数。调用方持有导出 FD，并在消费者释放前避免重用该槽。可在 Ubuntu 内用 gcc -std=gnu11 -Wall -Wextra -Werror -O2 -shared -fPIC decode_client.c -o libasl_decode.so 构建。

### Mali AHardwareBuffer 转写

正式 VA-API 驱动用 VDEC_CONFIG_SURFACE 建立采用提交和收帧协议的
H.264 解码会话。Android 桥检查 Mali Vulkan、外部内存导入能力和
输出布局，成功启动 MediaCodec Surface 后复用转写管线与导入缓冲。
旧协议和启动探测失败继续走 MediaCodec 字节缓冲。转写失败的当前
会话会返回解码错误，同一桥服务上新建的解码会话回到字节缓冲。
Android 应用的视频编解码兼容开关控制整个桥的启用。

宿主源文件为 `codec/venc_server.cpp`，正式 APK 的 native 库用
Android NDK 29.0.14206865 编译为 arm64 Android API 35，链接
`mediandk`、`android`、`log`、`dl` 与 `vulkan`，ELF 段按
16 KiB 对齐。转写着色器位于 `codec/ahb-to-nv12.comp` 与 `codec/ahb-to-p010.comp`，生成头
`codec/ahb_nv12_spv.h` 和 `codec/ahb_p010_spv.h` 与源码一并维护。用 NDK glslc 的
`-O --target-env=vulkan1.1` 编译 SPIR-V，再按小端 32 位字生成头文件。
Guest 端在 Ubuntu ARM64 的 `codec/` 用 `make` 构建 VA 驱动。
APK 同时打包两端产物，更新 VDEC 协议时一起构建。

图形会话预加载的 libasl-net-if.so 源码为 network-interfaces.c。系统 if_nameindex 与 getifaddrs 遇到 Android 的访问拒绝时，通过 SIOCGIFCONF 和接口查询 ioctl 枚举可见的 IPv4 接口、索引、地址和标志。正常 netlink 结果优先，受限回退不推测 IPv6 地址。ARM64 构建命令为 cc -shared -fPIC -Wall -Wextra -Wl,-z,max-page-size=16384 network-interfaces.c -o libasl-net-if.so -ldl。
