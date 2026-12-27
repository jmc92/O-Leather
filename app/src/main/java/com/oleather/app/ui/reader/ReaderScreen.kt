package com.oleather.app.ui.reader

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.data.LibraryBackupManager
import com.oleather.app.engine.AdvancedPdfReflowEngine
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.EpubParser
import com.oleather.app.engine.LoadedBook
import com.oleather.app.engine.MultiFormatEngine
import com.oleather.app.engine.PageAutoCrop
import com.oleather.app.engine.PdfReflowEngine
import com.oleather.app.engine.ReflowPage
import com.oleather.app.engine.TocItem
import com.oleather.app.engine.TtsPlaybackService
import com.oleather.app.engine.ViewportPaginater
import com.oleather.app.ui.theme.CustomFontStore
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderMode
import com.oleather.app.ui.theme.ReaderTheme
import com.oleather.app.ui.theme.papyrusTileBg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Composable
fun ReaderScreen(book: BookEntity, db: AppDatabase, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSqlBook =
        remember(book.format) { book.format.uppercase() in setOf("SQLITE3", "SQLITE", "DB") }
    var sqlSectionIdx by remember(book.uri) {
        mutableIntStateOf(
            if (isSqlBook) (book.currentPage - 1).coerceAtLeast(
                0
            ) else 0
        )
    }
    var page by remember(book.uri) {
        mutableIntStateOf(
            if (isSqlBook) 1 else book.currentPage.coerceAtLeast(
                1
            )
        )
    }
    var total by remember(book.uri) {
        mutableIntStateOf(
            maxOf(
                if (isSqlBook) 1 else book.totalPages, if (isSqlBook) 1 else book.currentPage, 1
            )
        )
    }
    var loaded by remember { mutableStateOf<LoadedBook?>(null) }
    var initRestored by remember(book.uri) { mutableStateOf(false) }
    val fmt = remember(book.format) { book.format.uppercase() }
    val saveMutex = remember(book.uri) { Mutex() }
    val saveScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val latestSqlSec by rememberUpdatedState(sqlSectionIdx)
    val latestPage by rememberUpdatedState(page)
    val latestTotal by rememberUpdatedState(total)
    val latestRestored by rememberUpdatedState(initRestored)
    fun persistNow(pVal: Int, tVal: Int) {
        if (pVal >= 1) saveScope.launch {
            saveMutex.withLock {
                db.bookDao().updateProgress(
                    book.uri, pVal, tVal.coerceAtLeast(pVal), System.currentTimeMillis()
                )
            }
        }
    }

    var isNestedComic by remember(book.uri, fmt) { mutableStateOf(false) }
    var showZipRoot by remember(book.uri) { mutableStateOf(false) }
    var zipChapters by remember(book.uri) {
        mutableStateOf<List<com.oleather.app.engine.NestedComicZipEngine.ChapterInfo>>(
            emptyList()
        )
    }
    LaunchedEffect(book.uri, fmt) {
        if (fmt == "ZIP") {
            val nested = withContext(Dispatchers.IO) {
                com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(ctx, book.uri.toUri())
            }
            isNestedComic = nested
            if (nested) {
                showZipRoot = true
                zipChapters = withContext(Dispatchers.IO) {
                    com.oleather.app.engine.NestedComicZipEngine.getChapterList(
                        ctx, book.uri.toUri()
                    )
                }
            }
        }
    }
    fun exitBook() {
        persistNow(
            if (isSqlBook) (sqlSectionIdx + 1) else page,
            if (isSqlBook) (loaded?.totalPages ?: total).coerceAtLeast(sqlSectionIdx + 1) else total
        )
        onBack()
    }

    fun handleBackAction() {
        if (isNestedComic && !showZipRoot) {
            persistNow(
                if (isSqlBook) (sqlSectionIdx + 1) else page,
                if (isSqlBook) (loaded?.totalPages
                    ?: total).coerceAtLeast(sqlSectionIdx + 1) else total
            )
            loaded = null
            com.oleather.app.engine.NestedComicZipEngine.unloadActiveChapter()
            showZipRoot = true
        } else exitBook()
    }
    LaunchedEffect(book.uri) {
        val sp = withContext(Dispatchers.IO) { db.bookDao().getSavedPage(book.uri) }
        if (isSqlBook) {
            val cur = sp ?: book.currentPage
            sqlSectionIdx = (cur - 1).coerceAtLeast(0)
            page = 1
        } else if (!isNestedComic || showZipRoot) {
            page = if (sp != null && sp >= 1) sp else book.currentPage.coerceAtLeast(1)
        }
        initRestored = true
    }
    LaunchedEffect(book.uri, sqlSectionIdx, page, total, initRestored) {
        if (initRestored && page >= 1) {
            delay(350.milliseconds)
            withContext(NonCancellable + Dispatchers.IO) {
                saveMutex.withLock {
                    db.bookDao().updateProgress(
                        book.uri,
                        if (isSqlBook) (sqlSectionIdx + 1) else page,
                        if (isSqlBook) (loaded?.totalPages
                            ?: total).coerceAtLeast(sqlSectionIdx + 1) else total.coerceAtLeast(page),
                        System.currentTimeMillis()
                    )
                }
            }
        }
    }
    LaunchedEffect(Unit) { CustomFontStore.init(ctx) }
    var prefs by remember(book.uri) { mutableStateOf(PrefsStore.loadBook(ctx, book.uri)) }
    com.oleather.app.engine.BookDiskCache.highRes = prefs.highRes
    LaunchedEffect(prefs.highRes) {
        com.oleather.app.engine.BookDiskCache.highRes = prefs.highRes
        com.oleather.app.engine.BookDiskCache.clearMemoryCache()
        MultiFormatEngine.textBookCache.evictAll()
        EpubParser.clearCache()
        com.oleather.app.engine.NestedComicZipEngine.evictBitmaps()
        com.oleather.app.engine.djvu.DjvuBookEngine.unloadAll()
        PdfReflowEngine.closeDocument()
        AdvancedPdfReflowEngine.closeDocument()
    }
    LaunchedEffect(book.uri, prefs) { PrefsStore.saveBook(ctx, book.uri, prefs) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var curlAnimJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var dragAnchorY by remember { mutableFloatStateOf(0.5f) }
    val smoothAnchorY by animateFloatAsState(
        dragAnchorY, androidx.compose.animation.core.tween(90), label = "curlY"
    )
    var fanOpen by remember { mutableStateOf(false) }
    var bmOpen by remember { mutableStateOf(false) }
    val bookmarks by db.bookmarkDao().observeForBook(book.uri).collectAsState(emptyList())
    val annotations by db.annotationDao().observeForBook(book.uri).collectAsState(emptyList())
    var selRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var selCopy by remember { mutableStateOf<(() -> Unit)?>(null) }
    var allSelected by remember { mutableStateOf(false) }
    val customToolbar = remember {
        object : androidx.compose.ui.platform.TextToolbar {
            override var status = androidx.compose.ui.platform.TextToolbarStatus.Hidden
            override fun showMenu(
                rect: androidx.compose.ui.geometry.Rect,
                onCopyRequested: (() -> Unit)?,
                onPasteRequested: (() -> Unit)?,
                onCutRequested: (() -> Unit)?,
                onSelectAllRequested: (() -> Unit)?
            ) {
                selRect = rect
                selCopy = onCopyRequested
                status = androidx.compose.ui.platform.TextToolbarStatus.Shown
            }

            override fun hide() {
                selRect = null
                selCopy = null
                status = androidx.compose.ui.platform.TextToolbarStatus.Hidden
            }
        }
    }
    var rawChapters by remember(book.uri) { mutableStateOf<List<TocItem>>(emptyList()) }
    var pageMap by remember(book.uri) { mutableStateOf(IntArray(0)) }
    var anchorMap by remember(book.uri) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val isSqlFmt = fmt in setOf("SQLITE3", "SQLITE", "DB")

    val sqlScope by androidx.compose.runtime.produceState<com.oleather.app.engine.SqliteBookEngine.ScopeInfo?>(
        null, book.uri, isSqlFmt, sqlSectionIdx, loaded
    ) {
        value = if (isSqlFmt) withContext(Dispatchers.IO) {
            com.oleather.app.engine.SqliteBookEngine.scopeForPage(
                ctx, book.uri.toUri(), sqlSectionIdx + 1
            )
        } else null
    }
    val chapters = remember(rawChapters, sqlScope, pageMap, anchorMap) {
        sqlScope?.toc?.takeIf { isSqlFmt } ?: ViewportPaginater.remapToc(
            rawChapters, pageMap, anchorMap
        )
    }
    LaunchedEffect(book.uri) {
        delay(180.milliseconds)
        rawChapters = withContext(Dispatchers.IO) { MultiFormatEngine.loadToc(ctx, book) }
        importHtmlAnnotationsIfEmpty(ctx, book, db)
    }
    var gearOpen by remember { mutableStateOf(false) }
    var selClearTick by remember { mutableIntStateOf(0) }
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(gearOpen) {
        if (gearOpen) {
            selClearTick++
            allSelected = false
            selRect = null
            selCopy = null
            customToolbar.hide()
            focusMgr.clearFocus(true)
        }
    }
    var lastBookBack by remember { mutableLongStateOf(0L) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQ by remember(book.uri) { mutableStateOf("") }
    var pendingHitRatio by remember { mutableStateOf<Float?>(null) }
    var showJump by remember { mutableStateOf(false) }
    var ttsPlaying by remember(book.uri) { mutableStateOf(TtsPlaybackService.playing.value && TtsPlaybackService.book?.uri == book.uri) }
    androidx.activity.compose.BackHandler {
        when {
            gearOpen -> gearOpen = false
            bmOpen -> bmOpen = false
            searchOpen -> {
                searchOpen = false
                searchQ = ""
            }

            fanOpen -> fanOpen = false
            allSelected -> {
                allSelected = false
                selRect = null
                selCopy = null
                customToolbar.hide()
            }

            showJump -> showJump = false
            else -> {
                if (isNestedComic && !showZipRoot) handleBackAction() else {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastBookBack < 2000L) exitBook() else {
                        lastBookBack = now
                        android.widget.Toast.makeText(
                            ctx, "Press back again to close book", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }
    var zoomOn by remember(book.uri) { mutableStateOf(false) }
    var pageZoom by remember(book.uri) { mutableFloatStateOf(1f) }
    var panX by remember(book.uri) { mutableFloatStateOf(0f) }
    var panY by remember(book.uri) { mutableFloatStateOf(0f) }
    LaunchedEffect(page) {
        panX = 0f
        panY = 0f
        allSelected = false
    }
    var fanOpenedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(fanOpen) { if (fanOpen) fanOpenedAt = SystemClock.uptimeMillis() }
    var uiHidden by remember { mutableStateOf(false) }
    LaunchedEffect(prefs.orientation) {
        (ctx as? android.app.Activity)?.requestedOrientation = when (prefs.orientation) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(uiHidden, prefs.cameraCutout) {
        LeatherColors.immersiveHidden = uiHidden
        val w = (ctx as? android.app.Activity)?.window ?: return@LaunchedEffect
        val ic = androidx.core.view.WindowCompat.getInsetsController(w, view)
        ic.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (prefs.cameraCutout) {
            ic.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            if (uiHidden) ic.hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars()) else ic.show(
                androidx.core.view.WindowInsetsCompat.Type.navigationBars()
            )
        } else {
            if (uiHidden) ic.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else ic.show(
                androidx.core.view.WindowInsetsCompat.Type.systemBars()
            )
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val ttsActive =
                TtsPlaybackService.playing.value && TtsPlaybackService.book?.uri == book.uri
            if (!ttsActive && latestRestored && latestPage >= 1) {
                val pVal = if (isSqlBook) (latestSqlSec + 1) else latestPage
                val tVal = if (isSqlBook) (loaded?.totalPages
                    ?: latestTotal).coerceAtLeast(pVal) else latestTotal.coerceAtLeast(pVal)
                // Compose cancels rememberCoroutineScope() during onDispose; use an independent job to guarantee the final Room write
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    saveMutex.withLock {
                        db.bookDao()
                            .updateProgress(book.uri, pVal, tVal, System.currentTimeMillis())
                    }
                }
            }
            saveScope.cancel()
            EpubParser.clearCache()
            PageAutoCrop.clearCache()
            PdfReflowEngine.closeDocument()
            AdvancedPdfReflowEngine.closeDocument()
            com.oleather.app.engine.NestedComicZipEngine.unloadAll()
            com.oleather.app.engine.djvu.DjvuBookEngine.unloadAll()
            MultiFormatEngine.textBookCache.evictAll()
            LeatherColors.immersiveHidden = false
            (ctx as? android.app.Activity)?.window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, view)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                it.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                ctx.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    var titleShow by remember { mutableStateOf(true) }
    val isReflowFmt = !isNestedComic && fmt in setOf(
        "EPUB",
        "TXT",
        "FB2",
        "DOCX",
        "ODT",
        "MD",
        "HTML",
        "HTM",
        "MOBI",
        "AZW3",
        "AZW",
        "PRC",
        "DOC",
        "RTF",
        "ZIP",
        "SQLITE3",
        "SQLITE",
        "DB"
    )
    LaunchedEffect(page, prefs.mode, prefs.titleBanner, isReflowFmt) {
        if (prefs.titleBanner && (isReflowFmt || (prefs.mode == ReaderMode.BOOK && page == 1))) titleShow =
            true
    }
    var uiTick by remember { mutableIntStateOf(0) }
    var uiInteracting by remember { mutableStateOf(false) }
    var lastManualUiMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(prefs.autoHideUi) { if (!prefs.autoHideUi) uiHidden = false }
    val liveGear by rememberUpdatedState(gearOpen)
    DisposableEffect(prefs.autoHideUi) {
        if (!prefs.autoHideUi) return@DisposableEffect onDispose {}
        val sm =
            ctx.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val acc = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        var lastPeak = 0L
        var lastSh = 0L
        val lsn = object : android.hardware.SensorEventListener {
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val x = e.values[0]
                val y = e.values[1]
                val z = e.values[2]
                val g =
                    kotlin.math.sqrt(x * x + y * y + z * z) - android.hardware.SensorManager.GRAVITY_EARTH
                val now = SystemClock.uptimeMillis()
                if (g > 10.5f && now - lastSh > 1500L) {
                    if (now - lastPeak in 35L..650L) {
                        lastSh = now
                        lastPeak = 0L
                        if (!liveGear) {
                            uiHidden = !uiHidden
                            uiTick++
                        }
                    } else lastPeak = now
                }
            }
        }
        if (acc != null) sm.registerListener(
            lsn, acc, android.hardware.SensorManager.SENSOR_DELAY_GAME
        )
        onDispose { sm?.unregisterListener(lsn) }
    }
    LaunchedEffect(prefs.keepAwake, ttsPlaying) {
        val w = (ctx as? android.app.Activity)?.window ?: return@LaunchedEffect
        if (prefs.keepAwake || ttsPlaying) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else w.clearFlags(
            android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
    }
    LaunchedEffect(page) {
        if (initRestored && prefs.autoHideUi && !gearOpen && !uiInteracting && SystemClock.uptimeMillis() - lastManualUiMs > 900L) uiHidden =
            true
    }
    LaunchedEffect(
        prefs.autoHideUi,
        uiHidden,
        uiTick,
        uiInteracting,
        fanOpen,
        searchOpen,
        gearOpen,
        showJump,
        bmOpen
    ) {
        if (prefs.autoHideUi && !uiHidden && !uiInteracting && !fanOpen && !searchOpen && !gearOpen && !showJump && !bmOpen) {
            delay(7.seconds)
            uiHidden = true
        }
    }
    var dynRes by remember(book.uri) { mutableStateOf<ViewportPaginater.Result?>(null) }
    var fullBookReady by remember(book.uri) { mutableStateOf(false) }
    var prevReadyTot by remember(book.uri) { mutableIntStateOf(0) }
    val chapRange = remember(book.uri, isNestedComic, page, zipChapters) {
        if (isNestedComic && zipChapters.isNotEmpty()) com.oleather.app.engine.NestedComicZipEngine.chapterRangeForPage(
            ctx, book.uri.toUri(), page
        ) else null
    }
    val chapStart = chapRange?.first ?: 1
    val effPage = if (chapRange != null) (page - chapStart + 1).coerceIn(
        1, (chapRange.last - chapStart + 1).coerceAtLeast(1)
    ) else page
    val effTotal =
        if (chapRange != null) (chapRange.last - chapStart + 1).coerceAtLeast(1) else total
    val onScopedPage: (Int) -> Unit = { np ->
        page = if (chapRange != null) (chapStart + np - 1).coerceIn(
            chapRange.first, chapRange.last
        ) else np
    }

    val scrollState = remember(page, sqlSectionIdx) { androidx.compose.foundation.ScrollState(0) }
    val listState =
        rememberLazyListState(initialFirstVisibleItemIndex = (page - 1).coerceAtLeast(0))
    LaunchedEffect(gearOpen) {
        if (gearOpen) {
            runCatching {
                listState.scrollToItem(
                    listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset
                )
            }
            runCatching { scrollState.scrollTo(scrollState.value) }
        }
    }
    LaunchedEffect(loaded, initRestored, prefs.mode) {
        val ld = loaded
        if (initRestored && ld != null) {
            if (!isReflowFmt && ld.totalPages > 0) total = ld.totalPages
            if (prefs.mode == ReaderMode.SCROLL && (!isReflowFmt || dynRes != null) && page >= chapStart) {
                delay(30.milliseconds)
                listState.scrollToItem((page - chapStart).coerceIn(0, (total - 1).coerceAtLeast(0)))
            }
        }
    }
    var scrollFromFlow by remember(book.uri, prefs.mode) { mutableIntStateOf(-1) }
    LaunchedEffect(sqlSectionIdx, prefs.mode) {
        if (isSqlFmt) {
            if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo(0) else listState.scrollToItem(
                0, 0
            )
        }
    }
    LaunchedEffect(chapStart) {
        if (prefs.mode == ReaderMode.SCROLL) listState.scrollToItem(
            (page - chapStart).coerceAtLeast(
                0
            )
        )
    }
    LaunchedEffect(page, prefs.mode, chapStart) {
        if (pendingHitRatio == null) {
            val tgtIdx = (page - chapStart).coerceAtLeast(0)
            val alreadyVis = listState.layoutInfo.visibleItemsInfo.any { it.index == tgtIdx }
            if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo(0) else if (page != scrollFromFlow && !listState.isScrollInProgress && !alreadyVis) listState.scrollToItem(
                tgtIdx
            )
        }
    }
    LaunchedEffect(pendingHitRatio, loaded, scrollState.maxValue) {
        val rt = pendingHitRatio ?: return@LaunchedEffect
        delay(90.milliseconds)
        if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo(
            (scrollState.maxValue * rt).toInt().coerceIn(0, scrollState.maxValue)
        ) else listState.scrollToItem((page - 1).coerceAtLeast(0))
        pendingHitRatio = null
    }
    LaunchedEffect(
        prefs.beforeReflow, prefs.advancedReflow
    ) {
        if (prefs.mode == ReaderMode.BOOK) scrollState.scrollTo(0) else listState.scrollToItem(
            (page - 1).coerceAtLeast(
                0
            )
        )
    }
    val listItemCount by remember { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    var scrollRestored by remember(book.uri, prefs.mode) { mutableStateOf(false) }
    LaunchedEffect(
        initRestored, loaded != null, prefs.mode, total, listItemCount
    ) {
        val cnt = listItemCount
        if (!scrollRestored && initRestored && loaded != null && prefs.mode == ReaderMode.SCROLL && cnt > 0) {
            if (page > chapStart) runCatching {
                listState.scrollToItem(
                    (page - chapStart).coerceIn(
                        0, cnt - 1
                    )
                )
            }
            scrollRestored = true
        }
    }
    val hasLoaded = loaded != null
    LaunchedEffect(
        listState, prefs.mode, initRestored, hasLoaded, scrollRestored, total, chapStart
    ) {
        if (prefs.mode == ReaderMode.SCROLL && initRestored && hasLoaded && scrollRestored && (!isSqlBook || dynRes != null)) {
            snapshotFlow {
                val li = listState.layoutInfo
                if (li.totalItemsCount > 0 && li.visibleItemsInfo.isNotEmpty()) {
                    if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 24) 0 else if (!listState.canScrollForward) (li.totalItemsCount - 1) else {
                        val midY = (li.viewportStartOffset + li.viewportEndOffset) / 2
                        (li.visibleItemsInfo.firstOrNull { midY in it.offset..(it.offset + it.size) }
                            ?: li.visibleItemsInfo.maxByOrNull {
                                minOf(
                                    it.offset + it.size, li.viewportEndOffset
                                ) - maxOf(it.offset, li.viewportStartOffset)
                            })?.index ?: listState.firstVisibleItemIndex
                    }
                } else -1
            }.collect { idx ->
                if (idx >= 0) {
                    val vis = (chapStart + idx).coerceIn(1, total.coerceAtLeast(1))
                    if (vis != page) {
                        scrollFromFlow = vis
                        page = vis
                    }
                }
            }
        }
    }
    val anyScroll =
        if (prefs.mode == ReaderMode.SCROLL) listState.isScrollInProgress else scrollState.isScrollInProgress
    LaunchedEffect(anyScroll, fanOpen) {
        if (anyScroll && fanOpen) {
            delay(90.milliseconds)
            if (anyScroll && fanOpen && SystemClock.uptimeMillis() - fanOpenedAt > 300L) fanOpen =
                false
        }
    }
    LaunchedEffect(scrollState, prefs.mode, prefs.autoHideUi, prefs.titleBanner) {
        var prevScroll = 0
        snapshotFlow { if (prefs.mode == ReaderMode.SCROLL) listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset else scrollState.value }.collect { curS ->
            val delta = curS - prevScroll
            prevScroll = curS
            if (prefs.titleBanner) {
                if (curS <= 12 || delta < -48) titleShow = true else if (delta > 18) titleShow =
                    false
            }
            if (prefs.autoHideUi && !uiHidden && !uiInteracting && !fanOpen && !gearOpen && !bmOpen && delta > 16 && curS > 120 && SystemClock.uptimeMillis() - lastManualUiMs > 900L) uiHidden =
                true
        }
    }
    val activeBook = dynRes?.book ?: loaded
    val onSqlNextSection: (() -> Boolean)? = if (isSqlFmt) {
        {
            val nxt = sqlScope?.nextSection1Based
            val maxS = loaded?.pages?.lastIndex ?: 0
            if (nxt != null && nxt in 1..(maxS + 1)) {
                sqlSectionIdx = nxt - 1
                page = 1
                true
            } else false
        }
    } else null
    val ttsPages = if (isSqlFmt) listOfNotNull(
        loaded?.pages?.getOrNull(
            sqlSectionIdx.coerceIn(
                0, (loaded?.pages?.lastIndex ?: 0)
            )
        )?.copy(pageNumber = 1)
    ) else activeBook?.pages
    val ttsCtrl = rememberReaderTts(
        book,
        db,
        prefs,
        page,
        total,
        { page = it },
        ttsPlaying,
        { ttsPlaying = it },
        { selClearTick++ },
        ttsPages,
        onAutoEnd = onSqlNextSection
    )
    val hdW = if (prefs.highRes) 2400 else if (zoomOn) 1800 else 900
    var lastAutoBackupMs by remember(book.uri) { mutableLongStateOf(0L) }
    val isPagedFmt = (fmt in setOf(
        "PDF", "CBZ", "CB7", "CBR", "DJVU"
    ) || isNestedComic) && prefs.mode == ReaderMode.BOOK
    val loadPgKey = if (isPagedFmt) page else if (chapRange != null) chapStart else 0
    LaunchedEffect(book.uri, loadPgKey, prefs.beforeReflow, prefs.advancedReflow, hdW) {
        val targetPg = page
        val u = book.uri.toUri()
        if (fmt == "PDF") {
            val cached =
                if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(
                    u, targetPg
                ) else PdfReflowEngine.peekCached(u, targetPg, prefs.beforeReflow)
            if (cached != null) {
                loaded = LoadedBook(total, listOf(cached))
            } else if (!prefs.beforeReflow) {
                loaded = null
            }
        }
        val res = withContext(Dispatchers.IO) {
            if (prefs.beforeReflow && fmt == "PDF") PdfReflowEngine.renderNativeWindow(
                ctx, u, targetPg, hdW
            ) else if (prefs.advancedReflow && fmt == "PDF") AdvancedPdfReflowEngine.loadWindow(
                ctx, u, targetPg
            ) else MultiFormatEngine.load(ctx, book, targetPg)
        }
        if (isPagedFmt && targetPg != page) return@LaunchedEffect
        run {
            android.util.Log.i(
                "OL_UI", "set loaded tot=${res.totalPages} sz=${res.pages.size} pg=$page"
            )
            loaded = res
            fullBookReady = true
            val isErrPg =
                res.totalPages == 1 && res.pages.firstOrNull()?.isScannedFallback != true && (total > 1 || book.totalPages > 1)
            if (!initRestored || isErrPg) return@LaunchedEffect
            if (!isReflowFmt && res.totalPages >= 1) {
                total = res.totalPages
                if (page > res.totalPages) page = res.totalPages
            }
            val saveP = if (isSqlFmt) (sqlSectionIdx + 1) else page.coerceAtLeast(1)
            withContext(NonCancellable + Dispatchers.IO) {
                db.bookDao().updateProgress(
                    book.uri,
                    saveP,
                    if (isSqlFmt) (loaded?.totalPages
                        ?: total).coerceAtLeast(saveP) else total.coerceAtLeast(saveP),
                    System.currentTimeMillis()
                )
                val nowBk = SystemClock.uptimeMillis()
                if (prefs.autoBackup && (lastAutoBackupMs == 0L || nowBk - lastAutoBackupMs >= 30_000L)) {
                    lastAutoBackupMs = nowBk
                    LibraryBackupManager.autoBackupSession(ctx, db)
                }
                if (fmt == "PDF") {
                    if (prefs.beforeReflow) {
                        PdfReflowEngine.prefetchNative(ctx, u, targetPg + 1, hdW)
                        PdfReflowEngine.prefetchNative(ctx, u, targetPg + 2, hdW)
                        PdfReflowEngine.prefetchNative(ctx, u, targetPg - 1, hdW)
                    } else if (prefs.advancedReflow) {
                        AdvancedPdfReflowEngine.prefetch(ctx, u, targetPg + 1)
                        AdvancedPdfReflowEngine.prefetch(ctx, u, targetPg - 1)
                    } else {
                        PdfReflowEngine.prefetch(ctx, u, targetPg + 1)
                        PdfReflowEngine.prefetch(ctx, u, targetPg - 1)
                    }
                } else if (fmt in setOf("CBZ", "CB7", "CBR", "DJVU") && targetPg < total) {
                    runCatching { MultiFormatEngine.load(ctx, book, targetPg + 1) }
                }
            }
        }
    }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val lockedW = remember(
        book.uri, prefs.orientation, cfg.screenWidthDp > cfg.screenHeightDp
    ) { cfg.screenWidthDp }
    val lockedH = remember(
        book.uri, prefs.orientation, cfg.screenWidthDp > cfg.screenHeightDp
    ) { cfg.screenHeightDp }
    LaunchedEffect(
        loaded,
        sqlSectionIdx,
        isReflowFmt,
        lockedW,
        lockedH,
        prefs.fontSize,
        prefs.lineSpacing,
        prefs.marginDp,
        prefs.dynamicFill,
        prefs.twoColumn
    ) {
        val ld = loaded
        if (!isReflowFmt || isSqlFmt || ld == null || ld.pages.isEmpty()) {
            if (isSqlFmt && ld != null && ld.pages.isNotEmpty()) {
                total = 1
                page = 1
            }
            dynRes = null
            return@LaunchedEffect
        }
        val padH = ((if (prefs.dynamicFill) 18 else (prefs.marginDp + 12)) * 2).coerceAtLeast(16)
        val colDiv = if (prefs.twoColumn && lockedW >= 600) 2 else 1
        val wPx = with(dens) { ((lockedW - padH) / colDiv).dp.roundToPx() }
        val sqlChrome =
            (if (prefs.titleBanner) 52 else 12) + (if (prefs.bigUi) 140 else 116) + LeatherColors.sysTopDp.value.toInt() + LeatherColors.sysBotDp.value.toInt()
        val effH = if (isSqlFmt) (lockedH - sqlChrome).coerceAtLeast(180) else (lockedH - 80)
        val hPx = with(dens) { (effH * colDiv).dp.roundToPx() }
        val tPx = with(dens) { prefs.fontSize.sp.toPx() }
        val lMul = prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(0f, 1f) * 0.22f
        val ctPx = if (prefs.font.label == "Clear Type") with(dens) { 0.55.sp.toPx() } else 0f
        val qpPx = with(dens) { 22.dp.roundToPx() }
        val secPages = if (isSqlFmt) listOf(
            ld.pages[sqlSectionIdx.coerceIn(
                0, ld.pages.lastIndex
            )]
        ) else ld.pages
        val secTag = if (isSqlFmt) "_s$sqlSectionIdx" else ""
        val pk =
            "${book.uri}${secTag}_${wPx}x${hPx}_${prefs.fontSize}_${prefs.lineSpacing}_${colDiv}_${prefs.font.name}_${CustomFontStore.activeFile?.lastModified() ?: 0L}_${ctPx}_$qpPx"
        dynRes = withContext(Dispatchers.Default) {
            ViewportPaginater.paginate(
                pk, secPages, wPx, hPx, tPx, lMul, ctPx, qpPx
            )
        }
    }
    LaunchedEffect(dynRes) {
        val dr = dynRes ?: return@LaunchedEffect
        pageMap = dr.pageMap
        anchorMap = dr.anchorMap
        if (dr.book.totalPages >= 1) {
            if (fullBookReady || dr.book.totalPages > total) total = dr.book.totalPages
            if (fullBookReady) {
                if (prevReadyTot > 1 && total > 1 && prevReadyTot != total) page =
                    (kotlin.math.round((page - 1).toFloat() * (total - 1) / (prevReadyTot - 1))
                        .toInt() + 1).coerceIn(1, total) else if (page > dr.book.totalPages) page =
                    dr.book.totalPages
                prevReadyTot = total
            }
        }
    }
    val isSqlChapter =
        isSqlFmt && sqlSectionIdx >= 2 && (sqlScope?.toc?.any { it.page == sqlSectionIdx + 1 } == true)
    val prevSqlSec1 = if (isSqlChapter && sqlSectionIdx > 2) {
        val cand = sqlSectionIdx
        if (sqlScope?.toc?.any { it.page == cand } == true) cand else (cand - 1).takeIf { it >= 3 }
    } else null
    val nextSqlSec1 = if (isSqlChapter) sqlScope?.nextSection1Based else null
    val curlPage = if (isSqlChapter) (if (prevSqlSec1 != null) 2 else 1) else effPage
    val curlTotal = if (isSqlChapter) (curlPage + (if (nextSqlSec1 != null) 1 else 0)) else effTotal
    val onCurlTurn: (Int) -> Unit = { np ->
        if (isSqlChapter) {
            val tgtSec =
                if (np > curlPage) nextSqlSec1 else if (np < curlPage) prevSqlSec1 else null
            if (tgtSec != null) {
                sqlSectionIdx = (tgtSec - 1).coerceIn(0, (loaded?.pages?.lastIndex ?: 0))
                page = 1
            }
        } else onScopedPage(np)
    }
    val targetU = if (dragX > 4f) (page - 1).coerceAtLeast(1) else (page + 1).coerceAtMost(total)
    val underPage = if (isSqlChapter) {
        val uSec = if (dragX > 4f) prevSqlSec1 else nextSqlSec1
        if (uSec != null) loaded?.pages?.getOrNull(uSec - 1) else null
    } else if (activeBook != null && activeBook.pages.size > 3) activeBook.pages.firstOrNull { it.pageNumber == targetU } else if (fmt == "PDF") {
        if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(
            book.uri.toUri(), targetU
        ) else PdfReflowEngine.peekCached(book.uri.toUri(), targetU, prefs.beforeReflow)
    } else activeBook?.pages?.firstOrNull { it.pageNumber == targetU }
    var lastUnder by remember { mutableStateOf<ReflowPage?>(null) }
    if (underPage != null) lastUnder = underPage
    val rawCurPage = if (isSqlFmt) loaded?.pages?.getOrNull(
        sqlSectionIdx.coerceIn(
            0, (loaded?.pages?.lastIndex ?: 0)
        )
    ) else activeBook?.pages?.firstOrNull { it.pageNumber == page }
        ?: underPage?.takeIf { it.pageNumber == page }
        ?: lastUnder?.takeIf { it.pageNumber == page } ?: (if (fmt == "PDF") {
            if (!prefs.beforeReflow && prefs.advancedReflow) AdvancedPdfReflowEngine.peekCached(
                book.uri.toUri(), page
            ) else PdfReflowEngine.peekCached(book.uri.toUri(), page, prefs.beforeReflow)
        } else null) ?: (if (isPagedFmt) null else activeBook?.pages?.lastOrNull())
    var lastCurPage by remember(book.uri) { mutableStateOf<ReflowPage?>(null) }
    if (rawCurPage != null) lastCurPage = rawCurPage
    val curPage = rawCurPage ?: (if (isPagedFmt) null else lastCurPage)
    val (bg, textInk, sharpFilter) = rememberReaderVisualFilters(prefs, pageZoom)
    val fullW =
        (fmt == "PDF" && prefs.beforeReflow && !prefs.advancedReflow) || (prefs.beforeReflow && curPage?.isScannedFallback == true)
    val zoomed = pageZoom > 1.12f
    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .papyrusTileBg(prefs.theme == ReaderTheme.ANTIQUE)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .readerRootGestures(
                book.uri,
                prefs,
                curlPage,
                curlTotal,
                onCurlTurn,
                uiHidden,
                {
                    if (!it) lastManualUiMs = SystemClock.uptimeMillis()
                    uiHidden = it
                },
                { uiTick++ },
                fanOpen,
                gearOpen,
                bmOpen,
                searchOpen,
                showJump,
                zoomOn,
                pageZoom,
                { pageZoom = it },
                panX,
                { panX = it },
                panY,
                { panY = it },
                dragX,
                { v ->
                    curlAnimJob?.cancel()
                    dragX = v
                },
                { dragAnchorY = it },
                listState,
                scrollState,
                selActive = selRect != null || allSelected,
                onCurlRelease = { tgtX, tgtP ->
                    curlAnimJob?.cancel()
                    val startX = dragX
                    curlAnimJob = scope.launch {
                        val anim = androidx.compose.animation.core.Animatable(startX)
                        if (tgtP != null) {
                            val fullTgtX = if (pageZoom > 1.12f) tgtX * pageZoom else tgtX
                            anim.animateTo(
                                fullTgtX, androidx.compose.animation.core.tween(
                                    160,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                )
                            ) { dragX = value }
                            if (prefs.mode == ReaderMode.BOOK) {
                                scrollState.scroll(androidx.compose.foundation.MutatePriority.PreventUserInput) {}
                                scrollState.scrollTo(0)
                                androidx.compose.runtime.withFrameNanos {}
                            }
                            onCurlTurn(tgtP)
                            panX = 0f
                            panY = 0f
                            dragX = 0f
                        } else {
                            anim.animateTo(
                                0f, androidx.compose.animation.core.tween(
                                    140,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                )
                            ) { dragX = value }
                        }
                    }
                })
    ) {
        val uiAlpha by animateFloatAsState(if (uiHidden) 0f else 1f, label = "uia")
        val titleAlpha by animateFloatAsState(
            if (prefs.titleBanner && titleShow && !uiHidden) 1f else 0f, label = "tba"
        )
        val topPad =
            LeatherColors.sysTopDp + (if (prefs.titleBanner && (!uiHidden || prefs.musicianMode)) (if (prefs.bigUi) 48.dp else 40.dp) else 0.dp) + (if (searchOpen) 44.dp else if (prefs.musicianMode) 46.dp else 0.dp)
        ReaderViewportContent(
            book,
            prefs,
            listState,
            scrollState,
            if (isSqlFmt) 1 else total,
            activeBook,
            curPage,
            underPage,
            fullW,
            zoomed,
            pageZoom,
            panX,
            panY,
            dragX,
            smoothAnchorY,
            uiHidden,
            fanOpen,
            gearOpen,
            { fanOpen = it },
            { dragAnchorY = it },
            { uiTick++ },
            topPad,
            hdW,
            textInk,
            bg,
            sharpFilter,
            annotations,
            (searchOpen || searchQ.isNotBlank()),
            searchQ,
            allSelected,
            ttsCtrl.activeSentence,
            selClearTick,
            customToolbar,
            chapRange = chapRange
        ) { tgt ->
            if (isSqlFmt) {
                val maxS = (loaded?.pages?.lastIndex ?: 0)
                sqlSectionIdx = (tgt - 1).coerceIn(0, maxS)
                page = 1
            } else {
                page = tgt
            }
        }
        ReaderEdgeBrightness(prefs.leftHandUi, prefs, uiHidden, { dragAnchorY = it }, { uiTick++ })
        if (allSelected) Box(Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false)
                    val u = waitForUpOrCancellation()
                    if (u != null && (u.position - d.position).getDistance() < 24f) {
                        allSelected = false
                        selRect = null
                        selCopy = null
                        customToolbar.status = androidx.compose.ui.platform.TextToolbarStatus.Hidden
                    }
                }
            })
        if (bmOpen) Box(Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false)
                    val u = waitForUpOrCancellation()
                    if (u != null && (u.position - d.position).getDistance() < 24f) bmOpen = false
                }
            })
        val hudPage = if (isSqlFmt) (sqlSectionIdx + 1) else effPage
        val hudTotal = if (isSqlFmt) (loaded?.totalPages ?: 1).coerceAtLeast(hudPage) else effTotal
        val onHudPage: (Int) -> Unit = { np ->
            if (isSqlFmt) {
                val maxS = (loaded?.pages?.lastIndex ?: 0)
                sqlSectionIdx = (np - 1).coerceIn(0, maxS)
                page = 1
            } else onScopedPage(np)
        }
        ReaderHudChrome(
            book,
            db,
            prefs,
            { prefs = it },
            hudPage,
            hudTotal,
            onHudPage,
            uiAlpha,
            titleAlpha,
            uiHidden,
            { uiHidden = it },
            { uiTick++ },
            { dragAnchorY = it },
            fanOpen,
            { fanOpen = it },
            bmOpen,
            { bmOpen = it },
            searchOpen,
            {
                searchOpen = it
                if (!it) searchQ = ""
            },
            searchQ,
            { searchQ = it },
            gearOpen,
            { gearOpen = it },
            { showJump = it },
            zoomOn,
            { zoomOn = it },
            {
                zoomOn = false
                pageZoom = 1f
                panX = 0f
                panY = 0f
                curlAnimJob?.cancel()
                dragX = 0f
            },
            bookmarks,
            chapters,
            annotations,
            ttsPlaying,
            { ttsCtrl.toggle(curPage?.blocks) },
            ttsCtrl.voices,
            ttsCtrl.engines,
            ttsCtrl.enginePkg,
            { pkg: String ->
                ttsCtrl.setEnginePkg(pkg)
                ctx.getSharedPreferences("oleather_prefs", android.content.Context.MODE_PRIVATE)
                    .edit { putString("ttseng", pkg) }
                prefs = prefs.copy(ttsVoiceName = "")
            },
            listState,
            scrollState,
            ::handleBackAction,
            activePages = activeBook?.pages,
            onJumpHit = { pendingHitRatio = it },
            onTocJump = { tgt ->
                if (isSqlFmt) {
                    val maxS = (loaded?.pages?.lastIndex ?: 0)
                    sqlSectionIdx = (tgt - 1).coerceIn(0, maxS)
                    page = 1
                } else {
                    page = tgt
                    showZipRoot = false
                }
            },
            tocCurrentPage = hudPage,
            onAutoEnd = onSqlNextSection,
            onUiInteract = {
                uiInteracting = it
                if (!it) uiTick++
            })
        ReaderOverlays(
            book.uri,
            hudPage,
            hudTotal,
            onHudPage,
            db,
            annotations,
            pageZoom,
            panY,
            selRect,
            selCopy,
            allSelected,
            { allSelected = it },
            ttsPlaying,
            { ttsCtrl.jumpTo(it, curPage?.blocks) },
            curPage?.blocks?.mapNotNull {
                (it as? ContentBlock.Heading)?.label ?: (it as? ContentBlock.Paragraph)?.text
            }?.joinToString("\n\n").orEmpty(),
            {
                selClearTick++
                allSelected = false
                customToolbar.hide()
            },
            showJump,
            { showJump = false },
            prefs.bigUi
        )
        if (isNestedComic && showZipRoot) com.oleather.app.engine.NestedComicZipEngine.ZipRootView(
            book.title, zipChapters, page, prefs.bigUi, { ch ->
                loaded = null
                page = ch.startPage
                showZipRoot = false
            }, ::exitBook
        )
    }
}
