package com.philkes.notallyx.utils.backup.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteBackupRetentionTest {
    @Test
    fun keepsNewestBackupsAndIgnoresOtherFilesAndInstallations() {
        val published = backup(5)
        val secondNewest = backup(4)
        val old = backup(3)
        val oldest = backup(1)
        val listing = listOf(
            oldest,
            backup(2, "22222222-2222-2222-2222-222222222222"),
            RemoteBackup("MycNotes-upload-test.partial", 100),
            secondNewest,
            RemoteBackup("personal.zip", 100),
            old,
            old,
            published,
        )
        assertEquals(listOf(old, oldest), expiredRemoteBackups(listing, published, 2))
    }

    @Test
    fun neverDeletesWhenPublicationIsMissingOrWouldBePruned() {
        val newer = backup(5)
        val published = backup(3)
        val older = backup(1)
        assertTrue(expiredRemoteBackups(listOf(newer, older), published, 1).isEmpty())
        assertTrue(expiredRemoteBackups(listOf(newer, published, older), published, 1).isEmpty())
        assertTrue(
            expiredRemoteBackups(listOf(published.copy(size = 1), older), published, 1).isEmpty()
        )
    }

    private fun backup(day: Int, owner: String = "11111111-1111-1111-1111-111111111111") =
        RemoteBackup(
            "MycNotes-backup-2026120${day}000000000_${owner}_" +
                "33333333-3333-3333-3333-333333333333_${"a".repeat(64)}.zip",
            100,
        )
}
