package dev.asl.runtime

import android.content.Context
import android.content.res.Configuration
import android.os.Environment
import android.system.Os
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import org.json.JSONObject

internal fun linuxWindowChromeColor(dark: Boolean): Int =
    if (dark) 0xff1c1c1e.toInt() else 0xfff2f2f2.toInt()

enum class InstallStep(val title: String, val description: String) {
    CATALOG("读取镜像信息", "确认 Ubuntu ARM64 版本和 SHA-256 校验值"),
    DOWNLOAD("下载 Ubuntu 镜像", "保存镜像，重试时复用已完成的下载"),
    VERIFY("校验镜像", "核对 SHA-256"),
    EXTRACT("展开系统文件", "安装到 ASL 私有存储"),
    XWAYLAND("安装图形组件", "安装 Xwayland、窗口样式和图形会话组件"),
    CHINESE("安装中文支持", "安装简体中文翻译和中文字体，生成 UTF-8 区域设置"),
    KEYRING("安装系统密钥环", "安装 GNOME Keyring，为 Linux 应用提供 Secret Service"),
    FFMPEG("安装 FFmpeg", "安装 ASL 维护的 FFmpeg 和配套库"),
    NPM("安装 npm", "安装适配当前 Node.js 的 npm 10"),
    KWIN("更新 KDE 桌面组件", "安装 KWin、PipeWire 和配套库"),
    CHECK("检查运行时", "启动 Ubuntu 命令并验证文件读写"),
}

data class UbuntuDownloadProgress(val bytes: Long, val totalBytes: Long?, val detail: String? = null) {
    val fraction: Float?
        get() = totalBytes?.let { (bytes.toDouble() / it).toFloat().coerceIn(0f, 1f) }
}

class UbuntuRuntime(private val context: Context) {
    private val root = File(context.filesDir, "ubuntu")
    internal val aptPackages = AptPackages(this)
    internal val aptSources = AptSources(root, ::packageCommand)
    private val staging = File(context.filesDir, "ubuntu.installing")
    private val download = File(context.filesDir, "ubuntu.tar.zst")
    val installedVersion get() = File(root, ".asl-ready").takeIf { it.isFile }?.readText()?.trim()
    val chineseReady get() = File(root, ".asl-zh-cn").isFile && File(root, "usr/bin/ibus-daemon").canExecute() &&
        File(root, "usr/libexec/at-spi-bus-launcher").canExecute() &&
        File(root, "usr/bin/glib-compile-schemas").canExecute() &&
        File(root, "usr/lib/aarch64-linux-gnu/girepository-1.0/Atspi-2.0.typelib").isFile &&
        File(root, "usr/lib/aarch64-linux-gnu/girepository-1.0/Gtk-3.0.typelib").isFile &&
        File(root, "usr/lib/aarch64-linux-gnu/libGL.so.1").isFile &&
        File(root, "usr/lib/aarch64-linux-gnu/libGLESv2.so.2").isFile &&
        File(root, "etc/dpkg/dpkg.cfg.d/zz-asl-chinese").isFile &&
        File(root, "opt/asl-locale/zh_CN.utf8/LC_CTYPE").isFile
    private val ffmpegAssets = context.assets.list("runtime/ffmpeg").orEmpty()
        .filter { it.endsWith(".deb") }.sorted()
    private val ffmpegVersion = if (ffmpegAssets.isEmpty()) null else
        context.assets.open("runtime/ffmpeg/version").bufferedReader().use { it.readText().trim() }
    val ffmpegReady get() = ffmpegReady(root)

    private fun ffmpegReady(system: File): Boolean {
        val version = ffmpegVersion ?: return true
        val marker = File(system, ".asl-ffmpeg-version")
        return marker.isFile && marker.readText().trim() == version &&
            File(system, "usr/bin/ffmpeg").canExecute()
    }

    private val sharedRuntimeFiles = mapOf(
        "gpu/libvulkan_panvk_g2.so" to "opt/asl-gpu/libvulkan_panvk_g2.so",
        "codec/asl_drv_video.so" to "opt/asl-codec/asl_drv_video.so",
        "camera-stream.py" to "opt/asl-camera/stream.py",
        "camera-pipewire" to "opt/asl-camera/pipewire",
        "camera-session" to "opt/asl-camera/session",
        "camera-demand.py" to "opt/asl-camera/demand.py",
        "linux-notifications.py" to "opt/asl-x11/linux-notifications.py",
    )
    private val graphicsBuild get() = context.applicationInfo.sourceDir + ":mesa-26.3.2-deb1-g2-3c468a7-idvs1-api18-admin1-ahb1"
    private fun graphicsMarker(system: File) = File(system, ".asl-window-components")
    private fun secretServiceReady(system: File) =
        File(system, "usr/share/dbus-1/services/org.freedesktop.secrets.service").isFile &&
            File(system, "usr/bin/gnome-keyring-daemon").canExecute()

    private fun graphicsReady(system: File): Boolean =
        !legacyDistributionIdentity(system) &&
        graphicsMarker(system).takeIf { it.isFile }?.readText() == graphicsBuild &&
            File(system, "usr/bin/Xwayland").canExecute() &&
            File(system, "opt/asl-x11/gtk/window.css").isFile &&
            File(system, "opt/asl-x11/gtk/libasl-gtk-session-theme.so").isFile &&
            File(system, "usr/share/xdg-desktop-portal/portals/asl-appearance.portal").isFile &&
            File(system, "etc/xdg/xdg-desktop-portal/asl-portals.conf").isFile &&
            File(system, "opt/asl-x11/session").isFile &&
            File(system, "opt/asl-x11/performance-test.py").isFile &&
            File(system, "opt/asl-x11/desktop-session").isFile &&
            File(system, "opt/asl-x11/desktop-ime-geometry.js").isFile &&
            File(system, "opt/asl-x11/libasl-sysv-sem.so").isFile &&
            File(system, "opt/asl-x11/libasl-net-if.so").isFile &&
            File(system, "usr/lib/libddnatv-hook.so").isFile &&
            File(system, "usr/lib/libasl-terminal-compat.so").isFile &&
            File(system, "usr/lib/libddnatv-graphical.so").isFile &&
            MesaPackages.ready(system) &&
            sharedRuntimeFiles.values.all { File(system, it).isFile }

    private val kwin = KwinPackages(context.assets)
    private val pipeWire = PipeWirePackages(context.assets)

    val upgradeSteps get() = buildList {
        if (!chineseReady) add(InstallStep.CHINESE)
        if (!secretServiceReady(root)) add(InstallStep.KEYRING)
        if (!ffmpegReady) add(InstallStep.FFMPEG)
        if (npmMajor(root) in 1..9) add(InstallStep.NPM)
        if (!graphicsReady(root)) add(InstallStep.XWAYLAND)
        if (kwin.needsUpgrade(root) || desktopNeedsComponents() || (desktopInstalled() && pipeWire.needsUpgrade(root))) add(InstallStep.KWIN)
    }
    val installSteps get() = InstallStep.entries.filter {
        it != InstallStep.KWIN && (it != InstallStep.FFMPEG || ffmpegVersion != null)
    }

    val installed get() = File(root, ".asl-ready").isFile

