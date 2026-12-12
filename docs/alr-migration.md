# ALR 行为迁移对照

以 E:/ALR 中运行过的代码和真机记录作为产品行为基线。Ubuntu、Xwayland 和 Android 合成器沿用新路线，验证以 E:/ASL 真机结果为准。

| 行为 | 旧 ALR 代码入口 | 新 ASL 验收与缺口 |
| --- | --- | --- |
| 独立窗口关闭 | app/LinuxWindowActivity.kt，guest/alr_x11.py 的 close 和 WM_DELETE_WINDOW | 移除固定 600 ms 强退。无改动关闭、待保存对话框及取消后继续编辑要分别测 |
| 菜单与对话框 | guest/alr_x11.py 的 override_redirect、窗口类型、transient 和原始坐标 | 保存能走通。菜单锚点、输入抓取和多层浮层待迁 |
| DPI 与输入 | guest/graphics.py 的 configure_density，app/LinuxWindowActivity.kt 和 graphics 包 | 统一 DPI 和基本键鼠已接。中文 IME、热切输入、鼠标拖拽及自由窗口需回归 |
| 快捷方式 | app/LinuxShortcuts.kt 的创建结果、恢复和返回 | Mousepad 从小米桌面打开、复用已开的窗口、关闭回桌面已验收。原生任务动画仍待测 |
| 默认应用与文件 | app/DefaultApplicationSettings.kt、DirectoryShareSettings.kt、FileShareActivity.kt，integration/files | 待迁。用 Android 文件打开和 Linux 另存为各测一次 |
| 剪贴板、通知与媒体 | integration/clipboard、notifications、audio、capture 和 guest/alr_integration.py | 待迁。参照旧版的双向数据流、设置开关和权限生命周期验收 |

关闭和浮层归属保持关联验收。能启动、出现首帧或者能通过快捷键保存，只覆盖对应步骤。

## 旧 ALR 设置页对照

源码入口为旧工程 app/SettingsPage.kt、DirectoryShareSettings.kt、MediaIntegrationSettings.kt、DefaultApplicationSettings.kt、OfflineInstallActivity.kt、ResourceSettings.kt。旧真机证据见 [设备互通记录](reference/legacy-avf/device-integration-plan.md)。

| 分组 | 旧版行为 | 新 ASL 状态 |
| --- | --- | --- |
| 基础环境、账户、设备诊断 | 基础环境在首次初始化与设置出现。设置显示普通用户名、passwd/sudo 说明；独立诊断入口 | 已有首次初始化、进度、自检、终端欢迎信息和版本摘要。普通账户、基础环境管理和诊断页待迁 |
| 外观 | Android 系统深浅色、独立窗口外壳和系统栏实时跟随 | 新 ASL 已真机验证窗口打开时切换深浅色；Linux 内容沿用应用主题。旧版向 Linux 工具包同步主题的行为待迁 |
| 图形与输入 | 原生、1440p、1080p、半原生；75/100/125/150/200% 界面缩放；自动/鼠标/触控输入 | 新 ASL 已有会话 DPI 与真实像素尺寸链路。显示档、手动缩放和输入模式设置待迁；重新打开窗口的生效行为需验收 |
| 运行资源 | 自动或手动内存和磁盘、停机扩容、显示宿主与 VM 用量 | 属于旧 AVF 后端。Ubuntu 原生路线只展示能实际读取或控制的资源。看板负责运行状态 |
| 剪贴板 | 双向文本，Linux 窗口聚焦时同步，开关可即时关闭并持久化 | 终端本地复制粘贴已有；图形窗口双向同步、焦点防回写及独立开关待迁。图片剪贴板列为后续 |
| Android 目录 | 全部共享存储和自定义目录，默认只读，可写、挂载、卸载、撤销授权；重启恢复授权和挂载。真机验证另存为、覆盖保存、WPS DOCX/XLSX 与文件锁 | 待迁行为。继续覆盖共享存储、SAF 和可移除 SD 卡，底层按原生 Ubuntu 验证 |
| 文件与默认应用 | Android 选文件或分享至 ASL，按 MIME 或关联应用打开；默认浏览器和文件类型处理，包括已打开应用跳转 | 待迁。Linux → Android 的文件分享曾暂缓，保留为后续，不加入只重复打开同一文件的入口 |
| 离线安装 | 设置中选 .deb；Android 文件管理器可选择安装到 ASL；显示名称、版本、架构后确认；支持 arm64/all、缺依赖诊断、取消和清理 | 旧版有代码，完整离线真机矩阵待验收。新 ASL 待迁为 Ubuntu 包管理流程 |
| 音频与采集 | Linux 音频输出、Android 麦克风、摄像头各有开关；标准 PulseAudio/PipeWire 设备，前后镜头切换，权限及前后台生命周期 | 待迁。保留旧版 Firefox 首次授权收到帧、切换镜头后重新取帧，以及停机释放资源的验收用例 |
| 通知与托盘 | 事件、更新/进度、紧急、带操作按钮、点击原窗口、托盘后台状态与新消息；关闭转发立即清除已发通知；MPRIS 封面（本地/HTTPS）、播放暂停切歌与拖动进度 | 待迁，保留高级通知与开关注销规则。小米紧急通知提示音留作旧已知问题，焦点通知暂缓 |
| 桌面快捷方式 | 应用名和图标、成功/失败提示、恢复已开窗口、退出返回桌面 | 新 ASL 已在小米桌面验证创建、打开、恢复同一窗口及关闭返回。原生手势过渡和多窗口组合场景仍待回归 |

USB 存储与串口、蓝牙音频及 HID/BLE、Wi-Fi 切网恢复与可能的扫描选网、开发端口和 Docker 继续按旧计划管理。实体 SD 卡及厂商权限行为要以真机为准。Linux 桌面模式另有入口，独立应用保持默认工作流。

新 ASL 共享目录采用「全部共享存储」一个入口，授权后将 Android 主共享存储读写映射到 /mnt/android，设置页提供授权管理。2026-11-30 小米平板内置终端与 Android Download 双向写入、读回均通过。实体 SD 卡和 Mousepad 另存为仍待验收。

### 默认应用真机验证（2026-12-01）

- Mousepad 的「关于」页面链接冷启动默认 Firefox。Firefox 已打开时，第二条链接把同一个进程的窗口切回前台并打开新标签。GNU 站点当时解析失败，地址和新标签已确认。
- 通过 Linux GTK/GIO 发起 mailto 测试，Claws Mail 打开首次账户设置向导，未配置账户或发送邮件。
- 通过 Linux GTK/GIO 打开本地目录时，GIO 将 file URI 转成本地路径。桥接统一识别两种输入后，平板上的 Thunar 正常打开 /home/asl。
- 旧版关联迁移、默认浏览器和目录使用标准 MIME 关联及 ASL 独立窗口分发。实测中 Mousepad 关闭时另有一次退出状态 139，和链接分发分开跟踪。

### 独立窗口退出回归（2026-12-01）

- 发现每次启动图形会话会截断并重写共用的 GdkPixbuf 库，而已打开的 GTK 进程仍映射同一文件。图形资产改为写入同目录临时文件后原子替换。真机确认启动 Firefox 后，Mousepad 继续使用旧 inode，新会话读取新文件。上一次退出 139 缺少调用栈，无法证明该次崩溃就是这个竞态触发。
- 退出时先通知 IBus 桥自行结束并回收 daemon，再关闭该会话的 Xwayland。应用返回异常状态时保留日志。
- 小米平板覆盖安装后，分别先关闭 Mousepad 和先关闭 Firefox。另一个应用可继续操作，终端保留测试前导出的变量，关闭两者后没有发现会话的 Xwayland 或 IBus 进程。Mousepad 有未保存测试文本时，ASL 壳关闭按钮仍能拉起保存确认。切回失去 Linux 焦点的窗口，壳关闭按钮偶有无响应，点击内容取得焦点后可用。

外壳关闭回归已通过。小米平板在 Mousepad 和 Firefox 之间反复切换后，直接点击外壳 ×。Mousepad 的未保存确认居中，取消后测试文本仍在，再次关闭可放弃测试修改。Firefox 直接关闭，Mousepad 窗口仍保留。构建包含既有菜单和对话框补丁。

### 输入法真机回归

合成器点击顶层窗口时同步 Wayland 键盘焦点和文本输入目标。asl-text-input-focus.patch 接在 asl-close-visible-toplevel.patch 之后。Android 使用文本编辑连接保存组合区状态，并在 Linux 文本焦点已激活时支持点击重新唤出键盘。Wayland 文本输入与 X11 IBus 共用 Android 提交入口。

小米平板用小米输入法的中文九键实测。Mousepad 编辑区和 Firefox 地址栏收起键盘后，再点均自动显示键盘。两处选中候选字「的」后均显示一次，Wayland 日志证实分别提交给 Mousepad 和 Firefox。本轮覆盖默认启动路径。

### 剪贴板互通真机回归

在「设置 → 设备互通」开启双向纯文本同步，默认关闭。独立窗口通过 Android 系统剪贴板和 Wayland 数据设备协议交换文本。前台窗口监听变化并在获得焦点时同步，相同文本不会回写。Android 标记为敏感的剪贴板内容不转发。

小米平板实测，Mousepad 复制中文后可在 Android 原生输入框粘贴，也能在切到 Firefox 后粘贴到网页文本区并保留两行。Android 原生输入框重新复制带中文的文本后，Mousepad 能粘贴。已打开的窗口在设置中关掉互通后，Android 与 Mousepad 新复制的文本各自保留。测试结束时开关恢复关闭。

### Linux 应用通知首轮迁移

对照 ALR 工作树的 AGENTS.md、app/src/main/assets/guest/alr_integration.py、integration/notifications、docs/device-integration-plan.md（ALR 基线 3fbaae5）。沿用 freedesktop 通知方法和操作信号、高重要级应用渠道、独立开关以及停用清理。原 AVF 轮询换成 Ubuntu 会话 D-Bus 与 Android 侧进程管道。媒体、托盘提醒和小米焦点通知沿用既有排期。

小米平板验证，ASL 回到系统桌面后，Ubuntu D-Bus 消息作为高重要级通知发布，通知栏显示标题、正文、Mousepad 图标和进度。点击正文打开 Mousepad，测试程序收到 default 操作。Android 记录含 Verify 操作，当前通知栏样式未露出按钮。关闭转发后系统快照无残留 Linux 通知。后续真机验证，同一个通知 ID 从 25% 更新到 75%，通知栏仍只有一条且进度更新。临时切换到系统原生通知样式，展开通知并点 Verify，Linux 收到同一个 ID 的 verify 操作。测试后恢复原通知样式并关闭转发，系统通知已清除。提示音和振动未实测确认，MPRIS 待接入。

