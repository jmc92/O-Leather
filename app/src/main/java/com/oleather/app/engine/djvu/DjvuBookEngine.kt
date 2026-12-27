package com.oleather.app.engine.djvu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.oleather.app.engine.BookDiskCache
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.LoadedBook
import com.oleather.app.engine.ReflowPage
import com.oleather.app.engine.TocItem
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException

object DjvuBookEngine {
    private data class DocIndex(
        val file: File,
        val pageForms: List<DjvuChunk>,
        val sharedForms: Map<String, DjvuChunk>,
        val titles: List<String>
    )

    private val lock = Any()
    private val dictLock = Any()
    private val indexCache = LruCache<String, DocIndex>(2)
    private val dictCache = LruCache<String, DjvuJb2Dict>(2)

    fun unloadAll(ctx: Context? = null) {
        synchronized(lock) {
            indexCache.evictAll()
            dictCache.evictAll()
            DjvuGuard.evictAll()
            ctx?.let { File(it.cacheDir, "djvu_pages").deleteRecursively() }
        }
    }

    fun loadToc(ctx: Context, uri: Uri): List<TocItem> {
        val idx = getIndex(ctx, uri) ?: return emptyList()
        return idx.pageForms.indices.map { i ->
            val raw = idx.titles.getOrNull(i)?.substringBeforeLast('.').orEmpty().trim()
            TocItem(raw.ifEmpty { "Page " + (i + 1) }, i + 1)
        }
    }

    fun loadPage(ctx: Context, uri: Uri, page1: Int): LoadedBook {
        val idx = getIndex(ctx, uri) ?: return msgBook()
        val total = idx.pageForms.size.coerceAtLeast(1)
        val safePg = page1.coerceIn(1, total)
        val cacheKey = uri.toString() + "|" + safePg + "|" + BookDiskCache.highRes
        DjvuGuard.getCachedBitmap(cacheKey)
            ?.let { cached -> return buildWindow(uri, total, safePg, cached) }
        DjvuGuard.loadDiskPage(ctx, cacheKey)?.let { diskBmp ->
            DjvuGuard.putCachedBitmap(cacheKey, diskBmp); return buildWindow(
            uri, total, safePg, diskBmp
        )
        }
        val gen = DjvuGuard.nextGeneration(cacheKey)
        var lastErr: Throwable? = null
        val bmp = try {
            renderPage(ctx, idx, safePg - 1, uri.toString(), gen, false)
        } catch (_: CancellationException) {
            return LoadedBook(total, emptyList())
        } catch (_: OutOfMemoryError) {
            synchronized(lock) { dictCache.evictAll() }
            DjvuGuard.evictAll()
            ctx.let { File(it.cacheDir, "djvu_pages").deleteRecursively() }
            System.gc()
            runCatching { renderPage(ctx, idx, safePg - 1, uri.toString(), gen, true) }.getOrNull()
        } catch (t: Throwable) {
            lastErr = t
            null
        } ?: return LoadedBook(
            total, listOf(
                ReflowPage(
                    safePg, listOf(
                        ContentBlock.Paragraph(
                            "Unable to render DjVu page " + safePg + ": " + (lastErr?.javaClass?.simpleName
                                ?: "err") + " - " + (lastErr?.message ?: "")
                        )
                    )
                )
            )
        )
        DjvuGuard.putCachedBitmap(cacheKey, bmp)
        DjvuGuard.saveDiskPage(ctx, cacheKey, bmp)
        return buildWindow(uri, total, safePg, bmp)
    }

    private fun buildWindow(uri: Uri, total: Int, safePg: Int, curBmp: Bitmap): LoadedBook {
        val list = ArrayList<ReflowPage>(3)
        val base = uri.toString()
        val hr = BookDiskCache.highRes
        if (safePg > 1) DjvuGuard.getCachedBitmap(base + "|" + (safePg - 1) + "|" + hr)
            ?.let { list.add(ReflowPage(safePg - 1, listOf(ContentBlock.Illustration(it)), true)) }
        list.add(ReflowPage(safePg, listOf(ContentBlock.Illustration(curBmp)), true))
        if (safePg < total) DjvuGuard.getCachedBitmap(base + "|" + (safePg + 1) + "|" + hr)
            ?.let { list.add(ReflowPage(safePg + 1, listOf(ContentBlock.Illustration(it)), true)) }
        return LoadedBook(total, list)
    }

