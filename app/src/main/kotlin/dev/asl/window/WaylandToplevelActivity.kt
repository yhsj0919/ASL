package dev.asl.window

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Choreographer
import android.view.KeyEvent
import android.view.InputDevice
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.os.FileObserver
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import dev.asl.AslTheme
import dev.asl.runtime.linuxWindowChromeColor
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class WaylandWindowHosts(
    private val owner: X11WindowActivity,
    val renderer: CompositorSession,
) {
    private val opened = mutableSetOf<Long>()
    private val token = java.util.UUID.randomUUID().toString()

    fun start() {
        sessions[token] = this
        owner.lifecycleScope.launch {
            while (!owner.isDestroyed) {
                val ids = renderer.nativeHostIds().toSet()
                opened.retainAll(ids)
                if (owner.hasWindowFocus() || activeHosts > 0) {
                    for (id in ids) {
                        if (!opened.add(id)) continue
                        owner.startActivity(Intent(owner, WaylandToplevelActivity::class.java).apply {
                            data = Uri.Builder().scheme("asl").authority("toplevel")
                                .appendPath(token).appendPath(id.toString()).build()
                            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
                delay(120)
            }
        }
    }

    val appTitle get() = owner.title.toString()
    val appIcon get() = owner.linuxTaskIcon
    var activeHosts = 0
    fun stop() { sessions.remove(token) }

    companion object {
        private val sessions = mutableMapOf<String, WaylandWindowHosts>()
        fun find(token: String) = sessions[token]
    }
}

class WaylandToplevelActivity : ComponentActivity(), SurfaceHolder.Callback, Choreographer.FrameCallback {
    private lateinit var hosts: WaylandWindowHosts
    private var id = 0L
    private var drawing = false
    private var counted = false
    private var pressed = false
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchLastX = 0f
    private var touchLastY = 0f
    private var touchScrolling = false
    private var directTouch = false
    private var showFallbackClose by mutableStateOf(false)
    private var showCloseConfirmation by mutableStateOf(false)
    private var controlsObserver: FileObserver? = null
    private var needsControls by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.data?.pathSegments.orEmpty()
        val session = path.firstOrNull()?.let(WaylandWindowHosts::find)
        id = path.getOrNull(1)?.toLongOrNull() ?: 0L
        if (session == null || id == 0L) {
            finishAndRemoveTask()
            return
        }
        hosts = session
        updateTaskDescription()
        val surface = SurfaceView(this).apply {
            holder.addCallback(this@WaylandToplevelActivity)
            setOnTouchListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    directTouch = event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                        event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER &&
                        TouchMode.read(context) == TouchMode.DIRECT
                }
                if (directTouch) directTouch(view.width, view.height, event)
                else pointer(view.width, view.height, event)
            }
            setOnGenericMotionListener { view, event -> pointer(view.width, view.height, event) }
        }
        setContent {
            AslTheme(window, Color(linuxWindowChromeColor(isSystemInDarkTheme()))) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize())
                    if (showFallbackClose && needsControls) {
                        LinuxWindowControls(Modifier.align(Alignment.TopEnd), true,
                            ::moveToBackground) { showCloseConfirmation = true }
                    }
                    if (showCloseConfirmation) {
                        LinuxWindowCloseDialog(title.toString(), { showCloseConfirmation = false },
                            ::moveToBackground) { hosts.renderer.nativeCloseToplevel(id) }
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { showCloseConfirmation = true }
        })
        lifecycleScope.launch {
            while (id in hosts.renderer.nativeHostIds()) {
                updateTaskDescription()
                needsControls = hosts.renderer.nativeHostNeedsControls(id)
                delay(250)
            }
            finishAndRemoveTask()
        }
    }

    private var lastLabel: String? = null
    private var lastIcon: android.graphics.Bitmap? = null

    @Suppress("DEPRECATION")
    private fun updateTaskDescription() {
        val label = hosts.renderer.nativeHostTitle(id).ifBlank { hosts.appTitle }
        val icon = hosts.appIcon
        if (label == lastLabel && icon === lastIcon) return
        title = label
        setTaskDescription(ActivityManager.TaskDescription(label, icon))
        lastLabel = label
        lastIcon = icon
    }

    override fun onStart() {
        super.onStart()
        if (::hosts.isInitialized) {
            showFallbackClose = WindowControlsPreference.closeButtonEnabled(this)
            controlsObserver = WindowControlsPreference.observe(this) {
                runOnUiThread { showFallbackClose = WindowControlsPreference.closeButtonEnabled(this) }
            }.also { it.startWatching() }
            hosts.activeHosts++
            counted = true
            dev.asl.audio.LinuxMicrophone.enter(this)
            dev.asl.camera.LinuxCamera.enter(this)
        }
    }

    private fun moveToBackground() {
        showCloseConfirmation = false
        moveTaskToBack(true)
    }

    override fun onStop() {
        controlsObserver?.stopWatching()
        controlsObserver = null
        if (counted) {
            hosts.activeHosts--
            counted = false
            dev.asl.audio.LinuxMicrophone.leave(this)
            dev.asl.camera.LinuxCamera.leave(this)
        }
        super.onStop()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        hosts.renderer.nativeHostWindow(id, holder.surface, width, height)
        if (!drawing) {
            drawing = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        drawing = false
        Choreographer.getInstance().removeFrameCallback(this)
        hosts.renderer.nativeHostWindow(id, null, 0, 0)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!drawing) return
        hosts.renderer.nativeVsync(frameTimeNanos)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun directTouch(width: Int, height: Int, event: MotionEvent): Boolean {
        if (!drawing || width <= 0 || height <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                touchLastX = event.x
                touchLastY = event.y
                touchScrolling = false
                val x = (event.x * 1920 / width).toInt().coerceIn(0, 1919)
                val y = (event.y * 1080 / height).toInt().coerceIn(0, 1079)
                hosts.renderer.nativeHostInput(id, 0, 1, x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(this).scaledTouchSlop
                if (!touchScrolling &&
                    kotlin.math.abs(event.x - touchDownX) <= slop &&
                    kotlin.math.abs(event.y - touchDownY) <= slop
                ) return true
                touchScrolling = true
                val scale = 120f / (32 * resources.displayMetrics.density)
                val vertical = ((touchLastY - event.y) * scale).toInt()
                val horizontal = ((touchLastX - event.x) * scale).toInt()
                if (vertical != 0 || horizontal != 0) {
                    hosts.renderer.nativeHostInput(id, 12, vertical, horizontal, 0)
                }
                touchLastX = event.x
                touchLastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                if (touchScrolling) hosts.renderer.nativeHostInput(id, 12, 0, 0, 0)
                else {
                    val x = (event.x * 1920 / width).toInt().coerceIn(0, 1919)
                    val y = (event.y * 1080 / height).toInt().coerceIn(0, 1079)
                    hosts.renderer.nativeHostInput(id, 0, 0, x, y)
                    hosts.renderer.nativeHostInput(id, 0, 2, 0, 0)
                }
                touchScrolling = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (touchScrolling) hosts.renderer.nativeHostInput(id, 12, 0, 0, 0)
                touchScrolling = false
            }
        }
        return true
    }

    private fun pointer(width: Int, height: Int, event: MotionEvent): Boolean {
        if (!drawing || width <= 0 || height <= 0) return false
        val x = (event.x * 1920 / width).toInt().coerceIn(0, 1919)
        val y = (event.y * 1080 / height).toInt().coerceIn(0, 1079)
        fun send(action: Int) = hosts.renderer.nativeHostInput(id, 0, action, x, y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = true; send(0) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pressed) send(2)
                pressed = false
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> send(1)
            MotionEvent.ACTION_SCROLL -> {
                send(1)
                hosts.renderer.nativeHostInput(id, 11,
                    (-120 * event.getAxisValue(MotionEvent.AXIS_VSCROLL)).toInt(),
                    (120 * event.getAxisValue(MotionEvent.AXIS_HSCROLL)).toInt(), 0)
            }
            else -> return false
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!drawing || event.keyCode in setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)) return super.dispatchKeyEvent(event)
        val code = EvdevKeys.fromKeyCode(event.keyCode).takeIf { it > 0 } ?: event.scanCode
        if (code <= 0 || event.action !in KeyEvent.ACTION_DOWN..KeyEvent.ACTION_UP)
            return super.dispatchKeyEvent(event)
        hosts.renderer.nativeHostInput(id, 1, code, if (event.action == KeyEvent.ACTION_DOWN) 1 else 0, 0)
        return true
    }
}