### MPRIS 媒体控制

复用旧 ALR 的 MPRIS 发现逻辑和封面下载限制。ASL 在 Ubuntu 会话 D-Bus 发现播放器，用 Android MediaSession 显示曲目、封面、播放状态和控制。音乐控制开关与应用通知独立，进度变化只同步播放状态。

小米平板通过 Linux MPRIS 测试播放器验证，控制中心显示本地 PNG 封面和 3 分钟时长。Android 发出的 Pause、Next、Play 和 SetPosition 到达 Ubuntu，SetPosition 将第二首的播放位置调整至 118.8 秒。关闭开关后，媒体会话和通知均被清除。Audacious 与 HTTPS 封面真机回归待测。

### Linux 音频输出首轮

设置 → 设备互通 → Linux 音频输出默认关闭。标准 PulseAudio 客户端接到 DroidDeck 的 AAudio 输出。小米平板上 paplay 播放测试 WAV，PulseAudio 创建输入流并重采样到 44.1 kHz 双声道；退回系统桌面后 Android 仍记录 AAudio 处于 started。关闭开关后，音频服务退出、socket 消失。本次投屏链路的 Android 音频记录显示 streamVolume 静音，平板扬声器实际听感仍待确认。

真机安装了 libasound2-plugins 和 Audacious。ASL 可使用 Ubuntu 随包提供的 ALSA PulseAudio 配置，但 Firefox 网页音频仍报告 OpenCubeb 初始化失败，Audacious 打开测试文件时报路径不可读。两者现阶段还不能作为端到端音频验收。麦克风和通知提示音独立处理。


音频复测：Ubuntu 的 libpulsecommon-17.0.so 位于架构目录下的 pulseaudio 子目录，新 ASL 的运行时统一加入该搜索路径。Linux ALSA 默认设备与 Audacious PulseAudio 插件加载成功。Firefox 默认配置播放本地网页 WAV，PulseAudio 记录 Firefox AudioStream。Audacious 经 audtool 加入准确的文件 URI 后正常识别 WAV，使用播放器自身的 PulseAudio 输出设置后，PulseAudio 记录 Audacious 的实际输入流。Android 切到桌面后仍记录 ASL 的 AAudio 为 started 且未静音。原先打开失败含手工输入路径错误，默认选中的 PipeWire 输出也不可用。没有修改 Firefox 沙箱。

### Ubuntu DNS 跟随 Android 网络

小米平板的 Ubuntu 镜像原来配置了不可达的公共 DNS。切换到 Android Wi-Fi 下发的 DNS 后，YouTube 与哔哩哔哩的 HTTPS 探测均返回 200。ASL 现在在会话启动和默认网络 LinkProperties 变化时用 Android 下发的 DNS 更新 Ubuntu resolv.conf，并保留其中的其他指令。新版在平板覆盖安装后，resolv.conf 与当前 Wi-Fi 的 DNS 一致，Firefox 真机窗口标题更新为 YouTube。未切换网络或验证视频播放。


无声复测：Android 路由已经是扬声器且媒体没有静音，但 Linux PulseAudio sink 音量为 0%，测试音监视器所有采样为零。ASL 禁用 PulseAudio flat-volumes，并在启动时把 sink 初始化为 100%，由 Android 媒体流控制扬声器音量。升级后同一测试音的 PulseAudio 监视器采样峰值 5000、RMS 2692，Android AAudio 已启动并路由扬声器。独立窗口把音量键留给 Android，Firefox 前台按键可弹出系统音量条并调整媒体音量。实际扬声器听感待用户确认。


### 触屏模式验收

ASL 参考 DroidDeck 的 TouchRouter 和触摸板事件分流，在设置中提供直接触摸、触摸板和鼠标模式，实体鼠标走独立的 Android 鼠标输入。真机前一轮确认设置可选并保存。使用 Firefox 本地事件页，本轮确认直接触摸的一次点击对应一组按下、抬起和 click，单指滑动产生 6 次 wheel 事件。平板随后从 ADB 断开。触摸板的相对移动、双指滚动与右键、鼠标模式的连续拖动，以及 Mousepad 空白编辑区重新唤起键盘仍待复测。


平板恢复 ADB 后使用标准 Android MotionEvent 注入和 Firefox 本地事件页完成手势回归。触摸板单指移动只增加 pointermove，轻点在虚拟指针位置产生点击。双指轻点产生 1 次 contextmenu，双指滑动产生 4 次 wheel 且没有额外点击。鼠标模式一次拖动期间收到 56 次按键保持状态的 pointermove，另有 1 次按下和 1 次抬起。模式恢复直接触摸。实体鼠标未复测。

Mousepad 新建空白文档，启动不弹键盘，点击光标附近会弹，点击正文远处空白不弹，手动收起后点击远处空白也不弹。该问题仍未通过，完整编辑区焦点命中待处理。

### 独立窗口触摸输入法（小米平板，2026-12-02）

每个图形会话在自己的无障碍总线上查询 AT-SPI 控件。触点按窗口尺寸换算，命中可编辑控件且文本输入协议有焦点时请求 Android 输入法。GTK 标签页需要继续检查选中页的内容。应用按需开启无障碍树时，通过标准焦点事件监听激活。Linux 未提供可用窗口信息时沿用光标附近的兼容判断。

真机直接触控模式验收：Mousepad 冷启动键盘隐藏，点空白文档远离光标处可弹出，手动收起后点另一处可再次弹出。Firefox 本地测试页的大文本框可重复唤起，点文本框外的空白处保持隐藏。两个应用都点选了系统输入法候选字「你」，确认提交到 Linux 编辑区。

### 独立窗口指针输入（2026-12-02）

三种触屏模式均支持单击、双击、双指轻点右键和双指滚动。直接触摸支持单指滚动、长按后拖动；触摸板单指相对移动，长按后拖动；鼠标模式单指直接拖动。实体鼠标根据 Android buttonState 的变化发送 Linux 按键事件，避免右键附带左键及重复按键。滚动使用 Wayland 双轴事件，手势结束发送轴停止。

在平板上注入 Android 输入事件，由实际运行的 Firefox 网页记录 dblclick、contextmenu、wheel 和拖动时的 buttons。三种模式覆盖点击、滚动和长按拖动，鼠标模式另测直接拖动；注入鼠标横纵滚轮得到两个非零轴。测试后恢复 DIRECT。实体鼠标各按键与实体触控板仍待人工复测。

### 麦克风与摄像头迁移（2026-12-02）

麦克风已有独立开关和 Android 录音授权。参考 DroidDeck 的 PulseAudio pipe-source 接法，ASL 将前台 AudioRecord 的 48 kHz 单声道 PCM 接到 Ubuntu 的 asl_microphone。无可见 ASL 窗口时停止 AudioRecord，关闭开关时移除输入源。切换开关会重启共用 PulseAudio 进程，现有音频连接可能短时中断。

平板已验证覆盖安装、系统授权弹窗及拒绝授权后没有麦克风 FIFO，且既有输出配置仍在。授权后的非零 PCM、输入源枚举及切后台释放待真机验收。

摄像头待迁。复用旧 ALR 的 Camera2 采集和 PipeWire/Camera Portal 设备发布思路，接到本地 Ubuntu 会话。验收沿用 Firefox 首次授权获得视频帧、前后镜头切换后恢复收帧、关闭或后台释放资源，见 reference/legacy-avf/device-integration-plan.md。

麦克风真机补测通过。Ubuntu pactl 枚举到 asl_microphone，parec 读取了 251520 字节 PCM，其中 164707 字节非零。只统计字节，无录音落盘。按 Home 后 Android 音频日志记录采集停止。回到 ASL 关闭开关后再次停止采集，PulseAudio 配置保留输出并移除麦克风源。

### 摄像头采集与本地流

设备互通设置提供摄像头权限、启停和前后镜头切换。Android Camera2 的 JPEG 帧通过仅允许 ASL UID 访问的抽象 Unix socket 传给 Ubuntu，离开 ASL 可见窗口时关闭采集和连接。Ubuntu 内置终端会部署取流入口，运行 python3 /opt/asl-camera/stream.py 可将连续 JPEG 写到 stdout，供后续 PipeWire 发布端接入。PipeWire 源和 Camera Portal 尚未接入。
小米平板已验证 Ubuntu 通过本地 socket 收到前后摄 JPEG 数据。前摄检测到 22 个 JPEG 结束标记，后摄重新连接后检测到 14 个。切换镜头需要重新建立取流连接。验证结束关闭摄像头，测试只统计内存中的数据。
真机已在 Ubuntu 装好 PipeWire、WirePlumber 和 GStreamer。独立 D-Bus 会话中，后摄发布为 asl_camera（Video/Source），GStreamer 客户端读满 12 帧后正常结束。PipeWire 发布仍需手动启动，Camera Portal 待接。


### Camera Portal 真机验收（2026-12-02）

小米平板上将 ASL 共用摄像头发布格式改为打包 YUY2，输出 640×480、10 fps。GStreamer 使用 PipeWire 缓冲池，保活订阅绑定已发布节点的 object.serial。I420 版本曾在独立 GStreamer 客户端收到 3 帧，但两款浏览器接通 Portal 后网页帧计数不增长。更换格式后，两款浏览器用同一本地页面、真实 Camera Portal 和网页帧回调验收通过。

- Firefox 使用启用 PipeWire 摄像头的一次性配置，首次网页授权后计数到 20。后摄切前摄后原轨道继续计数到 187，无需重新请求。节点 ID 为 42，serial 为 46，切换前后相同。
- 非 Snap ARM64 Chromium 156 使用一次性本地配置启用 WebRtcPipeWireCamera。首次授权计数到 31。另一次干净会话中从前摄切到后摄，Android 设备编号 1 → 0。回到同一页面后，原轨道计数从 224 增到 259，未刷新或重新请求。节点 ID 为 42，serial 为 46，切换前后相同。临时入口使用 --no-sandbox 适配虚拟 root，正式 Chromium 启动问题另行处理。

Chromium 切镜头复测前曾尝试复用上一轮关闭摄像头前的轨道，随后重建了测试会话。本次通过项是摄像头保持开启时切镜头。测试结束后开关关闭，Android 活动摄像头客户端为空。


### 摄像头开关与后台释放（2026-12-02）

PipeWire 和 WirePlumber 由 Ubuntu 会话管理。摄像头开关和 Android 可见性只控制采集、发布节点和保活订阅。小米平板开启摄像头后切到 Android 桌面，约 700 ms 后活动相机客户端为空，摄像头节点消失。回前台后开关仍开着，节点自动重新发布。设置中关闭开关后再次确认相机客户端为空、节点消失。整个过程中 PipeWire core cookie 保持 2088353096。

