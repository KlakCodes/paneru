package com.klakcodes.paneru.reader

import com.klakcodes.paneru.panels.PanelRect
import kotlin.math.abs

// Pure Kotlin, no Android or Compose imports: the zoom maths is unit-tested on the JVM (ZoomGeometryTest).

/** Where a page sits on screen: page pixel (x, y) is drawn at (originX + x * scale, originY + y * scale). */
data class PagePlacement(val scale: Float, val originX: Float, val originY: Float)

/**
 * The reader's own zoom on top of the panel camera. A point p of the camera's normal view is drawn at
 * p * factor + pan (screen pixels). [None] is the camera's view untouched.
 */
data class Zoom(val factor: Float = 1f, val panX: Float = 0f, val panY: Float = 0f) {
    val isNone: Boolean get() = abs(factor - 1f) < 1e-3f && abs(panX) < 0.5f && abs(panY) < 0.5f

    /** Straight-line blend towards [to]; [t] = 0 is this zoom, 1 is [to]. Keeps a zoom's focal point still. */
    fun lerp(to: Zoom, t: Float) = Zoom(
        factor + (to.factor - factor) * t,
        panX + (to.panX - panX) * t,
        panY + (to.panY - panY) * t,
    )

    companion object {
        val None = Zoom()

        /** Furthest in, as a multiple of the camera's normal view. */
        const val MAX_FACTOR = 5f

        /** The limit for sharpness never stops zooming in before this. */
        const val MIN_MAX_FACTOR = 2f

        /** How far a double tap zooms in. */
        const val DOUBLE_TAP_FACTOR = 2.5f

        /**
         * Sharpness limit: at most this many screen pixels per pixel of the original page image. Past
         * this, lettering looks visibly soft.
         */
        const val MAX_SOURCE_MAGNIFICATION = 4f

        /** A gesture that ends this close to the normal size snaps back to the normal view. */
        const val SNAP_TOLERANCE = 0.04f
    }
}

/** Distances in from each edge of the view, in pixels: the display cutout, or the system's gesture zones. */
data class EdgeInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    companion object {
        val None = EdgeInsets()
    }
}

/** The part of the page on screen: [rect] as 0..1 fractions of the page, [width] x [height] screen pixels. */
data class VisibleArea(val rect: PanelRect, val width: Int, val height: Int)

/**
 * Combines the panel camera with the reader's [Zoom] for one page on one screen.
 *
 * @param viewWidth the view's size in pixels.
 * @param margin the gap the camera keeps around [camera] when fitting it.
 * @param pageWidth the page bitmap's size in pixels.
 * @param camera the part of the page the camera fits on screen (0..1 fractions).
 * @param maxScale the most screen pixels per page-bitmap pixel before the page looks soft.
 * @param safe edges of the view to keep the page clear of (the camera hole): the camera fits inside the
 *   rest, zooming out stops at the whole page fitted there, and panning stops at its edges. The page
 *   may still be drawn under them when zoomed in or when a panel's surroundings are showing.
 */
