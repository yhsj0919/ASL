package dev.asl.window

import android.content.Context
import android.os.FileObserver
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.extra.SuperDropdown

internal object WindowControlsPreference {
    private const val DISABLED = "automatic-close-button-disabled"

    fun closeButtonEnabled(context: Context): Boolean = !File(context.filesDir, DISABLED).isFile

    fun setCloseButtonEnabled(context: Context, enabled: Boolean) {
        val marker = File(context.filesDir, DISABLED)
        if (enabled) marker.delete() else marker.createNewFile()
    }

    fun observe(context: Context, onChanged: () -> Unit): FileObserver =
        object : FileObserver(context.filesDir, FileObserver.CREATE or FileObserver.DELETE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == DISABLED) onChanged()
            }
        }
}

@Composable
internal fun WindowControlsSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(WindowControlsPreference.closeButtonEnabled(context)) }
    Card(Modifier.fillMaxWidth()) {
        SuperSwitch(
            title = "自动补充关闭按钮",
            summary = "应用把窗口装饰交给系统时，在右上角显示关闭按钮。",
            checked = enabled,
            onCheckedChange = { next ->
                WindowControlsPreference.setCloseButtonEnabled(context, next)
                enabled = WindowControlsPreference.closeButtonEnabled(context)
            },
        )
    }
}

internal object WindowDpiPreference {
    private const val BASE_DPI = 96
    private val dpiRange = BASE_DPI..480

    private fun preferences(context: Context) =
        context.getSharedPreferences("linux-window", Context.MODE_PRIVATE)

    private fun systemDpi(context: Context): Int =
        (context.resources.displayMetrics.densityDpi * BASE_DPI + 80) / 160

    private fun automaticDpi(context: Context, resolution: RenderResolution) =
        resolution.pixels(systemDpi(context))

    fun automaticPercent(context: Context, resolution: RenderResolution): Int =
        (automaticDpi(context, resolution) * 100.0 / BASE_DPI).roundToInt()

    private fun configuredDpi(context: Context): Int? {
        val prefs = preferences(context)
        val saved = scaleFile(context).readIntOrNull()
        if (saved == 0) return null
        val absolute = saved ?: prefs.getInt("absolute-scale-percent", 0)
        if (absolute in 100..500) return (BASE_DPI * absolute / 100.0).roundToInt()
        val relative = prefs.getInt("scale-percent", 0)
        return if (relative > 0) {
            (systemDpi(context) * relative / 100.0).roundToInt().coerceIn(dpiRange)
        } else {
            prefs.getInt("dpi", 0).takeIf { it in dpiRange }
        }
    }

    fun percent(context: Context): Int? {
        val absolute = scaleFile(context).readIntOrNull() ?: preferences(context).getInt("absolute-scale-percent", 0)
        return absolute.takeIf { it in 100..500 }
            ?: configuredDpi(context)?.let { (it * 100.0 / BASE_DPI).roundToInt() }
    }

    fun effectiveDpi(context: Context, resolution: RenderResolution): Int =
        configuredDpi(context) ?: automaticDpi(context, resolution)

    private fun scaleFile(context: Context) = android.util.AtomicFile(File(context.filesDir, "window-scale-percent"))

    fun save(context: Context, percent: Int?) = scaleFile(context).writeInt(percent ?: 0)
}

@Composable
internal fun WindowDpiSetting(resolution: RenderResolution) {
    val context = LocalContext.current
    var percent by remember { mutableStateOf(WindowDpiPreference.percent(context)) }
    val presets = (listOf(100, 120, 125, 150, 175, 200, 225, 250, 275, 300, 350, 400, 450, 500) +
        listOfNotNull(percent)).distinct().sorted()
    val automatic = WindowDpiPreference.automaticPercent(context, resolution)
    Card(Modifier.fillMaxWidth()) {
        SuperDropdown(
            title = "Linux 界面缩放",
            summary = "自动跟随渲染分辨率，手动保持所选比例",
            items = listOf("自动 · $automatic%") + presets.map { "$it%" },
            selectedIndex = percent?.let { presets.indexOf(it) + 1 } ?: 0,
            showValue = true,
            onSelectedIndexChange = { index ->
                val selection = presets.getOrNull(index - 1)
                WindowDpiPreference.save(context, selection)
                percent = selection
            },
        )
    }
}
