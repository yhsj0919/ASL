package dev.alr.app

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.alr.graphics.GraphicsController
import dev.alr.graphics.LinuxApplicationDisplay
import dev.alr.graphics.WindowPhase
import dev.alr.graphics.WindowViewport
import dev.alr.runtime.LinuxWindow

/** X11 override-redirect menus belong to the parent surface; they never become activities. */
@Composable
internal fun LinuxFloatingLayers(model: LinuxWindowModel, parent: LinuxWindow, windows: List<LinuxWindow>, hostSize: IntSize) {
    val density = LocalDensity.current
    for (layer in windows.filter { it.popup && it.parentId == parent.id }) key(layer.id) {
        val scope = rememberCoroutineScope()
        val controller = remember(layer.id) { GraphicsController(scope, floating = true) { width, height ->
            model.runtime.openWindow(layer.id, width, height)
        } }
        DisposableEffect(controller) { onDispose { controller.close() } }
        val state by controller.state.collectAsState()
        val position = remember(parent, layer) { object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val projected = WindowViewport(anchorBounds, IntRect(parent.x, parent.y, parent.x + parent.width, parent.y + parent.height))
                    .project(IntRect(layer.x, layer.y, layer.x + layer.width, layer.y + layer.height))
                return IntOffset(projected.left, projected.top)
            }
        } }
        val viewport = WindowViewport(IntRect(0, 0, hostSize.width, hostSize.height),
            IntRect(parent.x, parent.y, parent.x + parent.width, parent.y + parent.height))
        Popup(popupPositionProvider = position,
            properties = PopupProperties(focusable = false, dismissOnBackPress = false,
                dismissOnClickOutside = false, clippingEnabled = false)) {
            LinuxApplicationDisplay(controller, Modifier
                .size(with(density) { (layer.width * viewport.scale).toDp() },
                    with(density) { (layer.height * viewport.scale).toDp() })
                .graphicsLayer {
                    val ready = state.phase == WindowPhase.CONNECTED
                    alpha = if (ready) 1f else 0f
                    shadowElevation = if (ready) 8.dp.toPx() else 0f
                    shape = RoundedCornerShape(5.dp)
                    clip = true
                })
        }
    }
}
