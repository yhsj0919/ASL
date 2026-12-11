package dev.asl.window

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import dev.asl.R

class DesktopSessionActivity : X11WindowActivity() {
    private var keepingDesktop = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isFinishing) {
            startForegroundService(Intent(this, DesktopSessionService::class.java))
            keepingDesktop = true
        }
    }

    override fun onDestroy() {
        if (keepingDesktop && !desktopStaysRunning) stopService(Intent(this, DesktopSessionService::class.java))
        super.onDestroy()
    }

    companion object {
        internal val sessionUri = Uri.parse("asl://desktop/session")

        internal fun sessionIntent(context: Context, requestExit: Boolean = false, disconnect: Boolean = false) =
            Intent(context, DesktopSessionActivity::class.java)
                .setData(sessionUri)
                .putStringArrayListExtra("command", arrayListOf("/bin/bash", "/opt/asl-x11/desktop-session"))
                .putExtra("title", "Linux 桌面")
                .putExtra("showCloseConfirmation", requestExit)
                .putExtra("disconnectDesktopDisplay", disconnect)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

class DesktopSessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = "linux-desktop-session"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Linux 桌面会话", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, DesktopSessionActivity.sessionIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val exit = PendingIntent.getActivity(this, 1, DesktopSessionActivity.sessionIntent(this, requestExit = true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(1826, Notification.Builder(this, channel)
            .setSmallIcon(R.mipmap.ic_asl_launcher)
            .setContentTitle("Linux 桌面正在运行")
            .setContentText("点按返回桌面")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "结束桌面会话", exit).build())
            .setOngoing(true)
            .build())
        return START_NOT_STICKY
    }
}
