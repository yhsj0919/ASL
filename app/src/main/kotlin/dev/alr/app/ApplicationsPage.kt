package dev.alr.app

import android.app.Activity
import androidx.activity.ComponentActivity
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun ApplicationsPage(model: RuntimeViewModel, state: RuntimeUiState, session: SessionState,
    modifier: Modifier, onTerminal: () -> Unit) {
    val context = LocalContext.current
    val owner = context.applicationContext as AlrApplication
    val windows by owner.windows.state.collectAsStateWithLifecycle()
    LaunchedEffect(session.graphicsReady) { if (session.graphicsReady) model.loadApplications() }
    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            SectionCard {
                Text("Linux 应用", fontWeight = FontWeight.SemiBold)
                Text("显示 Linux 已安装的应用。主窗口独立打开，对话框跟随所属窗口；关闭窗口不会停止 Linux。")
                state.error?.let { Text(it) }
                state.notice?.let { Text(it) }
                if (session.graphicsReady) Button(onClick = model::loadApplications, enabled = !state.busy) { Text("刷新应用列表") }
            }
        }
        if (!session.graphicsReady) item {
            SectionCard {
                Text("准备图形应用环境", fontWeight = FontWeight.SemiBold)
                Text("第 1 步：正常关闭 Linux；第 2 步：从 Debian 下载 X11、窗口管理、中文字体与光标、应用识别组件和 Mousepad 文本编辑器；第 3 步：启动用户图形服务。大小由 apt 显示，已有文件保留。")
                Text(session.message)
                if (session.phase in listOf(SessionPhase.READY, SessionPhase.STOPPED)) {
                    if (state.configuration?.graphicsRequested == true && session.phase == SessionPhase.STOPPED)
                        Button(onClick = model::start) { Text("启动 Linux") }
                    else Button(onClick = model::installGraphics) { Text("安装图形组件并重启 Linux") }
                }
                Button(onClick = onTerminal) { Text("查看终端与安装日志") }
            }
        }
        if (windows.isNotEmpty()) item {
            SectionCard {
                Text("已打开的窗口", fontWeight = FontWeight.SemiBold)
                for (window in windows.filter { !it.popup && it.parentId == null }) Button(onClick = { owner.windows.open(context as Activity, window) }) { Text(window.title) }
            }
        }
        if (session.graphicsReady && state.applications.isEmpty()) item {
            SectionCard { Text(if (state.busy) "正在读取 Linux 应用与图标…" else "没有可显示的应用。安装软件后可刷新列表。") }
        }
        items(state.applications, key = { it.id }) { app ->
            SectionCard {
                val canLaunch = !state.busy && session.phase == SessionPhase.READY && session.graphicsReady
                val open = { model.launchApplication(context as Activity, app.id) }
                Row(
                    modifier = Modifier.heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val bitmap = remember(app.iconPng) {
                        app.iconPng?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                    }
                    bitmap?.let { Image(it, null, Modifier.size(48.dp)) }
                    Text(app.title, fontWeight = FontWeight.SemiBold)
                }
                if (app.description.isNotBlank()) Text(app.description)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = open, enabled = canLaunch) {
                        Text("打开应用")
                    }
                    Button(onClick = { model.launchNewWindow(app.id) }, enabled = canLaunch) { Text("在新窗口中打开") }
                    Button(onClick = { LinuxShortcuts.pin(context as ComponentActivity, app) }) { Text("创建桌面快捷方式") }
                }
            }
        }
    }
}
