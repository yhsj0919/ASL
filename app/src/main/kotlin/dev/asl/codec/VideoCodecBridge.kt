package dev.asl.codec

import android.content.Context
import android.system.Os
import android.util.Log
import java.io.File
import java.io.IOException

internal class VideoCodecBridge private constructor(private val socket: File, private val libraries: File) {
    fun environment() = mapOf(
        "DD_VENC_SOCKET" to socket.path,
        "LIBVA_DRIVER_NAME" to "asl",
        "LIBVA_DRIVERS_PATH" to libraries.path,
        "ASL_VA_LIBRARIES" to libraries.path,
        "ASL_VA_EGL_VENDOR" to File(libraries, "egl.json").path,
    ) + HostVideoCodecs.vaProfileEnvironment()

    fun close() = release()

    companion object {
        private var active: VideoCodecBridge? = null
        private var users = 0

        @JvmStatic private external fun nativeStart(path: String): Boolean
        @JvmStatic private external fun nativeStop()

        private fun preference(context: Context) = File(context.filesDir, "video-codec-compatibility")
        fun isEnabled(context: Context) = preference(context).isFile

        fun setEnabled(context: Context, enabled: Boolean) {
            val flag = preference(context)
            if (enabled) flag.createNewFile() else flag.delete()
            dev.asl.runtime.DesktopLaunchSettings.settingsChanged(context)
        }

        @Synchronized
        fun acquire(context: Context): VideoCodecBridge? {
            if (!isEnabled(context) || !HostVideoCodecs.supportsAvcDecode()) return null
            active?.let { users++; return it }
            val libraries = File(context.filesDir, "ubuntu/opt/asl-codec").apply { mkdirs() }
            val updated = File(context.applicationInfo.sourceDir).lastModified()
            val socket = File(context.cacheDir, "asl-codec-${android.os.Process.myPid()}.sock")
            try {
                for (name in listOf("libva-wayland.so.2", "libva-drm.so.2", "libEGL_mesa.so.0.0.0", "asl_drv_video.so", "libasl-vvc-bridge.so", "libasl-va-carrier.so")) {
                    val target = File(libraries, name)
                    if (target.isFile && target.lastModified() >= updated) continue
                    val staged = File.createTempFile("codec-", ".tmp", libraries)
                    try {
                        context.assets.open("runtime/codec/$name").use { input ->
                            staged.outputStream().use { input.copyTo(it) }
                        }
                        Os.rename(staged.path, target.path)
                    } finally {
                        staged.delete()
                    }
                }
                val manifest = org.json.JSONObject()
                    .put("file_format_version", "1.0.0")
                    .put("ICD", org.json.JSONObject().put("library_path", File(libraries, "libEGL_mesa.so.0.0.0").path))
                File(libraries, "egl.json").writeText(manifest.toString())
                System.loadLibrary("aslcodec")
                if (!nativeStart(socket.path)) return null
                return VideoCodecBridge(socket, libraries).also { active = it; users = 1 }
            } catch (e: IOException) {
                Log.w("ASL", "Could not stage VA-API libraries", e)
            } catch (e: android.system.ErrnoException) {
                Log.w("ASL", "Could not stage VA-API libraries", e)
            } catch (e: UnsatisfiedLinkError) {
                Log.w("ASL", "Could not load MediaCodec bridge", e)
            }
            return null
        }

        @Synchronized
        private fun release() {
            if (--users != 0) return
            nativeStop()
            active?.socket?.delete()
            active = null
        }
    }
}
