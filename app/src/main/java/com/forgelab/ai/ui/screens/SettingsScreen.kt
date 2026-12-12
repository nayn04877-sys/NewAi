package com.forgelab.ai.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.Permission
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.settings.AppSettings
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.KeyValueRow
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.components.SectionTitle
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
fun SettingsScreen(graph: AppGraph, onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<AppSettings?>(null) }
    var servers by remember { mutableStateOf<List<ServerEntity>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    var baseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var temperature by remember { mutableStateOf("0.4") }
    var maxTokens by remember { mutableStateOf("2048") }
    var timeoutMs by remember { mutableStateOf("120000") }
    var backupDir by remember { mutableStateOf("/opt/forgelab-backups") }
    var restrictedRoots by remember { mutableStateOf("/opt,/var/www,/home,/srv,/var/log") }
    var serverDialog by remember { mutableStateOf<ServerEntity?>(null) }
    var addDialog by remember { mutableStateOf(false) }
    var sName by remember { mutableStateOf("ForgeLab VPS") }
    var sHost by remember { mutableStateOf("") }
    var sPort by remember { mutableStateOf("22") }
    var sUser by remember { mutableStateOf("root") }
    var sPass by remember { mutableStateOf("") }
    var passwordDialog by remember { mutableStateOf(false) }
    var oldPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var sessionsList by remember { mutableStateOf<List<com.forgelab.ai.data.db.SessionEntity>>(emptyList()) }
    var loginEvents by remember { mutableStateOf<List<com.forgelab.ai.data.db.LoginEventEntity>>(emptyList()) }

    suspend fun reload() {
        settings = graph.settings.current().also {
            baseUrl = it.apiBaseUrl
            apiKey = it.apiKey
            model = it.model
            temperature = it.temperature.toString()
            maxTokens = it.maxTokens.toString()
            timeoutMs = it.timeoutMs.toString()
            backupDir = it.backupDirectory
            restrictedRoots = it.restrictedRoots.joinToString(",")
        }
    }

    LaunchedEffect(Unit) {
        reload()
        graph.servers.observeServers().collect { servers = it }
    }
    LaunchedEffect(Unit) {
        runCatching { graph.auth.observeSessions().collect { sessionsList = it } }
        runCatching { graph.auth.observeLoginHistory().collect { loginEvents = it } }
    }

    val readonly = graph.sessions.authorizer.can(Permission.SYSTEM_SETTINGS).not()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        SectionTitle("Settings", "ForgeLab AI · Power By ForgeLab Team")
        Spacer(Modifier.height(12.dp))
        if (error != null) { ErrorBanner(error!!) { error = null }; Spacer(Modifier.height(8.dp)) }
        if (message != null) { Text(message!!, color = NeonMint, style = MaterialTheme.typography.bodySmall); Spacer(Modifier.height(8.dp)) }

        com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Text("AI gateway", style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Use https:// for a public gateway, or keep it bound to 127.0.0.1 and enable the SSH tunnel. " +
                        "The existing /opt/forgelab-ai-api service and its database are never modified by this app.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("API base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    apiKey, { apiKey = it },
                    label = { Text("API key (encrypted at rest)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.weight(1f), colors = fieldColors())
                    OutlinedTextField(temperature, { temperature = it }, label = { Text("Temp") }, singleLine = true, modifier = Modifier.width(90.dp), colors = fieldColors())
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(maxTokens, { maxTokens = it }, label = { Text("Max tokens") }, singleLine = true, modifier = Modifier.weight(1f), colors = fieldColors())
                    OutlinedTextField(timeoutMs, { timeoutMs = it }, label = { Text("Timeout ms") }, singleLine = true, modifier = Modifier.weight(1f), colors = fieldColors())
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("SSH tunnel to 127.0.0.1:${settings?.tunnelLocalPort ?: 18000}", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings?.tunnelEnabled == true,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                graph.settings.update { it.copy(tunnelEnabled = enabled) }
                                val server = graph.servers.activeServer()
                                if (server != null) {
                                    runCatching {
                                        if (enabled) {
                                            graph.ssh.connect(server)
                                            graph.ssh.startLocalForward(server, graph.settings.current().tunnelLocalPort, remotePort = 8000)
                                        } else {
                                            graph.ssh.stopLocalForward(graph.settings.current().tunnelLocalPort)
                                        }
                                    }.onFailure { error = "Tunnel: ${it.message}" }
                                }
                                reload()
                            }
                        },
                        enabled = !readonly
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("Save AI settings", {
                        scope.launch {
                            runCatching {
                                val temp = temperature.toDoubleOrNull() ?: throw IllegalArgumentException("Temperature must be a number")
                                val tokens = maxTokens.toIntOrNull() ?: throw IllegalArgumentException("Max tokens must be an integer")
                                val timeout = timeoutMs.toIntOrNull() ?: throw IllegalArgumentException("Timeout must be an integer")
                                if (temp !in 0.0..2.0) throw IllegalArgumentException("Temperature must be 0–2")
                                if (tokens !in 64..32768) throw IllegalArgumentException("Max tokens must be 64–32768")
                                if (timeout !in 5_000..600_000) throw IllegalArgumentException("Timeout must be 5000–600000 ms")
                                if (baseUrl.isNotBlank() && !baseUrl.startsWith("http")) throw IllegalArgumentException("Base URL must start with http:// or https://")
                                graph.settings.update {
                                    it.copy(
                                        apiBaseUrl = baseUrl.trim().trimEnd('/'),
                                        apiKey = apiKey,
                                        model = model.trim(),
                                        temperature = temp,
                                        maxTokens = tokens,
                                        timeoutMs = timeout
                                    )
                                }
                            }.onSuccess { message = "AI settings saved" }.onFailure { error = it.message }
                            reload()
                        }
                    }, enabled = !readonly)
                    GhostButton("Test gateway", {
                        scope.launch {
                            runCatching { graph.chat.listModels() }
                                .onSuccess { (flavor, names) ->
                                    message = "${flavor.label} · ${names.size} model(s): ${names.joinToString().take(120)}"
                                }
                                .onFailure { error = it.message }
                        }
                    })
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("VPS servers", style = MaterialTheme.typography.titleMedium, color = NeonCyan, modifier = Modifier.weight(1f))
                    if (!readonly) GhostButton("Add", { addDialog = true; sName = "ForgeLab VPS"; sHost = ""; sPort = "22"; sUser = "root"; sPass = "" })
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "SSH passwords are encrypted with Android Keystore (AES-256-GCM) and never logged.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                servers.forEach { server ->
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { scope.launch { graph.servers.setActive(server.id); message = "Active server: ${server.name}" } },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(server.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Text(
                                "${server.username}@${server.host}:${server.port}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = TextMuted
                            )
                            if (server.hostKeyFingerprint != null) {
                                Text(server.hostKeyFingerprint, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
                            }
                        }
                        if (settings?.activeServerId == server.id) StatusChip("ACTIVE", NeonMint)
                        GhostButton("Edit", { serverDialog = server; sName = server.name; sHost = server.host; sPort = server.port.toString(); sUser = server.username; sPass = "" })
                    }
                }
                if (servers.isEmpty()) {
                    Text("No server configured yet.", style = MaterialTheme.typography.bodySmall, color = Danger)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Text("Files, backups & policy", style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(backupDir, { backupDir = it }, label = { Text("Backup directory on VPS") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(restrictedRoots, { restrictedRoots = it }, label = { Text("Restricted roots (comma separated, non-owner)") }, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Scheduled daily backup", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings?.scheduledBackupEnabled == true,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                graph.settings.update { it.copy(scheduledBackupEnabled = enabled) }
                                com.forgelab.ai.work.BackupScheduler.schedule(graph, enabled)
                                reload()
                            }
                        },
                        enabled = !readonly
                    )
                }
                Spacer(Modifier.height(8.dp))
                NeonButton("Save policy", {
                    scope.launch {
                        runCatching {
                            graph.settings.update {
                                it.copy(
                                    backupDirectory = backupDir.trim(),
                                    restrictedRoots = restrictedRoots.split(',').map { r -> r.trim() }.filter { r -> r.startsWith("/") }.distinct()
                                )
                            }
                        }.onSuccess { message = "Policy saved" }.onFailure { error = it.message }
                        reload()
                    }
                }, enabled = !readonly)
            }
        }

        Spacer(Modifier.height(12.dp))
        com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Text("Account & sessions", style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                Spacer(Modifier.height(4.dp))
                KeyValueRow("Signed in as", graph.sessions.current?.user?.username ?: "-")
                KeyValueRow("Role", graph.sessions.current?.role?.label ?: "-")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Change password", { passwordDialog = true; oldPassword = ""; newPassword = "" })
                    GhostButton("Sign out", onLogout)
                }
                Spacer(Modifier.height(10.dp))
                Text("Devices", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                sessionsList.forEach { session ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${session.deviceName} · " + SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(session.createdAt)) +
                                if (session.revoked) " (revoked)" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (session.revoked) TextMuted else TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (!session.revoked && session.id != graph.sessions.current?.sessionId) {
                            GhostButton("Revoke", {
                                scope.launch { graph.auth.revokeSession(session.id); message = "Session revoked" }
                            })
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Login history", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                loginEvents.take(8).forEach { event ->
                    Text(
                        "${if (event.success) "✓" else "✗"} ${event.usernameAttempted} · ${event.device} · " +
                            SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(event.createdAt)) +
                            (event.reason?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (event.success) NeonMint else Danger
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "ForgeLab AI 1.0.0 · ForgeLab Team · @RED_M00N_LIG4T",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
        Spacer(Modifier.height(20.dp))
    }

    if (addDialog || serverDialog != null) {
        val editing = serverDialog
        AlertDialog(
            onDismissRequest = { addDialog = false; serverDialog = null },
            containerColor = DeepNavy,
            title = { Text(if (editing == null) "Add server" else "Edit server", color = NeonCyan) },
            text = {
                Column {
                    OutlinedTextField(sName, { sName = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(sHost, { sHost = it }, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(sPort, { sPort = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.width(100.dp), colors = fieldColors())
                        OutlinedTextField(sUser, { sUser = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.weight(1f), colors = fieldColors())
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        sPass, { sPass = it },
                        label = { Text(if (editing == null) "SSH password" else "New password (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "First connection pins the host key fingerprint; later changes are rejected.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val port = sPort.toIntOrNull() ?: 22
                        val result = if (editing == null) {
                            graph.servers.addServer(sName, sHost, port, sUser, sPass).map { Unit }
                        } else {
                            graph.servers.updateServer(editing.id, sName, sHost, port, sUser, sPass.takeIf { it.isNotBlank() })
                        }
                        result.onSuccess {
                            message = "Server saved"
                            addDialog = false
                            serverDialog = null
                        }.onFailure { error = it.message }
                    }
                }) { Text("Save", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { addDialog = false; serverDialog = null }) { Text("Cancel", color = TextMuted) } }
        )
    }

    if (passwordDialog) {
        AlertDialog(
            onDismissRequest = { passwordDialog = false },
            containerColor = DeepNavy,
            title = { Text("Change password", color = NeonCyan) },
            text = {
                Column {
                    OutlinedTextField(
                        oldPassword, { oldPassword = it }, label = { Text("Current password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), colors = fieldColors()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        newPassword, { newPassword = it }, label = { Text("New password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), colors = fieldColors()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("All other sessions are revoked.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        graph.auth.changeOwnPassword(oldPassword, newPassword)
                            .onSuccess { message = "Password changed"; passwordDialog = false }
                            .onFailure { error = it.message }
                    }
                }) { Text("Change", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { passwordDialog = false }) { Text("Cancel", color = TextMuted) } }
        )
    }
}
