package com.klakcodes.paneru.detection

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.core.graphics.scale
import com.klakcodes.paneru.comic.ComicArchive
import com.klakcodes.paneru.library.ComicOpener
import com.klakcodes.paneru.library.ReadingStore
import com.klakcodes.paneru.library.db.LibraryDao
import com.klakcodes.paneru.panels.PanelDetector
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.toGrayImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDateTime
import kotlin.random.Random

/**
 * Settings → About → Developer → "Export detection test pages": writes a detection test set (see [TestPage])
 * into a new `paneru-detection-YYYY-MM-DD-HHmm` folder inside a folder the reader picks:
 *  - every page with a hand-edited layout, with the edited panels as the right answer;
 *  - up to [MAX_SAMPLES] unedited pages from comics that have been read, with what the detector finds now.
 *
 * Each page is a JPEG about [IMAGE_SIZE]px on its long side and a JSON file. Comics are read from the
 * library (in place); ones only opened with "Open with" are skipped.
 */
class DetectionExport(
    context: Context,
    private val dao: LibraryDao,
    private val opener: ComicOpener,
    private val store: ReadingStore,
) {
    data class Progress(val done: Int, val total: Int)

    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _progress = MutableStateFlow<Progress?>(null)
    /** Set while an export runs. */
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun clearNotice() {
        _notice.value = null
    }

    /** Exports into a new folder inside [tree] (from the system folder picker). */
    fun export(tree: Uri) {
        if (_progress.value != null) return
        _progress.value = Progress(0, 0)
        scope.launch {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val heldBefore = resolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
            _notice.value = try {
                // Kept for the export only, so it can finish even if Settings is closed.
                if (!heldBefore) resolver.takePersistableUriPermission(tree, flags)
                run(tree)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Detection export failed", e)
                "Couldn't export the test pages: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                if (!heldBefore) runCatching { resolver.releasePersistableUriPermission(tree, flags) }
                _progress.value = null
            }
        }
    }

    private suspend fun run(tree: Uri): String {
        val books = dao.allBooks().associateBy { it.id }
        val layouts = dao.allPageLayouts()
        val panels = dao.allLayoutPanels().groupBy { it.bookId to it.pageIndex }
        // One readable library file per comic, preferring ones still shown in the library.
        val files = dao.allFiles().filter { it.bookId != null }.sortedBy { it.hidden }.groupBy { it.bookId!! }.mapValues { it.value.first() }

        val edited = layouts.filter { it.bookId in files }.associateBy { it.bookId to it.pageIndex }
        val readBooks = books.values.filter { it.lastOpenedAt > 0 && it.id in files }.associate { it.id to it.pageCount }
        val samples = TestPage.pickSamples(readBooks, edited.keys, MAX_SAMPLES, Random(System.currentTimeMillis()))
        val skipped = layouts.count { it.bookId !in files }

        val work = (edited.keys + samples).groupBy({ it.first }, { it.second })
        val total = work.values.sumOf { it.size }
        if (total == 0) return "There are no pages to export: fix some pages with Edit panels, or read a few comics first."

        val treeDoc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val now = LocalDateTime.now()
        val folderName = "paneru-detection-%04d-%02d-%02d-%02d%02d".format(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute)
        val folder = DocumentsContract.createDocument(resolver, treeDoc, Document.MIME_TYPE_DIR, folderName)
            ?: throw FileNotFoundException("Couldn't create $folderName")
        writeText(folder, "README.txt", "text/plain", README)

        val detector = PanelDetector()
        val workDir = File(app.cacheDir, "export-pages")
        var done = 0
        var editedCount = 0
        var sampleCount = 0
        var failedComics = 0
        for ((bookId, pages) in work) {
            val book = books[bookId]
            val file = files.getValue(bookId)
            try {
                val opened = opener.fromLibrary(Uri.parse(file.uri))
                ComicArchive.open(opened.source, opened.title, workDir).use { archive ->
                    for (index in pages.sorted()) {
                        if (index >= archive.pageCount) { done++; continue }
                        val page = shrink(archive.decodePage(index, IMAGE_SIZE))
                        val layout = edited[bookId to index]
                        val test = if (layout != null) {
                            val rects = panels[bookId to index].orEmpty().sortedBy { it.position }.map { PanelRect(it.left, it.top, it.right, it.bottom) }
                            TestPage(TestPage.Kind.Edited, bookId, opened.title, index, archive.pageCount, layout.direction, rects, "")
                        } else {
                            val direction = book?.direction ?: store.lastDirection
                            val found = detector.detect(page.toGrayImage(), direction)
                            val rects = if (found.isFullPage) emptyList() else found.panels
                            TestPage(TestPage.Kind.Sample, bookId, opened.title, index, archive.pageCount, direction, rects, "")
                        }.let { it.copy(image = "${it.baseName}.jpg") }
                        writeImage(folder, test.image, page)
                        page.recycle()
                        writeText(folder, "${test.baseName}.json", "application/json", test.toJson())
                        if (test.kind == TestPage.Kind.Edited) editedCount++ else sampleCount++
                        _progress.value = Progress(++done, total)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't export pages of ${book?.title}", e)
                failedComics++
                done += pages.size
                _progress.value = Progress(done, total)
            } finally {
                workDir.deleteRecursively()
            }
        }
        return buildString {
            append("Exported $editedCount edited ${if (editedCount == 1) "page" else "pages"} and $sampleCount sample pages to $folderName.")
            if (failedComics > 0) append(" $failedComics ${if (failedComics == 1) "comic" else "comics"} couldn't be opened.")
            if (skipped > 0) append(" $skipped edited pages are in comics that aren't in the library, so they were left out.")
            append(" These are pages from your comics: keep them private.")
        }
    }

    /** Shrinks a decoded page to [IMAGE_SIZE] on its long side (decoding only halves, so it can be up to twice that). */
    private fun shrink(page: Bitmap): Bitmap {
        val factor = IMAGE_SIZE.toFloat() / maxOf(page.width, page.height)
        if (factor >= 1f) return page
        return page.scale((page.width * factor).toInt().coerceAtLeast(1), (page.height * factor).toInt().coerceAtLeast(1)).also { page.recycle() }
    }

    private fun writeImage(folder: Uri, name: String, page: Bitmap) {
        val doc = DocumentsContract.createDocument(resolver, folder, "image/jpeg", name) ?: throw FileNotFoundException(name)
        (resolver.openOutputStream(doc, "w") ?: throw FileNotFoundException(name)).use { page.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    }

    private fun writeText(folder: Uri, name: String, mime: String, text: String) {
        val doc = DocumentsContract.createDocument(resolver, folder, mime, name) ?: throw FileNotFoundException(name)
        (resolver.openOutputStream(doc, "w") ?: throw FileNotFoundException(name)).use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    private companion object {
        const val TAG = "Paneru"
        const val IMAGE_SIZE = 1600
        const val MAX_SAMPLES = 100

        val README = """
            Paneru detection test pages.

            These are pages from your own comics, for checking Paneru's panel detection on a computer
            (./gradlew detectionReport in the Paneru source). Keep them private: don't share them or put
            them in a repository.

            edited-*.json: a page you fixed with Edit panels; "panels" is your fix.
            sample-*.json: a page you never edited; "panels" is what the detector found when exported
            (empty means the page is shown whole).
        """.trimIndent() + "\n"
    }
}
