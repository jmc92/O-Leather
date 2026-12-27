package com.oleather.app.ui.reader

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.data.BookmarkEntity
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.MultiFormatEngine
import com.oleather.app.engine.ReflowPage
import com.oleather.app.engine.SearchHit
import com.oleather.app.engine.TocItem
import com.oleather.app.ui.components.BookSearchPopup
import com.oleather.app.ui.components.BookmarksTocPopover
import com.oleather.app.ui.components.GearDropdownSheet
import com.oleather.app.ui.components.LeatherEdgeScrollbar
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderFont
import com.oleather.app.ui.theme.ReaderMode
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.ReaderHudChrome(
    book: BookEntity,
    db: AppDatabase,
    prefs: ReaderPrefs,
    onPrefs: (ReaderPrefs) -> Unit,
    page: Int,
    total: Int,
    onPage: (Int) -> Unit,
    uiAlpha: Float,
    titleAlpha: Float,
    uiHidden: Boolean,
    onUiHidden: (Boolean) -> Unit,
    onUiTick: () -> Unit,
    onAnchorY: (Float) -> Unit,
    fanOpen: Boolean,
    onFanOpen: (Boolean) -> Unit,
    bmOpen: Boolean,
    onBmOpen: (Boolean) -> Unit,
    searchOpen: Boolean,
    onSearchOpen: (Boolean) -> Unit,
    searchQ: String,
    onSearchQ: (String) -> Unit,
    gearOpen: Boolean,
    onGearOpen: (Boolean) -> Unit,
    onShowJump: (Boolean) -> Unit,
    zoomOn: Boolean,
    onZoomOn: (Boolean) -> Unit,
    onResetZoom: () -> Unit,
    bookmarks: List<BookmarkEntity>,
    chapters: List<TocItem>,
    annotations: List<AnnotationEntity>,
    ttsPlaying: Boolean,
    toggleTts: () -> Unit,
    ttsVoices: List<String>,
    ttsEngines: List<Pair<String, String>>,
    ttsEnginePkg: String,
    onTtsEnginePkg: (String) -> Unit,
    listState: LazyListState,
    scrollState: ScrollState,
    onExitBook: () -> Unit,
    activePages: List<ReflowPage>? = null,
    onJumpHit: (Float) -> Unit = {},
    onTocJump: ((Int) -> Unit)? = null,
    tocCurrentPage: Int = page,
    onAutoEnd: (() -> Boolean)? = null,
    showNavArrows: Boolean = false,
    canNavBack: Boolean = false,
    canNavFwd: Boolean = false,
    onNavBack: () -> Unit = {},
    onNavFwd: () -> Unit = {},
    onUiInteract: (Boolean) -> Unit = {}
) {
    val lh = prefs.leftHandUi
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val livePrefs by rememberUpdatedState(prefs)
    var searchBusy by remember { mutableStateOf(false) }
    var searchHits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searchHitIdx by remember { mutableIntStateOf(-1) }
    if (bmOpen) Box(Modifier
        .fillMaxSize()
        .pointerInput(Unit) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                onAnchorY((down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                    onUiTick()
                    return@awaitEachGesture
                }
                val holdMs = (viewConfiguration.longPressTimeoutMillis * 0.75f).toLong()
                val twoInchesPx = minOf(320.dp.toPx(), size.height * 0.35f)
                val t0 = SystemClock.uptimeMillis()
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val dist = (ch.position - down.position).getDistance()
                    val dyAbs = kotlin.math.abs(ch.position.y - down.position.y)
                    if (dyAbs >= twoInchesPx) {
                        onBmOpen(false)
                        break
                    }
                    if (dist <= 18f && SystemClock.uptimeMillis() - t0 >= holdMs) {
                        ev.changes.forEach { it.consume() }
                        onBmOpen(false)
                        break
                    }
                }
            }
        })
    if (uiAlpha > 0.01f) {
        if (prefs.titleBanner && titleAlpha > 0.01f) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(top = LeatherColors.sysTopDp + 4.dp, start = 10.dp, end = 10.dp)
                    .height(if (prefs.bigUi) 42.dp else 34.dp)
                    .graphicsLayer(alpha = titleAlpha)
                    .stitchedBox(LeatherColors.LeatherDark, 8.dp)
                    .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onExitBook,
                    modifier = Modifier.size(if (prefs.bigUi) 32.dp else 26.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(if (prefs.bigUi) 20.dp else 16.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    book.title,
                    color = Color.White,
                    fontSize = if (prefs.bigUi) 15.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        val nxt = !searchOpen
                        onSearchOpen(nxt)
                        if (nxt) {
                            onFanOpen(false)
                            onBmOpen(false)
                        }
                    }, modifier = Modifier.size(if (prefs.bigUi) 32.dp else 26.dp)
                ) {
                    Icon(
                        Icons.Default.Search,
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(if (prefs.bigUi) 20.dp else 16.dp)
                    )
                }
            }
        }
        LeatherEdgeScrollbar(
            page - 1,
            total,
            { idx ->
                onUiTick()
                val tp = idx + 1
                onPage(tp)
                if (prefs.mode == ReaderMode.SCROLL) scope.launch {
                    listState.scrollToItem(
                        idx.coerceIn(
                            0, (total - 1).coerceAtLeast(0)
                        )
                    )
                }
            },
            Modifier
                .align(if (lh) Alignment.CenterEnd else Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = 92.dp, bottom = if (prefs.bigUi) 108.dp else 88.dp)
                .graphicsLayer(alpha = uiAlpha),
            prefs.bigUi,
            lh,
            onGrabChanged = onUiInteract
        )
        val bH = if (prefs.bigUi) 40.dp else 34.dp
        val bIc = if (prefs.bigUi) 19.dp else 16.dp
        Row(
            Modifier
                .align(if (lh) Alignment.BottomEnd else Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .then(if (prefs.bigUi) Modifier.fillMaxWidth() else Modifier)
                .padding(
                    start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp + LeatherColors.sysBotDp
                )
                .graphicsLayer(alpha = uiAlpha),
            horizontalArrangement = if (prefs.bigUi) Arrangement.SpaceBetween else Arrangement.spacedBy(
                4.dp
            ),
            verticalAlignment = Alignment.Bottom
        ) {
            val items = listOf<@Composable () -> Unit>({
                if (showNavArrows) {
                    androidx.compose.foundation.layout.Column(
                        horizontalAlignment = if (lh) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(
                                Modifier
                                    .size(bH, if (prefs.bigUi) 32.dp else 28.dp)
                                    .graphicsLayer(alpha = if (canNavBack) 1f else 0.42f)
                                    .stitchedBox(LeatherColors.LeatherDark, 9.dp)
                                    .clickable(enabled = canNavBack) {
                                        onUiTick()
                                        onNavBack()
                                    }, contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    null,
                                    tint = Color.White,
                                    modifier = Modifier.size(bIc)
                                )
                            }
                            Box(
                                Modifier
                                    .size(bH, if (prefs.bigUi) 32.dp else 28.dp)
                                    .graphicsLayer(alpha = if (canNavFwd) 1f else 0.42f)
                                    .stitchedBox(LeatherColors.LeatherDark, 9.dp)
                                    .clickable(enabled = canNavFwd) {
                                        onUiTick()
                                        onNavFwd()
                                    }, contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    null,
                                    tint = Color.White,
                                    modifier = Modifier.size(bIc)
                                )
                            }
                        }
                        StitchedPill(
                            "Page $page / $total", false, { onShowJump(true) }, Modifier.height(bH)
                        )
                    }
                } else StitchedPill(
                    "Page $page / $total", false, { onShowJump(true) }, Modifier.height(bH)
                )
            }, {
                StitchedPill(
                    "A-",
                    false,
                    { onPrefs(prefs.copy(fontSize = (prefs.fontSize - 2f).coerceAtLeast(12f))) },
                    Modifier.height(bH)
                )
            }, {
                StitchedPill(
                    "A+",
                    false,
                    { onPrefs(prefs.copy(fontSize = (prefs.fontSize + 2f).coerceAtMost(if (prefs.font == ReaderFont.CLEAR) 38f else 36f))) },
                    Modifier.height(bH)
                )
            }, {
                Box(
                    Modifier
                        .size(bH, bH)
                        .stitchedBox(
                            if (zoomOn) LeatherColors.LeatherActive else LeatherColors.LeatherDark,
                            10.dp
                        )
                        .then(
                            if (zoomOn) Modifier.border(
                                1.dp, Color.Black, RoundedCornerShape(10.dp)
                            ) else Modifier
                        )
                        .combinedClickable(onClick = {
                            val nxt = !zoomOn
                            onZoomOn(nxt)
                            if (nxt) {
                                val sp = ctx.getSharedPreferences("oleather_prefs", 0)
                                if (!sp.getBoolean("zoom_tip_shown", false)) {
                                    sp.edit { putBoolean("zoom_tip_shown", true) }
                                    android.widget.Toast.makeText(
                                        ctx,
                                        "Tip: Long-press Zoom to reset to 100%",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }, onLongClick = {
                            onResetZoom()
                            android.widget.Toast.makeText(
                                ctx, "Zoom reset (100%)", android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }), contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Search,
                        null,
                        tint = if (zoomOn) LeatherColors.GoldTan else Color.White,
                        modifier = Modifier.size(bIc)
                    )
                }
            }, {
                Box(
                    Modifier
                        .size(bH, bH)
                        .stitchedBox(
                            if (bmOpen) LeatherColors.LeatherActive else LeatherColors.LeatherDark,
                            10.dp
                        )
                        .then(
                            if (bmOpen) Modifier.border(
                                1.dp, Color.Black, RoundedCornerShape(10.dp)
                            ) else Modifier
                        )
                        .clickable {
                            val nxt = !bmOpen
                            onBmOpen(nxt)
                            if (nxt) onFanOpen(false)
                        }, contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (bookmarks.any { it.page == page }) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        null,
                        tint = if (bmOpen && bookmarks.any { it.page == page }) LeatherColors.GoldTan else Color.White,
                        modifier = Modifier.size(bIc)
                    )
                }
            })
            (if (lh) items.asReversed() else items).forEach { it() }
        }
        val bmSp = remember(ctx) { ctx.getSharedPreferences("bm_anchors", 0) }
        val dispBms = remember(bmOpen, bookmarks, activePages, total) {
            if (!bmOpen || activePages.isNullOrEmpty() || total <= 0) bookmarks else resolveAnchoredBookmarks(
                bookmarks, book.uri, bmSp, buildPageTextIndex(activePages), total
            )
        }
        val dispAnns = remember(bmOpen, annotations, activePages, total) {
            if (!bmOpen || activePages.isNullOrEmpty() || total <= 0) annotations else resolveAnchoredAnnotations(
                annotations, buildPageTextIndex(activePages), total
            )
        }
        BookmarksTocPopover(
            bmOpen,
            tocCurrentPage,
            total,
            dispBms,
            chapters,
            dispAnns,
            { (onTocJump ?: onPage)(it) },
            { lbl ->
                scope.launch(Dispatchers.IO) {
                    val ts = System.currentTimeMillis()
                    val pgTx =
                        activePages?.firstOrNull { it.pageNumber == page }?.blocks?.joinToString(" ") {
                            when (it) {
                                is ContentBlock.Heading -> it.label
                                is ContentBlock.Paragraph -> it.text
                                else -> ""
                            }
                        }?.replace("\n", " ")?.trim()?.take(48).orEmpty()
                    val rat = page.toFloat() / total.coerceAtLeast(1)
                    bmSp.edit { putString("${book.uri}|$ts", "$rat|$pgTx") }
                    db.bookmarkDao().insert(
                        BookmarkEntity(
                            bookUri = book.uri, page = page, label = lbl, createdAt = ts
                        )
                    )
                }
            },
            { bm -> scope.launch(Dispatchers.IO) { db.bookmarkDao().update(bm) } },
            { bm -> scope.launch(Dispatchers.IO) { db.bookmarkDao().delete(bm) } },
            { ann -> scope.launch(Dispatchers.IO) { db.annotationDao().update(ann) } },
            { ann -> scope.launch(Dispatchers.IO) { db.annotationDao().delete(ann) } },
            { onBmOpen(false) },
            if (prefs.bigUi) Modifier
                .align(if (lh) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(
                    start = if (lh) 14.dp else 0.dp,
                    end = if (lh) 0.dp else 14.dp,
                    bottom = 148.dp + LeatherColors.sysBotDp
                ) else Modifier
                .align(if (lh) Alignment.BottomEnd else Alignment.BottomStart)
                .padding(
                    start = if (lh) 0.dp else 14.dp,
                    end = if (lh) 14.dp else 0.dp,
                    bottom = 60.dp + LeatherColors.sysBotDp
                ),
            prefs.bigUi
        )
        RadialQuickFan(
            fanOpen,
            {
                val nxt = !fanOpen
                onFanOpen(nxt)
                if (nxt) {
                    onBmOpen(false)
                    onSearchOpen(false)
                }
            },
            prefs.fanSlots,
            prefs.theme,
            { onPrefs(prefs.copy(theme = it)) },
            prefs.font,
            { onPrefs(prefs.copy(font = it)) },
            prefs.lineSpacing,
            { onPrefs(prefs.copy(lineSpacing = it)) },
            { dl ->
                val nxtM = if (dl <= -90) 14 else (prefs.marginDp + dl).coerceIn(6, 48)
                onPrefs(prefs.copy(marginDp = nxtM, dynamicFill = false))
            },
            prefs.beforeReflow,
            { onPrefs(livePrefs.copy(beforeReflow = it)) },
            ttsPlaying,
            toggleTts,
            { onPrefs(prefs.copy(contrastFix = !prefs.contrastFix)) },
            prefs.orientation,
            { onPrefs(prefs.copy(orientation = it)) },
            {
                onFanOpen(false)
                onGearOpen(true)
            },
            bigUi = prefs.bigUi,
            onBigUi = { onPrefs(prefs.copy(bigUi = it)) },
            advancedReflow = prefs.advancedReflow,
            onAdvancedReflow = { onPrefs(livePrefs.copy(advancedReflow = it)) },
            modifier = Modifier
                .align(if (lh) Alignment.BottomStart else Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .graphicsLayer(alpha = uiAlpha),
            leftHand = lh,
            showReflow = book.format.equals("PDF", true),
            onReflowMode = { r, a ->
                onPrefs(
                    livePrefs.copy(
                        beforeReflow = r, advancedReflow = a
                    )
                )
            })
    }
    var isNestedZip by remember(book.uri) { mutableStateOf(false) }
    LaunchedEffect(book.uri, book.format) {
        isNestedZip = book.format.equals("ZIP", true) && withContext(Dispatchers.IO) {
            com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(ctx, book.uri.toUri())
        }
    }
    val isFixedSearch =
        book.format.uppercase() in setOf("PDF", "DJVU", "CBZ", "CB7", "CBR") || isNestedZip

    fun runBookSearch() {
        val q = searchQ.trim()
        if (q.isEmpty()) return
        if (!isFixedSearch) {
            if (!activePages.isNullOrEmpty()) {
                searchBusy = true
                scope.launch {
                    val res = withContext(Dispatchers.Default) { scanActivePages(activePages, q) }
                    searchHits = res
                    searchHitIdx = -1
                    searchBusy = false
                }
            } else {
                searchBusy = false
            }
            return
        }
        searchBusy = true
        scope.launch {
            val res =
                withContext(Dispatchers.IO) { MultiFormatEngine.searchAllOccurrences(ctx, book, q) }
            searchHits = res
            searchHitIdx = -1
            searchBusy = false
        }
    }
    LaunchedEffect(activePages) {
        val q = searchQ.trim()
        if (q.isNotEmpty() && !activePages.isNullOrEmpty() && !isFixedSearch) {
            searchHits = withContext(Dispatchers.Default) { scanActivePages(activePages, q) }
            searchBusy = false
        }
    }
    fun jumpHit(idx: Int) {
        val h = searchHits.getOrNull(idx) ?: return
        searchHitIdx = idx
        onJumpHit(h.ratio)
        (onTocJump ?: onPage)(h.page)
    }
    BookSearchPopup(
        searchOpen,
        searchQ,
        onSearchQ,
        { runBookSearch() },
        searchBusy,
        searchHits,
        searchHitIdx,
        {
            if (searchHits.isNotEmpty()) {
                val nxt =
                    if (searchHitIdx >= 0) (searchHitIdx + 1) % searchHits.size else (searchHits.indexOfFirst { it.page >= page }
                        .takeIf { it >= 0 } ?: 0)
                jumpHit(nxt)
            }
        },
        { jumpHit(it) },
        { onSearchOpen(false) },
        Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(top = LeatherColors.sysTopDp + (if (prefs.bigUi) 52.dp else 44.dp)),
        prefs.bigUi
    )
    GearDropdownSheet(
        gearOpen,
        { onGearOpen(false) },
        livePrefs,
        { nxt ->
            onPrefs(nxt)
            if (!nxt.autoHideUi) onUiHidden(false) else if (nxt.autoHideUi != prefs.autoHideUi) onUiTick()
        },
        ttsPlaying,
        toggleTts,
        ttsVoices,
        ttsEngines,
        ttsEnginePkg,
        { pkg ->
            onTtsEnginePkg(pkg)
            onPrefs(livePrefs.copy(ttsVoiceName = ""))
        },
        { onPrefs(PrefsStore.loadBook(ctx, book.uri)) },
        showReflow = book.format.equals("PDF", true),
        showPageMode = book.format.uppercase() !in setOf("MHTML", "MHT")
    )
    ReaderMusicianOverlay(
        prefs,
        onPrefs,
        page,
        total,
        onPage,
        listState,
        scrollState,
        searchOpen,
        gearOpen,
        titleAlpha,
        onAutoEnd = onAutoEnd
    )
}
