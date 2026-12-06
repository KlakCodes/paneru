package com.klakcodes.paneru.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the reader does with a gesture. Directions (manga swaps them) are the caller's business. */
internal class ReaderGestureActions(
    /** A tap on the left (false) or right (true) outer part of the screen. */
    val onEdgeTap: (right: Boolean) -> Unit,
    /** A swipe past the threshold, to the left (true) or right (false). */
    val onSwipe: (left: Boolean) -> Unit,
    /** A single tap in the middle. */
    val onMiddleTap: () -> Unit,
)

private enum class Kind { Tap, Drag, Pan, Pinch, Cancelled }

/**
 * The reader's one gesture handler. Each gesture becomes exactly one of:
 * - **pinch** (two fingers): zooms around the point between them, and pans as they move;
 * - **pan** (one finger, moved, while zoomed): moves around the zoomed page;
 * - **drag** (one finger, moved, not zoomed): a page-turning swipe if it went far enough sideways;
 * - **tap**: on the outer 30% a step forward or back, at once; in the middle, show or hide the controls,
 *   after the double-tap timeout, because a second tap there makes it a **double tap** (zoom in or out).
 *
 * One-finger drags that start in [edgeZones] (the system's Back gesture zones and the edges the hidden
 * system bars are swiped in from) neither pan nor turn the page; taps there count as usual.
 *
 * Only the middle waits for a possible double tap, so edge taps stay instant. A gesture another element
 * took first (a bar, a button, the slider) is ignored.
 */
internal suspend fun PointerInputScope.readerGestures(
    zoom: ReaderZoom,
    swipeThreshold: Float,
    edgeZones: () -> EdgeInsets,
    actions: ReaderGestureActions,
) = coroutineScope {
    val doubleTapTimeout = viewConfiguration.doubleTapTimeoutMillis
    val doubleTapSlop = 48.dp.toPx()

    // A middle tap waiting to see whether a second tap follows.
    var pending: Job? = null
    var pendingAt = Offset.Zero
    var pendingUpTime = 0L

    awaitEachGesture {
        val down = awaitFirstDown()
        // A drag from a system edge zone belongs to the system (Back, or bringing in the bars).
        val zones = edgeZones()
        val fromEdge = down.position.x < zones.left || down.position.x > size.width - zones.right ||
            down.position.y < zones.top || down.position.y > size.height - zones.bottom
        val waiting = pending?.isActive == true
        val secondTap = waiting &&
            down.uptimeMillis - pendingUpTime <= doubleTapTimeout &&
            (down.position - pendingAt).getDistance() <= doubleTapSlop
        if (waiting) {
            pending?.cancel()
            pending = null
            // Not a double tap: the first tap counts now, without waiting any longer.
            if (!secondTap) actions.onMiddleTap()
        }

        var kind = Kind.Tap
        var travel = Offset.Zero
        var upPosition = down.position
        var upTime = down.uptimeMillis
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                kind = Kind.Cancelled
                break
            }
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                event.changes.firstOrNull()?.let {
                    upPosition = it.position
                    upTime = it.uptimeMillis
                }
                break
            }
            if (pressed.size >= 2) {
                if (kind != Kind.Pinch) kind = if (zoom.begin()) Kind.Pinch else Kind.Cancelled
                if (kind == Kind.Pinch) {
                    zoom.pinch(event.calculateZoom(), event.calculateCentroid(useCurrent = true), event.calculatePan())
                    event.changes.forEach { it.consume() }
                }
                continue
            }
            val change = pressed.first()
            val delta = change.positionChange()
            when (kind) {
                Kind.Tap -> {
                    travel += delta
                    if (travel.getDistance() > viewConfiguration.touchSlop) {
                        kind = if (!fromEdge && zoom.isZoomed && zoom.begin()) Kind.Pan else Kind.Drag
                    }
                }
                Kind.Drag -> travel += delta
                // After a pinch, the finger left behind carries on moving the page.
                Kind.Pan, Kind.Pinch -> {
                    zoom.pan(delta)
                    change.consume()
                }
                Kind.Cancelled -> Unit
            }
        }

        // A second tap that turned into something else: the first tap still counts.
        if (secondTap && kind != Kind.Tap) actions.onMiddleTap()

        when (kind) {
            Kind.Pinch, Kind.Pan -> zoom.end()
            Kind.Drag -> if (!fromEdge && abs(travel.x) > swipeThreshold) actions.onSwipe(travel.x < 0)
            Kind.Tap -> {
                val x = upPosition.x / size.width
                when {
                    secondTap -> zoom.doubleTap(upPosition)
                    x < EDGE -> actions.onEdgeTap(false)
                    x > 1 - EDGE -> actions.onEdgeTap(true)
                    else -> {
                        pendingAt = upPosition
                        pendingUpTime = upTime
                        pending = launch {
                            delay(doubleTapTimeout)
                            actions.onMiddleTap()
                        }
                    }
                }
            }
            Kind.Cancelled -> Unit
        }
    }
}

/** The outer part of the screen on each side that steps forward or back. */
private const val EDGE = 0.3f
