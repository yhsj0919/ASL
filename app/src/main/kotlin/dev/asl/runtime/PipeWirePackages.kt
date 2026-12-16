package dev.asl.runtime

import android.content.res.AssetManager
import java.io.File

internal data class DesktopPackageState(val version: String, val status: String)

internal fun desktopPackageVersions(system: File, packageNames: Set<String>): Map<String, DesktopPackageState> {
    val status = File(system, "var/lib/dpkg/status")
    if (!status.isFile) return emptyMap()
    val versions = mutableMapOf<String, DesktopPackageState>()
    status.useLines { lines ->
        var name = ""
        var version = ""
        var packageStatus = ""
        fun finish() {
            if (name in packageNames && packageStatus.isNotEmpty() &&
                !packageStatus.endsWith("not-installed") && !packageStatus.endsWith("config-files")) {
                versions[name] = DesktopPackageState(version, packageStatus)
            }
            name = ""
            version = ""
            packageStatus = ""
        }
        for (line in lines) {
            when {
                line.isEmpty() -> finish()
                line.startsWith("Package: ") -> name = line.substringAfter("Package: ")
                line.startsWith("Version: ") -> version = line.substringAfter("Version: ")
                line.startsWith("Status: ") -> packageStatus = line.substringAfter("Status: ")
            }
        }
        finish()
    }
    return versions
}

internal class PipeWirePackages(private val assets: AssetManager) {
    private val version = "1.6.12-0ubuntu1+asl1"
    private val names = setOf(
        "pipewire", "pipewire-bin", "pipewire-pulse", "libpipewire-0.3-0t64",
        "libpipewire-0.3-modules", "libspa-0.2-modules", "gstreamer1.0-pipewire",
    )

    // Only upgrade the Ubuntu suite we tested. Leave newer distributions and manual holds alone.
    fun needsUpgrade(system: File): Boolean {
        val installed = desktopPackageVersions(system, names)
        return installed.values.all {
            (it.version.startsWith("1.6.2-1ubuntu1") || it.version == version) &&
                (!it.status.startsWith("hold ") || it.version == version)
        } && (installed.size != names.size || installed.values.any {
            it.version != version || !it.status.endsWith(" ok installed")
        })
    }

    fun <T> withPackages(system: File, install: (List<String>) -> T): T {
        if (!needsUpgrade(system)) return install(emptyList())
        val directory = File(system, "var/cache/asl-pipewire").apply { mkdirs() }
        val files = names.map { File(directory, "${it}_${version}_arm64.deb") }
        try {
            for (file in files) {
                assets.open("runtime/pipewire/${file.name}").use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
            val result = install(files.map { "/var/cache/asl-pipewire/${it.name}" })
            val installed = desktopPackageVersions(system, names)
            check(installed.keys == names && installed.values.all {
                it.version == version && it.status.endsWith(" ok installed")
            }) { "PipeWire 配套库版本校验失败" }
            return result
        } finally {
            files.forEach { it.delete() }
            directory.delete()
        }
    }
}
