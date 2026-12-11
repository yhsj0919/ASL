package dev.asl.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.asl.MainActivity
import dev.asl.runtime.UbuntuRuntime
import dev.asl.window.ApplicationLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal object LinuxNotifications {
    private const val channel = "linux-events"
    private const val silentChannel = "linux-events-silent"
    private const val tag = "linux-event"
    private const val trayTag = "linux-tray"
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var media: LinuxMedia? = null

    fun mediaEnabled(context: Context) = settings(context).getBoolean("music", false) &&
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun trayEnabled(context: Context) = settings(context).getBoolean("tray", false) &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun setTrayEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("tray", enabled).apply()
        start(context)
    }

    fun setMediaEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("music", enabled).apply()
        start(context)
    }

    private var mediaProcess: Process? = null
    private var process: Process? = null
    private var output: java.io.BufferedWriter? = null

    fun enabled(context: Context) = settings(context).getBoolean("events", false) &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun settings(context: Context) = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("events", enabled).apply()
        start(context)
    }

    @Synchronized fun start(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel, "Linux 搴旂敤閫氱煡", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
        })
        manager.createNotificationChannel(NotificationChannel(silentChannel, "Linux 静默通知", NotificationManager.IMPORTANCE_LOW))
        if (!enabled(app)) clear(manager, tag)
        if (!trayEnabled(app)) clear(manager, trayTag)
        if (media == null) media = LinuxMedia(app, ::send)
        if (!mediaEnabled(app)) media?.clear()
        val runtime = UbuntuRuntime(app)
        if (!runtime.installed) return
        if (process?.isAlive == true) {
            startMedia(runtime)
            send(JSONObject().put("enabled", enabled(app)))
            send(JSONObject().put("mediaEnabled", mediaEnabled(app)))
            send(JSONObject().put("trayEnabled", trayEnabled(app)))
            return
        }
        try {
            val child = runtime.startNotificationBus(File(app.filesDir, "linux-notifications.log"))
            process = child
            output = child.outputStream.bufferedWriter()
            startMedia(runtime)
            send(JSONObject().put("enabled", enabled(app)))
            send(JSONObject().put("mediaEnabled", mediaEnabled(app)))
            send(JSONObject().put("trayEnabled", trayEnabled(app)))
            Thread {
                try {
                    child.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            val event = JSONObject(line)
                            synchronized(this) {
                                if (process === child && event.has("media")) {
                                    main.post { if (process === child && mediaEnabled(app)) media?.update(event.optJSONObject("media")) }
                                } else if (process === child && if (event.optBoolean("tray")) trayEnabled(app) else enabled(app)) {
                                    publish(app, runtime, manager, event)
                                }
                            }
                        }
                    }
                } catch (error: Exception) {
                    android.util.Log.e("ASL", "Linux notification bridge stopped", error)
                } finally {
                    synchronized(this) {
                        if (process === child) {
                            process = null
                            output = null
                            clear(manager, tag)
                            clear(manager, trayTag)
                            main.post { if (process == null) media?.clear() }
                        }
                    }
                    child.destroy()
                }
            }.apply { name = "asl-linux-notifications"; start() }
        } catch (error: java.io.IOException) {
            android.util.Log.e("ASL", "Could not start Linux notification bridge", error)
        }
    }

    private fun startMedia(runtime: UbuntuRuntime) {
        if (mediaProcess?.isAlive == true) return
        try {
            mediaProcess = runtime.startSharedMedia()
        } catch (error: java.io.IOException) {
            android.util.Log.e("ASL", "Could not start Linux media service", error)
        }
    }

    private fun clear(manager: NotificationManager, notificationTag: String) {
        manager.activeNotifications.filter { it.tag == notificationTag || it.tag?.startsWith("$notificationTag:") == true }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun publish(context: Context, runtime: UbuntuRuntime, manager: NotificationManager, event: JSONObject) {
        val id = event.getInt("id")
        val tray = event.optBoolean("tray")
        if (event.optBoolean("close")) {
            manager.cancel(tag, id)
            return
        }
        val desktop = event.optString("desktop").removeSuffix(".desktop")
        val app = if (desktop.isBlank()) null else runtime.applications().firstOrNull {
            it.id.removeSuffix(".desktop") == desktop
        }
        if (tray && app == null) return
        fun intent(key: String, open: Boolean): PendingIntent {
            val action = Intent(context, if (open) NotificationOpenActivity::class.java else NotificationActionReceiver::class.java)
                .setData(Uri.Builder().scheme("asl").authority("notification").appendPath(id.toString()).appendPath(key).build())
                .putExtra("id", id).putExtra("key", key).putExtra("desktop", app?.id)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return if (open) PendingIntent.getActivity(context, 0, action, flags)
                else PendingIntent.getBroadcast(context, 0, action, flags)
        }
        val body = if (tray) "托盘提示需要关注，轻点打开应用。" else event.optString("body")
        val builder = Notification.Builder(context, if (event.optBoolean("silent")) silentChannel else channel)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(if (tray) "${app?.name}有新活动" else event.optString("title").ifBlank { app?.name ?: event.optString("app") })
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setSubText(app?.name ?: event.optString("app"))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(intent("default", true))
        app?.icon?.let { BitmapFactory.decodeFile(it.path) }?.let { builder.setLargeIcon(it) }
        val timeout = event.optLong("timeout")
        if (timeout > 0) builder.setTimeoutAfter(timeout)
        val progress = event.optInt("progress", -1)
        if (progress in 0..100) builder.setProgress(100, progress, false)
        val actions = event.getJSONArray("actions")
        for (index in 0 until actions.length()) {
            val action = actions.getJSONObject(index)
            val key = action.getString("key")
            if (key != "default" && action.getString("label").isNotBlank()) builder.addAction(Notification.Action.Builder(
                null, action.getString("label"), intent(key, false),
            ).build())
        }
        if (tray) manager.notify("$trayTag:$desktop", 0, builder.build())
        else manager.notify(tag, id, builder.build())
    }

    @Synchronized fun invoke(context: Context, intent: Intent) {
        if (!enabled(context)) return
        send(JSONObject().put("id", intent.getIntExtra("id", 0)).put("action", intent.getStringExtra("key")))
    }

    @Synchronized private fun send(data: JSONObject) {
        try {
            output?.apply { appendLine(data.toString()); flush() }
        } catch (error: java.io.IOException) {
            android.util.Log.w("ASL", "Linux notification command failed", error)
        }
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = LinuxNotifications.invoke(context, intent)
}

class NotificationOpenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LinuxNotifications.invoke(this, intent)
        lifecycleScope.launch {
            val id = intent.getStringExtra("desktop")
            val app = withContext(Dispatchers.IO) {
                if (id == null) null else UbuntuRuntime(applicationContext).applications().firstOrNull { it.id == id }
            }
            if (app != null) ApplicationLauncher.open(this@NotificationOpenActivity, app)
            else startActivity(Intent(this@NotificationOpenActivity, MainActivity::class.java))
            finish()
        }
    }
}
