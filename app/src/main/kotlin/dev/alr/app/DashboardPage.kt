/*
 * Layout and live host metrics adapted from xishanp/Linuxhub HomePage.kt.
 * Upstream: f25d631b02a2cfe4286db472daacd5ed5eff68be.
 * LinuxHub contributors; upstream license and notice are retained in assets/licenses.
 */
package dev.alr.app

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text

private data class HostSnapshot(val availableMemory: Long, val totalMemory: Long,
    val availableStorage: Long, val totalStorage: Long, val network: String)

private fun readHostSnapshot(context: Context): HostSnapshot {
    val memory = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
    val storage = StatFs(context.filesDir.path)
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
    val network = when {
        capabilities == null -> "离线"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动网络"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        else -> "已连接"
    }
    return HostSnapshot(memory.availMem, memory.totalMem, storage.availableBytes, storage.totalBytes, network)
}

@Composable
internal fun DashboardPage(model: RuntimeViewModel, state: RuntimeUiState, session: SessionState,
    modifier: Modifier, onTerminal: () -> Unit, onApplications: () -> Unit, onResources: () -> Unit) {
    val context = LocalContext.current
    val host by produceState<HostSnapshot?>(null, context) {
        while (true) {
            value = withContext(Dispatchers.IO) { readHostSnapshot(context) }
            delay(4000)
        }
    }
    fun size(bytes: Long?) = bytes?.let { Formatter.formatFileSize(context, it) } ?: "读取中"
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = 980.dp).fillMaxSize(),
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Linux Runtime", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("你的 Linux 工作空间")
                    }
                    Text(if (session.phase == SessionPhase.READY) "● 运行中" else "● 已安装")
                }
            }
            item {
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    EnvironmentCard(model, state, session, Modifier.weight(1.15f))
                    ServicesCard(session, onTerminal, onApplications, Modifier.weight(0.85f))
                } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    EnvironmentCard(model, state, session)
                    ServicesCard(session, onTerminal, onApplications)
                }
            }
            item {
                Text("状态概览", fontWeight = FontWeight.SemiBold)
            }
            state.storage?.let { storage -> item {
                DashboardCard {
                    Text("Debian 磁盘", fontWeight = FontWeight.SemiBold)
                    Text("实际占用 ${size(storage.allocatedBytes)} · 虚拟容量 ${size(storage.capacityBytes)}")
                    storage.guest?.let { Text("${if (storage.guestIsLive) "系统可用" else "上次运行可用"} ${size(it.availableBytes)}") }
                    if (storage.guestError != null) Text("暂时无法读取系统剩余空间，可重启环境后重试。")
                    if (storage.needsExpansion) {
                        Text("Debian 空间不足，请停止后扩容。")
                        Button(onClick = onResources) { Text("管理存储与扩容") }
                    }
                    if (storage.hostAvailableBytes < 1073741824) Text("Android 存储不足 1 GiB，请先清理宿主空间。")
                }
            } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DashboardCard(Modifier.weight(1f)) {
                        Text("宿主可用内存")
                        Text(size(host?.availableMemory), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        Text("Android 总内存 ${size(host?.totalMemory)}")
                    }
                    DashboardCard(Modifier.weight(1f)) {
                        Text("宿主可用存储")
                        Text(size(host?.availableStorage), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        Text("应用所在分区 · 共 ${size(host?.totalStorage)}")
                    }
                }
            }
            item {
                Text("连接", fontWeight = FontWeight.SemiBold)
            }
            item {
                DashboardCard {
                    Text("Android 网络 · ${host?.network ?: "读取中"}")
                    Text("Debian 网络 · ${session.network.address ?: session.network.message}")
                    Text("USB 和局域网远程桌面暂不可用。")
                }
            }
            item {
                Text("系统信息", fontWeight = FontWeight.SemiBold)
            }
            item {
                DashboardCard {
                    InfoRow("设备", "${Build.MANUFACTURER} ${Build.MODEL}")
                    InfoRow("Android", Build.VERSION.RELEASE)
                    InfoRow("运行后端", "AVF")
                    InfoRow("系统", "Debian 13 · ARM64")
                    InfoRow("用户", session.username)
                    InfoRow("图形应用", if (session.graphicsReady) "图形窗口已就绪" else "按需安装")
                }
            }
        }
    }
}

@Composable
private fun EnvironmentCard(model: RuntimeViewModel, state: RuntimeUiState, session: SessionState, modifier: Modifier = Modifier) {
    DashboardCard(modifier) {
        Text("当前环境")
        Text("Debian 13", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("${session.username}@alr  ·  AVF  ·  ARM64")
        Text(session.message)
        state.configuration?.resources?.let {
            Text("${if (it.mode == dev.alr.runtime.ResourceMode.AUTOMATIC) "自动" else "手动"} · 内存上限 ${memoryLabel(it.memoryMiB)} · 磁盘容量 ${it.diskGiB} GiB")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = model::start, enabled = !state.busy && state.report?.prerequisitesMet == true &&
                session.phase in listOf(SessionPhase.STOPPED, SessionPhase.FAILED)) { Text("启动环境") }
            Button(onClick = model::stop, enabled = session.phase != SessionPhase.STOPPED && session.phase != SessionPhase.STOPPING) { Text("停止") }
        }
    }
}

@Composable
private fun ServicesCard(session: SessionState, onTerminal: () -> Unit, onApplications: () -> Unit, modifier: Modifier = Modifier) {
    DashboardCard(modifier) {
        Text("终端会话", fontWeight = FontWeight.SemiBold)
        Text(if (session.phase == SessionPhase.READY) "已连接 · 后台保持会话" else "启动环境后可连接")
        Button(onClick = onTerminal) { Text("打开终端") }
        Text("Linux 图形应用", fontWeight = FontWeight.SemiBold)
        Text(if (session.graphicsReady) "图形窗口已就绪" else "首次使用下载图形组件")
        Button(onClick = onApplications) { Text("打开应用") }
    }
}

@Composable
private fun DashboardCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(label); Text(value) }
}
