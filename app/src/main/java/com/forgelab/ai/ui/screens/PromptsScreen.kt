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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.data.db.PromptEntity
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun PromptsScreen(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    val userId = graph.sessions.current?.user?.id ?: -1
    var model by remember { mutableStateOf("") }
    var prompts by remember { mutableStateOf<List<PromptEntity>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<PromptEntity?>(null) }
    var editorText by remember { mutableStateOf("") }
    var editorTitle by remember { mutableStateOf("") }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(model) {
        if (model.isBlank()) return@LaunchedEffect
        graph.prompts.ensureDefault(userId, model)
        graph.prompts.observe(userId, model).collect { prompts = it }
    }

    LaunchedEffect(Unit) {
        runCatching { graph.chat.listModels() }
            .onSuccess { (_, names) ->
                models = names
                model = graph.settings.current().model.takeIf { it in names } ?: names.firstOrNull() ?: ""
            }
            .onFailure {
                model = graph.settings.current().model
                models = listOfNotNull(model.takeIf { it.isNotBlank() })
                error = "Model list unavailable: ${it.message}"
            }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            models.take(4).forEach { name ->
                GhostButton(name.take(18), { model = name }, enabled = model != name)
            }
        }
        if (error != null) Box(Modifier.padding(horizontal = 12.dp)) { ErrorBanner(error!!) }

        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(prompts, key = { it.id }) { prompt ->
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth(), accent = if (prompt.active) NeonCyan else null) {
                    Column {
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text(prompt.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text(
                                    "${prompt.content.length} chars · ${if (prompt.isDefault) "built-in" else "custom"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            if (prompt.active) StatusChip("ACTIVE", NeonMint)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GhostButton("Edit", { editing = prompt; editorText = prompt.content; editorTitle = prompt.title })
                            GhostButton("Activate", {
                                scope.launch { graph.prompts.activate(prompt.id).onFailure { error = it.message } }
                            }, enabled = !prompt.active)
                            if (!prompt.isDefault) {
                                GhostButton("Delete", {
                                    scope.launch { graph.prompts.delete(prompt.id).onFailure { error = it.message } }
                                })
                            }
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("New prompt", {
                        editing = PromptEntity(userId = userId, model = model, title = "", content = "", active = false)
                        editorText = ""
                        editorTitle = ""
                    }, enabled = model.isNotBlank())
                    GhostButton("Reset to default", {
                        scope.launch {
                            runCatching { graph.prompts.resetDefault(userId, model) }
                                .onFailure { error = it.message }
                        }
                    })
                }
            }
        }
    }

    editing?.let { draft ->
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = DeepNavy,
            title = { Text("System instructions", color = NeonCyan) },
            text = {
                Column {
                    OutlinedTextField(
                        value = editorTitle,
                        onValueChange = { editorTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editorText,
                        onValueChange = { editorText = it },
                        label = { Text("Prompt for $model") },
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        colors = fieldColors()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        graph.prompts.save(
                            draft.copy(title = editorTitle.ifBlank { "Prompt ${System.currentTimeMillis() % 10000}" }, content = editorText)
                        ).onSuccess { editing = null }.onFailure { error = it.message }
                    }
                }) { Text("Save", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}
