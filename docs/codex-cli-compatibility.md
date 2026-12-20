# Codex CLI 兼容性验证

在小米平板的 ASL 隔离 Ubuntu 中，用官方 npm 的 Linux ARM64 0.179.0 平台包复测。已校验 registry 提供的包完整性。包内存在 codex-package.json、bin/codex 和 codex-path/rg。

- 将 CLI 单文件移出完整包，版本命令可用，但默认守护进程启动报告 no complete local package。完整包通过 ASL 执行时，也出现相同报错。
- 仅在隔离测试中对照了路径。静态构建在标准 Linux 路径下无法识别已存在的状态目录，使用宿主实际路径后能识别目录，但仍无法识别完整包。该对照不应作为正式启动配置。
- 用独立静态 ARM64 程序直接调用 newfstatat 和 statx，均无法解析 /home/asl 与 /etc/os-release；普通 Guest stat 可访问目录。当前通用路径转换依赖动态预加载，静态程序的直接系统调用没有经过它。上游 CLI 的安装检测使用 std::env::current_exe 查找包旁资源。
- 测试没有使用真实 API 密钥或发起模型请求。当前未将 Codex 专用参数或路径写入 ASL。

正式修复需要通用的静态 ELF 运行时路径和可执行文件身份支持。验收需要从原目录、符号链接和更新后启动完整包，检查 daemon 启停、会话目录和工具资源定位。

## 平板原生 shell 通用映射对照

- 同一静态 ARM64 探针在映射前访问 /home/asl 时，newfstatat 和 statx 都返回 ENOENT。使用已核对 SHA-256 的上游通用兼容组件后，两种调用都成功。
- 用完整官方 Codex 0.179.0 ARM64 包试跑，CLI 找到完整安装并复制了受管守护进程包。守护进程创建后记录 os error 13，控制 socket 没有建立。随后 stop 返回 notRunning。
- 这组实验在 adb shell 的独立目录进行。隔离 ASL 应用 UID 直接启动测试目录中的组件时被系统拒绝。未修改 Android 权限，未合入正式包。应用内默认启动和守护进程启停仍待验收。

## 守护进程错误码定位

- 平板 adb shell 复现中，守护进程子进程启动成功。服务进程对 /tmp/codex-daemon-2000 下的文件系统 AF_UNIX 地址执行 bind，系统调用返回 -EACCES（-13）。随后客户端轮询控制 socket，得到 ENOENT。
- 把 Guest /tmp 映射到另一个可写的 shell 临时目录后仍返回 EACCES。使用系统 nc 独立复现，同样的 AF_UNIX 文件系统 bind 在 /data/local/tmp/ct 返回 EACCES，在隔离 APK 私有目录以该应用 UID 执行返回 0。仅把路径移短无法解决 shell 对照中的拒绝。
- 下一轮应用内候选须使用 APK 正常打包的运行时组件和应用私有临时目录，再验证静态程序的路径识别、控制 socket 双端和默认 CLI 启停。shell 跟踪不算应用内验收。

## 隔离 APK 候选

- 独立包名的 Debug APK 已打包固定摘要的 ARM64 通用映射组件并装到用户 12。组件能从 APK 原生库目录执行，Guest /tmp 映射到应用私有 cache，未改 Android 权限。
- 官方完整 0.179.0 包能识别安装并报告 daemon started。服务端对过长地址创建短别名后，bind 返回 0。另起映射进程的客户端没有共享该别名，connect 仍使用超过 sockaddr_un 容量的宿主路径并返回 ENOENT。缩短状态目录对照仍触发相同问题。
- 验收未通过。需让 bind 与 connect 跨独立启动共享可回收的私有 socket 地址，验证默认交互启动、独立客户端连接和完整停止后再进入正式构建。

## 跨进程长路径对照

- 已核对 PRoot 固定提交 4dba3afbf3a63af89b4d9c1a59bf2bda10f4d10f 源码摘要。src/syscall/socket.c 在宿主路径超过 sun_path 时使用 mktemp 生成短路径，并把映射存进当前跟踪器的 Binding。因此独立启动的跟踪器不会继承映射。
- 平板隔离 APK 私有目录用两个独立 nc 进程实测。服务端先通过短路径 bind，将 socket 节点移动到 134 字节的目标路径。客户端通过指向目标节点的短符号链接成功接收到 asl-socket-ok。这验证了同文件系统上可通过真实 socket 节点跨进程共享，保持应用正常的文件名和 unlink 语义。集成时仍需验证原子发布、不覆盖已有端点，以及失败和正常关闭时的清理。