Firefox 和 Chromium 在摄像头关开时保持进程和测试页面打开。重新启用后，在各自原进程中刷新本地页面、重新请求，Firefox 新轨道计数到 11，Chromium 新轨道授权后计数到 21，两者均无需退出浏览器。直接在旧页面再次请求的结果未能确认收到新轨道帧，以上通过项包含页面刷新。Chromium 仍使用仅用于本地页面的临时测试入口。测试结束关闭摄像头，确认 Android 活动相机客户端为空，PipeWire 会话仍在且摄像头节点已移除。


同日补测原页面重新请求。测试页为每次 getUserMedia 请求编号，先 stop 旧轨道并清空 video.srcObject，再请求并核对新轨道 ID 和网页逐帧回调。Firefox 和 Chromium 保持原进程和原标签页，在 ASL 关掉再打开摄像头后都不刷新页面，直接点原页面的请求按钮。Chromium 第二次请求确认新轨道并计数到 21，Firefox 第二次请求确认新轨道并计数到 13。两个回合关开期间，Android 活动相机客户端均为空。验收结束关闭开关，确认活动相机客户端为空且 PipeWire 摄像头节点已移除。


### 独立多窗口与 DPI 真机回归（2026-12-02）

小米平板使用同一版 APK，同时打开 Audacious、Firefox、Mousepad、Thunar 和 X11 窗口测试，五个 Android 任务分别切到前台并显示各自的内容。Mousepad 启动恢复提示可操作，关闭 Audacious 和 Thunar 后退出对应 Xwayland 与原生合成器线程，Firefox 和 Mousepad 任务保留。Mousepad 编辑区收到本轮键盘输入，测试文字随后撤销。此前同一多窗口实现已验证关掉 Audacious 后 Firefox 可以打开新标签。本轮未覆盖长时间反复开关的原生内存和 GPU 资源统计。X11 测试客户端关闭后一次仍留有 Android 壳，需再次关闭。

Audacious 的字体倍率实验影响了其他应用。已撤回全局 GTK 整数缩放，恢复 Firefox 和 Mousepad 使用的 96 DPI 字体基准和会话字体倍率，保留标准 X11 Xft.dpi。恢复版在平板确认 Firefox 工具栏以及 Mousepad 的恢复提示、菜单和编辑区大小恢复。Audacious 字体偏大仍待按实际后端处理。


Audacious DPI 补验。用 xwininfo 确认旧配置下 Audacious 的 GTK 3 顶层窗走 Xwayland，而 Firefox 和 Mousepad 使用原生 Wayland。ASL 会话现在默认让 GTK 优先 Wayland，保留 X11 回退和显式 GDK_BACKEND。小米平板的原生日志确认 Audacious 改为 Wayland 客户端，菜单与列表字号不再异常放大。同一 APK 已打开 Firefox 和 Mousepad 对照，工具栏与菜单字号保持恢复后的表现。


### 会话 GPU 后端（2026-12-02）

设置的「图形渲染」提供自动、Manet、Venus、软件渲染，新开窗口读取选择。自动顺序为 Manet、Venus、软件。硬件路径以 Vulkan 枚举探测为准，失败回退到 Lavapipe 和 Mesa 软件 GL。Manet 构件来自旧 ASL 测试安装的 a2a7103fc7f，Venus ICD 及 vtest/virgl 来自本地 DroidDeck 构建，Mesa EGL/Gallium 来自旧版 Mesa 26.0.8 的无 DRM 实验构建。宿主 vtest 由窗口会话持有。原开始设置用 SharedPreferences，窗口进程看到了缓存，已改为原子共享文件。

小米平板 Wayland vkcube 在自动模式报告 Manet Mali-G2-Ultra MC16，显式 Venus 报告 Virtio-GPU Venus (Mali-G2-Ultra-NX MC16)，软件模式报告 llvmpipe CPU。复用 EGL/Gallium 后，同会话的 eglinfo Wayland 能报告 Zink/Manet，设置 GALLIUM_DRIVER 后其 surfaceless 也报告 Zink。Firefox 的实际 about:support 在 Manet 和 Venus 会话仍为 WebRender (Software)，本地 WebGL 页面无法创建上下文。Firefox 硬件渲染、切换后长时间稳定性待验收。

### 2026-12-02 · 自动渲染回退

新版 ASL 的 Firefox 在 Manet 下复现约 5.4 GiB 图形内存。Venus 对照中主进程 PSS 约 361–370 MiB，但测试页面存在黑块。自动模式暂用软件渲染，两个硬件后端保留手动选择。小米平板覆盖安装后，Firefox 正式入口的会话日志确认 AUTO 选择 llvmpipe。Manet 缓冲分配与释放的根因仍待定位。

Manet 补测中 Firefox 主进程的 GL mtrack 为 4,349,620 KiB，EGL mtrack 为 108,112 KiB。Wayland 日志显示同一组缓冲 ID（59、64、70、72）反复提交和释放，另一次采样的六个 DMA-BUF FD 每个约 26.4 MiB（FD 可能引用同一缓冲）。现有数据未显示窗口交换链不断增加缓冲。异常集中在 GPU 客户端及驱动记账，尚需取得 Vulkan 分配和释放的逐笔记录才能确定具体分配点。自动模式保留软件回退。

Vulkan 层跟踪确认，Manet 对 1024×512 RGBA8 单采样纹理（flags=0x40008，含 MSRTSS）报告 65,044,480 字节，应用按该要求分配。关闭 AFBC 后仍为 65,011,712 字节，等于 31 × 2 MiB，符合 PanVK 为单采样纹理额外预留 2×、4×、8×、16× 影子图像。旧构建使用 Mesa 26.0.8，该版本缺少新版 Zink 的 PanVK MSRTSS 规避。已归档回移补丁 0009，待重编 Gallium 和真机复验后再调整自动模式。

### 2026-12-02 · Mesa 26.3.1

ASL 自带的 ARM64 EGL/Gallium 更新到 Mesa 26.3.1。源码包 SHA-256 为 4e4e438eac7b840a9383988cbb7c08dad8041da544b9319fc26d319fa7348961。按顺序应用 0006、0007、0008，0007 的上下文依赖 0006。新版 Zink 已含 0004、0005 对应的重绑定与深度模板判断，以及 0009 的 PanVK MSRTSS 规避。0001–0003 属于 Turnip，当前构建不含该驱动。Manet 和 Venus 的 Vulkan ICD 仍使用各自的构件。

在平板 Ubuntu 内以 -Dbuildtype=release -Dplatforms=wayland,x11 -Dgallium-drivers=zink,softpipe -Dvulkan-drivers= -Dllvm=disabled -Dglx=dri -Degl=enabled -Dgbm=enabled -Dvideo-codecs= -Dgallium-va=disabled -Dglvnd=enabled -Dbuild-tests=false 配置 Meson，用 Ninja 编译。Wayland protocols 1.49 由 Meson 下载。Wayland scanner 1.24 的旧 DTD 拒绝新版颜色协议，构建时移除了 enum-header 生成命令的 --strict，保留协议 XML 原文。

覆盖安装后，Firefox 正式入口在 MANET 下实际映射 libgallium-26.3.1.so，主进程 GL mtrack 217,760 KiB、PSS 613,611 KiB。独立窗口全黑，GPU 呈现尚未通过。设备已恢复 AUTO，暂用 Ubuntu 软件渲染。

### 2026-12-02 · Mesa 26.3.1 Wayland 黑屏修复

Firefox 和独立 egltri_wayland 在未修复时复现全黑。Firefox 主窗口 3408×2030 缓冲走 wl_shm，黑屏发生在 DMA-BUF 导入之前。EGL 跟踪显示，常规 Wayland EGL 因没有 DRM render node 初始化失败，重试时清除 Zink，最终进入 swrast 窗口路径。Chrome 同页的 ANGLE WebGL 可正常显示 Mali 渲染器。

在 Mesa 26.3.1 的 0006–0008 后应用 0010。Wayland EGL 常规初始化失败且请求 Zink 时，先以无 DRM 的初始化路径重试 Kopper，再进行已有的软件回退。修复后 egltri_wayland 正常显示彩色三角形，Firefox 正式入口正常显示同一 WebGL 测试页，ASL 实际导入线性 AR24 DMA-BUF。Firefox 主进程两次采样图形内存均为 350,204 KiB。Chrome 使用先前的临时 ARM64 入口，同页显示 ANGLE → Zink → Mali-G2-Ultra，进程组两次采样均为 41,252 KiB。此项是短时上屏验收。覆盖安装后恢复 AUTO 优先 Manet，探测失败时回退软件，Venus 仍可显式选择。

### 2026-12-02 · Firefox / Google Chrome 的 Manet 视频长跑

小米平板原生面板 3408×2272，ASL 独立窗口最大化。播放区保留 ASL 和系统边栏所占空间，Firefox 的线性 AR24 缓冲 3408×2030，Chrome 全屏 JS viewport 3408×1974（DPR 1）。两端循环播放同一个 20 秒 1920×1080 60 FPS 本地测试片，静音，使用独立浏览器配置。两次会话日志均为 AUTO → Manet → Mali-G2-Ultra MC16，Firefox 的 WebGL 显示 Mali-G51 or similar，Chrome 显示 ANGLE / Zink / Mali-G2-Ultra。两边在首末画面抽验均正常，指标持续更新至结束，期间未闪退。未测音频或视频硬件解码。

| 指标 | Firefox 161 | Chrome 158.0.8127.107 |
|---|---:|---:|
| 浏览器采样时间 | 149.4 秒 | 92.2 秒 |
| SurfaceFlinger 实际图层呈现 | 50.0 次/s（65.0 秒） | 29.7 次/s（90.0 秒） |
| 最低约 5 秒图层呈现 | 约 49.9 次/s | 约 22.8 次/s |
| 视频帧回调 | 24.8 次/s | 25.6 次/s |
| 浏览器报告掉帧 | 1497 / 8960（16.7%） | 2782 / 5525（50.4%） |
| 浏览器进程组 CPU | 89% | 125% |
| 加上 ASL 窗口进程 CPU | 113% | 142% |
| 浏览器进程组图形内存 | 313–315 MiB | 40.3 MiB |

SurfaceFlinger 用 TimeStats 的 ASL 窗口 BLAST 图层计数，Firefox 增加 3251 帧，Chrome 增加 2674 帧。旧 latency 接口的实际呈现字段冻结，此处用 TimeStats 差值。图层呈现可能包含同一视频帧的重复合成，视频帧回调也可能跳过部分更新。CPU 取约 75 秒累计进程 CPU 时间差，单核满载记作 100%。每 15 秒采样的图形内存未见持续增长。

