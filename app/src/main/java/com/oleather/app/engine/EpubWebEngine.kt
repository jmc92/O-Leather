package com.oleather.app.engine
import android.content.Context
import android.net.Uri
import android.util.LruCache
import android.webkit.WebResourceResponse
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.zip.ZipFile
internal object EpubWebEngine {
  data class SpineDoc(val index: Int, val path: String, val title: String)
  data class NavEntry(val title: String, val spineIndex: Int, val fragment: String, val href: String)
  data class Archive(val cacheFile: File, val spine: List<SpineDoc>, val pathToSpine: Map<String, Int>, val toc: List<NavEntry>, val entryNames: Map<String, String>) {
    fun readEntry(relPath: String): ByteArray? {
      val clean = normPath("", relPath)
      val actual = entryNames[clean] ?: entryNames[clean.lowercase()] ?: entryNames.entries.firstOrNull { it.key.endsWith("/${clean.substringAfterLast("/")}", true) }?.value ?: return null
      return runCatching { ZipFile(cacheFile).use { zf -> zf.getEntry(actual)?.let { zf.getInputStream(it).use { s -> s.readBytes() } } } }.getOrNull()
    }
  }
  private val archiveCache = LruCache<String, Archive>(4)
  internal fun normPath(base: String, rel: String): String {
    val dec = runCatching { URLDecoder.decode(rel, "UTF-8") }.getOrDefault(rel).substringBefore("#").substringBefore("?").replace(92.toChar().toString(), "/").trim()
    if (dec.isEmpty()) return ""
    val raw = if (base.isEmpty() || dec.startsWith("/")) dec else "$base/$dec"
    val stk = ArrayDeque<String>()
    for (seg in raw.split("/")) { when (seg) { "", "." -> Unit; ".." -> if (stk.isNotEmpty()) stk.removeLast(); else -> stk.addLast(seg) } }
    return stk.joinToString("/")
  }
  internal fun mimeFor(path: String): String = when (path.substringAfterLast(".", "").lowercase()) {
    "xhtml", "html", "htm" -> "text/html"
    "css" -> "text/css"
    "js" -> "application/javascript"
    "svg" -> "image/svg+xml"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "woff2" -> "font/woff2"
    "woff" -> "font/woff"
    "ttf" -> "font/ttf"
    "otf" -> "font/otf"
    else -> "application/octet-stream"
  }
  fun openArchive(ctx: Context, uriStr: String): Archive? {
    archiveCache.get(uriStr)?.let { return it }
    return runCatching {
      val u = Uri.parse(uriStr)
      val hex = MessageDigest.getInstance("SHA-256").digest(uriStr.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
      val dir = File(ctx.cacheDir, "epub_zip").apply { mkdirs() }
      val dst = File(dir, "$hex.epub")
      if (!dst.exists() || dst.length() == 0L) { ctx.contentResolver.openInputStream(u)?.use { ins -> FileOutputStream(dst).use { out -> ins.copyTo(out) } } }
      if (!dst.exists() || dst.length() == 0L) return@runCatching null
      val names = LinkedHashMap<String, String>()
      ZipFile(dst).use { zf -> val en = zf.entries(); while (en.hasMoreElements()) { val e = en.nextElement(); if (!e.isDirectory) { val np = normPath("", e.name); names[np] = e.name; names.putIfAbsent(np.lowercase(), e.name) } } }
      fun rd(p: String): String? { val a = names[p] ?: names[p.lowercase()] ?: return null; return ZipFile(dst).use { zf -> zf.getEntry(a)?.let { String(zf.getInputStream(it).readBytes(), Charsets.UTF_8) } } }
      val rawOpf = rd("META-INF/container.xml")?.let { Jsoup.parse(it, "", Parser.xmlParser()).selectFirst("*|rootfile")?.attr("full-path") } ?: names.keys.firstOrNull { it.endsWith(".opf", true) } ?: return@runCatching null
      val opfPath = normPath("", rawOpf); val baseDir = opfPath.substringBeforeLast("/", "")
      val opf = Jsoup.parse(rd(opfPath) ?: return@runCatching null, "", Parser.xmlParser())
      val man = opf.select("*|manifest > *|item").associate { it.attr("id") to normPath(baseDir, it.attr("href")) }
      var spinePaths = opf.select("*|spine > *|itemref").mapNotNull { man[it.attr("idref")] }.distinct()
      if (spinePaths.isEmpty()) spinePaths = names.values.filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) }.map { normPath("", it) }.distinct().sortedBy { MultiFormatEngine.natKey(it) }
      val pathToIdx = HashMap<String, Int>()
      val spineDocs = spinePaths.mapIndexed { idx, p -> pathToIdx[p.lowercase()] = idx; pathToIdx.putIfAbsent(p.substringAfterLast("/").lowercase(), idx); SpineDoc(idx, p, p.substringAfterLast("/").substringBeforeLast(".")) }
      val tocList = mutableListOf<NavEntry>()
      fun addNav(relDir: String, title: String, href: String) { val t = title.replace(Regex("[\\s\\u00A0]+"), " ").trim(); if (t.isEmpty() || href.isEmpty()) return; val dec = runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href); val fr = dec.substringAfter("#", ""); val cl = normPath(relDir, dec).lowercase(); val idx = pathToIdx[cl] ?: pathToIdx[cl.substringAfterLast("/")] ?: return; tocList.add(NavEntry(t, idx, fr, href)) }
      val navHref = opf.select("*|manifest > *|item").firstOrNull { it.attr("properties").split(Regex("\\s+")).contains("nav") }?.attr("href")?.let { normPath(baseDir, it) }
      if (navHref != null) rd(navHref)?.let { nb -> val navDoc = Jsoup.parse(nb); val navEl = navDoc.select("nav").firstOrNull { it.attr("epub:type").contains("toc", true) || it.attr("role").contains("doc-toc", true) } ?: navDoc.selectFirst("nav"); val nd = navHref.substringBeforeLast("/", ""); navEl?.select("a[href]")?.forEach { addNav(nd, it.text(), it.attr("href")) } }
      if (tocList.isEmpty()) { val ncxHref = opf.select("*|manifest > *|item").firstOrNull { it.attr("media-type").contains("ncx", true) }?.attr("href")?.let { normPath(baseDir, it) }; if (ncxHref != null) rd(ncxHref)?.let { xb -> val ncx = Jsoup.parse(xb, "", Parser.xmlParser()); val xd = ncxHref.substringBeforeLast("/", ""); ncx.select("*|navPoint").forEach { np -> addNav(xd, np.selectFirst("*|navLabel > *|text")?.text().orEmpty(), np.selectFirst("*|content")?.attr("src").orEmpty()) } } }
      if (tocList.isEmpty()) spineDocs.forEach { tocList.add(NavEntry(it.title, it.index, "", it.path)) }
      Archive(dst, spineDocs, pathToIdx, tocList, names).also { archiveCache.put(uriStr, it) }
    }.getOrNull()
  }
}
