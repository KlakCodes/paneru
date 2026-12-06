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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32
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

    /**
     * A CBZ with its pages stored uncompressed and their sizes written after the data (a "data descriptor"),
     * as some comic tools make them. ZipOutputStream can't write this, so it's built byte by byte.
     * Streaming readers can't follow it; on Android they silently stop after an empty first page.
     */
    private fun storedWithDescriptors(vararg names: String): ByteArray {
        val out = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        fun le(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()
        for (name in names) {
            val data = name.toByteArray()
            val crc = CRC32().apply { update(data) }.value.toInt()
            val offset = out.size()
            val nameBytes = name.toByteArray()
            out.write(le(30) {
                putInt(0x04034b50); putShort(20); putShort(0x0008); putShort(0) // stored, sizes follow the data
                putShort(0); putShort(0x21); putInt(0); putInt(0); putInt(0)
                putShort(nameBytes.size.toShort()); putShort(0)
            })
            out.write(nameBytes)
            out.write(data)
            out.write(le(16) { putInt(0x08074b50); putInt(crc); putInt(data.size); putInt(data.size) })
            central.write(le(46) {
                putInt(0x02014b50); putShort(20); putShort(20); putShort(0x0008); putShort(0)
                putShort(0); putShort(0x21); putInt(crc); putInt(data.size); putInt(data.size)
                putShort(nameBytes.size.toShort()); putShort(0); putShort(0); putShort(0); putShort(0)
                putInt(0); putInt(offset)
            })
            central.write(nameBytes)
        }
        val centralOffset = out.size()
        out.write(central.toByteArray())
        out.write(le(22) {
            putInt(0x06054b50); putShort(0); putShort(0)
            putShort(names.size.toShort()); putShort(names.size.toShort())
            putInt(central.size()); putInt(centralOffset); putShort(0)
        })
        return out.toByteArray()
    }

    private fun sha256Id(bytes: ByteArray) = ComicPages.idFromSha256(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun inspect(bytes: ByteArray) = ComicInspector.inspect(bytes.inputStream(), temp.root.resolve("scratch.cbz"))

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
    fun `id is the hash of the whole file, as when a comic is opened`() {
        val bytes = cbz("a.jpg", "b.jpg")
        assertEquals(sha256Id(bytes), inspect(bytes).id)
        val stored = storedWithDescriptors("a.jpg", "b.jpg")
        assertEquals(sha256Id(stored), inspect(stored).id)
    }

    @Test
    fun `the temporary copy is deleted`() {
        val scratch = temp.root.resolve("scratch.cbz")
        ComicInspector.inspect(cbz("a.jpg").inputStream(), scratch)
        assertFalse(scratch.exists())
    }

    @Test
    fun `reading a real file gives the same answer`() {
        val bytes = cbz("ch1/p03.webp", "ch1/p01.webp", "ch1/p02.webp")
        val file = temp.newFile("comic.cbz").apply { writeBytes(bytes) }
        val copied = inspect(bytes)
        val direct = ComicInspector.inspectFile(file)
        assertEquals(copied.id, direct.id)
        assertEquals(3, direct.pageCount)
        assertEquals("ch1/p01.webp", direct.coverName)
        assertArrayEquals(copied.cover, direct.cover)
    }

    @Test
    fun `a file that isn't a zip has no pages`() {
        val bytes = "Rar!\u001a\u0007\u0000 not really a zip".toByteArray()
        val result = inspect(bytes)
        assertEquals(0, result.pageCount)
        assertNull(result.cover)
        assertEquals(sha256Id(bytes), result.id)
    }

    @Test
    fun `a zip without images has no pages`() {
        val result = inspect(cbz("readme.txt", "ComicInfo.xml"))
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
