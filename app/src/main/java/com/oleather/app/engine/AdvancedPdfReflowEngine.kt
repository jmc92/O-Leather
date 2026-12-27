package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.LruCache
import androidx.core.graphics.createBitmap
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object AdvancedPdfReflowEngine {
    private val SPACED_CAP = Regex("^(?:[A-Z0-9]\\s+){3,}[A-Z0-9]$")
    private val PAGE_NUM =
        Regex("^[\\s\\u2022*-]*(?:\\d+|[ivxlcdm]{1,6})[\\s\\u2022*-]*$", RegexOption.IGNORE_CASE)

    private data class SpanRun(
        val x0: Float,
        val x1: Float,
        val y: Float,
        val h: Float,
        val bold: Boolean,
        var text: String
    )

    private val cache = object : LruCache<String, ReflowPage>(32 * 1024) {
        override fun sizeOf(key: String, value: ReflowPage): Int = (value.blocks.sumOf {
            (it as? ContentBlock.Illustration)?.bitmap?.allocationByteCount ?: 512
        } / 1024).coerceAtLeast(4)
    }

    fun closeDocument() {
        cache.evictAll()
        PdfReflowEngine.closeDocument()
    }

    fun peekCached(uri: Uri, page1: Int): ReflowPage? = cache.get(uri.toString() + "|AR19|" + page1)
    fun prefetch(ctx: Context, uri: Uri, page1: Int) {
        if (page1 < 1) return
        val k = uri.toString() + "|AR19|" + page1
        if (cache.get(k) != null) return
        runCatching {
            extractPage(ctx, uri, page1)?.let {
                if (cache.get(k) == null) cache.put(
                    k, it
                )
            }
        }
    }

    fun loadWindow(ctx: Context, uri: Uri, centerPage1: Int): LoadedBook {
        val tot = PdfReflowEngine.withDocument(ctx, uri) { it.numberOfPages.coerceAtLeast(1) }
            ?: return PdfReflowEngine.renderNativeWindow(ctx, uri, centerPage1)
        val p = centerPage1.coerceIn(1, tot)
        val k = uri.toString() + "|AR19|" + p
        val pg = cache.get(k) ?: (extractPage(ctx, uri, p) ?: PdfReflowEngine.renderNativePage(
            ctx, uri, p
        )).also { cache.put(k, it) }
        return LoadedBook(tot, listOf(pg))
    }

    // Projects horizontal text spans onto a 100-bin histogram to detect empty vertical column gutters
    private fun splitBandColumns(band: List<SpanRun>, pgW: Float, medH: Float): List<SpanRun> {
        val bins = 100
        val occ = IntArray(bins)
        for (r in band) {
            val b0 = ((r.x0 / pgW) * bins).toInt().coerceIn(0, bins - 1)
            val b1 = ((r.x1 / pgW) * bins).toInt().coerceIn(0, bins - 1)
            for (b in b0..b1) occ[b]++
        }
        val gutters = mutableListOf<Float>()
        var gStart = -1
        for (b in 22..78) {
            if (occ[b] == 0) {
                if (gStart < 0) gStart = b
            } else {
                if (gStart >= 0 && (b - gStart) >= 3) gutters.add(((gStart + b) * 0.5f / bins) * pgW)
                gStart = -1
            }
        }
        val colBounds = buildList {
            var prev = 0f
            for (g in gutters.take(2)) {
                add(prev to g)
                prev = g
            }
            add(prev to pgW)
        }
        val buckets = Array(colBounds.size) { mutableListOf<SpanRun>() }
        for (r in band) {
            val cx = (r.x0 + r.x1) * 0.5f
            val ci = colBounds.indexOfFirst { cx >= it.first && cx < it.second }.coerceAtLeast(0)
            buckets[ci].add(r)
        }
        val out = mutableListOf<SpanRun>()
        for (bkt in buckets) {
            val sorted = bkt.sortedWith(compareBy({ (it.y / (medH * 0.45f)).toInt() }, { it.x0 }))
            for (r in sorted) {
                val last = out.lastOrNull()
                if (last != null && abs(r.y - last.y) < medH * 0.45f && r.x0 >= last.x0) {
                    last.text =
                        if (last.text.endsWith("-")) last.text.dropLast(1) + r.text else if (last.text.length == 1 && last.text[0].isUpperCase() && last.h > medH * 1.45f && r.text.isNotEmpty() && r.text[0].isLowerCase()) last.text + r.text else last.text + " " + r.text
                    out[out.lastIndex] = last.copy(
                        x1 = max(last.x1, r.x1), h = max(last.h, r.h), bold = last.bold || r.bold
                    )
                } else out.add(r)
            }
        }
        return out
    }

    private data class PageData(
        val pgW: Float,
        val pgH: Float,
        val runs: List<SpanRun>,
        val blocks: MutableList<ContentBlock>,
        val blockYs: MutableList<Float>,
        val nativeFallback: Boolean
    )

    private fun extractPage(ctx: Context, uri: Uri, page1: Int): ReflowPage? {
        val pd = PdfReflowEngine.withDocument(ctx, uri) { doc ->
            if (page1 !in 1..doc.numberOfPages) return@withDocument null
            val pg = doc.getPage(page1 - 1)
            val box = pg.cropBox ?: pg.mediaBox
            val pgW = box.width
            val pgH = box.height
            val offX = box.lowerLeftX
            val runs = mutableListOf<SpanRun>()
            val st = object : PDFTextStripper() {
                init {
                    sortByPosition = true
                }

                override fun writeString(t: String, pos: List<TextPosition>) {
                    if (t.isBlank() || pos.isEmpty()) return
                    val y = pos[0].yDirAdj
                    val h = pos.maxOf { it.heightDir }
                    val b = pos.any {
                        val fn = it.font?.name ?: ""
                        val fd = it.font?.fontDescriptor
                        fn.contains("Bold", true) || fn.contains(
                            "Semi", true
                        ) || fn.contains("Demi", true) || fn.contains("Heavy", true) || fn.contains(
                            "Black", true
                        ) || (fd?.fontWeight ?: 400f) >= 650f
                    }
                    val x0 = (pos.first().xDirAdj - offX).coerceAtLeast(0f)
                    val x1 = (pos.last().xDirAdj + pos.last().widthDirAdj - offX).coerceAtMost(pgW)
                    runs.add(SpanRun(x0, x1, y, h, b, t.trim()))
                }
            }
            st.startPage = page1
            st.endPage = page1
            st.getText(doc)
            val cleanRuns =
                runs.filter { !PAGE_NUM.matches(it.text) && it.y > pgH * 0.076f && it.y < pgH * 0.935f }
                    .toMutableList()
            if (cleanRuns.sumOf { it.text.length } < 20) return@withDocument PageData(
                pgW, pgH, emptyList(), mutableListOf(), mutableListOf(), true
            )
            val medH = cleanRuns.map { it.h }.sorted().let { it[it.size / 2] }.coerceAtLeast(8f)
            // Merge oversized initial drop-cap letters back into the start of their adjacent paragraph
            val drops =
                cleanRuns.filter { it.text.length == 1 && it.text[0].isUpperCase() && it.h > medH * 1.45f }
            drops.forEach { d ->
                val t =
                    cleanRuns.filter { it !== d && it.text.length > 1 && it.text[0].isLowerCase() && it.x0 >= d.x0 }
                        .minByOrNull { abs(it.y - d.y) + (it.x0 - d.x1).coerceAtLeast(0f) }
                if (t != null && abs(t.y - d.y) < medH * 1.4f && (t.x0 - d.x1) < medH * 2f) {
                    t.text = d.text + t.text
                    cleanRuns.remove(d)
                }
            }
            val byY = cleanRuns.sortedBy { it.y }
            val bands = mutableListOf<MutableList<SpanRun>>()
            var curBand = mutableListOf<SpanRun>()
            for (r in byY) {
                val isWide = (r.x1 - r.x0) > pgW * 0.62f
                if (isWide) {
                    if (curBand.isNotEmpty()) {
                        bands.add(curBand)
                        curBand = mutableListOf()
                    }
                    bands.add(mutableListOf(r))
                } else curBand.add(r)
            }
            if (curBand.isNotEmpty()) bands.add(curBand)
            val orderedLines =
                bands.flatMap { b -> if (b.size <= 1) b else splitBandColumns(b, pgW, medH) }
            val steps = orderedLines.zipWithNext { a, b -> b.y - a.y }
                .filter { it in (medH * 0.85f)..(medH * 2.2f) }
                .sorted()
            val medStep = if (steps.isNotEmpty()) steps[steps.size / 2] else medH * 1.35f
            val blocks = mutableListOf<ContentBlock>()
            val blockYs = mutableListOf<Float>()
            fun addBlk(b: ContentBlock, y: Float) {
                val fixed =
                    if (b is ContentBlock.Paragraph && b.bold && b.text.length > 28 && b.text.any { it.isLowerCase() }) b.copy(
                        bold = false
                    ) else b
                blocks.add(fixed)
                blockYs.add(y)
            }

            val buf = StringBuilder()
            var lastY = -1f
            var baseX = -1f
            var curBold = false
            for (ln in orderedLines) {
                val txt = if (SPACED_CAP.matches(ln.text)) ln.text.replace(
                    Regex("(?<=\\b[A-Z0-9]) (?=[A-Z0-9]\\b)"), ""
                ).replace(Regex("\\s{2,}"), " ") else ln.text
                if (txt.isBlank()) continue
                val isHead =
                    (ln.h > medH * 1.35f || (ln.bold && txt == txt.uppercase() && txt.length < 58 && !txt.endsWith(
                        "."
                    ))) && txt.length < 76
                val gapBreak = lastY > 0f && (ln.y - lastY > maxOf(
                    medStep * 1.32f, medH * 1.85f
                ) || ln.y < lastY - medH)
                val indentBreak = baseX > 0f && (ln.x0 - baseX) > medH * 1.1f && buf.toString()
                    .let { it.endsWith(".") || it.endsWith("?") || it.endsWith("!") || it.endsWith("\"") }
                if (isHead) {
                    if (buf.isNotEmpty()) {
                        addBlk(ContentBlock.Paragraph(buf.toString().trim(), curBold, 0), lastY)
                        buf.clear()
                    }
                    val isChap = txt.startsWith("CHAPTER", true) || txt.startsWith(
                        "PART ", true
                    ) || txt == txt.uppercase()
                    addBlk(ContentBlock.Heading(txt, true, if (isChap) 1 else 0), ln.y)
                    baseX = -1f
                } else if (!(buf.isNotEmpty() && buf[buf.length - 1] == '-') && (gapBreak || indentBreak || (!curBold && ln.bold)) && buf.isNotEmpty()) {
                    addBlk(ContentBlock.Paragraph(buf.toString().trim(), curBold, 0), lastY)
                    buf.clear()
                    buf.append(txt)
                    curBold = ln.bold
                    baseX = ln.x0
                } else {
                    if (buf.isEmpty()) {
                        curBold = ln.bold
                        baseX = ln.x0
                    } else {
                        if (curBold && !ln.bold) curBold = false
                        baseX = min(baseX, ln.x0)
                    }
                    if (buf.isNotEmpty() && buf[buf.length - 1] == '-') {
                        buf.setLength(buf.length - 1)
                        buf.append(txt)
                    } else {
                        if (buf.isNotEmpty()) buf.append(" ")
                        buf.append(txt)
                    }
                }
                lastY = ln.y
            }
            if (buf.isNotEmpty()) addBlk(
                ContentBlock.Paragraph(buf.toString().trim(), curBold, 0), lastY
            )
            val dcRx = Regex("^(?:([A-HJ-Z])\\s+([a-z]+)|(I)\\s+([tnsf]\\b))")
            var bi = 0
            while (bi < blocks.size) {
                val cur = blocks[bi]
                if (cur is ContentBlock.Heading) {
                    val nl = cur.label.replace(dcRx) { it.value.replace(Regex("\\s+"), "") }
                    val prevH = bi > 0 && blocks[bi - 1] is ContentBlock.Heading
                    blocks[bi] =
                        if (prevH && nl.any { it.isLowerCase() } && nl.length > 24) ContentBlock.Paragraph(
                            nl, false, 0
                        ) else ContentBlock.Heading(nl, cur.bold, cur.align)
                } else if (cur is ContentBlock.Paragraph) {
                    var tx = cur.text.replace(dcRx) { it.value.replace(Regex("\\s+"), "") }
                    while (tx.endsWith("-") && bi + 1 < blocks.size && blocks[bi + 1] is ContentBlock.Paragraph) {
                        val nxt = (blocks[bi + 1] as ContentBlock.Paragraph).text.replace(dcRx) {
                            it.value.replace(
                                Regex("\\s+"), ""
                            )
                        }
                        tx = tx.dropLast(1) + nxt
                        blocks.removeAt(bi + 1)
                        blockYs.removeAt(bi + 1)
                    }
                    blocks[bi] = cur.copy(text = tx)
                }
                bi++
            }
            val tocRx =
                Regex("^(.{4,90}?)\\s*(?:[\u00B7\u2022.\\-\u2013\u2014\u2026]{1,}|\\s{2,})\\s*(\\d{1,4})\\s*$")
            val maxPg = doc.numberOfPages
            val realToc = if (page1 <= 25) PdfReflowEngine.loadToc(ctx, uri) else emptyList()
            val parsedToc = blocks.map { b ->
                val tx = (b as? ContentBlock.Heading)?.label
                    ?: (b as? ContentBlock.Paragraph)?.text.orEmpty()
                tocRx.matchEntire(tx)
                    ?.let { it.groupValues[1].trim() to it.groupValues[2].toIntOrNull() }
            }
            val mBox = pg.mediaBox ?: box
            val annLinks = runCatching {
                pg.annotations.filterIsInstance<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink>()
                    .mapNotNull { ann ->
                        val rawD = ann.destination
                            ?: (ann.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                        val d =
                            if (rawD is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination) runCatching {
                                doc.documentCatalog?.findNamedDestinationPage(rawD)
                            }.getOrNull() else rawD
                        val pdPg =
                            d as? com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
                        val pNum = pdPg?.page?.let { doc.pages.indexOf(it) + 1 }
                            ?: pdPg?.pageNumber?.let { if (it >= 0) it + 1 else -1 } ?: -1
                        if (pNum > page1) (mBox.upperRightY - (ann.rectangle.lowerLeftY + ann.rectangle.upperRightY) * 0.5f) to pNum else null
                    }
            }.getOrDefault(emptyList())
            val minPg = parsedToc.mapNotNull { it?.second }.minOrNull() ?: 0
            var off = if (minPg in 1..page1) page1 else 0
            var offVerified = false
            val validToc = parsedToc.filterNotNull()
            val fwdReal = realToc.filter { it.page > page1 }
            if (fwdReal.isNotEmpty() && validToc.isNotEmpty()) {
                for (vt in validToc) {
                    val pn = vt.second ?: continue
                    val core = vt.first.replace(
                        Regex(
                            "^(?:(?:CHAPTER|PART|SECTION|BOOK)\\s+)?(?:ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|THIRTEEN|FOURTEEN|FIFTEEN|SIXTEEN|SEVENTEEN|EIGHTEEN|NINETEEN|TWENTY|[IVXLCDM]{1,6}|\\d+)[.:\\s-]+",
                            RegexOption.IGNORE_CASE
                        ), ""
                    ).trim()
                    val hit = fwdReal.firstOrNull { rt ->
                        rt.title.equals(
                            vt.first, true
                        ) || (core.length >= 4 && rt.title.contains(core, true))
                    }?.page
                    if (hit != null && hit > pn) {
                        off = hit - pn
                        offVerified = true
                        break
                    }
                }
            }
            // Printed TOCs number from body page 1; scan ahead up to 25 pages to find the PDF page offset
            if (!offVerified && minPg == 1 && validToc.isNotEmpty()) {
                val probeWords = validToc.first().first.replace(
                    Regex(
                        "^(?:(?:CHAPTER|PART|SECTION|BOOK)\\s+)?(?:ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|THIRTEEN|FOURTEEN|FIFTEEN|SIXTEEN|SEVENTEEN|EIGHTEEN|NINETEEN|TWENTY|[IVXLCDM]{1,6}|\\d+)[.:\\s-]+",
                        RegexOption.IGNORE_CASE
                    ), ""
                ).trim().take(24)
                if (probeWords.length >= 4) {
                    val ps = PDFTextStripper()
                    for (cand in (page1 + 1)..minOf(maxPg, page1 + 25)) {
                        ps.startPage = cand
                        ps.endPage = cand
                        val tx = runCatching { ps.getText(doc) }.getOrDefault("")
                        if (tx.length > 250 && tx.contains(probeWords, true)) {
                            off = cand - 1
                            break
                        }
                    }
                }
            }
            val tocHits = parsedToc.mapIndexed { idx, pt ->
                val lbl = pt?.first ?: return@mapIndexed null
                val pn = pt.second ?: return@mapIndexed null
                val yB = blockYs.getOrElse(idx) { -1f }
                val byAnn = if (yB > 0f) annLinks.minByOrNull { abs(it.first - yB) }
                    ?.takeIf { abs(it.first - yB) < 28f }?.second else null
                val coreL = lbl.replace(
                    Regex(
                        "^(?:(?:CHAPTER|PART|SECTION|BOOK)\\s+)?(?:ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|THIRTEEN|FOURTEEN|FIFTEEN|SIXTEEN|SEVENTEEN|EIGHTEEN|NINETEEN|TWENTY|[IVXLCDM]{1,6}|\\d+)[.:\\s-]+",
                        RegexOption.IGNORE_CASE
                    ), ""
                ).trim()
                val hit = byAnn ?: realToc.firstOrNull {
                    it.page > page1 && (it.title.trim()
                        .equals(lbl, true) || (coreL.length >= 4 && it.title.trim()
                        .contains(coreL, true)))
                }?.page
                hit ?: (pn + off).takeIf { it in (page1 + 1)..maxPg }
            }
            if (tocHits.count { it != null } >= 2) {
                for (idx in blocks.indices) {
                    val lp = tocHits[idx] ?: continue
                    blocks[idx] = when (val b = blocks[idx]) {
                        is ContentBlock.Heading -> b.copy(linkPage = lp)
                        is ContentBlock.Paragraph -> b.copy(linkPage = lp)
                        else -> b
                    }
                }
            }
            PageData(pgW, pgH, runs, blocks, blockYs, false)
        } ?: return null
        if (pd.nativeFallback) return PdfReflowEngine.renderNativePage(ctx, uri, page1)
        val arts = extractArtworks(ctx, uri, page1, pd.pgW, pd.pgH, pd.runs)
        var insIdx = 0
        for ((midY, bmp) in arts) {
            val tgt =
                pd.blockYs.indexOfFirst { it > midY }.let { if (it < 0) pd.blocks.size else it }
            val pos = tgt.coerceAtLeast(insIdx)
            pd.blocks.add(pos, ContentBlock.Illustration(bmp))
            pd.blockYs.add(pos, midY)
            insIdx = pos + 1
        }
        return ReflowPage(page1, pd.blocks, false)
    }

    // Renders the page, erases all known text boxes, and flood-fills remaining ink clusters to crop illustrations
    private fun extractArtworks(
        ctx: Context, uri: Uri, page1: Int, pgW: Float, pgH: Float, runs: List<SpanRun>
    ): List<Pair<Float, Bitmap>> {
        val out = mutableListOf<Pair<Float, Bitmap>>()
        runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { ren ->
                    if (page1 !in 1..ren.pageCount) return@use
                    ren.openPage(page1 - 1).use { rp ->
                        val w = 1080
                        val h = (1080f * rp.height / rp.width.coerceAtLeast(1)).toInt()
                            .coerceIn(100, 3200)
                        val full = createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            full.eraseColor(Color.WHITE)
                            rp.render(full, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val rowBuf = IntArray(w)
                            val gw = 54
                            val gh = 72
                            val ink = BooleanArray(gw * gh)
                            val mask = full.copy(Bitmap.Config.ARGB_8888, true)
                            try {
                                val cv = Canvas(mask)
                                val wp = Paint().apply { color = Color.WHITE }
                                cv.drawRect(0f, 0f, w.toFloat(), h * 0.05f, wp)
                                cv.drawRect(0f, h * 0.94f, w.toFloat(), h.toFloat(), wp)
                                for (r in runs) cv.drawRect(
                                    ((r.x0 - 6f) / pgW) * w,
                                    ((r.y - r.h - 4f) / pgH) * h,
                                    ((r.x1 + 6f) / pgW) * w,
                                    ((r.y + 5f) / pgH) * h,
                                    wp
                                )
                                for (gy in 0 until gh) {
                                    val y0 = gy * h / gh
                                    val y1 = (gy + 1) * h / gh
                                    val cellHits = IntArray(gw)
                                    for (yy in y0 until y1 step 3) {
                                        mask.getPixels(rowBuf, 0, w, 0, yy, w, 1)
                                        for (gx in 0 until gw) {
                                            val x0 = gx * w / gw
                                            val x1 = (gx + 1) * w / gw
                                            var xx = x0
                                            while (xx < x1) {
                                                val c = rowBuf[xx]
                                                if ((c shr 16 and 0xff) < 225 || (c shr 8 and 0xff) < 225 || (c and 0xff) < 225) cellHits[gx]++
                                                xx += 3
                                            }
                                        }
                                    }
                                    for (gx in 0 until gw) if (cellHits[gx] >= 2) ink[gy * gw + gx] =
                                        true
                                }
                            } finally {
                                mask.recycle()
                            }
                            val vis = BooleanArray(gw * gh)
                            val boxes = mutableListOf<Rect>()
                            for (i in ink.indices) if (ink[i] && !vis[i]) {
                                val q = ArrayDeque<Int>()
                                q.add(i)
                                vis[i] = true
                                var minX = gw
                                var maxX = 0
                                var minY = gh
                                var maxY = 0
                                var cells = 0
                                while (q.isNotEmpty()) {
                                    val cur = q.removeFirst()
                                    val cx = cur % gw
                                    val cy = cur / gw
                                    cells++
                                    minX = min(minX, cx)
                                    maxX = max(maxX, cx)
                                    minY = min(minY, cy)
                                    maxY = max(maxY, cy)
                                    for (dy in -1..1) for (dx in -1..1) {
                                        val nx = cx + dx
                                        val ny = cy + dy
                                        if (nx in 0 until gw && ny in 0 until gh) {
                                            val ni = ny * gw + nx
                                            if (ink[ni] && !vis[ni]) {
                                                vis[ni] = true
                                                q.add(ni)
                                            }
                                        }
                                    }
                                }
                                if (cells >= 3 && (maxX - minX >= 2 || maxY - minY >= 2)) boxes.add(
                                    Rect(
                                        ((minX * w / gw) - 2).coerceAtLeast(0),
                                        ((minY * h / gh) - 2).coerceAtLeast(0),
                                        (((maxX + 1) * w / gw) + 2).coerceAtMost(w),
                                        (((maxY + 1) * h / gh) + 2).coerceAtMost(h)
                                    )
                                )
                            }
                            for (bx in boxes.sortedWith(
                                compareBy({ it.top / (h / 12) }, { it.left })
                            )) if (bx.width() > 48 && bx.height() > 28) {
                                var tY = bx.top
                                var bY = bx.bottom
                                fun rowBlank(yy: Int): Boolean {
                                    full.getPixels(rowBuf, 0, w, 0, yy, w, 1)
                                    for (xx in bx.left until bx.right) {
                                        val c = rowBuf[xx]
                                        if ((c shr 16 and 0xff) < 235 || (c shr 8 and 0xff) < 235 || (c and 0xff) < 235) return false
                                    }
                                    return true
                                }
                                for (dy in 1..min(
                                    36, (bY - tY) / 3
                                )) if (rowBlank(tY + dy) && rowBlank(tY + dy + 1)) {
                                    tY += dy + 1
                                    break
                                }
                                for (dy in 1..min(
                                    36, (bY - tY) / 3
                                )) if (rowBlank(bY - 1 - dy) && rowBlank(bY - 2 - dy)) {
                                    bY -= dy + 1
                                    break
                                }
                                if (bY - tY > 24) out.add(
                                    ((tY.toFloat() / h) * pgH) to Bitmap.createBitmap(
                                        full, bx.left, tY, bx.width(), bY - tY
                                    )
                                )
                            }
                        } finally {
                            full.recycle()
                        }
                    }
                }
            }
        }
        return out
    }
}