package dev.asl

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import dev.asl.files.AssociationRow
import dev.asl.runtime.AptSources
import dev.asl.runtime.UbuntuMirror
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AptSourceSettings(sources: AptSources, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    var addresses by remember { mutableStateOf<List<String>?>(null) }
    var entries by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var entry by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }

    fun run(success: String, action: () -> Unit = {}, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                val (uris, custom) = withContext(Dispatchers.IO) {
                    action()
                    sources.addresses() to sources.custom()
                }
                addresses = uris
                entries = custom
                message = success
                done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "软件源操作失败"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(sources) { run("") }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsGroup("Ubuntu 镜像") {
            Text(addresses?.joinToString("\n")?.ifBlank { "未找到 Ubuntu 镜像" } ?: "正在读取软件源")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    for (mirror in UbuntuMirror.entries) {
                        val selected = addresses.orEmpty().any { it.contains("://" + mirror.host + "/") ||
                            mirror == UbuntuMirror.OFFICIAL && it.contains("://ports.ubuntu.com/") }
                        AssociationRow(mirror.label, if (selected) "当前使用" else "切换", selected = selected) {
                            if (!addresses.isNullOrEmpty()) run("镜像已切换，请刷新软件包索引", { sources.select(mirror) })
                        }
                    }
                }
            }
        }
        SettingsGroup("自定义软件源") {
            Card(Modifier.fillMaxWidth()) {
                Column {
                    for (source in entries) {
                        AssociationRow(source.substringAfter("] "), "管理") { if (!busy) removing = source }
                    }
                    AssociationRow("添加软件源", "›") { if (!busy) adding = true }
                }
            }
            if (adding) {
                Text("输入单行 deb 源，signed-by 指向 Ubuntu 中已有的仓库密钥。")
                BasicTextField(
                    value = entry, onValueChange = { entry = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    decorationBox = { field ->
                        Box {
                            if (entry.isEmpty()) Text("deb [signed-by=/etc/apt/keyrings/vendor.gpg] https://example.org stable main")
                            field()
                        }
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = !busy, onClick = { adding = false }) { Text("取消") }
                    Button(enabled = !busy && entry.isNotBlank(), onClick = {
                        val line = entry
                        run("软件源已添加，请刷新软件包索引", { sources.add(line) }) {
                            entry = ""
                            adding = false
                        }
                    }) { Text("添加") }
                }
            }
            removing?.let { source ->
                Text("移除 " + source.substringAfter("] ") + "？")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = !busy, onClick = { removing = null }) { Text("取消") }
                    Button(enabled = !busy, onClick = {
                        run("软件源已移除，请刷新软件包索引", { sources.remove(source) }) { removing = null }
                    }) { Text("移除") }
                }
            }
        }
        Button(enabled = !busy && addresses != null, onClick = { run("软件包索引已刷新", sources::refresh) }) {
            Text(if (busy) "正在处理…" else "刷新软件包索引")
        }
        if (message.isNotEmpty()) SelectionContainer { Text(message) }
    }
}
