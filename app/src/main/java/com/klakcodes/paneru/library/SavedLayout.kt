package com.klakcodes.paneru.library

import com.klakcodes.paneru.panels.PageLayout
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.panels.ReadingOrder

/**
 * The panels fixed by hand on one page, in reading order for [direction].
 * An empty or one-panel list means the page is shown whole.
 */
data class SavedLayout(val direction: ReadingDirection, val panels: List<PanelRect>) {

    /** The panels in reading order for [readingDirection]. If the comic is now read the other way, they're re-sorted. */
    fun panelsFor(readingDirection: ReadingDirection): List<PanelRect> =
        if (readingDirection == direction) panels else ReadingOrder.sort(panels, readingDirection)

    fun layoutFor(readingDirection: ReadingDirection): PageLayout {
        val ordered = panelsFor(readingDirection)
        return if (ordered.size <= 1) PageLayout.fullPage(isEdited = true) else PageLayout(ordered, isFullPage = false, isEdited = true)
    }
}
