package com.oleather.app.ui.reader

import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.oleather.app.data.*
import com.oleather.app.engine.*
import com.oleather.app.ui.components.*
import com.oleather.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(book: BookEntity, db: AppDatabase, onBack: () -> Unit) {
    val ctx = LocalContext.current;
    val scope = rememberCoroutineScope()
    var page by remember(book.uri) { mutableIntStateOf(book.currentPage.coerceAtLeast(1)) };
    var total by remember(book.uri) { mutableIntStateOf(maxOf(book.totalPages, book.currentPage, 1)) }
    var loaded by remember { mutableStateOf<LoadedBook?>(null) };
    var initRestored by remember(book.uri) { mutableStateOf(false) };
    val fmt = remember(book.format) { book.format.uppercase() };
    val saveMutex = remember(book.uri) { Mutex() };
    val saveScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) };
    val latestPage by rememberUpdatedState(page);
    val latestTotal by rememberUpdatedState(total);
    val latestRestored by rememberUpdatedState(initRestored); fun persistNow(pVal: Int, tVal: Int) {
        if (pVal >= 1) saveScope.launch(NonCancellable) { saveMutex.withLock { db.bookDao().updateProgress(book.uri, pVal, tVal.coerceAtLeast(pVal), System.currentTimeMillis()) } }
    }; fun exitBook() {
        persistNow(page, total); onBack()
    }
    LaunchedEffect(book.uri) { val sp = withContext(Dispatchers.IO) { db.bookDao().getSavedPage(book.uri) }; if (book.lastOpened == 0L || book.currentPage <= 1) page = 1 else if (sp != null && sp > 1) page = sp; initRestored = true }; LaunchedEffect(book.uri, page, total, initRestored) {
        if (initRestored && page >= 1) {
            delay(350); withContext(NonCancellable + Dispatchers.IO) { saveMutex.withLock { db.bookDao().updateProgress(book.uri, page, total.coerceAtLeast(page), System.currentTimeMillis()) } }
        }
    }; LaunchedEffect(Unit) { CustomFontStore.init(ctx) };
    var prefs by remember(book.uri) { mutableStateOf(PrefsStore.loadBook(ctx, book.uri)) }; LaunchedEffect(book.uri, prefs) { PrefsStore.saveBook(ctx, book.uri, prefs) };
    val curlAnim = remember { androidx.compose.animation.core.Animatable(0f) };
    val dragX = curlAnim.value;
    var dragAnchorY by remember { mutableFloatStateOf(0.5f) };
    val smoothAnchorY by animateFloatAsState(dragAnchorY, androidx.compose.animation.core.tween(90), label = "curlY")
    var fanOpen by remember { mutableStateOf(false) };
    var bmOpen by remember { mutableStateOf(false) };
    val bookmarks by db.bookmarkDao().observeForBook(book.uri).collectAsState(emptyList());
    val annotations by db.annotationDao().observeForBook(book.uri).collectAsState(emptyList());
    var selRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) };
    var selCopy by remember { mutableStateOf<(() -> Unit)?>(null) };
    var allSelected by remember { mutableStateOf(false) };
    val customToolbar = remember {
        object : androidx.compose.ui.platform.TextToolbar {
            override var status = androidx.compose.ui.platform.TextToolbarStatus.Hidden;
            override fun showMenu(rect: androidx.compose.ui.geometry.Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
                selRect = rect; selCopy = onCopyRequested; status = androidx.compose.ui.platform.TextToolbarStatus.Shown
            };
            override fun hide() {
                selRect = null; selCopy = null; status = androidx.compose.ui.platform.TextToolbarStatus.Hidden
            }
        }
    };
    var rawChapters by remember(book.uri) { mutableStateOf<List<TocItem>>(emptyList()) };
    var pageMap by remember(book.uri) { mutableStateOf(IntArray(0)) };
    var anchorMap by remember(book.uri) { mutableStateOf<Map<String, Int>>(emptyMap()) };
    val chapters = remember(rawChapters, pageMap, anchorMap) { ViewportPaginater.remapToc(rawChapters, pageMap, anchorMap) }
    LaunchedEffect(book.uri) {
        delay(180); rawChapters = withContext(Dispatchers.IO) { MultiFormatEngine.loadToc(ctx, book) }; if ((fmt == "HTML" || fmt == "HTM") && db.annotationDao().observeForBook(book.uri).first().isEmpty()) {
        withContext(Dispatchers.IO) {
            val rawHtml = runCatching {
                ctx.contentResolver.openInputStream(Uri.parse(book.uri))?.use { ins ->
                    val out = java.io.ByteArrayOutputStream();
                    val buf = ByteArray(16384);
                    var tot = 0L; while (true) {
                    val n = ins.read(buf); if (n < 0) break; tot += n; if (tot > 4_000_000L) return@use null; out.write(buf, 0, n)
                }; DocumentParsers.decodeText(out.toByteArray())
                }
            }.getOrNull().orEmpty(); if (rawHtml.contains("<mark ")) {
            val d = org.jsoup.Jsoup.parse(rawHtml);
            val pgs = d.select("div.page"); pgs.forEachIndexed { idx, pgEl ->
                val pgNo = idx + 1;
                val fnMap = pgEl.select("div.fn > div").associate { fn ->
                    val qTxt = fn.selectFirst("em")?.text()?.trim { it.code == 40 || it.code == 41 || it.code == 39 }.orEmpty();
                    val nTxt = fn.ownText().trim(); qTxt to nTxt
                }; pgEl.select("mark").forEach { mk ->
                val sel = mk.text().trim();
                val st = mk.attr("style");
                val m = Regex("rgba\\((\\d+),(\\d+),(\\d+)").find(st);
                val argb = if (m != null) (0xFF000000L or (m.groupValues[1].toLong() shl 16) or (m.groupValues[2].toLong() shl 8) or m.groupValues[3].toLong()) else 0xFFFFEB3BL;
                val note = fnMap[sel].orEmpty(); if (sel.length >= 2) db.annotationDao().insert(AnnotationEntity(bookUri = book.uri, page = pgNo, selectedText = sel, note = note, colorArgb = argb))
            }
            }
        }
        }
    }
    }
    var gearOpen by remember { mutableStateOf(false) };
    var selClearTick by remember { mutableIntStateOf(0) };
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current; LaunchedEffect(gearOpen) {
        if (gearOpen) {
            selClearTick++; allSelected = false; selRect = null; selCopy = null; customToolbar.hide(); focusMgr.clearFocus(true)
        }
    };
    var lastBookBack by remember { mutableLongStateOf(0L) }
    var searchOpen by remember { mutableStateOf(false) };
    var searchQ by remember(book.uri) { mutableStateOf("") };
    var pendingHitRatio by remember { mutableStateOf<Float?>(null) };
    var showJump by remember { mutableStateOf(false) };
    var ttsPlaying by remember(book.uri) { mutableStateOf(TtsPlaybackService.playing.value && TtsPlaybackService.book?.uri == book.uri) }
    androidx.activity.compose.BackHandler {
        when {
            gearOpen -> gearOpen = false
            bmOpen -> bmOpen = false
            searchOpen -> {
                searchOpen = false; searchQ = ""
            }
            fanOpen -> fanOpen = false
            allSelected -> {
                allSelected = false; selRect = null; selCopy = null; customToolbar.hide()
            }
            showJump -> showJump = false
            else -> {
                val now = android.os.SystemClock.uptimeMillis(); if (now - lastBookBack < 2000L) exitBook() else {
                    lastBookBack = now; android.widget.Toast.makeText(ctx, "Press back again to close book", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    var zoomOn by remember(book.uri) { mutableStateOf(false) };
    var pageZoom by remember(book.uri) { mutableFloatStateOf(1f) };
    var panX by remember(book.uri) { mutableFloatStateOf(0f) };
    var panY by remember(book.uri) { mutableFloatStateOf(0f) }; LaunchedEffect(page) { panX = 0f; panY = 0f; allSelected = false }
    var fanOpenedAt by remember { mutableLongStateOf(0L) }; LaunchedEffect(fanOpen) { if (fanOpen) fanOpenedAt = SystemClock.uptimeMillis() }
    var uiHidden by remember { mutableStateOf(false) }; LaunchedEffect(prefs.orientation) {
        (ctx as? android.app.Activity)?.requestedOrientation = when (prefs.orientation) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; 2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE; else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    };
    val view = androidx.compose.ui.platform.LocalView.current; LaunchedEffect(uiHidden) {
        LeatherColors.immersiveHidden = uiHidden;
        val w = (ctx as? android.app.Activity)?.window ?: return@LaunchedEffect;
        val ic = androidx.core.view.WindowCompat.getInsetsController(w, view); ic.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; if (uiHidden) ic.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else ic.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }; DisposableEffect(Unit) {
        onDispose {
            val ttsActive = TtsPlaybackService.playing.value && TtsPlaybackService.book?.uri == book.uri; if (!ttsActive && latestRestored && latestPage >= 1) {
            val pVal = latestPage;
            val tVal = latestTotal.coerceAtLeast(pVal); CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { saveMutex.withLock { db.bookDao().updateProgress(book.uri, pVal, tVal, System.currentTimeMillis()) } }
        }; saveScope.cancel(); EpubParser.clearCache(); PdfReflowEngine.closeDocument(); AdvancedPdfReflowEngine.closeDocument(); MultiFormatEngine.textBookCache.evictAll(); LeatherColors.immersiveHidden = false; (ctx as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view).show(androidx.core.view.WindowInsetsCompat.Type.systemBars()); it.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); (ctx as? android.app.Activity)?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    };
    var titleShow by remember { mutableStateOf(true) }; LaunchedEffect(page, prefs.mode, prefs.titleBanner) { if (prefs.titleBanner && (book.format.equals("EPUB", true) || (prefs.mode == ReaderMode.BOOK && page == 1))) titleShow = true };
    var uiTick by remember { mutableIntStateOf(0) }; LaunchedEffect(prefs.autoHideUi) { if (!prefs.autoHideUi) uiHidden = false };
    val liveGear by rememberUpdatedState(gearOpen); DisposableEffect(prefs.autoHideUi) {
        if (!prefs.autoHideUi) return@DisposableEffect onDispose {};
        val sm = ctx.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager;
        val acc = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER);
        var lastPeak = 0L;
        var lastSh = 0L;
        val lsn = object : android.hardware.SensorEventListener {
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {};
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val x = e.values[0];
                val y = e.values[1];
                val z = e.values[2];
                val g = kotlin.math.sqrt(x * x + y * y + z * z) - android.hardware.SensorManager.GRAVITY_EARTH;
                val now = SystemClock.uptimeMillis(); if (g > 10.5f && now - lastSh > 1500L) {
                    if (now - lastPeak in 35L..650L) {
                        lastSh = now; lastPeak = 0L; if (!liveGear) {
                            uiHidden = !uiHidden; uiTick++
                        }
                    } else lastPeak = now
                }
            }
        }; if (acc != null) sm.registerListener(lsn, acc, android.hardware.SensorManager.SENSOR_DELAY_GAME); onDispose { sm?.unregisterListener(lsn) }
    }; LaunchedEffect(prefs.keepAwake, ttsPlaying) {
        val w = (ctx as? android.app.Activity)?.window
                ?: return@LaunchedEffect; if (prefs.keepAwake || ttsPlaying) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    LaunchedEffect(page) { if (initRestored && prefs.autoHideUi && !gearOpen) uiHidden = true }; LaunchedEffect(prefs.autoHideUi, uiHidden, uiTick, fanOpen, gearOpen, showJump, bmOpen) {
        if (prefs.autoHideUi && !uiHidden && !gearOpen && !showJump && !bmOpen) {
            delay(7000); uiHidden = true
        }
    }
    var dynRes by remember(book.uri) { mutableStateOf<ViewportPaginater.Result?>(null) };
    var fullBookReady by remember(book.uri) { mutableStateOf(false) };
    var prevReadyTot by remember(book.uri) { mutableIntStateOf(0) };
    val isReflowFmt = book.format.uppercase() in setOf("EPUB", "TXT", "FB2", "DOCX", "ODT", "MD", "HTML", "HTM", "MOBI", "AZW3", "RTF", "ZIP");
    val scrollState = rememberScrollState();
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (page - 1).coerceAtLeast(0)); LaunchedEffect(gearOpen) {
        if (gearOpen) {
            runCatching { listState.scrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }; runCatching { scrollState.scrollTo(scrollState.value) }
        }
    }
    LaunchedEffect(loaded, initRestored, prefs.mode) {
        val ld = loaded; if (initRestored && ld != null) {
        if (!isReflowFmt && ld.totalPages > 0) total = ld.totalPages; if (prefs.mode == ReaderMode.SCROLL && (!isReflowFmt || dynRes != null) && page > 1) {
            delay(30); listState.scrollToItem((page - 1).coerceIn(0, (total - 1).coerceAtLeast(0)))
        }
    }
    }
    var scrollFromFlow by remember(book.uri, prefs.mode) { mutableIntStateOf(-1) }; LaunchedEffect(page, prefs.mode) {
        if (pendingHitRatio == null) {
            if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo(0) else if (page != scrollFromFlow && !listState.isScrollInProgress && listState.firstVisibleItemIndex != (page - 1).coerceAtLeast(0)) listState.scrollToItem((page - 1).coerceAtLeast(0))
        }
    }; LaunchedEffect(pendingHitRatio, loaded, scrollState.maxValue) {
        val rt = pendingHitRatio
                ?: return@LaunchedEffect; delay(90); if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo((scrollState.maxValue * rt).toInt().coerceIn(0, scrollState.maxValue)) else listState.scrollToItem((page - 1).coerceAtLeast(0)); pendingHitRatio = null
    }
    LaunchedEffect(prefs.beforeReflow, prefs.advancedReflow) { if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo(0) else listState.scrollToItem((page - 1).coerceAtLeast(0)) };
    var scrollRestored by remember(book.uri, prefs.mode) { mutableStateOf(false) }; LaunchedEffect(initRestored, loaded != null, prefs.mode, total, listState.layoutInfo.totalItemsCount) {
        val cnt = listState.layoutInfo.totalItemsCount; if (!scrollRestored && initRestored && loaded != null && prefs.mode == ReaderMode.SCROLL && cnt > 0) {
        if (page > 1) runCatching { listState.scrollToItem((page - 1).coerceIn(0, cnt - 1)) }; scrollRestored = true
    }
    };
    val hasLoaded = loaded != null; LaunchedEffect(listState, prefs.mode, initRestored, hasLoaded, scrollRestored, total) {
        if (prefs.mode == ReaderMode.SCROLL && initRestored && hasLoaded && scrollRestored) {
            snapshotFlow {
                val li = listState.layoutInfo; if (li.totalItemsCount > 0 && li.visibleItemsInfo.isNotEmpty()) {
                if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 24) 0 else if (!listState.canScrollForward) (li.totalItemsCount - 1) else {
                    val midY = (li.viewportStartOffset + li.viewportEndOffset) / 2; (li.visibleItemsInfo.firstOrNull { midY in it.offset..(it.offset + it.size) }
                            ?: li.visibleItemsInfo.maxByOrNull { minOf(it.offset + it.size, li.viewportEndOffset) - maxOf(it.offset, li.viewportStartOffset) })?.index
                            ?: listState.firstVisibleItemIndex
                }
            } else -1
            }.collect { idx ->
                if (idx >= 0) {
                    val vis = (idx + 1).coerceIn(1, total.coerceAtLeast(1)); if (vis != page) {
                        scrollFromFlow = vis; page = vis
                    }
                }
            }
        }
    }
    val anyScroll = if (prefs.mode == ReaderMode.SCROLL) listState.isScrollInProgress else scrollState.isScrollInProgress
    LaunchedEffect(anyScroll, fanOpen) {
        if (anyScroll && fanOpen) {
            delay(90); if (anyScroll && fanOpen && SystemClock.uptimeMillis() - fanOpenedAt > 300L) fanOpen = false
        }
    }
    LaunchedEffect(prefs.mode, prefs.autoHideUi, prefs.titleBanner) {
        var prevScroll = 0; snapshotFlow { if (prefs.mode == ReaderMode.SCROLL) listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset else scrollState.value }.collect { curS ->
        val delta = curS - prevScroll; prevScroll = curS; if (prefs.titleBanner) {
        if (curS <= 12 || delta < -48) titleShow = true else if (delta > 18) titleShow = false
    }; if (prefs.autoHideUi && !uiHidden && !fanOpen && !gearOpen && !bmOpen && curS > 120) uiHidden = true
    }
    }
    val activeBook = dynRes?.book ?: loaded;
    val ttsCtrl = rememberReaderTts(book, db, prefs, page, total, { page = it }, ttsPlaying, { ttsPlaying = it }, { selClearTick++ }, activeBook?.pages)
    val hdW = if (zoomOn || pageZoom > 1.05f) 1800 else 900
    LaunchedEffect(book.uri) { if (book.format.equals("DJVU", true)) android.widget.Toast.makeText(ctx, "DJVU Legacy: May be slow to open", android.widget.Toast.LENGTH_LONG).show() };
    val isPagedFmt = fmt in setOf("PDF", "CBZ", "CB7", "CBR") && prefs.mode == ReaderMode.BOOK;
    val loadPgKey = if (isPagedFmt) page else 0; LaunchedEffect(book.uri, loadPgKey, prefs.beforeReflow, prefs.advancedReflow, hdW) {
        val targetPg = page;
        val u = Uri.parse(book.uri); if (fmt == "PDF") {
        val cached = if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(u, targetPg) else PdfReflowEngine.peekCached(u, targetPg, prefs.beforeReflow); cached?.let { loaded = LoadedBook(total, listOf(it)) }; if (!prefs.beforeReflow && cached == null) {
            val fast = withContext(Dispatchers.IO) { PdfReflowEngine.renderNativeWindow(ctx, u, targetPg, hdW) }; if (targetPg == page) {
                loaded = fast; if (fast.totalPages > 1) total = fast.totalPages
            }; delay(60)
        }
    };
        if (fmt == "EPUB" && MultiFormatEngine.textBookCache.get(book.uri) == null) {
            val prev = withContext(Dispatchers.IO) { EpubParser.loadEpubPreview(ctx, u, targetPg) }; if (prev != null) {
                loaded = prev
            }
        };
        val res = withContext(Dispatchers.IO) { if (prefs.beforeReflow && fmt == "PDF") PdfReflowEngine.renderNativeWindow(ctx, u, targetPg, hdW) else if (prefs.advancedReflow && fmt == "PDF") AdvancedPdfReflowEngine.loadWindow(ctx, u, targetPg) else MultiFormatEngine.load(ctx, book, targetPg) }; if (isPagedFmt && targetPg != page) return@LaunchedEffect; run {
        android.util.Log.i("OL_UI", "set loaded tot=${res.totalPages} sz=${res.pages.size} pg=$page"); loaded = res; fullBookReady = true;
        val isErrPg = res.totalPages == 1 && res.pages.firstOrNull()?.isScannedFallback != true && (total > 1 || book.totalPages > 1); if (!initRestored || isErrPg) return@LaunchedEffect; if (!isReflowFmt && res.totalPages >= 1) {
        total = res.totalPages; if (page > res.totalPages) page = res.totalPages
    };
        val saveP = page.coerceAtLeast(1); withContext(NonCancellable + Dispatchers.IO) {
        db.bookDao().updateProgress(book.uri, saveP, total.coerceAtLeast(saveP), System.currentTimeMillis()); if (prefs.autoBackup) LibraryBackupManager.autoBackupSession(ctx, db); if (fmt == "PDF") {
        if (prefs.beforeReflow) {
            PdfReflowEngine.prefetchNative(ctx, u, targetPg + 1, hdW); PdfReflowEngine.prefetchNative(ctx, u, targetPg - 1, hdW)
        } else if (prefs.advancedReflow) {
            AdvancedPdfReflowEngine.prefetch(ctx, u, targetPg + 1); AdvancedPdfReflowEngine.prefetch(ctx, u, targetPg - 1)
        } else {
            PdfReflowEngine.prefetch(ctx, u, targetPg + 1); PdfReflowEngine.prefetch(ctx, u, targetPg - 1)
        }
    } else if (fmt in setOf("CBZ", "CB7", "CBR") && targetPg < total) {
        runCatching { MultiFormatEngine.load(ctx, book, targetPg + 1) }
    }
    }
    }
    }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current;
    val dens = androidx.compose.ui.platform.LocalDensity.current;
    val lockedW = remember(book.uri, prefs.orientation, cfg.screenWidthDp > cfg.screenHeightDp) { cfg.screenWidthDp };
    val lockedH = remember(book.uri, prefs.orientation, cfg.screenWidthDp > cfg.screenHeightDp) { cfg.screenHeightDp }; LaunchedEffect(loaded, isReflowFmt, lockedW, lockedH, prefs.fontSize, prefs.lineSpacing, prefs.marginDp, prefs.dynamicFill, prefs.twoColumn) {
        val ld = loaded; if (!isReflowFmt || ld == null || ld.pages.isEmpty()) {
        dynRes = null; return@LaunchedEffect
    };
        val padH = ((if (prefs.dynamicFill) 18 else (prefs.marginDp + 12)) * 2).coerceAtLeast(16);
        val colDiv = if (prefs.twoColumn && lockedW >= 600) 2 else 1;
        val wPx = with(dens) { ((lockedW - padH) / colDiv).dp.roundToPx() };
        val hPx = with(dens) { ((lockedH - 80) * colDiv).dp.roundToPx() };
        val tPx = with(dens) { prefs.fontSize.sp.toPx() };
        val lMul = prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(0f, 1f) * 0.22f;
        val ctPx = if (prefs.font.label == "Clear Type") with(dens) { 0.55.sp.toPx() } else 0f;
        val qpPx = with(dens) { 22.dp.roundToPx() };
        val pk = "${book.uri}_${wPx}x${hPx}_${prefs.fontSize}_${prefs.lineSpacing}_${colDiv}_${prefs.font.name}_${CustomFontStore.activeFile?.lastModified() ?: 0L}_${ctPx}_$qpPx"; dynRes = withContext(Dispatchers.Default) { ViewportPaginater.paginate(pk, ld.pages, wPx, hPx, tPx, lMul, ctPx, qpPx) }
    }; LaunchedEffect(dynRes) {
        val dr = dynRes
                ?: return@LaunchedEffect; pageMap = dr.pageMap; anchorMap = dr.anchorMap; if (dr.book.totalPages >= 1) {
        if (fullBookReady || dr.book.totalPages > total) total = dr.book.totalPages; if (fullBookReady) {
            if (prevReadyTot > 1 && total > 1 && prevReadyTot != total) page = (kotlin.math.round((page - 1).toFloat() * (total - 1) / (prevReadyTot - 1)).toInt() + 1).coerceIn(1, total) else if (page > dr.book.totalPages) page = dr.book.totalPages; prevReadyTot = total
        }
    }
    };
    val targetU = if (dragX > 4f) (page - 1).coerceAtLeast(1) else (page + 1).coerceAtMost(total);
    val underPage = if (activeBook != null && activeBook.pages.size > 3) activeBook.pages.firstOrNull { it.pageNumber == targetU } else if (fmt == "PDF") {
        if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(Uri.parse(book.uri), targetU) else PdfReflowEngine.peekCached(Uri.parse(book.uri), targetU, prefs.beforeReflow)
    } else activeBook?.pages?.firstOrNull { it.pageNumber == targetU };
    var lastUnder by remember { mutableStateOf<ReflowPage?>(null) }; if (underPage != null) lastUnder = underPage;
    val curPage = activeBook?.pages?.firstOrNull { it.pageNumber == page }
            ?: underPage?.takeIf { it.pageNumber == page }
            ?: lastUnder?.takeIf { it.pageNumber == page } ?: (if (fmt == "PDF") {
                if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(Uri.parse(book.uri), page) else PdfReflowEngine.peekCached(Uri.parse(book.uri), page, prefs.beforeReflow)
            } else null) ?: (if (isPagedFmt) null else activeBook?.pages?.lastOrNull())
    val bg = LeatherColors.pageBg(prefs.theme);
    val ink = LeatherColors.pageInk(prefs.theme);
    val fullW = (fmt in setOf("PDF", "DJVU") && prefs.beforeReflow && !prefs.advancedReflow) || (prefs.beforeReflow && curPage?.isScannedFallback == true)
    val sharpPct = (0.10f + ((pageZoom - 1f) / 3f).coerceIn(0f, 1f) * 0.90f + (if (prefs.font.label == "Clear Type") 0.05f else 0f));
    val cGain = 1f + sharpPct * 0.42f;
    val bBoost = if (prefs.contrastFix) 12.75f else 0f;
    val fixMul = if (prefs.contrastFix) 1.28f else 1f;
    val tGain = cGain * fixMul;
    val tOff = 128f * (1f - tGain) + bBoost;
    val sharpFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(tGain, 0f, 0f, 0f, tOff, 0f, tGain, 0f, 0f, tOff, 0f, 0f, tGain, 0f, tOff, 0f, 0f, 0f, 1f, 0f)))
    val textInk = if (prefs.contrastFix || prefs.font.label == "Clear Type") {
        val f = 1.28f;
        val b = 0.05f; Color(((ink.red - 0.5f) * f + 0.5f + b).coerceIn(0f, 1f), ((ink.green - 0.5f) * f + 0.5f + b).coerceIn(0f, 1f), ((ink.blue - 0.5f) * f + 0.5f + b).coerceIn(0f, 1f), ink.alpha)
    } else ink
    val livePage by rememberUpdatedState(page);
    val liveTotal by rememberUpdatedState(total);
    val zoomed = pageZoom > 1.12f
    Box(Modifier.fillMaxSize().background(bg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).readerRootGestures(book.uri, prefs, page, total, { page = it }, uiHidden, { uiHidden = it }, { uiTick++ }, fanOpen, gearOpen, bmOpen, searchOpen, showJump, zoomOn, pageZoom, { pageZoom = it }, panX, { panX = it }, panY, { panY = it }, dragX, { v -> scope.launch { curlAnim.snapTo(v) } }, { dragAnchorY = it }, listState, scrollState, selActive = selRect != null || allSelected, onCurlRelease = { tgtX, tgtP ->
        scope.launch {
            if (tgtP != null) {
                curlAnim.animateTo(tgtX, androidx.compose.animation.core.tween(175, easing = androidx.compose.animation.core.FastOutSlowInEasing)); curlAnim.snapTo(0f); page = tgtP
            } else curlAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 420f))
        }
    })) {
        val uiAlpha by animateFloatAsState(if (uiHidden) 0f else 1f, label = "uia");
        val titleAlpha by animateFloatAsState(if (prefs.titleBanner && titleShow && !uiHidden) 1f else 0f, label = "tba");
        val topPad = LeatherColors.sysTopDp + (if (prefs.titleBanner && (!uiHidden || prefs.musicianMode)) (if (prefs.bigUi) 48.dp else 40.dp) else 0.dp) + (if (searchOpen) 44.dp else if (prefs.musicianMode) 46.dp else 0.dp)
        ReaderViewportContent(book, prefs, listState, scrollState, total, activeBook, curPage, underPage, fullW, zoomed, pageZoom, panX, panY, dragX, smoothAnchorY, uiHidden, fanOpen, gearOpen, { fanOpen = it }, { dragAnchorY = it }, { uiTick++ }, topPad, hdW, textInk, bg, sharpFilter, annotations, (searchOpen || searchQ.isNotBlank()), searchQ, allSelected, ttsCtrl.activeSentence, selClearTick, customToolbar) { page = it }
        ReaderEdgeBrightness(prefs.leftHandUi, prefs, uiHidden, { dragAnchorY = it }, { uiTick++ })
        if (allSelected) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false);
                val u = waitForUpOrCancellation(); if (u != null && (u.position - d.position).getDistance() < 24f) {
                allSelected = false; selRect = null; selCopy = null; customToolbar.status = androidx.compose.ui.platform.TextToolbarStatus.Hidden
            }
            }
        })
        if (bmOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false);
                val u = waitForUpOrCancellation(); if (u != null && (u.position - d.position).getDistance() < 24f) bmOpen = false
            }
        })
        ReaderHudChrome(book, db, prefs, { prefs = it }, page, total, { page = it }, uiAlpha, titleAlpha, uiHidden, { uiHidden = it }, { uiTick++ }, { dragAnchorY = it }, fanOpen, { fanOpen = it }, bmOpen, { bmOpen = it }, searchOpen, { searchOpen = it; if (!it) searchQ = "" }, searchQ, { searchQ = it }, gearOpen, { gearOpen = it }, showJump, { showJump = it }, zoomOn, { zoomOn = it }, { zoomOn = false; pageZoom = 1f; panX = 0f; panY = 0f; scope.launch { curlAnim.snapTo(0f) } }, bookmarks, chapters, annotations, ttsPlaying, { ttsCtrl.toggle(curPage?.blocks) }, ttsCtrl.voices, ttsCtrl.engines, ttsCtrl.enginePkg, { pkg: String -> ttsCtrl.setEnginePkg(pkg); ctx.getSharedPreferences("oleather_prefs", android.content.Context.MODE_PRIVATE).edit().putString("ttseng", pkg).apply(); prefs = prefs.copy(ttsVoiceName = "") }, listState, scrollState, ::exitBook, activePages = activeBook?.pages, onJumpHit = { pendingHitRatio = it })
        ReaderOverlays(book.uri, page, total, { page = it }, db, annotations, pageZoom, panY, selRect, selCopy, allSelected, { allSelected = it }, ttsPlaying, { ttsCtrl.jumpTo(it, curPage?.blocks) }, curPage?.blocks?.mapNotNull {
            (it as? ContentBlock.Heading)?.label ?: (it as? ContentBlock.Paragraph)?.text
        }?.joinToString("\n\n").orEmpty(), { selClearTick++; allSelected = false; customToolbar.hide() }, showJump, { showJump = false }, prefs.bigUi)
    }
}
