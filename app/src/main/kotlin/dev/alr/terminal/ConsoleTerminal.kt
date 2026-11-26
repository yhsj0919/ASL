package dev.alr.terminal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun ConsoleTerminal(controller: TerminalController, modifier: Modifier = Modifier, enabled: Boolean = true) {
    AndroidView(
        factory = controller::createView,
        modifier = modifier,
        update = { view ->
            view.isEnabled = enabled
            if (enabled && !view.isFocused) view.post { view.requestFocus() }
        },
        onRelease = controller::releaseView,
    )
}
