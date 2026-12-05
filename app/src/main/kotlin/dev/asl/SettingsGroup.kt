package dev.asl

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 16.dp, top = 4.dp),
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            style = MiuixTheme.textStyles.body2)
        content()
    }
}

@Composable
internal fun SettingsInfoRow(title: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Text(detail, color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.65f))
    }
}
