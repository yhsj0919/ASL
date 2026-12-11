package dev.asl

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.DesktopInstallation
import dev.asl.window.DesktopSessionActivity
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun DesktopPage(runtime: UbuntuRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installation by DesktopInstallation.state.collectAsState()
    val ready = remember(runtime, installation) { !installation.running && runtime.desktopInstalled() }
    var openAfterInstall by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (ready && openAfterInstall) {
            openAfterInstall = false
            openDesktop(context, runtime)
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("断开桌面显示后，Linux 桌面会话和内部任务会继续运行。")
            Button(enabled = !installation.running, onClick = {
                if (ready) {
                    scope.launch { openDesktop(context, runtime) }
                } else {
                    openAfterInstall = true
                    DesktopInstallation.start(runtime)
                }
            }) {
                Text(when {
                    ready -> "打开桌面"
                    installation.running -> "正在安装桌面组件"
                    else -> "安装桌面组件"
                })
            }
            if (ready) {
                Button(onClick = {
                    context.startActivity(DesktopSessionActivity.sessionIntent(context, disconnect = true))
                }) { Text("断开桌面显示") }
                Button(onClick = {
                    context.startActivity(DesktopSessionActivity.sessionIntent(context, requestExit = true))
                }) { Text("结束桌面会话") }
            }
            if (installation.running) {
                val phase = when {
                    installation.configuring -> "正在配置软件包"
                    installation.downloading -> "正在下载软件包"
                    else -> "正在准备软件包"
                }
                val percent = installation.percent
                Text(if (percent == null) phase else "$phase $percent%")
                installation.downloadBytes?.let { Text("需下载 ${Formatter.formatFileSize(context, it)}") }
                if (percent != null) {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(MiuixTheme.colorScheme.surface)) {
                        Box(Modifier.fillMaxWidth(percent / 100f).height(4.dp)
                            .background(MiuixTheme.colorScheme.primary))
                    }
                }
            }
            installation.error?.let { Text(it) }
        }
    }
}

private suspend fun openDesktop(context: Context, runtime: UbuntuRuntime) {
    withContext(Dispatchers.IO) { runtime.syncDesktopLaunchSettings() }
    context.startActivity(DesktopSessionActivity.sessionIntent(context))
}
