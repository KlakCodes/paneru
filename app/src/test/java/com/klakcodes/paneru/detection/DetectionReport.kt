package com.klakcodes.paneru.detection

import com.klakcodes.paneru.library.backup.Json
import com.klakcodes.paneru.panels.GrayImage
import com.klakcodes.paneru.panels.PanelDetector
import com.klakcodes.paneru.panels.PanelRect
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO

/**
 * Runs the detector over a detection test set exported from the phone (Settings → About → Developer) and
 * reports how it did: `./gradlew detectionReport`. Skipped unless the `paneru.testset` system property
 * names the folder, which the Gradle task passes on from `paneru.testset` in the user-level
 * gradle.properties (or `-Ppaneru.testset=...`, or a gitignored `detection-testset/` in the project).
 *
 * Writes `detection-report/` next to the test set (outside the repo): `index.html` with every page and its
 * expected (green, dashed) and detected (red) boxes, `summary.txt`, and `results.json`. With
 * `-Ppaneru.saveBaseline` the results are also kept as `baseline.json`, and later reports compare against it.
 *
 * The test pages are the reader's own comics: they're never committed.
 */
class DetectionReport {

    private data class Result(val page: TestPage, val json: File, val detected: List<PanelRect>, val score: PageScore, val millis: Double)

    @Test
    fun report() {
        val path = System.getProperty("paneru.testset").orEmpty()
        assumeTrue("No detection test set: set paneru.testset (see CLAUDE.md)", path.isNotBlank())
        val root = File(path)
        require(root.isDirectory) { "The detection test set $root isn't a folder." }
        val out = File(root, "detection-report").apply { mkdirs() }

        val pages = root.walkTopDown()
            .onEnter { it != out }
            .filter { it.isFile && it.extension == "json" && (it.name.startsWith("edited-") || it.name.startsWith("sample-")) }
            .sortedBy { it.path }
            .map { it to TestPage.parse(it.readText()) }
            .toList()
        require(pages.isNotEmpty()) { "No test pages (edited-*.json, sample-*.json) in $root." }

        val detector = PanelDetector()
        val images = pages.associate { (json, page) -> json to loadGray(File(json.parentFile, page.image)) }
        // Warm up the JIT first, so the timings are closer to steady state.
        repeat(2) { for ((json, page) in pages.take(20)) detector.detect(images.getValue(json), page.direction) }

        val results = pages.map { (json, page) ->
            val gray = images.getValue(json)
            val start = System.nanoTime()
            val layout = detector.detect(gray, page.direction)
            val millis = (System.nanoTime() - start) / 1e6
            val detected = DetectionScore.normalise(if (layout.isFullPage) emptyList() else layout.panels)
            Result(page, json, detected, DetectionScore.score(DetectionScore.normalise(page.panels), detected), millis)
        }

        val baselineFile = File(out, "baseline.json")
        val baseline = if (baselineFile.isFile) readResults(baselineFile) else emptyMap()
        val summary = summary(results, baseline)
        println(summary)
        File(out, "summary.txt").writeText(summary)
        val resultsJson = writeResults(results)
        File(out, "results.json").writeText(resultsJson)
        if (System.getProperty("paneru.saveBaseline") == "true") baselineFile.writeText(resultsJson)
        File(out, "index.html").writeText(html(results, baseline, root, out, summary))
        println("Report: ${File(out, "index.html").absolutePath}")
    }

