package dev.asl.runtime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGParseException
import java.io.File
import java.io.IOException

internal fun decodeApplicationIcon(file: File): Bitmap? {
    if (!file.extension.equals("svg", ignoreCase = true)) return BitmapFactory.decodeFile(file.path)
    val size = 192
    return try {
        val svg = file.inputStream().use { SVG.getFromInputStream(it) }
        val width = svg.documentWidth
        val height = svg.documentHeight
        if (svg.documentViewBox == null && width > 0f && height > 0f) {
            svg.setDocumentViewBox(0f, 0f, width, height)
        }
        svg.documentWidth = size.toFloat()
        svg.documentHeight = size.toFloat()
        val picture = svg.renderToPicture(size, size)
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawPicture(picture)
        }
    } catch (_: IOException) {
        null
    } catch (_: SVGParseException) {
        null
    }
}
