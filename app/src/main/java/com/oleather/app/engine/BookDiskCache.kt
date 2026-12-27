package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.JsonWriter
import android.util.LruCache
import androidx.core.graphics.createBitmap
import com.oleather.app.data.BookEntity
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

internal object BookDiskCache {
    private val HEX = "0123456789abcdef".toCharArray()
    private const val MAX_JSON_BYTES = 32_000_000L
    internal var highRes: Boolean = false
    internal fun clearMemoryCache() {
        imgCache.evictAll()
    }

    internal fun spillImage(
        ctx: Context, uriStr: String, idx: Int, bmp: Bitmap, spTag: String = ""
    ): ContentBlock.Illustration {
        val idir = File(ctx.cacheDir, "book_imgs").apply { mkdirs() }
        val tag = (uriStr.hashCode().toLong() and 0xffffffffL).toString(16)
        val mid = if (spTag.isNotEmpty()) "_${spTag}" else ""
        val ifile = File(idir, "ep_${tag}${mid}_$idx.webp")
        val fmt =
            if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        val ok = runCatching {
            ifile.outputStream().use { bmp.compress(fmt, if (highRes) 95 else 82, it) }
        }.getOrDefault(false)
        return if (ok && ifile.exists() && ifile.length() > 0L) {
            val maxS = if (highRes) 2400 else 960
            val sc = minOf(1f, maxS.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
            val stub = createBitmap(
                (bmp.width * sc).toInt().coerceAtLeast(1),
                (bmp.height * sc).toInt().coerceAtLeast(1),
                Bitmap.Config.ALPHA_8
            )
            if (!bmp.isRecycled) imgCache.put(ifile.absolutePath, bmp)
            ContentBlock.Illustration(stub, imagePath = ifile.absolutePath)
        } else ContentBlock.Illustration(bmp)
    }

    internal fun spillRawImage(
        ctx: Context, uriStr: String, idx: Int, rawBytes: ByteArray, spTag: String = ""
    ): ContentBlock.Illustration? {
        if (rawBytes.isEmpty() || rawBytes.size > 16_000_000) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val maxS = if (highRes) 2400 else 960
        val sc = minOf(1f, maxS.toFloat() / maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1))
        val idir = File(ctx.cacheDir, "book_imgs").apply { mkdirs() }
        val tag = (uriStr.hashCode().toLong() and 0xffffffffL).toString(16)
        val mid = if (spTag.isNotEmpty()) "_${spTag}" else ""
        val ifile = File(idir, "ep_${tag}${mid}_$idx.bin")
        if (!ifile.exists() || ifile.length() == 0L) {
            val ok = runCatching {
                ifile.writeBytes(rawBytes)
                true
            }.getOrDefault(false)
            if (!ok || !ifile.exists() || ifile.length() == 0L) return null
        }
        val stub = createBitmap(
            (opts.outWidth * sc).toInt().coerceAtLeast(1),
            (opts.outHeight * sc).toInt().coerceAtLeast(1),
            Bitmap.Config.ALPHA_8
        )
        return ContentBlock.Illustration(stub, imagePath = ifile.absolutePath)
    }

