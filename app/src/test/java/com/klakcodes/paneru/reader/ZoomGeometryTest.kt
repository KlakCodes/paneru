package com.klakcodes.paneru.reader

import com.klakcodes.paneru.panels.PanelRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomGeometryTest {

    // A 1000 x 2000 phone screen with a 10px margin, and a 1500 x 2400 page.
    private val viewW = 1000f
    private val viewH = 2000f
    private val margin = 10f
    private val pageW = 1500f
    private val pageH = 2400f
    private val eps = 0.01f

    private fun geometry(camera: PanelRect, maxScale: Float = Float.POSITIVE_INFINITY, pageW: Float = this.pageW, pageH: Float = this.pageH) =
        ZoomGeometry(viewW, viewH, margin, pageW, pageH, camera, maxScale)

    /** Screen position of page pixel ([x], [y]). */
    private fun ZoomGeometry.screenOf(zoom: Zoom, x: Float, y: Float): Pair<Float, Float> {
        val p = place(zoom)
        return (p.originX + x * p.scale) to (p.originY + y * p.scale)
    }

    /** Page pixel at screen point ([x], [y]). */
    private fun ZoomGeometry.pageAt(zoom: Zoom, x: Float, y: Float): Pair<Float, Float> {
        val p = place(zoom)
        return ((x - p.originX) / p.scale) to ((y - p.originY) / p.scale)
    }

    private fun assertPlacement(expected: PagePlacement, actual: PagePlacement) {
        assertEquals(expected.scale, actual.scale, 1e-4f)
        assertEquals(expected.originX, actual.originX, eps)
        assertEquals(expected.originY, actual.originY, eps)
    }

    @Test
    fun noZoomIsTheCameraFitExactlyAsBefore() {
        val panel = PanelRect(0.1f, 0.2f, 0.5f, 0.4f)
        val g = geometry(panel)
        // The formula PageView used before zoom: fit the camera inside the margins, centred.
        val camW = panel.width * pageW
        val camH = panel.height * pageH
        val scale = minOf((viewW - 2 * margin) / camW, (viewH - 2 * margin) / camH)
        val expected = PagePlacement(
            scale,
            viewW / 2 - (panel.left + panel.right) / 2 * pageW * scale,
            viewH / 2 - (panel.top + panel.bottom) / 2 * pageH * scale,
        )
        assertPlacement(expected, g.base)
        assertPlacement(expected, g.place(Zoom.None))
    }

    @Test
    fun theNormalViewIsAlwaysAllowed() {
        // Panels at each corner and edge: clamping must never move the camera's own view.
        val panels = listOf(
            PanelRect(0f, 0f, 0.3f, 0.2f),
            PanelRect(0.7f, 0.8f, 1f, 1f),
            PanelRect(0f, 0.4f, 1f, 0.5f), // very wide
            PanelRect(0.45f, 0f, 0.55f, 1f), // very tall
            PanelRect.FullPage,
        )
        for (panel in panels) {
            val clamped = geometry(panel).clamp(Zoom.None)
            assertTrue("$panel moved to $clamped", clamped.isNone)
        }
    }

    @Test
    fun zoomKeepsThePointUnderTheFingersStill() {
        val g = geometry(PanelRect.FullPage)
        val before = g.pageAt(Zoom.None, 400f, 900f)
        val zoomed = g.zoomBy(Zoom.None, 2f, 400f, 900f)
        assertEquals(2f, zoomed.factor, 1e-4f)
        val after = g.pageAt(zoomed, 400f, 900f)
        assertEquals(before.first, after.first, eps)
        assertEquals(before.second, after.second, eps)
    }

    @Test
    fun zoomingInStepsAddsUp() {
        val g = geometry(PanelRect.FullPage)
        var z = Zoom.None
        repeat(10) { z = g.zoomBy(z, 1.1f, 500f, 1000f) }
        assertEquals(Math.pow(1.1, 10.0).toFloat(), z.factor, 1e-3f)
    }

    @Test
    fun zoomingInAtACornerKeepsThePageAgainstTheEdges() {
        val g = geometry(PanelRect.FullPage)
        val z = g.zoomBy(Zoom.None, 4f, 0f, 0f)
        val p = g.place(z)
        // The page's top-left corner sits at the screen's top-left corner: no empty space showing.
        assertEquals(0f, p.originX, eps)
        assertEquals(0f, p.originY, eps)
        // The same at the bottom-right corner.
        val z2 = g.zoomBy(Zoom.None, 4f, viewW, viewH)
        val (right, bottom) = g.screenOf(z2, pageW, pageH)
        assertEquals(viewW, right, eps)
        assertEquals(viewH, bottom, eps)
    }

    @Test
    fun panningStopsAtThePageEdge() {
        val g = geometry(PanelRect.FullPage)
        val z = g.zoomBy(Zoom.None, 3f, 500f, 1000f)
        val dragged = g.panBy(z, 100_000f, 100_000f)
        val p = g.place(dragged)
        assertEquals(0f, p.originX, eps)
        assertEquals(0f, p.originY, eps)
        val other = g.panBy(z, -100_000f, -100_000f)
        val (right, bottom) = g.screenOf(other, pageW, pageH)
        assertEquals(viewW, right, eps)
        assertEquals(viewH, bottom, eps)
    }

    @Test
    fun aPageNarrowerThanTheScreenStaysCentred() {
        // A tall page fitted to the screen's height is narrower than the screen.
        val g = geometry(PanelRect.FullPage, pageW = 500f, pageH = 2400f)
        val z = g.zoomBy(Zoom.None, 1.2f, 0f, 1000f)
        val p = g.place(z)
        assertTrue("still narrower", pageWidthOnScreen(g, z) < viewW)
        val left = p.originX
        val right = viewW - (p.originX + 500f * p.scale)
        assertEquals(left, right, eps)
        // Sideways drags don't move it.
        assertEquals(p.originX, g.place(g.panBy(z, 300f, 0f)).originX, eps)
    }

    private fun pageWidthOnScreen(g: ZoomGeometry, z: Zoom) = g.pageWidth * g.place(z).scale

    @Test
    fun wholePageModeCantZoomOutPastTheFittedPage() {
        val g = geometry(PanelRect.FullPage)
        assertEquals(1f, g.minFactor, 1e-4f)
        val z = g.zoomBy(Zoom.None, 0.2f, 300f, 300f)
        assertEquals(1f, z.factor, 1e-4f)
        assertTrue(z.isNone)
    }

    @Test
    fun panelModeZoomsOutAsFarAsTheWholePage() {
        val panel = PanelRect(0f, 0f, 0.4f, 0.3f) // top-left corner panel
        val g = geometry(panel)
        assertTrue(g.minFactor < 1f)
        val z = g.zoomBy(Zoom.None, 0.01f, 100f, 100f)
        assertEquals(g.minFactor, z.factor, 1e-4f)
        // At the furthest out the page is exactly the whole-page view: fitted and centred.
        assertPlacement(geometry(PanelRect.FullPage).base, g.place(z))
    }

    @Test
    fun zoomingOutPartWayFromACornerPanelMovesTowardsTheCentre() {
        val panel = PanelRect(0f, 0f, 0.4f, 0.3f)
        val g = geometry(panel)
        val halfway = (1f + g.minFactor) / 2
        val z = g.zoomBy(Zoom.None, halfway, viewW / 2, viewH / 2)
        assertEquals(halfway, z.factor, 1e-4f)
        // The view stays between the panel and the page's centre, and no further out than the whole page.
        val (cx, cy) = g.pageAt(z, viewW / 2, viewH / 2)
        assertTrue(cx >= panel.left * pageW && cx <= pageW / 2 + eps)
        assertTrue(cy >= panel.top * pageH && cy <= pageH / 2 + eps)
    }

    @Test
    fun veryWidePanel() {
        val panel = PanelRect(0f, 0.45f, 1f, 0.5f)
        val g = geometry(panel)
        // Fitted by width: the panel fills the screen's width, the same scale as the whole page on this
        // screen, so there's nothing further out to zoom to.
        assertEquals((viewW - 2 * margin) / pageW, g.base.scale, 1e-5f)
        assertEquals(1f, g.minFactor, 1e-4f)
        assertTrue(g.zoomBy(Zoom.None, 0.01f, viewW / 2, viewH / 2).isNone)
        // Zooming in at its left end shows the page's left edge at the screen's left edge...
        val inLeft = g.zoomBy(Zoom.None, 3f, 0f, viewH / 2)
        assertEquals(0f, g.place(inLeft).originX, eps)
        // ...and stays on the panel's strip rather than jumping elsewhere on the page.
        assertEquals(0.475f * pageH, g.pageAt(inLeft, viewW / 2, viewH / 2).second, 1f)
    }

    @Test
    fun veryWidePanelOnATallPageZoomsOutToThePage() {
        // A wide panel on a very tall page: the page is fitted by height, so there's room to zoom out.
        val g = geometry(PanelRect(0f, 0.45f, 1f, 0.5f), pageW = 500f, pageH = 2400f)
        assertTrue(g.minFactor < 1f)
        val out = g.zoomBy(Zoom.None, 0.01f, viewW / 2, viewH / 2)
        assertPlacement(geometry(PanelRect.FullPage, pageW = 500f, pageH = 2400f).base, g.place(out))
    }

    @Test
    fun veryTallPanel() {
        val panel = PanelRect(0.45f, 0f, 0.55f, 1f)
        val g = geometry(panel)
        // Fitted by height: the panel fills the screen's height.
        assertEquals((viewH - 2 * margin) / pageH, g.base.scale, 1e-5f)
        // The page is fitted by width, so zooming out goes as far as that, and no further.
        val whole = geometry(PanelRect.FullPage)
        assertEquals(whole.base.scale / g.base.scale, g.minFactor, 1e-4f)
        assertPlacement(whole.base, g.place(g.zoomBy(Zoom.None, 0.01f, viewW / 2, 0f)))
        // Zooming in at the top keeps the page's top edge at the screen's top.
        val z = g.zoomBy(Zoom.None, 2f, viewW / 2, 0f)
        assertEquals(0f, g.place(z).originY, eps)
        assertFalse(z.isNone)
    }

    @Test
    fun maxZoomIsFiveTimesForSharpPages() {
        val g = geometry(PanelRect.FullPage)
        val z = g.zoomBy(Zoom.None, 100f, 500f, 1000f)
        assertEquals(Zoom.MAX_FACTOR, z.factor, 1e-4f)
    }

    @Test
    fun maxZoomStopsWhereThePageWouldGoSoft() {
        val g = geometry(PanelRect.FullPage, maxScale = 2f)
        // Base scale is about 0.66 screen pixels per page pixel, so 2 allows about 3x.
        assertEquals(2f / g.base.scale, g.maxFactor, 1e-4f)
        assertEquals(g.maxFactor, g.zoomBy(Zoom.None, 100f, 0f, 0f).factor, 1e-4f)
        // But never less than the minimum, even on a small, low-resolution panel.
        val tiny = geometry(PanelRect(0f, 0f, 0.1f, 0.1f), maxScale = 2f)
        assertEquals(Zoom.MIN_MAX_FACTOR, tiny.maxFactor, 1e-4f)
    }

    @Test
    fun doubleTapZoomsInAtThePointThenBack() {
        val g = geometry(PanelRect.FullPage)
        val before = g.pageAt(Zoom.None, 500f, 1000f)
        val z = g.doubleTap(Zoom.None, 500f, 1000f)
        assertEquals(Zoom.DOUBLE_TAP_FACTOR, z.factor, 1e-4f)
        val after = g.pageAt(z, 500f, 1000f)
        assertEquals(before.first, after.first, eps)
        assertEquals(before.second, after.second, eps)
        assertTrue(g.doubleTap(z, 10f, 10f).isNone)
    }

    @Test
    fun settleSnapsBackWhenCloseToNormal() {
        val panel = PanelRect(0.2f, 0.2f, 0.6f, 0.5f)
        val g = geometry(panel)
        assertTrue(g.settle(g.zoomBy(Zoom.None, 1.02f, 0f, 0f)).isNone)
        assertTrue(g.settle(g.zoomBy(Zoom.None, 0.98f, 0f, 0f)).isNone)
        assertFalse(g.settle(g.zoomBy(Zoom.None, 1.5f, 0f, 0f)).isNone)
    }

    @Test
    fun lerpKeepsTheFocalPointStill() {
        val g = geometry(PanelRect.FullPage)
        val target = g.zoomBy(Zoom.None, 2.5f, 500f, 1000f)
        val before = g.pageAt(Zoom.None, 500f, 1000f)
        for (t in listOf(0.25f, 0.5f, 0.75f)) {
            val mid = g.pageAt(Zoom.None.lerp(target, t), 500f, 1000f)
            assertEquals(before.first, mid.first, eps)
            assertEquals(before.second, mid.second, eps)
        }
    }

    @Test
    fun visibleAreaIsThePartOfThePageOnScreen() {
        val g = geometry(PanelRect.FullPage)
        val whole = g.visibleArea(Zoom.None)!!
        assertEquals(0f, whole.rect.left, 1e-4f)
        assertEquals(1f, whole.rect.right, 1e-4f)
        assertEquals(0f, whole.rect.top, 1e-4f)
        assertEquals(1f, whole.rect.bottom, 1e-4f)

        val z = g.zoomBy(Zoom.None, 4f, 0f, 0f)
        val corner = g.visibleArea(z)!!
        assertEquals(0f, corner.rect.left, 1e-4f)
        assertEquals(0f, corner.rect.top, 1e-4f)
        assertEquals(viewW.toInt(), corner.width)
        assertEquals(viewH.toInt(), corner.height)
        // A quarter of the fitted view in each direction.
        val fittedW = pageW * g.base.scale
        assertEquals(viewW / (fittedW * 4), corner.rect.right, 1e-3f)
    }

    @Test
    fun visibleAreaIsNullOffScreen() {
        val g = geometry(PanelRect.FullPage)
        assertNull(g.visibleArea(Zoom(1f, panX = 10_000f, panY = 0f)))
    }

    // A camera hole across the top of the screen in portrait, and down the left side in landscape.
    private val topCutout = EdgeInsets(top = 120f)

    private fun cutoutGeometry(camera: PanelRect, safe: EdgeInsets = topCutout) =
        ZoomGeometry(viewW, viewH, margin, pageW, pageH, camera, safe = safe)

    @Test
    fun noCutoutIsTheSameAsBefore() {
        val panel = PanelRect(0.1f, 0.2f, 0.5f, 0.4f)
        assertPlacement(geometry(panel).base, ZoomGeometry(viewW, viewH, margin, pageW, pageH, panel, safe = EdgeInsets.None).base)
    }

    @Test
    fun panelsAreFittedClearOfTheCutout() {
        // A wide panel, fitted by height on a short screen so the cutout matters.
        val panel = PanelRect(0f, 0f, 1f, 0.9f)
        val g = cutoutGeometry(panel)
        val (_, top) = g.screenOf(Zoom.None, 0f, panel.top * pageH)
        val (_, bottom) = g.screenOf(Zoom.None, 0f, panel.bottom * pageH)
        assertTrue("panel top $top is under the cutout", top >= topCutout.top + margin - eps)
        assertTrue(bottom <= viewH - margin + eps)
        // Centred in the space below the cutout.
        assertEquals(topCutout.top + (viewH - topCutout.top) / 2, (top + bottom) / 2, eps)
    }

    @Test
    fun theWholePageIsFittedClearOfTheCutout() {
        val g = cutoutGeometry(PanelRect.FullPage, EdgeInsets(left = 100f))
        val (left, _) = g.screenOf(Zoom.None, 0f, 0f)
        val (right, _) = g.screenOf(Zoom.None, pageW, 0f)
        assertEquals(100f + margin, left, eps)
        assertEquals(viewW - margin, right, eps)
        assertTrue(g.clamp(Zoom.None).isNone)
    }

    @Test
    fun zoomingOutStopsAtTheWholePageClearOfTheCutout() {
        val g = cutoutGeometry(PanelRect(0f, 0f, 0.4f, 0.3f))
        val out = g.zoomBy(Zoom.None, 0.01f, 100f, 100f)
        assertPlacement(cutoutGeometry(PanelRect.FullPage).base, g.place(out))
    }

    @Test
    fun panningCanBringTheTopOfThePageOutFromUnderTheCutout() {
        val g = cutoutGeometry(PanelRect.FullPage)
        val z = g.panBy(g.zoomBy(Zoom.None, 3f, 500f, 1000f), 0f, 100_000f)
        // The page's top edge stops at the bottom of the cutout, so nothing is left hidden behind it.
        assertEquals(topCutout.top, g.place(z).originY, eps)
        // The bottom edge still reaches the bottom of the screen.
        val z2 = g.panBy(z, 0f, -100_000f)
        assertEquals(viewH, g.screenOf(z2, 0f, pageH).second, eps)
    }

    @Test
    fun theNormalViewIsAllowedWithACutout() {
        for (panel in listOf(PanelRect(0f, 0f, 0.3f, 0.2f), PanelRect(0.7f, 0.8f, 1f, 1f), PanelRect.FullPage)) {
            assertTrue(cutoutGeometry(panel).clamp(Zoom.None).isNone)
            assertTrue(cutoutGeometry(panel, EdgeInsets(left = 90f, right = 30f)).clamp(Zoom.None).isNone)
        }
    }
}
