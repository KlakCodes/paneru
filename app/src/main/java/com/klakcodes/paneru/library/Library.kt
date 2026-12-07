package com.klakcodes.paneru.library

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import android.util.LruCache
import com.klakcodes.paneru.comic.ComicFiles
import com.klakcodes.paneru.comic.ComicFormatException
import com.klakcodes.paneru.comic.ComicInspector
import com.klakcodes.paneru.comic.ComicPages
import com.klakcodes.paneru.comic.PdfPageArchive
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LibraryDao
import com.klakcodes.paneru.library.db.LibraryFileEntity
import com.klakcodes.paneru.library.db.FolderSortEntity
import com.klakcodes.paneru.library.db.LibraryEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

/**
 * The comic library: folders the reader linked (read in place, never copied or changed) and comics added
 * one at a time. Scans find new and changed comic files (CBZ, CBR, CB7, PDF, EPUB), read each once for its id, page count and cover, and
 * forget files that are gone. Reading data lives in [BookStore] and is never deleted here.
 *
 * Scans run in the app's own scope, so leaving the home screen doesn't stop them.
 */
class Library(
    context: Context,
    private val dao: LibraryDao,
    private val books: BookStore,
) {
    /** How far a scan has got. [total] is the number of files that need reading. */
    data class ScanProgress(val done: Int, val total: Int)

    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scanLock = Mutex()
    private val coverDir = File(app.filesDir, "covers")
    /** Decoded covers, limited to 16 MB (a few hundred thumbnails). */
    private val covers = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private val _scanning = MutableStateFlow<ScanProgress?>(null)
    val scanning: StateFlow<ScanProgress?> = _scanning.asStateFlow()

    /** The last thing that went wrong, for the home screen to show. */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    /** Every comic file shown in the library, with its reading data; [LibraryTree] makes folders of them. */
    val entries: Flow<List<LibraryEntry>> = dao.libraryEntries()
    val sorts: Flow<List<FolderSortEntity>> = dao.folderSorts()
    val folders: Flow<List<FolderEntity>> = dao.folders()

    fun clearProblem() = _problem.update { null }

    /** Links a folder the reader picked (a document tree Uri) and scans it. */
    fun addFolder(tree: Uri) = scope.launch {
        guarded("Couldn't link that folder") {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val name = Documents.name(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)))
            dao.insertFolder(FolderEntity(tree.toString(), name ?: "Folder", System.currentTimeMillis()))
        }
        scanNow()
    }

    /** Unlinks a folder. Its comics leave the library; the files and the reading data stay. */
    fun removeFolder(uri: String) = scope.launch {
        guarded("Couldn't unlink that folder") {
            dao.deleteFolder(uri)
            releasePermission(Uri.parse(uri))
        }
    }

    /** Adds one comic file the reader picked (with a persistable permission). */
    fun addFile(uri: Uri) = scope.launch {
        guarded("Couldn't add that comic") {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val found = Documents.find(resolver, uri) ?: throw FileNotFoundException()
            scanLock.withLock {
                val bookId = readAndRecord(found)
                    ?: throw ComicFormatException("That file isn't a comic Paneru can read (CBZ, CBR, CB7, PDF or EPUB).")
                // Adding a comic on purpose brings it back if it was removed before.
                val previous = dao.libraryFile(found.uri)?.copy(hidden = false)
                dao.upsertFile(LibraryScan.row(found, folderUri = null, bookId = bookId, previous = previous, now = System.currentTimeMillis()))
                dao.clearHideWhenFound(listOf(bookId))
            }
        }
    }

    /** Takes a comic out of the library. Comics added on their own are forgotten; ones in linked folders are hidden. */
    fun remove(bookId: String) = removeAll(listOf(bookId))

    /** Takes several comics out of the library (e.g. everything in a folder), as [remove] does with one. */
    fun removeAll(bookIds: List<String>) = scope.launch {
        guarded(if (bookIds.size == 1) "Couldn't remove that comic" else "Couldn't remove those comics") {
            for (bookId in bookIds) {
                for (file in dao.filesOf(bookId)) {
                    if (file.folderUri == null) {
                        dao.deleteFiles(listOf(file.uri))
                        releasePermission(Uri.parse(file.uri))
                    }
                }
                dao.hideBook(bookId)
            }
        }
    }

    /** Remembers how a folder is sorted. */
    fun setSort(key: FolderKey, sort: FolderSort) = scope.launch {
        guarded("Couldn't save that sort order") {
            dao.upsertSort(FolderSortEntity(key.folderUri, key.path, sort.mode, sort.descending))
        }
    }

    /** The library folder a comic file is in ([FolderKey.Top] for a comic added on its own), or null if it isn't in the library. */
    suspend fun folderOf(uri: String): FolderKey? = withContext(Dispatchers.IO) {
        val file = dao.libraryFile(uri) ?: return@withContext null
        file.folderUri?.let { FolderKey(it, file.path) } ?: FolderKey.Top
    }

    /**
     * The comic to read after [bookId] (opened from the library file [uri]): the next one in the same folder
     * by name. Null on the last one, and for comics that aren't in a linked folder.
     */
    suspend fun nextInFolder(uri: String, bookId: String): LibraryEntry? = withContext(Dispatchers.IO) {
        val file = dao.libraryFile(uri) ?: return@withContext null
        val folderUri = file.folderUri ?: return@withContext null
        LibraryTree.nextByName(dao.entriesIn(folderUri, file.path), bookId)
    }

    /** Scans every linked folder and added comic in the background. Does nothing if a scan is already running. */
    fun scan() {
        if (scanLock.isLocked) return
        scope.launch { scanNow() }
    }

    private suspend fun scanNow() = scanLock.withLock {
        try {
            // Gather the work first, so the progress bar knows the total.
            val work = mutableListOf<Triple<LibraryScan.Found, String?, LibraryFileEntity?>>()
            for (folder in dao.folderList()) {
                val found = try {
                    listComics(Uri.parse(folder.uri))
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // Unplugged SD card, revoked permission...: leave the folder's comics as they are.
                    Log.w(TAG, "Couldn't list ${folder.name}", e)
                    _problem.value = "Couldn't read the folder \"${folder.name}\". Is it still there?"
                    continue
                }
                val existing = dao.filesIn(folder.uri)
                val plan = LibraryScan.plan(existing, found, hasCover = { coverFile(it).exists() })
                if (plan.remove.isNotEmpty()) dao.deleteFiles(plan.remove)
                val known = existing.associateBy { it.uri }
                for (f in plan.moved) dao.upsertFile(LibraryScan.moved(f, known.getValue(f.uri)))
                plan.inspect.forEach { work += Triple(it, folder.uri, known[it.uri]) }
            }
            for (file in dao.singleFiles()) {
                val now = Documents.find(resolver, Uri.parse(file.uri))
                when {
                    now == null -> {
                        dao.deleteFiles(listOf(file.uri))
                        releasePermission(Uri.parse(file.uri))
                    }
                    now.size != file.size || now.lastModified != file.lastModified ||
                        (file.bookId != null && !coverFile(file.bookId).exists()) -> work += Triple(now, null, file)
                }
            }

            // Comics removed in a restored backup stay out of the library when their files first turn up.
            val toHide = dao.hideWhenFound().toHashSet()
            val hidden = HashSet<String>()

            _scanning.value = ScanProgress(0, work.size)
            work.forEachIndexed { i, (found, folderUri, previous) ->
                val bookId = try {
                    readAndRecord(found)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Couldn't read ${found.name}", e)
                    null
                }
                val hide = previous == null && bookId != null && bookId in toHide
                dao.upsertFile(LibraryScan.row(found, folderUri, bookId, previous, hideIfNew = hide, now = System.currentTimeMillis()))
                if (hide) hidden += bookId!!
                _scanning.value = ScanProgress(i + 1, work.size)
            }
            if (hidden.isNotEmpty()) dao.clearHideWhenFound(hidden.toList())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Scan failed", e)
            _problem.value = "Couldn't finish looking for comics: ${e.message}"
        } finally {
            _scanning.value = null
        }
    }

    /** Reads a comic file once: records the comic and saves its cover. Returns its id, or null if it isn't a comic. */
    private suspend fun readAndRecord(found: LibraryScan.Found): String? {
        val inspection = inspect(Uri.parse(found.uri), found.size)
        if (inspection.pageCount == 0) return null
        books.withLock { it.scanned(inspection.id, ComicPages.titleFromFileName(found.name), inspection.pageCount) }
        saveCover(inspection.id, inspection.cover)
        return inspection.id
    }

    /** Reads a comic in place (see [ComicFiles]): hashes it for its id, and reads its first page. */
    private fun inspect(uri: Uri, size: Long): ComicInspector.Inspection {
        val workDir = File(app.cacheDir, "inspect")
        return ComicInspector.inspect(ComicFiles.open(app, uri, size), workDir, PdfPageArchive.opener)
    }

    // --- Covers: the first page, shrunk to a thumbnail and kept in filesDir/covers/<bookId>.jpg ---

    fun coverFile(bookId: String) = File(coverDir, "$bookId.jpg")

    /** Goes up by one whenever a cover is saved, so the grid knows to look again. */
    private val _coverVersion = MutableStateFlow(0)
    val coverVersion: StateFlow<Int> = _coverVersion.asStateFlow()

    /** The cover for a comic, or null if it has none (yet). Call from a background thread. */
    fun loadCover(bookId: String): Bitmap? {
        covers.get(bookId)?.let { return it }
        val file = coverFile(bookId)
        if (!file.exists() || file.length() == 0L) return null // missing, or marked as impossible
        return BitmapFactory.decodeFile(file.path)?.also { covers.put(bookId, it) }
    }

    private fun saveCover(bookId: String, image: ByteArray?) {
        val file = coverFile(bookId)
        if (file.length() > 0) return // same id, same contents: the cover can't have changed
        coverDir.mkdirs()
        val thumb = image?.let(::thumbnail)
        val tmp = File(coverDir, "$bookId.tmp")
        if (thumb == null) {
            // Leave an empty marker, so scans don't keep re-reading a comic whose first page can't be shown.
            Log.w(TAG, "No cover for $bookId: its first page couldn't be decoded")
            tmp.writeBytes(ByteArray(0))
        } else {
            tmp.outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
        if (!tmp.renameTo(file)) tmp.delete()
        _coverVersion.update { it + 1 }
    }

    /** The page shrunk to [COVER_WIDTH] wide, or null if it can't be decoded. */
    private fun thumbnail(image: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= COVER_WIDTH) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(image, 0, image.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val height = (decoded.height.toLong() * COVER_WIDTH / decoded.width).toInt().coerceAtLeast(1)
        return if (decoded.width > COVER_WIDTH) Bitmap.createScaledBitmap(decoded, COVER_WIDTH, height, true) else decoded
    }

    // --- Storage Access Framework helpers ---

    /** Every comic file (CBZ, CBR, CB7, PDF, EPUB) under a linked folder, including subfolders (but not hidden ones), with its folder path. */
    private fun listComics(tree: Uri): List<LibraryScan.Found> {
        val found = mutableListOf<LibraryScan.Found>()
        // Each folder to list: its document id, how deep it is, and its path from the linked folder.
        val pending = ArrayDeque<Triple<String, Int, String>>()
        pending += Triple(DocumentsContract.getTreeDocumentId(tree), 0, "")
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
        while (pending.isNotEmpty()) {
            val (parent, depth, path) = pending.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            val cursor = resolver.query(children, columns, null, null, null)
                ?: throw FileNotFoundException(children.toString())
            cursor.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(".")) continue
                    if (c.getString(2) == Document.MIME_TYPE_DIR) {
                        if (depth < MAX_DEPTH) pending += Triple(id, depth + 1, if (path.isEmpty()) name else "$path/$name")
                    } else if (ComicPages.isComicFile(name)) {
                        found += LibraryScan.Found(
                            uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                            name = name,
                            size = if (c.isNull(3)) -1 else c.getLong(3),
                            lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                            path = path,
                        )
                    }
                }
            }
        }
        return found
    }

    private fun releasePermission(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    private suspend fun guarded(message: String, block: suspend () -> Unit) {
        try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, message, e)
            _problem.value = if (e is ComicFormatException) e.message else "$message."
        }
    }

    private companion object {
        const val TAG = "Paneru"
        const val COVER_WIDTH = 300
        const val MAX_DEPTH = 8
    }
}
