package com.oleather.app.ui.library

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.data.BookEntity
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class PublicBook(
    val key: String,
    val title: String,
    val author: String,
    val source: String,
    val ext: String,
    val downloadUrl: String
)

private fun fetchJson(u: String, ms: Int = 12000): JSONObject {
    val c = (URL(u).openConnection() as HttpURLConnection).apply {
        setRequestProperty("User-Agent", "O-Leather/1.0")
        connectTimeout = ms
        readTimeout = ms
    }
    return try {
        c.inputStream.use { ins ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var tot = 0
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                tot += n
                if (tot > 2_000_000) error("JSON_CAP")
                out.write(buf, 0, n)
            }
            JSONObject(String(out.toByteArray(), Charsets.UTF_8))
        }
    } finally {
        c.disconnect()
    }
}

internal suspend fun searchGutenberg(q: String): List<PublicBook> = withContext(Dispatchers.IO) {
    runCatching {
        val ep = Uri.Builder()
            .scheme("https")
            .authority("www.gutenberg.org")
            .appendPath("ebooks")
            .appendPath("search")
            .appendPath("")
            .appendQueryParameter("query", q.trim())
            .build()
            .toString()
        val doc = Jsoup.connect(ep)
            .userAgent("Mozilla/5.0 (Android) O-Leather/1.0")
            .timeout(12000)
            .followRedirects(true)
            .get()
        doc.select("li.booklink").take(15).mapNotNull { li ->
            val href = li.selectFirst("a.link")?.attr("href") ?: return@mapNotNull null
            val id =
                Regex("/ebooks/(\\d+)").find(href)?.groupValues?.get(1) ?: return@mapNotNull null
            val t = li.selectFirst("span.title")?.text()?.trim() ?: return@mapNotNull null
            val au = li.selectFirst("span.subtitle")?.text()?.trim() ?: "Project Gutenberg"
            val dl = Uri.Builder()
                .scheme("https")
                .authority("www.gutenberg.org")
                .appendPath("ebooks")
                .appendPath(id + ".epub3.images")
                .build()
                .toString()
            PublicBook("pg_" + id, t, au, "Gutenberg", "EPUB", dl)
        }
    }.getOrDefault(emptyList())
}

internal suspend fun searchInternetArchive(q: String): List<PublicBook> =
    withContext(Dispatchers.IO) {
        runCatching {
            val fq =
                "(" + q.trim() + ") AND mediatype:texts AND format:EPUB AND NOT access-restricted-item:true AND collection:(gutenberg OR americana OR toronto OR fedfl)"
            val ep = Uri.Builder()
                .scheme("https")
                .authority("archive.org")
                .appendPath("advancedsearch.php")
                .appendQueryParameter("q", fq)
                .appendQueryParameter("fl[]", "identifier")
                .appendQueryParameter("fl[]", "title")
                .appendQueryParameter("fl[]", "creator")
                .appendQueryParameter("rows", "15")
                .appendQueryParameter("output", "json")
                .build()
                .toString()
            val docs = fetchJson(ep).getJSONObject("response").getJSONArray("docs")
            (0 until docs.length()).mapNotNull { i ->
                val d = docs.getJSONObject(i)
                val id = d.optString("identifier")
                val t = d.optString("title")
                if (id.isEmpty() || t.isEmpty()) return@mapNotNull null
                val dl = Uri.Builder()
                    .scheme("https")
                    .authority("archive.org")
                    .appendPath("download")
                    .appendPath(id)
                    .appendPath(id + ".epub")
                    .build()
                    .toString()
                PublicBook(
                    "ia_" + id,
                    t,
                    d.optString("creator", "Internet Archive"),
                    "Internet Archive",
                    "EPUB",
                    dl
                )
            }
        }.getOrDefault(emptyList())
    }

