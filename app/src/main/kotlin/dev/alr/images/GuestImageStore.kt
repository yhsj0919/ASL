package dev.alr.images

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext
import dev.alr.runtime.PreparationStep
import dev.alr.runtime.PreparationStatus
import dev.alr.runtime.StepStatus
import dev.alr.runtime.RuntimeStorage
import android.os.StatFs
import android.system.Os

data class ImageProgress(
    val step: PreparationStep,
    val status: StepStatus,
    val message: String = step.title,
    val bytes: Long = 0,
    val total: Long = 0,
)
data class GuestImages(val kernel: File, val initrd: File, val archiveDisk: File, val rootDisk: File, val needsResize: Boolean)

/** Verified downloads and app-private image files; never replaces an existing user disk. */
class GuestImageStore(private val context: Context) {
    private val directory = File(context.filesDir, "debian-v1").apply { mkdirs() }

    fun diskSizeGiB(): Int {
        val length = File(directory, "root.img").length()
        return ((length + GIB - 1) / GIB).toInt()
    }

    fun storage(): RuntimeStorage {
        val disk = File(directory, "root.img")
        val allocated = if (disk.exists()) Os.stat(disk.path).st_blocks * 512 else 0
        return RuntimeStorage(disk.length(), allocated, StatFs(directory.path).availableBytes)
    }

    fun isInitialized(): Boolean {
        val marker = File(directory, "initialized")
        if (marker.exists()) return true
        // Migrate sessions created before the first-run marker was introduced.
        val log = File(context.filesDir, "debian-console.log")
        if (File(directory, "root.img").exists() && log.exists() &&
            log.useLines { lines -> lines.any { it.contains("ALR_GUEST_READY") } }) {
            markInitialized()
            return true
        }
        return false
    }

    fun markInitialized() {
        File(directory, "initialized").writeText("debian-v1\n")
        File(directory, "resize-required").delete()
    }

    fun preparationStatus(): List<PreparationStatus> {
        val bootReady = File(directory, "Image").exists() && File(directory, "initrd.img").exists()
        val rootfsReady = File(directory, "rootfs.tar.gz").exists()
        return PreparationStep.entries.map { step ->
            val cached = when (step) {
                PreparationStep.DOWNLOAD_BOOT, PreparationStep.VERIFY_BOOT, PreparationStep.EXTRACT_BOOT -> bootReady
                PreparationStep.DOWNLOAD_DEBIAN, PreparationStep.VERIFY_DEBIAN -> rootfsReady
                PreparationStep.PREPARE_DISK -> File(directory, "root.img").exists() && File(directory, "rootfs.tar.disk").exists()
                PreparationStep.START_GUEST -> false
            }
            PreparationStatus(step, if (cached) StepStatus.REUSED else StepStatus.WAITING)
        }
    }

    suspend fun prepare(diskGiB: Int, progress: (ImageProgress) -> Unit): GuestImages = withContext(Dispatchers.IO) {
        val kernel = File(directory, "Image")
        val initrd = File(directory, "initrd.img")
        if (!kernel.exists() || !initrd.exists()) {
            val apk = download("boot-assets.apk", BOOT_URL, BOOT_SHA,
                PreparationStep.DOWNLOAD_BOOT, PreparationStep.VERIFY_BOOT, progress)
            progress(ImageProgress(PreparationStep.EXTRACT_BOOT, StepStatus.IN_PROGRESS))
            ZipFile(apk).use { zip ->
                atomicWrite(kernel) { target ->
                    GZIPInputStream(zip.getInputStream(zip.getEntry("assets/vmlinuz-virt"))).use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                }
                atomicWrite(initrd) { target ->
                    target.outputStream().use { output ->
                        zip.getInputStream(zip.getEntry("assets/initrd.img")).use { it.copyTo(output) }
                    }
                }
            }
            apk.delete()
            progress(ImageProgress(PreparationStep.EXTRACT_BOOT, StepStatus.COMPLETED))
        } else {
            for (step in listOf(PreparationStep.DOWNLOAD_BOOT, PreparationStep.VERIFY_BOOT, PreparationStep.EXTRACT_BOOT)) {
                progress(ImageProgress(step, StepStatus.REUSED))
            }
        }
        refreshInitScript(initrd)
        val rootfs = download("rootfs.tar.gz", ROOTFS_URL, ROOTFS_SHA,
            PreparationStep.DOWNLOAD_DEBIAN, PreparationStep.VERIFY_DEBIAN, progress)
        progress(ImageProgress(PreparationStep.PREPARE_DISK, StepStatus.IN_PROGRESS, "准备 $diskGiB GiB 持久化磁盘"))
        val archiveDisk = File(directory, "rootfs.tar.disk")
        val rootDisk = File(directory, "root.img")
        val diskReady = archiveDisk.exists() && rootDisk.exists() && rootDisk.length() == diskGiB * GIB
        if (!archiveDisk.exists()) {
            atomicWrite(archiveDisk) { target ->
                rootfs.copyTo(target, overwrite = true)
                RandomAccessFile(target, "rw").use { it.setLength((it.length() + 511) / 512 * 512) }
            }
        }
        val requestedBytes = diskGiB * GIB
        require(requestedBytes >= rootDisk.length()) { "磁盘不支持缩容" }
        if (!rootDisk.exists()) atomicWrite(rootDisk) { target ->
            RandomAccessFile(target, "rw").use { it.setLength(requestedBytes) }
        } else if (requestedBytes > rootDisk.length()) {
            File(directory, "resize-required").writeText("$diskGiB\n")
            RandomAccessFile(rootDisk, "rw").use { it.setLength(requestedBytes) }
        }
        progress(ImageProgress(PreparationStep.PREPARE_DISK, if (diskReady) StepStatus.REUSED else StepStatus.COMPLETED))
        GuestImages(kernel, initrd, archiveDisk, rootDisk, File(directory, "resize-required").exists())
    }

