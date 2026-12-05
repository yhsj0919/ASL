# 分辨率、DPI 与双窗口验收

2026-11-25，ALR 0.10.0，Xiaomi M367FC / Android 17，AVF Debian 13 ARM64。

## 默认显示

图形视图按可用区域的实际像素请求 Guest 分辨率，移除原先 1600×1200 的降采样上限。全屏显示区域 3408×2010 时，Linux Xlib 读到相同的 3408×2010，而非缩小后放大。

默认按 Android 显示密度换算 DPI（densityDpi × 96 / 160），本机 400 对应 Linux 240 DPI。设置中的 75%、100%、125%、150%、200% 只改变 DPI，关闭再打开应用窗口后生效。100% 的实际 Xlib 样本：[3408, 2010, 361, 213]，按毫米换算约 240×240 DPI；125% 的样本：[3408, 2010, 289, 170]，约 300×300 DPI，像素分辨率保持不变。XTerm 字体随之变大，未降低画面像素。

浮窗调整后 Android 显示视图为 1600×1011，Xlib 样本为 [1600, 1011, 169, 106]，约 240×242 DPI。毫米整数取整带来少量差异，配置 DPI 仍为 240；字体大小没有随窗口长宽变化。Linux 收到尺寸变化后重新布局，Android 仅在等待新帧期间按比例显示旧帧。

## 双窗口与生命周期

- XTerm 与 XClock 使用独立 Android 文档任务，URI 分别为 alr://application/xterm 与 alr://application/xclock。
- Guest 中实际并存 Xtigervnc :1 / xterm 与 Xtigervnc :2 / xclock，分别使用 vsock 4061 / 4062，输入和尺寸独立。
- XClock 保持 PID 256、显示服务保持 PID 252；关闭再打开 XTerm 后，其新进程 PID 287、显示服务 PID 283，时钟进程没有被重启。两次 XTerm 连接分别验证了 240 和 300 DPI。
- 系统浮窗中的终端与背后的时钟可同时显示。每种应用当前最多一个窗口，再点同一入口返回原任务。
- XClock 保持上游绘制行为，没有专用裁剪、正方形强制布局或 Android 拉伸补丁。默认窗口管理器仍为 Matchbox；不承诺每个 Linux 程序的布局策略相同。

本地截图位于 evidence/local：display-native-xterm.png、display-probe.png、display-resized-probe.png、display-dpi300.png。原生分辨率通过 Linux Xlib 实际查询确认，非仅检查 Android 控件尺寸。

## 检查和边界

assembleDebug、28 项 runtime-core / runtime-avf / graphics-protocol 单元测试及 lintDebug 通过，0 项测试失败，lint 无 Error。新增密度换算、高分屏分辨率保留、分块解码跨行及后续消息对齐测试。验收后恢复自动 100% 缩放。

协议拒绝任一边大于 8192 或总计超过 3200 万像素的显示请求，不静默降低清晰度。RAW 软件绘制仍有带宽与 CPU 开销，尚未做高帧率性能验收。未实现任意 Linux 顶层窗口自动映射、同一应用多实例、GPU、音频或中文输入验收；完整桌面继续暂缓。

## 0.10.1 光标密度修复

补装 xcursor-themes、x11-xserver-utils 及依赖，本机下载 11.0 MB、增加 40.6 MB，后续启动复用。会话统一设置 whiteglass 主题、XCURSOR_SIZE = 24 × DPI / 96、core 光标主题与重采样，并用 xsetroot 设置根窗口箭头。240 DPI 对应 60 的主题标称尺寸；主题图像含透明边距和阴影，实际图像边长可能大于标称尺寸。

XTerm 需要显式配置 XTerm.cursorTheme，否则会主动关闭主题，依据 [XTerm 手册 cursorTheme](https://manpages.debian.org/trixie/xterm/xterm.1.en.html#cursorTheme)。XTerm 输入时还会隐藏鼠标，此时 XFixes 返回 6×13 的隐藏光标，不能当作可见指针尺寸。移动指针并等待显示后，XFixes 实测文字指针图像为 80×80，主题 whiteglass、标称尺寸 60；XClock 箭头同样实测 80×80。画面维持原生分辨率，没有通过放大整帧调整光标。

0.10.1 assembleDebug 与 lintDebug 通过。真机验证升级安装、下次启动不重复下载、箭头和文字指针显示；截图 cursor-clock.png、cursor-xterm-final.png 位于 evidence/local。