internal suspend fun searchOpenLibrary(q: String): List<PublicBook> = withContext(Dispatchers.IO) {
    runCatching {
        val ep = Uri.Builder()
            .scheme("https")
            .authority("openlibrary.org")
            .appendPath("search.json")
            .appendQueryParameter("q", q.trim())
            .appendQueryParameter("has_fulltext", "true")
            .appendQueryParameter("public_scan_b", "true")
            .appendQueryParameter("limit", "15")
            .build()
            .toString()
        val docs = fetchJson(ep).getJSONArray("docs")
        (0 until docs.length()).mapNotNull { i ->
            val d = docs.getJSONObject(i)
            val t = d.optString("title")
            val iaArr = d.optJSONArray("ia") ?: return@mapNotNull null
            val iaId = iaArr.optString(0)
            if (t.isEmpty() || iaId.isEmpty()) return@mapNotNull null
            val au = d.optJSONArray("author_name")?.optString(0) ?: "Open Library"
            val dl = Uri.Builder()
                .scheme("https")
                .authority("archive.org")
                .appendPath("download")
                .appendPath(iaId)
                .appendPath(iaId + ".epub")
                .build()
                .toString()
            PublicBook("ol_" + iaId, t, au, "Open Library", "EPUB", dl)
        }
    }.getOrDefault(emptyList())
}

internal suspend fun downloadPublicBook(
    ctx: Context, pb: PublicBook, onProgress: (Int) -> Unit = {}
): BookEntity? = withContext(Dispatchers.IO) {
    runCatching {
        val safe =
            pb.title.replace(Regex("[^A-Za-z0-9._ -]"), "").trim().take(56).ifEmpty { pb.key }
        val tag = (pb.key.hashCode() and 0xFFFFFF).toString(16).padStart(6, '0')
        val fileName = "${safe}_$tag." + pb.ext.lowercase()
        val iaUrls = if (pb.key.startsWith("ia_") || pb.key.startsWith("ol_")) runCatching {
            val iaId = pb.key.substringAfter("_")
            val mUrl = Uri.Builder()
                .scheme("https")
                .authority("archive.org")
                .appendPath("metadata")
                .appendPath(iaId)
                .appendPath("files")
                .build()
                .toString()
            val arr = fetchJson(mUrl, 10000).optJSONArray("result")
            (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }.filter {
                it.optString("name").endsWith(".epub", true) && !it.optString("name")
                    .contains("encrypted", true) && it.optString("private") != "true"
            }.sortedBy {
                it.optString("size").toLongOrNull() ?: Long.MAX_VALUE
            }.map {
                Uri.Builder()
                    .scheme("https")
                    .authority("archive.org")
                    .appendPath("download")
                    .appendPath(iaId)
                    .appendPath(it.optString("name"))
                    .build()
                    .toString()
            }
        }.getOrDefault(emptyList()) else emptyList()
        val urls =
            if (iaUrls.isNotEmpty()) iaUrls else if (pb.downloadUrl.contains(".epub3.images")) listOf(
                pb.downloadUrl,
                pb.downloadUrl.replace(".epub3.images", ".epub.images"),
                pb.downloadUrl.replace(".epub3.images", ".epub.noimages")
            ) else listOf(pb.downloadUrl)
        val tmpFile = File(ctx.cacheDir, "dl_$tag.tmp")
        var dlOk = false
        try {
            for (cand in urls) {
                val got = runCatching {
                    var curUrl = cand
                    var ok = false
                    repeat(6) {
                        val c = (URL(curUrl).openConnection() as HttpURLConnection).apply {
                            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) O-Leather/1.0")
                            instanceFollowRedirects = false
                            connectTimeout = 15000
                            readTimeout = 25000
                        }
                        try {
                            val code = c.responseCode
                            if (code in 301..308) {
                                val loc = c.getHeaderField("Location") ?: return@repeat
                                val nextUrl = if (loc.startsWith("http")) loc else URL(
                                    URL(curUrl), loc
                                ).toString()
                                if (curUrl.startsWith("https:") && !nextUrl.startsWith("https:")) return@repeat
                                curUrl = nextUrl
                            } else if (code in 200..299) {
                                val cLen = c.contentLengthLong
                                onProgress(if (cLen > 0L) 0 else -1)
                                ok = c.inputStream.use { ins ->
                                    tmpFile.outputStream().use { out ->
                                        val buf = ByteArray(65536)
                                        var tot = 0L
                                        var lastPct = -1
                                        while (true) {
                                            kotlinx.coroutines.currentCoroutineContext()
                                                .ensureActive()
                                            val n = ins.read(buf)
                                            if (n < 0) break
                                            tot += n
                                            if (tot > 64_000_000L) return@use false
                                            out.write(buf, 0, n)
                                            if (cLen > 0L) {
                                                val pct =
                                                    ((tot * 100L) / cLen).toInt().coerceIn(0, 99)
                                                if (pct != lastPct) {
                                                    lastPct = pct
                                                    onProgress(pct)
                                                }
                                            }
                                        }
                                        onProgress(100)
                                        tot > 512L
                                    }
                                }
                                return@repeat
                            } else return@repeat
                        } finally {
                            c.disconnect()
                        }
                    }
                    ok
                }.getOrDefault(false)
                if (got && tmpFile.exists() && tmpFile.length() > 512L) {
                    dlOk = true
                    break
                }
                tmpFile.delete()
            }
            if (!dlOk) return@runCatching null
            val vals = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/epub+zip")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Documents/OBooks")
            }
            val savedUri = runCatching {
                val col = android.provider.MediaStore.Files.getContentUri("external")
                ctx.contentResolver.delete(
                    col,
                    "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(fileName, "%OBooks%")
                )
                val u = ctx.contentResolver.insert(col, vals)
                if (u != null) ctx.contentResolver.openOutputStream(u)
                    ?.use { o -> tmpFile.inputStream().use { i -> i.copyTo(o) } }
                u
            }.getOrNull()
            val finalUri = savedUri ?: File(
                File(ctx.filesDir, "OBooks").apply { mkdirs() }, fileName
            ).also { tmpFile.copyTo(it, true) }.let { Uri.fromFile(it) }
            BookEntity(
                finalUri.toString(),
                pb.title.trim().ifEmpty { safe },
                pb.ext,
                "OBooks",
                lastOpened = System.currentTimeMillis() + 60000L
            )
        } finally {
            tmpFile.delete()
        }
    }.getOrNull()
}

