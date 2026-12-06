package com.klakcodes.paneru.reader

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.comic.ComicArchive
import com.klakcodes.paneru.comic.ComicImporter
import com.klakcodes.paneru.library.ReadingStore
import com.klakcodes.paneru.panels.PageLayout
import com.klakcodes.paneru.panels.PanelDetector
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.panels.toGrayImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    val layout: PageLayout? = null,
    val panelIndex: Int = 0,
    val mode: ViewMode = ViewMode.Panels,
    val direction: ReadingDirection = ReadingDirection.LeftToRight,
    val showOutlines: Boolean = false,
    /** The comic the home screen offers to continue, if there is one. */
    val continueTitle: String? = null,
) {
    val panelCount: Int get() = layout?.panels?.size ?: 0
}

/** Passed as a panel index to mean "the last panel on the page", whatever that turns out to be. */
private const val LAST_PANEL = Int.MAX_VALUE

class ReaderViewModel(app: Application) : AndroidViewModel(app) {

    private val detector = PanelDetector()
    private val store = ReadingStore(app)
    private var archive: ComicArchive? = null
    private var loadJob: Job? = null

    /** Decoded pages, limited by memory (an eighth of what the app may use). */
    private val pages = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }

    /** Detected layouts. The key includes the direction because it changes panel order. */
    private val layouts = HashMap<Pair<Int, ReadingDirection>, PageLayout>()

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
        // Save the position whenever it changes. Only once a page has loaded, so the empty
        // state while a comic opens never overwrites the saved position.
        viewModelScope.launch {
            state
                .map { if (it.isOpen && it.page != null) Triple(it.bookId, it.pageIndex, it.panelIndex) else null }
                .distinctUntilChanged()
                .collect { pos -> if (pos != null) store.setPosition(pos.first, pos.second, pos.third) }
        }
        // The app was closed with a comic open: go straight back into it.
        if (store.wasReading) resumeLast()
    }

    /** Opens a comic the user picked. A comic read before opens where it was left. */
    fun open(uri: Uri) = startOpening { ComicImporter.import(getApplication(), uri) }

    /** Reopens the comic kept for "Continue reading". */
    fun resumeLast() {
        val last = store.lastBook ?: return
        val file = ComicImporter.currentFile(getApplication())
        if (!file.exists()) {
            store.lastBook = null
            store.wasReading = false
            _state.update { it.copy(continueTitle = null) }
            return
        }
        startOpening { ComicImporter.Imported(last.id, file, last.title) }
    }

    private fun startOpening(source: suspend () -> ComicImporter.Imported) {
        loadJob?.cancel()
        _state.update {
            ReaderState(
                loading = true,
                mode = it.mode,
                showOutlines = it.showOutlines,
                direction = it.direction,
                continueTitle = it.continueTitle,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                // Close first: importing a new comic replaces the file the open one reads from.
                closeArchive()
                val book = source()
                val opened = withContext(Dispatchers.IO) { ComicArchive.open(book.file, book.title) }
                archive = opened

                val direction = store.direction(book.id) ?: store.lastDirection
                val saved = store.position(book.id)
                val startPage = saved.page.coerceIn(0, opened.pageCount - 1)
                store.lastBook = ReadingStore.LastBook(book.id, opened.title)
                store.wasReading = true

                _state.update {
                    it.copy(
                        isOpen = true,
                        bookId = book.id,
                        title = opened.title,
                        pageCount = opened.pageCount,
                        direction = direction,
                        continueTitle = opened.title,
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
                        error = e.message ?: "Couldn't open that comic.",
                        continueTitle = store.lastBook?.title,
                    )
                }
            }
        }
    }

    fun close() {
        loadJob?.cancel()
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

    /** Next panel, or the first panel of the next page. In page mode, the next page. */
    fun next() {
        val s = _state.value
        if (s.loading || !s.isOpen) return
        if (s.mode == ViewMode.Panels && s.panelIndex < s.panelCount - 1) {
            _state.update { it.copy(panelIndex = it.panelIndex + 1) }
        } else if (s.pageIndex < s.pageCount - 1) {
            goTo(s.pageIndex + 1, panel = 0)
        }
    }

    /** Previous panel, or the last panel of the previous page. In page mode, the previous page. */
    fun previous() {
        val s = _state.value
        if (s.loading || !s.isOpen) return
        if (s.mode == ViewMode.Panels && s.panelIndex > 0) {
            _state.update { it.copy(panelIndex = it.panelIndex - 1) }
        } else if (s.pageIndex > 0) {
            goTo(s.pageIndex - 1, panel = if (s.mode == ViewMode.Panels) LAST_PANEL else 0)
        }
    }

    fun jumpToPage(index: Int) {
        val s = _state.value
        if (index != s.pageIndex && index in 0 until s.pageCount) goTo(index, panel = 0)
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
        val newDirection = if (s.direction == ReadingDirection.LeftToRight) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight
        if (s.isOpen) store.setDirection(s.bookId, newDirection) else store.lastDirection = newDirection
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
        val key = index to direction
        val layout = layouts[key]
            ?: withContext(Dispatchers.Default) { detector.detect(bitmap.toGrayImage(), direction) }.also { layouts[key] = it }
        return bitmap to layout
    }

    private fun closeArchive() {
        archive?.close()
        archive = null
        pages.evictAll()
        layouts.clear()
    }

    override fun onCleared() = closeArchive()
}
