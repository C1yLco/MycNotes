package com.philkes.notallyx.utils.security

import com.philkes.notallyx.data.verifyContents
import java.io.File
import java.io.RandomAccessFile
import net.zetetic.database.sqlcipher.SQLiteDatabase

internal fun openCipherDatabase(
    file: File,
    key: ByteArray,
    writable: Boolean = false,
): SQLiteDatabase {
    System.loadLibrary("sqlcipher")
    val mode = if (writable) SQLiteDatabase.OPEN_READWRITE else SQLiteDatabase.OPEN_READONLY
    // Override SQLCipher's default corruption handler, which deletes the database.
    return SQLiteDatabase.openDatabase(
        file.path,
        key,
        null,
        mode or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        { _, cause ->
            throw IllegalStateException("Database corruption reported for ${file.name}", cause)
        },
        null,
    )
}

internal fun convertDatabaseFile(source: File, staged: File, key: ByteArray, encrypt: Boolean) {
    require(staged.createNewFile())
    val plaintext = if (encrypt) source else staged
    val encrypted = if (encrypt) staged else source
    val expected =
        openCipherDatabase(source, if (encrypt) byteArrayOf() else key).use {
            it.verifyContents()
        }
    // The keyed connection always uses the byte[] API. The only SQL key literal is the
    // empty key for the attached plaintext database. Keep existing SQLCipher 4 defaults.
    openCipherDatabase(encrypted, key, writable = true).use { database ->
        database.compileStatement("ATTACH DATABASE ? AS plaintext KEY ''").use {
            it.bindString(1, plaintext.path)
            it.execute()
        }
        if (encrypt) {
            database.rawExecSQL("SELECT sqlcipher_export('main', 'plaintext')")
            database.version = expected.version
        } else {
            database.rawExecSQL("SELECT sqlcipher_export('plaintext', 'main')")
            database.rawExecSQL("PRAGMA plaintext.user_version = ${expected.version}")
        }
        database.rawExecSQL("DETACH DATABASE plaintext")
    }
    openCipherDatabase(staged, if (encrypt) key else byteArrayOf()).use {
        check(it.verifyContents() == expected) {
            "Converted database row counts or schema version differ"
        }
    }
    RandomAccessFile(staged, "rw").use { it.fd.sync() }
}
