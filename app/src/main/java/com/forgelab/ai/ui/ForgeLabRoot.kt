package com.forgelab.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Group
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.Permission
import com.forgelab.ai.ui.components.StatusChip
import com.forgelab.ai.ui.screens.AuthState
import com.forgelab.ai.ui.screens.AuthViewModel
import com.forgelab.ai.ui.screens.BackupsScreen
import com.forgelab.ai.ui.screens.ChatScreen
import com.forgelab.ai.ui.screens.FilesScreen
import com.forgelab.ai.ui.screens.LoginScreen
import com.forgelab.ai.ui.screens.MonitorScreen
import com.forgelab.ai.ui.screens.PromptsScreen
import com.forgelab.ai.ui.screens.SecretsScreen
import com.forgelab.ai.ui.screens.SettingsScreen
import com.forgelab.ai.ui.screens.SetupScreen
import com.forgelab.ai.ui.screens.TerminalScreen
import com.forgelab.ai.ui.screens.UsersScreen
import com.forgelab.ai.ui.theme.BorderSoft
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.Midnight
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import kotlinx.coroutines.launch

enum class Dest(val label: String, val icon: ImageVector, val permission: Permission) {
    CHAT("AI Chat", Icons.Filled.SmartToy, Permission.AI_CHAT),
    MONITOR("VPS Monitor", Icons.Filled.Memory, Permission.MONITOR_READ),
    TERMINAL("SSH Terminal", Icons.Filled.Terminal, Permission.SSH_CONNECT),
    FILES("File Manager", Icons.Filled.Folder, Permission.FILES_READ),
    SECRETS("Secret Manager", Icons.Filled.Lock, Permission.SECRETS_VIEW_MASKED),
    BACKUPS("Backup Manager", Icons.Filled.Storage, Permission.BACKUP_CREATE),
    USERS("User Management", Icons.Filled.Group, Permission.USERS_VIEW),
    PROMPTS("System Instructions", Icons.Filled.Description, Permission.PROMPTS_PERSONAL),
    SETTINGS("Settings", Icons.Filled.Settings, Permission.SYSTEM_SETTINGS)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgeLabRoot(graph: AppGraph, authVm: AuthViewModel, authState: AuthState) {
    val busy by authVm.busy.collectAsState()
    val error by authVm.error.collectAsState()

    when (authState) {
        is AuthState.Loading -> Box(Modifier.fillMaxSize().background(Midnight), contentAlignment = Alignment.Center) {
            Text("ForgeLab AI", color = NeonCyan, style = MaterialTheme.typography.titleLarge)
        }
        is AuthState.NeedsSetup -> SetupScreen(
            busy = busy,
            error = error,
            onCreate = authVm::createOwner,
            onClearError = authVm::clearError
        )
        is AuthState.LoggedOut -> LoginScreen(
            busy = busy,
            error = error,
            onLogin = authVm::login,
            onClearError = authVm::clearError
        )
        is AuthState.LoggedIn -> {
            val role = graph.sessions.current?.role
            var dest by rememberSaveable { mutableStateOf(Dest.CHAT) }
            var showLogout by remember { mutableStateOf(false) }
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            val allowed = remember(role) { Dest.entries.filter { role?.can(it.permission) == true } }

            if (showLogout) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showLogout = false },
                    title = { Text("Sign out?") },
                    text = { Text("The session token will be revoked on this device.") },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = { showLogout = false; authVm.logout() }) {
                            Text("Sign out", color = NeonCyan)
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { showLogout = false }) { Text("Cancel", color = TextMuted) }
                    },
                    containerColor = DeepNavy
                )
            }

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = DeepNavy) {
                        Column(Modifier.padding(20.dp)) {
                            Text("ForgeLab AI", style = MaterialTheme.typography.titleLarge, color = NeonCyan, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            Text("Power By ForgeLab Team", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Spacer(Modifier.height(14.dp))
                            StatusChip(authState.role, if (role?.name == "OWNER") NeonCyan else NeonMint)
                            Spacer(Modifier.height(18.dp))
                        }
                        Divider(color = BorderSoft)
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                            allowed.forEach { item ->
                                DrawerItem(
                                    dest = item,
                                    selected = dest == item,
                                    onClick = {
                                        dest = item
                                        scope.launch { drawerState.close() }
                                    }
                                )
                            }
                            Divider(color = BorderSoft, modifier = Modifier.padding(vertical = 8.dp))
                            DrawerItem(
                                dest = Dest.SETTINGS,
                                selected = false,
                                labelOverride = "Sign out",
                                iconOverride = Icons.Filled.AccountCircle,
                                onClick = {
                                    showLogout = true
                                    scope.launch { drawerState.close() }
                                }
                            )
                        }
                    }
                }
            ) {
                Scaffold(
                    containerColor = Midnight,
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(dest.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text("ForgeLab AI", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = NeonCyan)
                                }
                            },
                            actions = {
                                StatusChip(authState.role, NeonCyan, modifier = Modifier.padding(end = 12.dp))
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Midnight)
                        )

                    }
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        when (dest) {
                            Dest.CHAT -> ChatScreen(graph)
                            Dest.MONITOR -> MonitorScreen(graph)
                            Dest.TERMINAL -> TerminalScreen(graph)
                            Dest.FILES -> FilesScreen(graph)
                            Dest.SECRETS -> SecretsScreen(graph)
                            Dest.BACKUPS -> BackupsScreen(graph)
                            Dest.USERS -> UsersScreen(graph)
                            Dest.PROMPTS -> PromptsScreen(graph)
                            Dest.SETTINGS -> SettingsScreen(graph, onLogout = { showLogout = true })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerItem(
    dest: Dest,
    selected: Boolean,
    onClick: () -> Unit,
    labelOverride: String? = null,
    iconOverride: ImageVector? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (selected) NeonCyan.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            iconOverride ?: dest.icon,
            contentDescription = null,
            tint = if (selected) NeonCyan else TextMuted,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            labelOverride ?: dest.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) NeonCyan else TextPrimary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

