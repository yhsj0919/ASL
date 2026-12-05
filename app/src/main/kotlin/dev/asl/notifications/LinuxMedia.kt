package dev.asl.notifications

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

internal class LinuxMedia(private val context: Context, private val send: (JSONObject) -> Unit) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: MediaSession? = null
    private var player: JSONObject? = null
    private var artworkUri = ""
    private var artwork: Bitmap? = null
    private var artworkJob: Job? = null
    private var lastNotice: String? = null

    fun update(next: JSONObject?) {
        if (next == null) {
            clear()
            return
        }
        player = next
        val uri = next.optString("artwork")
        if (uri != artworkUri) {
            artworkUri = uri
            artwork = null
            artworkJob?.cancel()
            if (uri.isNotEmpty()) artworkJob = scope.launch {
                val image = try {
                    loadMediaArtwork(File(context.filesDir, "ubuntu"), uri)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("ASL", "Media artwork unavailable", error)
                    null
                }
                if (artworkUri == uri && player != null) {
                    artwork = image
                    publish()
                }
            }
        }
        publish()
    }

    private fun command(name: String, position: Long? = null) {
        val state = player ?: return
        val message = JSONObject().put("player", state.getString("name")).put("command", name)
        if (position != null) message.put("track", state.optString("track")).put("position", position * 1000)
        send(message)
    }

    private fun createSession(): MediaSession {
        manager.createNotificationChannel(NotificationChannel("linux-music", "Linux 音乐播放", NotificationManager.IMPORTANCE_LOW))
        return MediaSession(context, "ASL Linux").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = command("Play")
                override fun onPause() = command("Pause")
                override fun onSkipToPrevious() = command("Previous")
                override fun onSkipToNext() = command("Next")
                override fun onSeekTo(pos: Long) = command("SetPosition", pos)
            })
            isActive = true
        }
    }

    private fun publish() {
        val state = player ?: return
        val media = session ?: createSession().also { session = it }
        val title = state.optString("title").ifBlank { state.optString("app") }
        val artist = state.optString("artist")
        val playing = state.optBoolean("playing")
        val controls = mapOf("play" to PlaybackState.ACTION_PLAY, "pause" to PlaybackState.ACTION_PAUSE,
            "previous" to PlaybackState.ACTION_SKIP_TO_PREVIOUS, "next" to PlaybackState.ACTION_SKIP_TO_NEXT,
            "seek" to PlaybackState.ACTION_SEEK_TO)
        val actions = controls.entries.fold(0L) { mask, (key, flag) -> if (state.optBoolean(key)) mask or flag else mask }
        val status = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val position = state.optLong("position_us", -1)
        media.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(status, if (position >= 0) position / 1000 else -1, if (playing) 1f else 0f).build())
        val notice = JSONObject(state.toString()).apply {
            remove("position_us")
            put("artworkLoaded", artwork != null)
        }.toString()
        if (notice == lastNotice) return
        lastNotice = notice
        media.setMetadata(MediaMetadata.Builder().apply {
            putString(MediaMetadata.METADATA_KEY_TITLE, title)
            putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            putString(MediaMetadata.METADATA_KEY_ALBUM, state.optString("album"))
            val duration = state.optLong("duration_us", -1)
            if (duration >= 0) putLong(MediaMetadata.METADATA_KEY_DURATION, duration / 1000)
            artwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        }.build())
        val open = PendingIntent.getActivity(context, 1, Intent(context, NotificationOpenActivity::class.java)
            .putExtra("desktop", state.optString("desktop").removeSuffix(".desktop") + ".desktop"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        media.setSessionActivity(open)
        manager.notify("linux-music", 1, Notification.Builder(context, "linux-music")
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText(artist)
            .setSubText(state.optString("app")).setContentIntent(open).setLargeIcon(artwork).setOnlyAlertOnce(true)
            .setStyle(Notification.MediaStyle().setMediaSession(media.sessionToken)).build())
    }

    fun clear() {
        artworkJob?.cancel()
        artworkUri = ""
        artwork = null
        player = null
        lastNotice = null
        session?.release()
        session = null
        manager.cancel("linux-music", 1)
    }
}
