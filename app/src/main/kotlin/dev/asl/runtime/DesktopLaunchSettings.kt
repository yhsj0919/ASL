package dev.asl.runtime

import android.content.Context
import android.os.FileObserver
import android.system.Os
import dev.asl.window.ApplicationLauncher
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal object DesktopLaunchSettings {
    private val updates = Executors.newSingleThreadScheduledExecutor()
    private var packageStatus: FileObserver? = null
    private var pendingRefresh: ScheduledFuture<*>? = null

    @Synchronized
    fun watchPackages(context: Context, runtime: UbuntuRuntime) {
        if (packageStatus != null) return
        val directory = File(context.filesDir, "ubuntu/var/lib/dpkg")
        if (!directory.isDirectory) return
        packageStatus = object : FileObserver(directory, FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == "status") scheduleRefresh(runtime)
            }
        }.also { it.startWatching() }
        scheduleRefresh(runtime)
    }

    @Synchronized
    private fun scheduleRefresh(runtime: UbuntuRuntime) {
        pendingRefresh?.cancel(false)
        pendingRefresh = updates.schedule({ refresh(runtime) }, 500, TimeUnit.MILLISECONDS)
    }

    fun settingsChanged(context: Context) {
        val app = context.applicationContext
        updates.execute { refresh(UbuntuRuntime(app)) }
    }

    fun refresh(runtime: UbuntuRuntime) {
        try {
            runtime.syncDesktopLaunchSettings()
        } catch (error: java.io.IOException) {
            android.util.Log.w("ASL", "Could not update KDE launch settings", error)
        } catch (error: android.system.ErrnoException) {
            android.util.Log.w("ASL", "Could not update KDE launch settings", error)
        }
    }

    @Synchronized
    fun sync(context: Context, root: File, applications: List<LinuxApplication>) {
        val directory = File(root, "opt/asl-desktop/share/applications")
        directory.mkdirs()
        val active = mutableSetOf<String>()
        val useDesktopClientDriver = File("/dev/mali0").exists()
        val videoCompatibility = dev.asl.codec.VideoCodecBridge.isEnabled(context)
        for (app in applications) {
            val source = File(root, app.desktopFile.removePrefix("/"))
            val options = splitLaunchArguments(ApplicationLauncher.launchArguments(context, app.id)).orEmpty()
                .map { it.replace("%", "%%") }
            val software = GraphicsBackend.usesSoftware(context, app.id)
            val original = source.readLines()
            val updated = original.map { line ->
                if (!line.startsWith("Exec=")) return@map line
                val command = splitLaunchArguments(line.substringAfter('='))?.takeIf { it.isNotEmpty() }
                    ?: return@map line
                val inputOptions = chromiumDesktopImeArguments(root, command, options)
                val launchCommand = ApplicationLauncher.commandFor(
                    context, app, command, arguments = inputOptions + options,
                )
                val configured = if (inputOptions.isEmpty()) launchCommand else
                    listOf("/usr/bin/env", "ACCESSIBILITY_ENABLED=1") + launchCommand
                val result = if (software) listOf(
                    "/usr/bin/env", "-u", "GALLIUM_DRIVER", "-u", "MESA_LOADER_DRIVER_OVERRIDE",
                    "-u", "ASL_MALIBRIDGE_WSI_SYNC", "LIBGL_ALWAYS_SOFTWARE=1",
                    "VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json",
                ) + configured else if (videoCompatibility) {
                    listOf("/bin/bash", "/opt/asl-x11/launch-va-carrier") + configured
                } else configured
                val launch = if (useDesktopClientDriver && !software) {
                    listOf("/bin/bash", "/opt/asl-x11/desktop-client") + result
                } else result
                if (launch == command) line else "Exec=" + launch.joinToString(" ", transform = ::desktopArgument)
            }
            if (updated == original) continue
            // Only files in this ASL-owned directory are generated or removed.
            active += app.id
            val output = File(directory, app.id)
            val lines = updated.map { if (it == "DBusActivatable=true") "DBusActivatable=false" else it }
            val content = lines.joinToString("\n", postfix = "\n")
            if (output.isFile && output.readText() == content) continue
            val pending = File.createTempFile(".desktop-launch-", ".tmp", directory)
            try {
                pending.writeText(content)
                Os.rename(pending.path, output.path)
            } finally {
                pending.delete()
            }
        }
        directory.listFiles()?.filter { it.extension == "desktop" && it.name !in active }?.forEach { it.delete() }
    }

    private val plainArgument = Regex("[a-zA-Z0-9_./:=+@,%-]+")

    private fun desktopArgument(value: String): String {
        if (plainArgument.matches(value)) return value
        val quoted = buildString {
            append('"')
            for (char in value) {
                if (char in charArrayOf('"', '`', '$', '\\')) append('\\')
                append(char)
            }
            append('"')
        }
        return quoted.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
    }
}