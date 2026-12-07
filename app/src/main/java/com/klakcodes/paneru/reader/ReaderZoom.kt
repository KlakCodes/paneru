package com.klakcodes.paneru.reader

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.settings.scaledMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A sharper copy of part of a page, drawn over it while zoomed in. [rect] is in 0..1 page fractions. */
class SharperArea(val pageKey: Any, val rect: PanelRect, val image: ImageBitmap)

/**
 * The reader's zoom: UI state only, never saved. It belongs to one page ([owner]); any other page is
 * drawn unzoomed, so a page sliding in after a page turn always starts at its normal view.
 *
 * The maths is in [ZoomGeometry]. The current page's PageView reports its geometry here as it draws
 * ([reportGeometry]), since that's where the animated camera lives; gestures use it.
 */
@Stable
class ReaderZoom(private val scope: CoroutineScope) {

    /** The zoom being drawn right now (it moves during animations). */
    var zoom by mutableStateOf(Zoom.None)
        private set

    /** The page key the zoom belongs to. */
    var owner: Any? by mutableStateOf(null)
        private set

    /** Where the zoom is heading: [zoom] when still, the animation's end while animating. */
    private var target by mutableStateOf(Zoom.None)

    /** Goes up each time the zoom comes to rest zoomed, so a sharper copy can be asked for. */
    var restCount by mutableIntStateOf(0)
        private set

    /** A sharper copy of what's on screen, if one has been drawn for the zoom at rest. */
    var sharper by mutableStateOf<SharperArea?>(null)

    /** The page on screen now. Set from the reader each time it composes. */
    var currentKey: Any? = null
        set(value) {
            // The old page's geometry is no use for gestures on a new page: wait for it to draw.
            if (value != field) geometry = null
            field = value
        }

    /** The current page's geometry as last drawn. Not snapshot state: written while drawing. */
    var geometry: ZoomGeometry? = null
        private set

    private var job: Job? = null

    /** Animation speed (see AnimationSpeed): glides take this multiple of their normal time. Set by the reader. */
    var motionScale = 1f

    fun zoomFor(pageKey: Any): Zoom = if (owner == pageKey) zoom else Zoom.None

    /** True when the page on screen is zoomed, or on its way to being zoomed. */
    val isZoomed: Boolean get() = owner == currentKey && !target.isNone

    fun reportGeometry(pageKey: Any, g: ZoomGeometry) {
        if (pageKey == currentKey) geometry = g
    }

    /** Starts a pinch or pan on the current page. Returns false if the page isn't ready for one yet. */
    fun begin(): Boolean {
        val key = currentKey ?: return false
        if (geometry == null) return false
        job?.cancel()
        if (owner != key) {
            owner = key
            zoom = Zoom.None
            sharper = null
        }
        target = zoom
        return true
    }

    fun pinch(change: Float, centroid: Offset, pan: Offset) {
        val g = geometry ?: return
        set(g.panBy(g.zoomBy(zoom, change, centroid.x, centroid.y), pan.x, pan.y))
    }

    fun pan(delta: Offset) {
        val g = geometry ?: return
        set(g.panBy(zoom, delta.x, delta.y))
    }

    /** A pinch or pan has ended: settle within the limits, snapping back if it ended near the normal view. */
    fun end() {
        val g = geometry ?: return
        val rest = g.settle(zoom)
        if (rest == zoom) {
            if (!rest.isNone) restCount++
        } else {
            animateTo(rest, SETTLE_MILLIS)
        }
    }

    /** Double tap at [at]: zoom in there, or back to the normal view. */
    fun doubleTap(at: Offset) {
        if (!begin()) return
        val g = geometry ?: return
        animateTo(g.doubleTap(zoom, at.x, at.y), DOUBLE_TAP_MILLIS)
    }

    /** Glides back to the normal view, as fast as the camera's glide between panels. */
    fun reset() {
        if (target.isNone && zoom.isNone) return
        if (target.isNone && job?.isActive == true) return // already on its way back
        animateTo(Zoom.None, RESET_MILLIS)
    }

    private fun set(z: Zoom) {
        zoom = z
        target = z
    }

    private fun animateTo(to: Zoom, millis: Int) {
        job?.cancel()
        target = to
        if (to.isNone) sharper = null
        val from = zoom
        job = scope.launch {
            animate(0f, 1f, animationSpec = tween(scaledMillis(millis, motionScale), easing = FastOutSlowInEasing)) { t, _ -> zoom = from.lerp(to, t) }
            zoom = to
            if (!to.isNone) restCount++
        }
    }

    private companion object {
        /** The same as the camera's glide between panels, so both move together. */
        const val RESET_MILLIS = CAMERA_MILLIS
        const val DOUBLE_TAP_MILLIS = 300
        const val SETTLE_MILLIS = 200
    }
}
