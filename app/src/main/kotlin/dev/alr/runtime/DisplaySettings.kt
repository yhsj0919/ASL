package dev.alr.runtime

/** UI scaling changes DPI, never the framebuffer pixel count. */
data class DisplaySettings(val scalePercent: Int = 100) {
    init { require(scalePercent in 75..200) { "界面缩放需在 75% 至 200% 之间" } }

    fun dpi(androidDensityDpi: Int): Int =
        (androidDensityDpi * 96.0 / 160 * scalePercent / 100).toInt().coerceIn(72, 480)
}
