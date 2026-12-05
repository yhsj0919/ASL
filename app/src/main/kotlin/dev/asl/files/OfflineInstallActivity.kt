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
                                        val output = withContext(Dispatchers.IO) {
                                            val methods = File(pkg.file, "apt-methods").apply { mkdirs() }
                                            for (name in listOf("copy", "file", "store")) {
                                                val link = File(methods, name).toPath()
                                                if (!java.nio.file.Files.isSymbolicLink(link)) {
                                                    java.nio.file.Files.createSymbolicLink(
                                                        link, java.nio.file.Path.of("../../../usr/lib/apt/methods/$name"),
                                                    )
                                                }
                                            }
                                            val install = runtime.packageCommand(listOf(
                                                "/usr/bin/apt-get", "-o", "Dir::Bin::Methods=/.asl-packages/${pkg.file.name}/apt-methods",
                                                "--no-remove", "-y", "install", pkg.guestPath,
                                            ))
                                            if (install.first != 0) install else {
                                                val status = runtime.packageCommand(listOf(
                                                    "/usr/bin/dpkg-query", "-W", "-f=\${Status} \${Version}", "--", pkg.name,
                                                ))
                                                if (status.first == 0 && status.second == "install ok installed ${pkg.version}") install
                                                else 1 to (install.second + "\n" + status.second)
                                            }
                                        }
                                        if (output.first == 0) {
                                            candidate = null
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
                            }) { Text(if (updating) "确认更新" else "确认安装") }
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
                    result?.let { Text(it) }

                }
            }
        }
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
