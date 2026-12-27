package com.oleather.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal object NestedComicZipEngine {
    private val imgExts = setOf("jpg", "jpeg", "png", "webp", "gif")
    private val gifStub: Bitmap by lazy { createBitmap(1, 1, Bitmap.Config.ALPHA_8) }
    private var activeGifFile: File? = null
    private fun streamGifTemp(ctx: Context, key: String, ins: InputStream): File? {
        val dir = File(File(ctx.cacheDir, "comic_tmp"), "gif_live").apply { mkdirs() }
        val f = File(dir, "g_" + (key.hashCode().toLong() and 0xffffffffL) + ".gif")
        if (!f.exists() || f.length() == 0L) {
            val tmp = File(dir, f.name + ".tmp")
            val written = copyStreamBounded(ins, tmp, 32_000_000L)
            if (written <= 0L) {
                tmp.delete()
                return null
            }
            if (!tmp.renameTo(f)) {
                runCatching { tmp.copyTo(f, overwrite = true) }
                tmp.delete()
            }
        }
        for (old in dir.listFiles().orEmpty()) {
            if (old.name != f.name) old.delete()
        }
        activeGifFile = f
        return f
    }

    private val zipExts = setOf("zip", "cbz")
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val detectCache = LruCache<String, Boolean>(16)
    private val indexCache = LruCache<String, BundleIndex>(2)

    private data class ChapterMeta(
        val index: Int,
        val title: String,
        val startPage: Int,
        val pageCount: Int,
        val zipFile: File,
        val imageEntries: List<String>
    )

    private class BundleIndex(
        val totalPages: Int, val chapters: List<ChapterMeta>, val pageToChap: IntArray
    )

    private val lock = Any()
    private var activeChapKey: String? = null
    private var activeChapZip: ZipFile? = null
    private val activePageBitmaps = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private var adjacentBundleKey: String? = null
    private var adjacentCenterChap: Int = -1
    private val adjacentHeadBytes = LinkedHashMap<String, ByteArray>()
    private var adjacentBytesTotal: Long = 0L

    private fun hasTraversal(n: String): Boolean =
        n.replace('\\', '/').split('/').any { it == ".." }

    private fun isIgnoredEntry(n: String): Boolean {
        val norm = n.replace('\\', '/')
        return norm.startsWith("__MACOSX/") || norm.contains("/__MACOSX/") || norm.substringAfterLast(
            '/'
        ).startsWith("._")
    }

    private fun dirBytes(f: File): Long =
        if (f.isDirectory) f.listFiles().orEmpty().sumOf(::dirBytes) else f.length()

    private fun trimNestCache(root: File, keepName: String) {
        val list = root.listFiles { f -> f.name.startsWith("nest_") }
            .orEmpty()
            .sortedBy { it.lastModified() }
        var tot = list.sumOf(::dirBytes)
        for (f in list) {
            if (tot <= 500_000_000L) break
            if (f.name == keepName) continue
            tot -= dirBytes(f)
            f.deleteRecursively()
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

    internal fun evictBitmaps() {
        synchronized(lock) { activePageBitmaps.evictAll() }
    }

    private fun decodeSampled(b: ByteArray): Bitmap? = runCatching {
        val lim = if (BookDiskCache.highRes) 2400 else 1400
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null
        var s = 1
        while (o.outWidth / s > lim || o.outHeight / s > lim) s *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = s
            inPreferredConfig =
                if (BookDiskCache.highRes) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeByteArray(b, 0, b.size, opts)
    }.getOrNull()

    private fun innerZipHasImages(ins: InputStream): Boolean = runCatching {
        var hasImg = false
        val inner = ZipInputStream(ins)
        var ie = inner.nextEntry
        while (ie != null) {
            val n = ie.name.replace('\\', '/')
            if (!ie.isDirectory && !hasTraversal(n) && !isIgnoredEntry(n)) {
                val low = n.lowercase()
                if (low == "meta-inf/container.xml" || low.endsWith(".html") || low.endsWith(".htm")) return@runCatching false
                if (low.substringAfterLast('.') in imgExts) {
                    hasImg = true
                    break
                }
            }
            ie = inner.nextEntry
        }
        hasImg
    }.getOrDefault(false)

    fun isNestedComicZip(ctx: Context, uri: Uri): Boolean {
        val key = uri.toString()
        detectCache.get(key)?.let { return it }
        val detected = runCatching {
            var hasHtmlOrEpub = false
            var hasInnerZip = false
            var firstInnerOk = false
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        val name = e.name.replace('\\', '/')
                        if (!e.isDirectory && !hasTraversal(name) && !isIgnoredEntry(name)) {
                            val low = name.lowercase()
                            if (low == "meta-inf/container.xml" || low.endsWith(".html") || low.endsWith(
                                    ".htm"
                                )
                            ) {
                                hasHtmlOrEpub = true
                                break
                            }
                            if (low.substringAfterLast('.') in zipExts) {
                                hasInnerZip = true
                                if (!firstInnerOk) firstInnerOk = innerZipHasImages(zis)
                                if (firstInnerOk) break
                            }
                        }
                        e = zis.nextEntry
                    }
                }
            }
            !hasHtmlOrEpub && hasInnerZip && firstInnerOk
        }.getOrDefault(false)
        detectCache.put(key, detected)
        return detected
    }

    private fun copyStreamBounded(ins: InputStream, dst: File, maxBytes: Long): Long {
        val buf = ByteArray(65536)
        var tot = 0L
        dst.outputStream().use { out ->
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                tot += n
                if (tot > maxBytes) return -1L
                out.write(buf, 0, n)
            }
        }
        return tot
    }

    private fun extractInnerZipsIfNeeded(
        ctx: Context, uri: Uri, dir: File
    ): List<Pair<String, File>> {
        val ready = File(dir, ".ready")
        if (!ready.exists()) {
            dir.deleteRecursively()
            dir.mkdirs()
            var idx = 0
            var bundleTot = 0L
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        val rawName = e.name.replace('\\', '/')
                        if (!e.isDirectory && !hasTraversal(rawName) && !isIgnoredEntry(rawName) && rawName.lowercase()
                                .substringAfterLast('.') in zipExts
                        ) {
                            val title = rawName.substringAfterLast('/')
                                .substringBeforeLast('.')
                                .trim()
                                .ifEmpty { "Chapter ${idx + 1}" }
                            val outF = File(dir, "vol_${idx.toString().padStart(4, '0')}.zip")
                            val remCap = (500_000_000L - bundleTot).coerceAtLeast(0L)
                            val written =
                                if (remCap > 0L) copyStreamBounded(zis, outF, remCap) else -1L
                            if (written > 0L) {
                                File(dir, "vol_${idx.toString().padStart(4, '0')}.title").writeText(
                                    title
                                )
                                bundleTot += written
                                idx++
                            } else {
                                outF.delete()
                            }
                        }
                        e = zis.nextEntry
                    }
                }
            }
            if (idx > 0) ready.writeText(idx.toString())
        }
        return dir.listFiles { f -> f.name.startsWith("vol_") && f.name.endsWith(".zip") }
            .orEmpty()
            .mapNotNull { zf ->
                val tf = File(dir, zf.nameWithoutExtension + ".title")
                val t = if (tf.exists()) tf.readText().trim() else zf.nameWithoutExtension
                t to zf
            }
            .sortedBy { MultiFormatEngine.natKey(it.first) }
    }

    private fun getOrBuildIndex(ctx: Context, uri: Uri): BundleIndex? {
        val key = uri.toString()
        indexCache.get(key)?.let { return it }
        return runCatching {
            val root = File(ctx.cacheDir, "comic_tmp").apply { mkdirs() }
            val dirName = "nest_" + (key.hashCode().toLong() and 0xffffffffL)
            val dir = File(root, dirName)
            val vols = extractInnerZipsIfNeeded(ctx, uri, dir)
            if (vols.isEmpty()) return@runCatching null
            trimNestCache(root, dirName)
            val chapters = ArrayList<ChapterMeta>(vols.size)
            var curStart = 1
            var metaBytes = 0
            for ((title, zFile) in vols) {

                val imgs = runCatching {
                    ZipFile(zFile).use { zf ->
                        val l = mutableListOf<String>()
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (!e.isDirectory && !hasTraversal(e.name) && !isIgnoredEntry(e.name) && e.name.lowercase()
                                    .substringAfterLast('.') in imgExts
                            ) l.add(e.name)
                        }
                        l.sortedBy { MultiFormatEngine.natKey(it) }
                    }
                }.getOrDefault(emptyList())
                if (imgs.isEmpty()) continue
                metaBytes += title.length * 2 + imgs.sumOf { it.length * 2 + 16 }
                if (metaBytes > 2_000_000) break
                chapters.add(ChapterMeta(chapters.size, title, curStart, imgs.size, zFile, imgs))
                curStart += imgs.size
            }
            if (chapters.isEmpty()) return@runCatching null
            val totPages = curStart - 1
            val pageToChap = IntArray(totPages + 1)
            for (c in chapters) for (p in c.startPage until (c.startPage + c.pageCount)) pageToChap[p] =
                c.index
            BundleIndex(totPages, chapters, pageToChap).also { indexCache.put(key, it) }
        }.getOrNull()
    }

    fun loadToc(ctx: Context, uri: Uri): List<TocItem> =
        getOrBuildIndex(ctx, uri)?.chapters?.map { TocItem(it.title, it.startPage) }.orEmpty()

    private fun warmAdjacentChapterHeads(bundleKey: String, idx: BundleIndex, centerChap: Int) {
        synchronized(lock) {
            if (adjacentBundleKey == bundleKey) {
                if (adjacentCenterChap == centerChap) return
            }
            adjacentBundleKey = bundleKey
            adjacentCenterChap = centerChap
            adjacentHeadBytes.clear()
            adjacentBytesTotal = 0L
        }
        ioScope.launch {
            val targets = listOfNotNull(
                idx.chapters.getOrNull(centerChap - 1), idx.chapters.getOrNull(centerChap + 1)
            )
            for (ch in targets) {
                var chapAdded = 0L
                runCatching {
                    ZipFile(ch.zipFile).use { zf ->
                        for (entryName in ch.imageEntries) {
                            if (chapAdded >= 2_500_000L) break
                            val ent = zf.getEntry(entryName) ?: continue
                            val b = zf.getInputStream(ent).use { readBounded(it, 2_500_000L) }
                                ?: continue
                            synchronized(lock) {
                                if (adjacentBundleKey != bundleKey) return@use
                                if (adjacentCenterChap != centerChap) return@use
                                if (adjacentBytesTotal + b.size > 5_000_000L) return@use
                                if (chapAdded + b.size > 2_500_000L) return@use
                                adjacentHeadBytes[bundleKey + '|' + ch.index + '|' + entryName] = b
                                adjacentBytesTotal += b.size
                                chapAdded += b.size
                            }
                        }
                    }
                }
            }
        }
    }

    fun loadPage(ctx: Context, uri: Uri, page1: Int): LoadedBook {
        val idx = getOrBuildIndex(ctx, uri) ?: return LoadedBook(1, emptyList())
        val safePg = page1.coerceIn(1, idx.totalPages)
        val ch = idx.chapters[idx.pageToChap[safePg]]
        val localIdx = (safePg - ch.startPage).coerceIn(0, ch.imageEntries.lastIndex)
        val entryName = ch.imageEntries[localIdx]
        val bKey = uri.toString()
        val chapKey = bKey + '|' + ch.index
        val pageKey = chapKey + '|' + entryName
        val isGif = entryName.lowercase().endsWith(".gif")
        var gifPath: String? = null
        val bmp = synchronized(lock) {
            if (activeChapKey != chapKey) {
                runCatching { activeChapZip?.close() }
                activeChapZip = null
                activeChapKey = null
                activePageBitmaps.evictAll()
            }
            if (isGif) {
                val pre = adjacentHeadBytes.remove(pageKey)
                    ?.also { adjacentBytesTotal = (adjacentBytesTotal - it.size).coerceAtLeast(0L) }
                val gf = if (pre != null) {
                    pre.inputStream().use { streamGifTemp(ctx, pageKey, it) }
                } else {
                    val zf =
                        activeChapZip ?: runCatching { ZipFile(ch.zipFile) }.getOrNull()?.also {
                            activeChapZip = it
                            activeChapKey = chapKey
                        }
                    val ent = zf?.getEntry(entryName)
                    if (zf != null && ent != null) zf.getInputStream(ent)
                        .use { streamGifTemp(ctx, pageKey, it) } else null
                }
                if (gf != null) {
                    gifPath = gf.absolutePath
                    gifStub
                } else null
            } else {
                activePageBitmaps.get(pageKey) ?: run {
                    val raw = adjacentHeadBytes.remove(pageKey)?.also {
                        adjacentBytesTotal = (adjacentBytesTotal - it.size).coerceAtLeast(0L)
                    } ?: run {
                        val zf =
                            activeChapZip ?: runCatching { ZipFile(ch.zipFile) }.getOrNull()?.also {
                                activeChapZip = it
                                activeChapKey = chapKey
                            }
                        val ent = zf?.getEntry(entryName)
                        if (zf != null && ent != null) zf.getInputStream(ent)
                            .use { readBounded(it, 16_000_000L) } else null
                    }
                    raw?.let { decodeSampled(it) }?.also { activePageBitmaps.put(pageKey, it) }
                }
            }
        }
        warmAdjacentChapterHeads(bKey, idx, ch.index)
        return LoadedBook(
            idx.totalPages, if (bmp != null) listOf(
                ReflowPage(
                    safePg, listOf(ContentBlock.Illustration(bmp, imagePath = gifPath)), true
                )
            ) else emptyList()
        )
    }

    data class ChapterInfo(val title: String, val startPage: Int, val pageCount: Int)

    fun prefetchPage(ctx: Context, uri: Uri, page1: Int) {
        val idx = getOrBuildIndex(ctx, uri) ?: return
        if (page1 !in 1..idx.totalPages) return
        val ch = idx.chapters[idx.pageToChap[page1]]
        val entryName =
            ch.imageEntries.getOrNull((page1 - ch.startPage).coerceIn(0, ch.imageEntries.lastIndex))
                ?: return
        val chapKey = uri.toString() + '|' + ch.index
        val pageKey = chapKey + '|' + entryName
        synchronized(lock) {
            if (activeChapKey != chapKey || activePageBitmaps.get(pageKey) != null) return
            val zf = activeChapZip ?: return
            val ent = zf.getEntry(entryName) ?: return
            val raw = zf.getInputStream(ent).use { readBounded(it, 16_000_000L) } ?: return
            decodeSampled(raw)?.let { activePageBitmaps.put(pageKey, it) }
        }
    }

    fun getChapterList(ctx: Context, uri: Uri): List<ChapterInfo> =
        getOrBuildIndex(ctx, uri)?.chapters?.map {
            ChapterInfo(
                it.title, it.startPage, it.pageCount
            )
        }.orEmpty()

    fun chapterRangeForPage(ctx: Context, uri: Uri, page1: Int): IntRange {
        val idx = getOrBuildIndex(ctx, uri) ?: return 1..1
        val safePg = page1.coerceIn(1, idx.totalPages)
        val ch = idx.chapters[idx.pageToChap[safePg]]
        return ch.startPage until (ch.startPage + ch.pageCount)
    }

    fun unloadActiveChapter() {
        synchronized(lock) {
            runCatching { activeChapZip?.close() }
            activeChapZip = null
            activeChapKey = null
            activePageBitmaps.evictAll()
        }
    }

    fun unloadAll() {
        synchronized(lock) {
            runCatching { activeChapZip?.close() }
            activeChapZip = null
            activeChapKey = null
            activePageBitmaps.evictAll()
            adjacentBundleKey = null
            adjacentCenterChap = -1
            adjacentHeadBytes.clear()
            adjacentBytesTotal = 0L
            runCatching { activeGifFile?.parentFile?.deleteRecursively() }
            activeGifFile = null
        }
    }

    @androidx.compose.runtime.Composable
    fun ZipRootView(
        title: String,
        chapters: List<ChapterInfo>,
        currentPage: Int,
        bigUi: Boolean,
        onSelectChapter: (ChapterInfo) -> Unit,
        onExitZip: () -> Unit
    ) {
        val sc = if (bigUi) 1.15f else 1f
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier
                .fillMaxSize()
                .background(com.oleather.app.ui.theme.LeatherColors.LibBg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.foundation.layout.Row(
                androidx.compose.ui.Modifier
                    .fillMaxWidth()
                    .stitchedBox(com.oleather.app.ui.theme.LeatherColors.LeatherDark, 12.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                androidx.compose.material3.IconButton(onClick = onExitZip) {
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                        null,
                        tint = androidx.compose.ui.graphics.Color.White
                    )
                }
                androidx.compose.material3.Text(
                    title,
                    color = androidx.compose.ui.graphics.Color.White,
                    fontSize = (16f * sc).sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = androidx.compose.ui.Modifier.weight(1f)
                )
                androidx.compose.material3.Text(
                    "${chapters.size} ZIPs",
                    color = com.oleather.app.ui.theme.LeatherColors.GoldTan,
                    fontSize = (12f * sc).sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                )
            }
            if (chapters.isEmpty()) {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    androidx.compose.foundation.layout.Column(
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                            12.dp
                        )
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(color = com.oleather.app.ui.theme.LeatherColors.GoldTan)
                        androidx.compose.material3.Text(
                            "Unpacking Multi-Zip chapters...",
                            color = com.oleather.app.ui.theme.LeatherColors.OnLibBg,
                            fontSize = (14f * sc).sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                        )
                    }
                }
            } else androidx.compose.foundation.lazy.LazyColumn(
                androidx.compose.ui.Modifier.weight(
                    1f
                ),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                items(chapters.size) { i ->
                    val ch = chapters[i]
                    val isCur = currentPage in ch.startPage until (ch.startPage + ch.pageCount)
                    androidx.compose.foundation.layout.Row(
                        androidx.compose.ui.Modifier
                            .fillMaxWidth()
                            .stitchedBox(
                                if (isCur) com.oleather.app.ui.theme.LeatherColors.LeatherActive else com.oleather.app.ui.theme.LeatherColors.LeatherDark,
                                10.dp
                            )
                            .clickable { onSelectChapter(ch) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Column(
                            androidx.compose.ui.Modifier.weight(
                                1f
                            )
                        ) {
                            androidx.compose.material3.Text(
                                ch.title,
                                color = if (isCur) com.oleather.app.ui.theme.LeatherColors.GoldTan else androidx.compose.ui.graphics.Color.White,
                                fontSize = (15f * sc).sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            androidx.compose.material3.Text(
                                "${ch.pageCount} pages  •  Pages ${ch.startPage}-${ch.startPage + ch.pageCount - 1}",
                                color = com.oleather.app.ui.theme.LeatherColors.GoldTan.copy(alpha = 0.85f),
                                fontSize = (12f * sc).sp
                            )
                        }
                    }
                }
            }
        }
    }
}
