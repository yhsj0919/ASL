# ASL Xwayland

KDE 和融合模式共用 Debian 包 `xwayland` 提供的 `/usr/bin/Xwayland`。包基于固定的上游 24.1.15 源码，应用 0001 和 0003–0017。构建保留 DRI3、glamor 和 Wayland SHM，编译时禁用旧启动脚本原先禁用的 X11 MIT-SHM。

在 ASL Ubuntu ARM64 构建环境运行 `bash build.sh build`，然后运行 `strip build/Xwayland` 和 `bash package.sh build dist`。所得 Debian 包同时用于镜像软件包池和 APK 内已有环境升级，版本为 `2:24.1.15-0ubuntu0+droiddeck1+asl1`。升级只迁移已知的 ASL 本地 diversion。包配置成功后才清理 `/usr/bin/Xwayland.distrib` 与 `/opt/asl-x11/Xwayland`。融合模式使用的 redirect 辅助程序仍由新版包提供。

2026-12-11 小米平板覆盖安装验证。KDE 的 X11 xclock 显示并出现在任务栏，任务栏可展开应用启动器。融合模式从图标打开 Mousepad 并展开文件菜单。KDE 内外的 Xwayland 均由系统入口启动，dpkg 记录为补丁版且已锁定，旧副本已清理，用户主目录 inode 保持一致。ARM64 镜像流水线校验了包和两份镜像清单的版本。

正式 Ubuntu 镜像 `ubuntu-r1-asl-kwin1-xwayland1`（292,078,287 字节）与可选 KDE 桌面包（890,821,535 字节）独立发布。归档检查确认 Ubuntu 只包含一个 Xwayland ELF，KDE 桌面包无 Xwayland 副本。小米平板隔离实例从空环境完成下载、校验、中文支持、FFmpeg 和初始化检查。未安装 KDE 时已验证融合 X11；通过「桌面」页的 APT 安装 KDE 后验证了 X11 窗口、DRI3 和任务栏菜单。两种模式的进程映射指向同一个 ELF inode。APT 安装过程中切换到看板再返回，界面仍显示原任务，平板上只有一个 apt-get。另一次首装抓到 120 MB / 292 MB，桌面安装抓到了下载与软件包配置百分比。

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

### Ubuntu r2 镜像与独立 KDE 包

- ARM64 从 Ubuntu Base 重建。基础镜像仅含一份 `/usr/bin/Xwayland`，桌面归档无 Xwayland 副本。两个归档的 SHA-256 通过校验，Ubuntu 原始发行标识、`asl` 主机名及 KDE 包的 Breeze Dark 默认配置已直接核对。旧壁纸、Steam 游戏入口、旧主题入口和图标未出现在归档清单中。旧的内部兼容路径和 Debian 包版本后缀保留。
- 小米平板用空数据、独立包名下载和校验候选 Ubuntu 镜像，完整走到运行时就绪。内置终端实际读写成功，UTF-8、GNOME Keyring、FFmpeg 和 Xwayland 均已核对。
- 从同一环境的看板按需安装 KDE，APT 下载约 285 MB，KWin 与 Plasma 正常进入桌面。ASL 当前的按需安装使用 APT，独立 KDE 差量归档另做归档校验。
