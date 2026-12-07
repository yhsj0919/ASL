package dev.asl

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.asl.files.AssociationRow
import dev.asl.runtime.GraphicsBackend
import dev.asl.window.X11WindowActivity
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun PerformanceTestPage(modifier: Modifier) {
    val context = LocalContext.current
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("用相同窗口大小测试不同后端，可对比渲染帧率和测试进程占用。")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    for (backend in GraphicsBackend.entries) {
                        AssociationRow(backend.label, "运行") {
                            val target = Uri.Builder().scheme("asl").authority("performance")
                                .appendPath(backend.name).build()
                            context.startActivity(Intent(context, X11WindowActivity::class.java)
                                .setData(target)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                                .putExtra("title", "性能测试 · ${backend.label}")
                                .putStringArrayListExtra("command", arrayListOf(
                                    "/usr/bin/python3", "/opt/asl-x11/performance-test.py",
                                )))
                        }
                    }
                }
            }
        }
    }
}
