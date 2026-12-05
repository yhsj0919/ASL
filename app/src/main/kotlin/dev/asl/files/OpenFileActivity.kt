package dev.asl.files

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.asl.runtime.UbuntuRuntime
import dev.asl.window.ApplicationLauncher
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OpenFileActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = importUri(intent)
        if (uri == null) {
            Toast.makeText(this, "请选择一个可读取的 Android 文件", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        lifecycleScope.launch {
            try {
                val (application, path) = withContext(Dispatchers.IO) {
                    val runtime = UbuntuRuntime(applicationContext)
                    check(runtime.installed) { "请先初始化 Ubuntu" }
                    val mime = contentResolver.getType(uri) ?: intent.type.orEmpty()
                    val displayName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    val name = displayName?.substringAfterLast('/')?.takeUnless { it in listOf("", ".", "..") }
                        ?: "document.txt"
                    val application = FileAssociations(applicationContext)
                        .resolve(runtime.applications(), mime, name)
                        ?: error("没有可打开此文件的 Linux 应用，请先在 ASL 设置关联")
                    val imports = File(filesDir, "ubuntu/home/asl/Android Imports").apply { mkdirs() }
                    val folder = Files.createTempDirectory(imports.toPath(), "import-").toFile()
                    try {
                        val source = checkNotNull(contentResolver.openInputStream(uri)) { "无法读取 Android 文件" }
                        source.use { input -> File(folder, name).outputStream().use { input.copyTo(it) } }
                    } catch (error: Exception) {
                        File(folder, name).delete()
                        folder.delete()
                        throw error
                    }
                    application to "/home/asl/Android Imports/${folder.name}/$name"
                }
                ApplicationLauncher.open(this@OpenFileActivity, application, path)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(this@OpenFileActivity, error.message ?: "无法打开文件", Toast.LENGTH_LONG).show()
            } finally {
                finish()
            }
        }
    }

    private fun importUri(request: Intent): Uri? {
        val uri = when (request.action) {
            Intent.ACTION_VIEW -> request.data
            Intent.ACTION_SEND -> {
                val stream = if (Build.VERSION.SDK_INT >= 33) {
                    request.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    request.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                }
                stream ?: request.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            }
            else -> null
        }
        return uri?.takeIf { it.scheme == "content" }
    }
}