    private fun refreshInitScript(initrd: File) {
        val scripts = listOf("init", "alr-init", "alr-network", "dhcp-hook", "alr-stats", "alr-system-setup", "alr-language-setup",
            "alr-console", "alr-network.service", "alr-stats.service", "alr-poweroff.service", "alr-console.service", "alr-share.service",
            "alr-graphics-setup", "graphics.py", "alr_desktop.py", "alr_x11.py", "alr_rfb.py", "alr_integration.py", "alr-graphics@.service").associateWith { name ->
            context.assets.open("guest/$name").use { it.readBytes() }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        scripts.forEach { (name, bytes) -> digest.update(name.toByteArray()); digest.update(bytes) }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        val marker = File(directory, "init-script.sha256")
        if (marker.exists() && marker.readText() == hash) return
        // Append a replacement init archive so existing installations need no boot-bundle download.
        atomicWrite(initrd) { temporary ->
            temporary.outputStream().use { output ->
                initrd.inputStream().use { it.copyTo(output) }
                output.write(InitramfsOverlay.create(scripts))
            }
        }
        marker.writeText(hash)
    }

    private suspend fun download(name: String, url: String, sha256: String,
        downloadStep: PreparationStep, verifyStep: PreparationStep,
        progress: (ImageProgress) -> Unit): File {
        val target = File(directory, name)
        if (target.exists()) {
            progress(ImageProgress(downloadStep, StepStatus.REUSED))
            progress(ImageProgress(verifyStep, StepStatus.REUSED))
            return target
        }
        val partial = File(directory, "$name.part")
        progress(ImageProgress(downloadStep, StepStatus.IN_PROGRESS,
            bytes = partial.length(), total = downloadStep.downloadBytes))
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        val offset = partial.length()
        if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
        try {
            val status = connection.responseCode
            check(status == 200 || status == 206) { "下载失败：HTTP $status（$name）" }
            val append = status == 206 && offset > 0
            var received = if (append) offset else 0L
            val total = connection.contentLengthLong.let { if (it < 0) 0 else it + received }
            connection.inputStream.use { input ->
                FileOutputStream(partial, append).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var lastUpdate = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate > 200) {
                            progress(ImageProgress(downloadStep, StepStatus.IN_PROGRESS, bytes = received, total = total))
                            lastUpdate = now
                        }
                    }
                }
            }
            progress(ImageProgress(downloadStep, StepStatus.COMPLETED, bytes = received, total = total))
            progress(ImageProgress(verifyStep, StepStatus.IN_PROGRESS))
            val digest = MessageDigest.getInstance("SHA-256")
            partial.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != sha256) {
                partial.delete()
                error("镜像 SHA-256 不匹配：$name，重试会重新下载")
            }
            check(partial.renameTo(target)) { "无法保存已校验镜像：$name" }
            progress(ImageProgress(verifyStep, StepStatus.COMPLETED))
            return target
        } finally {
            connection.disconnect()
        }
    }

    private fun atomicWrite(target: File, write: (File) -> Unit) {
        val temporary = File(target.path + ".tmp")
        write(temporary)
        check(temporary.renameTo(target)) { "无法保存 ${target.name}" }
    }

    companion object {
        private const val GIB = 1024L * 1024 * 1024
        const val BOOT_URL = "https://github.com/ExTV/Podroid/releases/download/v1.3.0/Podroid-v1.3.0-release.apk"
        const val BOOT_SHA = "705d7f400e32d8e0b0f49b52c97dc25cd20bc8719bcecc1d24eb070b4456d6a3"
        const val ROOTFS_URL = "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/657d5664bd8e7d6833fa48225b8110774cc17666/trixie/oci/blobs/rootfs.tar.gz"
        const val ROOTFS_SHA = "6bf9dd8e528e8b59aba65241842ec43567ab9ff163d6d444bb4701ece0f11093"
    }
}
