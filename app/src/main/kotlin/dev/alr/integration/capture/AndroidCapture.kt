package dev.alr.integration.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaRecorder
import dev.alr.runtime.RuntimeConnection
import java.io.DataOutputStream
import android.os.Handler
import android.os.HandlerThread
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.Channel

object AndroidCapture {
    @SuppressLint("MissingPermission")
    suspend fun microphone(connection: RuntimeConnection) {
        val minimum = AudioRecord.getMinBufferSize(48000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "设备不支持麦克风采集格式" }
        val record = AudioRecord(MediaRecorder.AudioSource.MIC, 48000, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 8192))
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "无法初始化麦克风" }
            record.startRecording()
            val buffer = ByteArray(4096)
            while (currentCoroutineContext().isActive) {
                val count = record.read(buffer, 0, buffer.size)
                if (count < 0) error("麦克风读取失败 ($count)")
                if (count > 0) connection.output.write(buffer, 0, count)
            }
        } finally {
            record.release()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun camera(context: Context, connection: RuntimeConnection, front: Boolean) {
        val manager = context.getSystemService(CameraManager::class.java)
        val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val camera = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
        } ?: error("设备没有所选摄像头")
        val sizes = manager.getCameraCharacteristics(camera).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.JPEG).orEmpty()
        val size = sizes.minByOrNull { kotlin.math.abs(it.width - 640) + kotlin.math.abs(it.height - 480) }
            ?: error("设备不支持 JPEG 采集")
        val frames = Channel<ByteArray>(Channel.CONFLATED)
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2)
        val imageThread = HandlerThread("ALR camera frames").apply { start() }
        val lock = Any()
        var device: CameraDevice? = null
        var closed = false
        var lastFrame = 0L
        try {
            reader.setOnImageAvailableListener({
                it.acquireLatestImage()?.use { image ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastFrame >= 200) {
                        lastFrame = now
                        val buffer = image.planes[0].buffer
                        frames.trySend(ByteArray(buffer.remaining()).also { bytes -> buffer.get(bytes) })
                    }
                }
            }, Handler(imageThread.looper))
            manager.openCamera(camera, context.mainExecutor, object : CameraDevice.StateCallback() {
                override fun onOpened(opened: CameraDevice) {
                    synchronized(lock) {
                        if (closed) { opened.close(); return }
                        device = opened
                        try {
                            opened.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                                listOf(OutputConfiguration(reader.surface)), context.mainExecutor, object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        try {
                                            val request = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                            request.addTarget(reader.surface)
                                            session.setRepeatingRequest(request.build(), null, null)
                                        } catch (error: Exception) { frames.close(error) }
                                    }
                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                        frames.close(IllegalStateException("摄像头预览配置失败"))
                                    }
                                }))
                        } catch (error: Exception) { frames.close(error) }
                    }
                }
                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    frames.close(IllegalStateException("摄像头已断开"))
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    frames.close(IllegalStateException("摄像头启动失败 ($error)"))
                }
            })
            val stream = DataOutputStream(connection.output)
            for (frame in frames) {
                stream.writeInt(frame.size)
                stream.write(frame)
                stream.flush()
            }
        } finally {
            synchronized(lock) {
                closed = true
                device?.close()
                reader.close()
            }
            imageThread.quitSafely()
            frames.cancel()
        }
    }
}

