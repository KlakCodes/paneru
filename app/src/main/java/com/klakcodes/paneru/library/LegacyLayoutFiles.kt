package com.klakcodes.paneru.library

import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import java.io.File

/**
 * Reads the text files that held hand-edited layouts before they moved to Room: one file per comic at
 * `filesDir/layouts/<bookId>.txt`. Only used to import them once (see [LegacyStorage]).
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
object LegacyLayoutFiles {

    private const val HEADER = "paneru-layouts 1"
    private val SAFE_ID = Regex("[A-Za-z0-9_-]+")

    /** Every comic's layouts in [dir], by comic id. Unreadable files are skipped. */
    fun readAll(dir: File): Map<String, Map<Int, SavedLayout>> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            .orEmpty()
            .mapNotNull { f ->
                val id = f.name.removeSuffix(".txt")
                if (!id.matches(SAFE_ID)) return@mapNotNull null
                val layouts = runCatching { decode(f.readText()) }.getOrDefault(emptyMap())
                if (layouts.isEmpty()) null else id to layouts
            }
            .toMap()

    /** Writes the old format. Only tests need it now, to make files to import. */
    fun encode(layouts: Map<Int, SavedLayout>): String = buildString {
        append("$HEADER\n")
        for ((page, layout) in layouts.toSortedMap()) {
            append("page $page ${if (layout.direction == ReadingDirection.RightToLeft) "rtl" else "ltr"}\n")
            for (p in layout.panels) append("panel ${p.left} ${p.top} ${p.right} ${p.bottom}\n")
        }
    }

    /** Reads [encode]'s format. Lines it doesn't understand are skipped, so one bad line loses as little as possible. */
    fun decode(text: String): Map<Int, SavedLayout> {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != HEADER) return emptyMap()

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