    @Synchronized
    fun install(report: (InstallStep, UbuntuDownloadProgress?) -> Unit) {
        if (installed) {
            if (!chineseReady) {
                report(InstallStep.CHINESE, null)
                installChinese(root)
            }
            installSecretService(root, report)
            installFfmpeg(root, report)
            if (npmMajor(root) in 1..9) installNpm(root, report)
            if (!graphicsReady(root)) {
                report(InstallStep.XWAYLAND, null)
                installWindowComponents(root)
            }
            if (kwin.needsUpgrade(root)) {
                report(InstallStep.KWIN, null)
                installKwin(root)
            }
            if (desktopNeedsComponents() || (desktopInstalled() && pipeWire.needsUpgrade(root))) {
                report(InstallStep.KWIN, null)
                pipeWire.withPackages(root) { local ->
                    val packages = if (desktopNeedsComponents()) desktopComponentPackages else emptyList()
                    val (code, output) = packageCommand(AptPackages(this).installCommand(
                        local + packages, "-o", "DPkg::Options::=--force-confold",
                    ), root)
                    check(code == 0 && !desktopNeedsComponents()) { "桌面兼容组件安装失败\n$output" }
                }
            }
            prepareTerminalPrompt(root)
            DesktopLaunchSettings.settingsChanged(context)
            return
        }
        report(InstallStep.CATALOG, null)
        val release = JSONObject(context.assets.open("runtime/ubuntu-image.json").bufferedReader().use { it.readText() })
        val checksum = release.getString("sha256")
        require(checksum.matches(Regex("[0-9a-fA-F]{64}"))) { "发行信息中的 SHA-256 无效" }
        val size = release.optLong("size").takeIf { it > 0 }
        val version = release.getString("version")
        val archive = File(download.parentFile, "ubuntu-$checksum.tar.zst")

        report(InstallStep.DOWNLOAD, UbuntuDownloadProgress(0, size))
        if (!archive.isFile) {
            url(release.getString("url")).use { input ->
                download.outputStream().buffered().use { output ->
                    var total = 0L
                    val buffer = ByteArray(128 * 1024)
                    var lastReported = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        total += read
                        if (total - lastReported >= 1024 * 1024 || total == size) {
                            report(InstallStep.DOWNLOAD, UbuntuDownloadProgress(total, size))
                            lastReported = total
                        }
                    }
                }
            }
            Os.rename(download.path, archive.path)
            report(InstallStep.DOWNLOAD, UbuntuDownloadProgress(archive.length(), size))
        }

        report(InstallStep.VERIFY, null)
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(archive.inputStream().buffered(), digest).use { it.copyTo(java.io.OutputStream.nullOutputStream()) }
        if (!digest.digest().joinToString("") { "%02x".format(it) }.equals(checksum, ignoreCase = true)) {
            archive.delete()
            error("Ubuntu 镜像校验失败，重试将重新下载")
        }

        report(InstallStep.EXTRACT, null)
        if (staging.isDirectory) {
            Files.walk(staging.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
            }
        }
        Files.createDirectory(staging.toPath())
        extract(archive)
        prepareUserDirectories(staging)
        prepareTerminalPrompt(staging)
        listOf("usr/lib/ld-linux-aarch64.so.1", "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
            "usr/lib/aarch64-linux-gnu/libc.so.6").map { File(staging, it) }
            .filter { it.isFile }.distinctBy { it.canonicalPath }.forEach { ElfSeccompPatch.patchFile(it) }

