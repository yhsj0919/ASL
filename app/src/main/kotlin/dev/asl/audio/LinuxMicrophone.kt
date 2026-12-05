package dev.asl.audio

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import dev.asl.runtime.UbuntuRuntime
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal object LinuxMicrophone {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val visible = mutableSetOf<Activity>()
    private var monitor: Job? = null

    private fun settings(context: Context) =
        context.getSharedPreferences("microphone", Context.MODE_PRIVATE)

    fun enabled(context: Context) = settings(context).getBoolean("enabled", false) &&
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun pipe(context: Context) = File(context.filesDir, "ubuntu/run/asl-audio/microphone")

    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("enabled", enabled).apply()
        LinuxAudioOutput.applySettings(context)
        refresh(context)
    }

    fun enter(activity: Activity) {
        visible.add(activity)
        refresh(activity)
    }

    fun leave(activity: Activity) {
        visible.remove(activity)
        refresh(activity)
    }

    private fun refresh(context: Context) {
        if (visible.isEmpty() || !enabled(context)) {
            monitor?.cancel()
            monitor = null
        } else if (monitor?.isActive != true) {
            val app = context.applicationContext
            monitor = scope.launch { observeDemand(app) }
        }
    }

    private suspend fun observeDemand(context: Context) = coroutineScope {
        val runtime = UbuntuRuntime(context)
        var capture: Job? = null
        try {
            while (isActive && enabled(context)) {
                val demand = sourceRunning(runtime)
                if (demand && capture?.isActive != true) {
                    capture = launch(Dispatchers.IO) { withCaptureLock(context) { record(context) } }
                } else if (!demand) {
                    capture?.cancelAndJoin()
                    capture = null
                }
                delay(if (demand) 350 else 900)
            }
        } finally {
            capture?.cancel()
        }
    }

    private fun sourceRunning(runtime: UbuntuRuntime): Boolean {
        val client = try {
            runtime.startPulseClient("list", "short", "sources")
        } catch (error: IOException) {
            Log.w("ASL", "Could not query the microphone source", error)
            return false
        }
        return try {
            if (!client.waitFor(600, TimeUnit.MILLISECONDS) || client.exitValue() != 0) return false
            client.inputStream.bufferedReader().useLines { lines ->
                lines.any {
                    val fields = it.split('\t')
                    fields.getOrNull(1) == "asl_microphone" && fields.last() == "RUNNING"
                }
            }
        } finally {
            if (client.isAlive) client.destroyForcibly()
            client.inputStream.close()
        }
    }

    private suspend fun withCaptureLock(context: Context, block: suspend () -> Unit) {
        // The launcher and independent windows can run in separate Android processes.
        RandomAccessFile(File(context.filesDir, "microphone-capture.lock"), "rw").use { file ->
            val lock = try {
                file.channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            }
            lock?.use { block() }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun record(context: Context) {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(48000, channel, format)
        if (minimum <= 0) return
        val buffer = ByteArray(1920)
        while (currentCoroutineContext().isActive && enabled(context)) {
            val fd = try {
                Os.open(pipe(context).path, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK, 0)
            } catch (error: ErrnoException) {
                if (error.errno != OsConstants.ENOENT && error.errno != OsConstants.ENXIO) {
                    Log.w("ASL", "Could not open microphone pipe", error)
                    return
                }
                delay(250)
                continue
            }
            try {
                val input = AudioRecord(MediaRecorder.AudioSource.MIC, 48000, channel, format,
                    maxOf(minimum, buffer.size * 2))
                try {
                    input.startRecording()
                    while (currentCoroutineContext().isActive && enabled(context)) {
                        val size = input.read(buffer, 0, buffer.size)
                        if (size <= 0) break
                        try {
                            Os.write(fd, buffer, 0, size)
                        } catch (error: ErrnoException) {
                            if (error.errno != OsConstants.EAGAIN) throw error
                        }
                    }
                } finally {
                    input.release()
                }
            } catch (error: ErrnoException) {
                if (error.errno != OsConstants.EPIPE) Log.w("ASL", "Microphone pipe closed", error)
            } catch (error: IllegalStateException) {
                Log.w("ASL", "Could not record from microphone", error)
            } catch (error: SecurityException) {
                return
            } finally {
                Os.close(fd)
            }
            delay(250)
        }
    }
}
