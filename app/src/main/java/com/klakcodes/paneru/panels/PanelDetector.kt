package com.klakcodes.paneru.panels

/**
 * Finds the panels on a comic page and puts them in reading order.
 *
 * This file is pure Kotlin with no Android imports, so it runs in plain JVM unit tests.
 *
 * How it works (a "recursive XY-cut"):
 *  1. Guess the gutter colour from the page border (usually white, sometimes black).
 *  2. Mark every pixel that differs clearly from that colour as "ink".
 *  3. Look for full-width horizontal strips with no ink (gutters). If there are any,
 *     cut the region into rows and repeat on each row, top to bottom.
 *  4. Otherwise look for full-height vertical gutters and cut into columns, ordered
 *     left-to-right for Western comics or right-to-left for manga.
 *  5. A region that can't be cut any further is checked once more for separate shapes:
 *     slanted or irregular panels have no straight gutter, but each one is its own
 *     connected blob of ink. If the region splits cleanly into a few big blobs, each
 *     blob becomes a panel; otherwise the region is a single panel.
 *
 * Because rows are always handled before columns, the order in which panels come out
 * of the recursion is already the reading order for most grid layouts.
 */
class PanelDetector(private val config: Config = Config()) {

    data class Config(
        /** How far (0..255) a pixel's brightness can be from the gutter colour and still count as gutter. */
        val backgroundTolerance: Int = 40,
        /** A line of pixels still counts as gutter if at most this share of it is ink (allows for specks and JPEG noise). */
        val maxInkFraction: Float = 0.004f,
        /** The thinnest gutter that will be cut, as a share of the page's longer side. */
        val minGapFraction: Float = 0.006f,
        /** Regions smaller than this share of the page's area are dropped (page numbers, specks, credits). */
        val minPanelAreaFraction: Float = 0.015f,
        /** Extra margin added around each panel, as a share of the page's longer side, so borders aren't clipped. */
        val paddingFraction: Float = 0.004f,
        /** In the blob pass, the blobs' boxes must cover at least this share of the region (so two figures on a white background aren't mistaken for panels). */
        val minBlobCoverage: Float = 0.7f,
        /** In the blob pass, two blobs' boxes may overlap by at most this share of the smaller one (slanted gutters make boxes overlap a little). */
        val maxBlobOverlap: Float = 0.3f,
        /** Stops runaway recursion on very busy pages. */
        val maxDepth: Int = 10,
    )

    fun detect(image: GrayImage, direction: ReadingDirection): PageLayout {
        val w = image.width
        val h = image.height
        if (w < 8 || h < 8) return PageLayout.fullPage()

        val background = estimateBackground(image)
        val ink = BooleanArray(w * h) { i ->
            kotlin.math.abs(image.pixels[i] - background) > config.backgroundTolerance
        }

        val longSide = maxOf(w, h)
        val minGap = maxOf(2, (config.minGapFraction * longSide).toInt())
        val minArea = config.minPanelAreaFraction * w * h
        val cuts = mutableListOf<Region>()
        cut(ink, w, Region(0, 0, w, h), direction, minGap, depth = 0, out = cuts)
        val regions = cuts.flatMap { splitIntoBlobs(ink, w, it, direction, minArea) }

        val pad = (config.paddingFraction * longSide).toInt()
        val panels = regions
            .filter { it.area >= minArea }
            .map { r ->
                PanelRect(
                    left = (r.x0 - pad).coerceAtLeast(0).toFloat() / w,
                    top = (r.y0 - pad).coerceAtLeast(0).toFloat() / h,
                    right = (r.x1 + pad).coerceAtMost(w).toFloat() / w,
                    bottom = (r.y1 + pad).coerceAtMost(h).toFloat() / h,
                )
            }

        // Nothing to step through: treat it as a splash page and show the whole thing.
        return if (panels.size <= 1) PageLayout.fullPage() else PageLayout(panels, isFullPage = false)
    }

