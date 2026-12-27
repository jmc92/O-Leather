package com.oleather.app.ui.reader

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.data.BookEntity
import com.oleather.app.engine.AdvancedPdfReflowEngine
import com.oleather.app.engine.LoadedBook
import com.oleather.app.engine.MultiFormatEngine
import com.oleather.app.engine.PdfReflowEngine
import com.oleather.app.engine.ReflowPage
import com.oleather.app.ui.components.PageCurlOverlay
import com.oleather.app.ui.theme.ReaderMode
import com.oleather.app.ui.theme.ReaderTheme
import com.oleather.app.ui.theme.papyrusTileBg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReaderViewportContent(
    book: BookEntity,
    prefs: ReaderPrefs,
    listState: LazyListState,
    scrollState: ScrollState,
    total: Int,
    activeBook: LoadedBook?,
    curPage: ReflowPage?,
    underPage: ReflowPage?,
    fullW: Boolean,
    zoomed: Boolean,
    pageZoom: Float,
    panX: Float,
    panY: Float,
    dragX: Float,
    smoothAnchorY: Float,
    uiHidden: Boolean,
    fanOpen: Boolean,
    gearOpen: Boolean,
    onFanOpen: (Boolean) -> Unit,
    onAnchorY: (Float) -> Unit,
    onUiTick: () -> Unit,
    topPad: Dp,
    hdW: Int,
    textInk: Color,
    bg: Color,
    sharpFilter: ColorFilter,
    annotations: List<AnnotationEntity>,
    searchOpen: Boolean,
    searchQ: String,
    allSelected: Boolean,
    activeSentence: String,
    selClearTick: Int,
    customToolbar: androidx.compose.ui.platform.TextToolbar,
    chapRange: IntRange? = null,
    onPage: (Int) -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val allowGridLinks =
        remember(book.format) { book.format.uppercase() in setOf("SQLITE3", "SQLITE", "DB") }
    val noBringScroll = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float, containerSize: Float, size: Float
            ): Float = 0f
        }
    }
    @Suppress("DEPRECATION") androidx.compose.runtime.CompositionLocalProvider(
        LocalBringIntoViewSpec provides noBringScroll,
        androidx.compose.foundation.LocalOverscrollConfiguration provides null
    ) {
        if (prefs.mode == ReaderMode.SCROLL) {
            val pageByNum =
                remember(activeBook) { activeBook?.pages?.associateBy { it.pageNumber }.orEmpty() }
            LazyColumn(
                state = listState,
                userScrollEnabled = !zoomed && !gearOpen,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(fanOpen) {
                        if (fanOpen) awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false, pass = PointerEventPass.Initial
                            )
                            onAnchorY(
                                (down.position.y / size.height.coerceAtLeast(1)).coerceIn(
                                    0f, 1f
                                )
                            )
                            if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                                onUiTick()
                                return@awaitEachGesture
                            }
                            val t0 = SystemClock.uptimeMillis()
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                if (SystemClock.uptimeMillis() - t0 > 50L || (ch.position - down.position).getDistance() > 12f) {
                                    onFanOpen(false)
                                    break
                                }
                            }
                        }
                    }
                    .graphicsLayer(
                        scaleX = pageZoom,
                        scaleY = pageZoom,
                        translationX = panX,
                        translationY = panY
                    ),
                contentPadding = PaddingValues(
                    top = topPad, bottom = if (book.format.uppercase() in setOf(
                            "SQLITE3", "SQLITE", "DB"
                        )
                    ) com.oleather.app.ui.theme.LeatherColors.sysBotDp + (if (prefs.bigUi) 136.dp else 96.dp) else 92.dp
                )) {
                val startPg = chapRange?.first ?: 1
                val itemCnt =
                    if (chapRange != null) (chapRange.last - chapRange.first + 1).coerceAtLeast(1) else total
                items(itemCnt, key = { "${startPg}_$it" }) { idx ->
                    val pgNum = startPg + idx
                    val prePg = if (book.format.uppercase() in setOf(
                            "SQLITE3", "SQLITE", "DB"
                        )
                    ) curPage else pageByNum[pgNum]
                    var itemPg by remember(
                        book.uri, pgNum, prefs.beforeReflow, prefs.advancedReflow, prePg != null
                    ) {
                        mutableStateOf<ReflowPage?>(
                            prePg ?: if (book.format == "PDF") {
                                if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(
                                    book.uri.toUri(), pgNum
                                ) else PdfReflowEngine.peekCached(
                                    book.uri.toUri(), pgNum, prefs.beforeReflow
                                )
                            } else null
                        )
                    }
                    LaunchedEffect(
                        book.uri, pgNum, prefs.beforeReflow, prefs.advancedReflow, hdW, prePg
                    ) {
                        if (prePg != null) {
                            itemPg = prePg
                        } else if (itemPg == null || (book.format == "PDF" && prefs.beforeReflow && hdW > 1200)) {
                            val u = book.uri.toUri()
                            itemPg = withContext(Dispatchers.IO) {
                                if (prefs.beforeReflow && book.format == "PDF") PdfReflowEngine.renderNativeWindow(
                                    ctx, u, pgNum, hdW
                                ).pages.firstOrNull() else if (prefs.advancedReflow && book.format == "PDF") AdvancedPdfReflowEngine.loadWindow(
                                    ctx, u, pgNum
                                ).pages.firstOrNull() else MultiFormatEngine.load(
                                    ctx, book, pgNum
                                ).pages.firstOrNull { it.pageNumber == pgNum }
                            }
                        }
                        if (book.format.equals(
                                "ZIP", true
                            ) && com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(
                                ctx, book.uri.toUri()
                            )
                        ) {
                            withContext(Dispatchers.IO) {
                                val u = book.uri.toUri()
                                val maxP = chapRange?.last ?: total
                                for (off in 1..2) {
                                    val np = pgNum + off
                                    if (np <= maxP) com.oleather.app.engine.NestedComicZipEngine.prefetchPage(
                                        ctx, u, np
                                    )
                                }
                            }
                        }
                        if (book.format == "PDF" && !prefs.beforeReflow) {
                            withContext(Dispatchers.IO) {
                                val u = book.uri.toUri()
                                for (off in 1..2) {
                                    val np = pgNum + off
                                    if (np <= total) {
                                        if (prefs.advancedReflow) AdvancedPdfReflowEngine.prefetch(
                                            ctx, u, np
                                        ) else PdfReflowEngine.prefetch(ctx, u, np)
                                    }
                                }
                            }
                        }
                    }
                    val fw = (book.format in setOf(
                        "PDF", "DJVU"
                    ) && prefs.beforeReflow) || itemPg?.isScannedFallback == true
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(if (itemPg == null) Modifier.defaultMinSize(minHeight = 420.dp) else Modifier)
                            .padding(
                                start = ((if (prefs.dynamicFill) (if (fw) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) -prefs.centerOffsetDp else prefs.centerOffsetDp)).coerceAtLeast(
                                    4
                                ).dp,
                                end = ((if (prefs.dynamicFill) (if (fw) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) prefs.centerOffsetDp + 4 else -prefs.centerOffsetDp)).coerceAtLeast(
                                    4
                                ).dp,
                                top = if (fw) 0.dp else 8.dp
                            )
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalTextToolbar provides customToolbar) {
                            androidx.compose.runtime.key(
                                selClearTick
                            ) {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    PageBlocksView(
                                        itemPg?.blocks,
                                        fw,
                                        prefs,
                                        textInk,
                                        bg,
                                        sharpFilter,
                                        annotations,
                                        if (searchOpen) searchQ else "",
                                        allSelected,
                                        activeSentence,
                                        allowGridLinks = allowGridLinks
                                    ) { onPage(it) }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (underPage != null && prefs.theme != ReaderTheme.CLEAR) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            alpha = if (kotlin.math.abs(dragX) >= 4f) 1f else 0f,
                            scaleX = pageZoom,
                            scaleY = pageZoom
                        )
                        .background(if (bg.alpha < 0.5f) Color(0xFFF5F5F5) else bg)
                        .papyrusTileBg(prefs.theme == ReaderTheme.ANTIQUE)
                        .padding(
                            start = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) -prefs.centerOffsetDp else prefs.centerOffsetDp)).coerceAtLeast(
                                4
                            ).dp,
                            end = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) prefs.centerOffsetDp + 4 else -prefs.centerOffsetDp)).coerceAtLeast(
                                4
                            ).dp,
                            top = topPad + (if (fullW) 0.dp else 12.dp)
                        )
                ) {
                    PageBlocksView(
                        underPage.blocks,
                        fullW,
                        prefs,
                        textInk,
                        bg,
                        sharpFilter,
                        annotations,
                        if (searchOpen) searchQ else "",
                        allSelected,
                        activeSentence,
                        allowGridLinks = allowGridLinks
                    ) { onPage(it) }
                }
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .pointerInput(fanOpen) {
                        if (fanOpen) awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false, pass = PointerEventPass.Initial
                            )
                            onAnchorY(
                                (down.position.y / size.height.coerceAtLeast(1)).coerceIn(
                                    0f, 1f
                                )
                            )
                            if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                                onUiTick()
                                return@awaitEachGesture
                            }
                            val t0 = SystemClock.uptimeMillis()
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                if (SystemClock.uptimeMillis() - t0 > 50L || (ch.position - down.position).getDistance() > 12f) {
                                    onFanOpen(false)
                                    break
                                }
                            }
                        }
                    }
                    .graphicsLayer(
                        scaleX = pageZoom,
                        scaleY = pageZoom,
                        translationX = panX + (if (zoomed) dragX else 0f),
                        translationY = panY
                    )
                    .drawWithContent {
                        val w = size.width
                        val h = size.height
                        if (zoomed || kotlin.math.abs(dragX) < 4f) drawContent() else if (prefs.theme == ReaderTheme.CLEAR) {
                            val w2 = size.width
                            val p2 = (kotlin.math.abs(dragX) / (w2 * 0.85f)).coerceIn(0f, 1f)
                            val fx2 = if (dragX < 0f) w2 * (1f - p2) else w2 * p2
                            clipRect(
                                if (dragX < 0f) 0f else fx2,
                                0f,
                                if (dragX < 0f) fx2 else w2,
                                size.height
                            ) { this@drawWithContent.drawContent() }
                        } else {
                            val prog = (kotlin.math.abs(dragX) / (w * 0.85f)).coerceIn(0f, 1f)
                            val toLeft = dragX < 0f
                            val foldX = if (toLeft) w * (1f - prog) else w * prog
                            val sf = when {
                                smoothAnchorY < 0.45f -> -((0.45f - smoothAnchorY) / 0.45f).coerceIn(
                                    0f, 1f
                                )

                                smoothAnchorY > 0.55f -> ((smoothAnchorY - 0.55f) / 0.45f).coerceIn(
                                    0f, 1f
                                )

                                else -> 0f
                            }
                            val hs = w * 0.14f * kotlin.math.sin(prog * Math.PI).toFloat() * sf
                            val topX = (foldX + if (toLeft) hs else -hs).coerceIn(0f, w)
                            val botX = (foldX + if (toLeft) -hs else hs).coerceIn(0f, w)
                            val cp = androidx.compose.ui.graphics.Path().apply {
                                if (toLeft) {
                                    moveTo(0f, 0f)
                                    lineTo(topX, 0f)
                                    lineTo(botX, h)
                                    lineTo(0f, h)
                                } else {
                                    moveTo(topX, 0f)
                                    lineTo(w, 0f)
                                    lineTo(w, h)
                                    lineTo(botX, h)
                                }
                                close()
                            }
                            clipPath(cp) { this@drawWithContent.drawContent() }
                        }
                    }
                    .background(bg)
                    .papyrusTileBg(prefs.theme == ReaderTheme.ANTIQUE)
                    .verticalScroll(
                        scrollState, enabled = !zoomed && !gearOpen && kotlin.math.abs(dragX) < 4f
                    )) {
                val pageBody: @Composable () -> Unit = {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) -prefs.centerOffsetDp else prefs.centerOffsetDp)).coerceAtLeast(
                                    4
                                ).dp,
                                end = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) prefs.centerOffsetDp + 4 else -prefs.centerOffsetDp)).coerceAtLeast(
                                    4
                                ).dp,
                                top = topPad + (if (fullW) 0.dp else 12.dp)
                            )
                    ) {
                        val isSqlBk = book.format.uppercase() in setOf("SQLITE3", "SQLITE", "DB")
                        val sqlGridFooter =
                            if (isSqlBk && prefs.mode == ReaderMode.BOOK && curPage != null && activeBook != null) {
                                fun isGL(b: com.oleather.app.engine.ContentBlock) =
                                    b is com.oleather.app.engine.ContentBlock.Paragraph && b.linkPage != null && b.text.length <= 24 && !b.text.startsWith(
                                        "\u2190"
                                    )

                                val onPg = curPage.blocks.count(::isGL)
                                val totGL = activeBook.pages.sumOf { it.blocks.count(::isGL) }
                                val beforeGL =
                                    activeBook.pages.filter { it.pageNumber < curPage.pageNumber }
                                        .sumOf { it.blocks.count(::isGL) }
                                if (onPg > 0 && totGL > onPg) "${beforeGL + 1}-${beforeGL + onPg} of $totGL displayed" else ""
                            } else ""
                        androidx.compose.runtime.key(curPage?.pageNumber ?: -1) {
                            PageBlocksView(
                                curPage?.blocks,
                                fullW,
                                prefs,
                                textInk,
                                bg,
                                sharpFilter,
                                annotations,
                                if (searchOpen) searchQ else "",
                                allSelected,
                                activeSentence,
                                gridFooter = sqlGridFooter,
                                allowGridLinks = allowGridLinks
                            ) { onPage(it) }
                        }
                        if (!fullW) Spacer(
                            Modifier.height(
                                if (book.format.uppercase() in setOf(
                                        "SQLITE3", "SQLITE", "DB"
                                    )
                                ) com.oleather.app.ui.theme.LeatherColors.sysBotDp + (if (prefs.bigUi) 136.dp else 96.dp) else 92.dp
                            )
                        )
                    }
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalTextToolbar provides customToolbar
                ) {
                    androidx.compose.runtime.key(
                        selClearTick
                    ) { androidx.compose.foundation.text.selection.SelectionContainer { pageBody() } }
                }
            }
            if (!zoomed) PageCurlOverlay(
                dragX = dragX,
                paperColor = bg,
                isNews = prefs.theme == ReaderTheme.NEWS,
                dragStartY = smoothAnchorY
            )
        }
    }

}
