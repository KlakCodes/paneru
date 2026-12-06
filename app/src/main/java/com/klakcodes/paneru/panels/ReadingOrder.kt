package com.klakcodes.paneru.panels

/**
 * Puts panels in reading order. Shared by [PanelDetector] (for blobs it finds) and the panel editor's
 * "Auto order", so both follow the same rules.
 *
 * Rows come first: the topmost remaining panel starts a row, and every panel whose vertical centre lies
 * within that panel's top and bottom joins it. Each row is then read left to right (by left edge) or, for
 * manga, right to left (by right edge). Rows are read top to bottom.
 *
 * Pure Kotlin with no Android imports, so it runs in plain JVM unit tests. The rules don't depend on scale,
 * so rectangles may be 0..1 page fractions or pixels.
 */
object ReadingOrder {

    fun sort(panels: List<PanelRect>, direction: ReadingDirection): List<PanelRect> = sortBy(panels, direction) { it }

    /** Sorts any items by the rectangle [rectOf] gives for each one. */
    fun <T> sortBy(items: List<T>, direction: ReadingDirection, rectOf: (T) -> PanelRect): List<T> {
        val rects = items.map(rectOf)
        // Work on indices, so equal rectangles are never confused with each other. sortedBy is stable.
        val remaining = items.indices.sortedBy { rects[it].top }.toMutableList()
        val ordered = mutableListOf<Int>()
        while (remaining.isNotEmpty()) {
            val first = rects[remaining.first()]
            val row = remaining.filter {
                val centre = (rects[it].top + rects[it].bottom) / 2
                centre >= first.top && centre < first.bottom
            }.ifEmpty { listOf(remaining.first()) }
            remaining.removeAll(row.toSet())
            ordered += if (direction == ReadingDirection.RightToLeft) {
                row.sortedByDescending { rects[it].right }
            } else {
                row.sortedBy { rects[it].left }
            }
        }
        return ordered.map { items[it] }
    }
}
