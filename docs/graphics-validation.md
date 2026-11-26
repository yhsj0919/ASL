# 单应用图形窗口验收

2026-11-25，ALR 0.9.0，Xiaomi M367FC / Android 17 / API 37，AVF Debian 13 ARM64。

本文保留 0.9.0 的单应用基线记录。0.10.0 已去掉默认降采样并接入每应用独立会话，当前状态见 [分辨率、DPI 与双窗口验收](display-validation.md)。

## 安装路径

基础初始化保持原有 7 步。图形组件在“应用”页单独按需安装，页面标明第 1 步正常关机、第 2 步下载、第 3 步启动用户服务；安装日志在内置终端查看。已有用户文件保留。

首次 apt 下载 55.3 MB，增加约 244 MB：tigervnc-standalone-server、matchbox-window-manager、x11-apps、xterm、xauth、python3、fonts-dejavu-core 及依赖。未安装 XFCE、GNOME、桌面面板或桌面文件管理器。安装大小随 Debian 更新和已有软件变化，以 apt 输出为准。

## 真机通过

- 图形服务以初始化账户 alr 运行，输出 ALR_GRAPHICS_READY；主导航为看板、终端、应用。
- XTerm 在独立 Android 任务中打开，实际输入 `echo ALR_GRAPHICS_INPUT_OK > ~/alr-graphics-check.txt`，再用 cat 读取成功。软键盘可显示和收起。
- 关闭 XTerm，返回主应用内置终端，读取相同文件得到 ALR_GRAPHICS_INPUT_OK，证明图形输入写入同一 Debian 用户文件系统，关闭窗口没有停止 VM。
- 关闭后可以打开 XClock，时钟正常绘制和更新。
- 将主应用置于系统浮窗后打开图形窗口，图形窗口也进入独立浮窗；调整任务边界后显示区域从 1050×1586 变成 1600×1011，XClock 随 Guest 分辨率变化重新布局。没有修改设备全局屏幕尺寸。
- 打开另一种应用时提示先关闭当前窗口，不悄悄结束现有应用。
- XTerm 输入 exit 后自动关闭 Android 窗口并返回应用页。修复退出时输入协程取消被误报为失败的问题，修复版真机复测通过。
- 更新 APK 并正常重启 VM 后图形组件直接复用，深色 XTerm 可读取之前的 ALR_GRAPHICS_INPUT_OK 文件，串口协议标记不再出现在图形终端。
- assembleDebug、24 项 runtime-core / runtime-avf / graphics-protocol 单元测试及 app lintDebug 通过，lint 无 Error。协议测试覆盖碎片化读取与像素转换、非法尺寸、越界矩形、尺寸消息后的帧解码。

本地截图位于忽略提交的 evidence/local：graphics-first-window.png、graphics-input.png、graphics-console-persistence.png、graphics-clock.png、graphics-resized.png。

## 当前边界

这是单应用 X11 显示会话，软件绘制并通过私有 vsock 传输 RAW 帧；每次只支持一个白名单应用。它尚未实现按每个 Linux 顶层窗口映射 Android 任务的混合模式，也未验收 GPU、视频、剪贴板、中文输入、音频或并行多应用。浮窗能力取决于 Android 固件，普通模式以全屏独立任务打开。完整桌面按用户要求暂缓。

实现设计参考仓库中的 Podroid VncClient 和 DroidNative WindowLauncher；本轮 RFB 协议与桥接代码为 ALR 新写。协议依据 [RFC 6143](https://www.rfc-editor.org/rfc/rfc6143) 与 [RFB 扩展](https://github.com/rfbproto/rfbproto/blob/master/rfbproto.rst)，显示服务选项参考 [Xtigervnc 手册](https://manpages.debian.org/trixie/tigervnc-standalone-server/Xtigervnc.1.en.html)。
