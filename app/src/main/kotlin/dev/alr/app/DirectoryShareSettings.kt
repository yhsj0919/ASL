package dev.alr.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun DirectoryShareSettings(phase: SessionPhase) {
    val context = LocalContext.current
    val app = context.applicationContext as AlrApplication
    val preferences = remember { context.getSharedPreferences("integrations", Context.MODE_PRIVATE) }
    var tree by remember { mutableStateOf(preferences.getString("directory", null)?.let(Uri::parse)) }
    var sharedStorage by remember { mutableStateOf(preferences.getBoolean("sharedStorage", false)) }
    var allFilesGranted by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    var writable by remember { mutableStateOf(preferences.getBoolean("directoryWrite", false)) }
    var changing by remember { mutableStateOf(false) }
    val busy = changing || app.restoringDirectory
    var status by remember(phase) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val resolver = context.contentResolver
    val mounted = phase == SessionPhase.READY && app.directoryMounted
    val writeGranted = if (sharedStorage) allFilesGranted
        else resolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allFilesGranted = Environment.isExternalStorageManager()
    }
    fun manageStorageAccess() = storagePermission.launch(Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))

    fun change(block: suspend () -> Unit) {
        scope.launch {
            changing = true
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                status = failure.message ?: "共享目录操作失败"
            } finally {
                changing = false
            }
        }
    }

    fun release(uri: Uri) {
        val permission = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        resolver.releasePersistableUriPermission(uri, flags)
    }

    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) change {
            try {
                resolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: SecurityException) {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            tree?.takeIf { it != uri }?.let(::release)
            tree = uri
            sharedStorage = false
            writable = false
            preferences.edit().putString("directory", uri.toString()).putBoolean("directoryWrite", false)
                .putBoolean("sharedStorage", false).apply()
            status = ""
        }
    }

    Text("Android 共享目录")
    Text(if (sharedStorage) "当前模式：全部目录" else "当前模式：自定义目录")
    Text(if (sharedStorage) "挂载 Android 内部共享存储，包括照片、下载和文档。"
        else tree?.lastPathSegment ?: "选择一个 Android 或 SD 卡文件夹。")
    Text(when {
        mounted -> "已挂载到 /mnt/android"
        app.restoringDirectory -> "正在恢复 /mnt/android"
        else -> "尚未挂载，挂载后可从 Linux 的 /mnt/android 打开文件"
    })
    if (sharedStorage && !allFilesGranted) Text("挂载前需要授予所有文件访问权限。")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text("允许 Linux 写入")
        Switch(checked = writable && writeGranted, enabled = !mounted && !busy && writeGranted,
            onCheckedChange = {
                writable = it
                preferences.edit().putBoolean("directoryWrite", it).apply()
            })
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !mounted && !busy && !sharedStorage, onClick = {
            sharedStorage = true
            writable = false
            preferences.edit().putBoolean("sharedStorage", true).putBoolean("directoryWrite", false).apply()
            allFilesGranted = Environment.isExternalStorageManager()
        }) { Text("全部目录") }
        Button(enabled = !mounted && !busy && sharedStorage, onClick = {
            sharedStorage = false
            writable = false
            preferences.edit().putBoolean("sharedStorage", false).putBoolean("directoryWrite", false).apply()
        }) { Text("自定义目录") }
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!sharedStorage) Button(enabled = !mounted && !busy, onClick = { select.launch(tree) }) { Text("选择文件夹") }
        if (sharedStorage && !allFilesGranted) Button(enabled = !busy, onClick = ::manageStorageAccess) {
            Text("授予所有文件访问权限")
        }
        Button(enabled = (mounted || if (sharedStorage) allFilesGranted else tree != null) &&
            !busy && phase == SessionPhase.READY, onClick = {
            change {
                if (mounted) {
                    app.runtime.unmountAndroidDirectory()
                    app.rememberDirectoryMount(false)
                } else {
                    app.runtime.mountAndroidDirectory(if (sharedStorage) null else checkNotNull(tree).toString(),
                        writable && writeGranted)
                    app.rememberDirectoryMount(true)
                }
                status = ""
            }
        }) { Text(if (mounted) "卸载" else "挂载目录") }
        if (sharedStorage && !mounted && allFilesGranted) Button(enabled = !busy, onClick = ::manageStorageAccess) {
            Text("管理存储授权")
        }
        if (!sharedStorage && tree != null && !mounted) Button(enabled = !busy, onClick = {
            change {
                tree?.let(::release)
                tree = null
                writable = false
                preferences.edit().remove("directory").remove("directoryWrite").apply()
                app.rememberDirectoryMount(false)
                status = ""
            }
        }) { Text("撤销授权") }
    }
    if (status.isNotEmpty()) Text(status)
    else app.directoryRestoreError?.let { Text(it) }
}
