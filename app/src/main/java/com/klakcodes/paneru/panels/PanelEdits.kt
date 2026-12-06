package com.klakcodes.paneru.panels

import kotlin.math.abs

/** A point on the page as fractions (0..1) of its width and height. */
data class PagePoint(val x: Float, val y: Float)

/** The drag handles on a selected panel: four corners and four edge midpoints. */
enum class Handle(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean) {
    TopLeft(left = true, top = true, right = false, bottom = false),
    Top(left = false, top = true, right = false, bottom = false),
    TopRight(left = false, top = true, right = true, bottom = false),
    Right(left = false, top = false, right = true, bottom = false),
    BottomRight(left = false, top = false, right = true, bottom = true),
    Bottom(left = false, top = false, right = false, bottom = true),
    BottomLeft(left = true, top = false, right = false, bottom = true),
    Left(left = true, top = false, right = false, bottom = false),
}

/** Which way a split cuts: [Across] gives a top and a bottom panel, [Down] a left and a right one. */
enum class SplitAxis { Across, Down }

/**
 * The editing operations behind "Edit panels". Every function returns new values and changes nothing.
 *
 * Pure Kotlin with no Android imports, like [PanelDetector], so it runs in plain JVM unit tests.
 * All rectangles are 0..1 fractions of the page.
 */
object PanelEdits {

    /** Panels thinner or shorter than this share of the page are treated as accidents. */
    const val MIN_SIZE = 0.03f

    fun isTooSmall(r: PanelRect) = r.width < MIN_SIZE || r.height < MIN_SIZE

    /** Puts the edges the right way round and keeps the rectangle inside the page. */
    fun clamp(r: PanelRect) = PanelRect(
        left = minOf(r.left, r.right).coerceIn(0f, 1f),
        top = minOf(r.top, r.bottom).coerceIn(0f, 1f),
        right = maxOf(r.left, r.right).coerceIn(0f, 1f),
        bottom = maxOf(r.top, r.bottom).coerceIn(0f, 1f),
    )

    /** The panel drawn by dragging from [a] to [b], or null if it's too small to be meant. */
    fun rectBetween(a: PagePoint, b: PagePoint): PanelRect? =
        clamp(PanelRect(a.x, a.y, b.x, b.y)).takeUnless(::isTooSmall)

    /** Moves [r] by ([dx], [dy]) without changing its size, stopping at the page edges. */
    fun move(r: PanelRect, dx: Float, dy: Float): PanelRect {
        val c = clamp(r)
        val left = (c.left + dx).coerceIn(0f, 1f - c.width)
        val top = (c.top + dy).coerceIn(0f, 1f - c.height)
        return PanelRect(left, top, left + c.width, top + c.height)
    }

    /**
     * Drags [handle] of [r] by ([dx], [dy]). Edges stop at the page edges, and stop before the panel
     * gets smaller than [MIN_SIZE], so a resize can never leave an accidental sliver.
     */
    fun resize(r: PanelRect, handle: Handle, dx: Float, dy: Float): PanelRect {
        var left = r.left
        var top = r.top
        var right = r.right
        var bottom = r.bottom
        if (handle.left) left = (r.left + dx).coerceAtMost(r.right - MIN_SIZE).coerceAtLeast(0f)
        if (handle.right) right = (r.right + dx).coerceAtLeast(r.left + MIN_SIZE).coerceAtMost(1f)
        if (handle.top) top = (r.top + dy).coerceAtMost(r.bottom - MIN_SIZE).coerceAtLeast(0f)
        if (handle.bottom) bottom = (r.bottom + dy).coerceAtLeast(r.top + MIN_SIZE).coerceAtMost(1f)
        return PanelRect(left, top, right, bottom)
    }

    /** Where [handle] sits on [r]. */
    fun handlePoint(r: PanelRect, handle: Handle) = PagePoint(
        x = when {
            handle.left -> r.left
            handle.right -> r.right
            else -> (r.left + r.right) / 2
        },
        y = when {
            handle.top -> r.top
            handle.bottom -> r.bottom
            else -> (r.top + r.bottom) / 2
        },
    )

    /**
     * The handle of [r] nearest to [p], if [p] is within [reachX] across and [reachY] down of it.
     * The reaches are the touch target's half-size in page fractions, so they differ on each axis.
     */
    fun handleAt(r: PanelRect, p: PagePoint, reachX: Float, reachY: Float): Handle? =
        Handle.entries
            .map { it to handlePoint(r, it) }
            .filter { (_, h) -> abs(h.x - p.x) <= reachX && abs(h.y - p.y) <= reachY }
            .minByOrNull { (_, h) -> square((h.x - p.x) / reachX) + square((h.y - p.y) / reachY) }
            ?.first

    fun contains(r: PanelRect, p: PagePoint) = p.x >= r.left && p.x <= r.right && p.y >= r.top && p.y <= r.bottom

    /** The panel under [p]. Where panels overlap, the smallest wins, so a panel inside another can still be picked. */
    fun panelAt(panels: List<PanelRect>, p: PagePoint): Int? =
        panels.indices.filter { contains(panels[it], p) }.minByOrNull { panels[it].width * panels[it].height }

    /**
     * Cuts panel [index] in two at [at] (a y for [SplitAxis.Across], an x for [SplitAxis.Down]).
     * The two halves take its place in reading order: top then bottom, or left then right
     * (right then left in manga). Returns null if either half would be too small.
     */
    fun split(
        panels: List<PanelRect>,
        index: Int,
        axis: SplitAxis,
        at: Float,
        direction: ReadingDirection,
    ): List<PanelRect>? {
        val r = panels.getOrNull(index) ?: return null
        val halves = when (axis) {
            SplitAxis.Across -> listOf(r.copy(bottom = at), r.copy(top = at))
            SplitAxis.Down -> {
                val leftHalf = r.copy(right = at)
                val rightHalf = r.copy(left = at)
                if (direction == ReadingDirection.RightToLeft) listOf(rightHalf, leftHalf) else listOf(leftHalf, rightHalf)
            }
        }
        if (halves.any(::isTooSmall)) return null
        return panels.subList(0, index) + halves + panels.subList(index + 1, panels.size)
    }

    /**
     * Replaces the panels at [indices] with their combined bounding box, which takes the place of the
     * earliest of them. Returns the new list and the merged panel's index, or null for fewer than two.
     */
    fun merge(panels: List<PanelRect>, indices: Set<Int>): Pair<List<PanelRect>, Int>? {
        val picked = indices.filter { it in panels.indices }.sorted()
        if (picked.size < 2) return null
        val box = picked.map { panels[it] }.reduce { a, b ->
            PanelRect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
        }
        val at = picked.first()
        val result = panels.mapIndexedNotNull { i, p ->
            when {
                i == at -> box
                i in picked -> null
                else -> p
            }
        }
        return result to at
    }

    fun delete(panels: List<PanelRect>, indices: Set<Int>): List<PanelRect> = panels.filterIndexed { i, _ -> i !in indices }

    /** Moves the panel at [from] to position [to] in the list, shifting the ones in between. */
    fun moveInOrder(panels: List<PanelRect>, from: Int, to: Int): List<PanelRect> {
        if (from !in panels.indices || to !in panels.indices || from == to) return panels
        val list = panels.toMutableList()
        list.add(to, list.removeAt(from))
        return list
    }

    private fun square(v: Float) = v * v
}
