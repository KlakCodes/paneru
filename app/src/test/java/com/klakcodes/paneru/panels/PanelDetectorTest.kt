package com.klakcodes.paneru.panels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class PanelDetectorTest {

    private val detector = PanelDetector()

    @Test
    fun `two by two grid reads left to right, top to bottom`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 390, 580)
        page.panel(410, 40, 760, 580)
        page.panel(40, 600, 390, 1160)
        page.panel(410, 600, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertFalse(layout.isFullPage)
        assertPanels(page, layout, listOf(0, 1, 2, 3))
    }

    @Test
    fun `manga order reads right to left`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 390, 580)
        page.panel(410, 40, 760, 580)
        page.panel(40, 600, 390, 1160)
        page.panel(410, 600, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.RightToLeft)

        assertPanels(page, layout, listOf(1, 0, 3, 2))
    }

    @Test
    fun `tall panel on the right comes first in manga`() {
        val page = TestPage(800, 1200)
        page.panel(420, 40, 760, 1160) // tall, right
        page.panel(40, 40, 400, 590)   // left top
        page.panel(40, 610, 400, 1160) // left bottom

        val layout = detector.detect(page.image(), ReadingDirection.RightToLeft)

        assertPanels(page, layout, listOf(0, 1, 2))
    }

    @Test
    fun `rows with different numbers of columns`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 400)            // wide top
        page.panel(40, 420, 270, 780)           // three across
        page.panel(285, 420, 515, 780)
        page.panel(530, 420, 760, 780)
        page.panel(40, 800, 500, 1160)          // two across
        page.panel(520, 800, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1, 2, 3, 4, 5))
    }

    @Test
    fun `single splash panel is shown as the full page`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertTrue(layout.isFullPage)
        assertEquals(listOf(PanelRect.FullPage), layout.panels)
    }

    @Test
    fun `black gutters work too`() {
        val page = TestPage(800, 1200, paper = 0, inkColour = 255)
        page.panel(30, 30, 770, 390)
        page.panel(30, 410, 770, 790)
        page.panel(30, 810, 770, 1170)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1, 2))
    }

    @Test
    fun `white band inside a bordered panel does not split it`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 580, blankBandInside = true)
        page.panel(40, 600, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1))
    }

    @Test
    fun `page number and specks in the gutters are ignored`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 560)
        page.panel(40, 580, 760, 1120)
        page.fill(390, 1140, 410, 1160, page.inkColour) // page number
        page.fill(200, 569, 201, 570, page.inkColour)   // speck in the gutter
        page.fill(600, 570, 602, 571, page.inkColour)   // another speck

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1))
    }

    @Test
    fun `borderless panels separated by gutters`() {
        val page = TestPage(800, 1200)
        page.art(40, 40, 760, 560)
        page.art(40, 590, 380, 1160)
        page.art(420, 590, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1, 2))
    }

    @Test
    fun `slanted divider still separates panels`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 560)
        // Two panels split by a gutter that runs from (40, 900) down to (760, 840): no straight gutter exists.
        page.slantedPair(40, 580, 760, 1160)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertEquals("panel count: ${layout.panels}", 3, layout.panels.size)
        assertTrue("slanted top panel comes before bottom", layout.panels[1].top < layout.panels[2].top)
    }

    @Test
    fun `two figures on a white background are not split apart`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 560)
        // A borderless panel: two separate dark figures on white, staggered so no straight gutter exists.
        page.fill(100, 650, 400, 900, 40)
        page.fill(350, 850, 650, 1100, 40)
        page.fill(398, 880, 412, 900, 255) // keep them from touching where they overlap
        page.fill(350, 850, 412, 902, 255)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertEquals("panel count: ${layout.panels}", 2, layout.panels.size)
    }

    // --- Speech bubbles and captions across gutters (milestone 4) ---

    @Test
    fun `bubble across a row gutter still separates the rows`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 580)
        page.panel(40, 600, 760, 1160)
        page.bubble(400, 590, 140, 70) // sits across the 20px gutter, reaching 70px into each panel

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1))
    }

    @Test
    fun `bubble across a column gutter still separates the columns`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 390, 1160)
        page.panel(410, 40, 760, 1160)
        page.bubble(400, 300, 90, 60)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1))
    }

    @Test
    fun `bubble across a row gutter in a grid keeps rows-first reading order`() {
        // Only the left half of the row gutter is crossed, so the column gutter is clean. Cutting columns first
        // would read top-left, bottom-left, top-right: wrong.
        val page = TestPage(800, 1200)
        page.panel(40, 40, 390, 580)
        page.panel(410, 40, 760, 580)
        page.panel(40, 600, 390, 1160)
        page.panel(410, 600, 760, 1160)
        page.bubble(200, 590, 100, 60)

        assertPanels(page, detector.detect(page.image(), ReadingDirection.LeftToRight), listOf(0, 1, 2, 3))
        assertPanels(page, detector.detect(page.image(), ReadingDirection.RightToLeft), listOf(1, 0, 3, 2))
    }

    @Test
    fun `two bubbles and a caption across the same gutter`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 580)
        page.panel(40, 600, 760, 1160)
        page.bubble(180, 590, 80, 50)
        page.bubble(600, 590, 70, 45)
        page.caption(340, 560, 460, 625)

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertPanels(page, layout, listOf(0, 1))
    }

    @Test
    fun `a tall panel between two stacks is not cut through`() {
        // The gutters left and right of the tall middle panel line up. A row cut there would slice the tall
        // panel in two; its straight borders show it's a panel, not a bubble.
        val page = TestPage(900, 1200)
        page.panel(40, 40, 290, 590)     // left top
        page.panel(40, 610, 290, 1160)   // left bottom
        page.panel(310, 40, 590, 1160)   // tall middle
        page.panel(610, 40, 860, 590)    // right top
        page.panel(610, 610, 860, 1160)  // right bottom

        val layout = detector.detect(page.image(), ReadingDirection.LeftToRight)

        assertEquals("panel count: ${layout.panels}", 5, layout.panels.size)
        val tall = page.drawn[2]
        assertTrue("tall panel kept whole", layout.panels.any { abs(it.top - tall.top) < 0.015f && abs(it.bottom - tall.bottom) < 0.015f && abs(it.left - tall.left) < 0.015f })
    }

    @Test
    fun `a white sky above a horizon line inside a panel is not a gutter`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 760, 580)
        // Second panel: the top 40% is empty sky, then a horizon line across the whole panel, then scenery.
        page.fill(40, 600, 760, 603, page.inkColour); page.fill(40, 1157, 760, 1160, page.inkColour)
        page.fill(40, 600, 43, 1160, page.inkColour); page.fill(757, 600, 760, 1160, page.inkColour)
        page.fill(43, 820, 757, 826, page.inkColour)
        page.fill(100, 840, 700, 1140, 60)
        page.drawn += PanelRect(40f / 800, 600f / 1200, 760f / 800, 1160f / 1200)

        assertPanels(page, detector.detect(page.image(), ReadingDirection.LeftToRight), listOf(0, 1))
    }

    @Test
    fun `a bubble inside one panel changes nothing`() {
        val page = TestPage(800, 1200)
        page.panel(40, 40, 390, 580)
        page.panel(410, 40, 760, 580)
        page.panel(40, 600, 760, 1160)
        page.bubble(220, 300, 120, 80)

        assertPanels(page, detector.detect(page.image(), ReadingDirection.LeftToRight), listOf(0, 1, 2))
    }

    /** Checks that [layout] found exactly the drawn panels, in the given order (indices into [TestPage.drawn]). */
    private fun assertPanels(page: TestPage, layout: PageLayout, expectedOrder: List<Int>) {
        assertEquals("panel count: ${layout.panels}", expectedOrder.size, layout.panels.size)
        expectedOrder.forEachIndexed { i, drawnIndex ->
            val want = page.drawn[drawnIndex]
            val got = layout.panels[i]
            val tolerance = 0.015f
            assertTrue(
                "panel $i: expected $want, got $got",
                abs(want.left - got.left) < tolerance && abs(want.top - got.top) < tolerance &&
                    abs(want.right - got.right) < tolerance && abs(want.bottom - got.bottom) < tolerance,
            )
        }
    }
}

