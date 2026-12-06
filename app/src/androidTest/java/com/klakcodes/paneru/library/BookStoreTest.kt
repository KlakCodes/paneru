package com.klakcodes.paneru.library

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.PaneruDatabase
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs [BookStore] against a real (in-memory) Room database. It never touches the app's own paneru.db. */
@RunWith(AndroidJUnit4::class)
class BookStoreTest {

    private lateinit var db: PaneruDatabase
    private var now = 1_000L

    private val a = PanelRect(0.05f, 0.04f, 0.48f, 0.5f)
    private val b = PanelRect(0.52f, 0.04f, 0.95f, 0.5f)
    private val c = PanelRect(0.05f, 0.55f, 0.95f, 0.96f)

    @Before
    fun createDb() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, PaneruDatabase::class.java).build()
    }

    @After
    fun closeDb() = db.close()

    private fun store(legacy: LegacySource? = null) = BookStore(db.libraryDao(), legacy, clock = { now })

    @Test
    fun newComicStartsAtTheBeginningWithNoDirection() = runBlocking {
        val opened = store().open("book1", "Title", 10)
        assertEquals(BookStore.OpenedBook(direction = null, page = 0, panel = 0, layouts = emptyMap()), opened)
        assertEquals(BookEntity("book1", "Title", lastOpenedAt = 1_000L, pageCount = 10), db.libraryDao().book("book1"))
    }

    @Test
    fun positionAndDirectionAreRemembered() = runBlocking {
        val store = store()
        store.open("book1", "Title", 10)
        store.setPosition("book1", 5, 2)
        store.setDirection("book1", ReadingDirection.RightToLeft)

        now = 2_000L
        val again = store.open("book1", "New Title", 10)
        assertEquals(ReadingDirection.RightToLeft, again.direction)
        assertEquals(5, again.page)
        assertEquals(2, again.panel)
        val row = db.libraryDao().book("book1")!!
        assertEquals("New Title", row.title)
        assertEquals(2_000L, row.lastOpenedAt)
    }

    @Test
    fun layoutsAreSavedReplacedAndRemoved() = runBlocking {
        val store = store()
        store.open("book1", "Title", 10)
        val first = SavedLayout(ReadingDirection.LeftToRight, listOf(a, b, c))
        val second = SavedLayout(ReadingDirection.RightToLeft, listOf(b, a))
        val whole = SavedLayout(ReadingDirection.LeftToRight, emptyList())

        store.saveLayout("book1", 3, first)
        store.saveLayout("book1", 7, whole)
        assertEquals(mapOf(3 to first, 7 to whole), store.open("book1", "Title", 10).layouts)

        store.saveLayout("book1", 3, second) // fewer panels than before: no leftovers
        assertEquals(mapOf(3 to second, 7 to whole), store.open("book1", "Title", 10).layouts)

        store.saveLayout("book1", 3, null)
        assertEquals(mapOf(7 to whole), store.open("book1", "Title", 10).layouts)
    }

    @Test
    fun layoutsBelongToTheirComic() = runBlocking {
        val store = store()
        store.open("book1", "One", 10)
        store.open("book2", "Two", 10)
        store.saveLayout("book1", 0, SavedLayout(ReadingDirection.LeftToRight, listOf(a, b)))
        assertEquals(emptyMap<Int, SavedLayout>(), store.open("book2", "Two", 10).layouts)
    }

    @Test
    fun oldDataIsImportedOnceThenCleared() = runBlocking {
        val layout = SavedLayout(ReadingDirection.RightToLeft, listOf(b, a))
        val legacy = FakeLegacy(
            listOf(
                LegacyBook(BookEntity("old1", "Old", ReadingDirection.RightToLeft, page = 9, panel = 1), mapOf(4 to layout)),
                LegacyBook(BookEntity("old2", "", null, page = 2), emptyMap()),
            ),
        )
        val store = store(legacy)

        val opened = store.open("old1", "Old", 10)
        assertEquals(BookStore.OpenedBook(ReadingDirection.RightToLeft, 9, 1, mapOf(4 to layout)), opened)
        assertEquals(2, store.open("old2", "Second", 10).page)
        assertTrue(legacy.isImported)
        assertEquals(1, legacy.reads)

        // A later store (the next app start) doesn't import again.
        store(legacy).open("old1", "Old", 10)
        assertEquals(1, legacy.reads)
    }

    @Test
    fun missingBookIsNull() = runBlocking {
        store().open("book1", "Title", 10)
        assertNull(db.libraryDao().book("nope"))
    }

    private class FakeLegacy(private val books: List<LegacyBook>) : LegacySource {
        var reads = 0
        override var isImported = false

        override fun read(): List<LegacyBook> {
            reads++
            return books
        }

        override fun finish() {
            isImported = true
        }
    }
}
