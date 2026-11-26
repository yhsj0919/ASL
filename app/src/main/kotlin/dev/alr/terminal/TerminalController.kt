package dev.alr.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.StreamTerminalSession
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

/** Call from the main thread. The owner keeps this controller across Activity recreation. */
class TerminalController(private val write: (ByteArray) -> Unit) : TerminalSessionClient, TerminalViewClient {
    private val session = StreamTerminalSession({ write(it) }, this)
    private var view: TerminalView? = null

    fun append(bytes: ByteArray) = session.append(bytes)
    fun send(text: String) {
        write(text.toByteArray())
        view?.requestFocus()
    }

    internal fun createView(context: Context): TerminalView = TerminalView(context, null).also {
        view = it
        it.setTerminalViewClient(this)
        it.setTextSize((16 * context.resources.displayMetrics.scaledDensity).toInt())
        it.setBackgroundColor(android.graphics.Color.BLACK)
        it.attachSession(session)
        it.isFocusableInTouchMode = true
        it.contentDescription = "Linux terminal"
        it.requestFocus()
    }

    internal fun releaseView(released: TerminalView) {
        if (view === released) view = null
    }

    override fun onTextChanged(changedSession: TerminalSession) { view?.onScreenUpdated() }
    override fun onTitleChanged(changedSession: TerminalSession) = Unit
    override fun onSessionFinished(finishedSession: TerminalSession) = Unit
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val context = view?.context ?: return
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val context = view?.context ?: return
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return
        this.session.emulator.paste(clip.getItemAt(0).coerceToText(context).toString())
    }
    override fun onBell(session: TerminalSession) = Unit
    override fun onColorsChanged(session: TerminalSession) { view?.invalidate() }
    override fun onTerminalCursorStateChange(state: Boolean) { view?.invalidate() }
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) = Unit
    override fun getTerminalCursorStyle(): Int = 0
    override fun getTerminalVersionString(): String = "ASL 0.10"
    override fun onScale(scale: Float): Float = 1f
    override fun onSingleTapUp(event: MotionEvent) {
        view?.let { it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it, 0) }
    }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = false
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, event: KeyEvent, session: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, event: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = false
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() = Unit
    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, error: Exception) { Log.e(tag, message, error) }
    override fun logStackTrace(tag: String, error: Exception) { Log.e(tag, "Terminal error", error) }
}
