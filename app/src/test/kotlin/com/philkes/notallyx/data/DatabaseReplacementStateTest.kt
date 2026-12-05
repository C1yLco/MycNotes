package com.philkes.notallyx.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DatabaseReplacementStateTest {
    @Test
    fun freshInstallCanCreateDatabase() {
        assertEquals(DatabaseStartupAction.OPEN, decide(live = false, history = false))
    }

    @Test
    fun missingDatabaseWithHistoryCannotCreateEmptyDatabase() {
        assertEquals(DatabaseStartupAction.RECOVER, decide(live = false))
        assertEquals(
            DatabaseStartupAction.RECOVER,
            decide(live = false, history = false, encrypted = true),
        )
    }

    @Test
    fun interruptedConversionBeforeRenameKeepsLiveDatabase() {
        for (kind in listOf(null, DatabaseReplacement.ENCRYPT, DatabaseReplacement.DECRYPT)) {
            assertEquals(DatabaseStartupAction.OPEN, decide(kind, staged = true))
        }
    }

    @Test
    fun orphanStageWithoutLiveDatabaseRequiresRecovery() {
        assertEquals(
            DatabaseStartupAction.RECOVER,
            decide(live = false, staged = true, history = false),
        )
    }

    @Test
    fun conversionWithCompletedRenameFinishesPreferenceUpdate() {
        for (kind in
            listOf(
                DatabaseReplacement.ENCRYPT,
                DatabaseReplacement.DECRYPT,
                DatabaseReplacement.DECRYPT_KEEP_LOCK,
            )) {
            assertEquals(DatabaseStartupAction.FINISH, decide(kind))
            assertEquals(DatabaseStartupAction.RECOVER, decide(kind, live = false))
        }
    }

    @Test
    fun confirmedRestoreWithStagedBackupResumesEvenIfActiveFileIsMissing() {
        assertEquals(
            DatabaseStartupAction.INSTALL_RESTORE,
            decide(DatabaseReplacement.RESTORE, live = false, staged = true),
        )
        assertEquals(DatabaseStartupAction.FINISH, decide(DatabaseReplacement.RESTORE))
        assertEquals(
            DatabaseStartupAction.RECOVER,
            decide(DatabaseReplacement.RESTORE, live = false),
        )
    }

    private fun decide(
        kind: DatabaseReplacement? = null,
        live: Boolean = true,
        staged: Boolean = false,
        history: Boolean = true,
        encrypted: Boolean = false,
    ) = databaseStartupAction(kind, live, staged, history, encrypted)
}
