package com.klakcodes.paneru.panels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelEditSessionTest {

    private val topLeft = PanelRect(0.05f, 0.05f, 0.45f, 0.45f)
    private val topRight = PanelRect(0.55f, 0.05f, 0.95f, 0.45f)
    private val bottom = PanelRect(0.05f, 0.55f, 0.95f, 0.95f)

    /** The commonest mistake: a bubble across the gutter joined the top two panels into one. */
    private val joined = PanelRect(0.05f, 0.05f, 0.95f, 0.45f)

    private fun session(vararg panels: PanelRect, direction: ReadingDirection = ReadingDirection.LeftToRight) =
        PanelEditSession(panels.toList(), direction, detected = panels.toList())

    private fun centre(r: PanelRect) = PagePoint((r.left + r.right) / 2, (r.top + r.bottom) / 2)

    @Test
    fun `fixing a joined panel with split down`() {
        val s = session(joined, bottom)
            .tap(centre(joined))
            .withTool(EditTool.SplitDown)
            .tap(PagePoint(0.5f, 0.2f))

        assertEquals(listOf(joined.copy(right = 0.5f), joined.copy(left = 0.5f), bottom), s.panels)
        assertEquals(EditTool.Select, s.tool)
        assertTrue(s.isDirty)
    }

    @Test
    fun `split in manga puts the right half first`() {
        val s = session(joined, bottom, direction = ReadingDirection.RightToLeft)
            .select(0)
            .withTool(EditTool.SplitDown)
            .tap(PagePoint(0.5f, 0.2f))

        assertEquals(listOf(joined.copy(left = 0.5f), joined.copy(right = 0.5f), bottom), s.panels)
    }

    @Test
    fun `split tool selects a panel tapped outside the selection instead of cutting`() {
        val s = session(topLeft, bottom).select(0).withTool(EditTool.SplitAcross).tap(centre(bottom))
        assertEquals(listOf(topLeft, bottom), s.panels)
        assertEquals(setOf(1), s.selection)
        assertEquals(EditTool.SplitAcross, s.tool)
    }

    @Test
    fun `tap selects one panel and tapping empty page clears the selection`() {
        val s = session(topLeft, topRight).tap(centre(topRight))
        assertEquals(setOf(1), s.selection)
        assertEquals(emptySet<Int>(), s.tap(PagePoint(0.5f, 0.98f)).selection)
    }

    @Test
    fun `long press adds to the selection and merge joins them`() {
        val s = session(topLeft, topRight, bottom)
            .tap(centre(topLeft))
            .longPress(centre(topRight))
        assertEquals(setOf(0, 1), s.selection)
        assertTrue(s.canMerge)

        val merged = s.mergeSelected()
        assertEquals(listOf(joined, bottom), merged.panels)
        assertEquals(setOf(0), merged.selection)
    }

    @Test
    fun `long press on a selected panel takes it out of the selection`() {
        val s = session(topLeft, topRight).tap(centre(topLeft)).longPress(centre(topRight)).longPress(centre(topLeft))
        assertEquals(setOf(1), s.selection)
    }

    @Test
    fun `delete removes the selected panels`() {
        val s = session(topLeft, topRight, bottom).tap(centre(topLeft)).longPress(centre(bottom)).deleteSelected()
        assertEquals(listOf(topRight), s.panels)
        assertEquals(emptySet<Int>(), s.selection)
    }

    @Test
    fun `adding a panel appends it and selects it, tiny ones are ignored`() {
        val drawn = PanelRect(0.2f, 0.5f, 0.6f, 0.7f)
        val s = session(topLeft).withTool(EditTool.Add).add(drawn)
        assertEquals(listOf(topLeft, drawn), s.panels)
        assertEquals(setOf(1), s.selection)
        assertEquals(EditTool.Select, s.tool)

        val tiny = session(topLeft).withTool(EditTool.Add).add(PanelRect(0.2f, 0.5f, 0.21f, 0.7f))
        assertEquals(listOf(topLeft), tiny.panels)
        assertFalse(tiny.canUndo)
    }

    @Test
    fun `replace ignores a panel that ends up too small`() {
        val s = session(topLeft).replace(0, PanelRect(0.1f, 0.1f, 0.11f, 0.5f))
        assertEquals(listOf(topLeft), s.panels)
        assertFalse(s.canUndo)
    }

    @Test
    fun `replace clamps a moved panel into the page`() {
        val s = session(topLeft).replace(0, PanelRect(-0.1f, 0.2f, 0.3f, 0.6f))
        assertEquals(listOf(PanelRect(0f, 0.2f, 0.3f, 0.6f)), s.panels)
    }

    @Test
    fun `order tool places panels in the order they are tapped`() {
        var s = session(topLeft, topRight, bottom).withTool(EditTool.Order)
        s = s.tap(centre(bottom))
        assertEquals(listOf(bottom, topLeft, topRight), s.panels)
        assertEquals(1, s.ordered)
        assertEquals(EditTool.Order, s.tool)

        s = s.tap(centre(bottom)) // already placed: ignored
        assertEquals(1, s.ordered)

        s = s.tap(centre(topRight)) // the last one falls into place, so ordering ends
        assertEquals(listOf(bottom, topRight, topLeft), s.panels)
        assertEquals(EditTool.Select, s.tool)
    }

    @Test
    fun `undo while ordering steps back one placement`() {
        val s = session(topLeft, topRight, bottom, joined).withTool(EditTool.Order)
            .tap(centre(bottom))
            .tap(centre(topRight))
            .undo()
        assertEquals(listOf(bottom, topLeft, topRight, joined), s.panels)
        assertEquals(EditTool.Order, s.tool)
        assertEquals(1, s.ordered)
    }

    @Test
    fun `auto order uses the detector rules and respects manga mode`() {
        val ltr = session(bottom, topRight, topLeft).autoOrder()
        assertEquals(listOf(topLeft, topRight, bottom), ltr.panels)

        val rtl = session(bottom, topLeft, topRight, direction = ReadingDirection.RightToLeft).autoOrder()
        assertEquals(listOf(topRight, topLeft, bottom), rtl.panels)
    }

    @Test
    fun `undo goes back several steps`() {
        val start = session(topLeft, topRight, bottom)
        val s = start.select(0).deleteSelected().select(0).deleteSelected()
        assertEquals(listOf(bottom), s.panels)
        assertEquals(listOf(topRight, bottom), s.undo().panels)
        assertEquals(start.panels, s.undo().undo().panels)
        assertFalse(s.undo().undo().canUndo)
        assertFalse(s.undo().undo().isDirty)
    }

    @Test
    fun `undo history is capped`() {
        var s = session(topLeft)
        repeat(PanelEditSession.MAX_UNDO + 10) { i -> s = s.replace(0, topLeft.copy(right = 0.5f + i * 0.001f)) }
        assertEquals(PanelEditSession.MAX_UNDO, s.history.size)
    }

    @Test
    fun `reset goes back to what the detector found and can be undone`() {
        val s = PanelEditSession(listOf(topLeft), ReadingDirection.LeftToRight, detected = listOf(joined, bottom))
        assertTrue(s.canReset)
        val reset = s.reset()
        assertEquals(listOf(joined, bottom), reset.panels)
        assertFalse(reset.canReset)
        assertEquals(listOf(topLeft), reset.undo().panels)
    }

    @Test
    fun `order tool needs at least two panels`() {
        assertEquals(EditTool.Select, session(topLeft).withTool(EditTool.Order).tool)
    }

    @Test
    fun `picking the current tool again goes back to select`() {
        assertEquals(EditTool.Select, session(topLeft).withTool(EditTool.Add).withTool(EditTool.Add).tool)
    }
}
