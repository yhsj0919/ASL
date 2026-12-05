# 应用、窗口与中文验收

- Linux 独立窗口的 Android 返回手势由 Guest 处理：普通窗口收到浏览返回键（XF86Back），菜单及对话框收到 Esc，软键盘可见时优先由 Android 收起。返回手势不会直接关闭 Linux 窗口。Firefox 网页后退待平板复测。

## 2026-11-28 桌面快捷方式与欢迎浮层

- 纯色全屏启动页曾用作对照测试，中央显示进度。小米平板实点 WPS 图标复测，启动页承接了小米桌面的过渡，没有出现此前停留在屏幕上的大图标。随后显示 WPS 欢迎图并进入主窗口。对照录屏为本地 `.local/asl-shortcut-solid.mp4`。当前保留透明进度浮层和透明欢迎窗口，欢迎图居中，主窗口首帧就绪前不绘制全屏底色。

- 透明启动页的对照测试从准备阶段就显示透明进度浮层，按 Debian 启动和应用窗口加载更新状态。小米桌面实点 WPS 图标录屏仍有约半秒的不透明图标放大，即使 ASL 禁用进场动画并试用系统浮窗主题也仍会出现。浮层随后可见，WPS 正常进入主窗口。再用 Android 公开的 FLAG_ACTIVITY_NO_ANIMATION 对照测试，ActivityTaskManager 日志确认桌面启动 Intent 携带该标志，图标仍然放大。实验代码已撤回。对照录屏为本地 `.local/asl-shortcut-noanim.mp4`。

- 早期透明启动页的行为：Debian 停止时，从 Android 桌面快捷方式启动 Linux 应用。桌面保持可见，中央半透明浮层显示「正在启动 Debian…」和转圈动画。Debian 图形会话就绪时收起浮层，启动失败时在浮层显示错误和关闭按钮。
- Linux 应用声明 X11 EWMH 启动画面时，ASL 只在屏幕中央绘制欢迎图，图周围保持透明，底层桌面或 ASL 页面仍可见。支持透明边缘的启动画面保留原始透明度。这套规则按窗口类型处理，适用于声明该类型的 Linux 应用。找到同进程的主窗口后，ASL 保留欢迎画面的最后一帧，等主窗口首帧就绪后在同一个 Android 窗口内切换。
- 小米平板真机从 WPS 桌面快捷方式冷启动。录屏确认 Debian 进度浮层显示时仍可见桌面，随后出现无黑边的 WPS 欢迎浮层，再进入主界面。欢迎浮层到主界面之间未出现「正在打开 Linux 应用…」，也未闪回桌面。透明欢迎图复测录屏为本地 `.local/asl-transparent-welcome.mp4`，构建与 Debug 单元测试通过。


最近任务图标复测两轮。第一轮在 Debian 停止后从桌面打开 Mousepad，再打开 UXTerm。第二轮回桌面后重新点击两个图标，分别回到原 Android Activity 和任务。两轮都显示各自的应用名称和图标，UXTerm 未再显示为 XTerm，临时快捷方式启动页未出现在最近任务。截图见本地证据 `shortcuts-recents-round-1.png`、`shortcuts-recents-round-2.png`。

2026-11-26 真机验证 Mousepad 桌面快捷方式。小米桌面需要在 Android 的应用信息中进入「权限管理 → 其他权限 → 桌面快捷方式」允许 ALR 创建图标。关闭 Debian 后点击已固定的图标，ALR 启动前台服务并打开 Mousepad。输入测试文字、回桌面，再次点击同一图标，返回原 Android Activity 与 Linux 窗口，未保存文字还在。另用 UXTerm 确认桌面回调后显示创建成功提示。长时间熄屏和厂商主动回收进程仍需实测。

日期：2026-11-25；版本 0.11.0；Xiaomi M367FC，Android 17 / API 37，Debian ARM64。

## 已验证

- 应用列表从 Gio.DesktopAppInfo 读取真实 .desktop 文件，显示 Mousepad 图标、描述及 XTerm / UXTerm 入口；中文环境下 Mousepad 描述显示“简易文本编辑器”。
- Mousepad 启动后发现 Linux 顶层窗口并打开 Android 文档任务。实际键盘输入英文、空格和换行正常；Ctrl+Shift+N 创建第二个 Linux 顶层窗口。
- 区分 managed transient 对话框与 override-redirect 菜单。View 菜单在原始菜单栏下方弹出，不再居中、不加 Android 标题栏；坐标投影含父窗口偏移与原生像素居中留白。对应 WindowViewport 的三项测试通过。
- 文泉驿微米黑安装成功，fc-list :lang=zh 列出中文字体。Mousepad 打开 UTF-8 文件，简体、繁体、中文标点正常显示，内置终端同样正常。
- 已有系统启动时自动下载 locales / libc-l10n（本次 4671 kB），生成 zh_CN.UTF-8，设置 LANG / LANGUAGE；中文属于基础初始化，不依赖启用图形环境。
- 中文菜单实测显示“文件、编辑、搜索、视图、文档、帮助”，标题为“未命名”；旧 Android 文档任务用稳定 URI 恢复窗口 id，避免 Intent extras 丢失导致闪退。
- 修复 XDamage 未协商扩展版本导致后续重绘丢失的问题，英文输入后的像素刷新已在真机确认。
- 构建、36 项模块单元测试及 app lint 通过。测试包含 RFB 光标解码与背景暂停恢复、窗口坐标映射。

