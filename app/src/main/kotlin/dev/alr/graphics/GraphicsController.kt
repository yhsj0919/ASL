package dev.alr.graphics

import android.graphics.Bitmap
import dev.alr.graphics.protocol.FrameSink
import dev.alr.graphics.protocol.RfbClient
import dev.alr.runtime.RuntimeConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.EOFException

enum class WindowPhase { CONNECTING, CONNECTED, FAILED }
data class WindowState(val phase: WindowPhase = WindowPhase.CONNECTING, val message: String = "正在启动 Linux 应用…")

class GraphicsController(private val scope: CoroutineScope, internal val floating: Boolean = false,
    private val open: suspend (Int, Int) -> RuntimeConnection) {
    private val mutableState = MutableStateFlow(WindowState())
    val state = mutableState.asStateFlow()
    internal val frameLock = Any()
    internal var bitmap: Bitmap? = null
    internal var cursor: Bitmap? = null
    internal var cursorX = 0
    internal var cursorY = 0
    internal var hotX = 0
    internal var hotY = 0
    @Volatile private var view: ApplicationView? = null
    private var connection: RuntimeConnection? = null
    private var reader: Job? = null
    private var writer: Job? = null
    @Volatile private var closed = false
    private val events = Channel<(RfbClient) -> Unit>(Channel.UNLIMITED)
    private var requestedWidth = 0
    private var requestedHeight = 0
    private var visible = true
    private val sink = object : FrameSink {
        override fun resize(width: Int, height: Int) = resizeFrame(width, height)
        override fun pixels(x: Int, y: Int, width: Int, height: Int, argb: IntArray) = updateFrame(x, y, width, height, argb)
        override fun cursor(width: Int, height: Int, hotX: Int, hotY: Int, argb: IntArray) {
            synchronized(frameLock) {
                if (closed) return
                cursor?.recycle()
                cursor = if (width == 0 || height == 0) null else Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
                this@GraphicsController.hotX = hotX; this@GraphicsController.hotY = hotY
            }
            view?.postInvalidateOnAnimation()
        }
        override fun pointerPosition(x: Int, y: Int) = movePointer(x, y)
    }

    internal fun attach(view: ApplicationView) { this.view = view }
    internal fun detach(view: ApplicationView) { if (this.view === view) this.view = null }
    internal fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        events.trySend { it.setUpdatesEnabled(visible) }
    }

    internal fun sizeChanged(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || closed) return
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (requestedWidth == w && requestedHeight == h) return
        requestedWidth = w; requestedHeight = h
        if (reader == null) {
            reader = scope.launch(Dispatchers.IO) {
                try {
                    val transport = open(w, h)
                    if (closed) { transport.close(); return@launch }
                    connection = transport
                    val client = RfbClient(transport.input, transport.output, sink)
                    client.handshake()
                    writer = scope.launch(Dispatchers.IO) {
                        try { for (event in events) event(client) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) {
                            if (!closed) mutableState.value = WindowState(WindowPhase.FAILED, error.message ?: "输入通道已关闭")
                            connection?.close()
                        }
                    }
                    events.trySend { it.resize(requestedWidth, requestedHeight) }
                    while (isActive && !closed) client.readMessage()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (!closed) mutableState.value = WindowState(WindowPhase.FAILED,
                        if (error is EOFException) "图形连接已关闭" else error.message ?: "图形连接失败")
                } finally {
                    writer?.cancel()
                    connection?.close()
                }
            }
        } else events.trySend { it.resize(w, h) }
    }

    private fun resizeFrame(width: Int, height: Int) {
        android.util.Log.i("ALR", "Graphics framebuffer ${width}x$height")
        synchronized(frameLock) {
            if (closed) return
            bitmap?.recycle()
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        view?.postInvalidateOnAnimation()
    }

    private fun updateFrame(x: Int, y: Int, width: Int, height: Int, argb: IntArray) {
        val reachesBottom = synchronized(frameLock) {
            if (closed) return
            val frame = bitmap ?: return
            frame.setPixels(argb, 0, width, x, y, width, height)
            y + height == frame.height
        }
        // The guest sends a full rectangle first. Keep menus hidden until its final strip arrives.
        if (!floating || reachesBottom) mutableState.value = WindowState(WindowPhase.CONNECTED, "已连接")
        view?.postInvalidateOnAnimation()
    }

    fun key(keysym: Int, down: Boolean) {
        if (state.value.phase == WindowPhase.CONNECTED) events.trySend { it.key(keysym, down) }
    }
    fun text(text: String) { text.codePoints().forEach { cp ->
        val symbol = textKeysym(cp)
        key(symbol, true); key(symbol, false)
    } }
    private fun movePointer(x: Int, y: Int) {
        synchronized(frameLock) { cursorX = x; cursorY = y }
        view?.postInvalidateOnAnimation()
    }
    internal fun pointer(x: Int, y: Int, buttons: Int) {
        movePointer(x, y)
        events.trySend { it.pointer(x, y, buttons) }
    }
    fun showKeyboard() { view?.showKeyboard() }

    fun close() {
        closed = true
        events.close(); connection?.close(); reader?.cancel(); writer?.cancel()
        synchronized(frameLock) { bitmap?.recycle(); bitmap = null; cursor?.recycle(); cursor = null }
        view = null
    }
}

internal fun textKeysym(codePoint: Int): Int = when (codePoint) {
    8 -> 0xff08
    9 -> 0xff09
    10, 13 -> 0xff0d
    else -> if (codePoint <= 255) codePoint else 0x1000000 or codePoint
}
