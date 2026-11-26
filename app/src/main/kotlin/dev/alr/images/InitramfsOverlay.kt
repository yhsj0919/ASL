package dev.alr.images

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** Linux newc archive appended to the upstream gzip initramfs. */
internal object InitramfsOverlay {
    fun create(files: Map<String, ByteArray>): ByteArray {
        val archive = ByteArrayOutputStream()
        fun entry(name: String, mode: Int, data: ByteArray) {
            val path = (name + '\u0000').toByteArray()
            val fields = listOf(1, mode, 0, 0, 1, 0, data.size, 0, 0, 0, 0, path.size, 0)
            archive.write(("070701" + fields.joinToString("") { it.toString(16).padStart(8, '0') }).toByteArray())
            archive.write(path)
            repeat((4 - (110 + path.size) % 4) % 4) { archive.write(0) }
            archive.write(data)
            repeat((4 - data.size % 4) % 4) { archive.write(0) }
        }
        files.forEach { (name, data) -> entry(name, 0x81ed, data) }
        entry("TRAILER!!!", 0, byteArrayOf())
        val result = ByteArrayOutputStream()
        GZIPOutputStream(result).use { it.write(archive.toByteArray()) }
        return result.toByteArray()
    }
}
