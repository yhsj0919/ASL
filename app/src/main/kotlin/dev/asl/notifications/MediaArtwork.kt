package dev.asl.notifications

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

private const val MAX_ARTWORK_BYTES = 4 * 1024 * 1024
private const val ARTWORK_SIZE = 256

internal suspend fun loadMediaArtwork(root: File, uri: String): Bitmap? = withContext(Dispatchers.IO) {
    val bytes = when (URI(uri).scheme?.lowercase()) {
        "file" -> {
            val path = URI(uri).path ?: return@withContext null
            val file = File(root, path.removePrefix("/")).canonicalFile
            if (!file.toPath().startsWith(root.canonicalFile.toPath()) || !file.isFile ||
                file.length() > MAX_ARTWORK_BYTES) return@withContext null
            file.readBytes()
        }
        "https" -> downloadArtwork(URI(uri))
        else -> null
    } ?: return@withContext null

    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val size = maxOf(options.outWidth, options.outHeight)
    if (size <= 0) return@withContext null
    options.inJustDecodeBounds = false
    options.inSampleSize = Integer.highestOneBit(maxOf(1, size / ARTWORK_SIZE))
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@withContext null
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= ARTWORK_SIZE) return@withContext bitmap
    val width = (bitmap.width.toLong() * ARTWORK_SIZE / longest).toInt().coerceAtLeast(1)
    val height = (bitmap.height.toLong() * ARTWORK_SIZE / longest).toInt().coerceAtLeast(1)
    Bitmap.createScaledBitmap(bitmap, width, height, true).also { scaled ->
        if (scaled !== bitmap) bitmap.recycle()
    }
}

private fun downloadArtwork(initial: URI): ByteArray? {
    var uri = initial
    val deadline = SystemClock.elapsedRealtime() + 6_000
    repeat(4) {
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host == null || uri.userInfo != null) return null
        val remaining = (deadline - SystemClock.elapsedRealtime()).toInt()
        if (remaining <= 0) return null
        val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = minOf(remaining, 3_000)
            readTimeout = minOf(remaining, 3_000)
        }
        try {
            when (connection.responseCode) {
                200 -> {
                    if (connection.contentLengthLong > MAX_ARTWORK_BYTES) return null
                    return connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (SystemClock.elapsedRealtime() < deadline) {
                            val count = input.read(buffer)
                            if (count < 0) return@use output.toByteArray()
                            if (output.size() + count > MAX_ARTWORK_BYTES) return@use null
                            output.write(buffer, 0, count)
                        }
                        null
                    }
                }
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location") ?: return null
                    uri = uri.resolve(location)
                }
                else -> return null
            }
        } finally {
            connection.disconnect()
        }
    }
    return null
}
