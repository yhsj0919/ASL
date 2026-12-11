package dev.asl.window

import android.net.LocalServerSocket
import android.net.LocalSocket
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class X11TextInput(
    scope: CoroutineScope,
    onHit: (Int, String) -> Unit,
    onCursor: (android.graphics.Rect) -> Unit,
    reuseSocket: String? = null,
    onFocus: (Boolean, Boolean) -> Unit,
) : Closeable {
    val socketName = reuseSocket ?: "asl-ibus-${UUID.randomUUID()}"
    private val server = LocalServerSocket(socketName)
    private val messages = Channel<String>(Channel.UNLIMITED)
    @Volatile private var socket: LocalSocket? = null

    init {
        scope.launch(Dispatchers.IO) {
            try {
                server.accept().use { client ->
                    if (client.peerCredentials.uid != android.os.Process.myUid()) return@launch
                    socket = client
                    val writer = launch {
                        val output = client.outputStream.bufferedWriter(Charsets.US_ASCII)
                        for (line in messages) {
                            output.appendLine(line)
                            output.flush()
                        }
                    }
                    try {
                        val input = client.inputStream.bufferedReader(Charsets.US_ASCII)
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.startsWith("hit ")) {
                                val (_, serial, result) = line.split(' ')
                                withContext(Dispatchers.Main) { onHit(serial.toInt(), result) }
                            } else if (line.startsWith("cursor ")) {
                                val parts = line.split(' ').drop(1).mapNotNull(String::toIntOrNull)
                                if (parts.size == 4) {
                                    val (x, y, width, height) = parts
                                    withContext(Dispatchers.Main) {
                                        onCursor(android.graphics.Rect(x, y, x + width, y + height))
                                    }
                                }
                            } else if (line == "focus" || line == "native-focus" || line == "blur") {
                                withContext(Dispatchers.Main) { onFocus(line != "blur", line == "native-focus") }
                            }
                        }
                    } finally {
                        writer.cancel()
                    }
                }
            } catch (error: IOException) {
                if (socket != null) android.util.Log.w("ASL", "IBus connection closed", error)
            } finally {
                socket = null
                withContext(Dispatchers.Main) { onFocus(false, false) }
            }
        }
    }

    fun hit(serial: Int, x: Float, y: Float): Boolean =
        socket != null && messages.trySend("hit $serial $x $y").isSuccess

    fun text(action: String, value: String) {
        val hex = value.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it.toInt() and 255) }
        messages.trySend("$action $hex")
    }

    override fun close() {
        socket?.close()
        server.closeSessionListener()
        messages.close()
    }
}

internal fun LocalServerSocket.closeSessionListener() {
    // Wake a blocked accept before closing the abstract socket so the next display can bind it.
    try {
        android.system.Os.shutdown(fileDescriptor, android.system.OsConstants.SHUT_RDWR)
    } catch (_: android.system.ErrnoException) {
        // The listener may have already stopped accepting connections.
    }
    close()
}