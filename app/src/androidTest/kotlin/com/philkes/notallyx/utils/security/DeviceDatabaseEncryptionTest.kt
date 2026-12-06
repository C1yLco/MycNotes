package com.philkes.notallyx.utils.security

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase as PlatformSQLite
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.NotallyDatabase.Companion.setupEncryption
import com.philkes.notallyx.data.migratePlaintextDatabase
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import java.io.File
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceDatabaseEncryptionTest {
    @get:Rule val temp = TemporaryFolder()

    private val context =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ContextWrapper

    @Test
    fun newRoomDatabaseIsEncryptedBeforeFirstWriteAndReopensWithoutPrompt() {
        val file = File(temp.newFolder(), "notes.sqlite")
        val preferences = NotallyXPreferences.getInstance(context)
        val originalBiometricLock = preferences.biometricLock.value
        fun open() =
            NotallyDatabase.builderForPath(context, file.path)
                .setupEncryption(context, preferences, file = file, legacyEncryption = false)
                .build()

        val created = open()
        try {
            val store = created.openHelper.writableDatabase
            store.execSQL("CREATE TABLE IF NOT EXISTS EncryptedTest (body TEXT)")
            store.execSQL("INSERT INTO EncryptedTest VALUES (?)", arrayOf(MARKER))
            assertTrue(file.isEncryptedDatabase(context))
            assertFalse(file.readBytes().decodeToString().contains(MARKER))
            val wal = File(file.path + "-wal")
            if (wal.exists()) assertFalse(wal.readBytes().decodeToString().contains(MARKER))
        } finally {
            created.close()
        }

        val reopened = open()
        try {
            reopened.openHelper.readableDatabase.query("SELECT body FROM EncryptedTest").use {
                assertTrue(it.moveToFirst())
                assertEquals(MARKER, it.getString(0))
            }
        } finally {
            reopened.close()
        }
        assertEquals(originalBiometricLock, preferences.biometricLock.value)
    }

    @Test
    fun legacyPlaintextCheckpointKeepsCommittedWalAndTrashRows() {
        val dir = temp.newFolder()
        val original = File(dir, "old-live")
        val migrationTarget = File(dir, "old-crashed")
        val trashMarker = "Draft and trash are private"
        PlatformSQLite.openOrCreateDatabase(original, null).use { db ->
            db.execSQL("CREATE TABLE BaseNote (body TEXT, folder TEXT)")
            db.execSQL("CREATE TABLE Label (value TEXT)")
            db.enableWriteAheadLogging()
            db.rawQuery("PRAGMA wal_autocheckpoint=0", null).close()
            db.execSQL("INSERT INTO BaseNote VALUES (?, 'NOTES')", arrayOf(MARKER))
            db.execSQL("INSERT INTO BaseNote VALUES (?, 'DELETED')", arrayOf(trashMarker))
            db.execSQL("INSERT INTO Label VALUES ('my label')")
            original.copyTo(migrationTarget)
            val journal = File(original.path + "-wal")
            assertTrue(journal.length() > 0)
            journal.copyTo(File(migrationTarget.path + "-wal"))
        }
        val key = ByteArray(32) { it.toByte() }
        migratePlaintextDatabase(context, migrationTarget, key)
        assertTrue(migrationTarget.isEncryptedDatabase(context))
        assertFalse(File(migrationTarget.path + "-wal").exists())
        assertFalse(File(migrationTarget.path + ".device-encryption").exists())
        openCipherDatabase(migrationTarget, key).use { db ->
            db.rawQuery("SELECT body FROM BaseNote ORDER BY rowid", null).use {
                assertTrue(it.moveToNext())
                assertEquals(MARKER, it.getString(0))
                assertTrue(it.moveToNext())
                assertEquals(trashMarker, it.getString(0))
            }
        }
        val firstPass = migrationTarget.readBytes()
        migratePlaintextDatabase(context, migrationTarget, key)
        assertArrayEquals(firstPass, migrationTarget.readBytes())
    }

    @Test
    fun verificationFailureDoesNotReplaceOriginalDatabase() {
        val file = File(temp.newFolder(), "not-a-notes-db")
        PlatformSQLite.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE KeepMe (value TEXT)")
            db.execSQL("INSERT INTO KeepMe VALUES (?)", arrayOf(MARKER))
        }
        val failure = runCatching {
            migratePlaintextDatabase(context, file, ByteArray(32) { it.toByte() })
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(file.isUnencryptedDatabase(context))
        PlatformSQLite.openDatabase(file.path, null, PlatformSQLite.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT value FROM KeepMe", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(MARKER, it.getString(0))
            }
        }
        assertFalse(File(file.path + ".device-encryption").exists())
    }

    @Test
    fun attachmentWritesAndMigrationEncryptFilesByDefault() {
        val prefix = UUID.randomUUID().toString()
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("$prefix-$name", mode)
        }
        val directory = temp.newFolder()
        val legacy = File(directory, "legacy-file").apply { writeText(MARKER) }
        val new = File(directory, "new-file")
        try {
            assertTrue(AttachmentStorage.isEnabled(isolated))
            AttachmentStorage.write(isolated, new, MARKER.byteInputStream())
            AttachmentStorage.convert(isolated, legacy)
            for (file in listOf(new, legacy)) {
                assertTrue(file.inputStream().buffered().use(AttachmentCipher::hasHeader))
                assertEquals(MARKER, AttachmentStorage.open(file).bufferedReader().use { it.readText() })
            }
        } finally {
            context.deleteSharedPreferences("$prefix-attachment_encryption")
        }
    }

    companion object {
        private const val MARKER = "Sensitive database plaintext marker"
    }
}
