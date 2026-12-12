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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.Role
import com.forgelab.ai.secrets.MaskedEnvFile
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@Composable
fun SecretsScreen(graph: AppGraph) {
    val isOwner = graph.sessions.current?.role == Role.OWNER
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<MaskedEnvFile>>(emptyList()) }
    var directory by remember { mutableStateOf("/opt") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var revealTarget by remember { mutableStateOf<MaskedEnvFile?>(null) }
    var password by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf<Pair<String, String>?>(null) }
    var graceSeconds by remember { mutableStateOf(60) }

    suspend fun scan() {
        busy = true
        error = null
        runCatching {
            val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
            graph.secrets.scan(server, directory)
        }.onSuccess { files = it }.onFailure { error = it.message }
        busy = false
    }

    LaunchedEffect(Unit) {
        graceSeconds = graph.settings.current().revealGraceSeconds
        if (isOwner) scan()
    }

    if (!isOwner) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Secret Manager is restricted to the Owner role.", color = Danger, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = directory,
                onValueChange = { directory = it },
                label = { Text("Search directory") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = fieldColors()
            )
            Spacer(Modifier.width(8.dp))
            NeonButton("Scan", { scope.launch { scan() } }, loading = busy)
        }

        if (error != null) {
            Box(Modifier.padding(horizontal = 12.dp)) { ErrorBanner(error!!) }
        }

        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(files, key = { it.path }) { file ->
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text(file.path, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = NeonCyan)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${file.lineCount} lines · ${file.detected.size} sensitive key(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        if (file.detected.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            file.detected.take(6).forEach { secret ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                    Text(secret.key, style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                                    Text(secret.masked, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = TextMuted)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostButton("Reveal", {
                                revealTarget = file
                                password = ""
                            })
                            GhostButton("Edit", {
                                revealTarget = file
                                password = ""
                            })
                        }
                    }
                }
            }
            if (files.isEmpty() && !busy) {
                item { com.forgelab.ai.ui.components.EmptyState("No secret files found", "Searched $directory (max depth 3).") }
            }
            item {
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Security model", style = MaterialTheme.typography.labelSmall, color = NeonMint)
                        Text(
                            "Values are masked by default. Revealing requires your Owner password and is logged. " +
                                "Raw secrets are never sent to the AI backend.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }
    }

    revealTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { revealTarget = null },
            containerColor = DeepNavy,
            title = { Text("Owner re-authentication", color = NeonCyan) },
            text = {
                Column {
                    Text(target.path, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Owner password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors()
                    )
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        ErrorBanner(error!!)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ownerPassword = password
                    scope.launch {
                        error = null
                        runCatching {
                            val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                            val grace = graph.settings.current().revealGraceSeconds
                            graph.secrets.reveal(server, target.path, ownerPassword, grace).getOrThrow()
                        }.onSuccess { revealed = target.path to it; revealTarget = null }
                            .onFailure { error = it.message }
                    }
                }) { Text("Reveal", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { revealTarget = null }) { Text("Cancel", color = TextMuted) } }
        )
    }

    revealed?.let { (path, text) ->
        var edited by remember(path) { mutableStateOf(text) }
        var savePassword by remember(path) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { revealed = null; graph.secrets.hide() },
            containerColor = DeepNavy,
            title = { Text(path.substringAfterLast('/') + " (revealed)", style = MaterialTheme.typography.titleMedium, color = Danger) },
            text = {
                Column {
                    Text(
                        "Visible for ${graceSeconds}s · access logged",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = edited,
                        onValueChange = { edited = it },
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = savePassword,
                        onValueChange = { savePassword = it },
                        label = { Text("Owner password to save") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val pw = savePassword
                    scope.launch {
                        runCatching {
                            val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                            graph.secrets.save(server, path, edited, pw)
                        }.onSuccess { error = null; revealed = null; scan() }
                            .onFailure { error = it.message }
                    }
                }) { Text("Save (backup first)", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { revealed = null; graph.secrets.hide() }) { Text("Hide", color = TextMuted) } }
        )
    }
}
