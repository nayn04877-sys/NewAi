package com.forgelab.ai.ssh

import com.forgelab.ai.auth.AuditRepository
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.backup.BackupRepository
import com.forgelab.ai.core.CommandAssessment
import com.forgelab.ai.core.CommandDecision
import com.forgelab.ai.core.CommandPolicy
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.SecretRedactor
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.CommandEntity
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.files.FileRepository
import kotlinx.coroutines.flow.Flow

sealed class ExecutionOutcome {
    data class Pending(val assessment: CommandAssessment, val confirmationPhrase: String) : ExecutionOutcome()
    data class Executed(val assessment: CommandAssessment, val result: ExecResult, val backupPath: String?) : ExecutionOutcome()
    data class Rejected(val assessment: CommandAssessment) : ExecutionOutcome()
}

/**
 * The only path that runs commands on behalf of the AI. Role, risk, confirmation,
 * backup-before-change and audit logging are all enforced here.
 */
class CommandExecutor(
    private val ssh: SshManager,
    private val sessions: SessionManager,
    private val db: AppDatabase,
    private val audit: AuditRepository,
    private val backups: BackupRepository,
    private val files: FileRepository
) {

    fun recentHistory(): Flow<List<CommandEntity>> = db.commandDao().recent()

    fun confirmationPhrase(assessment: CommandAssessment): String = "CONFIRM"

    fun assess(command: String): CommandAssessment {
        val role = sessions.current?.role ?: throw SecurityException("Not signed in")
        val permission = if (role == com.forgelab.ai.core.Role.OWNER) Permission.SSH_EXEC_FULL else Permission.SSH_EXEC_RESTRICTED
        sessions.authorizer.require(permission)
        return CommandPolicy.assess(command, role)
    }

    suspend fun execute(
        server: ServerEntity,
        command: String,
        confirmation: String? = null,
        backupPath: String? = null,
        backupReason: String = "AI command"
    ): ExecutionOutcome {
        val assessment = assess(command)
        if (!assessment.isExecutable) return ExecutionOutcome.Rejected(assessment)
        if (assessment.decision == CommandDecision.REQUIRE_CONFIRMATION) {
            if (confirmation != confirmationPhrase(assessment)) {
                return ExecutionOutcome.Pending(assessment, confirmationPhrase(assessment))
            }
        }

        var performedBackup: String? = null
        if (assessment.requiresBackup && !backupPath.isNullOrBlank()) {
            val backup = backups.createBackup(server, backupPath, kind = "pre-command", note = backupReason)
            if (backup.entity.status != "verified") {
                throw IllegalStateException("Backup failed before command execution; aborted for safety")
            }
            performedBackup = backup.entity.remotePath
        }

        val result = ssh.exec(server, assessment.command, assessment.timeoutSeconds)
        val redactedOutput = SecretRedactor.redact(result.combined).take(32_000)
        db.commandDao().insert(
            CommandEntity(
                userId = sessions.current?.user?.id,
                serverId = server.id,
                command = SecretRedactor.redact(assessment.command),
                output = redactedOutput,
                exitCode = result.exitCode,
                risk = assessment.risk,
                durationMs = result.durationMs,
                approvedBy = sessions.current?.user?.username.takeIf { assessment.decision == CommandDecision.REQUIRE_CONFIRMATION }
            )
        )
        audit.log(
            sessions.current?.user?.id, sessions.current?.user?.username,
            "ssh.exec", assessment.command.take(200),
            "risk=${assessment.risk.name} exit=${result.exitCode} backup=$performedBackup"
        )
        return ExecutionOutcome.Executed(assessment, result, performedBackup)
    }

    /** Interactive terminal input bypasses the AI path but still requires SSH permission. */
    suspend fun authorizeTerminal(): ServerEntity? {
        sessions.authorizer.require(Permission.SSH_CONNECT)
        return null
    }
}
