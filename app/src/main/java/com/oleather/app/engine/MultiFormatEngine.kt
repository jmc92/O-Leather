package com.oleather.app.engine

import android.content.Context
import android.net.Uri
import android.util.LruCache
import com.oleather.app.data.BookEntity
import kotlinx.coroutines.*

data class SearchHit(val page: Int, val ratio: Float, val snippet: String)
object MultiFormatEngine {
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val textBookCache = LruCache<String, LoadedBook>(1)
    internal val cbzIndexCache = LruCache<String, List<String>>(8)
    private val natRe = Regex("(\\d+|\\D+)")
    internal fun natKey(s: String): String = natRe.findAll(s.lowercase()).joinToString("") { m ->
        m.value.toLongOrNull()?.toString()?.padStart(10, '0') ?: m.value
    }

    fun loadToc(ctx: Context, book: BookEntity): List<TocItem> = when (book.format.uppercase()) {
        "PDF" -> PdfReflowEngine.loadToc(ctx, Uri.parse(book.uri))
        "EPUB" -> EpubParser.loadEpubToc(ctx, Uri.parse(book.uri)).ifEmpty {
            load(ctx, book, 1).pages.mapNotNull { pg ->
                val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label
                        ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42); if (h != null) TocItem(h, pg.pageNumber) else null
            }
        }
        "TXT", "FB2", "DOCX", "MD", "HTML", "HTM", "MOBI", "AZW3", "RTF", "ODT", "DJVU", "ZIP" -> load(ctx, book, 1).pages.mapNotNull { pg ->
            val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label
                    ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42); if (h != null) TocItem(h, pg.pageNumber) else null
        }
        else -> emptyList()
    }

    fun load(ctx: Context, book: BookEntity, page1: Int): LoadedBook = runCatching {
        val fmt = book.format.uppercase(); if (fmt != "PDF" && fmt != "CBZ" && fmt != "CB7" && fmt != "CBR") {
        textBookCache.get(book.uri)?.let { return@runCatching it }; BookDiskCache.load(ctx, book)?.let { textBookCache.put(book.uri, it); return@runCatching it }
    };
        val res = when (fmt) {
            "PDF" -> PdfReflowEngine.loadWindow(ctx, Uri.parse(book.uri), page1)
            "TXT" -> DocumentParsers.loadTxt(ctx, Uri.parse(book.uri))
            "EPUB" -> EpubParser.loadEpub(ctx, Uri.parse(book.uri))
            "CBZ" -> ArchiveEngine.loadCbz(ctx, Uri.parse(book.uri), page1); "CB7" -> ArchiveEngine.loadCb7(ctx, Uri.parse(book.uri), page1); "CBR" -> ArchiveEngine.loadCbr(ctx, Uri.parse(book.uri), page1)
            "FB2" -> DocumentParsers.loadFb2(ctx, Uri.parse(book.uri))
            "DOCX" -> DocumentParsers.loadDocx(ctx, Uri.parse(book.uri)); "ODT" -> DocumentParsers.loadOdt(ctx, Uri.parse(book.uri)); "DJVU" -> ArchiveEngine.loadDjvu(ctx, Uri.parse(book.uri))
            "MD" -> DocumentParsers.loadMd(ctx, Uri.parse(book.uri))
            "HTML", "HTM" -> DocumentParsers.loadHtml(ctx, Uri.parse(book.uri)); "ZIP" -> ArchiveEngine.loadHtmlZip(ctx, Uri.parse(book.uri)); "MOBI", "AZW3" -> ExtraFormatParsers.loadMobiOrAzw3(ctx, Uri.parse(book.uri)); "RTF" -> ExtraFormatParsers.loadRtf(ctx, Uri.parse(book.uri))
            else -> LoadedBook(1, emptyList())
        }
        if (fmt !in setOf("PDF", "CBZ", "CB7", "CBR") && res.pages.isNotEmpty()) {
            val appCtx = ctx.applicationContext; cacheScope.launch { BookDiskCache.save(appCtx, book, res) }
        }
        res
    }.getOrElse { e ->
        val msg = if (e is SecurityException) "Storage permission expired. Re-link this book or folder in Library." else "Unable to read file: " + (e.message
                ?: "I/O error"); LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph(msg)))))
    }

    private val searchPageCache = android.util.LruCache<String, List<Pair<Int, String>>>(1)
    fun searchAllOccurrences(ctx: Context, book: BookEntity, query: String): List<SearchHit> {
        val q = query.trim(); if (q.isEmpty()) return emptyList()
        val rawPages = searchPageCache.get(book.uri) ?: run {
            val pages = if (book.format.equals("PDF", true)) {
                BookDiskCache.load(ctx, book)?.pages
                        ?: PdfReflowEngine.extractAllTextPages(ctx, Uri.parse(book.uri)).also { if (it.isNotEmpty()) BookDiskCache.save(ctx, book, LoadedBook(it.size, it)) }
            } else load(ctx, book, 1).pages
            pages.map { pg ->
                pg.pageNumber to pg.blocks.joinToString("\n") {
                    (it as? ContentBlock.Heading)?.label
                            ?: (it as? ContentBlock.Paragraph)?.text.orEmpty()
                }
            }.also { if (it.isNotEmpty()) searchPageCache.put(book.uri, it) }
        }
        val hits = ArrayList<SearchHit>();
        val qLen = q.length
        for ((pgNo, full) in rawPages) {
            if (full.isEmpty()) continue
            var idx = full.indexOf(q, 0, ignoreCase = true)
            while (idx >= 0) {
                val st = (idx - 28).coerceAtLeast(0);
                val en = (idx + qLen + 42).coerceAtMost(full.length)
                val snip = (if (st > 0) "\u2026" else "") + full.substring(st, en).replace('\n', ' ').trim() + (if (en < full.length) "\u2026" else "")
                hits.add(SearchHit(pgNo, idx.toFloat() / full.length.coerceAtLeast(1).toFloat(), snip))
                if (hits.size >= 1500) return hits
                idx = full.indexOf(q, idx + qLen, ignoreCase = true)
            }
        }
        return hits
    }
}