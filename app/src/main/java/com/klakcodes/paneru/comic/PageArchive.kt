package com.klakcodes.paneru.comic

import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarEncryptedException
import com.github.junrar.exception.UnsupportedRarV5Exception
import com.github.junrar.io.SeekableReadOnlyByteChannel
import com.github.junrar.rarfile.FileHeader
import com.github.junrar.volume.Volume
import com.github.junrar.volume.VolumeManager
import org.apache.commons.compress.MemoryLimitException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

class ComicFormatException(message: String) : Exception(message)

/**
 * The pages of a comic: their names in reading order, and each page's image file. Pure Kotlin, so it runs
 * in plain JVM unit tests; decoding images is up to the caller. Closing it closes its [ComicSource].
 */
interface PageArchive : Closeable {
    /** Page names in reading order, with `/` as the folder separator. */
    val pageNames: List<String>

    /**
     * The image file of page [index]: the page's own file for archives, or a rendered JPEG for PDFs (whose
     * pages aren't images; the reader renders those directly at screen size instead).
     */
    fun readPage(index: Int): ByteArray
}

/**
 * Opens a PDF. PDF pages have to be drawn, which only Android can do (PdfRenderer), so this pure layer is
 * handed an opener by the Android side; without one, PDFs are refused with a message. The archive it returns
 * owns the source.
 */
typealias PdfOpener = (ComicSource) -> PageArchive

object PageArchives {

    /**
     * Opens a comic, read in place from [source], by what's inside it rather than its name (plenty of .cbr
     * files are really zips). [workDir] is where RAR and 7z pages may be unpacked; it's created if needed and
     * deleted on close. [pdf] opens PDFs (see [PdfOpener]).
     *
     * The archive takes over [source] and closes it when it's closed; if opening fails, [source] is closed here.
     *
     * @throws ComicFormatException for anything that isn't a readable comic, with a message for the reader.
     */
    fun open(source: ComicSource, workDir: File, pdf: PdfOpener? = null): PageArchive {
        val archive = try {
            when (Format.of(source)) {
                Format.Rar4 -> RarPageArchive.open(source, workDir)
                Format.Rar5 -> throw ComicFormatException(
                    "This CBR is a RAR 5 archive, which Paneru can't read yet. Re-saving it as CBZ (or as an older RAR) works.",
                )
                Format.SevenZip -> SevenZipPageArchive.open(source, workDir)
                Format.Pdf -> pdf?.invoke(source) ?: throw ComicFormatException("PDFs can't be opened here.")
                Format.Zip, Format.Unknown -> ZipPageArchive.open(source)
            }
        } catch (e: Exception) {
            source.close()
            throw e
        }
        if (archive.pageNames.isEmpty()) {
            archive.close()
            throw ComicFormatException("There are no page images in this file.")
        }
        return archive
    }

    /** Opens a comic file in place (see the other [open]). */
    fun open(file: File, workDir: File, pdf: PdfOpener? = null): PageArchive = open(FileChannelSource.of(file), workDir, pdf)

    /** Puts pages in reading order: [NaturalOrder] on their names, junk skipped. */
    internal fun <T> pagesInOrder(entries: List<T>, name: (T) -> String): List<T> =
        entries.filter { ComicPages.isPageImage(name(it)) }.sortedWith(compareBy(NaturalOrder, name))

    internal enum class Format {
        Zip, Rar4, Rar5, SevenZip, Pdf, Unknown;

