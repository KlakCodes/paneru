package com.klakcodes.paneru.reader

import com.klakcodes.paneru.panels.PageLayout
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection

/**
 * Two-page view: which pages are shown together, and how their panels combine. Pure Kotlin, JVM-tested in
 * PagePairsTest.
 *
 * Normally the first page (the cover) is shown alone and the rest in pairs: 1, 2+3, 4+5, ... With
 * [shift], pairs start with the first page: 1+2, 3+4, ... A comic with an odd page out ends on a single page.
 * A view is known by its first (lowest) page index.
 */
object PagePairs {

    /** The first page of the view that shows [page]. */
    fun viewStart(page: Int, shift: Boolean): Int {
        val first = if (shift) 0 else 1
        if (page < first) return page
        return first + (page - first) / 2 * 2
    }

    /** The pages in the view starting at [start]: one or two, in page order. */
    fun pagesOf(start: Int, pageCount: Int, shift: Boolean): List<Int> {
        val paired = start >= (if (shift) 0 else 1) && start + 1 < pageCount
        return if (paired) listOf(start, start + 1) else listOf(start)
    }

    /** The view after the one starting at [start], or null at the end. */
    fun next(start: Int, pageCount: Int, shift: Boolean): Int? =
        (start + pagesOf(start, pageCount, shift).size).takeIf { it < pageCount }

    /** The view before the one starting at [start], or null at the beginning. */
    fun previous(start: Int, shift: Boolean): Int? = if (start <= 0) null else viewStart(start - 1, shift)

    /**
     * A wide page in a portrait comic: a double-page spread drawn as one image. Wider than tall, with some
     * room, so a square-ish page isn't one.
     */
    fun isSpread(width: Int, height: Int): Boolean = width > height * 1.15f

    /**
     * The panels of two pages shown side by side, as fractions of the joined image. The left page takes
     * [leftShare] of its width. The first page's panels come first: the left page in Western comics, the right
     * one in manga. A page shown whole counts as one panel covering it, so panel by panel still visits it.
     */
    fun join(first: PageLayout, second: PageLayout, leftShare: Float, direction: ReadingDirection): PageLayout {
        val firstOnLeft = direction == ReadingDirection.LeftToRight
        fun place(layout: PageLayout, onLeft: Boolean): List<PanelRect> {
            val x0 = if (onLeft) 0f else leftShare
            val width = if (onLeft) leftShare else 1f - leftShare
            val panels = if (layout.isFullPage) listOf(PanelRect.FullPage) else layout.panels
            return panels.map { PanelRect(x0 + it.left * width, it.top, x0 + it.right * width, it.bottom) }
        }
        val panels = place(first, onLeft = firstOnLeft) + place(second, onLeft = !firstOnLeft)
        return PageLayout(panels, isFullPage = false, isEdited = first.isEdited || second.isEdited)
    }
}
