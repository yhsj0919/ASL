package dev.asl.runtime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

class UbuntuTerminal(private val context: Context, shell: UbuntuRuntime.Shell, command: String? = null) :
    TerminalSessionClient, TerminalViewClient {
    val view = TerminalView(context, null)
    private val session = TerminalSession(
        shell.command.first(), shell.directory.path,
        (shell.command + if (command == null) {
            listOf("--noprofile", "--rcfile", TerminalWelcome.guestPath, "-i")
        } else {
            listOf("--noprofile", "--norc", "-c", command)
        }).toTypedArray(),
        shell.environment.map { (key, value) -> "$key=$value" }.toTypedArray(),
        3000, this,
    )

    init {
        view.setBackgroundColor(android.graphics.Color.BLACK)
        view.setTerminalViewClient(this)
        view.setTextSize((15 * context.resources.displayMetrics.scaledDensity).toInt())
        view.isFocusableInTouchMode = true
        view.attachSession(session)
    }

    fun close() { if (session.pid > 0) session.finishIfRunning() }
    override fun onTextChanged(session: TerminalSession) { view.onScreenUpdated() }
    override fun onTitleChanged(session: TerminalSession) = Unit
    override fun onSessionFinished(session: TerminalSession) { view.onScreenUpdated() }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession) {
        context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.let { session.write(it.toString()) }
    }
    override fun onBell(session: TerminalSession) = Unit
    override fun onColorsChanged(session: TerminalSession) { view.invalidate() }
    override fun onTerminalCursorStateChange(state: Boolean) = Unit
    override fun getTerminalCursorStyle() = TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK
    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag, message, e) }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, e.message, e) }

    override fun onScale(scale: Float) = 1f
    override fun onSingleTapUp(event: MotionEvent) {
        view.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = false
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, event: KeyEvent, session: TerminalSession): Boolean {
        if (keyCode != KeyEvent.KEYCODE_PASTE) return false
        if (event.repeatCount == 0) onPasteTextFromClipboard(session)
        return true
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = false
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() { view.onScreenUpdated() }
}
