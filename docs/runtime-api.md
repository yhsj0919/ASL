# Runtime API

`dev.alr.runtime` 不依赖 Android 或界面框架，公开 RuntimeBackend：

```kotlin
val runtime: RuntimeBackend = AvfBackend(applicationContext)
runtime.inspect()
runtime.start()
runtime.send("uname -a\r".toByteArray())
runtime.stop()
```

## 会话与控制台

- session: StateFlow<SessionState>，提供 STOPPED、PREPARING、STARTING、READY、STOPPING、FAILED，以及消息和下载进度。
- session.preparation：7 项准备步骤，分别标记待处理、进行中、已完成、已复用、已暂停或失败；下载项提供文件用途及预计大小。
- console: Flow<ByteArray>，原始控制台输出。调用方在启动前订阅，交给终端仿真器；不会把输出转换为预设命令结果。
- start(): 首次下载并校验引导资产和 Debian rootfs，准备磁盘后提交 VM 启动。函数返回代表 run 已接受，必须观察 READY 才表示进入 Guest shell。重复启动不会创建第二个 VM。
- send(bytes): 向 Guest 控制台写入任意字节，保留 ANSI、Ctrl、方向键和 UTF-8 语义。需要已连接的控制台，写失败向调用方抛出。
- stop(): 日常 systemd 会话通过独立 vsock 4051 请求正常关机，最多等待 60 秒让 VM 自行退出，再删除元数据；超时报告失败，不自动强停。保留 root.img。首次准备取消或旧恢复 shell 使用原有停止路径。
- inspect(): 检查当前应用身份的 AVF 前置条件，返回 RuntimeReport；不是启动成功证明。
- configuration(): 返回保存的内存、磁盘容量、当前磁盘的最小允许容量及内存上限。
- RuntimeResources.mode 区分 AUTOMATIC / MANUAL。新安装的 configuration.resources 默认自动；configuration.automaticResources 提供按设备计算的推荐值。切换自动时调用 configure(configuration.automaticResources)，已有手动配置保持原值，扩容不缩盘。
- storage(): 返回 RuntimeStorage：逻辑 capacityBytes、实际分配 allocatedBytes、宿主 hostAvailableBytes 和 GuestStorage 的 totalBytes / availableBytes。Guest 数据通过独立 vsock 读取，guestIsLive=false 表示上次运行样本；读取失败提供 guestError，不从稀疏文件占用推算 Guest 空闲。needsExpansion 为低空间提示条件。存储查询不向终端注入命令。
- configure(resources): 仅在停机时保存资源配置，下一次启动生效；拒绝磁盘缩容和超出限制的内存。
- session.initialized: 基础环境安装状态，首次 shell 就绪后持久化；用于区分首次引导和日常主页。
- configureAccount(AccountCredentials): 停机时提交首次账户配置；用户名和密码验证后只暂存内存，启动后通过 vsock 4052 提交。Guest 完成创建并同步后持久化 accountUsername，清除待提交引用。已有账户不能用此 API 重设密码，应在 Guest 内用 passwd。
- configuration.accountUsername: null 时初始化界面要求输入用户名、密码和确认密码；session.username 为终端账户，session.systemd 标记 systemd 登录会话已就绪。
- session.network: GuestNetwork，提供 DHCP 分配的 address 和配置消息。只代表 Guest 已获取网络配置，不等于已验证互联网可达；与 Android 宿主网络统计分开。停止 VM 后清空，DHCP 失败时清空旧地址，后续成功续租会恢复。

挂起操作由后端切换到 IO 线程。启动下载可通过取消调用协程中断；app 的 RuntimeService 负责取消准备和后台运行，Activity 重建不会创建新会话。

## 模块边界

图形 API：`enableGraphics()` 在停机时保存按需安装标记；下次启动下载并配置组件。`configuration.graphicsRequested` 表示已请求，`session.graphicsReady` 表示 Guest 图形服务已监听，两者含义不同。安装失败仍可使用基础终端。

`configureDisplay(DisplaySettings(scalePercent))` 保存显示缩放，75%–200%，无需停止 VM，新打开的窗口生效。默认 Linux DPI = Android densityDpi × 96 / 160，100% 时本机 400 对应 240 DPI；缩放只改变 DPI，不减少像素。Android 报告的物理毫米不作为唯一依据。

