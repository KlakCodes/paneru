package com.klakcodes.paneru.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.Closeable
import java.io.File

/**
 * A comic (CBZ, CBR, CB7 or PDF) opened for reading. Pages are decoded (or, for PDFs, drawn) on demand.
 * Call from a background thread: everything here does file I/O.
 */
class ComicArchive private constructor(
    private val pages: PageArchive,
    val title: String,
) : Closeable {

    val pageCount: Int get() = pages.pageNames.size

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
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw ComicFormatException("Page ${index + 1} (${pages.pageNames[index]}) isn't an image this phone can read.")
    }

    override fun close() = pages.close()

    companion object {
        /** @param workDir scratch space for formats that need it (solid CBRs); deleted on close. */
        fun open(file: File, title: String, workDir: File): ComicArchive =
            ComicArchive(PageArchives.open(file, workDir, PdfPageArchive.opener), title)
    }
}
