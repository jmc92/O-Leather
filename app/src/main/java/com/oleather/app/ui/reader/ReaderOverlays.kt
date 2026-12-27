package com.oleather.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.data.AppDatabase
import com.oleather.app.ui.components.MarkerColorPickerDialog
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.LocalUiScale
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BoxScope.ReaderOverlays(
    bookUri: String,
    page: Int,
    total: Int,
    onPage: (Int) -> Unit,
    db: AppDatabase,
    annotations: List<AnnotationEntity>,
    pageZoom: Float,
    panY: Float,
    selRect: Rect?,
    selCopy: (() -> Unit)?,
    allSelected: Boolean,
    onAllSelected: (Boolean) -> Unit,
    ttsPlaying: Boolean = false,
    onJumpTts: (String) -> Unit = {},
    pageText: String,
    onHideToolbar: () -> Unit,
    showJump: Boolean,
    onDismissJump: () -> Unit,
    bigUi: Boolean = false
) {
    val scope = rememberCoroutineScope()
    val clipMgr = LocalClipboardManager.current
    var markerColor by remember { mutableLongStateOf(0xFFFFEB3BL) }
    var hlDraftQuote by remember { mutableStateOf<String?>(null) }
    var noteDraftQuote by remember { mutableStateOf<String?>(null) }
    var dictWord by remember { mutableStateOf<String?>(null) }
    var dictBody by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    LaunchedEffect(dictWord) {
        val w = dictWord ?: return@LaunchedEffect
        dictBody = null
        dictBody = withContext(Dispatchers.IO) {
            com.oleather.app.engine.OfflineDictionary.lookup(ctx, w)
        }
    }
    fun expandForTts(rawQ: String, yFrac: Float): String {
        val w = rawQ.trim()
        val hint = com.oleather.app.engine.TtsPlaybackService.lastTouchedSentence
        if (w.isNotEmpty() && w.length < 24 && hint.contains(w, ignoreCase = true)) {
            com.oleather.app.engine.TtsPlaybackService.lastTouchedSentence = ""
            return hint
        }
        if (w.length >= 18 || pageText.isEmpty()) return w
        val allHits = mutableListOf<Int>()
        var idx = 0
        while (idx < pageText.length) {
            val f = pageText.indexOf(w, idx, ignoreCase = true)
            if (f < 0) break
            allHits.add(f)
            idx = f + w.length.coerceAtLeast(1)
        }
        if (allHits.isEmpty()) return w
        val wordHits =
            allHits.filter { f -> (f == 0 || !pageText[f - 1].isLetterOrDigit()) && (f + w.length >= pageText.length || !pageText[f + w.length].isLetterOrDigit()) }
        val hits = wordHits.ifEmpty { allHits }
        val targetPos = (pageText.length * yFrac.coerceIn(0f, 1f)).toInt()
        val best = hits.minByOrNull { kotlin.math.abs(it - targetPos) } ?: hits.first()
        var s0 = (best - 28).coerceAtLeast(0)
        for (i in best - 1 downTo s0) {
            val c = pageText[i]
            if (c == '.' || c == '!' || c == '?' || c == '\n') {
                s0 = i + 1
                break
            }
        }
        var e0 = (best + w.length + 36).coerceAtMost(pageText.length)
        for (i in (best + w.length) until e0) {
            val c = pageText[i]
            if (c == '.' || c == '!' || c == '?' || c == '\n') {
                e0 = i + 1
                break
            }
        }
        return pageText.substring(s0, e0).trim()
    }

    fun grabSel(onReady: (String) -> Unit) {
        if (allSelected && pageText.isNotEmpty()) {
            onHideToolbar()
            onReady(pageText)
            return
        }
        val cm =
            ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val prev = runCatching { cm?.primaryClip }.getOrNull()
        selCopy?.invoke()
        val q = runCatching {
            cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
        }.getOrNull().orEmpty()
        if (android.os.Build.VERSION.SDK_INT < 33 && prev != null && prev.itemCount > 0 && prev.getItemAt(
                0
            )?.text?.toString() != q
        ) {
            if (cm != null) {
                runCatching {
                    android.content.ClipboardManager::class.java.getMethod(
                        "setPrimaryClip", android.content.ClipData::class.java
                    ).invoke(cm, prev)
                }
            }
        }
        onHideToolbar()
        if (q.isNotEmpty()) {
            onReady(q)
        }
    }
    if (ttsPlaying) {
        selRect?.let { r ->
            val yPx = with(LocalDensity.current) {
                val sh = LocalConfiguration.current.screenHeightDp.dp.toPx()
                val halfH = sh * 0.5f
                val visBot = (r.bottom - halfH) * pageZoom + halfH + panY
                (visBot + 10.dp.toPx()).coerceIn(
                    48.dp.toPx(), (sh - 110.dp.toPx()).coerceAtLeast(48.dp.toPx())
                ).toInt()
            }
            val xPx = with(LocalDensity.current) {
                val sw = LocalConfiguration.current.screenWidthDp.dp.toPx()
                val halfW = sw * 0.5f
                ((r.center.x - halfW) * pageZoom).coerceIn(
                    (-halfW + 90.dp.toPx()).coerceAtMost(0f),
                    (halfW - 90.dp.toPx()).coerceAtLeast(0f)
                ).toInt()
            }
            CompositionLocalProvider(LocalUiScale provides if (bigUi) 1.2f else 1f) {
                Box(Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(xPx, yPx) }) {
                    val yFrac = with(LocalDensity.current) {
                        val sh =
                            LocalConfiguration.current.screenHeightDp.dp.toPx().coerceAtLeast(1f)
                        val topM = 56.dp.toPx()
                        val botM = 84.dp.toPx()
                        val visY = (r.center.y - sh * 0.5f) * pageZoom + sh * 0.5f + panY
                        ((visY - topM) / (sh - topM - botM).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                    StitchedPill(
                        "Read From Here", true, { grabSel { onJumpTts(expandForTts(it, yFrac)) } })
                }
            }
        }
    } else (selRect ?: if (allSelected) Rect(0f, 180f, 300f, 240f) else null)?.let { r ->
        val sw = LocalConfiguration.current.screenWidthDp
        val twoRow = (bigUi && sw < 480) || sw < 440
        val topY = with(LocalDensity.current) {
            val sh = LocalConfiguration.current.screenHeightDp.dp.toPx()
            val halfH = sh * 0.5f
            val visTop = (r.top - halfH) * pageZoom + halfH + panY
            val visBot = (r.bottom - halfH) * pageZoom + halfH + panY
            val barH = (if (twoRow) 96.dp else if (bigUi) 56.dp else 46.dp).toPx()
            val above = visTop - barH - 8.dp.toPx()
            (if (above >= 44.dp.toPx()) above else (visBot + 10.dp.toPx())).coerceIn(
                44.dp.toPx(), (sh - barH - 64.dp.toPx()).coerceAtLeast(44.dp.toPx())
            ).toInt()
        }
        val icBox = if (bigUi) 38.dp else 32.dp
        val icSz = if (bigUi) 21.dp else 17.dp
        val dictBtn: @Composable () -> Unit = {
            Box(
                Modifier
                    .size(icBox)
                    .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                    .clickable {
                        grabSel {
                            it.trim().takeIf { w -> w.isNotEmpty() }?.let { w -> dictWord = w }
                        }
                    }, contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.MenuBook,
                    "Dictionary",
                    tint = LeatherColors.GoldTan,
                    modifier = Modifier.size(icSz)
                )
            }
        }
        val copyBtn: @Composable (Modifier) -> Unit = { m ->
            StitchedPill("Copy", false, {
                if (allSelected && pageText.isNotEmpty()) clipMgr.setText(AnnotatedString(pageText)) else selCopy?.invoke()
                onHideToolbar()
            }, m)
        }
        val allBtn: @Composable (Modifier) -> Unit =
            { m -> StitchedPill("All", allSelected, { onAllSelected(!allSelected) }, m) }
        val hlBtn: @Composable (Modifier) -> Unit = { m ->
            StitchedPill(
                "Highlight", false, { grabSel { if (it.length >= 2) hlDraftQuote = it } }, m
            )
        }
        val noteBtn: @Composable (Modifier) -> Unit = { m ->
            StitchedPill(
                "+Note", false, { grabSel { if (it.length >= 2) noteDraftQuote = it } }, m
            )
        }
        val yFrac = with(LocalDensity.current) {
            val sh = LocalConfiguration.current.screenHeightDp.dp.toPx().coerceAtLeast(1f)
            val topM = 56.dp.toPx()
            val botM = 84.dp.toPx()
            val visY = (r.center.y - sh * 0.5f) * pageZoom + sh * 0.5f + panY
            ((visY - topM) / (sh - topM - botM).coerceAtLeast(1f)).coerceIn(0f, 1f)
        }
        val ttsBtn: @Composable (Modifier) -> Unit = { m ->
            StitchedPill(
                "Read Here", true, { grabSel { onJumpTts(expandForTts(it, yFrac)) } }, m
            )
        }
        val delBtn: @Composable () -> Unit = {
            Box(
                Modifier
                    .size(icBox)
                    .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                    .clickable {
                        grabSel { qTxt ->
                            if (qTxt.length >= 2) {
                                val normPage = pageText.replace(Regex("\\s+"), " ")
                                val pa = annotations.filter {
                                    it.page == page || (it.selectedText.trim().length >= 4 && normPage.contains(
                                        it.selectedText.trim().replace(Regex("\\s+"), " "), true
                                    ))
                                }
                                scope.launch(Dispatchers.IO) {
                                    val exact =
                                        pa.filter { it.selectedText.trim().equals(qTxt, true) }
                                    val targets = exact.ifEmpty {
                                        pa.filter {
                                            val h = it.selectedText.trim()
                                            h.isNotEmpty() && (qTxt.contains(
                                                h, true
                                            ) || (qTxt.length >= 12 && h.contains(qTxt, true)))
                                        }
                                    }
                                    for (ann in targets) db.annotationDao().delete(ann)
                                }
                            }
                        }
                    }, contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Delete,
                    "Erase",
                    tint = LeatherColors.GoldTan,
                    modifier = Modifier.size(icSz)
                )
            }
        }
        CompositionLocalProvider(LocalUiScale provides if (bigUi) 1.2f else 1f) {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .offset { IntOffset(0, topY) }
                    .stitchedBox(LeatherColors.LeatherDark, 12.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (twoRow) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dictBtn()
                        copyBtn(Modifier.weight(1f))
                        allBtn(Modifier.weight(1f))
                        ttsBtn(Modifier.weight(1.2f))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        hlBtn(Modifier.weight(1.2f))
                        noteBtn(Modifier.weight(1f))
                        delBtn()
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dictBtn()
                        copyBtn(Modifier.weight(1f))
                        allBtn(Modifier.weight(0.85f))
                        hlBtn(Modifier.weight(1.2f))
                        noteBtn(Modifier.weight(1f))
                        ttsBtn(Modifier.weight(1.25f))
                        delBtn()
                    }
                }
            }
        }
    }
    hlDraftQuote?.let { qt ->
        MarkerColorPickerDialog(markerColor, { c ->
            markerColor = c
            scope.launch(Dispatchers.IO) {
                db.annotationDao().insert(
                    AnnotationEntity(
                        bookUri = bookUri, page = page, selectedText = qt, note = "", colorArgb = c
                    )
                )
            }
            hlDraftQuote = null
        }, { hlDraftQuote = null })
    }
    noteDraftQuote?.let { qt ->
        var nt by remember(qt) { mutableStateOf("") }
        Dialog(onDismissRequest = { noteDraftQuote = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Add Note",
                    color = Color.White,
                    fontSize = if (bigUi) 22.sp else 18.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    qt,
                    color = LeatherColors.GoldTan,
                    fontSize = if (bigUi) 16.5.sp else 14.5.sp,
                    lineHeight = 20.sp,
                    maxLines = 3
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(10.dp)
                ) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = nt,
                        onValueChange = { nt = it },
                        textStyle = androidx.compose.ui.text.TextStyle(
                            color = Color.White,
                            fontSize = if (bigUi) 20.sp else 16.5.sp,
                            lineHeight = 23.sp
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                        decorationBox = { inner ->
                            if (nt.isEmpty()) Text(
                                "Write your note...",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = if (bigUi) 18.5.sp else 15.5.sp
                            )
                            inner()
                        })
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { noteDraftQuote = null })
                    StitchedPill("Save", true, {
                        if (nt.isNotBlank()) scope.launch(Dispatchers.IO) {
                            db.annotationDao().insert(
                                AnnotationEntity(
                                    bookUri = bookUri,
                                    page = page,
                                    selectedText = qt,
                                    note = nt.trim(),
                                    colorArgb = markerColor
                                )
                            )
                        }
                        noteDraftQuote = null
                    })
                }
            }
        }
    }
    dictWord?.let { w ->
        Dialog(onDismissRequest = { dictWord = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuBook,
                        null,
                        tint = LeatherColors.GoldTan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        w.trim().split(Regex("\\s+")).firstOrNull().orEmpty(),
                        color = LeatherColors.GoldTan,
                        fontSize = 19.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp, max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (dictBody == null) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = LeatherColors.GoldTan,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text("Looking up definition...", color = Color.White, fontSize = 13.sp)
                    } else Text(
                        dictBody!!,
                        color = Color.White,
                        fontSize = (if (bigUi) 18f else 15f).sp,
                        lineHeight = 22.sp
                    )
                }
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End
                ) { StitchedPill("Close", false, { dictWord = null }, Modifier.height(32.dp)) }
            }
        }
    }
    if (showJump) {
        var inp by remember { mutableStateOf(page.toString()) }
        fun step(d: Int) {
            val cur = inp.toIntOrNull() ?: page
            inp = (cur + d).coerceIn(1, total).toString()
        }
        Dialog(onDismissRequest = onDismissJump) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Jump to Page (1 - $total)",
                    color = Color.White,
                    fontSize = (if (bigUi) 20f else 17f).sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = inp,
                        onValueChange = { inp = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            color = Color.White,
                            fontSize = (if (bigUi) 19f else 16f).sp,
                            fontWeight = FontWeight.Bold
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StitchedPill(
                        "<<<", false, { step(-20) }, Modifier
                            .weight(1f)
                            .height(34.dp))
                    StitchedPill(
                        "<<", false, { step(-5) }, Modifier
                            .weight(1f)
                            .height(34.dp))
                    StitchedPill(
                        ">>", false, { step(5) }, Modifier
                            .weight(1f)
                            .height(34.dp))
                    StitchedPill(
                        ">>>", false, { step(20) }, Modifier
                            .weight(1f)
                            .height(34.dp))
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, onDismissJump)
                    StitchedPill("Go", true, {
                        inp.toIntOrNull()?.let { onPage(it.coerceIn(1, total)) }
                        onDismissJump()
                    })
                }
            }
        }
    }
}