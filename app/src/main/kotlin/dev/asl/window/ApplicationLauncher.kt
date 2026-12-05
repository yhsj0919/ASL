package dev.asl.window

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.Bundle
import android.net.Uri
import java.util.UUID
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.asl.runtime.LinuxApplication
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.splitLaunchArguments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object ApplicationLauncher {
    private fun launchPreferences(context: Context) =
        context.getSharedPreferences("application-launch-arguments", Context.MODE_PRIVATE)

    fun launchArguments(context: Context, applicationId: String): String =
        launchPreferences(context).getString(applicationId, "").orEmpty()

    fun saveLaunchArguments(context: Context, applicationId: String, value: String) {
        launchPreferences(context).edit().apply {
            if (value.isBlank()) remove(applicationId) else putString(applicationId, value)
        }.apply()
    }

    fun open(context: Context, application: LinuxApplication, file: String? = null, newWindow: Boolean = false) {
        val tasks = context.getSystemService(ActivityManager::class.java).appTasks
        val target = applicationTaskUri(application.id)
        val existing = tasks.firstOrNull {
            val key = it.taskInfo.baseIntent.data
            key == target
        }
        val newCommand = application.newWindowCommand.takeIf { newWindow }
        val launchCommand = commandFor(context, application, newCommand ?: application.command, file)
        val launch = windowIntent(context, application.id)
            .putStringArrayListExtra("command", ArrayList(launchCommand))
            .putExtra("title", application.name)
            .putExtra("taskIconPath", application.icon?.path)
        if (existing != null && newCommand == null) {
            launch.data = existing.taskInfo.baseIntent.data
            launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (file != null) launch.putStringArrayListExtra("relaunch", ArrayList(launchCommand))
            existing.startActivity(context, launch, null)
            return
        }
        if (newCommand != null && existing != null) {
            launch.data = target.buildUpon().appendQueryParameter("window", UUID.randomUUID().toString()).build()
        }
        context.startActivity(launch
            .putExtra("returnToTask", existing?.taskInfo?.taskId ?: -1)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT))
    }

    fun pin(context: Context, application: LinuxApplication) {
        val icon = application.icon?.let { BitmapFactory.decodeFile(it.path) }?.let(Icon::createWithBitmap)
            ?: Icon.createWithResource(context, android.R.drawable.ic_menu_view)
        pinShortcut(context, application.id, application.name, icon, windowIntent(context, application.id))
    }

    private fun applicationTaskUri(id: String): Uri =
        Uri.Builder().scheme("asl").authority("application").appendPath(id).build()

    private fun windowIntent(context: Context, id: String): Intent =
        Intent(context, X11WindowActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(applicationTaskUri(id))

    internal fun commandFor(
        context: Context,
        application: LinuxApplication,
        command: List<String> = application.command,
        file: String? = null,
    ): List<String> {
        val arguments = splitLaunchArguments(launchArguments(context, application.id)).orEmpty()
        val separator = command.indexOf("--").takeIf { it >= 0 } ?: command.size
        return command.take(separator) + arguments + command.drop(separator) + listOfNotNull(file)
    }

    fun updatePinnedApplicationTargets(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java)
        val updates = manager.pinnedShortcuts.mapNotNull { shortcut ->
            val old = shortcut.intent ?: return@mapNotNull null
            val id = old.getStringExtra("application_id") ?: return@mapNotNull null
            if (old.component?.className != ApplicationShortcutActivity::class.java.name || id != shortcut.id) {
                return@mapNotNull null
            }
            ShortcutInfo.Builder(context, id).setIntent(windowIntent(context, id)).build()
        }
        if (updates.isNotEmpty()) manager.updateShortcuts(updates)
    }

    fun pinShortcut(context: Context, id: String, name: String, icon: Icon, link: Intent): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) {
            Toast.makeText(context, "当前桌面不支持添加快捷方式", Toast.LENGTH_SHORT).show()
            return false
        }
        if (manager.pinnedShortcuts.any { it.id == id }) {
            Toast.makeText(context, "已添加到桌面", Toast.LENGTH_SHORT).show()
            return false
        }
        val shortcut = ShortcutInfo.Builder(context, id)
            .setShortLabel(name)
            .setIcon(icon)
            .setIntent(link)
            .build()
        val callback = PendingIntent.getBroadcast(context, 0,
            Intent(context, ApplicationShortcutPinned::class.java), PendingIntent.FLAG_IMMUTABLE)
        val requested = try {
            manager.requestPinShortcut(shortcut, callback.intentSender)
        } catch (_: SecurityException) {
            false
        }
        if (!requested) {
            Toast.makeText(context, "无法向桌面添加快捷方式", Toast.LENGTH_SHORT).show()
        } else if (context is ComponentActivity) {
            context.lifecycleScope.launch {
                delay(4000)
                if (context.hasWindowFocus() && manager.pinnedShortcuts.none { it.id == id })
                    Toast.makeText(context, "桌面尚未确认创建，请检查桌面快捷方式权限", Toast.LENGTH_LONG).show()
            }
        }
        return requested
    }
}

class ApplicationShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val commandId = intent.getStringExtra("command_shortcut_id")
        if (commandId != null) {
            TerminalShortcuts.open(this, commandId)
            finish()
            return
        }
        val id = intent.getStringExtra("application_id")
        lifecycleScope.launch {
            val application = withContext(Dispatchers.IO) {
                val runtime = UbuntuRuntime(applicationContext)
                if (runtime.installed && id != null) runtime.applications().find { it.id == id } else null
            }
            if (application != null) ApplicationLauncher.open(this@ApplicationShortcutActivity, application)
            else Toast.makeText(this@ApplicationShortcutActivity, "找不到此 Linux 应用", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}

class ApplicationShortcutPinned : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Toast.makeText(context, "已添加到桌面", Toast.LENGTH_SHORT).show()
    }
}