class ZoomGeometry(
    val viewWidth: Float,
    val viewHeight: Float,
    private val margin: Float,
    val pageWidth: Float,
    val pageHeight: Float,
    val camera: PanelRect,
    maxScale: Float = Float.POSITIVE_INFINITY,
    private val safe: EdgeInsets = EdgeInsets.None,
) {
    // The part of the view clear of the cutout. With no cutout, exactly the whole view.
    private val safeWidth = viewWidth - safe.left - safe.right
    private val safeHeight = viewHeight - safe.top - safe.bottom
    private val safeCentreX = safe.left + safeWidth / 2
    private val safeCentreY = safe.top + safeHeight / 2

    /** The camera's own view, with no zoom, fitted clear of the cutout (with none, what the reader showed before zoom). */
    val base: PagePlacement = fit(camera)

    /** Furthest out: the whole page fitted on screen, or the camera's view if that's already further out. */
    val minFactor: Float = minOf(1f, fit(PanelRect.FullPage).scale / base.scale)

    /** Furthest in: [Zoom.MAX_FACTOR], less if the page would get soft, but never less than [Zoom.MIN_MAX_FACTOR]. */
    val maxFactor: Float = (maxScale / base.scale).coerceIn(Zoom.MIN_MAX_FACTOR, Zoom.MAX_FACTOR)

    private fun fit(r: PanelRect): PagePlacement {
        val camW = (r.width * pageWidth).coerceAtLeast(1e-3f)
        val camH = (r.height * pageHeight).coerceAtLeast(1e-3f)
        val scale = minOf((safeWidth - 2 * margin) / camW, (safeHeight - 2 * margin) / camH)
        val centreX = (r.left + r.right) / 2 * pageWidth
        val centreY = (r.top + r.bottom) / 2 * pageHeight
        return PagePlacement(scale, safeCentreX - centreX * scale, safeCentreY - centreY * scale)
    }

    /** Where the page is drawn with [zoom] applied. */
    fun place(zoom: Zoom) = PagePlacement(
        base.scale * zoom.factor,
        base.originX * zoom.factor + zoom.panX,
        base.originY * zoom.factor + zoom.panY,
    )

    /** Zooms by [change] (2 = twice as big) around the screen point ([focusX], [focusY]), within the limits. */
    fun zoomBy(zoom: Zoom, change: Float, focusX: Float, focusY: Float): Zoom {
        val factor = (zoom.factor * change).coerceIn(minFactor, maxFactor)
        val k = factor / zoom.factor
        // Scaling the zoomed view by k around the focus point: p -> k * (p - focus) + focus.
        return clamp(Zoom(factor, k * (zoom.panX - focusX) + focusX, k * (zoom.panY - focusY) + focusY))
    }

    /** Moves the zoomed page by ([dx], [dy]) screen pixels, as far as the edges allow. */
    fun panBy(zoom: Zoom, dx: Float, dy: Float): Zoom = clamp(zoom.copy(panX = zoom.panX + dx, panY = zoom.panY + dy))

    /** Double tap: [Zoom.DOUBLE_TAP_FACTOR] in at the tapped point, or back to the normal view if zoomed. */
    fun doubleTap(zoom: Zoom, x: Float, y: Float): Zoom =
        if (zoom.isNone) zoomBy(Zoom.None, Zoom.DOUBLE_TAP_FACTOR, x, y) else Zoom.None

    /** Where a gesture comes to rest: the normal view if it ended close to it, otherwise [zoom] within limits. */
    fun settle(zoom: Zoom): Zoom {
        val clamped = clamp(zoom)
        return if (abs(clamped.factor - 1f) < Zoom.SNAP_TOLERANCE) Zoom.None else clamped
    }

    /**
     * Keeps [zoom] within the limits and stops the page being dragged off into empty space. In each
     * direction the page is kept covering the screen (clear of the cutout), or centred if it's smaller. The
     * camera's own view is always allowed (a panel at the page's edge shows space beside it). Zooming out
     * past it, that allowance fades away, so at the furthest out the whole page sits centred.
     */
    fun clamp(zoom: Zoom): Zoom {
        val factor = zoom.factor.coerceIn(minFactor, maxFactor)
        val scale = base.scale * factor
        // How far from the camera's view towards the furthest-out view we are: 1 at the camera's view or
        // closer in, 0 at the furthest out.
        val towardsCamera = if (factor >= 1f || minFactor >= 1f) 1f else (factor - minFactor) / (1f - minFactor)
        val originX = clampAxis(
            origin = base.originX * factor + zoom.panX,
            scale = scale,
            size = safeWidth,
            middle = safeCentreX,
            page = pageWidth,
            cameraCentre = (camera.left + camera.right) / 2 * pageWidth,
            towardsCamera = towardsCamera,
        )
        val originY = clampAxis(
            origin = base.originY * factor + zoom.panY,
            scale = scale,
            size = safeHeight,
            middle = safeCentreY,
            page = pageHeight,
            cameraCentre = (camera.top + camera.bottom) / 2 * pageHeight,
            towardsCamera = towardsCamera,
        )
        return Zoom(factor, originX - base.originX * factor, originY - base.originY * factor)
    }

    /**
     * One direction of [clamp], in page pixels: where the middle of the safe area ([size] pixels across,
     * centred on [middle]) may look. Returns the page's origin.
     */
    private fun clampAxis(origin: Float, scale: Float, size: Float, middle: Float, page: Float, cameraCentre: Float, towardsCamera: Float): Float {
        val half = size / 2 / scale // half the safe area, in page pixels
        val centre = (middle - origin) / scale // the page pixel in the middle of the safe area
        // Page rule: cover the safe area with the page, or centre a page smaller than it.
        val lo: Float
        val hi: Float
        if (2 * half >= page) {
            lo = page / 2
            hi = page / 2
        } else {
            lo = half
            hi = page - half
        }
        // The camera's view is allowed too, fading out when zooming out past it.
        val reference = cameraCentre.coerceIn(lo, hi) + (cameraCentre - cameraCentre.coerceIn(lo, hi)) * towardsCamera
        val allowed = centre.coerceIn(minOf(lo, reference), maxOf(hi, reference))
        return middle - allowed * scale
    }

    /** The part of the page on screen with [zoom] applied, or null if none of it is. */
    fun visibleArea(zoom: Zoom): VisibleArea? {
        val p = place(zoom)
        val x0 = ((0f - p.originX) / p.scale).coerceIn(0f, pageWidth)
        val x1 = ((viewWidth - p.originX) / p.scale).coerceIn(0f, pageWidth)
        val y0 = ((0f - p.originY) / p.scale).coerceIn(0f, pageHeight)
        val y1 = ((viewHeight - p.originY) / p.scale).coerceIn(0f, pageHeight)
        val width = ((x1 - x0) * p.scale).toInt()
        val height = ((y1 - y0) * p.scale).toInt()
        if (width <= 0 || height <= 0) return null
        return VisibleArea(PanelRect(x0 / pageWidth, y0 / pageHeight, x1 / pageWidth, y1 / pageHeight), width, height)
    }
}
