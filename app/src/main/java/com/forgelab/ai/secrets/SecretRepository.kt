package com.forgelab.ai.secrets

import com.forgelab.ai.auth.AuthRepository
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.core.DetectedSecret
import com.forgelab.ai.core.DotEnv
import com.forgelab.ai.core.PathGuard
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.Role
import com.forgelab.ai.core.SecretRedactor
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.SecretEventEntity
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.files.FileRepository
import com.forgelab.ai.ssh.SshManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class MaskedEnvFile(
    val path: String,
    val lineCount: Int,
    val detected: List<DetectedSecret>,
    val maskedPreview: String
)

/**
 * Owner-only secret access. Revealing requires a fresh password re-authentication and
 * is time-boxed; every action is written to the audit trail.
 */
class SecretRepository(
    private val ssh: SshManager,
    private val files: FileRepository,
    private val sessions: SessionManager,
    private val auth: AuthRepository,
    private val db: AppDatabase
) {

    private val revealed = MutableStateFlow<Pair<String, Long>?>(null) // path to expiry
    val revealState: StateFlow<Pair<String, Long>?> = revealed

    private fun requireOwner() {
        val role = sessions.current?.role ?: throw SecurityException("Not signed in")
        if (role != Role.OWNER) throw SecurityException("Secret Manager is Owner-only")
    }

    fun history(path: String): Flow<List<SecretEventEntity>> = db.secretEventDao().forPath(path)

    fun recentEvents(): Flow<List<SecretEventEntity>> = db.secretEventDao().recent()

    private suspend fun log(action: String, path: String, detail: String? = null) {
        val userId = sessions.current?.user?.id ?: return
        db.secretEventDao().insert(
            SecretEventEntity(
                userId = userId,
                path = path,
                action = action,
                detail = detail?.let { SecretRedactor.redact(it) }
            )
        )
    }

    suspend fun scan(server: ServerEntity, directory: String): List<MaskedEnvFile> {
        requireOwner()
        sessions.authorizer.require(Permission.SECRETS_VIEW_MASKED)
        val safeDir = PathGuard.requireWithin(directory, listOf("/"))
        val search = "find " + com.forgelab.ai.core.ShellQuote.quote(safeDir) +
            " -maxdepth 3 \\( -name '.env' -o -name '.env.*' -o -name '*.pem' -o -name '*.key' " +
            "-o -name 'id_rsa' -o -name '*.secret' -o -name '*credential*' \\) -type f 2>/dev/null | head -n 40"
        val listing = ssh.exec(server, search, 60)
        val paths = listing.combined.lineSequence().filter { it.startsWith("/") && it.isNotBlank() }.toList()
        return paths.mapNotNull { path ->
            runCatching {
                val text = ssh.readText(server, path)
                MaskedEnvFile(
                    path = path,
                    lineCount = text.lineSequence().count(),
                    detected = DotEnv.secrets(text),
                    maskedPreview = DotEnv.masked(text).take(8_000)
                )
            }.getOrNull()
        }
    }

    /** Full reveal after re-authentication; returns raw text and starts the grace window. */
    suspend fun reveal(server: ServerEntity, path: String, ownerPassword: String, graceSeconds: Int): Result<String> = runCatching {
        requireOwner()
        sessions.authorizer.require(Permission.SECRETS_REVEAL)
        if (!auth.verifyOwnerPassword(ownerPassword)) throw SecurityException("Re-authentication failed")
        val safe = PathGuard.requireWithin(path, listOf("/"))
        val text = ssh.readText(server, safe)
        revealed.value = safe to (System.currentTimeMillis() + graceSeconds * 1000L)
        log("reveal", safe, "grace=${graceSeconds}s")
        text
    }

    fun hide() {
        revealed.value = null
    }

    /** Saves an edited .env preserving unrelated lines and file permissions. */
    suspend fun save(server: ServerEntity, path: String, newText: String, ownerPassword: String): Result<Unit> = runCatching {
        requireOwner()
        sessions.authorizer.require(Permission.SECRETS_EDIT)
        if (!auth.verifyOwnerPassword(ownerPassword)) throw SecurityException("Re-authentication failed")
        val safe = PathGuard.requireWithin(path, listOf("/"))
        val before = runCatching { ssh.readText(server, safe) }.getOrDefault("")
        val beforeValues = DotEnv.secretValues(before)
        val afterValues = DotEnv.secretValues(newText)
        ssh.writeText(server, safe, newText, makeBackup = true)
        val changed = (afterValues - beforeValues.toSet()).size
        log("save", safe, "$changed secret value(s) changed")
        revealed.value = null
    }

    /** Rotates a single key without touching the rest of the file. */
    suspend fun setKey(server: ServerEntity, path: String, key: String, value: String, ownerPassword: String): Result<Unit> = runCatching {
        requireOwner()
        sessions.authorizer.require(Permission.SECRETS_EDIT)
        if (!auth.verifyOwnerPassword(ownerPassword)) throw SecurityException("Re-authentication failed")
        val safe = PathGuard.requireWithin(path, listOf("/"))
        val current = ssh.readText(server, safe)
        val updated = DotEnv.setValue(current, key, value)
        ssh.writeText(server, safe, updated, makeBackup = true)
        log("update-key", safe, key)
        revealed.value = null
    }

    fun mask(text: String): String = SecretRedactor.redact(text)
}
