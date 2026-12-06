package com.philkes.notallyx.utils.backup

import java.util.UUID

// User-facing SAF export names only. These are not used for recovery or periodic retention.
internal fun manualRawDatabaseName(timestamp: String, id: UUID) =
    "MycNotes_Raw_Database_${timestamp}_$id.sqlite"

internal fun manualBackupZipName(timestamp: String, id: UUID) =
    "MycNotes Backup ${timestamp}_$id.zip"
