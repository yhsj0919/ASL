package dev.alr.avf

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Base64
import dev.alr.runtime.LinuxApplication
import dev.alr.runtime.RuntimeConnection
import dev.alr.runtime.CaptureSource
import dev.alr.runtime.LinuxNotification
import dev.alr.runtime.LinuxNotificationAction
import dev.alr.runtime.LinuxNotificationState
import dev.alr.runtime.LinuxMediaCommand
import dev.alr.runtime.LinuxPlayer
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

internal object GraphicsBridge {
    private class Connection(val descriptor: ParcelFileDescriptor) : RuntimeConnection {
        override val input = ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(descriptor.fileDescriptor))
        override val output = ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(descriptor.fileDescriptor))
        private val closed = AtomicBoolean()
        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try { Os.shutdown(descriptor.fileDescriptor, OsConstants.SHUT_RDWR) }
            catch (_: android.system.ErrnoException) { /* Already disconnected. */ }
            input.close(); output.close(); descriptor.close()
        }
    }

    private fun connect(vm: Any, port: Long) = Connection(
        AvfApi.call(vm, "connectVsock", Long::class.javaPrimitiveType!! to port) as ParcelFileDescriptor)

    fun directoryConnection(vm: Any, mode: Char): RuntimeConnection = connect(vm, 4054).also {
        try {
            it.output.write(mode.code)
            it.output.flush()
        } catch (e: Exception) {
            it.close()
            throw e
        }
    }

    fun directoryStatus(vm: Any, mode: Char): Boolean = (directoryConnection(vm, mode) as Connection).use {
        val poll = StructPollfd().apply { fd = it.descriptor.fileDescriptor; events = OsConstants.POLLIN.toShort() }
        check(Os.poll(arrayOf(poll), 5000) > 0) { "Android 目录挂载响应超时" }
        it.input.read() == 'K'.code
    }

    private fun command(vm: Any, request: JSONObject): JSONObject {
        connect(vm, 4060).use { connection ->
            connection.output.write((request.toString() + "\n").toByteArray())
            connection.output.flush()
            val poll = StructPollfd().apply { fd = connection.descriptor.fileDescriptor; events = OsConstants.POLLIN.toShort() }
            val deadline = SystemClock.elapsedRealtime() + 15000
            val reply = java.io.ByteArrayOutputStream()
            val bytes = ByteArray(65536)
            while (reply.size() < 8 * 1024 * 1024) {
                val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0).toInt()
                check(Os.poll(arrayOf(poll), remaining) > 0) { "图形服务响应超时" }
                val count = connection.input.read(bytes)
                check(count > 0) { "图形会话连接已关闭" }
                reply.write(bytes, 0, count)
                if (bytes[count - 1] == 10.toByte()) {
                    val result = JSONObject(reply.toString("UTF-8"))
                    check(result.optBoolean("ok")) { result.optString("error", "图形请求失败") }
                    return result
                }
            }
            error("图形服务响应过大")
        }
    }

    fun applications(vm: Any, display: JSONObject): List<LinuxApplication> {
        val entries = command(vm, display.put("action", "applications")).getJSONArray("applications")
        return List(entries.length()) { index ->
            val item = entries.getJSONObject(index)
            LinuxApplication(item.getString("id"), item.getString("title"), item.optString("description"),
                if (item.isNull("icon")) null else android.util.Base64.decode(item.getString("icon"), android.util.Base64.DEFAULT))
        }
    }

    fun launch(vm: Any, id: String, display: JSONObject, reuseExisting: Boolean, newWindow: Boolean): Long? {
        val reply = command(vm, display.put("action", "launch").put("app", id)
            .put("reuse", reuseExisting).put("newWindow", newWindow))
        return reply.optLong("window").takeIf { it != 0L }
    }

    fun openSharedFile(vm: Any, name: String, display: JSONObject) {
        command(vm, display.put("action", "open-shared-file").put("name", name))
    }

    fun exchangeClipboard(vm: Any, text: String?): String? {
        require(text == null || text.toByteArray().size <= 256 * 1024)
        val request = JSONObject().put("action", "clipboard")
        if (text != null) request.put("text", text)
        val reply = command(vm, request)
        return if (reply.isNull("text")) null else reply.getString("text")
    }

    fun openCapture(vm: Any, source: CaptureSource): RuntimeConnection =
        mediaConnection(vm, if (source == CaptureSource.MICROPHONE) 'M' else 'C')

    fun openPlayback(vm: Any): RuntimeConnection = mediaConnection(vm, 'P')

    private fun mediaConnection(vm: Any, type: Char): RuntimeConnection = connect(vm, 4062).also {
        try {
            it.output.write(type.code)
            it.output.flush()
        } catch (e: Exception) {
            it.close()
            throw e
        }
    }

    fun notifications(vm: Any, events: Boolean, music: Boolean): LinuxNotificationState {
        val result = command(vm, JSONObject().put("action", "notifications").put("enabled", events).put("music", music))
        val entries = result.getJSONArray("events")
        val notices = List(entries.length()) { index ->
            val event = entries.getJSONObject(index)
            val buttons = event.optJSONArray("actions")
            val actions = List(buttons?.length() ?: 0) { position ->
                val button = checkNotNull(buttons).getJSONObject(position)
                LinuxNotificationAction(button.getString("key"), button.getString("label"))
            }
            LinuxNotification(event.getInt("id"), event.optString("app"), event.optString("title"),
                event.optString("body"), event.optBoolean("close"), event.optString("desktop").ifBlank { null }, actions,
                event.optInt("urgency", 1), event.optInt("progress", -1), event.optLong("timeout", -1))
        }
        val player = result.optJSONObject("player")?.let {
            LinuxPlayer(it.getString("name"), it.getString("app"), it.optString("desktop").ifBlank { null },
                it.optString("title"), it.optString("artist"), it.optString("album"), it.optBoolean("playing"),
                it.optBoolean("play"), it.optBoolean("pause"), it.optBoolean("previous"), it.optBoolean("next"),
                it.optLong("position_us", -1).let { micros -> if (micros < 0) -1 else micros / 1000 },
                it.optLong("duration_us", -1).let { micros -> if (micros < 0) -1 else micros / 1000 },
                it.optString("artwork").ifBlank { null },
                it.optString("track").takeIf { id -> id.isNotBlank() && id != "/org/mpris/MediaPlayer2/TrackList/NoTrack" },
                it.optBoolean("seek"))
        }
        return LinuxNotificationState(notices, player)
    }

    fun controlMedia(vm: Any, player: String, action: LinuxMediaCommand) {
        command(vm, JSONObject().put("action", "media-control").put("player", player).put("command", action.method))
    }

    fun mediaArtwork(vm: Any, uri: String): ByteArray? {
        val response = command(vm, JSONObject().put("action", "media-artwork").put("uri", uri))
        return if (response.isNull("artwork")) null else Base64.decode(response.getString("artwork"), Base64.DEFAULT)
    }

    fun seekMedia(vm: Any, player: String, trackId: String, positionMillis: Long) {
        command(vm, JSONObject().put("action", "media-seek").put("player", player)
            .put("track", trackId).put("position_us", positionMillis * 1000))
    }

    fun invokeNotificationAction(vm: Any, id: Int, key: String): Boolean =
        command(vm, JSONObject().put("action", "notification-action").put("id", id).put("key", key))
            .getBoolean("handled")

    fun windows(vm: Any): List<dev.alr.runtime.LinuxWindow> {
        val entries = command(vm, JSONObject().put("action", "windows")).getJSONArray("windows")
        return List(entries.length()) { index ->
            val item = entries.getJSONObject(index)
            dev.alr.runtime.LinuxWindow(item.getLong("id"), item.getString("title"), item.getInt("width"), item.getInt("height"),
                if (item.isNull("parentId")) null else item.getLong("parentId"), item.optBoolean("popup"),
                if (item.isNull("appId")) null else item.getString("appId"),
                item.getInt("x"), item.getInt("y"), item.optBoolean("modal"),
                item.optBoolean("dialog"), item.optInt("pid"),
                if (item.isNull("desktopId")) null else item.getString("desktopId"))
        }
    }

    fun open(vm: Any, id: Long): RuntimeConnection = connect(vm, 4061).also {
        it.output.write((JSONObject().put("window", id).toString() + "\n").toByteArray())
        it.output.flush()
    }

    fun close(vm: Any, id: Long) {
        command(vm, JSONObject().put("action", "close").put("window", id))
    }
}
