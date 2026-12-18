package com.oleather.app.ui.reader

import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.oleather.app.data.*
import com.oleather.app.engine.*
import com.oleather.app.ui.components.*
import com.oleather.app.ui.theme.*
import androidx.compose.material3.Text
import kotlinx.coroutines.*

@Composable
internal fun ReaderViewportContent(book: BookEntity, prefs: ReaderPrefs, listState: LazyListState, scrollState: ScrollState, total: Int, activeBook: LoadedBook?, curPage: ReflowPage?, underPage: ReflowPage?, fullW: Boolean, zoomed: Boolean, pageZoom: Float, panX: Float, panY: Float, dragX: Float, smoothAnchorY: Float, uiHidden: Boolean, fanOpen: Boolean, gearOpen: Boolean, onFanOpen: (Boolean) -> Unit, onAnchorY: (Float) -> Unit, onUiTick: () -> Unit, topPad: Dp, hdW: Int, textInk: Color, bg: Color, sharpFilter: ColorFilter, annotations: List<AnnotationEntity>, searchOpen: Boolean, searchQ: String, allSelected: Boolean, activeSentence: String, selClearTick: Int, customToolbar: androidx.compose.ui.platform.TextToolbar, onPage: (Int) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (prefs.mode == ReaderMode.SCROLL) {
        val pageByNum = remember(activeBook) { activeBook?.pages?.associateBy { it.pageNumber }.orEmpty() }
        LazyColumn(state = listState, userScrollEnabled = !zoomed && !gearOpen, modifier = Modifier.fillMaxSize().pointerInput(fanOpen) {
            if (fanOpen) awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); onAnchorY((down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)); if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                onUiTick(); return@awaitEachGesture
            };
                val t0 = SystemClock.uptimeMillis(); while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial);
                val ch = ev.changes.firstOrNull { it.id == down.id }
                        ?: break; if (!ch.pressed) break; if (SystemClock.uptimeMillis() - t0 > 50L || (ch.position - down.position).getDistance() > 12f) {
                    onFanOpen(false); break
                }
            }
            }
        }.graphicsLayer(scaleX = pageZoom, scaleY = pageZoom, translationX = panX, translationY = panY), contentPadding = PaddingValues(top = topPad, bottom = 92.dp)) {
            items(total, key = { it }) { idx ->
                val pgNum = idx + 1;
                val prePg = pageByNum[pgNum];
                var itemPg by remember(book.uri, pgNum, prefs.beforeReflow, prefs.advancedReflow, hdW, prePg != null) {
                    mutableStateOf<ReflowPage?>(prePg ?: if (book.format == "PDF") {
                        if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(Uri.parse(book.uri), pgNum) else PdfReflowEngine.peekCached(Uri.parse(book.uri), pgNum, prefs.beforeReflow)
                    } else null)
                }; LaunchedEffect(book.uri, pgNum, prefs.beforeReflow, prefs.advancedReflow, hdW, prePg) {
                if (prePg != null) {
                    itemPg = prePg
                } else if (itemPg == null) {
                    val u = Uri.parse(book.uri); itemPg = withContext(Dispatchers.IO) { if (prefs.beforeReflow && book.format == "PDF") PdfReflowEngine.renderNativeWindow(ctx, u, pgNum, hdW).pages.firstOrNull() else if (prefs.advancedReflow && book.format == "PDF") AdvancedPdfReflowEngine.loadWindow(ctx, u, pgNum).pages.firstOrNull() else MultiFormatEngine.load(ctx, book, pgNum).pages.firstOrNull { it.pageNumber == pgNum } }
                }; if (book.format == "PDF" && !prefs.beforeReflow) {
                withContext(Dispatchers.IO) {
                    val u = Uri.parse(book.uri); for (off in 1..2) {
                    val np = pgNum + off; if (np <= total) {
                        if (prefs.advancedReflow) AdvancedPdfReflowEngine.prefetch(ctx, u, np) else PdfReflowEngine.prefetch(ctx, u, np)
                    }
                }
                }
            }
            };
                val fw = (book.format in setOf("PDF", "DJVU") && prefs.beforeReflow) || itemPg?.isScannedFallback == true; Column(Modifier.fillMaxWidth().then(if (itemPg == null) Modifier.defaultMinSize(minHeight = 420.dp) else Modifier).padding(start = ((if (prefs.dynamicFill) (if (fw) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) -prefs.centerOffsetDp else prefs.centerOffsetDp)).coerceAtLeast(4).dp, end = ((if (prefs.dynamicFill) (if (fw) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) prefs.centerOffsetDp + 4 else -prefs.centerOffsetDp)).coerceAtLeast(4).dp, top = if (fw) 0.dp else 8.dp)) {
                if (zoomed) {
                    PageBlocksView(itemPg?.blocks, fw, prefs, textInk, bg, sharpFilter, annotations, if (searchOpen) searchQ else "", allSelected, activeSentence) { onPage(it) }
                } else androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalTextToolbar provides customToolbar) { androidx.compose.runtime.key(selClearTick) { androidx.compose.foundation.text.selection.SelectionContainer { PageBlocksView(itemPg?.blocks, fw, prefs, textInk, bg, sharpFilter, annotations, if (searchOpen) searchQ else "", allSelected, activeSentence) { onPage(it) } } } }
            }
            }
        }
    } else {
        if (underPage != null && prefs.theme != ReaderTheme.CLEAR) {
            Column(Modifier.fillMaxSize().graphicsLayer(alpha = if (kotlin.math.abs(dragX) >= 4f) 1f else 0f).background(if (bg.alpha < 0.5f) Color(0xFFF5F5F5) else bg).padding(start = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) -prefs.centerOffsetDp else prefs.centerOffsetDp)).coerceAtLeast(4).dp, end = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) prefs.centerOffsetDp + 4 else -prefs.centerOffsetDp)).coerceAtLeast(4).dp, top = topPad + (if (fullW) 0.dp else 12.dp))) { PageBlocksView(underPage.blocks, fullW, prefs, textInk, bg, sharpFilter, annotations, if (searchOpen) searchQ else "", allSelected, activeSentence) { onPage(it) } }
        }
        Column(Modifier.fillMaxSize().pointerInput(fanOpen) {
            if (fanOpen) awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); onAnchorY((down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)); if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                onUiTick(); return@awaitEachGesture
            };
                val t0 = SystemClock.uptimeMillis(); while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial);
                val ch = ev.changes.firstOrNull { it.id == down.id }
                        ?: break; if (!ch.pressed) break; if (SystemClock.uptimeMillis() - t0 > 50L || (ch.position - down.position).getDistance() > 12f) {
                    onFanOpen(false); break
                }
            }
            }
        }.graphicsLayer(scaleX = pageZoom, scaleY = pageZoom, translationX = panX + (if (zoomed) dragX else 0f), translationY = panY).drawWithContent {
            val w = size.width;
            val h = size.height; if (zoomed || kotlin.math.abs(dragX) < 4f) drawContent() else if (prefs.theme == ReaderTheme.CLEAR) {
            val w2 = size.width;
            val p2 = (kotlin.math.abs(dragX) / (w2 * 0.85f)).coerceIn(0f, 1f);
            val fx2 = if (dragX < 0f) w2 * (1f - p2) else w2 * p2; clipRect(if (dragX < 0f) 0f else fx2, 0f, if (dragX < 0f) fx2 else w2, size.height) { this@drawWithContent.drawContent() }
        } else {
            val prog = (kotlin.math.abs(dragX) / (w * 0.85f)).coerceIn(0f, 1f);
            val toLeft = dragX < 0f;
            val foldX = if (toLeft) w * (1f - prog) else w * prog;
            val sf = when {
                smoothAnchorY < 0.45f -> -((0.45f - smoothAnchorY) / 0.45f).coerceIn(0f, 1f); smoothAnchorY > 0.55f -> ((smoothAnchorY - 0.55f) / 0.45f).coerceIn(0f, 1f); else -> 0f
            };
            val hs = w * 0.14f * kotlin.math.sin(prog * Math.PI).toFloat() * sf;
            val topX = (foldX + if (toLeft) hs else -hs).coerceIn(0f, w);
            val botX = (foldX + if (toLeft) -hs else hs).coerceIn(0f, w);
            val cp = androidx.compose.ui.graphics.Path().apply {
                if (toLeft) {
                    moveTo(0f, 0f); lineTo(topX, 0f); lineTo(botX, h); lineTo(0f, h)
                } else {
                    moveTo(topX, 0f); lineTo(w, 0f); lineTo(w, h); lineTo(botX, h)
                }; close()
            }; clipPath(cp) { this@drawWithContent.drawContent() }
        }
        }.background(bg).verticalScroll(scrollState, enabled = !zoomed && !gearOpen)) {
            val pageBody: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().padding(start = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) -prefs.centerOffsetDp else prefs.centerOffsetDp)).coerceAtLeast(4).dp, end = ((if (prefs.dynamicFill) (if (fullW) 0 else 18) else (prefs.marginDp + 12)) + (if (prefs.leftHandUi) prefs.centerOffsetDp + 4 else -prefs.centerOffsetDp)).coerceAtLeast(4).dp, top = topPad + (if (fullW) 0.dp else 12.dp))) {
                    PageBlocksView(curPage?.blocks, fullW, prefs, textInk, bg, sharpFilter, annotations, if (searchOpen) searchQ else "", allSelected, activeSentence) { onPage(it) }; if (!fullW) Spacer(Modifier.height(92.dp))
                }
            }; if (zoomed) pageBody() else androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalTextToolbar provides customToolbar) { androidx.compose.runtime.key(selClearTick) { androidx.compose.foundation.text.selection.SelectionContainer { pageBody() } } }
        }
        if (!zoomed) PageCurlOverlay(dragX, bg, prefs.theme == ReaderTheme.NEWS, smoothAnchorY)
    }

}
