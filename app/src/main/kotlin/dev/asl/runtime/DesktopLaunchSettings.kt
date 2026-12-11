package dev.asl.runtime

import android.content.Context
import android.system.Os
import dev.asl.window.ApplicationLauncher
import java.io.File
import java.util.concurrent.Executors

internal object DesktopLaunchSettings {
    private val updates = Executors.newSingleThreadExecutor()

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
                val configured = ApplicationLauncher.commandFor(
                    context, app, withDefaultSandboxCompatibility(command), arguments = options,
                )
                val result = if (software) listOf(
                    "/usr/bin/env", "-u", "GALLIUM_DRIVER", "-u", "MESA_LOADER_DRIVER_OVERRIDE",
                    "-u", "ASL_MALIBRIDGE_WSI_SYNC", "LIBGL_ALWAYS_SOFTWARE=1",
                    "VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json",
                ) + configured else configured
                if (result == command) line else "Exec=" + result.joinToString(" ", transform = ::desktopArgument)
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