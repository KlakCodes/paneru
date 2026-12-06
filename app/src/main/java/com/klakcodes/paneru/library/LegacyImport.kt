package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.panels.ReadingDirection

/** One comic's data from the storage used before Room: its row, plus its hand-edited layouts by page. */
data class LegacyBook(val book: BookEntity, val layouts: Map<Int, SavedLayout>)

/**
 * Works out what to bring over from the old storage, before Room: per-comic SharedPreferences keys
 * (`rtl_<id>`, `page_<id>`, `panel_<id>`) and the layout text files ([LegacyLayoutFiles]).
 *
 * Pure Kotlin, so it's covered by JVM tests. [LegacyStorage] does the reading and clearing on the phone.
 */
object LegacyImport {

    private val PREFIXES = listOf("rtl_", "page_", "panel_")

    fun isLegacyKey(key: String) = PREFIXES.any { key.startsWith(it) && key.length > it.length }

    /**
     * @param prefs the old preferences (other keys are ignored).
     * @param layouts each comic's layouts, by comic id.
     * @param lastBook the comic kept for "Continue reading", the only one whose title was stored.
     */
    fun books(prefs: Map<String, Any?>, layouts: Map<String, Map<Int, SavedLayout>>, lastBook: ReadingStore.LastBook?): List<LegacyBook> {
        val ids = prefs.keys.filter(::isLegacyKey).map { key -> key.substringAfter('_') }.toSet() + layouts.keys
        return ids.sorted().map { id ->
            val rtl = prefs["rtl_$id"] as? Boolean
            LegacyBook(
                book = BookEntity(
                    id = id,
                    title = if (lastBook?.id == id) lastBook.title else "",
                    direction = rtl?.let { if (it) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight },
                    page = (prefs["page_$id"] as? Int)?.coerceAtLeast(0) ?: 0,
                    panel = (prefs["panel_$id"] as? Int)?.coerceAtLeast(0) ?: 0,
                ),
                layouts = layouts[id].orEmpty(),
            )
        }
    }
}
