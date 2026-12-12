package com.forgelab.ai.auth

import com.forgelab.ai.core.AuthorizationException
import com.forgelab.ai.core.PasswordHasher
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.Role
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.LoginEventEntity
import com.forgelab.ai.data.db.SessionEntity
import com.forgelab.ai.data.db.UserEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

object PasswordPolicy {
    const val MIN_LENGTH = 10
    fun validate(password: String): String? = when {
        password.length < MIN_LENGTH -> "Password must be at least $MIN_LENGTH characters"
        password.none { it.isLetter() } -> "Password must contain a letter"
        password.none { it.isDigit() } -> "Password must contain a digit"
        password.lowercase() in setOf("password123", "forgelab123", "administrator") -> "Password is too common"
        else -> null
    }
}

class AuthRepository(
    private val db: AppDatabase,
    private val sessions: SessionManager,
    private val audit: AuditRepository
) {

    private val sessionLifetimeMs = 30L * 24 * 60 * 60 * 1000

    suspend fun needsOwnerSetup(): Boolean = db.userDao().countRole(Role.OWNER) == 0

    suspend fun bootstrapOwner(username: String, displayName: String, password: String): Result<ActiveSession> =
        runCatching {
            if (db.userDao().countRole(Role.OWNER) > 0) throw IllegalStateException("An owner already exists")
            val cleanUsername = validateUsername(username)
            PasswordPolicy.validate(password)?.let { throw IllegalArgumentException(it) }
            val now = System.currentTimeMillis()
            val id = db.userDao().insert(
                UserEntity(
                    username = cleanUsername,
                    displayName = displayName.trim().ifEmpty { cleanUsername },
                    passwordHash = PasswordHasher.hash(password),
                    role = Role.OWNER,
                    createdAt = now,
                    createdBy = "bootstrap"
                )
            )
            val user = db.userDao().findById(id) ?: throw IllegalStateException("Owner creation failed")
            val session = createSession(user)
            audit.log(user.id, user.username, "owner.bootstrap", target = cleanUsername)
            db.loginEventDao().insert(
                LoginEventEntity(
                    usernameAttempted = cleanUsername,
                    userId = user.id,
                    success = true,
                    reason = "owner created",
                    device = sessions.deviceName()
                )
            )
            session
        }

    suspend fun login(username: String, password: String): Result<ActiveSession> = runCatching {
        val clean = username.trim()
        val user = db.userDao().findByUsername(clean)
        if (user == null) {
            db.loginEventDao().insert(
                LoginEventEntity(usernameAttempted = clean, userId = null, success = false, reason = "unknown user", device = sessions.deviceName())
            )
            throw IllegalArgumentException("Invalid username or password")
        }
        if (!user.active) {
            db.loginEventDao().insert(
                LoginEventEntity(
                    usernameAttempted = clean,
                    userId = user.id,
                    success = false,
                    reason = "account disabled",
                    device = sessions.deviceName()
                )
            )
            throw IllegalStateException("This account is disabled")
        }
        if (!PasswordHasher.verify(password, user.passwordHash)) {
            db.loginEventDao().insert(
                LoginEventEntity(
                    usernameAttempted = clean,
                    userId = user.id,
                    success = false,
                    reason = "wrong password",
                    device = sessions.deviceName()
                )
            )
            audit.log(user.id, user.username, "auth.login.failed", target = clean)
            throw IllegalArgumentException("Invalid username or password")
        }
        if (PasswordHasher.needsRehash(user.passwordHash)) {
            db.userDao().setPassword(user.id, PasswordHasher.hash(password), user.mustChangePassword)
        }
        db.userDao().markLogin(user.id, System.currentTimeMillis())
        db.loginEventDao().insert(
            LoginEventEntity(usernameAttempted = clean, userId = user.id, success = true, reason = null, device = sessions.deviceName())
        )
        audit.log(user.id, user.username, "auth.login", detail = "device ${sessions.deviceName()}")
        createSession(user)
    }

    suspend fun restoreSession(): Boolean {
        val token = sessions.storedToken() ?: return false
        val hash = PasswordHasher.sha256Hex(token)
        val row = db.sessionDao().findValid(hash, System.currentTimeMillis()) ?: run {
            sessions.clear(); return false
        }
        val user = db.userDao().findById(row.userId) ?: run { sessions.clear(); return false }
        if (!user.active) { sessions.clear(); return false }
        db.sessionDao().touch(row.id, System.currentTimeMillis())
        sessions.set(ActiveSession(user, row.id, token, row.deviceName))
        return true
    }

    suspend fun logout() {
        val current = sessions.current
        if (current != null) {
            db.sessionDao().revoke(current.sessionId)
            audit.log(current.user.id, current.user.username, "auth.logout", detail = current.deviceName)
        }
        sessions.clear()
    }

    suspend fun changeOwnPassword(currentPassword: String, newPassword: String): Result<Unit> = runCatching {
        val active = sessions.current ?: throw AuthorizationException("Not signed in")
        if (!PasswordHasher.verify(currentPassword, active.user.passwordHash)) {
            throw IllegalArgumentException("Current password is incorrect")
        }
        PasswordPolicy.validate(newPassword)?.let { throw IllegalArgumentException(it) }
        val hash = PasswordHasher.hash(newPassword)
        db.userDao().setPassword(active.user.id, hash, mustChange = false)
        db.sessionDao().revokeAll(active.user.id)
        val refreshed = db.userDao().findById(active.user.id) ?: throw IllegalStateException("User disappeared")
        val newSession = createSession(refreshed)
        audit.log(active.user.id, active.user.username, "auth.password.changed")
        sessions.set(newSession)
    }

    suspend fun verifyOwnerPassword(password: String): Boolean {
        val active = sessions.current ?: return false
        val ok = PasswordHasher.verify(password, active.user.passwordHash)
        audit.log(active.user.id, active.user.username, if (ok) "auth.reauth.ok" else "auth.reauth.failed")
        return ok
    }

    fun observeLoginHistory(limit: Int = 100): Flow<List<LoginEventEntity>> = db.loginEventDao().recent(limit)

    fun observeSessions(): Flow<List<SessionEntity>> {
        val userId = sessions.current?.user?.id ?: return db.sessionDao().observeForUser(-1)
        return db.sessionDao().observeForUser(userId)
    }

    suspend fun revokeSession(sessionId: String) {
        val active = sessions.current ?: return
        if (sessionId != active.sessionId) {
            db.sessionDao().revoke(sessionId)
            audit.log(active.user.id, active.user.username, "auth.session.revoked", target = sessionId)
        }
    }

    suspend fun resetPasswordFor(userId: Long, newPassword: String): Result<Unit> = runCatching {
        val actor = sessions.authorizer.require(Permission.USERS_MANAGE)
        PasswordPolicy.validate(newPassword)?.let { throw IllegalArgumentException(it) }
        val target = db.userDao().findById(userId) ?: throw IllegalArgumentException("User not found")
        if (target.role == Role.OWNER && target.id != sessions.current?.user?.id) {
            throw AuthorizationException("Owners manage their own password")
        }
        db.userDao().setPassword(target.id, PasswordHasher.hash(newPassword), mustChange = true)
        db.sessionDao().revokeAll(target.id)
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "user.password.reset", target.username, "by=${actor.name}")
        if (target.id == sessions.current?.user?.id) sessions.clear()
    }

    private suspend fun createSession(user: UserEntity): ActiveSession {
        val token = PasswordHasher.randomToken()
        val now = System.currentTimeMillis()
        val entity = SessionEntity(
            id = UUID.randomUUID().toString(),
            userId = user.id,
            tokenHash = PasswordHasher.sha256Hex(token),
            deviceName = sessions.deviceName(),
            createdAt = now,
            lastSeenAt = now,
            expiresAt = now + sessionLifetimeMs
        )
        db.sessionDao().insert(entity)
        db.sessionDao().purgeExpired(now)
        val active = ActiveSession(user, entity.id, token, entity.deviceName)
        sessions.set(active)
        return active
    }

    private fun validateUsername(username: String): String {
        val clean = username.trim()
        if (!clean.matches(Regex("^[A-Za-z0-9_.-]{3,32}$"))) {
            throw IllegalArgumentException("Username must be 3-32 characters: letters, digits, dot, dash, underscore")
        }
        return clean
    }
}