    private fun cut(
        ink: BooleanArray,
        w: Int,
        region: Region,
        direction: ReadingDirection,
        minGap: Int,
        depth: Int,
        out: MutableList<Region>,
    ) {
        val r = trim(ink, w, region) ?: return // empty region: nothing on it
        if (depth >= config.maxDepth) {
            out += r
            return
        }

        val rows = segments(ink, w, r, horizontalLines = true, minGap = minGap)
        if (rows.size > 1) {
            for (seg in rows) cut(ink, w, Region(r.x0, seg.start, r.x1, seg.end), direction, minGap, depth + 1, out)
            return
        }

        val columns = segments(ink, w, r, horizontalLines = false, minGap = minGap)
        if (columns.size > 1) {
            val ordered = if (direction == ReadingDirection.RightToLeft) columns.reversed() else columns
            for (seg in ordered) cut(ink, w, Region(seg.start, r.y0, seg.end, r.y1), direction, minGap, depth + 1, out)
            return
        }

        out += r
    }

    /**
     * Splits [r] along one axis into runs of lines that contain ink.
     * Returns each run as a [Span] in page pixels.
     * Blank stretches thinner than [minGap] are treated as part of the art, not as gutters.
     */
    private fun segments(ink: BooleanArray, w: Int, r: Region, horizontalLines: Boolean, minGap: Int): List<Span> {
        val lineCount = if (horizontalLines) r.height else r.width
        val lineLength = if (horizontalLines) r.width else r.height
        val allowedInk = maxOf(1, (config.maxInkFraction * lineLength).toInt())

        val blank = BooleanArray(lineCount) { i ->
            var count = 0
            if (horizontalLines) {
                val rowStart = (r.y0 + i) * w
                for (x in r.x0 until r.x1) if (ink[rowStart + x]) count++
            } else {
                val x = r.x0 + i
                for (y in r.y0 until r.y1) if (ink[y * w + x]) count++
            }
            count <= allowedInk
        }

        val runs = mutableListOf<Span>()
        var start = -1
        var gapStart = -1
        for (i in 0 until lineCount) {
            if (!blank[i]) {
                if (start == -1) {
                    start = i
                } else if (gapStart != -1 && i - gapStart >= minGap) {
                    runs += Span(start, gapStart)
                    start = i
                }
                gapStart = -1
            } else if (start != -1 && gapStart == -1) {
                gapStart = i
            }
        }
        if (start != -1) runs += Span(start, if (gapStart != -1) gapStart else lineCount)

        val offset = if (horizontalLines) r.y0 else r.x0
        return runs.map { Span(it.start + offset, it.end + offset) }
    }

    /** Shrinks [r] to the bounding box of its ink, or returns null if it has none. */
    private fun trim(ink: BooleanArray, w: Int, r: Region): Region? {
        val rows = segments(ink, w, r, horizontalLines = true, minGap = Int.MAX_VALUE)
        if (rows.isEmpty()) return null
        val band = Region(r.x0, rows.first().start, r.x1, rows.last().end)
        val cols = segments(ink, w, band, horizontalLines = false, minGap = Int.MAX_VALUE)
        if (cols.isEmpty()) return null
        return Region(cols.first().start, band.y0, cols.last().end, band.y1)
    }

    /**
     * Splits [r] into its large connected blobs of ink, in reading order, if they look like panels.
     * Returns `listOf(r)` when they don't.
     */
    private fun splitIntoBlobs(ink: BooleanArray, w: Int, r: Region, direction: ReadingDirection, minArea: Float): List<Region> {
        if (r.area < 2 * minArea) return listOf(r)

        // Flood-fill each blob of ink (8-connected) and record its bounding box.
        val seen = BooleanArray(r.width * r.height)
        val stack = IntArray(r.width * r.height)
        val boxes = mutableListOf<Region>()
        for (sy in r.y0 until r.y1) for (sx in r.x0 until r.x1) {
            val local = (sy - r.y0) * r.width + (sx - r.x0)
            if (seen[local] || !ink[sy * w + sx]) continue
            var x0 = sx; var y0 = sy; var x1 = sx + 1; var y1 = sy + 1
            var top = 0
            stack[top++] = local
            seen[local] = true
            while (top > 0) {
                val p = stack[--top]
                val px = p % r.width + r.x0
                val py = p / r.width + r.y0
                if (px < x0) x0 = px; if (px >= x1) x1 = px + 1
                if (py < y0) y0 = py; if (py >= y1) y1 = py + 1
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = px + dx
                    val ny = py + dy
                    if (nx < r.x0 || ny < r.y0 || nx >= r.x1 || ny >= r.y1) continue
                    val n = (ny - r.y0) * r.width + (nx - r.x0)
                    if (!seen[n] && ink[ny * w + nx]) {
                        seen[n] = true
                        stack[top++] = n
                    }
                }
            }
            val box = Region(x0, y0, x1, y1)
            if (box.area >= minArea) boxes += box
        }

