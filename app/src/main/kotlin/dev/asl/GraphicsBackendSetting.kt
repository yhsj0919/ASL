package dev.asl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.unit.dp
import dev.asl.runtime.UbuntuRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.asl.files.AssociationRow
import top.yukonga.miuix.kmp.basic.Card
import dev.asl.runtime.GraphicsBackend
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.extra.SuperSwitch
import dev.asl.window.ApplicationLauncher

@Composable
internal fun GraphicsBackendSetting() {
    val context = LocalContext.current
    var active by remember { mutableStateOf(GraphicsBackend.read(context)) }
    Card(Modifier.fillMaxWidth()) {
        Column {
            dev.asl.codec.VideoCodecSetting()
            for (mode in GraphicsBackend.entries) AssociationRow(
                title = mode.label,
                subtitle = mode.description,
                detail = if (mode == active) "已选" else "",
                selected = mode == active,
            ) {
                mode.save(context)
                active = mode
            }
        }
    }
}

@Composable
internal fun ApplicationRenderingSettings(runtime: UbuntuRuntime, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val globalBackend = remember(context) { GraphicsBackend.read(context) }
    val applications by produceState<List<dev.asl.runtime.LinuxApplication>?>(null, runtime) {
        value = withContext(Dispatchers.IO) { runtime.applications() }
    }
    Card(modifier) {
        val list = applications
        if (list.isNullOrEmpty()) {
            Text(if (list == null) "正在读取应用" else "暂无 Linux 应用", Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(list, key = { it.id }) { app ->
                    var software by remember(app.id) {
                        mutableStateOf(GraphicsBackend.usesSoftware(context, app.id))
                    }
                    val globalSoftware = globalBackend == GraphicsBackend.SOFTWARE
                    SuperDropdown(
                        items = listOf("软件渲染", "硬件渲染"),
                        selectedIndex = if (software || globalSoftware) 0 else 1,
                        title = app.name,
                        summary = when {
                            globalSoftware -> "全局图形驱动设为软件渲染"
                            software -> "应用单独设置"
                            else -> null
                        },
                        startAction = {
                            LinuxApplicationIcon(app, Modifier.padding(end = 12.dp).size(28.dp))
                        },
                        enabled = !globalSoftware,
                        showValue = true,
                        onSelectedIndexChange = { index ->
                            GraphicsBackend.setSoftware(context, app.id, index == 0)
                            software = index == 0
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ApplicationCompatibilitySettings(
    runtime: UbuntuRuntime,
    javaAccessibility: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val applications by produceState<List<dev.asl.runtime.LinuxApplication>?>(null, runtime) {
        value = withContext(Dispatchers.IO) { runtime.applications() }
    }
    Card(modifier) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Text(
                    if (javaAccessibility)
                        "适用于已提供 Java ATK Wrapper 的 Swing/AWT 应用。应用可能还需开启自身的无障碍支持。重新打开后生效。"
                    else "开启后关闭此应用的 Chromium 沙箱。重新打开应用后生效。",
                    Modifier.padding(16.dp),
                )
            }
            val list = applications
            if (list.isNullOrEmpty()) {
                item { Text(if (list == null) "正在读取应用" else "暂无 Linux 应用", Modifier.padding(16.dp)) }
            } else {
                items(list, key = { it.id }) { app ->
                    var enabled by remember(app.id, javaAccessibility) {
                        mutableStateOf(
                            if (javaAccessibility) ApplicationLauncher.usesJavaAccessibility(context, app.id)
                            else ApplicationLauncher.usesSandboxCompatibility(context, app),
                        )
                    }
                    SuperSwitch(
                        title = app.name,
                        checked = enabled,
                        startAction = {
                            LinuxApplicationIcon(app, Modifier.padding(end = 12.dp).size(28.dp))
                        },
                        onCheckedChange = {
                            if (javaAccessibility) ApplicationLauncher.saveJavaAccessibility(context, app.id, it)
                            else ApplicationLauncher.saveSandboxCompatibility(context, app.id, it)
                            enabled = it
                        },
                    )
                }
            }
        }
    }
}
