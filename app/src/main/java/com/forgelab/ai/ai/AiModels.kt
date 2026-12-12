package com.forgelab.ai.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Wire models. The gateway may be OpenAI-compatible, Ollama-native, or native ForgeLab. */
object AiJson {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }
}

@Serializable
data class ChatMessageDto(val role: String, val content: String)

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessageDto>,
    val stream: Boolean = false,
    val temperature: Double? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null
)

@Serializable
data class ChatChoiceMessage(
    val role: String? = null,
    val content: String? = null
)

@Serializable
data class ChatChoice(
    val index: Int? = null,
    val message: ChatChoiceMessage? = null,
    val delta: ChatChoiceMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class ChatUsage(
    @SerialName("prompt_tokens") val promptTokens: Int? = null,
    @SerialName("completion_tokens") val completionTokens: Int? = null,
    @SerialName("total_tokens") val totalTokens: Int? = null
)

@Serializable
data class ChatCompletionResponse(
    val id: String? = null,
    val model: String? = null,
    val choices: List<ChatChoice> = emptyList(),
    val usage: ChatUsage? = null,
    val error: ApiErrorBody? = null
)

@Serializable
data class ApiErrorBody(val message: String? = null, val type: String? = null, val code: String? = null)

@Serializable
data class ApiErrorEnvelope(val error: JsonElement? = null, val detail: String? = null, val message: String? = null)

@Serializable
data class ModelEntry(
    val id: String? = null,
    val name: String? = null,
    val model: String? = null,
    val size: Long? = null
) {
    val displayName: String get() = id ?: name ?: model ?: "unknown"
}

@Serializable
data class ModelListResponse(val data: List<ModelEntry> = emptyList(), val models: List<ModelEntry> = emptyList())

@Serializable
data class OllamaTagsResponse(val models: List<OllamaTag> = emptyList())

@Serializable
data class OllamaTag(
    val name: String = "",
    val model: String = "",
    val size: Long = 0,
    @SerialName("modified_at") val modifiedAt: String = ""
)

@Serializable
data class NativeChatRequest(val model: String, val prompt: String, val stream: Boolean = false)

@Serializable
data class NativeChatResponse(val response: String? = null, val model: String? = null, val done: Boolean? = null, val error: String? = null)

@Serializable
data class StreamChunkDelta(val content: String? = null, val role: String? = null)

/** A single streamed event surfaced to the UI. */
sealed class ChatStreamEvent {
    data class Token(val text: String) : ChatStreamEvent()
    data class Done(val fullText: String, val model: String?) : ChatStreamEvent()
    data class Failure(val message: String, val retryable: Boolean) : ChatStreamEvent()
}

data class AiRequestConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val temperature: Double,
    val maxTokens: Int,
    val timeoutMs: Int
)

class AiException(
    message: String,
    val statusCode: Int? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null
) : Exception(message, cause)

/** Describes what a gateway was verified to support at runtime. */
enum class GatewayFlavor(val label: String) {
    OPENAI_COMPATIBLE("OpenAI-compatible /chat/completions"),
    OLLAMA_NATIVE("/api/chat, /api/tags"),
    FORGELAB_NATIVE("/api/chat"),
    UNKNOWN("Unverified")
}
