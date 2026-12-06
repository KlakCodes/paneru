package com.klakcodes.paneru.library

import com.klakcodes.paneru.panels.PageLayout
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.panels.ReadingOrder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The panels fixed by hand on one page, in reading order for [direction].
 * An empty or one-panel list means the page is shown whole.
 */
data class SavedLayout(val direction: ReadingDirection, val panels: List<PanelRect>) {

    /** The panels in reading order for [readingDirection]. If the comic is now read the other way, they're re-sorted. */
    fun panelsFor(readingDirection: ReadingDirection): List<PanelRect> =
        if (readingDirection == direction) panels else ReadingOrder.sort(panels, readingDirection)

    fun layoutFor(readingDirection: ReadingDirection): PageLayout {
        val ordered = panelsFor(readingDirection)
        return if (ordered.size <= 1) PageLayout.fullPage(isEdited = true) else PageLayout(ordered, isFullPage = false, isEdited = true)
    }
}

/**
 * Keeps hand-edited panel layouts, one text file per comic: `<dir>/<bookId>.txt`.
 *
 * Pure Kotlin (just java.io), so it runs in plain JVM unit tests. The format is line-based:
 *
 * ```
 * paneru-layouts 1
 * page 3 ltr
 * panel 0.05 0.04 0.48 0.5
 * panel 0.52 0.04 0.95 0.5
 * page 7 rtl
 * ```
 *
 * Pages are 0-based. A page with no `panel` lines is shown whole. A file with an unknown version is
 * ignored rather than misread.
 */
class LayoutStore(private val dir: File) {

    /** The saved layouts for a comic, by page index. Missing or unreadable files give an empty map. */
    fun load(bookId: String): Map<Int, SavedLayout> {
        val file = fileFor(bookId)
        if (!file.exists()) return emptyMap()
        return try {
            decode(file.readText())
        } catch (e: IOException) {
            emptyMap()
        }
    }

    /** Replaces everything saved for the comic with [layouts]. An empty map deletes its file. */
    fun save(bookId: String, layouts: Map<Int, SavedLayout>) {
        val file = fileFor(bookId)
        if (layouts.isEmpty()) {
            file.delete()
            return
        }
        dir.mkdirs()
        // Write to a temporary file first, so a crash mid-write never leaves a half-written file behind.
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeText(encode(layouts))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun fileFor(bookId: String): File {
        require(bookId.matches(SAFE_ID)) { "Bad comic id: $bookId" }
        return File(dir, "$bookId.txt")
    }

    companion object {
        const val VERSION = 1
        private const val HEADER = "paneru-layouts"
        private val SAFE_ID = Regex("[A-Za-z0-9_-]+")

        fun encode(layouts: Map<Int, SavedLayout>): String = buildString {
            append("$HEADER $VERSION\n")
            for ((page, layout) in layouts.toSortedMap()) {
                append("page $page ${if (layout.direction == ReadingDirection.RightToLeft) "rtl" else "ltr"}\n")
                for (p in layout.panels) append("panel ${p.left} ${p.top} ${p.right} ${p.bottom}\n")
            }
        }

        /** Reads [encode]'s format. Lines it doesn't understand are skipped, so one bad line loses as little as possible. */
        fun decode(text: String): Map<Int, SavedLayout> {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (lines.firstOrNull() != "$HEADER $VERSION") return emptyMap()

            val result = sortedMapOf<Int, SavedLayout>()
            var page: Int? = null
            var direction = ReadingDirection.LeftToRight
            var panels = mutableListOf<PanelRect>()
            fun finishPage() {
                page?.let { result[it] = SavedLayout(direction, panels) }
            }

            for (line in lines.drop(1)) {
                val parts = line.split(Regex("\\s+"))
                when (parts[0]) {
                    "page" -> {
                        finishPage()
                        val index = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it >= 0 }
                        val dir = when (parts.getOrNull(2)) {
                            "ltr" -> ReadingDirection.LeftToRight
                            "rtl" -> ReadingDirection.RightToLeft
                            else -> null
                        }
                        page = if (dir != null) index else null
                        direction = dir ?: ReadingDirection.LeftToRight
                        panels = mutableListOf()
                    }
                    "panel" -> {
                        if (page == null) continue
                        val v = parts.drop(1).mapNotNull { it.toFloatOrNull() }
                        if (v.size != 4 || v.any { !it.isFinite() }) continue
                        val r = PanelRect(v[0].coerceIn(0f, 1f), v[1].coerceIn(0f, 1f), v[2].coerceIn(0f, 1f), v[3].coerceIn(0f, 1f))
                        if (r.width > 0f && r.height > 0f) panels += r
                    }
                }
            }
            finishPage()
            return result
        }
    }
}
