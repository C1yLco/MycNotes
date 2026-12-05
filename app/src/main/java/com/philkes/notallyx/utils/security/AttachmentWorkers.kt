package com.philkes.notallyx.utils.security

import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.philkes.notallyx.utils.attachmentDirectories
import java.util.UUID
import java.util.concurrent.TimeUnit

internal const val ATTACHMENT_MIGRATION = "attachment-encryption-migration"
internal const val ATTACHMENT_SHARE_MINUTES = 15L
private const val SHARE_ID = "share_id"

internal fun scheduleAttachmentMigration(context: Context, policy: ExistingWorkPolicy) {
    val request = OneTimeWorkRequest.Builder(AttachmentMigrationWorker::class.java).build()
    WorkManager.getInstance(context).enqueueUniqueWork(ATTACHMENT_MIGRATION, policy, request)
}

class AttachmentMigrationWorker(context: Context, params: WorkerParameters) :
    Worker(context, params) {
    override fun doWork(): Result {
        AttachmentStorage.cleanStaleCache(applicationContext)
        if (!AttachmentStorage.isConfigured(applicationContext)) return Result.success()
        val context = applicationContext as ContextWrapper
        var failed = false
        for (directory in context.attachmentDirectories()) {
            for (file in directory.listFiles().orEmpty()) {
                if (isStopped) return Result.retry()
                try {
                    AttachmentStorage.convert(context, file)
                } catch (e: Exception) {
                    Log.w(ATTACHMENT_MIGRATION, "Attachment conversion failed; retaining available copy", e)
                    failed = true
                }
            }
        }
        return if (failed) Result.retry() else Result.success()
    }
}

internal fun scheduleAttachmentShareCleanup(context: Context, id: String) {
    val request =
        OneTimeWorkRequest.Builder(AttachmentShareCleanupWorker::class.java)
            .setInputData(workDataOf(SHARE_ID to id))
            .setInitialDelay(ATTACHMENT_SHARE_MINUTES, TimeUnit.MINUTES)
            .build()
    WorkManager.getInstance(context)
        .enqueueUniqueWork("attachment-share-$id", ExistingWorkPolicy.REPLACE, request)
        .result.get()
}

class AttachmentShareCleanupWorker(context: Context, params: WorkerParameters) :
    Worker(context, params) {
    override fun doWork(): Result {
        val id = inputData.getString(SHARE_ID) ?: return Result.failure()
        if (runCatching { UUID.fromString(id).toString() }.getOrNull() != id) {
            return Result.failure()
        }
        return if (AttachmentStorage.deleteShare(applicationContext, id)) Result.success()
        else Result.retry()
    }
}
