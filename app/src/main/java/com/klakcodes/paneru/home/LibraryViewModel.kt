package com.klakcodes.paneru.home

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.container
import com.klakcodes.paneru.library.Library
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LibraryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

data class LibraryState(
    /** False until the database has answered, so the empty-library welcome doesn't flash up. */
    val loaded: Boolean = false,
    val items: List<LibraryItem> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val scanning: Library.ScanProgress? = null,
    val problem: String? = null,
    /** Changes when covers are added, so tiles without one look again. */
    val coverVersion: Int = 0,
)

/** The home screen's library: the comics, the linked folders and scan progress. The work happens in [Library]. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val library = app.container.library

    val state: StateFlow<LibraryState> =
        combine(library.items, library.folders, library.scanning, library.problem, library.coverVersion) { items, folders, scanning, problem, covers ->
            LibraryState(loaded = true, items = items, folders = folders, scanning = scanning, problem = problem, coverVersion = covers)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    init {
        // Pick up comics added to the linked folders since last time.
        library.scan()
    }

    fun addFolder(tree: Uri) = library.addFolder(tree)
    fun addFile(uri: Uri) = library.addFile(uri)
    fun removeFolder(uri: String) = library.removeFolder(uri)
    fun remove(bookId: String) = library.remove(bookId)
    fun rescan() = library.scan()
    fun clearProblem() = library.clearProblem()

    suspend fun cover(bookId: String): ImageBitmap? = withContext(Dispatchers.IO) { library.loadCover(bookId)?.asImageBitmap() }
}
