package dev.alr.app

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.alr.runtime.SessionPhase
import dev.alr.integration.notifications.LinuxNotifications
import dev.alr.integration.capture.DeviceIntegration
import dev.alr.integration.audio.LinuxAudioOutput
import dev.alr.avf.AvfBackend
import dev.alr.runtime.RuntimeBackend
import dev.alr.terminal.TerminalController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.util.Log

class AlrApplication : Application() {
    val runtime: RuntimeBackend by lazy { AvfBackend(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val input = Channel<ByteArray>(Channel.UNLIMITED)
    val terminal by lazy { TerminalController { input.trySend(it) } }
    internal var directoryMounted by mutableStateOf(false)
    internal var restoringDirectory by mutableStateOf(false)
        private set
    internal var directoryRestoreError by mutableStateOf<String?>(null)
        private set

    private val integrationPreferences by lazy { getSharedPreferences("integrations", MODE_PRIVATE) }
    private val clipboardEnabled by lazy {
        MutableStateFlow(integrationPreferences.getBoolean("clipboard", true))
    }
    val clipboardSync get() = clipboardEnabled.asStateFlow()

    fun setClipboardSync(enabled: Boolean) {
        integrationPreferences.edit().putBoolean("clipboard", enabled).apply()
        clipboardEnabled.value = enabled
    }

    internal fun rememberDirectoryMount(mounted: Boolean) {
        integrationPreferences.edit().putBoolean("restoreDirectoryMount", mounted).apply()
        directoryMounted = mounted
        directoryRestoreError = null
    }

    internal val capture by lazy { DeviceIntegration(this, runtime, scope) }
    internal val audioOutput by lazy { LinuxAudioOutput(this, runtime, scope) }
    internal val linuxNotifications by lazy {
        LinuxNotifications(this, runtime, R.drawable.ic_terminal, applicationIcon = { desktop ->
            val id = if (desktop.endsWith(".desktop")) desktop else "$desktop.desktop"
            if (id !in windows.catalog.value) windows.updateCatalog(runtime.applications())
            windows.catalog.value[id]?.iconPng
        }) { desktop ->
            val id = desktop?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]+")) }?.let {
                if (it.endsWith(".desktop")) it else "$it.desktop"
            }
            val target = if (id != null) Intent(this, LinuxShortcutActivity::class.java)
                .setAction(LinuxShortcuts.OPEN)
                .setData(Uri.Builder().scheme("alr").authority("application").appendPath(id).build())
            else Intent(this, MainActivity::class.java)
            PendingIntent.getActivity(this, 0, target, PendingIntent.FLAG_IMMUTABLE)
        }
    }
    val windows by lazy { LinuxWindows(this, runtime, scope, { clipboardEnabled.value }, { capture.stopCapture() }) }

    override fun onCreate() {
        super.onCreate()
        windows
        audioOutput
        scope.launch { linuxNotifications.relayNotifications(scope) }
        scope.launch {
            runtime.session.map { it.phase }.distinctUntilChanged().collect { phase ->
                if (phase != SessionPhase.READY) {
                    capture.stopCapture()
                    directoryMounted = false
                    directoryRestoreError = null
                } else {
                    restoreDirectory()
                }
            }
        }
        scope.launch { runtime.console.collect { terminal.append(it) } }
        scope.launch {
            for (bytes in input) {
                try { runtime.send(bytes) }
                catch (e: java.io.IOException) { Log.e("ALR", "Console write failed", e) }
                catch (e: IllegalStateException) { Log.w("ALR", e.message.orEmpty()) }
            }
        }
    }

    private suspend fun restoreDirectory() {
        val prefs = integrationPreferences
        val sharedStorage = prefs.getBoolean("sharedStorage", false)
        if (!prefs.getBoolean("restoreDirectoryMount", sharedStorage)) return
        val tree = if (sharedStorage) null else prefs.getString("directory", null) ?: return
        restoringDirectory = true
        try {
            runtime.mountAndroidDirectory(tree, prefs.getBoolean("directoryWrite", false))
            directoryMounted = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            directoryRestoreError = error.message ?: "共享目录恢复失败"
        } finally {
            restoringDirectory = false
        }
    }
}
