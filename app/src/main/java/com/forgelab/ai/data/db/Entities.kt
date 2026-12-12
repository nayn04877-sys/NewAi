package com.forgelab.ai.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.forgelab.ai.core.RiskLevel
import com.forgelab.ai.core.Role

@Entity(tableName = "users", indices = [Index(value = ["username"], unique = true)])
data class UserEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val displayName: String,
    val passwordHash: String,
    val role: Role,
    val active: Boolean = true,
    val mustChangePassword: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val createdBy: String? = null,
    val lastLoginAt: Long? = null
)

@Entity(
    tableName = "sessions",
    indices = [Index("userId"), Index(value = ["tokenHash"], unique = true)],
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = ForeignKey.CASCADE)]
)
data class SessionEntity(
    @PrimaryKey val id: String,
    val userId: Long,
    val tokenHash: String,
    val deviceName: String,
    val createdAt: Long,
    val lastSeenAt: Long,
    val expiresAt: Long,
    val revoked: Boolean = false
)

@Entity(tableName = "login_events")
data class LoginEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val usernameAttempted: String,
    val userId: Long?,
    val success: Boolean,
    val reason: String?,
    val device: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val encryptedPassword: String,
    val hostKeyFingerprint: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "conversations", indices = [Index("userId")])
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long,
    val title: String,
    val model: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    indices = [Index("conversationId")],
    foreignKeys = [ForeignKey(ConversationEntity::class, ["id"], ["conversationId"], onDelete = ForeignKey.CASCADE)]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val content: String,
    val model: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "prompts", indices = [Index(value = ["userId", "model", "title"], unique = true)])
data class PromptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long,
    val model: String,
    val title: String,
    val content: String,
    val active: Boolean = false,
    val isDefault: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "command_history", indices = [Index("createdAt"), Index("userId")])
data class CommandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long?,
    val serverId: Long?,
    val command: String,
    val output: String,
    val exitCode: Int?,
    val risk: RiskLevel,
    val durationMs: Long,
    val approvedBy: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "audit_logs", indices = [Index("createdAt")])
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long?,
    val username: String?,
    val action: String,
    val target: String?,
    val detail: String?,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "secret_events", indices = [Index("createdAt")])
data class SecretEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Long,
    val path: String,
    val action: String,
    val detail: String?,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "backups", indices = [Index("createdAt")])
data class BackupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val remotePath: String,
    val kind: String,
    val sizeBytes: Long,
    val sha256: String?,
    val status: String,
    val note: String?,
    val createdAt: Long = System.currentTimeMillis()
)