## 跨进程地址发布候选

- ARM64 候选改用私有短路径 bind，再用 renameat2 的 RENAME_NOREPLACE 把真实 socket 原子发布到长路径。独立 connect 用私有短符号链接访问同一节点。两端临时地址均在应用私有目录。平板的 SELinux 拒绝 socket 硬链接，因此使用 renameat2。
- 重新编译并装入隔离 APK 后，官方完整 Codex 0.179.0 从长状态路径启动返回 started，独立客户端查询返回 running。stop 请求后守护进程退出、控制 socket 消失，但 stop 未在测试时限内返回，且 pid-update-loop 仍存活，已仅清理本次测试进程。
- 候选源码补丁已保存。默认 PTY 启动与完整停止仍需验收。该轮由隔离应用 UID 的验证脚本调用组件，尚未接入正式 ASL 启动入口。

## ASL 内置终端验收

- 已接入隔离 APK 的正常 shell 启动链路。动态 shell 通过 ELF 加载器启动静态程序时按 PT_INTERP 分流；没有按应用名称或命令参数分流。内置终端运行独立 ARM64 探针，直接 fstatat / statx 访问 /home/asl 和 /etc/os-release 全部成功。
- 同一个内置终端以默认参数运行完整 Codex 0.179.0，捕获登录方式选择界面。用独立进程执行 start、version、stop，依次返回 started、running、stopped，stop 退出码 0，随后查询返回 socket ENOENT。未使用 API 密钥或 --no-daemon。
- 守护进程验证脚本把启动命令放在后台，尚需核对前台 start 能否及时归还 shell；stop 后发现同一隔离会话的 pid-update-loop 残留，已检查命令行后定点清理。正式包尚未接入候选二进制。

## 正式构建与后续应用回归

- 前台启动状态由通用映射 supervisor 通过私有管道回传。平板内置终端以完整官方 Codex 0.179.0 验证，前台 daemon start 约 1 秒返回 0，独立 version 返回 running，stop 返回 0，停止后控制 socket 不可连接。以默认参数运行可进入登录方式选择界面。官方 stop 只停止受管服务，更新循环按自身策略运行；此前看到的 pid-update-loop 不等于服务未停止。
- 带原生二进制摘要校验的常规 Release 构建通过，原生源码补丁重放与真机测试源码一致。签名与平板原正式包相同，已覆盖安装并保留数据，正式终端确认启用静态 ELF 映射。
- 用户追加 Cursor、VS Code、IDEA 和国产 AI 客户端回归。正式环境未发现这三款开发工具的现成入口。拟先在隔离环境验证官方 Linux ARM64 包，国产客户端选用 Cherry Studio 和 Chatbox。安装、界面、编辑或设置操作分别记录，登录与实际模型调用单独验证。

## 开发工具与国产 AI 客户端

- 隔离 KDE 使用官方 ARM64 包，VS Code 1.151.1、Cursor、Cherry Studio、Chatbox 的 Debian 包均通过现有 ASL apt 安装流程。通过 Plasma 启动 ASL 自动生成的桌面入口复测，四款 Electron 应用均在 setuid 沙箱助手检查处退出。未改应用启动参数、应用兼容开关或系统权限。
- 四个 chrome-sandbox 文件现场均为 4755，属主为隔离 Android 应用 UID 1210227。Android /data 挂载包含 nosuid，独立探针的 unshare(CLONE_NEWUSER) 返回 EINVAL。现有 ASL 进程无法提供这两种上游沙箱入口，因此未把四款应用标为可用。没有通过伪报权限或关闭沙箱处理。
- IDEA 官方 2026.3.2（263.9005.84）ARM64 归档按厂商 SHA-256 校验，在隔离 KDE 中进入完整中文欢迎页并显示任务栏图标。此次范围为安装和启动，未验证 AI 账号、模型调用或完整项目工作流。

## 保留 Electron 沙箱的虚拟机对照

- 小米平板声明 android.software.virtualization_framework，普通及受保护 VM 属性均为 true。通过系统自带终端实际进入 droid@debian。相同设备上，ASL Android 进程环境的 unshare(CLONE_NEWUSER) 返回 EINVAL，而系统 Debian Guest 中普通用户执行 unshare -Ur id 成功。命令只在新建命名空间内显示 UID 0，退出后回到原 Guest 用户。
- ALR 独立测试 APK 的 USB 安装在隔离用户和主用户都被设备拒绝，返回 INSTALL_FAILED_USER_RESTRICTED / Install canceled by user。没有修改安装限制或 Android 权限。系统自带 Debian Guest 的结果仅证明所需的内核能力可用，尚未覆盖四个 Electron 应用的实际沙箱初始化和操作，也未证明 ALR 自有 Guest 能启动。