/** Draws simple fake comic pages for tests. */
class TestPage(val width: Int, val height: Int, val paper: Int = 255, val inkColour: Int = 0) {
    private val pixels = IntArray(width * height) { paper }
    private val random = Random(42)
    val drawn = mutableListOf<PanelRect>()

    fun fill(x0: Int, y0: Int, x1: Int, y1: Int, value: Int) {
        for (y in y0 until y1) for (x in x0 until x1) pixels[y * width + x] = value
    }

    /** A panel with a 3px border and some scribbled "art" inside. */
    fun panel(x0: Int, y0: Int, x1: Int, y1: Int, blankBandInside: Boolean = false) {
        val b = 3
        fill(x0, y0, x1, y0 + b, inkColour)
        fill(x0, y1 - b, x1, y1, inkColour)
        fill(x0, y0, x0 + b, y1, inkColour)
        fill(x1 - b, y0, x1, y1, inkColour)
        val midY = (y0 + y1) / 2
        if (blankBandInside) {
            scribble(x0 + 20, y0 + 20, x1 - 20, midY - 40)
            scribble(x0 + 20, midY + 40, x1 - 20, y1 - 20)
        } else {
            scribble(x0 + 20, y0 + 20, x1 - 20, y1 - 20)
        }
        drawn += rect(x0, y0, x1, y1)
    }

