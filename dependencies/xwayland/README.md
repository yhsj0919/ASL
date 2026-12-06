# ASL Xwayland

独立的 Linux ARM64 构建项目。xwayland-24.1.10 保存本地源码和原发布包的 COPYING，source.sha256 记录提取用发布包的 SHA-256。补丁来自相邻的 ASL-Native 验证项目。

在安装了 Meson、Ninja、C 编译器和 Xwayland 构建依赖的 Linux ARM64 环境执行 `bash build.sh`。它在独立临时目录顺序应用 0001、0003、0004、0005、0006、0007、0008、0009、0010、0011、0012、0013，保留源码基线。0002 为历史对照。产物为 build/Xwayland 和 build/redirect，也可传入自定义输出目录。Windows 下通过 Linux 构建环境执行脚本。

安装到 Linux 运行时的 /opt/asl-x11/ 后，由 ASL 的独立窗口会话启动。当前启动脚本参考 E:/ASL-Native/tools/linuxfs/overlay/usr/local/bin/droiddeck-asl-x11-session。

## APK 预编译包

prebuilt/arm64/opt/asl-x11 取自 ASL-Native 平板验证运行时。Xwayland 24.1.10 已更新为小米平板构建，采用 0001、0003、0004、0005、0006、0007、0008、0009、0010、0011。随附 redirect 和许可证，并用 SHA256SUMS 固定文件内容。它依赖兼容的 Ubuntu ARM64 用户空间。Android 首次启动先解包到 files/guest-overlay/opt/asl-x11，正式 Ubuntu 根目录安装和 X11 会话启动随运行时迁入。

## 纯 X11 浮层归属

0006 接在 0005 后。纯 X11 普通瞬态窗口使用 WM_TRANSIENT_FOR 关联 xdg_toplevel 父窗口。override-redirect 菜单优先用同一属性找归属，缺少该属性时在同一 X 客户端的顶层窗口中查找。菜单通过 xdg_popup 提交映射时的父窗口相对坐标。2026-12-01 使用小米平板的 ASL Ubuntu ARM64 构建并运行（GCC 15、Ninja 1.13.2）。纯 X11 探针验证了菜单在父窗口相对坐标 (180, 150) 显示、点击关闭，以及 360×220 瞬态对话框保留尺寸并居中。已将该 Xwayland 构件及 SHA-256 纳入 APK。动态移位、子菜单和更复杂的窗口关闭顺序尚未验证。

平板 Ubuntu 镜像使用开启 GLX 的配置时需安装 mesa-common-dev 提供 dri.pc。现有 Ubuntu 环境打开独立窗口时按 APK 校验值更新 Xwayland。以旧构件启动后已确认自动替换为新版，并用同一纯 X11 探针再次打开菜单和对话框。

2026-12-01 纯 X11 Mousepad 真机回归。平板内核 CONFIG_SYSVIPC 未启用，旧式 MIT-SHM ShmAttach 走 shmat 并报 BadAccess。ASL 的 Xwayland 启动参数停用 MIT-SHM，保留 Wayland shm 呈现和 DRI3 配置。以 GDK_BACKEND=x11 启动 Mousepad 后，文件菜单原位弹出，「打开最近使用的文档」子菜单在右侧展开，「另存为」在父窗口内居中，点击取消，未保存文件。

0007 将纯 X11 的 _NET_WM_WINDOW_TYPE_DIALOG 传给 ASL 合成器。合成器配套补丁按原生尺寸居中绘制无父启动对话框。小米平板真机用 GDK_BACKEND=x11 启动 Mousepad，确认恢复提示可点「是」，在同一 Android 窗口内进入主编辑器，恢复上一轮测试留下的正文和标签页。未保存文件。

0008 让启用线性 DRI3 的 -shm 会话绑定 linux-dmabuf v3。普通 X11 窗口继续支持共享内存，标准 DRI3 客户端可提交线性 DMA-BUF。小米平板按 README 的 ARM64 构建方式重编；正式包的 xdpyinfo 公布 DRI3 和 Present，Android 合成器记录 Chrome XR24 线性缓冲导入。

## Flip 拒绝探针

0009 从 Xwayland 进程启动环境读取 `ASL_XWAYLAND_FLIP_TRACE`。只在诊断会话设置该变量，按原因记录第 1、2、4、8……次拒绝，附带 XID 与窗口尺寸。探针不会改变 Flip 判定。正式预编译包包含探针，默认关闭日志。真机诊断结果见 [MaliBridge 测试记录](../runtime/gpu/malibridge/README.md)。

## MaliBridge X11 子窗口直交与捕获

0010 为线性 DRI3 DMA-BUF 建立独立 Wayland 子 surface。试验时在 Xwayland 进程启动环境中设置 `ASL_XWAYLAND_CHILD_FLIP=1`。应用的环境变量不会启用该功能。正式 APK 在显式选择 MaliBridge 的 X11 会话启用。直交只用于完全可见的线性 XRGB 子窗口。GetImage 读取正在直交的 backing pixmap 时，先同步最新子窗口帧，再让该独立 X11 会话持续回退 Copy。Composite 命名 pixmap 同样触发回退，使同一个命名 pixmap 可被异步读取。无捕获的会话继续直交。

0011 按 X11 的 _MOTIF_WM_HINTS 和 _GTK_FRAME_EXTENTS，在窗口建立时把系统装饰需求传给 ASL 合成器。自绘、对话框和 override-redirect 浮层维持原行为。

补丁 0012 读取 ICCCM 的 WM_NORMAL_HINTS。明确声明相同最小和最大尺寸的 X11 顶层窗口复用既有启动对话框路径，保留客户窗口尺寸。小米平板通过正式 APK 验证：带 KDE override 和 NORMAL 类型的 640×420 探针窗口保留原始尺寸，通过 Android 的关闭应用入口收到 WM_DELETE_WINDOW。微信登录后的各个弹窗待验证。

补丁 0013 由独立窗口启动脚本启用。已铺满输出的 X11 顶层窗口收到客户端缩小请求时保留当前尺寸，合成器发起的尺寸变更照常处理。小米平板用 WPS 自绘还原按钮验证：修复前从 3408×2190 缩为 3308×2090，修复后保持 3408×2190。
