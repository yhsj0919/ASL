package dev.asl.notifications

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun NotificationSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(LinuxNotifications.enabled(context)) }
    var music by remember { mutableStateOf(LinuxNotifications.mediaEnabled(context)) }
    var requestingMusic by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (requestingMusic) LinuxNotifications.setMediaEnabled(context, granted)
        else LinuxNotifications.setEnabled(context, granted)
        music = LinuxNotifications.mediaEnabled(context)
        enabled = LinuxNotifications.enabled(context)
    }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(title = "Linux 应用通知", summary = "在 Android 通知栏显示 Linux 应用的消息。",
            checked = enabled, onCheckedChange = { next ->
                if (next) {
                    requestingMusic = false
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else {
                    LinuxNotifications.setEnabled(context, false)
                    enabled = false
                }
            })
    }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(title = "Linux 音乐控制", summary = "在 Android 媒体控件里查看和控制 Linux 播放器。",
            checked = music, onCheckedChange = { next ->
                if (next) {
                    requestingMusic = true
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    LinuxNotifications.setMediaEnabled(context, false)
                    music = false
                }
            })
    }
}
