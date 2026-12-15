package com.oleather.app.engine
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLDecoder
import java.util.zip.ZipInputStream
internal object EpubParser {
  private fun normPath(base: String, rel: String): String {
    val dec = runCatching { URLDecoder.decode(rel, "UTF-8") }.getOrDefault(rel).substringBefore("#").replace("\\","/").trim()
    if (dec.isEmpty()) return ""
    val raw = if (base.isEmpty() || dec.startsWith("/")) dec else "$base/$dec"
    val stk = ArrayDeque<String>()
    for (seg in raw.split("/")) { when (seg) { "", "." -> Unit; ".." -> if (stk.isNotEmpty()) stk.removeLast(); else -> stk.addLast(seg) } }
    return stk.joinToString("/")
  }
  private fun findAsset(files: Map<String, ByteArray>, path: String): ByteArray? {
    if (path.isEmpty()) return null; files[path]?.let { return it }
    val dec = runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path); files[dec]?.let { return it }
    files.entries.firstOrNull { it.key.equals(dec, true) }?.let { return it.value }
    val tl = dec.substringAfterLast("/"); return if (tl.isNotEmpty()) files.entries.firstOrNull { it.key.substringAfterLast("/").equals(tl, true) }?.value else null
  }
  private fun decodeSampled(b: ByteArray, maxDim: Int = 960): android.graphics.Bitmap? = runCatching { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null; var s = 1; while (o.outWidth / s > maxDim || o.outHeight / s > maxDim) s *= 2; BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }) }.getOrNull()
  internal fun parseEpubSpine(files: Map<String, ByteArray>, sp: String, onPg: (List<ContentBlock>, List<String>) -> Unit) = parseEpubSpineWithLinks(files, sp) { b, i, _ -> onPg(b, i) }
  private fun parseEpubSpineWithLinks(files: Map<String, ByteArray>, sp: String, onPg: (List<ContentBlock>, List<String>, List<Pair<String, String>>) -> Unit) {
    val raw = findAsset(files, sp) ?: return; val rawStr = String(raw); val doc = if (sp.endsWith(".xhtml", true) || rawStr.trimStart().startsWith("<?xml", true)) Jsoup.parse(rawStr, "", Parser.xmlParser()) else Jsoup.parse(rawStr)
    val normSp = normPath("", sp); val dir = normSp.substringBeforeLast("/", ""); val spLow = normSp.lowercase(); val cur = mutableListOf<ContentBlock>(); val ids = mutableListOf<String>(); val lks = mutableListOf<Pair<String, String>>(); var ch = 0
    val spBase = sp.substringAfterLast("/").lowercase(); val pendAnc = mutableListOf(spLow, spBase); fun addAnc(v: String) { val k = v.trim().lowercase(); if (k.isNotEmpty()) { pendAnc.add("$spLow#$k"); pendAnc.add("$spBase#$k"); pendAnc.add("#$k") } }; fun takeAnc(): List<String> = pendAnc.distinct().also { ids.addAll(it); pendAnc.clear() }
    fun flushPg() { if (cur.isNotEmpty()) { onPg(cur.toList(), ids.toList(), lks.toList()); cur.clear(); ids.clear(); lks.clear(); ch = 0 } }
    val blkSet = setOf("h1","h2","h3","h4","h5","h6","p","div","section","article","blockquote","pre","li","dd","dt","figcaption","td","hr","img","image")
    fun hasSubBlk(el: org.jsoup.nodes.Element): Boolean { for (c in el.children()) { val t = c.tagName().lowercase(); if (t in blkSet || hasSubBlk(c)) return true }; return false }
    fun resLink(hr: String): String? { if (hr.isEmpty() || hr.contains("://") || hr.startsWith("mailto:", true)) return null; val dec = runCatching { URLDecoder.decode(hr, "UTF-8") }.getOrDefault(hr); val fr = dec.substringAfter("#", "").lowercase(); val cl = if (dec.startsWith("#")) spLow else normPath(dir, dec).lowercase(); return if (fr.isNotEmpty()) "$cl#$fr" else cl }
    fun walkDom(el: org.jsoup.nodes.Element, inNav: Boolean, outerHref: String? = null) { val tg = el.tagName().lowercase(); val hid = inNav || el.hasAttr("hidden") || el.attr("style").replace(" ","").contains("display:none", true); val rawId = el.id().ifEmpty { el.attr("xml:id").ifEmpty { if (tg == "a") el.attr("name") else "" } }; if (rawId.isNotEmpty()) addAnc(rawId); if (hid) return; val curHref = if (tg == "a" && el.hasAttr("href")) (resLink(el.attr("href")) ?: outerHref) else outerHref
      if (tg == "img" || tg == "image") { val src = el.attr("src").ifEmpty { el.attr("xlink:href").ifEmpty { el.attr("href") } }; findAsset(files, normPath(dir, src))?.let { decodeSampled(it)?.let { bmp -> if (ch > 2200) flushPg(); val ba = takeAnc(); cur.add(ContentBlock.Illustration(bmp, anchors = ba)); ch += 600 } }; return }
      if (tg == "hr") { cur.add(ContentBlock.Paragraph("* * *", align = 1)); ch += 40; return }
      if (tg in blkSet && !hasSubBlk(el)) { for (sub in el.allElements) { if (sub.hasAttr("id")) addAnc(sub.id()); if (sub.hasAttr("xml:id")) addAnc(sub.attr("xml:id")); if (sub.tagName().equals("a", true) && sub.hasAttr("name")) addAnc(sub.attr("name")) }; val (rawT0, spn) = RichTextParser.fromElement(el); val rawT = rawT0.replace(Regex("[\\s\\u00A0]+"), " ").trim(); val t = if (tg == "li" && rawT.isNotEmpty()) "\u2022 $rawT" else rawT; if (t.isNotEmpty()) { val isH = tg.startsWith("h") && t.length < 140; if (isH || ch > 2200) flushPg(); val added = mutableListOf<RichSpan>(); var wt: String? = curHref; val aEls = el.select("a[href]"); for (a in aEls) { val lt = a.text().replace(Regex("[\\s\\u00A0]+"), " ").trim(); val nh = resLink(a.attr("href")) ?: continue; if (aEls.size == 1 && lt.length >= (rawT.length * 0.6f).toInt()) wt = nh; val idx = if (lt.isNotEmpty()) t.indexOf(lt, ignoreCase = true) else -1; if (idx >= 0) added.add(RichSpan(idx, idx + lt.length, underline = true, linkTarget = nh)) else if (aEls.size == 1) wt = nh }; for (sub in el.allElements) { if (sub.hasAttr("id")) addAnc(sub.id()); if (sub.hasAttr("xml:id")) addAnc(sub.attr("xml:id")); if (sub.tagName().equals("a", true) && sub.hasAttr("name")) addAnc(sub.attr("name")) }; val ba = takeAnc(); val al = RichTextParser.parseAlign(el); cur.add(if (isH) ContentBlock.Heading(t, align = al, linkTarget = wt ?: added.firstOrNull()?.linkTarget, anchors = ba) else ContentBlock.Paragraph(t, align = al, linkTarget = wt, spans = spn + added, isQuote = tg == "blockquote", anchors = ba)); ch += t.length }; return }
      for (c in el.children()) walkDom(c, false, curHref) }
    (doc.selectFirst("body") ?: doc).let { walkDom(it, false) }; flushPg() }
  private val tocCache = android.util.LruCache<String, List<TocItem>>(8)
  private val zipCache = android.util.LruCache<String, Map<String, ByteArray>>(2)
  private fun readZip(ctx: Context, uri: Uri): Map<String, ByteArray> {
    zipCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    runCatching { ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory && ent.size <= 16_000_000L) files[normPath("", ent.name.replace("\\", "/"))] = z.readBytes(); ent = z.nextEntry } } } }
    if (files.isNotEmpty()) zipCache.put(uri.toString(), files); return files
  }
  internal fun loadEpubToc(ctx: Context, uri: Uri): List<TocItem> {
    tocCache.get(uri.toString())?.let { return it }
    return runCatching {
      val files = readZip(ctx, uri)
      val rawOpf = findAsset(files, "META-INF/container.xml")?.let { Jsoup.parse(String(it), "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path") } ?: files.keys.firstOrNull { it.endsWith(".opf", true) } ?: return@runCatching emptyList()
      val opfPath = normPath("", rawOpf); val baseDir = opfPath.substringBeforeLast("/", "")
      val opf = Jsoup.parse(String(findAsset(files, opfPath) ?: return@runCatching emptyList()), "", Parser.xmlParser())
      val man = opf.getElementsByTag("item").associate { it.attr("id") to normPath(baseDir, it.attr("href")) }
      val lb = MultiFormatEngine.textBookCache.get(uri.toString()) ?: loadEpub(ctx, uri); val pm = HashMap<String, Int>(); for (pg in lb.pages) for (bl in pg.blocks) { val an = when (bl) { is ContentBlock.Heading -> bl.anchors; is ContentBlock.Paragraph -> bl.anchors; is ContentBlock.Illustration -> bl.anchors }; for (a in an) pm.putIfAbsent(a, pg.pageNumber) }
      fun resolveToc(relDir: String, href: String): Pair<Int, String?> { val dec = runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href); val fr = dec.substringAfter("#", "").trim().lowercase(); val cl = if (dec.startsWith("#")) "" else normPath(relDir, dec.substringBefore("#")).lowercase(); val tl = cl.substringAfterLast("/"); val anc = when { cl.isNotEmpty() && fr.isNotEmpty() -> "$cl#$fr"; cl.isNotEmpty() -> cl; fr.isNotEmpty() -> "#$fr"; else -> null }; if (cl.isNotEmpty() && fr.isNotEmpty()) { pm["$cl#$fr"]?.let { return it to anc }; pm.entries.firstOrNull { it.key == "$tl#$fr" || it.key.endsWith("/$tl#$fr") }?.value?.let { return it to anc } }; if (fr.isNotEmpty()) { pm["#$fr"]?.let { return it to anc } }; if (cl.isNotEmpty()) { pm[cl]?.let { return it to anc }; pm[tl]?.let { return it to anc }; pm.entries.firstOrNull { it.key.endsWith("/$tl") }?.value?.let { return it to anc } }; return -1 to null }
      fun mergeInBookToc(base: List<TocItem>): List<TocItem> { val tocEntry = base.firstOrNull { it.title.trim().lowercase() in setOf("contents","table of contents") } ?: return base; val tocPath = tocEntry.anchor?.substringBefore("#")?.takeIf { it.isNotEmpty() } ?: return base; val nb = findAsset(files, tocPath) ?: return base; val doc = Jsoup.parse(String(nb)); val tocDir = tocPath.substringBeforeLast("/", ""); val tocId = tocEntry.anchor.substringAfter("#", ""); val startEl = if (tocId.isNotEmpty()) doc.getElementById(tocId) else null; val links = (startEl?.parent()?.nextElementSiblings()?.let { sibs -> val out = mutableListOf<org.jsoup.nodes.Element>(); for (s in sibs) { val a = s.selectFirst("a[href]"); if (a != null && s.text().trim().length in 2..120) out.add(a) else if (out.isNotEmpty() && s.text().trim().length > 120) break }; out } ?: doc.select("a[href]")); if (links.size < 4) return base; val seenAnc = base.mapNotNull { it.anchor?.lowercase() }.toMutableSet(); val seenTitle = base.map { it.title.trim().lowercase() }.toMutableSet(); val extra = mutableListOf<TocItem>(); for (lk in links) { val t = lk.text().replace(Regex("[\\s\\u00A0]+"), " ").trim(); if (t.length !in 2..120 || t.lowercase() in seenTitle) continue; val (p, anc) = resolveToc(tocDir, lk.attr("href")); if (p > tocEntry.page && (anc == null || anc.lowercase() !in seenAnc)) { extra.add(TocItem(t, p, anc)); seenTitle.add(t.lowercase()); if (anc != null) seenAnc.add(anc.lowercase()) } }; if (extra.isEmpty()) return base; return (base + extra).sortedBy { it.page } }; val navHref = opf.getElementsByTag("item").firstOrNull { it.attr("properties").split(" ").contains("nav") }?.attr("href")?.let { normPath(baseDir, it) }
      if (navHref != null) findAsset(files, navHref)?.let { nb -> val navDoc = Jsoup.parse(String(nb)); val tocNav = navDoc.select("nav").firstOrNull { it.attr("epub:type").contains("toc", true) || it.attr("role").contains("doc-toc", true) } ?: navDoc.selectFirst("nav"); val navDir = navHref.substringBeforeLast("/", ""); val items = tocNav?.select("a[href]")?.mapNotNull { a -> val t = a.text().trim(); val (p, anc) = resolveToc(navDir, a.attr("href")); if (t.isNotEmpty() && p > 0) TocItem(t, p, anc) else null }.orEmpty(); if (items.isNotEmpty()) return@runCatching mergeInBookToc(items) }
      val ncxHref = opf.getElementsByTag("item").firstOrNull { it.attr("media-type").contains("ncx", true) }?.attr("href")?.let { normPath(baseDir, it) }
      if (ncxHref != null) findAsset(files, ncxHref)?.let { xb -> val ncx = Jsoup.parse(String(xb), "", Parser.xmlParser()); val ncxDir = ncxHref.substringBeforeLast("/", ""); val items = ncx.getElementsByTag("navPoint").mapNotNull { np -> val t = np.getElementsByTag("text").firstOrNull()?.text()?.trim().orEmpty(); val (p, anc) = resolveToc(ncxDir, np.getElementsByTag("content").firstOrNull()?.attr("src").orEmpty()); if (t.isNotEmpty() && p > 0) TocItem(t, p, anc) else null }; if (items.isNotEmpty()) return@runCatching mergeInBookToc(items) }
      emptyList()
    }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) tocCache.put(uri.toString(), it) }
  }
  internal fun loadEpub(ctx: Context, uri: Uri): LoadedBook {
    var isZip = true; runCatching { ctx.contentResolver.openInputStream(uri)?.use { ins -> val b = ByteArray(2); val n = ins.read(b); if (n == 2 && !(b[0] == 0x50.toByte() && b[1] == 0x4B.toByte())) isZip = false } }
    if (!isZip) return ExtraFormatParsers.loadMobiOrAzw3(ctx, uri).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val files = readZip(ctx, uri)
    val rawOpf = findAsset(files, "META-INF/container.xml")?.let { Jsoup.parse(String(it), "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path") } ?: files.keys.firstOrNull { it.endsWith(".opf", true) }
    val opfPath = rawOpf?.let { normPath("", it) }; val baseDir = opfPath?.substringBeforeLast("/", "") ?: ""
    val opfBytes = opfPath?.let { findAsset(files, it) }
    var spinePaths = if (opfBytes != null) { val opf = Jsoup.parse(String(opfBytes), "", Parser.xmlParser()); val man = opf.getElementsByTag("item").associate { it.attr("id").lowercase() to normPath(baseDir, it.attr("href")) }; opf.getElementsByTag("itemref").filterIndexed { i, it -> i == 0 || !it.attr("linear").equals("no", true) }.mapNotNull { man[it.attr("idref").lowercase()] }.distinct() } else emptyList()
    if (spinePaths.isEmpty()) spinePaths = files.keys.filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) || (it.endsWith(".xml", true) && !it.contains("container.xml", true)) }.sortedBy { MultiFormatEngine.natKey(it) }
    val pages = mutableListOf<ReflowPage>(); val pm = HashMap<String, Int>()
    for (sp in spinePaths) { val st = pages.size + 1; var any = false; parseEpubSpine(files, sp) { blks, ids -> any = true; val pgNo = pages.size + 1; ids.forEach { pm.putIfAbsent(it, pgNo) }; pages.add(ReflowPage(pgNo, blks)) }; if (any) { pm[normPath("", sp).lowercase()] = st; pm[sp.substringAfterLast("/").lowercase()] = st } }
    fun resolveHref(href: String): Int? { val fr = href.substringAfter("#", "").lowercase(); val cl = href.substringBefore("#").lowercase(); val tl = cl.substringAfterLast("/"); if (cl.isNotEmpty() && fr.isNotEmpty()) { pm["$cl#$fr"]?.let { return it }; pm.entries.firstOrNull { it.key == "$tl#$fr" || it.key.endsWith("/$tl#$fr") }?.value?.let { return it } }; if (cl.isNotEmpty()) { pm[cl]?.let { return it }; pm[tl]?.let { return it } }; return if (fr.isNotEmpty()) pm["#$fr"] else null }
    for (i in pages.indices) { val pg = pages[i]; pages[i] = pg.copy(blocks = pg.blocks.map { b -> when (b) { is ContentBlock.Heading -> b.copy(linkPage = b.linkTarget?.let(::resolveHref)); is ContentBlock.Paragraph -> b.copy(linkPage = b.linkTarget?.let(::resolveHref), spans = b.spans.map { sp -> sp.copy(linkPage = sp.linkTarget?.let(::resolveHref)) }); else -> b } }) }
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
}