package com.oleather.app.engine
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.util.zip.ZipInputStream
internal object DocumentParsers {
  private fun decodeSampled(b: ByteArray, maxDim: Int = 640): android.graphics.Bitmap? = runCatching { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null; var s = 1; while (o.outWidth / s > maxDim || o.outHeight / s > maxDim) s *= 2; BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }) }.getOrNull()
  internal fun loadTxt(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return LoadedBook(1, emptyList())
    val cs = when { bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE; bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE; else -> Charsets.UTF_8 }
    val raw = String(bytes, cs); val chapRe = Regex("^(CHAPTER|PART|BOOK|PROLOGUE|EPILOGUE)\\b.*", RegexOption.IGNORE_CASE)
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (para in raw.split(Regex("\\r?\\n\\s*\\r?\\n"))) { val t = para.trim(); if (t.isEmpty()) continue; val isH = chapRe.matches(t) && t.length < 72; if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  internal fun loadFb2(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(bytes), "", Parser.xmlParser())
    val bins = doc.select("binary").associate { ("#" + it.attr("id")) to it.text().replace(Regex("\\s+"), "") }
    val pages = mutableListOf<ReflowPage>(); val pm = HashMap<String, Int>(); val linkMap = HashMap<String, Int>()
    val secs = doc.select("body > section").ifEmpty { doc.select("body") }
    for (sec in secs) { val pgNo = pages.size + 1; sec.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }; val blocks = mutableListOf<ContentBlock>(); for (el in sec.select("title,subtitle,p,image")) { if (el.tagName() == "p" && el.parents().any { it.tagName() == "title" || it.tagName() == "subtitle" }) continue; el.select("[id], a[name]").forEach { s -> s.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo } }; if (el.tagName() == "image") { val href = el.attr("l:href").ifEmpty { el.attr("xlink:href") }; bins[href]?.let { b64 -> runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull()?.let { b -> decodeSampled(b)?.let { bmp -> blocks.add(ContentBlock.Illustration(bmp)) } } } } else { val (t, sp) = RichTextParser.fromElement(el); if (t.isNotEmpty()) { if (el.tagName().contains("title")) blocks.add(ContentBlock.Heading(t)) else { val firstP = blocks.none { it is ContentBlock.Paragraph } && t.length >= 24 && t[0].isLetter(); blocks.add(ContentBlock.Paragraph(t, spans = sp, dropCap = firstP)) } } } }; if (blocks.isNotEmpty()) pages.add(ReflowPage(pgNo, blocks)) }
    doc.select("a[l|href], a[xlink|href], a[href]").forEach { a -> val t = a.text().trim(); val hr = a.attr("l:href").ifEmpty { a.attr("xlink:href").ifEmpty { a.attr("href") } }.lowercase(); val p = pm[hr]; if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p }
    applyLinkMap(pages, linkMap)
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  private fun applyLinkMap(pages: MutableList<ReflowPage>, linkMap: Map<String, Int>) { if (linkMap.isEmpty()) return; for (i in pages.indices) { val pg = pages[i]; val nb = pg.blocks.map { b -> when (b) { is ContentBlock.Paragraph -> { val ck = b.text.trim().trimStart('\u2022').trim().lowercase(); val lp = linkMap[ck]; if (lp != null && lp > pg.pageNumber) b.copy(linkPage = lp, spans = b.spans + RichSpan(0, b.text.length, underline = true, linkPage = lp)) else b }; is ContentBlock.Heading -> b; else -> b } }; pages[i] = pg.copy(blocks = nb) } }
  internal fun loadOdt(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory) files[ent.name.replace('\\','/')] = z.readBytes(); ent = z.nextEntry } } }
    val xml = files["content.xml"] ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(xml, Charsets.UTF_8), "", Parser.xmlParser())
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (el in doc.select("text|h, text|p")) { val t = el.text().trim(); if (t.isEmpty()) continue; val isH = el.tagName().endsWith(":h") && t.length < 90; if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length }
    files.filterKeys { it.startsWith("Pictures/") }.values.forEach { b -> decodeSampled(b)?.let { bmp -> cur.add(ContentBlock.Illustration(bmp)) } }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  internal fun loadDocx(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory) files[ent.name.replace('\\','/')] = z.readBytes(); ent = z.nextEntry } } }
    val docXml = files["word/document.xml"] ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(docXml), "", Parser.xmlParser())
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (pEl in doc.select("w|p")) { val t = pEl.text().trim(); if (t.isEmpty()) continue; val st = pEl.selectFirst("w|pStyle")?.attr("w:val") ?: ""; val isH = st.startsWith("Heading", true) || st.equals("Title", true); if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length }
    files.filterKeys { it.startsWith("word/media/") }.values.forEach { b -> decodeSampled(b)?.let { bmp -> cur.add(ContentBlock.Illustration(bmp)) } }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  internal fun loadMd(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val raw = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: return LoadedBook(1, emptyList())
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0; val slugMap = HashMap<String, Int>(); val linkMap = HashMap<String, Int>()
    val allMdLinks = mutableListOf<Pair<String, String>>(); val mdLinkRe = Regex("\\[([^\\]]+)\\]\\(#([^)]+)\\)")
    for (blk in raw.split(Regex("\\r?\\n\\s*\\r?\\n"))) { var t = blk.trim(); if (t.isEmpty()) continue; val isH = t.startsWith("#"); val rawClean = t.trimStart('#').trim(); if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; val pgNo = pages.size + 1; if (isH) slugMap["#" + rawClean.lowercase().replace(Regex("[^a-z0-9 -]"), "").replace(" ", "-")] = pgNo; val foundLinks = mdLinkRe.findAll(rawClean).map { it.groupValues[1].trim() to ("#" + it.groupValues[2].trim().lowercase()) }.toList(); allMdLinks.addAll(foundLinks); val stripped = mdLinkRe.replace(rawClean) { it.groupValues[1] }; val (clean, sp) = RichTextParser.fromMarkdown(stripped);  cur.add(if (isH) ContentBlock.Heading(clean) else ContentBlock.Paragraph(clean, spans = sp)); chars += clean.length }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    allMdLinks.forEach { (lt, sl) -> slugMap[sl]?.let { if (lt.length >= 3) linkMap[lt.lowercase()] = it } }; applyLinkMap(pages, linkMap)
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  internal fun loadHtml(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val raw = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(raw); val pages = mutableListOf<ReflowPage>(); val pm = HashMap<String, Int>(); val linkMap = HashMap<String, Int>()
    val uPages = doc.select("div.page")
    if (uPages.isNotEmpty()) { for (up in uPages) { val pgNo = pages.size + 1; up.select("[id], a[name]").forEach { s -> s.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }; s.attr("name").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo } }; val blks = mutableListOf<ContentBlock>(); for (el in up.select("h1,h2,h3,h4,p,div.fn > div")) { val (t, sp) = RichTextParser.fromElement(el); if (t.isEmpty()) continue; blks.add(if (el.tagName().startsWith("h")) ContentBlock.Heading(t) else ContentBlock.Paragraph(t, spans = sp)) }; if (blks.isNotEmpty()) pages.add(ReflowPage(pgNo, blks)) } }
    else { val cur = mutableListOf<ContentBlock>(); var chars = 0; for (el in doc.select("h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,dd,dt,figcaption,hr,img")) { val tg = el.tagName().lowercase(); if (tg in setOf("blockquote","li","dd","dt","figcaption") && el.select("h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,dd,dt,figcaption,hr,img").size > 1) continue; val pgNo = pages.size + 1; el.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }; el.select("[id], a[name]").forEach { s -> s.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo }; s.attr("name").lowercase().takeIf { it.isNotEmpty() }?.let { pm["#$it"] = pgNo } }; if (tg == "img") { val src = el.attr("src"); if (src.startsWith("data:image") && src.contains("base64,")) runCatching { val b = android.util.Base64.decode(src.substringAfter("base64,"), android.util.Base64.DEFAULT); decodeSampled(b)?.let { bmp -> cur.add(ContentBlock.Illustration(bmp)) } }; continue }; if (tg == "hr") { cur.add(ContentBlock.Paragraph("* * *", align = 1)); continue }; val (rawT, sp) = RichTextParser.fromElement(el); val t = if (tg == "li" && rawT.isNotEmpty()) "\u2022 " + rawT else rawT; if (t.isEmpty()) continue; val isH = tg.startsWith("h"); val al = RichTextParser.parseAlign(el); if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t, align = al) else ContentBlock.Paragraph(t, align = al, spans = sp, isQuote = tg == "blockquote")); chars += t.length }; if (cur.isEmpty()) { val fallback = doc.body()?.text()?.trim().orEmpty(); if (fallback.isNotEmpty()) cur.add(ContentBlock.Paragraph(fallback)) }; if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur)) }
    doc.select("a[href^=#]").forEach { a -> val t = a.text().trim(); val p = pm[a.attr("href").lowercase()]; if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p }
    applyLinkMap(pages, linkMap)
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
}