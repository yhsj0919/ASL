package dev.asl

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import dev.asl.runtime.decodeApplicationIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.extra.SuperSwitch
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.graphics.vector.ImageVector
import dev.asl.files.FileDialogPanel
import dev.asl.runtime.LinuxApplication
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.splitLaunchArguments
import dev.asl.window.ShortcutField
import androidx.compose.runtime.saveable.rememberSaveable
import dev.asl.window.ApplicationLauncher
import dev.asl.window.TerminalShortcutDialog
import dev.asl.window.TerminalShortcuts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ApplicationGrid(runtime: UbuntuRuntime, shortcutsVersion: Int) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val apps by produceState<List<LinuxApplication>?>(null, runtime, refresh) {
        value = withContext(Dispatchers.IO) { runtime.applications() }
    }
    var shortcutEdits by remember { mutableIntStateOf(0) }
    val shortcuts = remember(context, shortcutsVersion, shortcutEdits) { TerminalShortcuts.list(context) }
    val installed = apps.orEmpty()
    if (apps != null && installed.isEmpty() && shortcuts.isEmpty()) Text("没有可启动的应用")
    var menu by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Pair<String, TerminalShortcuts.Entry>?>(null) }
    var deleting by remember { mutableStateOf<Pair<String, TerminalShortcuts.Entry>?>(null) }
    editing?.let { (id, entry) ->
        TerminalShortcutDialog(
            onDismiss = { editing = null },
            onCreated = { shortcutEdits++; editing = null },
            id = id,
            entry = entry,
        )
    }
    deleting?.let { (id, entry) ->
        Dialog(onDismissRequest = { deleting = null }) {
            FileDialogPanel("删除快捷方式", Modifier.fillMaxWidth(), actions = {
                Button(onClick = { deleting = null }) { Text("取消") }
                Button(onClick = {
                    TerminalShortcuts.remove(context, id)
                    shortcutEdits++
                    deleting = null
                }) { Text("删除") }
            }) { Text("删除「${entry.name}」快捷方式？") }
        }
    }
    var uninstall by remember { mutableStateOf<LinuxApplication?>(null) }
    uninstall?.let { application ->
        UninstallDialog(runtime, application, onDismiss = { uninstall = null }, onRemoved = { refresh++ })
    }
    var launchOptions by remember { mutableStateOf<LinuxApplication?>(null) }
    launchOptions?.let { application ->
        LaunchArgumentsDialog(application, onDismiss = { launchOptions = null })
    }
    val colors = MiuixTheme.colorScheme
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val menuPosition = remember(gap) { ApplicationMenuPosition(gap) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(installed, key = { it.id }) { application ->
            Box {
                ApplicationTile(
                    name = application.name,
                    onClick = { ApplicationLauncher.open(context, application) },
                    onLongClick = { menu = application.id },
                ) {
                    LinuxApplicationIcon(application, Modifier.size(38.dp))
                }
                if (menu == application.id) {
                    ApplicationMenu(menuPosition, onDismiss = { menu = null }) {
                        ApplicationMenuAction("打开", OpenApplicationIcon) {
                            menu = null
                            ApplicationLauncher.open(context, application)
                        }
                        if (application.newWindowCommand != null) {
                            ApplicationMenuAction("在新窗口中打开", OpenApplicationIcon) {
                                menu = null
                                ApplicationLauncher.open(context, application, newWindow = true)
                            }
                        }
                        Spacer(
                            Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(1.dp)
                                .background(colors.onSurface.copy(alpha = 0.09f)),
                        )
                        ApplicationMenuAction("添加到桌面", AddShortcutIcon) {
                            menu = null
                            ApplicationLauncher.pin(context, application)
                        }
                        ApplicationMenuAction("启动参数", EditShortcutIcon) {
                            menu = null
                            launchOptions = application
                        }
                        ApplicationMenuAction("卸载", UninstallIcon) {
                            menu = null
                            uninstall = application
                        }
                    }
                }
            }
        }
        items(shortcuts, key = { it.first }) { (id, entry) ->
            Box {
                ApplicationTile(
                    entry.name,
                    onClick = { TerminalShortcuts.open(context, id) },
                    onLongClick = { menu = id },
                ) {
                    Image(painterResource(R.drawable.ic_terminal_shortcut), null, Modifier.size(42.dp))
                }
                if (menu == id) {
                    ApplicationMenu(menuPosition, onDismiss = { menu = null }) {
                        ApplicationMenuAction("编辑", EditShortcutIcon) {
                            menu = null
                            editing = id to entry
                        }
                        ApplicationMenuAction("添加到桌面", AddShortcutIcon) {
                            menu = null
                            TerminalShortcuts.pin(context, id, entry.name)
                        }
                        ApplicationMenuAction("删除", UninstallIcon) {
                            menu = null
                            deleting = id to entry
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchArgumentsDialog(application: LinuxApplication, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var value by rememberSaveable(application.id) {
        mutableStateOf(ApplicationLauncher.launchArguments(context, application.id))
    }
    var sandboxCompatibility by rememberSaveable(application.id) { mutableStateOf<Boolean?>(null) }
    val valid = splitLaunchArguments(value) != null
    Dialog(onDismissRequest = onDismiss) {
        FileDialogPanel("启动参数", Modifier.fillMaxWidth(), actions = {
            Button(onClick = onDismiss) { Text("取消") }
            Button(enabled = valid, onClick = {
                ApplicationLauncher.saveLaunchArguments(context, application.id, value.trim())
                sandboxCompatibility?.let {
                    ApplicationLauncher.saveSandboxCompatibility(context, application.id, it)
                }
                onDismiss()
            }) { Text("保存") }
        }) {
            SuperSwitch(
                title = "沙箱兼容",
                summary = "为此应用关闭 Chromium 沙箱。保存后重新打开应用生效。",
                checked = sandboxCompatibility ?: ApplicationLauncher.usesSandboxCompatibility(context, application),
                onCheckedChange = { sandboxCompatibility = it },
            )
            ShortcutField(application.name, value, { value = it }, singleLine = false)
            Text(
                if (valid) "用空格分隔参数，含空格的值请加双引号。留空可清除。下次启动生效。"
                else "请检查双引号或末尾的反斜杠。",
                style = MiuixTheme.textStyles.body2,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ApplicationTile(
    name: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    icon: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).combinedClickable(
            onClick = onClick,
            onLongClickLabel = if (onLongClick != null) "应用操作" else null,
            onLongClick = onLongClick,
        ).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(58.dp).clip(RoundedCornerShape(17.dp))
                .background(Brush.linearGradient(listOf(colors.surface, colors.primaryContainer))),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, style = MiuixTheme.textStyles.body2)
    }
}

@Composable
private fun UninstallDialog(
    runtime: UbuntuRuntime,
    application: LinuxApplication,
    onDismiss: () -> Unit,
    onRemoved: () -> Unit,
) {
    var checking by remember { mutableStateOf(true) }
    var packageName by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(application) {
        try {
            packageName = withContext(Dispatchers.IO) { runtime.packageFor(application) }
        } catch (error: java.io.IOException) {
            result = error.localizedMessage ?: "无法读取软件包归属"
        } finally {
            checking = false
        }
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        FileDialogPanel(
            "卸载 ${application.name}",
            Modifier.fillMaxWidth(),
            actions = {
                Button(enabled = !busy, onClick = onDismiss) { Text("关闭") }
                val name = packageName
                if (name != null) Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val (code, output) = withContext(Dispatchers.IO) { runtime.uninstall(name) }
                            if (code == 0) {
                                packageName = null
                                result = "已卸载 $name"
                                onRemoved()
                            } else result = "卸载失败\n$output"
                        } catch (error: java.io.IOException) {
                            result = error.localizedMessage ?: "卸载失败"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("确认卸载") }
            },
        ) {
            Text(when {
                busy -> "正在卸载…"
                result != null -> result.orEmpty()
                checking -> "正在查找软件包…"
                packageName != null -> "将移除软件包 $packageName，保留用户文件和软件包配置。"
                else -> "找不到对应的 Ubuntu 软件包，无法在这里卸载。"
            })
        }
    }
}

@Composable
private fun ApplicationMenu(
    position: PopupPositionProvider,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Popup(position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.width(184.dp).shadow(6.dp, shape).clip(shape)
                .background(Brush.verticalGradient(listOf(
                    colors.surface.copy(alpha = 0.97f),
                    colors.background.copy(alpha = 0.92f),
                )))
                .border(1.dp, colors.onSurface.copy(alpha = 0.10f), shape)
                .padding(vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
private fun ApplicationMenuAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    val foreground = MiuixTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = foreground)
        Text(label, color = foreground)
    }
}

private class ApplicationMenuPosition(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height - gap) below
            else anchorBounds.top - gap - popupContentSize.height
        return IntOffset(
            x.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)),
            y.coerceIn(gap, (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)),
        )
    }
}

@Composable
internal fun LinuxApplicationIcon(application: LinuxApplication, modifier: Modifier = Modifier) {
    val icon = application.icon
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, icon) {
        value = withContext(Dispatchers.IO) { icon?.let(::decodeApplicationIcon)?.asImageBitmap() }
    }
    val image = bitmap
    if (image != null) Image(image, contentDescription = null, modifier = modifier)
    else Icon(MainDestination.APPLICATIONS.icon, contentDescription = null, modifier = modifier,
        tint = MiuixTheme.colorScheme.primary)
}
