package dev.asl.files

import android.content.Context
import dev.asl.runtime.LinuxApplication
import java.util.Locale
import java.io.File
import android.system.Os

internal class FileAssociations(private val context: Context) {
    private val preferences = context.getSharedPreferences("file_associations", Context.MODE_PRIVATE)

    fun get(key: String): String? = preferences.getString(storageKey(key), null)

    fun set(key: String, applicationId: String?) {
        val updated = savedKeys().associateWith(::get).toMutableMap()
        if (applicationId == null) updated.remove(key) else updated[key] = applicationId
        writeLinuxDefaults(updated)
        preferences.edit().putString(storageKey(key), applicationId).apply()
    }

    fun syncLinuxDefaults() {
        val keys = savedKeys()
        writeLinuxDefaults(keys.associateWith(::get))
    }

    fun savedKeys(): Set<String> = preferences.all.keys.map { if (it == "text") "text/*" else it }.toSet()

    private fun writeLinuxDefaults(associations: Map<String, String?>) {
        val directory = File(context.filesDir, "ubuntu/home/asl/.config").apply { mkdirs() }
        val fusion = StringBuilder().appendLine("[Default Applications]")
        val desktop = StringBuilder().appendLine("[Default Applications]")
        for ((key, id) in associations.toSortedMap()) {
            if (id == null || '/' !in key || key.endsWith("/*")) continue
            val target = if (key.startsWith("x-scheme-handler/") || key == "inode/directory") writeRelay(key, id) else id
            fusion.appendLine("$key=$target;")
            // KDE resolves the same selection through its own desktop entries and window manager.
            desktop.appendLine("$key=$id;")
            if (key == browserType && secureBrowserType !in associations) {
                fusion.appendLine("$secureBrowserType=$target;")
                desktop.appendLine("$secureBrowserType=$id;")
            }
        }
        if (browserType !in associations) {
            val relay = writeRelay(browserType, "")
            fusion.appendLine("$browserType=$relay;")
            if (secureBrowserType !in associations) fusion.appendLine("$secureBrowserType=$relay;")
        }
        val protocolHandlers = dev.asl.runtime.UbuntuRuntime(context).applications(includeProtocolHandlers = true)
            .flatMap { app -> app.mimeTypes.map { type -> type to app.id } }
            .groupBy({ it.first }, { it.second })
        for ((type, ids) in protocolHandlers.toSortedMap()) {
            if (!type.startsWith("x-scheme-handler/") || normalizeKey(type) != type ||
                type in associations || type in setOf(browserType, secureBrowserType, "x-scheme-handler/mailto") ||
                type.removePrefix("x-scheme-handler/").startsWith("asl")) continue
            val handler = ids.distinct().singleOrNull().orEmpty()
            fusion.appendLine("$type=${writeRelay(type, handler)};")
        }
        writeDefaults(File(directory, "asl-mimeapps.list"), fusion.toString())
        writeDefaults(File(directory, "asl-kde-defaults/kde-mimeapps.list"), desktop.toString())
    }

    private fun writeDefaults(destination: File, content: String) {
        val directory = checkNotNull(destination.parentFile).apply { mkdirs() }
        val pending = File.createTempFile(".asl-mimeapps-", ".list", directory)
        try {
            pending.writeText(content)
            Os.rename(pending.path, destination.path)
        } finally {
            pending.delete()
        }
    }

    private fun writeRelay(type: String, id: String): String {
        val suffix = type.substringAfter('/')
        val name = "asl-open-$suffix.desktop"
        val applications = File(context.filesDir, "ubuntu/home/asl/.local/share/applications").apply { mkdirs() }
        val encoded = id.encodeToByteArray().joinToString("") { "%02x".format(it.toInt() and 255) }
        val types = if (type == browserType) "$browserType;$secureBrowserType;" else "$type;"
        val pending = File.createTempFile(".asl-open-", ".desktop", applications)
        try {
            pending.writeText(
                "[Desktop Entry]\nType=Application\nName=ASL default handler\nNoDisplay=true\n" +
                    "Exec=/usr/bin/python3 /opt/asl-x11/open-target.py ${encoded.ifEmpty { "-" }} %u\nMimeType=$types\n",
            )
            Os.rename(pending.path, File(applications, name).path)
        } finally {
            pending.delete()
        }
        return name
    }

    private fun storageKey(key: String) = if (key == "text/*") "text" else key

    fun resolve(apps: List<LinuxApplication>, mime: String, name: String): LinuxApplication? {
        val normalized = mime.substringBefore(';').trim().lowercase(Locale.ROOT)
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val keys = listOfNotNull(
            extension.takeIf { it.isNotEmpty() }?.let { ".$it" },
            normalized,
            normalized.substringBefore('/') + "/*",
        )
        for (key in keys) {
            val preferred = get(key)
            apps.firstOrNull { it.id == preferred }?.let { return it }
        }
        return apps.firstOrNull { normalized in it.mimeTypes }
            ?: if (normalized.startsWith("text/")) apps.firstOrNull { "text/plain" in it.mimeTypes } else null
    }

    companion object {
        const val browserType = "x-scheme-handler/http"
        const val secureBrowserType = "x-scheme-handler/https"

        fun normalizeKey(value: String): String? {
            val key = value.trim().lowercase(Locale.ROOT)
            if (key.matches(Regex("[a-z0-9][a-z0-9.+_-]*/(?:[a-z0-9][a-z0-9.+_-]*|\\*)"))) return key
            val extension = key.removePrefix(".")
            return extension.takeIf { it.matches(Regex("[a-z0-9][a-z0-9_+-]{0,31}")) }?.let { ".$it" }
        }
    }
}
