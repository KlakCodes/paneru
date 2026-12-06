package com.klakcodes.paneru.comic

import java.net.URLDecoder

/**
 * Works out the pages of an EPUB comic: the images it shows, in reading order. Pure Kotlin, so it runs in
 * plain JVM unit tests.
 *
 * An EPUB is a zip. `META-INF/container.xml` names the package file (the OPF), whose *spine* lists the
 * book's documents in reading order. In a comic EPUB each document is an XHTML page showing one image
 * (`<img src>`, or `<image href>` inside SVG), or sometimes the image itself. Those images, in spine order,
 * are the pages.
 *
 * The XML is read with small, tolerant patterns rather than an XML parser: XHTML pages often use entities
 * like `&nbsp;` that strict parsers reject, and Android's and the JVM's parsers differ.
 */
object EpubPages {

    /**
     * The page images (archive entry names) of the EPUB whose files are [entries], reading [read] for the
     * text of the XML files it needs.
     *
     * @throws ComicFormatException if it isn't an EPUB comic Paneru can show, with a message for the reader.
     */
    fun pages(entries: Set<String>, read: (String) -> String): List<String> {
        val container = read.orNull(entries, "META-INF/container.xml")
            ?: throw ComicFormatException("This EPUB is damaged: its table of contents is missing.")
        val opfPath = attribute(firstTag(container, "rootfile") ?: "", "full-path")?.let(::decode)
        val opf = opfPath?.let { read.orNull(entries, it) }
            ?: throw ComicFormatException("This EPUB is damaged: its table of contents is missing.")
        val opfDir = opfPath.substringBeforeLast('/', "")

        // Manifest: id -> (path in the zip, media type).
        val manifest = tags(opf, "item").mapNotNull { tag ->
            val id = attribute(tag, "id") ?: return@mapNotNull null
            val href = attribute(tag, "href") ?: return@mapNotNull null
            id to (resolve(opfDir, href) to (attribute(tag, "media-type") ?: ""))
        }.toMap()
        val spine = tags(opf, "itemref").mapNotNull { attribute(it, "idref") }.mapNotNull { manifest[it] }.toList()
        if (spine.isEmpty()) throw ComicFormatException("This EPUB has no pages listed.")

        val pages = mutableListOf<String>()
        var withoutImages = 0
        for ((path, mediaType) in spine) {
            val images = when {
                mediaType.startsWith("image/") -> listOf(path)
                else -> read.orNull(entries, path)?.let { imagesIn(it, path.substringBeforeLast('/', "")) }.orEmpty()
            }.filter { it in entries && ComicPages.isPageImage(it) }
            if (images.isEmpty()) withoutImages++
            for (image in images) if (pages.lastOrNull() != image) pages += image
        }

        // A comic shows an image on (nearly) every page; a novel is mostly text pages.
        if (pages.isEmpty() || withoutImages * 2 > spine.size) {
            throw ComicFormatException("This EPUB is a text book, not a comic. Paneru reads EPUBs made of page images.")
        }
        if (isEncrypted(read.orNull(entries, "META-INF/encryption.xml"), pages)) {
            throw ComicFormatException("This EPUB is copy-protected (DRM), so its pages can't be shown.")
        }
        return pages
    }

    /** True for a zip that's an EPUB rather than a plain CBZ. */
    fun isEpub(entries: Set<String>) = "META-INF/container.xml" in entries

    /** The images an XHTML page shows, in order, as paths in the zip. */
    internal fun imagesIn(xhtml: String, dir: String): List<String> =
        IMAGE_REF.findAll(xhtml).map { m -> resolve(dir, m.groupValues[2]) }.toList()

    /** DRM encrypts the content; font "obfuscation" lists only fonts, which doesn't matter here. */
    private fun isEncrypted(encryptionXml: String?, pages: List<String>): Boolean {
        if (encryptionXml == null) return false
        val encrypted = tags(encryptionXml, "CipherReference").mapNotNull { attribute(it, "URI") }.map(::decode).toSet()
        return pages.any { it in encrypted }
    }

    /** Resolves [href] (relative, maybe %-encoded, maybe with a #fragment) against [dir], giving a zip path. */
    internal fun resolve(dir: String, href: String): String {
        val path = decode(href.substringBefore('#').substringBefore('?'))
        val parts = ArrayDeque<String>()
        if (!path.startsWith("/")) dir.split('/').filter { it.isNotEmpty() }.forEach(parts::addLast)
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun decode(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        s
    }

    /** Every `<name ...>` tag (any namespace prefix), as its text. */
    private fun tags(xml: String, name: String): Sequence<String> =
        Regex("<(?:[\\w-]+:)?$name\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(xml).map { it.value }

    private fun firstTag(xml: String, name: String) = tags(xml, name).firstOrNull()

    /** An attribute's value from a tag's text (any namespace prefix), with the common entities undone. */
    private fun attribute(tag: String, name: String): String? =
        Regex("(?:^|\\s)(?:[\\w-]+:)?$name\\s*=\\s*([\"'])(.*?)\\1", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(tag)?.groupValues?.get(2)
            ?.replace("&amp;", "&")?.replace("&apos;", "'")?.replace("&quot;", "\"")

    /** `<img src="...">` and SVG `<image href="...">` / `<image xlink:href="...">`. */
    private val IMAGE_REF = Regex(
        "<(?:img\\b[^>]*?\\ssrc|(?:svg:)?image\\b[^>]*?\\s(?:xlink:)?href)\\s*=\\s*([\"'])(.*?)\\1",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private fun ((String) -> String).orNull(entries: Set<String>, path: String): String? =
        if (path in entries) this(path) else null
}
