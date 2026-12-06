package com.klakcodes.paneru.comic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ComicInspectorTest {

    @get:Rule
    val temp = TemporaryFolder()

    /** A fake CBZ: each entry's contents are its own name, so the cover is easy to recognise. */
    private fun cbz(vararg names: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                if (!name.endsWith("/")) zip.write(name.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sha256Id(bytes: ByteArray) = ComicPages.idFromSha256(MessageDigest.getInstance("SHA-256").digest(bytes))

    @Test
    fun `finds the pages and the first page in natural order`() {
        val bytes = cbz("page10.jpg", "page2.jpg", "ComicInfo.xml", "__MACOSX/._page1.jpg", ".hidden.png", "extras/", "page1.png")
        val result = ComicInspector.inspect(bytes.inputStream())
        assertEquals(3, result.pageCount)
        assertEquals("page1.png", result.coverName)
        assertArrayEquals("page1.png".toByteArray(), result.cover)
    }

    @Test
    fun `id is the hash of the whole file, as when a comic is opened`() {
        val bytes = cbz("a.jpg", "b.jpg")
        assertEquals(sha256Id(bytes), ComicInspector.inspect(bytes.inputStream()).id)
    }

    @Test
    fun `reading from a file gives the same answer`() {
        val bytes = cbz("ch1/p03.webp", "ch1/p01.webp", "ch1/p02.webp")
        val file = temp.newFile("comic.cbz").apply { writeBytes(bytes) }
        val streamed = ComicInspector.inspect(bytes.inputStream())
        val fromFile = ComicInspector.inspectFile(file)
        assertEquals(streamed.id, fromFile.id)
        assertEquals(3, fromFile.pageCount)
        assertEquals("ch1/p01.webp", fromFile.coverName)
        assertArrayEquals(streamed.cover, fromFile.cover)
    }

    @Test
    fun `a file that isn't a zip has no pages`() {
        val bytes = "Rar!\u001a\u0007\u0000 not really a zip".toByteArray()
        val result = ComicInspector.inspect(bytes.inputStream())
        assertEquals(0, result.pageCount)
        assertNull(result.cover)
        assertEquals(sha256Id(bytes), result.id)
    }

    @Test
    fun `a zip without images has no pages`() {
        val result = ComicInspector.inspect(cbz("readme.txt", "ComicInfo.xml").inputStream())
        assertEquals(0, result.pageCount)
        assertNull(result.coverName)
    }

    @Test
    fun `comic files and titles`() {
        assertTrue(ComicPages.isComicFile("Saga 01.cbz"))
        assertTrue(ComicPages.isComicFile("SHOUT.CBZ"))
        assertFalse(ComicPages.isComicFile("Saga 01.cbr"))
        assertFalse(ComicPages.isComicFile("._Saga 01.cbz"))
        assertFalse(ComicPages.isComicFile("cbz"))
        assertEquals("Saga 01", ComicPages.titleFromFileName("Saga 01.cbz"))
        assertEquals("v1.2 special", ComicPages.titleFromFileName("v1.2 special.cbz"))
    }
}