用户提供的根目录 ARM64 DEB 与先前下载的 Chrome 包 SHA-256 相同，已用 APT 安装含依赖，移除 Chromium 软件包并保留配置。Chrome 长跑使用正式安装的二进制和临时 --no-sandbox 入口。额外点击正式 Google Chrome 图标验证，当前虚拟 root 会话被 Chromium zygote 拒绝启动，仍需修复普通用户启动与沙箱兼容。测试入口已清理。

### 2026-12-02 · Chrome 沙箱与浏览器硬解实测

DroidDeck nativeguest 的 identity.c 对图形会话与包管理同样返回虚拟 UID 0，Linux setuid 目前为空操作。普通账户显示不等于实际进程隔离。Ubuntu hook 的 unshare 返回 ENOSYS。绕开 hook，以 Android 应用 UID 运行 toybox，用户命名空间返回 EINVAL，PID 与网络命名空间返回 EPERM。正式 Chrome 启动入口仍保留浏览器沙箱要求，临时诊断入口和本地转发已移除。

同一 1080p60 H.264 Baseline 本地片在 Firefox 的 RDD 日志明确选择 FFmpeg 的软件 h264 解码。在 Chrome 158 DevTools Media 属性确认 FFmpegVideoDecoder，kIsPlatformVideoDecoder=false。Chrome VA-API 日志显示 drmGetDevices2 找不到设备且没有合适 render node。Mesa 的 Manet 路径负责渲染。DroidDeck 的 MediaCodec 桥提供自定义 VDEC 消息和 V4L2 兼容入口，未提供 Firefox/Chrome 所需的标准 VA-API 显示与缓冲导出。旧项目实测 c2.xring.avc.decoder 的结果只证明桥本身解码通过。浏览器硬解尚未接入，前次长跑数据仍为软件解码基线。

### 2026-12-02 · 图形会话普通用户

已编译并覆盖安装。Chrome、Firefox 和 Mousepad 的会话 D-Bus 都报告 UID 10290，账户为 asl，HOME 为 /home/asl。Firefox 正式入口正常上屏，WebGL 测试仍报告 Mali。Mousepad 中文界面正常启动，原 root 警告消失。独立管理环境 id 仍为虚拟 UID 0，apt-get check 通过。

Chrome 正式图标越过 UID 0 检查，在 SUID sandbox helper 所有者检查处终止。Android 实际文件所有者仍是应用 UID，命名空间限制同前次记录。未改变 Chrome 启动参数及系统权限。硬解暂缓。

### 2026-12-02 · Chrome 沙箱兼容复查

在已安装的普通用户图形会话内再次点击正式图标。D-Bus UID 为 10290，Chrome 退出于 SUID helper 检查。设备从 Android 侧读取 helper 为 10290:10290、模式 4755。应用 UID 原生 toybox unshare 用户命名空间返回 EINVAL，PID 与网络命名空间返回 EPERM。DroidDeck 本地 c6169cb 的 webhelper/AppImage 启动器通过关闭 Chromium 沙箱处理此类启动，Termux 的 Chromium 构建也记录 SUID 路径不可用。两者没有可迁入的原版 Google Chrome 沙箱修复。ASL 继续使用普通用户与原始 Chrome 入口，图形设置与系统权限未调整。

### 硬件编解码 · 新 ASL 的独立探针

用 DroidDeck venc_server 编译 ARM64 独立探针，在 dev.asl 的 run-as UID 下通过 Unix SOCK_SEQPACKET 接收 Ubuntu 请求。Android CCodec 真实实例化 c2.xring.avc.encoder 和 c2.xring.avc.decoder。320×240 编码配置成功，但输入逐包返回 -1、无码流。旧版 854×480 H.264 样本 125 包、117 次错误、无有效解码输出。此轮 run-as 探针与旧版 Activity 内 JNI 验收进程环境不同。需先通过新 ASL 正常 Android 进程对照后再确定失败是否来自进程环境或缓冲处理，暂未接入浏览器。测试进程已停止。

### 2026-12-02 · 玄戒 H.264 应用进程对照

使用当前 dev.asl 内临时 Debug Activity 的普通 Android 进程，经 JNI 启动同一份 DroidDeck MediaCodec 服务。Ubuntu 客户端经 Unix SOCK_SEQPACKET 和 SCM_RIGHTS 调用。320×240 编码返回 12 包、38,725 字节，解码读回 11 帧，亮度 75。此前 run-as 独立进程无输出的旧 854×480 样本，在正常应用进程中 125 个输入包零错误，返回 103 帧，各自亮度 CRC 不同。

1920×1080、60 FPS、8 Mbit/s CBR 的合成 NV12 输入测试：60 个编码包、957,463 字节，解码读回 59 帧，亮度 75。CCodec 确认 c2.xring.avc.encoder / decoder，输出为半平面 1920×1080。往返探针约 3.08 秒，串行编码和解码且未 drain，不能据此估算单独硬解帧率或浏览器掉帧。验证后移除临时 Activity 与 JNI 库，浏览器会话尚未接入。后续适配需提供输出 PTS、drain、flush 和标准 VA-API DMA-BUF 导出。

### 2026-12-02 · 玄戒解码桥 PTS、EOS 与 flush

在新版 ASL 正常 Android 进程用同一 854×480 H.264 样本验证扩展协议。125 个输入包有 60 次输入 PTS 回退。第一次解出 124 张亮度 CRC 各异的帧，其中 5 张在 EOS drain 后取出，输出 PTS 单调且均来自输入。收到 EOS 后在同一连接 flush 并加 10 秒偏移重播，仍为 124 帧、5 张尾帧，逐个输出 PTS 与第一轮吻合。125 个包与 124 帧不能直接换算成播放掉帧。旧协议 320×240 往返仍得到 12 包、11 帧、亮度 75。调试入口清理后恢复日常 APK。浏览器的 VA-API 客户端尚未接入。

### 2026-12-02 · Linux H.264 客户端与 NV12 DMA-BUF

在平板 ASL Ubuntu 内严格编译 Linux 客户端并调用普通 Android 进程内的玄戒服务。旧 854×480 样本交替写两个独立捕获槽，stride 896、UV 偏移 430080、总长 645120。首轮和 flush 后偏移 10 秒的重播均取回 124 帧，124 个亮度 CRC 各异，两轮校验集合相同，输出 PTS 逐帧对应。关闭会话后，调用方独立持有的导出 FD 仍可使用。尚未验证 VA-API 或浏览器 GPU 导入。诊断 Activity 安装后已移除，恢复日常 APK。

### 2026-12-02 · 玄戒解码 NV12 的 VA DRM PRIME 2 导出

Linux 客户端将捕获槽包装成标准 VADRMPRIMESurfaceDescriptor，支持 NV12 合并层和独立 R8/GR88 层。小米平板真机取真实 H.264 样本的第 20 个输出帧，ASL 的 Zink / Manet EGL 无 CPU 上传导入两张线性平面，Mali-G2-Ultra GPU 读回 Y/Cb/Cr = 235/128/128，与同一缓冲 CPU 侧一致。首次与 flush 后重播均得到 124 帧和 124 个不同的亮度 CRC。探针用 EGL 直接消费标准描述符，未经过 libva 驱动的 H.264 参数提交，也未接入 Firefox 或 Chrome。测试 Activity 已移除，恢复日常 APK。

### Android 分享单文件到 ASL（2026-12-05）

Android 分享面板可选择「用 ASL 打开」并交付单个文件。ASL 读取
分享者授予访问的 content URI，沿用「打开方式」的导入流程，把
副本保存到 Ubuntu 的 Android Imports，再按 MIME 或扩展名关联
启动 Linux 应用。没有文件 URI 的分享会提示选择可读取的文件。
支持单文件，批量分享和 Linux → Android 分享仍待接入。

新版 APK 编译并覆盖安装到小米平板。系统解析 SEND 与 VIEW 均命中
ASL 的文件入口。用 Android MediaStore 临时文本和 URI 读授权
通过 SEND 验证，Ubuntu 导入副本的内容与源文件一致，Mousepad
独立窗口打开了导入路径。覆盖安装前后的系统权限未改动。

### PulseAudio 退出后自动恢复（2026-12-05）

真机发现音频输出已开启，但没有 PulseAudio 进程，Ubuntu 连接路径仍是
旧套接字。检查原有实现发现只有主页恢复或修改音频设置时会重试。
现在独立窗口通过应用私有 Provider 请求主进程启动音频。音频服务
启用时检测 PulseAudio 退出并重启，重建同一套接字，避免各窗口各起
一份服务。

小米平板覆盖安装后，从独立入口测试。pactl 和 paplay 首次成功后，
仅终止该 ASL PulseAudio 进程，0.52 秒检测到新进程，同一个 Ubuntu
测试会话重新连接并成功播放半秒 WAV。ASL 主进程及图形进程 PID 未变。
本次覆盖服务退出，现场首因及已打开播放器自身能否重连仍需另外确认。

### 麦克风按需采集和互通空闲核查（2026-12-05）

PulseAudio 的 pipe-source 空闲时也持有 FIFO 读端，原实现因此会在
ASL 前台且授权时直接打开 Android 麦克风。改为以 PulseAudio
的 asl_microphone 源状态为准，只有 RUNNING 时才创建 AudioRecord。
停止录音、离开前台或关闭麦克风时释放录音。跨进程文件锁避免主页和
独立窗口重复打开麦克风。源状态通过随 Ubuntu 提供的 pactl 检测，
空闲约每 0.9 秒，录音中约每 0.35 秒检查一次。

平板覆盖安装后，临时启用已授权的麦克风。从独立窗口确认初始源为
IDLE，Android 无 AudioRecord start。随后 parec 运行约五秒，
Android 启动采集并读取 426240 字节 PCM，只计数，未保存录音。
结束后源返回 IDLE，AudioRecord 停止。测试后恢复原麦克风开关。

同轮空闲核查结果如下。

- 摄像头已实测会提前打开。只有 ASL 主页前台且摄像头开关打开、
  无浏览器录制请求时，CameraService 已显示 dev.asl 占用前摄，
  JPEG 发布和 PipeWire 保活管线同时运行。按 Home 后物理客户端清空，
  随后恢复原关闭设置。将设备发布与实际采集分开仍待实现。
- 音频输出已实测提前创建并启动 AAudio 流。打开 ASL 但没有播放，
  设备日志即显示 AAudio requestStart 成功。空闲时释放输出流待处理。
