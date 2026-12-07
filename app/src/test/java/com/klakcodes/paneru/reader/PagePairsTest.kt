package com.klakcodes.paneru.reader

import com.klakcodes.paneru.panels.PageLayout
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PagePairsTest {

    /** Every view of a comic, as page lists, by walking forward from the first. */
    private fun views(pageCount: Int, shift: Boolean): List<List<Int>> {
        val out = mutableListOf<List<Int>>()
        var start: Int? = 0
        while (start != null) {
            out += PagePairs.pagesOf(start, pageCount, shift)
            start = PagePairs.next(start, pageCount, shift)
        }
        return out
    }

    @Test
    fun `the cover is alone, then pages go in pairs`() {
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), views(6, shift = false))
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4)), views(5, shift = false))
    }

    @Test
    fun `shifted, pairs start with the first page`() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5)), views(6, shift = true))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), views(5, shift = true))
    }

    @Test
    fun `short comics`() {
        assertEquals(listOf(listOf(0)), views(1, shift = false))
        assertEquals(listOf(listOf(0)), views(1, shift = true))
        assertEquals(listOf(listOf(0), listOf(1)), views(2, shift = false))
        assertEquals(listOf(listOf(0, 1)), views(2, shift = true))
    }

    @Test
    fun `any page finds its view, and going back walks the same views`() {
        for (shift in listOf(false, true)) for (count in 1..9) {
            val all = views(count, shift)
            for (view in all) for (page in view) assertEquals(view.first(), PagePairs.viewStart(page, shift))
            val backwards = mutableListOf<Int>()
            var start: Int? = all.last().first()
            while (start != null) {
                backwards += start
                start = PagePairs.previous(start, shift)
            }
            assertEquals("count $count shift $shift", all.map { it.first() }.reversed(), backwards)
        }
    }

    @Test
    fun `shifting keeps the reader near the same page`() {
        // On pages 2+3 (indices 1, 2): shifted, page 2 is now with page 1.
        assertEquals(0, PagePairs.viewStart(1, shift = true))
        assertEquals(1, PagePairs.viewStart(1, shift = false))
        assertNull(PagePairs.previous(0, shift = false))
    }

    @Test
    fun `wide pages are spreads`() {
        assertTrue(PagePairs.isSpread(2000, 1500))
        assertFalse(PagePairs.isSpread(1000, 1500))
        assertFalse(PagePairs.isSpread(1050, 1000)) // nearly square
    }

    private val top = PanelRect(0f, 0f, 1f, 0.5f)
    private val bottom = PanelRect(0f, 0.5f, 1f, 1f)

    @Test
    fun `joined panels read the first page first, on the left in Western comics`() {
        val first = PageLayout(listOf(top, bottom), isFullPage = false)
        val second = PageLayout.fullPage()
        val joined = PagePairs.join(first, second, leftShare = 0.5f, direction = ReadingDirection.LeftToRight)
        assertEquals(
            listOf(PanelRect(0f, 0f, 0.5f, 0.5f), PanelRect(0f, 0.5f, 0.5f, 1f), PanelRect(0.5f, 0f, 1f, 1f)),
            joined.panels,
        )
        assertFalse(joined.isFullPage)
    }

    @Test
    fun `in manga the first page is on the right and still read first`() {
        val first = PageLayout(listOf(top, bottom), isFullPage = false, isEdited = true)
        val second = PageLayout(listOf(top, bottom), isFullPage = false)
        val joined = PagePairs.join(first, second, leftShare = 0.4f, direction = ReadingDirection.RightToLeft)
        assertEquals(
            listOf(
                PanelRect(0.4f, 0f, 1f, 0.5f), PanelRect(0.4f, 0.5f, 1f, 1f),
                PanelRect(0f, 0f, 0.4f, 0.5f), PanelRect(0f, 0.5f, 0.4f, 1f),
            ),
            joined.panels,
        )
        assertTrue(joined.isEdited)
    }
}
