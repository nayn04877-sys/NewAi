package com.forgelab.ai.ai

import com.forgelab.ai.core.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Real HTTP client for the forgeLab AI gateway. Nothing here simulates a response:
 * failed connections surface as [AiException] and are shown to the user.
 */
class AiClient(private val clientFactory: (Int) -> OkHttpClient = { timeout -> defaultClient(timeout) }) {

    private val json = AiJson.json

    data class Endpoint(val flavor: GatewayFlavor, val modelsUrl: String, val chatUrl: String)

    fun endpointFor(baseUrl: String): Endpoint {
        val trimmed = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/v1") -> Endpoint(
                GatewayFlavor.OPENAI_COMPATIBLE,
                "$trimmed/models",
                "$trimmed/chat/completions"
            )
            else -> Endpoint(GatewayFlavor.FORGELAB_NATIVE, "$trimmed/api/tags", "$trimmed/api/chat")
        }
    }

    /** Probes the gateway and reports what actually answered, never assuming endpoints. */
    suspend fun probe(config: AiRequestConfig): Pair<GatewayFlavor, List<String>> {
        val endpoints = buildList {
            val base = config.baseUrl.trim().trimEnd('/')
            add(base + "/v1/models" to GatewayFlavor.OPENAI_COMPATIBLE)
            add(base + "/api/tags" to GatewayFlavor.OLLAMA_NATIVE)
            add(base + "/models" to GatewayFlavor.OPENAI_COMPATIBLE)
            add(base + "/api/models" to GatewayFlavor.FORGELAB_NATIVE)
        }
        val failures = mutableListOf<String>()
        for ((url, flavor) in endpoints) {
            val result = runCatching { fetchModels(url, config) }
            result.onSuccess { names ->
                return flavor to names
            }.onFailure { error ->
                failures += "$url → ${(error as? AiException)?.message ?: error.message}"
            }
        }
        throw AiException(
            "No compatible model endpoint answered.\n" + failures.joinToString("\n"),
            retryable = true
        )
    }

    private suspend fun fetchModels(url: String, config: AiRequestConfig): List<String> = withTimeout(
        (config.timeoutMs / 2).coerceAtLeast(5_000).toLong()
    ) {
        val request = Request.Builder()
            .url(url)
            .apply { if (config.apiKey.isNotBlank()) header("Authorization", "Bearer ${config.apiKey}") }
            .get()
            .build()
        val response = execute(request, config)
        response.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw httpError(it.code, body)
            parseModelNames(body)
        }
    }

    private fun parseModelNames(body: String): List<String> {
        if (body.isBlank()) return emptyList()
        val root = json.parseToJsonElement(body)
        val obj = root as? kotlinx.serialization.json.JsonObject ?: return emptyList()
        val names = mutableListOf<String>()
        (obj["data"] as? kotlinx.serialization.json.JsonArray)?.forEach { element ->
            (element as? kotlinx.serialization.json.JsonObject)?.let { entry ->
                (entry["id"] ?: entry["name"])?.let { names += it.toString().trim('"') }
            }
        }
        (obj["models"] as? kotlinx.serialization.json.JsonArray)?.forEach { element ->
            (element as? kotlinx.serialization.json.JsonObject)?.let { entry ->
                (entry["name"] ?: entry["model"] ?: entry["id"])?.let { names += it.toString().trim('"') }
            }
        }
        return names.distinct().filter { it.isNotBlank() }
    }

    /** Non-streaming completion. */
    suspend fun complete(config: AiRequestConfig, messages: List<ChatMessageDto>): String = withTimeout(config.timeoutMs.toLong()) {
        val endpoint = endpointFor(config.baseUrl)
        run {
            if (endpoint.flavor == GatewayFlavor.OPENAI_COMPATIBLE) {
                    val payload = json.encodeToString(
                        ChatCompletionRequest.serializer(),
                        ChatCompletionRequest(
                            model = config.model,
                            messages = messages,
                            stream = false,
                            temperature = config.temperature,
                            maxTokens = config.maxTokens
                        )
                    )
                    val request = Request.Builder()
                        .url(endpoint.chatUrl)
                        .post(payload.toRequestBody(JSON_MEDIA))
                        .apply { if (config.apiKey.isNotBlank()) header("Authorization", "Bearer ${config.apiKey}") }
                        .build()
                    execute(request, config).use { response ->
                        val body = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw httpError(response.code, body)
                        decodeCompletion(body)
                    }
                } else {
                    val payload = json.encodeToString(
                        NativeChatRequest.serializer(),
                        NativeChatRequest(
                            model = config.model,
                            prompt = messages.joinToString("\n\n") { "${it.role.uppercase()}: ${it.content}" },
                            stream = false
                        )
                    )
                    val request = Request.Builder()
                        .url(endpoint.chatUrl)
                        .post(payload.toRequestBody(JSON_MEDIA))
                        .apply { if (config.apiKey.isNotBlank()) header("Authorization", "Bearer ${config.apiKey}") }
                        .build()
                    execute(request, config).use { response ->
                        val body = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw httpError(response.code, body)
                        val native = runCatching { json.decodeFromString(NativeChatResponse.serializer(), body) }.getOrNull()
                        native?.response ?: decodeCompletion(body)
                    }
                }
            }
        }

    private fun decodeCompletion(body: String): String {
        val parsed = runCatching { json.decodeFromString(ChatCompletionResponse.serializer(), body) }.getOrNull()
        parsed?.choices?.firstOrNull()?.message?.content?.let { return it }
        parsed?.choices?.firstOrNull()?.delta?.content?.let { return it }
        // Fall back to any response/detail field so gateway variants still surface text.
        val obj = runCatching { json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject }.getOrNull()
        obj?.get("response")?.toString()?.trim('"')?.let { return it }
        throw AiException("Gateway returned an unexpected payload: ${body.take(300)}")
    }

    /** Streaming completion; emits SSE deltas or newline JSON from the native Ollama API. */
    fun stream(config: AiRequestConfig, messages: List<ChatMessageDto>): Flow<ChatStreamEvent> = callbackFlow {
        val endpoint = endpointFor(config.baseUrl)
        val client = clientFactory(config.timeoutMs).newBuilder()
            .readTimeout(config.timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .build()
        val isOpenAi = endpoint.flavor == GatewayFlavor.OPENAI_COMPATIBLE
        val payload = if (isOpenAi) {
            json.encodeToString(
                ChatCompletionRequest.serializer(),
                ChatCompletionRequest(config.model, messages, stream = true, temperature = config.temperature, maxTokens = config.maxTokens)
            )
        } else {
            json.encodeToString(
                NativeChatRequest.serializer(),
                NativeChatRequest(config.model, messages.joinToString("\n\n") { "${it.role.uppercase()}: ${it.content}" }, stream = true)
            )
        }
        val request = Request.Builder()
            .url(endpoint.chatUrl)
            .post(payload.toRequestBody(JSON_MEDIA))
            .apply { if (config.apiKey.isNotBlank()) header("Authorization", "Bearer ${config.apiKey}") }
            .header("Accept", if (isOpenAi) "text/event-stream" else "application/x-ndjson")
            .build()
        val call: Call = client.newCall(request)
        val accumulated = StringBuilder()
        val thread = Thread {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        trySend(ChatStreamEvent.Failure(httpError(response.code, body).message ?: "HTTP ${response.code}", response.code >= 500 || response.code == 429))
                        return@use
                    }
                    val source = response.body?.source() ?: run {
                        trySend(ChatStreamEvent.Failure("Empty response body", true))
                        return@use
                    }
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (line.isBlank()) continue
                        if (line.startsWith(":")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        val text = extractDelta(data, isOpenAi)
                        if (!text.isNullOrEmpty()) {
                            accumulated.append(text)
                            trySend(ChatStreamEvent.Token(text))
                        }
                    }
                    trySend(ChatStreamEvent.Done(accumulated.toString(), config.model))
                    close()
                }
            } catch (_: TimeoutCancellationException) {
                trySend(ChatStreamEvent.Failure("Request timed out after ${config.timeoutMs} ms", true))
                close()
            } catch (e: SocketTimeoutException) {
                trySend(ChatStreamEvent.Failure("Request timed out after ${config.timeoutMs} ms", true))
                close()
            } catch (e: UnknownHostException) {
                trySend(ChatStreamEvent.Failure("Host not reachable: ${e.message}", true))
                close()
            } catch (e: IOException) {
                trySend(ChatStreamEvent.Failure("Network error: ${e.message}", true))
                close()
            } catch (e: Exception) {
                trySend(ChatStreamEvent.Failure("Stream failed: ${e.message}", false))
                close()
            }
        }.apply { isDaemon = true; name = "forgelab-ai-stream"; start() }

        awaitClose {
            runCatching { call.cancel() }
            thread.interrupt()
        }
    }.flowOn(Dispatchers.IO)

    private fun extractDelta(data: String, isOpenAi: Boolean): String? {
        if (data.isBlank()) return null
        val element = runCatching { json.parseToJsonElement(data) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        if (isOpenAi) {
            val choices = element["choices"] as? kotlinx.serialization.json.JsonArray ?: return null
            val first = choices.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
            val delta = first["delta"] as? kotlinx.serialization.json.JsonObject
            val content = delta?.get("content")?.toString()?.trim('"')
            return content?.replace("\\n", "\n")?.replace("\\\"", "\"")
        }
        val response = element["response"]?.toString()?.trim('"') ?: return null
        return response.replace("\\n", "\n").replace("\\\"", "\"")
    }

    private suspend fun execute(request: Request, config: AiRequestConfig): Response {
        val client = clientFactory(config.timeoutMs)
        return try {
            client.newCall(request).execute()
        } catch (e: SocketTimeoutException) {
            throw AiException("Request timed out after ${config.timeoutMs} ms", retryable = true, cause = e)
        } catch (e: UnknownHostException) {
            throw AiException("Host not reachable: ${request.url.host}", retryable = true, cause = e)
        } catch (e: IOException) {
            throw AiException("Network error: ${e.message}", retryable = true, cause = e)
        }
    }

    private fun httpError(code: Int, body: String): AiException {
        val message = runCatching {
            val obj = json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
            val error = obj?.get("error")
            when (error) {
                is kotlinx.serialization.json.JsonObject -> error["message"]?.toString()?.trim('"')
                is kotlinx.serialization.json.JsonPrimitive -> error.toString().trim('"')
                else -> obj?.get("detail")?.toString()?.trim('"') ?: obj?.get("message")?.toString()?.trim('"')
            }
        }.getOrNull()
        val friendly = when (code) {
            401, 403 -> "Authentication failed (HTTP $code). Check the API key."
            404 -> "Endpoint not found (HTTP 404). Check the API base URL."
            429 -> "Rate limited by the gateway (HTTP 429)."
            in 500..599 -> "Gateway error (HTTP $code)."
            else -> "HTTP $code"
        }
        val detail = message?.takeIf { it.isNotBlank() }?.let { SecretRedactor.redact(it) }
        return AiException(if (detail != null) "$friendly: $detail" else friendly, statusCode = code, retryable = code >= 500 || code == 429)
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(timeoutMs: Int): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
