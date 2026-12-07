package dev.asl.files

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import dev.asl.runtime.UbuntuRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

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
    private var selected: Package? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = UbuntuRuntime(applicationContext)
        setContent {
            MiuixTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                var uri by remember { mutableStateOf(intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "content" }) }
                var candidate by remember { mutableStateOf<Package?>(null) }
                var busy by remember { mutableStateOf(false) }
                var result by remember { mutableStateOf<String?>(null) }
                var missingDependencies by remember { mutableStateOf<List<String>>(emptyList()) }
                val scope = rememberCoroutineScope()
                BackHandler(enabled = busy) {}
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
                    if (chosen != null) uri = chosen
                }
                LaunchedEffect(uri) {
                    val source = uri ?: return@LaunchedEffect
                    busy = true
                    result = null
                    candidate = null
                    missingDependencies = emptyList()
                    try {
                        candidate = withContext(Dispatchers.IO) { inspect(source) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        result = error.localizedMessage ?: "无法读取软件包"
                    } finally {
                        busy = false
                        uri = null
                    }
                }
                FileDialogPanel(
                    if (candidate?.operation == Operation.UPDATE) "离线更新" else "离线安装",
                    Modifier.width(420.dp),
                    actions = {
                        Button(enabled = !busy, onClick = { finish() }) { Text("关闭") }
                        val pkg = candidate
                        if (pkg != null && pkg.operation in setOf(Operation.INSTALL, Operation.UPDATE)) {
                            val updating = pkg.operation == Operation.UPDATE
                            Button(enabled = !busy, onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val allowedDownloads = missingDependencies
                                        val dependencies = withContext(Dispatchers.IO) { downloadsFor(pkg) }
                                        if (dependencies.isNotEmpty() && dependencies != allowedDownloads) {
                                            missingDependencies = dependencies
                                            result = null
                                            return@launch
                                        }
                                        val output = withContext(Dispatchers.IO) {
                                            install(pkg, allowDownloads = dependencies.isNotEmpty())
                                        }
                                        if (output.first == 0) {
                                            candidate = null
                                            missingDependencies = emptyList()
                                            selected = null
                                            pkg.file.deleteRecursively()
                                            result = if (updating) "已更新 ${pkg.name} 至 ${pkg.version}" else "已安装 ${pkg.name} ${pkg.version}"
                                        } else result = "${if (updating) "更新失败" else "安装失败"}\n${output.second}"
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        result = error.localizedMessage ?: if (updating) "更新失败" else "安装失败"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text(when {
                                missingDependencies.isNotEmpty() -> "联网补齐并安装"
                                updating -> "确认更新"
                                else -> "确认安装"
                            }) }
                        }
                    },
                ) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        AssociationRow(
                            title = if (candidate == null) "选择 .deb 软件包" else "重新选择软件包",
                            detail = "›",
                            enabled = !busy,
                        ) { picker.launch(arrayOf("*/*")) }
                    }
                    if (busy) Text(when (candidate?.operation) {
                        null -> "正在检查软件包…"
                        Operation.UPDATE -> "正在更新…"
                        else -> "正在安装…"
                    })
                    candidate?.let { pkg ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(pkg.name, style = MiuixTheme.textStyles.title2)
                                pkg.installedVersion?.let { Text("当前版本 $it") }
                                Text("软件包版本 ${pkg.version} · ${pkg.architecture}")
                            }
                        }
                        Text(when (pkg.operation) {
                            Operation.CURRENT -> "此版本已安装。"
                            Operation.OLDER -> "此软件包版本低于已安装版本。"
                            else -> "使用 Ubuntu 已有的依赖和软件包缓存。"
                        })
                    }
                    if (missingDependencies.isNotEmpty()) {
                        Text("缺少依赖：${missingDependencies.joinToString("、")}。可从 Ubuntu 已配置的软件源下载后继续。")
                    }
                    result?.let { Text(it) }

                }
            }
        }
    }

    private fun aptInstall(pkg: Package, vararg options: String) =
        listOf("/usr/bin/apt-get", *options, "--no-remove", "--no-install-recommends", "-y", "install", pkg.guestPath)

    private fun downloadsFor(pkg: Package): List<String> {
        val (code, output) = runtime.packageCommand(aptInstall(pkg, "--print-uris"))
        check(code == 0) { "无法解析软件包依赖\n$output" }
        return output.lineSequence().mapNotNull { line ->
            // APT reports the URI and archive filename for each package it still needs.
            if (!line.startsWith("'")) return@mapNotNull null
            val end = line.indexOf('\'', 1)
            if (end < 0) return@mapNotNull null
            val scheme = line.substring(1, end).substringBefore(':')
            if (scheme in setOf("file", "copy", "store")) return@mapNotNull null
            line.substring(end + 1).trimStart().substringBefore(' ').substringBefore('_').ifBlank { null }
        }.distinct().sorted().toList()
    }

    private fun install(pkg: Package, allowDownloads: Boolean): Pair<Int, String> {
        val command = if (allowDownloads) aptInstall(pkg) else {
            // APT still needs the file transport to import the selected local archive.
            val methods = File(pkg.file, "apt-methods").apply { mkdirs() }
            for (name in listOf("copy", "file", "store")) {
                val link = File(methods, name).toPath()
                if (!java.nio.file.Files.isSymbolicLink(link)) {
                    java.nio.file.Files.createSymbolicLink(
                        link, File("../../../usr/lib/apt/methods/$name").toPath(),
                    )
                }
            }
            aptInstall(pkg, "-o", "Dir::Bin::Methods=/.asl-packages/${pkg.file.name}/apt-methods")
        }
        val install = runtime.packageCommand(command)
        if (install.first != 0) return install
        val status = runtime.packageCommand(listOf(
            "/usr/bin/dpkg-query", "-W", "-f=\${Status} \${Version}", "--", pkg.name,
        ))
        return if (status.first == 0 && status.second == "install ok installed ${pkg.version}") install
            else 1 to (install.second + "\n" + status.second)
    }

    private fun inspect(uri: Uri): Package {
        check(runtime.installed) { "请先初始化 Ubuntu" }
        selected?.file?.deleteRecursively()
        selected = null
        val base = File(filesDir, "ubuntu/.asl-packages").apply { mkdirs() }
        val directory = java.nio.file.Files.createTempDirectory(base.toPath(), "install-").toFile()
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
            val (statusCode, status) = runtime.packageCommand(listOf(
                "/usr/bin/dpkg-query", "-W", "-f=\${Status} \${Version}", "--", name,
            ))
            val installed = status.takeIf { statusCode == 0 && it.startsWith("install ok installed ") }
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
            return Package(directory, name, version, arch, installed, operation).also { selected = it }
        } catch (error: Exception) {
            directory.deleteRecursively()
            throw error
        }
    }

    override fun onDestroy() {
        if (isFinishing) selected?.file?.deleteRecursively()
        super.onDestroy()
    }
}
