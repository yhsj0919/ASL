package dev.asl.camera

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun CameraSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(LinuxCamera.enabled(context)) }
    var front by remember { mutableStateOf(LinuxCamera.front(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        enabled = granted
        LinuxCamera.configure(context, granted, front)
    }
    Card(Modifier.fillMaxWidth()) {
        Column {
            SuperSwitch(title = "摄像头", summary = "在 ASL 窗口可见时向 Ubuntu 提供视频流。",
                checked = enabled, onCheckedChange = {
                    if (it) permission.launch(Manifest.permission.CAMERA)
                    else {
                        enabled = false
                        LinuxCamera.configure(context, false, front)
                    }
                })
            if (enabled) SuperSwitch(title = "使用前置摄像头", checked = front, onCheckedChange = {
                front = it
                LinuxCamera.configure(context, true, it)
            })
        }
    }
}
