package dev.asl.window

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs

internal suspend fun acknowledgeGraphicsPresentation(surface: Surface, directory: File) {
    val request = File(directory, "gpu-probe-request")
    val reply = File(directory, "gpu-probe-reply")
    var acknowledged = ""
    withTimeoutOrNull(35_000) {
        while (surface.isValid) {
            val token = request.takeIf { it.isFile }?.readText().orEmpty()
            if (token == "done") return@withTimeoutOrNull
            val rgb = token.substringAfter(':', "").toIntOrNull(16)
            if (token != acknowledged && rgb != null && copyContainsColor(surface, rgb)) {
                reply.writeText(token)
                acknowledged = token
            }
            delay(45)
        }
    }
}

private suspend fun copyContainsColor(surface: Surface, rgb: Int): Boolean =
    suspendCancellableCoroutine { continuation ->
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surface, bitmap, { status ->
                try {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    if (status == PixelCopy.SUCCESS) {
                        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    }
                    val matched = status == PixelCopy.SUCCESS && pixels.count { pixel ->
                        abs(Color.red(pixel) - Color.red(rgb)) <= 14 &&
                            abs(Color.green(pixel) - Color.green(rgb)) <= 14 &&
                            abs(Color.blue(pixel) - Color.blue(rgb)) <= 14
                    } >= 4
                    if (continuation.isActive) continuation.resume(matched)
                } finally {
                    bitmap.recycle()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            continuation.resume(false)
        }
    }
