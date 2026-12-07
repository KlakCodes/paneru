package com.klakcodes.paneru.detection

import com.klakcodes.paneru.library.backup.Json
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import kotlin.random.Random

/**
 * One page of a detection test set (Settings → About → Developer → Export detection test pages): a page
 * image and what its panels should be. Pure Kotlin, shared by the export on the phone and the JVM
 * evaluation (`./gradlew detectionReport`).
 *
 * Test sets are pages from the reader's own comics: **never commit them** (see CLAUDE.md).
 */
data class TestPage(
    val kind: Kind,
    val bookId: String,
    val title: String,
    /** 0-based page index. */
    val pageIndex: Int,
    val pageCount: Int,
    val direction: ReadingDirection,
    /**
     * In reading order. [Kind.Edited]: the reader's hand fix (zero or one panel means "show it whole").
     * [Kind.Sample]: what the detector found on the phone when exported (empty for a full page).
     */
    val panels: List<PanelRect>,
    /** The page image's file name, next to this page's JSON. */
    val image: String,
) {
    enum class Kind {
        /** A page fixed by hand: the detector was wrong, and [panels] is the right answer. */
        Edited,

        /** A page never edited: [panels] is the detector's output at export, to catch regressions. */
        Sample,
    }

    /** The JSON file's base name (without extension), also used for the image. */
    val baseName: String get() = "${kind.name.lowercase()}-$bookId-p${pageIndex + 1}"

    fun toJson(): String = Json.write(
        linkedMapOf(
            "kind" to kind.name,
            "bookId" to bookId,
            "title" to title,
            "page" to pageIndex + 1,
            "pageCount" to pageCount,
            "direction" to direction.name,
            "image" to image,
            "panels" to panels.map { listOf(it.left, it.top, it.right, it.bottom) },
        ),
    )

    companion object {
        /** Reads a page's JSON. Throws IllegalArgumentException if it isn't one. */
        fun parse(text: String): TestPage {
            val o = Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("not an object")
            fun str(k: String) = o[k] as? String ?: throw IllegalArgumentException("missing $k")
            fun num(k: String) = (o[k] as? Number)?.toInt() ?: throw IllegalArgumentException("missing $k")
            val panels = (o["panels"] as? List<*> ?: throw IllegalArgumentException("missing panels")).map { p ->
                val n = (p as List<*>).map { (it as Number).toFloat() }
                PanelRect(n[0], n[1], n[2], n[3])
            }
            return TestPage(
                kind = Kind.valueOf(str("kind")),
                bookId = str("bookId"),
                title = str("title"),
                pageIndex = num("page") - 1,
                pageCount = num("pageCount"),
                direction = ReadingDirection.valueOf(str("direction")),
                panels = panels,
                image = str("image"),
            )
        }

        /**
         * Picks up to [max] unedited pages to sample from [books] (id to page count, read comics only), skipping
         * [edited] pages, spread across comics: no comic gives more than its share, so one long comic can't fill
         * the sample. The same [random] seed picks the same pages.
         */
        fun pickSamples(
            books: Map<String, Int>,
            edited: Set<Pair<String, Int>>,
            max: Int,
            random: Random,
        ): List<Pair<String, Int>> {
            val eligible = books.filterValues { it > 0 }
            if (eligible.isEmpty() || max <= 0) return emptyList()
            val perBook = maxOf(2, (max + eligible.size - 1) / eligible.size)
            val shuffled = eligible.map { (id, count) -> (0 until count).filter { (id to it) !in edited }.shuffled(random).map { id to it } }
            // Each comic's share first; if short comics leave places over, longer ones fill them.
            val first = shuffled.flatMap { it.take(perBook) }.shuffled(random).take(max)
            val rest = shuffled.flatMap { it.drop(perBook) }.shuffled(random).take(max - first.size)
            return (first + rest).sortedWith(compareBy({ it.first }, { it.second }))
        }
    }
}
