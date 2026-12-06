package com.klakcodes.paneru.comic

import java.io.File

/**
 * Reads a comic once to learn what the library needs: its id, how many pages it has, and the first page's
 * image (for the cover). Pure Kotlin, so it runs in plain JVM unit tests.
 *
 * It opens the comic in place with [PageArchives], exactly as the reader does (for zips, through the zip's
 * own index). Streaming with ZipInputStream is not used: many CBZs store pages uncompressed with the sizes
 * after the data, which a stream can't follow, and on Android it fails silently (an empty first page and
 * nothing after).
 */
object ComicInspector {

    /** [cover] is the raw image file of the first page, or null when there are no pages (not a comic). */
    class Inspection(val id: String, val pageCount: Int, val coverName: String?, val cover: ByteArray?)

    /**
     * Inspects a comic read in place from [source], which this takes over and closes. The id is a hash of
     * the whole file. [workDir] is scratch space for RAR and 7z pages, deleted afterwards. [pdf] opens PDFs.
     */
    fun inspect(source: ComicSource, workDir: File, pdf: PdfOpener? = null): Inspection {
        val id = try {
            ComicSources.hash(source)
        } catch (e: Exception) {
            source.close()
            throw e
        }
        val pages = try {
            PageArchives.open(source, workDir, pdf)
        } catch (e: ComicFormatException) {
            return Inspection(id, 0, null, null) // not a comic this app can read (yet)
        }
        return pages.use { Inspection(id, it.pageNames.size, it.pageNames.first(), it.readPage(0)) }
    }

    /** Inspects a comic that's a real file. */
    fun inspectFile(file: File, pdf: PdfOpener? = null): Inspection =
        inspect(FileChannelSource.of(file), File(file.path + ".pages"), pdf)
}
