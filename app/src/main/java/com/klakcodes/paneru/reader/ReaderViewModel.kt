package com.klakcodes.paneru.reader

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.comic.ComicArchive
import com.klakcodes.paneru.comic.ComicFormatException
import com.klakcodes.paneru.library.ComicOpener
import com.klakcodes.paneru.container
import com.klakcodes.paneru.library.ReadingStore
import com.klakcodes.paneru.library.SavedLayout
import com.klakcodes.paneru.panels.PageLayout
import com.klakcodes.paneru.panels.PanelDetector
import com.klakcodes.paneru.panels.PanelEditSession
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.panels.toGrayImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ViewMode { Panels, Page }

data class ReaderState(
    val isOpen: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val bookId: String = "",
    val title: String = "",
    val pageCount: Int = 0,
    val pageIndex: Int = 0,
    val page: Bitmap? = null,
    /** How much more detail the current page has than [page] (see [ComicArchive.detailScale]). Limits zooming in. */
    val pageDetail: Float = 1f,
    val layout: PageLayout? = null,
    val panelIndex: Int = 0,
    val mode: ViewMode = ViewMode.Panels,
    val direction: ReadingDirection = ReadingDirection.LeftToRight,
    val showOutlines: Boolean = false,
    /** The comic the home screen offers to continue, if there is one. */
    val continueTitle: String? = null,
    /** Set while "Edit panels" is open on the current page. */
    val editor: PanelEditSession? = null,
    /** The library file the comic was opened from, or null (e.g. "Open with"). */
    val libraryUri: String? = null,
    /** Set while the end-of-comic panel is shown, after going forward past the last page. */
    val end: EndOfComic? = null,
) {
    val panelCount: Int get() = layout?.panels?.size ?: 0
    val isEditing: Boolean get() = editor != null

    /** On the last page, and on its last panel when reading panel by panel. */
    val isAtEnd: Boolean
        get() = pageCount > 0 && pageIndex == pageCount - 1 &&
            (mode == ViewMode.Page || layout?.isFullPage != false || panelIndex >= panelCount - 1)
}

/** Shown after going forward past the end of a comic. [next] is the comic after it in its folder, by name, if any. */
data class EndOfComic(val next: NextComic?)

/** A comic to read next: its id (for the cover), title and library file. */
data class NextComic(val bookId: String, val title: String, val uri: String)

/** Passed as a panel index to mean "the last panel on the page", whatever that turns out to be. */
private const val LAST_PANEL = Int.MAX_VALUE

class ReaderViewModel(app: Application) : AndroidViewModel(app) {

    private val detector = PanelDetector()
    private val store = app.container.readingStore
    private val books = app.container.books
    private val opener = app.container.opener
    private val library = app.container.library
    @Volatile private var archive: ComicArchive? = null
    private var loadJob: Job? = null
    private var endJob: Job? = null

    /** The open comic, once it's known to be finished (saved, or read to the end before). */
    private var knownFinished: String? = null

