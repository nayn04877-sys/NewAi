package com.forgelab.ai.ai

import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.SecretRedactor
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.ConversationEntity
import com.forgelab.ai.data.db.MessageEntity
import com.forgelab.ai.data.db.PromptEntity
import com.forgelab.ai.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class ChatRepository(
    private val db: AppDatabase,
    private val sessions: SessionManager,
    private val settings: SettingsStore,
    private val client: AiClient
) {

    fun observeConversations(): Flow<List<ConversationEntity>> {
        val userId = sessions.current?.user?.id ?: -1
        return db.chatDao().observeConversations(userId)
    }

    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> = db.chatDao().observeMessages(conversationId)

    suspend fun createConversation(model: String, title: String = "New conversation"): Long {
        sessions.authorizer.require(Permission.AI_CHAT)
        val userId = sessions.current?.user?.id ?: throw IllegalStateException("Not signed in")
        return db.chatDao().insertConversation(ConversationEntity(userId = userId, title = title, model = model))
    }

    suspend fun deleteConversation(id: Long) {
        sessions.authorizer.require(Permission.AI_CHAT)
        db.chatDao().deleteMessages(id)
        db.chatDao().deleteConversation(id)
    }

    suspend fun renameConversation(id: Long, title: String) {
        sessions.authorizer.require(Permission.AI_CHAT)
        db.chatDao().rename(id, title.take(120))
    }

    suspend fun setModel(conversationId: Long, model: String) {
        sessions.authorizer.require(Permission.AI_CHAT)
        db.chatDao().setModel(conversationId, model)
    }

    suspend fun history(conversationId: Long): List<MessageEntity> =
        db.chatDao().observeMessages(conversationId).first()

    suspend fun config(): AiRequestConfig {
        val s = settings.current()
        return AiRequestConfig(
            baseUrl = effectiveBaseUrl(s.apiBaseUrl, s.tunnelEnabled, s.tunnelLocalPort),
            apiKey = s.apiKey,
            model = s.model,
            temperature = s.temperature,
            maxTokens = s.maxTokens,
            timeoutMs = s.timeoutMs
        )
    }

    suspend fun listModels(): Pair<GatewayFlavor, List<String>> = client.probe(config())

    suspend fun listModels(config: AiRequestConfig): Pair<GatewayFlavor, List<String>> =
        client.probe(config)

    suspend fun activeSystemPrompt(userId: Long, model: String): String? =
        db.promptDao().activeFor(userId, model)?.content?.takeIf { it.isNotBlank() }

    /**
     * Builds the outbound message list. Stored secrets are never attached; the
     * caller may pass redacted context explicitly.
     */
    suspend fun buildRequest(conversationId: Long, userMessage: String, model: String, extraContext: String? = null): List<ChatMessageDto> {
        val userId = sessions.current?.user?.id ?: throw IllegalStateException("Not signed in")
        val history = history(conversationId)
        val messages = mutableListOf<ChatMessageDto>()
        val system = activeSystemPrompt(userId, model)
            ?: PromptRepository.defaultPrompt(model)
        messages += ChatMessageDto("system", system)
        if (!extraContext.isNullOrBlank()) {
            messages += ChatMessageDto("system", "Authorized context (secrets redacted):\n${SecretRedactor.redact(extraContext).take(24_000)}")
        }
        history.filter { it.error == null }.takeLast(24).forEach { msg ->
            messages += ChatMessageDto(msg.role, msg.content)
        }
        messages += ChatMessageDto("user", userMessage)
        return messages
    }

    suspend fun saveUserMessage(conversationId: Long, content: String): Long {
        val id = db.chatDao().insertMessage(MessageEntity(conversationId = conversationId, role = "user", content = content))
        db.chatDao().touch(conversationId)
        return id
    }

    suspend fun saveAssistantMessage(conversationId: Long, content: String, model: String, error: String? = null): Long {
        val id = db.chatDao().insertMessage(
            MessageEntity(conversationId = conversationId, role = "assistant", content = content, model = model, error = error)
        )
        db.chatDao().touch(conversationId)
        val conversation = db.chatDao().observeConversations(sessions.current?.user?.id ?: -1).first().firstOrNull { it.id == conversationId }
        if (conversation != null && conversation.title == "New conversation") {
            val title = content.take(60).replace('\n', ' ').trim().ifEmpty { "Conversation" }
            db.chatDao().rename(conversationId, title)
        }
        return id
    }

    fun effectiveBaseUrl(baseUrl: String, tunnelEnabled: Boolean, tunnelLocalPort: Int): String {
        val trimmed = baseUrl.trim()
        return if (tunnelEnabled && !trimmed.contains("127.0.0.1") && !trimmed.contains("localhost")) {
            val path = trimmed.substringAfter("://", "").substringAfter('/', "")
            if (path.isBlank()) "http://127.0.0.1:$tunnelLocalPort" else "http://127.0.0.1:$tunnelLocalPort/$path"
        } else trimmed
    }
}

