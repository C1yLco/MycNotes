package com.philkes.notallyx.utils.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SqlCipherVersionUpgradeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixture = File(context.noBackupFilesDir, "sqlcipher-upgrade.sqlite")

    @Test
    fun createsFixtureWithOldLibrary() {
        requireFixtureMode()
        assertTrue(fixture.createNewFile())
        openCipherDatabase(fixture, fixtureKey(), writable = true).use { db ->
            db.rawQuery("PRAGMA cipher_version", null).use {
                assertTrue(it.moveToFirst())
                // Android AAR 4.19.1 ships SQLCipher core 4.19.0.
                val version = it.getString(0)
                assertTrue("Expected old SQLCipher core, got $version", version.startsWith("4.19.0"))
            }
            db.execSQL("CREATE TABLE BaseNote (body TEXT)")
            db.execSQL("INSERT INTO BaseNote VALUES (?)", arrayOf(OLD))
        }
        assertFalse(fixture.readBytes().decodeToString().contains(OLD))
    }

    @Test
    fun newLibraryReadsAndWritesOldEncryptedFixture() {
        requireFixtureMode()
        assertTrue(fixture.isFile)
        openCipherDatabase(fixture, fixtureKey(), writable = true).use { db ->
            db.rawQuery("PRAGMA cipher_version", null).use {
                assertTrue(it.moveToFirst())
                val version = it.getString(0)
                assertTrue("Expected new SQLCipher core, got $version", version.startsWith("4.21.0"))
            }
            db.rawQuery("SELECT body FROM BaseNote", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(OLD, it.getString(0))
            }
            db.execSQL("INSERT INTO BaseNote VALUES (?)", arrayOf(NEW))
        }
        openCipherDatabase(fixture, fixtureKey()).use { db ->
            db.rawQuery("SELECT body FROM BaseNote ORDER BY rowid", null).use {
                assertTrue(it.moveToNext())
                assertEquals(OLD, it.getString(0))
                assertTrue(it.moveToNext())
                assertEquals(NEW, it.getString(0))
            }
        }
        assertFalse(fixture.readBytes().decodeToString().contains(NEW))
    }

    private fun requireFixtureMode() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cipherUpgradeFixture") == "true")
    }

    // Public synthetic test key, never used to protect user data.
    private fun fixtureKey() = ByteArray(32) { it.toByte() }

    companion object {
        private const val OLD = "Synthetic old SQLCipher note"
        private const val NEW = "Synthetic new SQLCipher note"
    }
}
