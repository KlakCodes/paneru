package com.klakcodes.paneru.panels

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingOrderTest {

    private val topLeft = PanelRect(0.05f, 0.05f, 0.45f, 0.45f)
    private val topRight = PanelRect(0.55f, 0.05f, 0.95f, 0.45f)
    private val bottomLeft = PanelRect(0.05f, 0.55f, 0.45f, 0.95f)
    private val bottomRight = PanelRect(0.55f, 0.55f, 0.95f, 0.95f)

    @Test
    fun `grid reads rows left to right`() {
        val shuffled = listOf(bottomRight, topRight, bottomLeft, topLeft)
        assertEquals(
            listOf(topLeft, topRight, bottomLeft, bottomRight),
            ReadingOrder.sort(shuffled, ReadingDirection.LeftToRight),
        )
    }

    @Test
    fun `grid reads rows right to left in manga`() {
        val shuffled = listOf(bottomLeft, topLeft, bottomRight, topRight)
        assertEquals(
            listOf(topRight, topLeft, bottomRight, bottomLeft),
            ReadingOrder.sort(shuffled, ReadingDirection.RightToLeft),
        )
    }

    @Test
    fun `panels slightly out of line still share a row`() {
        val a = PanelRect(0.05f, 0.05f, 0.45f, 0.45f)
        val b = PanelRect(0.55f, 0.08f, 0.95f, 0.50f) // starts a little lower, centre still inside a's row
        assertEquals(listOf(a, b), ReadingOrder.sort(listOf(b, a), ReadingDirection.LeftToRight))
        assertEquals(listOf(b, a), ReadingOrder.sort(listOf(a, b), ReadingDirection.RightToLeft))
    }

    @Test
    fun `a panel below the row starts a new row`() {
        val wide = PanelRect(0.05f, 0.05f, 0.95f, 0.30f)
        val left = PanelRect(0.05f, 0.35f, 0.45f, 0.95f)
        val right = PanelRect(0.55f, 0.35f, 0.95f, 0.95f)
        assertEquals(listOf(wide, left, right), ReadingOrder.sort(listOf(right, left, wide), ReadingDirection.LeftToRight))
        assertEquals(listOf(wide, right, left), ReadingOrder.sort(listOf(left, right, wide), ReadingDirection.RightToLeft))
    }

    @Test
    fun `identical rectangles are both kept`() {
        val sorted = ReadingOrder.sort(listOf(topLeft, topLeft, bottomLeft), ReadingDirection.LeftToRight)
        assertEquals(listOf(topLeft, topLeft, bottomLeft), sorted)
    }

    @Test
    fun `sortBy keeps the items, not just their rectangles`() {
        val items = listOf("b" to topRight, "a" to topLeft)
        assertEquals(listOf("a", "b"), ReadingOrder.sortBy(items, ReadingDirection.LeftToRight) { it.second }.map { it.first })
    }

    @Test
    fun `empty list stays empty`() {
        assertEquals(emptyList<PanelRect>(), ReadingOrder.sort(emptyList(), ReadingDirection.LeftToRight))
    }
}
