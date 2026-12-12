package com.forgelab.ai.backup

import com.forgelab.ai.auth.AuditRepository
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.core.PathGuard
import com.forgelab.ai.core.Permission
import com.forgelab.ai.core.ShellQuote
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.data.db.BackupEntity
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.ssh.SshManager
import com.forgelab.ai.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupResult(val entity: BackupEntity, val verified: Boolean, val verificationDetail: String)

class BackupRepository(
    private val ssh: SshManager,
    private val sessions: SessionManager,
    private val settings: SettingsStore,
    private val db: AppDatabase,
    private val audit: AuditRepository
) {

    fun observeBackups(): Flow<List<BackupEntity>> = db.backupDao().observeAll()

    private fun timestamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    suspend fun createBackup(
        server: ServerEntity,
        sourcePath: String,
        kind: String = "project",
        note: String? = null
    ): BackupResult {
        sessions.authorizer.require(Permission.BACKUP_CREATE)
        val source = PathGuard.requireWithin(sourcePath, listOf("/"))
        val settingsValue = settings.current()
        val baseDir = PathGuard.requireWithin(settingsValue.backupDirectory, listOf("/"))
        val name = "${source.trimEnd('/').substringAfterLast('/').ifEmpty { "root" }}-${timestamp()}.tar.gz"
        val remotePath = "$baseDir/$name"
        val parent = source.substringBeforeLast('/', "/")
        val leaf = source.substringAfterLast('/').ifEmpty { "." }

        val entityId = db.backupDao().insert(
            BackupEntity(
                name = name,
                remotePath = remotePath,
                kind = kind,
                sizeBytes = 0,
                sha256 = null,
                status = "running",
                note = note
            )
        )
        val command = "mkdir -p ${ShellQuote.quote(baseDir)} && cd ${ShellQuote.quote(parent)} && " +
            "tar -czf ${ShellQuote.quote(remotePath)} ${ShellQuote.quote(leaf)} && echo ARCHIVE_OK"
        val result = ssh.exec(server, command, 600)
        val ok = result.exitCode == 0 && result.combined.contains("ARCHIVE_OK")
        val verify = if (ok) verifyArchive(server, remotePath) else Verification(false, result.combined.take(300))
        val size = if (ok) ssh.exec(server, "stat -c %s ${ShellQuote.quote(remotePath)}").combined.trim().toLongOrNull() ?: 0L else 0L
        val entity = BackupEntity(
            id = entityId,
            name = name,
            remotePath = remotePath,
            kind = kind,
            sizeBytes = size,
            sha256 = verify.sha256,
            status = if (ok && verify.ok) "verified" else "failed",
            note = note
        )
        db.backupDao().update(entity)
        audit.log(
            sessions.current?.user?.id, sessions.current?.user?.username,
            "backup.create", remotePath,
            "kind=$kind size=$size verified=${verify.ok}"
        )
        return BackupResult(entity, verify.ok, verify.detail)
    }

    data class Verification(val ok: Boolean, val detail: String, val sha256: String? = null, val entryCount: Int = 0)

    suspend fun verifyArchive(server: ServerEntity, remotePath: String): Verification {
        val safe = PathGuard.requireWithin(remotePath, listOf("/"))
        val test = ssh.exec(server, "tar -tzf ${ShellQuote.quote(safe)} > /dev/null 2>&1 && echo TAR_OK", 300)
        val listing = ssh.exec(server, "tar -tzf ${ShellQuote.quote(safe)} 2>/dev/null | wc -l", 120)
        val sha = ssh.exec(server, "sha256sum ${ShellQuote.quote(safe)} 2>/dev/null | cut -d' ' -f1").combined.trim()
        val entries = listing.combined.trim().toIntOrNull() ?: 0
        if (!test.combined.contains("TAR_OK") || entries == 0) {
            return Verification(false, "Archive integrity check failed", sha.takeIf { it.length == 64 }, entries)
        }
        return Verification(true, "$entries entries, sha256 ${sha.take(12)}…", sha.takeIf { it.length == 64 }, entries)
    }

    /** Restores after re-verifying the archive and creating a safety backup of current state. */
    suspend fun restore(
        server: ServerEntity,
        backupId: Long,
        targetDir: String,
        ownerConfirmation: String
    ): Result<Verification> = runCatching {
        sessions.authorizer.require(Permission.BACKUP_RESTORE)
        if (ownerConfirmation != "RESTORE") throw IllegalArgumentException("Type RESTORE to confirm")
        val backup = db.backupDao().findById(backupId) ?: throw IllegalArgumentException("Backup not found")
        val target = PathGuard.requireWithin(targetDir, listOf("/"))
        val verify = verifyArchive(server, backup.remotePath)
        if (!verify.ok) throw IllegalStateException("Refusing to restore an archive that fails its integrity check")

        val listing = ssh.exec(server, "tar -tzf ${ShellQuote.quote(backup.remotePath)} 2>/dev/null", 120)
        val entries = listing.combined.lineSequence().filter { it.isNotBlank() }.toList()
        val unsafe = PathGuard.validateArchiveListing(entries, target)
        if (unsafe.isNotEmpty()) throw SecurityException("Archive contains unsafe paths: ${unsafe.take(3).joinToString()}")

        val safety = createBackup(server, target, kind = "pre-restore", note = "automatic safety backup before restore")
        if (safety.entity.status != "verified") throw IllegalStateException("Safety backup failed; restore aborted")

        val result = ssh.exec(
            server,
            "mkdir -p ${ShellQuote.quote(target)} && tar -xzf ${ShellQuote.quote(backup.remotePath)} -C ${ShellQuote.quote(target)} && echo RESTORE_OK",
            600
        )
        val ok = result.exitCode == 0 && result.combined.contains("RESTORE_OK")
        audit.log(
            sessions.current?.user?.id, sessions.current?.user?.username,
            "backup.restore", backup.remotePath,
            "target=$target safety=${safety.entity.remotePath} ok=$ok"
        )
        if (!ok) throw IllegalStateException("Restore failed: ${result.combined.take(300)}")
        Verification(true, "Restored ${entries.size} entries into $target. Safety backup: ${safety.entity.name}", verify.sha256, entries.size)
    }

    suspend fun download(server: ServerEntity, backupId: Long): ByteArray {
        sessions.authorizer.require(Permission.BACKUP_DOWNLOAD)
        val backup = db.backupDao().findById(backupId) ?: throw IllegalArgumentException("Backup not found")
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "backup.download", backup.remotePath)
        return ssh.download(server, backup.remotePath)
    }

    suspend fun databaseBackup(server: ServerEntity, databaseUrlHint: String, outputPath: String): BackupResult {
        sessions.authorizer.require(Permission.BACKUP_CREATE)
        val safeOut = PathGuard.requireWithin(outputPath, listOf("/"))
        val command = "mkdir -p ${ShellQuote.quote(safeOut.substringBeforeLast('/', "/"))} && " +
            "if command -v pg_dump >/dev/null 2>&1 && [ -n \\\"\\\$DATABASE_URL\\\" ]; then " +
            "pg_dump \\\"\\\$DATABASE_URL\\\" -f ${ShellQuote.quote(safeOut)}.sql; " +
            "elif command -v sqlite3 >/dev/null 2>&1; then sqlite3 ${ShellQuote.quote(databaseUrlHint)} \\\".backup '${safeOut}.sqlite'\\\"; " +
            "else echo 'NO_DB_TOOL'; fi; echo DB_DONE"
        val result = ssh.exec(server, command, 600)
        val verified = result.combined.contains("DB_DONE") && !result.combined.contains("NO_DB_TOOL")
        val id = db.backupDao().insert(
            BackupEntity(
                name = safeOut.substringAfterLast('/') + ".db",
                remotePath = safeOut,
                kind = "database",
                sizeBytes = 0,
                sha256 = null,
                status = if (verified) "unverified" else "failed",
                note = result.combined.take(300)
            )
        )
        audit.log(sessions.current?.user?.id, sessions.current?.user?.username, "backup.database", safeOut, "ok=$verified")
        return BackupResult(db.backupDao().findById(id)!!, verified, result.combined.take(400))
    }
}
