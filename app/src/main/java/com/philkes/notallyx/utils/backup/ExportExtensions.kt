package com.philkes.notallyx.utils.backup

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.print.PdfPrintListener
import android.print.hasPdfHeader
import android.print.printPdf
import android.text.TextUtils
import android.util.Base64
import android.util.Base64OutputStream
import android.util.Log
import android.webkit.WebResourceResponse
import androidx.activity.result.ActivityResultLauncher
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.philkes.notallyx.BuildConfig
import com.philkes.notallyx.R
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.NotallyDatabase.Companion.DATABASE_NAME
import com.philkes.notallyx.data.copyAndSync
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.toJson
import com.philkes.notallyx.data.model.toMarkdown
import com.philkes.notallyx.data.model.toTxt
import com.philkes.notallyx.data.model.writeHtml
import com.philkes.notallyx.data.readDatabaseAccessKey
import com.philkes.notallyx.data.syncDirectory
import com.philkes.notallyx.presentation.activity.main.MainActivity
import com.philkes.notallyx.presentation.activity.main.fragment.settings.SettingsFragment
import com.philkes.notallyx.presentation.getQuantityString
import com.philkes.notallyx.presentation.view.misc.Progress
import com.philkes.notallyx.presentation.viewmodel.ExportMimeType
import com.philkes.notallyx.presentation.viewmodel.preference.BackupStatus
import com.philkes.notallyx.presentation.viewmodel.preference.Constants.PASSWORD_EMPTY
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.EMPTY_PATH
import com.philkes.notallyx.presentation.viewmodel.progress.BackupProgress
import com.philkes.notallyx.utils.SUBFOLDER_IMAGES
import com.philkes.notallyx.utils.copyToLarge
import com.philkes.notallyx.utils.createChannelIfNotExists
import com.philkes.notallyx.utils.createFileSafe
import com.philkes.notallyx.utils.createReportBugIntent
import com.philkes.notallyx.utils.getDocumentFolder
import com.philkes.notallyx.utils.getLogFileUri
import com.philkes.notallyx.utils.listZipFiles
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.resolveAttachmentFile
import com.philkes.notallyx.utils.security.AttachmentStorage
import com.philkes.notallyx.utils.security.decryptDatabase
import com.philkes.notallyx.utils.security.openCipherDatabase
import com.philkes.notallyx.utils.sha256Hash
import com.philkes.notallyx.utils.wrapWithChooser
import java.io.File
import java.io.File.createTempFile
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod

private const val TAG = "ExportExtensions"
private const val NOTIFICATION_CHANNEL_ID = "AutoBackups"
private const val NOTIFICATION_ID = 123412
private const val OUTPUT_DATA_BACKUP_URI = "backupUri"

const val AUTO_BACKUP_WORK_NAME = "com.philkes.notallyx.AutoBackupWork"
const val OUTPUT_DATA_EXCEPTION = "exception"

val FILE_TIMESTAMP_FORMAT = SimpleDateFormat("yyyy-MM-dd_HH_mm_ss_SSS", Locale.ENGLISH)
val LOG_DATE_FORMATTER = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH)

const val ON_SAVE_BACKUP_FILE = "NotallyX_AutoBackup"
const val PERIODIC_BACKUP_FILE_PREFIX = "NotallyX_Backup_"
const val ON_SAVE_BACKUP_PREVIOUS_FILE = "${ON_SAVE_BACKUP_FILE}_previous"
internal const val PRE_RESTORE_BACKUP_DIRECTORY = "pre-restore-backups"
private val backupMutex = Mutex()

