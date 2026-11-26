package dev.alr.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

internal val SettingsIcon = navigationIcon("Settings") {
    for (point in 0 until 32) {
        val angle = (point * 360.0 / 32 - 90) * Math.PI / 180
        val radius = if (point % 4 in 1..2) 10 else 8
        val x = 12 + (radius * cos(angle)).toFloat()
        val y = 12 + (radius * sin(angle)).toFloat()
        if (point == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
    moveTo(15f, 12f)
    arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
    arcToRelative(3f, 3f, 0f, true, true, 6f, 0f)
}

internal val BackIcon = navigationIcon("Back") {
    moveTo(14f, 5f); lineTo(7f, 12f); lineTo(14f, 19f)
}

internal enum class MainDestination(val label: String, val icon: ImageVector) {
    DASHBOARD("看板", navigationIcon("Dashboard") {
        for ((x, y) in listOf(3f to 3f, 14f to 3f, 3f to 14f, 14f to 14f)) {
            moveTo(x, y); lineTo(x + 7, y); lineTo(x + 7, y + 7); lineTo(x, y + 7); close()
        }
    }),
    TERMINAL("终端", navigationIcon("Terminal") {
        moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 20f); lineTo(3f, 20f); close()
        moveTo(7f, 8f); lineTo(11f, 12f); lineTo(7f, 16f)
        moveTo(13f, 16f); lineTo(17f, 16f)
    }),
    APPLICATIONS("应用", navigationIcon("Applications") {
        moveTo(3f, 3f); lineTo(21f, 3f); lineTo(21f, 16f); lineTo(3f, 16f); close()
        moveTo(12f, 16f); lineTo(12f, 21f)
        moveTo(7f, 21f); lineTo(17f, 21f)
    }),
}

private fun navigationIcon(name: String, draw: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = draw)
    }.build()

internal val KeyboardIcon = navigationIcon("Keyboard") {
    moveTo(2f, 5f); lineTo(22f, 5f); lineTo(22f, 19f); lineTo(2f, 19f); close()
    for (y in listOf(9f, 12f)) for (x in listOf(6f, 10f, 14f, 18f)) {
        moveTo(x, y); lineTo(x + 0.5f, y)
    }
    moveTo(7f, 16f); lineTo(17f, 16f)
}
