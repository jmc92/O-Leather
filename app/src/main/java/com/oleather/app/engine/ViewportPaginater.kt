package com.oleather.app.engine
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
internal object ViewportPaginater {
  data class Result(val book: LoadedBook, val pageMap: IntArray, val anchorMap: Map<String, Int> = emptyMap()); private val cache = LruCache<String, Result>(4); fun remapToc(toc: List<TocItem>, pm: IntArray, am: Map<String, Int> = emptyMap()): List<TocItem> = if (pm.isEmpty() && am.isEmpty()) toc else toc.map { t -> val a = t.anchor?.lowercase(); val byA = if (a != null) { val base = a.substringAfterLast("/"); val fileOnly = base.substringBefore("#"); val frag = if (base.contains("#")) "#" + base.substringAfter("#") else ""; am[a] ?: am[base] ?: (if (frag.isNotEmpty()) am[frag] else null) ?: (if (!a.contains("#") && fileOnly.isNotEmpty()) am[fileOnly] else null) } else null; val np = byA ?: if (t.page in 1 until pm.size) pm[t.page] else t.page; if (np > 0) t.copy(page = np) else t }; private fun sliceSpans(spans: List<RichSpan>, from: Int, to: Int): List<RichSpan> = if (spans.isEmpty() || to <= from) emptyList() else spans.mapNotNull { s -> val ns = maxOf(s.start, from) - from; val ne = minOf(s.end, to) - from; if (ne > ns) s.copy(start = ns, end = ne) else null }
  fun paginate(key: String, pages: List<ReflowPage>, wPx: Int, hPx: Int, textPx: Float, lineMul: Float): Result {
    if (wPx < 80 || hPx < 120 || pages.isEmpty()) return Result(LoadedBook(pages.size.coerceAtLeast(1), pages), IntArray(0))
    cache.get(key)?.let { return it }
    val tp = TextPaint().apply { textSize = textPx }
    val hp = TextPaint().apply { textSize = textPx * 1.22f; isFakeBoldText = true }
    val gapPx = (textPx * 0.62f).toInt()
    fun measure(s: String, pt: TextPaint): StaticLayout = StaticLayout.Builder.obtain(s, 0, s.length, pt, wPx).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, lineMul).setIncludePad(false).build()
    val maxOld = pages.maxOfOrNull { it.pageNumber } ?: pages.size; val pm = IntArray(maxOld + 1); val out = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var usedH = 0
    fun flush() { if (cur.isNotEmpty()) { out.add(ReflowPage(out.size + 1, cur.toList())); cur.clear(); usedH = 0 } }
    for (pg in pages) { var mappedPg = false; fun markPg() { if (!mappedPg && pg.pageNumber in 1 until pm.size && pm[pg.pageNumber] == 0) { pm[pg.pageNumber] = out.size + 1; mappedPg = true } };
      for (b in pg.blocks) {
        when (b) {
          is ContentBlock.Illustration -> { val ih = ((b.bitmap.height.toFloat() / b.bitmap.width.coerceAtLeast(1)) * wPx).toInt().coerceIn(24, hPx); if (ih >= (hPx * 0.55f).toInt()) { flush(); markPg(); out.add(ReflowPage(out.size + 1, listOf(b), pg.isScannedFallback)) } else { if (usedH + ih > hPx && cur.isNotEmpty()) flush(); markPg(); cur.add(b); usedH += ih + gapPx } }
          is ContentBlock.Heading -> {
            val bh = measure(b.label, hp).height + gapPx
            if (usedH + bh > hPx && cur.isNotEmpty()) flush()
            markPg(); cur.add(b); usedH += bh
          }
          is ContentBlock.Paragraph -> {
            var rem = b.text; var off = 0; var first = true
            while (rem.isNotEmpty()) {
              val sl = measure(rem, tp); val avail = (hPx - usedH).coerceAtLeast(0)
              if (sl.height <= avail) { markPg(); cur.add(if (first) b else b.copy(text = rem, spans = sliceSpans(b.spans, off, off + rem.length), dropCap = false)); usedH += sl.height + gapPx; break }
              var fitL = 0; while (fitL < sl.lineCount && sl.getLineBottom(fitL) <= avail) fitL++
              if (fitL <= 0) { if (cur.isNotEmpty()) { flush(); continue } else fitL = 1 }
              val cut = sl.getLineEnd(fitL - 1).coerceIn(1, rem.length)
              val head = rem.substring(0, cut).trimEnd()
              if (head.isNotEmpty()) { markPg(); cur.add(b.copy(text = head, spans = sliceSpans(b.spans, off, off + head.length), dropCap = first && b.dropCap)) }
              flush(); val adv = cut + rem.substring(cut).takeWhile { it.isWhitespace() }.length; off += adv; rem = rem.substring(adv); first = false
            }
          }
        }
      }
    }
    flush()
    val anchorToPage = HashMap<String, Int>(); for (p in out) { for (bl in p.blocks) { val ancs = when (bl) { is ContentBlock.Heading -> bl.anchors; is ContentBlock.Paragraph -> bl.anchors; is ContentBlock.Illustration -> bl.anchors }; for (a in ancs) { anchorToPage.putIfAbsent(a, p.pageNumber); val sl = a.substringAfterLast("/"); if (sl.isNotEmpty()) anchorToPage.putIfAbsent(sl, p.pageNumber) } } }; fun mapLp(lp: Int?, tgt: String?): Int? { if (tgt != null) { anchorToPage[tgt]?.let { return it }; anchorToPage[tgt.substringAfterLast("/")]?.let { return it } }; return if (lp != null && lp in 1 until pm.size && pm[lp] > 0) pm[lp] else lp }; val mapped = out.map { p -> p.copy(blocks = p.blocks.map { bl -> when (bl) { is ContentBlock.Heading -> bl.copy(linkPage = mapLp(bl.linkPage, bl.linkTarget)); is ContentBlock.Paragraph -> bl.copy(linkPage = mapLp(bl.linkPage, bl.linkTarget), spans = bl.spans.map { sp -> sp.copy(linkPage = mapLp(sp.linkPage, sp.linkTarget)) }); else -> bl } }) }; val res = Result(LoadedBook(mapped.size.coerceAtLeast(1), mapped), pm, anchorToPage)
    cache.put(key, res); return res
  }
}