package com.klakcodes.paneru.library

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.backup.BackupFormat
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LayoutRows
import com.klakcodes.paneru.library.db.PageLayoutEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.library.db.LibraryDao
import com.klakcodes.paneru.library.db.LibraryFileEntity
import com.klakcodes.paneru.library.db.LibraryItem
import com.klakcodes.paneru.library.db.PaneruDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The library queries, against a real (in-memory) Room database. */
@RunWith(AndroidJUnit4::class)
class LibraryDaoTest {

    private lateinit var db: PaneruDatabase
    private lateinit var dao: LibraryDao

    private val folder = FolderEntity("content://tree/comics", "Comics", 1)

    @Before
    fun createDb() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, PaneruDatabase::class.java).build()
        dao = db.libraryDao()
    }

    @After
    fun closeDb() = db.close()

    private fun file(uri: String, bookId: String?, folderUri: String? = folder.uri, hidden: Boolean = false) =
        LibraryFileEntity(uri, folderUri, "$uri.cbz", size = 100, lastModified = 1, bookId = bookId, hidden = hidden)

    @Test
    fun recentlyReadFirstThenNewOnesByTitle() = runBlocking {
        dao.insertFolder(folder)
        dao.scanned("a", "zebra", 20)
        dao.scanned("b", "Apple", 30)
        dao.scanned("c", "middle", 40)
        dao.opened("c", "middle", openedAt = 500, pageCount = 40)
        for (id in listOf("a", "b", "c")) dao.upsertFile(file("doc/$id", id))

        assertEquals(listOf("middle", "Apple", "zebra"), dao.libraryItems().first().map { it.title })
    }

    @Test
    fun sameComicInTwoPlacesIsOneTile() = runBlocking {
        dao.insertFolder(folder)
        dao.scanned("a", "Comic", 20)
        dao.upsertFile(file("doc/1", "a"))
        dao.upsertFile(file("doc/2", "a", folderUri = null))
        assertEquals(1, dao.libraryItems().first().size)
    }

    @Test
    fun unreadableFilesAndHiddenComicsAreLeftOut() = runBlocking {
        dao.insertFolder(folder)
        dao.scanned("a", "Shown", 20)
        dao.scanned("b", "Removed", 20)
        dao.upsertFile(file("doc/1", "a"))
        dao.upsertFile(file("doc/2", "b"))
        dao.upsertFile(file("doc/3", null)) // not a comic
        dao.hideBook("b")
        assertEquals(listOf("Shown"), dao.libraryItems().first().map { it.title })
    }

    @Test
    fun itemsCarryProgress() = runBlocking {
        dao.insertFolder(folder)
        dao.scanned("a", "Comic", 24)
        dao.setPosition("a", 11, 3)
        dao.upsertFile(file("doc/1", "a"))
        assertEquals(LibraryItem("a", "Comic", 11, 24, 0, "doc/1"), dao.libraryItems().first().single())
    }

    @Test
    fun scanningKeepsReadingData() = runBlocking {
        dao.opened("a", "Comic", openedAt = 9, pageCount = 0)
        dao.setPosition("a", 5, 1)
        dao.scanned("a", "Renamed file", 24)
        val book = dao.book("a")!!
        assertEquals("Comic", book.title)
        assertEquals(5, book.page)
        assertEquals(24, book.pageCount)
    }

    @Test
    fun unlinkingAFolderDropsItsFilesButNotTheComic() = runBlocking {
        dao.insertFolder(folder)
        dao.scanned("a", "Comic", 20)
        dao.upsertFile(file("doc/1", "a"))
        dao.upsertFile(file("doc/2", "a", folderUri = null))
        dao.deleteFolder(folder.uri)
        assertEquals(listOf("doc/2"), dao.filesOf("a").map { it.uri })
        assertEquals("Comic", dao.book("a")?.title)
    }

    // --- Backup and restore ---

    private val settings = Backup.Settings(wholePages = false, showOutlines = true, lastDirection = ReadingDirection.LeftToRight)
    private val half = listOf(PanelRect(0f, 0f, 1f, 0.5f), PanelRect(0f, 0.5f, 1f, 1f))

    @Test
    fun aBackupRestoresIntoAnEmptyDatabase() = runBlocking {
        dao.insertFolder(folder)
        dao.opened("a", "A", openedAt = 500, pageCount = 10)
        dao.setPosition("a", 4, 1)
        dao.setDirection("a", ReadingDirection.RightToLeft)
        val (page, panels) = LayoutRows.toRows("a", 2, SavedLayout(ReadingDirection.RightToLeft, half), editedAt = 600)
        dao.replacePageLayout(page, panels)
        dao.scanned("gone", "Gone", 5)
        dao.upsertFile(file("doc/a", "a"))
        dao.upsertFile(file("doc/gone", "gone", hidden = true))

        val backup = dao.backupRows(1_000, settings)
        assertEquals(listOf("a", "gone"), backup.books.map { it.id })

        val other = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, PaneruDatabase::class.java).build()
        try {
            val plan = other.libraryDao().restore(BackupFormat.parse(BackupFormat.write(backup)))
            assertEquals(2 to 1, plan.restoredComics to plan.restoredPages)
            assertEquals(BookEntity("a", "A", ReadingDirection.RightToLeft, 4, 1, 500, 10), other.libraryDao().book("a"))
            assertEquals(listOf(PageLayoutEntity("a", 2, ReadingDirection.RightToLeft, 600)), other.libraryDao().pageLayouts("a"))
            assertEquals(listOf("gone"), other.libraryDao().hideWhenFound())
            // Backing up again gives the same data.
            assertEquals(backup.books, other.libraryDao().backupRows(2_000, settings).books)
        } finally {
            other.close()
        }
    }

    @Test
    fun restoringANewerPositionKeepsTheComicsEditedPages() = runBlocking {
        dao.opened("a", "A", openedAt = 100, pageCount = 10)
        val (page, panels) = LayoutRows.toRows("a", 7, SavedLayout(ReadingDirection.LeftToRight, half), editedAt = 50)
        dao.replacePageLayout(page, panels)

        val backup = Backup(0, settings, emptyList(), listOf(Backup.Book("a", "A", null, 3, 0, 200, 10, false, emptyList())))
        dao.restore(backup)

        assertEquals(3, dao.book("a")!!.page)
        assertEquals(1, dao.pageLayouts("a").size) // the book row was updated, not replaced (which would cascade)
        assertEquals(2, dao.layoutPanels("a").size)
    }
}