### 系统 Debian Guest 的应用级对照

- 通过 Android 标准 Download 共享目录传递官方 ARM64 包。在系统 Debian Guest 以 UID 1000 用 apt 安装 VS Code、Cursor、Cherry Studio、Chatbox，解包 IDEA。保留应用默认启动参数。VS Code 和 Cursor 看到了测试文件窗口，Cherry Studio 和 Chatbox 看到了真实 X11 主窗口。VS Code 已用 GUI 输入并从磁盘读回测试标记；其他应用的基本交互尚待验证。
- VS Code 与 Cursor 的实际 renderer 内核状态均显示多层 NSpid、NoNewPrivs=1、Seccomp=2、Seccomp_filters=1。Cherry Studio 的抽样 renderer 为单层 NSpid、Seccomp=0，不能据此将其标为已验证沙箱。Chrome 已打开官方首次条款窗口，未代为接受。IDEA 归档已解包，Guest 上尚未确认 IDEA 编辑窗口。
- ASL 原有默认浏览器兼容在命中启动规则时会添加 --no-sandbox。系统 Debian Guest 的对照验证了另一条通用能力路径：由真实 Guest 内核提供用户与 PID 命名空间及 seccomp，让 Chromium/Electron 使用其原有沙箱。没有为本次应用测试新增无沙箱选项或改变 Android 权限。

## 保持现有 ASL 环境的限制

- 从平板 Android 宿主 `/proc/config.gz` 直接确认 `# CONFIG_USER_NS is not set`，虽然 `CONFIG_NAMESPACES`、`CONFIG_NET_NS`、`CONFIG_SECCOMP` 及 `CONFIG_SECCOMP_FILTER` 为 y。独立 strace 再次确认 `unshare(CLONE_NEWUSER) = -1 EINVAL`。Android /data 仍为 nosuid。两种标准 Chromium Linux 沙箱入口在当前 ASL 宿主组合中均无法成立。
- 系统 Debian Guest 的结果是内核能力对照。根据用户要求，当前 ASL 仍保持自己的 Ubuntu 环境、数据和启动入口，未将应用重定向到系统 Debian，未安装 ALR 测试 APK，未修改 Android 权限。ALR 当前源码 Debug 构建通过，尚未作为这项修复的正式交付。

### IDEA 在现有 ASL 的基本操作

- 在 ASL 隔离用户的 KDE 中，通过 KRunner 用官方 IDEA 2026.3.2 正常打开新建测试文本。界面输入测试标记，使用 Ctrl+S 保存，再从 Guest 磁盘读回 IDEA_ASL_EDITOR_SAVED。打开、编辑和保存已通过。界面仍提示 File Watcher 放弃操作，外部文件变更同步未通过验收。未更改项目安全模式或应用沙箱设置。

### 文件监视根因

- IDEA 原厂 fsnotifier 在当前 ASL 中先报告已就绪，随后读取 /proc/sys/fs/inotify/max_user_watches 被 Android 拒绝并以状态码 2 退出。独立 strace 在同一隔离应用 UID 下确认 openat 返回 EACCES。
- 用原 ASL 内置终端在应用私有目录创建真实 inotify watch，收到 IN_CREATE 后通过。事件通道可用，当前失败发生在应用探测内核配额时。未修改 Android 权限，也未把估算值伪装成宿主内核配额。

### inotify 配额缺失回退对照

- IntelliJ 上游源码存在对不可见 procfs 配额条目的 ENOENT 回退。ASL 隔离候选用已有私有目录绑定机制，只有三项配额全部被 Android 拒绝读取时，才把该组从 Guest 的 procfs 视图隐藏。未提供假值，实际 inotify 权限和配额仍由宿主管理。
- 平板官方 IDEA 2026.3.2 的监视器收到 ENOENT 后仍以状态码 2 退出。此候选未解决该发行版的问题，已从正式源码撤除。现有 ASL 和应用的安全设置保持原样。

### 保留沙箱的宿主能力复核

