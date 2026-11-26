package dev.alr.avf

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import dev.alr.runtime.GuestStorage

internal object GuestStorageClient {
    fun read(vm: Any): GuestStorage {
        val descriptor = AvfApi.call(vm, "connectVsock", Long::class.javaPrimitiveType!! to 4050L) as ParcelFileDescriptor
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            // Android permits polling the descriptor but may deny SO_RCVTIMEO on vsock.
            val poll = StructPollfd().apply { fd = descriptor.fileDescriptor; events = OsConstants.POLLIN.toShort() }
            val deadline = SystemClock.elapsedRealtime() + 1500
            val reply = StringBuilder()
            val buffer = ByteArray(96)
            while ('\n' !in reply && reply.length < buffer.size) {
                val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0).toInt()
                check(Os.poll(arrayOf(poll), remaining) > 0) { "读取 Guest 存储状态超时" }
                val count = input.read(buffer, 0, buffer.size - reply.length)
                if (count < 0) break
                reply.append(String(buffer, 0, count, Charsets.US_ASCII))
            }
            val fields = reply.toString().trim().split(' ')
            check(fields.size == 3 && fields[0] == "ALR_STATS_1") { "Guest 存储状态响应不完整" }
            GuestStorage(fields[1].toLong(), fields[2].toLong())
        }
    }
}