suspend fun ContextWrapper.createBackup(attempt: Int = 0): Result = withContext(Dispatchers.IO) {
    backupMutex.withLock {
        val preferences = NotallyXPreferences.getInstance(this@createBackup)
        val path = preferences.backupsFolder.value
        if (path == EMPTY_PATH) return@withLock Result.success()
        try {
            val password = preferences.backupPassword.getFreshValue()
            if (!isBackupPasswordSet(password)) return@withLock Result.success()
            val folder = requireBackupFolder(path) ?: return@withLock Result.failure()
            val (emptyLeftovers, previous) = folder.listZipFiles(PERIODIC_BACKUP_FILE_PREFIX)
                .partition { candidate ->
                    candidate.length() == 0L &&
                        runCatching {
                            contentResolver.openInputStream(candidate.uri)?.use { it.read() == -1 }
                        }.getOrNull() == true
                }
            val name = "$PERIODIC_BACKUP_FILE_PREFIX${backupTimestamp()}_${UUID.randomUUID()}.zip"
            val committed = withBackupArchive(password = password) { archive, counts ->
                if (counts.first == 0 && previous.isNotEmpty()) return@withBackupArchive null
                publishBackup(folder, name, archive) { verifyBackupArchive(it, password, requireEncrypted = true) }
            } ?: return@withLock Result.success()
            recordBackupSuccess(preferences)
            preferences.periodicBackupLastExecution.save(System.currentTimeMillis())
            val (_, maxBackups) = preferences.periodicBackups.value
            val expired = previous.sortedByDescending { it.name.orEmpty() }
                .drop((maxBackups - 1).coerceAtLeast(0))
            (emptyLeftovers + expired)
                .forEach { old -> runCatching { old.delete() } }
            Result.success(Data.Builder().putString(OUTPUT_DATA_BACKUP_URI, committed.path).build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordBackupFailure(preferences, e)
            periodicFailure(e, attempt)
        }
    }
}

internal fun periodicFailure(error: Exception, attempt: Int): Result =
    if (error is IOException && attempt < 3) Result.retry() else Result.failure()

fun ContextWrapper.autoBackupOnSaveFileExists(backupPath: String): Boolean =
    modifiedNoteBackupExists(backupPath)

@Suppress("UNUSED_PARAMETER")
suspend fun ContextWrapper.autoBackupOnSave(
    backupPath: String,
    password: String,
    savedNote: BaseNote?,
    previousPassword: String = password,
    requireCurrentSettings: Boolean = false,
) = withContext(Dispatchers.IO) {
    backupMutex.withLock {
        if (!isBackupPasswordSet(password)) return@withLock
        val preferences = NotallyXPreferences.getInstance(this@autoBackupOnSave)
        if (requireCurrentSettings && (!preferences.backupOnSave.getFreshValue() ||
                preferences.backupsFolder.getFreshValue() != backupPath ||
                preferences.backupPassword.getFreshValue() != password)) return@withLock
        val folder = requireBackupFolder(backupPath)
            ?: return@withLock
        try {
            val name = "$ON_SAVE_BACKUP_FILE.zip"
            val existing = folder.findFile(name)
            val interrupted = folder.listZipFiles(ON_SAVE_BACKUP_PREVIOUS_FILE)
            val written = withBackupArchive(password = password) { archive, counts ->
                if (counts.first == 0 && (existing != null || interrupted.isNotEmpty())) {
                    return@withBackupArchive false
                }
                publishBackup(folder, name, archive, existing) { verifyBackupArchive(it, password, requireEncrypted = true) }
                true
            }
            if (written) {
                recordBackupSuccess(preferences)
                interrupted.forEach { old -> runCatching { old.delete() } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordBackupFailure(preferences, e)
        }
    }
}

private fun backupTimestamp(): String =
    synchronized(FILE_TIMESTAMP_FORMAT) { FILE_TIMESTAMP_FORMAT.format(Date()) }

internal fun isBackupPasswordSet(password: String?): Boolean =
    !password.isNullOrBlank() && password != PASSWORD_EMPTY

private fun recordBackupSuccess(preferences: NotallyXPreferences) {
    preferences.backupStatus.save(BackupStatus(System.currentTimeMillis(), verified = true))
}

private fun ContextWrapper.recordBackupFailure(preferences: NotallyXPreferences, e: Exception) {
    preferences.backupStatus.save(preferences.backupStatus.value.copy(verified = false))
    log(TAG, msg = "Backup or restore verification failed", throwable = e)
    tryPostErrorNotification(e)
}

internal suspend fun ContextWrapper.publishBackup(
    folder: DocumentFile,
    name: String,
    archive: File,
    existing: DocumentFile? = null,
    verify: (Uri) -> Unit = {},
): Uri {
    if (folder.uri.scheme == "file") {
        return commitLocalBackup(File(requireNotNull(folder.uri.path), name), archive, verify)
    }
    val temp = folder.createFile("application/octet-stream", ".backup-${UUID.randomUUID()}.partial")
        ?: throw IOException("Could not create temporary backup document")
    var previous: DocumentFile? = null
    var committed = false
    try {
        val descriptor = contentResolver.openFileDescriptor(temp.uri, "wt")
            ?: throw IOException("Could not open temporary backup document")
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
            archive.inputStream().use { it.copyToLarge(output) }
            output.flush()
            try {
                output.fd.sync()
            } catch (e: java.io.SyncFailedException) {
                // Some SAF providers supply pipes or proxies that do not support fsync.
                Log.w(TAG, "Provider could not sync the backup document", e)
            }
        }
        checkBackupCopy(archive, temp.uri)
        verify(temp.uri)
        currentCoroutineContext().ensureActive()

        if (existing != null) {
            val previousName =
                "${ON_SAVE_BACKUP_PREVIOUS_FILE}_${backupTimestamp()}_${UUID.randomUUID()}.zip"
            if (!existing.renameTo(previousName)) {
                throw IOException("Could not preserve previous backup")
            }
            previous = existing
            check(existing.name == previousName) { "Provider changed previous backup name" }
        }
        if (!temp.renameTo(name) || temp.name != name) {
            throw IOException("Provider could not commit backup document")
        }
        checkBackupCopy(archive, temp.uri)
        committed = true
        // The previous document is removed only after the committed document reads back correctly.
        runCatching { previous?.delete() }
        return temp.uri
    } finally {
        if (!committed) {
            runCatching { temp.delete() }
            runCatching { previous?.renameTo(name) }
        }
    }
}

private fun ContextWrapper.checkBackupCopy(source: File, destination: Uri) {
    if (sha256Hash(destination)?.contentEquals(source.sha256Hash()) != true) {
        throw IOException("Backup document does not match staged archive")
    }
}

private suspend fun ContextWrapper.commitLocalBackup(
    target: File,
    archive: File,
    verify: (Uri) -> Unit,
): Uri {
    val context = currentCoroutineContext()
    commitBackupFile(
        target,
        write = { output -> archive.inputStream().use { it.copyToLarge(output) } },
        verify = { candidate ->
            checkBackupCopy(archive, Uri.fromFile(candidate))
            verify(Uri.fromFile(candidate))
            context.ensureActive()
        },
    )
    runCatching { syncDirectory(requireNotNull(target.absoluteFile.parentFile)) }
        .onFailure { Log.w(TAG, "Could not sync backup directory", it) }
    return Uri.fromFile(target)
}

private fun ContextWrapper.verifyBackupArchive(
    uri: Uri,
    password: String,
    requireEncrypted: Boolean = false,
) {
    val work = File(cacheDir, "backup-verify-${UUID.randomUUID()}").apply { check(mkdir()) }
    try {
        val payload = File(work, "payload.zip")
        stageBackupZip(
            requireNotNull(contentResolver.openInputStream(uri)),
            payload,
            password,
            requireEncrypted,
        )
        val zip = ZipFile(payload)
        val manifest = checkNotNull(zip.verifyManifest(required = true))
        zip.extractFile(DATABASE_NAME, work.path, DATABASE_NAME)
        val database = File(work, DATABASE_NAME)
        database.verifyBackupDatabase(manifest)
        validateRestoreSchema(database)
    } finally {
        work.deleteRecursively()
    }
}

private fun ContextWrapper.requireBackupFolder(path: String): DocumentFile? {
    return try {
        val uri = path.toUri()
        val folder = getDocumentFolder(uri)
        if (folder == null || !folder.isDirectory) {
            recordBackupFailure(
                NotallyXPreferences.getInstance(this),
                BackupFolderNotExistsException(path),
            )
            return null
        }
        folder
    } catch (e: Exception) {
        recordBackupFailure(
            NotallyXPreferences.getInstance(this),
            BackupFolderNotExistsException(path, e),
        )
        return null
    }
}

// Archives are full snapshots: one pending request covers every edit during a write.
internal class SaveBackupQueue(scope: CoroutineScope, write: suspend (ContextWrapper) -> Unit) {
    private val requests = Channel<ContextWrapper>(Channel.CONFLATED)

    init {
        scope.launch {
            for (app in requests) {
                try {
                    write(app)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    app.log(TAG, msg = "Could not start save backup", throwable = e)
                }
            }
        }
    }

    fun request(app: ContextWrapper) {
        requests.trySend(app)
    }
}

private val saveQueue by lazy {
    SaveBackupQueue(CoroutineScope(SupervisorJob() + Dispatchers.IO)) { app ->
        val settings = NotallyXPreferences.getInstance(app)
        val path = settings.backupsFolder.getFreshValue()
        if (path != EMPTY_PATH && settings.backupOnSave.getFreshValue()) {
            app.autoBackupOnSave(path, settings.backupPassword.getFreshValue(), null,
                requireCurrentSettings = true)
        }
    }
}

@Suppress("UNUSED_PARAMETER")
suspend fun ContextWrapper.checkBackupOnSave(
    preferences: NotallyXPreferences,
    note: BaseNote? = null,
    forceFullBackup: Boolean = false,
) {
    if (preferences.backupOnSave.value && preferences.backupsFolder.value != EMPTY_PATH) {
        saveQueue.request(applicationContext as ContextWrapper)
    }
}

fun ContextWrapper.deleteModifiedNoteBackup(backupPath: String) {
    getDocumentFolder(backupPath.toUri())?.findFile("$ON_SAVE_BACKUP_FILE.zip")?.delete()
}

fun ContextWrapper.modifiedNoteBackupExists(backupPath: String): Boolean {
    return getDocumentFolder(backupPath.toUri())?.findFile("$ON_SAVE_BACKUP_FILE.zip")?.exists()
        ?: false
}

typealias NotesAndAttachments = Pair<Int, Int>

// The emergency SQLite export has no ZIP manifest or attachments.
suspend fun ContextWrapper.exportRawDatabase(folderUri: Uri) {
    val folder = requireNotNull(getDocumentFolder(folderUri))
    check(folder.isDirectory)
    val (_, snapshot) = copyDatabase()
    try {
        snapshot.checkBackupDatabase()
        snapshot.databaseVersionAndCount()
        publishBackup(
            folder,
            manualRawDatabaseName(backupTimestamp(), UUID.randomUUID()),
            snapshot,
        )
    } finally {
        snapshot.delete()
    }
}

suspend fun ContextWrapper.exportAsZip(
    fileUri: Uri,
    compress: Boolean = false,
    password: String,
    backupProgress: MutableStateFlow<Progress?>? = null,
): NotesAndAttachments = withContext(Dispatchers.IO) {
    check(isBackupPasswordSet(password)) { getString(R.string.backup_preset_required) }
    backupMutex.withLock {
        val preferences = NotallyXPreferences.getInstance(this@exportAsZip)
        try {
            val counts = withBackupArchive(compress, password, backupProgress) { archive, counts ->
                val path = requireNotNull(fileUri.path)
                if (fileUri.scheme == "file") {
                    commitLocalBackup(File(path), archive) { verifyBackupArchive(it, password, requireEncrypted = true) }
                } else {
                    val folder = requireNotNull(getDocumentFolder(fileUri))
                    check(folder.isDirectory) { "Select a folder to export a backup" }
                    publishBackup(
                        folder,
                        manualBackupZipName(backupTimestamp(), UUID.randomUUID()),
                        archive,
                    ) { verifyBackupArchive(it, password, requireEncrypted = true) }
                }
                counts
            }
            recordBackupSuccess(preferences)
            counts
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            preferences.backupStatus.save(preferences.backupStatus.value.copy(verified = false))
            throw e
        }
    }
}

internal suspend fun ContextWrapper.createVerifiedRemoteArchive(
    target: File,
    password: String,
): Boolean = withContext(Dispatchers.IO) {
    require(isBackupPasswordSet(password))
    backupMutex.withLock {
        withBackupArchive(compress = true, password = password) { archive, counts ->
            if (counts.first == 0) return@withBackupArchive false
            commitLocalBackup(target, archive) {
                verifyBackupArchive(it, password, requireEncrypted = true)
            }
            true
        }
    }
}

internal suspend fun ContextWrapper.savePreRestoreSnapshot() = backupMutex.withLock {
    val preferences = NotallyXPreferences.getInstance(this)
    val directory = File(noBackupFilesDir, PRE_RESTORE_BACKUP_DIRECTORY)
    check(directory.isDirectory || directory.mkdirs())
    val preset = preferences.backupPassword.getFreshValue()
    // A safety snapshot must not be plaintext if the optional portable password is unset.
    // The device-only recovery key is distinct from the key used for the live database.
    val deviceOnly = !isBackupPasswordSet(preset)
    val password = if (deviceOnly) preferences.privateSnapshotPassword(create = true) else preset
    val prefix = if (deviceOnly) DEVICE_ONLY_SNAPSHOT_PREFIX else "NotallyX_PreRestore_"
    withBackupArchive(password = password) { archive, _ ->
        commitLocalBackup(
            File(directory, "${prefix}${backupTimestamp()}_${UUID.randomUUID()}.zip"),
            archive,
        ) { verifyBackupArchive(it, password, requireEncrypted = true) }
    }
}

internal const val DEVICE_ONLY_SNAPSHOT_PREFIX = "NotallyX_PreRestore_Device_"

internal fun NotallyXPreferences.privateSnapshotPassword(create: Boolean): String {
    val key =
        if (create) getOrCreateRecoverySnapshotKey()
        else requireNotNull(readRecoverySnapshotKey()) { "Missing device recovery key" }
    try {
        return Base64.encodeToString(key, Base64.NO_WRAP)
    } finally {
        key.fill(0)
    }
}

private suspend fun <T> ContextWrapper.withBackupArchive(
    compress: Boolean = false,
    password: String,
    backupProgress: MutableStateFlow<Progress?>? = null,
    publish: suspend (File, NotesAndAttachments) -> T,
): T {
    backupProgress?.value = BackupProgress(indeterminate = true)
    val work = File(cacheDir, "backup-export-${UUID.randomUUID()}")
    var databaseTemp: File? = null
    try {
        check(work.mkdir())
        val (_, database) = copyDatabase()
        databaseTemp = database
        val (version, count) = database.databaseVersionAndCount()
        val paths = scanBackupAttachments(database).sorted()
        val payload = File(work, "payload.zip")
        val zip = ZipFile(payload)
        val parameters = ZipParameters().apply {
            if (!compress) compressionMethod = CompressionMethod.STORE
        }
        zip.addFile(database, parameters.copy(DATABASE_NAME))
        paths.forEachIndexed { index, path ->
            val folder = path.substringBefore('/')
            val name = path.substringAfter('/')
            check(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name)
            check(backupAttachmentFile(this, zip, parameters, folder, name)) {
                "Missing backup attachment '$path'"
            }
            backupProgress?.value = BackupProgress(
                index + 1,
                paths.size,
                countSuffix = getQuantityString(R.plurals.attachments, paths.size),
            )
        }
        val hashes = paths.mapNotNull { path ->
            zip.getFileHeader(path)?.let { header ->
                path to zip.getInputStream(header).use { it.backupDigest() }
            }
        }.toMap()
        val manifest = BackupManifest(
            noteCount = count,
            attachments = hashes,
            databaseSha256 = database.inputStream().use { it.backupDigest() },
            appVersion = BuildConfig.VERSION_NAME,
            databaseVersion = version,
            createdAt = System.currentTimeMillis(),
        )
        manifest.encode().inputStream().use {
            zip.addStream(it, parameters.copy(BACKUP_MANIFEST))
        }
        zip.comment = MANIFEST_COMMENT
        val archive = if (isBackupPasswordSet(password)) {
            File(work, "encrypted.zip").also { encryptBackupZip(payload, it, password) }
        } else {
            payload
        }
        currentCoroutineContext().ensureActive()
        return publish(archive, Pair(count, hashes.size))
    } finally {
        databaseTemp?.delete()
        work.deleteRecursively()
        backupProgress?.value = BackupProgress(inProgress = false)
    }
}

suspend fun ContextWrapper.copyDatabase(
    decrypt: Boolean = true,
    suffix: String = "",
): Pair<NotallyDatabase, File> =
    withContext(Dispatchers.IO) {
        NotallyDatabase.withStartupBlocked {
            val database =
                checkNotNull(NotallyDatabase.getDatabase(this@copyDatabase).value) {
                    "Database is unavailable for backup"
                }
            database.checkpointForReplacement()
            val source = NotallyDatabase.getCurrentDatabaseFile(this@copyDatabase)
            val copy = createTempFile(DATABASE_NAME, suffix, cacheDir)
            try {
                val passphrase =
                    if (decrypt) readDatabaseAccessKey(source) else null
                if (passphrase != null) {
                    try {
                        decryptDatabase(this@copyDatabase, passphrase, source, copy)
                    } finally {
                        passphrase.fill(0)
                    }
                } else if (decrypt) {
                    // SQLite takes a consistent read snapshot including committed WAL contents.
                    check(copy.delete())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READONLY)
                            .use { it.execSQL("VACUUM INTO ?", arrayOf(copy.path)) }
                    } else {
                        // The bundled SQLite supports VACUUM INTO on older Android versions.
                        openCipherDatabase(source, byteArrayOf(), writable = true).use { connection ->
                            connection.compileStatement("VACUUM INTO ?").use { statement ->
                                statement.bindString(1, copy.path)
                                statement.execute()
                            }
                        }
                    }
                } else {
                    source.copyToLarge(copy, overwrite = true)
                }
                Pair(database, copy)
            } catch (e: Exception) {
                copy.delete()
                throw e
            }
        }
    }

