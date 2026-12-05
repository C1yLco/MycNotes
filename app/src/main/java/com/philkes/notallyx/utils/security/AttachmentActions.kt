package com.philkes.notallyx.utils.security

import android.app.Application
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.utils.resolveAttachmentFile
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun ComponentActivity.runAttachmentAction(action: suspend () -> Unit) {
    lifecycleScope.launch {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Attachment", "Attachment action failed", e)
            showToast(R.string.attachment_access_failed)
        }
    }
}

internal fun Application.requireAttachment(folder: String, name: String): File =
    checkNotNull(resolveAttachmentFile(folder, name)?.takeIf { it.isFile })

internal suspend fun ComponentActivity.prepareAttachmentShare(folder: String, name: String): Uri =
    withContext(Dispatchers.IO) {
        AttachmentStorage.shareUri(application, application.requireAttachment(folder, name))
    }

internal suspend fun ComponentActivity.saveAttachment(folder: String, name: String, uri: Uri) {
    withContext(Dispatchers.IO) {
        val file = application.requireAttachment(folder, name)
        // Validate the complete attachment before writing to the user-selected document.
        val descriptor = AttachmentStorage.openDescriptor(application, file)
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { source ->
            requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { output ->
                source.copyTo(output)
            }
        }
    }
}
