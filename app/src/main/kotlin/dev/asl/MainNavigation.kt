package dev.asl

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

internal val TrayIcon = navigationIcon("Tray") {
    moveTo(3f, 13f); lineTo(7f, 6f); lineTo(17f, 6f); lineTo(21f, 13f)
    lineTo(21f, 19f); lineTo(3f, 19f); close()
    moveTo(3f, 13f); lineTo(9f, 13f); lineTo(10f, 15f)
    lineTo(14f, 15f); lineTo(15f, 13f); lineTo(21f, 13f)
}

internal val CloseIcon = navigationIcon("Close") {
    moveTo(6f, 6f)
    lineTo(18f, 18f)
    moveTo(18f, 6f)
    lineTo(6f, 18f)
}

internal enum class MainDestination(val label: String, val icon: ImageVector) {
    DESKTOP("桌面", navigationIcon("Desktop") {
        moveTo(2f, 4f); lineTo(22f, 4f); lineTo(22f, 20f); lineTo(2f, 20f); close()
        moveTo(2f, 15f); lineTo(22f, 15f)
        moveTo(5f, 17.5f); lineTo(8f, 17.5f)
    }),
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
    APPLICATIONS("融合应用", navigationIcon("Applications") {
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

internal val InstallPackageIcon = navigationIcon("Install package") {
    moveTo(4f, 13f); lineTo(4f, 21f); lineTo(20f, 21f); lineTo(20f, 13f)
    moveTo(12f, 3f); lineTo(12f, 15f)
    moveTo(8f, 11f); lineTo(12f, 15f); lineTo(16f, 11f)
}

internal val OpenApplicationIcon = navigationIcon("Open application") {
    moveTo(13f, 4f); lineTo(20f, 4f); lineTo(20f, 11f)
    moveTo(20f, 4f); lineTo(10f, 14f)
    moveTo(9f, 5f); lineTo(4f, 5f); lineTo(4f, 20f)
    lineTo(19f, 20f); lineTo(19f, 15f)
}

internal val AddShortcutIcon = navigationIcon("Add shortcut") {
    moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 17f); lineTo(3f, 17f); close()
    moveTo(12f, 7f); lineTo(12f, 14f)
    moveTo(8.5f, 10.5f); lineTo(15.5f, 10.5f)
    moveTo(8f, 21f); lineTo(16f, 21f)
}

internal val UninstallIcon = navigationIcon("Uninstall") {
    moveTo(3f, 6f); lineTo(21f, 6f)
    moveTo(9f, 6f); lineTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 6f)
    moveTo(5f, 6f); lineTo(7f, 21f); lineTo(17f, 21f); lineTo(19f, 6f)
    moveTo(10f, 10f); lineTo(10f, 17f)
    moveTo(14f, 10f); lineTo(14f, 17f)
}

internal val EditShortcutIcon = navigationIcon("Edit shortcut") {
    moveTo(4f, 20f); lineTo(5f, 15f); lineTo(16f, 4f)
    lineTo(20f, 8f); lineTo(9f, 19f); close()
    moveTo(14f, 6f); lineTo(18f, 10f)
}

internal val MinimizeWindowIcon = navigationIcon("Minimize") {
    moveTo(5f, 12f); lineTo(19f, 12f)
}
