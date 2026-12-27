package com.oleather.app.engine

import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache

internal object ViewportPaginater {
    data class Result(
        val book: LoadedBook, val pageMap: IntArray, val anchorMap: Map<String, Int> = emptyMap()
    ) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Result && book == other.book && pageMap.contentEquals(other.pageMap) && anchorMap == other.anchorMap)

        override fun hashCode(): Int =
            31 * (31 * book.hashCode() + pageMap.contentHashCode()) + anchorMap.hashCode()
    }

    private val cache = LruCache<String, Result>(4)

    fun remapToc(
        toc: List<TocItem>, pm: IntArray, am: Map<String, Int> = emptyMap()
    ): List<TocItem> {
        if (pm.isEmpty() && am.isEmpty()) return toc
        return toc.map { t ->
            val a = t.anchor?.lowercase()
            val byA = if (a != null) {
                val base = a.substringAfterLast("/")
                val fileOnly = base.substringBefore("#")
                val frag = if (base.contains("#")) "#" + base.substringAfter("#") else ""
                am[a] ?: am[base] ?: (if (frag.isNotEmpty()) am[frag] else null)
                ?: (if (!a.contains("#") && fileOnly.isNotEmpty()) am[fileOnly] else null)
            } else {
                null
            }
            val np = byA ?: if (t.page in 1 until pm.size) pm[t.page] else t.page
            if (np > 0) t.copy(page = np) else t
        }
    }

    internal fun sliceSpans(spans: List<RichSpan>, from: Int, to: Int): List<RichSpan> {
        if (spans.isEmpty() || to <= from) return emptyList()
        return spans.mapNotNull { s ->
            val ns = maxOf(s.start, from) - from
            val ne = minOf(s.end, to) - from
            if (ne > ns) s.copy(start = ns, end = ne) else null
        }
    }

    fun paginate(
        key: String,
        pages: List<ReflowPage>,
        wPx: Int,
        hPx: Int,
        textPx: Float,
        lineMul: Float,
        clearTypeSpacingPx: Float = 0f,
        quotePadPx: Int = 0
    ): Result {
        if (wPx < 80 || hPx < 120 || pages.isEmpty()) {
            return Result(LoadedBook(pages.size.coerceAtLeast(1), pages), IntArray(0))
        }
        cache.get(key)?.let { return it }
        val lsEm = if (textPx > 0f) clearTypeSpacingPx / textPx else 0f
        val tp = TextPaint().apply {
            textSize = textPx
            letterSpacing = lsEm
        }
        val hp = TextPaint().apply {
            textSize = textPx * 1.22f
            isFakeBoldText = true
            letterSpacing = lsEm
        }
        val gapPx = (textPx * 0.62f).toInt()

        fun measure(s: String, pt: TextPaint, padPx: Int = 0): StaticLayout {
            val availW = (wPx - padPx).coerceAtLeast(48)
            return StaticLayout.Builder.obtain(s, 0, s.length, pt, availW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, lineMul)
                .setIncludePad(false)
                .build()
        }

        val maxOld = pages.maxOfOrNull { it.pageNumber } ?: pages.size
        val pm = IntArray(maxOld + 1)
        val out = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var usedH = 0

        fun flush() {
            if (cur.isNotEmpty()) {
                out.add(ReflowPage(out.size + 1, cur.toList()))
                cur.clear()
                usedH = 0
            }
        }

        for ((pgNum, blks, isScan) in pages) {
            var mappedPg = false
            fun markPg() {
                if (!mappedPg && pgNum in 1 until pm.size && pm[pgNum] == 0) {
                    pm[pgNum] = out.size + 1
                    mappedPg = true
                }
            }

            for (b in blks) {
                when (b) {
                    is ContentBlock.Illustration -> {
                        val ratio = b.bitmap.height.toFloat() / b.bitmap.width.coerceAtLeast(1)
                        val ih = (ratio * wPx).toInt().coerceIn(24, hPx)
                        if (ih >= (hPx * 0.55f).toInt()) {
                            flush()
                            markPg()
                            out.add(ReflowPage(out.size + 1, listOf(b), isScan))
                        } else {
                            if (usedH + ih > hPx && cur.isNotEmpty()) flush()
                            markPg()
                            cur.add(b)
                            usedH += ih + gapPx
                        }
                    }

                    is ContentBlock.Heading -> {
                        var rem = b.label
                        var first = true
                        while (rem.isNotEmpty()) {
                            val sl = measure(rem, hp)
                            val avail = (hPx - usedH).coerceAtLeast(0)
                            if (sl.height <= avail) {
                                markPg()
                                cur.add(
                                    if (first) b else b.copy(
                                        label = rem, anchors = emptyList()
                                    )
                                )
                                usedH += sl.height + gapPx
                                break
                            }
                            var fitL = 0
                            while (fitL < sl.lineCount && sl.getLineBottom(fitL) <= avail) {
                                fitL++
                            }
                            if (fitL <= 0) {
                                if (cur.isNotEmpty()) {
                                    flush()
                                    continue
                                } else {
                                    fitL = 1
                                }
                            }
                            val cut = sl.getLineEnd(fitL - 1).coerceIn(1, rem.length)
                            val head = rem.substring(0, cut).trimEnd()
                            if (head.isNotEmpty()) {
                                markPg()
                                cur.add(
                                    if (first) b.copy(label = head) else b.copy(
                                        label = head, anchors = emptyList()
                                    )
                                )
                            }
                            flush()
                            val adv =
                                cut + rem.substring(cut).takeWhile { it.isWhitespace() }.length
                            rem = rem.substring(adv)
                            first = false
                        }
                    }

                    is ContentBlock.Paragraph -> {
                        var rem = b.text
                        var off = 0
                        var first = true
                        val pad = if (b.isQuote) quotePadPx else 0
                        while (rem.isNotEmpty()) {
                            val sl = measure(rem, tp, pad)
                            val avail = (hPx - usedH).coerceAtLeast(0)
                            if (sl.height <= avail) {
                                markPg()
                                val blk = if (first) b else {
                                    b.copy(
                                        text = rem,
                                        spans = sliceSpans(b.spans, off, off + rem.length),
                                        dropCap = false,
                                        anchors = emptyList()
                                    )
                                }
                                cur.add(blk)
                                usedH += sl.height + gapPx
                                break
                            }
                            var fitL = 0
                            while (fitL < sl.lineCount && sl.getLineBottom(fitL) <= avail) {
                                fitL++
                            }
                            if (fitL <= 0) {
                                if (cur.isNotEmpty()) {
                                    flush()
                                    continue
                                } else {
                                    fitL = 1
                                }
                            }
                            val cut = sl.getLineEnd(fitL - 1).coerceIn(1, rem.length)
                            val head = rem.substring(0, cut).trimEnd()
                            if (head.isNotEmpty()) {
                                markPg()
                                val blk = b.copy(
                                    text = head,
                                    spans = sliceSpans(b.spans, off, off + head.length),
                                    dropCap = first && b.dropCap,
                                    anchors = if (first) b.anchors else emptyList()
                                )
                                cur.add(blk)
                            }
                            flush()
                            val adv: Int =
                                cut + rem.substring(cut).takeWhile { it.isWhitespace() }.length
                            off += adv
                            rem = rem.substring(adv)
                            first = false
                        }
                    }
                }
            }
        }
        flush()

        val anchorToPage = HashMap<String, Int>()
        for ((tPgNum, tBlks) in out) {
            for (bl in tBlks) {
                val ancs = when (bl) {
                    is ContentBlock.Heading -> bl.anchors
                    is ContentBlock.Paragraph -> bl.anchors
                    is ContentBlock.Illustration -> bl.anchors
                }
                for (a in ancs) {
                    val al = a.lowercase()
                    anchorToPage.putIfAbsent(al, tPgNum)
                    val sl = al.substringAfterLast("/")
                    if (sl.isNotEmpty()) anchorToPage.putIfAbsent(sl, tPgNum)
                }
            }
        }

        fun mapLp(fp: Int?, tgt: String?): Int? {
            if (tgt != null) {
                val tl = tgt.lowercase()
                anchorToPage[tl]?.let { return it }
                anchorToPage[tl.substringAfterLast("/")]?.let { return it }
            }
            return if (fp != null && fp in 1 until pm.size && pm[fp] > 0) pm[fp] else fp
        }

        val mapped = out.map { p ->
            p.copy(blocks = p.blocks.map { bl ->
                when (bl) {
                    is ContentBlock.Heading -> bl.copy(linkPage = mapLp(bl.linkPage, bl.linkTarget))
                    is ContentBlock.Paragraph -> bl.copy(
                        linkPage = mapLp(
                            bl.linkPage, bl.linkTarget
                        ), spans = bl.spans.map { sp ->
                            sp.copy(
                                linkPage = mapLp(
                                    sp.linkPage, sp.linkTarget
                                )
                            )
                        })

                    else -> bl
                }
            })
        }

        val res = Result(LoadedBook(mapped.size.coerceAtLeast(1), mapped), pm, anchorToPage)
        cache.put(key, res)
        return res
    }
}
