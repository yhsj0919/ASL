package dev.alr.graphics

import androidx.compose.ui.unit.IntRect

/** Projects Linux window coordinates through the same viewport used to draw its pixels. */
class WindowViewport(private val host: IntRect, private val guest: IntRect) {
    val scale = minOf(1f, host.width.toFloat() / guest.width, host.height.toFloat() / guest.height)

    fun project(window: IntRect): IntRect {
        val left = host.left + (host.width - guest.width * scale) / 2 + (window.left - guest.left) * scale
        val top = host.top + (host.height - guest.height * scale) / 2 + (window.top - guest.top) * scale
        return IntRect(left.toInt(), top.toInt(), (left + window.width * scale).toInt(), (top + window.height * scale).toInt())
    }
}
