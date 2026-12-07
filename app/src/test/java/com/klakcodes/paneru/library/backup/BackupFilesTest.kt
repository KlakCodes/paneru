package com.klakcodes.paneru.library.backup

import com.klakcodes.paneru.library.SortMode
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection.LeftToRight
import com.klakcodes.paneru.panels.ReadingDirection.RightToLeft
import com.klakcodes.paneru.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class BackupFilesTest {

    @Test
    fun `automatic backups are named by date and time`() {
        assertEquals("paneru-backup-2026-12-07-0912.json", BackupFiles.name(LocalDateTime.of(2026, 12, 7, 9, 12)))
        assertEquals("paneru-backup-2027-01-01-0000.json", BackupFiles.name(LocalDateTime.of(2027, 1, 1, 0, 0, 59)))
        assertTrue(BackupFiles.isAutomatic(BackupFiles.name(LocalDateTime.of(2026, 3, 4, 23, 5))))
    }

    @Test
    fun `only automatic backups' names count`() {
        val others = listOf(
            "paneru-backup-2026-12-07.json", // saved by hand
            "paneru-backup-2026-12-07-0912 (1).json", // renamed by the storage app
            "paneru-backup-2026-12-07-0912.json.bak",
            "Paneru-backup-2026-12-07-0912.json",
            "paneru-backup-2026-12-07-912.json",
            "paneru-backup-2026-12-07-0912.txt",
            "my-paneru-backup-2026-12-07-0912.json",
            "holiday.jpg",
            "",
        )
        for (name in others) assertFalse(name, BackupFiles.isAutomatic(name))
    }

    @Test
    fun `the oldest automatic backups beyond the limit are deleted`() {
        val names = (1..7).map { "paneru-backup-2026-12-0$it-0900.json" }.shuffled()
        assertEquals(
            listOf("paneru-backup-2026-12-01-0900.json", "paneru-backup-2026-12-02-0900.json"),
            BackupFiles.toDelete(names, keep = 5),
        )
    }

    @Test
    fun `nothing is deleted within the limit`() {
        val names = (1..5).map { "paneru-backup-2026-12-0$it-0900.json" }
        assertEquals(emptyList<String>(), BackupFiles.toDelete(names, keep = 5))
        assertEquals(emptyList<String>(), BackupFiles.toDelete(names, keep = 10))
        assertEquals(emptyList<String>(), BackupFiles.toDelete(emptyList(), keep = 5))
    }

    @Test
    fun `other files never count towards the limit and are never deleted`() {
        val automatic = listOf("paneru-backup-2026-11-30-2359.json", "paneru-backup-2026-12-01-0000.json", "paneru-backup-2026-12-01-0001.json")
        val others = listOf("paneru-backup-2020-01-01.json", "paneru-backup-2020-01-01-0000 (1).json", "notes.txt", "Comics")
        val doomed = BackupFiles.toDelete(automatic + others, keep = 1)
        assertEquals(automatic.take(2), doomed)
        assertTrue(doomed.none { it in others })
    }

    @Test
    fun `order is by the date in the name, across months and years`() {
        val names = listOf("paneru-backup-2027-01-01-0000.json", "paneru-backup-2026-12-31-2359.json", "paneru-backup-2026-02-28-1200.json")
        assertEquals(listOf("paneru-backup-2026-02-28-1200.json", "paneru-backup-2026-12-31-2359.json"), BackupFiles.toDelete(names, keep = 1))
    }

    @Test
    fun `a name listed twice is only deleted once`() {
        val names = listOf("paneru-backup-2026-12-01-0900.json", "paneru-backup-2026-12-01-0900.json", "paneru-backup-2026-12-02-0900.json")
        assertEquals(listOf("paneru-backup-2026-12-01-0900.json"), BackupFiles.toDelete(names, keep = 1))
    }

    @Test
    fun `at least one backup is always kept`() {
        assertThrows(IllegalArgumentException::class.java) { BackupFiles.toDelete(listOf("paneru-backup-2026-12-01-0900.json"), keep = 0) }
    }

    private val backup = Backup(
        createdAt = 1_000,
        settings = Backup.Settings(wholePages = false, showOutlines = true, lastDirection = LeftToRight),
        folders = listOf(Backup.Folder("content://a", "A"), Backup.Folder("content://b", "B")),
        books = listOf(
            Backup.Book("b1", "One", null, 3, 1, 500, 20, removed = false, layouts = emptyList()),
            Backup.Book(
                "b2", "Two", RightToLeft, 0, 0, 600, 10, removed = false,
                layouts = listOf(
                    Backup.Layout(2, RightToLeft, 7, listOf(PanelRect(0f, 0f, 1f, 0.5f))),
                    Backup.Layout(5, RightToLeft, 8, listOf(PanelRect(0f, 0f, 0.5f, 1f))),
                ),
            ),
        ),
        sorts = listOf(Backup.Sort("", "", SortMode.Name, false), Backup.Sort("content://a", "X", SortMode.DateAdded, true)),
    )

    @Test
    fun `the first backup always counts as a change`() {
        assertTrue(BackupFiles.hasChanged(backup, last = null))
    }

    @Test
    fun `the same data is unchanged, whenever it was made and in whatever order rows came out`() {
        val last = BackupFiles.fingerprint(backup)
        assertFalse(BackupFiles.hasChanged(backup, last))
        assertFalse(BackupFiles.hasChanged(backup.copy(createdAt = 99_999), last))
        val shuffled = backup.copy(
            folders = backup.folders.reversed(),
            books = backup.books.reversed().map { it.copy(layouts = it.layouts.reversed()) },
            sorts = backup.sorts.reversed(),
        )
        assertFalse(BackupFiles.hasChanged(shuffled, last))
    }

    @Test
    fun `reading, editing, finishing or a setting is a change`() {
        val last = BackupFiles.fingerprint(backup)
        val b1 = backup.books[0]
        val changes = listOf(
            "turned a page" to backup.copy(books = listOf(b1.copy(page = 4), backup.books[1])),
            "opened a comic" to backup.copy(books = listOf(b1.copy(lastOpenedAt = 501), backup.books[1])),
            "finished one" to backup.copy(books = listOf(b1.copy(finished = true), backup.books[1])),
            "edited panels" to backup.copy(
                books = listOf(b1.copy(layouts = listOf(Backup.Layout(0, LeftToRight, 9, listOf(PanelRect(0f, 0f, 1f, 1f))))), backup.books[1]),
            ),
            "a new comic" to backup.copy(books = backup.books + Backup.Book("b3", "Three", null, 0, 0, 1, 1, false, emptyList())),
            "a view setting" to backup.copy(settings = backup.settings.copy(wholePages = true)),
            "a Settings screen setting" to backup.copy(settings = backup.settings.copy(preferences = Backup.Preferences(theme = ThemeMode.Dark))),
            "a folder sort" to backup.copy(sorts = listOf(backup.sorts[0].copy(descending = true), backup.sorts[1])),
            "a folder linked" to backup.copy(folders = backup.folders + Backup.Folder("content://c", "C")),
        )
        for ((what, changed) in changes) assertTrue(what, BackupFiles.hasChanged(changed, last))
    }
}