    fun extractAllTextPages(ctx: Context, uri: Uri): List<ReflowPage> {
        val idx = getIndex(ctx, uri) ?: return emptyList()
        val out = ArrayList<ReflowPage>(idx.pageForms.size)
        var totalChars = 0L
        DjvuIffParser(idx.file).use { parser ->
            for (i in idx.pageForms.indices) {
                if (totalChars > 10L * 1024L * 1024L || DjvuGuard.freeHeapBytes() < 56L * 1024L * 1024L) break
                val txt = extractPageText(parser, idx.pageForms[i])
                if (txt.isNotEmpty()) {
                    totalChars += txt.length
                    out.add(ReflowPage(i + 1, listOf(ContentBlock.Paragraph(txt))))
                }
            }
        }
        return out
    }

    private fun extractPageText(parser: DjvuIffParser, form: DjvuChunk): String {
        val txta = form.children.firstOrNull { it.id == "TXTa" }
        val txtz = form.children.firstOrNull { it.id == "TXTz" }
        val raw = when {
            txta != null -> runCatching { parser.readChunkBytes(txta) }.getOrNull()
            txtz != null -> runCatching { DjvuBzzDecoder.decode(parser.readChunkBytes(txtz)) }.getOrNull()
            else -> null
        } ?: return ""
        if (raw.size < 4) return ""
        val len =
            ((raw[0].toInt() and 0xff) shl 16) or ((raw[1].toInt() and 0xff) shl 8) or (raw[2].toInt() and 0xff)
        val safeLen = len.coerceIn(0, (raw.size - 3).coerceAtLeast(0))
        return String(raw, 3, safeLen, StandardCharsets.UTF_8).trim()
    }

    private fun getIndex(ctx: Context, uri: Uri): DocIndex? {
        val key = uri.toString()
        synchronized(lock) { indexCache.get(key)?.let { return it } }
        val file = DjvuGuard.materializeTempFile(ctx, uri) ?: return null
        val built = runCatching {
            DjvuIffParser(file).use { parser ->
                val root = parser.parseRoot()
                if (root.formType == "DJVU") {
                    DocIndex(file, listOf(root), emptyMap(), listOf("Page 1"))
                } else if (root.formType == "DJVM") {
                    val dirm = root.children.firstOrNull { it.id == "DIRM" }
                    val names = if (dirm != null) parseDirmNames(parser, dirm) else emptyList()
                    val pages = ArrayList<DjvuChunk>()
                    val shared = HashMap<String, DjvuChunk>()
                    var formIdx = 0
                    for (c in root.children) {
                        if (c.id == "FORM") {
                            val nm = names.getOrNull(formIdx).orEmpty()
                            if (c.formType == "DJVU") pages.add(c)
                            else if (c.formType == "DJVI") {
                                if (nm.isNotEmpty()) shared[nm] = c; shared["__djvi_" + formIdx] = c
                            }
                            formIdx++
                        }
                    }
                    val pageTitles = names.filter {
                        !it.lowercase().endsWith(".djbz") && !it.lowercase().endsWith(".iff")
                    }
                    DocIndex(file, pages, shared, pageTitles)
                } else null
            }
        }.getOrNull() ?: return null
        if (built.pageForms.isEmpty()) return null
        synchronized(lock) { indexCache.put(key, built) }
        return built
    }

