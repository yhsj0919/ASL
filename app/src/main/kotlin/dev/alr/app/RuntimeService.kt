package dev.alr.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import dev.alr.runtime.StepStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RuntimeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runtime get() = (application as AlrApplication).runtime
    private var startup: Job? = null

    override fun onCreate() {
        super.onCreate()
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("runtime", "Linux 会话", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun notification(status: String) = Notification.Builder(this, "runtime")
            .setSmallIcon(R.drawable.ic_terminal)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(status)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()

        val initialStatus = notificationStatus(runtime.session.value)
        startForeground(1, notification(initialStatus))
        scope.launch {
            var displayedStatus = initialStatus
            runtime.session.map(::notificationStatus).distinctUntilChanged().collect { status ->
                if (status != displayedStatus) {
                    notifications.notify(1, notification(status))
                    displayedStatus = status
                }
            }
        }
    }

    private fun notificationStatus(session: SessionState): String = when (session.phase) {
        SessionPhase.STOPPED -> session.message
        SessionPhase.PREPARING -> {
            val step = session.preparation.firstOrNull { it.status == StepStatus.IN_PROGRESS }?.step
            val title = step?.title ?: "正在准备 Debian"
            if (step != null && step.downloadBytes > 0 && session.totalBytes > 0) {
                val percent = (100.0 * session.downloadedBytes / session.totalBytes).toInt().coerceIn(0, 100)
                "$title · $percent%"
            } else title
        }
        SessionPhase.STARTING -> session.message
        SessionPhase.READY -> "Debian 正在运行"
        SessionPhase.STOPPING -> "正在关闭 Debian"
        SessionPhase.FAILED -> "Debian 会话失败"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            scope.launch {
                startup?.cancelAndJoin()
                try {
                    runtime.stop()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } catch (e: Exception) {
                    Log.e("ALR", "Stop failed", e)
                }
            }
        } else if (startup?.isActive != true && (intent?.action == ACTION_INSTALL_GRAPHICS || runtime.session.value.phase != SessionPhase.READY)) {
            startup = scope.launch {
                try {
                    if (runtime.session.value.phase == SessionPhase.FAILED) runtime.stop()
                    if (intent?.action == ACTION_INSTALL_GRAPHICS) {
                        runtime.stop()
                        runtime.enableGraphics()
                    }
                    runtime.start()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("ALR", "Start failed", e)
                    if (runtime.session.value.phase == SessionPhase.FAILED) stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        const val ACTION_START = "dev.alr.START"
        const val ACTION_STOP = "dev.alr.STOP"
        const val ACTION_INSTALL_GRAPHICS = "dev.alr.INSTALL_GRAPHICS"
    }
}
