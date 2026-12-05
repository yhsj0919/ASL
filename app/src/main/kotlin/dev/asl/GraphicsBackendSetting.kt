package dev.asl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.asl.files.AssociationRow
import top.yukonga.miuix.kmp.basic.Card
import dev.asl.runtime.GraphicsBackend

@Composable
internal fun GraphicsBackendSetting() {
    val context = LocalContext.current
    var active by remember { mutableStateOf(GraphicsBackend.read(context)) }
    Card(Modifier.fillMaxWidth()) {
        Column {
            dev.asl.codec.VideoCodecSetting()
            for (mode in GraphicsBackend.entries) AssociationRow(
                title = mode.label,
                subtitle = mode.description,
                detail = if (mode == active) "已选" else "",
                selected = mode == active,
            ) {
                mode.save(context)
                active = mode
            }
        }
    }
}
