package dev.alr.app

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import dev.alr.terminal.ConsoleTerminal
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun TerminalPage(model: RuntimeViewModel, state: RuntimeUiState, session: SessionState, modifier: Modifier) {
    Column(modifier.fillMaxSize().imePadding()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
            if (session.phase in listOf(SessionPhase.STOPPED, SessionPhase.FAILED)) {
                Column(Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(state.error ?: session.message, color = Color.White)
                    Button(onClick = model::start, enabled = !state.busy && state.report?.prerequisitesMet == true) {
                        Text(if (session.phase == SessionPhase.FAILED) "重试" else "启动 Debian")
                    }
                }
            } else {
                ConsoleTerminal(model.terminal, Modifier.fillMaxSize(), enabled = session.phase == SessionPhase.READY)
                if (session.phase != SessionPhase.READY) Text(session.message,
                    modifier = Modifier.align(Alignment.TopCenter).background(Color.Black).padding(8.dp), color = Color.White)
            }
        }
        if (session.phase == SessionPhase.READY) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Esc" to "\u001b", "Tab" to "\t", "Ctrl-C" to "\u0003", "↑" to "\u001b[A", "↓" to "\u001b[B", "←" to "\u001b[D", "→" to "\u001b[C")
                .forEach { (label, key) ->
                    Button(onClick = { model.terminal.send(key) }, enabled = session.phase == SessionPhase.READY) { Text(label) }
                }
        }
    }
}
