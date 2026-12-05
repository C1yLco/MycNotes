package com.philkes.notallyx.utils.backup

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicBackupFileTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun replacesOnlyAfterVerification() {
        val target = folder.newFile("backup.zip").apply { writeText("previous") }
        commitBackupFile(target, { it.write("new".encodeToByteArray()) }) { staged ->
            assertEquals("previous", target.readText())
            assertEquals("new", staged.readText())
        }
        assertEquals("new", target.readText())
        assertEquals(listOf(target.name), folder.root.list()!!.toList())
    }

    @Test
    fun preservesExistingBackupOnWriteOrVerificationFailure() {
        val target = folder.newFile("backup.zip").apply { writeText("previous") }
        assertThrows(IOException::class.java) {
            commitBackupFile(target, {
                it.write("partial".encodeToByteArray())
                throw IOException("Write interrupted")
            }) { error("Verification must not run for an incomplete write") }
        }
        assertThrows(IOException::class.java) {
            commitBackupFile(target, { it.write("corrupt".encodeToByteArray()) }) {
                throw IOException("Verification failed")
            }
        }
        assertEquals("previous", target.readText())
        assertEquals(listOf(target.name), folder.root.list()!!.toList())
    }

    @Test
    fun neverPublishesAnInvalidFirstBackup() {
        val target = File(folder.root, "backup.zip")
        assertThrows(IOException::class.java) {
            commitBackupFile(target, { it.write("corrupt".encodeToByteArray()) }) {
                throw IOException("Verification failed")
            }
        }
        assertFalse(target.exists())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun cleansStagingOnRenameFailure() {
        val target = folder.newFolder("backup.zip")
        File(target, "existing").writeText("previous")
        assertThrows(IOException::class.java) {
            commitBackupFile(target, { it.write("new".encodeToByteArray()) }) { }
        }
        assertEquals("previous", File(target, "existing").readText())
        assertEquals(listOf(target.name), folder.root.list()!!.toList())
    }
}
