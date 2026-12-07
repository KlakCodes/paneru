package com.klakcodes.paneru.detection

import com.klakcodes.paneru.panels.PanelRect

/**
 * How well detected panels match the expected ones on one page. Used by [DetectionReport]; tested in
 * DetectionScoreTest.
 *
 * - **Matched**: an expected and a detected panel overlapping with IoU ≥ [MATCH_IOU], paired one to one
 *   (best pairs first).
 * - **Missed** / **extra**: expected / detected panels left unpaired.
 * - **Merged**: an unpaired detected panel that holds two or more expected panels (most of each one).
 * - **Split**: an unpaired expected panel that holds two or more detected panels.
 * - **Order**: of every two matched panels, whether they're read in the expected order.
 *
 * A page shown whole (no panels, or just one) counts as one panel covering the page.
 */
data class PageScore(
    val expected: Int,
    val detected: Int,
    val matched: Int,
    val merged: Int,
    val split: Int,
    /** Pairs of matched panels, and how many of them are in the expected order. */
    val orderPairs: Int,
    val orderCorrect: Int,
) {
    val missed: Int get() = expected - matched
    val extra: Int get() = detected - matched

    /** 2 × matched / (expected + detected): 1 for a perfect page, 0 when nothing matches. */
    val f1: Double get() = if (expected + detected == 0) 1.0 else 2.0 * matched / (expected + detected)

    val orderRight: Boolean get() = orderCorrect == orderPairs

    /** Every panel found, nothing extra, in the right order. */
    val perfect: Boolean get() = matched == expected && matched == detected && orderRight
}

object DetectionScore {
    const val MATCH_IOU = 0.8f

    /** A panel counts as inside another when at least this share of its area is. */
    private const val CONTAINED = 0.75f

    /** Zero or one panel means the page is shown whole. */
    fun normalise(panels: List<PanelRect>): List<PanelRect> = if (panels.size <= 1) listOf(PanelRect.FullPage) else panels

    fun area(r: PanelRect): Float = maxOf(0f, r.width) * maxOf(0f, r.height)

    fun intersection(a: PanelRect, b: PanelRect): Float {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return if (w > 0 && h > 0) w * h else 0f
    }

    fun iou(a: PanelRect, b: PanelRect): Float {
        val i = intersection(a, b)
        val u = area(a) + area(b) - i
        return if (u <= 0f) 0f else i / u
    }

    /** Scores [detected] against [expected], both in reading order (and already [normalise]d). */
    fun score(expected: List<PanelRect>, detected: List<PanelRect>): PageScore {
        // Best pairs first, each panel used once.
        val candidates = buildList {
            for (e in expected.indices) for (d in detected.indices) {
                val v = iou(expected[e], detected[d])
                if (v >= MATCH_IOU) add(Triple(e, d, v))
            }
        }.sortedByDescending { it.third }
        val pairOfExpected = IntArray(expected.size) { -1 }
        val usedDetected = BooleanArray(detected.size)
        for ((e, d, _) in candidates) {
            if (pairOfExpected[e] == -1 && !usedDetected[d]) {
                pairOfExpected[e] = d
                usedDetected[d] = true
            }
        }
        val matched = pairOfExpected.count { it >= 0 }

        fun inside(small: PanelRect, big: PanelRect) = area(small) > 0f && intersection(small, big) >= CONTAINED * area(small)
        val merged = detected.indices.count { d ->
            !usedDetected[d] && expected.count { inside(it, detected[d]) } >= 2
        }
        val split = expected.indices.count { e ->
            pairOfExpected[e] == -1 && detected.count { inside(it, expected[e]) } >= 2
        }

        // Detected positions of the matched panels, in expected order: every rising pair is read right.
        val sequence = pairOfExpected.filter { it >= 0 }
        var pairs = 0
        var right = 0
        for (i in sequence.indices) for (j in i + 1 until sequence.size) {
            pairs++
            if (sequence[i] < sequence[j]) right++
        }
        return PageScore(expected.size, detected.size, matched, merged, split, pairs, right)
    }
}
