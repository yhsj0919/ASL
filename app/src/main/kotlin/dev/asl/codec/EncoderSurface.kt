package dev.asl.codec

import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageWriter
import android.view.Surface

// Called on the native encoder session thread. Only the destination changes ownership.
internal class EncoderSurface(surface: Surface, width: Int, height: Int, ten: Boolean) {
    private val writer = ImageWriter.Builder(surface)
        .setWidthAndHeight(width, height)
        .setHardwareBufferFormat(if (ten) HardwareBuffer.YCBCR_P010 else HardwareBuffer.YCBCR_420_888)
        .setUsage(HardwareBuffer.USAGE_VIDEO_ENCODE or HardwareBuffer.USAGE_CPU_WRITE_OFTEN)
        .setMaxImages(5)
        .build()
    private val returned = java.util.concurrent.atomic.AtomicInteger()
    private var queued = 0
    private var pending: Image? = null

    init {
        writer.setOnImageReleasedListener(
            { returned.incrementAndGet() },
            android.os.Handler(android.os.Looper.getMainLooper())
        )
    }

    fun acquire(): HardwareBuffer {
        check(pending == null)
        val image = writer.dequeueInputImage()
        pending = image
        image.fence.use { if (it.isValid) check(it.awaitForever()) }
        return checkNotNull(image.hardwareBuffer)
    }

    fun submit(timestampUs: Long) {
        val image = checkNotNull(pending)
        image.timestamp = timestampUs * 1000L
        writer.queueInputImage(image)
        queued++
        pending = null
    }

    fun close() {
        pending?.close()
        pending = null
        writer.close()
        android.util.Log.i("ASL", "Encoder Surface queued=$queued released=${returned.get()}")
    }
}
