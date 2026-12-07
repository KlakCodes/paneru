package com.klakcodes.paneru.library.backup

import com.klakcodes.paneru.library.SavedLayout
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.FolderSortEntity
import com.klakcodes.paneru.library.db.LayoutPanelEntity
import com.klakcodes.paneru.library.db.LayoutRows
import com.klakcodes.paneru.library.db.PageLayoutEntity

/**
 * Works out how a backup merges into what's on the phone. Pure Kotlin (JVM-tested); the database applies
 * the result in one transaction.
 *
 * - Positions: the more recently read side wins (page, panel, two-page view and its pairing, and its direction
 *   if it chose one).
 * - Directions: a comic with none chosen here takes the backup's.
 * - Edited pages: added; where both sides edited a page, the later edit wins (a tie keeps the phone's).
 * - Finished: a comic finished on either side is finished.
 * - Removed comics: stay out of the library when they turn up, unless already back in it here.
 * - Comics not in the library yet keep their data, which applies when they turn up.
 * - Folder sorts: the backup's, like the other settings.
 */
object BackupMerge {

    /** What's on the phone now. [layoutEditedAt] is when each (comic, page) was edited; [inLibrary] are comics with files. */
    data class Current(
        val books: Map<String, BookEntity>,
        val layoutEditedAt: Map<Pair<String, Int>, Long>,
        val inLibrary: Set<String>,
    )

    /** Rows to write (books first: layouts belong to them), and what to tell the reader. */
    data class Plan(
        val books: List<BookEntity>,
        val layouts: List<Pair<PageLayoutEntity, List<LayoutPanelEntity>>>,
        val restoredComics: Int,
        val restoredPages: Int,
        val sorts: List<FolderSortEntity> = emptyList(),
    )

    fun plan(backup: Backup, current: Current): Plan {
        val books = ArrayList<BookEntity>()
        val layouts = ArrayList<Pair<PageLayoutEntity, List<LayoutPanelEntity>>>()
        var comics = 0

        for (b in backup.books) {
            val here = current.books[b.id]
            val hide = b.removed && b.id !in current.inLibrary
            val merged = if (here == null) {
                BookEntity(
                    b.id, b.title, b.direction, b.page, b.panel, b.lastOpenedAt, b.pageCount,
                    hideWhenFound = hide, finished = b.finished, twoPage = b.twoPage, shiftPairs = b.shiftPairs,
                )
            } else {
                var r = here
                if (b.lastOpenedAt > here.lastOpenedAt) {
                    r = r.copy(
                        page = b.page, panel = b.panel, lastOpenedAt = b.lastOpenedAt, direction = b.direction ?: here.direction,
                        twoPage = b.twoPage, shiftPairs = b.shiftPairs,
                    )
                } else if (here.direction == null && b.direction != null) {
                    r = r.copy(direction = b.direction)
                }
                if (here.title.isBlank() && b.title.isNotBlank()) r = r.copy(title = b.title)
                if (here.pageCount == 0 && b.pageCount > 0) r = r.copy(pageCount = b.pageCount)
                if (hide) r = r.copy(hideWhenFound = true)
                if (b.finished) r = r.copy(finished = true)
                r
            }
            val bookChanged = merged != here
            if (bookChanged) books += merged

            var pagesAdded = 0
            for (l in b.layouts) {
                val existing = current.layoutEditedAt[b.id to l.page]
                if (existing == null || l.editedAt > existing) {
                    layouts += LayoutRows.toRows(b.id, l.page, SavedLayout(l.direction, l.panels), l.editedAt)
                    pagesAdded++
                }
            }
            if (bookChanged || pagesAdded > 0) comics++
        }
        val sorts = backup.sorts.map { FolderSortEntity(it.folderUri, it.path, it.mode, it.descending) }
        return Plan(books, layouts, comics, layouts.size, sorts)
    }

    /** The summary shown after restoring, e.g. "Restored 34 comics and 12 edited pages." */
    fun summary(plan: Plan): String {
        if (plan.restoredComics == 0) return "Nothing to restore: this phone already has everything in that backup."
        val comics = if (plan.restoredComics == 1) "1 comic" else "${plan.restoredComics} comics"
        val pages = when (plan.restoredPages) {
            0 -> ""
            1 -> " and 1 edited page"
            else -> " and ${plan.restoredPages} edited pages"
        }
        return "Restored $comics$pages."
    }
}
