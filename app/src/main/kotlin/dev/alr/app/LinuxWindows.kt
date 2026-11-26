package dev.alr.app

import android.app.Activity
import android.app.ActivityOptions
import android.app.ActivityManager
import android.app.Application
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.util.Log
import dev.alr.runtime.LinuxWindow
import dev.alr.runtime.LinuxApplication
import dev.alr.integration.clipboard.LinuxClipboard
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.SessionPhase
import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Observes Guest windows; Android activities only hold their own display connections. */
class LinuxWindows(application: Application, private val runtime: RuntimeBackend, scope: CoroutineScope,
    clipboardEnabled: () -> Boolean, private val onBackground: () -> Unit) : Application.ActivityLifecycleCallbacks {
    private val mutableState = MutableStateFlow<List<LinuxWindow>>(emptyList())
    val state = mutableState.asStateFlow()
    private val applicationCatalog = MutableStateFlow<Map<String, LinuxApplication>>(emptyMap())
    internal val catalog = applicationCatalog.asStateFlow()

    internal fun updateCatalog(applications: List<LinuxApplication>) {
        applicationCatalog.value = applications.associateBy { it.id }
    }
    private var foreground = WeakReference<Activity>(null)
    private val opened = mutableSetOf<Long>()
    private val hosts = mutableMapOf<Long, WeakReference<LinuxWindowActivity>>()
    private val visibleActivities = mutableSetOf<Activity>()

    init {
        application.registerActivityLifecycleCallbacks(this)
        scope.launch {
            LinuxClipboard(runtime).sync(clipboardEnabled) {
                foreground.get()?.takeIf { it is LinuxWindowActivity && it.hasWindowFocus() }
            }
        }
        scope.launch {
            var reportedError = false
            while (true) {
                try {
                    val session = runtime.session.value
                    val windows = if (session.phase == SessionPhase.READY && session.graphicsReady) runtime.windows() else emptyList()
                    mutableState.value = windows
                    opened.retainAll(windows.map { it.id }.toSet())
                    foreground.get()?.let { activity ->
                        for (window in windows) if (!window.popup && window.id !in opened) open(activity, window)
                    }
                    reportedError = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (!reportedError) Log.w("ALR", "Window discovery failed", error)
                    reportedError = true
                }
                delay(500)
            }
        }
    }

    fun open(activity: Activity, window: LinuxWindow) {
        if (window.popup) return
        val fromShortcut = activity is LinuxShortcutActivity ||
            (activity is LinuxDialogActivity && activity.intent.getBooleanExtra(RETURN_HOME, false))
        val existing = hosts[window.id]?.get()?.takeUnless { it.isFinishing }
        // A fresh shortcut tap gives the launcher a new task to animate back to its icon.
        // Reattach the existing Guest window there without closing or relaunching it.
        val reattach = activity is LinuxShortcutActivity && existing != null && existing.taskId != activity.taskId
        if (existing != null && !reattach) {
            val task = activity.getSystemService(ActivityManager::class.java).appTasks
                .firstOrNull { it.taskInfo.taskId == existing.taskId }
            if (task != null) {
                if (fromShortcut) existing.intent.putExtra(RETURN_HOME, true)
                else if (activity is MainActivity) existing.intent.removeExtra(RETURN_HOME)
                task.moveToFront()
                return
            }
        }
        val hasParent = window.parentId != null && state.value.any { it.id == window.parentId }
        val dialog = hasParent || window.dialog || window.modal
        val parent = if (hasParent) hosts[window.parentId]?.get() ?: return else null
        val placement = if (parent != null) parent.screenBounds(window) ?: return else null
        val startup = dialog && !hasParent
        val handoff = !dialog && window.pid > 0 && activity is LinuxDialogActivity &&
            activity.intent.getIntExtra("startupPid", 0) == window.pid
        // Keep the launcher's shortcut identity on the task that hosts the Linux window.
        val sameTaskHandoff = !dialog && (handoff || activity is LinuxShortcutActivity)
        val target = when {
            dialog -> LinuxDialogActivity::class.java
            sameTaskHandoff -> LinuxTaskWindowActivity::class.java
            else -> LinuxWindowActivity::class.java
        }
        val intent = Intent(activity, target)
            .setData(Uri.parse("alr://window/${window.id}"))
            .putExtra("window", window.id).putExtra("title", window.title)
            .putExtra("width", placement?.width() ?: window.width).putExtra("height", placement?.height() ?: window.height)
            .putExtra("left", placement?.left ?: 0).putExtra("top", placement?.top ?: 0)
            .putExtra("modal", window.modal || startup)
            .putExtra("standalone", startup)
            .putExtra("startupPid", if (startup) window.pid else 0)
            .putExtra(RETURN_HOME, fromShortcut)
        if (!dialog && !sameTaskHandoff) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        val options = if (!dialog && !sameTaskHandoff && activity.isInMultiWindowMode) {
            val metrics = activity.resources.displayMetrics
            val width = window.width.coerceIn(480, metrics.widthPixels)
            val height = (window.height + (56 * metrics.density).toInt()).coerceIn(320, metrics.heightPixels)
            val left = (metrics.widthPixels - width) / 2
            val top = (metrics.heightPixels - height) / 2
            ActivityOptions.makeBasic().setLaunchBounds(Rect(left, top, left + width, top + height)).toBundle()
        } else null
        opened.add(window.id)
        (parent ?: activity).startActivity(intent, options)
        if (reattach && existing != null) {
            if (existing.isTaskRoot) existing.finishAndRemoveTask() else existing.finish()
        }
        if (handoff) activity.finish()
    }

    companion object {
        internal const val RETURN_HOME = "dev.alr.app.RETURN_HOME"
    }
    override fun onActivityResumed(activity: Activity) { foreground = WeakReference(activity) }
    override fun onActivityPaused(activity: Activity) { if (foreground.get() === activity) foreground.clear() }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is LinuxWindowActivity) activity.intent.data?.lastPathSegment?.toLongOrNull()?.let {
            hosts[it] = WeakReference(activity)
        }
    }
    override fun onActivityStarted(activity: Activity) {
        visibleActivities.add(activity)
    }
    override fun onActivityStopped(activity: Activity) {
        visibleActivities.remove(activity)
        if (visibleActivities.isEmpty()) onBackground()
    }
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        if (activity is LinuxWindowActivity) {
            val id = activity.intent.data?.lastPathSegment?.toLongOrNull()
            if (hosts[id]?.get() === activity) hosts.remove(id)
        }
    }
}
