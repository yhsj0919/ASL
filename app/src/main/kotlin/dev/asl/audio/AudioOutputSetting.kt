package dev.asl.audio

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
internal fun AudioOutputSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(LinuxAudioOutput.enabled(context)) }
    var microphone by remember { mutableStateOf(LinuxMicrophone.enabled(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphone = granted
        LinuxMicrophone.setEnabled(context, granted)
    }
    Card(Modifier.fillMaxWidth()) {
        Column {
        SuperSwitch(title = "Linux 音频输出", summary = "通过 Android 扬声器或当前音频设备播放 Linux 声音。",
            checked = enabled, onCheckedChange = {
                enabled = it
                LinuxAudioOutput.setEnabled(context, it)
            })
            SuperSwitch(title = "麦克风", summary = "允许前台 ASL 会话使用 Android 麦克风录音。",
                checked = microphone, onCheckedChange = {
                    if (it) permission.launch(Manifest.permission.RECORD_AUDIO)
                    else {
                        microphone = false
                        LinuxMicrophone.setEnabled(context, false)
                    }
                })
        }
    }
}
