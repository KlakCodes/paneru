package com.klakcodes.paneru.comic

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Opens the sample comics in `samples/` on the phone, with the real Android image decoder. The CBR is a solid
 * RAR 4 archive with the same five pages as the CBZ, so both must read the same.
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
    fun cbrAndCbzShowTheSamePages() {
        val workDir = File(dir, "pages")
        val cbz = ComicArchive.open(sample("test-pages.cbz"), "cbz", File(dir, "unused"))
        val cbr = ComicArchive.open(sample("test-pages.cbr"), "cbr", workDir)
        cbz.use {
            cbr.use {
                assertEquals(5, cbr.pageCount)
                assertEquals(cbz.pageCount, cbr.pageCount)
                // Backwards, so the solid archive has to unpack ahead and then reuse what it unpacked.
                for (i in cbr.pageCount - 1 downTo 0) {
                    val a = cbz.decodePage(i, 1600)
                    val b = cbr.decodePage(i, 1600)
                    assertEquals("page $i width", a.width, b.width)
                    assertEquals("page $i height", a.height, b.height)
                    assertEquals("page $i centre pixel", a.getPixel(a.width / 2, a.height / 2), b.getPixel(b.width / 2, b.height / 2))
                }
            }
        }
        assertFalse("unpacked pages are deleted on close", workDir.exists())
    }

    @Test
    fun libraryReadsTheCbr() {
        val result = ComicInspector.inspectFile(sample("test-pages.cbr"))
        assertEquals(5, result.pageCount)
        assertEquals("page1.jpg", result.coverName)
    }
}
