package dev.alr.integration.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.RuntimeConnection
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LinuxAudioOutput(context: Context, private val runtime: RuntimeBackend,
    private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("integrations", Context.MODE_PRIVATE)
    private val setting = MutableStateFlow(preferences.getBoolean("audioOutput", false))
    val enabled = setting.asStateFlow()
    private val failure = MutableStateFlow<String?>(null)
    val error = failure.asStateFlow()
    private var job: Job? = null
    private var connection: RuntimeConnection? = null

    init {
        scope.launch {
            combine(setting, runtime.session) { enabled, session ->
                enabled && session.phase == SessionPhase.READY && session.graphicsReady
            }.distinctUntilChanged().collect { active ->
                if (active) start() else stop()
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean("audioOutput", enabled).apply()
        setting.value = enabled
    }

    private fun start() {
        failure.value = null
        job = scope.launch {
            try {
                withContext(NonCancellable) { runtime.openPlayback() }.use { stream ->
                    if (!isActive) return@use
                    connection = stream
                    withContext(Dispatchers.IO) { play(stream) }
                }
                if (isActive) failure.value = "Linux 音频输出已断开"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isActive) failure.value = error.message ?: "无法连接 Linux 音频输出"
            } finally {
                if (isActive) connection = null
            }
        }
    }

    private fun stop() {
        job?.cancel()
        connection?.close()
        job = null
        connection = null
        failure.value = null
    }

    private suspend fun play(connection: RuntimeConnection) {
        check(connection.input.read() == 'K'.code) { "Debian 音频输出未就绪" }
        val sampleRate = 48_000
        val channelMask = AudioFormat.CHANNEL_OUT_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
        check(minimum > 0) { "Android 不支持此播放格式" }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(channelMask)
                .setEncoding(encoding).build())
            .setBufferSizeInBytes(maxOf(minimum, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        try {
            track.play()
            val buffer = ByteArray(4096)
            var pending = 0
            while (currentCoroutineContext().isActive) {
                val read = connection.input.read(buffer, pending, buffer.size - pending)
                if (read < 0) break
                val size = pending + read
                val aligned = size - size % 4
                var written = 0
                while (written < aligned) {
                    val count = track.write(buffer, written, aligned - written)
                    check(count > 0) { "Android 音频播放失败 ($count)" }
                    written += count
                }
                pending = size - aligned
                buffer.copyInto(buffer, 0, aligned, size)
            }
        } finally {
            track.release()
        }
    }
}
