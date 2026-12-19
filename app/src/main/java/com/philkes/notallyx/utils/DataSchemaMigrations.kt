package com.philkes.notallyx.utils

import android.app.Application
import android.content.ContextWrapper
import android.database.sqlite.SQLiteBlobTooBigException
import androidx.room.withTransaction
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.dao.BaseNoteDao.Companion.MAX_BODY_CHAR_LENGTH
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.NoteSplitUtils.splitOversizedExistingNoteForMigration
import com.philkes.notallyx.utils.security.isEncryptedDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "DataSchemaMigrations"

internal val Application.oversizedRepairMarker get() = java.io.File(noBackupFilesDir, "pending-note-repair")

const val LATEST_DATA_SCHEMA = 3

class MigrationResult(val didWork: Boolean, val showBiometricWarning: Boolean = false)

/**
 * Runs pending data schema migrations synchronously and reports progress via [onProgressTitle].
 * Returns [MigrationResult] indicating if any migration work was executed and if a biometric
 * warning should be shown.
 */
suspend fun Application.runMigrations(onProgressTitle: (Int) -> Unit = {}): MigrationResult {
    val preferences = NotallyXPreferences.getInstance(this)
    val dataSchemaId = preferences.dataSchemaId.value
    var newDataSchemaId = dataSchemaId
    var didWork = false
    var showBiometricWarning = false

    withContext(Dispatchers.IO) {
        if (dataSchemaId < 1) {
            onProgressTitle(com.philkes.notallyx.R.string.migration_moving_attachments)
            moveAttachments(preferences)
            newDataSchemaId = 1
            didWork = true
        }
        if (newDataSchemaId < 2 || oversizedRepairMarker.exists()) {
            onProgressTitle(com.philkes.notallyx.R.string.migration_splitting_notes)
            splitOversizedNotes()
            oversizedRepairMarker.delete()
            newDataSchemaId = maxOf(newDataSchemaId, 2)
            didWork = true
        }
        if (newDataSchemaId < 3) {
            val dbFile = NotallyDatabase.getCurrentDatabaseFile(this@runMigrations)
            if (
                preferences.isLockEnabled &&
                    (preferences.biometricLockEncryptsDb.value || !preferences.hasDeviceDatabaseKey()) &&
                    dbFile.isEncryptedDatabase(this@runMigrations)
            ) {
                preferences.biometricLockEncryptsDb.save(true)
                showBiometricWarning = true
            }
            newDataSchemaId = 3
            didWork = true
        }
        if (didWork) {
            preferences.setDataSchemaId(newDataSchemaId)
        }
    }
    return MigrationResult(didWork, showBiometricWarning)
}

private fun Application.moveAttachments(preferences: NotallyXPreferences) {
    val toPrivate = !preferences.dataInPublicFolder.value
    val destination = if (toPrivate) "private" else "public"
    log(TAG, "Running migration 1: Moving attachments to $destination folder")
    val (moved, failed) = migrateAllAttachments(toPrivate)
    log(
        TAG,
        "Migration 1 finished. Moved $moved notes to $destination folder. Failed to move $failed notes.",
    )
}

/**
 * Migration 2 Split existing notes whose body exceeds the newly introduced MAX_BODY_SIZE_MB limit.
 * If a note is too long, create additional notes with the remaining text and append a link at the
 * end of each truncated note that points to the next note. The link text is included in the body
 * and must also fit within the size limit.
 */
suspend fun Application.splitOversizedNotes() {
    log(
        TAG,
        "Running migration 2: Splitting notes exceeding the body size limit (limit: $MAX_BODY_CHAR_LENGTH characters)",
    )

    // Obtain a direct DB instance matching current storage location
    val db = NotallyDatabase.getDatabase(this@splitOversizedNotes as ContextWrapper).value!!
    val dao = db.getBaseNoteDao()

    // ID-first to avoid loading huge rows into a single cursor; repair per-row if needed
    val ids = dao.getAllIds()
    var affected = 0
    var repaired = 0
    ids.forEach { id ->
        db.withTransaction {
            val original = try {
                dao.get(id)
            } catch (e: SQLiteBlobTooBigException) {
                // Read UTF-8 bytes without a CursorWindow-sized row. Empty the body only
                // inside this transaction to fetch metadata; any failure rolls it back.
                val bytes = java.io.ByteArrayOutputStream()
                while (true) {
                    val chunk = dao.bodyChunk(id, bytes.size() + 1)
                    if (chunk.isEmpty()) break
                    bytes.write(chunk)
                }
                val body = bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
                if (body.length <= MAX_BODY_CHAR_LENGTH) throw e
                dao.truncateBody(id, 0)
                val metadata = checkNotNull(dao.get(id))
                check(metadata.type == Type.NOTE)
                repaired++
                metadata.copy(body = body)
            } ?: return@withTransaction
            if (original.type == Type.NOTE && original.body.length > MAX_BODY_CHAR_LENGTH) {
                splitOversizedExistingNoteForMigration(original, dao)
                affected++
            }
        }
    }

    log(TAG, "Migration 2 finished. Processed $affected oversized notes. Repaired rows: $repaired")
}