        companion object {
            private val RAR4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
            private val RAR5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

            /** Tells formats apart by their first bytes. */
            fun of(source: ComicSource): Format {
                val head = ComicSources.head(source, 8)
                fun startsWith(magic: ByteArray) = head.size >= magic.size && magic.indices.all { head[it] == magic[it] }
                val text = String(head, Charsets.ISO_8859_1)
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

/**
 * A CBZ or EPUB: pages read straight out of the zip, in any order, through the zip's central directory
 * (Commons Compress). Its index is read once, so pages written with sizes after the data are fine.
 */
internal class ZipPageArchive private constructor(
    private val zip: ZipFile,
    private val source: ComicSource,
    private val pages: List<ZipArchiveEntry>,
) : PageArchive {

    override val pageNames: List<String> = pages.map { it.name }

    @Synchronized
    override fun readPage(index: Int): ByteArray = try {
        zip.getInputStream(pages[index]).use { it.readBytes() }
    } catch (e: java.io.IOException) {
        throw ComicFormatException("Page ${index + 1} couldn't be read: this comic may be damaged.")
    }

    override fun close() {
        try {
            zip.close()
        } finally {
            source.close()
        }
    }

    companion object {
        fun open(source: ComicSource): ZipPageArchive {
            val zip = try {
                ZipFile.builder().setSeekableByteChannel(source.openChannel()).get()
            } catch (e: Exception) {
                throw ComicFormatException("This doesn't look like a comic (CBZ, CBR, CB7, PDF or EPUB).")
            }
            val entries = zip.entries.asSequence().filter { !it.isDirectory }.toList()
            val names = entries.mapTo(HashSet()) { it.name }
            if (!EpubPages.isEpub(names)) return ZipPageArchive(zip, source, PageArchives.pagesInOrder(entries) { it.name })

            // An EPUB: its own reading order, not the file names'.
            val pages = try {
                EpubPages.pages(names) { name -> zip.getInputStream(zip.getEntry(name)).use { it.readBytes().toString(Charsets.UTF_8) } }
            } catch (e: Exception) {
                zip.close()
                throw if (e is ComicFormatException) e else ComicFormatException("This EPUB couldn't be read. It may be damaged.")
            }
            val byName = entries.associateBy { it.name }
            return ZipPageArchive(zip, source, pages.map { byName.getValue(it) })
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
    private val source: ComicSource,
    private val workDir: File,
    private val pages: List<FileHeader>,
) : PageArchive {

    override val pageNames: List<String> = pages.map { nameOf(it) }

    /** Every file in archive order; solid archives are unpacked through it, in that order. */
    private val allFiles = rar.fileHeaders.filter { !it.isDirectory }
    private val archiveIndex = pages.map { page -> allFiles.indexOfFirst { it === page } }

    private val unpacker: InOrderUnpacker? = if (rar.mainHeader.isSolid) {
        val pageSet = pages.toHashSet()
        InOrderUnpacker(workDir, allFiles.size, isPage = { allFiles[it] in pageSet }) { i, out ->
            rar.extractFile(allFiles[i], out ?: NullOutput) // non-pages still have to be unpacked to keep in step
        }
    } else {
        null
    }

    @Synchronized
    override fun readPage(index: Int): ByteArray = try {
        unpacker?.read(archiveIndex[index]) ?: extract(pages[index])
    } catch (e: RarException) {
        throw ComicFormatException("Page ${index + 1} couldn't be unpacked: this CBR may be damaged.")
    } catch (e: java.io.IOException) {
        throw ComicFormatException("Page ${index + 1} couldn't be unpacked: this CBR may be damaged.")
    }

    private fun extract(header: FileHeader): ByteArray {
        val size = header.fullUnpackSize.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val out = java.io.ByteArrayOutputStream(size)
        rar.extractFile(header, out)
        return out.toByteArray()
    }

    override fun close() {
        try {
            rar.close()
        } finally {
            source.close()
            workDir.deleteRecursively()
        }
    }

    /** The whole archive as junrar's one volume (multi-part RARs aren't supported), read through [source]. */
    private class SourceVolumes(private val source: ComicSource) : VolumeManager {
        override fun nextVolume(archive: Archive, last: Volume?): Volume? = if (last != null) null else object : Volume {
            override fun getChannel(): SeekableReadOnlyByteChannel = JunrarChannel(source.openChannel())
            override fun getLength(): Long = source.size()
            override fun getArchive(): Archive = archive
        }
    }

    /** junrar's channel interface over a [SeekableByteChannel]. */
    private class JunrarChannel(private val channel: SeekableByteChannel) : SeekableReadOnlyByteChannel {
        private val one = ByteBuffer.allocate(1)

        override fun getPosition(): Long = channel.position()

        override fun setPosition(pos: Long) {
            channel.position(pos)
        }

        override fun read(): Int {
            one.clear()
            return if (channel.read(one) <= 0) -1 else one.get(0).toInt() and 0xFF
        }

        override fun read(buffer: ByteArray, off: Int, count: Int): Int {
            if (count == 0) return 0
            val n = channel.read(ByteBuffer.wrap(buffer, off, count))
            return if (n <= 0) -1 else n
        }

        override fun readFully(buffer: ByteArray, count: Int): Int {
            ComicSources.readFully(channel, buffer, 0, count)
            return count
        }

        override fun close() = channel.close()
    }

    companion object {
        /** RAR names made on Windows use backslashes. */
        private fun nameOf(header: FileHeader) = header.fileName.replace('\\', '/')

        fun open(source: ComicSource, workDir: File): RarPageArchive {
            val rar = try {
                Archive(SourceVolumes(source), null, null)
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
            return RarPageArchive(rar, source, workDir, PageArchives.pagesInOrder(files, ::nameOf))
        }
    }
}

/**
 * Unpacks a solid archive's files strictly in archive order (the only order they can be unpacked in), keeping
 * each page in [workDir] so it's only ever unpacked once. Reading page 40 first unpacks pages 1 to 40; reading
 * page 3 after that is then just a file read.
 *
 * @param count how many files the archive has.
 * @param isPage whether the file at an archive position is a page (other files are unpacked and thrown away).
 * @param unpackNext unpacks the file at the given position, which is always the next one, into the stream,
 *   or nowhere when the stream is null.
 */
internal class InOrderUnpacker(
    private val workDir: File,
    private val count: Int,
    private val isPage: (Int) -> Boolean,
    private val unpackNext: (index: Int, out: OutputStream?) -> Unit,
) {
    private var next = 0
    private val unpacked = HashMap<Int, File>()

    /** The bytes of the file at archive position [index], which must be a page. */
    fun read(index: Int): ByteArray {
        unpacked[index]?.let { return it.readBytes() }
        require(index >= next) { "File $index was skipped" }
        workDir.mkdirs()
        while (next < count) {
            val i = next++
            if (isPage(i)) {
                val file = File(workDir, "file$i")
                file.outputStream().use { unpackNext(i, it) }
                unpacked[i] = file
                if (i == index) return file.readBytes()
            } else {
                unpackNext(i, null)
            }
        }
        throw java.io.IOException("The archive ended before file $index")
    }
}

/** Swallows whatever is written to it. */
internal object NullOutput : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}

/**
 * A CB7 (7-Zip), read with Apache Commons Compress (LZMA and LZMA2 come from XZ for Java). 7z archives are
 * nearly always solid, so files are unpacked in archive order through an [InOrderUnpacker]. Commons Compress
 * isn't thread-safe, so reads are serialised.
 */
internal class SevenZipPageArchive private constructor(
    private val sevenZ: SevenZFile,
    private val source: ComicSource,
    private val workDir: File,
    entries: List<SevenZArchiveEntry>,
    private val pages: List<Int>,
) : PageArchive {

    override val pageNames: List<String> = pages.map { nameOf(entries[it]) }

    private val pageSet = pages.toHashSet()

    private val unpacker = InOrderUnpacker(workDir, entries.size, isPage = { it in pageSet }) { i, out ->
        val entry = sevenZ.nextEntry ?: throw java.io.IOException("The archive ended early")
        check(entry === entries[i] || entry.name == entries[i].name) { "7z entries out of step" }
        if (out != null && entry.hasStream()) {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = sevenZ.read(buffer)
                if (n == -1) break
                out.write(buffer, 0, n)
            }
        }
        // Moving on to the next entry skips whatever wasn't read of this one.
    }

    @Synchronized
    override fun readPage(index: Int): ByteArray = try {
        unpacker.read(pages[index])
    } catch (e: PasswordRequiredException) {
        throw ComicFormatException(PASSWORD_MESSAGE)
    } catch (e: MemoryLimitException) {
        throw ComicFormatException("This CB7 was packed with settings that need more memory than Paneru allows.")
    } catch (e: java.io.IOException) {
        if (e.message?.contains("unsupported", ignoreCase = true) == true) {
            throw ComicFormatException("This CB7 uses a kind of compression Paneru can't unpack (${e.message}).")
        }
        throw ComicFormatException("Page ${index + 1} couldn't be unpacked: this CB7 may be damaged.")
    }

    override fun close() {
        try {
            sevenZ.close()
        } finally {
            source.close()
            workDir.deleteRecursively()
        }
    }

    companion object {
        private const val MAX_MEMORY_KB = 128 * 1024
        private const val PASSWORD_MESSAGE = "This CB7 is password-protected, which Paneru can't open."

        private fun nameOf(entry: SevenZArchiveEntry) = entry.name.orEmpty().replace('\\', '/')

        // 7z's "ultra" setting needs about 64 MB to unpack. Much more than that would run the phone out of
        // memory and crash, so refuse it with a message instead.
        private fun sevenZ(source: ComicSource): SevenZFile =
            SevenZFile.builder().setSeekableByteChannel(source.openChannel()).setMaxMemoryLimitKb(MAX_MEMORY_KB).get()

        fun open(source: ComicSource, workDir: File): SevenZipPageArchive {
            val sevenZ = try {
                sevenZ(source)
            } catch (e: PasswordRequiredException) {
                throw ComicFormatException(PASSWORD_MESSAGE)
            } catch (e: Exception) {
                throw ComicFormatException("This CB7 couldn't be read. It may be damaged or split into parts.")
            }
            // Every entry, in archive order (getNextEntry walks the same list), folders included.
            val entries = sevenZ.entries.toList()
            // With only the contents encrypted, the file list still opens. Reading one byte through a second
            // handle sets up the decoder, which asks for the password at once: catch it here, not on page 1.
            try {
                sevenZ(source).use { probe ->
                    while (true) {
                        val entry = probe.nextEntry ?: break
                        if (entry.hasStream()) {
                            probe.read()
                            break
                        }
                    }
                }
            } catch (e: PasswordRequiredException) {
                sevenZ.close()
                throw ComicFormatException(PASSWORD_MESSAGE)
            } catch (e: java.io.IOException) {
                // Anything else shows up, with its own message, when the page is read.
            }
            val pages = PageArchives.pagesInOrder(entries.indices.filter { !entries[it].isDirectory && entries[it].hasStream() }) {
                nameOf(entries[it])
            }
            return SevenZipPageArchive(sevenZ, source, workDir, entries, pages)
        }
    }
}
