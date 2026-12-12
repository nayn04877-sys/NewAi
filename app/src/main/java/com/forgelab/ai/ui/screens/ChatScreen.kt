package com.forgelab.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.CommandAssessment
import com.forgelab.ai.core.CommandDecision
import com.forgelab.ai.core.CommandExtractor
import com.forgelab.ai.core.CodeBlock
import com.forgelab.ai.data.db.MessageEntity
import com.forgelab.ai.ssh.ExecutionOutcome
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.components.RiskBadge
import com.forgelab.ai.ui.components.StatusChip
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.Mono
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.SurfaceGlass
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import com.forgelab.ai.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(graph: AppGraph) {
    val vm: ChatViewModel = viewModel(factory = viewModelFactory { initializer { ChatViewModel(graph) } })
    val conversations by vm.conversations.collectAsState()
    val messages by vm.messages.collectAsState()
    val streaming by vm.streamingText.collectAsState()
    val sending by vm.sending.collectAsState()
    val error by vm.error.collectAsState()
    val models by vm.models.collectAsState()
    val model by vm.model.collectAsState()
    val gateway by vm.gateway.collectAsState()
    val currentId by vm.currentConversation.collectAsState()

    var input by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<CommandAssessment?>(null) }
    var pendingBackup by remember { mutableStateOf("") }
    var output by remember { mutableStateOf<String?>(null) }
    var runError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScopeCompat()
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, streaming) {
        if (messages.isNotEmpty() || streaming.isNotEmpty()) {
            listState.animateScrollToItem((messages.size + if (streaming.isNotEmpty()) 1 else 0).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GhostButton("New", { vm.newConversation() }, Modifier, enabled = !sending)
            GhostButton("Models", { vm.refreshModels() })
            Spacer(Modifier.weight(1f))
            if (gateway != null) StatusChip(gateway!!.name.take(16), NeonMint)
        }

        if (conversations.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                conversations.take(12).forEach { conversation ->
                    val active = conversation.id == currentId
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) NeonCyan.copy(alpha = 0.14f) else SurfaceGlass)
                            .clickable { vm.selectConversation(conversation.id) }
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            conversation.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) NeonCyan else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(120.dp)
                        )
                        IconButton(onClick = { vm.deleteConversation(conversation.id) }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = TextMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }

        if (models.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                models.forEach { name ->
                    val active = name == model
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) NeonMint.copy(alpha = 0.15f) else Color(0x2200F0FF))
                            .clickable { vm.setModel(name) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) NeonMint else TextMuted
                        )
                    }
                }
            }
        }

        if (error != null) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                ErrorBanner(error!!, onDismiss = { vm.clearError() })
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty() && streaming.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("ForgeLab AI", style = MaterialTheme.typography.headlineSmall, color = NeonCyan)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Ask about the VPS, paste an error, or request a command.\nCommands are never executed without your approval.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            GhostButton("Load model list", { vm.refreshModels() })
                        }
                    }
                }
            }
            items(messages, key = { it.id }) { message ->
                MessageBubble(
                    message = message,
                    onRun = { command ->
                        scope.launch {
                            runError = null
                            output = null
                            val assessment = runCatching { graph.executor.assess(command) }.getOrElse {
                                runError = it.message
                                return@launch
                            }
                            if (!assessment.isExecutable) {
                                runError = "Blocked by policy: ${assessment.reasons.joinToString()}"
                                return@launch
                            }
                            pending = assessment
                        }
                    }
                )
            }
            if (streaming.isNotEmpty()) {
                item {
                    MessageBubble(
                        message = MessageEntity(conversationId = 0, role = "assistant", content = streaming, model = model),
                        onRun = {},
                        streaming = true
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask ForgeLab AI…", color = TextMuted, style = MaterialTheme.typography.bodySmall) },
                shape = RoundedCornerShape(14.dp),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                keyboardActions = KeyboardActions(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonCyan,
                    unfocusedBorderColor = Color(0x3327E0FF),
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = NeonCyan
                )
            )
            Spacer(Modifier.width(8.dp))
            if (sending) {
                NeonButton("Stop", { vm.cancelStream() }, color = Danger)
            } else {
                IconButton(
                    onClick = {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            input = ""
                            vm.send(text)
                        }
                    },
                    modifier = Modifier.size(50.dp).clip(RoundedCornerShape(14.dp)).background(NeonCyan)
                ) {
                    Icon(Icons.Filled.Send, contentDescription = "Send", tint = Color(0xFF04121C))
                }
            }
        }
    }

    val assessment = pending
    if (assessment != null) {
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = DeepNavy,
            title = { Text("Review command", color = TextPrimary) },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RiskBadge(assessment.risk)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when (assessment.decision) {
                                CommandDecision.ALLOW -> "Allowed for your role"
                                CommandDecision.REQUIRE_CONFIRMATION -> "Owner confirmation required"
                                CommandDecision.DENY -> "Blocked"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        assessment.command,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, fontSize = 12.sp),
                        color = NeonCyan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF081019))
                            .padding(10.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(assessment.reasons.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(6.dp))
                    Text("Timeout: ${assessment.timeoutSeconds}s" + if (assessment.requiresBackup) " · backup recommended" else "", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    if (assessment.requiresBackup) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = pendingBackup,
                            onValueChange = { pendingBackup = it },
                            label = { Text("Backup path before running (e.g. /opt/project)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NeonCyan,
                                unfocusedBorderColor = Color(0x3327E0FF),
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                    }
                    if (runError != null) {
                        Spacer(Modifier.height(8.dp))
                        ErrorBanner(runError!!)
                    }
                    output?.let {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            it.take(4_000),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, fontSize = 11.sp),
                            color = TextSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF081019))
                                .padding(8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = pending ?: return@TextButton
                    scope.launch {
                        runCatching {
                            val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                            val result = graph.executor.execute(
                                server = server,
                                command = target.command,
                                confirmation = if (target.decision == CommandDecision.REQUIRE_CONFIRMATION) graph.executor.confirmationPhrase(target) else null,
                                backupPath = pendingBackup.takeIf { it.isNotBlank() }
                            )
                            when (result) {
                                is ExecutionOutcome.Executed -> {
                                    output = "exit=${result.result.exitCode} in ${result.result.durationMs}ms\n" + result.result.combined.take(4_000)
                                    pending = null
                                }
                                is ExecutionOutcome.Pending -> runError = "Confirmation still required."
                                is ExecutionOutcome.Rejected -> runError = "Blocked by policy."
                            }
                        }.onFailure { runError = it.message }
                    }
                }) { Text(if (assessment.decision == CommandDecision.REQUIRE_CONFIRMATION) "Confirm & run" else "Run", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { pending = null; runError = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}

@Composable
private fun MessageBubble(message: MessageEntity, onRun: (String) -> Unit, streaming: Boolean = false) {
    val isUser = message.role == "user"
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isUser) "You" else "ForgeLab AI",
                style = MaterialTheme.typography.labelSmall,
                color = if (isUser) TextMuted else NeonCyan
            )
            if (!isUser && message.model != null) {
                Spacer(Modifier.width(6.dp))
                Text(message.model, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth(0.95f)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isUser) Color(0xFF12233F) else SurfaceGlass)
                .padding(12.dp)
        ) {
            Column {
                val blocks = remember(message.content) { CommandExtractor.blocks(message.content) }
                if (blocks.isEmpty()) {
                    Text(message.content, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                } else {
                    Text(
                        CommandExtractor.stripFences(message.content),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    blocks.forEach { block ->
                        Spacer(Modifier.height(8.dp))
                        CodeBlockView(block, onRun)
                    }
                }
                if (message.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(message.error, style = MaterialTheme.typography.labelSmall, color = Danger)
                }
                if (streaming) {
                    Spacer(Modifier.height(4.dp))
                    Text("▍", color = NeonCyan, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun CodeBlockView(block: CodeBlock, onRun: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF070E1A))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (block.language.ifBlank { "text" }).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
            Spacer(Modifier.weight(1f))
            if (block.isShell) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(NeonCyan.copy(alpha = 0.14f))
                        .clickable { onRun(block.code) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Review & run", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            block.code,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, fontSize = 11.5.sp),
            color = Color(0xFFB9E8FF)
        )
    }
}

@Composable
private fun rememberCoroutineScopeCompat() = androidx.compose.runtime.rememberCoroutineScope()