    private fun parseDirmNames(parser: DjvuIffParser, dirm: DjvuChunk): List<String> {
        val raw = runCatching { parser.readChunkBytes(dirm) }.getOrNull() ?: return emptyList()
        if (raw.size < 4) return emptyList()
        val flags = raw[0].toInt() and 0xff
        val count = ((raw[1].toInt() and 0xff) shl 8) or (raw[2].toInt() and 0xff)
        val skip = 3 + count * 4
        if (raw.size <= skip) return emptyList()
        val body = if ((flags and 0x80) != 0) {
            runCatching { DjvuBzzDecoder.decode(raw.copyOfRange(skip, raw.size)) }.getOrNull()
                ?: return emptyList()
        } else {
            raw.copyOfRange(skip, raw.size)
        }
        val headerSkip = count * 7
        if (body.size <= headerSkip) return emptyList()
        val flagBase = count * 6
        val out = ArrayList<String>(count)
        var p = headerSkip
        for (i in 0 until count) {
            if (p >= body.size) {
                out.add(""); continue
            }
            val cf = body[flagBase + i].toInt() and 0xff
            var e = p
            while (e < body.size && body[e].toInt() != 0) e++
            out.add(String(body, p, e - p, StandardCharsets.UTF_8))
            p = (e + 1).coerceAtMost(body.size)
            if ((cf and 0x80) != 0) {
                while (p < body.size && body[p].toInt() != 0) p++
                if (p < body.size) p++
            }
            if ((cf and 0x40) != 0) {
                while (p < body.size && body[p].toInt() != 0) p++
                if (p < body.size) p++
            }
        }
        return out
    }


    private fun renderPage(
        ctx: Context,
        idx: DocIndex,
        pageIdx: Int,
        docKey: String,
        gen: Long,
        emergencyLowMem: Boolean
    ): Bitmap {
        DjvuGuard.checkCancelled(gen)
        val form = idx.pageForms[pageIdx]
        DjvuIffParser(idx.file).use { parser ->
            val infoChunk = form.children.firstOrNull { it.id == "INFO" } ?: error("Missing INFO")
            val info = parser.readPageInfo(infoChunk)
            val baseSub = DjvuGuard.computeSubsample(info.width, info.height, ctx)
            val sub = if (emergencyLowMem) (baseSub * 2).coerceAtMost(32) else baseSub
            val outW = (info.width / sub).coerceAtLeast(1)
            val outH = (info.height / sub).coerceAtLeast(1)
            var sharedDict: DjvuJb2Dict? = null
            val incl = form.children.firstOrNull { it.id == "INCL" }
            if (incl != null) {
                val incName = String(parser.readChunkBytes(incl), StandardCharsets.UTF_8).trim(
                    '\u0000', ' ', '\n', '\r'
                )
                val dKey = docKey + "|dict|" + incName
                sharedDict = synchronized(dictLock) {
                    synchronized(lock) { dictCache.get(dKey) } ?: run {
                        val dForm = idx.sharedForms[incName] ?: idx.sharedForms.values.firstOrNull()
                        val djbz = dForm?.children?.firstOrNull { it.id == "Djbz" }
                        if (djbz != null) {
                            DjvuJb2Decoder.decodeDictionary(parser.readChunkBytes(djbz), gen).also {
                                if (!emergencyLowMem) synchronized(lock) { dictCache.put(dKey, it) }
                            }
                        } else null
                    }
                }
            }
            val fgbz = form.children.firstOrNull { it.id == "FGbz" }
                ?.let { parseFgbz(parser.readChunkBytes(it)) }
            val sjbz = form.children.firstOrNull { it.id == "Sjbz" }
            val mask = if (sjbz != null) {
                DjvuJb2Decoder.decodePageMask(
                    parser.readChunkBytes(sjbz),
                    info.width,
                    info.height,
                    sub,
                    sharedDict,
                    gen,
                    fgbz?.first,
                    fgbz?.second
                )
            } else null
            DjvuGuard.checkCancelled(gen)
            val bgChunks = readBoundedWaveletChunks(parser, form, "BG44")
            val fgChunks = readBoundedWaveletChunks(parser, form, "FG44")
            val bg = DjvuIw44Decoder.decodeLayer(bgChunks, outW, outH, gen) ?: decodeJpegLayer(
                parser, form, "BGjp", outW, outH, gen
            )
            val fg = DjvuIw44Decoder.decodeLayer(fgChunks, outW, outH, gen) ?: decodeJpegLayer(
                parser, form, "FGjp", outW, outH, gen
            )
            return composite(outW, outH, mask, bg, fg, info.rotation, emergencyLowMem, gen)
        }
    }

