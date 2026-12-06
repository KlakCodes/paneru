package com.klakcodes.paneru.comic

import com.klakcodes.paneru.comic.TestArchives.cb7
import com.klakcodes.paneru.comic.TestArchives.cbz
import com.klakcodes.paneru.comic.TestArchives.rar4
import com.klakcodes.paneru.comic.TestArchives.storedWithDescriptors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Reading comics in place: every format straight from a source with no file behind it, and when to copy. */
class ComicSourcesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val workDir get() = temp.root.resolve("work")

    // --- Can a descriptor be read in place? ---

    private fun readsFrom(bytes: ByteArray): (ByteBuffer, Long) -> Int = { dst, at -> BytesSource(bytes).read(dst, at) }

    @Test
    fun `a normal file is read in place`() {
        val bytes = ByteArray(1000) { it.toByte() }
        assertTrue(ComicSources.canReadInPlace({ 1000L }, readsFrom(bytes), expectedSize = 1000))
        assertTrue(ComicSources.canReadInPlace({ 1000L }, readsFrom(bytes), expectedSize = null))
        assertTrue(ComicSources.canReadInPlace({ 1000L }, readsFrom(bytes), expectedSize = -1)) // size unknown
    }

    @Test
    fun `a pipe is copied`() {
        // Pipes report no size, and positional reads fail ("Illegal seek").
        assertFalse(ComicSources.canReadInPlace({ 0L }, readsFrom(ByteArray(10)), expectedSize = 1000))
        assertFalse(ComicSources.canReadInPlace({ throw IOException("not a file") }, readsFrom(ByteArray(10)), null))
        assertFalse(ComicSources.canReadInPlace({ 1000L }, { _, _ -> throw IOException("Illegal seek") }, 1000))
        assertFalse(ComicSources.canReadInPlace({ 1000L }, { _, _ -> throw UnsupportedOperationException() }, 1000))
    }

    @Test
    fun `a descriptor that isn't the whole document is copied`() {
        val bytes = ByteArray(1000)
        // The provider says the document is bigger than what the descriptor holds (a part-downloaded file).
        assertFalse(ComicSources.canReadInPlace({ 1000L }, readsFrom(bytes), expectedSize = 5000))
        // It claims a size but can't read its last byte.
        assertFalse(ComicSources.canReadInPlace({ 2000L }, readsFrom(bytes), expectedSize = null))
    }

    // --- Sources and channels ---

    @Test
    fun `channels over one source keep their own positions`() {
        val source = BytesSource("abcdefghij".toByteArray())
        val a = source.openChannel()
        val b = source.openChannel()
        val buffer = ByteBuffer.allocate(3)
        a.position(5)
        a.read(buffer)
        assertEquals("fgh", String(buffer.array()))
        buffer.clear()
        b.read(buffer)
        assertEquals("abc", String(buffer.array()))
        assertEquals(8, a.position())
        assertEquals(3, b.position())
        a.close()
        assertEquals(0, source.closeCount) // closing a channel leaves the source open
        assertEquals(-1, b.position(100).read(ByteBuffer.allocate(1)))
    }

    @Test
    fun `the hash is the comic id, the same as for the file`() {
        val bytes = ByteArray(600_000) { (it * 7).toByte() } // more than one read buffer
        val expected = ComicPages.idFromSha256(MessageDigest.getInstance("SHA-256").digest(bytes))
        assertEquals(expected, ComicSources.hash(BytesSource(bytes)))
        val file = temp.newFile("comic.cbz").apply { writeBytes(bytes) }
        FileChannelSource.of(file).use { assertEquals(expected, ComicSources.hash(it)) }
    }

    @Test
    fun `a temporary copy is deleted when it's closed, and a real file isn't`() {
        val copy = temp.newFile("copy.tmp").apply { writeBytes(cbz("a.jpg")) }
        val source = FileChannelSource.of(copy, deleteOnClose = true)
        assertSame(copy, source.file)
        PageArchives.open(source, workDir).use { assertEquals(listOf("a.jpg"), it.pageNames) }
        assertFalse(copy.exists())
        source.close() // twice is fine

        val real = temp.newFile("real.cbz").apply { writeBytes(cbz("a.jpg")) }
        PageArchives.open(real, workDir).close()
        assertTrue(real.exists())
    }

    // --- Every format, read in place with no file behind it ---

    private fun openInPlace(bytes: ByteArray, pdf: PdfOpener? = null): Pair<PageArchive, BytesSource> {
        val source = BytesSource(bytes)
        return PageArchives.open(source, workDir, pdf) to source
    }

    @Test
    fun `cbz`() {
        val (archive, source) = openInPlace(cbz("p2.jpg", "p1.jpg", "ComicInfo.xml"))
        archive.use {
            assertEquals(listOf("p1.jpg", "p2.jpg"), it.pageNames)
            assertArrayEquals("p2.jpg".toByteArray(), it.readPage(1))
            assertArrayEquals("p1.jpg".toByteArray(), it.readPage(0))
        }
        assertEquals(1, source.closeCount)
    }

    @Test
    fun `cbz with sizes after the data`() {
        val (archive, _) = openInPlace(storedWithDescriptors("a.jpg", "b.jpg"))
        archive.use {
            assertEquals(listOf("a.jpg", "b.jpg"), it.pageNames)
            assertArrayEquals("b.jpg".toByteArray(), it.readPage(1))
        }
    }

    @Test
    fun `epub`() {
        val (archive, _) = openInPlace(TestArchives.epub(listOf("z.jpg" to "Z".toByteArray(), "a.jpg" to "A".toByteArray())))
        archive.use {
            assertEquals(listOf("OEBPS/Images/z.jpg", "OEBPS/Images/a.jpg"), it.pageNames)
            assertArrayEquals("A".toByteArray(), it.readPage(1))
        }
    }

    @Test
    fun `cbr`() {
        val (archive, source) = openInPlace(rar4("p2.jpg", "p1.jpg"))
        archive.use {
            assertEquals(listOf("p1.jpg", "p2.jpg"), it.pageNames)
            assertArrayEquals("p2.jpg".toByteArray(), it.readPage(1))
            assertArrayEquals("p1.jpg".toByteArray(), it.readPage(0))
        }
        assertEquals(1, source.closeCount)
    }

    @Test
    fun `solid cbr read backwards`() {
        val names = (1..6).map { "p$it.jpg" }
        val (archive, _) = openInPlace(rar4(*names.toTypedArray(), solid = true))
        archive.use {
            for (i in names.indices.reversed()) assertArrayEquals(names[i].toByteArray(), it.readPage(i))
        }
        assertFalse(workDir.exists())
    }

    @Test
    fun `cb7 read backwards`() {
        val names = (1..6).map { "p$it.jpg" }
        val (archive, source) = openInPlace(cb7(*names.toTypedArray()))
        archive.use {
            for (i in names.indices.reversed()) assertArrayEquals(names[i].toByteArray(), it.readPage(i))
        }
        assertFalse(workDir.exists())
        assertEquals(1, source.closeCount)
    }

    @Test
    fun `password-protected cb7 is refused, and the source closed`() {
        val source = BytesSource(cb7("a.jpg", password = "secret"))
        try {
            PageArchives.open(source, workDir).close()
            fail("expected a ComicFormatException")
        } catch (e: ComicFormatException) {
            assertTrue(e.message!!.contains("password"))
        }
        assertTrue(source.closeCount >= 1)
    }

    @Test
    fun `pdf goes to the opener with the source itself`() {
        var given: ComicSource? = null
        val fake = object : PageArchive {
            override val pageNames = listOf("page 1")
            override fun readPage(index: Int) = ByteArray(0)
            override fun close() = Unit
        }
        val (archive, source) = openInPlace("%PDF-1.7\n".toByteArray()) { given = it; fake }
        archive.close()
        assertSame(source, given)
    }

    @Test
    fun `anything else is refused, and the source closed`() {
        val source = BytesSource("not a comic".toByteArray())
        try {
            PageArchives.open(source, workDir).close()
            fail("expected a ComicFormatException")
        } catch (e: ComicFormatException) {
            // expected
        }
        assertTrue(source.closeCount >= 1)
    }
}