fun WorkInfo.PeriodicityInfo.isEqualTo(value: Long, unit: TimeUnit): Boolean {
    return repeatIntervalMillis == unit.toMillis(value)
}

fun List<WorkInfo>.containsNonCancelled(): Boolean = any { it.state != WorkInfo.State.CANCELLED }

fun WorkManager.cancelAutoBackup() {
    Log.d(TAG, "Cancelling auto backup work")
    cancelUniqueWork(AUTO_BACKUP_WORK_NAME)
}

fun WorkManager.updateAutoBackup(workInfos: List<WorkInfo>, autoBackPeriodInDays: Long) {
    Log.d(TAG, "Updating auto backup schedule for period: $autoBackPeriodInDays days")
    val workInfoId = workInfos.first().id
    val updatedWorkRequest =
        PeriodicWorkRequest.Builder(
                AutoBackupWorker::class.java,
                autoBackPeriodInDays.toLong(),
                TimeUnit.DAYS,
            )
            .setId(workInfoId)
            .build()
    updateWork(updatedWorkRequest)
}

fun WorkManager.scheduleAutoBackup(context: ContextWrapper, periodInDays: Long) {
    Log.d(TAG, "Scheduling auto backup for period: $periodInDays days")
    val request =
        PeriodicWorkRequest.Builder(AutoBackupWorker::class.java, periodInDays, TimeUnit.DAYS)
            .build()
    try {
        enqueueUniquePeriodicWork(AUTO_BACKUP_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    } catch (e: IllegalStateException) {
        // only happens in Unit-Tests
        context.log(TAG, "Scheduling auto backup failed", throwable = e)
    }
}

// Try to backup attachment by resolving it according to current/private/public directories.
// Returns true if the file was found and added to the zip, false if missing.
private fun backupAttachmentFile(
    context: ContextWrapper,
    zipFile: ZipFile,
    zipParameters: ZipParameters,
    folder: String,
    name: String,
): Boolean {
    val file = context.resolveAttachmentFile(folder, name)
    if (file?.isFile != true) return false
    val parameters = zipParameters.copy("$folder/$name")
    if (file.length() < 2L * 1024 * 1024 * 1024) {
        AttachmentStorage.open(file).use { zipFile.addStream(it, parameters) }
    } else {
        // Zip4j needs a known size before it can write a ZIP64 local entry header.
        AttachmentStorage.open(file).use { source ->
            AttachmentStorage.withCleartextFile(context, source) { temporary ->
                zipFile.addFile(temporary, parameters)
            }
        }
    }
    return true
}

private fun ZipParameters.copy(fileNameInZip: String? = this.fileNameInZip): ZipParameters {
    return ZipParameters(this).apply { this@apply.fileNameInZip = fileNameInZip }
}

suspend fun exportPdfFileFolder(
    app: ContextWrapper,
    note: BaseNote,
    folder: DocumentFile,
    fileName: String = note.title,
    pdfPrintListener: PdfPrintListener? = null,
    progress: MutableStateFlow<Progress?>? = null,
    counter: AtomicInteger? = null,
    total: Int? = null,
    duplicateFileCount: Int = 1,
) {
    val validFileName = fileName.ifBlank { app.getString(R.string.note) }
    val filePath = "$validFileName.${ExportMimeType.PDF.fileExtension}"
    if (folder.findFile(filePath)?.exists() == true) {
        val duplicateFileName =
            findFreeDuplicateFileName(folder, validFileName, ExportMimeType.PDF.fileExtension)
        return exportPdfFileFolder(
            app,
            note,
            folder,
            duplicateFileName,
            pdfPrintListener,
            progress,
            counter,
            total,
            duplicateFileCount + 1,
        )
    }
    folder
        .createFileSafe(
            ExportMimeType.PDF.mimeType,
            validFileName,
            ".${ExportMimeType.PDF.fileExtension}",
        )
        .let { exportPdfFile(app, note, it, progress, counter, total, pdfPrintListener) }
}

suspend fun exportPdfFile(
    app: ContextWrapper,
    note: BaseNote,
    outputFile: DocumentFile,
    progress: MutableStateFlow<Progress?>? = null,
    counter: AtomicInteger? = null,
    total: Int? = null,
    pdfPrintListener: PdfPrintListener? = null,
) {
    val temporary = withContext(Dispatchers.IO) {
        File.createTempFile("note-pdf-", ".pdf", app.cacheDir)
    }
    val imageHost = "mycnotes-attachments.invalid"
    val imageFailure = AtomicReference<Exception>()
    try {
        val html = buildString {
            note.writeHtml(NotallyXPreferences.getInstance(app).showDateCreated(), this) { index, image ->
                val alt = TextUtils.htmlEncode(image.originalName)
                append("<img src=\"https://$imageHost/$index\" alt=\"$alt\" />")
            }
        }
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val cancelRender = app.printPdf(
                    DocumentFile.fromFile(temporary),
                    html,
                    object : PdfPrintListener {
                        override fun onSuccess(file: DocumentFile) {
                            continuation.resume(Unit)
                        }

                        override fun onFailure(message: CharSequence?) {
                            continuation.resumeWithException(IOException(message?.toString()))
                        }
                    },
                ) { request ->
                    val url = request.url
                    val index = url.lastPathSegment?.toIntOrNull()
                    val image = if (url.scheme == "https" && url.host == imageHost && index != null) {
                        note.images.getOrNull(index)
                    } else null
                    image?.let {
                        try {
                            val file = app.resolveAttachmentFile(SUBFOLDER_IMAGES, image.localName)
                            if (file?.isFile == true) {
                                val descriptor = AttachmentStorage.openDescriptor(app, file)
                                WebResourceResponse(
                                    image.mimeType,
                                    null,
                                    ParcelFileDescriptor.AutoCloseInputStream(descriptor),
                                )
                            } else emptyPdfImageResponse()
                        } catch (e: Exception) {
                            imageFailure.compareAndSet(null, e)
                            emptyPdfImageResponse()
                        }
                    }
                }
                continuation.invokeOnCancellation { cancelRender() }
            }
        }
        imageFailure.get()?.let { throw it }
        withContext(Dispatchers.IO) {
            check(temporary.inputStream().use { it.hasPdfHeader() }) {
                app.getString(R.string.pdf_export_failed)
            }
            requireNotNull(app.contentResolver.openOutputStream(outputFile.uri, "wt")).use { output ->
                temporary.inputStream().use { source -> source.copyTo(output) }
            }
        }
        if (progress != null) {
            val completed = counter!!.incrementAndGet()
            progress.value = BackupProgress(current = completed, total = total!!)
            if (completed == total) pdfPrintListener?.onSuccess(outputFile)
        } else {
            pdfPrintListener?.onSuccess(outputFile)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        pdfPrintListener?.onFailure(e.message)
    } finally {
        temporary.delete()
    }
}

