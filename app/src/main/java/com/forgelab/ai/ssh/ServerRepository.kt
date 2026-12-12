package com.forgelab.ai.ssh

import com.forgelab.ai.auth.AuditRepository
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.core.KeystoreCipher
import com.forgelab.ai.core.Permission
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.settings.SettingsStore
import kotlinx.coroutines.flow.Flow

class ServerRepository(
    private val db: AppDatabase,
    private val sessions: SessionManager,
    private val cipher: KeystoreCipher,
    private val settings: SettingsStore,
    private val audit: AuditRepository
) {

    fun observeServers(): Flow<List<ServerEntity>> = db.serverDao().observeAll()

    suspend fun all(): List<ServerEntity> = db.serverDao().all()

    suspend fun findById(id: Long): ServerEntity? = db.serverDao().findById(id)

    suspend fun activeServer(): ServerEntity? {
        val id = settings.current().activeServerId ?: return db.serverDao().all().firstOrNull()
        return db.serverDao().findById(id) ?: db.serverDao().all().firstOrNull()
    }

    suspend fun addServer(name: String, host: String, port: Int, username: String, password: String): Result<Long> = runCatching {
        sessions.authorizer.require(Permission.SYSTEM_SETTINGS)
        validateHost(host)
        if (port !in 1..65535) throw IllegalArgumentException("Port must be between 1 and 65535")
        if (username.isBlank()) throw IllegalArgumentException("SSH username is required")
        if (password.isEmpty()) throw IllegalArgumentException("SSH password is required")
        val id = db.serverDao().insert(
            ServerEntity(
                name = name.trim().ifEmpty { host },
                host = host.trim(),
                port = port,
                username = username.trim(),
                encryptedPassword = cipher.encrypt(password)
            )
        )
        if (settings.current().activeServerId == null) settings.update { it.copy(activeServerId = id) }
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "server.add", "${username.trim()}@${host.trim()}:$port")
        id
    }

    suspend fun updateServer(id: Long, name: String, host: String, port: Int, username: String, password: String?): Result<Unit> = runCatching {
        sessions.authorizer.require(Permission.SYSTEM_SETTINGS)
        val existing = db.serverDao().findById(id) ?: throw IllegalArgumentException("Server not found")
        validateHost(host)
        val updated = existing.copy(
            name = name.trim().ifEmpty { host.trim() },
            host = host.trim(),
            port = port,
            username = username.trim(),
            encryptedPassword = if (!password.isNullOrEmpty()) cipher.encrypt(password) else existing.encryptedPassword,
            updatedAt = System.currentTimeMillis()
        )
        db.serverDao().update(updated)
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "server.update", updated.host)
    }

    suspend fun deleteServer(id: Long): Result<Unit> = runCatching {
        sessions.authorizer.require(Permission.SYSTEM_SETTINGS)
        val existing = db.serverDao().findById(id) ?: throw IllegalArgumentException("Server not found")
        db.serverDao().delete(existing)
        if (settings.current().activeServerId == id) {
            val nextServerId = db.serverDao().all().firstOrNull()?.id
            settings.update { it.copy(activeServerId = nextServerId) }
        }
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "server.delete", existing.host)
    }

    suspend fun setActive(id: Long) {
        sessions.authorizer.require(Permission.MONITOR_READ)
        settings.update { it.copy(activeServerId = id) }
    }

    suspend fun setRestrictedRoots(roots: List<String>) {
        sessions.authorizer.require(Permission.SYSTEM_SETTINGS)
        settings.update { it.copy(restrictedRoots = roots.map { it.trim() }.filter { it.startsWith("/") }.distinct()) }
    }

    suspend fun pinHostKey(id: Long, fingerprint: String) {
        db.serverDao().pinHostKey(id, fingerprint)
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "server.host_key_pin", fingerprint)
    }

    private fun validateHost(host: String) {
        val clean = host.trim()
        if (clean.isEmpty()) throw IllegalArgumentException("Host is required")
        if (clean.contains(' ') || clean.contains('/') || clean.contains('\n')) throw IllegalArgumentException("Invalid host value")
        if (clean.length > 253) throw IllegalArgumentException("Host is too long")
    }
}
