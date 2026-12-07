package com.klakcodes.paneru.library

import com.klakcodes.paneru.comic.NaturalOrder
import com.klakcodes.paneru.library.db.LibraryEntry

/** The ways a library folder can be sorted. Stored by name (Room and backups), so don't rename them. */
enum class SortMode {
    /** By title, numbers by value ("Vol 2" before "Vol 10"). */
    Name,

    /** By when it was last opened. */
    RecentlyRead,

    /** By when a scan first found it. */
    DateAdded,

    /** Not started, then in progress, then finished; by name within each. */
    UnreadFirst;

    /** The direction a mode starts in when it's picked: A to Z, newest first, unread first. */
    val defaultDescending: Boolean get() = this == RecentlyRead || this == DateAdded
}

/** How a folder is sorted. [descending] reverses the mode's ascending order (Z to A, newest first, finished first). */
data class FolderSort(val mode: SortMode, val descending: Boolean)

/** A folder in the library: a linked folder's Uri and a path within it ("" for its top), or [Top]. */
data class FolderKey(val folderUri: String, val path: String) {
    val isTop: Boolean get() = this == Top

    companion object {
        /** The top level of the library. */
        val Top = FolderKey("", "")
    }
}

/** Where a comic is in its reading: not opened yet, opened, or read to the end. */
enum class ReadingStatus { NotStarted, InProgress, Finished }

val LibraryEntry.status: ReadingStatus
    get() = when {
        finished -> ReadingStatus.Finished
        lastOpenedAt > 0 -> ReadingStatus.InProgress
        else -> ReadingStatus.NotStarted
    }

/** How much of a comic has been read, 0..1: finished is 1, otherwise the page reached. */
val LibraryEntry.readFraction: Float
    get() = when {
        finished -> 1f
        lastOpenedAt > 0 && pageCount > 0 -> ((page + 1f) / pageCount).coerceIn(0f, 1f)
        else -> 0f
    }

/**
 * The library as folders, built from each comic file's linked folder and its path inside it. Pure Kotlin
 * (JVM-tested): building the tree, folder stats and covers, sorting and finding the next comic.
 *
 * - Only folders with comics somewhere inside them exist; empty ones never appear.
 * - With one linked folder, the top level is that folder's contents. With more, each is a folder at the
 *   top. Comics added on their own are always at the top level.
 * - The same comic twice in one folder is shown once; in two folders, once in each.
 */
object LibraryTree {

    /** A linked folder: its tree Uri and the name shown for it. */
    data class Linked(val uri: String, val name: String)

    class Folder(val key: FolderKey, val name: String, val folders: List<Folder>, val comics: List<LibraryEntry>) {
        /** Every comic inside, subfolders included, each comic once. */
        val allComics: List<LibraryEntry> by lazy {
            val seen = LinkedHashMap<String, LibraryEntry>()
            fun collect(f: Folder) {
                f.comics.forEach { seen.putIfAbsent(it.bookId, it) }
                f.folders.forEach(::collect)
            }
            collect(this)
            seen.values.toList()
        }
        val comicCount: Int get() = allComics.size
        /** Comics not yet read to the end. */
        val unreadCount: Int by lazy { allComics.count { !it.finished } }
        /** How much of the folder has been read, 0..1 (each comic counts equally). */
        val progress: Float by lazy { if (allComics.isEmpty()) 0f else allComics.sumOf { it.readFraction.toDouble() }.toFloat() / allComics.size }
        val lastReadAt: Long by lazy { allComics.maxOfOrNull { it.lastOpenedAt } ?: 0 }
        val newestAddedAt: Long by lazy { allComics.maxOfOrNull { it.addedAt } ?: 0 }
    }

    /** A folder as the library screen shows it: subfolders first, then comics, both sorted. */
    data class Listing(val key: FolderKey, val name: String, val sort: FolderSort, val folders: List<FolderTile>, val comics: List<LibraryEntry>)

    data class FolderTile(
        val key: FolderKey,
        val name: String,
        val comicCount: Int,
        val unreadCount: Int,
        val progress: Float,
        /** The comic whose cover stands for the folder, or null if none. */
        val coverBookId: String?,
        /** Every comic inside, for removing the folder from the library. */
        val bookIds: List<String>,
    )

    fun defaultSort(key: FolderKey): FolderSort =
        if (key.isTop) FolderSort(SortMode.RecentlyRead, descending = true) else FolderSort(SortMode.Name, descending = false)

    /** Builds the tree. [entries] are the library's visible comic files; files of folders not in [linked] are left out. */
    fun build(entries: List<LibraryEntry>, linked: List<Linked>): Folder {
        val byFolder = entries.groupBy { it.folderUri }
        val roots = linked.distinctBy { it.uri }.map { root(it, byFolder[it.uri].orEmpty()) }
        val singles = byFolder[null].orEmpty()
        return if (roots.size == 1) {
            val only = roots[0]
            Folder(FolderKey.Top, "", only.folders, distinctComics(only.comics + singles))
        } else {
            Folder(FolderKey.Top, "", roots.filter { it.comicCount > 0 }, distinctComics(singles))
        }
    }

    private class Builder {
        val children = LinkedHashMap<String, Builder>()
        val comics = ArrayList<LibraryEntry>()
    }

