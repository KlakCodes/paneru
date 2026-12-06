package com.klakcodes.paneru.comic

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Opens the sample comics in `samples/` on the phone, with the real Android image decoder. The CBR (a solid
 * RAR 4 archive), the CB7 (LZMA2), the EPUB (one XHTML page per image) and the PDF (one JPEG per page)
 * hold the same five pages as the CBZ, so they must all read the same.
 */
@RunWith(AndroidJUnit4::class)
class SampleComicsTest {

    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(target.cacheDir, "sample-test").apply { mkdirs() }

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun sample(name: String): File {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        return File(dir, name).also { out -> assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } } }
    }

    @Test
    fun cbrShowsTheSamePagesAsCbz() = assertSamePagesAsCbz("test-pages.cbr")

    @Test
    fun cb7ShowsTheSamePagesAsCbz() = assertSamePagesAsCbz("test-pages.cb7")

    @Test
    fun epubShowsTheSamePagesAsCbz() = assertSamePagesAsCbz("test-pages.epub")

    @Test
    fun libraryReadsEverySample() {
        for (name in listOf("test-pages.cbz", "test-pages.cbr", "test-pages.cb7")) {
            val result = ComicInspector.inspectFile(sample(name), PdfPageArchive.opener)
            assertEquals(name, 5, result.pageCount)
            assertEquals(name, "page1.jpg", result.coverName)
        }
        val epub = ComicInspector.inspectFile(sample("test-pages.epub"), PdfPageArchive.opener)
        assertEquals(5, epub.pageCount)
        assertEquals("OEBPS/Images/page1.jpg", epub.coverName)
        val pdf = ComicInspector.inspectFile(sample("test-pages.pdf"), PdfPageArchive.opener)
        assertEquals(5, pdf.pageCount)
        assertEquals("page 1", pdf.coverName)
        val cover = BitmapFactory.decodeByteArray(pdf.cover, 0, pdf.cover!!.size)
        assertEquals("PDF cover is a 1000px-tall JPEG", 1000, cover.height)
    }

    /** PDF pages are drawn at the size asked for, not decoded, so they're compared by shape and colour. */
    @Test
    fun pdfShowsTheSamePagesAsCbz() {
        val cbz = ComicArchive.open(sample("test-pages.cbz"), "cbz", File(dir, "unused"))
        val pdf = ComicArchive.open(sample("test-pages.pdf"), "pdf", File(dir, "unused2"))
        cbz.use {
            pdf.use {
                assertEquals(5, pdf.pageCount)
                for (i in 0 until pdf.pageCount) {
                    val a = cbz.decodePage(i, 1600)
                    val b = pdf.decodePage(i, 1600)
                    assertEquals("page $i is drawn 1600px tall", 1600, b.height)
                    assertEquals("page $i shape", a.width.toFloat() / a.height, b.width.toFloat() / b.height, 0.01f)
                    // Sample a few points: colours match within what resampling and JPEG rendering change.
                    for ((fx, fy) in listOf(0.5f to 0.5f, 0.25f to 0.3f, 0.75f to 0.7f)) {
                        val pa = a.getPixel((a.width * fx).toInt(), (a.height * fy).toInt())
                        val pb = b.getPixel((b.width * fx).toInt(), (b.height * fy).toInt())
                        for (shift in listOf(16, 8, 0)) {
                            val diff = abs((pa shr shift and 0xFF) - (pb shr shift and 0xFF))
                            assertTrue("page $i at $fx,$fy: ${Integer.toHexString(pa)} vs ${Integer.toHexString(pb)}", diff < 48)
                        }
                    }
                }
            }
        }
    }

    private fun assertSamePagesAsCbz(name: String) {
        val workDir = File(dir, "pages")
        val cbz = ComicArchive.open(sample("test-pages.cbz"), "cbz", File(dir, "unused"))
        val other = ComicArchive.open(sample(name), name, workDir)
        cbz.use {
            other.use {
                assertEquals(5, other.pageCount)
                // Backwards, so solid archives have to unpack ahead and then reuse what they unpacked.
                for (i in other.pageCount - 1 downTo 0) {
                    val a = cbz.decodePage(i, 1600)
                    val b = other.decodePage(i, 1600)
                    assertEquals("$name page $i width", a.width, b.width)
                    assertEquals("$name page $i height", a.height, b.height)
                    assertEquals("$name page $i centre pixel", a.getPixel(a.width / 2, a.height / 2), b.getPixel(b.width / 2, b.height / 2))
                }
            }
        }
        assertFalse("unpacked pages are deleted on close", workDir.exists())
    }
}
