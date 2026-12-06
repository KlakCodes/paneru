package com.klakcodes.paneru.comic

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Copies a file the user picked (a content:// Uri) into the app's cache.
 * ZipFile needs random access to a real file, which a content Uri can't give.
 */
object ComicImporter {

    data class Imported(val file: File, val title: String)

    suspend fun copyToCache(context: Context, uri: Uri): Imported = withContext(Dispatchers.IO) {
        val name = displayName(context, uri) ?: "comic.cbz"
        val dir = File(context.cacheDir, "open").apply {
            deleteRecursively() // only the open book is kept for now
            mkdirs()
        }
        val target = File(dir, "current")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw ComicFormatException("Couldn't open that file.")
        input.use { src -> target.outputStream().use { src.copyTo(it) } }
        Imported(target, name.substringBeforeLast('.'))
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
