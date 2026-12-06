package com.klakcodes.paneru.library.db

import com.klakcodes.paneru.library.SavedLayout
import com.klakcodes.paneru.panels.PanelRect

/**
 * Converts between [SavedLayout] and its database rows. Pure Kotlin, so it's covered by JVM tests; the
 * entities are plain data classes whose Room annotations do nothing outside Room.
 */
object LayoutRows {

    /** [editedAt] is when the layout was saved (0 if unknown). */
    fun toRows(bookId: String, pageIndex: Int, layout: SavedLayout, editedAt: Long = 0): Pair<PageLayoutEntity, List<LayoutPanelEntity>> =
        PageLayoutEntity(bookId, pageIndex, layout.direction, editedAt) to layout.panels.mapIndexed { i, p ->
            LayoutPanelEntity(bookId, pageIndex, position = i, left = p.left, top = p.top, right = p.right, bottom = p.bottom)
        }

    /** Builds each page's layout from its rows. Panels are put in [LayoutPanelEntity.position] order; panels of unknown pages are dropped. */
    fun fromRows(pages: List<PageLayoutEntity>, panels: List<LayoutPanelEntity>): Map<Int, SavedLayout> {
        val panelsByPage = panels.groupBy { it.pageIndex }
        return pages.associate { page ->
            val rects = panelsByPage[page.pageIndex].orEmpty()
                .sortedBy { it.position }
                .map { PanelRect(it.left, it.top, it.right, it.bottom) }
            page.pageIndex to SavedLayout(page.direction, rects)
        }
    }
}
