package dev.alr.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.alr.runtime.RuntimeResources
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun SettingsPage(model: RuntimeViewModel, state: RuntimeUiState, session: SessionState,
    modifier: Modifier, onSetup: () -> Unit, onDiagnostics: () -> Unit) {
    val configuration = state.configuration ?: return
    val app = LocalContext.current.applicationContext as AlrApplication
    val clipboardSync by app.clipboardSync.collectAsStateWithLifecycle()
    var memory by rememberSaveable(configuration.resources.memoryMiB) { mutableIntStateOf(configuration.resources.memoryMiB) }
    var disk by rememberSaveable(configuration.resources.diskGiB) { mutableIntStateOf(configuration.resources.diskGiB) }
    var mode by rememberSaveable(configuration.resources.mode) { mutableStateOf(configuration.resources.mode) }
    val editable = session.phase == SessionPhase.STOPPED && !state.busy
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard {
                Text("设备互通")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("双向文本剪贴板")
                    Switch(checked = clipboardSync, onCheckedChange = app::setClipboardSync)
                }
                Text("开启后，在 Linux 窗口获得焦点时同步 Android 与 Linux 剪贴板。")
                DirectoryShareSettings(session.phase)
            }
        }
        item {
            SectionCard { MediaIntegrationSettings(session) }
        }
        item {
            SectionCard {
                Text("图形显示")
                Text("原生分辨率 · 跟随窗口实际像素，不降低分辨率放大画面")
                val density = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.densityDpi
                Text("界面缩放 ${configuration.display.scalePercent}% · Linux DPI ${configuration.display.dpi(density)} · Android 显示密度 $density")
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (scale in listOf(75, 100, 125, 150, 200)) {
                        Button(onClick = { model.saveDisplay(dev.alr.runtime.DisplaySettings(scale)) },
                            enabled = !state.busy && scale != configuration.display.scalePercent) {
                            Text(if (scale == 100) "自动 · 100%" else "$scale%")
                        }
                    }
                }
                Text("缩放仅调整字体和控件大小。保存后重新打开应用窗口生效，调整窗口大小不会改变 DPI。")
                state.notice?.let { Text(it) }
            }
        }
        item {
            SectionCard {
                ResourceSettings(configuration, RuntimeResources(memory, disk, mode), editable, state.storage) {
                    memory = it.memoryMiB
                    disk = it.diskGiB
                    mode = it.mode
                }
                Button(onClick = { model.saveResources(RuntimeResources(memory, disk, mode)) }, enabled = editable) { Text("保存资源配置") }
                if (RuntimeResources(memory, disk, mode) != configuration.resources) Text("有未保存的更改")
                else state.notice?.let { Text(it) }
                state.error?.let { Text(it) }
                if (session.phase != SessionPhase.STOPPED) {
                    Button(onClick = model::stop, enabled = session.phase != SessionPhase.STOPPING) { Text("停止 Debian") }
                }
            }
        }
        item {
            SectionCard {
                configuration.accountUsername?.let {
                    Text("Linux 账户 · $it")
                    Text("在终端运行 passwd 修改密码，sudo 使用账户密码验证。")
                }
                Text("基础环境")
                Text(if (session.initialized) "Debian 已安装，日常使用无需重新初始化。" else "尚未完成首次初始化。")
                Button(onClick = onSetup) { Text("基础环境与初始化") }
            }
        }
        item { SectionCard { Button(onClick = onDiagnostics) { Text("设备诊断") } } }
    }
}
