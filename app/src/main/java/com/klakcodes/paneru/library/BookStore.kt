package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.db.LayoutRows
import com.klakcodes.paneru.library.db.LibraryDao
import com.klakcodes.paneru.panels.ReadingDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Everything kept per comic, in Room: title, reading direction, page and panel, when it was last opened,
 * whether it was read to the end, two-page view and its pairing, and hand-edited panel layouts. App-wide settings stay in [ReadingStore].
 *
 * Writes go through one lock, in the order they were asked for, so a slow write can never land after a
 * newer one. The first call imports data from before Room, if [legacy] has any.
 */
class BookStore(
    private val dao: LibraryDao,
    private val legacy: LegacySource? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** A comic as it was left: its direction (null if never chosen), position and hand-edited layouts by page. */
    data class OpenedBook(
        val direction: ReadingDirection?,
        val page: Int,
        val panel: Int,
        val layouts: Map<Int, SavedLayout>,
        /** Read to the end before. */
        val finished: Boolean = false,
        /** Two-page view, and whether its pairs start with the first page. */
        val twoPage: Boolean = false,
        val shiftPairs: Boolean = false,
    )

    private val lock = Mutex()

    /** Brings over data from before Room, if it hasn't been already. Every other call does this too; calling it early just gets it done. */
    suspend fun prepare() = locked { }

    /** Records that a comic was opened (adding it if new) and returns where it was left. */
    suspend fun open(id: String, title: String, pageCount: Int): OpenedBook = locked {
        val row = dao.opened(id, title, clock(), pageCount)
        OpenedBook(row.direction, row.page, row.panel, LayoutRows.fromRows(dao.pageLayouts(id), dao.layoutPanels(id)), row.finished, row.twoPage, row.shiftPairs)
    }

    /** Lets the library add scanned comics through the same lock, after the one-time import. */
    internal suspend fun <T> withLock(block: suspend (LibraryDao) -> T): T = locked { block(dao) }

    suspend fun setPosition(id: String, page: Int, panel: Int) = locked { dao.setPosition(id, page, panel) }

    suspend fun setDirection(id: String, direction: ReadingDirection) = locked { dao.setDirection(id, direction) }

    /** Two-page view on or off for a comic, and how its pages pair up. */
    suspend fun setPageView(id: String, twoPage: Boolean, shiftPairs: Boolean) = locked { dao.setPageView(id, twoPage, shiftPairs) }

    /** Records that a comic was read to the end. */
    suspend fun setFinished(id: String) = locked { dao.setFinished(id) }

    /** Saves a page's hand-edited layout, or with null, goes back to detecting it. */
    suspend fun saveLayout(id: String, pageIndex: Int, layout: SavedLayout?) = locked {
        if (layout == null) {
            dao.deletePageLayout(id, pageIndex)
        } else {
            val (page, panels) = LayoutRows.toRows(id, pageIndex, layout, editedAt = clock())
            dao.replacePageLayout(page, panels)
        }
    }

    private suspend fun <T> locked(block: suspend () -> T): T = lock.withLock {
        importLegacyOnce()
        block()
    }

    private suspend fun importLegacyOnce() {
        val source = legacy ?: return
        if (withContext(Dispatchers.IO) { source.isImported }) return
        val books = withContext(Dispatchers.IO) { source.read() }
        dao.importBooks(books.map { b -> b.book to b.layouts.map { (page, layout) -> LayoutRows.toRows(b.book.id, page, layout) } })
        withContext(Dispatchers.IO) { source.finish() }
    }
}
