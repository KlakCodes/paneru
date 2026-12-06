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
