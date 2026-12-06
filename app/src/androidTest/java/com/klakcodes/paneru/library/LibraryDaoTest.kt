package com.klakcodes.paneru.library

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.klakcodes.paneru.library.db.FolderEntity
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
}