- 剪贴板代码仅在启用且窗口有焦点时读写，窗口关闭注销监听。本轮
  核对代码，双向操作仍以上一次真机验收为准。
- 通知后台进程还管理 Linux 会话 D-Bus 和 PipeWire。关闭通知
  转发与退出会话总线是两种操作，各自的资源和事件应用分开验证。
- 文件分享在收到 Android 文件 URI 后按请求复制，结束 Activity
  即退出。本轮沿用上一节 MediaStore 到 Mousepad 的真机验证。

通知补测通过。Linux 通过 org.freedesktop.Notifications 发出一条本机
测试通知，Android 通知服务记录 linux-event、importance=4，
随后通过 CloseNotification 移除。本轮未验证微信托盘和 MPRIS 控制。

### 宿主开发调试、USB 外设与传感器（2026-12-05）

设置的「开发调试」组提供默认关闭的 Android 宿主开发调试开关。开启时，
Ubuntu 的 asl-devices 清单增加宿主厂商、型号、Android 版本、SDK
与 USB Host 支持状态，设置页提供 Android 开发者选项入口。关闭后
从清单移除宿主字段。开关不打开或关闭 Android 系统无线调试，
也不替代 ADB 配对授权。

USB 外设列表采用 Android UsbManager，显示平板作为主机所见设备的
VID/PID，清单另外记录 USB 接口类、子类和协议。文件导入使用 Android
系统文件选择器。USB 盘须先能被 Android 文件提供者看到。传感器只
读取系统枚举，本轮没有订阅采样或暴露 HID、串口、MTP、ADB 接口。
清单在新开 Ubuntu 终端和设置页枚举刷新时更新。

小米平板正式界面实测。关闭时清单没有 host，开启后报告
Xiaomi M367FC、Android 17、SDK 37、支持 USB Host，再关闭后
host 字段消失。确认能读到加速度计等传感器，未连接外部 USB
外设。宿主无线调试没有开放连接端口，Ubuntu 尚无 adb，未验证
配对、adb devices、APK 安装或启动。测试后开关恢复关闭。

### 摄像头按需采集候选（2026-12-05）

ASL 可见且摄像头开启时，PipeWire 先发布待命画面。实际视频链接
激活后才打开 Android 摄像头，保活订阅通过独立节点标识排除。
独立 PipeWire 客户端实测空闲无物理摄像头占用，订阅收到 45 帧，
结束后 CameraService 的物理客户端清空。

在默认浏览器测试入口中，GTK Portal 不获显示环境，Firefox 报
NotFoundError。带当前图形会话环境临时启动同一 GTK Portal 后端
后，原版 Firefox 在同一页面两次各收到 44 帧，非待命帧分别为
36、37，摄像头两次都在停止后释放。该临时 Portal 启动方式尚未写入
正式会话。测试后相机关闭，未保存图像。

### Android 运动传感器按需采样（2026-12-05）

在「设置 → 设备互通」的 Android 传感器卡片开启「传感器采样」后，在 ASL 内置终端运行
`asl-devices accelerometer --count 3` 或
`asl-devices gyroscope --count 3`。输出每行一个 JSON 样本，
包含 Android 传感器类型、单调时间戳（纳秒）和三轴值。
加速度是 m/s²，角速度是 rad/s。每次支持 1–100 个样本，
请求频率为 20 Hz，实际频率由 Android 调度决定。
采样仅在 ASL 主界面可见时进行，读取结束注销监听。

覆盖安装后从小米平板的内置 Ubuntu 终端分别验证两种传感器，
每组收到 3 行，时间戳连续间隔 50 ms。请求结束后
SensorService 的活跃传感器列表未保留这两种采样连接。
测试结束恢复默认关闭，删除临时样本。

### 独立窗口最近任务身份（2026-12-05）

Linux 独立窗口向 Android 写入应用名和图标，升级前已存在的任务按应用
ID 重新查找图标。终端快捷方式使用自身名称及终端图标。小米平板实际
最近任务页面确认 Firefox 和 Mousepad 各自显示对应名称和图标。

### Android 宿主壳窗口布局（2026-12-05）

参考本地旧 ALR 的 MainActivity、LinuxWindowActivity 和
NavigationBarAppearance。ASL 主页与独立窗口使用边到边布局，内容仍按
安全区布置。导航手势条使用主题背景，不叠加系统的导航栏对比底色。
独立窗口标题限制为一行，标题栏高 48 dp，保留关闭按钮。
小米平板覆盖安装后验证 Mousepad 标题及关闭按钮显示正常，
点击关闭返回桌面。未专项复测深色热切换和自由窗口。

### 独立窗口的返回、后台与恢复（2026-12-05）

系统返回先收起输入法，随后将返回键交给 Linux。标题栏的最小化与关闭确认里的「回到后台」保留原任务。全屏退到桌面走 Android Home 转场，自由窗口恢复时向系统请求全屏。关闭应用仍交给 Linux 窗口处理。

小米平板用 Firefox 验证网页历史返回、退后台与最小化后复用原进程，以及确认关闭后进程退出。自由窗口最大化及转场是否收向对应的桌面快捷方式仍待真机确认。

小米平板桌面快捷方式复测（2026-12-05）。Firefox 和 Mousepad 分别通过「最小化」和「回到后台」退回桌面，再点原快捷方式，四次均恢复各自的原任务。Mousepad 从系统分屏最小化后由原快捷方式恢复，原任务回到全屏。分屏结果不代表悬浮自由窗口已经验收。底部上滑可以回到桌面，收向对应快捷方式的动画仍有异常反馈。小米桌面日志显示系统转场使用独立窗口 Activity，快捷方式启动则经过独立的转发 Activity。日志未给出最后匹配的快捷方式 ID。

### 桌面快捷方式与上滑转场（2026-12-05）

Linux 图形应用的固定快捷方式直接指向窗口 Activity。快捷方式和默认窗口任务使用同一个应用 URI，Android 按文档任务恢复原窗口。明确新开窗口时使用独立 URI。ASL 主页启动时原地更新旧快捷方式的目标，保留桌面位置和图标。终端命令快捷方式维持原入口。

小米平板覆盖安装后，Firefox 和 Mousepad 都从原桌面快捷方式直接启动。录屏逐帧确认，两款应用从底部上滑时分别收进原快捷方式图标，再点图标仍是同一个任务。另用系统最近任务菜单将 Firefox 切到 freeform，点 ASL 最小化，再从原快捷方式恢复。系统报告原任务从 freeform 恢复到 fullscreen。

### 独立窗口菜单、缩放和浮层（2026-12-05）

正式关闭修复构件的源码仍在创建 xdg_popup 后直接发送 popup_done。恢复 xdg_popup、共用浮层效果、X11 启动对话框和 Wayland 固定尺寸对话框四个已验证补丁，保留正式关闭与停止导出。随后应用 asl-window-bounds-and-popup-constraints.patch。顶层收到 Android 内容区尺寸和最大化布局状态，弹出菜单按客户端允许的贴边规则定位。带透明装饰的浮层沿用客户端圆角和阴影，实色浮层使用更轻的合成阴影。

小米平板验证 Firefox 全屏及悬浮窗口主菜单。悬浮窗口扩大时，Firefox 场景与输出同为 1800×1451；窄窗口 1050 像素时，Firefox 仍提交最窄 1250 像素的内容。最终包验证 Mousepad 文件菜单在悬浮窗口随内容区缩放，从 1050×1606 重排到 1800×1281，菜单留在原锚点。

### 菜单阴影与窄窗等比缩放（2026-12-05）

Mousepad 和 Firefox 的菜单都可提交 ARGB 缓冲。正式包按缓冲边缘实际的 alpha 判断是否补一层轻阴影，保留两款应用原本的圆角。平板截图确认 Mousepad 文件菜单出现轻阴影，Firefox 主菜单的客户端阴影正常。窄窗统一使用等比映射，Firefox 的 1250×1606 场景在 1050×1606 内容区内呈现为 1050×1349，上下留边。

### 独立窗口沉浸布局（2026-12-05）

图形应用壳去掉固定的标题和按钮行，内容尺寸跟随 Android 安全区。系统窗口手柄与 Linux 客户端已有的标题栏、菜单和按钮各自保留。键盘 Alt+F4 可打开 ASL 的后台或关闭确认，系统返回仍优先交给应用。平板覆盖安装后验证 Mousepad 文件菜单与关闭确认。

图形窗口全屏使用 Android 暂态导航栏，悬浮窗和分屏继续交由系统显示窗口与导航控件。返回先处理输入法或交给 Linux，连续两次返回可打开同一个关闭确认。Wayland 没有应用导航栈的回执，因此通用窗口使用双返回打开菜单。Android 深浅色同步到 Linux 的标准颜色偏好，同时切换默认 Adwaita 的深浅版本。平板验证了导航栏隐藏、边缘滑动临时唤出和自动隐藏，也验证了 Mousepad 的深色界面及关闭菜单。

### GTK 3 内部标题栏触控尺寸（2026-12-05）

图形会话内的 GTK 3 客户端标题栏应用共用触控样式。标题栏最小高度为 76 GTK 像素，使用随主题变化的纯色背景。窗口按钮常态透明，悬停和按下时显示反馈，最小点击区为 64×64 GTK 像素，图标使用 2.6 倍缩放，标题略加大并加粗。菜单栏入口最小高度为 40 GTK 像素，并加宽横向留白。保留应用内容区 DPI 及系统窗口框架。小米平板覆盖安装后用 Mousepad 确认标题栏样式生效。

### 状态栏同色和内部最小化（2026-12-05）

图形窗口和 GTK 标题栏共享浅色 #F2F2F2、深色 #1C1C1E。两种模式都在小米平板上分别从状态栏和 Mousepad 标题栏取样，结果一致。GTK 默认布局为最小化和关闭。Wayland 顶层的最小化请求转给对应 Android 任务。实测 Mousepad 点击最小化回到桌面，再点原快捷方式复用同一个窗口任务。

### 自绘窗口与宿主控件（2026-12-05）

ASL 通过 xdg-decoration 和 Xwayland 的窗口 hints 区分应用自绘与系统装饰请求。宿主只在窗口要求系统装饰时于右上角覆盖最小化和关闭。覆盖按钮高度为 40 dp，背景透明，内容区高度保持不变。设置中的「自动补充关闭按钮」默认开启，仅控制要求系统装饰的窗口是否显示宿主关闭按钮。Chrome 正式入口保留自动选择，平板实际走 Xwayland，保持此前的 DPI。强制 Wayland 的对照方案未进入正式包。真机验证 Chrome 最小化返回桌面、原快捷方式恢复同一任务、确认关闭；Mousepad 未叠加宿主按钮。

