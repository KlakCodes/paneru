package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.db.LayoutPanelEntity
import com.klakcodes.paneru.library.db.LayoutRows
import com.klakcodes.paneru.library.db.PageLayoutEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutRowsTest {

    private val a = PanelRect(0.05f, 0.04f, 0.48f, 0.5f)
    private val b = PanelRect(0.52f, 0.04f, 0.95f, 0.5f)
    private val c = PanelRect(0.05f, 0.55f, 0.95f, 0.96f)

    @Test
    fun `rows keep reading order in position`() {
        val (page, panels) = LayoutRows.toRows("book1", 4, SavedLayout(ReadingDirection.RightToLeft, listOf(b, a, c)))
        assertEquals(PageLayoutEntity("book1", 4, ReadingDirection.RightToLeft), page)
        assertEquals(listOf(0, 1, 2), panels.map { it.position })
        assertEquals(LayoutPanelEntity("book1", 4, 0, b.left, b.top, b.right, b.bottom), panels[0])
    }

    @Test
    fun `round trip through rows`() {
        val layouts = mapOf(
            1 to SavedLayout(ReadingDirection.LeftToRight, listOf(c, a, b)),
            6 to SavedLayout(ReadingDirection.RightToLeft, emptyList()),
        )
        val rows = layouts.map { (page, layout) -> LayoutRows.toRows("book1", page, layout) }
        val back = LayoutRows.fromRows(rows.map { it.first }, rows.flatMap { it.second }.shuffled(kotlin.random.Random(1)))
        assertEquals(layouts, back)
    }

    @Test
    fun `panels without a page row are dropped`() {
        val stray = LayoutPanelEntity("book1", 9, 0, a.left, a.top, a.right, a.bottom)
        assertEquals(emptyMap<Int, SavedLayout>(), LayoutRows.fromRows(emptyList(), listOf(stray)))
    }
}