    /** Decoded pages, limited by memory (an eighth of what the app may use). */
    private val pages = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }

    /** Detected layouts. The key includes the direction because it changes panel order. */
    private val detected = HashMap<Pair<Int, ReadingDirection>, PageLayout>()

    /** Layouts fixed by hand in the open comic, by page. They win over detection. */
    private var savedLayouts: Map<Int, SavedLayout> = emptyMap()

    /** Pages are decoded up to 1.5x the screen's long side, so zoomed-in panels stay sharp. */
    private val maxPageSide = app.resources.displayMetrics.let { (maxOf(it.widthPixels, it.heightPixels) * 1.5f).toInt() }
        .coerceIn(1600, 3200)

    private val _state = MutableStateFlow(
        ReaderState(
            mode = if (store.wholePages) ViewMode.Page else ViewMode.Panels,
            showOutlines = store.showOutlines,
            direction = store.lastDirection,
            continueTitle = store.lastBook?.title,
        ),
    )
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    init {
        // Move any data from before Room into it now, rather than when the first comic opens.
        viewModelScope.launch { saveQuietly { books.prepare() } }
        // Save the position whenever it changes. Only once a page has loaded, so the empty
        // state while a comic opens never overwrites the saved position.
        viewModelScope.launch {
            state
                .map { if (it.isOpen && it.page != null) Triple(it.bookId, it.pageIndex, it.panelIndex) else null }
                .distinctUntilChanged()
                .collect { pos -> if (pos != null) saveQuietly { books.setPosition(pos.first, pos.second, pos.third) } }
        }
        // Reaching the last page (its last panel, panel by panel) finishes the comic. Going back doesn't undo it.
        viewModelScope.launch {
            state
                .map { if (it.isOpen && it.page != null && it.isAtEnd) it.bookId else null }
                .distinctUntilChanged()
                .collect { id ->
                    if (id != null && id != knownFinished) {
                        knownFinished = id
                        saveQuietly { books.setFinished(id) }
                    }
                }
        }
        // Tidy up copies left by earlier versions and runs (quick: renames and cache deletions).
        opener.tidyUp()
        // The app was closed with a comic open: go straight back into it.
        if (store.wasReading) resumeLast()
    }

    /** Opens a comic handed over by "Open with" (copied in, so "Continue reading" works after a restart). */
    fun open(uri: Uri) = startOpening { opener.fromOpenWith(uri) }

    /** Opens a comic from the library, read in place from its document. */
    fun openFromLibrary(uri: Uri) = startOpening { opener.fromLibrary(uri) }

    fun clearError() = _state.update { it.copy(error = null) }

    /** The id of the comic kept for "Continue reading", if there is one. */
    fun lastBookId(): String? = store.lastBook?.id

    /** Reopens the comic kept for "Continue reading": from the library, or the kept "Open with" copy. */
    fun resumeLast() {
        val last = store.lastBook ?: return
        val libraryUri = last.uri
        if (libraryUri != null) {
            startOpening { opener.fromLibrary(Uri.parse(libraryUri)) }
            return
        }
        val kept = opener.fromKeptCopy(last.id, last.title)
        if (kept == null) {
            store.lastBook = null
            store.wasReading = false
            _state.update { it.copy(continueTitle = null) }
            return
        }
        startOpening { kept }
    }

    /**
     * Opens a comic. With [stayInReader] (reading the next comic), the reader stays on screen while it
     * opens, rather than going back to the library.
     */
    private fun startOpening(stayInReader: Boolean = false, find: suspend () -> ComicOpener.Opened) {
        loadJob?.cancel()
        endJob?.cancel()
        _state.update {
            ReaderState(
                isOpen = stayInReader,
                loading = true,
                // Settings come from the store, so ones a restored backup brought in apply.
                mode = if (store.wholePages) ViewMode.Page else ViewMode.Panels,
                showOutlines = store.showOutlines,
                direction = store.lastDirection,
                continueTitle = it.continueTitle,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                // Close first: opening from "Open with" replaces the kept copy the open comic may read from.
                closeArchive()
                // Solid CBRs and CB7s unpack pages into the cache as they're read; closing the comic clears it.
                val workDir = java.io.File(getApplication<Application>().cacheDir, "pages")
                val book = find()
                val opened = withContext(NonCancellable + Dispatchers.IO) {
                    // Not cancellable, and kept straight away: the archive takes over the source here, and
                    // closeArchive must always be able to close it.
                    ComicArchive.open(book.source, book.title, workDir).also { archive = it }
                }
                // A library comic needs no kept copy any more.
                if (book.libraryUri != null) withContext(Dispatchers.IO) { opener.deleteKeptCopy() }
                val saved = books.open(book.id, opened.title, opened.pageCount)
                savedLayouts = saved.layouts
                knownFinished = if (saved.finished) book.id else null

                // A comic opened for the first time starts in the direction chosen in Settings.
                val direction = saved.direction ?: store.settings.value.newComicDirection.resolve(store.lastDirection)
                val startPage = saved.page.coerceIn(0, opened.pageCount - 1)
                store.lastBook = ReadingStore.LastBook(book.id, opened.title, book.libraryUri)
                store.wasReading = true

                _state.update {
                    it.copy(
                        isOpen = true,
                        bookId = book.id,
                        title = opened.title,
                        pageCount = opened.pageCount,
                        direction = direction,
                        continueTitle = opened.title,
                        libraryUri = book.libraryUri,
                    )
                }
                showPage(startPage, panel = if (startPage == saved.page) saved.panel else 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                closeArchive()
                store.wasReading = false
                _state.update {
                    it.copy(
                        loading = false,
                        isOpen = false,
                        error = when (e) {
                            is ComicFormatException -> e.message
                            is java.io.FileNotFoundException, is SecurityException ->
                                "Couldn't open that comic. Is it still where it was? If its folder was unlinked, link it again."
                            else -> null
                        } ?: "Couldn't open that comic.",
                        continueTitle = store.lastBook?.title,
                    )
                }
            }
        }
    }

    fun close() {
        loadJob?.cancel()
        endJob?.cancel()
        closeArchive()
        store.wasReading = false
        _state.update {
            ReaderState(
                mode = it.mode,
                showOutlines = it.showOutlines,
                direction = it.direction,
                continueTitle = store.lastBook?.title,
            )
        }
    }

    /**
     * Next panel, or the first panel of the next page. In page mode, the next page. Past the end of the
     * comic, the end-of-comic panel.
     */
    fun next() {
        val s = _state.value
        if (s.loading || !s.isOpen || s.isEditing || s.end != null) return
        if (s.mode == ViewMode.Panels && s.panelIndex < s.panelCount - 1) {
            _state.update { it.copy(panelIndex = it.panelIndex + 1) }
        } else if (s.pageIndex < s.pageCount - 1) {
            goTo(s.pageIndex + 1, panel = 0)
        } else if (s.page != null) {
            showEnd()
        }
    }

    /** Shows the end-of-comic panel, with the next comic in the same folder (by name) if there is one. */
    private fun showEnd() {
        if (endJob?.isActive == true) return
        val s = _state.value
        val uri = s.libraryUri
        val id = s.bookId
        endJob = viewModelScope.launch {
            val next = if (uri == null) {
                null
            } else {
                try {
                    library.nextInFolder(uri, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Paneru", "Couldn't look for the next comic", e)
                    null
                }
            }
            val end = EndOfComic(next?.let { NextComic(it.bookId, it.title, it.uri) })
            _state.update { if (it.isOpen && it.bookId == id && !it.isEditing) it.copy(end = end) else it }
        }
    }

    /** Closes the end-of-comic panel, staying on the last page. */
    fun dismissEnd() = _state.update { it.copy(end = null) }

    /** Opens the comic the end-of-comic panel offers, where it was left (or at the start). */
    fun readNext() {
        val next = _state.value.end?.next ?: return
        startOpening(stayInReader = true) { opener.fromLibrary(Uri.parse(next.uri)) }
    }

    /** A comic's cover from the library, or null if it has none. */
    suspend fun cover(bookId: String): ImageBitmap? = withContext(Dispatchers.IO) { library.loadCover(bookId)?.asImageBitmap() }

    /** Previous panel, or the last panel of the previous page. In page mode, the previous page. */
    fun previous() {
        val s = _state.value
        if (s.loading || !s.isOpen || s.isEditing || s.end != null) return
        if (s.mode == ViewMode.Panels && s.panelIndex > 0) {
            _state.update { it.copy(panelIndex = it.panelIndex - 1) }
        } else if (s.pageIndex > 0) {
            goTo(s.pageIndex - 1, panel = if (s.mode == ViewMode.Panels) LAST_PANEL else 0)
        }
    }

    fun jumpToPage(index: Int) {
        val s = _state.value
        if (!s.isEditing && index != s.pageIndex && index in 0 until s.pageCount) goTo(index, panel = 0)
    }

    fun toggleMode() {
        val newMode = if (_state.value.mode == ViewMode.Panels) ViewMode.Page else ViewMode.Panels
        store.wholePages = newMode == ViewMode.Page
        _state.update { it.copy(mode = newMode) }
    }

    fun toggleOutlines() {
        val show = !_state.value.showOutlines
        store.showOutlines = show
        _state.update { it.copy(showOutlines = show) }
    }

    /** Switching between left-to-right and manga order re-runs detection for the current page. */
    fun toggleDirection() {
        val s = _state.value
        if (s.isEditing) return
        val newDirection = if (s.direction == ReadingDirection.LeftToRight) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight
        store.lastDirection = newDirection
        if (s.isOpen) viewModelScope.launch { saveQuietly { books.setDirection(s.bookId, newDirection) } }
        _state.update { it.copy(direction = newDirection) }
        if (s.isOpen) goTo(s.pageIndex, panel = 0)
    }

    private fun goTo(index: Int, panel: Int) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                showPage(index, panel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Couldn't show page ${index + 1}.") }
            }
        }
    }

    /** Shows page [index] at [panel], which is clamped to the panels found (so [LAST_PANEL] means the last one). */
    private suspend fun showPage(index: Int, panel: Int) {
        _state.update { it.copy(loading = true, error = null) }
        val direction = _state.value.direction
        val (bitmap, layout) = loadPage(index, direction)
        _state.update {
            it.copy(
                loading = false,
                pageIndex = index,
                page = bitmap,
                pageDetail = archive?.detailScale(index, bitmap) ?: 1f,
                layout = layout,
                panelIndex = panel.coerceIn(0, layout.panels.lastIndex),
            )
        }
        // Get the next page ready so turning the page doesn't wait.
        if (index + 1 < _state.value.pageCount) {
            viewModelScope.launch { runCatching { loadPage(index + 1, direction) } }
        }
    }

    private suspend fun loadPage(index: Int, direction: ReadingDirection): Pair<Bitmap, PageLayout> {
        val book = archive ?: error("No comic is open.")
        val bitmap = pages.get(index)
            ?: withContext(Dispatchers.IO) { book.decodePage(index, maxPageSide) }.also { pages.put(index, it) }
        val layout = savedLayouts[index]?.layoutFor(direction) ?: detect(index, bitmap, direction)
        return bitmap to layout
    }

    /** What the detector finds on page [index], ignoring any hand edits. */
    private suspend fun detect(index: Int, bitmap: Bitmap, direction: ReadingDirection): PageLayout {
        val key = index to direction
        return detected[key]
            ?: withContext(Dispatchers.Default) { detector.detect(bitmap.toGrayImage(), direction) }.also { detected[key] = it }
    }

    /**
     * A sharper copy of [region] (0..1 fractions) of page [index] at about [width] x [height] pixels, for
     * the reader's zoom. Null if it can't be drawn, or the comic changed in the meantime.
     */
    suspend fun renderSharper(index: Int, region: PanelRect, width: Int, height: Int): Bitmap? {
        val book = archive ?: return null
        val drawn = withContext(Dispatchers.IO) {
            // Out of memory included: a sharper copy is a nicety, never worth crashing for.
            runCatching { book.renderRegion(index, region, width, height) }
                .onFailure { Log.w("Paneru", "Couldn't draw a sharper copy of page ${index + 1}", it) }
                .getOrNull()
        }
        return drawn?.takeIf { archive === book }
    }

    /** Opens "Edit panels" on the current page, starting from its saved layout or what the detector found. */
    fun startEditing() {
        val s = _state.value
        val bitmap = s.page ?: return
        if (s.loading || s.isEditing || !s.isOpen || s.end != null) return
        val index = s.pageIndex
        val direction = s.direction
        viewModelScope.launch {
            val auto = detect(index, bitmap, direction)
            val autoPanels = if (auto.isFullPage) emptyList() else auto.panels
            val current = savedLayouts[index]?.panelsFor(direction) ?: autoPanels
            _state.update {
                if (it.isOpen && !it.loading && !it.isEditing && it.pageIndex == index && it.direction == direction) {
                    it.copy(editor = PanelEditSession(current, direction, detected = autoPanels))
                } else {
                    it
                }
            }
        }
    }

    /** Applies an editing action to the open edit session, e.g. `edit { it.mergeSelected() }`. */
    fun edit(action: (PanelEditSession) -> PanelEditSession) {
        _state.update { s -> s.editor?.let { s.copy(editor = action(it)) } ?: s }
    }

    fun cancelEditing() = _state.update { it.copy(editor = null) }

    /**
     * Saves the edited panels for the current page and shows them straight away. Panels that match
     * what the detector found aren't stored, so Reset then Save makes the page automatic again.
     */
    fun saveEdits() {
        val s = _state.value
        val editor = s.editor ?: return
        if (!editor.isDirty) {
            cancelEditing()
            return
        }
        val index = s.pageIndex
        val bookId = s.bookId
        val saved = if (editor.panels == editor.detected) null else SavedLayout(editor.direction, editor.panels)
        savedLayouts = if (saved == null) savedLayouts - index else savedLayouts + (index to saved)
        val layout = saved?.layoutFor(s.direction) ?: detected[index to s.direction] ?: PageLayout.fullPage()
        _state.update {
            it.copy(editor = null, layout = layout, panelIndex = it.panelIndex.coerceIn(0, layout.panels.lastIndex))
        }
        viewModelScope.launch {
            try {
                books.saveLayout(bookId, index, saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = "Couldn't save the panels: ${e.message}") }
            }
        }
    }

    /** Runs a background save. A failure is logged rather than shown: losing a reading position isn't worth interrupting for. */
    private suspend fun saveQuietly(write: suspend () -> Unit) {
        try {
            write()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Paneru", "Couldn't save reading state", e)
        }
    }

    private fun closeArchive() {
        archive?.close()
        archive = null
        pages.evictAll()
        detected.clear()
        savedLayouts = emptyMap()
    }

    override fun onCleared() = closeArchive()
}