private fun emptyPdfImageResponse() =
    WebResourceResponse("text/plain", "UTF-8", ByteArray(0).inputStream())

suspend fun exportPlainTextFileFolder(
    app: ContextWrapper,
    note: BaseNote,
    exportType: ExportMimeType,
    folder: DocumentFile,
    fileName: String = note.title,
    progress: MutableStateFlow<Progress?>? = null,
    counter: AtomicInteger? = null,
    total: Int? = null,
    duplicateFileCount: Int = 1,
): DocumentFile? {
    val validFileName = fileName.ifBlank { app.getString(R.string.note) }
    if (folder.findFile("$validFileName.${exportType.fileExtension}")?.exists() == true) {
        val duplicateFileName =
            findFreeDuplicateFileName(folder, validFileName, exportType.fileExtension)
        return exportPlainTextFileFolder(
            app,
            note,
            exportType,
            folder,
            duplicateFileName,
            progress,
            counter,
            total,
            duplicateFileCount + 1,
        )
    }
    return withContext(Dispatchers.IO) {
        val file =
            folder
                .createFileSafe(exportType.mimeType, validFileName, ".${exportType.fileExtension}")
                .let {
                    exportPlainTextFile(app, note, it, exportType)
                    it
                }
        progress?.value = BackupProgress(current = counter!!.incrementAndGet(), total = total!!)
        return@withContext file
    }
}

