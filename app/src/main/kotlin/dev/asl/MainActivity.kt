package dev.asl

import android.text.format.Formatter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.asl.files.FileAssociations
import dev.asl.runtime.InstallStep
import dev.asl.runtime.UbuntuDns
import dev.asl.runtime.DesktopLaunchSettings
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.UbuntuDownloadProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : ComponentActivity() {
    private var sensorSession: dev.asl.devices.SensorSession? = null
    override fun onStart() {
        super.onStart()
        sensorSession = runCatching { dev.asl.devices.SensorSession(applicationContext) }
            .onFailure { android.util.Log.w("ASL", "Could not start sensor session", it) }.getOrNull()
        dev.asl.audio.LinuxMicrophone.enter(this)
        dev.asl.camera.LinuxCamera.enter(this)
    }

    override fun onStop() {
        sensorSession?.close()
        sensorSession = null
        dev.asl.audio.LinuxMicrophone.leave(this)
        dev.asl.camera.LinuxCamera.leave(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        dev.asl.window.DesktopTrayOverlay.refresh(this)
        dev.asl.audio.LinuxAudioOutput.applySettings(applicationContext)
        dev.asl.notifications.LinuxNotifications.start(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dev.asl.window.ApplicationLauncher.updatePinnedApplicationTargets(this)
        enableEdgeToEdge()
        UbuntuDns.watch(applicationContext)
        val runtime = UbuntuRuntime(applicationContext)
        if (runtime.installed) {
            FileAssociations(this).syncLinuxDefaults()
            DesktopLaunchSettings.watchPackages(applicationContext, runtime)
        }
        setContent {
            AslTheme(window) {
                var ready by remember { mutableStateOf(runtime.installed && runtime.upgradeSteps.isEmpty()) }
                if (ready) {
                    HomeScreen(runtime)
                } else {
                    SetupScreen(runtime) {
                        dev.asl.notifications.LinuxNotifications.start(applicationContext)
                        DesktopLaunchSettings.watchPackages(applicationContext, runtime)
                        ready = true
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupScreen(runtime: UbuntuRuntime, onReady: () -> Unit) {
    val upgrading = remember { runtime.installed }
    val steps = remember { if (upgrading) runtime.upgradeSteps else runtime.installSteps }
    var attempt by remember { mutableIntStateOf(if (upgrading && steps.all { it == InstallStep.FFMPEG || it == InstallStep.XWAYLAND || it == InstallStep.KWIN || it == InstallStep.KEYRING || it == InstallStep.NPM }) 1 else 0) }
    var step by remember { mutableStateOf(steps.first()) }
    var download by remember { mutableStateOf<UbuntuDownloadProgress?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var failure by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(attempt) {
        if (attempt == 0) return@LaunchedEffect
        failure = null
        running = true
        try {
            withContext(Dispatchers.IO) {
                runtime.install { current, transfer ->
                    Snapshot.withMutableSnapshot {
                        step = current
                        download = transfer
                    }
                }
            }
            onReady()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.e("ASL", "Ubuntu installation failed at ${step.name}", error)
            failure = error.localizedMessage ?: "安装失败"
        } finally {
            running = false
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background).safeDrawingPadding()) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (upgrading) "更新 Ubuntu 组件" else "初始化 Ubuntu", style = MiuixTheme.textStyles.title1)
            Text(if (upgrading) "正在更新现有 Ubuntu 环境所需的组件，保留用户数据。" else "安装完成后即可进入 ASL 终端。", color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.72f))
            Spacer(Modifier.height(4.dp))
            steps.forEach { item ->
                val active = attempt > 0 && item == step
                val done = attempt > 0 && steps.indexOf(item) < steps.indexOf(step)
                val status = when {
                    done -> "已完成"
                    active && failure != null -> "失败"
                    active -> download?.fraction?.let { "${(it * 100).toInt()}%" } ?: "进行中"
                    else -> "待安装"
                }
                Column(
                    Modifier.fillMaxWidth().background(
                        if (active) MiuixTheme.colorScheme.primaryContainer else MiuixTheme.colorScheme.surface,
                        RoundedCornerShape(16.dp),
                    ).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body1)
                        Text(status, style = MiuixTheme.textStyles.body2)
                    }
                    Text(item.description, color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.72f), style = MiuixTheme.textStyles.body2)
                    if (active && item == InstallStep.DOWNLOAD) {
                        download?.let { transfer ->
                            val received = Formatter.formatFileSize(context, transfer.bytes)
                            val total = transfer.totalBytes?.let { Formatter.formatFileSize(context, it) }
                            Text(
                                if (total == null) "已下载 $received" else "已下载 $received / $total",
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
                    }
                    val fraction = if (active) download?.fraction else null
                    if (fraction != null) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(MiuixTheme.colorScheme.surface, RoundedCornerShape(2.dp))) {
                            Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(MiuixTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                        }
                    }
                    if (active && running) download?.detail?.let { Text(it, style = MiuixTheme.textStyles.body2) }
                    if (active) failure?.let { Text(it, style = MiuixTheme.textStyles.body2) }
                }
            }
            if (!running) Button(onClick = { attempt++ }, modifier = Modifier.fillMaxWidth()) {
                Text(if (failure == null) "开始安装" else "重试安装")
            }
            if (upgrading && !running) Button(onClick = onReady, modifier = Modifier.fillMaxWidth()) {
                Text("稍后安装")
            }
        }
    }
}