    private fun root(linked: Linked, entries: List<LibraryEntry>): Folder {
        val top = Builder()
        for (e in entries) {
            var node = top
            for (part in segments(e.path)) node = node.children.getOrPut(part) { Builder() }
            node.comics += e
        }
        fun freeze(b: Builder, path: String, name: String): Folder = Folder(
            FolderKey(linked.uri, path),
            name,
            b.children.map { (child, cb) -> freeze(cb, if (path.isEmpty()) child else "$path/$child", child) },
            distinctComics(b.comics),
        )
        return freeze(top, "", linked.name)
    }

    private fun segments(path: String) = path.split('/').filter { it.isNotEmpty() }

    /** One entry per comic. Of two files of the same comic, the one found first (then the lower Uri) is kept. */
    private fun distinctComics(entries: List<LibraryEntry>): List<LibraryEntry> =
        entries.sortedWith(compareBy<LibraryEntry> { it.addedAt }.thenBy { it.uri }).distinctBy { it.bookId }

    /** The folder for [key], or null if it doesn't exist (any more). */
    fun find(top: Folder, key: FolderKey): Folder? {
        if (top.key == key) return top
        for (f in top.folders) {
            if (f.key.folderUri != key.folderUri) continue
            if (f.key == key) return f
            if (f.key.path.isEmpty() || key.path.startsWith(f.key.path + "/")) find(f, key)?.let { return it }
        }
        return null
    }

    /**
     * The folders from the top down to [key], for the back stack: e.g. [Top, Series, Series/Arc]. With more
     * than one linked folder ([singleLinked] false), a linked folder's top is a level of its own.
     */
    fun stackFor(key: FolderKey, singleLinked: Boolean): List<FolderKey> {
        if (key.isTop) return listOf(FolderKey.Top)
        val stack = mutableListOf(FolderKey.Top)
        if (!singleLinked) stack += FolderKey(key.folderUri, "")
        var path = ""
        for (part in segments(key.path)) {
            path = if (path.isEmpty()) part else "$path/$part"
            stack += FolderKey(key.folderUri, path)
        }
        return stack
    }

    /** The longest start of [stack] whose folders all exist in [top]: where to be after the library changes. */
    fun resolve(top: Folder, stack: List<FolderKey>): List<Folder> {
        val found = mutableListOf(top)
        for (key in stack.drop(1)) {
            val next = find(found.last(), key) ?: break
            found += next
        }
        return found
    }

    private val byName: Comparator<String> = NaturalOrder

    /** Comics in [sort] order. Ties (and everything in a mode's group) go by name, A to Z. */
    fun sortComics(comics: List<LibraryEntry>, sort: FolderSort): List<LibraryEntry> {
        val name = compareBy(byName) { e: LibraryEntry -> e.title }.thenBy { it.bookId }
        val primary: Comparator<LibraryEntry> = when (sort.mode) {
            SortMode.Name -> name
            SortMode.RecentlyRead -> compareBy { it.lastOpenedAt }
            SortMode.DateAdded -> compareBy { it.addedAt }
            SortMode.UnreadFirst -> compareBy { it.status.ordinal }
        }
        return comics.sortedWith((if (sort.descending) primary.reversed() else primary).then(name))
    }

    /** Folders in [sort] order: by name, their most recently read comic, their newest comic, or whether they have anything unread. */
    fun sortFolders(folders: List<Folder>, sort: FolderSort): List<Folder> {
        val name = compareBy(byName) { f: Folder -> f.name }.thenBy { it.key.path }.thenBy { it.key.folderUri }
        val primary: Comparator<Folder> = when (sort.mode) {
            SortMode.Name -> name
            SortMode.RecentlyRead -> compareBy { it.lastReadAt }
            SortMode.DateAdded -> compareBy { it.newestAddedAt }
            SortMode.UnreadFirst -> compareBy { if (it.unreadCount > 0) 0 else 1 }
        }
        return folders.sortedWith((if (sort.descending) primary.reversed() else primary).then(name))
    }

    /**
     * The comic whose cover stands for [folder]: its first comic in its own sort order, or if it has no
     * comics of its own, the cover of its first subfolder (in the same order) that has one.
     */
    fun cover(folder: Folder, sortOf: (FolderKey) -> FolderSort): LibraryEntry? {
        val sort = sortOf(folder.key)
        sortComics(folder.comics, sort).firstOrNull()?.let { return it }
        for (sub in sortFolders(folder.folders, sort)) cover(sub, sortOf)?.let { return it }
        return null
    }

    /** What the library screen shows for [folder], sorted as [sortOf] says. */
    fun listing(folder: Folder, sortOf: (FolderKey) -> FolderSort): Listing {
        val sort = sortOf(folder.key)
        val tiles = sortFolders(folder.folders, sort).map { f ->
            FolderTile(f.key, f.name, f.comicCount, f.unreadCount, f.progress, cover(f, sortOf)?.bookId, f.allComics.map { it.bookId })
        }
        return Listing(folder.key, folder.name, sort, tiles, sortComics(folder.comics, sort))
    }

    /**
     * The comic after [bookId] among [siblings] (the comics in its folder) in name order, whatever order the
     * folder is shown in. Null on the last one, or if [bookId] isn't there.
     */
    fun nextByName(siblings: List<LibraryEntry>, bookId: String): LibraryEntry? {
        val sorted = sortComics(distinctComics(siblings), FolderSort(SortMode.Name, descending = false))
        val i = sorted.indexOfFirst { it.bookId == bookId }
        return if (i < 0) null else sorted.getOrNull(i + 1)
    }
}
