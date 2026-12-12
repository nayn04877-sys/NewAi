package com.forgelab.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.Role
import com.forgelab.ai.data.db.UserEntity
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.components.StatusChip
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@Composable
fun UsersScreen(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    val users by graph.users.observeUsers().collectAsState(initial = emptyList())
    val canManage = graph.sessions.authorizer.can(Permission.USERS_MANAGE)
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var resetTarget by remember { mutableStateOf<UserEntity?>(null) }
    var newPassword by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(Role.VIP) }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${users.size} account(s)", style = MaterialTheme.typography.bodySmall, color = TextMuted, modifier = Modifier.weight(1f))
            if (canManage) NeonButton("New user", { showCreate = true; username = ""; displayName = ""; password = ""; role = Role.VIP })
        }
        if (error != null) Box(Modifier.padding(horizontal = 12.dp)) { ErrorBanner(error!!) }
        if (message != null) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text(message!!, style = MaterialTheme.typography.bodySmall, color = NeonMint)
            }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(users, key = { it.id }) { user ->
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(user.displayName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text(
                                    "@${user.username}" + if (user.mustChangePassword) " · must change password" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            StatusChip(user.role.label, if (user.role == Role.OWNER) NeonCyan else NeonMint)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Active", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = user.active,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        graph.users.setActive(user.id, checked)
                                            .onSuccess { message = "Updated ${user.username}" }
                                            .onFailure { error = it.message }
                                    }
                                },
                                enabled = canManage
                            )
                        }
                        if (canManage) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Role.entries.forEach { candidate ->
                                    GhostButton(
                                        candidate.label,
                                        {
                                            scope.launch {
                                                graph.users.setRole(user.id, candidate)
                                                    .onSuccess { message = "${user.username} → ${candidate.label}" }
                                                    .onFailure { error = it.message }
                                            }
                                        },
                                        enabled = user.role != candidate
                                    )
                                }
                                GhostButton("Reset password", { resetTarget = user; newPassword = "" })
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            containerColor = DeepNavy,
            title = { Text("Create user", color = NeonCyan) },
            text = {
                Column {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, colors = fieldColors())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { Text("Display name") }, singleLine = true, colors = fieldColors())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Initial password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Role.entries.forEach { candidate ->
                            GhostButton(candidate.label, { role = candidate }, enabled = role != candidate)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    busy = true
                    scope.launch {
                        graph.users.createUser(username, displayName, password, role)
                            .onSuccess { message = "Created $username"; showCreate = false }
                            .onFailure { error = it.message }
                        busy = false
                    }
                }) { Text("Create", color = if (busy) TextMuted else NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel", color = TextMuted) } }
        )
    }

    resetTarget?.let { user ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            containerColor = DeepNavy,
            title = { Text("Reset password: ${user.username}", color = Danger) },
            text = {
                Column {
                    Text("All of this user's sessions will be revoked.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("New password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        graph.auth.resetPasswordFor(user.id, newPassword)
                            .onSuccess { message = "Password reset for ${user.username}"; resetTarget = null }
                            .onFailure { error = it.message }
                    }
                }) { Text("Reset", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { resetTarget = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}
