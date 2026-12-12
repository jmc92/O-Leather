package com.oleather.app.engine
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
internal object ViewportPaginater {
  private val cache = LruCache<String, LoadedBook>(4)
  fun paginate(key: String, pages: List<ReflowPage>, wPx: Int, hPx: Int, textPx: Float, lineMul: Float): LoadedBook {
    if (wPx < 80 || hPx < 120 || pages.isEmpty()) return LoadedBook(pages.size.coerceAtLeast(1), pages)
    cache.get(key)?.let { return it }
    val tp = TextPaint().apply { textSize = textPx }
    val hp = TextPaint().apply { textSize = textPx * 1.22f; isFakeBoldText = true }
    val gapPx = (textPx * 0.55f).toInt()
    fun measure(s: String, pt: TextPaint): StaticLayout = StaticLayout.Builder.obtain(s, 0, s.length, pt, wPx).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, lineMul).setIncludePad(false).build()
    val out = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var usedH = 0
    fun flush() { if (cur.isNotEmpty()) { out.add(ReflowPage(out.size + 1, cur.toList())); cur.clear(); usedH = 0 } }
    for (pg in pages) {
      for (b in pg.blocks) {
        when (b) {
          is ContentBlock.Illustration -> { flush(); out.add(ReflowPage(out.size + 1, listOf(b), pg.isScannedFallback)) }
          is ContentBlock.Heading -> {
            val bh = measure(b.label, hp).height + gapPx
            if (usedH + bh > hPx && cur.isNotEmpty()) flush()
            cur.add(b); usedH += bh
          }
          is ContentBlock.Paragraph -> {
            var rem = b.text; var first = true
            while (rem.isNotEmpty()) {
              val sl = measure(rem, tp); val avail = (hPx - usedH - gapPx).coerceAtLeast(0)
              if (sl.height <= avail) { cur.add(if (first) b else b.copy(text = rem, spans = emptyList(), dropCap = false)); usedH += sl.height + gapPx; break }
              var fitL = 0; while (fitL < sl.lineCount && sl.getLineBottom(fitL) <= avail) fitL++
              if (fitL <= 0) { if (cur.isNotEmpty()) { flush(); continue } else fitL = 1 }
              val cut = sl.getLineEnd(fitL - 1).coerceIn(1, rem.length)
              val head = rem.substring(0, cut).trimEnd()
              if (head.isNotEmpty()) cur.add(b.copy(text = head, spans = emptyList(), dropCap = first && b.dropCap))
              flush(); rem = rem.substring(cut).trimStart(); first = false
            }
          }
        }
      }
    }
    flush()
    val res = LoadedBook(out.size.coerceAtLeast(1), out)
    cache.put(key, res); return res
  }
}