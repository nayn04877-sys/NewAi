package com.forgelab.ai.core

import android.content.Context
import com.forgelab.ai.ai.AiClient
import com.forgelab.ai.ai.ChatRepository
import com.forgelab.ai.ai.PromptRepository
import com.forgelab.ai.auth.AuditRepository
import com.forgelab.ai.auth.AuthRepository
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.backup.BackupRepository
import com.forgelab.ai.data.db.AppDatabase
import com.forgelab.ai.files.FileRepository
import com.forgelab.ai.monitoring.MonitoringRepository
import com.forgelab.ai.secrets.SecretRepository
import com.forgelab.ai.settings.SettingsStore
import com.forgelab.ai.ssh.CommandExecutor
import com.forgelab.ai.ssh.ServerRepository
import com.forgelab.ai.ssh.SshManager
import com.forgelab.ai.users.UserRepository
import java.io.File

/**
 * Manual dependency graph. Single instance per process; all stores share one
 * Room database and one keystore cipher so sessions and credentials stay consistent.
 */
class AppGraph(context: Context) {

    private val app = context.applicationContext
    val cipher = KeystoreCipher()
    val db: AppDatabase = AppDatabase.build(app)
    val settings = SettingsStore(app, cipher)
    val sessions = SessionManager(app, cipher)
    val audit = AuditRepository(db)
    val auth = AuthRepository(db, sessions, audit)
    val users = UserRepository(db, sessions, audit)
    val ssh = SshManager(cipher)
    val servers = ServerRepository(db, sessions, cipher, settings, audit)
    val aiClient = AiClient()
    val chat = ChatRepository(db, sessions, settings, aiClient)
    val prompts = PromptRepository(db, sessions)
    val monitoring = MonitoringRepository(ssh, sessions)
    val files = FileRepository(ssh, sessions, settings, audit)
    val secrets = SecretRepository(ssh, files, sessions, auth, db)
    val backups = BackupRepository(ssh, sessions, settings, db, audit)
    val executor = CommandExecutor(ssh, sessions, db, audit, backups, files)

    fun ensureStorage() {
        listOf("exports", "tmp").forEach { name ->
            File(app.filesDir, name).mkdirs()
        }
    }

    fun exportDir(): File = File(app.filesDir, "exports").apply { mkdirs() }

    fun appContext(): Context = app
}
