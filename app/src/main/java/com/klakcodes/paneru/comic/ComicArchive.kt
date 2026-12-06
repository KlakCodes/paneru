package com.klakcodes.paneru.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.Closeable
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * A CBZ (a zip of page images) opened for reading. Pages are decoded on demand.
 * Call from a background thread: everything here does file I/O.
 */
class ComicArchive private constructor(
    private val zip: ZipFile,
    val title: String,
    private val pages: List<ZipEntry>,
) : Closeable {

    val pageCount: Int get() = pages.size

    /**
     * Decodes page [index], shrinking it by a power of two if its longer side is bigger than [maxSide].
     * Panels get zoomed to fill the screen, so pages are kept fairly large.
     */
    fun decodePage(index: Int, maxSide: Int): Bitmap {
        val bytes = zip.getInputStream(pages[index]).use { it.readBytes() }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2

        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw ComicFormatException("Page ${index + 1} (${pages[index].name}) isn't an image this phone can read.")
    }

    override fun close() = zip.close()

    companion object {
        private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic", "heif")

        fun open(file: File, title: String): ComicArchive {
            val zip = try {
                ZipFile(file)
            } catch (e: Exception) {
                throw ComicFormatException(describeUnsupported(file))
            }
            val pages = zip.entries().asSequence()
                .filter { !it.isDirectory && isPageImage(it.name) }
                .sortedWith(compareBy(NaturalOrder) { it.name })
                .toList()
            if (pages.isEmpty()) {
                zip.close()
                throw ComicFormatException("There are no page images in this file.")
            }
            return ComicArchive(zip, title, pages)
        }

        /** Skips macOS junk folders, hidden files and anything that isn't an image (like ComicInfo.xml). */
        internal fun isPageImage(path: String): Boolean {
            if (path.contains("__MACOSX/")) return false
            val name = path.substringAfterLast('/')
            if (name.startsWith(".")) return false
            return name.substringAfterLast('.', "").lowercase() in imageExtensions
        }

        /** Many .cbr files are really zips, so the extension isn't trusted: the first bytes say what the file is. */
        private fun describeUnsupported(file: File): String {
            val head = ByteArray(8)
            val read = file.inputStream().use { it.read(head) }
            val text = String(head, 0, maxOf(read, 0), Charsets.ISO_8859_1)
            return when {
                text.startsWith("Rar!") -> "This is a CBR (RAR) comic. Only CBZ is supported so far."
                text.startsWith("7z") -> "This is a CB7 (7-Zip) comic. Only CBZ is supported so far."
                text.startsWith("%PDF") -> "This is a PDF. Only CBZ is supported so far."
                else -> "This doesn't look like a CBZ comic."
            }
        }
    }
}

class ComicFormatException(message: String) : Exception(message)