suspend fun exportPlainTextFile(
    app: ContextWrapper,
    note: BaseNote,
    outputFile: DocumentFile,
    exportType: ExportMimeType,
) = withContext(Dispatchers.IO) {
    val stream = requireNotNull(app.contentResolver.openOutputStream(outputFile.uri, "wt"))
    stream.writer(Charsets.UTF_8).use { writer ->
        when (exportType) {
            ExportMimeType.TXT ->
                writer.write(note.toTxt(includeTitle = false, includeCreationDate = false))
            ExportMimeType.JSON -> writer.write(note.toJson())
            ExportMimeType.HTML -> {
                note.writeHtml(NotallyXPreferences.getInstance(app).showDateCreated(), writer) { _, image ->
                    val file = app.resolveAttachmentFile(SUBFOLDER_IMAGES, image.localName)
                    if (file?.isFile == true) {
                        writer.append("<img src=\"data:${TextUtils.htmlEncode(image.mimeType)};base64,")
                        writer.flush()
                        AttachmentStorage.open(file).use { input ->
                            Base64OutputStream(stream, Base64.NO_WRAP or Base64.NO_CLOSE).use { base64 ->
                                input.copyTo(base64)
                            }
                        }
                        writer.append("\" alt=\"${TextUtils.htmlEncode(image.originalName)}\" />")
                    }
                }
            }
            ExportMimeType.MD -> writer.write(note.toMarkdown())
            else -> TODO("Unsupported MimeType for Export: $exportType")
        }
    }
}

