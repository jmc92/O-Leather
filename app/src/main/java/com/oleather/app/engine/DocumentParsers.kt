package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

internal object DocumentParsers {
    private const val MAX_FILE_BYTES = 32_000_000L
    private const val MAX_ZIP_ENTRY_BYTES = 16_000_000L

    private fun hasTraversal(n: String): Boolean =
        n.replace('\\', '/').split('/').any { it == ".." }

    private fun readBounded(ins: InputStream, max: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var tot = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            tot += n
            if (tot > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun readZip(ctx: Context, uri: Uri): Map<String, ByteArray>? {
        val files = LinkedHashMap<String, ByteArray>()
        var textBytes = 0L
        var binBytes = 0L
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins).use { z ->
                var ent = z.nextEntry
                while (ent != null) {
                    val norm = ent.name.replace('\\', '/')
                    if (!ent.isDirectory && !hasTraversal(norm) && !norm.startsWith('/')) {
                        if (norm.endsWith(".xml", true)) {
                            val b = readBounded(z, MAX_ZIP_ENTRY_BYTES) ?: return null
                            textBytes += b.size
                            if (textBytes > MAX_FILE_BYTES) return null
                            files[norm] = b
                        } else if (binBytes < 40_000_000L) {
                            readBounded(z, 40_000_000L - binBytes)?.let { b ->
                                binBytes += b.size
                                files[norm] = b
                            }
                        }
                    }
                    z.closeEntry()
                    ent = z.nextEntry
                }
            }
        }
        return files
    }

    internal fun decodeText(b: ByteArray): String = when {
        b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(
            b, 3, b.size - 3, Charsets.UTF_8
        )

        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(
            b, 2, b.size - 2, Charsets.UTF_16LE
        )

        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(
            b, 2, b.size - 2, Charsets.UTF_16BE
        )

        else -> String(b, Charsets.UTF_8)
    }

