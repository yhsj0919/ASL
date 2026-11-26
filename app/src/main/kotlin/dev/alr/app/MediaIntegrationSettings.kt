package dev.alr.app

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.alr.runtime.CaptureSource
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun MediaIntegrationSettings(session: SessionState) {
    val app = LocalContext.current.applicationContext as AlrApplication
    val capture = app.capture
    val output = app.audioOutput
    val outputEnabled by output.enabled.collectAsStateWithLifecycle()
    val outputError by output.error.collectAsStateWithLifecycle()
    val notices by app.linuxNotifications.state.collectAsStateWithLifecycle()
    val musicNotices by app.linuxNotifications.musicState.collectAsStateWithLifecycle()
    val ready = session.phase == SessionPhase.READY && session.graphicsReady
    val microphone = CaptureSource.MICROPHONE
    val camera = CaptureSource.CAMERA
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) capture.start(microphone)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) capture.start(camera)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.linuxNotifications.setNotifications(it)
    }

    Text("音频、摄像头与通知")
    IntegrationSwitch("播放 Linux 音频", outputEnabled, true, output::setEnabled)
    outputError?.let { Text(it) }
    IntegrationSwitch("麦克风", microphone in capture.active, ready) { on ->
        if (!on) capture.stop(microphone)
        else if (capture.allowed(Manifest.permission.RECORD_AUDIO)) capture.start(microphone)
        else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    IntegrationSwitch("摄像头", camera in capture.active, ready) { on ->
        if (!on) capture.stop(camera)
        else if (capture.allowed(Manifest.permission.CAMERA)) capture.start(camera)
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }
    IntegrationSwitch("使用前置摄像头", capture.frontCamera, camera !in capture.active, capture::selectFrontCamera)
    if (camera in capture.active || microphone in capture.active) Text("离开 ASL 或停止 Debian 时结束采集。")
    capture.error?.let { Text(it) }
    IntegrationSwitch("转发 Linux 应用通知", notices, true) { on ->
        if (!on || capture.allowed(Manifest.permission.POST_NOTIFICATIONS)) app.linuxNotifications.setNotifications(on)
        else notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    IntegrationSwitch("显示 Linux 音乐播放", musicNotices, true, app.linuxNotifications::setMusicNotifications)
    if (!ready) Text("启动 Debian 图形环境后可使用麦克风和摄像头。")
}

@Composable
private fun IntegrationSwitch(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Switch(checked = checked, enabled = enabled, onCheckedChange = change)
    }
}
