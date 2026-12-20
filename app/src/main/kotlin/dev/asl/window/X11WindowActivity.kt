package dev.asl.window

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.FileObserver
import android.os.SystemClock
import android.media.AudioManager
import android.graphics.Rect
import android.content.Intent
import android.content.res.Configuration
import android.net.LocalServerSocket
import android.net.Uri
import org.json.JSONObject
import kotlinx.coroutines.channels.Channel
import java.util.UUID
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.Choreographer
import android.view.InputDevice
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import kotlin.math.roundToInt
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import dev.asl.AslTheme
import dev.asl.CloseIcon
import dev.asl.MinimizeWindowIcon
import dev.asl.clipboard.ClipboardBridge
import dev.asl.runtime.UbuntuRuntime
import dev.asl.runtime.linuxWindowChromeColor
import dev.asl.runtime.GraphicsBackend
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

open class X11WindowActivity : ComponentActivity(), SurfaceHolder.Callback, Choreographer.FrameCallback {
    override fun onStart() {
        super.onStart()
        updateSystemBars(isInMultiWindowMode)
        windowControlsObserver = WindowControlsPreference.observe(this) {
            runOnUiThread { showFallbackClose = WindowControlsPreference.closeButtonEnabled(this) }
        }.also { it.startWatching() }
        showFallbackClose = WindowControlsPreference.closeButtonEnabled(this)
        dev.asl.audio.LinuxAudioOutput.ensureRunning(this)
        dev.asl.audio.LinuxMicrophone.enter(this)
        dev.asl.camera.LinuxCamera.enter(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncLinuxColorScheme(newConfig)
    }

    private var linuxDarkMode: Boolean? = null

    private fun syncLinuxColorScheme(config: Configuration) {
        if (!::runtime.isInitialized) return
        val dark = config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (dark == linuxDarkMode) return
        linuxDarkMode = dark
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                runtime.syncColorScheme(dark)
            } catch (error: java.io.IOException) {
                android.util.Log.w("ASL", "Could not start Linux color scheme synchronization", error)
            }
        }
    }

    override fun onMultiWindowModeChanged(inMultiWindow: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(inMultiWindow, newConfig)
        updateSystemBars(inMultiWindow)
    }

    private var useWindowInsets by mutableStateOf(false)

    private fun updateSystemBars(inMultiWindow: Boolean) {
        useWindowInsets = inMultiWindow
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = if (inMultiWindow) {
            WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        } else {
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val navigationBar = WindowInsetsCompat.Type.navigationBars()
        val bars = if (desktopSession) navigationBar or WindowInsetsCompat.Type.statusBars() else navigationBar
        if (inMultiWindow) controller.show(bars) else controller.hide(bars)
    }

    override fun onStop() {
        windowControlsObserver?.stopWatching()
        windowControlsObserver = null
        dev.asl.audio.LinuxMicrophone.leave(this)
        dev.asl.camera.LinuxCamera.leave(this)
        if (!isFinishing && !isChangingConfigurations) {
            maximizeOnResume = true
            if ((waylandHosts?.activeHosts ?: 0) == 0) syncHostState("hidden")
        }
        super.onStop()
    }

    private val resolution by lazy { resumedDesktop?.resolution ?: RenderResolution.read(this) }
    private var resumedDesktop: RetainedDesktop? = null
    private var desktopExitRequested = false
    private val desktopSession get() = intent.data?.authority == "desktop"
    private val displayNumber get() = resumedDesktop?.display ?: (100 + taskId)

    private data class RetainedDesktop(
        val renderer: CompositorSession,
        val child: Process,
        val display: Int,
        val openSocket: String,
        val ibusSocket: String,
        val resolution: RenderResolution,
    )


    private lateinit var renderer: CompositorSession
    private var compositorStarted = false
    private var waylandHosts: WaylandWindowHosts? = null
    internal var linuxTaskIcon: Bitmap? = null
        private set
    private lateinit var clipboard: ClipboardBridge
    private lateinit var runtime: UbuntuRuntime
    private val graphicsBackend by lazy {
        val id = intent.data?.takeIf { it.scheme == "asl" && it.authority == "application" }
            ?.pathSegments?.singleOrNull()
        val requested = intent.data?.takeIf { it.scheme == "asl" && it.authority == "performance" }
            ?.lastPathSegment
        GraphicsBackend.entries.firstOrNull { it.name == requested } ?: GraphicsBackend.read(this, id)
    }
    private lateinit var log: File
    private lateinit var command: List<String>
    @Volatile private var process: Process? = null
    @Volatile private var disposed = false
    private var launchRequested = false
    private var trayBackgrounded by mutableStateOf(false)
    private var trayPanelSize by mutableStateOf<IntSize?>(null)
    private var trayMenuRequested by mutableStateOf(false)
    private var trayActivating by mutableStateOf(false)
    private var trayActivation: kotlinx.coroutines.Job? = null
    private var hostState = ""
    private val standaloneApplication get() = intent.data?.authority == "application"

    internal fun syncHostState(state: String) {
        if (!standaloneApplication || !::runtime.isInitialized || disposed || hostState == state) return
        val directory = runtime.x11RuntimeDirectory(displayNumber)
        val pending = java.io.File(directory, "host-window-state.tmp")
        try {
            pending.writeText(state)
            android.system.Os.rename(pending.path, java.io.File(directory, "host-window-state").path)
            hostState = state
        } catch (error: Exception) {
            android.util.Log.w("ASL", "Could not publish Linux window state", error)
        }
    }

    internal fun endingLinuxSession(): Boolean = process?.isAlive == false

    internal fun applicationLaunchStarted(): Boolean = !standaloneApplication ||
        File(runtime.x11RuntimeDirectory(displayNumber), "application-started").isFile

    internal fun retainUnmappedSession(): Boolean {
        if (!standaloneApplication) return false
        // Let the exit handler classify stderr before the window monitor dismisses the task.
        if (process?.isAlive == false) return !sessionExitHandled || sandboxStartupFailure
        if (process == null || !runtime.hasSessionTray(displayNumber)) return false
        if (!trayBackgrounded) {
            trayBackgrounded = true
            if (hasWindowFocus()) moveTaskToBack(true)
        }
        return true
    }

    internal fun updateTrayPanel(): Boolean {
        val marker = java.io.File(runtime.x11RuntimeDirectory(displayNumber), "tray-panel-visible")
        trayPanelSize = if (!standaloneApplication || !marker.isFile) null else {
            try {
                val (width, height) = marker.readText().trim().split(' ').map(String::toInt)
                IntSize(resolution.viewPixels(width), resolution.viewPixels(height))
            } catch (_: java.io.FileNotFoundException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IndexOutOfBoundsException) {
                null
            }
        }
        return trayPanelSize != null
    }

    private fun openSessionTray(menu: Boolean = false) {
        if (!runtime.hasSessionTray(displayNumber)) return
        trayMenuRequested = menu
        sendTrayRequest(if (menu) "menu" else "open")
    }

    private fun sendTrayRequest(operation: String) {
        val directory = runtime.x11RuntimeDirectory(displayNumber)
        val pending = java.io.File(directory, "open-tray.tmp")
        try {
            pending.writeText("$operation:${SystemClock.elapsedRealtimeNanos()}")
            android.system.Os.rename(pending.path, java.io.File(directory, "open-tray").path)
        } catch (error: Exception) {
            android.util.Log.w("ASL", "Could not open Linux tray", error)
        }
    }

    internal fun onLinuxWindowMapped(firstWindow: Boolean) {
        if (firstWindow && standaloneApplication) {
            val marker = File(runtime.x11RuntimeDirectory(displayNumber), "application-window-seen")
            try {
                marker.createNewFile()
            } catch (error: java.io.IOException) {
                android.util.Log.w("ASL", "Could not record the first Linux window", error)
            }
        }
        if (trayBackgrounded) {
            trayBackgrounded = false
            trayActivating = false
            trayActivation?.cancel()
            syncHostState(if (hasWindowFocus()) "active" else "inactive")
        }
    }

    private var drawing = false
    private lateinit var openServer: LocalServerSocket
    private val newOpenSocket = "asl-open-${UUID.randomUUID()}"
    private val openSocketName get() = resumedDesktop?.openSocket ?: newOpenSocket
    private val relaunches = Channel<List<String>>(Channel.UNLIMITED)
    private lateinit var ibus: X11TextInput
    private var waylandTextFocused = false
    private var ibusTextFocused = false
    private var ibusNativeFocus = false
    private lateinit var inputSurface: X11Surface
    private var failure by mutableStateOf<String?>(null)
    private var sessionExitHandled = false
    private var sandboxStartupFailure = false
    private var showCloseConfirmation by mutableStateOf(false)
    private var showSystemControls by mutableStateOf(false)
    private var showFallbackClose by mutableStateOf(true)
    private var windowControlsObserver: FileObserver? = null
    private var backMenuDeadline = 0L
    private var maximizeOnResume = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        maximizeOnResume = savedInstanceState?.getBoolean("maximizeOnResume") == true
        enableEdgeToEdge()
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        runtime = UbuntuRuntime(applicationContext)
        linuxDarkMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (desktopSession && intent.getBooleanExtra("disconnectDesktopDisplay", false)) {
            finishAndRemoveTask()
            return
        }
        if (desktopSession) {
            resumedDesktop = detachedDesktop?.takeIf { it.child.isAlive }
            detachedDesktop?.takeUnless { it.child.isAlive }?.renderer?.close()
            detachedDesktop = null
        }
        if (desktopSession && resumedDesktop == null &&
            intent.getBooleanExtra("showCloseConfirmation", false)) {
            finishAndRemoveTask()
            return
        }
        val arguments = intent.getStringArrayListExtra("command")
        if (!arguments.isNullOrEmpty()) {
            startApplicationWindow(arguments, intent.getStringExtra("title").orEmpty())
            return
        }
        val id = intent.data?.takeIf { it.scheme == "asl" && it.authority == "application" }
            ?.pathSegments?.singleOrNull()
        lifecycleScope.launch {
            val application = withContext(Dispatchers.IO) {
                if (id != null && runtime.installed) runtime.applications().firstOrNull { it.id == id } else null
            }
            if (application == null) {
                android.widget.Toast.makeText(this@X11WindowActivity, "找不到此 Linux 应用", android.widget.Toast.LENGTH_SHORT).show()
                finish()
            } else if (!isFinishing) {
                startApplicationWindow(ApplicationLauncher.commandFor(this@X11WindowActivity, application), application.name)
            }
        }
    }

    private fun startApplicationWindow(arguments: List<String>, title: String) {
        if (intent.data?.authority == "application" && intent.data?.getQueryParameter("window") == null &&
            ApplicationLauncher.confirmLaunchWithDesktop(this, intent.data?.lastPathSegment.orEmpty(), title) { startWindow(arguments, title) }) return
        startWindow(arguments, title)
    }

    @OptIn(ExperimentalLayoutApi::class)
    private fun startWindow(arguments: List<String>, title: String) {
        command = arguments
        renderer = resumedDesktop?.renderer ?: CompositorSession(applicationContext)
        resumedDesktop?.let {
            process = it.child
            compositorStarted = true
            launchRequested = true
            showCloseConfirmation = intent.getBooleanExtra("showCloseConfirmation", false)
            lifecycleScope.launch {
                kotlinx.coroutines.runInterruptible(Dispatchers.IO) { it.child.waitFor() }
                finishLinuxTask()
            }
        }
        renderer.setServerFrameListener { visible ->
            runOnUiThread { if (!disposed) showSystemControls = visible }
        }
        renderer.setMinimizeListener {
            runOnUiThread { if (!disposed && hasWindowFocus()) moveLinuxToBackground() }
        }
        clipboard = ClipboardBridge(this, renderer) {
            hasWindowFocus() || waylandHosts?.hasFocusedHost == true
        }
        if (title.isNotBlank()) {
            setTitle(title)
            setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(title).build())
            lifecycleScope.launch {
                val icon = withContext(Dispatchers.IO) {
                    val path = intent.getStringExtra("taskIconPath") ?: intent.data?.pathSegments?.firstOrNull()
                        ?.let { id -> runtime.applications().firstOrNull { it.id == id }?.icon?.path }
                        ?: return@withContext null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, bounds)
                    val largest = maxOf(bounds.outWidth, bounds.outHeight)
                    if (largest <= 0) null else BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                        inSampleSize = Integer.highestOneBit((largest / 96).coerceAtLeast(1))
                    })
                }
                if (icon != null && !isFinishing) {
                    linuxTaskIcon = icon
                    @Suppress("DEPRECATION")
                    setTaskDescription(ActivityManager.TaskDescription(title, icon))
                }
            }
        }

        log = File(filesDir, "x11-session-$displayNumber.log")
        openServer = LocalServerSocket(openSocketName)
        lifecycleScope.launch(Dispatchers.IO) { receiveOpenRequests() }
        lifecycleScope.launch(Dispatchers.IO) {
            for (arguments in relaunches) {
                var child = process
                repeat(100) {
                    if (child == null) {
                        delay(25)
                        child = process
                    }
                }
                try {
                    child?.outputStream?.apply {
                        write((listOf(arguments.size.toString()) + arguments)
                            .joinToString("\u0000", postfix = "\u0000").encodeToByteArray())
                        flush()
                    }
                } catch (error: java.io.IOException) {
                    android.util.Log.w("ASL", "Could not send open request to the existing Linux session", error)
                }
            }
        }
        inputSurface = X11Surface().apply { holder.addCallback(this@X11WindowActivity) }
        ibus = X11TextInput(lifecycleScope, inputSurface::onEditableHit, inputSurface::onIbusCursor, resumedDesktop?.ibusSocket) { active, native ->
            ibusNativeFocus = native
            ibusTextFocused = active
            if (!active) inputSurface.clearIbusCursor()
            inputSurface.updateTextFocus(waylandTextFocused || ibusTextFocused)
        }
        renderer.setTextFocusListener { active, x, y, width, height ->
            runOnUiThread {
                if (!disposed) {
                    waylandTextFocused = active
                    inputSurface.updateTextCursor(if (active && height > 0) Rect(x, y, x + width, y + height) else null)
                    inputSurface.updateTextFocus(waylandTextFocused || ibusTextFocused)
                }
            }
        }
        setContent {
            val chromeColor = Color(linuxWindowChromeColor(isSystemInDarkTheme()))
            AslTheme(window, chromeColor) {
                BackHandler { navigateLinuxBack() }
                if (showCloseConfirmation) {
                    LinuxWindowCloseDialog(title, { showCloseConfirmation = false }, ::moveLinuxToBackground,
                        desktop = intent.data?.authority == "desktop", close = ::requestClose)
                }
                // Transient system bars overlay the fullscreen surface without changing Linux dimensions.
                val contentInsets = if (useWindowInsets) {
                    WindowInsets.safeDrawing
                } else if (desktopSession) {
                    WindowInsets.displayCutout.union(WindowInsets.captionBar).union(WindowInsets.ime)
                } else {
                    WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout)
                        .union(WindowInsets.captionBar).union(WindowInsets.ime)
                }
                Box(Modifier.fillMaxSize().windowInsetsPadding(contentInsets)) {
                    Column(Modifier.fillMaxSize()) {
                        failure?.let { Text(it, Modifier.padding(16.dp), color = MiuixTheme.colorScheme.onSurface) }
                        if (failure != null && sandboxStartupFailure) {
                            Button(onClick = ::finishLinuxTask, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text("返回应用列表")
                            }
                        }
                        AndroidView(factory = { inputSurface },
                            modifier = Modifier.fillMaxWidth().weight(1f))
                    }
                    if (trayBackgrounded && failure == null) {
                        TrayBackground(title.toString(), trayPanelSize, trayMenuRequested, trayActivating)
                    }
                    if (showSystemControls && intent.data?.authority != "desktop") {
                        LinuxWindowControls(Modifier.align(Alignment.TopEnd), showFallbackClose,
                            ::moveLinuxToBackground) { showCloseConfirmation = true }
                    }
                }
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val dpi = WindowDpiPreference.effectiveDpi(this, resolution)
        renderer.nativeResizeOutput(width, height)
        if (!drawing) {
            val directory = runtime.x11RuntimeDirectory(displayNumber)
            if (!compositorStarted) {
                renderer.nativeSetSessionDpi(dpi)
                if (this is DesktopSessionActivity) display?.let(renderer::configureDesktopHdr)
                if (graphicsBackend == GraphicsBackend.MALIBRIDGE) renderer.nativeSetZeroCopy(true)
                renderer.nativeStartWithSurface(holder.surface, directory.path, null, null, applicationInfo.nativeLibraryDir, true)
                renderer.nativeSetRenderOnCommit(true)
                compositorStarted = true

            } else {
                renderer.nativeSetSurface(holder.surface)
            }
            if (waylandHosts == null) waylandHosts = WaylandWindowHosts(this, renderer, resolution).also { it.start() }
            drawing = true
            Choreographer.getInstance().postFrameCallback(this)
        }
        renderer.nativeSetOutputRefreshRate(display?.refreshRate ?: 60f)
        if (launchRequested) return
        launchRequested = true
        if (graphicsBackend == GraphicsBackend.AUTO) {
            val directory = runtime.x11RuntimeDirectory(displayNumber)
            File(directory, "gpu-probe-request").delete()
            File(directory, "gpu-probe-reply").delete()
            lifecycleScope.launch(Dispatchers.IO) {
                acknowledgeGraphicsPresentation(holder.surface, directory)
            }
        }
        val dark = linuxDarkMode == true
        syncHostState(if (hasWindowFocus()) "active" else "inactive")
        lifecycleScope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    val socket = File(runtime.x11RuntimeDirectory(displayNumber), "wayland-0")
                    // An APK update can leave a socket path whose listener has exited.
                    withTimeoutOrNull(5_000) {
                        while (!canConnectWayland(socket)) delay(25)
                    } ?: error("Wayland compositor socket is not accepting connections")
                    val authority = "content://${packageName}.linux-session"
                    // Holding the provider keeps the shared bus owner alive with this window.
                    checkNotNull(contentResolver.acquireContentProviderClient(android.net.Uri.parse(authority))).use { session ->
                        session.call("ensureRunning", null, null)
                        runtime.awaitSessionBus()
                        runtime.syncColorScheme(dark)
                        val child = runtime.openX11(command, log, dpi, displayNumber, ibus.socketName, openSocketName, graphicsBackend, dark,
                            intent.data?.takeIf { it.authority == "application" }?.lastPathSegment,
                            desktopSize = if (intent.data?.authority == "desktop") "${width}x${height}" else null,
                        )
                        process = child
                        if (disposed) child.destroy()
                        withContext(Dispatchers.Main) { clipboard.syncFromAndroid() }
                        child.waitFor().also {
                            if (desktopSession) {
                                val app = applicationContext
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    detachedDesktop?.takeIf { it.child === child }?.let { session ->
                                        detachedDesktop = null
                                        session.renderer.close()
                                        app.stopService(Intent(app, DesktopSessionService::class.java))
                                    }
                                }
                            }
                        }
                    }
                }
                if (status == 0) {
                    finishLinuxTask()
                }
                else {
                    val lines = withContext(Dispatchers.IO) { log.readLines() }
                    sandboxStartupFailure = standaloneApplication && lines.any { line ->
                        line.contains("No usable sandbox", ignoreCase = true) ||
                            line.contains("SUID sandbox helper binary was found, but is not configured correctly",
                                ignoreCase = true) ||
                            line.contains("Running as root without --no-sandbox is not supported",
                                ignoreCase = true) ||
                            (line.contains("zygote_host_impl_linux", ignoreCase = true) &&
                                line.contains("Failed to move to new namespace", ignoreCase = true))
                    }
                    val details = lines.takeLast(8).joinToString("\n")
                    failure = if (sandboxStartupFailure) {
                        val advice = if ("--no-sandbox" in command) {
                            "已启用沙箱兼容。请检查应用自身是否已将兼容参数传给启动失败的进程。"
                        } else {
                            "如需继续，可在融合应用列表长按此应用，进入「启动参数」并开启「沙箱兼容」，然后重开应用。开启后会关闭此应用的 Chromium 沙箱。"
                        }
                        "应用无法启动：Chromium 沙箱初始化失败。\n$advice\n\n$details"
                    } else {
                        "X11 exited ($status)\n$details"
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.message ?: "X11 session failed"
            } finally {
                sessionExitHandled = true
            }
        }
    }

    private fun canConnectWayland(socket: File): Boolean =
        try {
            android.net.LocalSocket().use {
                it.connect(android.net.LocalSocketAddress(socket.path, android.net.LocalSocketAddress.Namespace.FILESYSTEM))
            }
            true
        } catch (_: java.io.IOException) {
            false
        }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        drawing = false
        Choreographer.getInstance().removeFrameCallback(this)
        if (compositorStarted) renderer.nativeSetSurface(null)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!drawing) return
        renderer.nativeVsync(frameTimeNanos)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun navigateLinuxBack() {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        val keyboardVisible = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        val now = SystemClock.uptimeMillis()
        when {
            keyboardVisible -> {
                backMenuDeadline = 0
                insetsController.hide(WindowInsetsCompat.Type.ime())
            }
            desktopSession -> {
                if (now < backMenuDeadline) {
                    backMenuDeadline = 0
                    moveLinuxToBackground()
                } else {
                    backMenuDeadline = now + 2000
                    android.widget.Toast.makeText(this, "再返回一次断开桌面显示", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            now < backMenuDeadline || !drawing || process?.isAlive != true || failure != null -> {
                backMenuDeadline = 0
                showCloseConfirmation = true
            }
            else -> {
                // Wayland keyboard delivery does not report whether the client handled Back.
                backMenuDeadline = now + 800
                val backKey = EvdevKeys.fromKeyCode(KeyEvent.KEYCODE_BACK)
                renderer.nativeSendKey(backKey, 1)
                renderer.nativeSendKey(backKey, 0)
            }
        }
    }

    private fun moveLinuxToBackground() {
        showCloseConfirmation = false
        maximizeOnResume = true
        if (isInMultiWindowMode) {
            moveTaskToBack(true)
        } else {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("maximizeOnResume", maximizeOnResume)
        super.onSaveInstanceState(outState)
    }

    internal fun finishLinuxTask() {
        if (isFinishing || disposed) return
        if (desktopSession) desktopExitRequested = true
        val previous = intent.getIntExtra("returnToTask", -1)
        finishAndRemoveTask()
        if (previous >= 0) {
            getSystemService(android.app.ActivityManager::class.java).appTasks
                .firstOrNull { it.taskInfo?.taskId == previous }?.moveToFront()
        }
    }

    private fun requestClose() {
        showCloseConfirmation = false
        if (process == null || failure != null || trayBackgrounded || !renderer.nativeHasMappedToplevels()) {
            finishLinuxTask()
            return
        }
        if (desktopSession) finishLinuxTask()
        else renderer.nativeCloseFocusedToplevel()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            backMenuDeadline = 0
            if ((waylandHosts?.activeHosts ?: 0) == 0 && hostState != "hidden") syncHostState("inactive")
            return
        }
        syncHostState("active")
        if (::clipboard.isInitialized) clipboard.syncFromAndroid()
        if (!maximizeOnResume) return
        maximizeOnResume = false
        if (isInMultiWindowMode) {
            requestFullscreenMode(FULLSCREEN_MODE_REQUEST_ENTER, object : android.os.OutcomeReceiver<Void, Throwable> {
                override fun onResult(result: Void?) = Unit
                override fun onError(error: Throwable) {
                    android.util.Log.i("ASL", "Kept the Linux window in its Android windowing mode", error)
                }
            })
        }
    }

    protected val desktopStaysRunning get() = desktopSession && !desktopExitRequested && process?.isAlive == true

    override fun onDestroy() {
        val retained = desktopStaysRunning
        disposed = true
        waylandHosts?.stop()
        if (::clipboard.isInitialized) clipboard.close()
        if (::openServer.isInitialized) openServer.closeSessionListener()
        relaunches.close()
        if (::ibus.isInitialized) ibus.close()
        if (::renderer.isInitialized) {
            renderer.setServerFrameListener(null)
            renderer.setMinimizeListener(null)
            renderer.setTextFocusListener(null)
        }
        if (retained) {
            renderer.nativeSetSurface(null)
            detachedDesktop = RetainedDesktop(renderer, checkNotNull(process), displayNumber, openSocketName, ibus.socketName, resolution)
        } else {
            process?.destroy()
            if (::renderer.isInitialized) renderer.close()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (desktopSession && intent.getBooleanExtra("disconnectDesktopDisplay", false)) {
            moveLinuxToBackground()
        } else if (intent.getBooleanExtra("showCloseConfirmation", false)) {
            showCloseConfirmation = true
        } else if (intent.getBooleanExtra("openTrayMenu", false)) {
            openSessionTray(menu = true)
        } else if (intent.getBooleanExtra("openTray", false)) {
            openSessionTray()
        } else {
            if (trayPanelSize != null) sendTrayRequest("close")
            val launch = intent.getStringArrayListExtra("relaunch")
            if (launch != null) relaunches.trySend(launch)
            else if (trayBackgrounded) {
                trayMenuRequested = false
                trayActivating = true
                trayActivation?.cancel()
                sendTrayRequest("activate")
                trayActivation = lifecycleScope.launch {
                    delay(1200)
                    trayActivating = false
                }
            }
        }
    }

    private suspend fun receiveOpenRequests() {
        while (!disposed) {
            val client = try {
                openServer.accept()
            } catch (_: java.io.IOException) {
                return
            }
            client.use {
                if (it.peerCredentials.uid != android.os.Process.myUid()) return@use
                val line = it.inputStream.bufferedReader().readLine() ?: return@use
                val request = runCatching { JSONObject(line) }.getOrNull() ?: return@use
                if (request.optString("action") == "focus-existing") {
                    val reused = intent.data?.authority == "desktop" && withContext(Dispatchers.Main) {
                        ApplicationLauncher.focusExistingWindow(this@X11WindowActivity, request.optString("id"))
                    }
                    try {
                        it.outputStream.write(if (reused) 1 else 0)
                    } catch (error: java.io.IOException) {
                        android.util.Log.w("ASL", "Could not reply to the desktop launch request", error)
                    }
                    return@use
                }
                val uri = Uri.parse(request.optString("target"))
                val scheme = uri.scheme?.lowercase() ?: return@use
                val type = if (scheme == "file") "inode/directory" else "x-scheme-handler/$scheme"
                val requestedId = request.optString("id")
                val visible = runtime.applications()
                val web = scheme == "http" || scheme == "https"
                val handlers = if (web || scheme == "file") visible else runtime.applications(includeProtocolHandlers = true)
                val matching = handlers.filter { type in it.mimeTypes }
                val handler = matching.firstOrNull { it.id == requestedId }
                    ?: (if (requestedId.isEmpty() && (web || matching.size == 1)) matching.firstOrNull()
                        else null) ?: return@use
                val app = visible.firstOrNull { it.id == handler.id }
                    ?: visible.singleOrNull { it.command.first() == handler.command.first() }
                    ?: return@use
                val target = if (type == "inode/directory") uri.path ?: return@use else uri.toString()
                android.util.Log.d("AslUrlRelay", "$scheme → ${app.id}")
                withContext(Dispatchers.Main) {
                    ApplicationLauncher.open(this@X11WindowActivity, app, target, handlerCommand = handler.command)
                }
            }
        }
    }

    internal fun syncHostClipboard() {
        if (::clipboard.isInitialized) clipboard.syncFromAndroid()
    }

    internal fun handleHostPasteKey(event: KeyEvent, sendKey: (Int, Int) -> Unit): Boolean =
        ::clipboard.isInitialized && clipboard.handlePasteKey(event, sendKey)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (drawing && handleHostPasteKey(event, renderer::nativeSendKey)) return true
        if (event.keyCode == KeyEvent.KEYCODE_F4 && event.isAltPressed) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) showCloseConfirmation = true
            return true
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE -> return super.dispatchKeyEvent(event)
        }
        val code = EvdevKeys.fromKeyCode(event.keyCode).takeIf { it > 0 } ?: event.scanCode
        if (code <= 0 || !drawing) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) {
            if (event.keyCode == KeyEvent.KEYCODE_TAB && event.action == KeyEvent.ACTION_DOWN)
                inputSurface.expectTextFocus()
            renderer.nativeSendKey(code, if (event.action == KeyEvent.ACTION_DOWN) 1 else 0)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class X11Surface : RenderSurface(this@X11WindowActivity, resolution) {
        init { isFocusableInTouchMode = true }


        private var textFocused = false
        private val keyboard get() = context.getSystemService(InputMethodManager::class.java)
        private var keyboardRequested = false
        private var textFocusDeadline = 0L
        private var textCursor: Rect? = null
        private var ibusCursor: Rect? = null
        private val activeCursor: Rect?
            get() {
                val rect = (if (waylandTextFocused) textCursor else ibusCursor) ?: return null
                if (resolution.isNative) return rect
                val frame = holder.surfaceFrame
                if (frame.isEmpty) return null
                val sx = width.toFloat() / frame.width()
                val sy = height.toFloat() / frame.height()
                return Rect((rect.left * sx).roundToInt(), (rect.top * sy).roundToInt(),
                    (rect.right * sx).roundToInt(), (rect.bottom * sy).roundToInt())
            }
        private var cursorBeforeClick: Rect? = null
        private var clickSerial = 0
        private var editableHitConfirmed = false
        private var editableHitRetried = false
        private var desktopHit: String? = null
        private var clickX = 0f
        private var clickY = 0f

        private fun logImeHit(message: String) {
            if (android.util.Log.isLoggable("AslImeHit", android.util.Log.DEBUG))
                android.util.Log.d("AslImeHit", message)
        }

        fun updateTextCursor(cursor: Rect?) {
            textCursor = cursor
            if (cursor != null) scheduleTextFocusRecheck()
        }

        fun onIbusCursor(cursor: Rect) {
            ibusCursor = cursor
            if (!waylandTextFocused) scheduleTextFocusRecheck()
        }

        private fun scheduleTextFocusRecheck() {
            if (SystemClock.uptimeMillis() <= textFocusDeadline) {
                removeCallbacks(recheckTextFocus)
                postDelayed(recheckTextFocus, 30)
            }
        }

        fun clearIbusCursor() {
            ibusCursor = null
        }

        private val recheckTextFocus = Runnable {
            val cursor = activeCursor ?: return@Runnable
            logImeHit("recheck focus=$textFocused caret=$cursor previous=$cursorBeforeClick")
            if (!textFocused || !hasWindowFocus() || SystemClock.uptimeMillis() > textFocusDeadline)
                return@Runnable
            val slop = resources.displayMetrics.density * 18
            val cursorMoved = cursor != cursorBeforeClick
            val nearLine = clickY in (cursor.top - slop)..(cursor.bottom + slop)
            val nearCaret = kotlin.math.abs(clickX - cursor.left) <= slop
            if (nearLine && (cursorMoved || nearCaret)) {
                desktopHit = "yes"
                keyboardRequested = true
                post(showKeyboard)
            }
        }

        private fun recheckTextFocusAfterClick(x: Float, y: Float) {
            clickX = x
            clickY = y
            logImeHit("tap $x,$y focus=$textFocused wayland=$waylandTextFocused caret=$activeCursor")
            removeCallbacks(recheckTextFocus)
            if (width > 0 && height > 0) ibus.hit(clickSerial, x / width, y / height)
            postDelayed(recheckTextFocus, 220)
            if (desktopSession) {
                val serial = clickSerial
                postDelayed({
                    if (serial == clickSerial) {
                        if (ibusNativeFocus && desktopHit == "yes") {
                            desktopHit = "yes"
                            keyboardRequested = true
                        } else if (desktopHit == null) {
                            desktopHit = "unknown"
                        }
                        post(showKeyboard)
                    }
                }, 300)
            }
        }

        fun onEditableHit(serial: Int, result: String) {
            if (serial != clickSerial || !hasWindowFocus() ||
                SystemClock.uptimeMillis() > textFocusDeadline) return
            logImeHit("hit $result focus=$textFocused caret=$activeCursor")
            if (desktopSession && desktopHit != "yes" && result != "unknown") desktopHit = result
            if (result == "yes") {
                editableHitConfirmed = true
                keyboardRequested = true
                if (textFocused) post(showKeyboard)
            } else if (result == "unknown" || (desktopSession && textFocused && result == "no")) {
                if (!editableHitRetried) {
                    editableHitRetried = true
                    postDelayed({
                        if (serial == clickSerial && hasWindowFocus() &&
                            SystemClock.uptimeMillis() <= textFocusDeadline && width > 0 && height > 0) {
                            ibus.hit(serial, clickX / width, clickY / height)
                        }
                    }, 120)
                }
                postDelayed(recheckTextFocus, 220)
            }
        }

        fun expectTextFocus() {
            clickSerial++
            desktopHit = null
            if (desktopSession) keyboardRequested = false
            editableHitConfirmed = false
            editableHitRetried = false
            cursorBeforeClick = activeCursor
            textFocusDeadline = SystemClock.uptimeMillis() + 750
        }
        private val showKeyboard = Runnable {
            if (desktopSession && (desktopHit == null || desktopHit == "no")) return@Runnable
            if (keyboardRequested && textFocused && hasWindowFocus()) {
                keyboardRequested = false
                editableHitConfirmed = false
                requestFocus()
                WindowCompat.getInsetsController(window, this).show(WindowInsetsCompat.Type.ime())
            }
        }

        fun updateTextFocus(active: Boolean) {
            if (active == textFocused) return
            textFocused = active
            if (active) {
                requestFocus()
                keyboard.restartInput(this)
                keyboardRequested = SystemClock.uptimeMillis() <= textFocusDeadline
                if (keyboardRequested) post(showKeyboard)
            } else {
                if (!editableHitConfirmed || SystemClock.uptimeMillis() > textFocusDeadline)
                    keyboardRequested = false
                removeCallbacks(showKeyboard)
                removeCallbacks(recheckTextFocus)
                keyboard.hideSoftInputFromWindow(windowToken, 0)
                keyboard.restartInput(this)
            }
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus && keyboardRequested) post(showKeyboard)
            else if (!hasWindowFocus) {
                finishGesture()
                setMouseButtons(0)
                clickSerial++
                editableHitConfirmed = false
                keyboardRequested = false
                textFocusDeadline = 0
                removeCallbacks(showKeyboard)
                removeCallbacks(recheckTextFocus)
            }
        }

        override fun onCheckIsTextEditor() = textFocused

        override fun onCreateInputConnection(attrs: EditorInfo): BaseInputConnection? {
            if (!textFocused) return null
            attrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            attrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            attrs.initialSelStart = 0
            attrs.initialSelEnd = 0
            return object : BaseInputConnection(this, true) {
                private var composing = ""
                private val buffer = android.text.SpannableStringBuilder()
                override fun getEditable() = buffer

                override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    if (!textFocused) return false
                    super.setComposingText(text, newCursorPosition)
                    composing = text?.toString().orEmpty()
                    reportSelection()
                    preedit(composing)
                    return true
                }

                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    if (!textFocused) return false
                    composing = ""
                    super.finishComposingText()
                    buffer.clear()
                    Selection.setSelection(buffer, 0)
                    reportSelection()
                    val committed = text?.toString().orEmpty()
                    if (committed == "\n") sendEditKey(28)
                    else if (committed.isNotEmpty()) {
                        if (waylandTextFocused) renderer.commitText(committed) else ibus.text("commit", committed)
                    }
                    return true
                }

                override fun finishComposingText(): Boolean =
                    if (composing.isEmpty()) super.finishComposingText() else commitText(composing, 1)

                private fun reportSelection() {
                    keyboard.updateSelection(
                        this@X11Surface,
                        Selection.getSelectionStart(buffer), Selection.getSelectionEnd(buffer),
                        getComposingSpanStart(buffer), getComposingSpanEnd(buffer),
                    )
                }

                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    if (!textFocused) return false
                    // Wayland expects byte counts. Without surrounding text, forward single key edits.
                    repeat(beforeLength.coerceIn(0, 1024)) { sendEditKey(14) }
                    repeat(afterLength.coerceIn(0, 1024)) { sendEditKey(111) }
                    return true
                }

                override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
                    deleteSurroundingText(beforeLength, afterLength)

                override fun performEditorAction(actionCode: Int): Boolean {
                    if (!finishComposingText()) return false
                    sendEditKey(28)
                    return true
                }

                private fun preedit(text: String) {
                    if (waylandTextFocused) renderer.preeditText(text) else ibus.text("preedit", text)
                }

                private fun sendEditKey(key: Int) {
                    renderer.nativeSendKey(key, 1)
                    renderer.nativeSendKey(key, 0)
                }
            }
        }

        private fun pointer(event: MotionEvent, action: Int) = pointerAt(event.x, event.y, action)

        private fun pointerAt(x: Float, y: Float, action: Int) {
            if (width > 0 && height > 0)
                renderer.nativeSendPointer(action, (x * 1920 / width).toInt(), (y * 1080 / height).toInt())
        }

        private var touchMode = TouchMode.DIRECT
        private var padX = Float.NaN
        private var padY = Float.NaN
        private var lastX = 0f
        private var padHasMoved = false
        private var gestureX = 0f
        private var gestureY = 0f
        private var centerStartX = 0f
        private var centerStartY = 0f
        private var held = false
        private var mouseButtons = 0
        private val hold = Runnable {
            held = true
            renderer.nativeSendSceneInput(3, 272, 1)
        }

        private fun finishGesture() {
            removeCallbacks(hold)
            if (held) renderer.nativeSendSceneInput(3, 272, 0)
            if (scrolling) renderer.nativeSendSceneInput(12, 0, 0)
            held = false
            scrolling = false
            cancelledTap = true
        }

        private fun scroll(dx: Float, dy: Float) {
            val scale = 120f / (32 * resources.displayMetrics.density)
            val h = (dx * scale).toInt()
            val v = (dy * scale).toInt()
            if (h != 0 || v != 0) renderer.nativeSendSceneInput(12, v, h)
        }

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var lastY = 0f
        private var scrolling = false
        private var twoFingers = false
        private var cancelledTap = false

        private fun finger(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    requestFocus()
                    downX = event.x
                    downY = event.y
                    lastY = downY
                    finishGesture()
                    lastX = downX
                    postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                    scrolling = false
                    twoFingers = false
                    cancelledTap = false
                    val touchpad = touchMode == TouchMode.TOUCHPAD
                    renderer.nativeSetCursorComposite(touchpad)
                    padHasMoved = false
                    if (touchpad) {
                        if (padX.isNaN()) padX = width / 2f
                        if (padY.isNaN()) padY = height / 2f
                        padX = padX.coerceIn(0f, width.toFloat())
                        padY = padY.coerceIn(0f, height.toFloat())
                        lastX = event.x
                        pointerAt(padX, padY, 1)
                    } else {
                        pointer(event, 1)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    removeCallbacks(hold)
                    if (event.pointerCount != 2 || held || scrolling || twoFingers || padHasMoved) {
                        finishGesture()
                        return true
                    }
                    twoFingers = true
                    centerStartX = (event.getX(0) + event.getX(1)) / 2
                    centerStartY = (event.getY(0) + event.getY(1)) / 2
                    gestureX = centerStartX
                    gestureY = centerStartY
                }
                MotionEvent.ACTION_MOVE -> {
                    if (cancelledTap) return true
                    if (twoFingers) {
                        if (event.pointerCount != 2) return true
                        val x = (event.getX(0) + event.getX(1)) / 2
                        val y = (event.getY(0) + event.getY(1)) / 2
                        if (!scrolling && kotlin.math.abs(x - centerStartX) <= touchSlop &&
                            kotlin.math.abs(y - centerStartY) <= touchSlop) return true
                        scrolling = true
                        scroll(gestureX - x, gestureY - y)
                        gestureX = x
                        gestureY = y
                        return true
                    }
                    val moved = kotlin.math.abs(event.y - downY) > touchSlop ||
                        kotlin.math.abs(event.x - downX) > touchSlop
                    if (!held && !moved && !scrolling && !padHasMoved) return true
                    removeCallbacks(hold)
                    if (touchMode == TouchMode.TOUCHPAD) {
                        padHasMoved = true
                        padX = (padX + event.x - lastX).coerceIn(0f, width.toFloat())
                        padY = (padY + event.y - lastY).coerceIn(0f, height.toFloat())
                        pointerAt(padX, padY, 1)
                    } else if (held || touchMode == TouchMode.MOUSE) {
                        if (!held) hold.run()
                        pointer(event, 1)
                    } else {
                        scrolling = true
                        scroll(lastX - event.x, lastY - event.y)
                    }
                    lastX = event.x
                    lastY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    if (!held && !scrolling && !cancelledTap && !padHasMoved) {
                        if (twoFingers) {
                            if (event.eventTime - event.downTime <= ViewConfiguration.getLongPressTimeout()) {
                                if (trayBackgrounded) trayMenuRequested = true
                                renderer.nativeSendSceneInput(3, 273, 1)
                                renderer.nativeSendSceneInput(3, 273, 0)
                            }
                        } else {
                            expectTextFocus()
                            val x = if (touchMode == TouchMode.TOUCHPAD) padX else event.x
                            val y = if (touchMode == TouchMode.TOUCHPAD) padY else event.y
                            pointerAt(x, y, 0)
                            pointerAt(x, y, 2)
                            recheckTextFocusAfterClick(x, y)
                        }
                    }
                    finishGesture()
                }
                MotionEvent.ACTION_CANCEL -> finishGesture()
            }
            return true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) touchMode = TouchMode.read(context)
                return finger(event)
            }
            if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return mouse(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    requestFocus()
                    expectTextFocus()
                    pointer(event, 0)
                }
                MotionEvent.ACTION_MOVE -> pointer(event, 1)
                MotionEvent.ACTION_UP -> {
                    pointer(event, 2)
                    recheckTextFocusAfterClick(event.x, event.y)
                }
                MotionEvent.ACTION_CANCEL -> pointer(event, 2)
                else -> return super.onTouchEvent(event)
            }
            return true
        }

        private fun setMouseButtons(state: Int) {
            val changed = mouseButtons xor state
            if (trayBackgrounded && changed and state and MotionEvent.BUTTON_SECONDARY != 0) {
                trayMenuRequested = true
            }
            for ((mask, code) in mouseButtonMap) {
                if (changed and mask != 0) renderer.nativeSendSceneInput(3, code, if (state and mask != 0) 1 else 0)
            }
            mouseButtons = state
        }

        private fun mouse(event: MotionEvent): Boolean {
            renderer.nativeSetCursorComposite(false)
            pointer(event, 1)
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_MOVE -> Unit
                MotionEvent.ACTION_SCROLL -> renderer.nativeSendSceneInput(11,
                    (-120 * event.getAxisValue(MotionEvent.AXIS_VSCROLL)).toInt(),
                    (120 * event.getAxisValue(MotionEvent.AXIS_HSCROLL)).toInt())
                MotionEvent.ACTION_CANCEL -> setMouseButtons(0)
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                    val state = event.buttonState
                    val primaryChanged = (state xor mouseButtons) and MotionEvent.BUTTON_PRIMARY != 0
                    if (primaryChanged && state and MotionEvent.BUTTON_PRIMARY != 0) {
                        requestFocus()
                        expectTextFocus()
                    }
                    setMouseButtons(state)
                    if (primaryChanged && state and MotionEvent.BUTTON_PRIMARY == 0)
                        recheckTextFocusAfterClick(event.x, event.y)
                }
                else -> return false
            }
            return true
        }

        override fun onGenericMotionEvent(event: MotionEvent): Boolean =
            if (event.isFromSource(InputDevice.SOURCE_MOUSE) && mouse(event)) true
            else super.onGenericMotionEvent(event)
    }

    companion object {
        // Accessed on the main thread of the graphical process.
        private var detachedDesktop: RetainedDesktop? = null
        private val mouseButtonMap = mapOf(
            MotionEvent.BUTTON_PRIMARY to 272, MotionEvent.BUTTON_SECONDARY to 273,
            MotionEvent.BUTTON_TERTIARY to 274, MotionEvent.BUTTON_BACK to 275, MotionEvent.BUTTON_FORWARD to 276,
        )
    }
}


@androidx.compose.runtime.Composable
private fun TrayBackground(title: String, panel: IntSize?, menu: Boolean, activating: Boolean) {
    val color = MiuixTheme.colorScheme.background
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.matchParentSize()) {
            if (panel == null || activating) {
                drawRect(color)
            } else if (!menu) {
                val inset = 14.dp.toPx()
                val left = ((size.width - panel.width) / 2 - inset).coerceAtLeast(0f)
                val top = ((size.height - panel.height) / 2 - inset).coerceAtLeast(0f)
                val right = size.width - left
                val bottom = size.height - top
                drawRect(color, size = Size(size.width, top))
                drawRect(color, Offset(0f, bottom), Size(size.width, top))
                drawRect(color, Offset(0f, top), Size(left, bottom - top))
                drawRect(color, Offset(right, top), Size(left, bottom - top))
            }
        }
        if (!activating) Text(
            when {
                panel == null -> "$title 仍在后台运行"
                menu -> "右键或双指轻点托盘图标打开菜单"
                else -> "轻点托盘图标恢复 $title"
            },
            Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
        )
    }
}
