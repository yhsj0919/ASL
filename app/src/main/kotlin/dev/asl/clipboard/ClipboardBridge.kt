package dev.asl.clipboard

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import dev.asl.window.CompositorSession

internal class ClipboardBridge(private val activity: Activity, private val renderer: CompositorSession) : AutoCloseable {
    private val manager = activity.getSystemService(ClipboardManager::class.java)
    private var lastSent: String? = null
    private var closed = false
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { syncFromAndroid() }

    init {
        manager.addPrimaryClipChangedListener(listener)
        renderer.setClipboardListener { text ->
            activity.runOnUiThread {
                if (closed || !activity.hasWindowFocus() || !isEnabled(activity)) return@runOnUiThread
                lastSent = text
                if (androidText() != text) manager.setPrimaryClip(ClipData.newPlainText("Linux", text))
            }
        }
    }

    fun syncFromAndroid() {
        if (closed || !activity.hasWindowFocus() || !isEnabled(activity)) return
        val text = androidText() ?: return
        if (text == lastSent) return
        renderer.setClipboardText(text)
        lastSent = text
    }

    private fun androidText(): String? {
        val clip = manager.primaryClip ?: return null
        if (clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
        return clip.getItemAt(0).text?.toString()
    }

    override fun close() {
        closed = true
        manager.removePrimaryClipChangedListener(listener)
        renderer.setClipboardListener(null)
    }

    companion object {
        private fun settingsUri(context: Context) = Uri.parse("content://${context.packageName}.clipboard")
        fun isEnabled(context: Context) =
            context.contentResolver.call(settingsUri(context), "enabled", null, null)?.getBoolean("enabled") == true
        fun setEnabled(context: Context, enabled: Boolean) {
            context.contentResolver.call(settingsUri(context), "setEnabled", null, Bundle().apply { putBoolean("enabled", enabled) })
        }
    }
}
