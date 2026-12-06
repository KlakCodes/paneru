package com.klakcodes.paneru.comic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EpubPagesTest {

    private val container = """
        <?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
        </container>
    """.trimIndent()

    /** An OPF with the given manifest items and spine (lists of ids). */
    private fun opf(items: String, spine: List<String>) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
          <manifest>
            $items
            <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
          </manifest>
          <spine>${spine.joinToString("") { "<itemref idref=\"$it\"/>" }}</spine>
        </package>
    """.trimIndent()

    private fun page(src: String) =
        "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>p</title></head><body>&nbsp;<img alt=\"\" src=\"$src\"/></body></html>"

    private fun pages(files: Map<String, String>): List<String> = EpubPages.pages(files.keys) { files.getValue(it) }

    private fun assertRefused(files: Map<String, String>, messagePart: String) {
        try {
            pages(files)
            fail("expected a ComicFormatException")
        } catch (e: ComicFormatException) {
            assertTrue("message: ${e.message}", e.message!!.contains(messagePart))
        }
    }

    @Test
    fun `pages follow the spine, not the file names`() {
        val files = mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                """
                <item id="a" href="Text/z.xhtml" media-type="application/xhtml+xml"/>
                <item id="b" href="Text/a.xhtml" media-type="application/xhtml+xml"/>
                """,
                spine = listOf("a", "b"),
            ),
            "OEBPS/Text/z.xhtml" to page("../Images/cover.jpg"),
            "OEBPS/Text/a.xhtml" to page("../Images/002.jpg"),
            "OEBPS/Images/cover.jpg" to "",
            "OEBPS/Images/002.jpg" to "",
            "OEBPS/nav.xhtml" to "<nav>contents</nav>",
        )
        assertEquals(listOf("OEBPS/Images/cover.jpg", "OEBPS/Images/002.jpg"), pages(files))
    }

    @Test
    fun `svg pages, encoded names, prefixes and single quotes`() {
        val svgPage = """
            <html><body><svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 800 1200">
            <image width="800" height="1200" xlink:href='../Images/Page%2001.jpg'/></svg></body></html>
        """.trimIndent()
        val files = mapOf(
            "META-INF/container.xml" to container.replace("rootfile ", "ns:rootfile "),
            "OEBPS/content.opf" to opf(
                """
                <opf:item media-type='application/xhtml+xml' href='Text/p1.xhtml' id='p1'/>
                <opf:item href="Text/p2.xhtml#top" id="p2" media-type="application/xhtml+xml"/>
                """,
                spine = listOf("p1", "p2"),
            ).replace("<itemref", "<opf:itemref"),
            "OEBPS/Text/p1.xhtml" to svgPage,
            "OEBPS/Text/p2.xhtml" to page("./../Images/./Page 02.png"),
            "OEBPS/Images/Page 01.jpg" to "",
            "OEBPS/Images/Page 02.png" to "",
        )
        assertEquals(listOf("OEBPS/Images/Page 01.jpg", "OEBPS/Images/Page 02.png"), pages(files))
    }

    @Test
    fun `an image can be a spine item itself`() {
        val files = mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                """<item id="i1" href="img/1.jpg" media-type="image/jpeg"/><item id="i2" href="img/2.jpg" media-type="image/jpeg"/>""",
                spine = listOf("i1", "i2"),
            ),
            "OEBPS/img/1.jpg" to "",
            "OEBPS/img/2.jpg" to "",
        )
        assertEquals(listOf("OEBPS/img/1.jpg", "OEBPS/img/2.jpg"), pages(files))
    }

    @Test
    fun `an image repeated on the next page is shown once, and missing images are skipped`() {
        val files = mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                (1..3).joinToString("") { """<item id="p$it" href="p$it.xhtml" media-type="application/xhtml+xml"/>""" },
                spine = listOf("p1", "p2", "p3"),
            ),
            "OEBPS/p1.xhtml" to page("cover.jpg"),
            "OEBPS/p2.xhtml" to page("cover.jpg") + page("missing.jpg"),
            "OEBPS/p3.xhtml" to page("1.jpg"),
            "OEBPS/cover.jpg" to "",
            "OEBPS/1.jpg" to "",
        )
        assertEquals(listOf("OEBPS/cover.jpg", "OEBPS/1.jpg"), pages(files))
    }

    @Test
    fun `a comic with a text credits page is still a comic`() {
        val files = mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                (1..4).joinToString("") { """<item id="p$it" href="p$it.xhtml" media-type="application/xhtml+xml"/>""" },
                spine = listOf("p1", "p2", "p3", "p4"),
            ),
            "OEBPS/p1.xhtml" to page("1.jpg"),
            "OEBPS/p2.xhtml" to page("2.jpg"),
            "OEBPS/p3.xhtml" to page("3.jpg"),
            "OEBPS/p4.xhtml" to "<html><body><p>Credits</p></body></html>",
            "OEBPS/1.jpg" to "", "OEBPS/2.jpg" to "", "OEBPS/3.jpg" to "",
        )
        assertEquals(3, pages(files).size)
    }

    @Test
    fun `a novel is refused`() {
        val chapters = (1..6).associate { "OEBPS/ch$it.xhtml" to "<html><body><p>Chapter $it…</p></body></html>" }
        val files = mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf(
                (1..6).joinToString("") { """<item id="c$it" href="ch$it.xhtml" media-type="application/xhtml+xml"/>""" },
                spine = (1..6).map { "c$it" },
            ),
            // One illustration isn't enough to make it a comic.
            "OEBPS/ch1.xhtml" to page("map.jpg"),
            "OEBPS/map.jpg" to "",
        ) + chapters.filterKeys { it != "OEBPS/ch1.xhtml" }
        assertRefused(files, "text book")
    }

    @Test
    fun `drm-protected pages are refused, obfuscated fonts are fine`() {
        val base = mapOf(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to opf("""<item id="p1" href="p1.xhtml" media-type="application/xhtml+xml"/>""", listOf("p1")),
            "OEBPS/p1.xhtml" to page("1.jpg"),
            "OEBPS/1.jpg" to "",
        )
        fun encryption(uri: String) = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData><enc:CipherData><enc:CipherReference URI="$uri"/></enc:CipherData></enc:EncryptedData>
            </encryption>
        """.trimIndent()
        assertRefused(base + ("META-INF/encryption.xml" to encryption("OEBPS/1.jpg")), "DRM")
        assertEquals(1, pages(base + ("META-INF/encryption.xml" to encryption("OEBPS/fonts/a.otf"))).size)
    }

    @Test
    fun `a broken epub says so`() {
        assertRefused(mapOf("META-INF/container.xml" to container), "damaged")
        assertRefused(mapOf("META-INF/container.xml" to "<container/>", "OEBPS/content.opf" to ""), "damaged")
        assertRefused(mapOf("META-INF/container.xml" to container, "OEBPS/content.opf" to opf("", emptyList())), "no pages")
    }

    @Test
    fun `paths resolve like links`() {
        assertEquals("OEBPS/Images/a.jpg", EpubPages.resolve("OEBPS/Text", "../Images/a.jpg"))
        assertEquals("OEBPS/Text/a b.jpg", EpubPages.resolve("OEBPS/Text", "a%20b.jpg#frag"))
        assertEquals("a.jpg", EpubPages.resolve("OEBPS", "../../a.jpg"))
        assertEquals("Images/a.jpg", EpubPages.resolve("OEBPS/Text", "/Images/a.jpg"))
        assertEquals("c++.jpg", EpubPages.resolve("", "c++.jpg"))
    }
}
