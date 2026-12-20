package dev.asl.window

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.InputDevice
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.os.FileObserver
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import android.view.Gravity
import android.view.View
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import dev.asl.CloseIcon
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import android.view.PointerIcon
import android.widget.FrameLayout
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
    val resolution: RenderResolution,
) {
    private val opened = mutableSetOf<Long>()
    private val mappedSince = mutableMapOf<Long, Long>()
    private val token = java.util.UUID.randomUUID().toString()

    fun start() {
        sessions[token] = this
        owner.lifecycleScope.launch {
            var launchStarted = false
            var hadWindow = false
            var mappedSinceTime = 0L
            var pastStartup = false
            var emptySince: Long? = null
            while (!owner.isFinishing && !owner.isDestroyed) {
                val now = SystemClock.uptimeMillis()
                if (!launchStarted) {
                    launchStarted = owner.applicationLaunchStarted()
                    if (!launchStarted) {
                        delay(120L)
                        continue
                    }
                }
                val trayPanel = owner.updateTrayPanel()
                if (renderer.nativeHasMappedToplevels()) {
                    if (!hadWindow || emptySince != null) mappedSinceTime = now
                    if (now - mappedSinceTime >= 2000L) pastStartup = true
                    if (!trayPanel) {
                        owner.onLinuxWindowMapped(firstWindow = !hadWindow)
                        hadWindow = true
                    }
                    emptySince = null
                } else if (hadWindow) {
                    val emptyFrom = emptySince ?: now.also { emptySince = it }
                    // Unmapping the last surface is not process exit. Login or
                    // welcome windows can withdraw before their replacement maps.
                    val settleMillis = if (pastStartup) 1500L else 6000L
                    if (owner.endingLinuxSession() || now - emptyFrom >= settleMillis) {
                        if (!owner.retainUnmappedSession()) {
                            owner.finishLinuxTask()
                            break
                        }
                    }
                }
                // A nested desktop owns all of its windows inside one Android task.
                // Exporting its output to a second task leaves the desktop task blank.
                val ids = if (owner.intent.data?.authority == "desktop") emptySet()
                else renderer.nativeHostIds().toSet()
                mappedSince.keys.retainAll(ids)
                opened.retainAll(ids)
                for (id in ids) mappedSince.putIfAbsent(id, now)
                // Keep startup surfaces in the original task while windows are still changing.
                if (pastStartup && (owner.hasWindowFocus() || activeHosts > 0)) {
                    for (id in ids) {
                        val dialog = renderer.nativeHostIsDialog(id)
                        // Only wait out startup transients that open separate tasks.
                        if ((!dialog && now - mappedSince.getValue(id) < 450L) || !opened.add(id)) continue
                        val target = if (dialog) WaylandDialogActivity::class.java else WaylandToplevelActivity::class.java
                        owner.startActivity(Intent(owner, target).apply {
                            data = Uri.Builder().scheme("asl").authority("toplevel")
                                .appendPath(token).appendPath(id.toString()).build()
                            if (!dialog) addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
                val unmappedSince = emptySince
                delay(when {
                    unmappedSince == null -> 120L
                    now - unmappedSince >= 1500L -> 250L
                    else -> 40L
                })
            }
        }
    }

    fun syncHostState(state: String) = owner.syncHostState(state)

    private var focusedHostId: Long? = null
    val hasFocusedHost get() = focusedHostId != null

    fun onHostFocus(id: Long, focused: Boolean) {
        if (focused) {
            focusedHostId = id
            owner.syncHostClipboard()
        } else if (focusedHostId == id) {
            focusedHostId = null
        }
    }

    fun handlePasteKey(id: Long, event: KeyEvent) = owner.handleHostPasteKey(event) { code, pressed ->
        renderer.nativeHostInput(id, 1, code, pressed, 0)
    }

    val appTitle get() = owner.title.toString()
    val ownerBounds get() = owner.windowManager.currentWindowMetrics.bounds
    val appIcon get() = owner.linuxTaskIcon
    var activeHosts = 0
    fun stop() { sessions.remove(token) }

    companion object {
        private val sessions = mutableMapOf<String, WaylandWindowHosts>()
        fun find(token: String) = sessions[token]
    }
}

open class WaylandToplevelActivity : ComponentActivity(), SurfaceHolder.Callback, Choreographer.FrameCallback {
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
    private var dialogLaidOut = false
    private var dialogRestoreBounds by mutableStateOf<Rect?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.data?.pathSegments.orEmpty()
        val session = path.firstOrNull()?.let(WaylandWindowHosts::find)
        id = path.getOrNull(1)?.toLongOrNull() ?: 0L
        if (session == null || id == 0L) {
            finishHost()
            return
        }
        hosts = session
        if (this is WaylandDialogActivity) {
            window.decorView.alpha = 0f
            window.setDimAmount(0f)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            lifecycleScope.launch {
                val deadline = SystemClock.uptimeMillis() + 1500L
                while (!hosts.renderer.nativeHostPresented(id) &&
                    id in hosts.renderer.nativeHostIds() && SystemClock.uptimeMillis() < deadline) {
                    delay(16)
                }
                if (!hosts.renderer.nativeHostPresented(id)) {
                    finish()
                    return@launch
                }
                window.decorView.postOnAnimation {
                    window.decorView.alpha = 1f
                    window.setDimAmount(0.32f)
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                }
            }
        }
        updateTaskDescription()
        val surface = RenderSurface(this, hosts.resolution).apply {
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
                val floating = this@WaylandToplevelActivity is WaylandDialogActivity
                val frame = if (floating) Modifier.fillMaxSize() else
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                Box(frame) {
                    if (floating) {
                        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
                            .background(Color(linuxWindowChromeColor(isSystemInDarkTheme())))) {
                            Box(Modifier.fillMaxWidth().height(FloatingDialogToolbarHeight)) {
                                AndroidView(factory = { dialogMoveHandle() },
                                    modifier = Modifier.align(Alignment.Center).fillMaxWidth()
                                        .padding(horizontal = 80.dp).fillMaxHeight())
                                Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = ::toggleDialogMaximized, minWidth = 40.dp, minHeight = 28.dp) {
                                        val maximized = dialogRestoreBounds != null
                                        Text(if (maximized) "❐" else "□", modifier = Modifier
                                            .semantics { contentDescription = if (maximized) "还原" else "最大化" })
                                    }
                                    IconButton(onClick = { hosts.renderer.nativeCloseToplevel(id) },
                                        minWidth = 40.dp, minHeight = 28.dp) {
                                        Icon(CloseIcon, contentDescription = "关闭", tint = MiuixTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            AndroidView(factory = { surface }, modifier = Modifier.weight(1f).fillMaxWidth())
                        }
                        if (dialogRestoreBounds == null) {
                            val edge = 9.dp
                            val corner = 20.dp
                            AndroidView(factory = { dialogResizeEdge(-1, 0) }, modifier = Modifier
                                .align(Alignment.CenterStart).padding(vertical = corner).width(edge).fillMaxHeight())
                            AndroidView(factory = { dialogResizeEdge(1, 0) }, modifier = Modifier
                                .align(Alignment.CenterEnd).padding(vertical = corner).width(edge).fillMaxHeight())
                            AndroidView(factory = { dialogResizeEdge(0, -1) }, modifier = Modifier
                                .align(Alignment.TopCenter).padding(horizontal = corner).height(edge).fillMaxWidth())
                            AndroidView(factory = { dialogResizeEdge(0, 1) }, modifier = Modifier
                                .align(Alignment.BottomCenter).padding(horizontal = corner).height(edge).fillMaxWidth())
                            AndroidView(factory = { dialogResizeEdge(-1, -1) }, modifier = Modifier.align(Alignment.TopStart).size(corner))
                            AndroidView(factory = { dialogResizeEdge(1, -1) }, modifier = Modifier.align(Alignment.TopEnd).size(corner))
                            AndroidView(factory = { dialogResizeEdge(-1, 1) }, modifier = Modifier.align(Alignment.BottomStart).size(corner))
                            AndroidView(factory = { dialogResizeEdge(1, 1) }, modifier = Modifier.align(Alignment.BottomEnd).size(corner))
                        }
                    } else {
                        AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize())
                    }
                    if (!floating && showFallbackClose && needsControls) {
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
            override fun handleOnBackPressed() {
                if (this@WaylandToplevelActivity is WaylandDialogActivity) hosts.renderer.nativeCloseToplevel(id)
                else showCloseConfirmation = true
            }
        })
        lifecycleScope.launch {
            while (id in hosts.renderer.nativeHostIds()) {
                updateTaskDescription()
                needsControls = hosts.renderer.nativeHostNeedsControls(id)
                delay(250)
            }
            finishHost()
        }
    }

    private fun finishHost() {
        if (this is WaylandDialogActivity) finish() else finishAndRemoveTask()
    }

    private fun layoutDialog() {
        val bounds = hosts.ownerBounds
        val size = hosts.renderer.nativeHostSize(id, false)
        val width = hosts.resolution.viewPixels((size ushr 32).toInt()).takeIf { it > 0 } ?: bounds.width() * 3 / 4
        val height = hosts.resolution.viewPixels(size.toInt()).takeIf { it > 0 } ?: bounds.height() * 3 / 4
        val bars = dialogToolbarHeight()
        val scale = minOf(1f, bounds.width().toFloat() / width,
            (bounds.height() - bars).coerceAtLeast(1).toFloat() / height)
        window.setGravity(Gravity.CENTER)
        window.setBackgroundDrawable(GradientDrawable().apply {
            setColor(linuxWindowChromeColor(isSystemInDarkMode()))
            cornerRadius = 18 * resources.displayMetrics.density
        })
        window.decorView.clipToOutline = true
        window.attributes = window.attributes.apply {
            this.width = (width * scale).toInt().coerceAtLeast(1)
            this.height = (height * scale).toInt().coerceAtLeast(1) + bars
        }
        setFinishOnTouchOutside(false)
        dialogLaidOut = true
    }

    private fun dialogToolbarHeight() = (FloatingDialogToolbarHeight.value * resources.displayMetrics.density).toInt()

    private fun isSystemInDarkMode() =
        resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun toggleDialogMaximized() {
        val bounds = hosts.ownerBounds
        val saved = dialogRestoreBounds
        window.attributes = window.attributes.apply {
            if (saved == null) {
                dialogRestoreBounds = Rect(x, y, x + width, y + height)
                width = bounds.width()
                height = bounds.height()
                x = 0
                y = 0
            } else {
                width = saved.width().coerceAtMost(bounds.width())
                height = saved.height().coerceAtMost(bounds.height())
                val limitX = (bounds.width() - width) / 2
                val limitY = (bounds.height() - height) / 2
                x = saved.left.coerceIn(-limitX, limitX)
                y = saved.top.coerceIn(-limitY, limitY)
                dialogRestoreBounds = null
            }
        }
    }

    private fun dialogMoveHandle() = FrameLayout(this).apply {
        contentDescription = "移动弹窗或下拉还原"
        val density = resources.displayMetrics.density
        val grip = View(context).apply {
            background = GradientDrawable().apply {
                setColor(if (isSystemInDarkMode()) 0xFF8B8B8B.toInt() else 0xFF989898.toInt())
                cornerRadius = 2 * density
            }
        }
        addView(grip, FrameLayout.LayoutParams((32 * density).toInt(), (3 * density).toInt(), Gravity.CENTER))

        var downX = 0f
        var downY = 0f
        var offsetX = 0f
        var offsetY = 0f
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    offsetX = downX - window.attributes.x
                    offsetY = downY - window.attributes.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val bounds = hosts.ownerBounds
                    if (dialogRestoreBounds != null) {
                        val dy = event.rawY - downY
                        if (dy < slop || dy < kotlin.math.abs(event.rawX - downX)) return@setOnTouchListener true
                        val anchor = ((downX - bounds.left) / bounds.width()).coerceIn(0f, 1f)
                        val gripY = (downY - bounds.top).coerceIn(0f, dialogToolbarHeight().toFloat())
                        toggleDialogMaximized()
                        val restored = window.attributes
                        offsetX = bounds.left + (bounds.width() - restored.width) / 2f + restored.width * anchor
                        offsetY = bounds.top + (bounds.height() - restored.height) / 2f + gripY
                    }
                    window.attributes = window.attributes.apply {
                        val limitX = ((bounds.width() - width) / 2).coerceAtLeast(0)
                        val limitY = ((bounds.height() - height) / 2).coerceAtLeast(0)
                        x = (event.rawX - offsetX).toInt().coerceIn(-limitX, limitX)
                        y = (event.rawY - offsetY).toInt().coerceIn(-limitY, limitY)
                    }
                }
            }
            true
        }
    }

    private fun dialogResizeEdge(horizontal: Int, vertical: Int) = View(this).apply {
        val cursor = when {
            horizontal == 0 -> PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW
            vertical == 0 -> PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW
            horizontal == vertical -> PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW
            else -> PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW
        }
        pointerIcon = PointerIcon.getSystemIcon(context, cursor)
        val start = Rect()
        var startX = 0f
        var startY = 0f
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val bounds = hosts.ownerBounds
                    val attrs = window.attributes
                    val left = (bounds.width() - attrs.width) / 2 + attrs.x
                    val top = (bounds.height() - attrs.height) / 2 + attrs.y
                    start.set(left, top, left + attrs.width, top + attrs.height)
                    startX = event.rawX
                    startY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val bounds = hosts.ownerBounds
                    val density = resources.displayMetrics.density
                    val minimum = hosts.renderer.nativeHostSize(this@WaylandToplevelActivity.id, true)
                    val minWidth = maxOf((280 * density).toInt(), hosts.resolution.viewPixels((minimum ushr 32).toInt()))
                    val minHeight = maxOf((200 * density).toInt(), hosts.resolution.viewPixels(minimum.toInt()) + dialogToolbarHeight())
                    val dx = (event.rawX - startX).toInt()
                    val dy = (event.rawY - startY).toInt()
                    val left = if (horizontal < 0) (start.left + dx).coerceIn(0, (start.right - minWidth).coerceAtLeast(0))
                        else start.left
                    val right = if (horizontal > 0) (start.right + dx).coerceIn((start.left + minWidth).coerceAtMost(bounds.width()), bounds.width())
                        else start.right
                    val top = if (vertical < 0) (start.top + dy).coerceIn(0, (start.bottom - minHeight).coerceAtLeast(0))
                        else start.top
                    val bottom = if (vertical > 0) (start.bottom + dy).coerceIn((start.top + minHeight).coerceAtMost(bounds.height()), bounds.height())
                        else start.bottom
                    window.attributes = window.attributes.apply {
                        width = right - left
                        height = bottom - top
                        x = (left + right - bounds.width()) / 2
                        y = (top + bottom - bounds.height()) / 2
                    }
                }
            }
            true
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
            if (this is WaylandDialogActivity && !dialogLaidOut) layoutDialog()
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::hosts.isInitialized) {
            hosts.onHostFocus(id, hasFocus)
            hosts.syncHostState(if (hasFocus) "active" else "inactive")
        }
    }

    override fun onStop() {
        controlsObserver?.stopWatching()
        controlsObserver = null
        if (counted) {
            hosts.onHostFocus(id, false)
            hosts.activeHosts--
            if (hosts.activeHosts == 0) hosts.syncHostState("hidden")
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
        if (hosts.handlePasteKey(id, event)) return true
        val code = EvdevKeys.fromKeyCode(event.keyCode).takeIf { it > 0 } ?: event.scanCode
        if (code <= 0 || event.action !in KeyEvent.ACTION_DOWN..KeyEvent.ACTION_UP)
            return super.dispatchKeyEvent(event)
        hosts.renderer.nativeHostInput(id, 1, code, if (event.action == KeyEvent.ACTION_DOWN) 1 else 0, 0)
        return true
    }
}

private val FloatingDialogToolbarHeight = 28.dp

class WaylandDialogActivity : WaylandToplevelActivity()
