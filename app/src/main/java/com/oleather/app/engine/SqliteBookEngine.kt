package com.oleather.app.engine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream

object SqliteBookEngine {
    data class ScopeInfo(
        val range: IntRange, val toc: List<TocItem>, val nextSection1Based: Int? = null
    )

    private class IndexData(val fullToc: List<TocItem>, val pageScopes: List<ScopeInfo>)

    private const val MAX_BYTES = 24L * 1024L * 1024L
    private val idxCache = LruCache<String, IndexData>(4)
    private val loadLock = Any()
    private fun msgBook(t: String) =
        LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph(t)))))

    private fun cleanVerse(raw: String): String {
        val len = raw.length
        if (len == 0) return ""
        val sb = StringBuilder(len)
        var i = 0
        var lastSp = true
        while (i < len) {
            val c = raw[i]
            if (c == '<') {
                val n1 = if (i + 2 < len) raw[i + 1].lowercaseChar() else ' '
                val n2 = if (i + 2 < len) raw[i + 2] else ' '
                if ((n1 == 's' || n1 == 'n') && n2 == '>') {
                    val close = if (n1 == 's') "</S>" else "</n>"
                    val endIdx = raw.indexOf(close, i + 3, ignoreCase = true)
                    if (endIdx >= 0) {
                        i = endIdx + 4
                        continue
                    }
                }
                val gt = raw.indexOf('>', i + 1)
                if (gt >= 0) {
                    if (!lastSp) {
                        sb.append(' ')
                        lastSp = true
                    }
                    i = gt + 1
                    continue
                }
            }
            if (c.isWhitespace()) {
                if (!lastSp) {
                    sb.append(' ')
                    lastSp = true
                }
            } else {
                sb.append(c)
                lastSp = false
            }
            i++
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') sb.setLength(sb.length - 1)
        return sb.toString()
    }

    fun loadToc(ctx: Context, uri: Uri): List<TocItem> {
        idxCache.get(uri.toString())?.let { return it.fullToc }
        load(
            ctx, uri
        )
        return idxCache.get(uri.toString())?.fullToc.orEmpty()
    }

    fun scopeForPage(ctx: Context, uri: Uri, rawPage1: Int): ScopeInfo? {
        val d = idxCache.get(uri.toString()) ?: run {
            load(ctx, uri)
            idxCache.get(uri.toString())
        } ?: return null
        return d.pageScopes.getOrNull(
            (rawPage1 - 1).coerceIn(
                0, d.pageScopes.lastIndex
            )
        )
    }

    fun load(ctx: Context, uri: Uri): LoadedBook = synchronized(loadLock) {
        val cachedDb = File(ctx.cacheDir, "sqmod_" + uri.toString().hashCode().toUInt() + ".db")
        try {
            if (!cachedDb.exists() || cachedDb.length() < 100L) {
                val tmp = File(ctx.cacheDir, "sqtmp_" + System.nanoTime() + ".db")
                val ins = ctx.contentResolver.openInputStream(uri)
                    ?: return@synchronized msgBook("Unable to open SQLite file.")
                ins.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(32768)
                        var tot = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            tot += n
                            if (tot > MAX_BYTES) {
                                runCatching { tmp.delete() }
                                return@synchronized msgBook("SQLite module exceeds 24 MB safety limit.")
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                runCatching {
                    cachedDb.delete()
                    tmp.renameTo(cachedDb)
                }
            }

            if (cachedDb.length() < 100L) return msgBook("Invalid or empty SQLite file.")
            val hdr = ByteArray(16)
            cachedDb.inputStream().use { it.read(hdr) }
            if (!String(
                    hdr, 0, 15, Charsets.US_ASCII
                ).startsWith("SQLite format 3")
            ) return msgBook("Not a valid SQLite 3 database file.")
            SQLiteDatabase.openDatabase(cachedDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                .use { sq ->
                    val tables = HashSet<String>()
                    sq.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null)
                        .use { c -> while (c.moveToNext()) tables.add(c.getString(0).lowercase()) }
                    val info = HashMap<String, String>()
                    if ("info" in tables) runCatching {
                        sq.rawQuery(
                            "SELECT name, value FROM info", null
                        ).use { c ->
                            while (c.moveToNext()) {
                                val k = c.getString(0)?.lowercase().orEmpty()
                                if (k.isNotEmpty()) info[k] = c.getString(1).orEmpty()
                            }
                        }
                    }
                    val modTitle = info["description"]?.takeIf { it.isNotBlank() }
                        ?: info["title"]?.takeIf { it.isNotBlank() } ?: "SQLite Module"
                    return when {
                        "verses" in tables -> parseBible(sq, tables, info, modTitle, uri.toString())
                        "devotions" in tables -> parseRows(
                            sq,
                            "SELECT day, devotion FROM devotions ORDER BY day",
                            "Day ",
                            modTitle,
                            uri.toString()
                        )

                        "dictionary" in tables -> parseRows(
                            sq,
                            "SELECT topic, definition FROM dictionary ORDER BY topic",
                            "",
                            modTitle,
                            uri.toString()
                        )

                        else -> parseGeneric(sq, tables, modTitle, uri.toString())
                    }
                }
        } catch (e: Exception) {
            runCatching { cachedDb.delete() }
            return@synchronized msgBook(
                "SQLite read error: " + (e.message ?: "corrupt database")
            )
        }
    }

    private fun parseBible(
        sq: SQLiteDatabase,
        tables: Set<String>,
        info: Map<String, String>,
        modTitle: String,
        cacheKey: String
    ): LoadedBook {
        val bookNames = LinkedHashMap<Int, String>()
        val bookTbl =
            if ("books" in tables) "books" else if ("books_all" in tables) "books_all" else null
        if (bookTbl != null) runCatching {
            sq.rawQuery(
                "SELECT book_number, long_name, short_name FROM " + bookTbl + " ORDER BY book_number",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val num = c.getInt(0)
                    bookNames[num] = c.getString(1)?.takeIf { it.isNotBlank() } ?: c.getString(2)
                        ?.takeIf { it.isNotBlank() } ?: ("Book " + num)
                }
            }
        }
        val stories = HashMap<Long, String>()
        if ("stories" in tables) runCatching {
            sq.rawQuery(
                "SELECT book_number, chapter, verse, title FROM stories ORDER BY book_number, chapter, verse, order_if_several",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val key = (c.getLong(0) shl 32) or (c.getLong(1) shl 16) or c.getLong(2)
                    val t = cleanVerse(
                        c.getString(3).orEmpty()
                    )
                    if (t.isNotEmpty() && !stories.containsKey(key)) stories[key] = t
                }
            }
        }
        val chapWord = info["chapter_string"]?.takeIf { it.isNotBlank() } ?: "Chapter"
        val psalmWord = info["chapter_string_ps"]?.takeIf { it.isNotBlank() } ?: "Psalm"
        val tree = LinkedHashMap<Int, LinkedHashMap<Int, MutableList<Pair<Int, String>>>>()
        sq.rawQuery(
            "SELECT book_number, chapter, verse, text FROM verses ORDER BY book_number, chapter, verse",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val b = c.getInt(0)
                val ch = c.getInt(1)
                val v = c.getInt(2)
                val tx = cleanVerse(
                    c.getString(3).orEmpty()
                )
                if (tx.isEmpty()) continue
                if (!bookNames.containsKey(b)) bookNames[b] = "Book " + b
                tree.getOrPut(b) { LinkedHashMap() }.getOrPut(ch) { ArrayList() }.add(v to tx)
            }
        }
        if (tree.isEmpty()) return msgBook("No verses found in SQLite module.")
        val pages = ArrayList<ReflowPage>()
        val pageScopes = ArrayList<ScopeInfo>()
        val rootToc = ArrayList<TocItem>(tree.size)
        val rootBlocks = ArrayList<ContentBlock>(tree.size + 2)
        rootBlocks.add(ContentBlock.Heading(modTitle, anchors = listOf("root")))
        rootBlocks.add(ContentBlock.Paragraph("Books (" + tree.size + ")", bold = true, align = 1))
        var simPg = 2
        for ((bNum, chapters) in tree) {
            val bName = bookNames[bNum] ?: ("Book " + bNum)
            rootBlocks.add(
                ContentBlock.Paragraph(
                    bName, bold = true, linkPage = simPg, linkTarget = "bk_" + bNum
                )
            )
            rootToc.add(TocItem(bName, simPg, "bk_" + bNum))
            simPg += 1 + chapters.size
        }
        pages.add(ReflowPage(1, rootBlocks))
        pageScopes.add(ScopeInfo(1..1, rootToc))
        val bookList = tree.entries.toList()
        var pgNo = 2
        for (bIdx in bookList.indices) {
            val (bNum, chapters) = bookList[bIdx]
            val bName = bookNames[bNum] ?: ("Book " + bNum)
            val bkAnc = "bk_" + bNum
            val bkPg = pgNo++
            val unit = if (bNum == 230) psalmWord else chapWord
            val bookToc = ArrayList<TocItem>(chapters.size + 1)
            bookToc.add(TocItem("\u2190 All Books (Root)", 1, "root"))
            val bkBlks = ArrayList<ContentBlock>(chapters.size + 2)
            bkBlks.add(ContentBlock.Heading(bName, anchors = listOf(bkAnc)))
            bkBlks.add(
                ContentBlock.Paragraph(
                    "\u2190 Back to All Books", bold = true, linkPage = 1, linkTarget = "root"
                )
            )
            var chSim = bkPg + 1
            for ((chNum, _) in chapters) {
                val lbl = unit + " " + chNum
                bkBlks.add(
                    ContentBlock.Paragraph(
                        lbl, linkPage = chSim, linkTarget = "ch_" + bNum + "_" + chNum
                    )
                )
                bookToc.add(TocItem(lbl, chSim, "ch_" + bNum + "_" + chNum))
                chSim++
            }
            pages.add(ReflowPage(bkPg, bkBlks))
            pageScopes.add(ScopeInfo(bkPg..bkPg, bookToc))
            val chList = chapters.entries.toList()
            for (cIdx in chList.indices) {
                val (chNum, verses) = chList[cIdx]
                val chAnc = "ch_" + bNum + "_" + chNum
                val chPg = pgNo++
                val chBlks = ArrayList<ContentBlock>(verses.size + 5)
                chBlks.add(ContentBlock.Heading(bName + " " + chNum, anchors = listOf(chAnc)))
                chBlks.add(
                    ContentBlock.Paragraph(
                        "\u2190 " + bName, bold = true, linkPage = bkPg, linkTarget = bkAnc
                    )
                )
                for ((vNum, vTxt) in verses) {
                    val sKey = (bNum.toLong() shl 32) or (chNum.toLong() shl 16) or vNum.toLong()
                    stories[sKey]?.let {
                        chBlks.add(
                            ContentBlock.Heading(
                                it, bold = true, align = 0
                            )
                        )
                    }
                    chBlks.add(ContentBlock.Paragraph(" " + vNum + "  " + vTxt))
                }
                val nextSec: Int? = if (cIdx + 1 < chList.size) {
                    val nxtCh = chList[cIdx + 1].key
                    val nPg = chPg + 1
                    chBlks.add(
                        ContentBlock.Paragraph(
                            "Next Chapter: " + unit + " " + nxtCh + " \u2192",
                            bold = true,
                            linkPage = nPg,
                            linkTarget = "ch_" + bNum + "_" + nxtCh
                        )
                    )
                    nPg
                } else if (bIdx + 1 < bookList.size) {
                    val nxtB = bookList[bIdx + 1]
                    val nxtBName = bookNames[nxtB.key] ?: ("Book " + nxtB.key)
                    val firstCh = nxtB.value.keys.firstOrNull() ?: 1
                    val nPg = chPg + 2
                    chBlks.add(
                        ContentBlock.Paragraph(
                            "Next Book: " + nxtBName + " \u2192",
                            bold = true,
                            linkPage = nPg,
                            linkTarget = "ch_" + nxtB.key + "_" + firstCh
                        )
                    )
                    nPg
                } else null
                pages.add(ReflowPage(chPg, chBlks))
                pageScopes.add(ScopeInfo(chPg..chPg, bookToc, nextSec))
            }
        }
        idxCache.put(cacheKey, IndexData(rootToc, pageScopes))
        return LoadedBook(pages.size, pages)
    }

    private fun parseRows(
        sq: SQLiteDatabase, sql: String, prefix: String, modTitle: String, cacheKey: String
    ): LoadedBook {
        val rows = ArrayList<Pair<String, String>>()
        sq.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val k = cleanVerse(c.getString(0).orEmpty())
                val v = c.getString(1).orEmpty()
                if (k.isNotEmpty() && v.isNotBlank()) rows.add((prefix + k) to v)
            }
        }
        if (rows.isEmpty()) return msgBook("No entries found in SQLite module.")
        val pages = ArrayList<ReflowPage>(rows.size + 1)
        val pageScopes = ArrayList<ScopeInfo>(rows.size + 1)
        val rootToc = ArrayList<TocItem>(rows.size)
        val rootBlks = ArrayList<ContentBlock>(rows.size + 1)
        rootBlks.add(ContentBlock.Heading(modTitle, anchors = listOf("root")))
        rows.forEachIndexed { i, (title, _) ->
            rootBlks.add(
                ContentBlock.Paragraph(
                    title, linkPage = i + 2, linkTarget = "ent_" + i
                )
            )
            rootToc.add(TocItem(title, i + 2, "ent_" + i))
        }
        pages.add(ReflowPage(1, rootBlks))
        pageScopes.add(ScopeInfo(1..1, rootToc))
        val entryToc = ArrayList<TocItem>(rows.size + 1)
        entryToc.add(TocItem("\u2190 All Entries (Root)", 1, "root"))
        entryToc.addAll(rootToc)
        val brRx = Regex("<p\\s*/?>|<br\\s*/?>", RegexOption.IGNORE_CASE)
        rows.forEachIndexed { i, (title, raw) ->
            val anc = "ent_" + i
            val blks = ArrayList<ContentBlock>()
            blks.add(ContentBlock.Heading(title, anchors = listOf(anc)))
            blks.add(
                ContentBlock.Paragraph(
                    "\u2190 Back to All Entries", bold = true, linkPage = 1, linkTarget = "root"
                )
            )
            for (pt in raw.split(brRx)) {
                val tx = cleanVerse(pt)
                if (tx.isNotEmpty()) blks.add(ContentBlock.Paragraph(tx))
            }
            pages.add(ReflowPage(i + 2, blks))
            pageScopes.add(ScopeInfo((i + 2)..(i + 2), entryToc))
        }
        idxCache.put(cacheKey, IndexData(rootToc, pageScopes))
        return LoadedBook(pages.size, pages)
    }

    private fun parseGeneric(
        sq: SQLiteDatabase, tables: Set<String>, modTitle: String, cacheKey: String
    ): LoadedBook {
        val tbl =
            tables.firstOrNull { it != "info" && !it.startsWith("sqlite_") && !it.startsWith("android_") }
                ?: return msgBook("No readable tables in SQLite file.")
        val blks =
            mutableListOf<ContentBlock>(ContentBlock.Heading(modTitle, anchors = listOf("root")))
        sq.rawQuery("SELECT * FROM " + tbl + " LIMIT 2000", null).use { c ->
            while (c.moveToNext()) {
                val sb = StringBuilder()
                for (i in 0 until c.columnCount) {
                    val v = cleanVerse(
                        runCatching { c.getString(i) }.getOrNull().orEmpty()
                    )
                    if (v.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(" - ")
                        sb.append(v)
                    }
                }
                if (sb.isNotEmpty()) blks.add(ContentBlock.Paragraph(sb.toString()))
            }
        }
        if (blks.size <= 1) return msgBook("SQLite table contains no readable text.")
        val toc = listOf(TocItem(modTitle + " (Root)", 1, "root"))
        idxCache.put(cacheKey, IndexData(toc, listOf(ScopeInfo(1..1, toc))))
        return LoadedBook(1, listOf(ReflowPage(1, blks)))
    }
}
