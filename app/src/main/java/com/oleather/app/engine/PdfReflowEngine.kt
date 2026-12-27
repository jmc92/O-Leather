package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.core.graphics.createBitmap
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object PdfReflowEngine {
    private val SPACED_CAP = Regex("^(?:[A-Z0-9]\\s+){3,}[A-Z0-9]$")
    private val CHAP_WORD = Regex(
        "^(CHAPTER|PART|BOOK|SECTION|PROLOGUE|EPILOGUE)(ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN|ELEVEN|TWELVE|\\d+|[IVXLCDM]+)$",
        RegexOption.IGNORE_CASE
    )
    private val PAGE_NUM =
        Regex("^[\\s\\u2022*\\-\\u2013\\u2014]*\\d+[\\s\\u2022*\\-\\u2013\\u2014]*$")

    private fun cleanHeader(s: String): String {
        val c = if (SPACED_CAP.matches(s.trim())) s.trim().replace(Regex("\\s+"), "") else s.trim()
        return CHAP_WORD.replace(c) { it.groupValues[1] + " " + it.groupValues[2] }
    }

    private class ArtworkBoxFinder(pg: PDPage) : PDFGraphicsStreamEngine(pg) {
        val rects = mutableListOf<android.graphics.RectF>()
        private var px0 = Float.MAX_VALUE
        private var py0 = Float.MAX_VALUE
        private var px1 = 0f
        private var py1 = 0f
        private fun addRect(x0: Float, y0: Float, x1: Float, y1: Float) {
            if (x1 - x0 > 28f && y1 - y0 > 28f) rects.add(android.graphics.RectF(x0, y0, x1, y1))
        }

        override fun drawImage(pdImage: PDImage) {
            val m = graphicsState.currentTransformationMatrix
            addRect(
                m.translateX,
                m.translateY,
                m.translateX + abs(m.scalingFactorX),
                m.translateY + abs(m.scalingFactorY)
            )
        }

        override fun appendRectangle(
            p0: android.graphics.PointF,
            p1: android.graphics.PointF,
            p2: android.graphics.PointF,
            p3: android.graphics.PointF
        ) {
            val xs = floatArrayOf(p0.x, p1.x, p2.x, p3.x)
            val ys = floatArrayOf(p0.y, p1.y, p2.y, p3.y)
            px0 = min(px0, xs.min())
            py0 = min(py0, ys.min())
            px1 = max(px1, xs.max())
            py1 = max(py1, ys.max())
        }

        override fun moveTo(x: Float, y: Float) {
            px0 = min(px0, x)
            py0 = min(py0, y)
            px1 = max(px1, x)
            py1 = max(py1, y)
        }

        override fun lineTo(x: Float, y: Float) {
            px0 = min(px0, x)
            py0 = min(py0, y)
            px1 = max(px1, x)
            py1 = max(py1, y)
        }

        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            moveTo(x1, y1)
            moveTo(x2, y2)
            moveTo(x3, y3)
        }

        override fun getCurrentPoint() = android.graphics.PointF(px1, py1)
        override fun closePath() {}
        override fun clip(w: Path.FillType) {}
        override fun fillAndStrokePath(w: Path.FillType) = endPath()
        override fun shadingFill(s: COSName) {}
        override fun strokePath() = endPath()
        override fun fillPath(w: Path.FillType) = endPath()
        override fun endPath() {
            if (px1 > px0) addRect(px0, py0, px1, py1)
            px0 = Float.MAX_VALUE
            py0 = Float.MAX_VALUE
            px1 = 0f
            py1 = 0f
        }
    }

    private val cache = object : android.util.LruCache<String, ReflowPage>(48 * 1024) {
        override fun sizeOf(key: String, value: ReflowPage): Int = (value.blocks.sumOf {
            (it as? ContentBlock.Illustration)?.bitmap?.allocationByteCount ?: 512
        } / 1024).coerceAtLeast(4)
    }
    private val pageCountCache = android.util.LruCache<String, Int>(16)
    private val lock = Any()
    private val nativeLock = Any()
    private var openUri: String? = null
    private var openDoc: PDDocument? = null
    private var nativeUri: String? = null
    private var nativePfd: android.os.ParcelFileDescriptor? = null
    private var nativeRen: PdfRenderer? = null
    fun closeDocument() {
        synchronized(lock) {
            runCatching { openDoc?.close() }
            openDoc = null
            openUri = null
            cache.evictAll()
        }
        synchronized(nativeLock) {
            runCatching { nativeRen?.close() }
            runCatching { nativePfd?.close() }
            nativeRen = null
            nativePfd = null
            nativeUri = null
        }
    }

    private fun rendererFor(ctx: Context, uri: Uri): PdfRenderer? {
        if (nativeUri == uri.toString() && nativeRen != null) return nativeRen
        runCatching { nativeRen?.close() }
        runCatching { nativePfd?.close() }
        nativeRen = null
        nativePfd = null
        nativeUri = null
        val pfd = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            ?: return null
        val ren = runCatching { PdfRenderer(pfd) }.getOrNull()
        if (ren == null) {
            runCatching { pfd.close() }
            return null
        }
        nativePfd = pfd
        nativeRen = ren
        nativeUri = uri.toString()
        return ren
    }

    internal fun <T> withDocument(ctx: Context, uri: Uri, block: (PDDocument) -> T): T? =
        synchronized(lock) {
            val doc = docFor(ctx, uri) ?: return@synchronized null
            block(doc)
        }

    private fun docFor(ctx: Context, uri: Uri): PDDocument? {
        if (openUri == uri.toString() && openDoc != null) return openDoc
        runCatching { openDoc?.close() }
        openDoc = runCatching {
            ctx.contentResolver.openInputStream(uri)
                ?.use { PDDocument.load(it, MemoryUsageSetting.setupMixed(24L * 1024 * 1024)) }
        }.getOrNull()
        openUri = if (openDoc != null) uri.toString() else null
        return openDoc
    }

    private val TRAIL_PG =
        Regex("\\s*(?:\\.{2,}|…|\\s{2,})\\s*(?:[ivxlcdm]+|\\d+)\\s*$", RegexOption.IGNORE_CASE)
    private val ROMAN_ONLY = Regex("^[ivxlcdm]+$", RegexOption.IGNORE_CASE)
    fun peekCached(uri: Uri, page1: Int, beforeReflow: Boolean): ReflowPage? = if (beforeReflow) {
        cache.get(uri.toString() + "|HD|" + page1) ?: cache.get(uri.toString() + "|N|" + page1)
    } else {
        cache.get(uri.toString() + "|R3|" + page1)
    }

    fun prefetch(ctx: Context, uri: Uri, page1: Int) {
        if (page1 < 1) return
        val k = uri.toString() + "|R3|" + page1
        if (cache.get(k) != null) return
        runCatching {
            synchronized(lock) {
                val doc = docFor(ctx, uri) ?: return
                if (page1 <= doc.numberOfPages && cache.get(k) == null) cache.put(
                    k, extractPage(ctx, uri, doc, page1)
                )
            }
        }
    }

    fun prefetchNative(ctx: Context, uri: Uri, page1: Int, targetW: Int = 1080) {
        val tot = pageCountCache.get(uri.toString()) ?: return
        if (page1 !in 1..tot) return
        val tag = if (targetW > 1200) "|HD|" else "|N|"
        if (cache.get(uri.toString() + tag + page1) != null) return
        runCatching { renderNativeWindow(ctx, uri, page1, targetW) }
    }

    private fun loadSingleReflow(ctx: Context, uri: Uri, page1: Int): LoadedBook =
        synchronized(lock) {
            val doc = docFor(ctx, uri) ?: return@synchronized renderNativeWindow(ctx, uri, page1)
            val tot = doc.numberOfPages.coerceAtLeast(1)
            val p = page1.coerceIn(1, tot)
            val k = uri.toString() + "|R3|" + p
            val pg = cache.get(k) ?: extractPage(ctx, uri, doc, p).also { cache.put(k, it) }
            LoadedBook(tot, listOf(pg))
        }

    fun loadToc(ctx: Context, uri: Uri): List<TocItem> = synchronized(lock) {
        val doc = docFor(ctx, uri) ?: return@synchronized emptyList()
        val out = mutableListOf<TocItem>()
        fun resolveDest(rawD: Any?): Int {
            val d =
                if (rawD is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination) runCatching {
                    doc.documentCatalog?.findNamedDestinationPage(rawD)
                }.getOrNull() else rawD
            val pd =
                d as? com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
                    ?: return -1
            pd.page?.let {
                val i = doc.pages.indexOf(it)
                if (i >= 0) return i + 1
            }
            val pn = pd.pageNumber
            return if (pn >= 0) pn + 1 else -1
        }

        fun walk(
            node: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode?,
            depth: Int
        ) {
            var cur = node?.firstChild
            while (cur != null) {
                val idx = resolveDest(
                    cur.destination
                        ?: (cur.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                )
                val rawT = cur.title?.trim() ?: ""
                val cleanT = TRAIL_PG.replace(rawT, "").trim()
                if (idx > 0 && cleanT.isNotEmpty() && !ROMAN_ONLY.matches(cleanT)) out.add(
                    TocItem(
                        ("  ".repeat(
                            depth.coerceAtMost(2)
                        )) + cleanT, idx
                    )
                )
                walk(cur, depth + 1)
                cur = cur.nextSibling
            }
        }
        walk(doc.documentCatalog?.documentOutline, 0)
        if (out.isEmpty()) {
            val scanMax = minOf(15, doc.numberOfPages)
            val seenPgs = LinkedHashMap<Int, StringBuilder>()
            for (p1 in 1..scanMax) {
                val pg = doc.getPage(p1 - 1)
                val box = pg.cropBox ?: pg.mediaBox
                val links = runCatching {
                    pg.annotations.filterIsInstance<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink>()
                        .mapNotNull { ann ->
                            val destP = resolveDest(
                                ann.destination
                                    ?: (ann.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                            )
                            if (destP > p1) (ann.rectangle to destP) else null
                        }
                        .sortedByDescending { it.first.upperRightY }
                }.getOrDefault(emptyList())
                if (links.size >= 3) {
                    val stripper = com.tom_roush.pdfbox.text.PDFTextStripperByArea()
                    links.forEachIndexed { i, (rc, _) ->
                        val yTop = box.upperRightY - rc.upperRightY - 2f
                        stripper.addRegion(
                            "r$i", android.graphics.RectF(
                                rc.lowerLeftX - 4f, yTop, rc.upperRightX + 4f, yTop + rc.height + 4f
                            )
                        )
                    }
                    runCatching { stripper.extractRegions(pg) }
                    links.forEachIndexed { i, (_, destP) ->
                        val rawLbl =
                            runCatching { stripper.getTextForRegion("r$i") }.getOrDefault("")
                                .replace(Regex("\\s+"), " ")
                                .trim()
                        val cleanLbl = TRAIL_PG.replace(rawLbl, "").trim()
                        if (cleanLbl.isNotEmpty()) {
                            val sb = seenPgs.getOrPut(destP) { StringBuilder() }
                            if (sb.isNotEmpty()) sb.append(" ")
                            sb.append(cleanLbl)
                        }
                    }
                } else if (seenPgs.isNotEmpty()) break
            }
            seenPgs.forEach { (destP, sb) -> out.add(TocItem(sb.toString().trim(), destP)) }
        }
        out
    }

    fun loadWindow(ctx: Context, uri: Uri, centerPage1: Int): LoadedBook =
        loadSingleReflow(ctx, uri, centerPage1)

    private data class LineInfo(
        val y: Float,
        val topY: Float,
        val maxH: Float,
        val bold: Boolean,
        val align: Int,
        var text: String
    )

    private fun extractPage(ctx: Context, uri: Uri, doc: PDDocument, page1: Int): ReflowPage {
        val pg = doc.getPage(page1 - 1)
        val box = pg.cropBox ?: pg.mediaBox
        val pgW = box.width
        val pgH = box.height
        val offX = box.lowerLeftX
        val raw = mutableListOf<LineInfo>()
        val st = object : PDFTextStripper() {
            override fun writeString(t: String, pos: List<TextPosition>) {
                if (t.isNotBlank() && pos.isNotEmpty()) {
                    val y = pos[0].yDirAdj
                    val h = pos.maxOf { it.heightDir }
                    val b = pos.any {
                        val fn = it.font?.name ?: ""
                        val fd = it.font?.fontDescriptor
                        fn.contains("Bold", true) || fn.contains(
                            "Semi", true
                        ) || fn.contains("Demi", true) || fn.contains("Heavy", true) || fn.contains(
                            "Black", true
                        ) || fn.endsWith("-Bd", true) || (fd?.fontWeight
                            ?: 400f) >= 550f || (fd?.stemV ?: 0f) >= 110f
                    }
                    val lm = pos.first().xDirAdj - offX
                    val rm = pgW - (pos.last().xDirAdj + pos.last().widthDirAdj - offX)
                    val al = when {
                        abs(lm - rm) <= pgW * 0.032f && lm > pgW * 0.13f -> 1
                        rm < pgW * 0.12f && lm > pgW * 0.52f -> 2
                        else -> 0
                    }
                    raw.add(LineInfo(y, y - h, h, b, al, t.trim()))
                }
            }
        }
        st.startPage = page1
        st.endPage = page1
        st.getText(doc)
        val linkMap = mutableListOf<Pair<Float, Int>>()
        runCatching {
            pg.annotations.filterIsInstance<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink>()
                .forEach { ann ->
                    val rawD = ann.destination
                        ?: (ann.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                    val d =
                        if (rawD is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination) runCatching {
                            doc.documentCatalog?.findNamedDestinationPage(rawD)
                        }.getOrNull() else rawD
                    val pdPg =
                        d as? com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
                    val pNum = pdPg?.page?.let {
                        val idx = doc.pages.indexOf(it)
                        if (idx >= 0) idx + 1 else null
                    } ?: pdPg?.pageNumber?.let { if (it >= 0) it + 1 else null } ?: -1
                    if (pNum > 0) {
                        val mBox = pg.mediaBox ?: box
                        val yMid =
                            mBox.upperRightY - (ann.rectangle.lowerLeftY + ann.rectangle.upperRightY) * 0.5f
                        linkMap.add(yMid to pNum)
                    }
                }
        }
        val filtered =
            raw.filter { !PAGE_NUM.matches(it.text) && it.y > pgH * 0.05f && it.y < pgH * 0.94f }
                .toMutableList()
        val drops =
            filtered.filter { it.text.length == 1 && it.text[0].isLetter() && it.maxH > 18f }
        drops.forEach { d ->
            val target = filtered.filter { it !== d && it.text.length > 2 }
                .minByOrNull { abs(it.topY - d.topY) }
            if (target != null && abs(target.topY - d.topY) < 18f) {
                target.text = d.text + target.text
                filtered.remove(d)
            }
        }
        val lines = filtered.sortedBy { it.y }
        if (lines.sumOf { it.text.length } < 20) return renderNativePage(ctx, uri, page1)
        val medH = lines.map { it.maxH }.sorted().let { if (it.isEmpty()) 12f else it[it.size / 2] }
        val blocks = mutableListOf<ContentBlock>()
        val buf = StringBuilder()
        var lastY = -1f
        var curBold = false
        var curAlign = 0
        for (ln in lines) {
            val txt = cleanHeader(ln.text)
            if (txt.isBlank()) continue
            val isBold = ln.bold || ln.maxH > medH * 1.15f
            val isHead =
                (ln.maxH > medH * 1.18f || (isBold && ln.align == 1)) && txt.length < 72 && !txt.endsWith(
                    "."
                )
            if (isHead) {
                if (buf.isNotEmpty()) {
                    val lp = linkMap.minByOrNull { abs(it.first - lastY) }
                        ?.takeIf { abs(it.first - lastY) < 32f }?.second
                    blocks.add(ContentBlock.Paragraph(buf.toString().trim(), curBold, curAlign, lp))
                    buf.clear()
                }
                val lp = linkMap.minByOrNull { abs(it.first - ln.y) }
                    ?.takeIf { abs(it.first - ln.y) < 32f }?.second
                blocks.add(ContentBlock.Heading(txt, true, ln.align, lp))
            } else if (lastY > 0f && abs(ln.y - lastY) < 4f && buf.isNotEmpty()) {
                if (buf.isNotEmpty() && buf[buf.length - 1] == '-') {
                    buf.setLength(buf.length - 1)
                    buf.append(txt)
                } else {
                    buf.append(" ")
                    buf.append(txt)
                }
            } else if ((lastY > 0f && abs(ln.y - lastY) > 18f || (ln.bold || ln.maxH > medH * 1.15f) != curBold || (curAlign == 1 && ln.align != 1)) && buf.isNotEmpty()) {
                val lp = linkMap.minByOrNull { abs(it.first - lastY) }
                    ?.takeIf { abs(it.first - lastY) < 32f }?.second
                blocks.add(ContentBlock.Paragraph(buf.toString().trim(), curBold, curAlign, lp))
                buf.clear()
                buf.append(txt)
                curBold = ln.bold || ln.maxH > medH * 1.15f
                curAlign = ln.align
            } else {
                if (buf.isEmpty()) {
                    curBold = ln.bold || ln.maxH > medH * 1.15f
                    curAlign = if (ln.align == 2) 0 else ln.align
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
        if (buf.isNotEmpty()) {
            val lp = linkMap.minByOrNull { abs(it.first - lastY) }
                ?.takeIf { abs(it.first - lastY) < 32f }?.second
            blocks.add(ContentBlock.Paragraph(buf.toString().trim(), curBold, curAlign, lp))
        }
        val finder = ArtworkBoxFinder(pg)
        runCatching { finder.processPage(pg) }
        val artRects =
            finder.rects.filter { (it.width() > 85f || it.height() > 85f) && it.width() < pgW * 0.92f && it.height() < pgH * 0.75f }
        val rem = artRects.toMutableList()
        val clusters = mutableListOf<android.graphics.RectF>()
        while (rem.isNotEmpty()) {
            val seed = rem.maxBy { it.width() * it.height() }
            rem.remove(seed)
            val box = android.graphics.RectF(seed)
            var ch = true
            while (ch) {
                ch = false
                val it = rem.iterator()
                while (it.hasNext()) {
                    val r = it.next()
                    val exp = android.graphics.RectF(
                        box.left - 24f, box.top - 24f, box.right + 24f, box.bottom + 24f
                    )
                    if (android.graphics.RectF.intersects(exp, r)) {
                        box.union(r)
                        it.remove()
                        ch = true
                    }
                }
            }
            clusters.add(box)
        }
        val sortedClusters = clusters.sortedBy { pgH - it.bottom }

        data class CropBox(val l: Float, val t: Float, val r: Float, val b: Float, val midY: Float)

        val validBoxes = sortedClusters.mapNotNull { c ->
            var topPdf = pgH - (c.bottom + 8f)
            var botPdf = pgH - (c.top - 8f)
            for (ln in lines) {
                val lTop = ln.y - ln.maxH
                val lBot = ln.y + 3f
                if (lBot < (topPdf + botPdf) * 0.5f && lBot > topPdf) topPdf = lBot + 2f
                if (lTop > (topPdf + botPdf) * 0.5f && lTop < botPdf) botPdf = lTop - 2f
            }
            if (botPdf - topPdf < 28f) null else CropBox(
                (c.left - 8f) / pgW,
                topPdf / pgH,
                (c.right + 8f) / pgW,
                botPdf / pgH,
                (topPdf + botPdf) * 0.5f
            )
        }
        if (validBoxes.isNotEmpty()) runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { ren ->
                    if (page1 in 1..ren.pageCount) ren.openPage(page1 - 1).use { rPg ->
                        val w = 1080
                        val h = (1080f * rPg.height / rPg.width.coerceAtLeast(1)).toInt()
                            .coerceIn(1, 3200)
                        val full = createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            full.eraseColor(Color.WHITE)
                            rPg.render(full, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            var insIdx = 0
                            for (cb in validBoxes) {
                                val x0 = (w * cb.l.coerceIn(0f, 0.92f)).toInt()
                                val y0 = (h * cb.t.coerceIn(0f, 0.92f)).toInt()
                                val x1 =
                                    (w * cb.r.coerceIn(0.08f, 1f)).toInt().coerceAtLeast(x0 + 1)
                                val y1 =
                                    (h * cb.b.coerceIn(0.08f, 1f)).toInt().coerceAtLeast(y0 + 1)
                                if ((x1 - x0) > 60 && (y1 - y0) > 60) {
                                    var bmp: Bitmap? = null
                                    try {
                                        bmp = Bitmap.createBitmap(full, x0, y0, x1 - x0, y1 - y0)
                                        val textIdx = lines.indexOfFirst { it.y > cb.midY }
                                        val target =
                                            if (textIdx < 0) blocks.size else ((textIdx.toFloat() / lines.size.coerceAtLeast(
                                                1
                                            )) * blocks.size).toInt().coerceIn(0, blocks.size)
                                        blocks.add(
                                            target.coerceAtLeast(insIdx),
                                            ContentBlock.Illustration(bmp)
                                        )
                                        insIdx = target.coerceAtLeast(insIdx) + 1
                                        bmp = null
                                    } finally {
                                        bmp?.recycle()
                                    }
                                }
                            }
                        } finally {
                            full.recycle()
                        }
                    }
                }
            }
        }
        return ReflowPage(page1, blocks, false)
    }

    fun renderNativeWindow(
        ctx: Context, uri: Uri, centerPage1: Int, targetW: Int = 1080
    ): LoadedBook = synchronized(nativeLock) {
        val tag = if (targetW > 1200) "|HD|" else "|N|"
        val k = uri.toString() + tag + centerPage1
        cache.get(k)?.let {
            val ct = pageCountCache.get(uri.toString()) ?: 1
            if (ct > 1) return@synchronized LoadedBook(ct, listOf(it))
        }
        val r = rendererFor(ctx, uri) ?: return@synchronized LoadedBook(
            1, listOf(
                ReflowPage(
                    1,
                    listOf(ContentBlock.Paragraph("Unable to open PDF (file is empty or corrupted).")),
                    true
                )
            )
        )
        val total = r.pageCount.coerceAtLeast(1)
        pageCountCache.put(uri.toString(), total)
        val p = centerPage1.coerceIn(1, total)
        val out = r.openPage(p - 1).use { pg ->
            val rw = targetW.coerceIn(1, 2160)
            val rh =
                (rw.toFloat() * pg.height / pg.width.coerceAtLeast(1)).toInt().coerceIn(1, 4096)
            val b = createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.WHITE)
            pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            ReflowPage(
                p, listOf(ContentBlock.Illustration(b)), true
            ).also { cache.put(uri.toString() + tag + p, it) }
        }
        return@synchronized LoadedBook(total, listOf(out))
    }

    fun renderNativePage(ctx: Context, uri: Uri, page1: Int): ReflowPage =
        renderNativeWindow(ctx, uri, page1).pages.firstOrNull() ?: ReflowPage(
            page1, emptyList(), true
        )

    fun extractAllTextPages(ctx: Context, uri: Uri): List<ReflowPage> = synchronized(lock) {
        val doc = docFor(ctx, uri) ?: return@synchronized emptyList()
        val tot = doc.numberOfPages.coerceAtLeast(1)
        val st = PDFTextStripper()
        (1..tot).map { p1 ->
            cache.get(uri.toString() + "|R3|" + p1) ?: run {
                st.startPage = p1
                st.endPage = p1
                val tx = runCatching { st.getText(doc) }.getOrDefault("").trim()
                ReflowPage(
                    p1, if (tx.isEmpty()) emptyList() else listOf(ContentBlock.Paragraph(tx))
                )
            }
        }
    }
}