        // Drop blobs that sit inside a bigger one (art inside a panel border).
        val outer = boxes.filter { b -> boxes.none { o -> o !== b && o.area > b.area && b.overlap(o) > 0.8f * b.area } }
        if (outer.size < 2) return listOf(r)
        if (outer.sumOf { it.area } < config.minBlobCoverage * r.area) return listOf(r)
        for (i in outer.indices) for (j in i + 1 until outer.size) {
            val a = outer[i]
            val b = outer[j]
            if (a.overlap(b) > config.maxBlobOverlap * minOf(a.area, b.area)) return listOf(r)
        }
        return readingOrder(outer, direction)
    }

    /** Groups boxes into rows (a box joins a row if its centre is level with the row's first box), then orders each row. */
    private fun readingOrder(boxes: List<Region>, direction: ReadingDirection): List<Region> {
        val remaining = boxes.sortedBy { it.y0 }.toMutableList()
        val ordered = mutableListOf<Region>()
        while (remaining.isNotEmpty()) {
            val first = remaining.first()
            val row = remaining.filter { (it.y0 + it.y1) / 2 in first.y0 until first.y1 }.ifEmpty { listOf(first) }
            remaining.removeAll(row)
            ordered += if (direction == ReadingDirection.RightToLeft) row.sortedByDescending { it.x1 } else row.sortedBy { it.x0 }
        }
        return ordered
    }

    /** The most common brightness around the page edge, which is almost always the gutter colour. */
    private fun estimateBackground(image: GrayImage): Int {
        val buckets = IntArray(32)
        val w = image.width
        val h = image.height
        val band = maxOf(1, minOf(w, h) / 100)
        for (y in 0 until h) for (x in 0 until w) {
            if (x < band || y < band || x >= w - band || y >= h - band) {
                buckets[image[x, y] / 8]++
            }
        }
        val best = buckets.indices.maxBy { buckets[it] }
        return best * 8 + 4
    }

    /** A stretch of lines along one axis; [end] is exclusive. */
    private data class Span(val start: Int, val end: Int)

    /** A rectangle in pixels; x1 and y1 are exclusive. */
    private data class Region(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val width get() = x1 - x0
        val height get() = y1 - y0
        val area get() = width.toLong() * height

        fun overlap(o: Region): Long {
            val ow = minOf(x1, o.x1) - maxOf(x0, o.x0)
            val oh = minOf(y1, o.y1) - maxOf(y0, o.y0)
            return if (ow > 0 && oh > 0) ow.toLong() * oh else 0
        }
    }
}

enum class ReadingDirection { LeftToRight, RightToLeft }

/** A greyscale image: one brightness value (0 = black, 255 = white) per pixel, row by row. */
class GrayImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(pixels.size == width * height) { "Expected ${width * height} pixels, got ${pixels.size}" }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * width + x]
}

/** A panel as fractions (0..1) of the page size, so it can be applied to a page decoded at any size. */
data class PanelRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val FullPage = PanelRect(0f, 0f, 1f, 1f)
    }
}

/** The panels found on one page, in reading order. */
data class PageLayout(val panels: List<PanelRect>, val isFullPage: Boolean) {
    companion object {
        fun fullPage() = PageLayout(listOf(PanelRect.FullPage), isFullPage = true)
    }
}
