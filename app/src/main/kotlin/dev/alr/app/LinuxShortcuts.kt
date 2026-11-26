package dev.alr.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dev.alr.runtime.LinuxApplication
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object LinuxShortcuts {
    const val OPEN = "dev.alr.app.OPEN_LINUX_APPLICATION"

    fun pin(activity: ComponentActivity, app: LinuxApplication) {
        val manager = activity.getSystemService(ShortcutManager::class.java)
        val icon = app.iconPng?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            ?.let(Icon::createWithBitmap) ?: Icon.createWithResource(activity, R.drawable.ic_terminal)
        val target = Intent(activity, LinuxShortcutActivity::class.java).setAction(OPEN)
            .setData(Uri.Builder().scheme("alr").authority("application").appendPath(app.id).build())
            .putExtra(Intent.EXTRA_TITLE, app.title)
        val shortcut = ShortcutInfo.Builder(activity, app.id)
            .setShortLabel(app.title).setIcon(icon).setIntent(target).build()
        val result = PendingIntent.getBroadcast(activity, 0,
            Intent(activity, ShortcutPinnedReceiver::class.java).setData(target.data)
                .putExtra(Intent.EXTRA_TITLE, app.title),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT)
        activity.lifecycleScope.launch {
            fun alreadyPinned() = manager.pinnedShortcuts.any { it.id == app.id }
            val message = try {
                when {
                    withContext(Dispatchers.IO) { alreadyPinned() } -> "「${app.title}」已在桌面"
                    !withContext(Dispatchers.IO) {
                        manager.isRequestPinShortcutSupported && manager.requestPinShortcut(shortcut, result.intentSender)
                    } -> "创建快捷方式失败，当前桌面未接受请求"
                    else -> {
                        delay(4000)
                        if (withContext(Dispatchers.IO) { alreadyPinned() } || !activity.hasWindowFocus()) null
                        else "桌面尚未确认创建，请检查「桌面快捷方式」权限"
                    }
                }
            } catch (_: SecurityException) {
                "创建快捷方式失败，请检查「桌面快捷方式」权限"
            } catch (_: IllegalStateException) {
                "创建快捷方式失败，请解锁设备后重试"
            }
            if (message != null) Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
    }
}

class ShortcutPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty()
        Toast.makeText(context, "已创建「$title」桌面快捷方式", Toast.LENGTH_SHORT).show()
    }
}

class LinuxShortcutActivity : ComponentActivity() {
    private var request: Job? = null
    private var title by mutableStateOf("")
    private var message by mutableStateOf("正在准备 Linux 应用…")
    private var failed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty()
        setContent {
            MiuixTheme {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (title.isNotBlank()) Text(title)
                    Text(message)
                    if (failed) Button(onClick = ::finish) { Text("关闭") }
                }
            }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (request == null) open()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        title = intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty()
        request?.cancel()
        request = null
    }

    private fun open() {
        val id = intent.data?.takeIf { it.scheme == "alr" && it.authority == "application" }?.lastPathSegment
        if (intent.action != LinuxShortcuts.OPEN || id.isNullOrBlank() || !id.endsWith(".desktop")) {
            finish()
            return
        }
        val owner = application as AlrApplication
        val runtime = owner.runtime
        failed = false
        request = lifecycleScope.launch {
            try {
                val config = runtime.configuration()
                check(config.accountUsername != null && config.graphicsRequested) { "请先在 ASL 中完成初始化并安装图形组件" }
                if (runtime.session.value.phase == SessionPhase.STOPPING) {
                    withTimeoutOrNull(65_000) { runtime.session.first { it.phase != SessionPhase.STOPPING } }
                        ?: error("Debian 仍在停止")
                }
                if (runtime.session.value.phase in listOf(SessionPhase.STOPPED, SessionPhase.FAILED)) {
                    message = "正在启动 Debian…"
                    startForegroundService(Intent(this@LinuxShortcutActivity, RuntimeService::class.java)
                        .setAction(RuntimeService.ACTION_START))
                }
                val ready = withTimeoutOrNull(180_000) {
                    runtime.session.first { it.phase == SessionPhase.READY && it.graphicsReady }
                } ?: error(runtime.session.value.message.ifBlank { "等待 Debian 图形环境超时" })
                check(ready.graphicsReady)
                message = "正在打开 Linux 应用…"
                if (id !in owner.windows.catalog.value) owner.windows.updateCatalog(runtime.applications())
                val previouslyOpen = runtime.windows().map { it.id }.toSet()
                val existing = runtime.launchApplication(id, reuseExisting = true)
                if (existing != null) {
                    val window = runtime.windows().firstOrNull { it.id == existing }
                    if (window != null) owner.windows.open(this@LinuxShortcutActivity, window)
                    else error("Linux 窗口已经关闭")
                } else {
                    withTimeoutOrNull(20_000) {
                        owner.windows.state.first { windows -> windows.any { !it.popup && it.id !in previouslyOpen } }
                    } ?: error("应用未创建可显示的窗口")
                }
                finish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "无法打开 Linux 应用"
                failed = true
            }
        }
    }
}
