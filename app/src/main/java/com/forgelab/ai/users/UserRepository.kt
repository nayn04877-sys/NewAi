package com.forgelab.ai.users

import com.forgelab.ai.auth.AuditRepository
import com.forgelab.ai.auth.PasswordPolicy
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.core.AuthorizationException
import com.forgelab.ai.core.PasswordHasher
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.Role
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.UserEntity
import kotlinx.coroutines.flow.Flow

class UserRepository(
    private val db: AppDatabase,
    private val sessions: SessionManager,
    private val audit: AuditRepository
) {

    fun observeUsers(): Flow<List<UserEntity>> = db.userDao().observeAll()

    suspend fun createUser(username: String, displayName: String, password: String, role: Role): Result<Long> = runCatching {
        sessions.authorizer.require(Permission.USERS_MANAGE)
        val clean = username.trim()
        if (!clean.matches(Regex("^[A-Za-z0-9_.-]{3,32}$"))) throw IllegalArgumentException("Invalid username format")
        PasswordPolicy.validate(password)?.let { throw IllegalArgumentException(it) }
        if (db.userDao().findByUsername(clean) != null) throw IllegalArgumentException("Username already exists")
        val id = db.userDao().insert(
            UserEntity(
                username = clean,
                displayName = displayName.trim().ifEmpty { clean },
                passwordHash = PasswordHasher.hash(password),
                role = role,
                createdBy = sessions.current?.user?.username
            )
        )
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "user.create", clean, "role=${role.name}")
        id
    }

    suspend fun setRole(userId: Long, role: Role): Result<Unit> = runCatching {
        sessions.authorizer.require(Permission.USERS_MANAGE)
        val target = db.userDao().findById(userId) ?: throw IllegalArgumentException("User not found")
        val actorId = sessions.current?.user?.id
        if (target.id == actorId && role != Role.OWNER) throw AuthorizationException("You cannot demote your own owner account")
        if (target.role == Role.OWNER && role != Role.OWNER && db.userDao().countRole(Role.OWNER) <= 1) {
            throw AuthorizationException("At least one owner must remain")
        }
        db.userDao().setRole(userId, role)
        audit.log(actorId, sessions.current?.user?.username, "user.role", target.username, role.name)
    }

    suspend fun setActive(userId: Long, active: Boolean): Result<Unit> = runCatching {
        sessions.authorizer.require(Permission.USERS_MANAGE)
        val target = db.userDao().findById(userId) ?: throw IllegalArgumentException("User not found")
        if (target.id == sessions.current?.user?.id && !active) throw AuthorizationException("You cannot disable your own account")
        if (!active && target.role == Role.OWNER && db.userDao().countRole(Role.OWNER) <= 1) {
            throw AuthorizationException("At least one active owner must remain")
        }
        db.userDao().setActive(userId, active)
        if (!active) db.sessionDao().revokeAll(userId)
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, if (active) "user.enable" else "user.disable", target.username)
    }
}