`applications(): List<LinuxApplication>` 读取可见的已安装 .desktop 条目，返回稳定 id、名称、描述和 PNG 图标。`launchApplication(id, reuseExisting)` 通过 Gio.DesktopAppInfo 启动已安装应用。启用复用时优先根据 GTK 应用 ID 或 StartupWMClass 匹配现有顶层窗口，并返回窗口 ID。找不到现有窗口时启动应用，由窗口发现流程打开显示。桌面快捷方式使用此入口，Debian 停止时先启动前台服务。

`windows(): List<LinuxWindow>` 返回 Linux 窗口 id、标题、尺寸、根坐标、parentId、popup 和 modal。`openWindow(id, width, height): RuntimeConnection` 打开该窗口的帧连接，调用方负责关闭；`closeWindow(id)` 通过窗口管理协议请求关闭。连接结束仅结束显示，Linux 窗口生命周期单独观察；应用要求保存文件时窗口仍存在。

Guest 共享一个 Xtigervnc + Openbox 会话，用 XComposite 捕获每个窗口、XDamage 跟踪更新、XTest 转发输入；不发送整张桌面。4060 为 host CID 2 专用 JSON 控制（applications / launch / windows / close），4061 先接收窗口 id，再执行该窗口 RFB 3.8 握手。X11/RFB TCP 关闭，Xauthority 与内部 Unix socket 为私有文件。

`dev.alr.graphics.protocol` 公开 RfbClient / FrameSink，处理 RAW、DesktopSize、RichCursor、PointerPos 和输入；暂停更新后恢复时请求完整帧。`dev.alr.graphics` 公开 GraphicsController、LinuxApplicationDisplay、WindowViewport。默认原生像素，尺寸变化请求 Linux 窗口自行布局；上限每边 8192、总计 3200 万像素。菜单和 transient 对话框的尺寸由 Linux 应用决定。光标尺寸为 24 × DPI / 96，使用同一 Linux Xcursor 主题。

app 的 LinuxWindows 观察窗口：普通顶层窗口使用独立文档任务；managed transient 使用跟随父窗口的无外层标题栏 Activity；override-redirect 菜单使用不夺焦点的浮层，根坐标通过同一个 WindowViewport 投影到父窗口。后台暂停帧请求，回到前台请求完整帧。剪贴板通过 exchangeClipboard(text) 读写 X11 CLIPBOARD，传 null 仅查询，文本上限 256 KiB。Android 只在 Linux 图形窗口获得焦点时同步。当前没有音频和 GPU。

中文基础安装由 alr-language-setup 完成，安装 locales、fontconfig、文泉驿微米黑并生成 zh_CN.UTF-8，写入系统默认语言；/.alr-chinese-ready 标记成功。首次系统初始化调用，已有系统下次引导自动补齐。图形应用显式继承 LANG=zh_CN.UTF-8、LANGUAGE=zh_CN:zh；没有中文翻译的应用使用自身回退语言。Android 输入法提交文本按 Unicode 码点传给 Linux。

- GuestImageStore.prepare(diskGiB, progress) 返回 GuestImages，负责镜像下载、SHA-256、initrd 覆盖层和磁盘文件。GuestImageStore.storage() 提供宿主文件分配与空间统计，没有 AVF 或 UI 依赖。
- AvfBackend 实现 RuntimeBackend，内部 AvfApi 集中处理系统 API 反射。HiddenApiBypass 只开放当前进程的 AVF API 前缀，不修改全局策略。
- AVF 显式启用网络，Guest 的 alr-network 与 dhcp-hook 负责网卡、DHCP、路由、DNS 和续租。启动时通过内核参数同步 Android 时间，以便正常验证软件源签名和 TLS 证书。网络失败不阻止使用本地终端。
- TerminalController.append 接受输出，send 转发输入；ConsoleTerminal 把成熟终端视图嵌入 Compose。终端渲染器不持有 VM 句柄。
- AlrApplication 装配后端与终端，通过顺序输入队列连接 API。RuntimeService 持有启动和停止操作。

旧 testKernel API 已移除；早期内核验证留在历史文档，当前成功标准为实际 shell 操作。


