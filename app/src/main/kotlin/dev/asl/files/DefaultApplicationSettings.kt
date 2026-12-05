package dev.asl.files

import android.webkit.MimeTypeMap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import dev.asl.LinuxApplicationIcon
import dev.asl.SettingsGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.asl.runtime.LinuxApplication
import dev.asl.runtime.UbuntuRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val roleTypes = linkedMapOf(
    FileAssociations.browserType to "浏览器",
    "x-scheme-handler/mailto" to "邮件",
    "inode/directory" to "文件管理器",
)

private val commonTypes = linkedMapOf(
    "text/*" to "文本", "application/pdf" to "PDF", "image/*" to "图片",
    "audio/*" to "音频", "video/*" to "视频",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "Word",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "Excel",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "PowerPoint",
    "application/zip" to "ZIP 压缩包",
    "application/x-tar" to "TAR 归档",
    "text/html" to "网页文件",
)

@Composable
internal fun DefaultApplicationSettings(runtime: UbuntuRuntime) {
    val context = LocalContext.current
    val associations = remember(context) { FileAssociations(context) }
    var saved by remember { mutableStateOf(associations.savedKeys().associateWith(associations::get)) }
    var choosing by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val apps by produceState<List<LinuxApplication>?>(null, runtime) {
        value = withContext(Dispatchers.IO) { runtime.applications() }
    }
    fun save(key: String, id: String?) {
        try {
            associations.set(key, id)
            saved = associations.savedKeys().associateWith(associations::get)
            choosing = null
            saveError = null
        } catch (error: Exception) {
            saveError = error.localizedMessage ?: "无法保存默认应用"
        }
    }
    val available = apps
    SettingsGroup("常用应用") {
        AssociationGroup(roleTypes, available, saved) { choosing = it }
    }
    SettingsGroup("常见文件类型") {
        AssociationGroup(commonTypes, available, saved) { choosing = it }
    }
    SettingsGroup("自定义关联") {
        val custom = saved.keys.filterNot { it in commonTypes || it in roleTypes }.sorted().associateWith { it }
        AssociationGroup(custom, available, saved, onAdd = { adding = true }) { choosing = it }
    }
    choosing?.let { key ->
        LaunchedEffect(key) { saveError = null }
        val selected = saved[key]
        val mime = if (key.startsWith('.')) mimeForExtension(key.drop(1)) else key
        val matches = available?.filter { app ->
            if (mime == FileAssociations.browserType) {
                return@filter mime in app.mimeTypes && FileAssociations.secureBrowserType in app.mimeTypes
            }
            mime != null && app.mimeTypes.any { declared ->
                declared == mime || (mime.endsWith("/*") && declared.startsWith(mime.dropLast(1))) ||
                    (declared.endsWith("/*") && mime.startsWith(declared.dropLast(1)))
            }
        }
        PickerDialog(
            roleTypes[key] ?: commonTypes[key] ?: key,
            onDismiss = { choosing = null },
            startAction = {
                if (selected != null) Button(onClick = {
                    save(key, null)
                }) { Text("取消默认") }
            },
        ) {
            saveError?.let { Text(it) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    when {
                        matches == null -> Text("正在读取应用")
                        matches.isEmpty() -> Text("没有声明支持此类型的 Linux 应用")
                    }
                    matches.orEmpty().forEachIndexed { index, app ->
                        if (index > 0) SettingsDivider()
                        AssociationRow(
                            app.name, if (app.id == selected) "当前默认" else "",
                            selected = app.id == selected,
                            leading = { LinuxApplicationIcon(app, Modifier.size(28.dp)) },
                        ) {
                            save(key, app.id)
                        }
                    }
                }
            }

        }
    }
    if (adding) {
        var input by remember { mutableStateOf("") }
        val normalized = FileAssociations.normalizeKey(input)
        PickerDialog("添加文件类型或扩展名", onDismiss = { adding = false }, action = {
            Button(enabled = normalized != null, onClick = {
                adding = false
                choosing = normalized
            }) { Text("选择应用") }
        }) {
            BasicTextField(
                value = input, onValueChange = { input = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                decorationBox = { field ->
                    Box {
                        if (input.isEmpty()) Text("例如 .txt 或 text/plain")
                        field()
                    }
                },
            )

        }
    }
}

@Composable
private fun AssociationGroup(
    types: Map<String, String>,
    apps: List<LinuxApplication>?,
    saved: Map<String, String?>,
    onAdd: (() -> Unit)? = null,
    onChoose: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            types.entries.forEachIndexed { index, (key, label) ->
                if (index > 0) SettingsDivider()
                val selected = saved[key]
                val detail = when {
                    selected == null -> "自动匹配"
                    apps == null -> "正在读取应用"
                    else -> apps.firstOrNull { it.id == selected }?.name ?: "已选应用不可用"
                }
                AssociationRow(label, detail) { onChoose(key) }
            }
            if (onAdd != null) {
                if (types.isNotEmpty()) SettingsDivider()
                AssociationRow("添加文件类型或扩展名", "›", onClick = onAdd)
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp)
        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
}

private fun mimeForExtension(extension: String): String? =
    when (extension) {
        "md", "markdown" -> "text/markdown"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }

@Composable
internal fun AssociationRow(title: String, detail: String = "", selected: Boolean = false, subtitle: String? = null, leading: (@Composable () -> Unit)? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (selected) Color(0xFF3280F5) else MiuixTheme.colorScheme.onSurface)
            if (subtitle != null) Text(
                subtitle,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            )
        }
        if (detail.isNotEmpty()) Text(detail, color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.65f))
    }
}

@Composable
private fun PickerDialog(
    title: String,
    onDismiss: () -> Unit,
    action: (@Composable RowScope.() -> Unit)? = null,
    startAction: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        FileDialogPanel(
            title,
            Modifier.fillMaxWidth(),
            actions = {
                startAction()
                Spacer(Modifier.weight(1f))
                Button(onClick = onDismiss) { Text("关闭") }
                action?.invoke(this)
            },
            content = content,
        )
    }
}

@Composable
internal fun FileDialogPanel(
    title: String,
    modifier: Modifier,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.heightIn(max = 520.dp).clip(RoundedCornerShape(24.dp))
            .background(MiuixTheme.colorScheme.background).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MiuixTheme.textStyles.title3, color = MiuixTheme.colorScheme.onSurface)
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}
