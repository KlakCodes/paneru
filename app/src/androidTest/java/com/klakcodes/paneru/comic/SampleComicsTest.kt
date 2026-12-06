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
 * Opens the sample comics in `samples/` on the phone, with the real Android image decoder. The CBR (a solid
 * RAR 4 archive) and the CB7 (LZMA2) hold the same five pages as the CBZ, so all three must read the same.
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
    fun libraryReadsEverySample() {
        for (name in listOf("test-pages.cbz", "test-pages.cbr", "test-pages.cb7")) {
            val result = ComicInspector.inspectFile(sample(name))
            assertEquals(name, 5, result.pageCount)
            assertEquals(name, "page1.jpg", result.coverName)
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
