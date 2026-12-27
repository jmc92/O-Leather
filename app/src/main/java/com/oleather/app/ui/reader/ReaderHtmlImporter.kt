package com.oleather.app.ui.reader

import android.content.Context
import androidx.core.net.toUri
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.engine.DocumentParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream

internal suspend fun importHtmlAnnotationsIfEmpty(ctx: Context, book: BookEntity, db: AppDatabase) {
    val fmt = book.format.uppercase()
    if ((fmt != "HTML" && fmt != "HTM") || db.annotationDao()
            .observeForBook(book.uri)
            .first()
            .isNotEmpty()
    ) return
    withContext(Dispatchers.IO) {
        val rawHtml = runCatching {
            ctx.contentResolver.openInputStream(book.uri.toUri())?.use { ins ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                var tot = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    tot += n
                    if (tot > 32_000_000L) return@use null
                    out.write(buf, 0, n)
                }
                DocumentParsers.decodeText(out.toByteArray())
            }
        }.getOrNull().orEmpty()
        if (!rawHtml.contains("<mark ")) return@withContext
        val d = Jsoup.parse(rawHtml)
        val pgs = d.select("div.page")
        pgs.forEachIndexed { idx, pgEl ->
            val pgNo = idx + 1
            val fnMap = pgEl.select("div.fn > div").associate { fn ->
                val qTxt = fn.selectFirst("em")
                    ?.text()
                    ?.trim { it.code == 34 || it.code == 39 || it.code == 40 || it.code == 41 }
                    .orEmpty()
                val nTxt = fn.ownText().trim()
                qTxt to nTxt
            }
            pgEl.select("mark").forEach { mk ->
                val sel = mk.text().trim()
                val st = mk.attr("style")
                val m = Regex("rgba\\x28(\\d+),(\\d+),(\\d+)").find(st)
                val argb =
                    if (m != null) (0xFF000000L or (m.groupValues[1].toLong() shl 16) or (m.groupValues[2].toLong() shl 8) or m.groupValues[3].toLong()) else 0xFFFFEB3BL
                val note = fnMap[sel].orEmpty()
                if (sel.length >= 2) {
                    db.annotationDao().insert(
                        AnnotationEntity(
                            bookUri = book.uri,
                            page = pgNo,
                            selectedText = sel,
                            note = note,
                            colorArgb = argb
                        )
                    )
                }
            }
        }
    }
}
