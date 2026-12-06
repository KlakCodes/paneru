package com.klakcodes.paneru.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.klakcodes.paneru.panels.PanelRect
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A comic (CBZ, CBR, CB7 or PDF) opened for reading. Pages are decoded (or, for PDFs, drawn) on demand.
 * Call from a background thread: everything here does file I/O.
 */
class ComicArchive private constructor(
    private val pages: PageArchive,
    val title: String,
) : Closeable {

    val pageCount: Int get() = pages.pageNames.size

    /** Each decoded image page's full width in pixels, before shrinking. */
    private val fullWidths = ConcurrentHashMap<Int, Int>()

    /**
     * Decodes page [index], shrinking it by a power of two if its longer side is bigger than [maxSide].
     * Panels get zoomed to fill the screen, so pages are kept fairly large.
     */
    fun decodePage(index: Int, maxSide: Int): Bitmap {
        // PDF pages are drawn, not decoded: draw them at the size wanted.
        if (pages is RenderedPageArchive) return pages.render(index, maxSide)

        val bytes = pages.readPage(index)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2

        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw ComicFormatException("Page ${index + 1} (${pages.pageNames[index]}) isn't an image this phone can read.")
        if (bounds.outWidth > 0) fullWidths[index] = bounds.outWidth
        return bitmap
    }

    /**
     * How much more detail page [index] has than [decoded], its copy from [decodePage]: 1 if the copy is
     * full size, 2 if it was halved, and infinite for PDFs, which can be drawn at any size.
     */
    fun detailScale(index: Int, decoded: Bitmap): Float {
        if (pages is RenderedPageArchive) return Float.POSITIVE_INFINITY
        val full = fullWidths[index] ?: return 1f
        return (full.toFloat() / decoded.width).coerceAtLeast(1f)
    }

    /**
     * Draws [region] (0..1 fractions) of page [index] at about [width] x [height] pixels, from the full-size
     * page, for a sharp view when zoomed in. Images are cut out of the full-size image (never bigger than
     * it, so this can come out smaller); PDFs are drawn at exactly that size. Null if it can't be done.
     */
    fun renderRegion(index: Int, region: PanelRect, width: Int, height: Int): Bitmap? {
        if (width <= 0 || height <= 0) return null
        if (pages is RenderedPageArchive) return pages.renderRegion(index, region, width, height)

        val bytes = pages.readPage(index)
        @Suppress("DEPRECATION") // newInstance(ByteArray, Int, Int) is API 31+.
        val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false) ?: return null
        try {
            val w = decoder.width
            val h = decoder.height
            val rect = Rect(
                (region.left * w).toInt().coerceIn(0, w),
                (region.top * h).toInt().coerceIn(0, h),
                (region.right * w).toInt().coerceIn(0, w),
                (region.bottom * h).toInt().coerceIn(0, h),
            )
            if (rect.isEmpty) return null
            // Shrink by powers of two while the result stays at least 70% of the size asked for: sharp
            // enough, and at most about twice the screen's pixels in memory.
            var sample = 1
            while (rect.width() / (sample * 2) >= width * 0.7f && rect.height() / (sample * 2) >= height * 0.7f) sample *= 2
            return decoder.decodeRegion(rect, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            decoder.recycle()
        }
    }

    override fun close() = pages.close()

    companion object {
        /**
         * Opens a comic read in place from [source], which it takes over (closing the archive closes it).
         * @param workDir scratch space for formats that need it (solid CBRs, CB7s); deleted on close.
         */
        fun open(source: ComicSource, title: String, workDir: File): ComicArchive =
            ComicArchive(PageArchives.open(source, workDir, PdfPageArchive.opener), title)

        /** Opens a comic file in place. */
        fun open(file: File, title: String, workDir: File): ComicArchive =
            open(FileChannelSource.of(file), title, workDir)
    }
}
