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
    var tray by remember { mutableStateOf(LinuxNotifications.trayEnabled(context)) }
    var requested by remember { mutableStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when (requested) {
            1 -> LinuxNotifications.setMediaEnabled(context, granted)
            2 -> LinuxNotifications.setTrayEnabled(context, granted)
            else -> LinuxNotifications.setEnabled(context, granted)
        }
        tray = LinuxNotifications.trayEnabled(context)
        music = LinuxNotifications.mediaEnabled(context)
        enabled = LinuxNotifications.enabled(context)
    }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(title = "Linux 应用通知", summary = "在 Android 通知栏显示 Linux 应用的消息。",
            checked = enabled, onCheckedChange = { next ->
                if (next) {
                    requested = 0
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else {
                    LinuxNotifications.setEnabled(context, false)
                    enabled = false
                }
            })
    }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(title = "Linux 托盘提醒", summary = "将托盘图标闪动或需要关注的状态转为 Android 通知。",
            checked = tray, onCheckedChange = { next ->
                if (next) {
                    requested = 2
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    LinuxNotifications.setTrayEnabled(context, false)
                    tray = false
                }
            })
    }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(title = "Linux 音乐控制", summary = "在 Android 媒体控件里查看和控制 Linux 播放器。",
            checked = music, onCheckedChange = { next ->
                if (next) {
                    requested = 1
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    LinuxNotifications.setMediaEnabled(context, false)
                    music = false
                }
            })
    }
}
