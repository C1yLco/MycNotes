package com.philkes.notallyx.utils.backup.remote

import android.content.Context
import android.content.ContextWrapper
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.backup.createVerifiedRemoteArchive
import com.philkes.notallyx.utils.backup.isBackupPasswordSet
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object RemoteBackupWork {
    const val PERIODIC = "remote-backup-periodic"
    const val MANUAL = "remote-backup-manual"
    private val scheduling = Mutex()
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    suspend fun save(context: Context, config: RemoteBackupConfig) = withContext(Dispatchers.IO) {
        scheduling.withLock {
            if (config.enabled) {
                val app = context.applicationContext as ContextWrapper
                val password = NotallyXPreferences.getInstance(app).backupPassword.getFreshValue()
                require(isBackupPasswordSet(password))
            }
            RemoteBackupSettings.save(context, config)
            updateSchedule(context, config.enabled)
        }
    }

    suspend fun reconcile(context: Context) = withContext(Dispatchers.IO) {
        scheduling.withLock {
            val config = RemoteBackupSettings.load(context) ?: return@withLock
            updateSchedule(context, config.enabled)
        }
    }

    private fun updateSchedule(context: Context, enabled: Boolean) {
        val worker = WorkManager.getInstance(context)
        if (enabled) {
            worker.enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RemoteBackupWorker>(1, TimeUnit.DAYS)
                    .setInitialDelay(1, TimeUnit.DAYS)
                    .setConstraints(network)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build(),
            )
        } else {
            worker.cancelUniqueWork(PERIODIC)
            worker.cancelUniqueWork(MANUAL)
        }
    }

    fun enqueue(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            MANUAL,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<RemoteBackupWorker>()
                .setConstraints(network)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
    }
}

class RemoteBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        uploads.withLock {
            try {
                runBackup()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (runAttemptCount < 4 && (e !is RemoteHttpException || e.retryable)) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                Result.failure()
            }
        }
    }

    private suspend fun runBackup(): Result {
        val app = applicationContext as ContextWrapper
        val config = RemoteBackupSettings.load(app) ?: return Result.failure()
        val preferences = NotallyXPreferences.getInstance(app)
        val password = preferences.backupPassword.getFreshValue()
        if (!config.enabled || !isBackupPasswordSet(password)) return Result.failure()
        val owner = RemoteBackupSettings.installationId(app)
        val work = File(app.cacheDir, "remote-backup-$id")
        if (work.exists()) check(work.deleteRecursively())
        check(work.mkdir())
        try {
            val archive = File(work, "backup.zip")
            if (!app.createVerifiedRemoteArchive(archive, password)) return Result.failure()
            val published = RemoteBackupDestination(config).publish(archive, owner, config.keep) {
                RemoteBackupSettings.load(app) == config &&
                    preferences.backupPassword.getFreshValue() == password
            }
            return if (published) Result.success() else Result.failure()
        } finally {
            work.deleteRecursively()
        }
    }

    private companion object {
        val uploads = Mutex()
    }
}
