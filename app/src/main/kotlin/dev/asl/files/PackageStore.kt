package dev.asl.files

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.asl.runtime.AptDownload
import dev.asl.runtime.AptPackageMatch
import dev.asl.runtime.UbuntuRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PackageStore(runtime: UbuntuRuntime, modifier: Modifier, onBusy: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AptPackageMatch>?>(null) }
    var selected by remember { mutableStateOf<AptPackageMatch?>(null) }
    var downloads by remember { mutableStateOf<List<AptDownload>?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val busy = progress != null
    BackHandler(busy || selected != null) {
        if (!busy) {
            selected = null
            message = null
        }
    }

    fun run(label: String, action: suspend () -> Unit) {
        if (progress != null) return
        progress = label
        onBusy(true)
        message = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.localizedMessage ?: "软件包操作失败"
            } finally {
                progress = null
                onBusy(false)
            }
        }
    }

    fun search() {
        val input = query.trim()
        if (input.isEmpty()) return
        focus.clearFocus()
        run("正在搜索…") {
            results = null
            selected = null
            results = withContext(Dispatchers.IO) { runtime.aptPackages.search(input) }
        }
    }

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(Modifier.weight(1f)) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        decorationBox = { field ->
                            Box {
                                if (query.isBlank()) Text("搜索软件包名")
                                field()
                            }
                        },
                    )
                }
                Button(enabled = !busy && query.isNotBlank(), onClick = { search() }) { Text("搜索") }
            }
        }
        item {
            Button(enabled = !busy, onClick = {
                val input = query.trim()
                focus.clearFocus()
                run("正在刷新软件包索引…") {
                    downloads = null
                    withContext(Dispatchers.IO) { runtime.aptSources.refresh() }
                    if (input.isNotEmpty()) {
                        results = withContext(Dispatchers.IO) { runtime.aptPackages.search(input) }
                    }
                    message = "软件包索引已刷新"
                }
            }) { Text("刷新索引") }
        }
        val pkg = selected
        if (pkg != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(pkg.name, style = MiuixTheme.textStyles.title3)
                        Text(pkg.description)
                        val confirmed = downloads
                        if (confirmed != null) {
                            if (confirmed.isEmpty()) Text("无需下载软件包。")
                            else {
                                val size = Formatter.formatFileSize(context, confirmed.sumOf { it.bytes })
                                Text("预计下载 $size，共 ${confirmed.size} 个软件包。")
                                Text(confirmed.map { it.name }.distinct().joinToString("、"))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = { selected = null
                                message = null }) { Text("取消") }
                            Button(enabled = !busy, onClick = {
                                run("正在检查依赖…") {
                                    downloads = null
                                    val current = withContext(Dispatchers.IO) { runtime.aptPackages.preview(listOf(pkg.name)) }
                                    downloads = current
                                    if (confirmed == null) return@run
                                    if (current != confirmed) {
                                        message = "依赖方案已变化，请核对后确认。"
                                        return@run
                                    }
                                    progress = "正在安装…"
                                    withContext(Dispatchers.IO) { runtime.aptPackages.installNamed(pkg.name, current.isNotEmpty()) }
                                    selected = null
                                    message = "${pkg.name} 已安装，图形应用可在应用页打开。"
                                }
                            }) { Text(if (confirmed == null) "检查依赖" else "确认安装") }
                        }
                    }
                }
            }
        }
        progress?.let { status -> item { Text(status) } }
        message?.let { status -> item { SelectionContainer { Text(status) } } }

        val matches = results
        if (pkg == null && matches != null) {
            if (matches.isEmpty()) item { Text("在当前索引中未找到软件包。") }
            if (matches.size > 100) item { Text("仅显示前 100 个结果，请缩小搜索范围。") }
            items(matches.take(100), key = { it.name }) { match ->
                Card(Modifier.fillMaxWidth()) {
                    AssociationRow(match.name, "›", subtitle = match.description, enabled = !busy) {
                        selected = match
                        downloads = null
                        run("正在检查依赖…") {
                            downloads = withContext(Dispatchers.IO) { runtime.aptPackages.preview(listOf(match.name)) }
                        }
                    }
                }
            }
        }
    }
}
