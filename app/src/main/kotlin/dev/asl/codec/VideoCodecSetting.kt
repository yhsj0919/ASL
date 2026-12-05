package dev.asl.codec

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun VideoCodecSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(VideoCodecBridge.isEnabled(context)) }
    SuperSwitch(
        title = "视频硬解兼容模式",
        summary = if (HostVideoCodecs.supportsAvcDecode()) "为兼容的 Linux 应用提供视频硬件解码（H.264、HEVC，视设备和应用支持而定）。重新打开 Linux 应用后生效。" else "当前设备不满足 ASL 视频硬解兼容模式的要求。",
        enabled = HostVideoCodecs.supportsAvcDecode() || enabled,
        checked = enabled,
        onCheckedChange = {
            VideoCodecBridge.setEnabled(context, it)
            enabled = it
        },
    )
}
