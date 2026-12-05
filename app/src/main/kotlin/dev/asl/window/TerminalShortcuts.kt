package dev.asl.window

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import dev.asl.AslTheme
import dev.asl.CloseIcon
import dev.asl.R
import dev.asl.files.FileDialogPanel
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.UbuntuTerminal
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object TerminalShortcuts {
    data class Entry(val name: String, val command: String, val revision: String)

    private fun preferences(context: Context) =
        context.getSharedPreferences("terminal_shortcuts", Context.MODE_PRIVATE)

    fun find(context: Context, id: String): Entry? {
        val prefs = preferences(context)
        val name = prefs.getString("$id.name", null) ?: return null
        val command = prefs.getString("$id.command", null) ?: return null
        return Entry(name, command, prefs.getString("$id.revision", "").orEmpty())
    }

    fun list(context: Context): List<Pair<String, Entry>> =
        preferences(context).all.keys.asSequence()
            .filter { it.startsWith("terminal:") && it.endsWith(".name") }
            .map { it.removeSuffix(".name") }
            .mapNotNull { id -> find(context, id)?.let { id to it } }
            .sortedWith(compareBy({ it.second.name.lowercase() }, { it.first }))
            .toList()

    fun save(context: Context, existingId: String?, name: String, command: String) {
        val id = existingId ?: "terminal:${UUID.randomUUID()}"
        preferences(context).edit().putString("$id.name", name).putString("$id.command", command)
            .putString("$id.revision", UUID.randomUUID().toString()).apply()
        if (existingId != null) {
            val manager = context.getSystemService(ShortcutManager::class.java)
            if (manager.pinnedShortcuts.any { it.id == id }) {
                manager.updateShortcuts(listOf(ShortcutInfo.Builder(context, id).setShortLabel(name).build()))
            }
        }
    }

    fun remove(context: Context, id: String) {
        val manager = context.getSystemService(ShortcutManager::class.java)
        if (manager.pinnedShortcuts.any { it.id == id }) {
            manager.disableShortcuts(listOf(id), "此命令快捷方式已删除")
        }
        preferences(context).edit().remove("$id.name").remove("$id.command").remove("$id.revision").apply()
    }

    fun pin(context: Context, id: String, name: String) {
        val link = Intent(context, ApplicationShortcutActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra("command_shortcut_id", id)
        ApplicationLauncher.pinShortcut(
            context, id, name, Icon.createWithResource(context, R.drawable.ic_terminal_shortcut), link,
        )
    }

    fun open(context: Context, id: String) {
        val entry = find(context, id)
        if (entry == null || !UbuntuRuntime(context.applicationContext).installed) {
            Toast.makeText(context, "找不到此命令快捷方式或 Ubuntu 环境", Toast.LENGTH_SHORT).show()
            return
        }
        val target = Uri.Builder().scheme("asl").authority("terminal").appendPath(id).appendPath(entry.revision).build()
        context.startActivity(Intent(context, TerminalShortcutActivity::class.java)
            .setData(target).addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT))
    }
}

@Composable
internal fun TerminalShortcutDialog(
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
    id: String? = null,
    entry: TerminalShortcuts.Entry? = null,
) {
    val context = LocalContext.current
    var name by rememberSaveable(id) { mutableStateOf(entry?.name.orEmpty()) }
    var command by rememberSaveable(id) { mutableStateOf(entry?.command.orEmpty()) }
    Dialog(onDismissRequest = onDismiss) {
        FileDialogPanel(
            if (id == null) "创建命令快捷方式" else "编辑命令快捷方式",
            Modifier.fillMaxWidth(),
            actions = {
                Button(onClick = onDismiss) { Text("取消") }
                Button(enabled = name.isNotBlank() && command.isNotBlank(), onClick = {
                    TerminalShortcuts.save(context, id, name.trim(), command.trim())
                    onCreated()
                }) { Text("保存") }
            },
        ) {
            ShortcutField("名称", name, { name = it }, singleLine = true)
            ShortcutField("启动命令", command, { command = it }, singleLine = false)
            Text("命令会在 Ubuntu 终端中运行。", style = MiuixTheme.textStyles.body2)
        }
    }
}

@Composable
internal fun ShortcutField(label: String, value: String, onChange: (String) -> Unit, singleLine: Boolean) {
    Text(label, style = MiuixTheme.textStyles.body2)
    val colors = MiuixTheme.colorScheme
    BasicTextField(
        value, onChange, singleLine = singleLine, maxLines = if (singleLine) 1 else 5,
        modifier = Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp)).padding(12.dp),
        textStyle = MiuixTheme.textStyles.body1.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
    )
}

class TerminalShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val entry = intent.data?.pathSegments?.firstOrNull()?.let { TerminalShortcuts.find(this, it) }
        val runtime = UbuntuRuntime(applicationContext)
        if (entry == null || !runtime.installed) {
            finish()
            return
        }
        setTitle(entry.name)
        setTaskDescription(android.app.ActivityManager.TaskDescription.Builder()
            .setLabel(entry.name).setIcon(R.drawable.ic_terminal_shortcut).build())
        setContent {
            AslTheme(window) {
                val shell by produceState<UbuntuRuntime.Shell?>(null) {
                    value = withContext(Dispatchers.IO) { runtime.terminalShell() }
                }
                val terminal = remember(shell) { shell?.let { UbuntuTerminal(this, it, entry.command) } }
                DisposableEffect(terminal) { onDispose { terminal?.close() } }
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    SmallTopAppBar(title = entry.name, actions = {
                        IconButton(onClick = ::finish) { Icon(CloseIcon, contentDescription = "关闭") }
                    })
                    Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                        terminal?.let { session -> AndroidView(factory = { session.view }, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}
