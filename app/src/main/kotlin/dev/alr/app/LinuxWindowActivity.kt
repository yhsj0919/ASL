package dev.alr.app

import android.app.Application
import android.app.ActivityManager
import android.content.Intent
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.alr.graphics.GraphicsController
import dev.alr.graphics.LinuxApplicationDisplay
import dev.alr.graphics.WindowPhase
import dev.alr.graphics.WindowViewport
import dev.alr.runtime.LinuxWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class LinuxWindowModel(application: Application, val id: Long, val title: String) : AndroidViewModel(application) {
    val runtime = (application as AlrApplication).runtime
    val controller = GraphicsController(viewModelScope) { width, height -> runtime.openWindow(id, width, height) }
    val windows = (application as AlrApplication).windows.state
    val error = MutableStateFlow<String?>(null)

    fun requestClose(id: Long = this.id) {
        viewModelScope.launch {
            try { runtime.closeWindow(id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error.value = failure.message ?: "关闭窗口失败" }
        }
    }

    override fun onCleared() { controller.close() }
}

open class LinuxWindowActivity : ComponentActivity() {
    protected val model: LinuxWindowModel by viewModels {
        viewModelFactory {
            initializer {
                LinuxWindowModel(application, checkNotNull(intent.data?.lastPathSegment?.toLongOrNull()),
                    intent.getStringExtra("title") ?: "Linux 应用")
            }
        }
    }
    private var contentBounds by mutableStateOf(IntRect.Zero)

    /** Includes the Android window's screen offset, while preserving Linux parent-relative placement. */
    fun screenBounds(child: LinuxWindow): Rect? {
        val parent = model.windows.value.firstOrNull { it.id == model.id } ?: return null
        if (contentBounds.width == 0 || contentBounds.height == 0) return null
        val origin = IntArray(2).also(window.decorView::getLocationOnScreen)
        val host = IntRect(contentBounds.left + origin[0], contentBounds.top + origin[1],
            contentBounds.right + origin[0], contentBounds.bottom + origin[1])
        val placement = WindowViewport(host, IntRect(parent.x, parent.y, parent.x + parent.width, parent.y + parent.height))
            .project(IntRect(child.x, child.y, child.x + child.width, child.y + child.height))
        return Rect(placement.left, placement.top, placement.right, placement.bottom)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MiuixTheme {
                val state by model.controller.state.collectAsStateWithLifecycle()
                val windows by model.windows.collectAsStateWithLifecycle()
                val current = windows.firstOrNull { it.id == model.id }
                val catalog by (application as AlrApplication).windows.catalog.collectAsStateWithLifecycle()
                val app = catalog[current?.desktopId]
                val taskLabel = app?.title ?: current?.title ?: model.title
                LaunchedEffect(taskLabel, app?.id) {
                    if (this@LinuxWindowActivity !is LinuxDialogActivity) {
                        val icon = app?.iconPng?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                        @Suppress("DEPRECATION")
                        setTaskDescription(ActivityManager.TaskDescription(taskLabel, icon))
                    }
                }
                var showConnectionFailure by androidx.compose.runtime.remember { mutableStateOf(false) }
                LaunchedEffect(state.phase, current?.id) {
                    showConnectionFailure = false
                    if (state.phase == WindowPhase.FAILED && current != null) {
                        // The frame stream can end before the next window-list poll sees a normal close.
                        delay(1000)
                        showConnectionFailure = true
                    }
                }
                val error by model.error.collectAsStateWithLifecycle()
                val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                BackHandler(enabled = !keyboardVisible) {
                    model.requestClose(windows.lastOrNull { it.popup && it.parentId == model.id }?.id ?: model.id)
                }
                LaunchedEffect(current == null) {
                    if (current == null) {
                        if (intent.getBooleanExtra("standalone", false)) delay(1500)
                        closeActivity()
                    }
                }
                val content: @androidx.compose.runtime.Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier.fillMaxSize().imePadding().onGloballyPositioned {
                        val bounds = it.boundsInWindow()
                        contentBounds = IntRect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
                    }) {
                        LinuxApplicationDisplay(model.controller, Modifier.fillMaxSize())
                        if (current != null) LinuxFloatingLayers(model, current, windows, androidx.compose.ui.unit.IntSize(contentBounds.width, contentBounds.height))
                        error?.let { Text(it, Modifier.align(Alignment.BottomCenter)) }
                        if (current != null && (state.phase == WindowPhase.CONNECTING ||
                                (state.phase == WindowPhase.FAILED && showConnectionFailure))) Column(Modifier.align(Alignment.Center)
                            .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(state.message)
                            if (state.phase == WindowPhase.FAILED) Button(onClick = { closeActivity() }) { Text("关闭显示") }
                        }
                    }
                }
                if (this is LinuxDialogActivity) {
                    if (intent.getBooleanExtra("standalone", false)) {
                        Card(Modifier.fillMaxSize(), insideMargin = PaddingValues(0.dp)) {
                            content(Modifier)
                        }
                    } else content(Modifier)
                }
                else Scaffold(topBar = {
                    SmallTopAppBar(title = current?.title ?: model.title, navigationIcon = {
                        IconButton(onClick = { model.requestClose() }, modifier = Modifier.padding(start = 12.dp),
                            minHeight = 48.dp, minWidth = 48.dp) { Icon(BackIcon, "关闭应用窗口") }
                    }, actions = {
                        IconButton(onClick = model.controller::showKeyboard, modifier = Modifier.padding(end = 12.dp),
                            minHeight = 48.dp, minWidth = 48.dp) { Icon(KeyboardIcon, "显示键盘") }
                    })
                }) { insets -> content(Modifier.padding(insets)) }
            }
        }
    }

    private fun closeActivity() {
        if (this !is LinuxDialogActivity && hasWindowFocus() &&
            intent.getBooleanExtra(LinuxWindows.RETURN_HOME, false)) {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (this is LinuxDialogActivity || !isTaskRoot) finish() else finishAndRemoveTask()
    }
}

class LinuxTaskWindowActivity : LinuxWindowActivity()

/** A managed Linux transient dialog, without an extra Android title bar. */
class LinuxDialogActivity : LinuxWindowActivity() {
    override fun onStart() {
        super.onStart()
        // The platform dialog background adds insets inside the Linux window's pixel bounds.
        window.setBackgroundDrawableResource(android.R.color.transparent)
        val modal = intent.getBooleanExtra("modal", false)
        if (modal) {
            window.setGravity(Gravity.CENTER)
        } else {
            window.setGravity(Gravity.TOP or Gravity.LEFT)
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        }
        if (!modal) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        }
        val metrics = resources.displayMetrics
        val config = resources.configuration
        val requestedWidth = intent.getIntExtra("width", 640)
        val requestedHeight = intent.getIntExtra("height", 480)
        val availableWidth = (config.screenWidthDp * metrics.density).toInt()
        val availableHeight = (config.screenHeightDp * metrics.density).toInt()
        val scale = minOf(1f, availableWidth.toFloat() / requestedWidth, availableHeight.toFloat() / requestedHeight)
        window.attributes = window.attributes.apply {
            x = if (modal) 0 else intent.getIntExtra("left", 0)
            y = if (modal) 0 else intent.getIntExtra("top", 0)
            width = (requestedWidth * scale).toInt().coerceAtLeast(1)
            height = (requestedHeight * scale).toInt().coerceAtLeast(1)
        }
    }
}