### 初始化安装窗口修复（2026-12-05）

首次初始化在 Ubuntu 暂存目录安装 APK 内的 Xwayland、GTK 样式、默认窗口按钮、Portal 配置和图形会话脚本，完成后才将运行时标记为就绪。覆盖安装新版后，已有 Ubuntu 进入 ASL 首页即应用随包的图形组件。系统和用户文件留在原目录。桌面快捷方式直接启动时也检查组件。Android 窗口、输入和合成器修复本身随 APK 部署。

小米平板覆盖安装后，在首次打开 Linux 应用前确认图形组件已落盘，Xwayland 哈希与 APK 清单一致，随后用已安装的会话脚本启动 Mousepad。此轮未删除现有 Ubuntu 做全新安装。

Mousepad 恢复提示触摸探针（2026-12-05）。点击实际按钮中心时触摸已到达合成器，但没有命中。SurfaceFlinger 显示 3408×2190 的 SurfaceView 缓冲被纵向放大 1.0374 倍，输入仍按原视口计算。上移约 42 个屏幕像素后命中同一按钮并恢复。显式固定 SurfaceHolder 大小复测未改变变换，已撤回该对照。共用浮层坐标补丁包含父链偏移，但不能单独修复该输出变换。

自由窗口切换和缩放（2026-12-05）。小米平板旧包日志显示 1050×1726 场景曾提交到 3408×2190 的旧交换链，等比适配在两侧留下黑边。原生合成器补丁 asl-coherent-window-resize.patch 在已显示的会话里短等应用缓冲和 Vulkan 输出尺寸，收到新尺寸后立即检查交换链。若 Android 仍暂用旧缓冲，普通顶层窗口以同一个映射铺满输出和反算触摸，尺寸一致后回到逐像素显示。独立启动对话框和桌面保持原有适配。

新版 APK 在平板用正式快捷方式打开 Mousepad 和 Firefox，分别切自由窗口再回全屏，点可见的「文件」均原位弹出。Firefox 额外拖动小窗右下角缩放后再次点菜单通过。该轮 ASL 合成日志中，过渡画面覆盖整个输出，稳态场景和输出尺寸一致。验证使用合成日志及切换后的截图，未逐帧验证小米桌面自身的窗口过渡动画。

GTK3 对话框主题（2026-12-05）。随正式图形组件安装 runtime/gtk/window.css，沿用 Linux 会话的 GTK 深浅色与默认动作强调色，调整消息对话框留白、标题与按钮；外侧阴影继续由 ASL 合成。小米平板浅色模式验证 Mousepad「另存为」写出测试文件、关闭前保存提示的默认按钮高亮及取消操作，Firefox 工具栏与「文件」菜单正常。深色视觉与异常退出恢复提示尚未专项复测。节点依据 https://github.com/GNOME/gtk/blob/gtk-3-24/gtk/ui/gtkdialog.ui。

GTK3 深色真机回归（2026-12-05）。原先从桌面快捷方式冷启动时，Android 状态栏和 ASL 标题栏变暗，GTK 控件仍可留在浅色。正式图形会话现在把 Android 深浅色传给 GTK3 的 gtk-application-prefer-dark-theme，同时沿用现有的 GSettings 同步。覆盖安装后，Mousepad「另存为」写出测试文件，「保存更改」及恢复提示显示深色面板、可读文字和蓝色默认按钮，截图未见双重阴影。打开 ASL 主界面确保共享 D-Bus 已启动后，用独立测试文档触发异常退出，重开后在恢复提示上滑动两次，点击实际显示的「是」成功恢复测试文本。Firefox 深色工具栏及「文件」菜单正常。已把 Android 恢复为浅色。另记录桌面冷启动时共享 D-Bus 未启动会导致 Mousepad 无法保存会话索引，首轮只写出自动保存文件，重开没有显示恢复提示。

桌面快捷方式冷启动共享 D-Bus（2026-12-05）。独立 Linux 图形窗口向 ASL 主进程的内部 Provider 请求现有总线，实际完成 D-Bus GetId 后再同步主题和启动 Linux 应用。窗口运行期间持有 Provider 连接，多个窗口复用同一个监听套接字。此流程无需打开 ASL 看板。

小米平板覆盖安装后停止 ASL 进程，确认共享套接字无监听，然后直接点桌面 Mousepad。确认总线重新监听、测试文本实际自动保存。只终止测试 Mousepad 进程，经原快捷方式重开后恢复提示出现，滑动两次再点击「是」，恢复原测试文本。并行从桌面打开 Firefox，确认仍只有一个总线监听，工具栏和「文件」菜单正常，关闭 Mousepad 测试文档后总线仍在。

双窗口共享总线及实时外观（2026-12-05）。ASL 将深浅色写入共用配置，GTK3 会话模块监听文件变化并更新 GtkSettings 和标题栏颜色。桌面应用可通过标准 Settings Portal 读取 org.freedesktop.appearance/color-scheme 并接收变更信号，服务复用共享 D-Bus 进程。GTK3 模块源码为 dependencies/runtime/gtk-session-theme.c，在 Ubuntu ARM64 用 gcc -Wall -Werror -O2 -fPIC -shared -Wl,-z,defs 和 pkg-config --cflags --libs gtk+-3.0 构建，预编译件随 APK 安装。Settings Portal 接口依据 https://github.com/flatpak/xdg-desktop-portal/blob/main/data/org.freedesktop.impl.portal.Settings.xml。

小米平板从桌面启动 Mousepad 和 Firefox，交叉关闭并重开，监听套接字 inode 40081338 保持不变。每次只有被关闭应用的 PID 变化，另一应用可继续操作。Mousepad 保持「另存为」和保存提示打开时可以实时切换深浅色，Firefox 开着「文件」菜单切至深色后能即时更新，原进程也能切回浅色。测试完恢复平板浅色模式。

纯 X11 与 Wayland 自由窗口的实时主题（2026-12-05）。纯 X11 的 GTK3 默认主题名可能是 Yaru，Ubuntu 最小镜像未预装对应主题。此前标题和菜单背景已变色，正文和文字仍沿用浅色。GTK3 模块现在检查系统 Yaru 主题资源，缺失时使用同色模式的 Adwaita，已有可用主题仍按 GTK 的设置处理。

新版小米平板验收使用强制 GDK_BACKEND 的隔离入口。Mousepad 在纯 X11 和 Wayland 自由窗口中保持「另存为」或「文件」菜单打开，切换深浅色后可按画面位置取消对话框、选中菜单动作。Firefox 在两种模式下开着「文件」菜单切换主题，点击「新建标签页」成功。纯 X11 的 Firefox 隔离配置使用软件 WebRender，因为默认 Venus 路径在本轮测试一度黑屏。Wayland 采用默认图形配置。验收后恢复浅色并移除临时启动项。

首次初始化通过 installWindowComponents(staging) 安装 GTK 模块、样式和 Settings Portal，升级与独立窗口启动复用同一安装逻辑。完整性检查覆盖主题模块、Portal 描述及配置，窗口通过共享会话 Provider 启动 D-Bus，运行时从当前 APK 安装桥脚本。平板覆盖更新后确认图形组件标记匹配 APK 路径，主题模块、Portal 文件及桥脚本的 SHA-256 与当前 APK 资源一致。首次初始化完成代码路径核对，本轮保留原 Ubuntu 数据。

Venus 纯 X11 黑屏复测（2026-12-05）。小米平板使用本地红绿蓝测试页，同一版 Firefox 的默认纯 X11 画面为全黑，Xwayland 对 3408×2190 窗口的 XWD 读回 441 个采样点全为零。原生 Wayland 和隔离配置的软件 WebRender 均可显示同一页。绕过 X11 EGL 的 DRI3 Open 设备检查后，继续抓到 Xwayland 对 DRI3 PixmapFromBuffers 返回 X11 BadAlloc（错误 11，请求 145.7），Kopper 无法创建交换链。故障发生在 X11 缓冲接收阶段，早于 ASL 导入。BadAlloc 未细分到 Xwayland 内部的具体分配失败分支。

Mesa Venus vtest 的 X11 交换链先尝试 DRI3。交换链缓冲被拒绝后释放该轮资源，重试现有 CPU 提交，保留 GPU 渲染并在 CPU 读取完成前等待对应的提交栅栏。已有 CPU 提交交换链在同窗口 resize 时复用该路径。Wayland 沿用原来的提交方式。补丁为 dependencies/patches/native/tools/venus/mesa-26.3.1-x11-dri3-cpu-retry.patch，基于现有 Mesa 26.3.1 Venus vtest 包增量构建。

装机回归使用 ASL AUTO，日志选择 Venus Mali-G2-Ultra-NX。隔离 Firefox 配置仅强制 X11 协议，未设置软件 WebRender 或调试 WSI 参数，正式 APK 显示彩色页，文件菜单和拖动自由窗口角缩放后正常。Wayland 同页显示正常。该轮验证功能，未测 CPU 复制路径的长跑帧率或 CPU。已清理测试启动项并结束测试会话。

Venus X11 视频短测与 DRI3 恢复（2026-12-06）。正式包在小米平板用同一段 1920×1080 60 fps 测试片做约 30 秒对照。最低 5 秒取 SurfaceFlinger BLAST 图层的有效实际呈现时间戳，图层可能重复合成视频帧。掉帧取 Firefox getVideoPlaybackQuality，CPU 为各稳定 PID 的 /proc/stat 差值，100% 表示一个逻辑核。

| 路径 | 图层平均 / 最低 5 秒 | Firefox 视频掉帧 | Firefox 进程合计 | Xwayland | ASL 图形 | virgl 合计 | SurfaceFlinger |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 原纯 X11 CPU 提交 | 46.8 / 43.4 | 1120 / 1830 | 140.2% | 36.9% | 24.8% | 4.9% | 14.2% |
| 原 Wayland | 105.7 / 87.2 | 12 / 1890 | 115.7% | 0.0% | 32.9% | 16.3% | 21.1% |
| 新纯 X11 DRI3 | 59.8 / 59.0 | 0 / 1860 | 94.1% | 2.1% | 33.4% | 16.8% | 14.5% |

隔离 Xwayland 探针确认 BadAlloc 是 DRI3 线性布局校验拒绝 1×1、单平面、stride=0 的缓冲。Venus vtest 无匹配 DRI3 设备时走已有 PRIME GPU buffer blit，生成带明确行跨度的线性 DMA-BUF，保留 DRI3 确实拒绝时的 CPU 提交。正式 APK 用 stock Xwayland 成功导入 3408×2190 AR24 linear、stride=13824，日志确认 Xwayland GPU 帧经 Wayland 送入 ASL。该路径有 GPU 转写及最终合成，未验证完全零拷贝。补丁 mesa-26.3.1-x11-dri3-linear-blit.patch 应在 x11-dri3-cpu-retry 补丁之后应用。纯 X11 页面的实测 DPR=6，CSS 视口 568×292，存在界面放大，浏览器控件占用的有效视频区域与 Wayland 有差别。本轮保留 DPI 问题待单独处理，清理了测试启动项和会话。