    /** Two bordered panels stacked in the rectangle, split by a sloping gutter 16px thick. */
    fun slantedPair(x0: Int, y0: Int, x1: Int, y1: Int) {
        val mid = (y0 + y1) / 2
        fun cutY(x: Int) = mid + 30 - 60 * (x - x0) / (x1 - x0) // slopes up by 60px across the width
        for (x in x0 until x1) {
            val c = cutY(x)
            for (y in y0 until y1) {
                val edge = x < x0 + 3 || x >= x1 - 3 || y < y0 + 3 || y >= y1 - 3 ||
                    (y in c - 11 until c - 8) || (y in c + 8 until c + 11)
                val gutter = y in c - 8 until c + 8
                if (gutter) continue
                if (edge) pixels[y * width + x] = inkColour
            }
        }
        scribble(x0 + 20, y0 + 20, x1 - 20, mid - 60)
        scribble(x0 + 20, mid + 60, x1 - 20, y1 - 20)
        drawn += rect(x0, y0, x1, mid)
        drawn += rect(x0, mid, x1, y1)
    }

    /**
     * A speech bubble: an ellipse filled with paper and outlined in ink, with a few lines of "text", drawn on
     * top of whatever is there. Laid across a gutter, it joins the panels on either side.
     */
    fun bubble(cx: Int, cy: Int, rx: Int, ry: Int) {
        for (y in cy - ry - 3..cy + ry + 3) for (x in cx - rx - 3..cx + rx + 3) {
            if (x !in 0 until width || y !in 0 until height) continue
            val dx = (x - cx).toDouble()
            val dy = (y - cy).toDouble()
            val inner = (dx * dx) / (rx * rx) + (dy * dy) / (ry * ry)
            val outer = (dx * dx) / ((rx + 3) * (rx + 3)) + (dy * dy) / ((ry + 3) * (ry + 3))
            when {
                inner <= 1.0 -> pixels[y * width + x] = paper
                outer <= 1.0 -> pixels[y * width + x] = inkColour
            }
        }
        for (line in -1..1) fill(cx - rx / 2, cy + line * ry / 3 - 2, cx + rx / 2, cy + line * ry / 3 + 2, inkColour)
    }

    /** A rectangular caption box with a border and a line of "text", drawn on top of whatever is there. */
    fun caption(x0: Int, y0: Int, x1: Int, y1: Int) {
        fill(x0, y0, x1, y1, inkColour)
        fill(x0 + 3, y0 + 3, x1 - 3, y1 - 3, paper)
        fill(x0 + 10, (y0 + y1) / 2 - 2, x1 - 10, (y0 + y1) / 2 + 2, inkColour)
    }

    /** Borderless art filling the whole rectangle. */
    fun art(x0: Int, y0: Int, x1: Int, y1: Int) {
        fill(x0, y0, x1, y1, if (paper > 127) 170 else 90)
        scribble(x0 + 10, y0 + 10, x1 - 10, y1 - 10)
        drawn += rect(x0, y0, x1, y1)
    }

    private fun scribble(x0: Int, y0: Int, x1: Int, y1: Int) {
        repeat(25) {
            val w = random.nextInt(10, maxOf(11, (x1 - x0) / 3))
            val h = random.nextInt(10, maxOf(11, (y1 - y0) / 3))
            val x = random.nextInt(x0, maxOf(x0 + 1, x1 - w))
            val y = random.nextInt(y0, maxOf(y0 + 1, y1 - h))
            fill(x, y, x + w, y + h, random.nextInt(0, 256))
        }
    }

    private fun rect(x0: Int, y0: Int, x1: Int, y1: Int) =
        PanelRect(x0.toFloat() / width, y0.toFloat() / height, x1.toFloat() / width, y1.toFloat() / height)

    fun image() = GrayImage(width, height, pixels.copyOf())
}
