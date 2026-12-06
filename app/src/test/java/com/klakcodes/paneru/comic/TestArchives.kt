package com.klakcodes.paneru.comic

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds small comic archives for tests. Each entry's contents are its own name, so it's easy to check
 * which page came back.
 */
object TestArchives {

    /** A normal CBZ, as ZipOutputStream writes it. Names ending in `/` become folders. */
    fun cbz(vararg names: String): ByteArray {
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
    fun storedWithDescriptors(vararg names: String): ByteArray {
        val out = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        for (name in names) {
            val data = name.toByteArray()
            val crc = crc32(data)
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

    /**
     * A RAR 4 archive (what most CBRs are) with every file stored uncompressed. No RAR tool is needed: the
     * format is simple enough to write by hand. With [solid], it's marked as a solid archive, so readers have
     * to go through the files in order.
     */
    fun rar4(vararg names: String, solid: Boolean = false): ByteArray = rar4(names.map { it to it.toByteArray() }, solid)

    /** [rar4] with real contents for each file. */
    fun rar4(files: List<Pair<String, ByteArray>>, solid: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)) // "Rar!" marker
        // Main archive header: type 0x73, flag 0x0008 = solid.
        out.write(rarBlock(0x73, if (solid) 0x0008 else 0, le(6) { putShort(0); putInt(0) }))
        files.forEachIndexed { i, (name, data) ->
            val nameBytes = name.toByteArray()
            // File header: type 0x74. 0x8000 = has data after the header; 0x0010 = continues a solid stream.
            val flags = 0x8000 or (if (solid && i > 0) 0x0010 else 0)
            val fields = le(25 + nameBytes.size) {
                putInt(data.size) // packed size
                putInt(data.size) // unpacked size
                put(2) // host OS: Windows
                putInt(crc32(data))
                putInt(0x5A210000) // DOS date and time
                put(29) // version needed: RAR 2.9
                put(0x30) // method: store
                putShort(nameBytes.size.toShort())
                putInt(0x20) // attributes: archive
                put(nameBytes)
            }
            out.write(rarBlock(0x74, flags, fields))
            out.write(data)
        }
        out.write(rarBlock(0x7B, 0x4000, ByteArray(0))) // end of archive
        return out.toByteArray()
    }

    fun cb7(vararg names: String, password: String? = null): ByteArray = cb7(names.map { it to it.toByteArray() }, password)

    /**
     * A 7z archive (CB7), compressed with LZMA2 as 7-Zip does by default, written with Commons Compress's own
     * writer (there's no 7-Zip tool on the build machine). Names ending in `/` become folders. With
     * [password], the contents are encrypted.
     */
    fun cb7(files: List<Pair<String, ByteArray>>, password: String? = null): ByteArray {
        val file = File.createTempFile("test", ".cb7")
        try {
            val out = if (password == null) SevenZOutputFile(file) else SevenZOutputFile(file, password.toCharArray())
            out.use {
                for ((name, data) in files) {
                    val folder = name.endsWith("/")
                    val entry = SevenZArchiveEntry()
                    entry.setName(name.removeSuffix("/"))
                    entry.setDirectory(folder)
                    entry.setHasStream(!folder && data.isNotEmpty())
                    out.putArchiveEntry(entry)
                    if (entry.hasStream()) out.write(data)
                    out.closeArchiveEntry()
                }
            }
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    /**
     * A fixed-layout comic EPUB, as comic tools make them: one XHTML page per image, in the order given (which
     * needn't match the file names), plus a cover-less nav document that isn't a page.
     */
    fun epub(pages: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            put("mimetype", "application/epub+zip".toByteArray())
            put(
                "META-INF/container.xml",
                """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                  </container>""".toByteArray(),
            )
            val items = StringBuilder()
            val spine = StringBuilder()
            pages.forEachIndexed { i, (image, data) ->
                put("OEBPS/Images/$image", data)
                put(
                    "OEBPS/Text/page$i.xhtml",
                    """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>Page ${i + 1}</title></head>
                      <body><div><img src="../Images/${image.replace(" ", "%20")}" alt=""/></div></body></html>""".toByteArray(),
                )
                items.append("""<item id="page$i" href="Text/page$i.xhtml" media-type="application/xhtml+xml"/>""")
                items.append("""<item id="img$i" href="Images/$image" media-type="image/jpeg"/>""")
                spine.append("""<itemref idref="page$i"/>""")
            }
            put("OEBPS/nav.xhtml", "<html><body><nav><ol><li>Contents</li></ol></nav></body></html>".toByteArray())
            put(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                  <metadata><meta property="rendition:layout">pre-paginated</meta></metadata>
                  <manifest>$items<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/></manifest>
                  <spine>$spine</spine></package>""".toByteArray(),
            )
        }
        return out.toByteArray()
    }

    /** A JPEG for [pdf]: its bytes, its size in pixels, and whether it's greyscale. */
    class JpegPage(val bytes: ByteArray, val width: Int, val height: Int, val grey: Boolean = false)

    /**
     * A minimal PDF in which each page is one JPEG drawn over the whole page, the way scanned comics are made
     * into PDFs. The JPEG is embedded as-is (DCTDecode), and a page is as many points as the image is pixels.
     */
    fun pdf(pages: List<JpegPage>): ByteArray {
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun ascii(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: () -> Unit) {
            offsets += out.size()
            ascii("${offsets.size} 0 obj\n")
            body()
            ascii("\nendobj\n")
        }
        ascii("%PDF-1.4\n%âãÏÓ\n")
        // Objects: 1 catalog, 2 page tree, then for each page: the page, its drawing commands, its image.
        val pageIds = pages.indices.map { 3 + it * 3 }
        obj { ascii("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { ascii("<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pages.size} >>") }
        for ((i, page) in pages.withIndex()) {
            val id = pageIds[i]
            obj {
                ascii(
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${page.width} ${page.height}] " +
                        "/Resources << /XObject << /Im0 ${id + 2} 0 R >> >> /Contents ${id + 1} 0 R >>",
                )
            }
            val draw = "q ${page.width} 0 0 ${page.height} 0 0 cm /Im0 Do Q"
            obj { ascii("<< /Length ${draw.length} >>\nstream\n$draw\nendstream") }
            obj {
                ascii(
                    "<< /Type /XObject /Subtype /Image /Width ${page.width} /Height ${page.height} " +
                        "/ColorSpace /${if (page.grey) "DeviceGray" else "DeviceRGB"} /BitsPerComponent 8 " +
                        "/Filter /DCTDecode /Length ${page.bytes.size} >>\nstream\n",
                )
                out.write(page.bytes)
                ascii("\nendstream")
            }
        }
        val xref = out.size()
        ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) ascii("%010d 00000 n \n".format(offset))
        ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    /** Just the start of a RAR 5 archive: enough for its signature to be recognised. */
    fun rar5Signature(): ByteArray = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00) + ByteArray(32)

    /** A RAR 4 block: CRC (low 16 bits of the CRC-32 of everything after it), type, flags, size, then [fields]. */
    private fun rarBlock(type: Int, flags: Int, fields: ByteArray): ByteArray {
        val size = 7 + fields.size
        val body = le(5 + fields.size) { put(type.toByte()); putShort(flags.toShort()); putShort(size.toShort()); put(fields) }
        return le(2) { putShort((crc32(body) and 0xFFFF).toShort()) } + body
    }

    private fun crc32(data: ByteArray) = CRC32().apply { update(data) }.value.toInt()

    private fun le(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()
}

/**
 * A comic held in memory, with no file behind it: like a document read through its descriptor. Counts
 * how often it's closed, so tests can check archives close their source.
 */
class BytesSource(private val bytes: ByteArray) : ComicSource {
    var closeCount = 0
        private set

    override val file: java.io.File? = null

    override fun size(): Long = bytes.size.toLong()

    override fun read(dst: java.nio.ByteBuffer, position: Long): Int {
        check(closeCount == 0) { "read after close" }
        if (position >= bytes.size) return -1
        val n = minOf(dst.remaining().toLong(), bytes.size - position).toInt()
        dst.put(bytes, position.toInt(), n)
        return n
    }

    override fun close() {
        closeCount++
    }
}
