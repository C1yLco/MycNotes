package com.philkes.notallyx.utils.security

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.philkes.notallyx.utils.SUBFOLDER_IMAGES
import com.philkes.notallyx.utils.resolveAttachmentFile
import java.io.FileNotFoundException

internal fun Context.attachmentImageUri(name: String): Uri =
    Uri.Builder()
        .scheme("content")
        .authority("$packageName.attachment-reader")
        .appendPath(name)
        .build()

/** Private, seekable image access for Glide and the tiled image viewer. */
class AttachmentProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val name = uri.pathSegments.singleOrNull()
        if (mode != "r" || name == null || '/' in name || '\\' in name || name in setOf(".", "..")) {
            throw FileNotFoundException()
        }
        val application = requireNotNull(context).applicationContext as ContextWrapper
        try {
            val file = application.resolveAttachmentFile(SUBFOLDER_IMAGES, name)
                ?: throw FileNotFoundException()
            return AttachmentStorage.openDescriptor(application, file)
        } catch (e: Exception) {
            throw FileNotFoundException("Could not open attachment").apply { initCause(e) }
        }
    }

    override fun getType(uri: Uri) = "image/*"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0
}