    private val imgCache = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    internal fun decodeCachedImage(path: String?): Bitmap? {
        if (path.isNullOrEmpty()) return null
        imgCache.get(path)?.let { if (!it.isRecycled) return it }
        val f = File(path)
        if (!f.exists() || f.length() == 0L) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
            val lim = if (highRes) 2400 else 960
            var s = 1
            while (opts.outWidth / s > lim || opts.outHeight / s > lim) s *= 2
            val dec = BitmapFactory.Options().apply {
                inSampleSize = s
                inPreferredConfig = if (highRes) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, dec)?.also { imgCache.put(path, it) }
        }.getOrNull()
    }

    private fun fileFor(ctx: Context, book: BookEntity): File {
        val dig = MessageDigest.getInstance("SHA-256")
            .digest((book.uri + (if (highRes) "|v38_hr|" else "|v37|") + book.format).toByteArray())
        val chars = CharArray(dig.size * 2)
        for (i in dig.indices) {
            val v = dig[i].toInt() and 0xff
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0f]
        }
        val dir = File(ctx.cacheDir, "book_index").apply { mkdirs() }
        return File(dir, "${String(chars)}.json")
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
                            bo.getString("t"),
                            bo.optBoolean("b", true),
                            bo.optInt("a", 1),
                            if (bo.has("lp")) bo.getInt("lp") else null,
                            if (bo.has("lt")) bo.getString("lt") else null,
                            readAnchors(bo)
                        )

                        "p" -> {
                            val sArr = bo.optJSONArray("sp")
                            val spans =
                                if (sArr == null) emptyList() else (0 until sArr.length()).map { k ->
                                    val so = sArr.getJSONObject(k)
                                    RichSpan(
                                        so.getInt("s"),
                                        so.getInt("e"),
                                        so.optBoolean("b"),
                                        so.optBoolean("i"),
                                        so.optBoolean("u"),
                                        so.optBoolean("c"),
                                        if (so.has("lp")) so.getInt("lp") else null,
                                        if (so.has("lt")) so.getString("lt") else null
                                    )
                                }
                            ContentBlock.Paragraph(
                                bo.getString("t"),
                                bo.optBoolean("b"),
                                bo.optInt("a", 0),
                                if (bo.has("lp")) bo.getInt("lp") else null,
                                spans,
                                bo.optBoolean("q"),
                                linkTarget = if (bo.has("lt")) bo.getString("lt") else null,
                                anchors = readAnchors(bo)
                            )
                        }

                        "img" -> {
                            val p = bo.optString("path")
                            val cf = if (p.isNotEmpty()) File(p).canonicalFile else null
                            if (cf != null && cf.path.startsWith(imgRoot) && cf.exists()) {
                                val opts =
                                    BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(cf.absolutePath, opts)
                                if (opts.outWidth > 0 && opts.outHeight > 0) {
                                    val stub = createBitmap(
                                        opts.outWidth.coerceAtMost(960),
                                        opts.outHeight.coerceAtMost(960),
                                        Bitmap.Config.ALPHA_8
                                    )
                                    ContentBlock.Illustration(
                                        stub, anchors = readAnchors(bo), imagePath = cf.absolutePath
                                    )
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

    fun save(ctx: Context, book: BookEntity, lb: LoadedBook) = synchronized(this) {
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
                                        if (sp.linkTarget != null) jw.name("lt")
                                            .value(sp.linkTarget)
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
                                val ifile = File(
                                    idir, "${dst.nameWithoutExtension}_${pg.pageNumber}_$bIdx.webp"
                                )
                                if (!ifile.exists()) {
                                    val existing = b.imagePath?.let(::File)
                                        ?.takeIf { it.exists() && it.length() > 0L }
                                    if (existing != null) runCatching {
                                        existing.copyTo(
                                            ifile, overwrite = true
                                        )
                                    }
                                    else if (!b.bitmap.isRecycled) {
                                        val tmp = File(
                                            idir, "${ifile.name}.${Thread.currentThread().id}.tmp"
                                        )
                                        val fmt =
                                            if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress(
                                                "DEPRECATION"
                                            ) Bitmap.CompressFormat.WEBP
                                        val ok = runCatching {
                                            tmp.outputStream().use {
                                                b.bitmap.compress(
                                                    fmt, if (highRes) 95 else 82, it
                                                )
                                            }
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
                jw.endObject()
            }
            if (!jtmp.renameTo(dst)) {
                runCatching { jtmp.copyTo(dst, overwrite = true) }
                jtmp.delete()
            }
            val all = (File(ctx.cacheDir, "book_index").listFiles()
                .orEmpty()
                .toList() + File(ctx.cacheDir, "book_imgs").listFiles()
                .orEmpty()
                .toList()).sortedBy { it.lastModified() }
            var totB = all.sumOf { it.length() }
            val imgDir = File(ctx.cacheDir, "book_imgs")
            for (f in all) {
                if (totB <= 125_000_000L) break
                totB -= f.length()
                if (f.parentFile?.name == "book_index") {
                    val pref = "${f.nameWithoutExtension}_"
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