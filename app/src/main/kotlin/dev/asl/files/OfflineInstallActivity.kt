package dev.asl.files

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.asl.runtime.AptDownload
import dev.asl.runtime.UbuntuRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import java.io.File
import java.nio.file.Files

class OfflineInstallActivity : ComponentActivity() {
    private enum class Operation { INSTALL, UPDATE, CURRENT, OLDER }

    private data class Package(
        val file: File,
        val name: String,
        val version: String,
        val architecture: String,
        val installedVersion: String?,
        val operation: Operation,
    ) {
        val guestPath get() = "/.asl-packages/${file.name}/package.deb"
    }

    private lateinit var runtime: UbuntuRuntime
    private var selected = emptyList<Package>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = UbuntuRuntime(applicationContext)
        setContent {
            MiuixTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                var packages by remember { mutableStateOf(selected) }
                var plan by remember { mutableStateOf<List<AptDownload>?>(null) }
                var progress by remember { mutableStateOf<String?>(null) }
                var result by remember { mutableStateOf<String?>(null) }
                var adding by remember { mutableStateOf(false) }
                val busy = progress != null
                val scope = rememberCoroutineScope()

                fun run(label: String, action: suspend () -> Unit) {
                    if (progress != null) return
                    progress = label
                    result = null
                    scope.launch {
                        try {
                            action()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            result = error.localizedMessage ?: "软件包操作失败"
                        } finally {
                            progress = null
                        }
                    }
                }

                fun inspectSelection(uris: List<Uri>, append: Boolean) {
                    if (uris.isEmpty()) return
                    run("正在读取软件包并检查依赖…") {
                        packages = withContext(Dispatchers.IO) { select(uris, append) }
                        plan = null
                        if (packages.installable()) {
                            plan = withContext(Dispatchers.IO) { downloadsFor(packages) }
                        }
                    }
                }

                BackHandler(enabled = busy) {}
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
                    inspectSelection(it, adding)
                }
                LaunchedEffect(Unit) {
                    intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "content" }
                        ?.let { inspectSelection(listOf(it), append = false) }
                }
                val primary = packages.firstOrNull()
                val updating = packages.any { it.operation == Operation.UPDATE }
                FileDialogPanel(
                    if (updating) "离线更新" else "离线安装",
                    Modifier.width(460.dp),
                    actions = {
                        Button(enabled = !busy, onClick = { finish() }) { Text("关闭") }
                        if (packages.installable()) {
                            val confirmed = plan
                            if (confirmed == null) {
                                Button(enabled = !busy, onClick = {
                                    run("正在刷新索引并检查依赖…") {
                                        plan = withContext(Dispatchers.IO) {
                                            runtime.aptSources.refresh()
                                            downloadsFor(packages)
                                        }
                                    }
                                }) { Text("刷新索引并重试") }
                            } else {
                                Button(enabled = !busy, onClick = {
                                    run("正在重新核对软件包…") {
                                        plan = null
                                        val current = withContext(Dispatchers.IO) { downloadsFor(packages) }
                                        plan = current
                                        if (current != confirmed) {
                                            result = "依赖方案已变化，请核对后确认。"
                                        } else {
                                            progress = if (current.isEmpty()) "正在安装…" else "正在下载依赖并安装…"
                                            val output = withContext(Dispatchers.IO) {
                                                install(packages, allowDownloads = current.isNotEmpty())
                                            }
                                            if (output.first == 0) {
                                                withContext(Dispatchers.IO) { clearSelection() }
                                                val names = packages.joinToString("、") { "${it.name} ${it.version}" }
                                                packages = emptyList()
                                                plan = null
                                                result = if (updating) "已更新 $names" else "已安装 $names"
                                            } else {
                                                result = "${if (updating) "更新失败" else "安装失败"}\n${output.second}"
                                            }
                                        }
                                    }
                                }) {
                                    Text(when {
                                        confirmed.isNotEmpty() -> "下载依赖并安装"
                                        updating -> "确认更新"
                                        else -> "确认安装"
                                    })
                                }
                            }
                        }
                    },
                ) {
                    Card(Modifier.fillMaxWidth()) {
                        Column {
                            AssociationRow(
                                title = if (primary == null) "选择 .deb 软件包" else "重新选择软件包",
                                detail = "›",
                                enabled = !busy,
                            ) {
                                adding = false
                                picker.launch(arrayOf("*/*"))
                            }
                            if (primary != null) {
                                AssociationRow("添加本地依赖包", "›", enabled = !busy) {
                                    adding = true
                                    picker.launch(arrayOf("*/*"))
                                }
                            }
                        }
                    }
                    progress?.let { Text(it) }
                    if (packages.isNotEmpty()) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (pkg in packages) {
                                    Text(pkg.name, style = MiuixTheme.textStyles.title4)
                                    Text("${pkg.version} · ${pkg.architecture}")
                                    pkg.installedVersion?.let { Text("当前版本 $it") }
                                    if (pkg.operation == Operation.OLDER) Text("此软件包低于已安装版本。")
                                    if (pkg.operation == Operation.CURRENT) Text("此版本已安装。")
                                }
                            }
                        }
                    }
                    plan?.let { downloads ->
                        if (downloads.isEmpty()) {
                            Text("依赖已满足，或可使用本地软件包和缓存。")
                        } else {
                            val size = Formatter.formatFileSize(this@OfflineInstallActivity, downloads.sumOf { it.bytes })
                            Text("需要从当前软件源下载 ${downloads.size} 个软件包，预计 $size。")
                            Text(downloads.map { it.name }.distinct().joinToString("、"))
                        }
                    }
                    result?.let { SelectionContainer { Text(it) } }
                }
            }
        }
    }

    private fun List<Package>.installable() =
        isNotEmpty() && none { it.operation == Operation.OLDER } &&
            any { it.operation == Operation.INSTALL || it.operation == Operation.UPDATE }

    private fun aptInstall(packages: List<Package>, vararg options: String) =
        runtime.aptPackages.installCommand(packages.map { it.guestPath }, *options)

    private fun downloadsFor(packages: List<Package>) =
        runtime.aptPackages.preview(packages.map { it.guestPath })

    private fun install(packages: List<Package>, allowDownloads: Boolean): Pair<Int, String> {
        val command = if (allowDownloads) aptInstall(packages) else {
            // Keep APT's local methods for importing selected archives and cached packages.
            val first = packages.first()
            val methods = File(first.file, "apt-methods").apply { mkdirs() }
            for (name in listOf("copy", "file", "store")) {
                val link = File(methods, name).toPath()
                if (!Files.isSymbolicLink(link)) {
                    Files.createSymbolicLink(link, File("../../../usr/lib/apt/methods/$name").toPath())
                }
            }
            aptInstall(packages, "-o", "Dir::Bin::Methods=/.asl-packages/${first.file.name}/apt-methods")
        }
        val result = runtime.installApplicationPackages(command)
        if (result.first != 0) return result
        for (pkg in packages) {
            val status = installedStatus(pkg.name)
            if (status != "install ok installed ${pkg.version}") {
                return 1 to "${result.second}\n${pkg.name} $status"
            }
        }
        return result
    }

    private fun installedStatus(name: String): String {
        val (code, output) = runtime.packageCommand(listOf(
            "/usr/bin/dpkg-query", "-W", "-f=${'$'}{Status} ${'$'}{Version}", "--", name,
        ))
        return output.takeIf { code == 0 }.orEmpty()
    }

    private fun select(uris: List<Uri>, append: Boolean): List<Package> {
        check(runtime.installed) { "请先初始化 Ubuntu" }
        val incoming = mutableListOf<Package>()
        try {
            for (uri in uris.distinct()) incoming += inspect(uri)
            val next = if (append) selected + incoming else incoming
            val duplicate = next.groupingBy { it.name }.eachCount().entries.firstOrNull { it.value > 1 }
            check(duplicate == null) { "同一个软件包只能选择一个版本：${duplicate?.key}" }
            if (!append) clearSelection()
            selected = next.toList()
            return selected
        } catch (error: Exception) {
            for (pkg in incoming) pkg.file.deleteRecursively()
            throw error
        }
    }

    private fun inspect(uri: Uri): Package {
        val base = File(filesDir, "ubuntu/.asl-packages").apply { mkdirs() }
        val directory = Files.createTempDirectory(base.toPath(), "install-").toFile()
        try {
            val file = File(directory, "package.deb")
            checkNotNull(contentResolver.openInputStream(uri)) { "无法读取软件包" }.use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val (code, info) = runtime.packageCommand(listOf("/usr/bin/dpkg-deb", "--field",
                "/.asl-packages/${directory.name}/package.deb", "Package", "Version", "Architecture"))
            check(code == 0) { "无效的 .deb 软件包\n$info" }
            val fields = info.lineSequence().filter { ':' in it }
                .associate { it.substringBefore(':') to it.substringAfter(':').trim() }
            val arch = fields.getValue("Architecture")
            check(arch in setOf("arm64", "all")) { "不支持的软件包架构 $arch，需要 arm64 或 all" }
            val name = fields.getValue("Package")
            val version = fields.getValue("Version")
            val installed = installedStatus(name).takeIf { it.startsWith("install ok installed ") }
                ?.removePrefix("install ok installed ")
            val operation = if (installed == null) Operation.INSTALL else {
                val (comparison, output) = runtime.packageCommand(
                    listOf("/usr/bin/dpkg", "--compare-versions", version, "gt", installed),
                )
                check(comparison in 0..1) { "无法比较软件包版本\n$output" }
                when {
                    comparison == 0 -> Operation.UPDATE
                    runtime.packageCommand(listOf("/usr/bin/dpkg", "--compare-versions", version, "eq", installed)).first == 0 ->
                        Operation.CURRENT
                    else -> Operation.OLDER
                }
            }
            return Package(directory, name, version, arch, installed, operation)
        } catch (error: Exception) {
            directory.deleteRecursively()
            throw error
        }
    }

    private fun clearSelection() {
        for (pkg in selected) pkg.file.deleteRecursively()
        selected = emptyList()
    }

    override fun onDestroy() {
        if (isFinishing) clearSelection()
        super.onDestroy()
    }
}
