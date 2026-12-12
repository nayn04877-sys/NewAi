package com.forgelab.ai.ui.screens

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.data.db.BackupEntity
import com.forgelab.ai.monitoring.MetricParsers
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.components.StatusChip
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupsScreen(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    val backups by graph.backups.observeBackups().collectAsState(initial = emptyList())
    var sourcePath by remember { mutableStateOf("/opt") }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<BackupEntity?>(null) }
    var restorePath by remember { mutableStateOf("/opt") }
    var confirm by remember { mutableStateOf("") }
    var verifyDetail by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(Unit) {}

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = sourcePath,
                onValueChange = { sourcePath = it },
                label = { Text("Source path (e.g. /opt/forgelab-ai-api)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton("Create backup", {
                    busy = true
                    scope.launch {
                        runCatching {
                            val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                            graph.backups.createBackup(server, sourcePath)
                        }.onSuccess { result ->
                            note = "Archive ${result.entity.name} (${MetricParsers.humanBytes(result.entity.sizeBytes.toDouble())}) — ${result.verificationDetail}"
                        }.onFailure { error = it.message }
                        busy = false
                    }
                }, loading = busy)
                GhostButton("Refresh", { /* Room flow is live */ })
            }
            if (error != null) { Spacer(Modifier.height(8.dp)); ErrorBanner(error!!) }
            if (note != null) {
                Spacer(Modifier.height(8.dp))
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth(), accent = NeonMint) {
                    Text(note!!, style = MaterialTheme.typography.bodySmall, color = NeonMint)
                }
            }
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(backups, key = { it.id }) { backup ->
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                backup.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            StatusChip(
                                backup.status,
                                when (backup.status) {
                                    "verified" -> NeonMint
                                    "failed" -> Danger
                                    else -> TextMuted
                                }
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${backup.kind} · ${MetricParsers.humanBytes(backup.sizeBytes.toDouble())} · " +
                                SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(backup.createdAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Text(backup.remotePath, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = TextMuted)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostButton("Verify", {
                                scope.launch {
                                    runCatching {
                                        val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                                        graph.backups.verifyArchive(server, backup.remotePath)
                                    }.onSuccess { verifyDetail = backup.name to it.detail }
                                        .onFailure { error = it.message }
                                }
                            })
                            GhostButton("Restore", { restoreTarget = backup; confirm = "" })
                            GhostButton("Download", {
                                scope.launch {
                                    runCatching {
                                        val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                                        val bytes = graph.backups.download(server, backup.id)
                                        java.io.File(graph.exportDir(), backup.name).writeBytes(bytes)
                                        "Saved ${backup.name} (${bytes.size} bytes) to app exports"
                                    }.onSuccess { note = it }.onFailure { error = it.message }
                                }
                            })
                        }
                    }
                }
            }
            if (backups.isEmpty()) {
                item {
                    com.forgelab.ai.ui.components.EmptyState(
                        "No backups yet",
                        "Create a verified tar.gz archive of a project directory."
                    )
                }
            }
        }
    }

    verifyDetail?.let { (name, detail) ->
        AlertDialog(
            onDismissRequest = { verifyDetail = null },
            containerColor = DeepNavy,
            title = { Text("Integrity: $name", color = NeonCyan) },
            text = { Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted) },
            confirmButton = { TextButton(onClick = { verifyDetail = null }) { Text("OK", color = NeonCyan) } }
        )
    }

    restoreTarget?.let { backup ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            containerColor = DeepNavy,
            title = { Text("Restore backup", color = Danger) },
            text = {
                Column {
                    Text(
                        "A verified safety backup of the target is created first. Type RESTORE to continue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = restorePath,
                        onValueChange = { restorePath = it },
                        label = { Text("Target directory") },
                        singleLine = true,
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = { Text("Type RESTORE") },
                        singleLine = true,
                        colors = fieldColors()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val phrase = confirm
                    val target = restorePath
                    scope.launch {
                        error = null
                        runCatching {
                            val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                            graph.backups.restore(server, backup.id, target, phrase).getOrThrow()
                        }.onSuccess { note = it.detail; restoreTarget = null }
                            .onFailure { error = it.message }
                    }
                }) { Text("Restore", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}
