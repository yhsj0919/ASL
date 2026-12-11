package dev.asl.runtime

import android.content.res.AssetManager
import java.io.File

internal object XwaylandPackage {
    private const val asset = "runtime/xwayland/xwayland_24.1.15-0ubuntu0+droiddeck1+asl1_arm64.deb"
    private const val version = "2:24.1.15-0ubuntu0+droiddeck1+asl1"

    fun install(assets: AssetManager, system: File, run: (List<String>) -> Pair<Int, String>) {
        val query = listOf("/usr/bin/dpkg-query", "-W", "-f=${'$'}{db:Status-Status} ${'$'}{Version}", "xwayland")
        fun installed() = run(query).let { (code, output) ->
            code == 0 && output.trim() == "installed $version" && File(system, "usr/bin/Xwayland").canExecute()
        }

        if (!installed()) {
            val directory = File(system, "var/cache/asl-xwayland").apply { mkdirs() }
            val archive = File.createTempFile("xwayland-", ".deb", directory)
            try {
                assets.open(asset).use { input -> archive.outputStream().use { input.copyTo(it) } }
                val (code, output) = run(listOf("/usr/bin/dpkg", "-i", "/var/cache/asl-xwayland/${archive.name}"))
                check(code == 0 && installed()) { "Xwayland 更新失败\n$output" }
            } finally {
                archive.delete()
            }
        }
        val (code, output) = run(listOf("/usr/bin/apt-mark", "hold", "xwayland"))
        check(code == 0) { "Xwayland 版本锁定失败\n$output" }
    }
}
