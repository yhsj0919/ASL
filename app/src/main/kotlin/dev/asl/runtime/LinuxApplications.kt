package dev.asl.runtime

import java.io.File
import java.util.Locale

internal data class LinuxApplication(val id: String, val name: String, val command: List<String>, val icon: File?, val mimeTypes: Set<String>, val desktopFile: String, val newWindowCommand: List<String>? = null)

internal class LinuxApplications(private val root: File) {
    fun list(includeProtocolHandlers: Boolean = false): List<LinuxApplication> {
        val seen = mutableSetOf<String>()
        return sequenceOf("home/asl/.local/share", "usr/local/share", "usr/share")
            .flatMap { base ->
                val directory = File(root, "$base/applications")
                directory.walkTopDown().filter { it.isFile && it.extension == "desktop" }
                    .sortedBy { it.path }.map { it.relativeTo(directory).invariantSeparatorsPath.replace('/', '-') to it }
            }
            .filter { (id, _) -> seen.add(id) }
            .mapNotNull { (id, file) -> read(id, file, includeProtocolHandlers) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
    }

    private fun read(id: String, file: File, includeProtocolHandlers: Boolean): LinuxApplication? {
        val lines = file.readLines()
        val fields = lines.dropWhile { it.trim() != "[Desktop Entry]" }.drop(1)
            .takeWhile { !it.trimStart().startsWith('[') }
            .filter { '=' in it && !it.trimStart().startsWith('#') }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        if (fields["Type"] != "Application" || listOf("Hidden", "Terminal").any { fields[it] == "true" }) return null
        if (fields["NoDisplay"] == "true" && (!includeProtocolHandlers ||
                fields["MimeType"].orEmpty().split(';').none { it.startsWith("x-scheme-handler/") })) return null
        if (fields.containsKey("OnlyShowIn") || fields["NotShowIn"]?.split(';')?.contains("ASL") == true) return null
        val language = Locale.getDefault()
        val locale = "${language.language}_${language.country}"
        val name = fields["Name[$locale]"] ?: fields["Name[${language.language}]"] ?: fields["Name"] ?: return null
        val exec = fields["Exec"] ?: return null
        if (id.startsWith("asl-open-") && exec.startsWith("/usr/bin/python3 /opt/asl-x11/open-target.py ")) return null
        if (fields["TryExec"]?.let { executable(it) == null } == true) return null
        val desktopFile = "/" + file.relativeTo(root).invariantSeparatorsPath
        val command = command(exec, name, desktopFile, fields["Icon"]) ?: return null
        val action = fields["Actions"].orEmpty().split(';').firstOrNull {
            it.replace("-", "").replace("_", "").equals("newwindow", ignoreCase = true)
        }
        val actionExec = action?.let {
            lines.dropWhile { line -> line.trim() != "[Desktop Action $it]" }.drop(1)
                .takeWhile { line -> !line.trimStart().startsWith('[') }
                .firstOrNull { line -> line.startsWith("Exec=") }?.substringAfter('=')
        }
        val newWindow = actionExec?.let { command(it, name, desktopFile, fields["Icon"]) }
            ?: if (id == "org.xfce.mousepad.desktop") command + "--disable-server" else null
        return LinuxApplication(id, name, command, fields["Icon"]?.let(::icon),
            fields["MimeType"].orEmpty().split(';').filter { it.isNotEmpty() }.toSet(), desktopFile, newWindow)
    }

    private fun command(exec: String, name: String, desktopFile: String, iconName: String?): List<String>? {
        val tokens = splitLaunchArguments(exec) ?: return null
        val program = tokens.firstOrNull()?.let(::executable) ?: return null
        val args = tokens.drop(1).flatMap {
            when (it) {
                "%f", "%F", "%u", "%U", "%d", "%D", "%n", "%N", "%v", "%m" -> emptyList()
                "%c" -> listOf(name)
                "%k" -> listOf(desktopFile)
                "%i" -> iconName?.let { icon -> listOf("--icon", icon) }.orEmpty()
                else -> {
                    val literal = it.replace("%%", "%")
                    if ('%' in it.replace("%%", "")) return null
                    listOf(literal)
                }
            }
        }
        return listOf(program) + args
    }

    private fun executable(name: String): String? {
        val candidates = if (name.startsWith('/')) listOf(name)
            else listOf("/usr/local/bin/$name", "/usr/bin/$name", "/bin/$name")
        return candidates.firstOrNull { File(root, it.removePrefix("/")).canExecute() }
    }

    private fun icon(name: String): File? {
        val paths = if (name.startsWith('/')) listOf(name.removePrefix("/")) else listOf(
            "usr/share/icons/hicolor/48x48/apps/$name.png",
            "usr/share/icons/hicolor/64x64/apps/$name.png",
            "usr/share/pixmaps/$name.png",
            "usr/share/icons/hicolor/scalable/apps/$name.svg",
            "usr/share/pixmaps/$name.svg",
        )
        return paths.asSequence().map { File(root, it) }.firstOrNull { it.isFile }
    }
}

internal fun splitLaunchArguments(value: String): List<String>? {
    val tokens = mutableListOf<String>()
    val token = StringBuilder()
    var quoted = false
    var escaped = false
    var started = false
    for (char in value) {
        when {
            escaped -> { token.append(char); escaped = false }
            char == '\\' -> { escaped = true; started = true }
            char == '"' -> { quoted = !quoted; started = true }
            char.isWhitespace() && !quoted -> if (started) {
                tokens += token.toString()
                token.clear()
                started = false
            }
            else -> { token.append(char); started = true }
        }
    }
    if (quoted || escaped) return null
    if (started) tokens += token.toString()
    return tokens
}

internal fun launchExecutableIndex(command: List<String>): Int? {
    val first = command.firstOrNull() ?: return null
    if (first.substringAfterLast('/') != "env") return 0
    return (1 until command.size).firstOrNull { !environmentAssignment.matches(command[it]) }
        ?.takeUnless { command[it].startsWith('-') }
}

private val environmentAssignment = Regex("[A-Za-z_][A-Za-z0-9_]*=.*", RegexOption.DOT_MATCHES_ALL)

internal fun defaultsToSandboxCompatibility(root: File, command: List<String>): Boolean {
    val index = launchExecutableIndex(command) ?: return false
    val executable = command[index]
    if (executable.substringAfterLast('/') in setOf(
        "google-chrome", "google-chrome-stable", "google-chrome-beta", "google-chrome-unstable",
        "chromium", "chromium-browser",
        "brave-browser", "brave-browser-stable", "brave-browser-beta", "brave-browser-nightly",
        "microsoft-edge", "microsoft-edge-stable", "microsoft-edge-beta", "microsoft-edge-dev",
        "vivaldi", "vivaldi-stable", "vivaldi-snapshot",
    )) return true

    val directory = executableDirectory(root, executable) ?: return false
    // Packaged Chromium apps can have a symlink to a launcher beside the browser resources.
    return File(directory, "chrome_100_percent.pak").isFile &&
        File(directory, "resources.pak").isFile &&
        (File(directory, "browser_crashpad_handler").isFile ||
            File(directory, "chrome_crashpad_handler").isFile)
}

private fun executableDirectory(root: File, executable: String): File? {
    val paths = if (executable.startsWith('/')) listOf(executable)
        else listOf("/usr/local/bin/$executable", "/usr/bin/$executable", "/bin/$executable")
    val entry = paths.asSequence().map { File(root, it.removePrefix("/")) }
        .firstOrNull { it.isFile && it.canExecute() } ?: return null
    return try {
        val resolved = entry.toPath().toRealPath()
        if (!resolved.startsWith(root.toPath().toRealPath())) return null
        resolved.parent.toFile()
    } catch (_: java.io.IOException) {
        return null
    }
}

internal fun chromiumDesktopImeArguments(
    root: File, command: List<String>, options: List<String>,
): List<String> {
    val index = launchExecutableIndex(command) ?: return emptyList()
    val arguments = command.drop(index + 1).takeWhile { it != "--" } + options.takeWhile { it != "--" }
    if (arguments.any { it == "--disable-wayland-ime" ||
            it == "--ozone-platform" || it.startsWith("--ozone-platform=") }) return emptyList()
    if (!defaultsToSandboxCompatibility(root, command)) return emptyList()
    return listOf("--ozone-platform=wayland", "--enable-wayland-ime", "--wayland-text-input-version=3",
        "--force-renderer-accessibility").filter { flag ->
        arguments.none { it.substringBefore('=') == flag.substringBefore('=') }
    }
}
