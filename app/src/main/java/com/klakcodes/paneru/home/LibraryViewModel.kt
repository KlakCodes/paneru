package com.klakcodes.paneru.home

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.container
import com.klakcodes.paneru.library.Backups.Companion.isLinked
import com.klakcodes.paneru.library.FolderKey
import com.klakcodes.paneru.library.FolderSort
import com.klakcodes.paneru.library.Library
import com.klakcodes.paneru.library.LibraryTree
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LibraryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

data class LibraryState(
    /** False until the database has answered, so the empty-library welcome doesn't flash up. */
    val loaded: Boolean = false,
    /** The folder shown: its subfolders and comics, sorted. */
    val listing: LibraryTree.Listing? = null,
    /** The folders from the top level down to the one shown. More than one means Back goes up a level. */
    val path: List<FolderKey> = listOf(FolderKey.Top),
    /** No comics in the library at all. */
    val isEmpty: Boolean = true,
    /** Every comic in the library. */
    val bookIds: Set<String> = emptySet(),
    val folders: List<FolderEntity> = emptyList(),
    val scanning: Library.ScanProgress? = null,
    val problem: String? = null,
    /** Changes when covers are added, so tiles without one look again. */
    val coverVersion: Int = 0,
    /** A backup or restore is running. */
    val backupBusy: Boolean = false,
    /** What the last backup or restore did, shown once. */
    val backupNotice: String? = null,
    /** Folders from a restored backup that aren't linked here yet. */
    val foldersToRelink: List<Backup.Folder> = emptyList(),
) {
    val canGoUp: Boolean get() = path.size > 1
}

/**
 * The home screen's library: the folder being looked at (see [LibraryTree]), the linked folders and scan
 * progress. The work happens in [Library].
 *
 * Which folder is open, and where each folder was scrolled to, live here rather than in the screen, so
 * they're still there after reading a comic.
 */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val library = app.container.library

    private val backups = app.container.backups

    /** The folders opened, from the top level down. Folders that have gone are skipped when it's shown. */
    private val stack = MutableStateFlow(listOf(FolderKey.Top))

    /** Where each folder's grid was scrolled to: first visible item and its offset. */
    private val scrollPositions = HashMap<FolderKey, Pair<Int, Int>>()

    private val tree = combine(library.entries, library.folders, library.sorts, stack) { entries, folders, sorts, stack ->
        val top = LibraryTree.build(entries, folders.map { LibraryTree.Linked(it.uri, it.name) })
        val sortBy = sorts.associate { FolderKey(it.folderUri, it.path) to FolderSort(it.mode, it.descending) }
        val path = LibraryTree.resolve(top, stack)
        LibraryState(
            loaded = true,
            listing = LibraryTree.listing(path.last()) { sortBy[it] ?: LibraryTree.defaultSort(it) },
            path = path.map { it.key },
            isEmpty = entries.isEmpty(),
            bookIds = entries.mapTo(HashSet()) { it.bookId },
            folders = folders,
        )
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<LibraryState> =
        combine(tree, library.scanning, library.problem, library.coverVersion) { s, scanning, problem, covers ->
            s.copy(scanning = scanning, problem = problem, coverVersion = covers)
        }.combine(combine(backups.busy, backups.notice, backups.foldersToRelink, ::Triple)) { s, (busy, notice, relink) ->
            // A folder linked again (the same one, or one with the same name) stops being asked for.
            s.copy(backupBusy = busy, backupNotice = notice, foldersToRelink = relink.filter { !it.isLinked(s.folders) })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    init {
        // Pick up comics added to the linked folders since last time.
        library.scan()
    }

    fun openFolder(key: FolderKey) {
        stack.value = state.value.path + key
    }

    /** Goes up one level. */
    fun goUp() {
        val path = state.value.path
        if (path.size > 1) stack.value = path.dropLast(1)
    }

    /** Opens the folder a library comic is in (the top level if it's on its own, or not in the library). */
    suspend fun showFolderOf(uri: String?) {
        val key = uri?.let { library.folderOf(it) } ?: FolderKey.Top
        stack.value = LibraryTree.stackFor(key, singleLinked = library.folders.first().size == 1)
    }

    fun setSort(key: FolderKey, sort: FolderSort) = library.setSort(key, sort)

    fun saveScroll(key: FolderKey, index: Int, offset: Int) {
        scrollPositions[key] = index to offset
    }

    fun savedScroll(key: FolderKey): Pair<Int, Int> = scrollPositions[key] ?: (0 to 0)

    fun addFolder(tree: Uri) = library.addFolder(tree)
    fun addFile(uri: Uri) = library.addFile(uri)
    fun removeFolder(uri: String) = library.removeFolder(uri)
    fun remove(entry: LibraryEntry) = library.remove(entry.bookId)
    fun removeAll(bookIds: List<String>) = library.removeAll(bookIds)
    fun rescan() = library.scan()
    fun clearProblem() = library.clearProblem()

    fun backUp(uri: Uri) = backups.backUp(uri)
    fun restore(uri: Uri) = backups.restore(uri)
    fun clearBackupNotice() = backups.clearNotice()
    fun dismissRelink() = backups.dismissRelink()

    suspend fun cover(bookId: String): ImageBitmap? = withContext(Dispatchers.IO) { library.loadCover(bookId)?.asImageBitmap() }
}
