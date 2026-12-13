package dev.asl.runtime

internal data class AptPackageMatch(val name: String, val description: String)

internal data class AptDownload(val uri: String, val archive: String, val bytes: Long) {
    val name get() = archive.substringBefore('_')
}

internal class AptPackages(private val runtime: UbuntuRuntime) {
    fun search(query: String): List<AptPackageMatch> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val patterns = words.map { word ->
            buildString {
                for (char in word) {
                    if (char in ".^$*+?()[]{}|\\") append('\\')
                    append(char)
                }
            }
        }
        val (status, output) = runtime.packageCommand(
            listOf("/usr/bin/apt-cache", "--names-only", "search", "--") + patterns, captureAll = true,
        )
        check(status == 0) { "软件包搜索失败\n$output" }
        return output.lineSequence().mapNotNull { line ->
            val name = line.substringBefore(" - ")
            if (" - " !in line || !packageName.matches(name)) null
            else AptPackageMatch(name, line.substringAfter(" - "))
        }.distinctBy { it.name }.sortedWith(compareBy<AptPackageMatch> {
            when {
                it.name.equals(query.trim(), ignoreCase = true) -> 0
                it.name.startsWith(query.trim(), ignoreCase = true) -> 1
                else -> 2
            }
        }.thenBy { it.name }).take(101).toList()
    }

    fun preview(packages: List<String>, vararg options: String): List<AptDownload> {
        val (code, output) = runtime.packageCommand(installCommand(packages, "--print-uris", *options), captureAll = true)
        check(code == 0) { "当前索引无法解析软件包依赖。可以刷新索引后重试。\n$output" }
        val download = Regex("""^'([^']+)'[ \t]+(\S+)[ \t]+([0-9]+)(?:[ \t]+.*)?$""")
        return output.lineSequence().filter { it.startsWith("'") }.mapNotNull { line ->
            val fields = checkNotNull(download.matchEntire(line)) { "无法读取 APT 下载方案\n$line" }
            val (uri, filename, size) = fields.destructured
            if (uri.substringBefore(':') in setOf("file", "copy", "store")) null
            else AptDownload(uri, filename, size.toLong())
        }.distinct().sortedWith(compareBy<AptDownload> { it.uri }.thenBy { it.archive }).toList()
    }

    fun installNamed(name: String, downloadsAllowed: Boolean) {
        require(packageName.matches(name))
        val options = if (downloadsAllowed) emptyArray() else arrayOf("--no-download")
        val (status, output) = runtime.installApplicationPackages(installCommand(listOf(name), *options))
        check(status == 0) { "安装 $name 失败\n$output" }
    }

    fun installCommand(packages: List<String>, vararg options: String): List<String> =
        listOf("/usr/bin/apt-get", "-o", "DPkg::Lock::Timeout=120", *options, "--no-remove", "--no-install-recommends", "-y", "install") + packages

    private companion object {
        val packageName = Regex("[a-z0-9][a-z0-9+.-]+")
    }
}
