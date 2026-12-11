package dev.asl

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.asl.runtime.UbuntuRuntime
import dev.asl.window.DesktopSessionActivity
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun DesktopPage(runtime: UbuntuRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember(runtime) { mutableStateOf(runtime.desktopInstalled()) }
    var installing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("断开桌面显示后，Linux 桌面会话和内部任务会继续运行。")
            Button(enabled = !installing, onClick = {
                if (ready) {
                    scope.launch { openDesktop(context, runtime) }
                } else {
                    installing = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { runtime.installDesktop() }
                            ready = true
                            openDesktop(context, runtime)
                        } catch (failure: IOException) {
                            error = failure.localizedMessage
                        } catch (failure: IllegalStateException) {
                            error = failure.localizedMessage
                        } finally {
                            installing = false
                        }
                    }
                }
            }) {
                Text(when {
                    ready -> "打开桌面"
                    installing -> "正在安装桌面组件"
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
            error?.let { Text(it) }
        }
    }
}

private suspend fun openDesktop(context: Context, runtime: UbuntuRuntime) {
    withContext(Dispatchers.IO) { runtime.syncDesktopLaunchSettings() }
    context.startActivity(DesktopSessionActivity.sessionIntent(context))
}