GTK 会话 DPI（2026-12-06）。旧版 GTK3 X11 读取 Xft 240 DPI 后又乘 GDK_DPI_SCALE=2.5，实测有效 600 DPI，Firefox DPR=6。Wayland 从 96 DPI 乘到 240 DPI。会话取消自身的额外乘数，由共用 GTK3 模块设置绝对 DPI，保留 Xft 对其他 X11 客户端的发布。新版平板实测两路 GTK3 均为 240 DPI，Firefox DPR 均为 2.5。纯 X11 Firefox 自由窗口点击菜单、选新标签页成功，Mousepad 文件菜单正常。ASL 自动选中 Venus，纯 X11 线性 DMA-BUF 导入成功，1080p60 短测约 295 帧未掉帧。Wayland 同片能播放，启动阶段出现 11 帧掉帧。本轮不做长跑。

### QQ 摄像头兼容对照（2026-12-06）

- 平板 QQ 音视频设置识别 ASL 的 PulseAudio 麦克风，检测按钮触发 Android AudioRecord。独立 Wayland 窗口已补上摄像头和麦克风的可见性绑定。
- 在 QQ 启动命令验证 `--enable-features=WebRtcPipeWireCamera` 已传入。重新进入音视频设置并点预览时仍未检测到摄像头，共享 D-Bus 上未观察到 Camera Portal 请求。临时桌面入口改动已还原。
- PipeWire 发布 `asl_camera` 为 Video/Source。隔离解包 Ubuntu 同版本 `pipewire-v4l2 1.6.2-1ubuntu1.3`，用 FFmpeg 以 V4L2 打开 `/dev/video0`，实读 20 帧 YUY2（640×480 @ 10 fps），另一次 25 帧得到 18 种帧哈希。系统没有真实 `/dev/video0`。兼容库拦截 open/openat，尚需验证依赖扫描 /dev 或 udev 的客户端如何发现设备，再决定是否接入。QQ 预览仍待通过。

- QQ 音视频 SDK 含 /sys/class/video4linux 和 /dev/video%d 枚举路径。隔离探针能在 Ubuntu 内补出 video0 目录项。QQ 同时预载发行版 libpw-v4l2 时，两种预载顺序均在启动阶段退出 139，尚未进入摄像头设置。已恢复桌面入口并确认常规 QQ 进程正常启动。后续应先定位预载符号冲突，再验证按设备路径和采集 FD 限定兼容范围。

- 延迟以 RTLD_LOCAL 加载 libpw-v4l2 的独立探针通过 VIDIOC_QUERYCAP（Android-Camera）。将绑定限定到摄像头 FD 后，FFmpeg 收到 12 帧 YUY2。QQ 对照分别追加仅接管摄像头的库、仅含目录枚举的库、无构造函数和拦截符号的空库，均在进入设置前退出 139。该轮故障早于摄像头打开，不能归因于 V4L2 采集。恢复原会话脚本后，同一正式入口重新启动 QQ，主进程持续存在。兼容探针仅留隔离目录，未集成。

- 将探针合并进已预载的 XCB 兼容库并保持原加载顺序，QQ 能启动并进入音视频设置，规避了追加预载库的退出 139。平板访问 /sys/class/video4linux 返回 EACCES。探针处理该返回值后，独立程序能列出 video0；另用 ASL 文件映射公开该目录，独立程序能读取 video0/name。两轮 QQ 真机预览仍未枚举到摄像头，日志未见探针接获 open("/dev/video0")。正式运行时库与启动脚本已恢复，探针留在平板隔离目录。下一次定位应从 QQ 真正执行枚举的进程和实际设备查询入手。

- 发布后继续在已登录 QQ 的音视频设置上用轻量 strace 对照。实际枚举来自 QQ 的 PPAPI 子进程（该轮 TGID 16530、线程 16565），其映射包含自更新目录下的 broadcast-core.so、libAVSDKPlugin.so 和 libbugly.so。进入设置和点击预览时，线程重复成功打开映射后的 /sys/class/video4linux，getdents64 已返回 video0。将 video0 从目录改成标准 sysfs 形式的符号链接后，仍能读取目录项，界面依然无摄像头，未观察到打开 /dev/video0 或 VIDIOC_QUERYCAP。此轮瓶颈已缩到目录条目读取之后、V4L2 打开之前。独立 dlopen 对照能复现 libbugly 缺 gnutls_free，先载入系统 libcurl-gnutls.so.4 后通过，但运行中的 PPAPI 已加载该组件，不能将独立探针报错归为这次 QQ 枚举失败原因。正式 APK 未变更。

- 进一步区分 PPAPI 的定期目录指纹检查和真实 V4L2 枚举。隔离会话里移出再放回 video0，触发真实枚举，捕获 open("/dev/video0", O_RDONLY|O_NONBLOCK) = ENOENT。直接调用同一份 QQ 音视频模块的设备枚举函数，保留相同目录映射时，无桥接返回 0 个设备，限定到摄像头 FD 的桥接返回 1 个设备（索引 0）。先前实验过早还原既有预载库，预览子进程晚于主进程启动，实际加载了旧库。后续须核对预览进程的映射和出帧后再回收实验库。

### QQ 预览协商（2026-12-07）

在隔离会话中保持兼容库可用，直到 QQ 的 PPAPI 预览子进程真正加载它。QQ 音视频设置显示 Android-Camera；点击预览后，连接 PipeWire 成功，但没有触发采集。V4L2 探针显示 QUERYCAP、ENUM_FRAMESIZES 和首个 ENUM_FMT 正常，ENUM_FRAMEINTERVALS 返回 ENOTTY，尚未开始 STREAMON。第二轮隔离构建仅对当前已发布的 640×480 YUY2 模式补报实际 1/10 秒帧间隔，等待 QQ 预览复测。未合入正式 APK。

- 补报 10 fps 后，QQ 预览不再卡在枚举，S_FMT、REQBUFS、QBUF、S_PARM、STREAMON 均成功。平板实际预览为绿块。V4L2 日志只看到 1–2 次 DQBUF 成功，随后 DQBUF 返回 EAGAIN，QQ 紧接着 STREAMOFF。独立 FFmpeg 先启动相同 PipeWire 源并保持 Android 采集时，再开 QQ 仍出现同样的停流顺序。下一步要对齐首包 bytesused、stride、缓冲内容和 FD 就绪信号，区分首包像素错误与提前停流。正式 APK 未改。

- 绿屏首帧按 V4L2 缓冲统计，无截图或原始帧留存。QQ 协商 YUYV (0x56595559) 640×480，stride 1280，sizeimage 614400；首个 DQBUF 返回 index 0、bytesused=length=614400，2400 处抽样的 Y/U/V 均值为 0/128/128，是中性待机黑帧，不是绿色或空缓冲。之后 QQ 的 DQBUF 返回 EAGAIN，随后 STREAMOFF。相同桥接下 FFmpeg 能持续取帧并从待机黑帧切换到真实采集统计。现有证据把可见绿块限制在 QQ 取得待机帧后的上传、转换、呈现或停流状态，未定位具体渲染步骤。后续应先在隔离会话验证修正 FD 就绪与帧出队衔接后，QQ 是否能收到真实首帧并继续预览。

- 后摄黑屏轮仍在待机黑帧后随 EAGAIN 停流。隔离版在 EAGAIN 后短等下一次可读，QQ 收到真实后摄帧，实机短暂显示正常。紧接着上游桥交付 index 4，flags=0x2000 不包含 V4L2_BUF_FLAG_MAPPED，QQ 此前只映射索引 0–3，随后音视频子进程崩溃。追加丢弃未映射缓冲的防护对照未验收：STREAMON 成功，PipeWire 已连接至 QQ，eventfd 计数为 0，界面持续等待，未出现 DQBUF 成功。该对照也影响了同时打开的 FFmpeg，后续应排查共享 PipeWire 图和 V4L2 缓冲协商，避免靠阻塞重试或事后丢帧。已恢复正式库并终止隔离采集。

- 发现旧 GStreamer 发布进程 PPID=1，留下第二个 asl_camera；保活订阅误绑到旧节点。修复发布进程的 TERM 转发，并让保活只订阅本次启动后出现的新 serial。修复版 APK 在小米平板覆盖安装。连续两轮关闭时节点数为 0、启用时节点数为 1 且保活连到该节点。独立 V4L2 客户端采集后摄 Camera ID 0 的 45 帧（41 个不同哈希）。QQ 的 V4L2 预览仍在隔离会话复测。

- 清理后 QQ 仍转圈。单节点隔离日志显示 STREAMON 成功，随后实际收到未映射的索引 10，现有过滤对照把它归还，但下一次出队 EAGAIN 后 QQ 停流。独立 V4L2 程序主动请求 4 个缓冲，发行版桥协商出 16 个，只映射 0–3 时可独立复现越过已映射范围。把 PipeWire 消费端缓冲参数固定为 4 的隔离构建仍返回 16。仅过滤未排队缓冲的对照未通过持续取帧。后续需要把应用请求的 V4L2 槽和 PipeWire 内部缓冲池解耦，同时验证事件通知；清理重复摄像头节点已验收，但并未解决此故障。

- 隔离版将应用请求的 V4L2 MMAP 槽和 PipeWire 内部缓冲池分开。PipeWire 帧复制进已 QBUF 的应用槽，再通过 eventfd 按已交付帧数发出通知。重启摄像头发布后，同一独立程序请求、获配并映射 4 个槽，收到 45 帧，未越界。移除 RT_PROCESS 后，同一探针再次通过。真机 QQ 已启动这一隔离版，等待预览验证。原型与构建位于平板 /tmp/asl-qq-camera-qa，未合入正式 APK。

- QQ 后摄预览验收，用户确认画面正常，日志连续收到 560 多帧。预览框右侧有比例留白，摄像头输出为完整 640×480 YUYV。将会话级 V4L2 桥接和摄像头发布进程清理合入 ASL，初始化和版本升级部署相同资源。
- 暂缓两项：分别发布前置和后置摄像头供 Linux 应用选择，并实测 Camera2 是否支持双路并发；按设备实际能力发布 16:9、720p 等更多采集模式，保留现有 640×480 模式。

### 首次初始化中文支持（2026-12-07）