        report(InstallStep.XWAYLAND, null)
        installWindowComponents(staging)
        report(InstallStep.CHINESE, null)
        installChinese(staging)
        installSecretService(staging, report)
        installFfmpeg(staging, report)
        if (npmMajor(staging) < 10) installNpm(staging, report)
        report(InstallStep.CHECK, null)
        val terminal = shell(staging)
        val probe = ProcessBuilder(terminal.command + listOf("-c", "set -e; p=$(mktemp); trap 'rm -f \"\$p\"' EXIT; printf ASL > \"\$p\"; test \"\$(cat \"\$p\")\" = ASL; test -x /usr/bin/Xwayland; grep -q '^ID=ubuntu' /etc/os-release"))
            .directory(terminal.directory)
            .also { it.environment().putAll(terminal.environment) }
            .redirectErrorStream(true)
            .start()
        val output = probe.inputStream.bufferedReader().use { it.readText() }
        check(probe.waitFor() == 0) { "Ubuntu 检查失败 $output" }
        File(staging, ".asl-ready").writeText(version)
        Os.rename(staging.path, root.path)
        archive.delete()
        DesktopLaunchSettings.settingsChanged(context)
    }

    private fun npmMajor(system: File): Int =
        listOf("usr/lib/asl-npm/package.json", "usr/share/nodejs/npm/package.json")
            .firstNotNullOfOrNull { path -> File(system, path).takeIf { it.isFile } }
            ?.let { JSONObject(it.readText()).optString("version").substringBefore('.').toIntOrNull() } ?: 0

    private fun installNpm(system: File, report: (InstallStep, UbuntuDownloadProgress?) -> Unit) {
        report(InstallStep.NPM, null)
        val name = "npm_10.9.4+asl1_all.deb"
        val directory = File(system, "var/cache/asl-npm").apply { mkdirs() }
        val bundle = File(directory, name)
        try {
            context.assets.open("runtime/npm/$name").use { input ->
                bundle.outputStream().use { input.copyTo(it) }
            }
            val command = aptPackages.installCommand(listOf("/var/cache/asl-npm/$name"))
            val (code, output) = packageCommand(command, system)
            check(code == 0 && npmMajor(system) >= 10) { "npm 安装失败\n$output" }
        } finally {
            bundle.delete()
        }
    }

    private fun installFfmpeg(system: File, report: (InstallStep, UbuntuDownloadProgress?) -> Unit) {
        val version = ffmpegVersion ?: return
        if (ffmpegReady(system)) return
        report(InstallStep.FFMPEG, null)
        val packagePath = "var/cache/asl-ffmpeg"
        val directory = File(system, packagePath).apply { mkdirs() }
        for (name in ffmpegAssets) {
            context.assets.open("runtime/ffmpeg/$name").use { input ->
                File(directory, name).outputStream().use { input.copyTo(it) }
            }
        }
        val (code, output) = packageCommand(
            listOf("/usr/bin/apt-get", "--no-remove", "--no-install-recommends", "-y", "install") +
                ffmpegAssets.map { "/$packagePath/$it" },
            system,
        )
        check(code == 0) { "FFmpeg 安装失败\n$output" }
        val packages = ffmpegAssets.map { it.substringBefore('_') }
        val (status, outputVersions) = packageCommand(
            listOf("/usr/bin/dpkg-query", "-W", "-f=\${Package} \${db:Status-Status} \${Version}\\n") + packages,
            system,
        )
        val versions = outputVersions.lineSequence().toSet()
        check(status == 0 && packages.all { "$it installed $version" in versions }) {
            "FFmpeg 配套库版本校验失败\n$outputVersions"
        }
        File(system, ".asl-ffmpeg-version").writeText(version)
        directory.listFiles()?.filter { it.isFile && it.extension == "deb" }?.forEach { it.delete() }
    }

    private fun installKwin(system: File) {
        kwin.install(system) { arguments -> packageCommand(arguments, system) }
    }

    private fun url(address: String) = URL(address).openConnection().apply {
        connectTimeout = 15_000
        readTimeout = 45_000
    }.getInputStream()

    private fun extract(archive: File) {
        val base = staging.toPath().toAbsolutePath()
        fun inside(name: String) = base.resolve(name).normalize().also {
            require(it.startsWith(base)) { "Invalid archive path $name" }
        }
        val symbolic = linkedMapOf<java.nio.file.Path, String>()
        val hard = linkedMapOf<java.nio.file.Path, java.nio.file.Path>()
        TarArchiveInputStream(ZstdCompressorInputStream(archive.inputStream().buffered())).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val path = inside(entry.name)
                if (entry.isDirectory) {
                    Files.createDirectories(path)
                    continue
                }
                Files.createDirectories(path.parent)
                when {
                    entry.isSymbolicLink -> symbolic[path] = entry.linkName
                    entry.isLink -> hard[path] = inside(entry.linkName)
                    entry.isFile -> {
                        Files.newOutputStream(path).use { tar.copyTo(it) }
                        if (entry.mode and 73 != 0) Os.chmod(path.toString(), 448)
                    }
                }
            }
        }
        for ((path, target) in hard) {
            try {
                Files.createLink(path, target)
            } catch (error: java.nio.file.FileSystemException) {
                if (!Files.isRegularFile(target)) throw error
                Files.copy(target, path, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES)
            }
        }
        for ((path, text) in symbolic) {
            val target = java.nio.file.Path.of(text)
            val hostPath = listOf("/proc", "/dev", "/sys").any { text == it || text.startsWith("$it/") }
            val relocated = if (target.isAbsolute && !hostPath) path.parent.relativize(inside(text.removePrefix("/"))) else target
            Files.createSymbolicLink(path, relocated)
        }
    }

    data class Shell(val command: List<String>, val directory: File, val environment: Map<String, String>)

    private fun userSessionEnvironment(): Map<String, String> {
        val config = File(root, "home/asl/.config/asl/environment")
        if (!config.isFile) return emptyMap()
        val namePattern = Regex("[A-Za-z_][A-Za-z0-9_]*")
        return config.useLines { lines ->
            lines.mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) return@mapNotNull null
                val name = line.substring(0, separator).trim()
                if (!namePattern.matches(name)) return@mapNotNull null
                name to line.substring(separator + 1)
            }.toMap()
        }
    }

    private fun softwareTpmEnvironment(): Map<String, String> =
        runCatching { SoftwareTpm.environment(context, this) }.getOrElse {
            android.util.Log.w("ASL", "Could not start software TPM", it)
            emptyMap()
        }

    internal fun startSoftwareTpm(state: String, socket: String, log: File): Process {
        val shell = shell(root)
        // Android already confines this process and rejects loading the simulator's extra filter.
        val command = listOf(
            "/usr/bin/swtpm", "socket", "--tpm2", "--seccomp", "action=none",
            "--tpmstate", "dir=$state,mode=0600,lock",
            "--server", "type=unixio,path=$socket,mode=0600",
            "--ctrl", "type=unixio,path=$socket.ctrl,mode=0600",
            "--flags", "not-need-init,startup-clear",
        )
        return ProcessBuilder(shell.command + listOf("-c", "exec \"$@\"", "asl-tpm") + command)
            .directory(shell.directory)
            .redirectErrorStream(true)
            .redirectOutput(log)
            .also { it.environment().putAll(shell.environment) }
            .start().also { it.outputStream.close() }
    }

    fun terminalShell(): Shell {
        prepareTerminalPrompt(root)
        runCatching {
            dev.asl.devices.AndroidDevices.publish(context)
            val devicesCommand = File(root, "usr/local/bin/asl-devices")
            installX11Asset("asl-devices", devicesCommand)
            devicesCommand.setExecutable(true, false)
        }.onFailure { android.util.Log.w("ASL", "Could not prepare Android device inventory", it) }
        installX11Asset("camera-stream.py", File(root, "opt/asl-camera/stream.py"))
        installX11Asset("camera-pipewire", File(root, "opt/asl-camera/pipewire"))
        val shell = shell(root)
        return shell.copy(environment = shell.environment + softwareTpmEnvironment() + userSessionEnvironment() + TerminalWelcome.prepare(context, root))
    }

    internal fun applications(includeProtocolHandlers: Boolean = false): List<LinuxApplication> {
        val entry = File(root, "usr/local/share/applications/asl-x11-test.desktop")
        if (!entry.isFile || entry.useLines { it.any { line -> line.startsWith("Exec=/usr/bin/xmessage ") } }) {
            installX11Asset("asl-x11-test.desktop", entry)
        }
        return LinuxApplications(root).list(includeProtocolHandlers)
    }

    fun x11RuntimeDirectory(display: Int): File = File(root, "run/asl-wayland-$display").apply {
        mkdirs()
        Os.chmod(path, 448)
        val keymap = File(this, "keymap.xkb")
        if (!keymap.isFile) context.assets.open("runtime/keymap.xkb").use { input ->
            keymap.outputStream().use { input.copyTo(it) }
        }
    }

    internal fun awaitSessionBus() {
        val (status, output) = packageCommand(listOf(
            "/usr/bin/bash", "-c", """
                for ((attempt=0; attempt<30; attempt++)); do
                    if reply=$(/usr/bin/dbus-send --session --print-reply --reply-timeout=1000 \
                        --dest=org.freedesktop.DBus /org/freedesktop/DBus org.freedesktop.DBus.GetId 2>&1); then
                        exit 0
                    fi
                    sleep .1
                done
                printf '%s\n' "${'$'}reply" >&2
                exit 1
            """.trimIndent(),
        ))
        check(status == 0) { "Linux 会话总线启动失败 ${output.trim()}" }
    }

    internal fun syncColorScheme(dark: Boolean) {
        val scheme = if (dark) "prefer-dark" else "prefer-light"
        val themeDirectory = File(root, "opt/asl-x11/gtk").apply { mkdirs() }
        val preference = File(themeDirectory, "color-scheme")
        if (preference.takeIf { it.isFile }?.readText() != scheme) {
            val pending = File.createTempFile(".color-scheme-", ".tmp", themeDirectory)
            try {
                pending.writeText(scheme)
                Os.rename(pending.path, preference.path)
            } finally {
                pending.delete()
            }
        }
        if (!File(root, "usr/bin/gsettings").canExecute()) return
        val shell = shell(root)
        val gtkTheme = if (dark) "Adwaita-dark" else "Adwaita"
        val result = ProcessBuilder(shell.command + listOf(
            "-c", """
                set -e
                schema=org.gnome.desktop.interface
                timeout 2s gsettings set "${'$'}schema" color-scheme "${'$'}1"
                theme=${'$'}(timeout 2s gsettings get "${'$'}schema" gtk-theme)
                case "${'$'}theme" in
                    "'Adwaita'"|"'Adwaita-dark'")
                        timeout 2s gsettings set "${'$'}schema" gtk-theme "${'$'}2"
                        ;;
                esac
            """.trimIndent(),
            "asl-color-scheme", scheme, gtkTheme,
        )).directory(shell.directory).redirectErrorStream(true).also {
            it.environment().putAll(shell.environment)
        }.start()
        val output = result.inputStream.bufferedReader().use { it.readText() }
        if (result.waitFor() != 0) {
            android.util.Log.w("ASL", "Could not sync the Linux color scheme: " + output.trim())
        }
    }

    @Synchronized
    private fun installWindowControlDefaults(system: File) {
        val schemas = File(system, "usr/share/glib-2.0/schemas")
        if (!File(schemas, "org.gnome.desktop.wm.preferences.gschema.xml").isFile) return
        fun compile(source: String) {
            val (code, output) = packageCommand(listOf("/usr/bin/glib-compile-schemas", source), system)
            check(code == 0) { "安装 Linux 窗口按钮布局失败 $output" }
        }

        val legacy = File(schemas, "zz-asl-window-controls.gschema.override")
        if (legacy.isFile) {
            check(legacy.delete()) { "无法移除旧的全局窗口按钮布局" }
            try {
                compile("/usr/share/glib-2.0/schemas")
            } catch (error: IllegalStateException) {
                legacy.writeText("[org.gnome.desktop.wm.preferences]\nbutton-layout=':minimize,close'\n")
                throw error
            }
        }

        val sources = schemas.listFiles().orEmpty().filter {
            it.name.endsWith(".xml") || it.name.endsWith(".gschema.override")
        }
        for ((mode, layout) in listOf(
            "fusion" to ":minimize,close",
            "desktop" to ":minimize,maximize,close",
        )) {
            val path = "opt/asl-x11/$mode-schemas"
            val directory = File(system, path)
            val compiled = File(directory, "gschemas.compiled")
            val override = File(directory, "zz-asl-window-controls.gschema.override")
            val content = "[org.gnome.desktop.wm.preferences]\nbutton-layout='$layout'\n"
            if (compiled.isFile && override.isFile && override.readText() == content &&
                compiled.lastModified() >= File(schemas, "gschemas.compiled").lastModified() &&
                sources.all { it.lastModified() <= compiled.lastModified() }) continue

            directory.mkdirs()
            for (source in sources) source.copyTo(File(directory, source.name), overwrite = true)
            override.writeText(content)
            compile("/$path")
        }
    }

    private fun installWindowStyle(directory: File, captionColor: Int) {
        val hex = (captionColor and 0xffffff).toString(16).padStart(6, '0')
        installX11Asset("gtk/window.css", File(directory, "window.css"), "@define-color asl_caption_bg #$hex;\n")
    }

    private fun installPortalConfiguration(system: File) {
        installX11Asset("asl-portals.conf", File(system, "etc/xdg/xdg-desktop-portal/asl-portals.conf"))
        installX11Asset("asl-appearance.portal", File(system, "usr/share/xdg-desktop-portal/portals/asl-appearance.portal"))
    }

    private fun installSecretService(system: File, report: (InstallStep, UbuntuDownloadProgress?) -> Unit) {
        if (secretServiceReady(system)) return
        fun reportLine(line: String) {
            if (line.isNotBlank()) report(InstallStep.KEYRING, UbuntuDownloadProgress(0, null, line.take(240)))
        }
        val apt = listOf("/usr/bin/apt-get", "-o", "Acquire::Retries=1", "-o", "Acquire::http::Timeout=15",
            "-o", "Acquire::https::Timeout=15", "-o", "DPkg::Lock::Timeout=60")
        val install = apt + listOf("--reinstall", "--no-remove", "--no-install-recommends", "-y", "install", "gnome-keyring")
        reportLine("正在检查系统密钥环软件包")
        var (code, output) = packageCommand(install, system, onOutput = ::reportLine)
        if (code != 0 && ("Unable to locate package" in output || "has no installation candidate" in output ||
                ("Failed to fetch" in output && "404" in output))) {
            reportLine("正在刷新 Ubuntu 软件包索引")
            val (indexCode, indexOutput) = packageCommand(
                apt + listOf("-o", "APT::Update::Error-Mode=any", "update"), system, onOutput = ::reportLine,
            )
            check(indexCode == 0) { "无法刷新密钥环软件包索引，请检查网络和软件源后重试。\n$indexOutput" }
            val retry = packageCommand(install, system, onOutput = ::reportLine)
            code = retry.first
            output = retry.second
        }
        check(code == 0 && secretServiceReady(system)) {
            "系统密钥环安装失败。请检查网络、软件源或是否有其他安装正在运行，然后重试。\n$output"
        }
    }

    private fun File.regularContents(): String? =
        if (Files.isRegularFile(toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) readText() else null

    private fun String.hasLegacyDistributionVariant() =
        lineSequence().any { it == "VARIANT_ID=droiddeck" || it == "VARIANT_ID=\"droiddeck\"" }

    private fun legacyDistributionIdentity(system: File): Boolean =
        File(system, "usr/lib/os-release").regularContents()?.hasLegacyDistributionVariant() == true ||
            File(system, "etc/os-release").regularContents()?.hasLegacyDistributionVariant() == true ||
            File(system, "etc/hostname").regularContents()?.trim() == "DroidDeck"

    private fun restoreUbuntuIdentity(system: File) {
        val distribution = File(system, "usr/lib/os-release.distrib").regularContents()
            ?.takeIf { it.lineSequence().any { line -> line == "ID=ubuntu" } && !it.hasLegacyDistributionVariant() }
        for (path in listOf("usr/lib/os-release", "etc/os-release")) {
            val file = File(system, path)
            val current = file.regularContents()?.takeIf { it.hasLegacyDistributionVariant() } ?: continue
            val restored = distribution ?: current.lineSequence().filterNot {
                it.startsWith("VARIANT=") || it.startsWith("VARIANT_ID=")
            }.joinToString("\n") { line ->
                when (line.substringBefore('=')) {
                    "HOME_URL" -> "HOME_URL=\"https://www.ubuntu.com/\""
                    "SUPPORT_URL" -> "SUPPORT_URL=\"https://help.ubuntu.com/\""
                    "BUG_REPORT_URL" -> "BUG_REPORT_URL=\"https://bugs.launchpad.net/ubuntu/\""
                    "LOGO" -> "LOGO=ubuntu-logo"
                    else -> line
                }
            }
            replaceIdentityFile(file, restored)
        }
        val hostname = File(system, "etc/hostname")
        if (hostname.regularContents()?.trim() == "DroidDeck") replaceIdentityFile(hostname, "asl\n")
    }

    private fun replaceIdentityFile(file: File, contents: String) {
        val pending = File.createTempFile(".asl-identity-", ".tmp", file.parentFile)
        try {
            pending.writeText(contents)
            Os.chmod(pending.path, 420) // 0644
            Os.rename(pending.path, file.path)
        } finally {
            pending.delete()
        }
    }

    @Synchronized
    private fun installWindowComponents(system: File) {
        if (graphicsReady(system)) return
        restoreUbuntuIdentity(system)
        installX11Asset("libddnatv-hook.so", File(system, "usr/lib/libddnatv-hook.so"))
        installX11Asset("libasl-terminal-compat.so", File(system, "usr/lib/libasl-terminal-compat.so"))
        installPackageTools(system)
        XwaylandPackage.install(context.assets, system) { packageCommand(it, system) }
        val component = File(system, "opt/asl-x11")
        val gtk = File(component, "gtk")
        for (name in context.assets.list("runtime/gtk").orEmpty()) {
            if (name != "window.css") installX11Asset("gtk/$name", File(gtk, name))
        }
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        installWindowStyle(gtk, linuxWindowChromeColor(dark))
        for (name in listOf("libasl-gettext.so", "libasl-xcb-shm.so", "libasl-net-if.so", "libasl-hostname.so", "libasl-sysv-sem.so", "open-target.py", "gpu-probe.py", "gpu-present-probe.py")) {
            installX11Asset(name, File(component, name))
        }
        installX11Asset("x11-session", File(component, "session"))
        installX11Asset("desktop-client", File(component, "desktop-client"))
        installX11Asset("x11-tray.py", File(component, "x11-tray.py"))
        for (name in listOf("desktop-session", "desktop-ime-geometry.js", "desktop-apps.py", "desktop-apps.desktop", "launch-va-carrier")) {
            installX11Asset(name, File(component, name))
        }
        installX11Asset("asl-x11-test.py", File(component, "asl-x11-test.py"))
        installX11Asset("performance-test.py", File(component, "performance-test.py"))
        installVirtualCamera(system)
        installPortalConfiguration(system)
        installX11Asset("libddnatv-graphical.so", File(system, "usr/lib/libddnatv-graphical.so"))
        sharedRuntimeFiles.forEach { (asset, path) -> installX11Asset(asset, File(system, path)) }
        MesaPackages.install(context.assets, system) { packageCommand(it, system) }
        graphicsMarker(system).writeText(graphicsBuild)
    }

    private fun installVirtualCamera(system: File) {
        val camera = File(system, "opt/asl-camera")
        installX11Asset("libasl-camera-v4l2.so", File(camera, "libasl-camera-v4l2.so"))
        val device = File(camera, "devices/video0")
        device.mkdirs()
        File(device, "name").writeText("Android-Camera\n")
        File(device, "dev").writeText("81:0\n")
        val discovery = File(camera, "video4linux")
        discovery.mkdirs()
        val entry = File(discovery, "video0").toPath()
        if (!Files.exists(entry, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            Files.createSymbolicLink(entry, File("../devices/video0").toPath())
        }
    }

    internal fun hasSessionTray(display: Int): Boolean {
        val directory = File(root, "run/asl-wayland-$display")
        return File(directory, "tray-active").isFile || File(directory, "tray-sni-active").isFile
    }

    internal fun syncDesktopLaunchSettings() {
        if (!installed) return
        DesktopLaunchSettings.sync(context, root, applications())
    }

    internal fun desktopInstalled(): Boolean =
        listOf("startplasma-wayland", "kwin_wayland", "plasmashell").all { File(root, "usr/bin/$it").canExecute() } &&
            File(root, "usr/lib/aarch64-linux-gnu/qt5/plugins/platforms/libqwayland-generic.so").isFile

    private val desktopComponentPackages = listOf(
        "pipewire", "wireplumber", "gstreamer1.0-tools", "gstreamer1.0-plugins-good",
        "gstreamer1.0-plugins-bad", "gstreamer1.0-pipewire", "xdg-desktop-portal",
        "kwin-style-aurorae",
    )

    private fun desktopNeedsComponents() = desktopInstalled() && listOf(
        "usr/bin/pipewire", "usr/bin/wireplumber", "usr/bin/gst-launch-1.0",
        "usr/lib/aarch64-linux-gnu/gstreamer-1.0/libgstpipewire.so",
        "usr/lib/aarch64-linux-gnu/gstreamer-1.0/libgstjpeg.so",
        "usr/lib/aarch64-linux-gnu/gstreamer-1.0/libgstjpegformat.so",
        "usr/libexec/xdg-desktop-portal",
        "usr/share/knsrcfiles/aurorae.knsrc",
    ).any { !File(root, it).isFile }

    internal fun installDesktop(onDownloadSize: (Long) -> Unit, onOutput: (String) -> Unit) {
        pipeWire.withPackages(root) { local ->
            installDesktopPackages(local, onDownloadSize, onOutput)
        }
    }

    private fun installDesktopPackages(local: List<String>, onDownloadSize: (Long) -> Unit, onOutput: (String) -> Unit) {
        val packages = local + listOf(
            "plasma-desktop", "plasma-workspace", "kscreen", "systemsettings",
            "plasma-pa", "dolphin", "kio-extras", "konsole", "kate", "ark", "kde-spectacle",
            "xdg-desktop-portal-kde", "xdg-user-dirs", "qtwayland5",
        ) + desktopComponentPackages + kwin.stage(root)
        val apt = AptPackages(this)
        val downloads = try {
            apt.preview(packages, "-o", "Debug::NoLocking=1")
        } catch (_: IllegalStateException) {
            // The estimate is optional. The real transaction reports dependency errors.
            null
        }
        downloads?.let { onDownloadSize(it.sumOf { download -> download.bytes }) }
        val (code, output) = packageCommand(apt.installCommand(
            packages, "-o", "APT::Status-Fd=1", "-o", "DPkg::Lock::Timeout=120",
            "-o", "DPkg::Options::=--path-exclude=/etc/sudoers.d/README",
        ), root, onOutput = onOutput)
        check(code == 0 && desktopInstalled() && !desktopNeedsComponents()) { "桌面组件安装失败\n$output" }
        kwin.finish(root) { arguments -> packageCommand(arguments, root) }
        dev.asl.notifications.LinuxNotifications.start(context)
    }

    internal fun openX11(
        program: List<String>,
        log: File,
        dpi: Int,
        display: Int,
        ibusSocket: String,
        openSocket: String,
        backend: GraphicsBackend,
        dark: Boolean,
        desktopId: String?,
        desktopSize: String?,
    ): Process {
        if (!graphicsReady(root)) installWindowComponents(root)
        installWindowControlDefaults(root)
        linkChineseLanguagePack()
        val machineId = File(root, "etc/machine-id")
        if (!(machineId.takeIf { it.isFile }?.readText()?.trim().orEmpty()).matches(Regex("[0-9a-f]{32}"))) {
            val pending = File.createTempFile(".machine-id", ".tmp", machineId.parentFile)
            pending.writeText(java.util.UUID.randomUUID().toString().replace("-", "") + "\n")
            Os.rename(pending.path, machineId.path)
        }
        val gtk = File(root, "opt/asl-x11/gtk")
        installWindowStyle(gtk, linuxWindowChromeColor(dark))
        val gettext = File(root, "opt/asl-x11/libasl-gettext.so")
        val directory = x11RuntimeDirectory(display)
        File(directory, "application-started").delete()
        File(directory, "application-window-seen").delete()
        installX11Asset("x11-ibus.py", File(directory, "x11-ibus.py"))
        if (backend == GraphicsBackend.AUTO) {
            installX11Asset("gpu-present-probe.py", File(root, "opt/asl-x11/gpu-present-probe.py"))
        }
        val shell = shell(root)
        val graphicalHook = File(root, "usr/lib/libddnatv-graphical.so")
        prepareGraphicalAccount()
        prepareUserDirectories(root)
        val graphics = SessionGraphics(context, directory, backend, desktopSession = desktopSize != null)
        val tpmEnvironment = softwareTpmEnvironment()
        val codec = dev.asl.codec.VideoCodecBridge.acquire(context)
        try {
            val child = ProcessBuilder(shell.command + listOf("/opt/asl-x11/session") + program)
                .directory(shell.directory)
                .redirectErrorStream(true)
                .redirectOutput(log)
                .also {
                    it.environment().putAll(shell.environment)
                    it.environment().putAll(graphics.environment())
                    codec?.let { bridge -> it.environment().putAll(bridge.environment()) }
                    it.environment()["DDNATV_REAL_IDENTITY"] = "1"
                    it.environment()["LD_PRELOAD"] = terminalPreload(root, graphicalHook.path)
                    it.environment()["LOGNAME"] = "asl"
                    val hostname = android.os.Build.MODEL
                        .replace(Regex("[^A-Za-z0-9-]+"), "-").trim('-').take(63).trimEnd('-')
                    if (hostname.isNotEmpty()) {
                        it.environment()["ASL_GUEST_HOSTNAME"] = hostname
                        it.environment()["HOSTNAME"] = hostname
                    }
                    it.environment().putAll(tpmEnvironment)
                    it.environment().putAll(userSessionEnvironment())
                    it.environment()["ASL_GPU_PROBE"] = "/opt/asl-x11/gpu-probe.py"
                    desktopId?.let { id -> it.environment()["ASL_DESKTOP_ID"] = id }
                    desktopSize?.let { size -> it.environment()["ASL_DESKTOP_SIZE"] = size }
                    it.environment()["ASL_OPEN_SOCKET"] = openSocket
                    it.environment()["ASL_IBUS_SOCKET"] = ibusSocket
                    it.environment()["ASL_GETTEXT_LIBRARY"] = gettext.path
                    it.environment()["XDG_RUNTIME_DIR"] = "/run/asl-wayland-$display"
                    it.environment()["WAYLAND_DISPLAY"] = "wayland-0"
                    if (dev.asl.camera.LinuxCamera.enabled(context)) {
                        val environment = it.environment()
                        if (!File("/dev/video0").exists()) {
                            val camera = File(root, "opt/asl-camera")
                            val discovery = File(camera, "video4linux")
                            environment["DDNATV_BINDS"] =
                                "${shell.environment.getValue("DDNATV_BINDS")}|${discovery.path}:/sys/class/video4linux"
                            environment["ASL_CAMERA_V4L2_LIBRARY"] = File(camera, "libasl-camera-v4l2.so").path
                        }
                    }
                    it.environment()["ASL_X11_DISPLAY"] = display.toString()
                    it.environment()["ASL_X11_DPI"] = dpi.toString()
                    it.environment()["ASL_GTK_PREFER_DARK"] = if (dark) "true" else "false"
                }
                .start()
            Thread {
                try { child.waitFor() } finally { graphics.close(); codec?.close() }
            }.start()
            SessionPageCache.watch(root, child)
            return child
        } catch (e: Exception) {
            graphics.close()
            codec?.close()
            throw e
        }
    }

    @Synchronized
    private fun prepareTerminalPrompt(system: File) {
        val bashrc = File(system, "home/asl/.bashrc")
        if (Files.isSymbolicLink(bashrc.toPath())) return
        val customPrompt = Regex("""^\s*(?:(?:export|readonly|declare|local)\s+)?PS1\s*=""")
        val defaultPrompt = "PS1='\\u:\\W\\$ '"
        val homeCheck = """if [[ "." -ef "${'$'}HOME" && "${'$'}PWD" != "${'$'}HOME" ]]; then cd -- "${'$'}HOME"; fi"""
        val lines = if (bashrc.isFile) bashrc.readLines() else emptyList()
        if (homeCheck in lines) return
        if (defaultPrompt in lines) {
            bashrc.appendText("\n" + homeCheck + "\n")
        } else if (lines.none { customPrompt.containsMatchIn(it) }) {
            bashrc.appendText("\n" + homeCheck + "\n" + defaultPrompt + "\n")
        }
    }

    @Synchronized
    private fun prepareUserDirectories(system: File) {
        val home = File(system, "home/asl")
        val config = File(home, ".config/user-dirs.dirs")
        if (Files.exists(config.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        val directories = linkedMapOf(
            "DESKTOP" to "Desktop",
            "DOWNLOAD" to "Downloads",
            "TEMPLATES" to "Templates",
            "PUBLICSHARE" to "Public",
            "DOCUMENTS" to "Documents",
            "MUSIC" to "Music",
            "PICTURES" to "Pictures",
            "VIDEOS" to "Videos",
        )
        val localized = mapOf(
            "DESKTOP" to "桌面", "DOWNLOAD" to "下载", "TEMPLATES" to "模板",
            "PUBLICSHARE" to "公共", "DOCUMENTS" to "文档", "MUSIC" to "音乐",
            "PICTURES" to "图片", "VIDEOS" to "视频",
        )
        val entries = directories.map { (key, standard) ->
            val translated = localized.getValue(key)
            val name = when {
                File(home, standard).isDirectory -> standard
                File(home, translated).isDirectory -> translated
                else -> standard
            }
            val directory = File(home, name)
            check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) {
                "无法创建 Ubuntu 用户目录 $name"
            }
            "XDG_${key}_DIR=\"${'$'}HOME/$name\""
        }
        config.parentFile!!.mkdirs()
        val pending = File.createTempFile(".asl-user-dirs-", ".tmp", config.parentFile)
        try {
            pending.writeText(entries.joinToString("\n", postfix = "\n"))
            if (!Files.exists(config.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) Os.rename(pending.path, config.path)
        } finally {
            pending.delete()
        }
    }

    private fun prepareGraphicalAccount() {
        val uid = android.system.Os.getuid()
        val gid = android.system.Os.getgid()
        for ((name, entry) in mapOf(
            "passwd" to "asl:x:$uid:$gid:ASL:/home/asl:/bin/bash",
            "group" to "asl:x:$gid:",
        )) {
            val accountFile = File(root, "etc/$name")
            val lines = accountFile.readLines()
            if (entry in lines) continue
            val pending = File.createTempFile(".asl-account-", ".tmp", accountFile.parentFile)
            try {
                pending.writeText((lines.filterNot { it.startsWith("asl:") } + entry).joinToString("\n", postfix = "\n"))
                Os.rename(pending.path, accountFile.path)
            } finally {
                pending.delete()
            }
        }
    }

    private fun installPackageTools(system: File) {
        val tools = File(system, "opt/asl-package-tools")
        installX11Asset("package-udevadm", File(tools, "udevadm"), executable = true)
        installX11Asset("asl-admin", File(tools, "asl-admin"), executable = true)

        // Migrate only the image's legacy launchers. sudoedit links to sudo and su delegates to it.
        val old = "/usr/local/bin/droiddeck-root"
        for (name in listOf("sudo", "pkexec")) {
            val file = File(system, "usr/local/bin/$name")
            if (!Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
                file.length() > 16384) continue
            val script = file.readText()
            if (!script.startsWith("#!/bin/bash") || "exec $old " !in script) continue
            val pending = File.createTempFile(".asl-admin-", ".tmp", file.parentFile)
            try {
                pending.writeText(script.replace(old, "/opt/asl-package-tools/asl-admin")
                    .replace("DroidDeck sudo: runs commands as root inside the DroidDeck desktop", "ASL sudo (Ubuntu)")
                    .replace("pkexec version 126 (droiddeck)", "pkexec version 126 (ASL)"))
                Os.chmod(pending.path, Os.stat(file.path).st_mode and 0x1ff)
                Os.rename(pending.path, file.path)
            } finally {
                pending.delete()
            }
        }
    }

    private fun installX11Asset(name: String, destination: File, prefix: String = "", executable: Boolean = false) {
        destination.parentFile?.mkdirs()
        // Another window can still have the old library mapped.
        val pending = File.createTempFile(".asl-x11-", ".tmp", destination.parentFile)
        try {
            context.assets.open("runtime/$name").use { input ->
                pending.outputStream().use { output ->
                    if (prefix.isNotEmpty()) output.write(prefix.encodeToByteArray())
                    input.copyTo(output)
                }
            }
            if (executable) Os.chmod(pending.path, 493)
            Os.rename(pending.path, destination.path)
        } finally {
            pending.delete()
        }
    }

    private fun linkChineseLanguagePack() {
        val languagePack = File(root, "usr/share/locale-langpack/zh_CN/LC_MESSAGES")
        val catalogs = languagePack.listFiles { file -> file.extension == "mo" }.orEmpty()
        if (catalogs.isEmpty()) return
        val target = File(root, "usr/share/locale/zh_CN/LC_MESSAGES").apply { mkdirs() }
        for (catalog in catalogs) {
            val link = File(target, catalog.name).toPath()
            try {
                Files.createSymbolicLink(link, target.toPath().relativize(catalog.toPath()))
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                // Keep translations supplied by the application itself.
            }
        }
    }

    private fun installChinese(system: File) {
        val sources = File(system, "etc/apt/sources.list.d/ubuntu.sources")
        if (sources.isFile) {
            val current = sources.readText()
            val secure = current.replace("http://archive.ubuntu.com/ubuntu/", "https://archive.ubuntu.com/ubuntu/")
                .replace("http://security.ubuntu.com/ubuntu/", "https://security.ubuntu.com/ubuntu/")
            if (secure != current) {
                val pending = File.createTempFile(".ubuntu-sources-", ".tmp", sources.parentFile)
                pending.writeText(secure)
                Os.rename(pending.path, sources.path)
            }
        }
        val (indexCode, indexOutput) = packageCommand(
            listOf("/usr/bin/apt-get", "-o", "APT::Update::Error-Mode=any", "update"), system,
        )
        check(indexCode == 0) { "无法更新 Ubuntu 软件包索引\n$indexOutput" }
        val translations = File(system, "etc/dpkg/dpkg.cfg.d/zz-asl-chinese")
        translations.delete()
        val rules = "/usr/share/locale/zh*/LC_MESSAGES/*.mo"
        val pendingRules = File(system, "etc/dpkg/dpkg.cfg.d/.asl-chinese")
        pendingRules.writeText("path-include=$rules\n")
        val commands = listOf(
            listOf("/usr/bin/apt-get", "-o", "DPkg::Options::=--path-include=$rules", "--no-remove", "--no-install-recommends", "-y", "install",
                "fontconfig", "fonts-wqy-microhei", "language-pack-zh-hans", "language-pack-gnome-zh-hans",
                "ibus", "ibus-gtk3", "gir1.2-ibus-1.0", "at-spi2-core", "gir1.2-atspi-2.0", "gir1.2-gtk-3.0", "python3-gi", "libglib2.0-bin", "libgl1", "libgles2"),
            listOf("/usr/bin/bash", "-c", """
                set -eu
                work=${'$'}(mktemp -d)
                trap 'rm -rf -- "${'$'}work"' EXIT
                cd "${'$'}work"
                # Use locale sources without triggering a glibc upgrade in the Android sandbox.
                apt-get download locales
                dpkg-deb -x ./locales_*.deb data
                mkdir -p /opt/asl-locale/zh_CN.utf8
                I18NPATH="${'$'}work/data/usr/share/i18n" localedef --no-archive -i zh_CN -f UTF-8 /opt/asl-locale/zh_CN.utf8
                printf 'LANG=zh_CN.UTF-8\nLANGUAGE=zh_CN\n' > /etc/default/locale
            """.trimIndent()),
            listOf("/usr/bin/fc-cache", "-f"),
            listOf("/usr/bin/bash", "-c", context.assets.open("runtime/restore-chinese-catalogs")
                .bufferedReader().use { it.readText().replace("\r\n", "\n") }),
            listOf("/usr/bin/bash", "-c", "test \"$(LOCPATH=\"\$1\" LC_ALL=zh_CN.UTF-8 locale charmap)\" = UTF-8 && fc-list :lang=zh-cn | grep -q .", "asl-locale", File(system, "opt/asl-locale").path),
        )
        for (command in commands) {
            val (code, output) = packageCommand(command, system)
            check(code == 0) { "中文支持配置失败（${command.first()}）\n$output" }
        }
        Os.rename(pendingRules.path, translations.path)
        File(system, ".asl-zh-cn").createNewFile()
    }

    internal fun packageFor(application: LinuxApplication): String? {
        val (code, output) = packageCommand(listOf("/usr/bin/dpkg-query", "-S", "--", application.desktopFile))
        if (code != 0) return null
        return output.lineSequence()
            .filter { it.substringAfter(": ") == application.desktopFile }
            .map { it.substringBefore(": ") }
            .singleOrNull()?.takeIf { it.matches(Regex("[a-z0-9][a-z0-9+.-]+(:[a-z0-9-]+)?")) }
    }

    internal fun uninstall(packageName: String): Pair<Int, String> =
        packageCommand(listOf("/usr/bin/dpkg", "--remove", "--", packageName)).also { result ->
            if (result.first == 0) DesktopLaunchSettings.refresh(this)
        }

    internal fun installApplicationPackages(command: List<String>): Pair<Int, String> =
        packageCommand(command).also { result ->
            if (result.first == 0) DesktopLaunchSettings.refresh(this)
        }

    internal fun packageCommand(arguments: List<String>): Pair<Int, String> = packageCommand(arguments, root)

    internal fun packageCommand(arguments: List<String>, captureAll: Boolean): Pair<Int, String> =
        packageCommand(arguments, root, captureAll)

    private fun packageCommand(
        arguments: List<String>,
        system: File,
        captureAll: Boolean = false,
        onOutput: ((String) -> Unit)? = null,
    ): Pair<Int, String> {
        if (!File(system, "opt/asl-package-tools/asl-admin").canExecute()) installPackageTools(system)
        val shell = shell(system)
        val process = ProcessBuilder(shell.command + listOf("--noprofile", "--norc", "/opt/asl-package-tools/asl-admin") + arguments)
            .directory(shell.directory)
            .redirectErrorStream(true)
            .also {
                it.environment().putAll(shell.environment)
                it.environment()["PATH"] = "/opt/asl-package-tools:/usr/local/sbin:/usr/sbin:/sbin:/usr/local/bin:/usr/bin:/bin"
                it.environment()["DEBIAN_FRONTEND"] = "noninteractive"
                it.environment()["LC_ALL"] = "C"
            }.start()
        process.outputStream.close()
        val output = process.inputStream.bufferedReader().useLines { lines ->
            val tail = ArrayDeque<String>()
            lines.forEach { line ->
                onOutput?.invoke(line)
                if (!captureAll && tail.size == 40) tail.removeFirst()
                tail.addLast(line)
            }
            tail.joinToString("\n")
        }
        return process.waitFor() to output
    }

    internal fun startPulseClient(vararg arguments: String): Process {
        val shell = shell(root)
        return ProcessBuilder(
            shell.command + listOf("--noprofile", "--norc", "-c", "exec /usr/bin/pactl \"\$@\"", "asl-audio") + arguments,
        ).directory(shell.directory)
            .redirectError(File("/dev/null"))
            .also {
                it.environment().putAll(shell.environment)
                it.environment()["LC_ALL"] = "C"
            }.start()
    }

    internal fun startCameraPublisher(): Process {
        installX11Asset("camera-stream.py", File(root, "opt/asl-camera/stream.py"))
        installX11Asset("camera-pipewire", File(root, "opt/asl-camera/pipewire"))
        installX11Asset("camera-session", File(root, "opt/asl-camera/session"))
        installX11Asset("camera-demand.py", File(root, "opt/asl-camera/demand.py"))
        val shell = shell(root)
        return ProcessBuilder(shell.command + listOf("/opt/asl-camera/session"))
            .directory(shell.directory)
            .redirectErrorStream(true)
            .redirectOutput(File(context.filesDir, "camera-pipewire.log"))
            .also { it.environment().putAll(shell.environment) }
            .start()
    }

    internal fun startNotificationBus(log: File): Process {
        val script = File(root, "opt/asl-x11/linux-notifications.py")
        script.parentFile.mkdirs()
        installX11Asset("linux-notifications.py", script)
        File(root, "opt/asl-x11/gtk").mkdirs()
        installPortalConfiguration(root)
        val shell = shell(root)
        return ProcessBuilder(shell.command + listOf(
            "-c", """
                coproc BUS { exec dbus-daemon --session --address="${'$'}DBUS_SESSION_BUS_ADDRESS" --nofork --print-address; }
                bus_pid=${'$'}BUS_PID
                read -r address <&"${'$'}{BUS[0]}" || exit 1
                trap 'kill "${'$'}bus_pid" 2>/dev/null || true' EXIT
                trap 'exit 0' TERM INT
                /usr/bin/python3 /opt/asl-x11/linux-notifications.py
            """.trimIndent().replace("\\$", "$"),
        )).directory(shell.directory).redirectError(log).also {
            it.environment().putAll(shell.environment)
        }.start()
    }

    internal fun startSharedMedia(): Process? {
        if (!File(root, "usr/bin/pipewire").canExecute() ||
            !File(root, "usr/bin/wireplumber").canExecute()) return null
        val shell = shell(root)
        return ProcessBuilder(shell.command + listOf(
            "-c", """
                set -e
                mkdir -p -m 700 "${'$'}PIPEWIRE_RUNTIME_DIR"
                export XDG_RUNTIME_DIR="${'$'}PIPEWIRE_RUNTIME_DIR"
                for ((attempt=0; attempt<50; attempt++)); do
                    if dbus-send --session --print-reply --dest=org.freedesktop.DBus / org.freedesktop.DBus.GetId >/dev/null 2>&1; then break; fi
                    sleep .1
                done
                pipewire &
                pw_pid=${'$'}!
                trap 'kill "${'$'}pw_pid" ${'$'}{wp_pid:+"${'$'}wp_pid"} 2>/dev/null || true; wait || true' EXIT
                trap 'exit 0' TERM INT
                for ((attempt=0; attempt<50; attempt++)); do
                    if pw-cli info 0 >/dev/null 2>&1; then break; fi
                    kill -0 "${'$'}pw_pid" || exit 1
                    sleep .1
                done
                pw-cli info 0 >/dev/null
                wireplumber &
                wp_pid=${'$'}!
                wait -n
            """.trimIndent(),
        )).directory(shell.directory).redirectErrorStream(true)
            .redirectOutput(File(context.filesDir, "linux-media.log"))
            .also { it.environment().putAll(shell.environment) }.start()
    }

    private fun terminalPreload(system: File, hook: String): String {
        val compat = File(system, "usr/lib/libasl-terminal-compat.so")
        return if (compat.isFile) "$hook:${compat.path}" else hook
    }

    @Synchronized
    private fun syncTimeZone(system: File): String? {
        val zone = java.util.TimeZone.getDefault().id
        if (!zone.matches(Regex("[A-Za-z0-9_+/-]+")) ||
            !File(system, "usr/share/zoneinfo/$zone").isFile) return null

        val localTime = File(system, "etc/localtime")
        val target = "../usr/share/zoneinfo/$zone"
        val existing = try {
            Os.readlink(localTime.path)
        } catch (_: android.system.ErrnoException) {
            null
        }
        if (existing != target) {
            val pending = File.createTempFile(".localtime-", ".tmp", localTime.parentFile)
            try {
                check(pending.delete())
                Os.symlink(target, pending.path)
                Os.rename(pending.path, localTime.path)
            } finally {
                pending.delete()
            }
        }

        val timezone = File(system, "etc/timezone")
        // Older images can contain an empty directory at the legacy timezone path.
        if (timezone.isDirectory) timezone.delete()
        if (!timezone.isDirectory && (!timezone.isFile || timezone.readText().trim() != zone)) {
            timezone.writeText("$zone\n")
        }
        return zone
    }

    private fun shell(system: File): Shell {
        val timezone = syncTimeZone(system)
        UbuntuDns.refresh(context, system)
        // Android restricts its /dev/shm. Share an app-private directory across Linux sessions.
        val sharedMemory = File(system, "run/asl-shm")
        check(sharedMemory.mkdirs() || sharedMemory.isDirectory) { "Unable to prepare Linux /dev/shm" }
        val deviceBinds = "${sharedMemory.path}:/dev/shm|/dev:/dev|/proc:/proc|/sys:/sys"
        val baseBinds = if (Environment.isExternalStorageManager()) {
            File(system, "mnt/android").mkdirs()
            "$deviceBinds|${Environment.getExternalStorageDirectory().path}:/mnt/android"
        } else {
            deviceBinds
        }
        val pciPath = "/sys/bus/pci/devices"
        val pciDevices = File(pciPath).listFiles()
        val pciUnreadable = if (pciDevices == null) {
            try {
                Os.stat(pciPath)
                true
            } catch (error: android.system.ErrnoException) {
                error.errno == android.system.OsConstants.EACCES
            }
        } else {
            pciDevices.any { !File(it, "vendor").canRead() }
        }
        // As in DroidDeck, unreadable host PCI sysfs must not abort libpci's GPU probe.
        val binds = if (pciUnreadable) {
            val empty = File(system, "run/asl-empty-pci").apply { mkdirs() }
            "$baseBinds|${empty.path}:$pciPath"
        } else baseBinds
        val loader = listOf("usr/lib/ld-linux-aarch64.so.1", "lib/ld-linux-aarch64.so.1").map { File(system, it) }.first { it.isFile }
        val shell = File(system, "usr/bin/bash")
        val exec = File(context.applicationInfo.nativeLibraryDir, "libddexec.so")
        val libraryPath = listOf("usr/lib", "usr/lib/aarch64-linux-gnu", "usr/local/lib").joinToString(":") { File(system, it).path }
        val chinese = File(system, ".asl-zh-cn").isFile
        val staticMapper = File(exec.parentFile, "libproot.so")
        val staticLoader = File(exec.parentFile, "libproot-loader.so")
        val staticElfEnvironment = if (staticMapper.isFile && staticLoader.isFile) {
            val privateTemp = File(context.cacheDir, "static-elf").apply { mkdirs() }
            mapOf(
                "DDNATV_STATIC_MAPPER" to staticMapper.path,
                "PROOT_LOADER" to staticLoader.path,
                "PROOT_TMP_DIR" to privateTemp.path,
            )
        } else emptyMap()
        return Shell(
            listOf(exec.path, loader.path, loader.name, "--library-path", libraryPath, "--argv0", "bash", shell.path),
            File(system, "home/asl"),
            mapOf(
                "DDNATV_ROOT" to system.path,
                "DDNATV_EXEC" to exec.path,
                "DDNATV_REAL_EXE" to shell.path,
                "DDNATV_BINDS" to binds,
                "LD_PRELOAD" to terminalPreload(system, File(system, "usr/lib/libddnatv-hook.so").path),
                // The guest loader must see the private companion libraries used by these distro modules.
                "LD_LIBRARY_PATH" to listOf("pulseaudio", "libproxy").joinToString(":") {
                    File(system, "usr/lib/aarch64-linux-gnu/$it").path
                },
                "PATH" to "/usr/local/bin:/usr/bin:/bin:/home/asl/.local/bin",
                "PIPEWIRE_RUNTIME_DIR" to "/run/asl-camera",
                "PIPEWIRE_REMOTE" to "/run/asl-camera/pipewire-0",
                "ASL_CAMERA_SOCKET" to "${context.packageName}-camera",
                "ASL_SENSOR_SOCKET" to "${context.packageName}-motion-sensors",
                "PULSE_SERVER" to "unix:" + dev.asl.audio.LinuxAudioOutput.socket(context).path,
                "DBUS_SESSION_BUS_ADDRESS" to "unix:abstract=${context.packageName}-${context.applicationInfo.uid}-ubuntu-session",
                "HOME" to "/home/asl", "PWD" to "/home/asl", "SHELL" to "/bin/bash", "XDG_CURRENT_DESKTOP" to "ASL", "USER" to "asl", "TERM" to "xterm-256color",
                "LANG" to (if (chinese) "zh_CN.UTF-8" else "C.UTF-8"), "TMPDIR" to "/tmp",
            ) + staticElfEnvironment + listOfNotNull(timezone?.let { "TZ" to it }).toMap() + if (chinese) mapOf("LANGUAGE" to "zh_CN", "LOCPATH" to File(system, "opt/asl-locale").path) else emptyMap(),
        )
    }
}

