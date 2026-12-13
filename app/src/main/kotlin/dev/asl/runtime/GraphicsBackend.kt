package dev.asl.runtime

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.UUID
import org.json.JSONObject

internal enum class GraphicsBackend(val label: String, val description: String) {
    AUTO("自动", "按 Manet、Venus、MaliBridge 顺序验证画面，失败时使用软件渲染"),
    MANET("Manet", "使用 Mali 开源 Vulkan 驱动"),
    VENUS("Venus", "通过 Venus 使用 Android Vulkan 驱动"),
    MALIBRIDGE("MaliBridge（实验）", "通过 ASL 内置桥接使用 Android Vulkan 驱动"),
    SOFTWARE("软件渲染", "使用 Mesa 软件渲染");

    companion object {
        private fun softwareMarker(context: Context, id: String): File =
            File(context.filesDir, "software-rendering-" + android.net.Uri.encode(id))

        fun usesSoftware(context: Context, id: String): Boolean =
            softwareMarker(context, id).isFile

        fun setSoftware(context: Context, id: String, enabled: Boolean) {
            val file = softwareMarker(context, id)
            if (enabled) file.createNewFile() else file.delete()
            DesktopLaunchSettings.settingsChanged(context)
        }

        fun read(context: Context, applicationId: String? = null): GraphicsBackend {
            if (applicationId != null && usesSoftware(context, applicationId)) return SOFTWARE
            val value = File(context.filesDir, "graphics-backend").takeIf { it.isFile }?.readText()?.trim()
            return entries.firstOrNull { it.name == value } ?: AUTO
        }
    }

    fun save(context: Context) {
        val destination = File(context.filesDir, "graphics-backend")
        val pending = File.createTempFile("graphics-", ".tmp", context.filesDir)
        try {
            pending.writeText(name)
            android.system.Os.rename(pending.path, destination.path)
        } finally {
            pending.delete()
        }
    }
}