object PromptRepositoryDefaults {
    const val FORGELAB_DEFAULT = """You are ForgeLab AI, a senior Linux and application engineer embedded in an Android VPS administration app.

Rules:
- Be precise and concise. Explain the effect of every command you propose.
- Never invent command output. If you did not see output, say so.
- Never print credentials, tokens, private keys, .env values, or passwords. Use placeholder names instead.
- Prefer read-only inspection first (systemctl status, journalctl -n, df, free, ss).
- Before destructive changes, propose a backup command and wait for confirmation.
- State risk level (safe/elevated/destructive) for each proposed command.
- When asked about a project, ask for or use only the authorized file excerpts provided."""
}

class PromptRepository(
    private val db: AppDatabase,
    private val sessions: SessionManager
) {
    fun observe(userId: Long, model: String): Flow<List<PromptEntity>> = db.promptDao().observe(userId, model)

    suspend fun ensureDefault(userId: Long, model: String) {
        val existing = db.promptDao().observe(userId, model).first()
        if (existing.none { it.isDefault }) {
            db.promptDao().upsert(
                PromptEntity(
                    userId = userId,
                    model = model,
                    title = "ForgeLab default",
                    content = defaultPrompt(model),
                    active = existing.isEmpty(),
                    isDefault = true
                )
            )
        }
    }

    suspend fun save(prompt: PromptEntity): Result<Long> = runCatching {
        val userId = sessions.current?.user?.id ?: throw IllegalStateException("Not signed in")
        sessions.authorizer.require(Permission.PROMPTS_PERSONAL)
        if (prompt.content.length > 32_000) throw IllegalArgumentException("System prompt is too long (max 32000 characters)")
        val owned = prompt.copy(userId = userId)
        if (owned.active) db.promptDao().deactivateAll(userId, owned.model)
        db.promptDao().upsert(owned)
    }

    suspend fun activate(id: Long) = runCatching {
        val userId = sessions.current?.user?.id ?: throw IllegalStateException("Not signed in")
        val prompt = db.promptDao().findById(id) ?: throw IllegalArgumentException("Prompt not found")
        if (prompt.userId != userId) throw SecurityException("Prompt belongs to another user")
        db.promptDao().deactivateAll(userId, prompt.model)
        db.promptDao().upsert(prompt.copy(active = true))
    }

    suspend fun delete(id: Long) = runCatching {
        val userId = sessions.current?.user?.id ?: throw IllegalStateException("Not signed in")
        val prompt = db.promptDao().findById(id) ?: return@runCatching
        if (prompt.userId != userId) throw SecurityException("Prompt belongs to another user")
        if (prompt.isDefault) throw IllegalArgumentException("The default prompt cannot be deleted")
        db.promptDao().delete(id)
    }

    suspend fun resetDefault(userId: Long, model: String) {
        val prompts = db.promptDao().observe(userId, model).first()
        val existingDefault = prompts.firstOrNull { it.isDefault }
        val reset = (existingDefault ?: PromptEntity(userId = userId, model = model, title = "ForgeLab default", content = "", isDefault = true))
            .copy(content = defaultPrompt(model), active = true)
        db.promptDao().deactivateAll(userId, model)
        db.promptDao().upsert(reset)
    }

    companion object {
        fun defaultPrompt(model: String): String =
            PromptRepositoryDefaults.FORGELAB_DEFAULT + "\n\nActive model: $model"
    }
}
