package com.klakcodes.paneru.detection

import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DetectionScoreTest {

    private val topLeft = PanelRect(0f, 0f, 0.5f, 0.5f)
    private val topRight = PanelRect(0.5f, 0f, 1f, 0.5f)
    private val bottom = PanelRect(0f, 0.5f, 1f, 1f)
    private val grid = listOf(topLeft, topRight, bottom)

    @Test
    fun `a perfect page`() {
        val s = DetectionScore.score(grid, grid)
        assertTrue(s.perfect)
        assertEquals(1.0, s.f1, 1e-9)
        assertEquals(3, s.orderPairs)
    }

    @Test
    fun `slightly different boxes still match`() {
        val nudged = grid.map { PanelRect(it.left + 0.01f, it.top + 0.01f, it.right - 0.01f, it.bottom) }
        assertTrue(DetectionScore.score(grid, nudged).perfect)
    }

    @Test
    fun `two panels found as one are a merge`() {
        val s = DetectionScore.score(grid, listOf(PanelRect(0f, 0f, 1f, 0.5f), bottom))
        assertEquals(1, s.matched)
        assertEquals(2, s.missed)
        assertEquals(1, s.extra)
        assertEquals(1, s.merged)
        assertEquals(0, s.split)
        assertFalse(s.perfect)
    }

    @Test
    fun `one panel found as two is a split`() {
        val halves = listOf(PanelRect(0f, 0.5f, 0.5f, 1f), PanelRect(0.5f, 0.5f, 1f, 1f))
        val s = DetectionScore.score(grid, listOf(topLeft, topRight) + halves)
        assertEquals(2, s.matched)
        assertEquals(1, s.split)
        assertEquals(0, s.merged)
        assertEquals(2, s.extra)
    }

    @Test
    fun `wrong order is counted pair by pair`() {
        val s = DetectionScore.score(grid, listOf(topRight, topLeft, bottom))
        assertEquals(3, s.matched)
        assertEquals(3, s.orderPairs)
        assertEquals(2, s.orderCorrect)
        assertFalse(s.perfect)
    }

    @Test
    fun `a page shown whole is one full-page panel`() {
        assertEquals(listOf(PanelRect.FullPage), DetectionScore.normalise(emptyList()))
        assertEquals(listOf(PanelRect.FullPage), DetectionScore.normalise(listOf(topLeft)))
        assertTrue(DetectionScore.score(DetectionScore.normalise(emptyList()), listOf(PanelRect.FullPage)).perfect)
        val s = DetectionScore.score(listOf(PanelRect.FullPage), grid)
        assertEquals(0, s.matched)
        assertEquals(1, s.split)
    }

    @Test
    fun `test pages round trip through JSON`() {
        val page = TestPage(TestPage.Kind.Edited, "abcd", "A \"title\"", 4, 20, ReadingDirection.RightToLeft, grid, "edited-abcd-p5.jpg")
        assertEquals(page, TestPage.parse(page.toJson()))
        assertEquals("edited-abcd-p5", page.baseName)
    }

    @Test
    fun `samples are spread across comics and skip edited pages`() {
        val books = mapOf("a" to 500, "b" to 10, "c" to 0)
        val edited = setOf("b" to 0, "b" to 1)
        val picked = TestPage.pickSamples(books, edited, max = 20, random = Random(1))
        assertEquals(20, picked.size)
        assertTrue(picked.none { it in edited })
        assertTrue(picked.none { it.first == "c" })
        assertTrue(picked.count { it.first == "b" } >= 2) // the long comic doesn't take every place
        assertEquals(picked, TestPage.pickSamples(books, edited, max = 20, random = Random(1)))
        assertEquals(picked.distinct(), picked)
    }
}
