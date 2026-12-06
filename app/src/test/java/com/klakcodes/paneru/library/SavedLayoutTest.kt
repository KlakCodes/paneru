package com.klakcodes.paneru.library

import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedLayoutTest {

    private val left = PanelRect(0.05f, 0.04f, 0.48f, 0.5f)
    private val right = PanelRect(0.52f, 0.04f, 0.95f, 0.5f)
    private val bottom = PanelRect(0.05f, 0.55f, 0.95f, 0.96f)

    @Test
    fun `panels are re-sorted when read in the other direction`() {
        val saved = SavedLayout(ReadingDirection.LeftToRight, listOf(left, right, bottom))
        assertEquals(listOf(left, right, bottom), saved.panelsFor(ReadingDirection.LeftToRight))
        assertEquals(listOf(right, left, bottom), saved.panelsFor(ReadingDirection.RightToLeft))
    }

    @Test
    fun `hand order is kept when read in the same direction`() {
        val handOrder = listOf(bottom, right, left)
        val saved = SavedLayout(ReadingDirection.LeftToRight, handOrder)
        assertEquals(handOrder, saved.layoutFor(ReadingDirection.LeftToRight).panels)
    }

    @Test
    fun `zero or one panel means the whole page, marked as edited`() {
        for (panels in listOf(emptyList(), listOf(left))) {
            val layout = SavedLayout(ReadingDirection.LeftToRight, panels).layoutFor(ReadingDirection.LeftToRight)
            assertTrue(layout.isFullPage)
            assertTrue(layout.isEdited)
            assertEquals(listOf(PanelRect.FullPage), layout.panels)
        }
        val two = SavedLayout(ReadingDirection.LeftToRight, listOf(left, right)).layoutFor(ReadingDirection.LeftToRight)
        assertFalse(two.isFullPage)
        assertTrue(two.isEdited)
    }
}
