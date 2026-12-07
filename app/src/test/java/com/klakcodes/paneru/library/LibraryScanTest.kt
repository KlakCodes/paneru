package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.db.LibraryFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScanTest {

    private fun row(uri: String, size: Long = 100, modified: Long = 1, hidden: Boolean = false) =
        LibraryFileEntity(uri, "tree", "$uri.cbz", size, modified, bookId = "id-$uri", hidden = hidden)

    private fun found(uri: String, size: Long = 100, modified: Long = 1) = LibraryScan.Found(uri, "$uri.cbz", size, modified)

    @Test
    fun `new files are read, unchanged ones are not`() {
        val plan = LibraryScan.plan(listOf(row("a"), row("b")), listOf(found("a"), found("b"), found("c")))
        assertEquals(listOf(found("c")), plan.inspect)
        assertTrue(plan.remove.isEmpty())
    }

    @Test
    fun `changed size or date means reading again`() {
        val plan = LibraryScan.plan(listOf(row("a"), row("b")), listOf(found("a", size = 200), found("b", modified = 2)))
        assertEquals(listOf(found("a", size = 200), found("b", modified = 2)), plan.inspect)
    }

    @Test
    fun `an unchanged comic without a cover is read again`() {
        val plan = LibraryScan.plan(listOf(row("a"), row("b")), listOf(found("a"), found("b")), hasCover = { it == "id-a" })
        assertEquals(listOf(found("b")), plan.inspect)
    }

    @Test
    fun `a file that isn't a comic isn't read again just for lacking a cover`() {
        val notComic = row("x").copy(bookId = null)
        assertTrue(LibraryScan.plan(listOf(notComic), listOf(found("x")), hasCover = { false }).inspect.isEmpty())
    }

    @Test
    fun `files no longer in the folder are forgotten`() {
        val plan = LibraryScan.plan(listOf(row("a"), row("gone")), listOf(found("a")))
        assertEquals(listOf("gone"), plan.remove)
        assertTrue(plan.inspect.isEmpty())
    }

    @Test
    fun `an empty folder forgets everything`() {
        assertEquals(listOf("a", "b"), LibraryScan.plan(listOf(row("a"), row("b")), emptyList()).remove)
    }

    @Test
    fun `a removed comic stays hidden when its file changes`() {
        val updated = LibraryScan.row(found("a", size = 300), "tree", "new-id", previous = row("a", hidden = true))
        assertTrue(updated.hidden)
        assertEquals("new-id", updated.bookId)
        assertEquals(300, updated.size)
    }

    @Test
    fun `a file that isn't a comic is remembered without an id`() {
        val r = LibraryScan.row(found("x"), "tree", bookId = null, previous = null)
        assertNull(r.bookId)
        assertEquals(false, r.hidden)
    }

    @Test
    fun `a known file whose folder path is new is updated without reading it again`() {
        // Files known before 0.3.0 have no path until the first scan finds it.
        val plan = LibraryScan.plan(listOf(row("a"), row("b")), listOf(found("a").copy(path = "Series/Vol"), found("b")))
        assertTrue(plan.inspect.isEmpty())
        assertEquals(listOf(found("a").copy(path = "Series/Vol")), plan.moved)
        val moved = LibraryScan.moved(plan.moved[0], row("a", hidden = true).copy(addedAt = 7))
        assertEquals("Series/Vol", moved.path)
        assertEquals(listOf(true, 7L, "id-a"), listOf(moved.hidden, moved.addedAt, moved.bookId))
    }

    @Test
    fun `a new file is dated when it was found, a known one keeps its date`() {
        val new = LibraryScan.row(found("n").copy(path = "S"), "tree", "id", previous = null, now = 500)
        assertEquals(500L, new.addedAt)
        assertEquals("S", new.path)
        val changed = LibraryScan.row(found("a", size = 9), "tree", "id", previous = row("a").copy(addedAt = 20), now = 500)
        assertEquals(20L, changed.addedAt)
    }
}
