package dev.alr.runtime

enum class CaptureSource { MICROPHONE, CAMERA }

data class LinuxNotification(val id: Int, val app: String, val title: String, val body: String,
    val closed: Boolean, val desktopEntry: String?, val actions: List<LinuxNotificationAction>,
    val urgency: Int, val progress: Int, val timeoutMillis: Long)

data class LinuxNotificationAction(val key: String, val label: String)

data class LinuxPlayer(val name: String, val app: String, val desktopEntry: String?,
    val title: String, val artist: String, val album: String, val playing: Boolean,
    val canPlay: Boolean, val canPause: Boolean, val canPrevious: Boolean, val canNext: Boolean,
    val positionMillis: Long, val durationMillis: Long, val artworkUri: String?,
    val trackId: String?, val canSeek: Boolean)

data class LinuxNotificationState(val events: List<LinuxNotification>, val player: LinuxPlayer?)

enum class LinuxMediaCommand(val method: String) {
    PLAY("Play"), PAUSE("Pause"), PREVIOUS("Previous"), NEXT("Next")
}