    private fun composite(
        w: Int,
        h: Int,
        mask: DjvuJb2Bitmap?,
        bg: DjvuIw44Plane?,
        fg: DjvuIw44Plane?,
        rot: Int,
        lowMem: Boolean,
        gen: Long
    ): Bitmap {
        DjvuGuard.checkCancelled(gen)
        val useArgb =
            BookDiskCache.highRes && !lowMem && DjvuGuard.freeHeapBytes() >= 92L * 1024L * 1024L
        val cfg = if (useArgb) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        val bpp = if (useArgb) 4L else 2L
        DjvuGuard.requireBudget(w.toLong() * h.toLong() * bpp + w.toLong() * 4L, "djvu_composite")
        val rawBmp = createBitmap(w, h, cfg)
        val rowBuf = IntArray(w)
        val mBits = mask?.bits
        val mCols = mask?.colors
        val bgPx = bg?.pixels
        val fgPx = fg?.pixels
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val i = rowOff + x
                val ink = mBits != null && i < mBits.size && mBits[i].toInt() != 0
                rowBuf[x] = if (ink) {
                    val palCol =
                        if (mCols != null && i < mCols.size) mCols[i] else 0; if (palCol != 0) palCol else if (fgPx != null && i < fgPx.size) fgPx[i] else 0xff111111.toInt()
                } else {
                    if (bgPx != null && i < bgPx.size) bgPx[i] else 0xfffaf8f2.toInt()
                }
            }
            rawBmp.setPixels(rowBuf, 0, w, 0, y, w, 1)
        }
        if (rot == 0) return rawBmp
        val m = Matrix().apply { postRotate(rot.toFloat()) }
        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, w, h, m, true)
        if (rotated !== rawBmp) rawBmp.recycle()
        return rotated
    }

    private fun decodeJpegLayer(
        parser: DjvuIffParser, form: DjvuChunk, tag: String, targetW: Int, targetH: Int, gen: Long
    ): DjvuIw44Plane? {
        val chunk = form.children.firstOrNull { it.id == tag } ?: return null
        DjvuGuard.checkCancelled(gen)
        val bytes = runCatching { parser.readChunkBytes(chunk) }.getOrNull() ?: return null
        DjvuGuard.requireBudget(targetW.toLong() * targetH.toLong() * 8L, "djvu_jp")
        val raw =
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val scaled =
            if (raw.width == targetW && raw.height == targetH) raw else raw.scale(targetW, targetH)
                .also { if (it !== raw) raw.recycle() }
        val px = IntArray(targetW * targetH)
        scaled.getPixels(px, 0, targetW, 0, 0, targetW, targetH)
        scaled.recycle()
        return DjvuIw44Plane(targetW, targetH, px)
    }

    private fun readBoundedWaveletChunks(
        parser: DjvuIffParser, form: DjvuChunk, tag: String
    ): List<ByteArray> {
        val out = ArrayList<ByteArray>(4)
        var sum = 0L
        for (c in form.children) {
            if (c.id != tag) continue
            if (out.size >= 24 || sum + c.dataSize > 16L * 1024L * 1024L) break
            sum += c.dataSize
            out.add(parser.readChunkBytes(c))
        }
        return out
    }

    private fun parseFgbz(raw: ByteArray): Pair<IntArray, IntArray>? {
        if (raw.size < 4) return null
        val ver = raw[0].toInt() and 0xff
        val hasIdx = (ver and 0x80) != 0
        val count = ((raw[1].toInt() and 0xff) shl 8) or (raw[2].toInt() and 0xff)
        val palEnd = 3 + count * 3
        if (count <= 0 || count > 4096 || raw.size < palEnd) return null
        val pal = IntArray(count) { i ->
            val o = 3 + i * 3
            val b = raw[o].toInt() and 0xff
            val g = raw[o + 1].toInt() and 0xff
            val r = raw[o + 2].toInt() and 0xff
            (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        if (!hasIdx || raw.size <= palEnd + 3) return pal to IntArray(0)
        val bzz =
            runCatching { DjvuBzzDecoder.decode(raw.copyOfRange(palEnd + 3, raw.size)) }.getOrNull()
                ?: return pal to IntArray(0)
        val idxCount = bzz.size / 2
        val indices =
            IntArray(idxCount) { i -> ((bzz[i * 2].toInt() and 0xff) shl 8) or (bzz[i * 2 + 1].toInt() and 0xff) }
        return pal to indices
    }

    private fun msgBook(): LoadedBook = LoadedBook(
        1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph("Unable to open DjVu document."))))
    )
}