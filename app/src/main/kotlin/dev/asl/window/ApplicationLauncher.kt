package dev.asl.window

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import dev.asl.runtime.decodeApplicationIcon
import android.graphics.drawable.Icon
import android.os.Bundle
import android.net.Uri
import java.io.File
import java.util.UUID
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.asl.runtime.LinuxApplication
import dev.asl.runtime.DesktopLaunchSettings
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.splitLaunchArguments
import dev.asl.runtime.defaultsToSandboxCompatibility
import dev.asl.runtime.launchExecutableIndex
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
        DesktopLaunchSettings.settingsChanged(context)
    }

    private const val noSandboxArgument = "--no-sandbox"

    private fun sandboxPreference(context: Context, applicationId: String): Boolean? {
        val prefs = context.getSharedPreferences("application-sandbox-compatibility", Context.MODE_PRIVATE)
        return if (prefs.contains(applicationId)) prefs.getBoolean(applicationId, false) else null
    }

    fun usesSandboxCompatibility(context: Context, application: LinuxApplication): Boolean =
        sandboxPreference(context, application.id) ?: (
            defaultsToSandboxCompatibility(java.io.File(context.filesDir, "ubuntu"), application.command) ||
                noSandboxArgument in application.command.drop(1).takeWhile { it != "--" } ||
                noSandboxArgument in splitLaunchArguments(launchArguments(context, application.id))
                    .orEmpty().takeWhile { it != "--" }
        )

    fun saveSandboxCompatibility(context: Context, applicationId: String, enabled: Boolean) {
        context.getSharedPreferences("application-sandbox-compatibility", Context.MODE_PRIVATE)
            .edit().putBoolean(applicationId, enabled).apply()
        DesktopLaunchSettings.settingsChanged(context)
    }

    private fun javaAccessibilityPreferences(context: Context) =
        context.getSharedPreferences("application-java-accessibility", Context.MODE_PRIVATE)

    fun usesJavaAccessibility(context: Context, applicationId: String): Boolean =
        javaAccessibilityPreferences(context).getBoolean(applicationId, false)

    fun saveJavaAccessibility(context: Context, applicationId: String, enabled: Boolean) {
        javaAccessibilityPreferences(context).edit().putBoolean(applicationId, enabled).apply()
        DesktopLaunchSettings.settingsChanged(context)
    }

    private data class RunningApplicationTask(
        val applicationId: String,
        val task: ActivityManager.AppTask,
        val taskId: Int,
        val uri: Uri,
    )

    private fun runningApplicationTasks(context: Context) =
        context.getSystemService(ActivityManager::class.java).appTasks.mapNotNull { task ->
            val info = task.taskInfo ?: return@mapNotNull null
            val target = info.baseIntent?.data
            val id = target?.takeIf { it.scheme == "asl" && it.authority == "application" }
                ?.pathSegments?.singleOrNull()
            if (id == null || !info.isRunning) null else RunningApplicationTask(id, task, info.taskId, target)
        }

    data class ApplicationWindowState(val running: Boolean = false, val tray: Boolean = false)

    fun runningApplications(context: Context, runtime: UbuntuRuntime): Map<String, ApplicationWindowState> =
        runningApplicationTasks(context).groupBy({ it.applicationId }, { it.taskId }).mapValues { (_, tasks) ->
            ApplicationWindowState(running = true, tray = tasks.any { runtime.hasSessionTray(100 + it) })
        }

    fun openTray(context: Context, runtime: UbuntuRuntime, applicationId: String, menu: Boolean = false) =
        openExisting(context, applicationId, if (menu) "openTrayMenu" else "openTray") {
            runtime.hasSessionTray(100 + it)
        }

    fun focusExistingWindow(context: Context, id: String): Boolean {
        val running = runningApplicationTasks(context).firstOrNull { it.applicationId == id } ?: return false
        running.task.moveToFront()
        return true
    }

    fun confirmLaunchWithDesktop(context: ComponentActivity, id: String, title: String, launch: () -> Unit): Boolean {
        val desktop = context.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
            val info = it.taskInfo
            info?.isRunning == true && info.baseIntent.data == Uri.parse("asl://desktop/session")
        } ?: return false
        val runtime = UbuntuRuntime(context)
        val display = 100 + (desktop.taskInfo?.taskId ?: return false)
        val launches = java.io.File(runtime.x11RuntimeDirectory(display), "desktop-apps")
        val matches = launches.listFiles()?.any { marker ->
            val pid = marker.name.toIntOrNull() ?: return@any false
            try {
                marker.readText() == id &&
                    java.io.File("/proc/$pid/environ").readText().split('\u0000')
                        .contains("ASL_DESKTOP_LAUNCH_ID=$id")
            } catch (_: java.io.IOException) {
                false
            }
        } == true
        if (matches) {
            desktop.moveToFront()
            context.finishAndRemoveTask()
            return true
        }
        android.app.AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage("Linux 桌面仍在运行。如果应用已在桌面打开，可切回桌面继续使用。")
            .setNegativeButton("切回桌面") { _, _ ->
                desktop.moveToFront()
                context.finishAndRemoveTask()
            }
            .setOnCancelListener { context.finishAndRemoveTask() }
            .setPositiveButton("继续打开") { _, _ -> launch() }
            .show()
        return true
    }

    fun requestWindowClose(context: Context, applicationId: String) =
        openExisting(context, applicationId, "showCloseConfirmation") { true }

    private fun openExisting(context: Context, applicationId: String, action: String, matches: (Int) -> Boolean) {
        val target = runningApplicationTasks(context)
            .firstOrNull { it.applicationId == applicationId && matches(it.taskId) } ?: return
        target.task.startActivity(context, windowIntent(context, applicationId)
            .setData(target.uri)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(action, true), null)
    }

    fun open(context: Context, application: LinuxApplication, file: String? = null, newWindow: Boolean = false,
        handlerCommand: List<String>? = null) {
        val tasks = context.getSystemService(ActivityManager::class.java).appTasks
        val target = applicationTaskUri(application.id)
        val existing = tasks.firstOrNull {
            val key = it.taskInfo?.baseIntent?.data
            key == target
        }
        val newCommand = application.newWindowCommand.takeIf { newWindow }
        val launchCommand = commandFor(context, application, handlerCommand ?: newCommand ?: application.command, file)
        val launch = windowIntent(context, application.id)
            .putStringArrayListExtra("command", ArrayList(launchCommand))
            .putExtra("title", application.name)
            .putExtra("taskIconPath", application.icon?.path)
        if (existing != null && newCommand == null) {
            launch.data = target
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
        val icon = application.icon?.let(::decodeApplicationIcon)?.let(Icon::createWithBitmap)
        val link = windowIntent(context, application.id)
        val manager = context.getSystemService(ShortcutManager::class.java)
        if (icon != null && manager.pinnedShortcuts.any { it.id == application.id }) {
            val shortcut = ShortcutInfo.Builder(context, application.id).setIcon(icon).setIntent(link).build()
            val updated = manager.updateShortcuts(listOf(shortcut))
            Toast.makeText(context, if (updated) "已更新桌面图标" else "无法更新桌面图标", Toast.LENGTH_SHORT).show()
            return
        }
        pinShortcut(context, application.id, application.name,
            icon ?: Icon.createWithResource(context, android.R.drawable.ic_menu_view), link)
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
        arguments: List<String> = splitLaunchArguments(launchArguments(context, application.id)).orEmpty(),
    ): List<String> {
        if (command.isEmpty()) return emptyList()
        val executable = launchExecutableIndex(command)
        val optionStart = (executable ?: 0) + 1
        val separator = command.indices.firstOrNull { it >= optionStart && command[it] == "--" }
            ?: command.size
        val options = command.drop(optionStart).take(separator - optionStart) + arguments
        val optionEnd = options.indexOf("--").takeIf { it >= 0 } ?: options.size
        val beforeSeparator = options.take(optionEnd)
        val preference = sandboxPreference(context, application.id)
        val enabled = preference ?: (defaultsToSandboxCompatibility(java.io.File(context.filesDir, "ubuntu"), command) ||
            noSandboxArgument in beforeSeparator)
        val root = File(context.filesDir, "ubuntu")
        val secretStore = executable?.let { command[it] }?.takeIf { it.startsWith('/') }?.let {
            val directory = File(root, it.removePrefix("/")).canonicalFile.parentFile
            sequenceOf(directory, directory?.parentFile).filterNotNull().any { location ->
                (File(location, "resources/app.asar").isFile || File(location, "resources/app/package.json").isFile) &&
                    File(location, "chrome_100_percent.pak").isFile
            }
        } == true && File(root, "usr/share/dbus-1/services/org.freedesktop.secrets.service").isFile &&
            beforeSeparator.none { it == "--password-store" || it.startsWith("--password-store=") }
        val configuredOptions = if (executable != null) {
            listOfNotNull(noSandboxArgument.takeIf { enabled },
                "--password-store=gnome-libsecret".takeIf { secretStore }) +
                beforeSeparator.filterNot { it == noSandboxArgument } + options.drop(optionEnd)
        } else {
            options
        }
        val configured = command.take(optionStart) + configuredOptions + command.drop(separator) + listOfNotNull(file)
        if (!usesJavaAccessibility(context, application.id)) return configured

        // Scope the JVM option to the selected application's process tree.
        val javaOptions = """export JAVA_TOOL_OPTIONS="${'$'}{JAVA_TOOL_OPTIONS:+${'$'}JAVA_TOOL_OPTIONS }-Djavax.accessibility.assistive_technologies=org.GNOME.Accessibility.AtkWrapper"; exec "${'$'}@" """
        return listOf("/bin/sh", "-c", javaOptions, "asl-java-accessibility") + configured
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
