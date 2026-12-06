package com.klakcodes.paneru.library.backup

import com.klakcodes.paneru.library.SavedLayout
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LayoutRows
import com.klakcodes.paneru.library.db.LibraryFileEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection.LeftToRight
import com.klakcodes.paneru.panels.ReadingDirection.RightToLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFormatTest {

    private val settings = Backup.Settings(wholePages = true, showOutlines = false, lastDirection = RightToLeft)

    private val sample = Backup(
        createdAt = 1_765_000_000_000,
        settings = settings,
        folders = listOf(Backup.Folder("content://tree/primary%3AComics", "Comics")),
        books = listOf(
            Backup.Book(
                "a1b2c3d4e5f60718", "Akira \"vol 1\"", RightToLeft, page = 12, panel = 3, lastOpenedAt = 1_764_000_000_000,
                pageCount = 180, removed = false,
                layouts = listOf(
                    Backup.Layout(4, RightToLeft, 1_763_000_000_000, listOf(PanelRect(0.5f, 0f, 1f, 0.5f), PanelRect(0f, 0f, 0.5f, 0.5f))),
                    Backup.Layout(9, LeftToRight, 0, listOf(PanelRect(0.1f, 0.2f, 0.9f, 0.8f))),
                ),
            ),
            Backup.Book("ffff000011112222", "", null, 0, 0, 0, 0, removed = true, layouts = emptyList()),
        ),
    )

    private fun field(text: String, from: String, to: String): String {
        assertTrue("sample has $from", from in text)
        return text.replaceFirst(from, to)
    }

    @Test
    fun `a backup round trips`() {
        assertEquals(sample, BackupFormat.parse(BackupFormat.write(sample)))
    }

    @Test
    fun `the file says what it is`() {
        val text = BackupFormat.write(sample)
        assertTrue(text.startsWith("{\"app\":\"Paneru\",\"format\":1,"))
    }

    @Test
    fun `rows become a backup`() {
        val layout = LayoutRows.toRows("read", 2, SavedLayout(LeftToRight, listOf(PanelRect(0f, 0f, 1f, 0.5f), PanelRect(0f, 0.5f, 1f, 1f))), 77)
        val books = listOf(
            BookEntity("read", "Read", LeftToRight, page = 5, panel = 1, lastOpenedAt = 100, pageCount = 20),
            BookEntity("untouched", "Never opened"),
            BookEntity("removed", "Removed"),
            BookEntity("pending", "Removed in an earlier restore", hideWhenFound = true),
            BookEntity("partly", "Hidden in one folder, shown in another"),
        )
        val files = listOf(
            LibraryFileEntity("u1", "t", "Read.cbz", 1, 1, "read"),
            LibraryFileEntity("u2", "t", "Removed.cbz", 1, 1, "removed", hidden = true),
            LibraryFileEntity("u3", "t", "Partly.cbz", 1, 1, "partly", hidden = true),
            LibraryFileEntity("u4", "t2", "Partly.cbz", 1, 1, "partly", hidden = false),
            LibraryFileEntity("u5", "t", "notes.cbz", 1, 1, null, hidden = true),
        )
        // Panels out of order in the table: the backup keeps the order they were edited in.
        val backup = BackupFormat.fromRows(
            9, settings, listOf(FolderEntity("content://tree/t", "Comics", 1)), books,
            listOf(layout.first), layout.second.reversed(), files,
        )

        assertEquals(listOf("read", "removed", "pending"), backup.books.map { it.id })
        val read = backup.books[0]
        assertEquals(Backup.Book("read", "Read", LeftToRight, 5, 1, 100, 20, false, listOf(Backup.Layout(2, LeftToRight, 77, listOf(PanelRect(0f, 0f, 1f, 0.5f), PanelRect(0f, 0.5f, 1f, 1f))))), read)
        assertTrue(backup.books[1].removed)
        assertTrue(backup.books[2].removed)
        assertEquals(listOf(Backup.Folder("content://tree/t", "Comics")), backup.folders)
        assertEquals(settings, backup.settings)
    }

    @Test
    fun `files that aren't backups are refused`() {
        val notBackups = listOf(
            "", "hello", "[]", "{}", "{\"app\":\"Other\",\"format\":1}", "{\"format\":1}",
            "{\"app\":\"Paneru\"}", "{\"app\":\"Paneru\",\"format\":\"1\"}", "{\"app\":\"Paneru\",\"format\":0}",
            BackupFormat.write(sample).dropLast(1),
        )
        for (text in notBackups) {
            val e = assertThrows(text, BackupException::class.java) { BackupFormat.parse(text) }
            assertEquals(text, BackupFormat.NOT_A_BACKUP, e.message)
        }
    }

    @Test
    fun `a backup from a newer version is refused`() {
        val newer = field(BackupFormat.write(sample), "\"format\":1", "\"format\":2")
        assertEquals(BackupFormat.TOO_NEW, assertThrows(BackupException::class.java) { BackupFormat.parse(newer) }.message)
        // Even if the rest has changed beyond recognition.
        val e = assertThrows(BackupException::class.java) { BackupFormat.parse("{\"app\":\"Paneru\",\"format\":7,\"shelves\":[]}") }
        assertEquals(BackupFormat.TOO_NEW, e.message)
    }

    @Test
    fun `damaged backups are refused whole`() {
        val text = BackupFormat.write(sample)
        val damaged = listOf(
            "\"page\":12" to "\"page\":-1",
            "\"page\":12" to "\"page\":1.5",
            "\"page\":12" to "\"page\":99999999999",
            "\"panel\":3" to "\"panel\":\"3\"",
            "\"direction\":\"RightToLeft\",\"page\":12" to "\"direction\":\"Upwards\",\"page\":12",
            "\"lastDirection\":\"RightToLeft\"" to "\"lastDirection\":null",
            "\"wholePages\":true" to "\"wholePages\":1",
            "\"removed\":false" to "\"removed\":null",
            "\"id\":\"a1b2c3d4e5f60718\"" to "\"id\":\"\"",
            "\"id\":\"ffff000011112222\"" to "\"id\":\"a1b2c3d4e5f60718\"", // the same comic twice
            "{\"page\":9," to "{\"page\":4,", // the same page twice
            "[0.1,0.2,0.9,0.8]" to "[0.1,0.2,0.9]",
            "[0.1,0.2,0.9,0.8]" to "[0.9,0.2,0.1,0.8]", // left past right
            "[0.1,0.2,0.9,0.8]" to "[0.1,0.2,1.5,0.8]", // off the page
            "[0.1,0.2,0.9,0.8]" to "[0.1,0.2,\"x\",0.8]",
            "\"editedAt\":0" to "\"editedAt\":-5",
            "\"folders\":[" to "\"folders\":[{\"uri\":1},",
            "\"layouts\":[]" to "\"layouts\":{}",
            "\"settings\":{" to "\"settings\":{},\"x\":{",
            "\"createdAt\":1765000000000," to "",
        )
        for ((from, to) in damaged) {
            val e = assertThrows("$from -> $to", BackupException::class.java) { BackupFormat.parse(field(text, from, to)) }
            assertEquals("$from -> $to", BackupFormat.DAMAGED, e.message)
        }
    }

    @Test
    fun `unknown fields are ignored, so later additions within a format stay readable`() {
        val text = field(BackupFormat.write(sample), "\"createdAt\":", "\"note\":{\"x\":[1,2]},\"createdAt\":")
        assertEquals(sample, BackupFormat.parse(text))
    }

    @Test
    fun `an empty backup is fine`() {
        val empty = Backup(0, settings, emptyList(), emptyList())
        assertEquals(empty, BackupFormat.parse(BackupFormat.write(empty)))
        assertFalse(BackupFormat.write(empty).contains("null"))
    }
}
