package dev.alr.integration.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.alr.runtime.CaptureSource
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.RuntimeConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class DeviceIntegration(private val context: Context, private val runtime: RuntimeBackend,
    private val scope: CoroutineScope) {
    private class Capture {
        var job: Job? = null
        var connection: RuntimeConnection? = null
    }
    private val captures = mutableMapOf<CaptureSource, Capture>()
    private val preferences = context.getSharedPreferences("integrations", Context.MODE_PRIVATE)
    var frontCamera by mutableStateOf(preferences.getBoolean("frontCamera", true))
        private set
    var active by mutableStateOf(emptySet<CaptureSource>())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun allowed(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun selectFrontCamera(front: Boolean) {
        frontCamera = front
        preferences.edit().putBoolean("frontCamera", front).apply()
    }

    fun start(source: CaptureSource) {
        if (source in captures) return
        val permission = if (source == CaptureSource.MICROPHONE) Manifest.permission.RECORD_AUDIO else Manifest.permission.CAMERA
        if (!allowed(permission)) return
        val capture = Capture()
        val front = frontCamera
        captures[source] = capture
        active = captures.keys.toSet()
        error = null
        capture.job = scope.launch {
            try {
                withContext(NonCancellable) { runtime.openCapture(source) }.use { connection ->
                    if (!isActive) return@use
                    capture.connection = connection
                    withContext(Dispatchers.IO) {
                        when (source) {
                            CaptureSource.MICROPHONE -> AndroidCapture.microphone(connection)
                            CaptureSource.CAMERA -> AndroidCapture.camera(context, connection, front)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (captures[source] === capture) error = failure.message ?: "设备采集失败"
            } finally {
                if (captures[source] === capture) {
                    captures.remove(source)
                    active = captures.keys.toSet()
                }
            }
        }
    }

    fun stop(source: CaptureSource) {
        val capture = captures.remove(source) ?: return
        active = captures.keys.toSet()
        capture.job?.cancel()
        capture.connection?.close()
    }

    fun stopCapture() = captures.keys.toList().forEach(::stop)

}
