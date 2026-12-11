package dev.asl.window

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.asl.CloseIcon
import dev.asl.MinimizeWindowIcon
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.Composable

@Composable
internal fun LinuxWindowCloseDialog(title: String, dismiss: () -> Unit, background: () -> Unit, desktop: Boolean = false, close: () -> Unit) {
    Dialog(onDismissRequest = { dismiss() }) {
        val focus = remember { FocusRequester() }
        val colors = MiuixTheme.colorScheme
        LaunchedEffect(focus) {
            // Wait for the dialog window to receive focus before selecting its primary action.
            delay(150)
            focus.requestFocus()
        }
        Column(
            Modifier.widthIn(max = 360.dp).fillMaxWidth()
                .background(colors.background, RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (desktop) "结束 Linux 桌面会话？" else "关闭 $title？", style = MiuixTheme.textStyles.title3, color = colors.onSurface)
            Text(if (desktop) "退出会结束桌面内的任务。返回后台可继续运行。" else "回到后台会保留当前窗口和应用状态。", color = colors.onSurface)
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.primary)
                    .focusRequester(focus)
                    .clickable(role = Role.Button, onClick = background),
                contentAlignment = Alignment.Center,
            ) {
                Text("回到后台", color = colors.onPrimary)
            }
            Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                dismiss()
                close()
            }) { Text(if (desktop) "结束桌面会话" else "关闭应用") }
        }
    }
}

@Composable
internal fun LinuxWindowControls(modifier: Modifier, showFallbackClose: Boolean, background: () -> Unit, close: () -> Unit) {
    Row(modifier) {
        IconButton(onClick = background, minWidth = 48.dp, minHeight = 40.dp) {
            Icon(MinimizeWindowIcon, contentDescription = "最小化", tint = MiuixTheme.colorScheme.onSurface)
        }
        if (showFallbackClose) {
            IconButton(onClick = close, minWidth = 48.dp, minHeight = 40.dp) {
                Icon(CloseIcon, contentDescription = "关闭", tint = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}
