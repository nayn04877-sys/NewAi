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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.core.PathGuard
import com.forgelab.ai.core.Permission
import com.forgelab.ai.files.FileRepository
import com.forgelab.ai.ssh.RemoteEntry
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GhostButton
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.theme.DeepNavy
import com.forgelab.ai.ui.theme.Danger
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.NeonMint
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class FilesViewModel(private val graph: AppGraph) : ViewModel() {

    private val _path = MutableStateFlow("/")
    val path: StateFlow<String> = _path
    private val _entries = MutableStateFlow<List<RemoteEntry>>(emptyList())
    val entries: StateFlow<List<RemoteEntry>> = _entries
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _previewText = MutableStateFlow<Pair<String, String>?>(null)
    val previewText: StateFlow<Pair<String, String>?> = _previewText
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun open(path: String) {
        _path.value = path
        refresh()
    }

    fun refresh() {
        _loading.value = true
        viewModelScope.launch {
            try {
                graph.sessions.authorizer.require(Permission.FILES_READ)
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                val normalized = PathGuard.normalizeOrThrow(_path.value)
                _entries.value = graph.files.list(server, normalized)
                _path.value = normalized
                _error.value = null
            } catch (e: Exception) {
                _error.value = e.message ?: "Listing failed"
            } finally {
                _loading.value = false
            }
        }
    }

    fun up() {
        val current = _path.value
        if (current == "/") return
        open(current.substringBeforeLast('/').ifEmpty { "/" })
    }

    fun openEntry(entry: RemoteEntry) {
        if (entry.isDirectory) open(entry.path) else preview(entry.path)
    }

    fun preview(path: String) {
        viewModelScope.launch {
            runCatching {
                graph.sessions.authorizer.require(Permission.FILES_READ)
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                graph.files.readText(server, path)
            }.onSuccess { _previewText.value = path to it }
                .onFailure { _error.value = it.message }
        }
    }

    fun closePreview() { _previewText.value = null }

    fun saveText(path: String, content: String) {
        viewModelScope.launch {
            runCatching {
                graph.sessions.authorizer.require(Permission.FILES_WRITE)
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                graph.files.writeText(server, path, content)
            }.onSuccess {
                _message.value = "Saved with backup (.forgelab.bak)"
                _previewText.value = null
                refresh()
            }.onFailure { _error.value = it.message }
        }
    }

    fun create(name: String, directory: Boolean) {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                if (directory) graph.files.mkdir(server, _path.value, name)
                else graph.files.createFile(server, _path.value, name)
            }.onSuccess { _message.value = "Created $name"; refresh() }
                .onFailure { _error.value = it.message }
        }
    }

    fun rename(entry: RemoteEntry, newName: String) {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                graph.files.rename(server, entry.path, newName)
            }.onSuccess { _message.value = "Renamed"; refresh() }
                .onFailure { _error.value = it.message }
        }
    }

    fun delete(entry: RemoteEntry, confirmation: String) {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                graph.files.delete(server, entry.path, entry, confirmation)
            }.onSuccess { _message.value = "Deleted ${entry.name}"; refresh() }
                .onFailure { _error.value = it.message }
        }
    }

    fun zipCurrent() {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                val archive = _path.value.trimEnd('/') + ".zip"
                graph.files.zip(server, _path.value, archive)
                archive
            }.onSuccess { _message.value = "Archive created: $it"; refresh() }
                .onFailure { _error.value = it.message }
        }
    }

    fun download(entry: RemoteEntry) {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                val bytes = graph.files.download(server, entry.path)
                java.io.File(graph.exportDir(), entry.name).writeBytes(bytes)
                "Saved to app storage/exports/${entry.name} (${bytes.size} bytes)"
            }.onSuccess { _message.value = it }
                .onFailure { _error.value = it.message }
        }
    }

    fun folderSize(entry: RemoteEntry) {
        viewModelScope.launch {
            runCatching {
                val server = graph.servers.activeServer() ?: throw IllegalStateException("No VPS configured")
                graph.files.folderSize(server, entry.path)
            }.onSuccess { _message.value = "${entry.name}: $it bytes" }
                .onFailure { _error.value = it.message }
        }
    }

    fun clearMessages() {
        _error.value = null
        _message.value = null
    }
}

