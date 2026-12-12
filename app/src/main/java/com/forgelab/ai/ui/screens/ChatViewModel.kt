package com.forgelab.ai.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.forgelab.ai.ai.AiClient
import com.forgelab.ai.ai.AiException
import com.forgelab.ai.ai.ChatStreamEvent
import com.forgelab.ai.ai.GatewayFlavor
import com.forgelab.ai.core.AppGraph
import com.forgelab.ai.data.db.ConversationEntity
import com.forgelab.ai.data.db.MessageEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatViewModel(private val graph: AppGraph) : ViewModel() {

    private val _currentConversation = MutableStateFlow<Long?>(null)
    val currentConversation: StateFlow<Long?> = _currentConversation

    val conversations: StateFlow<List<ConversationEntity>> =
        graph.chat.observeConversations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<MessageEntity>> = _currentConversation
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else graph.chat.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText
    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _models = MutableStateFlow<List<String>>(emptyList())
    val models: StateFlow<List<String>> = _models
    private val _gateway = MutableStateFlow<GatewayFlavor?>(null)
    val gateway: StateFlow<GatewayFlavor?> = _gateway
    private val _model = MutableStateFlow("")
    val model: StateFlow<String> = _model
    private var streamJob: Job? = null

    init {
        viewModelScope.launch {
            _model.value = graph.settings.current().model
            _currentConversation.value = conversations.first().firstOrNull()?.id
        }
    }

    fun selectConversation(id: Long) {
        cancelStream()
        _currentConversation.value = id
        viewModelScope.launch {
            conversations.value.firstOrNull { it.id == id }?.let { _model.value = it.model }
        }
    }

    fun newConversation() {
        viewModelScope.launch {
            val model = _model.value.ifBlank { _models.value.firstOrNull() ?: "" }
            if (model.isBlank()) { _error.value = "Select a model first (Settings → AI configuration)"; return@launch }
            val id = graph.chat.createConversation(model)
            _currentConversation.value = id
        }
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            graph.chat.deleteConversation(id)
            if (_currentConversation.value == id) _currentConversation.value = conversations.value.firstOrNull { it.id != id }?.id
        }
    }

    fun setModel(model: String) {
        _model.value = model
        viewModelScope.launch {
            _currentConversation.value?.let { graph.chat.setModel(it, model) }
            graph.settings.update { it.copy(model = model) }
        }
    }

    fun refreshModels() {
        viewModelScope.launch {
            runCatching { graph.chat.config() }
                .onSuccess { config ->
                    try {
                        val (flavor, names) = graph.chat.listModels(config)
                        _gateway.value = flavor
                        _models.value = names
                        if (_model.value.isBlank() && names.isNotEmpty()) setModel(names.first())
                        if (names.isEmpty()) _error.value = "Gateway answered (${flavor.label}) but listed no models."
                    } catch (e: AiException) {
                        _error.value = e.message
                    } catch (e: Exception) {
                        _error.value = e.message ?: "Model probe failed"
                    }
                }
                .onFailure { _error.value = it.message }
        }
    }

    fun send(text: String, extraContext: String? = null) {
        if (text.isBlank() || _sending.value) return
        _sending.value = true
        _error.value = null
        _streamingText.value = ""
        streamJob = viewModelScope.launch {
            try {
                val conversationId = _currentConversation.value ?: run {
                    val model = _model.value.ifBlank { _models.value.firstOrNull() ?: "" }
                    if (model.isBlank()) throw IllegalStateException("Select a model first")
                    graph.chat.createConversation(model).also { _currentConversation.value = it }
                }
                graph.chat.saveUserMessage(conversationId, text)
                val model = _model.value.ifBlank { graph.settings.current().model }
                if (model.isBlank()) throw IllegalStateException("No model selected")
                val request = graph.chat.buildRequest(conversationId, text, model, extraContext)
                val config = graph.chat.config().copy(model = model)
                var accumulated = ""
                graph.aiClient.stream(config, request).collect { event ->
                    when (event) {
                        is ChatStreamEvent.Token -> {
                            accumulated += event.text
                            _streamingText.value = accumulated
                        }
                        is ChatStreamEvent.Done -> {
                            val finalText = accumulated.ifBlank { event.fullText }
                            graph.chat.saveAssistantMessage(conversationId, finalText, model)
                            _streamingText.value = ""
                        }
                        is ChatStreamEvent.Failure -> {
                            graph.chat.saveAssistantMessage(
                                conversationId,
                                accumulated.ifBlank { "Request failed." },
                                model,
                                error = event.message
                            )
                            _error.value = event.message
                            _streamingText.value = ""
                        }
                    }
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Chat request failed"
                _streamingText.value = ""
            } finally {
                _sending.value = false
            }
        }
    }

    /** Non-streaming fallback used when the gateway does not support SSE. */
    fun sendBlocking(text: String) {
        if (text.isBlank() || _sending.value) return
        _sending.value = true
        _error.value = null
        viewModelScope.launch {
            try {
                val conversationId = _currentConversation.value ?: graph.chat.createConversation(_model.value)
                    .also { _currentConversation.value = it }
                graph.chat.saveUserMessage(conversationId, text)
                val model = _model.value
                val request = graph.chat.buildRequest(conversationId, text, model)
                val answer = graph.aiClient.complete(graph.chat.config().copy(model = model), request)
                graph.chat.saveAssistantMessage(conversationId, answer, model)
            } catch (e: Exception) {
                _error.value = e.message ?: "Request failed"
            } finally {
                _sending.value = false
            }
        }
    }

    fun cancelStream() {
        streamJob?.cancel()
        streamJob = null
        _sending.value = false
        _streamingText.value = ""
    }

    fun clearError() { _error.value = null }
}
