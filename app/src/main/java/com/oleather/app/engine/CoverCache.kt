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
  private val gate = Semaphore(2)
  private fun saveThumb(raw: ByteArray, out: File) { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(raw, 0, raw.size, o); var s = 1; while (o.outWidth / s > 320) s *= 2; BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = s })?.let { b -> out.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; b.recycle() } }
  fun fileFor(ctx: Context, uri: String): File = File(File(ctx.filesDir, "covers").apply { mkdirs() }, "c_" + (uri.hashCode().toLong() and 0xffffffffL) + ".jpg")
  fun loadBitmap(ctx: Context, uri: String): Bitmap? = fileFor(ctx, uri).takeIf { it.exists() && it.length() > 0L }?.let { BitmapFactory.decodeFile(it.absolutePath) }
  fun probe(ctx: Context, book: BookEntity): Pair<Bitmap?, Int> { gate.acquire(); return try {
    val out = fileFor(ctx, book.uri); val uri = Uri.parse(book.uri)
    when (book.format.uppercase()) {
      "PDF" -> { var pages = book.totalPages; ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd -> PdfRenderer(pfd).use { r -> pages = r.pageCount.coerceAtLeast(1); if (!out.exists() || out.length() == 0L) r.openPage(0).use { pg -> val w = 200; val h = (200f * pg.height / pg.width).toInt().coerceAtLeast(1); val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); out.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; b.recycle() } } }; loadBitmap(ctx, book.uri) to pages }
      "EPUB" -> { var xhtml = 0; var bestImg: ByteArray? = null; ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var e = z.nextEntry; while (e != null) { val n = e.name.lowercase(); if (!e.isDirectory) { if (n.endsWith(".xhtml") || n.endsWith(".html")) xhtml++; else if (bestImg == null && n.substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) { val bytes = z.readBytes(); if (bytes.size > 4000) bestImg = bytes } }; e = z.nextEntry } } }; if ((!out.exists() || out.length() == 0L) && bestImg != null) { val opts = BitmapFactory.Options().apply { inSampleSize = 2 }; BitmapFactory.decodeByteArray(bestImg, 0, bestImg!!.size, opts)?.let { b -> out.outputStream().use { os -> b.compress(Bitmap.CompressFormat.JPEG, 80, os) }; b.recycle() } }; loadBitmap(ctx, book.uri) to (if (xhtml > 0) xhtml else MultiFormatEngine.load(ctx, book, 1).totalPages.coerceAtLeast(1)) }
      "CBZ" -> { var cnt = 0; ctx.contentResolver.openInputStream(uri)?.use { ins -> ZipInputStream(ins).use { z -> var e = z.nextEntry; while (e != null) { if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) { if (cnt == 0 && (!out.exists() || out.length() == 0L)) saveThumb(z.readBytes(), out); cnt++ }; e = z.nextEntry } } }; loadBitmap(ctx, book.uri) to cnt.coerceAtLeast(1) }
      "CBR" -> loadBitmap(ctx, book.uri) to 1
      "CB7" -> { var cnt = 0; val tmp = File(ctx.cacheDir, "cb7_" + (book.uri.hashCode().toLong() and 0xffffffffL) + ".7z"); if (!tmp.exists()) ctx.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }; org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setFile(tmp).get().use { sz -> var e = sz.nextEntry; while (e != null) { if (!e.isDirectory && e.name.lowercase().substringAfterLast(".") in setOf("jpg","jpeg","png","webp")) { if (cnt == 0 && (!out.exists() || out.length() == 0L)) { val szLen = e.size.toInt().coerceIn(0, 32_000_000); val b = ByteArray(szLen); var off = 0; while (off < szLen) { val r = sz.read(b, off, szLen - off); if (r <= 0) break; off += r }; saveThumb(b, out) }; cnt++ }; e = sz.nextEntry } }; loadBitmap(ctx, book.uri) to cnt.coerceAtLeast(1) }
      else -> null to MultiFormatEngine.load(ctx, book, 1).totalPages.coerceAtLeast(1)
    } } catch (_: Throwable) { null to book.totalPages.coerceAtLeast(1) } finally { gate.release() } }
}