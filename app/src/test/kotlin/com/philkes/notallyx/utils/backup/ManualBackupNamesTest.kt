package com.philkes.notallyx.utils.backup

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualBackupNamesTest {
    @Test
    fun manualExportsUseProductNameAndKeepFormatExtension() {
        val timestamp = "2026-12-06_12_30_00_000"
        val id = UUID.fromString("30000000-0000-0000-0000-000000000000")
        assertEquals("MycNotes Backup ${timestamp}_$id.zip", manualBackupZipName(timestamp, id))
        assertEquals("MycNotes_Raw_Database_${timestamp}_$id.sqlite", manualRawDatabaseName(timestamp, id))
    }
}
