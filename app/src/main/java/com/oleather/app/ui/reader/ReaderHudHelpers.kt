package com.oleather.app.ui.reader

import android.content.SharedPreferences
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.data.BookmarkEntity
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.ReflowPage
import com.oleather.app.engine.SearchHit
import kotlin.math.round

internal fun scanActivePages(pgs: List<ReflowPage>, q: String): List<SearchHit> {
    val out = mutableListOf<SearchHit>()
    for (pg in pgs) {
        pg.blocks.forEachIndexed { bi, b ->
            val tx = when (b) {
                is ContentBlock.Heading -> b.label
                is ContentBlock.Paragraph -> b.text
                else -> ""
            }
            var from = 0
            while (from < tx.length) {
                val idx = tx.indexOf(q, from, ignoreCase = true)
                if (idx < 0) break
                val snip = tx.substring(
                    (idx - 28).coerceAtLeast(0), (idx + q.length + 38).coerceAtMost(tx.length)
                ).replace('\n', ' ').trim()
                out.add(
                    SearchHit(
                        pg.pageNumber, (bi.toFloat() / pg.blocks.size.coerceAtLeast(1)), snip
                    )
                )
                if (out.size >= 250) return out
                from = idx + q.length
            }
        }
    }
    return out
}

internal fun buildPageTextIndex(ap: List<ReflowPage>): Map<Int, String> = ap.associate { p ->
    p.pageNumber to p.blocks.joinToString(" ") {
        when (it) {
            is ContentBlock.Heading -> it.label
            is ContentBlock.Paragraph -> it.text
            else -> ""
        }
    }.replace("\n", " ").trim()
}

internal fun resolveAnchoredBookmarks(
    bookmarks: List<BookmarkEntity>,
    bookUri: String,
    bmSp: SharedPreferences,
    pTxt: Map<Int, String>,
    total: Int
): List<BookmarkEntity> {
    return bookmarks.map { bm ->
        val raw = bmSp.getString("$bookUri|${bm.createdAt}", null) ?: return@map bm
        val rat = raw.substringBefore("|").toFloatOrNull()
        val sn = raw.substringAfter("|", "")
        val hit = if (sn.length >= 8) pTxt.entries.firstOrNull {
            it.value.contains(
                sn, true
            )
        }?.key else null
        val rp =
            (hit ?: if (rat != null) round(rat * total).toInt() else bm.page).coerceIn(1, total)
        bm.copy(page = rp)
    }
}

internal fun resolveAnchoredAnnotations(
    annotations: List<AnnotationEntity>, pTxt: Map<Int, String>, total: Int
): List<AnnotationEntity> {
    return annotations.map { ann ->
        val q = ann.selectedText.replace("\n", " ").trim()
        val hit = if (q.isNotEmpty()) (pTxt.entries.firstOrNull { it.value.contains(q, true) }
            ?: if (q.length > 64) pTxt.entries.firstOrNull {
                it.value.contains(
                    q.take(64), true
                )
            } else null)?.key else null
        ann.copy(page = (hit ?: ann.page).coerceIn(1, total))
    }
}
