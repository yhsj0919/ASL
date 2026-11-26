package dev.alr.graphics.protocol

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

interface FrameSink {
    fun resize(width: Int, height: Int)
    fun pixels(x: Int, y: Int, width: Int, height: Int, argb: IntArray)
    fun cursor(width: Int, height: Int, hotX: Int, hotY: Int, argb: IntArray) = Unit
    fun pointerPosition(x: Int, y: Int) = Unit
}

/** RFB 3.8 over an owner-private transport. No Android or VM dependency. */
class RfbClient(input: InputStream, private val output: OutputStream, private val sink: FrameSink) {
    private val input = DataInputStream(input)
    @Volatile var width = 0; private set
    @Volatile var height = 0; private set
    @Volatile private var updatesEnabled = true

    fun setUpdatesEnabled(enabled: Boolean) {
        val resume = enabled && !updatesEnabled
        updatesEnabled = enabled
        if (resume) requestUpdate(false)
    }

    private fun sizedText(limit: Int): String {
        val size = input.readInt()
        require(size in 0..limit) { "Invalid RFB text length" }
        return ByteArray(size).also(input::readFully).toString(Charsets.UTF_8)
    }

    @Synchronized private fun packet(write: DataOutputStream.() -> Unit) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply(write)
        output.write(bytes.toByteArray())
        output.flush()
    }

    fun handshake() {
        val version = ByteArray(12).also(input::readFully).toString(Charsets.US_ASCII)
        require(version == "RFB 003.008\n") { "Unsupported RFB version" }
        output.write(version.toByteArray()); output.flush()
        val count = input.readUnsignedByte()
        check(count > 0) { sizedText(4096) }
        val types = ByteArray(count).also(input::readFully)
        check(1.toByte() in types) { "Private RFB transport did not offer its expected security type" }
        output.write(1); output.flush()
        check(input.readInt() == 0) { "RFB handshake was rejected" }
        output.write(1); output.flush()
        val w = input.readUnsignedShort(); val h = input.readUnsignedShort()
        ByteArray(16).also(input::readFully) // Server format is replaced below.
        sizedText(4096)
        setSize(w, h)
        packet {
            writeByte(0); write(byteArrayOf(0, 0, 0))
            writeByte(32); writeByte(24); writeByte(0); writeByte(1)
            writeShort(255); writeShort(255); writeShort(255)
            writeByte(16); writeByte(8); writeByte(0); write(byteArrayOf(0, 0, 0))
        }
        packet {
            writeByte(2); writeByte(0); writeShort(5)
            writeInt(0); writeInt(-223); writeInt(-308); writeInt(-239); writeInt(-232)
        }
        requestUpdate(false)
    }

    private fun setSize(w: Int, h: Int) {
        require(w in 1..8192 && h in 1..8192 && w.toLong() * h <= 32_000_000) { "Invalid framebuffer dimensions" }
        width = w; height = h
        sink.resize(w, h)
    }

    fun readMessage() {
        when (val type = input.readUnsignedByte()) {
            0 -> {
                input.readByte()
                repeat(input.readUnsignedShort()) {
                    val x = input.readUnsignedShort(); val y = input.readUnsignedShort()
                    val w = input.readUnsignedShort(); val h = input.readUnsignedShort()
                    when (val encoding = input.readInt()) {
                        0 -> {
                            require(x + w <= width && y + h <= height) { "RFB rectangle exceeds framebuffer" }
                            // Upload strips so a native-resolution frame does not need two full-frame copies.
                            var row = 0
                            while (w > 0 && row < h) {
                                val rows = minOf(64, h - row)
                                val bytes = ByteArray(w * rows * 4).also(input::readFully)
                                val pixels = IntArray(w * rows) { index ->
                                    val offset = index * 4
                                    (0xff shl 24) or ((bytes[offset + 2].toInt() and 255) shl 16) or
                                        ((bytes[offset + 1].toInt() and 255) shl 8) or (bytes[offset].toInt() and 255)
                                }
                                sink.pixels(x, y + row, w, rows, pixels)
                                row += rows
                            }
                        }
                        -239 -> {
                            require(w <= 1024 && h <= 1024) { "Invalid cursor dimensions" }
                            val bytes = ByteArray(w * h * 4).also(input::readFully)
                            val stride = (w + 7) / 8
                            val mask = ByteArray(stride * h).also(input::readFully)
                            val pixels = IntArray(w * h) { index ->
                                val row = index / w; val col = index % w
                                val opaque = mask[row * stride + col / 8].toInt() and (128 shr (col % 8)) != 0
                                val offset = index * 4
                                (if (opaque) 0xff000000.toInt() else 0) or
                                    ((bytes[offset + 2].toInt() and 255) shl 16) or
                                    ((bytes[offset + 1].toInt() and 255) shl 8) or (bytes[offset].toInt() and 255)
                            }
                            sink.cursor(w, h, x, y, pixels)
                        }
                        -232 -> sink.pointerPosition(x, y)
                        -223 -> setSize(w, h)
                        -308 -> {
                            val screens = input.readUnsignedByte()
                            ByteArray(3 + screens * 16).also(input::readFully)
                            if (y == 0) setSize(w, h)
                        }
                        else -> error("Unsupported RFB encoding: $encoding")
                    }
                }
                if (updatesEnabled) requestUpdate(true)
            }
            2 -> Unit // Bell.
            3 -> { ByteArray(3).also(input::readFully); sizedText(1024 * 1024) }
            else -> error("Unsupported RFB message: $type")
        }
    }

    private fun requestUpdate(incremental: Boolean) = packet {
        writeByte(3); writeByte(if (incremental) 1 else 0)
        writeShort(0); writeShort(0); writeShort(width); writeShort(height)
    }

    fun key(keysym: Int, down: Boolean) = packet {
        writeByte(4); writeByte(if (down) 1 else 0); writeShort(0); writeInt(keysym)
    }

    fun pointer(x: Int, y: Int, buttons: Int) = packet {
        writeByte(5); writeByte(buttons)
        writeShort(x.coerceIn(0, width - 1)); writeShort(y.coerceIn(0, height - 1))
    }

    fun resize(width: Int, height: Int) = packet {
        require(width in 1..8192 && height in 1..8192 && width.toLong() * height <= 32_000_000)
        writeByte(251); writeByte(0); writeShort(width); writeShort(height); writeByte(1); writeByte(0)
        writeInt(0); writeShort(0); writeShort(0); writeShort(width); writeShort(height); writeInt(0)
    }
}
