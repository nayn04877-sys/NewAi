package com.forgelab.ai.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(user: UserEntity): Long

    @Update
    suspend fun update(user: UserEntity)

    @Query("SELECT * FROM users WHERE username = :username COLLATE NOCASE LIMIT 1")
    suspend fun findByUsername(username: String): UserEntity?

    @Query("SELECT * FROM users WHERE id = :id")
    suspend fun findById(id: Long): UserEntity?

    @Query("SELECT * FROM users ORDER BY role ASC, username ASC")
    fun observeAll(): Flow<List<UserEntity>>

    @Query("SELECT COUNT(*) FROM users")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM users WHERE role = :role")
    suspend fun countRole(role: com.forgelab.ai.core.Role): Int

    @Query("UPDATE users SET active = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    @Query("UPDATE users SET passwordHash = :hash, mustChangePassword = :mustChange WHERE id = :id")
    suspend fun setPassword(id: Long, hash: String, mustChange: Boolean)

    @Query("UPDATE users SET role = :role WHERE id = :id")
    suspend fun setRole(id: Long, role: com.forgelab.ai.core.Role)

    @Query("UPDATE users SET lastLoginAt = :at WHERE id = :id")
    suspend fun markLogin(id: Long, at: Long)

    @Delete
    suspend fun delete(user: UserEntity)
}

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SessionEntity)

    @Query("SELECT * FROM sessions WHERE tokenHash = :tokenHash AND revoked = 0 AND expiresAt > :now LIMIT 1")
    suspend fun findValid(tokenHash: String, now: Long): SessionEntity?

    @Query("UPDATE sessions SET lastSeenAt = :at WHERE id = :id")
    suspend fun touch(id: String, at: Long)

    @Query("UPDATE sessions SET revoked = 1 WHERE id = :id")
    suspend fun revoke(id: String)

    @Query("UPDATE sessions SET revoked = 1 WHERE userId = :userId")
    suspend fun revokeAll(userId: Long)

    @Query("SELECT * FROM sessions WHERE userId = :userId ORDER BY lastSeenAt DESC")
    fun observeForUser(userId: Long): Flow<List<SessionEntity>>

    @Query("DELETE FROM sessions WHERE expiresAt < :now")
    suspend fun purgeExpired(now: Long)
}

@Dao
interface LoginEventDao {
    @Insert
    suspend fun insert(event: LoginEventEntity)

    @Query("SELECT * FROM login_events ORDER BY createdAt DESC LIMIT :limit")
    fun recent(limit: Int = 100): Flow<List<LoginEventEntity>>
}

@Dao
interface ServerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(server: ServerEntity): Long

    @Update
    suspend fun update(server: ServerEntity)

    @Query("SELECT * FROM servers ORDER BY id ASC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers ORDER BY id ASC")
    suspend fun all(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun findById(id: Long): ServerEntity?

    @Query("UPDATE servers SET hostKeyFingerprint = :fingerprint, updatedAt = :now WHERE id = :id")
    suspend fun pinHostKey(id: Long, fingerprint: String, now: Long = System.currentTimeMillis())

    @Delete
    suspend fun delete(server: ServerEntity)
}

@Dao
interface ChatDao {
    @Insert
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Query("SELECT * FROM conversations WHERE userId = :userId ORDER BY updatedAt DESC")
    fun observeConversations(userId: Long): Flow<List<ConversationEntity>>

    @Query("UPDATE conversations SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, title: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE conversations SET model = :model, updatedAt = :now WHERE id = :id")
    suspend fun setModel(id: Long, model: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE conversations SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY id ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteMessages(conversationId: Long)
}

@Dao
interface PromptDao {
    @Query("SELECT * FROM prompts WHERE userId = :userId AND model = :model ORDER BY isDefault DESC, title ASC")
    fun observe(userId: Long, model: String): Flow<List<PromptEntity>>

    @Query("SELECT * FROM prompts WHERE userId = :userId AND model = :model AND active = 1 LIMIT 1")
    suspend fun activeFor(userId: Long, model: String): PromptEntity?

    @Query("SELECT * FROM prompts WHERE id = :id")
    suspend fun findById(id: Long): PromptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(prompt: PromptEntity): Long

    @Query("UPDATE prompts SET active = 0 WHERE userId = :userId AND model = :model")
    suspend fun deactivateAll(userId: Long, model: String)

    @Query("DELETE FROM prompts WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface CommandDao {
    @Insert
    suspend fun insert(command: CommandEntity): Long

    @Query("SELECT * FROM command_history ORDER BY createdAt DESC LIMIT :limit")
    fun recent(limit: Int = 200): Flow<List<CommandEntity>>

    @Query("SELECT * FROM command_history ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recentOnce(limit: Int = 50): List<CommandEntity>
}

@Dao
interface AuditDao {
    @Insert
    suspend fun insert(audit: AuditEntity)

    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC LIMIT :limit")
    fun recent(limit: Int = 200): Flow<List<AuditEntity>>
}

@Dao
interface SecretEventDao {
    @Insert
    suspend fun insert(event: SecretEventEntity)

    @Query("SELECT * FROM secret_events ORDER BY createdAt DESC LIMIT :limit")
    fun recent(limit: Int = 200): Flow<List<SecretEventEntity>>

    @Query("SELECT * FROM secret_events WHERE path = :path ORDER BY createdAt DESC LIMIT :limit")
    fun forPath(path: String, limit: Int = 50): Flow<List<SecretEventEntity>>
}

@Dao
interface BackupDao {
    @Insert
    suspend fun insert(backup: BackupEntity): Long

    @Update
    suspend fun update(backup: BackupEntity)

    @Query("SELECT * FROM backups ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BackupEntity>>

    @Query("SELECT * FROM backups WHERE id = :id")
    suspend fun findById(id: Long): BackupEntity?
}
