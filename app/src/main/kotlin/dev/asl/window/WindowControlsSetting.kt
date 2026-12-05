package dev.asl.window

import android.content.Context
import android.os.FileObserver
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch

internal object WindowControlsPreference {
    private const val DISABLED = "automatic-close-button-disabled"

    fun closeButtonEnabled(context: Context): Boolean = !File(context.filesDir, DISABLED).isFile

    fun setCloseButtonEnabled(context: Context, enabled: Boolean) {
        val marker = File(context.filesDir, DISABLED)
        if (enabled) marker.delete() else marker.createNewFile()
    }

    fun observe(context: Context, onChanged: () -> Unit): FileObserver =
        object : FileObserver(context.filesDir, FileObserver.CREATE or FileObserver.DELETE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == DISABLED) onChanged()
            }
        }
}

@Composable
internal fun WindowControlsSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(WindowControlsPreference.closeButtonEnabled(context)) }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(
            title = "自动补充关闭按钮",
            summary = "应用把窗口装饰交给系统时，在右上角显示关闭按钮。",
            checked = enabled,
            onCheckedChange = { next ->
                WindowControlsPreference.setCloseButtonEnabled(context, next)
                enabled = WindowControlsPreference.closeButtonEnabled(context)
            },
        )
    }
}
