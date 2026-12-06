package com.klakcodes.paneru.panels

import android.graphics.Bitmap
import androidx.core.graphics.scale

/** Detection runs on a small copy of the page: 800px on the long side is plenty to find gutters, and fast. */
private const val DETECTION_SIZE = 800

/** Converts a page to the greyscale form [PanelDetector] works on. */
fun Bitmap.toGrayImage(): GrayImage {
    val factor = minOf(1f, DETECTION_SIZE.toFloat() / maxOf(width, height))
    val w = (width * factor).toInt().coerceAtLeast(1)
    val h = (height * factor).toInt().coerceAtLeast(1)
    val small = if (w != width || h != height) scale(w, h) else this

    val argb = IntArray(w * h)
    small.getPixels(argb, 0, w, 0, 0, w, h)
    if (small !== this) small.recycle()

    val gray = IntArray(argb.size) { i ->
        val c = argb[i]
        ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
    }
    return GrayImage(w, h, gray)
}
