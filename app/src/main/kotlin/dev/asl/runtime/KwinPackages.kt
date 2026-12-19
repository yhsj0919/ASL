package dev.asl.runtime

import android.content.res.AssetManager
import java.io.File

internal class KwinPackages(private val assets: AssetManager) {
    private val packageNames = setOf("kwin-common", "kwin-data", "kwin-wayland", "libkwin6")
    private val previousVersions = setOf("4:6.6.7-0ubuntu0.1", "4:6.6.7-0ubuntu0.1+droiddeck1", "4:6.6.7-0ubuntu0.1+droiddeck1+asl1", "4:6.6.7-0ubuntu0.1+droiddeck1+asl2", "4:6.6.7-0ubuntu0.1+droiddeck1+asl3", "4:6.6.7-0ubuntu0.1+droiddeck1+asl4")
    private val version = "4:6.6.7-0ubuntu0.1+droiddeck1+asl5"
    private val assetNames = assets.list("runtime/kwin").orEmpty().filter { it.endsWith(".deb") }.sorted()

    private val cachePath = "var/cache/asl-kwin"

    private fun versions(system: File) = desktopPackageVersions(system, packageNames)

    fun needsUpgrade(system: File): Boolean {
        if (assetNames.isEmpty()) return false
        val installed = versions(system)
        if ("kwin-wayland" !in installed) return false
        return installed.values.all { it.version == version || it.version in previousVersions } &&
            (installed.keys != packageNames || installed.values.any {
                it.version != version || it.status != "hold ok installed"
            })
    }

    fun stage(system: File): List<String> {
        check(assetNames.map { it.substringBefore('_') }.toSet() == packageNames) { "KWin 更新包不齐全" }
        val directory = File(system, cachePath).apply { mkdirs() }
        return assetNames.map { name ->
            assets.open("runtime/kwin/$name").use { input ->
                File(directory, name).outputStream().use { input.copyTo(it) }
            }
            "/$cachePath/$name"
        }
    }

    fun install(system: File, run: (List<String>) -> Pair<Int, String>) {
        val installed = versions(system)
        if (installed.keys != packageNames || installed.values.any {
                it.version != version || !it.status.endsWith(" ok installed")
            }) {
            val (code, output) = run(listOf("/usr/bin/dpkg", "--force-confold", "-i") + stage(system))
            check(code == 0) { "KWin 更新失败\n$output" }
        }
        finish(system, run)
    }

    fun finish(system: File, run: (List<String>) -> Pair<Int, String>) {
        val (holdCode, holdOutput) = run(listOf("/usr/bin/apt-mark", "hold") + packageNames.sorted())
        check(holdCode == 0) { "KWin 版本锁定失败\n$holdOutput" }
        val upgraded = versions(system)
        check(upgraded.keys == packageNames && upgraded.values.all {
            it.version == version && it.status == "hold ok installed"
        }) { "KWin 版本校验失败" }
        for (name in assetNames) File(system, "$cachePath/$name").delete()
    }
}
