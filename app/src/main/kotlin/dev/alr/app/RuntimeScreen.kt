package dev.alr.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.alr.runtime.CheckStatus
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem

private enum class RuntimePage { MAIN, SETTINGS, SETUP, DIAGNOSTICS }

@Composable
fun RuntimeScreen(model: RuntimeViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val session by model.session.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf(RuntimePage.MAIN) }
    var destination by rememberSaveable { mutableStateOf(MainDestination.DASHBOARD) }
    val page = if (route == RuntimePage.MAIN && (!session.initialized || state.configuration?.accountUsername == null)) RuntimePage.SETUP else route
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun back() {
        if (route == RuntimePage.MAIN) destination = MainDestination.DASHBOARD
        else route = if (route == RuntimePage.DIAGNOSTICS || route == RuntimePage.SETUP) RuntimePage.SETTINGS else RuntimePage.MAIN
    }
    BackHandler(enabled = route != RuntimePage.MAIN || destination != MainDestination.DASHBOARD && !keyboardVisible) { back() }
    Scaffold(topBar = {
        SmallTopAppBar(title = when (page) {
            RuntimePage.MAIN -> destination.label
            RuntimePage.SETTINGS -> "设置"
            RuntimePage.SETUP -> "基础环境"
            RuntimePage.DIAGNOSTICS -> "设备诊断"
        }, navigationIcon = {
            if (route != RuntimePage.MAIN) IconButton(onClick = { back() },
                modifier = Modifier.padding(start = 12.dp), minWidth = 48.dp, minHeight = 48.dp) {
                Icon(BackIcon, contentDescription = "返回")
            }
        }, actions = {
            if (route == RuntimePage.MAIN) IconButton(onClick = { route = RuntimePage.SETTINGS },
                modifier = Modifier.padding(end = 12.dp), minWidth = 48.dp, minHeight = 48.dp) {
                Icon(SettingsIcon, contentDescription = "设置")
            }
        })
    }, bottomBar = {
        if (session.initialized && page == RuntimePage.MAIN && !keyboardVisible) {
            NavigationBar {
                MainDestination.entries.forEach { item ->
                    NavigationBarItem(selected = destination == item, onClick = { destination = item },
                        icon = item.icon, label = item.label)
                }
            }
        }
    }) { insets ->
        val modifier = Modifier.fillMaxSize().padding(insets)
        if (state.configuration == null && page != RuntimePage.DIAGNOSTICS) {
            Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.error ?: "正在读取环境状态…")
                if (!state.busy) Button(onClick = model::refresh) { Text("重新读取") }
            }
        } else when (page) {
            RuntimePage.MAIN -> when (destination) {
                MainDestination.DASHBOARD -> DashboardPage(model, state, session, modifier,
                    onTerminal = { destination = MainDestination.TERMINAL }, onApplications = { destination = MainDestination.APPLICATIONS },
                    onResources = { route = RuntimePage.SETTINGS })
                MainDestination.TERMINAL -> TerminalPage(model, state, session, modifier)
                MainDestination.APPLICATIONS -> ApplicationsPage(model, state, session, modifier,
                    onTerminal = { destination = MainDestination.TERMINAL })
            }
            RuntimePage.SETUP -> SetupPage(model, state, session, modifier, onLaunch = { destination = MainDestination.DASHBOARD; route = RuntimePage.MAIN })
            RuntimePage.SETTINGS -> SettingsPage(model, state, session, modifier,
                onSetup = { route = RuntimePage.SETUP }, onDiagnostics = { route = RuntimePage.DIAGNOSTICS })
            RuntimePage.DIAGNOSTICS -> LazyColumn(modifier, contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Button(onClick = model::refresh, enabled = !state.busy) { Text("刷新诊断") } }
                items(state.report?.checks.orEmpty(), key = { it.name }) { check ->
                    SectionCard {
                        Text(check.name, fontWeight = FontWeight.SemiBold)
                        Text(when (check.status) {
                            CheckStatus.PASSED -> "通过"
                            CheckStatus.FAILED -> "未通过"
                            CheckStatus.UNKNOWN -> "未确认"
                        })
                        Text(check.detail)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SectionCard(content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}
