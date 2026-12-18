package com.oleather.app.engine

import android.content.Context
import android.net.Uri
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset

internal object Azw3MobiParser {
    fun load(ctx: Context, uri: Uri): LoadedBook {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val out = ByteArrayOutputStream();
            val buf = ByteArray(16384);
            var tot = 0L; while (true) {
            val n = ins.read(buf); if (n < 0) break; tot += n; if (tot > 24_000_000L) return LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph("This MOBI/AZW3 file exceeds the 24 MB memory safety limit. Split the book before opening."))))); out.write(buf, 0, n)
        }; out.toByteArray()
        } ?: return LoadedBook(1, emptyList())
        if (bytes.size < 96) return LoadedBook(1, emptyList())
        val bb = ByteBuffer.wrap(bytes)
        val numRecs = bb.getShort(76).toInt() and 0xFFFF
        if (numRecs < 2 || 78 + numRecs * 8 > bytes.size) return LoadedBook(1, emptyList())
        val offs = IntArray(numRecs) { i -> bb.getInt(78 + i * 8) }
        fun extract(hdrRec: Int): String {
            if (hdrRec !in 0 until numRecs - 1) return "";
            val r0 = offs[hdrRec]; if (r0 < 0 || r0.toLong() + 32L > bytes.size) return ""
            val comp = bb.getShort(r0).toInt() and 0xFFFF
            val textRecs = (bb.getShort(r0 + 8).toInt() and 0xFFFF).coerceIn(1, numRecs - hdrRec - 1)
            val encCode = if (r0.toLong() + 32L <= bytes.size) bb.getInt(r0 + 28) else 65001
            val cs = if (encCode == 1252) Charset.forName("windows-1252") else Charsets.UTF_8
            val mobiLen = if (r0.toLong() + 24L <= bytes.size) bb.getInt(r0 + 20) else 0
            val exFlags = if (mobiLen >= 0xE4 && r0.toLong() + 0xF4L <= bytes.size) (bb.getShort(r0 + 0xF2).toInt() and 0xFFFF) else 0
            val hOff = if (comp == 17480 && r0.toLong() + 0x78L <= bytes.size) bb.getInt(r0 + 0x70) else -1
            val hCnt = if (comp == 17480 && r0.toLong() + 0x78L <= bytes.size) bb.getInt(r0 + 0x74) else 0
            val huff = if (comp == 17480 && hOff > 0 && hCnt >= 2) runCatching { ExtraFormatParsers.makeHuff(bytes, offs, hdrRec + hOff, hCnt) }.getOrNull() else null
            val out = ByteArrayOutputStream()
            for (i in 1..textRecs) {
                val ri = hdrRec + i;
                val s = offs[ri].coerceIn(0, bytes.size)
                var e = (if (ri + 1 < numRecs) offs[ri + 1] else bytes.size).coerceIn(s, bytes.size)
                if (exFlags != 0 && e > s) e = ExtraFormatParsers.trimRec(bytes, s, e, exFlags).coerceIn(s, e)
                when {
                    comp == 2 -> ExtraFormatParsers.palmDoc(bytes, s, e, out); comp == 17480 && huff != null -> runCatching { huff.decode(bytes, s, e, out) }; else -> out.write(bytes, s, e - s)
                }
            }
            return String(out.toByteArray(), cs)
        }

        var html = extract(0)
        if (html.length < 1500) {
            val bIdx = (1 until numRecs - 1).firstOrNull { ri -> val s = offs[ri].coerceIn(0, bytes.size); s + 8 <= bytes.size && String(bytes, s, 8, Charsets.ISO_8859_1) == "BOUNDARY" }
            if (bIdx != null && bIdx + 2 < numRecs) {
                val kHtml = extract(bIdx + 1); if (kHtml.length > html.length) html = kHtml
            }
        }
        val doc = Jsoup.parse(html)
        val pages = mutableListOf<ReflowPage>();
        val cur = mutableListOf<ContentBlock>();
        var chars = 0;
        val pm = HashMap<String, Int>();
        val linkMap = HashMap<String, Int>()
        val junkRe = Regex("[a-zA-Z0-9_-]{3,80}\"\\s+aid=\"[^\"<>]{1,40}\">\\s*")
        for (el in doc.select("h1,h2,h3,h4,p,blockquote,li")) {
            if ((el.tagName() == "blockquote" || el.tagName() == "li") && el.select("h1,h2,h3,h4,p,blockquote,li").size > 1) continue;
            val (rawT, sp) = RichTextParser.fromElement(el)
            val t = rawT.replace(junkRe, "").trim(); if (t.isEmpty()) continue
            val isH = el.tagName().startsWith("h")
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0
            }
            val pgNo = pages.size + 1
            el.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
            el.attr("aid").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
            el.select("[id], [aid], a[name]").forEach { s -> s.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }; s.attr("aid").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }; s.attr("name").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo } }
            cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t, spans = if (t.length == rawT.length) sp else emptyList(), isQuote = el.tagName() == "blockquote")); chars += t.length
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        doc.select("a[href^=#]").forEach { a ->
            val t = a.text().trim();
            val p = pm[a.attr("href").lowercase()]; if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p
        }
        if (linkMap.isNotEmpty()) {
            for (i in pages.indices) {
                val pg = pages[i];
                val nb = pg.blocks.map { b ->
                    when (b) {
                        is ContentBlock.Paragraph -> {
                            val lp = linkMap[b.text.trim().lowercase()]; if (lp != null && lp != pg.pageNumber) b.copy(linkPage = lp, spans = b.spans + RichSpan(0, b.text.length, underline = true, linkPage = lp)) else b
                        }; is ContentBlock.Heading -> b; else -> b
                    }
                }; pages[i] = pg.copy(blocks = nb)
            }
        }
        return LoadedBook(pages.size.coerceAtLeast(1), pages)
    }
}