package dev.alr.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import dev.alr.runtime.AccountCredentials
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.alr.runtime.RuntimeResources
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import dev.alr.runtime.StepStatus
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun SetupPage(model: RuntimeViewModel, state: RuntimeUiState, session: SessionState, modifier: Modifier, onLaunch: () -> Unit) {
    val configuration = state.configuration ?: return
    var memory by rememberSaveable(configuration.resources.memoryMiB) { mutableIntStateOf(configuration.resources.memoryMiB) }
    var disk by rememberSaveable(configuration.resources.diskGiB) { mutableIntStateOf(configuration.resources.diskGiB) }
    var mode by rememberSaveable(configuration.resources.mode) { mutableStateOf(configuration.resources.mode) }
    var username by rememberSaveable { mutableStateOf("alr") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val needsAccount = configuration.accountUsername == null
    val account = if (needsAccount) runCatching { AccountCredentials(username, password) }.getOrNull() else null
    val accountValid = !needsAccount || account != null && password == confirmation
    val editable = session.phase in listOf(SessionPhase.STOPPED, SessionPhase.FAILED) && !state.busy
    Column(modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard {
                    Text(if (session.initialized) "Debian 基础环境已安装" else "准备你的 Debian 环境")
                    Text(if (session.initialized) "已有系统和文件会继续使用。这里保留准备状态和初始化入口。"
                        else "默认自动配置。镜像约 358 MiB（375 MB）；启动后还会联网下载 systemd、sudo、登录组件、中文语言包与字体，完成后进入看板。")
                }
            }
            if (needsAccount) item {
                SectionCard {
                    Text("创建 Linux 账户")
                    if (session.phase == SessionPhase.FAILED) Text("重试前请重新输入账户密码。")
                    Text("默认进入普通用户终端，sudo 使用此密码。已有文件仍保留在原位置。")
                    TextField(value = username, onValueChange = { username = it }, label = "用户名", singleLine = true, enabled = editable)
                    TextField(value = password, onValueChange = { password = it }, label = "密码（8–128 位）", singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = editable)
                    TextField(value = confirmation, onValueChange = { confirmation = it }, label = "确认密码", singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = editable)
                    if (confirmation.isNotEmpty() && password != confirmation) Text("两次密码不一致")
                    Text("用户名使用小写字母、数字、下划线或短横线，以字母或下划线开头。密码不保存在应用配置中。")
                }
            }
            item {
                SectionCard {
                    ResourceSettings(configuration, RuntimeResources(memory, disk, mode), editable, state.storage) {
                        memory = it.memoryMiB
                        disk = it.diskGiB
                        mode = it.mode
                    }
                }
            }
            item {
                SectionCard {
                    val active = session.preparation.firstOrNull { it.status in listOf(StepStatus.IN_PROGRESS, StepStatus.FAILED, StepStatus.PAUSED) }
                    Text(if (active != null) "第 ${active.step.ordinal + 1}/7 步 · ${session.message}" else session.message)
                    if (session.totalBytes > 0) Text("${session.downloadedBytes / 1048576} / ${session.totalBytes / 1048576} MiB")
                    PreparationChecklist(session.preparation)
                }
            }
            if (state.report?.prerequisitesMet == false) item { Text("AVF 前置条件未通过，请在设置中的设备诊断查看授权和支持情况。") }
            state.error?.let { error -> item { Text(error) } }
        }
        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                model.initialize(RuntimeResources(memory, disk, mode), account)
                password = ""; confirmation = ""
                onLaunch()
            }, enabled = accountValid && !state.busy && session.phase in listOf(SessionPhase.STOPPED, SessionPhase.FAILED) && state.report?.prerequisitesMet == true) {
                Text(if (needsAccount && session.initialized) "创建账户并启动" else if (session.phase == SessionPhase.FAILED) "重试" else if (session.initialized) "按当前配置启动" else "开始初始化")
            }
            if (session.phase != SessionPhase.STOPPED) {
                Button(onClick = model::stop, enabled = session.phase != SessionPhase.STOPPING) {
                    Text(if (session.phase == SessionPhase.PREPARING) "取消准备" else "停止")
                }
            }
        }
    }
}
