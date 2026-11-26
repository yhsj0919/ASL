package dev.alr.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.alr.runtime.RuntimeConfiguration
import dev.alr.runtime.RuntimeResources
import dev.alr.runtime.RuntimeStorage
import dev.alr.runtime.ResourceMode
import dev.alr.runtime.ResourcePolicy
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text

internal fun memoryLabel(memoryMiB: Int): String =
    if (memoryMiB % 1024 == 0) "${memoryMiB / 1024} GiB" else "$memoryMiB MiB"

@Composable
internal fun ResourceSettings(
    configuration: RuntimeConfiguration,
    value: RuntimeResources,
    enabled: Boolean,
    storage: RuntimeStorage?,
    onChange: (RuntimeResources) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("运行资源", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onChange(configuration.automaticResources) }, enabled = enabled,
                colors = if (value.mode == ResourceMode.AUTOMATIC) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
                Text("自动（推荐）")
            }
            Button(onClick = { onChange(value.copy(mode = ResourceMode.MANUAL)) }, enabled = enabled,
                colors = if (value.mode == ResourceMode.MANUAL) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
                Text("手动 · 高级设置")
            }
        }
        Text("内存上限 ${memoryLabel(value.memoryMiB)} · 磁盘容量 ${value.diskGiB} GiB")
        Text("内存按需使用，启动时不代表全部占满。修改上限需下次启动生效；峰值后的宿主回收效果取决于固件与 Guest。")
        if (value.mode == ResourceMode.AUTOMATIC) Text("按设备总内存自动选择上限；稀疏磁盘按实际写入占用 Android 存储。")
        if (storage != null) {
            val context = LocalContext.current
            fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)
            Text("磁盘文件实际占用 ${size(storage.allocatedBytes)} · 当前容量 ${size(storage.capacityBytes)}")
            Text("Android 存储剩余 ${size(storage.hostAvailableBytes)}（与其他应用共享）")
            storage.guest?.let { Text("Debian ${if (storage.guestIsLive) "可用" else "上次可用"} ${size(it.availableBytes)} / ${size(it.totalBytes)}") }
            if (storage.guestError != null) Text("暂时无法读取 Debian 剩余空间，可重启环境后重试。")
            if (storage.needsExpansion) {
                Text("Debian 剩余空间不足，建议停止后扩容。")
                val currentGiB = (storage.capacityBytes / 1073741824).toInt()
                if (currentGiB < 128) Button(onClick = {
                    onChange(value.copy(diskGiB = maxOf(value.diskGiB, ResourcePolicy.expandedDiskGiB(currentGiB))))
                }, enabled = enabled) { Text("选择扩容至 ${maxOf(value.diskGiB, ResourcePolicy.expandedDiskGiB(currentGiB))} GiB") }
                else Text("已达到当前支持的 128 GiB 上限，请清理 Debian 内部文件。")
            }
            if (storage.hostAvailableBytes < 1073741824) Text("Android 存储不足 1 GiB，请先清理宿主空间；扩大虚拟容量不会增加真实存储。")
        }
        if (value.mode == ResourceMode.MANUAL) {
            Text("高级设置", fontWeight = FontWeight.SemiBold)
            Text("内存上限 · ${memoryLabel(value.memoryMiB)}")
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(512, 1024, 2048, 4096, 8192) + value.memoryMiB).distinct().sorted()
                    .filter { it <= configuration.maximumMemoryMiB }.forEach { size ->
                        Button(onClick = { onChange(value.copy(memoryMiB = size)) }, enabled = enabled,
                            modifier = Modifier.semantics { contentDescription = "内存 ${memoryLabel(size)}" },
                            colors = if (size == value.memoryMiB) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
                            Text(memoryLabel(size))
                        }
                    }
            }
            Text("磁盘容量 · ${value.diskGiB} GiB")
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(2, 4, 8, 16, 32, 64, 128) + value.diskGiB).distinct().sorted().forEach { size ->
                    Button(onClick = { onChange(value.copy(diskGiB = size)) }, enabled = enabled && size >= configuration.minimumDiskGiB,
                        modifier = Modifier.semantics { contentDescription = "磁盘 $size GiB" },
                        colors = if (size == value.diskGiB) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
                        Text("$size GiB")
                    }
                }
            }
            Text("磁盘容量固定，本地创建，不下载同等大小的文件。停机保存后下次启动扩容，原系统与文件保留；不支持缩容。")
        }
        Text("容量不足时需停机扩容，不支持运行中扩容或缩容。删除 Guest 文件不保证磁盘文件的实际占用立即减少。")
        if (!enabled) Text("请先停止 Debian，再修改资源配置。")
    }
}