    /** Like BitmapGray on the phone: shrink to 800px on the long side (filtered), then weighted greyscale. */
    private fun loadGray(file: File): GrayImage {
        val src = ImageIO.read(file) ?: error("Can't read $file")
        val factor = minOf(1f, 800f / maxOf(src.width, src.height))
        val w = (src.width * factor).toInt().coerceAtLeast(1)
        val h = (src.height * factor).toInt().coerceAtLeast(1)
        val small = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        small.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(src, 0, 0, w, h, null)
            dispose()
        }
        val argb = small.getRGB(0, 0, w, h, null, 0, w)
        return GrayImage(w, h, IntArray(argb.size) { i ->
            val c = argb[i]
            ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        })
    }

    private fun key(r: Result) = r.page.baseName

    private fun summary(results: List<Result>, baseline: Map<String, Double>): String = buildString {
        fun section(name: String, rs: List<Result>) {
            if (rs.isEmpty()) return
            val s = rs.map { it.score }
            val expected = s.sumOf { it.expected }
            val pairs = s.sumOf { it.orderPairs }
            appendLine("$name: ${rs.size} pages")
            appendLine("  perfect pages      ${s.count { it.perfect }} of ${rs.size} (${pct(s.count { it.perfect }, rs.size)})")
            appendLine("  panels matched     ${s.sumOf { it.matched }} of $expected expected (${pct(s.sumOf { it.matched }, expected)}), IoU ≥ ${DetectionScore.MATCH_IOU}")
            appendLine("  missed / extra     ${s.sumOf { it.missed }} / ${s.sumOf { it.extra }}")
            appendLine("  merged / split     ${s.sumOf { it.merged }} / ${s.sumOf { it.split }}")
            appendLine("  reading order      ${s.sumOf { it.orderCorrect }} of $pairs pairs right (${pct(s.sumOf { it.orderCorrect }, pairs)}); pages fully in order ${s.count { it.orderRight }}")
            appendLine("  mean page F1       ${"%.3f".format(Locale.ROOT, s.map { it.f1 }.average())}")
            val withBase = rs.filter { key(it) in baseline }
            if (withBase.isNotEmpty()) {
                val better = withBase.count { it.score.f1 > baseline.getValue(key(it)) + 1e-9 }
                val worse = withBase.filter { it.score.f1 < baseline.getValue(key(it)) - 1e-9 }
                val before = withBase.map { baseline.getValue(key(it)) }.average()
                appendLine("  vs baseline        mean F1 ${"%.3f".format(Locale.ROOT, before)} → ${"%.3f".format(Locale.ROOT, withBase.map { it.score.f1 }.average())}; $better better, ${worse.size} worse")
                for (w in worse) appendLine("    worse: ${key(w)} ${"%.2f".format(Locale.ROOT, baseline.getValue(key(w)))} → ${"%.2f".format(Locale.ROOT, w.score.f1)}")
            }
        }
        section("Edited pages (your fixes)", results.filter { it.page.kind == TestPage.Kind.Edited })
        section("Sample pages (unedited; expected = detector at export)", results.filter { it.page.kind == TestPage.Kind.Sample })
        val times = results.map { it.millis }.sorted()
        appendLine("Timing (JVM, 800px): mean ${"%.1f".format(Locale.ROOT, times.average())} ms, p95 ${"%.1f".format(Locale.ROOT, times[(times.size * 0.95).toInt().coerceAtMost(times.lastIndex)])} ms, max ${"%.1f".format(Locale.ROOT, times.last())} ms")
        appendLine()
        appendLine("Worst pages:")
        for (r in results.sortedWith(compareBy({ it.score.f1 }, { -it.score.expected })).take(15).filter { !it.score.perfect }) {
            val s = r.score
            appendLine(
                "  ${key(r)}  F1 ${"%.2f".format(Locale.ROOT, s.f1)}  expected ${s.expected}, found ${s.detected}, matched ${s.matched}" +
                    ", merged ${s.merged}, split ${s.split}, order ${s.orderCorrect}/${s.orderPairs}  (${r.page.title}, page ${r.page.pageIndex + 1})",
            )
        }
    }

    private fun pct(n: Int, of: Int) = if (of == 0) "-" else "%.1f%%".format(Locale.ROOT, 100.0 * n / of)

    private fun writeResults(results: List<Result>): String = Json.write(
        results.associate { r ->
            key(r) to linkedMapOf(
                "f1" to r.score.f1,
                "perfect" to r.score.perfect,
                "detected" to r.detected.map { listOf(it.left, it.top, it.right, it.bottom) },
            )
        },
    )

    private fun readResults(file: File): Map<String, Double> =
        (Json.parse(file.readText()) as Map<*, *>).entries.associate { (k, v) -> k as String to ((v as Map<*, *>)["f1"] as Number).toDouble() }

    private fun html(results: List<Result>, baseline: Map<String, Double>, root: File, out: File, summary: String): String = buildString {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        appendLine("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Paneru detection report</title><style>")
        appendLine(
            "body{font-family:system-ui,sans-serif;background:#f7f3ea;color:#141413;margin:24px}" +
                "pre{background:#fff;padding:12px;border-radius:8px;overflow:auto}" +
                ".pages{display:flex;flex-wrap:wrap;gap:20px}.page{background:#fff;border-radius:8px;padding:8px;width:420px}" +
                ".page.bad{outline:3px solid #b81d33}.frame{position:relative}.frame img{width:100%;display:block}" +
                ".frame svg{position:absolute;inset:0;width:100%;height:100%}h3{font-size:14px;margin:6px 0}" +
                ".meta{font-size:12px;color:#4a463f}.legend span{padding:2px 6px;border-radius:4px;margin-right:8px}",
        )
        appendLine("</style></head><body><h1>Paneru detection report</h1>")
        appendLine("<p class=\"legend\"><span style=\"border:2px dashed #1a9c4a\">expected</span><span style=\"border:2px solid #d7263d\">detected</span> Worst pages first.</p>")
        appendLine("<pre>${esc(summary)}</pre><div class=\"pages\">")
        for (r in results.sortedWith(compareBy({ it.score.f1 }, { it.page.kind }, { key(it) }))) {
            val s = r.score
            val img = File(r.json.parentFile, r.page.image).relativeTo(out).invariantSeparatorsPath
            val base = baseline[key(r)]?.let { " (baseline ${"%.2f".format(Locale.ROOT, it)})" } ?: ""
            appendLine("<div class=\"page${if (s.perfect) "" else " bad"}\" id=\"${key(r)}\">")
            appendLine("<h3>${esc(r.page.title)}, page ${r.page.pageIndex + 1} · ${r.page.kind} · ${r.page.direction}</h3>")
            appendLine(
                "<div class=\"meta\">F1 ${"%.2f".format(Locale.ROOT, s.f1)}$base · expected ${s.expected}, found ${s.detected}, matched ${s.matched}" +
                    ", merged ${s.merged}, split ${s.split}, order ${s.orderCorrect}/${s.orderPairs} · ${"%.1f".format(Locale.ROOT, r.millis)} ms · ${key(r)}</div>",
            )
            appendLine("<div class=\"frame\"><img src=\"${esc(img)}\" loading=\"lazy\"><svg viewBox=\"0 0 1000 1000\" preserveAspectRatio=\"none\">")
            fun boxes(panels: List<PanelRect>, colour: String, dashed: Boolean, labelRight: Boolean) {
                panels.forEachIndexed { i, p ->
                    val x = p.left * 1000; val y = p.top * 1000; val w = p.width * 1000; val h = p.height * 1000
                    val dash = if (dashed) " stroke-dasharray=\"12 8\"" else ""
                    appendLine("<rect x=\"$x\" y=\"$y\" width=\"$w\" height=\"$h\" fill=\"none\" stroke=\"$colour\" stroke-width=\"5\" vector-effect=\"non-scaling-stroke\"$dash/>")
                    val lx = if (labelRight) x + w - 60 else x
                    appendLine("<rect x=\"$lx\" y=\"$y\" width=\"60\" height=\"44\" fill=\"$colour\"/><text x=\"${lx + 30}\" y=\"${y + 34}\" font-size=\"34\" fill=\"#fff\" text-anchor=\"middle\" font-family=\"sans-serif\">${i + 1}</text>")
                }
            }
            boxes(DetectionScore.normalise(r.page.panels), "#1a9c4a", dashed = true, labelRight = true)
            boxes(r.detected, "#d7263d", dashed = false, labelRight = false)
            appendLine("</svg></div></div>")
        }
        appendLine("</div><p class=\"meta\">Test set: ${esc(root.absolutePath)}</p></body></html>")
    }
}
