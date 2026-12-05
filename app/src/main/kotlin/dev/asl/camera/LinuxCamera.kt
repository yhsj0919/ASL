package dev.asl.camera

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.*
import java.io.IOException
import java.io.File
import java.io.ByteArrayOutputStream
import android.graphics.Bitmap

internal object LinuxCamera {
    private val clients = mutableMapOf<Activity, ServiceConnection>()
    private var bound = false
    private val main = Handler(Looper.getMainLooper())
    private var capture: Capture? = null
    private var retry: Runnable? = null

    private fun prefs(context: Context) = context.getSharedPreferences("camera", Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false) &&
        context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    fun front(context: Context) = prefs(context).getBoolean("front", true)

    fun configure(context: Context, enabled: Boolean, front: Boolean) {
        prefs(context).edit().putBoolean("enabled", enabled).putBoolean("front", front).apply()
        refresh(context)
    }

    fun enter(activity: Activity) {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        if (activity.bindService(Intent(activity, CameraSessionService::class.java), connection, Context.BIND_AUTO_CREATE))
            clients[activity] = connection
    }

    fun leave(activity: Activity) {
        clients.remove(activity)?.let(activity::unbindService)
    }

    fun session(context: Context, active: Boolean) {
        bound = active
        refresh(context)
    }

    private fun refresh(context: Context) {
        retry?.let(main::removeCallbacks)
        retry = null
        val wanted = bound && enabled(context)
        val front = front(context)
        if (wanted && capture != null) {
            capture?.switchTo(front)
            return
        }
        capture?.close()
        capture = null
        if (wanted) {
            try {
                val next = Capture(context.applicationContext, front)
                capture = next
                next.publish()
            } catch (error: CameraAccessException) {
                capture?.close()
                Log.w("ASL", "Camera unavailable", error)
            } catch (error: IOException) {
                capture?.close()
                // Linux windows run in separate Android processes. The previous
                // activity can still own the socket until its onStop runs.
                if (error.message?.contains("Address already in use", ignoreCase = true) == true ||
                    error.message?.contains("EADDRINUSE") == true) {
                    retry = Runnable { refresh(context.applicationContext) }.also {
                        main.postDelayed(it, 250)
                    }
                } else {
                    Log.w("ASL", "Camera socket unavailable", error)
                }
            } catch (error: SecurityException) {
                capture?.close()
                Log.w("ASL", "Camera permission unavailable", error)
            }
        }
    }

    private class Capture(private val context: Context, var front: Boolean) {
        private val manager = context.getSystemService(CameraManager::class.java)
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        private val socket = LocalServerSocket("${context.packageName}-camera")
        private var publisher: Process? = null
        private var reader: ImageReader? = null
        private var device: CameraDevice? = null
        private var closed = false
        @Volatile private var frame: ByteArray? = null

        private var demandJob: Job? = null
        private val demand = File(context.filesDir, "ubuntu/run/asl-camera/capture-demand")
        private val standby = ByteArrayOutputStream().use { output ->
            val image = Bitmap.createBitmap(640, 480, Bitmap.Config.RGB_565)
            try {
                image.compress(Bitmap.CompressFormat.JPEG, 60, output)
                output.toByteArray()
            } finally {
                image.recycle()
            }
        }

        fun publish() {
            demand.delete()
            scope.launch {
                try {
                    while (isActive) {
                        val client = socket.accept()
                        client.use { stream(it) }
                    }
                } catch (error: IOException) {
                    if (isActive) Log.w("ASL", "Camera stream closed", error)
                }
            }
            publisher = dev.asl.runtime.UbuntuRuntime(context).startCameraPublisher()
            demandJob = scope.launch(Dispatchers.Main.immediate) {
                while (isActive && enabled(context)) {
                    if (publisher?.isAlive != true) {
                        close()
                        break
                    }
                    if (demand.isFile && reader == null) {
                        try {
                            open()
                        } catch (error: CameraAccessException) {
                            stopDevice()
                            Log.w("ASL", "Camera unavailable", error)
                        } catch (error: SecurityException) {
                            stopDevice()
                            break
                        }
                    } else if (!demand.isFile && reader != null) {
                        stopDevice()
                    }
                    delay(200)
                }
            }
        }

        fun switchTo(next: Boolean) {
            if (next == front) return
            front = next
            stopDevice()
        }

        @android.annotation.SuppressLint("MissingPermission")
        private fun open() {
            val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            val id = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
            } ?: run { close(); return }
            val sizes = manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG)
            val size = sizes?.minByOrNull { kotlin.math.abs(it.width * it.height - 640 * 480) }
                ?: run { close(); return }
            val images = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2)
            reader = images
            images.setOnImageAvailableListener({ source ->
                if (source !== reader) return@setOnImageAvailableListener
                source.acquireLatestImage()?.use { image ->
                    val bytes = image.planes[0].buffer
                    frame = ByteArray(bytes.remaining()).also { bytes.get(it) }
                }
            }, main)
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed || reader !== images) { camera.close(); return }
                    device = camera
                    try {
                        start(camera, images)
                    } catch (error: CameraAccessException) {
                        Log.w("ASL", "Camera session unavailable", error)
                        stopDevice()
                    }
                }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); if (reader === images) stopDevice() }
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); if (reader === images) stopDevice() }
            }, main)
        }

        @Volatile private var client: LocalSocket? = null

        private suspend fun stream(connection: LocalSocket) {
            if (connection.peerCredentials.uid != android.os.Process.myUid()) return
            client = connection
            try {
                val output = connection.outputStream
                while (currentCoroutineContext().isActive) {
                    output.write(frame ?: standby)
                    delay(100)
                }
            } catch (_: IOException) {
                // A Linux reader can close the stream at any time.
            } finally {
                client = null
            }
        }

        @Suppress("DEPRECATION")
        private fun start(camera: CameraDevice, images: ImageReader) {
            camera.createCaptureSession(listOf(images.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (closed || reader !== images) { session.close(); return }
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                        request.addTarget(images.surface)
                        session.setRepeatingRequest(request.build(), null, main)
                    } catch (error: CameraAccessException) {
                        Log.w("ASL", "Camera capture unavailable", error)
                        stopDevice()
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) { if (reader === images) stopDevice() }
            }, main)
        }

        private fun stopDevice() {
            val camera = device
            val images = reader
            device = null
            reader = null
            frame = null
            camera?.close()
            images?.close()
        }

        fun close() {
            if (closed) return
            closed = true
            if (capture === this) capture = null
            publisher?.destroy()
            scope.cancel()
            socket.close()
            client?.close()
            demand.delete()
            stopDevice()
        }
    }
}


class CameraSessionService : Service() {
    override fun onBind(intent: Intent): IBinder {
        LinuxCamera.session(this, true)
        return Binder()
    }

    override fun onDestroy() {
        LinuxCamera.session(this, false)
        super.onDestroy()
    }
}
