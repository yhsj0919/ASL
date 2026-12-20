# Ubuntu 与终端构件

运行时发行目录和原生启动环境取自 ASL-Native 的 LinuxRuntimeInstaller 和 NativeGuest。APK 内含同一验证构建的 ARM64 libddexec.so、Ubuntu 内用的 libddnatv-hook.so，以及迁入的 ElfSeccompPatch。ddexec.c 与 DroidDeck-LICENSE 随此目录存档。原生 hook 源码来自 DroidDeck tools/nativeguest，ASL-Native 本地基线为 c6169cba808d82f4d247b00bf01827506c1db54d。

android 目录收录 Termux terminal-view / terminal-emulator 0.118.3 与 zstd-jni 1.6.0-2。使用 termux-native/rebuild.py 将匹配版本的 JNI 编译为 ARM64、16 KB 对齐的构件。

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

### X11 软键盘与 AT-SPI 命中验收（2026-12-06）

- QQ 登录页启动时密码框已建立 IBus 输入连接。再次点击同一个输入框没有新焦点事件，ASL 需要通过 AT-SPI 命中确认触点落在可编辑控件上。
- 空白处误弹来自 AT-SPI 返回的深层输入框跳过了网页文档节点。原生窗口边界使用逻辑像素，网页控件边界使用设备像素，直接使用原坐标会误命中。通用修复在 `x11-ibus.py` 中逐层检查直接子节点，在网页文档边界换算坐标，并确认触点落在实际可编辑控件范围内。
- 在小米平板上撤掉启动参数后，已确认图形会话总线的 `org.a11y.Status.IsEnabled` 为 true，另测 `ScreenReaderEnabled`，两种设置下 QQ 密码框均未触发键盘。实验设置已撤回。保留平板现有的 QQ 启动参数 `--force-renderer-accessibility`，通过 ASL 通用启动参数配置生效。
- 覆盖安装后从 QQ 正式图标打开，点密码框能弹键盘，收起后点空白处不误弹。Firefox 地址栏和 Mousepad 编辑区均能弹键盘。全程未输入密码或登录。
- 首次初始化和 APK 覆盖更新共用部署路径。每次创建独立 Linux 图形会话时，`UbuntuRuntime.openX11` 都会把当前 APK 内的 `assets/runtime/x11-ibus.py` 原子写入该会话目录，再启动输入桥。已有环境在重新打开窗口后加载新脚本。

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

## SysV IPC experiment

The tablet trace showed that ftok used an unmapped /tmp path. Calling public stat fixed key lookup. The next call, semget, triggered Android seccomp. sysv-sem-experiment.c uses guest-private files and does not invoke the blocked syscalls. Build with cc -shared -fPIC -Wall -Wextra -Werror -Wl,-z,max-page-size=16384 sysv-sem-experiment.c -o libasl-sysv-sem.so.

A tablet probe passed cross-process wait and release, IPC_NOWAIT, and SEM_UNDO after child exit. The WPS login panel still did not finish loading. The follow-up instrumented run confirmed successful SysV semaphore operations followed by matching Mojo bind/connect pairs and a CEF request for https://account.wps.cn/wps365pluslogin. The Android debug APK now stages libasl-sysv-sem.so and loads it through the shared graphical application launcher. It implements only a subset of semctl and does not implement semtimedop. The official WPS launcher initially stalled while the client repeatedly received ECONNREFUSED on a stale guest Unix control socket from earlier tests. With the obsolete socket removed after verifying that it had no listener, a cold launch through the original WPS icon rendered the WPS 365 sign-in form. All ten TCP ports 4700–4709 still refused connections while the form was visible. Firefox also rendered the same sign-in entry on the tablet. No credentials were entered and no automatic socket cleanup was added.

Graphical applications now get one private TMPDIR per session, shared by relaunches and child processes. The session removes it only when empty. Existing shared socket paths and non-empty temporary directories are left intact. Tablet verification with the WPS dock entry rendered the sign-in form with TMPDIR /tmp/asl.l5XovL, then rendered it again from a new TMPDIR /tmp/asl.CCDCnn after SIGKILL of the WPS client and browser host. Two follow-up tablet cycles used the ASL Close application action after dismissing the login dialog. The WPS main process, cloud helper and CEF host exited within the 3–4 second check window in both cycles. The original WPS launcher rendered the sign-in form after each cold start. Closing the login dialog alone kept the application alive.

