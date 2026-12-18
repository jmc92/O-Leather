package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.JsonWriter
import android.util.LruCache
import com.oleather.app.data.BookEntity
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

internal object BookDiskCache {
    private val HEX = "0123456789abcdef".toCharArray()
    private const val MAX_JSON_BYTES = 32_000_000L
    internal fun spillImage(ctx: Context, uriStr: String, idx: Int, bmp: Bitmap, spTag: String = ""): ContentBlock.Illustration {
        val idir = File(ctx.cacheDir, "book_imgs").apply { mkdirs() }
        val tag = (uriStr.hashCode().toLong() and 0xffffffffL).toString(16)
        val mid = if (spTag.isNotEmpty()) "_${spTag}" else ""
        val ifile = File(idir, "ep_${tag}${mid}_$idx.webp")
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        val ok = runCatching { ifile.outputStream().use { bmp.compress(fmt, 82, it) } }.getOrDefault(false)
        return if (ok && ifile.exists() && ifile.length() > 0L) {
            val stub = Bitmap.createBitmap(bmp.width.coerceAtMost(960), bmp.height.coerceAtMost(960), Bitmap.Config.ALPHA_8)
            bmp.recycle()
            ContentBlock.Illustration(stub, imagePath = ifile.absolutePath)
        } else ContentBlock.Illustration(bmp)
    }

    private val imgCache = LruCache<String, Bitmap>(16)

