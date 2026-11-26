package dev.alr.graphics

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

internal class ApplicationView(context: Context, private val controller: GraphicsController) : View(context) {
    private val destination = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var pressed = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = "Linux application display"
        setBackgroundColor(if (controller.floating) Color.TRANSPARENT else Color.BLACK)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); controller.attach(this); requestFocus() }
    override fun onDetachedFromWindow() { controller.detach(this); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { controller.sizeChanged(w, h) }
    override fun onDraw(canvas: Canvas) {
        synchronized(controller.frameLock) {
            val bitmap = controller.bitmap ?: return
            val scale = minOf(1f, width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            val w = bitmap.width * scale; val h = bitmap.height * scale
            destination.set((width-w)/2, (height-h)/2, (width+w)/2, (height+h)/2)
            canvas.drawBitmap(bitmap, null, destination, paint)
            if (hasWindowFocus() || controller.floating) controller.cursor?.let { cursor ->
                val left = destination.left + (controller.cursorX - controller.hotX) * scale
                val top = destination.top + (controller.cursorY - controller.hotY) * scale
                canvas.drawBitmap(cursor, null, RectF(left, top, left + cursor.width * scale, top + cursor.height * scale), paint)
            }
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        postInvalidateOnAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        controller.setVisible(visibility == VISIBLE)
    }

    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): android.view.PointerIcon =
        android.view.PointerIcon.getSystemIcon(context, android.view.PointerIcon.TYPE_NULL)

    private fun pointer(event: MotionEvent, buttons: Int) {
        synchronized(controller.frameLock) {
            val bitmap = controller.bitmap ?: return
            if (destination.width() <= 0 || destination.height() <= 0) return
            val x = ((event.x-destination.left) * bitmap.width / destination.width()).toInt()
            val y = ((event.y-destination.top) * bitmap.height / destination.height()).toInt()
            controller.pointer(x, y, buttons)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (controller.state.value.phase != WindowPhase.CONNECTED) return false
        requestFocus()
        val mouse = event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> pressed = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pressed = false
        }
        val buttons = if (mouse) {
            (if (event.buttonState and MotionEvent.BUTTON_PRIMARY != 0) 1 else 0) or
                (if (event.buttonState and MotionEvent.BUTTON_TERTIARY != 0) 2 else 0) or
                (if (event.buttonState and MotionEvent.BUTTON_SECONDARY != 0) 4 else 0)
        } else if (pressed) 1 else 0
        pointer(event, buttons)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            pointer(event, if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0) 8 else 16)
            pointer(event, 0)
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE) { pointer(event, 0); return true }
        return super.onGenericMotionEvent(event)
    }

    private fun keysym(code: Int, event: KeyEvent): Int = when (code) {
        KeyEvent.KEYCODE_ENTER -> 0xff0d
        KeyEvent.KEYCODE_DEL -> 0xff08
        KeyEvent.KEYCODE_FORWARD_DEL -> 0xffff
        KeyEvent.KEYCODE_TAB -> 0xff09
        KeyEvent.KEYCODE_ESCAPE -> 0xff1b
        KeyEvent.KEYCODE_DPAD_LEFT -> 0xff51
        KeyEvent.KEYCODE_DPAD_UP -> 0xff52
        KeyEvent.KEYCODE_DPAD_RIGHT -> 0xff53
        KeyEvent.KEYCODE_DPAD_DOWN -> 0xff54
        KeyEvent.KEYCODE_MOVE_HOME -> 0xff50
        KeyEvent.KEYCODE_MOVE_END -> 0xff57
        KeyEvent.KEYCODE_PAGE_UP -> 0xff55
        KeyEvent.KEYCODE_PAGE_DOWN -> 0xff56
        KeyEvent.KEYCODE_SHIFT_LEFT -> 0xffe1
        KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xffe2
        KeyEvent.KEYCODE_CTRL_LEFT -> 0xffe3
        KeyEvent.KEYCODE_CTRL_RIGHT -> 0xffe4
        KeyEvent.KEYCODE_ALT_LEFT -> 0xffe9
        KeyEvent.KEYCODE_ALT_RIGHT -> 0xffea
        else -> event.getUnicodeChar(event.metaState and KeyEvent.META_CTRL_MASK.inv()).let {
            if (it > 255) 0x1000000 or it else it
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val symbol = keysym(keyCode, event)
        if (symbol == 0) return super.onKeyDown(keyCode, event)
        controller.key(symbol, true); return true
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val symbol = keysym(keyCode, event)
        if (symbol == 0) return super.onKeyUp(keyCode, event)
        controller.key(symbol, false); return true
    }
    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        val text = event.characters ?: return super.onKeyMultiple(keyCode, repeatCount, event)
        controller.text(text); return true
    }

    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }
    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            private var composing = ""
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = ""; controller.text(text?.toString().orEmpty()); return true
            }
            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = text?.toString().orEmpty(); return true
            }
            override fun finishComposingText(): Boolean {
                controller.text(composing); composing = ""; return true
            }
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (composing.isNotEmpty()) composing = composing.dropLast(beforeLength.coerceAtMost(composing.length))
                else repeat(beforeLength.coerceAtMost(1024)) { controller.key(0xff08, true); controller.key(0xff08, false) }
                return true
            }
            override fun sendKeyEvent(event: KeyEvent): Boolean = dispatchKeyEvent(event)
        }
    }
}
