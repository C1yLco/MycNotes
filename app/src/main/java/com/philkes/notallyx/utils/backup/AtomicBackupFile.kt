package com.philkes.notallyx.utils.backup

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal fun commitBackupFile(
    target: File,
    write: (FileOutputStream) -> Unit,
    verify: (File) -> Unit,
) {
    val destination = target.absoluteFile
    val temporary = File.createTempFile(".backup-", ".partial", destination.parentFile)
    try {
        FileOutputStream(temporary).use {
            write(it)
            it.flush()
            it.fd.sync()
        }
        verify(temporary)
        if (!temporary.renameTo(destination)) {
            throw IOException("Could not commit backup to '$destination'")
        }
    } finally {
        temporary.delete()
    }
}
