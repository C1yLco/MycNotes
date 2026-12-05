package com.philkes.notallyx.utils.backup

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import com.philkes.notallyx.data.BackupOpenHelperFactory
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.NotallyDatabase.Companion.DATABASE_NAME
import com.philkes.notallyx.data.verifyContents
import com.philkes.notallyx.utils.SUBFOLDER_AUDIOS
import com.philkes.notallyx.utils.SUBFOLDER_FILES
import com.philkes.notallyx.utils.SUBFOLDER_IMAGES
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import net.lingala.zip4j.ZipFile

internal fun ZipFile.verifyManifest(required: Boolean = false): BackupManifest? {
    val header = getFileHeader(BACKUP_MANIFEST)
    if (header == null) {
        if (required || comment == MANIFEST_COMMENT) throw IOException("Backup manifest missing")
        return null
    }
    // Bound allocation even when reading a malformed or deliberately compressed manifest.
    val limit = 16 * 1024 * 1024
    if (header.uncompressedSize !in 1L..limit.toLong()) throw IOException("Invalid manifest size")
    val bytes = ByteArray(header.uncompressedSize.toInt())
    getInputStream(header).use { input ->
        DataInputStream(input).readFully(bytes)
        if (input.read() != -1) throw IOException("Invalid manifest size")
    }
    val manifest = BackupManifest.decode(bytes)
    val names = fileHeaders.filterNot { it.isDirectory }.map { it.fileName }
    if (names.map { it.lowercase() }.distinct().size != names.size) {
        throw IOException("Duplicate backup entries")
    }
    val attachmentFolders = setOf(SUBFOLDER_IMAGES, SUBFOLDER_FILES, SUBFOLDER_AUDIOS)
    if (manifest.attachments.keys.any { it.substringBefore('/') !in attachmentFolders }) {
        throw IOException("Unexpected backup attachment directory")
    }
    manifest.verify(DATABASE_NAME, names.toSet()) { getInputStream(getFileHeader(it)) }
    return manifest
}

internal fun File.databaseVersionAndCount(): Pair<Int, Int> =
    SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
        val count = database.rawQuery("SELECT count(*) FROM BaseNote", null).use {
            check(it.moveToFirst())
            it.getInt(0)
        }
        database.version to count
    }

internal fun File.checkBackupDatabase() {
    SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
        database.rawQuery("PRAGMA integrity_check", null).use {
            check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext()) {
                "Backup database integrity check failed"
            }
        }
    }
}

internal fun File.verifyBackupDatabase(manifest: BackupManifest?) {
    checkBackupDatabase()
    if (manifest != null) {
        val (version, count) = databaseVersionAndCount()
        manifest.verifyDatabase(count, version)
        check(scanBackupAttachments(this) == manifest.attachments.keys) {
            "Backup is missing attachments referenced by its notes"
        }
    }
}

internal fun ContextWrapper.validateRestoreSchema(database: File) {
    val staged =
        NotallyDatabase.builderForPath(this, database.path)
            .openHelperFactory(BackupOpenHelperFactory(this))
            .build()
    try {
        staged.openHelper.writableDatabase.verifyContents()
    } finally {
        staged.close()
    }
}
