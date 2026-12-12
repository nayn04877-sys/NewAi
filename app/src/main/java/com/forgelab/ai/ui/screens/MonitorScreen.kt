package com.forgelab.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.monitoring.MetricParsers
import com.forgelab.ai.monitoring.MonitoringSnapshot
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import com.forgelab.ai.ui.theme.TextSecondary
import com.forgelab.ai.ui.theme.Warning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MonitorViewModel(private val graph: AppGraph) : ViewModel() {
    private val _snapshot = MutableStateFlow<MonitoringSnapshot?>(null)
    val snapshot: StateFlow<MonitoringSnapshot?> = _snapshot
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _serverName = MutableStateFlow("No VPS configured")
    val serverName: StateFlow<String> = _serverName
    private val _logs = MutableStateFlow<Pair<String, String>?>(null)
    val logs: StateFlow<Pair<String, String>?> = _logs

    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch {
            try {
                val server = graph.servers.activeServer()
                if (server == null) {
                    _error.value = "Add a VPS in Settings → Servers."
                    _serverName.value = "No VPS configured"
                    return@launch
                }
                _serverName.value = "${server.username}@${server.host}:${server.port}"
                graph.ssh.connect(server)
                _snapshot.value = graph.monitoring.sample(server, _snapshot.value)
                _error.value = null
            } catch (e: Exception) {
                _error.value = e.message ?: "Monitoring failed"
            } finally {
                _loading.value = false
            }
        }
    }

    fun loadLogs(unit: String) {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                graph.monitoring.logs(server, unit)
            }.onSuccess { _logs.value = unit to it }
                .onFailure { _error.value = it.message }
        }
    }

    fun closeLogs() { _logs.value = null }
}

@Composable
fun MonitorScreen(graph: AppGraph) {
    val vm: MonitorViewModel = viewModel(factory = viewModelFactory { initializer { MonitorViewModel(graph) } })
    val snapshot by vm.snapshot.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val serverName by vm.serverName.collectAsState()
    val logs by vm.logs.collectAsState()

    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refresh() }

    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(serverName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        snapshot?.let { "Updated ${timeFormat.format(Date(it.updatedAt))}" } ?: "Waiting for first sample",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                IconButton(onClick = { vm.refresh() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = NeonCyan)
                }
            }
        }

        if (error != null) {
            item { com.forgelab.ai.ui.components.ErrorBanner(error!!) }
        }

        snapshot?.let { s ->
            item {
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("CPU", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            s.cpuPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "n/a",
                            style = MaterialTheme.typography.headlineMedium,
                            color = NeonCyan
                        )
                        Spacer(Modifier.height(8.dp))
                        com.forgelab.ai.ui.components.MeterBar(s.cpuPercent ?: 0.0)
                        if (s.loadAverage != null) {
                            Spacer(Modifier.height(6.dp))
                            Text("Load ${s.loadAverage} · up ${s.uptime?.human() ?: "?"}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                }
            }
            item {
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Memory", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            s.memory?.let { "${MetricParsers.humanKb(it.usedKb)} / ${MetricParsers.humanKb(it.totalKb)}" } ?: "n/a",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(8.dp))
                        com.forgelab.ai.ui.components.MeterBar(s.memory?.percent ?: 0.0, NeonMint)
                    }
                }
            }
            if (s.disks.isNotEmpty()) {
                item {
                    com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Disk", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            s.disks.forEach { disk ->
                                Spacer(Modifier.height(8.dp))
                                Row {
                                    Text(disk.mount, style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.weight(1f))
                                    Text(
                                        "${MetricParsers.humanKb(disk.usedKb)} / ${MetricParsers.humanKb(disk.sizeKb)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                com.forgelab.ai.ui.components.MeterBar(disk.percent, if (disk.percent > 85) Warning else NeonCyan)
                            }
                        }
                    }
                }
            }
            if (s.networks.isNotEmpty()) {
                item {
                    com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Network", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            s.networks.take(4).forEach { net ->
                                Spacer(Modifier.height(6.dp))
                                com.forgelab.ai.ui.components.KeyValueRow(
                                    net.name,
                                    "↓ ${MetricParsers.humanBytes(net.rxPerSec)}/s  ↑ ${MetricParsers.humanBytes(net.txPerSec)}/s"
                                )
                            }
                        }
                    }
                }
            }
            item {
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("ForgeLab / AI stack", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(8.dp))
                        ServiceRow("Ollama", s.ollamaStatus, onLogs = { vm.loadLogs("ollama") })
                        ServiceRow("AI gateway :8000", s.gatewayStatus, onLogs = { vm.loadLogs("forgelab-ai-api") })
                        ServiceRow("Telegram bot", s.telegramStatus, onLogs = { vm.loadLogs("telegram-bot") })
                        if (s.ollamaModels.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("Installed models", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            s.ollamaModels.forEach { m ->
                                com.forgelab.ai.ui.components.KeyValueRow(m.name, m.size)
                            }
                        }
                    }
                }
            }
            if (s.services.isNotEmpty()) {
                item {
                    com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Services", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            s.services.forEach { svc ->
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        svc.name.removeSuffix(".service"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    com.forgelab.ai.ui.components.StatusChip(
                                        svc.active,
                                        if (svc.active == "active") NeonMint else Danger
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (s.processes.isNotEmpty()) {
                item {
                    com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Top processes", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            s.processes.take(8).forEach { p ->
                                com.forgelab.ai.ui.components.KeyValueRow(
                                    "${p.pid}  ${p.command.take(38)}",
                                    "${String.format(Locale.US, "%.1f", p.cpuPercent)}% · ${String.format(Locale.US, "%.1f", p.memPercent)}%"
                                )
                            }
                        }
                    }
                }
            }
            if (s.errors.isNotEmpty()) {
                item {
                    com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth(), accent = Danger) {
                        Column {
                            Text("Probe warnings", style = MaterialTheme.typography.labelSmall, color = Danger)
                            s.errors.take(6).forEach {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                    }
                }
            }
        }

        if (snapshot == null && !loading && error == null) {
            item { com.forgelab.ai.ui.components.EmptyState("No metrics yet", "Tap refresh to sample the VPS over SSH.") }
        }
    }

    val logPair = logs
    if (logPair != null) {
        AlertDialog(
            onDismissRequest = { vm.closeLogs() },
            containerColor = DeepNavy,
            title = { Text("journalctl -u ${logPair.first}", style = MaterialTheme.typography.titleMedium, color = NeonCyan) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().height(380.dp)) {
                    items(logPair.second.lines().takeLast(200)) { line ->
                        Text(
                            com.forgelab.ai.core.Ansi.strip(line),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp),
                            color = TextSecondary
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.closeLogs() }) { Text("Close", color = NeonCyan) } }
        )
    }
}

@Composable
private fun ServiceRow(label: String, status: String, onLogs: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.weight(1f))
        Text(
            status.take(40),
            style = MaterialTheme.typography.labelSmall,
            color = if (status.contains("active")) NeonMint else TextMuted,
            maxLines = 1
        )
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x2200F0FF))
                .clickable { onLogs() }
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) { Text("logs", style = MaterialTheme.typography.labelSmall, color = NeonCyan) }
    }
}
