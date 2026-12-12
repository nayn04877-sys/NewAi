package com.forgelab.ai.auth

import com.forgelab.ai.core.SecretRedactor
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.AuditEntity
import kotlinx.coroutines.flow.Flow

class AuditRepository(private val db: AppDatabase) {

    fun recent(): Flow<List<AuditEntity>> = db.auditDao().recent()

    suspend fun log(
        userId: Long?,
        username: String?,
        action: String,
        target: String? = null,
        detail: String? = null
    ) {
        db.auditDao().insert(
            AuditEntity(
                userId = userId,
                username = username,
                action = action,
                target = target,
                detail = detail?.let { SecretRedactor.redact(it) }
            )
        )
    }
}
