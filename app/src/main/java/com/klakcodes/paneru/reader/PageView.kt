package com.klakcodes.paneru.reader

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.settings.scaledMillis
import com.klakcodes.paneru.ui.theme.PaneruColours
import kotlin.math.roundToInt

/** Detected-panel outlines: the icon's red, with white numbers. */
internal val OutlineColour = PaneruColours.Red
/** The camera's glide between panels at normal speed. */
internal const val CAMERA_MILLIS = 380

private val OutlineLabelStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)

/**
 * Draws a page through a "camera": [focus] is the part of the page (as 0..1 fractions) to fit on screen.
 * When [focus] changes the camera glides there, which gives the pan-and-zoom between panels. The reader's
 * pinch [zoom] is applied on top (see [ZoomGeometry]); [Zoom.None] draws exactly the camera's view.
 *
 * @param spotlight dims everything outside [focus], so neighbouring panels don't distract.
 * @param outlines if not null, draws these panel boxes with their reading-order numbers (for checking detection).
 * @param maxScale the most screen pixels per page-bitmap pixel before the page looks soft (limits zooming in).
 * @param sharper a sharper copy of part of the page, drawn over it.
 * @param motionScale how long the camera's glide takes, as a multiple of [CAMERA_MILLIS] (0: it jumps).
 * @param onGeometry told the page's geometry each time it's drawn, for the zoom gestures.
 */
@Composable
fun PageView(
    page: ImageBitmap,
    focus: PanelRect,
    spotlight: Boolean,
    outlines: List<PanelRect>?,
    modifier: Modifier = Modifier,
    zoom: Zoom = Zoom.None,
    maxScale: Float = Float.POSITIVE_INFINITY,
    sharper: SharperArea? = null,
    motionScale: Float = 1f,
    onGeometry: ((ZoomGeometry) -> Unit)? = null,
) {
    val camera by animateRectAsState(
        targetValue = Rect(focus.left, focus.top, focus.right, focus.bottom),
        animationSpec = tween(durationMillis = scaledMillis(CAMERA_MILLIS, motionScale), easing = FastOutSlowInEasing),
        label = "camera",
    )
    val dim by animateFloatAsState(if (spotlight) 0.88f else 0f, tween(scaledMillis(300, motionScale)), label = "spotlight")
    val textMeasurer = rememberTextMeasurer()
    // In full screen the page may be drawn under the camera hole, but it's fitted clear of it.
    val cutout = WindowInsets.displayCutout

    Canvas(modifier) {
        val pageW = page.width.toFloat()
        val pageH = page.height.toFloat()
        val margin = 12.dp.toPx()

        // The camera fitted on screen clear of the cutout, with the reader's zoom on top.
        val geometry = ZoomGeometry(
            size.width, size.height, margin, pageW, pageH,
            PanelRect(camera.left, camera.top, camera.right, camera.bottom), maxScale,
            EdgeInsets(
                cutout.getLeft(this, layoutDirection).toFloat(),
                cutout.getTop(this).toFloat(),
                cutout.getRight(this, layoutDirection).toFloat(),
                cutout.getBottom(this).toFloat(),
            ),
        )
        onGeometry?.invoke(geometry)
        val placement = geometry.place(zoom)
        val scale = placement.scale
        val origin = Offset(placement.originX, placement.originY)

        /** Maps a 0..1 page rectangle to screen pixels. */
        fun toScreen(r: Rect) = Rect(
            origin.x + r.left * pageW * scale,
            origin.y + r.top * pageH * scale,
            origin.x + r.right * pageW * scale,
            origin.y + r.bottom * pageH * scale,
        )

        drawImage(
            image = page,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(page.width, page.height),
            dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
            dstSize = IntSize((pageW * scale).roundToInt(), (pageH * scale).roundToInt()),
            filterQuality = FilterQuality.High,
        )

        if (sharper != null && !zoom.isNone) {
            val r = sharper.rect
            val dst = toScreen(Rect(r.left, r.top, r.right, r.bottom))
            drawImage(
                image = sharper.image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(sharper.image.width, sharper.image.height),
                dstOffset = IntOffset(dst.left.roundToInt(), dst.top.roundToInt()),
                dstSize = IntSize(dst.width.roundToInt(), dst.height.roundToInt()),
                filterQuality = FilterQuality.High,
            )
        }

        if (dim > 0f) dimOutside(toScreen(camera), Color.Black.copy(alpha = dim))

        outlines?.forEachIndexed { i, p ->
            drawPanelOutline(toScreen(Rect(p.left, p.top, p.right, p.bottom)), i + 1, textMeasurer)
        }
    }
}

/** A panel's outline with its reading-order [number] in a badge at the top left. [r] is in screen pixels. */
internal fun DrawScope.drawPanelOutline(r: Rect, number: Int, textMeasurer: TextMeasurer, colour: Color = OutlineColour) {
    drawRect(colour, r.topLeft, r.size, style = Stroke(width = 3.dp.toPx()))
    val label = textMeasurer.measure("$number", OutlineLabelStyle)
    val pad = 6.dp.toPx()
    val badge = Size(label.size.width + 2 * pad, label.size.height + pad)
    drawRect(colour, r.topLeft, badge)
    drawText(label, topLeft = r.topLeft + Offset(pad, pad / 2))
}

/** Covers everything except [hole] with [colour]. */
private fun DrawScope.dimOutside(hole: Rect, colour: Color) {
    val w = size.width
    val h = size.height
    drawRect(colour, Offset(0f, 0f), Size(w, hole.top.coerceAtLeast(0f)))
    drawRect(colour, Offset(0f, hole.bottom), Size(w, (h - hole.bottom).coerceAtLeast(0f)))
    drawRect(colour, Offset(0f, hole.top), Size(hole.left.coerceAtLeast(0f), hole.height))
    drawRect(colour, Offset(hole.right, hole.top), Size((w - hole.right).coerceAtLeast(0f), hole.height))
}
