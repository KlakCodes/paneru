package com.klakcodes.paneru.library.backup

import com.klakcodes.paneru.library.SavedLayout
import com.klakcodes.paneru.library.SortMode
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.FolderSortEntity
import com.klakcodes.paneru.library.db.LayoutRows
import com.klakcodes.paneru.library.db.LibraryFileEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection.LeftToRight
import com.klakcodes.paneru.panels.ReadingDirection.RightToLeft
import com.klakcodes.paneru.settings.AnimationSpeed
import com.klakcodes.paneru.settings.AppSettings
import com.klakcodes.paneru.settings.BackupFrequency
import com.klakcodes.paneru.settings.ColourChoice
import com.klakcodes.paneru.settings.NewComicDirection
import com.klakcodes.paneru.settings.TapZones
import com.klakcodes.paneru.settings.ThemeMode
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
                finished = true,
            ),
            Backup.Book("ffff000011112222", "", null, 0, 0, 0, 0, removed = true, layouts = emptyList()),
        ),
        sorts = listOf(
            Backup.Sort("", "", SortMode.RecentlyRead, descending = true),
            Backup.Sort("content://tree/primary%3AComics", "Akira/Vol 1", SortMode.UnreadFirst, descending = false),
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

    @Test
    fun `backups from before 0_3_0 have no finished flags or sorts`() {
        val lastPage = Backup.Book("end", "At the end", null, page = 19, panel = 0, lastOpenedAt = 5, pageCount = 20, removed = false, layouts = emptyList())
        val old = sample.copy(books = sample.books + lastPage, sorts = emptyList())
        val text = BackupFormat.write(old).replace(",\"finished\":true", "").replace(",\"finished\":false", "").replace(",\"sorts\":[]", "")
        assertTrue("finished" !in text && "sorts" !in text)
        val read = BackupFormat.parse(text)
        // A comic left on its last page counts as finished, as the library showed it then; others don't.
        assertEquals(listOf(false, false, true), read.books.map { it.finished })
        assertEquals(emptyList<Backup.Sort>(), read.sorts)
    }

    @Test
    fun `a sort order this version doesn't know is skipped, a damaged one refuses the backup`() {
        val text = field(BackupFormat.write(sample), "\"mode\":\"UnreadFirst\"", "\"mode\":\"Shuffle\"")
        assertEquals(listOf(sample.sorts[0]), BackupFormat.parse(text).sorts)
        val damaged = field(BackupFormat.write(sample), "\"descending\":true", "\"descending\":\"yes\"")
        assertEquals(BackupFormat.DAMAGED, assertThrows(BackupException::class.java) { BackupFormat.parse(damaged) }.message)
    }

    @Test
    fun `two-page view goes in the backup, and older backups have it off`() {
        val books = listOf(BookEntity("pairs", "Pairs", twoPage = true, shiftPairs = true), BookEntity("plain", "Plain"))
        val backup = BackupFormat.fromRows(9, settings, emptyList(), books, emptyList(), emptyList(), emptyList(), emptyList())
        // A comic with two-page view on is worth keeping even if never opened; one with nothing set isn't.
        assertEquals(listOf(Triple("pairs", true, true)), backup.books.map { Triple(it.id, it.twoPage, it.shiftPairs) })
        assertEquals(backup, BackupFormat.parse(BackupFormat.write(backup)))

        val old = BackupFormat.write(sample).replace(Regex(""","(twoPage|shiftPairs)":(true|false)"""), "")
        assertTrue("twoPage" !in old && "shiftPairs" !in old)
        assertTrue(BackupFormat.parse(old).books.none { it.twoPage || it.shiftPairs })

        val damaged = BackupFormat.write(backup).replace("\"twoPage\":true", "\"twoPage\":1")
        assertEquals(BackupFormat.DAMAGED, assertThrows(BackupException::class.java) { BackupFormat.parse(damaged) }.message)
    }

    @Test
    fun `finished comics and folder sorts go in the backup`() {
        val books = listOf(BookEntity("done", "Done", finished = true))
        val sorts = listOf(FolderSortEntity("content://tree/t", "Series", SortMode.DateAdded, true))
        val backup = BackupFormat.fromRows(9, settings, emptyList(), books, emptyList(), emptyList(), emptyList(), sorts)
        assertEquals(listOf(true), backup.books.map { it.finished })
        assertEquals(listOf(Backup.Sort("content://tree/t", "Series", SortMode.DateAdded, true)), backup.sorts)
    }

    private val preferences = Backup.Preferences(
        theme = ThemeMode.Dark,
        colours = ColourChoice.Wallpaper,
        keepScreenOn = false,
        volumeKeys = true,
        animationSpeed = AnimationSpeed.Fast,
        tapZones = TapZones.LeftGoesBack,
        newComicDirection = NewComicDirection.Manga,
        backupFrequency = BackupFrequency.Weekly,
        backupKeep = 30,
    )

    @Test
    fun `the Settings screen's settings round trip`() {
        val withPrefs = sample.copy(settings = settings.copy(preferences = preferences))
        assertEquals(withPrefs, BackupFormat.parse(BackupFormat.write(withPrefs)))
        // Still format 1: older versions read the settings they know and skip the rest.
        assertTrue(BackupFormat.write(withPrefs).startsWith("{\"app\":\"Paneru\",\"format\":1,"))
    }

    @Test
    fun `backups from before 0_4_0 keep the phone's settings`() {
        // The sample has no Settings-screen settings, as a 0.3.0 backup wouldn't.
        val text = BackupFormat.write(sample)
        assertFalse("theme" in text)
        val read = BackupFormat.parse(text).settings.preferences
        assertEquals(Backup.Preferences(), read)
        val phone = AppSettings(theme = ThemeMode.Light, volumeKeys = true, backupKeep = 5)
        assertEquals(phone, read.applyTo(phone))
    }

    @Test
    fun `restored settings replace the phone's, but not automatic backups' on-off`() {
        val phone = AppSettings(autoBackup = true)
        val restored = preferences.applyTo(phone)
        assertEquals(
            AppSettings(
                theme = ThemeMode.Dark, colours = ColourChoice.Wallpaper, keepScreenOn = false, volumeKeys = true,
                animationSpeed = AnimationSpeed.Fast, tapZones = TapZones.LeftGoesBack, newComicDirection = NewComicDirection.Manga,
                autoBackup = true, backupFrequency = BackupFrequency.Weekly, backupKeep = 30,
            ),
            restored,
        )
        // And a backup taken from those settings holds every one of them.
        assertEquals(preferences, Backup.Preferences.of(restored))
    }

    @Test
    fun `a setting this version doesn't know is skipped, a damaged one refuses the backup`() {
        val text = BackupFormat.write(sample.copy(settings = settings.copy(preferences = preferences)))
        val newer = field(field(text, "\"theme\":\"Dark\"", "\"theme\":\"Sepia\""), "\"backupKeep\":30", "\"backupKeep\":7")
        val read = BackupFormat.parse(newer).settings.preferences
        assertEquals(preferences.copy(theme = null, backupKeep = null), read)
        for ((from, to) in listOf("\"volumeKeys\":true" to "\"volumeKeys\":\"on\"", "\"tapZones\":\"LeftGoesBack\"" to "\"tapZones\":2")) {
            val damaged = field(text, from, to)
            assertEquals(from, BackupFormat.DAMAGED, assertThrows(BackupException::class.java) { BackupFormat.parse(damaged) }.message)
        }
    }
}