    private fun tooLarge(fmt: String, mb: Int = 32): LoadedBook {
        val msg =
            "This $fmt file exceeds the $mb MB memory safety limit. Split the document before opening."
        return LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph(msg)))))
    }

    private fun decodeSampled(b: ByteArray, maxDim: Int = 640): Bitmap? = runCatching {
        val lim = if (BookDiskCache.highRes) 2400 else maxDim
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null
        var s = 1
        while (o.outWidth / s > lim || o.outHeight / s > lim) s *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = s
            inPreferredConfig =
                if (BookDiskCache.highRes) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeByteArray(b, 0, b.size, opts)
    }.getOrNull()

    internal fun loadTxt(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val bytes = ctx.contentResolver.openInputStream(uri)
            ?.use { readBounded(it, MAX_FILE_BYTES) ?: return tooLarge("TXT") }
            ?: return LoadedBook(1, emptyList())
        val raw = decodeText(bytes)
        val chapRe = Regex("^(CHAPTER|PART|BOOK|PROLOGUE|EPILOGUE)\\b.*", RegexOption.IGNORE_CASE)
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        for (para in raw.split(Regex("\\r?\\n\\s*\\r?\\n"))) {
            val t = para.trim()
            if (t.isEmpty()) continue
            val isH = chapRe.matches(t) && t.length < 72
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t))
            chars += t.length
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        return LoadedBook(
            pages.size.coerceAtLeast(1), pages
        ).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    internal fun loadFb2(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val bytes = ctx.contentResolver.openInputStream(uri)
            ?.use { readBounded(it, 24_000_000L) ?: return tooLarge("FB2", 24) }
            ?: return LoadedBook(1, emptyList())
        val doc = Jsoup.parse(decodeText(bytes), "", Parser.xmlParser())
        val binEls = HashMap<String, Element>()
        for (bin in doc.getElementsByTag("binary")) {
            val id = bin.attr("id").trim().lowercase()
            if (id.isNotEmpty()) binEls["#$id"] = bin
        }
        val pages = mutableListOf<ReflowPage>()
        val pm = HashMap<String, Int>()
        val linkMap = HashMap<String, Int>()
        var imgIdx = 0
        val secs = doc.select("body > section").ifEmpty { doc.select("body") }
        for (sec in secs) {
            val pgNo = pages.size + 1
            sec.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
            val blocks = mutableListOf<ContentBlock>()
            for (el in sec.select("title,subtitle,p,image")) {
                val tag = el.tagName()
                val pTag = el.parent()?.tagName()
                if (tag == "p" && (pTag == "title" || pTag == "subtitle")) continue
                el.attr("id")
                    .ifEmpty { el.attr("name") }
                    .lowercase()
                    .takeIf { it.isNotEmpty() }
                    ?.let { pm["#$it"] = pgNo }
                if (tag == "image") {
                    val href = el.attr("l:href")
                        .ifEmpty { el.attr("xlink:href").ifEmpty { el.attr("href") } }
                        .trim()
                        .lowercase()
                    binEls.remove(href)?.let { binEl ->
                        val rawImg =
                            runCatching { Base64.decode(binEl.text(), Base64.DEFAULT) }.getOrNull()
                        binEl.empty()
                        if (rawImg != null) BookDiskCache.spillRawImage(
                            ctx, uri.toString(), imgIdx++, rawImg
                        )?.let { blocks.add(it) }
                    }
                } else {
                    val (t, sp) = RichTextParser.fromElement(el)
                    if (t.isNotEmpty()) {
                        if (tag.contains("title")) blocks.add(ContentBlock.Heading(t))
                        else {
                            val firstP =
                                blocks.none { it is ContentBlock.Paragraph } && t.length >= 24 && t[0].isLetter()
                            blocks.add(ContentBlock.Paragraph(t, spans = sp, dropCap = firstP))
                        }
                    }
                }
            }
            if (blocks.isNotEmpty()) pages.add(ReflowPage(pgNo, blocks))
        }
        doc.select("a[l|href], a[xlink|href], a[href]").forEach { a ->
            val t = a.text().trim()
            val hr = a.attr("l:href")
                .ifEmpty { a.attr("xlink:href").ifEmpty { a.attr("href") } }
                .lowercase()
            val p = pm[hr]
            if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p
        }
        applyLinkMap(pages, linkMap)
        return LoadedBook(
            pages.size.coerceAtLeast(1), pages
        ).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    private fun applyLinkMap(pages: MutableList<ReflowPage>, linkMap: Map<String, Int>) {
        if (linkMap.isEmpty()) return
        for (i in pages.indices) {
            val pg = pages[i]
            val nb = pg.blocks.map { b ->
                when (b) {
                    is ContentBlock.Paragraph -> {
                        val ck = b.text.trim().trimStart('\u2022').trim().lowercase()
                        val lp = linkMap[ck]
                        if (lp != null && lp > pg.pageNumber) b.copy(
                            linkPage = lp, spans = b.spans + RichSpan(
                                0, b.text.length, underline = true, linkPage = lp
                            )
                        ) else b
                    }

                    else -> b
                }
            }
            pages[i] = pg.copy(blocks = nb)
        }
    }

    internal fun loadOdt(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val files = readZip(ctx, uri) ?: return tooLarge("ODT/ZIP", 36)
        val xml = files["content.xml"] ?: return LoadedBook(1, emptyList())
        val doc = Jsoup.parse(decodeText(xml), "", Parser.xmlParser())
        doc.select("text|line-break").forEach { it.replaceWith(Element("br")) }
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        for (el in doc.select("text|h, text|p")) {
            val (t, sp) = RichTextParser.fromElement(el)
            if (t.isEmpty()) continue
            val isH = el.tagName().endsWith(":h") && t.length < 90
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t, spans = sp))
            chars += t.length
        }
        var imgIdx = 0
        files.filterKeys { it.startsWith("Pictures/") }.values.forEach { b ->
            decodeSampled(b)?.let { bmp ->
                cur.add(
                    BookDiskCache.spillImage(ctx, uri.toString(), imgIdx++, bmp)
                )
            }
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        return LoadedBook(
            pages.size.coerceAtLeast(1), pages
        ).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    internal fun loadDocx(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val files = readZip(ctx, uri) ?: return tooLarge("DOCX/ZIP", 36)
        val docXml = files["word/document.xml"] ?: return LoadedBook(1, emptyList())
        val doc = Jsoup.parse(decodeText(docXml), "", Parser.xmlParser())
        doc.select("w|br").forEach { it.replaceWith(Element("br")) }
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        for (pEl in doc.select("w|p")) {
            val (t, sp) = RichTextParser.fromElement(pEl)
            if (t.isEmpty()) continue
            val st = pEl.selectFirst("w|pStyle")?.attr("w:val") ?: ""
            val isH = st.startsWith("Heading", true) || st.equals("Title", true)
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t, spans = sp))
            chars += t.length
        }
        var imgIdx = 0
        files.filterKeys { it.startsWith("word/media/") }.values.forEach { b ->
            decodeSampled(
                b
            )?.let { bmp -> cur.add(BookDiskCache.spillImage(ctx, uri.toString(), imgIdx++, bmp)) }
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        return LoadedBook(
            pages.size.coerceAtLeast(1), pages
        ).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    internal fun loadMd(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val raw = ctx.contentResolver.openInputStream(uri)
            ?.use { readBounded(it, MAX_FILE_BYTES) ?: return tooLarge("Markdown") }
            ?.let { decodeText(it) } ?: return LoadedBook(1, emptyList())
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        val slugMap = HashMap<String, Int>()
        val linkMap = HashMap<String, Int>()
        val allMdLinks = mutableListOf<Pair<String, String>>()
        val mdLinkRe = Regex("\\[([^\\]]+)\\]\\(#([^\u0029]+)\\)")
        for (blk in raw.split(Regex("\\r?\\n\\s*\\r?\\n"))) {
            val t = blk.trim()
            if (t.isEmpty()) continue
            val isH = t.startsWith("#")
            val rawClean = t.trimStart('#').trim()
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            val pgNo = pages.size + 1
            if (isH) {
                val slug =
                    "#" + rawClean.lowercase().replace(Regex("[^a-z0-9 -]"), "").replace(" ", "-")
                slugMap[slug] = pgNo
            }
            val foundLinks = mdLinkRe.findAll(rawClean)
                .map { it.groupValues[1].trim() to ("#" + it.groupValues[2].trim().lowercase()) }
                .toList()
            allMdLinks.addAll(foundLinks)
            val stripped = mdLinkRe.replace(rawClean) { it.groupValues[1] }
            val (clean, sp) = RichTextParser.fromMarkdown(stripped)
            cur.add(
                if (isH) ContentBlock.Heading(clean) else ContentBlock.Paragraph(
                    clean, spans = sp
                )
            )
            chars += clean.length
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        allMdLinks.forEach { (lt, sl) ->
            slugMap[sl]?.let {
                val cl = RichTextParser.fromMarkdown(lt).first.trim()
                if (cl.length >= 3) linkMap[cl.lowercase()] = it
            }
        }
        applyLinkMap(pages, linkMap)
        return LoadedBook(
            pages.size.coerceAtLeast(1), pages
        ).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    internal fun loadHtml(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val raw = ctx.contentResolver.openInputStream(uri)
            ?.use { readBounded(it, MAX_FILE_BYTES) ?: return tooLarge("HTML") }
            ?.let { decodeText(it) } ?: return LoadedBook(1, emptyList())
        val doc = Jsoup.parse(raw)
        val pages = mutableListOf<ReflowPage>()
        val pm = HashMap<String, Int>()
        val linkMap = HashMap<String, Int>()
        val uPages = doc.select("div.page")
        if (uPages.isNotEmpty()) {
            for (up in uPages) {
                val pgNo = pages.size + 1
                up.select("[id], a[name]").forEach { s ->
                    s.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
                    s.attr("name").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
                }
                val blks = mutableListOf<ContentBlock>()
                for (el in up.select("h1,h2,h3,h4,p,div.fn > div")) {
                    val (t, sp) = RichTextParser.fromElement(el)
                    if (t.isEmpty()) continue
                    blks.add(
                        if (el.tagName()
                                .startsWith("h")
                        ) ContentBlock.Heading(t) else ContentBlock.Paragraph(t, spans = sp)
                    )
                }
                if (blks.isNotEmpty()) pages.add(ReflowPage(pgNo, blks))
            }
        } else {
            val cur = mutableListOf<ContentBlock>()
            var chars = 0
            var imgIdx = 0
            val sel = "h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,dd,dt,figcaption,hr,img"
            val containers = setOf("blockquote", "li", "dd", "dt", "figcaption")
            for (el in doc.select(sel)) {
                val tg = el.tagName().lowercase()
                if (tg in containers && el.select(sel).size > 1) continue
                val pgNo = pages.size + 1
                el.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
                el.select("[id], a[name]").forEach { s ->
                    s.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
                    s.attr("name").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }
                }
                if (tg == "img") {
                    val src = el.attr("src")
                    if (src.startsWith("data:image") && src.contains("base64,")) {
                        runCatching {
                            val b = Base64.decode(
                                src.substringAfter("base64,"), Base64.DEFAULT
                            )
                            decodeSampled(b)?.let { bmp ->
                                cur.add(
                                    BookDiskCache.spillImage(
                                        ctx, uri.toString(), imgIdx++, bmp
                                    )
                                )
                            }
                        }
                    }
                    continue
                }
                if (tg == "hr") {
                    cur.add(ContentBlock.Paragraph("* * *", align = 1))
                    continue
                }
                val (rawT, sp) = RichTextParser.fromElement(el)
                val t = if (tg == "li" && rawT.isNotEmpty()) "\u2022 $rawT" else rawT
                if (t.isEmpty()) continue
                val isH = tg.startsWith("h")
                val al = RichTextParser.parseAlign(el)
                if ((isH || chars > 2200) && cur.isNotEmpty()) {
                    pages.add(ReflowPage(pages.size + 1, cur.toList()))
                    cur.clear()
                    chars = 0
                }
                cur.add(
                    if (isH) ContentBlock.Heading(t, align = al) else ContentBlock.Paragraph(
                        t, align = al, spans = sp, isQuote = tg == "blockquote"
                    )
                )
                chars += t.length
            }
            if (cur.isEmpty()) {
                val fallback = doc.body().text().trim()
                if (fallback.isNotEmpty()) cur.add(
                    ContentBlock.Paragraph(fallback)
                )
            }
            if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        }
        doc.select("a[href^=#]").forEach { a ->
            val t = a.text().trim()
            val p = pm[a.attr("href").lowercase()]
            if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p
        }
        applyLinkMap(pages, linkMap)
        return LoadedBook(
            pages.size.coerceAtLeast(1), pages
        ).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }
}
