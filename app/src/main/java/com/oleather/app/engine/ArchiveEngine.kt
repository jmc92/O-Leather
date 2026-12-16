package com.oleather.app.engine
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import org.jsoup.Jsoup
import java.util.zip.ZipInputStream
internal object ArchiveEngine {
  private fun decodeSampled(b: ByteArray, maxDim: Int = 1200): android.graphics.Bitmap? = runCatching { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null; var s = 1; while (o.outWidth / s > maxDim || o.outHeight / s > maxDim) s *= 2; BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) }.getOrNull()
  internal fun loadHtmlZip(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
    val files = LinkedHashMap<String, ByteArray>()
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { zis -> var e = zis.nextEntry; while (e != null) { if (!e.isDirectory) files[e.name.replace('\\', '/')] = zis.readBytes(); e = zis.nextEntry } } }
    if (files.keys.any { it.equals("META-INF/container.xml", true) }) return EpubParser.loadEpub(ctx, uri)
    val htmlEntry = files.entries.filter { it.key.endsWith(".html", true) || it.key.endsWith(".htm", true) }.maxByOrNull { it.value.size } ?: return LoadedBook(1, emptyList())
    val doc = Jsoup.parse(String(htmlEntry.value, Charsets.UTF_8))
    val pages = mutableListOf<ReflowPage>(); val cur = mutableListOf<ContentBlock>(); var chars = 0
    for (el in doc.select("h1,h2,h3,h4,p,li,blockquote,pre,img")) {
      val tag = el.tagName().lowercase()
      if (tag == "img") {
        val src = el.attr("src").substringAfterLast('/')
        val ib = files.entries.firstOrNull { it.key.substringAfterLast('/').equals(src, true) }?.value
        val bmp = if (ib != null) decodeSampled(ib) else null
        if (bmp != null && bmp.width > 40 && bmp.height > 40) cur.add(ContentBlock.Illustration(bmp))
      } else {
        val t = el.text().trim(); if (t.isEmpty()) continue
        val isH = tag.startsWith("h") && t.length < 90
        if ((isH || chars > 2200) && cur.isNotEmpty()) { pages.add(ReflowPage(pages.size + 1, cur.toList())); cur.clear(); chars = 0 }
        cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t)); chars += t.length
      }
    }
    if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
    return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  internal fun loadCbz(ctx: Context, uri: Uri, page1: Int): LoadedBook {
    val tmp = java.io.File(ctx.cacheDir, "cbz_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".zip"); if (!tmp.exists() || tmp.length() == 0L) runCatching { ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { i.copyTo(it) } } }; if (tmp.exists() && tmp.length() > 0L) return runCatching { java.util.zip.ZipFile(tmp).use { zf -> val names = MultiFormatEngine.cbzIndexCache.get(uri.toString()) ?: run { val l = mutableListOf<String>(); val en = zf.entries(); while (en.hasMoreElements()) { val e = en.nextElement(); if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) l.add(e.name) }; l.sortedBy { MultiFormatEngine.natKey(it) }.also { MultiFormatEngine.cbzIndexCache.put(uri.toString(), it) } }; val tot = names.size.coerceAtLeast(1); val tgt = names.getOrNull((page1 - 1).coerceIn(0, tot - 1)) ?: return@use LoadedBook(tot, emptyList()); val ent = zf.getEntry(tgt) ?: return@use LoadedBook(tot, emptyList()); val b = zf.getInputStream(ent).use { it.readBytes() }; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); var sc = 1; while (o.outWidth / sc > 1400) sc *= 2; val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sc }); LoadedBook(tot, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp)), true)) else emptyList()) } }.getOrDefault(LoadedBook(1, emptyList()))
    val names = MultiFormatEngine.cbzIndexCache.get(uri.toString()) ?: run { val list = mutableListOf<String>(); ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (!ent.isDirectory && ent.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) list.add(ent.name); ent = z.nextEntry } } }; list.sortedBy { MultiFormatEngine.natKey(it) }.also { MultiFormatEngine.cbzIndexCache.put(uri.toString(), it) } }
    val total = names.size.coerceAtLeast(1); val target = names.getOrNull((page1 - 1).coerceIn(0, total - 1)) ?: return LoadedBook(total, emptyList())
    var bmp: android.graphics.Bitmap? = null
    ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var ent = z.nextEntry; while (ent != null) { if (ent.name == target) { val bytes = z.readBytes(); val bOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bOpts); var s = 1; while (bOpts.outWidth / s > 1400) s *= 2; bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }); break }; ent = z.nextEntry } } }
    return LoadedBook(total, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp!!)), true)) else emptyList())
  }
  internal fun loadCbr(ctx: Context, uri: Uri, page1: Int): LoadedBook {
    val tmp = java.io.File(ctx.cacheDir, "cbr_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".rar")
    if (!tmp.exists() || tmp.length() == 0L) ctx.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
    val hdr = ByteArray(8); val hn = runCatching { tmp.inputStream().use { it.read(hdr) } }.getOrDefault(0)
    if (hn >= 2 && hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte()) return loadCbz(ctx, uri, page1)
    if (hn >= 2 && hdr[0] == 0x37.toByte() && hdr[1] == 0x7A.toByte()) return loadCb7(ctx, uri, page1)
    return LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph("RAR-compressed .CBR files are not supported in F-Droid open-source builds. Rename or repack as .CBZ or .CB7 to view.")))))
  }
  internal fun loadDjvu(ctx: Context, uri: Uri): LoadedBook {
    MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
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
    return LoadedBook(pages.size, pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
  }
  internal fun loadCb7(ctx: Context, uri: Uri, page1: Int): LoadedBook = runCatching {
    val tmp = java.io.File(ctx.cacheDir, "cb7_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".7z")
    if (!tmp.exists()) ctx.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
    val names = MultiFormatEngine.cbzIndexCache.get(uri.toString()) ?: run { val list = mutableListOf<String>(); org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(tmp).get().use { sz -> var e = sz.nextEntry; while (e != null) { if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) list.add(e.name); e = sz.nextEntry } }; list.sortedBy { MultiFormatEngine.natKey(it) }.also { MultiFormatEngine.cbzIndexCache.put(uri.toString(), it) } }
    val total = names.size.coerceAtLeast(1); val target = names.getOrNull((page1 - 1).coerceIn(0, total - 1)) ?: return LoadedBook(total, emptyList())
    var bmp: android.graphics.Bitmap? = null
    org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(tmp).get().use { sz -> var e = sz.nextEntry; while (e != null) { if (e.name == target) { val szLen = e.size.toInt().coerceIn(0, 32_000_000); val bytes = ByteArray(szLen); var off = 0; while (off < szLen) { val r = sz.read(bytes, off, szLen - off); if (r <= 0) break; off += r }; val bOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bOpts); var s = 1; while (bOpts.outWidth / s > 1400) s *= 2; bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }); break }; e = sz.nextEntry } }
    LoadedBook(total, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp!!)), true)) else emptyList())
  }.getOrDefault(LoadedBook(1, emptyList()))
}