private fun findFreeDuplicateFileName(
    folder: DocumentFile,
    fileName: String,
    fileExtension: String,
): String {
    val existingNames = folder.listFiles().mapNotNull { it.name }.toSet()
    if ("$fileName.$fileExtension" !in existingNames) return fileName

    var index = 0
    var newName: String

    do {
        index++
        newName = "$fileName ($index).$fileExtension"
    } while (newName in existingNames)

    return "$fileName ($index)"
}

fun Context.exportPreferences(preferences: NotallyXPreferences, uri: Uri): Boolean {
    try {
        contentResolver.openOutputStream(uri)?.use {
            it.write(preferences.toJsonString().toByteArray())
        } ?: return false
        return true
    } catch (e: IOException) {
        if (this is ContextWrapper) {
            log(TAG, throwable = e)
        } else {
            Log.e(TAG, "Export preferences failed", e)
        }
        return false
    }
}

private fun ContextWrapper.tryPostErrorNotification(e: Throwable) {
    fun postErrorNotification(e: Throwable) {
        getSystemService<NotificationManager>()?.let { manager ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createChannelIfNotExists(NOTIFICATION_CHANNEL_ID)
            }
            val projectSourceIntent = createReportBugIntent(null)
            val notificationBuilder =
                NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.error)
                    .setContentTitle(getString(R.string.auto_backup_failed))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setStyle(
                        NotificationCompat.BigTextStyle()
                            .bigText(
                                getString(
                                    R.string.auto_backup_error_message,
                                    "${e.javaClass.simpleName}: ${e.localizedMessage}",
                                )
                            )
                    )
                    .addAction(
                        R.drawable.settings,
                        getString(R.string.settings),
                        PendingIntent.getActivity(
                            this,
                            0,
                            Intent(this, MainActivity::class.java).apply {
                                putExtra(MainActivity.EXTRA_FRAGMENT_TO_OPEN, R.id.Settings)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                    .addAction(
                        R.drawable.error,
                        getString(R.string.source_code),
                        PendingIntent.getActivity(
                            this,
                            0,
                            projectSourceIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                    .addAction(
                        R.drawable.text_file,
                        getString(R.string.view_logs),
                        PendingIntent.getActivity(
                            this,
                            0,
                            Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(getLogFileUri(), "text/plain")
                                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )

            // Add a "Select Folder" button if the error is about a missing folder
            if (e is BackupFolderNotExistsException) {
                notificationBuilder.addAction(
                    R.drawable.settings,
                    getString(R.string.choose_folder),
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java).apply {
                            putExtra(MainActivity.EXTRA_FRAGMENT_TO_OPEN, R.id.Settings)
                            putExtra(SettingsFragment.EXTRA_SHOW_IMPORT_BACKUPS_FOLDER, true)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }

            manager.notify(NOTIFICATION_ID, notificationBuilder.build())
        }
    }
    if (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    ) {
        try {
            postErrorNotification(e)
        } catch (notificationException: Exception) {
            log(TAG, msg = "Failed to post error notification", throwable = notificationException)
        }
    }
}

fun MainActivity.exportNotes(
    notes: Collection<BaseNote>,
    mimeType: ExportMimeType,
    exportToFileResultLauncher: ActivityResultLauncher<Intent>,
    exportToFolderResultLauncher: ActivityResultLauncher<Intent>,
) {
    if (notes.size == 1) {
        exportNote(notes.first(), mimeType, exportToFileResultLauncher)
    } else {
        lifecycleScope.launch {
            val intent =
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .apply { addCategory(Intent.CATEGORY_DEFAULT) }
                    .wrapWithChooser(this@exportNotes)
            exportToFolderResultLauncher.launch(intent)
        }
    }
}

fun Activity.exportNote(
    note: BaseNote,
    mimeType: ExportMimeType,
    exportToFileResultLauncher: ActivityResultLauncher<Intent>,
) {
    val suggestedName =
        (note.title.ifBlank { getString(R.string.note) }) + "." + mimeType.fileExtension
    val intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .apply {
                type = mimeType.mimeType
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE, suggestedName)
            }
            .wrapWithChooser(this)
    exportToFileResultLauncher.launch(intent)
}

fun ContextWrapper.backupDatabaseFiles(date: Date = Date()): File? {
    val timestamp = synchronized(FILE_TIMESTAMP_FORMAT) { FILE_TIMESTAMP_FORMAT.format(date) }
    // Automatic database recovery snapshots can include legacy plaintext. Never place them in
    // the public diagnostics directory or make them available through FileProvider.
    val crashesDir = File(noBackupFilesDir, "raw-recovery").apply { mkdirs() }
    val targetDir = File(crashesDir, "${timestamp}_${UUID.randomUUID()}")
    val staged = File(crashesDir, ".backup-${UUID.randomUUID()}.partial")
    return try {
        check(staged.mkdir())
        copyCrashDatabaseFiles(
            NotallyDatabase.getExternalDatabaseFiles(this),
            File(staged, "external"),
        )
        copyCrashDatabaseFiles(
            NotallyDatabase.getInternalDatabaseFiles(this),
            File(staged, "internal"),
        )
        check(staged.walkTopDown().any { it.isFile }) { "No database files to preserve" }
        syncDirectory(staged)
        check(staged.renameTo(targetDir)) { "Could not commit raw database snapshot" }
        syncDirectory(crashesDir)
        crashesDir.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith('.') }
            .sortedByDescending { it.name }
            .drop(20)
            .forEach { it.deleteRecursively() }
        targetDir
    } catch (e: Exception) {
        log(TAG, "Could not preserve raw database files", throwable = e)
        null
    } finally {
        staged.deleteRecursively()
    }
}

private fun copyCrashDatabaseFiles(sourceFiles: List<File>, targetDir: File) {
    check(targetDir.mkdir())
    sourceFiles.filter(File::isFile).forEach { source ->
        val destination = File(targetDir, source.name)
        source.copyAndSync(destination)
        check(source.sha256Hash().contentEquals(destination.sha256Hash())) {
            "Raw database file changed while copying"
        }
    }
    syncDirectory(targetDir)
}
