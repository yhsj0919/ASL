package dev.asl.window

import android.content.Context
import android.util.AtomicFile
import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import android.view.WindowManager
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperDropdown

internal data class RenderResolution private constructor(val longEdge: Int, private val nativeEdge: Int) {
    val isNative get() = longEdge == nativeEdge
    fun pixels(viewSize: Int) = (viewSize.toDouble() * longEdge / nativeEdge).roundToInt().coerceAtLeast(1)
    fun viewPixels(renderSize: Int) = (renderSize.toDouble() * nativeEdge / longEdge).roundToInt()

    fun size(width: Int, height: Int): IntSize {
        val longer = maxOf(width, height)
        val target = pixels(longer)
        val shorter = (minOf(width, height).toDouble() * target / longer).roundToInt().coerceAtLeast(1)
        return if (width >= height) IntSize(target, shorter) else IntSize(shorter, target)
    }

    companion object {
        fun display(context: Context): IntSize {
            val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            return IntSize(bounds.width(), bounds.height())
        }

        fun choices(size: IntSize): List<RenderResolution> {
            val edge = maxOf(size.width, size.height)
            return buildList {
                add(RenderResolution(edge, edge))
                if (edge <= 800) return@buildList
                // Keep the bottom preset distinct without adding a near-duplicate.
                for (percent in 90 downTo 10 step 10) {
                    val target = (edge * percent / 100.0).roundToInt()
                    if (target - 800 < edge * 0.05) break
                    add(RenderResolution(target, edge))
                }
                if (edge - 800 >= edge * 0.05) add(RenderResolution(800, edge))
            }
        }

        // The settings UI and the compositor run in different Android processes.
        private fun storage(context: Context) = AtomicFile(File(context.filesDir, "render-resolution"))

        fun read(context: Context): RenderResolution {
            val value = storage(context).readIntOrNull()
            val choices = choices(display(context))
            return choices.firstOrNull { it.longEdge == value } ?: choices.first()
        }
    }

    fun save(context: Context) = storage(context).writeInt(if (isNative) 0 else longEdge)
}

internal fun AtomicFile.readIntOrNull(): Int? = try {
    readFully().decodeToString().toIntOrNull()
} catch (_: FileNotFoundException) {
    null
}

internal fun AtomicFile.writeInt(value: Int) {
    val stream = startWrite()
    try {
        stream.write(value.toString().encodeToByteArray())
        finishWrite(stream)
    } catch (error: java.io.IOException) {
        failWrite(stream)
        throw error
    }
}

internal open class RenderSurface(context: Context, private val resolution: RenderResolution) : SurfaceView(context) {
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (!resolution.isNative && w > 0 && h > 0) {
            val target = resolution.size(w, h)
            holder.setFixedSize(target.width, target.height)
        }
        super.onSizeChanged(w, h, oldw, oldh)
    }
}

@Composable
internal fun WindowDisplaySettings() {
    val context = LocalContext.current
    val size = remember(LocalConfiguration.current) { RenderResolution.display(context) }
    val choices = RenderResolution.choices(size)
    var selected by remember(size) { mutableStateOf(RenderResolution.read(context)) }
    WindowDpiSetting(selected)
    Card(Modifier.fillMaxWidth()) {
        SuperDropdown(
            title = "渲染分辨率",
            summary = "保持窗口宽高比，降低分辨率会降低画面清晰度",
            items = choices.map {
                val target = it.size(size.width, size.height)
                val label = if (it.isNative) "原生（推荐）" else "${(100.0 * it.longEdge / maxOf(size.width, size.height)).roundToInt()}%"
                "${target.width} × ${target.height} · $label"
            },
            selectedIndex = choices.indexOf(selected),
            showValue = true,
            onSelectedIndexChange = { index ->
                choices[index].save(context)
                selected = choices[index]
            },
        )
    }
}
