package com.klakcodes.paneru.comic

/**
 * Rules shared by everything that reads comics: which archive entries are pages, and how comics get their
 * ids. Pure Kotlin, so it runs in plain JVM unit tests.
 */
object ComicPages {

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic", "heif")

    /** Skips macOS junk folders, hidden files and anything that isn't an image (like ComicInfo.xml). */
    fun isPageImage(path: String): Boolean {
        if (path.contains("__MACOSX/")) return false
        val name = path.substringAfterLast('/')
        if (name.startsWith(".")) return false
        return name.substringAfterLast('.', "").lowercase() in imageExtensions
    }

    /** Files the library picks up: CBZ, CBR, CB7, PDF and EPUB. (Which one a file really is gets checked from its contents.) */
    fun isComicFile(name: String): Boolean = !name.startsWith(".") && name.substringAfterLast('.', "").lowercase() in comicExtensions

    private val comicExtensions = setOf("cbz", "cbr", "cb7", "pdf", "epub")

    /** A comic's title from its file name: the name without its extension. */
    fun titleFromFileName(name: String): String = name.substringBeforeLast('.').ifBlank { name }

    /**
     * A comic's id: the first 8 bytes of the SHA-256 of the whole file, as hex. Based on the contents, so the
     * same comic gets the same id wherever it is and whatever it's called.
     */
    fun idFromSha256(digest: ByteArray): String = digest.take(8).joinToString("") { "%02x".format(it) }
}