internal class SessionGraphics(
    private val context: Context,
    private val runtime: File,
    private val backend: GraphicsBackend,
    private val desktopSession: Boolean = false,
) : AutoCloseable {
    private var venus: Process? = null
    private var maliBridge: Process? = null
    private val assets = File(context.filesDir, "ubuntu/opt/asl-gpu").apply { mkdirs() }
    private val apkUpdated = File(context.applicationInfo.sourceDir).lastModified()
    private val socketPrefix = "vk-${UUID.randomUUID().toString().take(8)}"
    private val venusSocket = File(context.cacheDir, "$socketPrefix-venus")
    private val bridgeSocket = File(context.cacheDir, "$socketPrefix-bridge")

    fun environment(): Map<String, String> = buildMap {
        put("ASL_GPU_MODE", backend.name)
        if (backend != GraphicsBackend.SOFTWARE) {
            val egl = stageAsset("libEGL_mesa.so.0.0.0")
            // The previous VA runtime staged its own EGL vendor in this directory.
            val legacyCodec = File(assets.parentFile, "asl-codec")
            for (name in listOf("egl.json", egl.name)) {
                val obsolete = File(legacyCodec, name)
                if (obsolete.exists() && !obsolete.delete()) {
                    android.util.Log.w("ASL", "Could not remove obsolete EGL runtime file: ${obsolete.name}")
                }
            }
            stageAsset("libgallium-26.3.1.so")
            // GLVND resolves GLX separately from EGL. Use the same Mesa build for both.
            stageAsset("libGLX_mesa.so.0")
            val vendor = File(runtime, "egl.json")
            writeManifest(vendor, egl.path, null)
            put("ASL_EGL_VENDOR", vendor.path)
            put("ASL_MESA_LIBRARIES", assets.path)
            if (desktopSession) {
                stageAsset("libgbm.so.1")
                stageAsset("dri_gbm.so")
            }
        }
        if (backend == GraphicsBackend.AUTO || backend == GraphicsBackend.MANET) {
            put("ASL_MANET_ICD", stage("manet", "1.1.274"))
            if (desktopSession && File("/dev/mali0").exists()) {
                put("ASL_PANVK_G2_ICD", stage("panvk_g2", "1.4.0"))
            }
        }
        if (backend == GraphicsBackend.MALIBRIDGE || backend == GraphicsBackend.AUTO ||
            containsKey("ASL_PANVK_G2_ICD")) {
            val native = context.applicationInfo.nativeLibraryDir
            try {
                val icd = stage("droidbridge", "1.4.341")
                val gallium = stageAsset("malibridge/libgallium-26.3.1.so")
                maliBridge = ProcessBuilder("$native/libvkbridge_server.so", "--socket", bridgeSocket.path)
                    .directory(context.cacheDir).redirectErrorStream(true)
                    .redirectOutput(File(runtime, "malibridge.log"))
                    .also { process ->
                        if (desktopSession) {
                            // KDE's nested EGL path can import an AFBC export as LINEAR.
                            // Negotiate the bridge's linear-only modifiers for this desktop session.
                            process.environment()["VKBRIDGE_SERVER_HIDE_EXTS"] = "VK_EXT_image_drm_format_modifier"
                        }
                    }
                    .start()
                put("ASL_MALIBRIDGE_ICD", icd)
                put("ASL_MALIBRIDGE_MESA_LIBRARIES", gallium.parentFile!!.path)
                put("VKBRIDGE_SOCKET", bridgeSocket.path)
            } catch (e: IOException) {
                android.util.Log.w("ASL", "MaliBridge unavailable", e)
                maliBridge?.destroy()
                bridgeSocket.delete()
            }
        }
        if (backend == GraphicsBackend.AUTO || backend == GraphicsBackend.VENUS) {
            val native = context.applicationInfo.nativeLibraryDir
            try {
                venus = ProcessBuilder("$native/libvirgl_test_server.so", "--venus", "--no-virgl", "--socket-path", venusSocket.path)
                    .directory(context.cacheDir).redirectErrorStream(true)
                    .redirectOutput(File(runtime, "venus.log"))
                    .also {
                        it.environment()["LD_LIBRARY_PATH"] = native
                        it.environment()["RENDER_SERVER_EXEC_PATH"] = "$native/libvirgl_render_server.so"
                        it.environment()["TMPDIR"] = context.cacheDir.path
                    }.start()
                put("ASL_VENUS_ICD", stage("virtio", "1.4.354"))
                put("VTEST_SOCKET_NAME", venusSocket.path)
            } catch (e: IOException) {
                android.util.Log.w("ASL", "Venus unavailable", e)
                venus?.destroy()
                venusSocket.delete()
            }
        }
    }

    private fun stage(name: String, version: String): String {
        val lib = stageAsset("libvulkan_$name.so")
        val manifest = File(runtime, "$name.json")
        writeManifest(manifest, lib.path, version)
        return manifest.path
    }

    private fun stageAsset(name: String): File {
        val dest = File(assets, name)
        if (dest.isFile && dest.lastModified() >= apkUpdated) return dest
        val directory = checkNotNull(dest.parentFile).apply { mkdirs() }
        val temporary = File.createTempFile("gpu-", ".tmp", directory)
        try {
            context.assets.open("runtime/gpu/$name").use { input ->
                temporary.outputStream().use { input.copyTo(it) }
            }
            android.system.Os.rename(temporary.path, dest.path)
            return dest
        } finally {
            temporary.delete()
        }
    }

    private fun writeManifest(file: File, path: String, version: String?) {
        val icd = JSONObject().put("library_path", path)
        if (version != null) icd.put("api_version", version)
        file.writeText(JSONObject().put("file_format_version", "1.0.0").put("ICD", icd).toString())
    }

    override fun close() {
        venus?.destroy()
        venus = null
        maliBridge?.destroy()
        maliBridge = null
        venusSocket.delete()
        bridgeSocket.delete()
    }
}
