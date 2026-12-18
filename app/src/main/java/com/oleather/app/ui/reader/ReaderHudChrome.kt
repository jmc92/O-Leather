package com.oleather.app.ui.reader

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.oleather.app.data.*
import com.oleather.app.engine.*
import com.oleather.app.ui.components.*
import com.oleather.app.ui.theme.*
import kotlinx.coroutines.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.ReaderHudChrome(book: BookEntity, db: AppDatabase, prefs: ReaderPrefs, onPrefs: (ReaderPrefs) -> Unit, page: Int, total: Int, onPage: (Int) -> Unit, uiAlpha: Float, titleAlpha: Float, uiHidden: Boolean, onUiHidden: (Boolean) -> Unit, onUiTick: () -> Unit, onAnchorY: (Float) -> Unit, fanOpen: Boolean, onFanOpen: (Boolean) -> Unit, bmOpen: Boolean, onBmOpen: (Boolean) -> Unit, searchOpen: Boolean, onSearchOpen: (Boolean) -> Unit, searchQ: String, onSearchQ: (String) -> Unit, gearOpen: Boolean, onGearOpen: (Boolean) -> Unit, showJump: Boolean, onShowJump: (Boolean) -> Unit, zoomOn: Boolean, onZoomOn: (Boolean) -> Unit, onResetZoom: () -> Unit, bookmarks: List<BookmarkEntity>, chapters: List<TocItem>, annotations: List<AnnotationEntity>, ttsPlaying: Boolean, toggleTts: () -> Unit, ttsVoices: List<String>, ttsEngines: List<Pair<String, String>>, ttsEnginePkg: String, onTtsEnginePkg: (String) -> Unit, listState: LazyListState, scrollState: ScrollState, onExitBook: () -> Unit, activePages: List<ReflowPage>? = null, onJumpHit: (Float) -> Unit = {}) {
    val lh = prefs.leftHandUi;
    val ctx = androidx.compose.ui.platform.LocalContext.current;
    val scope = rememberCoroutineScope();
    val livePrefs by rememberUpdatedState(prefs);
    var searchBusy by remember { mutableStateOf(false) };
    var searchHits by remember { mutableStateOf<List<SearchHit>>(emptyList()) };
    var searchHitIdx by remember { mutableIntStateOf(-1) }
    if (bmOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); onAnchorY((down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)); if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
            onUiTick(); return@awaitEachGesture
        };
            val holdMs = (viewConfiguration.longPressTimeoutMillis * 0.75f).toLong();
            val twoInchesPx = minOf(320.dp.toPx(), size.height * 0.35f);
            val t0 = SystemClock.uptimeMillis(); while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial);
            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break; if (!ch.pressed) break;
            val dist = (ch.position - down.position).getDistance();
            val dyAbs = kotlin.math.abs(ch.position.y - down.position.y); if (dyAbs >= twoInchesPx) {
                onBmOpen(false); break
            }; if (dist <= 18f && SystemClock.uptimeMillis() - t0 >= holdMs) {
                ev.changes.forEach { it.consume() }; onBmOpen(false); break
            }
        }
        }
    }); if (uiAlpha > 0.01f) {
        if (prefs.titleBanner && titleAlpha > 0.01f) {
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = LeatherColors.sysTopDp + 4.dp, start = 10.dp, end = 10.dp).height(if (prefs.bigUi) 42.dp else 34.dp).graphicsLayer(alpha = titleAlpha).stitchedBox(LeatherColors.LeatherDark, 8.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onExitBook, modifier = Modifier.size(if (prefs.bigUi) 32.dp else 26.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White, modifier = Modifier.size(if (prefs.bigUi) 20.dp else 16.dp)) }; Spacer(Modifier.width(6.dp)); Text(book.title, color = Color.White, fontSize = if (prefs.bigUi) 15.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(6.dp)); IconButton(onClick = {
                val nxt = !searchOpen; onSearchOpen(nxt); if (nxt) {
                onFanOpen(false); onBmOpen(false)
            }
            }, modifier = Modifier.size(if (prefs.bigUi) 32.dp else 26.dp)) { Icon(Icons.Default.Search, null, tint = Color.White, modifier = Modifier.size(if (prefs.bigUi) 20.dp else 16.dp)) }
            }
        }
        LeatherEdgeScrollbar(page - 1, total, { idx ->
            onUiTick();
            val tp = idx + 1; onPage(tp); if (prefs.mode == ReaderMode.SCROLL) scope.launch { listState.scrollToItem(idx.coerceIn(0, (total - 1).coerceAtLeast(0))) }
        }, Modifier.align(if (lh) Alignment.CenterEnd else Alignment.CenterStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = 92.dp, bottom = if (prefs.bigUi) 108.dp else 88.dp).graphicsLayer(alpha = uiAlpha), prefs.bigUi, lh)
        val bH = if (prefs.bigUi) 40.dp else 34.dp;
        val bIc = if (prefs.bigUi) 19.dp else 16.dp; Row(Modifier.align(if (lh) Alignment.BottomEnd else Alignment.BottomStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).then(if (prefs.bigUi) Modifier.fillMaxWidth() else Modifier).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp + LeatherColors.sysBotDp).graphicsLayer(alpha = uiAlpha), horizontalArrangement = if (prefs.bigUi) Arrangement.SpaceBetween else Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            val items = listOf<@Composable () -> Unit>({ StitchedPill("Page $page / $total", false, { onShowJump(true) }, Modifier.height(bH)) }, { StitchedPill("A-", false, { onPrefs(prefs.copy(fontSize = (prefs.fontSize - 2f).coerceAtLeast(12f))) }, Modifier.height(bH)) }, { StitchedPill("A+", false, { onPrefs(prefs.copy(fontSize = (prefs.fontSize + 2f).coerceAtMost(if (prefs.font == ReaderFont.CLEAR) 38f else 36f))) }, Modifier.height(bH)) }, {
                Box(Modifier.size(bH, bH).stitchedBox(if (zoomOn) LeatherColors.LeatherActive else LeatherColors.LeatherDark, 10.dp).then(if (zoomOn) Modifier.border(1.dp, Color.Black, RoundedCornerShape(10.dp)) else Modifier).combinedClickable(onClick = {
                    val nxt = !zoomOn; onZoomOn(nxt); if (nxt) {
                    val sp = ctx.getSharedPreferences("oleather_prefs", 0); if (!sp.getBoolean("zoom_tip_shown", false)) {
                        sp.edit().putBoolean("zoom_tip_shown", true).apply(); android.widget.Toast.makeText(ctx, "Tip: Long-press Zoom to reset to 100%", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                }, onLongClick = { onResetZoom(); android.widget.Toast.makeText(ctx, "Zoom reset (100%)", android.widget.Toast.LENGTH_SHORT).show() }), contentAlignment = Alignment.Center) { Icon(Icons.Default.Search, null, tint = if (zoomOn) LeatherColors.GoldTan else Color.White, modifier = Modifier.size(bIc)) }
            }, { Box(Modifier.size(bH, bH).stitchedBox(if (bmOpen) LeatherColors.LeatherActive else LeatherColors.LeatherDark, 10.dp).then(if (bmOpen) Modifier.border(1.dp, Color.Black, RoundedCornerShape(10.dp)) else Modifier).clickable { val nxt = !bmOpen; onBmOpen(nxt); if (nxt) onFanOpen(false) }, contentAlignment = Alignment.Center) { Icon(if (bookmarks.any { it.page == page }) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, null, tint = if (bmOpen && bookmarks.any { it.page == page }) LeatherColors.GoldTan else Color.White, modifier = Modifier.size(bIc)) } }); (if (lh) items.asReversed() else items).forEach { it() }
        }
        val bmSp = remember(ctx) { ctx.getSharedPreferences("bm_anchors", 0) };
        val dispBms = remember(bmOpen, bookmarks, activePages, total) {
            val ap = activePages; if (!bmOpen || ap.isNullOrEmpty() || total <= 0) bookmarks else {
            val pTxt = ap.associate { p ->
                p.pageNumber to p.blocks.joinToString(" ") {
                    when (it) {
                        is ContentBlock.Heading -> it.label; is ContentBlock.Paragraph -> it.text; else -> ""
                    }
                }.replace("\n", " ").trim()
            }; bookmarks.map { bm ->
                val raw = bmSp.getString("${book.uri}|${bm.createdAt}", null); if (raw == null) bm else {
                val rat = raw.substringBefore("|").toFloatOrNull();
                val sn = raw.substringAfter("|", "");
                val hit = if (sn.length >= 8) pTxt.entries.firstOrNull { it.value.contains(sn, true) }?.key else null;
                val rp = (hit
                        ?: if (rat != null) kotlin.math.round(rat * total).toInt() else bm.page).coerceIn(1, total); bm.copy(page = rp)
            }
            }
        }
        };
        val dispAnns = remember(bmOpen, annotations, activePages, total) {
            val ap = activePages; if (!bmOpen || ap.isNullOrEmpty() || total <= 0) annotations else {
            val pTxt = ap.associate { p ->
                p.pageNumber to p.blocks.joinToString(" ") {
                    when (it) {
                        is ContentBlock.Heading -> it.label; is ContentBlock.Paragraph -> it.text; else -> ""
                    }
                }.replace("\n", " ").trim()
            }; annotations.map { ann ->
                val q = ann.selectedText.replace("\n", " ").trim();
                val hit = if (q.isNotEmpty()) (pTxt.entries.firstOrNull { it.value.contains(q, true) }
                        ?: if (q.length > 64) pTxt.entries.firstOrNull { it.value.contains(q.take(64), true) } else null)?.key else null; ann.copy(page = (hit
                    ?: ann.page).coerceIn(1, total))
            }
        }
        }; BookmarksTocPopover(bmOpen, page, total, dispBms, chapters, dispAnns, { onPage(it) }, { lbl ->
            scope.launch(Dispatchers.IO) {
                val ts = System.currentTimeMillis();
                val pgTx = activePages?.firstOrNull { it.pageNumber == page }?.blocks?.joinToString(" ") {
                    when (it) {
                        is ContentBlock.Heading -> it.label; is ContentBlock.Paragraph -> it.text; else -> ""
                    }
                }?.replace("\n", " ")?.trim()?.take(48).orEmpty();
                val rat = page.toFloat() / total.coerceAtLeast(1); bmSp.edit().putString("${book.uri}|$ts", "$rat|$pgTx").commit(); db.bookmarkDao().insert(BookmarkEntity(bookUri = book.uri, page = page, label = lbl, createdAt = ts))
            }
        }, { bm -> scope.launch(Dispatchers.IO) { db.bookmarkDao().update(bm) } }, { bm -> scope.launch(Dispatchers.IO) { db.bookmarkDao().delete(bm) } }, { ann -> scope.launch(Dispatchers.IO) { db.annotationDao().update(ann) } }, { ann -> scope.launch(Dispatchers.IO) { db.annotationDao().delete(ann) } }, { onBmOpen(false) }, if (prefs.bigUi) Modifier.align(if (lh) Alignment.BottomStart else Alignment.BottomEnd).padding(start = if (lh) 14.dp else 0.dp, end = if (lh) 0.dp else 14.dp, bottom = 148.dp + LeatherColors.sysBotDp) else Modifier.align(if (lh) Alignment.BottomEnd else Alignment.BottomStart).padding(start = if (lh) 0.dp else 14.dp, end = if (lh) 14.dp else 0.dp, bottom = 60.dp + LeatherColors.sysBotDp), prefs.bigUi)
        RadialQuickFan(fanOpen, {
            val nxt = !fanOpen; onFanOpen(nxt); if (nxt) {
            onBmOpen(false); onSearchOpen(false)
        }
        }, prefs.fanSlots, prefs.theme, { onPrefs(prefs.copy(theme = it)) }, prefs.font, { onPrefs(prefs.copy(font = it)) }, prefs.lineSpacing, { onPrefs(prefs.copy(lineSpacing = it)) }, { dl -> val nxtM = if (dl <= -90) 8 else (prefs.marginDp + dl).coerceIn(6, 48); onPrefs(prefs.copy(marginDp = nxtM, dynamicFill = false)) }, prefs.beforeReflow, { onPrefs(livePrefs.copy(beforeReflow = it)) }, ttsPlaying, toggleTts, prefs.contrastFix, { onPrefs(prefs.copy(contrastFix = !prefs.contrastFix)) }, prefs.orientation, { onPrefs(prefs.copy(orientation = it)) }, { onFanOpen(false); onGearOpen(true) }, prefs.bigUi, { onPrefs(prefs.copy(bigUi = it)) }, prefs.advancedReflow, { onPrefs(livePrefs.copy(advancedReflow = it)) }, Modifier.align(if (lh) Alignment.BottomStart else Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).graphicsLayer(alpha = uiAlpha), lh, showReflow = book.format.uppercase() in setOf("PDF", "DJVU"), onReflowMode = { r, a -> onPrefs(livePrefs.copy(beforeReflow = r, advancedReflow = a)) })
    }
    fun scanActivePages(pgs: List<ReflowPage>, q: String): List<SearchHit> {
        val out = mutableListOf<SearchHit>(); for (pg in pgs) {
            pg.blocks.forEachIndexed { bi, b ->
                val tx = when (b) {
                    is ContentBlock.Heading -> b.label; is ContentBlock.Paragraph -> b.text; else -> ""
                };
                var from = 0; while (from < tx.length) {
                val idx = tx.indexOf(q, from, ignoreCase = true); if (idx < 0) break;
                val snip = tx.substring((idx - 28).coerceAtLeast(0), (idx + q.length + 38).coerceAtMost(tx.length)).replace('\n', ' ').trim(); out.add(SearchHit(pg.pageNumber, (bi.toFloat() / pg.blocks.size.coerceAtLeast(1)), snip)); if (out.size >= 250) return out; from = idx + q.length
            }
            }
        }; return out
    };
    val isFixedSearch = book.format.uppercase() in setOf("PDF", "DJVU", "CBZ", "CB7", "CBR"); fun runBookSearch() {
        val q = searchQ.trim(); if (q.isEmpty()) return;
        val ap = activePages; if (!isFixedSearch) {
            searchBusy = true; if (ap != null && ap.isNotEmpty()) {
                scope.launch { val res = withContext(Dispatchers.Default) { scanActivePages(ap, q) }; searchHits = res; searchHitIdx = -1; searchBusy = false }
            }; return
        }; searchBusy = true; scope.launch { val res = withContext(Dispatchers.IO) { MultiFormatEngine.searchAllOccurrences(ctx, book, q) }; searchHits = res; searchHitIdx = -1; searchBusy = false }
    }; LaunchedEffect(activePages) {
        val q = searchQ.trim();
        val ap = activePages; if (q.isNotEmpty() && ap != null && ap.isNotEmpty() && !isFixedSearch) {
        searchHits = withContext(Dispatchers.Default) { scanActivePages(ap, q) }; searchBusy = false
    }
    }; fun jumpHit(idx: Int) {
        val h = searchHits.getOrNull(idx)
                ?: return; searchHitIdx = idx; onJumpHit(h.ratio); onPage(h.page.coerceIn(1, total))
    }; BookSearchPopup(searchOpen, searchQ, onSearchQ, { runBookSearch() }, searchBusy, searchHits, searchHitIdx, {
        if (searchHits.isNotEmpty()) {
            val nxt = if (searchHitIdx >= 0) (searchHitIdx + 1) % searchHits.size else (searchHits.indexOfFirst { it.page >= page }.takeIf { it >= 0 }
                    ?: 0); jumpHit(nxt)
        }
    }, { jumpHit(it) }, { onSearchOpen(false) }, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = LeatherColors.sysTopDp + (if (prefs.bigUi) 52.dp else 44.dp)), prefs.bigUi);
    GearDropdownSheet(gearOpen, { onGearOpen(false) }, livePrefs, { nxt -> onPrefs(nxt); if (!nxt.autoHideUi) onUiHidden(false) else if (nxt.autoHideUi != prefs.autoHideUi) onUiTick() }, ttsPlaying, toggleTts, ttsVoices, ttsEngines, ttsEnginePkg, { pkg -> onTtsEnginePkg(pkg); onPrefs(livePrefs.copy(ttsVoiceName = "")) }, { onPrefs(PrefsStore.loadBook(ctx, book.uri)) }, showReflow = book.format.uppercase() in setOf("PDF", "DJVU"))
    var musicianRolling by remember(prefs.musicianMode) { mutableStateOf(false) }
    val curPgState by rememberUpdatedState(page)
    val curTotState by rememberUpdatedState(total)
    val mDens = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(prefs.musicianMode, musicianRolling, prefs.musicianSpeed, prefs.mode) {
        var fitAcc = 0f;
        var endTicks = 0;
        var didScrollPg = false;
        val minOverflow = with(mDens) { 110.dp.roundToPx() }; while (prefs.musicianMode && musicianRolling) {
        delay(16L);
        val step = prefs.musicianSpeed * 0.75f; if (prefs.mode == ReaderMode.SCROLL) {
            listState.dispatchRawDelta(step); if (!listState.canScrollForward) {
                endTicks++; if (endTicks >= 60) musicianRolling = false
            } else endTicks = 0
        } else if (scrollState.maxValue > minOverflow && scrollState.canScrollForward) {
            scrollState.dispatchRawDelta(step); didScrollPg = true; fitAcc = 0f
        } else {
            fitAcc += step;
            val turnThresh = if (didScrollPg) 45f else 240f; if (fitAcc >= turnThresh) {
                fitAcc = 0f; didScrollPg = false; if (curPgState < curTotState) {
                    val targetPg = curPgState + 1; onPage(targetPg);
                    var waitMs = 0; while (waitMs < 240 && (curPgState != targetPg || scrollState.value > 0)) {
                        delay(20L); waitMs += 20
                    }
                } else musicianRolling = false
            }
        }
    }
    }
    if (prefs.musicianMode && !searchOpen && !gearOpen) {
        Row(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = LeatherColors.sysTopDp + (if (prefs.titleBanner && titleAlpha > 0.01f) (if (prefs.bigUi) 52.dp else 44.dp) else 8.dp)).stitchedBox(LeatherColors.LeatherDark, 12.dp).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { StitchedPill(if (musicianRolling) "Pause" else "Auto-Scroll", musicianRolling, { musicianRolling = !musicianRolling }); StitchedPill("-", false, { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed - 1).coerceIn(1, 10))) }); Text("Spd ${prefs.musicianSpeed}", color = LeatherColors.GoldTan, fontSize = 12.sp, fontWeight = FontWeight.Bold); StitchedPill("+", false, { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed + 1).coerceIn(1, 10))) }) }
    }
}
