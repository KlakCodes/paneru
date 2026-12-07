package com.klakcodes.paneru.library.backup

import com.klakcodes.paneru.library.SortMode
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.FolderSortEntity
import com.klakcodes.paneru.library.db.PageLayoutEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection.LeftToRight
import com.klakcodes.paneru.panels.ReadingDirection.RightToLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupMergeTest {

    private val settings = Backup.Settings(wholePages = false, showOutlines = false, lastDirection = LeftToRight)
    private val panels = listOf(PanelRect(0f, 0f, 1f, 0.5f), PanelRect(0f, 0.5f, 1f, 1f))

    private fun book(
        id: String,
        page: Int = 0,
        panel: Int = 0,
        at: Long = 0,
        direction: com.klakcodes.paneru.panels.ReadingDirection? = null,
        removed: Boolean = false,
        layouts: List<Backup.Layout> = emptyList(),
        title: String = "Title $id",
        pageCount: Int = 0,
    ) = Backup.Book(id, title, direction, page, panel, at, pageCount, removed, layouts)

    private fun backup(vararg books: Backup.Book) = Backup(0, settings, emptyList(), books.toList())

    private fun current(
        books: List<BookEntity> = emptyList(),
        layouts: Map<Pair<String, Int>, Long> = emptyMap(),
        inLibrary: Set<String> = emptySet(),
    ) = BackupMerge.Current(books.associateBy { it.id }, layouts, inLibrary)

    @Test
    fun `a comic not on the phone is added whole, ready for when it turns up`() {
        val plan = BackupMerge.plan(
            backup(book("new", page = 7, panel = 2, at = 50, direction = RightToLeft, pageCount = 30, layouts = listOf(Backup.Layout(3, RightToLeft, 40, panels)))),
            current(),
        )
        assertEquals(listOf(BookEntity("new", "Title new", RightToLeft, 7, 2, 50, 30)), plan.books)
        assertEquals(1, plan.layouts.size)
        val (page, rows) = plan.layouts[0]
        assertEquals(PageLayoutEntity("new", 3, RightToLeft, 40), page)
        assertEquals(panels, rows.sortedBy { it.position }.map { PanelRect(it.left, it.top, it.right, it.bottom) })
        assertEquals(1 to 1, plan.restoredComics to plan.restoredPages)
    }

    @Test
    fun `the more recently read position wins`() {
        val here = listOf(
            BookEntity("older-here", "A", LeftToRight, page = 1, lastOpenedAt = 10),
            BookEntity("newer-here", "B", LeftToRight, page = 9, lastOpenedAt = 99),
        )
        val plan = BackupMerge.plan(
            backup(
                book("older-here", page = 5, panel = 1, at = 20, direction = RightToLeft),
                book("newer-here", page = 2, at = 50, direction = RightToLeft),
            ),
            current(here, inLibrary = setOf("older-here", "newer-here")),
        )
        assertEquals(listOf(BookEntity("older-here", "A", RightToLeft, 5, 1, 20)), plan.books)
        assertEquals(1, plan.restoredComics)
    }

    @Test
    fun `two-page view comes with the more recently read position`() {
        val here = listOf(
            BookEntity("older-here", "A", page = 1, lastOpenedAt = 10),
            BookEntity("newer-here", "B", page = 9, lastOpenedAt = 99, twoPage = true),
        )
        val plan = BackupMerge.plan(
            backup(
                book("older-here", page = 5, at = 20).copy(twoPage = true, shiftPairs = true),
                book("newer-here", page = 2, at = 50),
                book("new", page = 3, at = 5).copy(twoPage = true),
            ),
            current(here, inLibrary = setOf("older-here", "newer-here")),
        )
        assertEquals(
            listOf(Triple("older-here", true, true), Triple("new", true, false)),
            plan.books.map { Triple(it.id, it.twoPage, it.shiftPairs) },
        )
    }

    @Test
    fun `a newer position without a direction keeps the phone's direction`() {
        val plan = BackupMerge.plan(
            backup(book("x", page = 4, at = 20, direction = null)),
            current(listOf(BookEntity("x", "X", RightToLeft, page = 1, lastOpenedAt = 10))),
        )
        assertEquals(BookEntity("x", "X", RightToLeft, 4, 0, 20), plan.books.single())
    }

    @Test
    fun `an older backup still fills in a direction the phone never chose`() {
        val plan = BackupMerge.plan(
            backup(book("x", page = 4, at = 5, direction = RightToLeft)),
            current(listOf(BookEntity("x", "X", null, page = 8, lastOpenedAt = 10))),
        )
        assertEquals(BookEntity("x", "X", RightToLeft, 8, 0, 10), plan.books.single())
    }

    @Test
    fun `edited pages are added, and the later edit of a page wins`() {
        val plan = BackupMerge.plan(
            backup(
                book(
                    "x", at = 1,
                    layouts = listOf(
                        Backup.Layout(1, LeftToRight, 100, panels), // only in the backup
                        Backup.Layout(2, LeftToRight, 300, panels), // newer than the phone's
                        Backup.Layout(3, LeftToRight, 100, panels), // older than the phone's
                        Backup.Layout(4, LeftToRight, 200, panels), // as old as the phone's: the phone keeps it
                    ),
                ),
            ),
            current(
                listOf(BookEntity("x", "X", LeftToRight, lastOpenedAt = 1)),
                layouts = mapOf(("x" to 2) to 200L, ("x" to 3) to 200L, ("x" to 4) to 200L, ("x" to 5) to 1L),
            ),
        )
        assertEquals(listOf(1, 2), plan.layouts.map { it.first.pageIndex })
        assertTrue("the book itself is unchanged", plan.books.isEmpty())
        assertEquals(1 to 2, plan.restoredComics to plan.restoredPages)
    }

    @Test
    fun `edits made before editing times were kept lose to any timed edit, and win where the phone has none`() {
        val plan = BackupMerge.plan(
            backup(book("x", layouts = listOf(Backup.Layout(1, LeftToRight, 0, panels), Backup.Layout(2, LeftToRight, 0, panels)))),
            current(listOf(BookEntity("x", "X")), layouts = mapOf(("x" to 1) to 0L)),
        )
        assertEquals(listOf(2), plan.layouts.map { it.first.pageIndex })
    }

    @Test
    fun `a removed comic is hidden when it turns up, unless it's in the library here`() {
        val plan = BackupMerge.plan(
            backup(book("gone", removed = true), book("known-gone", removed = true), book("here", removed = true)),
            current(
                listOf(BookEntity("known-gone", "K"), BookEntity("here", "H")),
                inLibrary = setOf("here"),
            ),
        )
        assertEquals(
            listOf(BookEntity("gone", "Title gone", hideWhenFound = true), BookEntity("known-gone", "K", hideWhenFound = true)),
            plan.books,
        )
    }

    @Test
    fun `missing titles and page counts are filled in, nothing else is overwritten`() {
        val plan = BackupMerge.plan(
            backup(book("x", title = "From backup", pageCount = 40), book("y", title = "Other", pageCount = 50)),
            current(listOf(BookEntity("x", "", pageCount = 0), BookEntity("y", "Kept", pageCount = 12))),
        )
        assertEquals(listOf(BookEntity("x", "From backup", pageCount = 40)), plan.books)
    }

    @Test
    fun `restoring the same backup twice changes nothing the second time`() {
        val b = backup(book("x", page = 3, at = 10, direction = RightToLeft, pageCount = 9, layouts = listOf(Backup.Layout(1, RightToLeft, 5, panels))))
        val first = BackupMerge.plan(b, current())
        val after = current(first.books, first.layouts.associate { (it.first.bookId to it.first.pageIndex) to it.first.editedAt })
        val second = BackupMerge.plan(b, after)
        assertEquals(0 to 0, second.restoredComics to second.restoredPages)
        assertTrue(second.books.isEmpty() && second.layouts.isEmpty())
    }

    @Test
    fun `the summary counts what was restored`() {
        fun summary(comics: Int, pages: Int) = BackupMerge.summary(BackupMerge.Plan(emptyList(), emptyList(), comics, pages))
        assertEquals("Restored 34 comics and 12 edited pages.", summary(34, 12))
        assertEquals("Restored 1 comic and 1 edited page.", summary(1, 1))
        assertEquals("Restored 2 comics.", summary(2, 0))
        assertTrue(summary(0, 0).startsWith("Nothing to restore"))
    }

    @Test
    fun `a comic finished on either side is finished`() {
        val here = listOf(BookEntity("a", "Title a", lastOpenedAt = 10, finished = true), BookEntity("b", "Title b", lastOpenedAt = 10))
        val plan = BackupMerge.plan(
            backup(book("a", at = 5), book("b", at = 5).copy(finished = true), book("c", at = 5).copy(finished = true)),
            current(here),
        )
        // "a" stays finished here and is unchanged; "b" becomes finished; "c" arrives finished.
        assertEquals(listOf("b" to true, "c" to true), plan.books.map { it.id to it.finished })
    }

    @Test
    fun `the backup's folder sorts are restored`() {
        val sorts = listOf(Backup.Sort("", "", SortMode.Name, descending = true), Backup.Sort("content://tree/t", "S", SortMode.DateAdded, false))
        val plan = BackupMerge.plan(Backup(0, settings, emptyList(), emptyList(), sorts), current())
        assertEquals(
            listOf(FolderSortEntity("", "", SortMode.Name, true), FolderSortEntity("content://tree/t", "S", SortMode.DateAdded, false)),
            plan.sorts,
        )
    }
}
