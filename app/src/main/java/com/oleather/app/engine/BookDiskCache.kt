package com.oleather.app.engine
import android.content.Context
import com.oleather.app.data.BookEntity
import org.json.*
import java.io.File
import java.security.MessageDigest
internal object BookDiskCache {
  private fun fileFor(ctx: Context, book: BookEntity): File {
    val dig = MessageDigest.getInstance("SHA-256").digest((book.uri + "|v34|" + book.format).toByteArray())
    val hex = dig.joinToString("") { "%02x".format(it) }
    val dir = File(ctx.cacheDir, "book_index").apply { mkdirs() }
    return File(dir, "$hex.json")
  }
  fun load(ctx: Context, book: BookEntity): LoadedBook? = runCatching {
    val f = fileFor(ctx, book); if (!f.exists() || f.length() < 10L) return null
    val root = JSONObject(f.readText())
    val tot = root.getInt("total")
    val pArr = root.getJSONArray("pages")
    val pages = (0 until pArr.length()).map { i ->
      val po = pArr.getJSONObject(i)
      val bArr = po.getJSONArray("blocks")
      val blks = (0 until bArr.length()).mapNotNull { j ->
        val bo = bArr.getJSONObject(j)
        when (bo.getString("k")) {
          "h" -> ContentBlock.Heading(bo.getString("t"), bo.optBoolean("b", true), bo.optInt("a", 1), if (bo.has("lp")) bo.getInt("lp") else null, if (bo.has("lt")) bo.getString("lt") else null, bo.optJSONArray("an")?.let { ja -> (0 until ja.length()).map { ja.getString(it) } }.orEmpty())
          "p" -> {
            val sArr = bo.optJSONArray("sp")
            val spans = if (sArr == null) emptyList() else (0 until sArr.length()).map { k -> val so = sArr.getJSONObject(k); RichSpan(so.getInt("s"), so.getInt("e"), so.optBoolean("b"), so.optBoolean("i"), so.optBoolean("u"), so.optBoolean("c"), if (so.has("lp")) so.getInt("lp") else null, if (so.has("lt")) so.getString("lt") else null) }
            ContentBlock.Paragraph(bo.getString("t"), bo.optBoolean("b"), bo.optInt("a"), if (bo.has("lp")) bo.getInt("lp") else null, spans, bo.optBoolean("q"), false, if (bo.has("lt")) bo.getString("lt") else null, bo.optJSONArray("an")?.let { ja -> (0 until ja.length()).map { ja.getString(it) } }.orEmpty())
          }
          "img" -> { val p = bo.optString("path"); val bmp = if (p.isNotEmpty() && File(p).exists()) android.graphics.BitmapFactory.decodeFile(p) else null; if (bmp != null) ContentBlock.Illustration(bmp, anchors = bo.optJSONArray("an")?.let { ja -> (0 until ja.length()).map { ja.getString(it) } }.orEmpty()) else null }
          else -> null
        }
      }
      ReflowPage(po.getInt("pg"), blks, po.optBoolean("sf"))
    }
    LoadedBook(tot, pages)
  }.getOrNull()
  fun save(ctx: Context, book: BookEntity, lb: LoadedBook) {
    runCatching {
      
      val pArr = JSONArray()
      for (pg in lb.pages) {
        val bArr = JSONArray()
        for (b in pg.blocks) {
          when (b) {
            is ContentBlock.Heading -> bArr.put(JSONObject().put("k","h").put("t",b.label).put("b",b.bold).put("a",b.align).apply { if (b.linkPage != null) put("lp",b.linkPage); if (b.linkTarget != null) put("lt",b.linkTarget); if (b.anchors.isNotEmpty()) put("an",JSONArray(b.anchors)) })
            is ContentBlock.Paragraph -> {
              val sArr = JSONArray(); b.spans.forEach { sArr.put(JSONObject().put("s",it.start).put("e",it.end).put("b",it.bold).put("i",it.italic).put("u",it.underline).put("c",it.code).apply { if (it.linkPage != null) put("lp", it.linkPage); if (it.linkTarget != null) put("lt", it.linkTarget) }) }
              bArr.put(JSONObject().put("k","p").put("t",b.text).put("b",b.bold).put("a",b.align).put("q",b.isQuote).put("sp",sArr).apply { if (b.linkPage != null) put("lp",b.linkPage); if (b.linkTarget != null) put("lt",b.linkTarget); if (b.anchors.isNotEmpty()) put("an",JSONArray(b.anchors)) })
            }
            is ContentBlock.Illustration -> { val idir = File(ctx.cacheDir, "book_imgs").apply { mkdirs() }; val ifile = File(idir, "${fileFor(ctx, book).nameWithoutExtension}_${pg.pageNumber}_${bArr.length()}.png"); if (!ifile.exists()) ifile.outputStream().use { b.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }; bArr.put(JSONObject().put("k","img").put("path",ifile.absolutePath).apply { if (b.anchors.isNotEmpty()) put("an",JSONArray(b.anchors)) }) }
          }
        }
        pArr.put(JSONObject().put("pg",pg.pageNumber).put("sf",pg.isScannedFallback).put("blocks",bArr))
      }
      fileFor(ctx, book).writeText(JSONObject().put("total",lb.totalPages).put("pages",pArr).toString())
      val all = (File(ctx.cacheDir, "book_index").listFiles().orEmpty().toList() + File(ctx.cacheDir, "book_imgs").listFiles().orEmpty().toList()).sortedBy { it.lastModified() }; var totB = all.sumOf { it.length() }; for (f in all) { if (totB <= 125_000_000L) break; totB -= f.length(); f.delete() }
    }
  }
}