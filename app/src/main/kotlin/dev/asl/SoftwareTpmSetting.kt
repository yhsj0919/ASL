package dev.asl

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.asl.runtime.SoftwareTpm
import dev.asl.runtime.UbuntuRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun SoftwareTpmSetting(runtime: UbuntuRuntime) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(SoftwareTpm.enabled(context)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(
            title = "软件 TPM 2.0",
            summary = error ?: if (busy) "正在配置软件 TPM…"
                else "用于开发和测试。首次开启会按需安装组件，重开 Linux 终端或图形会话后生效。",
            checked = enabled,
            enabled = !busy,
            onCheckedChange = { requested ->
                busy = true
                error = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { SoftwareTpm.configure(context, runtime, requested) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = failure.localizedMessage ?: "软件 TPM 配置失败"
                    } finally {
                        enabled = SoftwareTpm.enabled(context)
                        busy = false
                    }
                }
            },
        )
    }
}
