package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.oleather.app.data.BookEntity
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Semaphore
import java.util.zip.ZipInputStream

object CoverCache {
    private val gate = Semaphore(2)
    internal fun isIgnoredEntry(n: String): Boolean {
        val norm = n.replace("\\"[0], "/"[0])
        return norm.startsWith("__MACOSX/") || norm.contains(
            "/__MACOSX/"
        ) || norm.substringAfterLast("/"[0]).startsWith("._")
    }

    internal val memCache = LruCache<String, Bitmap>(120)

    private fun readBounded(ins: InputStream, max: Long = 8_000_000L): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var tot = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            tot += n
            if (tot > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun copyBounded(
        ins: InputStream, out: OutputStream, max: Long = 150_000_000L
    ): Boolean {
        val buf = ByteArray(65536)
        var tot = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) return true
            tot += n
            if (tot > max) return false
            out.write(buf, 0, n)
        }
    }

    private fun writeJpegAtomic(b: Bitmap, out: File) {
        val tmp = File(out.parentFile, "${out.name}.${Thread.currentThread().id}.tmp")
        try {
            tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            if (!tmp.renameTo(out)) {
                runCatching { tmp.copyTo(out, overwrite = true) }
                tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private fun saveThumb(raw: ByteArray, out: File) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching
            var s = 1
            while (o.outWidth / s > 320 || o.outHeight / s > 320) s *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = s }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)?.let { b ->
                try {
                    writeJpegAtomic(b, out)
                } finally {
                    b.recycle()
                }
            }
        }
    }

    fun fileFor(ctx: Context, uri: String): File {
        val dir = File(ctx.filesDir, "covers").apply { mkdirs() }
        return File(dir, "c_" + (uri.hashCode().toLong() and 0xffffffffL) + ".jpg")
    }

    fun loadBitmap(ctx: Context, uri: String): Bitmap? {
        memCache.get(uri)?.let { if (!it.isRecycled) return it }
        val f = fileFor(ctx, uri).takeIf { it.exists() && it.length() > 0L } ?: return null
        return BitmapFactory.decodeFile(f.absolutePath)?.also { memCache.put(uri, it) }
    }

    fun probe(ctx: Context, book: BookEntity): Pair<Bitmap?, Int> {
        gate.acquire()
        return try {
            val out = fileFor(ctx, book.uri)
            val uri = book.uri.toUri()
            val srcMod = runCatching {
                if (uri.scheme == "file") File(uri.path ?: "").lastModified()
                else ctx.contentResolver.query(
                    uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null
                )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L } ?: 0L
            }.getOrDefault(0L)
            val needsRefresh =
                !out.exists() || out.length() == 0L || (srcMod > 0L && srcMod > out.lastModified() + 2000L)
            if (needsRefresh) memCache.remove(book.uri)
            val res = when (book.format.uppercase()) {
                "PDF" -> {
                    var pages = book.totalPages
                    ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        PdfRenderer(pfd).use { r ->
                            pages = r.pageCount.coerceAtLeast(1)
                            if (needsRefresh && r.pageCount > 0) {
                                r.openPage(0).use { pg ->
                                    if (pg.width > 0 && pg.height > 0) {
                                        val w = 200
                                        val h =
                                            (200f * pg.height / pg.width).toInt().coerceAtLeast(1)
                                        val b = createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                        try {
                                            b.eraseColor(Color.WHITE)
                                            pg.render(
                                                b,
                                                null,
                                                null,
                                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                            )
                                            writeJpegAtomic(b, out)
                                        } finally {
                                            b.recycle()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    loadBitmap(ctx, book.uri) to pages
                }

                "EPUB" -> {
                    val spineCnt = book.totalPages.coerceAtLeast(1)
                    if (needsRefresh) {
                        var bestImg: ByteArray? = null
                        var bestScore = 4000
                        runCatching {
                            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                                ZipInputStream(ins).use { z ->
                                    var e = z.nextEntry
                                    while (e != null) {
                                        val n = e.name.lowercase()
                                        if (!e.isDirectory && !isIgnoredEntry(e.name) && n.substringAfterLast(
                                                "."
                                            ) in setOf(
                                                "jpg", "jpeg", "png", "webp"
                                            )
                                        ) {
                                            val bytes = readBounded(z)
                                            if (bytes != null && bytes.size > 4000) {
                                                val sc =
                                                    bytes.size * (if (n.contains("cover")) 4 else 1)
                                                if (sc > bestScore) {
                                                    bestScore = sc
                                                    bestImg = bytes
                                                    if (n.contains(
                                                            "cover"
                                                        ) && bytes.size > 20000
                                                    ) break
                                                }
                                            }
                                        }
                                        e = z.nextEntry
                                    }
                                }
                            }
                        }
                        bestImg?.let { saveThumb(it, out) }
                    }
                    loadBitmap(ctx, book.uri) to spineCnt
                }

                "CBZ" -> {
                    var cnt = 0
                    ctx.contentResolver.openInputStream(uri)?.use { ins ->
                        ZipInputStream(ins).use { z ->
                            var e = z.nextEntry
                            while (e != null) {
                                if (!e.isDirectory && !isIgnoredEntry(e.name) && e.name.lowercase()
                                        .substringAfterLast(".") in setOf(
                                        "jpg", "jpeg", "png", "webp"
                                    )
                                ) {
                                    if (cnt == 0 && needsRefresh) readBounded(z)?.let {
                                        saveThumb(
                                            it, out
                                        )
                                    }
                                    cnt++
                                }
                                e = z.nextEntry
                            }
                        }
                    }
                    loadBitmap(ctx, book.uri) to cnt.coerceAtLeast(1)
                }

                "CBR" -> {
                    val cb = ArchiveEngine.loadCbr(maxPages = 1, uri = uri, ctx = ctx)
                    if (needsRefresh) {
                        cb.pages.firstOrNull()?.blocks?.filterIsInstance<ContentBlock.Illustration>()
                            ?.firstOrNull()?.bitmap?.let { b ->
                                if (!b.isRecycled) writeJpegAtomic(
                                    b, out
                                )
                            }
                    }
                    loadBitmap(ctx, book.uri) to cb.totalPages.coerceAtLeast(1)
                }

                "CB7" -> {
                    var cnt = 0
                    val tmp = File(
                        File(ctx.cacheDir, "comic_tmp").apply { mkdirs() },
                        "cb7_" + (book.uri.hashCode().toLong() and 0xffffffffL) + ".7z"
                    )
                    if (!tmp.exists() || tmp.length() == 0L) {
                        val ok = runCatching {
                            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                                tmp.outputStream().use { outStream -> copyBounded(ins, outStream) }
                            } == true
                        }.getOrDefault(false)
                        if (!ok || tmp.length() == 0L) tmp.delete()
                    }
                    if (tmp.exists() && tmp.length() > 0L) {
                        SevenZFile.builder().setFile(tmp).get().use { sz ->
                            var e = sz.nextEntry
                            while (e != null) {
                                if (!e.isDirectory && !isIgnoredEntry(e.name) && e.name.lowercase()
                                        .substringAfterLast(".") in setOf(
                                        "jpg", "jpeg", "png", "webp"
                                    )
                                ) {
                                    if (cnt == 0 && needsRefresh) {
                                        val szLen = e.size.coerceIn(0L, 8_000_000L).toInt()
                                        val b = ByteArray(szLen)
                                        var off = 0
                                        while (off < szLen) {
                                            val r = sz.read(
                                                b, off, szLen - off
                                            )
                                            if (r <= 0) break
                                            off += r
                                        }
                                        saveThumb(b.copyOf(off), out)
                                    }
                                    cnt++
                                }
                                e = sz.nextEntry
                            }
                        }
                    }
                    loadBitmap(ctx, book.uri) to cnt.coerceAtLeast(1)
                }

                else -> null to MultiFormatEngine.load(ctx, book, 1).totalPages.coerceAtLeast(1)
            }
            return res.also {
                if (needsRefresh && srcMod > 0L && out.exists()) out.setLastModified(
                    srcMod
                )
            }
        } catch (_: Throwable) {
            null to book.totalPages.coerceAtLeast(1)
        } finally {
            gate.release()
        }
    }
}
