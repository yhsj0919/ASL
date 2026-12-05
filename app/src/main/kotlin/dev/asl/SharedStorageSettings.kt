package dev.asl

import android.content.Intent
import dev.asl.files.AssociationRow
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.basic.Card

@Composable
internal fun SharedStorageSettings() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        granted = Environment.isExternalStorageManager()
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        AssociationRow(
            title = "全部共享存储",
            detail = if (granted) "已授权  ›" else "未授权  ›",
            subtitle = if (granted) "Ubuntu 可通过 /mnt/android 读写 Android 共享文件。"
                else "授权后，Ubuntu 可通过 /mnt/android 读写 Android 共享文件。",
        ) {
            settings.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", context.packageName, null)))
        }
    }
}