- 再次从同一台平板读取内核配置。`CONFIG_USER_NS` 和 `CONFIG_PID_NS` 均未启用，`CONFIG_SECCOMP_FILTER=y`，`/data` 挂载带 `nosuid`。因此在当前 ASL 同内核运行模式下，应用既无法创建 Chromium 所需的用户及 PID 命名空间，也无法通过现有安装目录中的 setuid 助手建立沙箱。关闭沙箱只可作为用户明确选择的兼容路径，不计入保留沙箱的验收。平板当前为正式用户 0。

## 当前 ASL 隔离环境逐应用兼容回归

在小米平板 Android 用户 12、隔离包 dev.asl.initqa0120 的原 Ubuntu 环境测试。通过应用图标的「启动参数 → 沙箱兼容」分别开启 Cursor、VS Code、Cherry Studio、Chatbox 和 CodeBuddy CN，复核五个 desktop ID 均保存为启用。此开关给相应 Electron 应用关闭 Chromium 沙箱。未修改 Android 权限、正式用户的配置或安装包，未使用 ALR 或系统 Debian 代跑。

| 应用 | 原入口和实际操作 | 结果 |
| --- | --- | --- |
| Cursor 3.30.14 | 融合应用原图标启动，主进程带 --no-sandbox，呈现登录页。点 Log In 后观察期间仍在同一界面。 | 启动通过，登录跳转和编辑保存未通过验证。 |
| VS Code 1.151.1 | 融合应用原图标启动，主进程带 --no-sandbox。选择免登录，打开本地文本，输入后保存，磁盘读回 VSCODE_ASL_QA_SAVED。 | 本地编辑保存通过。 |
| Cherry Studio | 融合应用原图标启动后先回到列表并出现托盘。再次点原图标恢复主窗口，进入「配置其他服务商」。 | 界面交互通过，冷启动需二次点击。 |
| Chatbox | 融合应用原图标启动后先回到列表并出现托盘。再次点原图标恢复主窗口，跳过引导，新建对话并输入本地草稿。 | 界面交互通过，冷启动需二次点击。 |
| IntelliJ IDEA 2026.3.2 | 在隔离 KDE 打开本地测试文件，输入后保存，读回 IDEA_SANDBOX_QA_SAVE 和 IDEA_ASL_QA_RESAVE。 | 编辑保存通过，外部 File Watcher 仍报告放弃操作。 |
| CodeBuddy CN 4.12.0 ARM64 | 腾讯官方 Debian 包经隔离 ASL apt 安装成功。融合原图标多次启动后退回应用列表。KDE 用 ASL 生成的同一桌面文件启动，确认主进程带 --no-sandbox。完成风格选择和跳过导入，点登录拉起 Chrome 首次条款。 | KDE 启动和引导通过，融合入口未通过。未接受浏览器条款，未登录或验证编辑保存。 |

Cherry Studio 与 Chatbox 未配置 API 密钥，也未发送模型请求。CodeBuddy 官方版本来源：https://www.codebuddy.cn/docs/ide/release-notes/release-notes

### 融合模式启动与首窗交接复测

- 隔离 APK `dev.asl.initqa0120`，Android 用户 12。三个应用继续使用已开启的逐应用沙箱兼容。正式包未覆盖，未修改 Android 权限。
- CodeBuddy CN 的官方桌面入口经 CLI 启动 GUI。融合会话以前在启动命令一返回就拆掉 Xwayland，KDE 的 Xwayland 则随桌面继续运行。隔离候选在同一会话记录到启动器 `status=0`，随后收到应用窗口映射；在前台观察约 20 秒，窗口持续显示。启动后出现 OS keyring 提示，未选择降低加密或登录。
- Cherry Studio 和 Chatbox 原先会被托盘留后台逻辑过早处理。AUTO GPU 预检会创建并撤销测试窗口，旧逻辑会把它计作应用曾经显示过的窗口。候选将首窗统计推迟到预检结束且实际应用命令即将启动，并在启动期为短暂撤销的窗口保留交接时间。
- 三款均从融合应用原图标冷启动一次。实际启动标记到首窗映射分别为 CodeBuddy CN 约 1.20 秒、Cherry Studio 约 2.46 秒、Chatbox 约 2.86 秒，不含 GPU 预检和 Android 启动时间。Cherry Studio 和 Chatbox 均保持前台并注册 XEmbed 托盘，无需第二次点击。Chatbox 关闭到托盘仍生效；随后主动重开时仍可停在「仍在后台运行」，此问题与冷启动分开记录。
- 隔离 Debug APK 构建通过，改动文件 `git diff --check` 通过。

### 融合模式托盘恢复与授权入口复测

