package com.klakcodes.paneru.comic

import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarEncryptedException
import com.github.junrar.exception.UnsupportedRarV5Exception
import com.github.junrar.rarfile.FileHeader
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ComicFormatException(message: String) : Exception(message)

/**
 * The pages of a comic archive (CBZ or CBR): their names in reading order, and each page's image file.
 * Pure Kotlin, so it runs in plain JVM unit tests; decoding images is up to the caller.
 */
interface PageArchive : Closeable {
    /** Page names in reading order, with `/` as the folder separator. */
    val pageNames: List<String>

    /** The raw image file of page [index]. */
    fun readPage(index: Int): ByteArray
}

object PageArchives {

    /**
     * Opens [file] as a comic, by what's inside it rather than its extension (plenty of .cbr files are
     * really zips). [workDir] is where RAR pages may be unpacked; it's created if needed and deleted on close.
     *
     * @throws ComicFormatException for anything that isn't a readable comic, with a message for the reader.
     */
    fun open(file: File, workDir: File): PageArchive {
        val archive = when (Format.of(file)) {
            Format.Rar4 -> RarPageArchive.open(file, workDir)
            Format.Rar5 -> throw ComicFormatException(
                "This CBR is a RAR 5 archive, which Paneru can't read yet. Re-saving it as CBZ (or as an older RAR) works.",
            )
            Format.SevenZip -> throw ComicFormatException("This is a CB7 (7-Zip) comic. Paneru reads CBZ and CBR so far.")
            Format.Pdf -> throw ComicFormatException("This is a PDF. Paneru reads CBZ and CBR so far.")
            Format.Zip, Format.Unknown -> ZipPageArchive.open(file)
        }
        if (archive.pageNames.isEmpty()) {
            archive.close()
            throw ComicFormatException("There are no page images in this file.")
        }
        return archive
    }

    /** Puts pages in reading order: [NaturalOrder] on their names, junk skipped. */
    internal fun <T> pagesInOrder(entries: List<T>, name: (T) -> String): List<T> =
        entries.filter { ComicPages.isPageImage(name(it)) }.sortedWith(compareBy(NaturalOrder, name))

    internal enum class Format {
        Zip, Rar4, Rar5, SevenZip, Pdf, Unknown;

        companion object {
            private val RAR4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
            private val RAR5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

            /** Tells formats apart by their first bytes. */
            fun of(file: File): Format {
                val head = ByteArray(8)
                val read = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
                fun startsWith(magic: ByteArray) = read >= magic.size && magic.indices.all { head[it] == magic[it] }
                val text = String(head, 0, read, Charsets.ISO_8859_1)
                return when {
                    text.startsWith("PK") -> Zip
                    startsWith(RAR5) -> Rar5
                    startsWith(RAR4) -> Rar4
                    text.startsWith("7z¼¯") -> SevenZip
                    text.startsWith("%PDF") -> Pdf
                    else -> Unknown
                }
            }
        }
    }
}

/** A CBZ: pages read straight out of the zip, in any order. */
internal class ZipPageArchive private constructor(private val zip: ZipFile, private val pages: List<ZipEntry>) : PageArchive {

    override val pageNames: List<String> = pages.map { it.name }

    override fun readPage(index: Int): ByteArray = zip.getInputStream(pages[index]).use { it.readBytes() }

    override fun close() = zip.close()

    companion object {
        fun open(file: File): ZipPageArchive {
            val zip = try {
                ZipFile(file)
            } catch (e: Exception) {
                throw ComicFormatException("This doesn't look like a comic (CBZ or CBR).")
            }
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            return ZipPageArchive(zip, PageArchives.pagesInOrder(entries) { it.name })
        }
    }
}

/**
 * A CBR (RAR 1.5 to 4.x), read with junrar.
 *
 * In a normal archive each page can be read on its own. In a *solid* archive the files are compressed as one
 * stream, so a page can only be reached by unpacking everything before it, in archive order: those pages are
 * unpacked into [workDir] as the archive is walked, so each is only unpacked once. junrar isn't thread-safe,
 * so reads are serialised.
 */
internal class RarPageArchive private constructor(
    private val rar: Archive,
    private val workDir: File,
    private val pages: List<FileHeader>,
) : PageArchive {

    override val pageNames: List<String> = pages.map { nameOf(it) }

    private val solid = rar.mainHeader.isSolid

    /** Solid archives only: every file header in archive order, and how far unpacking has got. */
    private val allFiles = rar.fileHeaders.filter { !it.isDirectory }
    private val pageSet = pages.toHashSet()
    private var unpacked = 0
    private val unpackedPages = HashMap<FileHeader, File>()

    @Synchronized
    override fun readPage(index: Int): ByteArray {
        val header = pages[index]
        try {
            if (!solid) return extract(header)
            unpackedPages[header]?.let { return it.readBytes() }
            workDir.mkdirs()
            while (unpacked < allFiles.size) {
                val next = allFiles[unpacked++]
                if (next in pageSet) {
                    val out = File(workDir, "page$unpacked")
                    out.outputStream().use { rar.extractFile(next, it) }
                    unpackedPages[next] = out
                    if (next === header) return out.readBytes()
                } else {
                    rar.extractFile(next, NullOutput) // still has to be unpacked to keep the stream in step
                }
            }
            throw ComicFormatException("Page ${index + 1} couldn't be unpacked.")
        } catch (e: RarException) {
            throw ComicFormatException("Page ${index + 1} couldn't be unpacked: this CBR may be damaged.")
        } catch (e: java.io.IOException) {
            throw ComicFormatException("Page ${index + 1} couldn't be unpacked: this CBR may be damaged.")
        }
    }

    private fun extract(header: FileHeader): ByteArray {
        val size = header.fullUnpackSize.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val out = java.io.ByteArrayOutputStream(size)
        rar.extractFile(header, out)
        return out.toByteArray()
    }

    override fun close() {
        rar.close()
        workDir.deleteRecursively()
    }

    private object NullOutput : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    companion object {
        /** RAR names made on Windows use backslashes. */
        private fun nameOf(header: FileHeader) = header.fileName.replace('\\', '/')

        fun open(file: File, workDir: File): RarPageArchive {
            val rar = try {
                Archive(file)
            } catch (e: UnsupportedRarV5Exception) {
                throw ComicFormatException("This CBR is a RAR 5 archive, which Paneru can't read yet.")
            } catch (e: UnsupportedRarEncryptedException) {
                throw ComicFormatException("This CBR is password-protected, which Paneru can't open.")
            } catch (e: Exception) {
                throw ComicFormatException("This CBR couldn't be read. It may be damaged or split into parts.")
            }
            if (rar.isEncrypted || rar.fileHeaders.any { it.isEncrypted }) {
                rar.close()
                throw ComicFormatException("This CBR is password-protected, which Paneru can't open.")
            }
            val files = rar.fileHeaders.filter { !it.isDirectory }
            if (files.isEmpty()) {
                // junrar reads a cut-off archive as an empty one, without complaining.
                rar.close()
                throw ComicFormatException("This CBR couldn't be read. It may be damaged or incomplete.")
            }
            return RarPageArchive(rar, workDir, PageArchives.pagesInOrder(files, ::nameOf))
        }
    }
}
