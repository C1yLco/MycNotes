package com.philkes.notallyx.data

internal enum class DatabaseReplacement {
    ENCRYPT,
    DECRYPT,
    DECRYPT_KEEP_LOCK,
    RESTORE,
}

internal enum class DatabaseStartupAction {
    OPEN,
    FINISH,
    INSTALL_RESTORE,
    RECOVER,
}

internal fun databaseStartupAction(
    replacement: DatabaseReplacement?,
    liveExists: Boolean,
    stagedExists: Boolean,
    hasRecoveryFiles: Boolean,
    expectsEncryption: Boolean,
): DatabaseStartupAction =
    when {
        replacement == DatabaseReplacement.RESTORE && stagedExists ->
            DatabaseStartupAction.INSTALL_RESTORE
        !liveExists &&
            (replacement != null || stagedExists || hasRecoveryFiles || expectsEncryption) ->
            DatabaseStartupAction.RECOVER
        replacement != null && !stagedExists -> DatabaseStartupAction.FINISH
        else -> DatabaseStartupAction.OPEN
    }
