package com.philkes.notallyx.utils.backup

import java.io.File
import java.io.InputStream

internal fun stageBackupZip(
    source: InputStream,
    destination: File,
    password: String,
    requireEncrypted: Boolean = false,
) {
    var complete = false
    try {
        source.buffered().use { input ->
            destination.outputStream().buffered().use { output ->
                if (BackupCrypto.matchesMagic(input)) {
                    BackupCrypto.decrypt(input, output, password)
                } else {
                    if (requireEncrypted) throw BackupCryptoException("Expected an encrypted backup")
                    input.copyTo(output)
                }
            }
        }
        complete = true
    } finally {
        if (!complete) destination.delete()
    }
}

internal fun encryptBackupZip(source: File, destination: File, password: String) {
    source.inputStream().buffered().use { input ->
        destination.outputStream().buffered().use { output ->
            BackupCrypto.encrypt(input, output, password)
        }
    }
}
