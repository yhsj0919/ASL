package dev.alr.integration.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.alr.runtime.LinuxMediaCommand
import dev.alr.runtime.LinuxPlayer
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LinuxNotifications(private val context: Context, private val runtime: RuntimeBackend,
    private val icon: Int, private val applicationIcon: suspend (String) -> ByteArray?,
    private val open: (String?) -> PendingIntent) {
    private val prefs = context.getSharedPreferences("integrations", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val enabled = MutableStateFlow(prefs.getBoolean("notifications", false) && eventPermissionGranted())
    val state = enabled.asStateFlow()
    private val music = MutableStateFlow(prefs.getBoolean("musicNotifications", false))
    val musicState = music.asStateFlow()
    private var mediaSession: MediaSession? = null
    private var player: LinuxPlayer? = null
    private var artwork: Bitmap? = null
    private var artworkJob: Job? = null
    private var playerIcon: Icon? = null
    private var playerIconJob: Job? = null
    private val actionBroadcast = "${context.packageName}.LINUX_NOTIFICATION_ACTION"

    private fun eventPermissionGranted() =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun setNotifications(enabled: Boolean) {
        this.enabled.value = enabled && eventPermissionGranted()
        prefs.edit().putBoolean("notifications", this.enabled.value).apply()
        if (!this.enabled.value) clearEvents()
    }

    fun setMusicNotifications(enabled: Boolean) {
        music.value = enabled
        prefs.edit().putBoolean("musicNotifications", enabled).apply()
        if (!enabled) clearMusic()
    }

    private fun clearEvents() {
        manager.activeNotifications.filter { it.tag == "linux" }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    private fun clearMusic() {
        val session = mediaSession ?: return
        player = null
        artwork = null
        artworkJob?.cancel()
        artworkJob = null
        playerIconJob?.cancel()
        playerIconJob = null
        playerIcon = null
        mediaSession = null
        session.release()
        manager.cancel("linux-music", 1)
    }

    private fun actionIntent(id: Int, key: String): PendingIntent {
        val intent = Intent(actionBroadcast).setPackage(context.packageName)
            .setData(Uri.Builder().scheme("alr-notification").authority("action")
                .appendPath(id.toString()).appendPath(key).build())
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionReceiver(scope: CoroutineScope) = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val path = intent.data?.pathSegments ?: return
            val id = path.firstOrNull()?.toIntOrNull() ?: return
            val key = path.getOrNull(1) ?: return
            if (!enabled.value) return
            val result = goAsync()
            scope.launch {
                try {
                    if (runtime.invokeNotificationAction(id, key)) manager.cancel("linux", id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.d("ALR", "Linux notification action unavailable", failure)
                } finally {
                    result.finish()
                }
            }
        }
    }

    private fun showPlayer(next: LinuxPlayer?, scope: CoroutineScope) {
        if (next == null) {
            clearMusic()
            return
        }
        val previous = player
        if (next == previous) return
        val artworkChanged = next.artworkUri != previous?.artworkUri
        val playerIconChanged = next.desktopEntry != previous?.desktopEntry
        if (playerIconChanged) {
            playerIconJob?.cancel()
            playerIconJob = null
            playerIcon = null
        }
        if (artworkChanged) {
            artworkJob?.cancel()
            artworkJob = null
            artwork = null
        }
        player = next
        val session = mediaSession ?: MediaSession(context, "ASL Linux media").also {
            mediaSession = it
            it.setCallback(object : MediaSession.Callback() {
                private fun control(operation: suspend (LinuxPlayer) -> Unit) {
                    val current = player ?: return
                    scope.launch {
                        try {
                            operation(current)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            Log.d("ALR", "Linux playback control unavailable", failure)
                        }
                    }
                }
                private fun send(command: LinuxMediaCommand) = control { runtime.controlMedia(it.name, command) }
                override fun onPlay() = send(LinuxMediaCommand.PLAY)
                override fun onPause() = send(LinuxMediaCommand.PAUSE)
                override fun onSkipToPrevious() = send(LinuxMediaCommand.PREVIOUS)
                override fun onSkipToNext() = send(LinuxMediaCommand.NEXT)
                override fun onSeekTo(pos: Long) = control { current ->
                    val track = current.trackId
                    if (current.canSeek && track != null && current.durationMillis > 0) {
                        runtime.seekMedia(current.name, track, pos.coerceIn(0, current.durationMillis))
                    }
                }
            })
        }
        val actions = listOf(
            PlaybackState.ACTION_PLAY to next.canPlay,
            PlaybackState.ACTION_PAUSE to next.canPause,
            PlaybackState.ACTION_PLAY_PAUSE to (next.canPlay && next.canPause),
            PlaybackState.ACTION_SKIP_TO_PREVIOUS to next.canPrevious,
            PlaybackState.ACTION_SKIP_TO_NEXT to next.canNext,
            PlaybackState.ACTION_SEEK_TO to (next.canSeek && next.trackId != null && next.durationMillis > 0)
        ).sumOf { (action, supported) -> if (supported) action else 0L }
        val positionOnly = previous?.copy(positionMillis = next.positionMillis) == next
        session.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(if (next.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                next.positionMillis, if (next.playing) 1f else 0f)
            .build())
        if (positionOnly) return
        updateMediaCard(next, session)
        val desktop = next.desktopEntry
        if (playerIconChanged && desktop != null) {
            playerIconJob = scope.launch {
                val bitmap = try {
                    applicationIcon(desktop)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.d("ALR", "Linux player icon unavailable", failure)
                    null
                }
                val current = player
                if (bitmap != null && current?.desktopEntry == desktop && mediaSession === session) {
                    playerIcon = Icon.createWithBitmap(bitmap)
                    updateMediaCard(current, session)
                }
            }
        }
        val uri = next.artworkUri
        if (artworkChanged && uri != null) {
            artworkJob = scope.launch {
                val cover = try {
                    loadMediaArtwork(runtime, uri)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.d("ALR", "Linux cover artwork unavailable", failure)
                    null
                }
                val current = player
                if (cover != null && current?.artworkUri == uri && mediaSession === session) {
                    artwork = cover
                    updateMediaCard(current, session)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateMediaCard(next: LinuxPlayer, session: MediaSession) {
        val title = next.title.ifBlank { next.app }
        val target = open(next.desktopEntry)
        session.setSessionActivity(target)
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, next.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, next.album)
            .apply {
                if (next.durationMillis >= 0) putLong(MediaMetadata.METADATA_KEY_DURATION, next.durationMillis)
                artwork?.let {
                    putBitmap(MediaMetadata.METADATA_KEY_ART, it)
                    putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
                }
            }
            .build())
        session.isActive = true
        manager.notify("linux-music", 1, Notification.Builder(context, "linux-music")
            .setSmallIcon(playerIcon ?: Icon.createWithResource(context, icon))
            .setLargeIcon(artwork)
            .setContentTitle(title)
            .setContentText(next.artist)
            .setSubText(next.app)
            .setContentIntent(target)
            .setOnlyAlertOnce(true)
            .setOngoing(next.playing)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .build())
    }

    @SuppressLint("MissingPermission")
    suspend fun relayNotifications(scope: CoroutineScope) {
        val receiver = actionReceiver(scope)
        context.registerReceiver(receiver, IntentFilter(actionBroadcast).apply { addDataScheme("alr-notification") },
            Context.RECEIVER_NOT_EXPORTED)
        try {
            pollNotifications(scope)
        } finally {
            context.unregisterReceiver(receiver)
            clearMusic()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun pollNotifications(scope: CoroutineScope) {
        val channel = "linux-applications"
        manager.createNotificationChannel(NotificationChannel(channel, "Linux 应用通知", NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel("linux-urgent", "Linux 紧急通知", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(
            NotificationChannel("linux-quiet", "Linux 静默通知", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
            }
        )
        manager.createNotificationChannel(NotificationChannel("linux-music", "Linux 音乐播放", NotificationManager.IMPORTANCE_LOW))

        var listening = false
        while (true) {
            val session = runtime.session.value
            if (session.phase != SessionPhase.READY || !session.graphicsReady) {
                if (listening) clearEvents()
                listening = false
                clearMusic()
            } else {
                if (enabled.value && !eventPermissionGranted()) setNotifications(false)
                val enabled = this.enabled.value
                val musicEnabled = music.value
                if (enabled || listening || musicEnabled) {
                    try {
                        val notifications = runtime.notifications(enabled, musicEnabled)
                        listening = enabled
                        if (enabled && this.enabled.value) for (item in notifications.events) {
                            if (item.closed) {
                                manager.cancel("linux", item.id)
                            } else {
                                val default = item.actions.firstOrNull { it.key == "default" }
                                val eventChannel = when (item.urgency) {
                                    0 -> "linux-quiet"
                                    2 -> "linux-urgent"
                                    else -> channel
                                }
                                val builder = NotificationCompat.Builder(context, eventChannel)
                                    .setSmallIcon(icon)
                                    .setContentTitle(item.title.ifBlank { item.app.ifBlank { "Linux 应用" } })
                                    .setSubText(item.app)
                                    .setContentText(item.body)
                                    .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
                                    .setContentIntent(default?.let { actionIntent(item.id, it.key) } ?: open(item.desktopEntry))
                                    .setOnlyAlertOnce(true)
                                    .setAutoCancel(true)
                                if (item.urgency == 0) builder.setSilent(true)
                                if (item.progress in 0..100) builder.setProgress(100, item.progress, false)
                                if (item.timeoutMillis > 0) builder.setTimeoutAfter(item.timeoutMillis)
                                item.actions.filter { it.key != "default" && it.label.isNotBlank() }.take(3).forEach {
                                    builder.addAction(0, it.label, actionIntent(item.id, it.key))
                                }
                                manager.notify("linux", item.id, builder.build())
                            }
                        }
                        if (music.value) showPlayer(notifications.player, scope)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Log.d("ALR", "Notification relay unavailable", failure)
                    }
                }
            }
            delay(750)
        }
    }
}