- Android 中文输入法提交中文后保存，Guest 读回 UTF-8 内容一致，LANG=zh_CN.UTF-8。修复 IME 把换行作为文本提交时无法回车的问题；真机点击输入法回车后 NEXT 显示在第三行。
- 中文保存对话框位于父窗口内，无 Android 外层标题；中文文件菜单位于菜单栏原位，单个 Linux 光标正常显示。

## 实现边界

- 自由窗口真机验收：两个 Mousepad 窗口同时可见。向左窗注入鼠标滚轮事件，200 行测试文档从第 1 行滚到第 4 行；随后触摸拖选覆盖第 4 至 7 行，右窗文本保持原样。保存对话框随所属任务居中，窄窗下按原比例适配。
- 两个小窗缩成系统缩略窗后分别恢复。左窗保留滚动位置，右窗保留原文本且可继续输入。通过系统中文输入法在两窗分别提交候选字，文字均落在当时的目标窗口。

- 待优化：Mousepad 的会话恢复提示已能以独立小窗显示，并在同一 Android 任务内接到编辑器。当前只有外层使用 Miuix Card，提示文字和按钮仍是 GTK 画面。后续补齐 Linux 对话框的语义和操作接口，再用 Miuix Dialog 绘制标题、正文和操作按钮，验证“恢复”和“不恢复”分别触发原应用行为。

共享 X11 会话，通过 XComposite 按窗口捕获，当前使用软件绘制；无完整桌面、GPU或音频。应用没有中文翻译时仍使用自身回退语言。字体显示验收不等于所有 Android 输入法兼容性均已验收。

## 本地证据

截图保存在忽略目录 evidence/local：applications-catalog.png、applications-mousepad-input.png、window-placement-state.png、cjk-package-check.png、cjk-editor.png、chinese-init-progress.png。



补充：实际 Android 中文输入法提交、软键盘回车、保存与 Guest UTF-8 读回已通过。重绘回归脚本 scripts/guest-window-smoke.py 在 Guest 真机输出 ALR_WINDOW_SMOKE_OK，覆盖 Composite 像素与 Damage 后续更新；先清除 Damage 再同步捕获，避免并发重绘丢失。新增证据：chinese-dropdown-confirmed.png、chinese-save-dialog.png、ime-return-final.png、window-smoke-final.png。


双向纯文本剪贴板真机通过。Mousepad 复制的文本能粘贴到 Android 设置搜索框，Android 设置复制的新文本能粘贴回 Mousepad。本机输入法也显示了来自 Linux 的剪贴板粘贴建议。

## 应用多窗口

- [x] ASL 应用页在「打开应用」旁直接提供「在新窗口中打开」。小米平板上用 Mousepad 验证两个独立 Guest 窗口和两个 Android 任务。关闭一个窗口后，普通点击复用仍在运行的窗口。
- [x] 2026-11-26 小米平板自由窗口复测。分别调整两个 Mousepad 任务的边界，另一个任务的尺寸保持原值。点按左窗再点右窗，系统输入焦点分别落在对应任务。关闭右窗后，左窗保持自由窗口模式且可重新获得焦点。HyperOS 在切换过程中会把未展开的窗口显示为缩略窗。
- [x] 2026-11-26 小米平板用 Audacious 验证单实例。点击「在新窗口中打开」后仍只有原窗口，ASL 显示「此应用不支持通过此入口多开，已保留原窗口」。
- Android 桌面上的 Linux 图标是固定快捷方式。小米平板长按已有 Mousepad 快捷方式时，桌面提供「小窗」和「移除」。Android 的公开快捷方式接口将长按动作关联到应用的启动 Activity，未提供给每个固定快捷方式追加菜单项的接口。

- 普通 Linux 窗口从 Guest 窗口列表消失后立即收起对应 Android 窗口，移除桌面快捷方式关闭路径的固定 1.5 秒等待。启动浮层及独立启动对话框的交接等待保留。退出观感与回桌面动画待真机复测。
