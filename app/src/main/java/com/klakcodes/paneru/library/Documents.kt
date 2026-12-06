package com.klakcodes.paneru.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns

/** Looking up documents through the Storage Access Framework. */
internal object Documents {

    /** A single document's name, size and last change, or null if it's gone or can no longer be read. */
    fun find(resolver: ContentResolver, uri: Uri): LibraryScan.Found? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { c ->
                if (!c.moveToFirst()) return@use null
                LibraryScan.Found(
                    uri = uri.toString(),
                    name = c.getString(0) ?: "comic.cbz",
                    size = if (c.isNull(1)) -1 else c.getLong(1),
                    // Not every provider has this column (Open with Uris often don't): 0 when it's missing.
                    lastModified = c.getColumnIndex(Document.COLUMN_LAST_MODIFIED).let { if (it < 0 || c.isNull(it)) 0 else c.getLong(it) },
                )
            }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null // some providers throw this for documents that no longer exist
    }

    /** Just the display name. */
    fun name(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}