- 仍在小米平板 Android 用户 12、当前 ASL 隔离 Ubuntu 环境。修复前 Chatbox 关到托盘后，原图标产生的 activate 请求到达 XEmbed 宿主，指针命中已注册的实际图标，XTest 接收按下和松开。一次点击和追加第二次点击均未让应用重新映射主窗口。
- 保留原 XEmbed 激活。短暂等待后若主窗仍未映射，仅向该会话中原窗口所属进程提供的 Chromium/Electron 单实例端点发送激活。检查 PID、显示、应用会话标识和 Unix socket 对端凭据。没有重启应用或向其他实例发送请求。单实例协议依据 https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/browser/process_singleton_posix.cc 。
- 最终隔离 APK 真机回归。Chatbox 和 Cherry Studio 均单点原图标冷启动，右上角关闭后返回应用列表且原进程留在托盘，再单点原图标恢复。Chatbox 保留 PID 24488 和原草稿，原实例返回 ACK。Cherry Studio 保留 PID 25803，原 XEmbed 激活已恢复窗口，未触发单实例回退。
- Cherry Studio 的「连接 CherryIN」成功拉起 Chrome；核对进程的外部目标域名为 open.cherryin.ai。Chrome 先显示首次使用条款，未接受条款，网页内容和回调未验收。Chatbox 此版本的登录入口打开应用内邮箱验证码对话框，未填写邮箱或发送验证码。
- Python 语法检查、改动文件 diff 检查和 Debug APK 构建通过。正式包安装路径未变，未修改 Android 权限或应用专用规则。

### 浏览器授权页与 KDE 默认浏览器复测

- Android 用户 12，当前 ASL 隔离 Ubuntu。临时安装 Firefox ESR 153.8.0，并从 ASL 默认应用设置选为浏览器。Firefox 实际加载普通 HTTPS 页面；正式用户的默认浏览器、数据和权限均未改动。
- Cherry Studio 从融合原图标打开「连接 CherryIN」，真实请求在 Firefox 加载 open.cherryin.ai 的登录/注册界面。未使用虚构授权码。真实账号授权与回到原窗口仍待核验。
- Cursor 从融合原图标打开「Log In」，看到 Firefox 加载实际登录页。中继诊断确认源为 cursor.desktop，目标为 cursor.com，浏览器页面完成外部跳转。未登录 Cursor 账号。
- CodeBuddy 在 KDE 的旧流程中可复现 xdg-open 打开普通 HTTPS 时返回成功，KIO 实际走了原始 Chrome 入口，Chrome 随后在 SUID 沙箱检查处退出。Plasma 启动后会把桌面标识重设为 KDE，单靠更改启动脚本中的桌面标识不足以持久生效。
- 通用修复从同一份 ASL 默认应用设置生成 KDE 的标准 MIME 默认表，由 KDE 在自己的会话内使用受管桌面入口。融合模式继续使用现有 URI 中继。KDE 表放在 ASL 私有 XDG 配置目录，未改用户已有的 mimeapps.list。最终隔离 APK 重启后实际查询 HTTPS 默认项为 Firefox ESR QA；从 CodeBuddy 官方 KDE 桌面入口点登录，Firefox 在同一 KDE 会话加载了 codebuddy.cn 登录页并显示扫码入口，未扫码。
- 隔离 Debug APK 构建及本轮文件差异检查通过。用户暂不授权，本轮未验证 CherryIN 回调；复测结束后恢复了隔离用户原默认浏览器 Google Chrome。

### v0.1.21 正式用户覆盖验收

- 正式 Release APK 使用原证书签名，SHA-256 为 ab983c0fb9074452049af67a1d60e71f340c9c15f2c83272e7a46ae760a2227a。覆盖安装到小米平板 Android 用户 0，版本 0.1.21 / 22，原 CE 与 DE 数据目录 inode 保留。候选的 APK 原生库与覆盖前正式包逐文件一致。
- 看板、KDE、Konsole 文件写入读回通过。KDE 使用现有 Chrome 经 xdg-open 成功加载 example.com。
- 正式环境通过现有 APT 安装四款测试应用并逐应用开启沙箱兼容。Chatbox 和 Cherry Studio 均从原图标单点冷启动，关闭进托盘后原图标恢复，进程 PID 分别保持 26276、27640。
- 正式融合模式下，CherryIN 和 Cursor 点击登录后均未观察到浏览器在前台打开；关闭本轮启动的 KDE Chrome 后，CherryIN 再试仍停在应用。CodeBuddy 融合入口打开但提示缺少系统密钥环，未使用较弱加密。未做账号授权。发布条件未达到，未推送或发布。

