package com.klakcodes.paneru.comic

import com.klakcodes.paneru.comic.TestArchives.cbz
import com.klakcodes.paneru.comic.TestArchives.rar4
import com.klakcodes.paneru.comic.TestArchives.storedWithDescriptors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class ComicInspectorTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun sha256Id(bytes: ByteArray) = ComicPages.idFromSha256(MessageDigest.getInstance("SHA-256").digest(bytes))

    private val workDir get() = temp.root.resolve("work")

    /** Inspects a comic read in place, from memory (no file behind it, like a document's descriptor). */
    private fun inspect(bytes: ByteArray) = ComicInspector.inspect(BytesSource(bytes), workDir)

    @Test
    fun `finds the pages and the first page in natural order`() {
        val result = inspect(cbz("page10.jpg", "page2.jpg", "ComicInfo.xml", "__MACOSX/._page1.jpg", ".hidden.png", "extras/", "page1.png"))
        assertEquals(3, result.pageCount)
        assertEquals("page1.png", result.coverName)
        assertArrayEquals("page1.png".toByteArray(), result.cover)
    }

    @Test
    fun `pages stored with sizes after the data are all found`() {
        // The shape of the real comics whose covers went missing: 42 pages, out of order, page 001 inside.
        val names = (1..42).shuffled(kotlin.random.Random(3)).map { "%03d.webp".format(it) } + "ComicInfo.xml"
        val result = inspect(storedWithDescriptors(*names.toTypedArray()))
        assertEquals(42, result.pageCount)
        assertEquals("001.webp", result.coverName)
        assertArrayEquals("001.webp".toByteArray(), result.cover)
    }

    @Test
    fun `cbr comics are inspected too, solid ones included`() {
        for (solid in listOf(false, true)) {
            val bytes = rar4("p03.jpg", "p01.jpg", "p02.jpg", "ComicInfo.xml", solid = solid)
            val result = inspect(bytes)
            assertEquals("solid=$solid", 3, result.pageCount)
            assertEquals("p01.jpg", result.coverName)
            assertArrayEquals("p01.jpg".toByteArray(), result.cover)
            assertEquals(sha256Id(bytes), result.id)
        }
    }

    @Test
    fun `cb7 comics are inspected too`() {
        val bytes = TestArchives.cb7("p03.jpg", "p01.jpg", "p02.jpg", "ComicInfo.xml")
        val result = inspect(bytes)
        assertEquals(3, result.pageCount)
        assertEquals("p01.jpg", result.coverName)
        assertArrayEquals("p01.jpg".toByteArray(), result.cover)
        assertEquals(sha256Id(bytes), result.id)
        assertFalse(workDir.exists())
    }

    @Test
    fun `pdfs are inspected through the pdf opener`() {
        val bytes = "%PDF-1.7\nnot really drawn here".toByteArray()
        val fake = object : PageArchive {
            override val pageNames = listOf("page 1", "page 2", "page 3")
            override fun readPage(index: Int) = "rendered ${index + 1}".toByteArray()
            override fun close() = Unit
        }
        val result = ComicInspector.inspect(BytesSource(bytes), workDir) { fake }
        assertEquals(3, result.pageCount)
        assertEquals("page 1", result.coverName)
        assertArrayEquals("rendered 1".toByteArray(), result.cover)
        assertEquals(sha256Id(bytes), result.id)
    }

    @Test
    fun `without a pdf opener a pdf isn't a comic`() {
        assertEquals(0, inspect("%PDF-1.7\n".toByteArray()).pageCount)
    }

    @Test
    fun `id is the hash of the whole file, as when a comic is opened`() {
        val bytes = cbz("a.jpg", "b.jpg")
        assertEquals(sha256Id(bytes), inspect(bytes).id)
        val stored = storedWithDescriptors("a.jpg", "b.jpg")
        assertEquals(sha256Id(stored), inspect(stored).id)
    }

    @Test
    fun `unpacked pages are deleted and the comic is closed`() {
        val source = BytesSource(rar4("a.jpg", "b.jpg", solid = true))
        assertEquals(2, ComicInspector.inspect(source, workDir).pageCount)
        assertFalse(workDir.exists())
        assertTrue(source.closeCount >= 1)
        // Not a comic: closed too.
        val junk = BytesSource("junk".toByteArray())
        ComicInspector.inspect(junk, workDir)
        assertTrue(junk.closeCount >= 1)
    }

    @Test
    fun `reading a real file gives the same answer`() {
        val bytes = cbz("ch1/p03.webp", "ch1/p01.webp", "ch1/p02.webp")
        val file = temp.newFile("comic.cbz").apply { writeBytes(bytes) }
        val inMemory = inspect(bytes)
        val direct = ComicInspector.inspectFile(file)
        assertEquals(inMemory.id, direct.id)
        assertEquals(3, direct.pageCount)
        assertEquals("ch1/p01.webp", direct.coverName)
        assertArrayEquals(inMemory.cover, direct.cover)
    }

    @Test
    fun `files that aren't readable comics have no pages`() {
        for (bytes in listOf("not a comic at all".toByteArray(), TestArchives.rar5Signature(), cbz("readme.txt", "ComicInfo.xml"))) {
            val result = inspect(bytes)
            assertEquals(0, result.pageCount)
            assertNull(result.cover)
            assertEquals(sha256Id(bytes), result.id)
        }
    }

    @Test
    fun `comic files and titles`() {
        assertTrue(ComicPages.isComicFile("Saga 01.cbz"))
        assertTrue(ComicPages.isComicFile("SHOUT.CBZ"))
        assertTrue(ComicPages.isComicFile("Saga 01.cbr"))
        assertTrue(ComicPages.isComicFile("Saga 02.CBR"))
        assertTrue(ComicPages.isComicFile("Saga 01.cb7"))
        assertTrue(ComicPages.isComicFile("Saga 01.pdf"))
        assertTrue(ComicPages.isComicFile("Saga 01.epub"))
        assertFalse(ComicPages.isComicFile("Saga 01.mobi"))
        assertFalse(ComicPages.isComicFile("._Saga 01.cbz"))
        assertFalse(ComicPages.isComicFile("cbz"))
        assertEquals("Saga 01", ComicPages.titleFromFileName("Saga 01.cbz"))
        assertEquals("v1.2 special", ComicPages.titleFromFileName("v1.2 special.cbr"))
    }
}
