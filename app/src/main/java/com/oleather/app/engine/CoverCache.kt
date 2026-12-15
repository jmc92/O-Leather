package com.oleather.app.engine
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.oleather.app.data.BookEntity
import java.io.File
import java.util.concurrent.Semaphore
import java.util.zip.ZipInputStream
object CoverCache {
  private val gate = Semaphore(4); internal val memCache = android.util.LruCache<String, Bitmap>(120)
  private fun saveThumb(raw: ByteArray, out: File) { runCatching { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(raw, 0, raw.size, o); if (o.outWidth <= 0 || o.outHeight <= 0) return; var s = 1; while (o.outWidth / s > 320 || o.outHeight / s > 320) s *= 2; BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = s })?.let { b -> val tmp = File(out.parentFile, out.name + ".tmp"); tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; b.recycle(); tmp.renameTo(out) } } }
  fun fileFor(ctx: Context, uri: String): File = File(File(ctx.filesDir, "covers").apply { mkdirs() }, "c_" + (uri.hashCode().toLong() and 0xffffffffL) + ".jpg")
  fun loadBitmap(ctx: Context, uri: String): Bitmap? { memCache.get(uri)?.let { if (!it.isRecycled) return it }; return fileFor(ctx, uri).takeIf { it.exists() && it.length() > 0L }?.let { BitmapFactory.decodeFile(it.absolutePath)?.also { bmp -> memCache.put(uri, bmp) } } }
  fun probe(ctx: Context, book: BookEntity): Pair<Bitmap?, Int> { gate.acquire(); return try {
    val out = fileFor(ctx, book.uri); val uri = Uri.parse(book.uri)
    when (book.format.uppercase()) {
      "PDF" -> { var pages = book.totalPages; ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd -> PdfRenderer(pfd).use { r -> pages = r.pageCount.coerceAtLeast(1); if (!out.exists() || out.length() == 0L) r.openPage(0).use { pg -> val w = 200; val h = (200f * pg.height / pg.width).toInt().coerceAtLeast(1); val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); out.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; b.recycle() } } }; loadBitmap(ctx, book.uri) to pages }
      "EPUB" -> { var spineCnt = book.totalPages.coerceAtLeast(1); if (!out.exists() || out.length() == 0L) { var bestImg: ByteArray? = null; runCatching { ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var e = z.nextEntry; while (e != null) { val n = e.name.lowercase(); if (!e.isDirectory && n.substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) { val bytes = z.readBytes(); if (bytes.size > (bestImg?.size ?: 4000)) { bestImg = bytes; if (n.contains("cover")) break } }; e = z.nextEntry } } } }; if (bestImg != null) saveThumb(bestImg!!, out) }; loadBitmap(ctx, book.uri) to spineCnt }
      "CBZ" -> { var cnt = 0; ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var e = z.nextEntry; while (e != null) { if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) { if (cnt == 0 && (!out.exists() || out.length() == 0L)) saveThumb(z.readBytes(), out); cnt++ }; e = z.nextEntry } } }; loadBitmap(ctx, book.uri) to cnt.coerceAtLeast(1) }
      "CBR" -> { val cb = ArchiveEngine.loadCbr(ctx, uri, 1); if (!out.exists() || out.length() == 0L) cb.pages.firstOrNull()?.blocks?.filterIsInstance<ContentBlock.Illustration>()?.firstOrNull()?.bitmap?.let { b -> val tmp = File(out.parentFile, out.name + ".tmp"); tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; tmp.renameTo(out) }; loadBitmap(ctx, book.uri) to cb.totalPages.coerceAtLeast(1) }
      "CB7" -> { var cnt = 0; val tmp = File(ctx.cacheDir, "cb7_" + (book.uri.hashCode().toLong() and 0xffffffffL) + ".7z"); if (!tmp.exists()) ctx.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }; org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(tmp).get().use { sz -> var e = sz.nextEntry; while (e != null) { if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) { if (cnt == 0 && (!out.exists() || out.length() == 0L)) { val szLen = e.size.toInt().coerceIn(0, 32_000_000); val b = ByteArray(szLen); var off = 0; while (off < szLen) { val r = sz.read(b, off, szLen - off); if (r <= 0) break; off += r }; saveThumb(b, out) }; cnt++ }; e = sz.nextEntry } }; loadBitmap(ctx, book.uri) to cnt.coerceAtLeast(1) }
      else -> null to MultiFormatEngine.load(ctx, book, 1).totalPages.coerceAtLeast(1)
    } } catch (_: Throwable) { null to book.totalPages.coerceAtLeast(1) } finally { gate.release() } }
}