用独立应用 ID 在小米平板复现：Ubuntu ARM64 rc7 镜像校验和解包通过，初始 APT 索引目录为空，字体、简体中文语言包和辅助功能依赖没有可用候选。修复在安装前按现有签名规则刷新索引，非零时单独显示索引错误。修复版从相同已校验镜像走完中文支持、FFmpeg 和运行时检查，内置终端写入的临时文件已在 Ubuntu 文件系统读回。Ubuntu 镜像版本、大小与 SHA-256 随 APK 固定，下载改为 ASL Release 原样镜像，保留上游来源记录。

- 首次安装缺 gdbus 导致共享 D-Bus 就绪误判，改用镜像已有的 dbus-send 发出 GetId 请求。补齐 libglib2.0-bin 并在图形启动前编译窗口布局默认值。独立测试安装冷启快捷方式通过。内置旧版 xmessage 实测收到关闭后 exit_group(1)，导致 ASL 显示 X11 exited (1)。换成使用标准 GTK3/X11 关闭事件的内置测试窗口，并迁移旧入口。小米平板实测宿主确认关闭及窗口内关闭按钮均正常返回应用页。

### 独立窗口启动切换与关闭延迟（2026-12-07）

- 小米平板用 WPS Office 正式入口复现。启动过程中有一个约 300 ms 的临时顶层，旧版为它创建 Android 任务时会短暂切走主窗口。临时顶层的实际内容未取样。点击 WPS 自绘的 × 后，最后一个 Linux 顶层已取消映射，启动进程仍在后台，旧版因等待进程退出而留下黑页。
- 当前由合成器报告是否还有映射的顶层。新增的独立顶层持续出现 450 ms 后才创建 Android 任务。启动交接保留 1 秒观察期，已有稳定窗口的会话在最后顶层消失后把观察期缩短到 120 ms，另外还有 Android 轮询和切换动画的开销。小米平板短测一轮，点击 WPS 的 × 后约半秒时已回到应用页。
- 后续改用合成器的顶层映射、取消映射和销毁事件，按会话和窗口 ID 更新 Android 任务。优先验证同一轮提交里的窗口替换能否直接衔接。客户端关闭最后一个顶层时，等待真实的取消映射或销毁信号，再按会话状态收起宿主窗口。保留启动交接的保护，并验证前后台、同会话多顶层、关闭后立即重开以及其他 Linux 会话仍可操作。测量从最后顶层取消映射到 Android 任务移除和画面切换的时间。

同批待处理问题：

- QQ 多数功能页现在会另开 Android 窗口。后续抓实际顶层类型、父窗口归属和焦点变化，确认哪些页面应留在原任务，哪些是真正独立的窗口。优先按窗口角色和归属做通用分流。
- WPS Office 欢迎页待优化。先确认启动时短暂出现的顶层是否为欢迎页，再考虑在当前任务内显示并平滑交接到首页。
- IntelliJ IDEA 当前未看到欢迎页。先检查无项目冷启动时 IDE 是否创建欢迎窗口，再确认它是否被启动过滤、窗口归属或焦点切换影响。现阶段仅记录现象。
- 从「WPS 表格」入口启动仍会来回切换。分别抓它和「WPS Office」入口的顶层创建、映射及任务切换时间线，判断现有短暂窗口过滤漏掉了哪种启动顺序。

### WPS「新建文档」一直加载（2026-12-07）

- 小米平板经 WPS Office 首页「新建 → 文字」复现。WPS 主窗口正常打开，在同一个窗口中新建文档标签持续转圈。用 Ctrl+O 打开 WPS 随包的 /opt/kingsoft/wps-office/office6/asso_template/wps.docx，可以进入编辑器。合成器日志未发现新建时出现独立顶层。
- 终止已失去 Wayland 套接字的上一轮 WPS 残留进程、临时补齐旧式 D-Bus machine-id 链接、备份并隔离 docers 的 HTTP 和代码缓存，均未让页面恢复。原有缓存和文件布局已恢复。短时系统调用跟踪观察到 DNS 查询和成功建立的 TCP 连接，尚无证据表明转圈由 DNS、网络或特定脚本失败引起。
- 后续以实际加载的 CEF 页面为准，核对首个失败资源、JavaScript 控制台和本地 JS API 回调。确认根因后再改运行时，避免按猜测替换 WPS 自带资源。

### Chrome 输入法（待排查）

用户报告 Google Chrome 的输入框无法唤起 Android 输入法，文字也无法上屏。后续分别检查可编辑区域命中、输入连接与弹键盘请求，以及标准输入法提交到 Linux 客户端的路径。

WPS 文件系统复查：从点击「新建 → 文字」开始跟踪 WPS 和 CEF 的文件调用，CEF 能创建缓存数据库，未观察到临时 Office 文档的创建请求或该请求被拒。通过本地模板另存为验证 WPS 能写出有效 DOCX。另存为默认桌面原本不存在，已在初始化和既有 Ubuntu 图形会话补齐标准 XDG 用户目录，保留已有配置。修复版已在小米平板生成桌面、下载和文档目录配置，内嵌新建页仍会转圈。下一步抓 CEF 实际加载地址与本地回调，区分页面尚未加载与加载后未能请求创建。

WPS 后续复测：诊断会话重新打开「新建 → 文字」时成功出现空白文档。撤掉临时入口和本地调试端口，退出后从原 WPS Office 图标冷启动，再次打开空白文字文档。本轮未捕获故障时的 CEF 导航或回调错误，因此转圈的根因仍未确认，现有 XDG 用户目录修复保留。若复现，应在页面首次加载前启动轻量探针，并同步比较同一入口的成功和失败轮次。

WPS 重开再次复现：当前会话与一个已无 Wayland 套接字的旧 WPS 进程并存。退出当前窗口，只终止归属已关闭会话的两条残留进程，再从正式入口打开，仍复现「新建 → 文字」转圈。失败轮看到 CEF 的本地端点 bind 成功，以及 WPS 发起的 TCP 连接成功，未抓到能解释新建失败的 HTTP 状态或本地创建回调。暂不把故障归因于旧进程或网络，保留失败现场用于下一轮。

WPS 跨会话 IPC 定位：WPS Office 会话 5100 的 CEF 子进程看到单实例锁由另一会话 5099 的进程持有并退出。Office 随后在自己的 TMPDIR 查找同名套接字，跟踪中同一个重写路径出现 137 次，连接返回 ENOENT。临时让两会话共用目录后，实际 connect 返回成功。正式会话入口改为共用短路径 /tmp/asl-gui，保留显式配置的 TMPDIR。新版装到平板，确认 WPS 客户端与 CEF 使用共享目录并创建对应套接字。新建页仍能转圈，说明这条 IPC 故障之外仍有阻塞。后续只跟踪套接字建立后的首个页面导航与本地创建回调。

WPS 二次排查：内嵌浏览器通过 IPC 收到随包的 knewdocs/res/enterprise/index.html 页面导航请求及页面初始化消息，失败轮同一 URL 回报 ERR_ABORTED。跟踪未看到该 HTML 的文件打开操作，因此不能仅凭错误码归因为路径格式或文件权限。临时路径对照探针未命中要改写的导航调用，已撤掉，没有改 WPS 安装文件。

另一个重开故障已定位：旧缩短路径的 Unix socket 文件仍在，但无监听，重开客户端对它反复收到 ECONNREFUSED。图形会话现在用共享锁复用同一批活跃会话的 TMPDIR，最后一个会话退出后生成新目录，规避旧端点且不删除其他会话的套接字。正式包在平板两次冷启生成不同目录，WPS 内嵌新建仍会转圈。通用临时目录修复合入，WPS 页面导航取消的触发原因待继续定位。

WPS 空白文档入口对照（2026-12-08）：在首页新建页转圈的同一会话，关闭转圈标签后点顶部「＋」右侧下拉菜单 →「文字」，直接进入空白文档。关闭 WPS 并从正式图标重开，重复下拉入口也成功。转圈现场的 CEF 仍属于活动会话，旧会话残留的另一个进程是 WPS 主进程。后续通用关停应按会话追踪辅助进程，确认所属会话已退出且没有存活会话使用之后再回收。一次 CEF 导航取消不应触发杀进程。

Chrome 输入法复测（2026-12-08）：Chrome 正式入口走 Xwayland，旧版触碰网页输入框后已有 Android InputConnection，但键盘未显示。ASL 在 IBus 会话就绪后向使用 GTK IM 模块的客户端提供 IBus 默认值，并让 AT-SPI 命中兼容 WINDOW/SCREEN 坐标和已失效的辅助节点。小米平板复测正常弹键盘，选中的中文实际进入 Chrome 网页搜索框，未提交搜索。点空白处收起键盘不稳定仍待处理。按 AT-SPI 的单次否定结果强制收起的试验会误判 Chrome 的真输入框，已撤掉，正式测试包重新安装后确认能弹键盘。


### 独立窗口与托盘的协议边界

- Openbox 的 `client_iconify` 和 `client_activate` 用于仍由窗口管理器管理的窗口。独立窗口应按窗口身份记录焦点和最小化状态。应用自行撤回全部窗口时，如进程仍在运行且托盘注册有效，保留会话。显式退出和进程退出按原来的收尾路径处理。
- 参考 Xfce Panel 的 `systray-manager.c`。XEmbed 注册后把应用的真实图标窗口嵌入托盘，用户输入由 X11 路由给该窗口。QQ 真机注册的是 XEmbed。直接投递按钮事件未恢复窗口，XTest 对照恢复了窗口。对照代码仅用于定位，正式方向是展示真实托盘入口。
- StatusNotifierItem 注册后，用户可通过标准 `Activate(x, y)` 或托盘菜单操作。KDE 的 `xembed-sni-proxy` 将 XEmbed 适配到 SNI 时仍需要桥接按钮事件，XEmbed 本身没有等价的应用级 Activate 方法。
- 消息投递单独验收。桌面模式已看到 QQ 经 `org.freedesktop.Notifications.Notify` 发出的 Android 通知。独立窗口已测到 QQ 在后台写入消息数据库，尚未确认它在相同焦点和窗口状态下发出 Notify。

参考 [Openbox client.c](https://github.com/danakj/openbox/blob/master/openbox/client.c)、[Xfce Panel systray-manager.c](https://github.com/xfce-mirror/xfce4-panel/blob/master/plugins/systray/systray-manager.c)、[KDE Plasma XEmbed 代理](https://github.com/KDE/plasma-workspace/blob/master/xembed-sni-proxy/sniproxy.cpp) 和 [StatusNotifierItem 规范](https://specifications.freedesktop.org/status-notifier-item/latest/status-notifier-item.html)。
