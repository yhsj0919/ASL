package dev.asl.setup

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.File
import java.security.MessageDigest

object XwaylandInstaller {
    private const val path = "opt/asl-x11"
    private val files = listOf("Xwayland", "redirect", "COPYING")

    @Synchronized
    fun install(context: Context, root: File): File {
        check("arm64-v8a" in Build.SUPPORTED_ABIS) { "Xwayland requires ARM64" }
        val assets = context.assets
        val hashes = assets.open("$path/SHA256SUMS").bufferedReader().useLines { lines ->
            lines.associate { line -> line.substringAfter("  ") to line.substringBefore("  ") }
        }
        val directory = File(root, path)
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create Xwayland directory" }
        for (name in files) {
            val destination = File(directory, name)
            val expected = hashes.getValue(name)
            if (destination.isFile && destination.sha256() == expected) continue

            val pending = File.createTempFile(name, ".tmp", directory)
            try {
                assets.open("$path/$name").use { input ->
                    pending.outputStream().use { output -> input.copyTo(output) }
                }
                check(pending.sha256() == expected) { "Xwayland checksum mismatch: $name" }
                if (name != "COPYING") check(pending.setExecutable(true, true)) { "Cannot set executable mode: $name" }
                Os.rename(pending.path, destination.path)
            } finally {
                pending.delete()
            }
        }
        return directory
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