The graphical hook applies nativeguest-exec-root-alias.patch after nativeguest-ordinary-user.patch. Executables passed via the configured Android root alias are normalized to the kernel root spelling before exec/spawn classification. On the tablet the original WeChat launcher reached WeChatAppEx execution and no longer emitted the old execvp ENOENT. The launched helper subsequently terminated with SIGTRAP, which remains under investigation.

An isolated, user-selected executable test injected one argument at execvp for an exact child path. The original WeChat icon was then tested using a temporary user desktop-entry override. WeChatAppEx received --no-sandbox and remained alive along with its renderer subprocesses. This was a device QA override, not a shared runtime default. The login screen was reached, and in-chat menu geometry and input were not validated because the account was left signed out.

WeChat login Wayland readback: the client declares geometry 700x950 with buffer scale 1. A sampled wl_shm buffer had visible content in the upper-left 280x380 and alpha zero in the sampled right and bottom regions. A touch in the transparent right area was delivered as a Wayland pointer click at approximately (565,256). Disabling Qt high-DPI scaling in the isolated comparison centered a 280x380 card but did not deliver the desired size. No global crop or scaling rule was deployed.

### V4L2 摄像头兼容

ARM64 的 libasl-camera-v4l2.so 基于 PipeWire 1.6.2 的 pipewire-v4l2/src（MIT），应用槽改动见 pipewire-v4l2-app-slots.patch。配套 camera-v4l2-compat.c 与 xcb-shm-compat.c 编进同一个预载库，供启用摄像头的图形会话打开虚拟 /dev/video0。原版 PipeWire Camera Portal 继续使用同一 ASL 发布源。源码出处 https://github.com/PipeWire/pipewire/tree/1.6.2/pipewire-v4l2/src

### Unix socket 路径别名

两个 NativeGuest hook 共用 nativeguest-unix-socket-root-alias.patch，图形版在普通用户和 exec 路径补丁后应用。补丁让 glibc 和静态 Go 在计算 Unix socket 的长度与短路径之前统一 Android 用户 0 的路径拼写。清理长路径时使用同一规则。新版 GCC 与 glibc 构建基础 hook 时，复用普通用户补丁中的未终止字符串告警选项和 openat2 头文件命名规避，保留基础 hook 的身份行为。

小米平板上，同一个 WPS 内嵌浏览器端点在融合模式服务端实际监听 803b1c471e0e73c9，KDE 客户端则尝试 e2e2366f94244bad 并收到 ENOENT。分别以 /data/data 和 /data/user/0 对同一地址计算得到对应键值。设置页也重复连接同一个端点。隔离补丁改用 803b1c471e0e73c9 后，KDE 客户端连接成功。诊断探针未进入 APK。

### 初始化与图形会话的兼容构件

两个 NativeGuest hook 已从固定源码重建，SHA-256 与 APK 原构件及平板安装文件一致。用 `bash build-nativeguest.sh <ASL-Native 源码目录> <输出目录>` 可复现构建。正式打包校验补丁和构件，Ubuntu 首次初始化及升级使用同一套图形组件安装入口。

KDE 与融合会话优先加载 Ubuntu glibc 配套的 libm。WPS CEF 自带的旧 libm 缺少当前 Ubuntu 的 Cairo、CUPS、ALSA 和 systemd 依赖的符号。平板上的依赖检查在加载系统 libm 后通过，测试期间无需替换应用自带文件。初始安装同时部署相机和通知所需的共享脚本，按原有开关按需启动。

### 静态 ELF 路径映射

ASL 正常终端按 ELF 的 PT_INTERP 区分静态程序，静态程序进入 APK 内的通用路径映射组件。组件使用 Linux 根目录内的私有 /tmp 和应用 cache 内的临时 socket 别名。动态程序沿用现有加载路径。

映射组件基线采用 ASL-Native c6169cba808d82f4d247b00bf01827506c1db54d 中 tools/proot 固定的 PRoot 源码和 talloc 依赖。Linux 构建机运行 build-static-elf.sh，传入 ASL-Native checkout 和输出目录。源代码的 GPL 许可见 PROOT-LICENSE。应用的两份补丁分别处理跨进程的长路径 Unix socket 和前台命令退出状态。
