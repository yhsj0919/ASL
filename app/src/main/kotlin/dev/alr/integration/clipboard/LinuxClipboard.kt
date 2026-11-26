package dev.alr.integration.clipboard

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.util.Log
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Sync only while a Linux window can read the Android system clipboard. */
class LinuxClipboard(private val runtime: RuntimeBackend) {
    suspend fun sync(enabled: () -> Boolean, focusedWindow: () -> Activity?) {
        var lastAndroid: String? = null
        var lastLinux: String? = null
        while (true) {
            val session = runtime.session.value
            val activity = focusedWindow()
            if (session.phase != SessionPhase.READY || !session.graphicsReady) {
                lastAndroid = null
                lastLinux = null
            } else if (enabled() && activity != null) {
                val clipboard = activity.getSystemService(ClipboardManager::class.java)
                val android = clipboard.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.text?.toString()
                val outgoing = android?.takeIf { it != lastAndroid && it.toByteArray().size <= 256 * 1024 }
                try {
                    val linux = runtime.exchangeClipboard(outgoing)
                    if (enabled() && focusedWindow() === activity) {
                        val current = clipboard.primaryClip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.text?.toString()
                        if (current == android) {
                            if (outgoing == null && linux != null && linux != lastLinux && linux != current) {
                                clipboard.setPrimaryClip(ClipData.newPlainText("Linux", linux))
                                lastAndroid = linux
                            } else {
                                lastAndroid = android
                            }
                            lastLinux = linux
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.d("ALR", "Clipboard sync unavailable", error)
                }
            }
            delay(350)
        }
    }
}

