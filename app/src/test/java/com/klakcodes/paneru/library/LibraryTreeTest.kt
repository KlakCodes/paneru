package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.FolderKey.Companion.Top
import com.klakcodes.paneru.library.db.LibraryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryTreeTest {

    private val root = "content://tree/comics"
    private val other = "content://tree/manga"
    private val single = listOf(LibraryTree.Linked(root, "Comics"))

    /** A comic file; its id is its title unless given. */
    private fun comic(
        title: String,
        path: String = "",
        folder: String? = root,
        id: String = title,
        opened: Long = 0,
        added: Long = 0,
        page: Int = 0,
        pages: Int = 10,
        finished: Boolean = false,
    ) = LibraryEntry("$folder/$path/$title.cbz", folder, path, added, id, title, page, pages, opened, finished)

    private val byName = FolderSort(SortMode.Name, descending = false)
    private fun sortsOf(vararg pairs: Pair<FolderKey, FolderSort>): (FolderKey) -> FolderSort {
        val map = pairs.toMap()
        return { map[it] ?: LibraryTree.defaultSort(it) }
    }

    private fun LibraryTree.Folder.names() = folders.map { it.name }
    private fun List<LibraryEntry>.titles() = map { it.title }

    // --- Building the tree ---

    @Test
    fun `folders follow the paths, with comics at each level`() {
        val top = LibraryTree.build(
            listOf(
                comic("Loose"),
                comic("Vol 1", "Series"),
                comic("Vol 2", "Series"),
                comic("Part 1", "Saga/Arc One"),
                comic("Part 2", "Saga/Arc Two"),
            ),
            single,
        )
        assertEquals(Top, top.key)
        assertEquals(listOf("Loose"), top.comics.titles())
        assertEquals(setOf("Series", "Saga"), top.names().toSet())
        val saga = top.folders.single { it.name == "Saga" }
        assertEquals(FolderKey(root, "Saga"), saga.key)
        assertEquals(emptyList<LibraryEntry>(), saga.comics)
        assertEquals(setOf("Arc One", "Arc Two"), saga.names().toSet())
        assertEquals(FolderKey(root, "Saga/Arc One"), saga.folders.single { it.name == "Arc One" }.key)
        assertEquals(2, saga.comicCount)
    }

    @Test
    fun `folders without comics anywhere inside don't exist`() {
        // The tree is built from comics, so an empty folder (or one whose comics were all removed) has nothing to make it.
        val top = LibraryTree.build(listOf(comic("A", "Full/Deep")), single)
        assertEquals(listOf("Full"), top.names())
        assertEquals(listOf("Deep"), top.folders[0].names())
        assertEquals(0, LibraryTree.build(emptyList(), single).folders.size)
    }

    @Test
    fun `comics added on their own are at the top level`() {
        val top = LibraryTree.build(listOf(comic("Mine", folder = null), comic("In folder", "Sub")), single)
        assertEquals(listOf("Mine"), top.comics.titles())
        assertEquals(listOf("Sub"), top.names())
    }

    @Test
    fun `with several linked folders each is a folder at the top, and empty ones are hidden`() {
        val linked = listOf(LibraryTree.Linked(root, "Comics"), LibraryTree.Linked(other, "Manga"), LibraryTree.Linked("content://tree/empty", "Empty"))
        val top = LibraryTree.build(listOf(comic("A"), comic("B", "Sub", folder = other), comic("Mine", folder = null)), linked)
        assertEquals(setOf("Comics", "Manga"), top.names().toSet())
        assertEquals(listOf("Mine"), top.comics.titles())
        val manga = top.folders.single { it.name == "Manga" }
        assertEquals(FolderKey(other, ""), manga.key)
        assertEquals(FolderKey(other, "Sub"), manga.folders.single().key)
    }

    @Test
    fun `files of an unlinked folder are left out`() {
        val top = LibraryTree.build(listOf(comic("Gone", folder = "content://tree/old")), single)
        assertEquals(0, top.comicCount)
    }

    @Test
    fun `the same comic twice in a folder is shown once, in two folders once in each`() {
        val top = LibraryTree.build(
            listOf(comic("A", "X"), comic("A copy", "X", id = "A"), comic("A", "Y")),
            single,
        )
        assertEquals(1, top.folders.single { it.name == "X" }.comics.size)
        assertEquals(1, top.folders.single { it.name == "Y" }.comics.size)
        assertEquals(1, top.comicCount) // one comic, however many places
    }

    // --- Counts and progress ---

    @Test
    fun `a folder counts its comics, the unread ones and how far through it is`() {
        val top = LibraryTree.build(
            listOf(
                comic("Done", "S", finished = true, opened = 5),
                comic("Half", "S", opened = 6, page = 4, pages = 10), // page 5 of 10
                comic("New", "S/Inner"),
                comic("Also new", "S/Inner"),
            ),
            single,
        )
        val s = top.folders.single()
        assertEquals(4, s.comicCount)
        assertEquals(3, s.unreadCount) // anything not finished
        assertEquals((1f + 0.5f + 0f + 0f) / 4, s.progress, 1e-6f)
        val tile = LibraryTree.listing(top, sortsOf()).folders.single()
        assertEquals(4 to 3, tile.comicCount to tile.unreadCount)
        assertEquals(setOf("Done", "Half", "New", "Also new"), tile.bookIds.toSet())
    }

    @Test
    fun `reading status`() {
        assertEquals(ReadingStatus.NotStarted, comic("a").status)
        assertEquals(ReadingStatus.InProgress, comic("a", opened = 1).status)
        assertEquals(ReadingStatus.Finished, comic("a", opened = 1, finished = true).status)
        assertEquals(1f, comic("a", opened = 1, page = 3, pages = 10, finished = true).readFraction)
        assertEquals(0f, comic("a", page = 3).readFraction)
    }

    // --- Sorting comics ---

    private val vols = listOf(
        comic("Vol 10", opened = 300, added = 1),
        comic("Vol 2", opened = 0, added = 3),
        comic("vol 1", opened = 100, added = 2, finished = true),
        comic("Vol 3", opened = 200, added = 4),
    )

    @Test
    fun `by name, numbers by value and case ignored`() {
        assertEquals(listOf("vol 1", "Vol 2", "Vol 3", "Vol 10"), LibraryTree.sortComics(vols, byName).titles())
        assertEquals(listOf("Vol 10", "Vol 3", "Vol 2", "vol 1"), LibraryTree.sortComics(vols, byName.copy(descending = true)).titles())
    }

    @Test
    fun `recently read`() {
        val recentFirst = FolderSort(SortMode.RecentlyRead, descending = true)
        assertEquals(listOf("Vol 10", "Vol 3", "vol 1", "Vol 2"), LibraryTree.sortComics(vols, recentFirst).titles())
        assertEquals(listOf("Vol 2", "vol 1", "Vol 3", "Vol 10"), LibraryTree.sortComics(vols, recentFirst.copy(descending = false)).titles())
    }

    @Test
    fun `date added`() {
        val newest = FolderSort(SortMode.DateAdded, descending = true)
        assertEquals(listOf("Vol 3", "Vol 2", "vol 1", "Vol 10"), LibraryTree.sortComics(vols, newest).titles())
        assertEquals(listOf("Vol 10", "vol 1", "Vol 2", "Vol 3"), LibraryTree.sortComics(vols, newest.copy(descending = false)).titles())
    }

    @Test
    fun `unread first, then in progress, then finished, by name within each`() {
        val comics = listOf(
            comic("Done B", opened = 1, finished = true),
            comic("Reading 10", opened = 9),
            comic("New 2"),
            comic("Done A", opened = 2, finished = true),
            comic("Reading 9", opened = 1),
            comic("New 10"),
        )
        val unread = FolderSort(SortMode.UnreadFirst, descending = false)
        assertEquals(
            listOf("New 2", "New 10", "Reading 9", "Reading 10", "Done A", "Done B"),
            LibraryTree.sortComics(comics, unread).titles(),
        )
        // Reversed, the groups swap but names still go A to Z within them.
        assertEquals(
            listOf("Done A", "Done B", "Reading 9", "Reading 10", "New 2", "New 10"),
            LibraryTree.sortComics(comics, unread.copy(descending = true)).titles(),
        )
    }

    @Test
    fun `ties go by name`() {
        val same = listOf(comic("B", added = 5), comic("A", added = 5), comic("C", added = 9))
        assertEquals(listOf("C", "A", "B"), LibraryTree.sortComics(same, FolderSort(SortMode.DateAdded, true)).titles())
    }

    // --- Sorting folders ---

    private val seriesTop = LibraryTree.build(
        listOf(
            comic("a", "Series 10", opened = 50, added = 1, finished = true),
            comic("b", "Series 2", opened = 10, added = 7),
            comic("c", "Series 2/Arc", opened = 90, added = 2, finished = true),
            comic("d", "Series 1", opened = 0, added = 5),
            comic("Loose"),
        ),
        single,
    )

    private fun folderOrder(sort: FolderSort) = LibraryTree.sortFolders(seriesTop.folders, sort).map { it.name }

    @Test
    fun `folders by name`() {
        assertEquals(listOf("Series 1", "Series 2", "Series 10"), folderOrder(byName))
        assertEquals(listOf("Series 10", "Series 2", "Series 1"), folderOrder(byName.copy(descending = true)))
    }

    @Test
    fun `folders by their most recently read comic, including subfolders`() {
        assertEquals(listOf("Series 2", "Series 10", "Series 1"), folderOrder(FolderSort(SortMode.RecentlyRead, true)))
    }

    @Test
    fun `folders by their newest comic`() {
        assertEquals(listOf("Series 2", "Series 1", "Series 10"), folderOrder(FolderSort(SortMode.DateAdded, true)))
        assertEquals(listOf("Series 10", "Series 1", "Series 2"), folderOrder(FolderSort(SortMode.DateAdded, false)))
    }

    @Test
    fun `folders with anything unread first`() {
        assertEquals(listOf("Series 1", "Series 2", "Series 10"), folderOrder(FolderSort(SortMode.UnreadFirst, false)))
        assertEquals(listOf("Series 10", "Series 1", "Series 2"), folderOrder(FolderSort(SortMode.UnreadFirst, true)))
    }

    @Test
    fun `a listing puts folders before comics, each sorted by the folder's own sort`() {
        val listing = LibraryTree.listing(seriesTop, sortsOf(Top to byName.copy(descending = true)))
        assertEquals(listOf("Series 10", "Series 2", "Series 1"), listing.folders.map { it.name })
        assertEquals(listOf("Loose"), listing.comics.titles())
        assertEquals(byName.copy(descending = true), listing.sort)
    }

    @Test
    fun `default sorts - recently read at the top level, name everywhere else`() {
        assertEquals(FolderSort(SortMode.RecentlyRead, true), LibraryTree.defaultSort(Top))
        assertEquals(FolderSort(SortMode.Name, false), LibraryTree.defaultSort(FolderKey(root, "Series")))
        assertEquals(FolderSort(SortMode.Name, false), LibraryTree.defaultSort(FolderKey(root, "")))
    }

    // --- Covers ---

    @Test
    fun `a folder's cover is its first comic in its own sort order`() {
        val top = LibraryTree.build(listOf(comic("Vol 10", "S", added = 9), comic("Vol 2", "S", added = 1)), single)
        val s = FolderKey(root, "S")
        assertEquals("Vol 2", LibraryTree.cover(top.folders[0], sortsOf())?.title)
        assertEquals("Vol 10", LibraryTree.cover(top.folders[0], sortsOf(s to FolderSort(SortMode.DateAdded, true)))?.title)
        // The tile uses the folder's sort, not the sort of the folder it's shown in.
        val tile = LibraryTree.listing(top, sortsOf(Top to byName.copy(descending = true))).folders.single()
        assertEquals("Vol 2", tile.coverBookId)
    }

    @Test
    fun `a folder with no comics of its own takes its cover from its first subfolder`() {
        val top = LibraryTree.build(
            listOf(comic("Z first", "Saga/Arc 2"), comic("B", "Saga/Arc 10"), comic("A", "Saga/Arc 10")),
            single,
        )
        val saga = top.folders.single()
        assertEquals("Z first", LibraryTree.cover(saga, sortsOf())?.title) // Arc 2 before Arc 10
        assertEquals("A", LibraryTree.cover(saga, sortsOf(saga.key to byName.copy(descending = true)))?.title)
        assertEquals("B", LibraryTree.cover(saga, sortsOf(saga.key to byName.copy(descending = true), FolderKey(root, "Saga/Arc 10") to byName.copy(descending = true)))?.title)
    }

    // --- Finding folders and going back ---

    @Test
    fun `finding nested folders`() {
        val top = LibraryTree.build(listOf(comic("x", "A/B/C")), single)
        assertEquals("C", LibraryTree.find(top, FolderKey(root, "A/B/C"))?.name)
        assertNull(LibraryTree.find(top, FolderKey(root, "A/Nope")))
        assertNull(LibraryTree.find(top, FolderKey(other, "A")))
        assertEquals(top, LibraryTree.find(top, Top))
    }

    @Test
    fun `the back stack to a folder`() {
        val key = FolderKey(root, "A/B")
        assertEquals(listOf(Top, FolderKey(root, "A"), key), LibraryTree.stackFor(key, singleLinked = true))
        assertEquals(listOf(Top, FolderKey(root, ""), FolderKey(root, "A"), key), LibraryTree.stackFor(key, singleLinked = false))
        assertEquals(listOf(Top), LibraryTree.stackFor(Top, singleLinked = true))
        assertEquals(listOf(Top, FolderKey(other, "")), LibraryTree.stackFor(FolderKey(other, ""), singleLinked = false))
    }

    @Test
    fun `a stack whose folder has gone stops at the last one still there`() {
        val top = LibraryTree.build(listOf(comic("x", "A/B")), single)
        val stack = listOf(Top, FolderKey(root, "A"), FolderKey(root, "A/Gone"), FolderKey(root, "A/Gone/Deeper"))
        assertEquals(listOf("", "A"), LibraryTree.resolve(top, stack).map { it.name })
        val multi = LibraryTree.build(listOf(comic("x", "A/B")), listOf(LibraryTree.Linked(root, "Comics"), LibraryTree.Linked(other, "Manga")))
        assertEquals(listOf("", "Comics", "A", "B"), LibraryTree.resolve(multi, LibraryTree.stackFor(FolderKey(root, "A/B"), false)).map { it.name })
    }

    // --- Read next ---

    @Test
    fun `the next comic is the next by name, whatever the folder is sorted by`() {
        val folder = listOf(comic("Vol 10", added = 1), comic("Vol 2", added = 2), comic("Vol 1", added = 3), comic("Vol 1 again", id = "Vol 1"))
        assertEquals("Vol 2", LibraryTree.nextByName(folder, "Vol 1")?.title)
        assertEquals("Vol 10", LibraryTree.nextByName(folder, "Vol 2")?.title)
        assertNull(LibraryTree.nextByName(folder, "Vol 10")) // the last one
        assertNull(LibraryTree.nextByName(folder, "elsewhere"))
    }
}
