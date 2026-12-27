package com.oleather.app.engine

import android.content.Context
import android.util.LruCache
import androidx.core.net.toUri
import com.oleather.app.data.BookEntity
import com.oleather.app.engine.djvu.DjvuBookEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
        "PDF" -> PdfReflowEngine.loadToc(ctx, book.uri.toUri())
        "SQLITE3", "SQLITE", "DB" -> SqliteBookEngine.loadToc(ctx, book.uri.toUri())
        "DJVU" -> DjvuBookEngine.loadToc(ctx, book.uri.toUri())
        "EPUB" -> EpubParser.loadEpubToc(ctx, book.uri.toUri()).ifEmpty {
            load(ctx, book, 1).pages.mapNotNull { pg ->
                val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label
                    ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42)
                if (h != null) TocItem(h, pg.pageNumber) else null
            }
        }

        "ZIP" -> if (NestedComicZipEngine.isNestedComicZip(
                ctx, book.uri.toUri()
            )
        ) NestedComicZipEngine.loadToc(ctx, book.uri.toUri()) else load(
            ctx, book, 1
        ).pages.mapNotNull { pg ->
            val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label
                ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42)
            if (h != null) TocItem(
                h, pg.pageNumber
            ) else null
        }

        "TXT", "FB2", "DOCX", "MD", "HTML", "HTM", "MOBI", "AZW3", "RTF", "ODT", "AZW", "PRC", "DOC" -> load(
            ctx, book, 1
        ).pages.mapNotNull { pg ->
            val h = pg.blocks.filterIsInstance<ContentBlock.Heading>().firstOrNull()?.label
                ?: (pg.blocks.firstOrNull() as? ContentBlock.Paragraph)?.text?.take(42)
            if (h != null) TocItem(h, pg.pageNumber) else null
        }

        else -> emptyList()
    }

    fun load(ctx: Context, book: BookEntity, page1: Int): LoadedBook = runCatching {
        val fmt = book.format.uppercase()
        if (fmt == "ZIP" && NestedComicZipEngine.isNestedComicZip(
                ctx, book.uri.toUri()
            )
        ) return@runCatching NestedComicZipEngine.loadPage(ctx, book.uri.toUri(), page1)
        if (fmt != "PDF" && fmt != "CBZ" && fmt != "CB7" && fmt != "CBR" && fmt != "DJVU") {
            textBookCache.get(book.uri)?.let { return@runCatching it }
            BookDiskCache.load(ctx, book)?.let {
                textBookCache.put(book.uri, it)
                return@runCatching it
            }
        }
        val res = when (fmt) {
            "PDF" -> PdfReflowEngine.loadWindow(ctx, book.uri.toUri(), page1)
            "TXT" -> DocumentParsers.loadTxt(ctx, book.uri.toUri())
            "EPUB" -> EpubParser.loadEpub(ctx, book.uri.toUri())
            "CBZ" -> ArchiveEngine.loadCbz(ctx, book.uri.toUri(), page1)
            "CB7" -> ArchiveEngine.loadCb7(ctx, book.uri.toUri(), page1)
            "CBR" -> ArchiveEngine.loadCbr(ctx, book.uri.toUri(), page1)
            "FB2" -> DocumentParsers.loadFb2(ctx, book.uri.toUri())
            "DOCX" -> DocumentParsers.loadDocx(ctx, book.uri.toUri())
            "ODT" -> DocumentParsers.loadOdt(ctx, book.uri.toUri())
            "DJVU" -> DjvuBookEngine.loadPage(ctx, book.uri.toUri(), page1)
            "MD" -> DocumentParsers.loadMd(ctx, book.uri.toUri())
            "HTML", "HTM" -> DocumentParsers.loadHtml(ctx, book.uri.toUri())
            "ZIP" -> ArchiveEngine.loadHtmlZip(ctx, book.uri.toUri())
            "MOBI", "AZW3", "AZW", "PRC" -> ExtraFormatParsers.loadMobiOrAzw3(ctx, book.uri.toUri())
            "DOC" -> DocLegacyParser.load(ctx, book.uri.toUri())
            "SQLITE3", "SQLITE", "DB" -> SqliteBookEngine.load(ctx, book.uri.toUri())
            "RTF" -> ExtraFormatParsers.loadRtf(ctx, book.uri.toUri())
            else -> LoadedBook(1, emptyList())
        }
        if (fmt !in setOf("PDF", "CBZ", "CB7", "CBR", "DJVU") && res.pages.isNotEmpty()) {
            val appCtx = ctx.applicationContext
            cacheScope.launch { BookDiskCache.save(appCtx, book, res) }
        }
        res
    }.getOrElse { e ->
        val msg =
            if (e is SecurityException) "Storage permission expired. Re-link this book or folder in Library." else "Unable to read file: " + (e.message
                ?: "I/O error")
        LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph(msg)))))
    }

    private val searchPageCache = LruCache<String, List<Pair<Int, String>>>(1)
    fun searchAllOccurrences(ctx: Context, book: BookEntity, query: String): List<SearchHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val uFmt = book.format.uppercase()
        if (uFmt == "ZIP" && NestedComicZipEngine.isNestedComicZip(ctx, book.uri.toUri())) {
            return NestedComicZipEngine.loadToc(ctx, book.uri.toUri())
                .filter { it.title.contains(q, true) }
                .map { SearchHit(it.page, 0f, it.title) }
        }
        if (uFmt in setOf("CBZ", "CB7", "CBR")) {
            load(ctx, book, 1)
            val names = cbzIndexCache.get(book.uri).orEmpty()
            return names.mapIndexedNotNull { idx, nm ->
                val base = nm.substringAfterLast('\\').substringAfterLast('/')
                if (base.contains(q, true)) SearchHit(idx + 1, 0f, base) else null
            }
        }
        val rawPages = searchPageCache.get(book.uri) ?: run {
            val pages = if (book.format.equals("DJVU", true)) {
                DjvuBookEngine.extractAllTextPages(ctx, book.uri.toUri())
            } else if (book.format.equals("PDF", true)) {
                BookDiskCache.load(ctx, book)?.pages ?: PdfReflowEngine.extractAllTextPages(
                    ctx, book.uri.toUri()
                ).also {
                    if (it.isNotEmpty()) BookDiskCache.save(
                        ctx, book, LoadedBook(it.size, it)
                    )
                }
            } else load(ctx, book, 1).pages
            pages.map { pg ->
                pg.pageNumber to pg.blocks.joinToString("\n") {
                    (it as? ContentBlock.Heading)?.label
                        ?: (it as? ContentBlock.Paragraph)?.text.orEmpty()
                }
            }.also { if (it.isNotEmpty()) searchPageCache.put(book.uri, it) }
        }
        val hits = ArrayList<SearchHit>()
        val qLen = q.length
        for ((pgNo, full) in rawPages) {
            if (full.isEmpty()) continue
            var idx = full.indexOf(q, 0, ignoreCase = true)
            while (idx >= 0) {
                val st = (idx - 28).coerceAtLeast(0)
                val en = (idx + qLen + 42).coerceAtMost(full.length)
                val snip = (if (st > 0) "\u2026" else "") + full.substring(st, en)
                    .replace('\n', ' ')
                    .trim() + (if (en < full.length) "\u2026" else "")
                hits.add(
                    SearchHit(
                        pgNo, idx.toFloat() / full.length.coerceAtLeast(1).toFloat(), snip
                    )
                )
                if (hits.size >= 1500) return hits
                idx = full.indexOf(q, idx + qLen, ignoreCase = true)
            }
        }
        return hits
    }
}