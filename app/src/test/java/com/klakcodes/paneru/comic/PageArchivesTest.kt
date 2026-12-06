package com.klakcodes.paneru.comic

import com.klakcodes.paneru.comic.TestArchives.cb7
import com.klakcodes.paneru.comic.TestArchives.cbz
import com.klakcodes.paneru.comic.TestArchives.rar4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PageArchivesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val workDir get() = temp.root.resolve("work")

    private fun file(bytes: ByteArray, name: String = "comic.cbz"): File = temp.root.resolve(name).apply { writeBytes(bytes) }

    private fun open(bytes: ByteArray, name: String = "comic.cbz") = PageArchives.open(file(bytes, name), workDir)

    private fun assertRefused(bytes: ByteArray, messagePart: String) {
        try {
            open(bytes).close()
            fail("expected a ComicFormatException")
        } catch (e: ComicFormatException) {
            assertTrue("message: ${e.message}", e.message!!.contains(messagePart))
        }
    }

    private fun PageArchive.assertPages(vararg expected: String) {
        assertEquals(expected.toList(), pageNames)
        expected.forEachIndexed { i, name -> assertArrayEquals("page $i", name.toByteArray(), readPage(i)) }
    }

    @Test
    fun `cbz pages come in natural order, junk skipped`() {
        open(cbz("p10.jpg", "p2.jpg", "ComicInfo.xml", "__MACOSX/._p1.jpg", "p1.jpg")).use { it.assertPages("p1.jpg", "p2.jpg", "p10.jpg") }
    }

    @Test
    fun `cbr pages come in natural order, junk skipped`() {
        open(rar4("p10.jpg", "p2.jpg", "ComicInfo.xml", "p1.jpg"), "comic.cbr").use { it.assertPages("p1.jpg", "p2.jpg", "p10.jpg") }
    }

    @Test
    fun `cbr folder names made on Windows use slashes`() {
        open(rar4("Saga\\002.png", "Saga\\001.png", "Saga\\.thumb.png")).use { rar ->
            assertEquals(listOf("Saga/001.png", "Saga/002.png"), rar.pageNames)
            assertArrayEquals("Saga\\001.png".toByteArray(), rar.readPage(0))
        }
    }

    @Test
    fun `pages of a cbr can be read in any order`() {
        open(rar4("a.jpg", "b.jpg", "c.jpg")).use { rar ->
            assertArrayEquals("c.jpg".toByteArray(), rar.readPage(2))
            assertArrayEquals("a.jpg".toByteArray(), rar.readPage(0))
            assertArrayEquals("b.jpg".toByteArray(), rar.readPage(1))
        }
    }

    @Test
    fun `solid cbr pages can be read in any order, and the unpacked pages are cleaned up`() {
        // Archive order differs from reading order, and there's a non-page file in the stream.
        val archive = open(rar4("p3.jpg", "notes.txt", "p1.jpg", "p2.jpg", solid = true), "solid.cbr")
        archive.use { rar ->
            assertEquals(listOf("p1.jpg", "p2.jpg", "p3.jpg"), rar.pageNames)
            assertArrayEquals("p2.jpg".toByteArray(), rar.readPage(1)) // unpacks everything up to p2
            assertArrayEquals("p3.jpg".toByteArray(), rar.readPage(2)) // already unpacked
            assertArrayEquals("p1.jpg".toByteArray(), rar.readPage(0))
            assertTrue(workDir.exists())
        }
        assertFalse("work folder deleted on close", workDir.exists())
    }

    @Test
    fun `the format comes from the contents, not the name`() {
        open(cbz("a.jpg"), "really-a-zip.cbr").use { assertEquals(listOf("a.jpg"), it.pageNames) }
        open(rar4("a.jpg"), "really-a-rar.cbz").use { assertEquals(listOf("a.jpg"), it.pageNames) }
        open(cb7("a.jpg"), "really-a-7z.cbr").use { assertEquals(listOf("a.jpg"), it.pageNames) }
    }

    @Test
    fun `cbz with sizes after the data is read in full`() {
        open(TestArchives.storedWithDescriptors("002.webp", "001.webp")).use { it.assertPages("001.webp", "002.webp") }
    }

    @Test
    fun `rar 5 gets a clear message`() = assertRefused(TestArchives.rar5Signature(), "RAR 5")

    @Test
    fun `cb7 pages come in natural order, junk and folders skipped`() {
        open(cb7("vol1/", "vol1/p10.jpg", "vol1/p2.jpg", "ComicInfo.xml", "vol1/.thumb.jpg", "vol1/p1.jpg"), "comic.cb7").use {
            it.assertPages("vol1/p1.jpg", "vol1/p2.jpg", "vol1/p10.jpg")
        }
    }

    @Test
    fun `cb7 pages can be read in any order, and the unpacked pages are cleaned up`() {
        open(cb7("c.jpg", "notes.txt", "a.jpg", "b.jpg")).use { sevenZ ->
            assertArrayEquals("c.jpg".toByteArray(), sevenZ.readPage(2)) // the last file: unpacks everything before it
            assertArrayEquals("a.jpg".toByteArray(), sevenZ.readPage(0))
            assertArrayEquals("b.jpg".toByteArray(), sevenZ.readPage(1))
            assertArrayEquals("c.jpg".toByteArray(), sevenZ.readPage(2))
        }
        assertFalse("work folder deleted on close", workDir.exists())
    }

    @Test
    fun `cb7 with real-sized pages round-trips`() {
        val random = kotlin.random.Random(7)
        val pages = (1..6).map { "p$it.jpg" to ByteArray(200_000 + it * 1000) { _ -> random.nextInt().toByte() } }
        open(TestArchives.cb7(pages)).use { sevenZ ->
            for (i in pages.indices.reversed()) assertArrayEquals("page $i", pages[i].second, sevenZ.readPage(i))
        }
    }

    @Test
    fun `a password-protected cb7 gets a clear message`() = assertRefused(cb7("a.jpg", password = "secret"), "password")

    @Test
    fun `a cut-off cb7 is refused`() {
        val whole = cb7("a.jpg", "b.jpg")
        assertRefused(whole.copyOf(whole.size / 2), "CB7")
    }

    /** Stands in for Android's PDF renderer, which JVM tests don't have. */
    private class FakePdf(override val pageNames: List<String>) : PageArchive {
        override fun readPage(index: Int) = pageNames[index].toByteArray()
        override fun close() = Unit
    }

    @Test
    fun `pdfs go to the pdf opener, by contents not name`() {
        var opened: ComicSource? = null
        val opener: PdfOpener = { source -> opened = source; FakePdf(listOf("page 1", "page 2")) }
        val file = file("%PDF-1.7\n...".toByteArray(), "mislabelled.cbz")
        PageArchives.open(file, workDir, opener).use { assertEquals(listOf("page 1", "page 2"), it.pageNames) }
        assertEquals(file, opened?.file)
    }

    @Test
    fun `epub pages come in the book's order and read back`() {
        // Spine order on purpose against name order: z before a.
        val bytes = TestArchives.epub(listOf("z cover.jpg" to "Z".toByteArray(), "a.jpg" to "A".toByteArray()))
        open(bytes, "comic.epub").use { epub ->
            assertEquals(listOf("OEBPS/Images/z cover.jpg", "OEBPS/Images/a.jpg"), epub.pageNames)
            assertArrayEquals("Z".toByteArray(), epub.readPage(0))
            assertArrayEquals("A".toByteArray(), epub.readPage(1))
        }
    }

    @Test
    fun `an epub is told apart from a cbz by its contents`() {
        val bytes = TestArchives.epub(listOf("2.jpg" to ByteArray(1), "1.jpg" to ByteArray(1)))
        open(bytes, "mislabelled.cbz").use { assertEquals(listOf("OEBPS/Images/2.jpg", "OEBPS/Images/1.jpg"), it.pageNames) }
    }

    @Test
    fun `without a pdf opener, pdfs are refused`() = assertRefused("%PDF-1.7\n".toByteArray(), "PDF")

    @Test
    fun `a pdf with no pages is refused`() {
        try {
            PageArchives.open(file("%PDF-1.7\n".toByteArray()), workDir) { FakePdf(emptyList()) }.close()
            fail("expected a ComicFormatException")
        } catch (e: ComicFormatException) {
            assertTrue(e.message!!.contains("no page"))
        }
    }

    @Test
    fun `other files are never sent to the pdf opener`() {
        val opener: PdfOpener = { fail("not a PDF"); FakePdf(emptyList()) }
        PageArchives.open(file(cbz("a.jpg")), workDir, opener).use { assertEquals(listOf("a.jpg"), it.pageNames) }
    }

    @Test
    fun `archives without pages, and other files, are refused`() {
        assertRefused(cbz("readme.txt"), "no page images")
        assertRefused(rar4("readme.txt"), "no page images")
        assertRefused("just some text, not a comic".toByteArray(), "doesn't look like a comic")
    }

    @Test
    fun `a cut-off rar is refused`() {
        val broken = rar4("a.jpg", "b.jpg").copyOf(30) // cut off part-way through the first file header
        assertRefused(broken, "damaged")
    }

    @Test
    fun `a page cut off part-way gives a clear error, not a crash`() {
        val last = "b".repeat(40) + ".jpg" // its contents are its name: 44 bytes
        val whole = rar4("a.jpg", last)
        val broken = whole.copyOf(whole.size - 7 - 20) // no end block, and the last page loses 20 of its 44 bytes
        open(broken).use { rar ->
            assertEquals(listOf("a.jpg", last), rar.pageNames)
            try {
                rar.readPage(rar.pageNames.lastIndex)
                fail("expected a ComicFormatException")
            } catch (e: ComicFormatException) {
                assertTrue(e.message!!.contains("couldn't be unpacked"))
            }
        }
    }
}