### v0.1.21 正式 Chrome 登录和协议分发

- 自动匹配浏览器时，旧融合模式的 xdg-open 直接执行 Linux 默认桌面项，Chrome 在沙箱检查处退出。修复后仍按系统默认浏览器解析，但由 ASL 受管入口启动并前置窗口。正式 Chrome 加载了 CherryIN 登录/注册页和 Cursor 登录页。KDE 同时开启时，首次打开可出现既有「继续打开」提示。
- 正式 Chrome 用本地无凭据页面触发 cherrystudio 协议，用户手势确认一次后，ASL 在日志确认路由至 CherryStudio.desktop，前台恢复原窗口，PID 19707 保持不变。没有执行真实账号授权或验证服务端回调。
- CodeBuddy 融合模式的系统密钥环提示保留为待处理项，没有选择弱加密或修改 Android 权限。
- 最终签名 APK SHA-256 为 545f021af629be0015baa760c2cf0d6ea443b9d9016a130c5abaae170abfe0b7。

### CodeBuddy 的 Secret Service 隔离验证

- 隔离 Ubuntu 起初只有 org.kde.kwalletd6 激活项，缺少 org.freedesktop.secrets。安装 Ubuntu 的 gnome-keyring 50.0-1 后，隔离 KDE 的 D-Bus 查询真实返回 Secret Service collection，初始没有 default alias。
- 候选将 Secret Service 提供者接入图形组件安装，复用已有会话 D-Bus。对具备 Electron 资源的安装包选用标准 gnome-libsecret 后端，保留用户显式指定的 password-store。未修改应用文件、Android 权限或正式 APK。
- CodeBuddy CN 从融合原图标启动，命令行确认选用 gnome-libsecret，实际启动 gnome-keyring-daemon，进入登录引导，无弱加密提示。点击登录经 ASL HTTPS 中继拉起 Chrome，隔离 Chrome 显示首次使用条款，网页内容未验收。
- 从 KDE 应用入口独立重启，CodeBuddy 同样选用 gnome-libsecret，真实 Secret Service 弹出「为新密钥环设置密码」。未自动设置空密码，未接受 Chrome 条款。正式环境 v0.1.21 未覆盖。
- 用户在隔离 KDE 的系统提示中完成非空密码初始化。重新走 CodeBuddy 引导后，Chrome PID 32300 收到 copilot.tencent.com 登录目标并显示首次使用条款。融合与 KDE 均确认能拉起 Chrome，无需选择弱加密。Chrome 条款未代为接受，登录网页呈现及账号回调单独待测。
- 用户完成 Chrome 首次使用确认后，隔离 KDE 的原 CodeBuddy 会话在 Chrome 实际加载 codebuddy.cn 登录页并显示扫码入口。未扫码。已确认文件权限为 0600 的 Default_keyring.keyring 落盘，仅核对文件元数据。

### Secret Service 正式覆盖与更新入口

- v0.1.22 真机候选覆盖后，应用 CE/DE 数据目录标识保持一致，现有环境完成图形组件升级。首次初始化和覆盖升级共用图形组件安装，缺少 Secret Service 服务文件时会重新执行安装。
- 小米平板正式融合模式从 CodeBuddy CN 原图标进入首次引导，无需选择较弱加密即可打开 Chrome 的 CodeBuddy 登录地址。未登录账号。
- 隔离系统的 gnome-keyring 中文目录已核对，包含创建及解锁密钥环的词条。gettext 兼容层已覆盖隐式默认目录，真实弹窗需在新建或重新解锁密钥环时验收。
- 正式候选的「关于」页已连通 GitHub Release，安装版本高于当时公开的 v0.1.21 时显示「暂无更新」。下载及覆盖安装由系统处理。

### v0.2.0 密钥环汉化验收

- 小米平板隔离用户，通过同一个 Secret Service D-Bus 连接创建临时密钥环并请求认证。Ubuntu 打包的守护进程使用默认 messages 翻译域，导致标题和说明保持英文。兼容层只在守护进程未注册翻译域时选择 gnome-keyring。
- 替换隔离环境的兼容库并重新激活守护进程后，新建密钥环弹窗的标题、正文、密码和确认标签以及取消和继续按钮均显示中文。点击取消，未创建密钥或修改正式密钥环。

