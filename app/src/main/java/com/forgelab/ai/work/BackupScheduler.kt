package com.forgelab.ai.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.forgelab.ai.ForgeLabApp
import java.util.concurrent.TimeUnit

/**
 * Daily verified project backup, best effort: Android batches periodic work and the
 * phone must be awake and online, so this is not a guaranteed deadline.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = (applicationContext as ForgeLabApp).graph
        val server = graph.servers.activeServer() ?: return Result.success()
        val settings = graph.settings.current()
        if (!settings.scheduledBackupEnabled) return Result.success()
        val target = settings.backupDirectory.trimEnd('/') + "/scheduled"
        return runCatching {
            graph.backups.createBackup(server, target, kind = "scheduled", note = "periodic worker")
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

object BackupScheduler {
    private const val WORK_NAME = "forgelab-scheduled-backup"

    suspend fun schedule(graph: com.forgelab.ai.core.AppGraph, enabled: Boolean) {
        val manager = WorkManager.getInstance(graph.appContext())
        if (!enabled) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val hours = graph.settings.current().backupIntervalHours.coerceIn(6, 168).toLong()
        val request = PeriodicWorkRequestBuilder<BackupWorker>(hours, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
