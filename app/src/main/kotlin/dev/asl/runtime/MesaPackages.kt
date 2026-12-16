package dev.asl.runtime

import android.content.res.AssetManager
import java.io.File

internal object MesaPackages {
    private const val version = "26.3.2-0ubuntu0+asl1"
    private const val lib = "usr/lib/aarch64-linux-gnu"
    private val packages = listOf(
        "mesa-libgallium", "libgbm1", "libgbm-dev", "libgl1-mesa-dri",
        "libegl-mesa0", "libglx-mesa0", "mesa-vulkan-drivers",
    )
    private val files = listOf(
        "libgallium-26.3.2.so", "libgbm.so.1", "libgbm.so", "gbm/dri_gbm.so",
        "libEGL_mesa.so.0", "libGLX_mesa.so.0", "dri/zink_dri.so", "dri/swrast_dri.so",
        "libvulkan_virtio.so", "libvulkan_lvp.so", "pkgconfig/gbm.pc",
    )

    fun ready(system: File) = files.all { File(system, "$lib/$it").isFile } &&
        File(system, "usr/include/gbm.h").isFile &&
        File(system, "usr/share/vulkan/icd.d/virtio_icd.json").isFile &&
        File(system, "usr/share/glvnd/egl_vendor.d/50_mesa.json").isFile

    fun install(assets: AssetManager, system: File, run: (List<String>) -> Pair<Int, String>) {
        val query = listOf("/usr/bin/dpkg-query", "-W",
            "-f=\${Package} \${db:Status-Status} \${Version}\\n") + packages
        fun installed(): Boolean {
            val (status, result) = run(query)
            val lines = result.lineSequence().toSet()
            return status == 0 && packages.all { "$it installed $version" in lines } && ready(system)
        }
        if (!installed()) {
            val cache = File(system, "var/cache/asl-mesa").apply { mkdirs() }
            val staged = mutableListOf<File>()
            try {
                for (pkg in packages) {
                    val archive = File.createTempFile("mesa-", ".deb", cache)
                    staged.add(archive)
                    assets.open("runtime/gpu/mesa/${pkg}_${version}_arm64.deb").use { input ->
                        archive.outputStream().use { input.copyTo(it) }
                    }
                }
                val (status, result) = run(listOf("/usr/bin/dpkg", "-i") +
                    staged.map { "/var/cache/asl-mesa/${it.name}" })
                check(status == 0 && installed()) { "Mesa 安装失败\n$result" }
            } finally {
                staged.forEach { it.delete() }
            }
        }
        // Ubuntu's original pin gives the old image build priority 1001.
        File(system, "etc/apt/preferences.d/asl-mesa").writeText(
            "Package: ${packages.joinToString(" ")}\nPin: version $version\nPin-Priority: 1002\n"
        )
        val previous = listOf("libgallium-26.3.1.so", "libgallium-26.3.2.so")
        val obsolete = previous + previous.map { "malibridge/$it" } + listOf(
            "libgbm.so.1", "dri_gbm.so", "libEGL_mesa.so.0.0.0", "libGLX_mesa.so.0", "libvulkan_virtio.so"
        )
        for (path in obsolete.map { "opt/asl-gpu/$it" } +
            listOf("opt/asl-codec/egl.json", "opt/asl-codec/libEGL_mesa.so.0.0.0")) {
            val file = File(system, path)
            check(file.delete() || !file.exists()) { "无法移除旧 Mesa 文件 $path" }
        }
        File(system, "opt/asl-gpu/malibridge").delete()
    }
}
