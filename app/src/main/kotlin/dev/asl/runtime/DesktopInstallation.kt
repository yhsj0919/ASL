package dev.asl.runtime

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal object DesktopInstallation {
    data class State(
        val running: Boolean = false,
        val error: String? = null,
        val downloadBytes: Long? = null,
        val downloading: Boolean = false,
        val percent: Int? = null,
        val configuring: Boolean = false,
    )

    private val scope = CoroutineScope(Dispatchers.IO)
    private val status = MutableStateFlow(State())
    val state = status.asStateFlow()

    fun start(runtime: UbuntuRuntime) {
        val current = status.value
        if (current.running || runtime.desktopInstalled()) return
        if (!status.compareAndSet(current, State(running = true))) return
        scope.launch {
            try {
                runtime.installDesktop(onDownloadSize = { bytes ->
                    status.value = status.value.copy(downloadBytes = bytes)
                }) { line ->
                    val previous = status.value
                    val fields = line.split(':', limit = 4)
                    val percentage = fields.getOrNull(2)?.toDoubleOrNull()
                        ?.toInt()?.coerceIn(0, 100)
                    val next = when {
                        fields.first() == "dlstatus" ->
                            previous.copy(downloading = true, percent = percentage)
                        fields.first() == "pmstatus" ->
                            previous.copy(downloading = false, configuring = true, percent = percentage)
                        line.startsWith("Get:") && !previous.configuring ->
                            previous.copy(downloading = true)
                        else -> previous
                    }
                    status.value = next
                }
                status.value = State()
            } catch (failure: IOException) {
                status.value = State(error = failure.localizedMessage)
            } catch (failure: IllegalStateException) {
                status.value = State(error = failure.localizedMessage)
            } finally {
                if (status.value.running) status.value = State()
            }
        }
    }
}
