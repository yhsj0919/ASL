package dev.alr.graphics

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun LinuxApplicationDisplay(controller: GraphicsController, modifier: Modifier = Modifier) {
    AndroidView(factory = { ApplicationView(it, controller) }, modifier = modifier)
}