@Composable
fun FilesScreen(graph: AppGraph) {
    val vm: FilesViewModel = viewModel(factory = viewModelFactory { initializer { FilesViewModel(graph) } })
    val entries by vm.entries.collectAsState()
    val path by vm.path.collectAsState()
    val error by vm.error.collectAsState()
    val message by vm.message.collectAsState()
    val preview by vm.previewText.collectAsState()
    val loading by vm.loading.collectAsState()

    var showCreate by remember { mutableStateOf<Boolean?>(null) }
    var newName by remember { mutableStateOf("") }
    var actionEntry by remember { mutableStateOf<RemoteEntry?>(null) }
    var deleteEntry by remember { mutableStateOf<RemoteEntry?>(null) }
    var confirmText by remember { mutableStateOf("") }
    var renameEntry by remember { mutableStateOf<RemoteEntry?>(null) }
    var renameText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = { vm.up() }) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Up", tint = NeonCyan)
            }
            Text(
                path,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showCreate = true; newName = "" }) {
                Icon(Icons.Filled.CreateNewFolder, contentDescription = "New", tint = NeonCyan)
            }
        }

        if (error != null) {
            Box(Modifier.padding(horizontal = 10.dp)) { ErrorBanner(error!!, onDismiss = { vm.clearMessages() }) }
        }
        if (message != null) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                com.forgelab.ai.ui.components.GlassCard(Modifier.fillMaxWidth(), accent = NeonMint) {
                    Text(message!!, style = MaterialTheme.typography.bodySmall, color = NeonMint)
                }
            }
        }

        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            items(entries, key = { it.path }) { entry ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { vm.openEntry(entry) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                        contentDescription = null,
                        tint = if (entry.isDirectory) NeonCyan else TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${entry.modeString} · " + if (entry.isDirectory) "dir" else "${entry.size} B",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Box {
                        IconButton(onClick = { actionEntry = entry }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Actions", tint = TextMuted)
                        }
                        DropdownMenu(expanded = actionEntry?.path == entry.path, onDismissRequest = { actionEntry = null }) {
                            DropdownMenuItem(text = { Text("Preview / Edit") }, onClick = { actionEntry = null; vm.preview(entry.path) })
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { renameEntry = entry; renameText = entry.name; actionEntry = null })
                            DropdownMenuItem(text = { Text("Download") }, onClick = { actionEntry = null; vm.download(entry) })
                            if (entry.isDirectory) {
                                DropdownMenuItem(text = { Text("Calculate size") }, onClick = { actionEntry = null; vm.folderSize(entry) })
                                DropdownMenuItem(text = { Text("ZIP archive") }, onClick = { actionEntry = null; vm.open(entry.path); })
                            }
                            DropdownMenuItem(
                                text = { Text("Delete", color = Danger) },
                                onClick = { deleteEntry = entry; confirmText = ""; actionEntry = null }
                            )
                        }
                    }
                }
            }
            if (entries.isEmpty() && !loading) {
                item { com.forgelab.ai.ui.components.EmptyState("Empty directory", "Nothing readable here, or permission denied.") }
            }
        }
    }

    showCreate?.let { isDirectory ->
        AlertDialog(
            onDismissRequest = { showCreate = null },
            containerColor = DeepNavy,
            title = { Text(if (isDirectory) "New folder" else "New file") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (newName.isNotBlank()) { vm.create(newName, isDirectory); showCreate = null }
                    }),
                    colors = fieldColors()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) { vm.create(newName, isDirectory); showCreate = null }
                }) { Text("Create", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { showCreate = null }) { Text("Cancel", color = TextMuted) } }
        )
    }

    preview?.let { (previewPath, content) ->
        var editable by remember(previewPath) { mutableStateOf(content) }
        AlertDialog(
            onDismissRequest = { vm.closePreview() },
            containerColor = DeepNavy,
            title = { Text(previewPath.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium, color = NeonCyan) },
            text = {
                OutlinedTextField(
                    value = editable,
                    onValueChange = { editable = it },
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    colors = fieldColors()
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        val name = previewPath.substringAfterLast('/')
                        if (name.endsWith(".py") || name.endsWith(".json") || name.endsWith(".txt") ||
                            name.endsWith(".md") || name.endsWith(".log") || name.endsWith(".yaml") ||
                            name.endsWith(".yml") || name.endsWith(".env") || name.contains(".env.")
                        ) {
                            vm.saveText(previewPath, editable)
                        } else {
                            vm.clearMessages()
                        }
                    }) { Text("Save (backup)", color = NeonCyan) }
                    TextButton(onClick = { vm.closePreview() }) { Text("Close", color = TextMuted) }
                }
            }
        )
    }

    deleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteEntry = null },
            containerColor = DeepNavy,
            title = { Text("Delete ${entry.name}?", color = Danger) },
            text = {
                Column {
                    Text(
                        "Type: DELETE ${entry.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmText,
                        onValueChange = { confirmText = it },
                        singleLine = true,
                        label = { Text("Confirmation") },
                        colors = fieldColors()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.delete(entry, confirmText); deleteEntry = null }) {
                    Text("Delete", color = Danger)
                }
            },
            dismissButton = { TextButton(onClick = { deleteEntry = null }) { Text("Cancel", color = TextMuted) } }
        )
    }

    renameEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { renameEntry = null },
            containerColor = DeepNavy,
            title = { Text("Rename") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, colors = fieldColors())
            },
            confirmButton = {
                TextButton(onClick = { vm.rename(entry, renameText); renameEntry = null }) { Text("Rename", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { renameEntry = null }) { Text("Cancel", color = TextMuted) } }
        )
    }
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = Color(0x3327E0FF),
    focusedLabelColor = NeonCyan,
    unfocusedLabelColor = TextMuted,
    cursorColor = NeonCyan,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
