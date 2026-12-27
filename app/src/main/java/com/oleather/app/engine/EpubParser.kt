package com.oleather.app.engine

import android.content.Context


import android.net.Uri
import android.util.LruCache
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream

internal object EpubParser {
    private val skipTags = setOf("script", "style", "rp", "rt")
    private val blkSet = setOf(
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "p",
        "div",
        "section",
        "article",
        "blockquote",
        "pre",
        "li",
        "dd",
        "dt",
        "figcaption",
        "tr",
        "th",
        "hr",
        "img",
        "image"
    )
    private val wsRegex = Regex("[\\s\\u00A0]+")

    private fun normPath(base: String, rel: String): String {
        val dec = runCatching { URLDecoder.decode(rel, "UTF-8") }.getOrDefault(rel)
            .substringBefore("#")
            .replace("\\", "/")
            .trim()
        if (dec.isEmpty()) return ""
        val raw = if (base.isEmpty() || dec.startsWith("/")) dec else "$base/$dec"
        val stk = ArrayDeque<String>()
        for (seg in raw.split("/")) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (stk.isNotEmpty()) stk.removeLast()
                else -> stk.addLast(seg)
            }
        }
        return stk.joinToString("/")
    }

    private fun findAsset(files: Map<String, ByteArray>, path: String): ByteArray? {
        if (path.isEmpty()) return null
        files[path]?.let { return it }
        val dec = runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        files[dec]?.let { return it }
        files.entries.firstOrNull { it.key.equals(dec, true) }?.let { return it.value }
        val tl = dec.substringAfterLast("/")
        return if (tl.isNotEmpty()) files.entries.firstOrNull {
            it.key.substringAfterLast("/").equals(tl, true)
        }?.value else null
    }

    internal fun parseEpubSpine(
        ctx: Context,
        uriStr: String,
        files: Map<String, ByteArray>,
        sp: String,
        onPg: (List<ContentBlock>, List<String>) -> Unit
    ) {
        val raw = findAsset(files, sp) ?: return
        if (raw.size > 12_000_000) return
        val rawStr = DocumentParsers.decodeText(raw)
        val doc = if (sp.endsWith(".xhtml", true) || rawStr.trimStart().startsWith("<?xml", true)) {
            Jsoup.parse(rawStr, "", Parser.xmlParser())
        } else {
            Jsoup.parse(rawStr)
        }
        val normSp = normPath("", sp)
        val spTag = (normSp.hashCode().toLong() and 0xffffffffL).toString(16)
        var spImgIdx = 0
        val dir = normSp.substringBeforeLast("/", "")
        val spLow = normSp.lowercase()
        val cur = mutableListOf<ContentBlock>()
        val ids = mutableListOf<String>()
        var ch = 0
        val spBase = sp.substringAfterLast("/").lowercase()
        val pendAnc = mutableListOf(spLow, spBase)
        fun addAnc(v: String) {
            val k = v.trim().lowercase()
            if (k.isNotEmpty()) {
                pendAnc.add("$spLow#$k")
                pendAnc.add("$spBase#$k")
                pendAnc.add("#$k")
            }
        }

        fun takeAnc(): List<String> = pendAnc.distinct().also {
            ids.addAll(it)
            pendAnc.clear()
        }

        fun flushPg() {
            if (cur.isNotEmpty()) {
                onPg(cur.toList(), ids.toList())
                cur.clear()
                ids.clear()
                ch = 0
            }
        }

        fun hasSubBlk(el: Element): Boolean {
            val stk = ArrayDeque<Element>()
            for (c in el.children()) stk.addLast(c)
            while (stk.isNotEmpty()) {
                val curEl = stk.removeLast()
                if (curEl.tagName().lowercase() in blkSet) return true
                for (chEl in curEl.children()) stk.addLast(chEl)
            }
            return false
        }

        fun resLink(hr: String): String? {
            if (hr.isEmpty() || hr.contains("://") || hr.startsWith("mailto:", true)) return null
            val dec = runCatching { URLDecoder.decode(hr, "UTF-8") }.getOrDefault(hr)
            val fr = dec.substringAfter("#", "").lowercase()
            val cl = if (dec.startsWith("#")) spLow else normPath(dir, dec).lowercase()
            return if (fr.isNotEmpty()) "$cl#$fr" else cl
        }

        fun collectAnchors(el: Element) {
            if (el.childrenSize() == 0) return
            for (sub in el.allElements) {
                if (sub.hasAttr("id")) addAnc(sub.id())
                if (sub.hasAttr("xml:id")) addAnc(sub.attr("xml:id"))
                if (sub.tagName().equals("a", true) && sub.hasAttr("name")) addAnc(sub.attr("name"))
            }
        }

        fun walkDom(el: Element, inNav: Boolean, outerHref: String? = null) {
            val tg = el.tagName().lowercase()
            if (tg in skipTags) return
            val hid = inNav || el.hasAttr("hidden") || el.attr("style")
                .replace(" ", "")
                .contains("display:none", true)
            val rawId = el.id()
                .ifEmpty { el.attr("xml:id").ifEmpty { if (tg == "a") el.attr("name") else "" } }
            if (rawId.isNotEmpty()) addAnc(rawId)
            if (hid) return
            val curHref = if (tg == "a" && el.hasAttr("href")) (resLink(el.attr("href"))
                ?: outerHref) else outerHref
            if (tg == "img" || tg == "image") {
                val src =
                    el.attr("src").ifEmpty { el.attr("xlink:href").ifEmpty { el.attr("href") } }
                findAsset(files, normPath(dir, src))?.let { rawImg ->
                    BookDiskCache.spillRawImage(ctx, uriStr, spImgIdx++, rawImg, spTag)
                        ?.let { ill ->
                            if (ch > 2200) flushPg()
                            cur.add(ill.copy(anchors = takeAnc()))
                            ch += 600
                        }
                }
                return
            }
            if (tg == "hr") {
                cur.add(ContentBlock.Paragraph("* * *", align = 1))
                ch += 40
                return
            }
            if (tg in blkSet && !hasSubBlk(el)) {
                collectAnchors(el)
                val (rawT0, spn) = RichTextParser.fromElement(el)
                val rawT = if (tg == "tr") {
                    el.children().mapNotNull { cell ->
                        cell.text().replace(wsRegex, " ").trim().takeIf { it.isNotEmpty() }
                    }.joinToString("  |  ")
                } else {
                    rawT0.replace(wsRegex, " ").trim()
                }
                val t = if (tg == "li" && rawT.isNotEmpty()) "\u2022 $rawT" else rawT
                if (t.isNotEmpty()) {
                    val isH = tg.startsWith("h") && t.length < 140
                    if (isH || ch > 2200) flushPg()
                    val added = mutableListOf<RichSpan>()
                    var wt: String? = curHref
                    if (el.childrenSize() > 0) {
                        val aEls = el.select("a[href]")
                        var fromIdx = 0
                        for (a in aEls) {
                            val lt = a.text().replace(wsRegex, " ").trim()
                            val nh = resLink(a.attr("href")) ?: continue
                            if (aEls.size == 1 && lt.length >= (rawT.length * 0.6f).toInt()) wt = nh
                            val idx = if (lt.isNotEmpty()) t.indexOf(
                                lt, fromIdx, ignoreCase = true
                            ) else -1
                            if (idx >= 0) {
                                added.add(
                                    RichSpan(
                                        idx, idx + lt.length, underline = true, linkTarget = nh
                                    )
                                )
                                fromIdx = idx + lt.length
                            } else if (aEls.size == 1) {
                                wt = nh
                            }
                        }
                    }
                    val ba = takeAnc()
                    val al = RichTextParser.parseAlign(el)
                    val blk = if (isH) {
                        ContentBlock.Heading(
                            t,
                            align = al,
                            linkTarget = wt ?: added.firstOrNull()?.linkTarget,
                            anchors = ba
                        )
                    } else {
                        ContentBlock.Paragraph(
                            t,
                            align = al,
                            linkTarget = wt,
                            spans = spn + added,
                            isQuote = tg == "blockquote",
                            anchors = ba
                        )
                    }
                    cur.add(blk)
                    ch += t.length
                }
                return
            }
            for (c in el.children()) walkDom(c, false, curHref)
        }
        walkDom(doc.selectFirst("body") ?: doc, false)
        flushPg()
    }

    private val tocCache = LruCache<String, List<TocItem>>(8)
    private val zipCache = LruCache<String, Map<String, ByteArray>>(1)
    private val spineParseCache = LruCache<String, List<Pair<List<ContentBlock>, List<String>>>>(24)

    internal fun clearCache() {
        zipCache.evictAll()
        tocCache.evictAll()
        spineParseCache.evictAll()
    }

    private fun readBounded(ins: InputStream, maxEntry: Long, remTotal: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var tot = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            tot += n
            if (tot > maxEntry || tot > remTotal) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun readZip(ctx: Context, uri: Uri): Map<String, ByteArray> {
        zipCache.get(uri.toString())?.let { return it }
        val files = LinkedHashMap<String, ByteArray>()
        var textBytes = 0L
        var binBytes = 0L
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { z ->
                    var ent = z.nextEntry
                    while (ent != null) {
                        val rawName = ent.name.replace("\\", "/")
                        val low = rawName.lowercase()
                        val isTxt =
                            low.endsWith(".xhtml") || low.endsWith(".html") || low.endsWith(".htm") || low.endsWith(
                                ".opf"
                            ) || low.endsWith(".ncx") || low.endsWith(".xml")
                        if (!ent.isDirectory && !rawName.split("/").any { it == ".." }) {
                            if (isTxt && textBytes < 32_000_000L) {
                                readBounded(z, 12_000_000L, 32_000_000L - textBytes)?.let { b ->
                                    textBytes += b.size
                                    files[normPath("", rawName)] = b
                                }
                            } else if (!isTxt && binBytes < 40_000_000L) {
                                readBounded(z, 16_000_000L, 40_000_000L - binBytes)?.let { b ->
                                    binBytes += b.size
                                    files[normPath("", rawName)] = b
                                }
                            }
                        }
                        ent = z.nextEntry
                    }
                }
            }
        }
        if (files.isNotEmpty()) zipCache.put(uri.toString(), files)
        return files
    }

    private fun extractSpinePaths(files: Map<String, ByteArray>): List<String> {
        val rawOpf = findAsset(files, "META-INF/container.xml")?.let {
            Jsoup.parse(DocumentParsers.decodeText(it), "", Parser.xmlParser())
                .selectFirst("rootfile")
                ?.attr("full-path")
        } ?: files.keys.firstOrNull { it.endsWith(".opf", true) }
        val opfPath = rawOpf?.let { normPath("", it) }
        val baseDir = opfPath?.substringBeforeLast("/", "") ?: ""
        val opfBytes = opfPath?.let { findAsset(files, it) }
        var spinePaths = if (opfBytes != null) {
            val opf = Jsoup.parse(DocumentParsers.decodeText(opfBytes), "", Parser.xmlParser())
            val man = opf.getElementsByTag("item")
                .associate { it.attr("id").lowercase() to normPath(baseDir, it.attr("href")) }
            opf.getElementsByTag("itemref")
                .filterIndexed { i, it -> i == 0 || !it.attr("linear").equals("no", true) }
                .mapNotNull { man[it.attr("idref").lowercase()] }
                .distinct()
        } else emptyList()
        if (spinePaths.isEmpty()) {
            spinePaths = files.keys.filter {
                it.endsWith(".xhtml", true) || it.endsWith(
                    ".html", true
                ) || it.endsWith(".htm", true) || (it.endsWith(
                    ".xml", true
                ) && !it.contains("container.xml", true))
            }.sortedBy { MultiFormatEngine.natKey(it) }
        }
        return spinePaths
    }

    private fun buildLoadedBook(
        ctx: Context, uriStr: String, files: Map<String, ByteArray>, spineSubset: List<String>
    ): LoadedBook {
        val pages = mutableListOf<ReflowPage>()
        val pm = HashMap<String, Int>()
        for (sp in spineSubset) {
            val st = pages.size + 1
            var any = false
            val spKey = uriStr + "|" + sp
            val parsedList = spineParseCache.get(spKey) ?: buildList {
                parseEpubSpine(
                    ctx, uriStr, files, sp
                ) { blks, ids -> add(blks to ids) }
            }.also { if (it.isNotEmpty()) spineParseCache.put(spKey, it) }
            for ((blks, ids) in parsedList) {
                any = true
                val pgNo = pages.size + 1
                ids.forEach { pm.putIfAbsent(it, pgNo) }
                pages.add(ReflowPage(pgNo, blks))
            }
            if (any) {
                pm[normPath("", sp).lowercase()] = st
                pm[sp.substringAfterLast("/").lowercase()] = st
            }
        }
        fun resolveHref(href: String): Int? {
            val fr = href.substringAfter("#", "").lowercase()
            val cl = href.substringBefore("#").lowercase()
            val tl = cl.substringAfterLast("/")
            if (cl.isNotEmpty() && fr.isNotEmpty()) {
                pm["$cl#$fr"]?.let { return it }
                pm.entries.firstOrNull { it.key == "$tl#$fr" || it.key.endsWith("/$tl#$fr") }?.value?.let { return it }
            }
            if (cl.isNotEmpty()) {
                pm[cl]?.let { return it }
                pm[tl]?.let { return it }
            }
            return if (fr.isNotEmpty()) pm["#$fr"] else null
        }
        for (i in pages.indices) {
            val pg = pages[i]
            pages[i] = pg.copy(blocks = pg.blocks.map { b ->
                when (b) {
                    is ContentBlock.Heading -> b.copy(linkPage = b.linkTarget?.let(::resolveHref))
                    is ContentBlock.Paragraph -> b.copy(
                        linkPage = b.linkTarget?.let(::resolveHref),
                        spans = b.spans.map { sp -> sp.copy(linkPage = sp.linkTarget?.let(::resolveHref)) })

                    else -> b
                }
            })
        }
        return LoadedBook(pages.size.coerceAtLeast(1), pages)
    }

    internal fun loadEpubToc(ctx: Context, uri: Uri): List<TocItem> {
        tocCache.get(uri.toString())?.let { return it }
        return runCatching {
            val files = readZip(ctx, uri)
            val rawOpf = findAsset(files, "META-INF/container.xml")?.let {
                Jsoup.parse(DocumentParsers.decodeText(it), "", Parser.xmlParser())
                    .selectFirst("rootfile")
                    ?.attr("full-path")
            } ?: files.keys.firstOrNull { it.endsWith(".opf", true) }
            ?: return@runCatching emptyList()
            val opfPath = normPath("", rawOpf)
            val baseDir = opfPath.substringBeforeLast("/", "")
            val opf = Jsoup.parse(
                DocumentParsers.decodeText(
                    findAsset(files, opfPath) ?: return@runCatching emptyList()
                ), "", Parser.xmlParser()
            )
            val lb = MultiFormatEngine.textBookCache.get(uri.toString()) ?: loadEpub(ctx, uri)
            val pm = HashMap<String, Int>()
            for (pg in lb.pages) {
                for (bl in pg.blocks) {
                    val an = when (bl) {
                        is ContentBlock.Heading -> bl.anchors
                        is ContentBlock.Paragraph -> bl.anchors
                        is ContentBlock.Illustration -> bl.anchors
                    }
                    for (a in an) pm.putIfAbsent(a, pg.pageNumber)
                }
            }
            fun resolveToc(relDir: String, href: String): Pair<Int, String?> {
                val dec = runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
                val fr = dec.substringAfter("#", "").trim().lowercase()
                val cl = if (dec.startsWith("#")) "" else normPath(
                    relDir, dec.substringBefore("#")
                ).lowercase()
                val tl = cl.substringAfterLast("/")
                val anc = when {
                    cl.isNotEmpty() && fr.isNotEmpty() -> "$cl#$fr"
                    cl.isNotEmpty() -> cl
                    fr.isNotEmpty() -> "#$fr"
                    else -> null
                }
                if (cl.isNotEmpty() && fr.isNotEmpty()) {
                    pm["$cl#$fr"]?.let { return it to anc }
                    pm.entries.firstOrNull { it.key == "$tl#$fr" || it.key.endsWith("/$tl#$fr") }?.value?.let { return it to anc }
                }
                if (fr.isNotEmpty()) {
                    pm["#$fr"]?.let { return it to anc }
                }
                if (cl.isNotEmpty()) {
                    pm[cl]?.let { return it to anc }
                    pm[tl]?.let { return it to anc }
                    pm.entries.firstOrNull { it.key.endsWith("/$tl") }?.value?.let { return it to anc }
                }
                return -1 to null
            }

            fun mergeInBookToc(base: List<TocItem>): List<TocItem> {
                val tocEntry = base.firstOrNull {
                    it.title.trim().lowercase() in setOf(
                        "contents", "table of contents"
                    )
                } ?: return base
                val tocPath =
                    tocEntry.anchor?.substringBefore("#")?.takeIf { it.isNotEmpty() } ?: return base
                val nb = findAsset(files, tocPath) ?: return base
                val doc = Jsoup.parse(DocumentParsers.decodeText(nb))
                val tocDir = tocPath.substringBeforeLast("/", "")
                val tocId = tocEntry.anchor.substringAfter("#", "")
                val startEl = if (tocId.isNotEmpty()) doc.getElementById(tocId) else null
                val links = startEl?.parent()?.nextElementSiblings()?.let { sibs ->
                    val out = mutableListOf<Element>()
                    for (s in sibs) {
                        val a = s.selectFirst("a[href]")
                        if (a != null && s.text().trim().length in 2..120) {
                            out.add(a)
                        } else if (out.isNotEmpty() && s.text().trim().length > 120) {
                            break
                        }
                    }
                    out
                } ?: doc.select("a[href]")
                if (links.size < 4) return base
                val seenAnc = base.mapNotNull { it.anchor?.lowercase() }.toMutableSet()
                val seenTitle = base.map { it.title.trim().lowercase() }.toMutableSet()
                val extra = mutableListOf<TocItem>()
                for (lk in links) {
                    val t = lk.text().replace(wsRegex, " ").trim()
                    if (t.length !in 2..120 || t.lowercase() in seenTitle) continue
                    val (p, anc) = resolveToc(tocDir, lk.attr("href"))
                    if (p > tocEntry.page && (anc == null || anc.lowercase() !in seenAnc)) {
                        extra.add(TocItem(t, p, anc))
                        seenTitle.add(t.lowercase())
                        if (anc != null) seenAnc.add(anc.lowercase())
                    }
                }
                return if (extra.isEmpty()) base else (base + extra).sortedBy { it.page }
            }

            val navHref = opf.getElementsByTag("item")
                .firstOrNull { it.attr("properties").split(" ").contains("nav") }
                ?.attr("href")
                ?.let { normPath(baseDir, it) }
            if (navHref != null) {
                findAsset(files, navHref)?.let { nb ->
                    val navDoc = Jsoup.parse(DocumentParsers.decodeText(nb))
                    val tocNav = navDoc.select("nav").firstOrNull {
                        it.attr("epub:type").contains("toc", true) || it.attr("role")
                            .contains("doc-toc", true)
                    } ?: navDoc.selectFirst("nav")
                    val navDir = navHref.substringBeforeLast("/", "")
                    val items = tocNav?.select("a[href]")?.mapNotNull { a ->
                        val t = a.text().trim()
                        val (p, anc) = resolveToc(navDir, a.attr("href"))
                        if (t.isNotEmpty() && p > 0) TocItem(t, p, anc) else null
                    }.orEmpty()
                    if (items.isNotEmpty()) return@runCatching mergeInBookToc(items)
                }
            }
            val ncxHref = opf.getElementsByTag("item")
                .firstOrNull { it.attr("media-type").contains("ncx", true) }
                ?.attr("href")
                ?.let { normPath(baseDir, it) }
            if (ncxHref != null) {
                findAsset(files, ncxHref)?.let { xb ->
                    val ncx = Jsoup.parse(DocumentParsers.decodeText(xb), "", Parser.xmlParser())
                    val ncxDir = ncxHref.substringBeforeLast("/", "")
                    val items = ncx.getElementsByTag("navPoint").mapNotNull { np ->
                        val t = np.getElementsByTag("text").firstOrNull()?.text()?.trim().orEmpty()
                        val (p, anc) = resolveToc(
                            ncxDir,
                            np.getElementsByTag("content").firstOrNull()?.attr("src").orEmpty()
                        )
                        if (t.isNotEmpty() && p > 0) TocItem(t, p, anc) else null
                    }
                    if (items.isNotEmpty()) return@runCatching mergeInBookToc(items)
                }
            }
            emptyList()
        }.getOrDefault(emptyList()).also {
            zipCache.remove(uri.toString())
            if (it.isNotEmpty()) tocCache.put(uri.toString(), it)
        }
    }

    internal fun loadEpub(ctx: Context, uri: Uri): LoadedBook {
        var isZip = true
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                val b = ByteArray(2)
                val n = ins.read(b)
                if (n == 2 && !(b[0] == 0x50.toByte() && b[1] == 0x4B.toByte())) isZip = false
            }
        }
        if (!isZip) return ExtraFormatParsers.loadMobiOrAzw3(ctx, uri).also {
            if (it.pages.isNotEmpty()) MultiFormatEngine.textBookCache.put(
                uri.toString(), it
            )
        }
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val files = readZip(ctx, uri)
        val spinePaths = extractSpinePaths(files)
        return buildLoadedBook(ctx, uri.toString(), files, spinePaths).also {
            MultiFormatEngine.textBookCache.put(uri.toString(), it)
        }
    }
}