package com.klakcodes.paneru.comic

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Copies a comic the user picked (a content:// Uri) into the app's own storage.
 * ZipFile needs random access to a real file, which a content Uri can't give, and keeping the copy
 * in filesDir (not the cache, which Android may clear) lets the app reopen it after a restart.
 * Only the most recent comic is kept for now.
 */
object ComicImporter {

    /** [id] is a hash of the file's contents, so the same comic gets the same id wherever it comes from. */
    data class Imported(val id: String, val file: File, val title: String)

    /** Where the current comic is kept. */
    fun currentFile(context: Context) = File(File(context.filesDir, "library"), "current.cbz")

    suspend fun import(context: Context, uri: Uri): Imported = withContext(Dispatchers.IO) {
        val name = displayName(context, uri) ?: "comic.cbz"
        val target = currentFile(context)
        val dir = target.parentFile!!.apply { mkdirs() }
        val incoming = File(dir, "incoming.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri)
                ?: throw ComicFormatException("Couldn't open that file.")
            DigestInputStream(input, digest).use { src -> incoming.outputStream().use { src.copyTo(it) } }

            // Check it's a readable comic before it replaces the one kept for "Continue reading".
            ComicArchive.open(incoming, name).close()
            if (!incoming.renameTo(target)) {
                incoming.copyTo(target, overwrite = true)
            }

            File(context.cacheDir, "open").deleteRecursively() // where version 0.1.0 kept its copy
            val id = digest.digest().take(8).joinToString("") { "%02x".format(it) }
            Imported(id, target, name.substringBeforeLast('.'))
        } finally {
            incoming.delete()
        }
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
