package com.forgelab.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.forgelab.ai.core.Ansi
import com.forgelab.ai.core.AnsiSpan
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.Permission
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.ssh.ShellHandle
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.Midnight
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class TerminalLine(val id: Long, val spans: List<AnsiSpan>)

class TerminalViewModel(private val graph: AppGraph) : ViewModel() {

    private val _lines = MutableStateFlow<List<TerminalLine>>(emptyList())
    val lines: StateFlow<List<TerminalLine>> = _lines
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _status = MutableStateFlow("Disconnected")
    val status: StateFlow<String> = _status
    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history: StateFlow<List<String>> = _history
    private var handle: ShellHandle? = null
    private var counter = 0L
    private val buffer = StringBuilder()

    fun connect() {
        viewModelScope.launch {
            try {
                graph.sessions.authorizer.require(Permission.SSH_CONNECT)
                val server = graph.servers.activeServer() ?: throw IllegalStateException("Add a VPS in Settings → Servers first")
                _status.value = "Connecting to ${server.host}…"
                _error.value = null
                val outcome = graph.ssh.connect(server)
                if (outcome.newlyPinned) graph.servers.pinHostKey(server.id, outcome.fingerprint)
                append("Connected: ${server.username}@${server.host}:${server.port}\r\n")
                append("Host key ${outcome.fingerprint}\r\n")
                val shell = graph.ssh.openShell(server)
                handle = shell
                _connected.value = true
                _status.value = "Connected · ${server.host}"
                viewModelScope.launch {
                    shell.pump(
                        onText = { text -> append(text) },
                        onClosed = {
                            _connected.value = false
                            _status.value = "Disconnected"
                            append("\r\n[session closed]\r\n")
                        }
                    )
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Connection failed"
                _status.value = "Disconnected"
                _connected.value = false
            }
        }
    }

    private fun append(text: String) {
        buffer.append(text)
        if (buffer.length > 200_000) buffer.delete(0, buffer.length - 160_000)
        val incoming = Ansi.parse(text)
        val current = _lines.value.toMutableList()
        counter += 1
        current += TerminalLine(counter, incoming)
        if (current.size > 3_000) current.subList(0, current.size - 3_000).clear()
        _lines.value = current
    }

    fun send(command: String) {
        val shell = handle
        if (shell == null || !shell.isConnected) {
            _error.value = "Not connected"
            return
        }
        if (command.isNotBlank()) {
            _history.value = (_history.value + command).takeLast(50)
        }
        viewModelScope.launch {
            runCatching { shell.input.write((command + "\n").toByteArray()); shell.input.flush() }
                .onFailure { _error.value = "Write failed: ${it.message}" }
        }
    }

    fun sendRaw(text: String) {
        val shell = handle ?: return
        viewModelScope.launch { runCatching { shell.input.write(text.toByteArray()); shell.input.flush() } }
    }

    fun disconnect() {
        viewModelScope.launch {
            handle?.close()
            handle = null
            _connected.value = false
            _status.value = "Disconnected"
            runCatching { graph.ssh.disconnect() }
        }
    }

    fun clear() {
        _lines.value = emptyList()
        buffer.clear()
    }

    fun dismissError() { _error.value = null }
}

@Composable
fun TerminalScreen(graph: AppGraph) {
    val vm: TerminalViewModel = viewModel(factory = viewModelFactory { initializer { TerminalViewModel(graph) } })
    val lines by vm.lines.collectAsState()
    val connected by vm.connected.collectAsState()
    val error by vm.error.collectAsState()
    val status by vm.status.collectAsState()
    val history by vm.history.collectAsState()
    var command by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
    }
    DisposableEffect(Unit) { onDispose { } }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            com.forgelab.ai.ui.components.StatusChip(status, if (connected) NeonMint else TextMuted)
            Spacer(Modifier.weight(1f))
            if (connected) {
                GhostButton("Disconnect", { vm.disconnect() })
            } else {
                NeonButton("Connect", { vm.connect() }, Modifier, enabled = true)
            }
            GhostButton("Clear", { vm.clear() })
        }

        if (error != null) {
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 10.dp)) {
                ErrorBanner(error!!, onDismiss = { vm.dismissError() })
            }
        }

        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF05090F))
        ) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(8.dp)) {
                itemsIndexed(lines, key = { _, item -> item.id }) { _, line ->
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        line.spans.forEach { span ->
                            Text(
                                span.text,
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    color = if (span.fg != null) Color(span.fg!!.toLong() and 0xFFFFFFFFL) else TextPrimary
                                )
                            )
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                history.takeLast(8).forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0x2200F0FF),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .androidClick { vm.sendRaw(item + "\n") }
                    ) {
                        Text(
                            item.take(28),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$ ", color = NeonCyan, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("command", color = TextMuted, style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = TextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val text = command
                    command = ""
                    vm.send(text)
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonCyan,
                    unfocusedBorderColor = Color(0x3327E0FF),
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = NeonCyan
                )
            )
        }
    }
}

private fun Modifier.androidClick(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
