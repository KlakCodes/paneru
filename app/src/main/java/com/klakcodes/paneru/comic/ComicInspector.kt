package com.klakcodes.paneru.comic

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Reads a comic once to learn what the library needs: its id, how many pages it has, and the first page's
 * image (for the cover). Pure Kotlin, so it runs in plain JVM unit tests.
 *
 * It opens the comic with [PageArchives], exactly as the reader does (for zips, through the zip's own index).
 * Streaming with ZipInputStream is not used: many CBZs store pages uncompressed with the sizes after the
 * data, which a stream can't follow, and on Android it fails silently (an empty first page and nothing after).
 */
object ComicInspector {

    /** [cover] is the raw image file of the first page, or null when there are no pages (not a comic). */
    class Inspection(val id: String, val pageCount: Int, val coverName: String?, val cover: ByteArray?)

    /**
     * Copies [input] to [scratch] (hashing it on the way) and inspects the copy. [scratch] is overwritten,
     * and deleted afterwards. Use it for comics that aren't real files, like content Uris. [pdf] opens PDFs.
     */
    fun inspect(input: InputStream, scratch: File, pdf: PdfOpener? = null): Inspection {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            scratch.outputStream().use { out -> copyHashing(input, digest) { buffer, n -> out.write(buffer, 0, n) } }
            return readPages(scratch, ComicPages.idFromSha256(digest.digest()), pdf)
        } finally {
            scratch.delete()
        }
    }

    /** Inspects a comic that's already a real file. */
    fun inspectFile(file: File, pdf: PdfOpener? = null): Inspection {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { copyHashing(it, digest) { _, _ -> } }
        return readPages(file, ComicPages.idFromSha256(digest.digest()), pdf)
    }

    private fun readPages(file: File, id: String, pdf: PdfOpener?): Inspection {
        val pages = try {
            PageArchives.open(file, File(file.path + ".pages"), pdf)
        } catch (e: ComicFormatException) {
            return Inspection(id, 0, null, null) // not a comic this app can read (yet)
        }
        return pages.use { Inspection(id, it.pageNames.size, it.pageNames.first(), it.readPage(0)) }
    }

    private inline fun copyHashing(input: InputStream, digest: MessageDigest, sink: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n == -1) break
            digest.update(buffer, 0, n)
            sink(buffer, n)
        }
    }
}