    internal fun decodeCachedImage(path: String?): Bitmap? {
        if (path.isNullOrEmpty()) return null
        imgCache.get(path)?.let { if (!it.isRecycled) return it }
        val f = File(path)
        if (!f.exists() || f.length() == 0L) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
            var s = 1
            while (opts.outWidth / s > 960 || opts.outHeight / s > 960) s *= 2
            val dec = BitmapFactory.Options().apply {
                inSampleSize = s
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, dec)?.also { imgCache.put(path, it) }
        }.getOrNull()
    }

    private fun fileFor(ctx: Context, book: BookEntity): File {
        val dig = MessageDigest.getInstance("SHA-256").digest((book.uri + "|v36|" + book.format).toByteArray())
        val chars = CharArray(dig.size * 2)
        for (i in dig.indices) {
            val v = dig[i].toInt() and 0xff
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0f]
        }
        val hex = String(chars)
        val dir = File(ctx.cacheDir, "book_index").apply { mkdirs() }
        return File(dir, "$hex.json")
    }

    private fun readAnchors(obj: JSONObject): List<String> {
        val ja = obj.optJSONArray("an") ?: return emptyList()
        return (0 until ja.length()).map { ja.getString(it) }
    }

    private fun writeAnchors(jw: JsonWriter, anchors: List<String>) {
        if (anchors.isNotEmpty()) {
            jw.name("an").beginArray()
            anchors.forEach { jw.value(it) }
            jw.endArray()
        }
    }

    fun load(ctx: Context, book: BookEntity): LoadedBook? {
        val f = fileFor(ctx, book)
        if (!f.exists() || f.length() < 10L) return null
        if (f.length() > MAX_JSON_BYTES) {
            f.delete()
            return null
        }
        val imgRoot = File(ctx.cacheDir, "book_imgs").canonicalFile.path + File.separator
        return runCatching {
            val root = JSONObject(f.readText())
            val tot = root.getInt("total")
            val pArr = root.getJSONArray("pages")
            val pages = (0 until pArr.length()).map { i ->
                val po = pArr.getJSONObject(i)
                val bArr = po.getJSONArray("blocks")
                val blks = (0 until bArr.length()).mapNotNull { j ->
                    val bo = bArr.getJSONObject(j)
                    when (bo.getString("k")) {
                        "h" -> ContentBlock.Heading(
                                label = bo.getString("t"),
                                bold = bo.optBoolean("b", true),
                                align = bo.optInt("a", 1),
                                linkPage = if (bo.has("lp")) bo.getInt("lp") else null,
                                linkTarget = if (bo.has("lt")) bo.getString("lt") else null,
                                anchors = readAnchors(bo)
                        )
                        "p" -> {
                            val sArr = bo.optJSONArray("sp")
                            val spans = if (sArr == null) emptyList() else (0 until sArr.length()).map { k ->
                                val so = sArr.getJSONObject(k)
                                RichSpan(
                                        start = so.getInt("s"),
                                        end = so.getInt("e"),
                                        bold = so.optBoolean("b"),
                                        italic = so.optBoolean("i"),
                                        underline = so.optBoolean("u"),
                                        code = so.optBoolean("c"),
                                        linkPage = if (so.has("lp")) so.getInt("lp") else null,
                                        linkTarget = if (so.has("lt")) so.getString("lt") else null
                                )
                            }
                            ContentBlock.Paragraph(
                                    text = bo.getString("t"),
                                    bold = bo.optBoolean("b"),
                                    align = bo.optInt("a"),
                                    linkPage = if (bo.has("lp")) bo.getInt("lp") else null,
                                    spans = spans,
                                    isQuote = bo.optBoolean("q"),
                                    linkTarget = if (bo.has("lt")) bo.getString("lt") else null,
                                    anchors = readAnchors(bo)
                            )
                        }
                        "img" -> {
                            val p = bo.optString("path")
                            val cf = if (p.isNotEmpty()) File(p).canonicalFile else null
                            if (cf != null && cf.path.startsWith(imgRoot) && cf.exists()) {
                                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(cf.absolutePath, opts)
                                if (opts.outWidth > 0 && opts.outHeight > 0) {
                                    val stub = Bitmap.createBitmap(opts.outWidth.coerceAtMost(960), opts.outHeight.coerceAtMost(960), Bitmap.Config.ALPHA_8)
                                    ContentBlock.Illustration(stub, anchors = readAnchors(bo), imagePath = cf.absolutePath)
                                } else null
                            } else null
                        }
                        else -> null
                    }
                }
                ReflowPage(po.getInt("pg"), blks, po.optBoolean("sf"))
            }
            LoadedBook(tot, pages)
        }.onFailure { f.delete() }.getOrNull()
    }

    fun save(ctx: Context, book: BookEntity, lb: LoadedBook) =
            synchronized(this) {
                runCatching {
                    val dst = fileFor(ctx, book)
                    val jtmp = File(dst.parentFile, "${dst.name}.${Thread.currentThread().id}.tmp")
                    val idir = File(ctx.cacheDir, "book_imgs").apply { mkdirs() }
                    JsonWriter(jtmp.outputStream().bufferedWriter()).use { jw ->
                        jw.beginObject()
                        jw.name("total").value(lb.totalPages)
                        jw.name("pages").beginArray()
                        for (pg in lb.pages) {
                            jw.beginObject()
                            jw.name("pg").value(pg.pageNumber)
                            jw.name("sf").value(pg.isScannedFallback)
                            jw.name("blocks").beginArray()
                            var bIdx = 0
                            for (b in pg.blocks) {
                                when (b) {
                                    is ContentBlock.Heading -> {
                                        jw.beginObject()
                                        jw.name("k").value("h")
                                        jw.name("t").value(b.label)
                                        jw.name("b").value(b.bold)
                                        jw.name("a").value(b.align)
                                        if (b.linkPage != null) jw.name("lp").value(b.linkPage)
                                        if (b.linkTarget != null) jw.name("lt").value(b.linkTarget)
                                        writeAnchors(jw, b.anchors)
                                        jw.endObject()
                                    }
                                    is ContentBlock.Paragraph -> {
                                        jw.beginObject()
                                        jw.name("k").value("p")
                                        jw.name("t").value(b.text)
                                        jw.name("b").value(b.bold)
                                        jw.name("a").value(b.align)
                                        jw.name("q").value(b.isQuote)
                                        if (b.spans.isNotEmpty()) {
                                            jw.name("sp").beginArray()
                                            b.spans.forEach { sp ->
                                                jw.beginObject()
                                                jw.name("s").value(sp.start)
                                                jw.name("e").value(sp.end)
                                                jw.name("b").value(sp.bold)
                                                jw.name("i").value(sp.italic)
                                                jw.name("u").value(sp.underline)
                                                jw.name("c").value(sp.code)
                                                if (sp.linkPage != null) jw.name("lp").value(sp.linkPage)
                                                if (sp.linkTarget != null) jw.name("lt").value(sp.linkTarget)
                                                jw.endObject()
                                            }
                                            jw.endArray()
                                        }
                                        if (b.linkPage != null) jw.name("lp").value(b.linkPage)
                                        if (b.linkTarget != null) jw.name("lt").value(b.linkTarget)
                                        writeAnchors(jw, b.anchors)
                                        jw.endObject()
                                    }
                                    is ContentBlock.Illustration -> {
                                        val ifile = File(idir, "${dst.nameWithoutExtension}_${pg.pageNumber}_$bIdx.webp")
                                        if (!ifile.exists()) {
                                            val existing = b.imagePath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
                                            if (existing != null) {
                                                runCatching { existing.copyTo(ifile, overwrite = true) }
                                            } else if (!b.bitmap.isRecycled) {
                                                val tmp = File(idir, "${ifile.name}.${Thread.currentThread().id}.tmp")
                                                val fmt = if (Build.VERSION.SDK_INT >= 30) {
                                                    Bitmap.CompressFormat.WEBP_LOSSY
                                                } else {
                                                    @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                                                }
                                                val ok = runCatching {
                                                    tmp.outputStream().use { b.bitmap.compress(fmt, 82, it) }
                                                }.getOrDefault(false)
                                                if (!ok || !tmp.renameTo(ifile)) tmp.delete()
                                            }
                                        }
                                        jw.beginObject()
                                        jw.name("k").value("img")
                                        jw.name("path").value(ifile.absolutePath)
                                        writeAnchors(jw, b.anchors)
                                        jw.endObject()
                                    }
                                }
                                bIdx++
                            }
                            jw.endArray()
                            jw.endObject()
                        }
                        jw.endArray()
                        jw.endObject()
                    }
                    if (!jtmp.renameTo(dst)) {
                        runCatching { jtmp.copyTo(dst, overwrite = true) }; jtmp.delete()
                    }
                    val all = (File(ctx.cacheDir, "book_index").listFiles().orEmpty().toList() + File(ctx.cacheDir, "book_imgs").listFiles().orEmpty().toList()).sortedBy { it.lastModified() }
                    var totB = all.sumOf { it.length() }
                    val imgDir = File(ctx.cacheDir, "book_imgs")
                    for (f in all) {
                        if (totB <= 125_000_000L) break
                        totB -= f.length()
                        if (f.parentFile?.name == "book_index") {
                            val pref = "${f.nameWithoutExtension}_$"
                            imgDir.listFiles()?.filter { it.name.startsWith(pref) }?.forEach {
                                totB -= it.length()
                                it.delete()
                            }
                        }
                        f.delete()
                    }
                }
            }
}
