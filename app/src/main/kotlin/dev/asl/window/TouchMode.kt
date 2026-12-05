package dev.asl.window

import android.content.Context
import android.system.Os
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.asl.files.AssociationRow
import java.io.File
import top.yukonga.miuix.kmp.basic.Card

internal enum class TouchMode(val label: String, val description: String) {
    DIRECT("直接触摸", "单指点按或双击，滑动滚动，长按拖动，双指轻点右键。"),
    TOUCHPAD("触摸板", "单指移动指针，轻点或双击，长按拖动。双指轻点右键、滑动滚动。"),
    MOUSE("鼠标模式", "单指点按或双击，直接拖动选择。双指轻点右键、滑动滚动。");

    companion object {
        private fun file(context: Context) = File(context.filesDir, "touch-mode")
        fun read(context: Context): TouchMode =
            file(context).takeIf { it.isFile }?.readText()?.let { value -> entries.firstOrNull { it.name == value } }
                ?: DIRECT

        fun save(context: Context, mode: TouchMode) {
            val pending = File.createTempFile("touch-mode-", ".tmp", context.filesDir)
            try {
                pending.writeText(mode.name)
                Os.rename(pending.path, file(context).path)
            } finally {
                pending.delete()
            }
        }
    }
}

@Composable
internal fun TouchModeSetting() {
    val context = LocalContext.current
    var active by remember { mutableStateOf(TouchMode.read(context)) }
    Card(Modifier.fillMaxWidth()) {
        Column {
            for (mode in TouchMode.entries) AssociationRow(
                title = mode.label,
                subtitle = mode.description,
                detail = if (mode == active) "已选" else "",
                selected = mode == active,
            ) {
                TouchMode.save(context, mode)
                active = mode
            }
        }
    }
}
