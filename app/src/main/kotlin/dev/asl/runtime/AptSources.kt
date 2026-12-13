package dev.asl.runtime

import android.system.Os
import java.io.File
import java.net.URI

internal enum class UbuntuMirror(val label: String, val host: String) {
    OFFICIAL("Ubuntu 官方", "archive.ubuntu.com"),
    USTC("中国科大镜像", "mirrors.ustc.edu.cn"),
    TUNA("清华大学镜像", "mirrors.tuna.tsinghua.edu.cn"),
}

internal class AptSources(root: File, private val command: (List<String>) -> Pair<Int, String>) {
    private val ubuntu = File(root, "etc/apt/sources.list.d/ubuntu.sources")
    private val extra = File(ubuntu.parentFile, "asl-custom.list")
    private val mirrorUri = Regex("""https?://(?:archive\.ubuntu\.com|security\.ubuntu\.com|ports\.ubuntu\.com|mirrors\.ustc\.edu\.cn|mirrors\.tuna\.tsinghua\.edu\.cn)/(ubuntu(?:-ports)?)/?(?=\s|$)""")
    private val uriField = Regex("""(?m)^URIs:[^\r\n]*(?:\r?\n[ \t]+[^\r\n]+)*""")

    fun addresses(): List<String> = if (ubuntu.isFile) uriField.findAll(ubuntu.readText())
        .flatMap { it.value.substringAfter(':').trim().split(Regex("\\s+")).asSequence() }.distinct().toList()
    else emptyList()

    fun custom(): List<String> = if (extra.isFile) extra.readLines().filter { it.startsWith("deb ") } else emptyList()

    @Synchronized
    fun select(mirror: UbuntuMirror) {
        val current = ubuntu.readText()
        check(uriField.findAll(current).any { mirrorUri.containsMatchIn(it.value) }) { "未找到可切换的 Ubuntu 镜像" }
        val stanzas = Regex("""(?m)^(?:[^\r\n]+(?:\r?\n|$))+""")
        val updated = stanzas.replace(current) { stanza ->
            val security = Regex("""(?m)^Suites:[ \t]+(?:\S+-security[ \t]*)+\r?$""").containsMatchIn(stanza.value)
            uriField.replace(stanza.value) { field ->
                mirrorUri.replace(field.value) { uri ->
                    val path = uri.groupValues[1]
                    val host = when {
                        mirror != UbuntuMirror.OFFICIAL -> mirror.host
                        path == "ubuntu-ports" -> "ports.ubuntu.com"
                        security -> "security.ubuntu.com"
                        else -> mirror.host
                    }
                    "https://$host/$path/"
                }
            }
        }
        if (updated != current) write(ubuntu, updated)
    }

    @Synchronized
    fun add(input: String) {
        val line = input.trim()
        val fields = Regex("""deb \[(?:arch=arm64 )?signed-by=/(?:etc/apt/keyrings|usr/share/keyrings)/[A-Za-z0-9_.+-]+\.(?:asc|gpg)\] (\S+) ([A-Za-z0-9_.+/-]+)(?: ([A-Za-z0-9_.+-]+(?: [A-Za-z0-9_.+-]+)*))?""").matchEntire(line)
        require(fields != null) { "请输入含 signed-by 密钥路径的单行 deb 源" }
        val url = URI(fields.groupValues[1])
        require(url.scheme in listOf("http", "https") && url.host != null && url.userInfo == null && url.fragment == null) {
            "请输入有效的 HTTP 或 HTTPS 仓库地址"
        }
        require(fields.groupValues[2].endsWith("/") == fields.groupValues[3].isEmpty()) {
            "普通仓库须填写组件，平面仓库须以 / 结束发行套件"
        }
        val entries = custom()
        require(line !in entries) { "此软件源已添加" }
        save(entries + line)
    }

    @Synchronized
    fun remove(line: String) = save(custom().filterNot { it == line })

    @Synchronized
    fun refresh() {
        val update = listOf("/usr/bin/apt-get", "-o", "APT::Update::Error-Mode=any")
        val first = command(update + "update")
        // A mirror can briefly serve a stale compressed index alongside a newer signed Release.
        val (status, output) = if (first.first != 0 &&
            ("File has unexpected size" in first.second || "Hash Sum mismatch" in first.second)
        ) {
            command(update + listOf("-o", "Acquire::CompressionTypes::Order::=uncompressed", "update"))
        } else first
        check(status == 0) { "刷新软件包索引失败\n$output" }
    }

    private fun save(lines: List<String>) = write(extra, lines.joinToString("\n", postfix = "\n"))

    private fun write(file: File, data: String) {
        val pending = File.createTempFile(".asl-apt-", ".tmp", file.parentFile)
        try {
            pending.writeText(data)
            Os.chmod(pending.path, 420)
            Os.rename(pending.path, file.path)
        } finally {
            pending.delete()
        }
    }
}
