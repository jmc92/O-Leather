package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.jsoup.Jsoup

internal object ArchiveEngine {
    private val imgExts = setOf("jpg", "jpeg", "png", "webp")

    private fun hasTraversal(n: String): Boolean =
            n.replace('\\', '/').split('/').any { it == ".." }

    private fun comicDir(ctx: Context): File =
            File(ctx.cacheDir, "comic_tmp").apply { mkdirs() }

    private fun trimTempArchives(dir: File) {
        val list = dir.listFiles { f ->
            f.name.startsWith("cbz_") || f.name.startsWith("cbr_") || f.name.startsWith("cb7_")
        }.orEmpty().sortedBy { it.lastModified() }
        var tot = list.sumOf { it.length() }
        for (f in list) {
            if (tot <= 150_000_000L) break
            tot -= f.length()
            f.delete()
        }
    }

    private fun readBounded(ins: InputStream, max: Long = 16_000_000L): ByteArray? {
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

    private fun copyBounded(ins: InputStream, out: OutputStream, max: Long = 150_000_000L): Boolean {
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

    private fun cacheComicCopy(ctx: Context, uri: Uri, filename: String): File {
        val dir = comicDir(ctx)
        val tmp = File(dir, filename)
        if (!tmp.exists() || tmp.length() == 0L) {
            val ok = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    tmp.outputStream().use { out -> copyBounded(ins, out) }
                } == true
            }.getOrDefault(false)
            if (!ok || tmp.length() == 0L) {
                tmp.delete()
            } else {
                trimTempArchives(dir)
            }
        }
        return tmp
    }

