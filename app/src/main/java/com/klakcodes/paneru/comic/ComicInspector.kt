package com.klakcodes.paneru.comic

import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Reads a CBZ once to learn what the library needs: its id, how many pages it has, and the first page's
 * image (for the cover). Pure Kotlin (java.util.zip), so it runs in plain JVM unit tests.
 */
object ComicInspector {

    /** [cover] is the raw image file of the first page, or null when there are no pages (not a comic). */
    class Inspection(val id: String, val pageCount: Int, val coverName: String?, val cover: ByteArray?)

    /**
     * Streams the whole of [input] (a CBZ) in one pass, without needing a real file. Some zips can't be read
     * as a stream (stored entries with data descriptors): then this throws a ZipException, and the caller can
     * copy the file and use [inspectFile] instead.
     */
    fun inspect(input: InputStream): Inspection {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestInputStream(input, digest)
        var pages = 0
        var coverName: String? = null
        var cover: ByteArray? = null
        val zip = ZipInputStream(hashed)
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.isDirectory || !ComicPages.isPageImage(entry.name)) continue
            pages++
            // Keep only the first page in reading order, so memory holds one image at most.
            val best = coverName
            if (best == null || NaturalOrder.compare(entry.name, best) < 0) {
                coverName = entry.name
                cover = zip.readBytes()
            }
        }
        // The zip reader stops before the archive's index: read the rest, so the id covers the whole file.
        val buffer = ByteArray(64 * 1024)
        while (hashed.read(buffer) != -1) Unit
        return Inspection(ComicPages.idFromSha256(digest.digest()), pages, coverName, cover)
    }

    /** Same as [inspect], for a comic that's already a real file. Works for any zip. */
    fun inspectFile(file: File): Inspection {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                digest.update(buffer, 0, n)
            }
        }
        val id = ComicPages.idFromSha256(digest.digest())
        return ZipFile(file).use { zip ->
            val pages = zip.entries().asSequence().filter { !it.isDirectory && ComicPages.isPageImage(it.name) }.toList()
            val first = pages.minWithOrNull(compareBy(NaturalOrder) { it.name })
            Inspection(id, pages.size, first?.name, first?.let { e -> zip.getInputStream(e).use { it.readBytes() } })
        }
    }
}
