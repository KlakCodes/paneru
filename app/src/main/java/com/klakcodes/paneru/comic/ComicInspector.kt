package com.klakcodes.paneru.comic

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Reads a CBZ once to learn what the library needs: its id, how many pages it has, and the first page's
 * image (for the cover). Pure Kotlin (java.util.zip), so it runs in plain JVM unit tests.
 *
 * It reads the archive with [ZipFile], through the zip's own index, exactly as the reader does. Streaming
 * with ZipInputStream is not used: many CBZs store pages uncompressed with the sizes after the data, which
 * a stream can't follow, and on Android it fails silently (an empty first page and nothing after it).
 */
object ComicInspector {

    /** [cover] is the raw image file of the first page, or null when there are no pages (not a comic). */
    class Inspection(val id: String, val pageCount: Int, val coverName: String?, val cover: ByteArray?)

    /**
     * Copies [input] to [scratch] (hashing it on the way) and inspects the copy. [scratch] is overwritten,
     * and deleted afterwards. Use it for comics that aren't real files, like content Uris.
     */
    fun inspect(input: InputStream, scratch: File): Inspection {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            scratch.outputStream().use { out -> copyHashing(input, digest) { buffer, n -> out.write(buffer, 0, n) } }
            return readPages(scratch, ComicPages.idFromSha256(digest.digest()))
        } finally {
            scratch.delete()
        }
    }

    /** Inspects a comic that's already a real file. */
    fun inspectFile(file: File): Inspection {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { copyHashing(it, digest) { _, _ -> } }
        return readPages(file, ComicPages.idFromSha256(digest.digest()))
    }

    private fun readPages(file: File, id: String): Inspection {
        val zip = try {
            ZipFile(file)
        } catch (e: Exception) {
            return Inspection(id, 0, null, null) // not a zip at all (a RAR named .cbz, say)
        }
        return zip.use {
            val pages = zip.entries().asSequence().filter { !it.isDirectory && ComicPages.isPageImage(it.name) }.toList()
            val first = pages.minWithOrNull(compareBy(NaturalOrder) { it.name })
            Inspection(id, pages.size, first?.name, first?.let { e -> zip.getInputStream(e).use { s -> s.readBytes() } })
        }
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