@Composable
internal fun DonateInfoDialog(visible: Boolean, sc: Float, onDismiss: () -> Unit) {
    if (!visible) return
    val ctx = LocalContext.current
    val iaUri = Uri.Builder()
        .scheme("https")
        .authority("archive.org")
        .appendPath("donate")
        .appendPath("")
        .appendQueryParameter("platform", "ol")
        .build()
    val pgUri = Uri.Builder()
        .scheme("https")
        .authority("www.gutenberg.org")
        .appendPath("donate")
        .appendPath("")
        .build()
    val linkGold = Color(0xFFE8CFA0)
    androidx.compose.ui.window.Dialog(onDismissRequest = { onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Support Free Public Domain Books",
                color = Color.White,
                fontSize = (17f * sc).sp,
                fontWeight = FontWeight.Bold
            )
            HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.3f))
            Text(
                "Hi, these books are provided for free for your enjoyment by two organizations whose efforts we all can appreciate. If you can, please donate to these causes to help them continue in their efforts to host and provide many books to the masses.",
                color = Color.White,
                fontSize = (13f * sc).sp,
                lineHeight = (19f * sc).sp
            )
            Text(
                "Internet Archive Donation - " + iaUri.toString(),
                color = linkGold,
                fontSize = (13f * sc).sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                modifier = Modifier.clickable {
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW, iaUri
                            )
                        )
                    }
                })
            Text(
                "Project Gutenberg Donation - " + pgUri.toString(),
                color = linkGold,
                fontSize = (13f * sc).sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                modifier = Modifier.clickable {
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW, pgUri
                            )
                        )
                    }
                })
            HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.3f))
            Text(
                "Third-Party Content Disclaimer:",
                color = LeatherColors.GoldTan,
                fontSize = (13.5f * sc).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "O-Leather is an independent, open-source app and is not affiliated with or endorsed by Project Gutenberg (PG), the Internet Archive (IA), or Open Library. All files viewed in searches are either from your own local sources or are hosted by and accessed directly from PG, IA, or Open Library servers. This app does not host, verify, or claim ownership over any external content, and individual works remain subject to their original licenses and copyright terms. Users are solely responsible for ensuring their access and use of any downloaded or streamed content complies with applicable local laws.",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = (12f * sc).sp,
                lineHeight = (17.5f * sc).sp
            )
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End
            ) { StitchedPill("Close", false, { onDismiss() }) }
        }
    }
}

