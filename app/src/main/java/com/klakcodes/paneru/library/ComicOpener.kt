package com.klakcodes.paneru.library

import android.content.Context
import android.net.Uri
import com.klakcodes.paneru.comic.ComicFiles
import com.klakcodes.paneru.comic.ComicPages
import com.klakcodes.paneru.comic.ComicSource
import com.klakcodes.paneru.comic.ComicSources
import com.klakcodes.paneru.comic.FileChannelSource
import com.klakcodes.paneru.comic.PageArchives
import com.klakcodes.paneru.comic.PdfPageArchive
import com.klakcodes.paneru.library.db.LibraryDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Finds a comic's bytes for the reader.
 *
 * - **Library comics** (in a linked folder, or added on their own) are read in place from their document,
 *   which Paneru has a lasting permission for. No copy, unless the provider can't seek (see [ComicFiles]).
 *   The comic's id comes from the last scan when the file hasn't changed since, so opening doesn't read the
 *   whole file just to hash it.
 * - **"Open with" comics** come with a permission that ends when the app does, so they're copied into the
 *   app (one at a time, in [keptCopy]) for "Continue reading" to work after a restart.
 */
class ComicOpener(context: Context, private val dao: LibraryDao) {

    /** An opened comic: [source] is its bytes (the caller closes it); [libraryUri] is null for "Open with" copies. */
    class Opened(val id: String, val title: String, val source: ComicSource, val libraryUri: String?)

    private val app = context.applicationContext
    private val resolver = app.contentResolver

    /** The kept copy of the last "Open with" comic. */
    val keptCopy: File get() = File(File(app.filesDir, "opened"), "comic")

    /** Opens a library comic in place. */
    suspend fun fromLibrary(uri: Uri): Opened = withContext(Dispatchers.IO) {
        val row = dao.libraryFile(uri.toString())
        val now = Documents.find(resolver, uri)
        val source = ComicFiles.open(app, uri, now?.size)
        try {
            val unchanged = row?.bookId != null && now != null && row.size == now.size && row.lastModified == now.lastModified
            val id = if (unchanged) row!!.bookId!! else ComicSources.hash(source)
            Opened(id, ComicPages.titleFromFileName(now?.name ?: row?.name ?: "comic"), source, uri.toString())
        } catch (e: Exception) {
            source.close()
            throw e
        }
    }

    /**
     * Copies a comic handed over by "Open with" into the app, hashing it on the way, and opens the copy. The
     * previous kept copy is only replaced once the new one is known to open.
     */
    suspend fun fromOpenWith(uri: Uri): Opened = withContext(Dispatchers.IO) {
        val name = Documents.name(resolver, uri) ?: "comic.cbz"
        val target = keptCopy
        val dir = target.parentFile!!.apply { mkdirs() }
        val incoming = File(dir, "incoming.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
            DigestInputStream(input, digest).use { src -> incoming.outputStream().use { src.copyTo(it) } }
            PageArchives.open(incoming, File(app.cacheDir, "pages-check"), PdfPageArchive.opener).close()
            if (!incoming.renameTo(target)) incoming.copyTo(target, overwrite = true)
            Opened(ComicPages.idFromSha256(digest.digest()), ComicPages.titleFromFileName(name), FileChannelSource.of(target), null)
        } finally {
            incoming.delete()
        }
    }

    /** Reopens the kept "Open with" copy, or null if there isn't one. */
    fun fromKeptCopy(id: String, title: String): Opened? {
        val file = keptCopy
        if (!file.exists()) return null
        return Opened(id, title, FileChannelSource.of(file), null)
    }

    /** Deletes the kept "Open with" copy, once "Continue reading" no longer needs it. */
    fun deleteKeptCopy() {
        keptCopy.delete()
    }

    /**
     * Tidies up after earlier versions and runs: 0.1.0 copied every comic to `library/current.cbz`, which
     * becomes the kept copy (so "Continue reading" still works) until a library comic is opened; temporary
     * copies left in the cache are deleted.
     */
    fun tidyUp() {
        val old = File(File(app.filesDir, "library"), "current.cbz")
        if (old.exists()) {
            keptCopy.parentFile!!.mkdirs()
            if (keptCopy.exists() || !old.renameTo(keptCopy)) old.delete()
        }
        File(app.filesDir, "library").let { if (it.isDirectory && it.list().isNullOrEmpty()) it.delete() }
        File(app.cacheDir, "open").deleteRecursively() // where 0.1.0 kept a copy before that
        File(app.cacheDir, "pages-check").deleteRecursively()
        ComicFiles.deleteOldCopies(app)
    }
}
