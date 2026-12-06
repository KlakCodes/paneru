package com.klakcodes.paneru.comic

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.klakcodes.paneru.panels.PanelRect
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** A [PageArchive] whose pages are drawn rather than unpacked, so they can be drawn straight at the size needed. */
interface RenderedPageArchive : PageArchive {
    /** Draws page [index] with its longer side [maxSide] pixels long. */
    fun render(index: Int, maxSide: Int): Bitmap

    /** Draws [region] (0..1 fractions) of page [index] at exactly [width] x [height] pixels. */
    fun renderRegion(index: Int, region: PanelRect, width: Int, height: Int): Bitmap
}

/**
 * A PDF comic, drawn with Android's PdfRenderer. Pages get a white background (PDF pages are transparent
 * where nothing is drawn). PdfRenderer can only have one page open at a time, so drawing is serialised.
 */
class PdfPageArchive private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val source: ComicSource,
) : RenderedPageArchive {

    override val pageNames: List<String> = List(renderer.pageCount) { "page ${it + 1}" }

    @Synchronized
    override fun render(index: Int, maxSide: Int): Bitmap {
        val page = try {
            renderer.openPage(index)
        } catch (e: Exception) {
            throw ComicFormatException("Page ${index + 1} of this PDF couldn't be drawn.")
        }
        return page.use {
            // Page sizes are in points (1/72 inch); scale so the longer side is maxSide pixels.
            val scale = maxSide.toFloat() / maxOf(it.width, it.height).coerceAtLeast(1)
            val width = (it.width * scale).toInt().coerceAtLeast(1)
            val height = (it.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    @Synchronized
    override fun renderRegion(index: Int, region: PanelRect, width: Int, height: Int): Bitmap {
        val page = try {
            renderer.openPage(index)
        } catch (e: Exception) {
            throw ComicFormatException("Page ${index + 1} of this PDF couldn't be drawn.")
        }
        return page.use {
            // Map the region (in points) onto the whole bitmap.
            val sx = width / (region.width * it.width).coerceAtLeast(1e-3f)
            val sy = height / (region.height * it.height).coerceAtLeast(1e-3f)
            val transform = Matrix().apply {
                setScale(sx, sy)
                preTranslate(-region.left * it.width, -region.top * it.height)
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            it.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    /** A JPEG of the page, big enough for a cover. The reader uses [render] instead. */
    override fun readPage(index: Int): ByteArray {
        val bitmap = render(index, COVER_SIDE)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    @Synchronized
    override fun close() {
        try {
            renderer.close()
            fd.close()
        } finally {
            source.close()
        }
    }

    companion object {
        private const val COVER_SIDE = 1000

        /** A [PdfOpener] for [PageArchives.open] and [ComicInspector]. */
        val opener: PdfOpener = ::open

        /** Opens a PDF read in place from [source], which the archive takes over. */
        fun open(source: ComicSource): PdfPageArchive {
            val file = source.file
            // PdfRenderer reads with positional reads, so its own copy of the descriptor can share the file.
            val fd = when {
                source is DescriptorSource -> source.dupDescriptor()
                file != null -> ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                else -> throw ComicFormatException("This PDF can't be opened here.")
            }
            val renderer = try {
                PdfRenderer(fd)
            } catch (e: SecurityException) {
                fd.close()
                throw ComicFormatException("This PDF is password-protected, which Paneru can't open.")
            } catch (e: IOException) {
                fd.close()
                throw ComicFormatException("This PDF couldn't be read. It may be damaged.")
            }
            return PdfPageArchive(fd, renderer, source)
        }
    }
}
