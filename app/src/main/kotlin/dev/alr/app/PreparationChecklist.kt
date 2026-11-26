package dev.alr.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.alr.runtime.PreparationStatus
import dev.alr.runtime.StepStatus
import top.yukonga.miuix.kmp.basic.Text
@Composable
internal fun PreparationChecklist(steps: List<PreparationStatus>) {
    Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("准备流程 · 共 ${steps.size} 步", fontWeight = FontWeight.SemiBold)
        steps.forEach { item ->
            val status = when (item.status) {
                StepStatus.WAITING -> if (item.step.downloadBytes > 0) "待下载" else "待处理"
                StepStatus.IN_PROGRESS -> "进行中"
                StepStatus.COMPLETED -> "已完成"
                StepStatus.REUSED -> "已复用"
                StepStatus.PAUSED -> "已暂停"
                StepStatus.FAILED -> "失败，可重试"
            }
            Column {
                Text("${item.step.ordinal + 1}. ${item.step.title} · $status", fontSize = 15.sp,
                    fontWeight = if (item.status == StepStatus.IN_PROGRESS) FontWeight.Bold else FontWeight.Normal)
                Text(item.step.detail, fontSize = 13.sp)
                if (item.step.downloadBytes > 0) {
                    val size = "%.1f".format(java.util.Locale.ROOT, item.step.downloadBytes / 1048576.0)
                    val downloadStatus = when (item.status) {
                        StepStatus.REUSED -> "无需再次下载"
                        StepStatus.COMPLETED -> "已下载"
                        StepStatus.IN_PROGRESS -> "正在下载"
                        StepStatus.PAUSED -> "已暂停，可继续"
                        StepStatus.FAILED -> "下载或校验失败，可重试"
                        StepStatus.WAITING -> "需下载"
                    }
                    Text("约 $size MiB · $downloadStatus", fontSize = 13.sp)
                }
            }
        }
    }
}


