package com.oleather.app.engine
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.oleather.app.data.BookEntity
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
data class SearchHit(val page: Int, val ratio: Float, val snippet: String)
object MultiFormatEngine {
  private val textBookCache = LruCache<String, LoadedBook>(4)
  private val cbzIndexCache = LruCache<String, List<String>>(8)
  private val natRe = Regex("(\\d+|\\D+)")
  private fun natKey(s: String): String = natRe.findAll(s.lowercase()).joinToString("") { m -> m.value.toLongOrNull()?.toString()?.padStart(10, '0') ?: m.value }
  fun loadToc(ctx: Context, book: BookEntity): List<TocItem> = when (book.format.uppercase()) {
    "PDF" -> PdfReflowEngine.loadToc(ctx, Uri.parse(book.uri))
    "EPUB" -> loadEpubToc(ctx, Uri.parse(book.uri)).ifEmpty { load(ctx, book, 1).pages.mapNotNull { pg -> val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42); if (h != null) TocItem(h, pg.pageNumber) else null } }
    "TXT", "FB2", "DOCX", "MD", "HTML", "HTM", "MOBI", "AZW3", "RTF", "ODT", "DJVU", "ZIP" -> load(ctx, book, 1).pages.mapNotNull { pg -> val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42); if (h != null) TocItem(h, pg.pageNumber) else null }
    else -> emptyList()
  }
  fun load(ctx: Context, book: BookEntity, page1: Int): LoadedBook { val fmt = book.format.uppercase(); if (fmt != "PDF" && fmt != "CBZ" && fmt != "CB7" && fmt != "CBR") { textBookCache.get(book.uri)?.let { return it }; BookDiskCache.load(ctx, book)?.let { textBookCache.put(book.uri, it); return it } }; val res = when (fmt) {
    "PDF" -> PdfReflowEngine.loadWindow(ctx, Uri.parse(book.uri), page1)
    "TXT" -> loadTxt(ctx, Uri.parse(book.uri))
    "EPUB" -> loadEpub(ctx, Uri.parse(book.uri))
    "CBZ" -> loadCbz(ctx, Uri.parse(book.uri), page1); "CB7" -> loadCb7(ctx, Uri.parse(book.uri), page1); "CBR" -> loadCbr(ctx, Uri.parse(book.uri), page1)
    "FB2" -> loadFb2(ctx, Uri.parse(book.uri))
    "DOCX" -> loadDocx(ctx, Uri.parse(book.uri)); "ODT" -> loadOdt(ctx, Uri.parse(book.uri)); "DJVU" -> loadDjvu(ctx, Uri.parse(book.uri))
    "MD" -> loadMd(ctx, Uri.parse(book.uri))
    "HTML", "HTM" -> loadHtml(ctx, Uri.parse(book.uri)); "ZIP" -> loadHtmlZip(ctx, Uri.parse(book.uri)); "MOBI", "AZW3" -> ExtraFormatParsers.loadMobiOrAzw3(ctx, Uri.parse(book.uri)); "RTF" -> ExtraFormatParsers.loadRtf(ctx, Uri.parse(book.uri))
    else -> LoadedBook(1, emptyList())
  }; if (fmt != "PDF" && fmt != "CBZ" && fmt != "CB7" && fmt != "CBR" && res.pages.isNotEmpty()) BookDiskCache.save(ctx, book, res); return res }
  private fun loadHtmlZip(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { zis -> var e = zis.nextEntry; while (e != null) { if (!e.isDirectory) files[e.name.replace('\\', '/')] = zis.readBytes(); e = zis.nextEntry } } }
    if (files.keys.any { it.equals("META-INF/container.xml", true) }) return loadEpub(ctx, uri)
    val htmlEntry = files.entries.filter { it.key.endsWith(".html", true) || it.key.endsWith(".htm", true) }.maxByOrNull { it.value.size } ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(htmlEntry.value, Charsets.UTF_8))
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (el in doc.select("h1,h2,h3,h4,p,li,blockquote,pre,img")) {
      val tag = el.tagName().lowercase()
      if (tag == "img") {
        val src = el.attr("src").substringAfterLast('/')
        val ib = files.entries.firstOrNull { it.key.substringAfterLast('/').equals(src, true) }?.value
        val bmp = if (ib != null) BitmapFactory.decodeByteArray(ib, 0, ib.size) else null
        if (bmp != null && bmp.width > 40 && bmp.height > 40) cur.add(ContentBlock.Illustration(bmp))
      } else {
        val t = el.text().trim(); if (t.isEmpty()) continue
        val isH = tag.startsWith("h") && t.length < 90
        if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }
        cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length
      }
    }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadTxt(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return LoadedBook(1, emptyList())
    val cs = when { bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE; bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE; else -> Charsets.UTF_8 }
    val raw = String(bytes, cs); val chapRe = Regex("^(CHAPTER|PART|BOOK|PROLOGUE|EPILOGUE)\\b.*", RegexOption.IGNORE_CASE)
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (para in raw.split(Regex("\\r?\\n\\s*\\r?\\n"))) { val t = para.trim(); if (t.isEmpty()) continue; val isH = chapRe.matches(t) && t.length < 72; if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun learnEpubLinks(files: Map<String, ByteArray>, spinePaths: List<String>, pages: MutableList<ReflowPage>, resolve: (String) -> Int?) { val linkMap = HashMap<String, Int>(); for (sp in spinePaths) { val dec = runCatching { java.net.URLDecoder.decode(sp, "UTF-8") }.getOrDefault(sp); val raw = files[dec] ?: files[sp] ?: files.entries.firstOrNull { it.key.endsWith(dec.substringAfterLast("/"), true) }?.value ?: continue; Jsoup.parse(String(raw)).select("a[href]").forEach { a -> val t = a.text().trim(); val p = resolve(a.attr("href")); if (t.isNotEmpty() && p != null) linkMap[t.lowercase()] = p } }; if (linkMap.isEmpty()) return; for (i in pages.indices) { val pg = pages[i]; val newBlks = pg.blocks.map { b -> when (b) { is ContentBlock.Paragraph -> {val lp = linkMap[b.text.trim().trimStart('\u2022').trim().lowercase()]; if (lp != null && lp != pg.pageNumber) b.copy(linkPage = lp, spans = if (b.spans.isNotEmpty()) b.spans else listOf(RichSpan(0, b.text.length, underline = true))) else b}; is ContentBlock.Heading -> {val lp = linkMap[b.label.trim().lowercase()]; if (lp != null && lp != pg.pageNumber) b.copy(linkPage = lp) else b}; else -> b } }; pages[i] = pg.copy(blocks = newBlks) } }
  private fun parseEpubSpine(files: Map<String, ByteArray>, sp: String, onPg: (List<ContentBlock>, List<String>) -> Unit) { val dec = runCatching { java.net.URLDecoder.decode(sp, "UTF-8") }.getOrDefault(sp); val raw = files[dec] ?: files[sp] ?: files.entries.firstOrNull { it.key.endsWith(dec.substringAfterLast("/"), true) }?.value ?: return; val doc = Jsoup.parse(String(raw)); val dir = dec.substringBeforeLast("/", ""); val cur = mutableListOf<ContentBlock>(); val ids = mutableListOf<String>(); var ch = 0; for (el in doc.select("h1,h2,h3,h4,h5,h6,p,blockquote,pre,li,dd,dt,figcaption,hr,img")) { val tg = el.tagName().lowercase();  val idA = el.attr("id").lowercase(); el.select("[id], a[name]").forEach { sub -> sub.attr("id").lowercase().takeIf { it.isNotEmpty() }?.let { ids.add("#$it") }; sub.attr("name").lowercase().takeIf { it.isNotEmpty() }?.let { ids.add("#$it") } }; if (tg == "img") { val src = el.attr("src").substringAfterLast("../"); val ib = files[if (dir.isEmpty()) src else "$dir/$src"] ?: files.entries.firstOrNull { it.key.endsWith(src.substringAfterLast("/"), true) }?.value; ib?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp -> if (ch > 2200 && cur.isNotEmpty()) { onPg(cur.toList(), ids.toList()); cur.clear(); ids.clear(); ch = 0 }; if (idA.isNotEmpty()) ids.add("#$idA"); cur.add(ContentBlock.Illustration(bmp)); ch += 600 } } } else if (tg == "hr") { if (idA.isNotEmpty()) ids.add("#$idA"); cur.add(ContentBlock.Paragraph("* * *", align = 1)); ch += 40 } else { val (rawT, spn) = RichTextParser.fromElement(el); val t = if (tg == "li" && rawT.isNotEmpty()) "\u2022 $rawT" else rawT; if (t.isNotEmpty()) { val isH = tg.startsWith("h") && t.length < 120; if ((isH || ch > 2200) && cur.isNotEmpty()) { onPg(cur.toList(), ids.toList()); cur.clear(); ids.clear(); ch = 0 }; if (idA.isNotEmpty()) ids.add("#$idA"); val al = RichTextParser.parseAlign(el); cur.add(if (isH) ContentBlock.Heading(t, align = al) else ContentBlock.Paragraph(t, align = al, spans = spn, isQuote = tg == "blockquote")); ch += t.length } } }; if (cur.isNotEmpty()) onPg(cur.toList(), ids.toList()) }
  private fun loadEpubToc(ctx: Context, uri: Uri): List<TocItem> = runCatching {
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory) files[ent.name.replace('\\', '/')] = z.readBytes(); ent = z.nextEntry } } }
    val opfPath = files["META-INF/container.xml"]?.let { Jsoup.parse(String(it), "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path") } ?: files.keys.firstOrNull { it.endsWith(".opf", true) } ?: return@runCatching emptyList()
    val baseDir = opfPath.substringBeforeLast("/", "").let { if (it.isEmpty()) "" else it + "/" }
    val opf = Jsoup.parse(String(files[opfPath] ?: return@runCatching emptyList()), "", Parser.xmlParser())
    val man = opf.select("manifest > item").associate { it.attr("id") to (baseDir + it.attr("href")) }
    val spine = opf.select("spine > itemref").mapNotNull { man[it.attr("idref")] }; val pm = HashMap<String, Int>(); var pc = 0; for (sp in spine) { val st = pc + 1; var any = false; parseEpubSpine(files, sp) { _, ids -> any = true; pc++; ids.forEach { pm[it] = pc } }; if (any) pm[sp.substringAfterLast("/").lowercase()] = st }; fun pageForHref(href: String): Int { val fr = href.substringAfter("#", "").lowercase(); if (fr.isNotEmpty()) pm["#$fr"]?.let { return it }; val cl = java.net.URLDecoder.decode(href.substringBefore("#"), "UTF-8").substringAfterLast("/").lowercase(); return pm[cl] ?: -1 }
    val navHref = opf.select("manifest > item").firstOrNull { it.attr("properties").split(" ").contains("nav") }?.attr("href")?.let { baseDir + it }
    if (navHref != null && files[navHref] != null) {
      val navDoc = Jsoup.parse(String(files[navHref]!!))
      val tocNav = navDoc.select("nav").firstOrNull { it.attr("epub:type").contains("toc", true) || it.attr("role").contains("doc-toc", true) } ?: navDoc.selectFirst("nav")
      val items = tocNav?.select("a[href]")?.mapNotNull { a -> val t = a.text().trim(); val p = pageForHref(a.attr("href")); if (t.isNotEmpty() && p > 0) TocItem(t, p) else null }.orEmpty()
      if (items.isNotEmpty()) return@runCatching items
    }
    val ncxHref = opf.select("manifest > item").firstOrNull { it.attr("media-type").contains("ncx", true) }?.attr("href")?.let { baseDir + it }
    if (ncxHref != null && files[ncxHref] != null) {
      val ncx = Jsoup.parse(String(files[ncxHref]!!), "", Parser.xmlParser())
      val items = ncx.select("navPoint").mapNotNull { np -> val t = np.selectFirst("navLabel > text")?.text()?.trim().orEmpty(); val p = pageForHref(np.selectFirst("content")?.attr("src").orEmpty()); if (t.isNotEmpty() && p > 0) TocItem(t, p) else null }
      if (items.isNotEmpty()) return@runCatching items
    }
    val guideHipref = opf.select("guide > reference").mapNotNull { baseDir + it.attr("href").substringBefore('#') }.distinct()
    for (gh in guideHipref) { val raw = files[gh] ?: files.entries.firstOrNull { it.key.endsWith(gh.substringAfterLast("/"), true) }?.value ?: continue; val items = Jsoup.parse(String(raw)).select("a[href]").mapNotNull { a -> val t = a.text().trim(); val p = pageForHref(a.attr("href")); if (t.isNotEmpty() && p > 0) TocItem(t, p) else null }; if (items.size >= 2) return@runCatching items }
    emptyList()
  }.getOrDefault(emptyList())
  private fun loadEpub(ctx: Context, uri: Uri): LoadedBook { val hdr = ctx.contentResolver.openInputStream(uri)?.use { ins -> ByteArray(2).also { ins.read(it) } }; if (hdr != null && !(hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte())) return ExtraFormatParsers.loadMobiOrAzw3(ctx, uri).also { textBookCache.put(uri.toString(), it) };
    textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory) files[ent.name.replace('\\','/')] = z.readBytes(); ent = z.nextEntry } } }
    val opfPath = files["META-INF/container.xml"]?.let { Jsoup.parse(String(it), "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path") } ?: files.keys.firstOrNull { it.endsWith(".opf", true) }
    val baseDir = opfPath?.substringBeforeLast("/", "")?.let { if (it.isEmpty()) "" else it + "/" } ?: ""
    val spinePaths = if (opfPath != null && files[opfPath] != null) { val opf = Jsoup.parse(String(files[opfPath]!!), "", Parser.xmlParser()); val man = opf.select("manifest > item").associate { it.attr("id") to (baseDir + it.attr("href")) }; opf.select("spine > itemref").mapNotNull { man[it.attr("idref")] } } else files.keys.filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) }.sortedBy { natKey(it) }
    val pages = mutableListOf<ReflowPage>(); val pm = HashMap<String, Int>(); val hrefMap = HashMap<Triple<Int, Int, String>, String>()
    for (sp in spinePaths) { val st = pages.size + 1; var any = false; parseEpubSpine(files, sp) { blks, ids -> any = true; val pgNo = pages.size + 1; ids.forEach { pm[it] = pgNo }; pages.add(ReflowPage(pgNo, blks)) }; if (any) pm[sp.substringAfterLast("/").lowercase()] = st }
    fun resolveHref(href: String): Int? { val fr = href.substringAfter("#", "").lowercase(); if (fr.isNotEmpty()) {pm["#$fr"]?.let { return it }}; val cl = runCatching { java.net.URLDecoder.decode(href.substringBefore("#"), "UTF-8") }.getOrDefault(href.substringBefore("#")).substringAfterLast("/").lowercase(); return pm[cl] }
    learnEpubLinks(files, spinePaths, pages, ::resolveHref)
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadCbz(ctx: Context, uri: Uri, page1: Int): LoadedBook {
    val names = cbzIndexCache.get(uri.toString()) ?: run { val list = mutableListOf<String>(); ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory && ent.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) list.add(ent.name); ent = z.nextEntry } } }; list.sortedBy { natKey(it) }.also { cbzIndexCache.put(uri.toString(), it) } }
    val total = names.size.coerceAtLeast(1); val target = names.getOrNull((page1 - 1).coerceIn(0, total - 1)) ?: return LoadedBook(total, emptyList())
    var bmp: android.graphics.Bitmap? = null
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (ent.name == target) { val bytes = z.readBytes(); val bOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bOpts); var s = 1; while (bOpts.outWidth / s > 1400) s *= 2; bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }); break }; ent = z.nextEntry } } }
    return LoadedBook(total, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp!!)), true)) else emptyList())
  }
  private fun loadFb2(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(bytes), "", Parser.xmlParser())
    val bins = doc.select("binary").associate { ("#" + it.attr("id")) to it.text().replace(Regex("\\s+"), "") }
    val pages = mutableListOf<ReflowPage>()
    val secs = doc.select("body > section").ifEmpty { doc.select("body") }
    for (sec in secs) { val blocks = mutableListOf<ContentBlock>(); for (el in sec.select("title,subtitle,p,image")) { if (el.tagName() == "image") { val href = el.attr("l:href").ifEmpty { el.attr("xlink:href") }; bins[href]?.let { b64 -> runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull()?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp -> blocks.add(ContentBlock.Illustration(bmp)) } } } } else { val t = el.text().trim(); if (t.isNotEmpty()) { if (el.tagName().contains("title")) blocks.add(ContentBlock.Heading(t)) else { val firstP = blocks.none { it is ContentBlock.Paragraph } && t.length >= 24 && t[0].isLetter(); blocks.add(ContentBlock.Paragraph(t, dropCap = firstP)) } } } }; if (blocks.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, blocks)) }
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadCbr(ctx: Context, uri: Uri, page1: Int): LoadedBook {
    val tmp = java.io.File(ctx.cacheDir, "cbr_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".rar")
    if (!tmp.exists() || tmp.length() == 0L) ctx.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
    val hdr = ByteArray(8); val hn = runCatching { tmp.inputStream().use { it.read(hdr) } }.getOrDefault(0)
    if (hn >= 2 && hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte()) return loadCbz(ctx, uri, page1)
    if (hn >= 2 && hdr[0] == 0x37.toByte() && hdr[1] == 0x7A.toByte()) return loadCb7(ctx, uri, page1)
    return LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph("RAR-compressed .CBR files are not supported in F-Droid open-source builds. Rename or repack as .CBZ or .CB7 to view.")))))
  }
  private fun loadDjvu(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return LoadedBook(1, emptyList())
    val pages = mutableListOf<ReflowPage>()
    var i = 0
    while (i + 8 <= bytes.size) {
      val tag = String(bytes, i, 4, Charsets.ISO_8859_1)
      if (tag == "TXTa" || tag == "TXTz") {
        val len = java.nio.ByteBuffer.wrap(bytes, i + 4, 4).int
        if (len in 4..(bytes.size - i - 8)) {
          val rawChunk = bytes.copyOfRange(i + 8, i + 8 + len)
          val txtBytes = if (tag == "TXTz") runCatching { java.util.zip.InflaterInputStream(java.io.ByteArrayInputStream(rawChunk)).use { it.readBytes() } }.getOrDefault(ByteArray(0)) else rawChunk
          if (txtBytes.size > 3) {
            val tLen = ((txtBytes[0].toInt() and 0xFF) shl 16) or ((txtBytes[1].toInt() and 0xFF) shl 8) or (txtBytes[2].toInt() and 0xFF)
            val body = String(txtBytes, 3, tLen.coerceIn(0, (txtBytes.size - 3).coerceAtLeast(0)), Charsets.UTF_8).trim()
            if (body.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, body.split(Regex("\\r?\\n\\s*\\r?\\n")).mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() }?.let { s -> ContentBlock.Paragraph(s) } }))
          }
        }
        i += 8 + len.coerceAtLeast(0) + (len and 1)
      } else i++
    }
    if (pages.isEmpty()) pages.add(ReflowPage(1, listOf(ContentBlock.Paragraph("This DJVU archive contains no embedded OCR text layer. Convert raster-only DJVU scans to PDF or CBZ for full image rendering."))))
    return LoadedBook(pages.size, pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadCb7(ctx: Context, uri: Uri, page1: Int): LoadedBook {
    val tmp = java.io.File(ctx.cacheDir, "cb7_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".7z")
    if (!tmp.exists()) ctx.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
    val names = cbzIndexCache.get(uri.toString()) ?: run { val list = mutableListOf<String>(); org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(tmp).get().use { sz -> var e = sz.nextEntry; while (e != null) { if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) list.add(e.name); e = sz.nextEntry } }; list.sortedBy { natKey(it) }.also { cbzIndexCache.put(uri.toString(), it) } }
    val total = names.size.coerceAtLeast(1); val target = names.getOrNull((page1 - 1).coerceIn(0, total - 1)) ?: return LoadedBook(total, emptyList())
    var bmp: android.graphics.Bitmap? = null
    org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(tmp).get().use { sz -> var e = sz.nextEntry; while (e != null) { if (e.name == target) { val szLen = e.size.toInt().coerceIn(0, 32_000_000); val bytes = ByteArray(szLen); var off = 0; while (off < szLen) { val r = sz.read(bytes, off, szLen - off); if (r <= 0) break; off += r }; val bOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bOpts); var s = 1; while (bOpts.outWidth / s > 1400) s *= 2; bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }); break }; e = sz.nextEntry } }
    return LoadedBook(total, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp!!)), true)) else emptyList())
  }
  private fun loadOdt(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory) files[ent.name.replace('\\','/')] = z.readBytes(); ent = z.nextEntry } } }
    val xml = files["content.xml"] ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(xml, Charsets.UTF_8), "", Parser.xmlParser())
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (el in doc.select("text|h, text|p")) { val t = el.text().trim(); if (t.isEmpty()) continue; val isH = el.tagName().endsWith(":h") && t.length < 90; if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length }
    files.filterKeys { it.startsWith("Pictures/") }.values.forEach { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp -> cur.add(ContentBlock.Illustration(bmp)) } }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadDocx(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory) files[ent.name.replace('\\','/')] = z.readBytes(); ent = z.nextEntry } } }
    val docXml = files["word/document.xml"] ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(docXml), "", Parser.xmlParser())
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (pEl in doc.select("w|p")) { val t = pEl.text().trim(); if (t.isEmpty()) continue; val st = pEl.selectFirst("w|pStyle")?.attr("w:val") ?: ""; val isH = st.startsWith("Heading", true) || st.equals("Title", true); if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length }
    files.filterKeys { it.startsWith("word/media/") }.values.forEach { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp -> cur.add(ContentBlock.Illustration(bmp)) } }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadMd(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val raw = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: return LoadedBook(1, emptyList())
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (blk in raw.split(Regex("\\r?\\n\\s*\\r?\\n"))) { val t = blk.trim(); if (t.isEmpty()) continue; val isH = t.startsWith("#"); val clean = t.trimStart('#').trim().replace(Regex("[*_`]+"), ""); if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(clean) else ContentBlock.Paragraph(clean)); chars += clean.length }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private fun loadHtml(ctx: Context, uri: Uri): LoadedBook {
    textBookCache.get(uri.toString())?.let { return it }
    val raw = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(raw)
    val pages = mutableListOf<ReflowPage>()
    val uPages = doc.select("div.page")
    if (uPages.isNotEmpty()) {
      for (up in uPages) {
        val blks = mutableListOf<ContentBlock>()
        for (el in up.select("h1,h2,h3,h4,p,div.fn > div")) {
          val t = el.text().trim(); if (t.isEmpty()) continue
          blks.add(if (el.tagName().startsWith("h")) ContentBlock.Heading(t) else ContentBlock.Paragraph(t))
        }
        if (blks.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, blks))
      }
    } else {
      val cur = mutableListOf<ContentBlock>(); var chars = 0
      for (el in doc.select("h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,dd,dt,figcaption,hr,img")) { val tg = el.tagName().lowercase();  if (tg == "img") { val src = el.attr("src"); if (src.startsWith("data:image") && src.contains("base64,")) runCatching { val b = android.util.Base64.decode(src.substringAfter("base64,"), android.util.Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp -> cur.add(ContentBlock.Illustration(bmp)) } }; continue }; if (tg == "hr") { cur.add(ContentBlock.Paragraph("* * *", align = 1)); continue }; val (rawT, sp) = RichTextParser.fromElement(el); val t = if (tg == "li" && rawT.isNotEmpty()) "\u2022 " + rawT else rawT; if (t.isEmpty()) continue; val isH = tg.startsWith("h"); val al = RichTextParser.parseAlign(el); if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }; cur.add(if (isH) ContentBlock.Heading(t, align = al) else ContentBlock.Paragraph(t, align = al, spans = sp, isQuote = tg == "blockquote")); chars += t.length }
      if (cur.isEmpty()) { val fallback = doc.body()?.text()?.trim().orEmpty(); if (fallback.isNotEmpty()) cur.add(ContentBlock.Paragraph(fallback)) }
      if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    }
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { textBookCache.put(uri.toString(), it) }
  }
  private val searchPageCache = android.util.LruCache<String, List<Pair<Int, String>>>(4)
  fun searchAllOccurrences(ctx: Context, book: BookEntity, query: String): List<SearchHit> {
    val q = query.trim(); if (q.isEmpty()) return emptyList()
    val rawPages = searchPageCache.get(book.uri) ?: run {
      val pages = if (book.format.equals("PDF", true)) { BookDiskCache.load(ctx, book)?.pages ?: PdfReflowEngine.extractAllTextPages(ctx, Uri.parse(book.uri)).also { if (it.isNotEmpty()) BookDiskCache.save(ctx, book, LoadedBook(it.size, it)) } } else load(ctx, book, 1).pages
      pages.map { pg -> pg.pageNumber to pg.blocks.joinToString("\n") { (it as? ContentBlock.Heading)?.label ?: (it as? ContentBlock.Paragraph)?.text.orEmpty() } }.also { if (it.isNotEmpty()) searchPageCache.put(book.uri, it) }
    }
    val hits = ArrayList<SearchHit>(); val qLen = q.length
    for ((pgNo, full) in rawPages) {
      if (full.isEmpty()) continue
      var idx = full.indexOf(q, 0, ignoreCase = true)
      while (idx >= 0) {
        val st = (idx - 28).coerceAtLeast(0); val en = (idx + qLen + 42).coerceAtMost(full.length)
        val snip = (if (st > 0) "…" else "") + full.substring(st, en).replace('\n', ' ').trim() + (if (en < full.length) "…" else "")
        hits.add(SearchHit(pgNo, idx.toFloat() / full.length.coerceAtLeast(1).toFloat(), snip))
        if (hits.size >= 1500) return hits
        idx = full.indexOf(q, idx + qLen, ignoreCase = true)
      }
    }
    return hits
  }
}