    private fun decodeSampled(b: ByteArray, maxDim: Int = 1200): Bitmap? =
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(b, 0, b.size, o)
                if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null
                var s = 1
                while (o.outWidth / s > maxDim || o.outHeight / s > maxDim) s *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = s
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeByteArray(b, 0, b.size, opts)
            }.getOrNull()

    internal fun loadHtmlZip(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        var isEpub = false
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        if (e.name.equals("META-INF/container.xml", true)) {
                            isEpub = true
                            break
                        }
                        e = zis.nextEntry
                    }
                }
            }
        }
        if (isEpub) return EpubParser.loadEpub(ctx, uri)
        val files = LinkedHashMap<String, ByteArray>()
        var totZip = 0L
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory && !hasTraversal(e.name)) {
                        readBounded(zis)?.let { bytes ->
                            if (totZip + bytes.size <= 64_000_000L) {
                                files[e.name.replace('\\', '/')] = bytes
                                totZip += bytes.size
                            }
                        }
                    }
                    e = zis.nextEntry
                }
            }
        }
        if (files.keys.any { it.equals("META-INF/container.xml", true) }) return EpubParser.loadEpub(ctx, uri)
        val htmlEntry = files.entries.filter { it.key.endsWith(".html", true) || it.key.endsWith(".htm", true) }.maxByOrNull { it.value.size }
                ?: return LoadedBook(1, emptyList())
        val doc = Jsoup.parse(DocumentParsers.decodeText(htmlEntry.value))
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        for (el in doc.select("h1,h2,h3,h4,p,li,blockquote,pre,img")) {
            val tag = el.tagName().lowercase()
            if (tag == "img") {
                val src = el.attr("src").substringAfterLast("/")
                val ib = files.entries.firstOrNull { it.key.substringAfterLast("/").equals(src, true) }?.value
                val bmp = if (ib != null) decodeSampled(ib) else null
                if (bmp != null && bmp.width > 40 && bmp.height > 40) {
                    cur.add(ContentBlock.Illustration(bmp))
                }
            } else {
                val t = el.text().trim()
                if (t.isEmpty()) continue
                val isH = tag.startsWith("h") && t.length < 90
                if ((isH || chars > 2200) && cur.isNotEmpty()) {
                    pages.add(ReflowPage(pages.size + 1, cur.toList()))
                    cur.clear()
                    chars = 0
                }
                cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t))
                chars += t.length
            }
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        return LoadedBook(pages.size.coerceAtLeast(1), pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    internal fun loadCbz(ctx: Context, uri: Uri, page1: Int): LoadedBook {
        val tmp = cacheComicCopy(ctx, uri, "cbz_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".zip")
        if (tmp.exists() && tmp.length() > 0L) {
            return runCatching {
                ZipFile(tmp).use { zf ->
                    val names = MultiFormatEngine.cbzIndexCache.get(uri.toString()) ?: run {
                        val l = mutableListOf<String>()
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (!e.isDirectory && !hasTraversal(e.name) && e.name.lowercase().substringAfterLast(".") in imgExts) {
                                l.add(e.name)
                            }
                        }
                        l.sortedBy { MultiFormatEngine.natKey(it) }.also { MultiFormatEngine.cbzIndexCache.put(uri.toString(), it) }
                    }
                    val tot = names.size.coerceAtLeast(1)
                    val tgt = names.getOrNull((page1 - 1).coerceIn(0, tot - 1))
                            ?: return@use LoadedBook(tot, emptyList())
                    if (hasTraversal(tgt)) return@use LoadedBook(tot, emptyList())
                    val ent = zf.getEntry(tgt) ?: return@use LoadedBook(tot, emptyList())
                    val b = zf.getInputStream(ent).use { readBounded(it) }
                            ?: return@use LoadedBook(tot, emptyList())
                    val bmp = decodeSampled(b, 1400)
                    LoadedBook(tot, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp)), true)) else emptyList())
                }
            }.getOrDefault(LoadedBook(1, emptyList()))
        }
        val names = MultiFormatEngine.cbzIndexCache.get(uri.toString()) ?: run {
            val list = mutableListOf<String>()
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { z ->
                    var ent = z.nextEntry
                    while (ent != null) {
                        if (!ent.isDirectory && !hasTraversal(ent.name) && ent.name.lowercase().substringAfterLast(".") in imgExts) {
                            list.add(ent.name)
                        }
                        ent = z.nextEntry
                    }
                }
            }
            list.sortedBy { MultiFormatEngine.natKey(it) }.also { MultiFormatEngine.cbzIndexCache.put(uri.toString(), it) }
        }
        val total = names.size.coerceAtLeast(1)
        val target = names.getOrNull((page1 - 1).coerceIn(0, total - 1))
                ?: return LoadedBook(total, emptyList())
        if (hasTraversal(target)) return LoadedBook(total, emptyList())
        var bmp: Bitmap? = null
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins).use { z ->
                var ent = z.nextEntry
                while (ent != null) {
                    if (ent.name == target && !hasTraversal(ent.name)) {
                        readBounded(z)?.let { bmp = decodeSampled(it, 1400) }
                        break
                    }
                    ent = z.nextEntry
                }
            }
        }
        return LoadedBook(total, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp)), true)) else emptyList())
    }

    internal fun loadCbr(ctx: Context, uri: Uri, maxPages: Int): LoadedBook {
        val tmp = cacheComicCopy(ctx, uri, "cbr_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".rar")
        val hdr = ByteArray(8)
        val hn = runCatching { tmp.inputStream().use { it.read(hdr) } }.getOrDefault(0)
        if (hn >= 2 && hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte()) return loadCbz(ctx, uri, maxPages)
        if (hn >= 2 && hdr[0] == 0x37.toByte() && hdr[1] == 0x7A.toByte()) return loadCb7(ctx, uri, maxPages)
        return LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph("RAR-compressed .CBR files are not supported in F-Droid open-source builds. Rename or repack as .CBZ or .CB7  to view.")))))
    }

    internal fun loadDjvu(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { readBounded(it, 32_000_000L) }
                ?: return LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph("This DJVU file exceeds the 32 MB memory safety limit. Split or compress the file before opening.")))))
        val pages = mutableListOf<ReflowPage>()
        var i = 0
        while (i + 8 <= bytes.size) {
            val tag = String(bytes, i, 4, Charsets.ISO_8859_1)
            if (tag == "TXTa" || tag == "TXTz") {
                val len = ByteBuffer.wrap(bytes, i + 4, 4).int
                if (len in 4..(bytes.size - i - 8)) {
                    val rawChunk = bytes.copyOfRange(i + 8, i + 8 + len)
                    val txtBytes = if (tag == "TXTz") {
                        runCatching {
                            InflaterInputStream(ByteArrayInputStream(rawChunk)).use {
                                readBounded(it, 8_000_000L) ?: ByteArray(0)
                            }
                        }.getOrDefault(ByteArray(0))
                    } else {
                        rawChunk
                    }
                    if (txtBytes.size > 3) {
                        val tLen = ((txtBytes[0].toInt() and 0xFF) shl 16) or ((txtBytes[1].toInt() and 0xFF) shl 8) or (txtBytes[2].toInt() and 0xFF)
                        val body = String(txtBytes, 3, tLen.coerceIn(0, (txtBytes.size - 3).coerceAtLeast(0)), Charsets.UTF_8).trim()
                        if (body.isNotEmpty()) {
                            val blocks = body.split(Regex("\\r?\\n\\s*\\r?\\n")).mapNotNull { para ->
                                para.trim().takeIf { it.isNotEmpty() }?.let { ContentBlock.Paragraph(it) }
                            }
                            pages.add(ReflowPage(pages.size + 1, blocks))
                        }
                    }
                    i += 8 + len.coerceAtLeast(0) + (len and 1)
                } else {
                    i++
                }
            } else {
                i++
            }
        }
        if (pages.isEmpty()) {
            pages.add(ReflowPage(1, listOf(ContentBlock.Paragraph("This DJVU archive contains no embedded OCR text layer. Convert raster-only DJVU scans to PDF or CBZ for full image rendering."))))
        }
        return LoadedBook(pages.size, pages).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    internal fun loadCb7(ctx: Context, uri: Uri, page1: Int): LoadedBook =
            runCatching {
                val tmp = cacheComicCopy(ctx, uri, "cb7_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".7z")
                if (!tmp.exists() || tmp.length() == 0L) return@runCatching LoadedBook(1, emptyList())
                val names = MultiFormatEngine.cbzIndexCache.get(uri.toString()) ?: run {
                    val list = mutableListOf<String>()
                    SevenZFile.builder().setFile(tmp).get().use { sz ->
                        var e = sz.nextEntry
                        while (e != null) {
                            if (!e.isDirectory && !hasTraversal(e.name) && e.name.lowercase().substringAfterLast(".") in imgExts) {
                                list.add(e.name)
                            }
                            e = sz.nextEntry
                        }
                    }
                    list.sortedBy { MultiFormatEngine.natKey(it) }.also { MultiFormatEngine.cbzIndexCache.put(uri.toString(), it) }
                }
                val total = names.size.coerceAtLeast(1)
                val target = names.getOrNull((page1 - 1).coerceIn(0, total - 1))
                        ?: return@runCatching LoadedBook(total, emptyList())
                var bmp: Bitmap? = null
                SevenZFile.builder().setFile(tmp).get().use { sz ->
                    var e = sz.nextEntry
                    while (e != null) {
                        if (e.name == target) {
                            if (e.size > 16_000_000L) return@runCatching LoadedBook(total, emptyList())
                            val szLen = e.size.coerceIn(0L, 16_000_000L).toInt()
                            val bytes = ByteArray(szLen)
                            var off = 0
                            while (off < szLen) {
                                val r = sz.read(bytes, off, szLen - off)
                                if (r <= 0) break
                                off += r
                            }
                            bmp = decodeSampled(bytes.copyOf(off), 1400)
                            break
                        }
                        e = sz.nextEntry
                    }
                }
                LoadedBook(total, if (bmp != null) listOf(ReflowPage(page1, listOf(ContentBlock.Illustration(bmp)), true)) else emptyList())
            }.getOrDefault(LoadedBook(1, emptyList()))
}
