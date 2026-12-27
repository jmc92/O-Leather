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
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var tot = 0L
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                tot += n
                if (tot > 24_000_000L) return LoadedBook(
                    1, listOf(
                        ReflowPage(
                            1,
                            listOf(ContentBlock.Paragraph("This MOBI/AZW3 file exceeds the 24 MB memory safety limit. Split the book before opening."))
                        )
                    )
                )
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return LoadedBook(1, emptyList())
        if (bytes.size < 96) return LoadedBook(1, emptyList())
        val bb = ByteBuffer.wrap(bytes)
        val numRecs = bb.getShort(76).toInt() and 0xFFFF
        if (numRecs < 2 || 78 + numRecs * 8 > bytes.size) return LoadedBook(1, emptyList())
        val offs = IntArray(numRecs) { i -> bb.getInt(78 + i * 8) }
        fun extract(hdrRec: Int): String {
            if (hdrRec !in 0 until numRecs - 1) return ""
            val r0 = offs[hdrRec]
            if (r0 < 0 || r0.toLong() + 32L > bytes.size) return ""
            val comp = bb.getShort(r0).toInt() and 0xFFFF
            val textRecs =
                (bb.getShort(r0 + 8).toInt() and 0xFFFF).coerceIn(1, numRecs - hdrRec - 1)
            val encCode = if (r0.toLong() + 32L <= bytes.size) bb.getInt(r0 + 28) else 65001
            val cs = if (encCode == 1252) Charset.forName("windows-1252") else Charsets.UTF_8
            val mobiLen = if (r0.toLong() + 24L <= bytes.size) bb.getInt(r0 + 20) else 0
            val exFlags =
                if (mobiLen >= 0xE4 && r0.toLong() + 0xF4L <= bytes.size) (bb.getShort(r0 + 0xF2)
                    .toInt() and 0xFFFF) else 0
            val hOff =
                if (comp == 17480 && r0.toLong() + 0x78L <= bytes.size) bb.getInt(r0 + 0x70) else -1
            val hCnt =
                if (comp == 17480 && r0.toLong() + 0x78L <= bytes.size) bb.getInt(r0 + 0x74) else 0
            val huff = if (comp == 17480 && hOff > 0 && hCnt >= 2) runCatching {
                ExtraFormatParsers.makeHuff(
                    bytes, offs, hdrRec + hOff, hCnt
                )
            }.getOrNull() else null
            val out = ByteArrayOutputStream()
            for (i in 1..textRecs) {
                val ri = hdrRec + i
                val s = offs[ri].coerceIn(0, bytes.size)
                var e = (if (ri + 1 < numRecs) offs[ri + 1] else bytes.size).coerceIn(s, bytes.size)
                if (exFlags != 0 && e > s) e =
                    ExtraFormatParsers.trimRec(bytes, s, e, exFlags).coerceIn(s, e)
                when {
                    comp == 2 -> ExtraFormatParsers.palmDoc(bytes, s, e, out)
                    comp == 17480 && huff != null -> runCatching { huff.decode(bytes, s, e, out) }
                    else -> out.write(bytes, s, e - s)
                }
            }
            return String(out.toByteArray(), cs)
        }

        fun findFirstImgRec(hdrRec: Int): Int {
            val r0 = offs[hdrRec]
            val mobiLen = if (r0.toLong() + 24L <= bytes.size) bb.getInt(r0 + 20) else 0
            if (mobiLen >= 0x70 && r0.toLong() + 0x70L <= bytes.size) {
                val fi = bb.getInt(r0 + 0x6C)
                if (fi in 1 until numRecs) return fi
            }
            return -1
        }

        fun isImgRec(ri: Int): Boolean {
            if (ri !in 1 until numRecs) return false
            val s = offs[ri].coerceIn(0, bytes.size)
            val e = (if (ri + 1 < numRecs) offs[ri + 1] else bytes.size).coerceIn(s, bytes.size)
            if (e - s < 12) return false
            val b0 = bytes[s].toInt() and 0xFF
            val b1 = bytes[s + 1].toInt() and 0xFF
            val b2 = bytes[s + 2].toInt() and 0xFF
            val b3 = bytes[s + 3].toInt() and 0xFF
            return (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) || (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) || (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) || (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 && (bytes[s + 8].toInt() and 0xFF) == 0x57 && (bytes[s + 9].toInt() and 0xFF) == 0x45)
        }

        var activeHdr = 0
        var html = extract(0)
        if (html.length < 1500) {
            val bIdx = (1 until numRecs - 1).firstOrNull { ri ->
                val s = offs[ri].coerceIn(0, bytes.size)
                s + 8 <= bytes.size && String(bytes, s, 8, Charsets.ISO_8859_1) == "BOUNDARY"
            }
            if (bIdx != null && bIdx + 2 < numRecs) {
                val kHtml = extract(bIdx + 1)
                if (kHtml.length > html.length) {
                    html = kHtml
                    activeHdr = bIdx + 1
                }
            }
        }
        val firstImgRec =
            findFirstImgRec(activeHdr).takeIf { it > 0 } ?: findFirstImgRec(0).takeIf { it > 0 }
            ?: (1 until numRecs).firstOrNull { isImgRec(it) } ?: -1
        val doc = Jsoup.parse(html)
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        var imgIdx = 0
        val pm = HashMap<String, Int>()
        val linkMap = HashMap<String, Int>()
        val junkRe = Regex("[a-zA-Z0-9_-]{3,80}\"\\s+aid=\"[^\"<>]{1,40}\">\\s*")
        val sel = "h1,h2,h3,h4,p,blockquote,li,img"
        for (el in doc.select(sel)) {
            val tg = el.tagName().lowercase()
            if ((tg == "blockquote" || tg == "li") && el.select(sel).size > 1) continue
            val pgNo = pages.size + 1
            for (s in el.allElements) {
                val idA = s.attr("id")
                if (idA.isNotEmpty()) pm["#" + idA.lowercase()] = pgNo
                val aidA = s.attr("aid")
                if (aidA.isNotEmpty()) pm["#" + aidA.lowercase()] = pgNo
                val nmA = if (s.tagName() == "a") s.attr("name") else ""
                if (nmA.isNotEmpty()) pm["#" + nmA.lowercase()] = pgNo
            }
            if (tg == "img") {
                if (firstImgRec > 0) {
                    val recAttr = el.attr("recindex").trim()
                    val srcAttr = el.attr("src").trim()
                    val recNum =
                        recAttr.toIntOrNull() ?: if (srcAttr.startsWith("kindle:embed:", true)) {
                            val tok = srcAttr.substringAfter(":")
                                .substringAfter(":")
                                .substringBefore("?")
                                .trim()
                            tok.toIntOrNull(16) ?: tok.toIntOrNull()
                        } else null
                    if (recNum != null && recNum >= 1) {
                        val ri = firstImgRec + recNum - 1
                        if (ri in 1 until numRecs) {
                            val s = offs[ri].coerceIn(0, bytes.size)
                            val e = (if (ri + 1 < numRecs) offs[ri + 1] else bytes.size).coerceIn(
                                s, bytes.size
                            )
                            if (e > s) BookDiskCache.spillRawImage(
                                ctx, uri.toString(), imgIdx++, bytes.copyOfRange(s, e)
                            )?.let { cur.add(it) }
                        }
                    }
                }
                continue
            }
            val (rawT, sp) = RichTextParser.fromElement(el)
            val t = (if (rawT.contains("aid=")) rawT.replace(junkRe, "") else rawT).trim()
            if (t.isEmpty()) continue
            val isH = tg.startsWith("h")
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            cur.add(
                if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(
                    t,
                    spans = if (t.length == rawT.length) sp else emptyList(),
                    isQuote = tg == "blockquote"
                )
            )
            chars += t.length
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        doc.select("a[href^=#]").forEach { a ->
            val t = a.text().trim()
            val p = pm[a.attr("href").lowercase()]
            if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p
        }
        if (linkMap.isNotEmpty()) {
            for (i in pages.indices) {
                val pg = pages[i]
                val nb = pg.blocks.map { b ->
                    if (b is ContentBlock.Paragraph) {
                        val lp = linkMap[b.text.trim().lowercase()]
                        if (lp != null && lp != pg.pageNumber) b.copy(
                            linkPage = lp, spans = b.spans + RichSpan(
                                0, b.text.length, underline = true, linkPage = lp
                            )
                        ) else b
                    } else b
                }
                pages[i] = pg.copy(blocks = nb)
            }
        }
        return LoadedBook(pages.size.coerceAtLeast(1), pages)
    }
}
