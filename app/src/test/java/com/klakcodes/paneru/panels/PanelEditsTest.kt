package com.klakcodes.paneru.panels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PanelEditsTest {

    private val a = PanelRect(0.1f, 0.1f, 0.4f, 0.4f)
    private val b = PanelRect(0.6f, 0.1f, 0.9f, 0.4f)
    private val c = PanelRect(0.1f, 0.6f, 0.9f, 0.9f)

    @Test
    fun `clamp keeps a panel inside the page and fixes reversed edges`() {
        assertEquals(PanelRect(0f, 0.2f, 0.5f, 1f), PanelEdits.clamp(PanelRect(0.5f, 1.3f, -0.2f, 0.2f)))
    }

    @Test
    fun `drawn panels smaller than three percent are ignored`() {
        assertNull(PanelEdits.rectBetween(PagePoint(0.5f, 0.5f), PagePoint(0.52f, 0.9f)))
        assertNull(PanelEdits.rectBetween(PagePoint(0.1f, 0.5f), PagePoint(0.9f, 0.51f)))
        assertRect(PanelRect(0.2f, 0.3f, 0.6f, 0.7f), PanelEdits.rectBetween(PagePoint(0.6f, 0.7f), PagePoint(0.2f, 0.3f))!!)
    }

    @Test
    fun `drawing past the page edge is clamped`() {
        assertRect(PanelRect(0.5f, 0f, 1f, 0.5f), PanelEdits.rectBetween(PagePoint(0.5f, -0.3f), PagePoint(1.4f, 0.5f))!!)
    }

    @Test
    fun `move keeps the size and stops at the page edges`() {
        assertRect(PanelRect(0.2f, 0.3f, 0.5f, 0.6f), PanelEdits.move(a, 0.1f, 0.2f))
        assertRect(PanelRect(0.7f, 0f, 1f, 0.3f), PanelEdits.move(a, 5f, -5f))
    }

    @Test
    fun `resize moves only the dragged edges`() {
        assertRect(PanelRect(0.05f, 0.1f, 0.4f, 0.4f), PanelEdits.resize(a, Handle.Left, -0.05f, 0.3f))
        assertRect(PanelRect(0.1f, 0.1f, 0.5f, 0.6f), PanelEdits.resize(a, Handle.BottomRight, 0.1f, 0.2f))
        assertRect(PanelRect(0.1f, 0.05f, 0.4f, 0.4f), PanelEdits.resize(a, Handle.Top, 0.3f, -0.05f))
    }

    @Test
    fun `resize stops at the page edge`() {
        assertRect(PanelRect(0f, 0f, 0.4f, 0.4f), PanelEdits.resize(a, Handle.TopLeft, -1f, -1f))
        assertRect(PanelRect(0.1f, 0.1f, 1f, 1f), PanelEdits.resize(a, Handle.BottomRight, 2f, 2f))
    }

    @Test
    fun `resize cannot shrink a panel below the minimum size`() {
        val r = PanelEdits.resize(a, Handle.TopRight, -1f, 1f)
        assertEquals(PanelEdits.MIN_SIZE, r.width, 1e-5f)
        assertEquals(PanelEdits.MIN_SIZE, r.height, 1e-5f)
        assertEquals(a.left, r.left, 1e-5f)
        assertEquals(a.bottom, r.bottom, 1e-5f)
    }

    @Test
    fun `handleAt finds the nearest handle within reach`() {
        assertEquals(Handle.TopLeft, PanelEdits.handleAt(a, PagePoint(0.11f, 0.12f), 0.05f, 0.05f))
        assertEquals(Handle.Right, PanelEdits.handleAt(a, PagePoint(0.41f, 0.26f), 0.05f, 0.05f))
        assertEquals(Handle.Bottom, PanelEdits.handleAt(a, PagePoint(0.25f, 0.43f), 0.05f, 0.05f))
        assertNull(PanelEdits.handleAt(a, PagePoint(0.25f, 0.25f), 0.05f, 0.05f))
    }

    @Test
    fun `panelAt picks the smallest panel under the point`() {
        val outer = PanelRect(0f, 0f, 1f, 1f)
        val inner = PanelRect(0.2f, 0.2f, 0.4f, 0.4f)
        assertEquals(1, PanelEdits.panelAt(listOf(outer, inner), PagePoint(0.3f, 0.3f)))
        assertEquals(0, PanelEdits.panelAt(listOf(outer, inner), PagePoint(0.8f, 0.8f)))
        assertNull(PanelEdits.panelAt(listOf(a, b), PagePoint(0.5f, 0.5f)))
    }

    @Test
    fun `split across puts the top half first`() {
        val result = PanelEdits.split(listOf(a, c, b), 1, SplitAxis.Across, 0.7f, ReadingDirection.LeftToRight)!!
        assertEquals(listOf(a, PanelRect(0.1f, 0.6f, 0.9f, 0.7f), PanelRect(0.1f, 0.7f, 0.9f, 0.9f), b), result)
    }

    @Test
    fun `split down follows the reading direction`() {
        val left = PanelRect(0.1f, 0.6f, 0.5f, 0.9f)
        val right = PanelRect(0.5f, 0.6f, 0.9f, 0.9f)
        assertEquals(listOf(left, right), PanelEdits.split(listOf(c), 0, SplitAxis.Down, 0.5f, ReadingDirection.LeftToRight))
        assertEquals(listOf(right, left), PanelEdits.split(listOf(c), 0, SplitAxis.Down, 0.5f, ReadingDirection.RightToLeft))
    }

    @Test
    fun `split too close to an edge does nothing`() {
        assertNull(PanelEdits.split(listOf(c), 0, SplitAxis.Down, 0.11f, ReadingDirection.LeftToRight))
        assertNull(PanelEdits.split(listOf(c), 0, SplitAxis.Across, 0.95f, ReadingDirection.LeftToRight))
        assertNull(PanelEdits.split(listOf(c), 3, SplitAxis.Across, 0.7f, ReadingDirection.LeftToRight))
    }

    @Test
    fun `merge makes the bounding box in place of the earliest panel`() {
        val (merged, at) = PanelEdits.merge(listOf(c, a, b), setOf(2, 1))!!
        assertEquals(1, at)
        assertEquals(listOf(c, PanelRect(0.1f, 0.1f, 0.9f, 0.4f)), merged)
    }

    @Test
    fun `merge needs at least two panels`() {
        assertNull(PanelEdits.merge(listOf(a, b), setOf(0)))
        assertNull(PanelEdits.merge(listOf(a, b), setOf(0, 7)))
    }

    @Test
    fun `delete removes the chosen panels`() {
        assertEquals(listOf(b), PanelEdits.delete(listOf(a, b, c), setOf(0, 2)))
    }

    @Test
    fun `moveInOrder shifts the panels in between`() {
        assertEquals(listOf(c, a, b), PanelEdits.moveInOrder(listOf(a, b, c), 2, 0))
        assertEquals(listOf(b, c, a), PanelEdits.moveInOrder(listOf(a, b, c), 0, 2))
    }

    private fun assertRect(want: PanelRect, got: PanelRect) {
        assertTrue(
            "expected $want, got $got",
            abs(want.left - got.left) < 1e-5f && abs(want.top - got.top) < 1e-5f &&
                abs(want.right - got.right) < 1e-5f && abs(want.bottom - got.bottom) < 1e-5f,
        )
    }
}
