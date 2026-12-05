package dev.asl.clipboard

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun ClipboardSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(ClipboardBridge.isEnabled(context)) }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(
            title = "剪贴板互通",
            summary = "Android 和 Linux 应用之间同步纯文本。",
            checked = enabled,
            onCheckedChange = {
                ClipboardBridge.setEnabled(context, it)
                enabled = it
            },
        )
    }
}