- GitHub v0.2.0 正式 APK 发布后，平板上的 v0.1.22 设置齿轮显示「有新版本」，关于页显示 v0.2.0。点击下载更新，经小米浏览器下载 90,430,891 字节，设备 Sha256 与 GitHub 资产一致。
- 从浏览器交给系统安装器确认覆盖，安装器显示 0.1.22 → 0.2.0。升级后正式用户 CE/DE 数据目录标识均保持一致，原 Ubuntu 运行时进入就绪状态，设置齿轮清除更新提示。

## 浏览器授权的 token 交换对照

- 真机真实回调到达 Codex，本地错误页显示 token_exchange_failed。用桌面版随包静态 ELF、临时配置和无效测试码复现发送失败。相同 Ubuntu 内 curl 空 POST 到 token 端点收到 HTTP 400。
- 本机透明 CONNECT 对照解析出 IPv4/IPv6，通过 IPv4 建立 TCP，记录到客户端、服务端握手记录，最终无效测试码收到 HTTP 401。该对照不终止 TLS。显式静态路径映射进一步捕获到 Android 宿主形式 SSL_CERT_FILE 在 Guest 内产生 ENOENT。用同一 Ubuntu CA 的 Guest 路径后，直连也收到 HTTP 401。
- 通用静态 ELF 分派将本 Ubuntu 根内的单一路径 SSL_CERT_FILE 和 SSL_CERT_DIR 转回 Guest 路径。隔离 APK 的原生启动器已用继承的 CA 设置通过无效测试码的直连验证。未使用真实账号凭据，未覆盖正式环境。

隔离 APK 从普通 Bash 启动的最终回归使用与正式平板一致的 ELF（SHA-256 8258eb0e4ebc1e36afd199f9f043b3b7c81fd3bbd164f497838d5a3c0566c8a5）。沿用继承的 CA 设置，无代理直连，假授权码收到 HTTP 401。此项验证网络交换到达服务端，真实账号和 Electron 窗口端到端登录尚未验收。

## Ubuntu npm 生命周期兼容

- 构建 32 的隔离 Ubuntu 原先未安装 Node.js 或 npm。从 Ubuntu 软件源安装后得到 Node.js 22.22.1 和 npm 9.2.0。npm 9 在后台运行无网络的最小 postinstall 时也复现 Exit handler never called。Claude Code 2.1.353 使用 npm 9 的前台执行模式通过，普通 Node 子进程的 pipe 和 inherit 均收到 exit 和 close。
- 固定同一 Node.js、缓存和 Claude Code 版本时，npm 9 失败，npm 10.9.4 完成安装及 CLI 启动。处理采用 npm 版本升级，未改通用子进程或静态 ELF 代码。
- npm 10.9.4 上游 registry 制品使用 dependencies/runtime/build-npm-deb.py 打包为 npm_10.9.4+asl1_all.deb。首次初始化接入同一包，已有环境只升级检测到的旧版 npm。隔离 APK 覆盖升级通过，原命令 npm install -g @anthropic-ai/claude-code 安装成功，/usr/bin/claude 可显示版本及帮助。原 Codex 图标使用无效授权码得到 token HTTP 401。

- 独立包名 dev.asl.npmfirstqa 在小米平板完成完整首次初始化。Node.js 22.22.1 来自 Ubuntu 软件源，npm 10.9.4+asl1 来自随包 Debian 资产。原命令安装 Claude Code 2.1.353 成功。Codex 原图标的无效码 401 在使用同一 npm 包的隔离覆盖升级环境验收。
- 隔离 KDE 实际触发 GNOME 密钥环新建提示，点击密码和确认框均记录 focus=false、hit no，Android 不弹键盘。取消提示后，同会话 Konsole 点击记录 focus=true、hit yes 并显示键盘。没有创建密钥环。Codex 编辑区未完成隔离真机复现。

- KDE 键盘补充定位：隔离 gcr-prompter 密码框在 AT-SPI 标为 editable，点击后可见 focused。对话框实际居中，AT-SPI 的 SCREEN 与 WINDOW 坐标却都以 (0, 0) 为原点，导致按桌面绝对坐标命中时返回 no。临时让隔离 D-Bus 激活的 GTK 对话框使用 Wayland 输入模块，收起键盘后点密码框可以再次唤起，但点提示文字也会唤起。当前 Kotlin KDE 的 IBus native focus 兜底会在仍有焦点时把命中设为 yes。两项都需处理，隔离对照未写入正式构建。

