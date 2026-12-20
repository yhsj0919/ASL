package dev.asl

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.asl.files.DefaultApplicationSettings
import dev.asl.files.OfflineInstallActivity
import dev.asl.files.PackageStore
import dev.asl.files.AssociationRow
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.UbuntuTerminal
import dev.asl.window.TerminalShortcutDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomeScreen(runtime: UbuntuRuntime) {
    var savedDestination by rememberSaveable { mutableStateOf(MainDestination.DASHBOARD) }
    val destination = if (savedDestination == MainDestination.DESKTOP) MainDestination.DASHBOARD else savedDestination
    var settings by rememberSaveable { mutableStateOf(false) }
    var packageStore by rememberSaveable { mutableStateOf(false) }
    var packageStoreBusy by remember { mutableStateOf(false) }
    var performance by rememberSaveable { mutableStateOf(false) }
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    fun closeSettingsPage() {
        if (settingsPage != SettingsPage.MAIN) settingsPage = SettingsPage.MAIN else settings = false
    }
    val context = LocalContext.current
    val installedVersion = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    var updateCheck by remember { mutableIntStateOf(0) }
    val update by produceState<UpdateCheck>(UpdateCheck.Checking, installedVersion, updateCheck) {
        value = UpdateCheck.Checking
        value = withContext(Dispatchers.IO) { checkForAslUpdate(installedVersion) }
    }
    val availableUpdate = update as? UpdateCheck.Available
    var createTerminalShortcut by rememberSaveable { mutableStateOf(false) }
    var shortcutsVersion by remember { mutableIntStateOf(0) }
    if (createTerminalShortcut) TerminalShortcutDialog(
        onDismiss = { createTerminalShortcut = false },
        onCreated = {
            shortcutsVersion++
            createTerminalShortcut = false
        },
    )
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var startTerminal by remember { mutableStateOf(false) }
    if (!settings && destination == MainDestination.TERMINAL) {
        LaunchedEffect(Unit) { startTerminal = true }
    }
    val shell by produceState<UbuntuRuntime.Shell?>(null, runtime, startTerminal) {
        if (startTerminal) value = withContext(Dispatchers.IO) { runtime.terminalShell() }
    }
    val terminal = remember(shell, context) { shell?.let { UbuntuTerminal(context, it) } }
    DisposableEffect(terminal) { onDispose { terminal?.close() } }

    BackHandler(settings || performance || packageStore || (destination != MainDestination.DASHBOARD && !keyboardVisible)) {
        when {
            packageStore -> if (!packageStoreBusy) packageStore = false
            performance -> performance = false
            settings -> closeSettingsPage()
            else -> savedDestination = MainDestination.DASHBOARD
        }
    }
    val colors = MiuixTheme.colorScheme
    val pageColor = when {
        !settings -> colors.background
        colors.surface.luminance() > 0.5f -> Color(0xFFF1F1F1)
        else -> Color(0xFF101114)
    }
    Scaffold(
        containerColor = pageColor,
        topBar = {
            SmallTopAppBar(
                color = pageColor,
                title = when {
                    performance -> "性能测试"
                    packageStore -> "软件包商店"
                    settings -> settingsPage.title
                    else -> destination.label
                },
                navigationIcon = {
                    if (settings || performance || packageStore) IconButton(
                        onClick = {
                            when {
                                packageStore -> if (!packageStoreBusy) packageStore = false
                                performance -> performance = false
                                else -> closeSettingsPage()
                            }
                        },
                        modifier = Modifier.padding(start = 12.dp),
                        minWidth = 48.dp,
                        minHeight = 48.dp,
                    ) {
                        Icon(BackIcon, contentDescription = "返回")
                    }
                },
                actions = {
                    if (!settings && !performance && !packageStore && destination == MainDestination.APPLICATIONS) {
                        IconButton(onClick = { createTerminalShortcut = true }) {
                            Icon(AddShortcutIcon, contentDescription = "创建命令快捷方式")
                        }
                    }
                    if (!settings && !performance && !packageStore &&
                        (destination == MainDestination.DASHBOARD || destination == MainDestination.APPLICATIONS)) {
                        IconButton(onClick = {
                            context.startActivity(android.content.Intent(context, OfflineInstallActivity::class.java))
                        }) { Icon(InstallPackageIcon, contentDescription = "离线安装") }
                    }
                    if (!settings && !performance && !packageStore) IconButton(onClick = { settings = true }) {
                        Box {
                            Icon(SettingsIcon, contentDescription = if (availableUpdate != null) "设置，有新版本" else "设置")
                            if (availableUpdate != null) Box(
                                Modifier.align(Alignment.TopEnd).size(7.dp)
                                    .background(MiuixTheme.colorScheme.error, CircleShape),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!settings && !performance && !packageStore && !keyboardVisible) NavigationBar(color = MiuixTheme.colorScheme.surface) {
                MainDestination.entries.filterNot { it == MainDestination.DESKTOP }.forEach { item ->
                    NavigationBarItem(
                        selected = item == destination, onClick = { savedDestination = item },
                        icon = item.icon, label = item.label,
                    )
                }
            }
        },
    ) { padding ->
        val mainSettingsScroll = rememberScrollState()
        val defaultsScroll = rememberScrollState()
        val settingsScroll = if (settingsPage == SettingsPage.DEFAULTS) defaultsScroll else mainSettingsScroll
        val content = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        if (packageStore) {
            Box(content, contentAlignment = Alignment.TopCenter) {
                PackageStore(runtime, Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(20.dp)) {
                    packageStoreBusy = it
                }
            }
        } else if (performance) {
            PerformanceTestPage(content)
        } else if (!settings && destination == MainDestination.TERMINAL) {
            terminal?.let { session -> AndroidView(factory = { session.view }, modifier = content) }
        } else if (settings && settingsPage == SettingsPage.ABOUT) {
            AboutSettings(installedVersion, update, { updateCheck++ }, content)
        } else if (settings && settingsPage == SettingsPage.APT_SOURCES) {
            Box(content, contentAlignment = Alignment.TopCenter) {
                AptSourceSettings(runtime.aptSources, Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(20.dp))
            }
        } else if (settings && (settingsPage == SettingsPage.RENDERING || settingsPage == SettingsPage.SANDBOX ||
            settingsPage == SettingsPage.JAVA_ACCESSIBILITY)) {
            Box(content, contentAlignment = Alignment.TopCenter) {
                val page = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(20.dp)
                if (settingsPage == SettingsPage.RENDERING) ApplicationRenderingSettings(runtime, page)
                else ApplicationCompatibilitySettings(
                    runtime, settingsPage == SettingsPage.JAVA_ACCESSIBILITY, page,
                )
            }
        } else if (settings) {
            Box(content, contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(settingsScroll).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (settingsPage == SettingsPage.DEFAULTS) {
                        DefaultApplicationSettings(runtime)
                    } else {
                        SettingsGroup("设备互通") {
                            dev.asl.clipboard.ClipboardSetting()
                            dev.asl.notifications.NotificationSetting()
                            dev.asl.window.DesktopTrayOverlaySetting()
                            dev.asl.audio.AudioOutputSetting()
                            dev.asl.camera.CameraSetting()
                            dev.asl.devices.SensorSettings()
                        }
                        SettingsGroup("存储与 USB") {
                            SharedStorageSettings()
                            dev.asl.devices.UsbStorageSetting()
                        }
                        SettingsGroup("开发调试") {
                            dev.asl.devices.HostDevelopmentSetting()
                            SoftwareTpmSetting(runtime)
                        }
                        SettingsGroup("图形渲染") {
                            GraphicsBackendSetting()
                            Card(Modifier.fillMaxWidth()) {
                                AssociationRow(SettingsPage.RENDERING.title, "›") {
                                    settingsPage = SettingsPage.RENDERING
                                }
                            }
                            Card(Modifier.fillMaxWidth()) {
                                AssociationRow(SettingsPage.SANDBOX.title, "›") {
                                    settingsPage = SettingsPage.SANDBOX
                                }
                            }
                        }
                        SettingsGroup("输入") {
                            Card(Modifier.fillMaxWidth()) {
                                AssociationRow(SettingsPage.JAVA_ACCESSIBILITY.title, "›") {
                                    settingsPage = SettingsPage.JAVA_ACCESSIBILITY
                                }
                            }
                        }
                        SettingsGroup("窗口") {
                            dev.asl.window.WindowControlsSetting()
                            dev.asl.window.WindowDisplaySettings()
                            Text(
                                "更改缩放或分辨率后，融合应用需退出后重新打开。KDE 桌面需选择「结束桌面会话」后重新打开，仅断开显示不会生效。",
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
                        SettingsGroup("触屏操作") { dev.asl.window.TouchModeSetting() }
                        SettingsGroup("应用") {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column {
                                    AssociationRow("默认应用", "›") { settingsPage = SettingsPage.DEFAULTS }

                                }
                            }
                        }
                        Card(Modifier.fillMaxWidth()) {
                            AssociationRow("关于", availableUpdate?.let { "有新版本 ${it.tag}" } ?: "›") {
                                settingsPage = SettingsPage.ABOUT
                            }
                        }
                        SettingsGroup("基础环境") {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                SettingsInfoRow("Ubuntu ARM64", runtime.installedVersion.orEmpty())
                            }
                            Card(Modifier.fillMaxWidth()) {
                                AssociationRow(SettingsPage.APT_SOURCES.title, "›") { settingsPage = SettingsPage.APT_SOURCES }
                            }
                        }
                    }
                }
            }
        } else {
            val pageContent = if (destination == MainDestination.DASHBOARD) {
                content.verticalScroll(rememberScrollState())
            } else content
            Column(pageContent.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    destination == MainDestination.DASHBOARD -> {
                        Text("Ubuntu", style = MiuixTheme.textStyles.title2)
                        Text(runtime.installedVersion?.let { "运行时已就绪 · $it" } ?: "运行时已就绪")
                        Text("Android 剩余存储 ${Formatter.formatFileSize(context, context.filesDir.usableSpace)}")
                        Button(onClick = { savedDestination = MainDestination.TERMINAL }) { Text("打开终端") }
                        Card(Modifier.fillMaxWidth()) {
                            AssociationRow("性能测试", "›") { performance = true }
                        }
                        DesktopPage(runtime)
                        Card(Modifier.fillMaxWidth()) {
                            AssociationRow("软件包商店", "›") { packageStore = true }
                        }
                    }
                    else -> {
                        Card(Modifier.fillMaxWidth()) {
                            AssociationRow("软件包商店", "›") { packageStore = true }
                        }
                        ApplicationGrid(runtime, shortcutsVersion)
                    }
                }
            }
        }
    }
}


private enum class SettingsPage(val title: String) {
    MAIN("设置"),
    DEFAULTS("默认应用"),
    RENDERING("按应用选择渲染方式"),
    SANDBOX("沙箱兼容"),
    JAVA_ACCESSIBILITY("Java 编辑区键盘兼容"),
    APT_SOURCES("软件源管理"),
    ABOUT("关于"),
}
