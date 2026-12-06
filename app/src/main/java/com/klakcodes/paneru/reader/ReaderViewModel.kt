package com.klakcodes.paneru.reader

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.comic.ComicArchive
import com.klakcodes.paneru.comic.ComicImporter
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ViewMode { Panels, Page }

data class ReaderState(
    val isOpen: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val title: String = "",
    val pageCount: Int = 0,
    val pageIndex: Int = 0,
    val page: Bitmap? = null,
    val layout: PageLayout? = null,
    val panelIndex: Int = 0,
    val mode: ViewMode = ViewMode.Panels,
    val direction: ReadingDirection = ReadingDirection.LeftToRight,
    val showOutlines: Boolean = false,
) {
    val panelCount: Int get() = layout?.panels?.size ?: 0
}

class ReaderViewModel(app: Application) : AndroidViewModel(app) {

    private val detector = PanelDetector()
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

    private val _state = MutableStateFlow(ReaderState())
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    fun open(uri: Uri) {
        loadJob?.cancel()
        _state.update { ReaderState(loading = true, direction = it.direction, mode = it.mode, showOutlines = it.showOutlines) }
        loadJob = viewModelScope.launch {
            try {
                val imported = ComicImporter.copyToCache(getApplication(), uri)
                val opened = withContext(Dispatchers.IO) { ComicArchive.open(imported.file, imported.title) }
                closeArchive()
                archive = opened
                _state.update { it.copy(isOpen = true, title = opened.title, pageCount = opened.pageCount) }
                showPage(0, lastPanel = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, isOpen = false, error = e.message ?: "Couldn't open that comic.") }
            }
        }
    }

    fun close() {
        loadJob?.cancel()
        closeArchive()
        _state.update { ReaderState(direction = it.direction, mode = it.mode, showOutlines = it.showOutlines) }
    }

    /** Next panel, or the first panel of the next page. In page mode, the next page. */
    fun next() {
        val s = _state.value
        if (s.loading || !s.isOpen) return
        if (s.mode == ViewMode.Panels && s.panelIndex < s.panelCount - 1) {
            _state.update { it.copy(panelIndex = it.panelIndex + 1) }
        } else if (s.pageIndex < s.pageCount - 1) {
            goTo(s.pageIndex + 1, lastPanel = false)
        }
    }

    /** Previous panel, or the last panel of the previous page. In page mode, the previous page. */
    fun previous() {
        val s = _state.value
        if (s.loading || !s.isOpen) return
        if (s.mode == ViewMode.Panels && s.panelIndex > 0) {
            _state.update { it.copy(panelIndex = it.panelIndex - 1) }
        } else if (s.pageIndex > 0) {
            goTo(s.pageIndex - 1, lastPanel = s.mode == ViewMode.Panels)
        }
    }

    fun jumpToPage(index: Int) {
        val s = _state.value
        if (index != s.pageIndex && index in 0 until s.pageCount) goTo(index, lastPanel = false)
    }

    fun toggleMode() = _state.update {
        it.copy(mode = if (it.mode == ViewMode.Panels) ViewMode.Page else ViewMode.Panels)
    }

    fun toggleOutlines() = _state.update { it.copy(showOutlines = !it.showOutlines) }

    /** Switching between left-to-right and manga order re-runs detection for the current page. */
    fun toggleDirection() {
        val s = _state.value
        val newDirection = if (s.direction == ReadingDirection.LeftToRight) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight
        _state.update { it.copy(direction = newDirection) }
        if (s.isOpen) goTo(s.pageIndex, lastPanel = false)
    }

    private fun goTo(index: Int, lastPanel: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                showPage(index, lastPanel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Couldn't show page ${index + 1}.") }
            }
        }
    }

    private suspend fun showPage(index: Int, lastPanel: Boolean) {
        _state.update { it.copy(loading = true, error = null) }
        val direction = _state.value.direction
        val (bitmap, layout) = loadPage(index, direction)
        _state.update {
            it.copy(
                loading = false,
                pageIndex = index,
                page = bitmap,
                layout = layout,
                panelIndex = if (lastPanel) layout.panels.lastIndex else 0,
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
