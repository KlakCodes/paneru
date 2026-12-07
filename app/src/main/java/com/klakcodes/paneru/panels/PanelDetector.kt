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
 *     Speech bubbles and caption boxes often lie across a gutter, putting ink on every line of it. So when
 *     no clean gutter is found, rows and then columns are looked for again, allowing a gutter to be partly
 *     blocked as long as it runs between panel borders and nothing crossing it is shaped like a panel (see
 *     [bubbleGutters]). Bubble-crossed rows are tried before clean columns, to keep rows-first order.
 *     Last, rows and then columns are looked for along straight lines that may tilt a little and may be blocked
 *     in short stretches: slanted or staggered gutters, and thin art or torn panel edges running across a
 *     gutter (see [tiltedGutters]).
 *  5. A region that can't be cut any further is checked once more for separate shapes:
 *     slanted or irregular panels have no straight gutter, but each one is its own
 *     connected blob of ink. If the region splits cleanly into a few big blobs, each
 *     blob becomes a panel; otherwise the region is a single panel.
 *  6. Text pages, credits and covers: if at most one of the regions found is solid art (the rest being
 *     lettering, which is all thin strokes), the page is shown whole.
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
        /**
         * Speech bubbles across gutters: a gutter line may be blocked (by bubbles or caption boxes) for at most
         * this share of its length. Only tried when no clean gutter is found. Generous, because the real guards
         * are that the gutter is clear at both ends, has panel borders either side, and that nothing crossing
         * it has a panel's straight edge.
         */
        val maxBubbleBlock: Float = 0.7f,
        /**
         * The lines either side of a bubble-crossed gutter must be panel borders: at least this share solid
         * (ink, or covered by a bubble lying across the border).
         */
        val borderSolidFraction: Float = 0.9f,
        /**
         * Something crossing a gutter with a straight edge longer than this share of the region is another
         * panel's border, not a bubble or caption, so the gutter isn't cut there.
         */
        val maxBubbleEdgeFraction: Float = 0.3f,
        /** Each side of a bubble-crossed gutter must be at least this share of the region. */
        val minBubbleSideFraction: Float = 0.08f,
        /**
         * Background walled in on all sides still counts as gutter if it's at most this thin (share of the
         * page's longer side): a stretch of gutter trapped between two bubbles. A panel's sky is far thicker.
         */
        val maxGutterFraction: Float = 0.04f,
        /**
         * Text pages: everything that isn't page background is eroded by this share of the page's longer side.
         * Lettering (thin strokes) leaves nothing; panels and solid art leave a core.
         */
        val erodeFraction: Float = 0.01f,
        /** A region is art, not lettering, if at least this share of it survives the erosion. */
        val minSolidShare: Float = 0.05f,
        /**
         * Tilted gutters: a straight line across the region whose ends may differ by up to this share of its
         * length (slanted or slightly staggered gutters) still counts as a gutter if at most [maxTiltBlock] of
         * it is blocked (thin art or a torn edge across it), with no blocked stretch longer than [maxTiltRun].
         */
        val maxTilt: Float = 0.025f,
        val maxTiltBlock: Float = 0.1f,
        val maxTiltRun: Float = 0.1f,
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
        val outside = outsideMask(ink, w, h)
        val maxThin = maxOf(minGap, (config.maxGutterFraction * longSide).toInt())
        val open = openMask(ink, outside, w, h, maxThin = maxThin)
        val cuts = mutableListOf<Region>()
        cut(Masks(ink, outside, open, maxThin, minTiltLength = longSide / 4), w, Region(0, 0, w, h), direction, minGap, depth = 0, out = cuts)
        val radius = maxOf(2, (config.erodeFraction * longSide).toInt())
        val solid = BooleanArray(w * h) { !outside[it] }
        val core = erode(solid, w, h, radius)
        val regions = cuts.flatMap {
            splitIntoBlobs(ink, w, it, direction, minArea) ?: listOf(it)
        }.filter { it.area >= minArea }

        // Text pages, credits and covers: at most one region is solid art, the rest is lettering. Show it whole.
        if (regions.count { coreShare(core, w, it) >= config.minSolidShare } <= 1) return PageLayout.fullPage()

        val pad = (config.paddingFraction * longSide).toInt()
        val panels = regions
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

    /**
     * What the detector knows about each pixel. [outside]: page background connected to the page edge.
     * [open]: [outside], plus thin walled-in background (gutter trapped between bubbles).
     */
    private class Masks(val ink: BooleanArray, val outside: BooleanArray, val open: BooleanArray, val maxThin: Int, val minTiltLength: Int)

    private fun cut(
        masks: Masks,
        w: Int,
        region: Region,
        direction: ReadingDirection,
        minGap: Int,
        depth: Int,
        out: MutableList<Region>,
    ) {
        val ink = masks.ink
        val r = trim(ink, w, region) ?: return // empty region: nothing on it
        if (depth >= config.maxDepth) {
            out += r
            return
        }

        fun cutRows(rows: List<Span>) {
            for (seg in rows) cut(masks, w, Region(r.x0, seg.start, r.x1, seg.end), direction, minGap, depth + 1, out)
        }
        fun cutColumns(columns: List<Span>) {
            val ordered = if (direction == ReadingDirection.RightToLeft) columns.reversed() else columns
            for (seg in ordered) cut(masks, w, Region(seg.start, r.y0, seg.end, r.y1), direction, minGap, depth + 1, out)
        }

        // Clean gutters first. Bubble-crossed rows come before clean columns: otherwise a bubble blocking a
        // row gutter would let a column gutter cut first, and the panels would come out column by column.
        val rows = segments(ink, w, r, horizontalLines = true, minGap = minGap)
        if (rows.size > 1) return cutRows(rows)
        val bubbleRows = bubbleGutters(masks, w, r, horizontalLines = true, minGap = minGap)
        if (bubbleRows.size > 1) return cutRows(bubbleRows)
        val columns = segments(ink, w, r, horizontalLines = false, minGap = minGap)
        if (columns.size > 1) return cutColumns(columns)
        val bubbleColumns = bubbleGutters(masks, w, r, horizontalLines = false, minGap = minGap)
        if (bubbleColumns.size > 1) return cutColumns(bubbleColumns)
        val tiltedRows = tiltedGutters(masks, w, r, horizontalLines = true, minGap = minGap)
        if (tiltedRows.size > 1) return cutRows(tiltedRows)
        val tiltedColumns = tiltedGutters(masks, w, r, horizontalLines = false, minGap = minGap)
        if (tiltedColumns.size > 1) return cutColumns(tiltedColumns)

        out += r
    }

    /**
     * [outside], plus walled-in background no more than [maxThin] pixels thick in some direction: a stretch of
     * gutter trapped between two bubbles, or a bubble and a caption. Panel interiors are far thicker.
     */
    private fun openMask(ink: BooleanArray, outside: BooleanArray, w: Int, h: Int, maxThin: Int): BooleanArray {
        val open = outside.copyOf()
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val component = IntArray(w * h)
        for (startPixel in 0 until w * h) {
            if (ink[startPixel] || outside[startPixel] || seen[startPixel]) continue
            // Flood-fill one walled-in patch of background and measure it.
            var top = 0
            var size = 0
            var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
            stack[top++] = startPixel
            seen[startPixel] = true
            while (top > 0) {
                val p = stack[--top]
                component[size++] = p
                val x = p % w
                val y = p / w
                if (x < x0) x0 = x; if (x > x1) x1 = x
                if (y < y0) y0 = y; if (y > y1) y1 = y
                fun visit(q: Int) {
                    if (!ink[q] && !outside[q] && !seen[q]) {
                        seen[q] = true
                        stack[top++] = q
                    }
                }
                if (x > 0) visit(p - 1)
                if (x < w - 1) visit(p + 1)
                if (y > 0) visit(p - w)
                if (y < h - 1) visit(p + w)
            }
            if (y1 - y0 + 1 <= maxThin || x1 - x0 + 1 <= maxThin) {
                for (i in 0 until size) open[component[i]] = true
            }
        }
        return open
    }

    /**
     * Background connected to the edge of the page: the margins and the gutters. Background enclosed by a
     * panel border (a white sky, the inside of a speech bubble) isn't reached, so it doesn't count.
     */
    private fun outsideMask(ink: BooleanArray, w: Int, h: Int): BooleanArray {
        val outside = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var top = 0
        fun visit(i: Int) {
            if (!ink[i] && !outside[i]) {
                outside[i] = true
                stack[top++] = i
            }
        }
        for (x in 0 until w) { visit(x); visit((h - 1) * w + x) }
        for (y in 0 until h) { visit(y * w); visit(y * w + w - 1) }
        while (top > 0) {
            val p = stack[--top]
            val x = p % w
            if (x > 0) visit(p - 1)
            if (x < w - 1) visit(p + 1)
            if (p >= w) visit(p - w)
            if (p < (h - 1) * w) visit(p + w)
        }
        return outside
    }

    /**
     * Like [segments], but finds gutters that speech bubbles or caption boxes lie across, which a clean-gutter
     * search can't see. A band of lines counts as such a gutter when:
     *  - each line is mostly page background (at most [Config.maxBubbleBlock] blocked) and clear at both ends;
     *  - the lines either side of it are panel borders (mostly ink);
     *  - nothing crossing it has a long straight edge (that would be another panel, not a bubble);
     *  - it leaves a decent-sized region on each side.
     * Returns the content between such gutters, or the whole region as one span when there are none.
     */
    private fun bubbleGutters(
        masks: Masks,
        w: Int,
        r: Region,
        horizontalLines: Boolean,
        minGap: Int,
    ): List<Span> {
        val ink = masks.ink
        val outside = masks.outside
        val open = masks.open
        val lineCount = if (horizontalLines) r.height else r.width
        val lineLength = if (horizontalLines) r.width else r.height
        val offset = if (horizontalLines) r.y0 else r.x0
        val whole = listOf(Span(offset, offset + lineCount))
        if (lineCount < 3 || lineLength < 3) return whole

        fun at(line: Int, pos: Int) = if (horizontalLines) (r.y0 + line) * w + r.x0 + pos else (r.y0 + pos) * w + r.x0 + line
        fun inkAt(line: Int, pos: Int) = line in 0 until lineCount && pos in 0 until lineLength && ink[at(line, pos)]

        val maxBlocked = (config.maxBubbleBlock * lineLength).toInt()
        val endClear = maxOf(2, lineLength / 100)
        // Blocked = neither page background nor trapped gutter. The ends must reach the page edge itself, which
        // keeps out lines through a panel's white sky (they end at the panel's border).
        val candidate = BooleanArray(lineCount) { line ->
            var blocked = 0
            for (pos in 0 until lineLength) if (!open[at(line, pos)]) blocked++
            blocked <= maxBlocked && (0 until endClear).all { outside[at(line, it)] && outside[at(line, lineLength - 1 - it)] }
        }
        /** A panel border line: solid all along, counting where a bubble covers it (not open background). */
        fun isBorder(line: Int): Boolean {
            var solid = 0
            for (pos in 0 until lineLength) if (!open[at(line, pos)]) solid++
            return solid >= config.borderSolidFraction * lineLength
        }
        fun outsideAt(line: Int, pos: Int) = line in 0 until lineCount && pos in 0 until lineLength && outside[at(line, pos)]
        /**
         * How far the edge at ([line], [pos]) runs across the gutter as a border: a line of ink with page
         * background right beside it on its outer side ([step] is -1 or +1). A panel's border has the gutter
         * beside it all along; a bubble's or caption's edge only while it's in the gutter, and art behind a
         * bubble doesn't count, however much ink it has.
         */
        fun borderRun(line: Int, pos: Int, step: Int): Int {
            fun isBorderAt(l: Int) = (pos - 1..pos + 1).any { inkAt(l, it) } && (1..3).any { outsideAt(l, pos + step * it) }
            var first = line
            while (isBorderAt(first - 1)) first--
            var last = line
            while (isBorderAt(last + 1)) last++
            return last - first + 1
        }
        /** True when something crossing the band has a long straight border: a panel, not a bubble. */
        fun crossedByPanel(start: Int, end: Int): Boolean {
            val mid = (start + end) / 2
            val maxEdge = config.maxBubbleEdgeFraction * lineCount
            var pos = 0
            while (pos < lineLength) {
                if (outside[at(mid, pos)]) { pos++; continue }
                val runStart = pos
                while (pos < lineLength && !outside[at(mid, pos)]) pos++
                if (inkAt(mid, runStart) && borderRun(mid, runStart, step = -1) > maxEdge) return true
                if (inkAt(mid, pos - 1) && borderRun(mid, pos - 1, step = 1) > maxEdge) return true
            }
            return false
        }

        val minSide = maxOf(minGap, (config.minBubbleSideFraction * lineCount).toInt())
        val spans = mutableListOf<Span>()
        var contentStart = 0
        var line = 0
        while (line < lineCount) {
            if (!candidate[line]) { line++; continue }
            val start = line
            while (line < lineCount && candidate[line]) line++
            val end = line
            val good = end - start >= minGap && start > 0 && end < lineCount &&
                start - contentStart >= minSide && lineCount - end >= minSide &&
                isBorder(start - 1) && isBorder(end) && !crossedByPanel(start, end)
            if (good) {
                spans += Span(offset + contentStart, offset + start)
                contentStart = end
            }
        }
        if (spans.isEmpty()) return whole
        spans += Span(offset + contentStart, offset + lineCount)
        return spans
    }

    /**
     * Gutters that aren't quite straight or quite clear: straight lines across [r] that may tilt a little
     * ([Config.maxTilt]) and may be blocked in short stretches by thin art or torn panel edges. Only page background
     * ([Masks.open]: connected to the page edge, or a thin stretch walled in between two crossings) is gutter, so a
     * line can't run through a panel's white interior. Each gutter
     * is where good lines bunch up; the parts between them overlap by the tilt, so neither side is clipped.
     * Returns the whole region as one span when there are none.
     */
    private fun tiltedGutters(masks: Masks, w: Int, r: Region, horizontalLines: Boolean, minGap: Int): List<Span> {
        val open = masks.open
        val maxThick = masks.maxThin
        val lineCount = if (horizontalLines) r.height else r.width
        val length = if (horizontalLines) r.width else r.height
        val offset = if (horizontalLines) r.y0 else r.x0
        val whole = listOf(Span(offset, offset + lineCount))
        val maxShift = (config.maxTilt * length).toInt()
        // Short lines pass through light art by chance: only long ones (a quarter of the page or more) are tried.
        if (lineCount < 3 || length < masks.minTiltLength || maxShift < 1) return whole
        val maxBlocked = (config.maxTiltBlock * length).toInt()
        val maxRun = (config.maxTiltRun * length).toInt()

        // For each starting line, the least blocked tilt that qualifies (its lowest and highest line), if any.
        val low = IntArray(lineCount) { -1 }
        val high = IntArray(lineCount)
        val blockedBy = IntArray(lineCount) { Int.MAX_VALUE }
        for (start in 0 until lineCount) {
            for (shift in -maxShift..maxShift) {
                val end = start + shift
                if (end < 0 || end >= lineCount) continue
                var blocked = 0
                var run = 0
                var pos = 0
                while (pos < length) {
                    val line = start + shift * pos / length
                    val i = if (horizontalLines) (r.y0 + line) * w + r.x0 + pos else (r.y0 + pos) * w + r.x0 + line
                    if (open[i]) run = 0 else {
                        blocked++
                        run++
                        if (blocked > maxBlocked || run > maxRun) break
                    }
                    pos++
                }
                if (pos == length && blocked < blockedBy[start]) {
                    blockedBy[start] = blocked
                    low[start] = minOf(start, end)
                    high[start] = maxOf(start, end) + 1
                }
            }
        }

        val minSide = maxOf(minGap, (config.minBubbleSideFraction * lineCount).toInt())
        val gutters = mutableListOf<Span>()
        var line = 0
        while (line < lineCount) {
            if (low[line] < 0) { line++; continue }
            val first = line
            while (line < lineCount && low[line] >= 0) line++
            // A gutter is thin, with panels close on both sides. A thick band is background colour in the art.
            // The part before it ends where its first line dips furthest; the part after starts where its last
            // line rises furthest (the two overlap when the gutter is thin and tilted).
            if (line - first <= maxThick) gutters += Span(high[first], low[line - 1])
        }
        // Keep gutters that leave enough on each side, and aren't just the margin at the region's edge.
        val kept = mutableListOf<Span>()
        var contentStart = 0
        for (g in gutters) {
            if (minOf(g.start, g.end) - contentStart >= minSide && lineCount - maxOf(g.start, g.end) >= minSide) {
                kept += g
                contentStart = g.end
            }
        }
        if (kept.isEmpty()) return whole
        val spans = mutableListOf<Span>()
        var from = 0
        for (g in kept) {
            spans += Span(offset + from, offset + g.start)
            from = g.end
        }
        spans += Span(offset + from, offset + lineCount)
        return spans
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
    private fun splitIntoBlobs(ink: BooleanArray, w: Int, r: Region, direction: ReadingDirection, minArea: Float): List<Region>? {
        if (r.area < 2 * minArea) return null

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
        if (outer.size < 2) return null
        if (outer.sumOf { it.area } < config.minBlobCoverage * r.area) return null
        for (i in outer.indices) for (j in i + 1 until outer.size) {
            val a = outer[i]
            val b = outer[j]
            if (a.overlap(b) > config.maxBlobOverlap * minOf(a.area, b.area)) return null
        }
        // Pixel coordinates are fine here: the reading-order rules don't depend on scale.
        return ReadingOrder.sortBy(outer, direction) {
            PanelRect(it.x0.toFloat(), it.y0.toFloat(), it.x1.toFloat(), it.y1.toFloat())
        }
    }

    /** The share of [r] that is solid core. */
    private fun coreShare(core: BooleanArray, w: Int, r: Region): Float {
        var n = 0L
        for (y in r.y0 until r.y1) for (x in r.x0 until r.x1) if (core[y * w + x]) n++
        return n.toFloat() / r.area
    }

    /**
     * Erodes [mask] by a square of half-size [radius]: a pixel stays only if every pixel within [radius] of it
     * (along both axes) is set. Beyond the page edge counts as set, so art bleeding off the page isn't eaten.
     * Two passes of running counts, so the cost doesn't depend on [radius].
     */
    private fun erode(mask: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val rows = BooleanArray(w * h)
        for (y in 0 until h) {
            val base = y * w
            // Distance to the nearest unset pixel on the left and on the right.
            var gap = Int.MAX_VALUE / 2
            val left = IntArray(w)
            for (x in 0 until w) { gap = if (mask[base + x]) gap + 1 else 0; left[x] = gap }
            gap = Int.MAX_VALUE / 2
            for (x in w - 1 downTo 0) {
                gap = if (mask[base + x]) gap + 1 else 0
                rows[base + x] = left[x] > radius && gap > radius
            }
        }
        val out = BooleanArray(w * h)
        val up = IntArray(h)
        for (x in 0 until w) {
            var gap = Int.MAX_VALUE / 2
            for (y in 0 until h) { gap = if (rows[y * w + x]) gap + 1 else 0; up[y] = gap }
            gap = Int.MAX_VALUE / 2
            for (y in h - 1 downTo 0) {
                gap = if (rows[y * w + x]) gap + 1 else 0
                out[y * w + x] = up[y] > radius && gap > radius
            }
        }
        return out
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

/**
 * The panels on one page, in reading order.
 *
 * @property isEdited true when the panels were fixed by hand in "Edit panels" rather than detected.
 */
data class PageLayout(val panels: List<PanelRect>, val isFullPage: Boolean, val isEdited: Boolean = false) {
    companion object {
        fun fullPage(isEdited: Boolean = false) = PageLayout(listOf(PanelRect.FullPage), isFullPage = true, isEdited = isEdited)
    }
}
