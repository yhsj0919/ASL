package dev.alr.runtime

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

data class LinuxApplication(val id: String, val title: String, val description: String = "", val iconPng: ByteArray? = null)

data class LinuxWindow(val id: Long, val title: String, val width: Int, val height: Int,
    val parentId: Long? = null, val popup: Boolean = false, val appId: String? = null,
    val x: Int = 0, val y: Int = 0, val modal: Boolean = false,
    val dialog: Boolean = false, val pid: Int = 0, val desktopId: String? = null)

interface RuntimeConnection : Closeable {
    val input: InputStream
    val output: OutputStream
}