- 隔离 KDE 的 KWin 活动窗口 PID 与 gcr-prompter 一致，客户区为 (330, 328, 702, 233)，AT-SPI 报告同一窗口为 (0, 0, 702, 233)。隔离候选 APK 构建 38 按 PID、尺寸校验后转换坐标，并取消仅凭持续 IBus 焦点强制命中。实测密码框 yes/键盘显示、提示文字 no/键盘隐藏、确认框 yes/键盘显示，Konsole yes/键盘显示。
- 正式构建 32 已登录 Codex 的实际主编辑区经用户授权做无输入点击，记录 focus=true、hit no，Android 未弹键盘。隔离 Codex 登录前的 API 输入框在默认、显式 Wayland IME 及 X11 对照中均未通过，且该控件的记录为 focus=false，不能代替已登录编辑区。构建 38 未覆盖正式环境。

- 正式已登录 Codex 的只读 AT-SPI 对照只观察到外层 frame，未观察到编辑节点。在隔离 KDE 用渲染器无障碍对照得到 API 输入框的真实 EDITABLE/FOCUSED 节点。该 Electron 窗口 frame 为 (136,52,1092,760)，document-web 为 (340,130,2730,1900)。混合坐标变换按 document-web 原点修正后，隔离构建 39 实测点击 API 输入框由 hit no 变成 hit yes。该登录前控件仍没有可提交的 IBus/Wayland 焦点，所以没有弹键盘。正式主编辑区此前记录 focus=true，不能以登录前控件代替回归。隔离构建 39 同一 Codex 浏览器无效码回调再次得到 token HTTP 401。

- KDE 通用 Chromium 启动配置复用已有 Chromium 家族识别。显式选择 Ozone 的应用以及禁用 Wayland IME 的应用保持其原有选择。隔离从 Codex 正常入口启动时确认 text-input-v3 可建立连接。构建 43 的冷启动首次点击登录输入框命中且弹键盘，点空白不误弹；构建 40 已用 Android 软键盘输入无效字符并确认上屏，未提交。构建 43 Codex 无效码回调仍收到 HTTP 401。KWallet 密码框同构建弹键盘，测试后取消。
- Chrome 本地输入页暴露的文档像素高度小于按整个浏览器外框比例推导的高度，因为浏览器工具栏不属于页面。构建 45 按桌面 DPI 换算该情况，小米平板从正常任务栏图标启动后，地址栏和本地 HTML 输入框均弹键盘，收起后点空白不误弹，再点输入框可复弹。正式已登录 Codex 主编辑区仍待候选验收，未覆盖正式构建。

- 正式构建 46 已原位覆盖安装并切回平板主用户，保留数据。用户在原有登录会话中确认 Codex 主编辑区已可用。未发版。
- Chatbox 的 Electron 安装目录使用 chrome_crashpad_handler，已补进通用 Chromium 包识别。隔离构建 47 构建成功，Android 拒绝了覆盖安装（INSTALL_FAILED_USER_RESTRICTED），主输入框仍待真机验收。

- 隔离构建 47 上 Chatbox 与 Konsole 都能命中编辑区，但 KWin 用户配置的 VirtualKeyboardEnabled=false 覆盖会话默认值，ibus-ui-gtk3 未启动。只切换该键并重启隔离 KDE 后，输入服务启动，Android 软键盘在 Konsole 弹出，按下 a 后确实上屏。构建 48 已实测会话启动自动修复这个旧值，并保留用户另选的输入法。Chatbox 真实编辑框和正式包仍待验收。

- 构建 48 隔离 Chatbox 从正常入口启动后，经托盘菜单显示主窗。主输入框能弹键盘，软键盘的 a 实际进入测试草稿，点击页面空白未弹。编辑框偏右有一次未命中，点文字附近能复弹。构建 49 正式签名包已原位安装到平板主用户并保留数据，未发布。

- 正式构建 49 新建 KDE 会话时启动了 ibus-ui-gtk3。由 KDE 正常入口新开 Konsole，实测轻触弹键盘、通过 Android 软键盘键入 a 并在终端确认上屏。收起后点桌面空白保持隐藏，重新点终端能够再次弹出。已删除试输字符，没有执行终端命令。

- v0.2.2 发布前在隔离 KDE 重新从 Codex 图标发起登录。浏览器加载授权页，无效测试码的本地回调为 HTTP 200，token 端按预期返回 401，无连接错误。API 输入框首次与收起后均可弹出 Android 键盘，点空白不误弹。未使用生产凭据。

- v0.2.2 构建 50 签名 APK 在主用户覆盖安装成功，保留原数据。正式 KDE 的 Konsole 轻触弹键盘，测试字符 a 正常上屏，收起后点桌面空白不弹，再点终端可复弹。
