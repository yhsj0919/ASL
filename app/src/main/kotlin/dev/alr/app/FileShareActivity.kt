package dev.alr.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dev.alr.integration.files.copySharedFile
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class FileShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AlrApplication
        val source = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
        val readable = intent.action == Intent.ACTION_SEND && source?.scheme == "content" &&
            checkUriPermission(source, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        var message by mutableStateOf(if (readable) "文件会复制到已挂载的 Android 目录。Linux 保存后可从 Android 打开副本。"
            else "未收到可读取的文件。请在 Android 文件管理器中分享单个文件。")
        var busy by mutableStateOf(false)
        var copiedName by mutableStateOf<String?>(null)
        setContent {
            MiuixTheme {
                Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("用 ASL 打开文件")
                    Text(message)
                    copiedName?.let { Text("Android 文件副本：$it") }
                    if (readable) Button(enabled = !busy, onClick = {
                        busy = true
                        lifecycleScope.launch {
                            try {
                                check(app.runtime.session.value.phase == SessionPhase.READY &&
                                    app.runtime.session.value.graphicsReady) { "请先在 ASL 启动 Debian 图形环境" }
                                val prefs = getSharedPreferences("integrations", MODE_PRIVATE)
                                val tree = if (prefs.getBoolean("sharedStorage", false)) {
                                    check(android.os.Environment.isExternalStorageManager()) {
                                        "Android 共享目录授权不可用，请在 ASL 设置中重新授权"
                                    }
                                    null
                                } else {
                                    val selected = prefs.getString("directory", null)?.let(Uri::parse)
                                    check(selected != null && contentResolver.persistedUriPermissions.any {
                                        it.uri == selected && it.isReadPermission
                                    }) { "自定义目录未授权，请在 ASL 设置中重新选择文件夹" }
                                    selected
                                }
                                check(app.directoryMounted) { "Android 目录未挂载，请先在 ASL 设置中挂载" }
                                check(prefs.getBoolean("directoryWrite", false) &&
                                    (tree == null || contentResolver.persistedUriPermissions.any {
                                        it.uri == tree && it.isWritePermission
                                    })) { "Android 目录当前只读，请在 ASL 设置中允许 Linux 写入并重新挂载" }
                                val name = copiedName ?: copySharedFile(this@FileShareActivity,
                                    checkNotNull(source), tree).also { copiedName = it }
                                app.runtime.openSharedFile(name)
                                message = "已交给 Debian 打开"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                message = error.message ?: "无法打开分享的文件"
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text(if (copiedName == null) "复制并打开" else "打开副本") }
                    Button(onClick = { startActivity(Intent(this@FileShareActivity, MainActivity::class.java)) }) {
                        Text("返回 ASL")
                    }
                }
            }
        }
    }
}