package com.oleather.app.ui.reader

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.util.Base64
import android.view.ActionMode
import android.view.GestureDetector
import android.view.Menu
import android.view.MenuInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.get
import androidx.core.view.size
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.ReflowPage
import com.oleather.app.engine.TtsPlaybackService
import com.oleather.app.ui.theme.CustomFontStore
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderFont
import com.oleather.app.ui.theme.ReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.charset.Charset
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val LOCAL_HOST = "mhtml-local.invalid"
private const val LOCAL_ORIGIN = "https://mhtml-local.invalid"

private data class SandboxAsset(
    val file: File,
    val mime: String,
    val charset: String,
    val loc: String = "",
    val rewritten: Boolean = false,
    val cte: String = "",
    val startByte: Long = -1L,
    val endByte: Long = -1L
)

private data class OfflineMhtmlBundle(
    val srcUri: Uri,
    val dir: File,
    val assets: MutableMap<String, SandboxAsset>,
    val urlAliases: Map<String, String> = emptyMap(),
    var activeSubSeg: String? = null
)

@Composable
fun MhtmlViewer(book: BookEntity, db: AppDatabase, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val annotations by db.annotationDao().observeForBook(book.uri).collectAsState(emptyList())
    val bookmarks by db.bookmarkDao().observeForBook(book.uri).collectAsState(emptyList())
    var bundle by remember(book.uri) { mutableStateOf<OfflineMhtmlBundle?>(null) }
    var prefs by remember(book.uri) { mutableStateOf(PrefsStore.loadBook(ctx, book.uri)) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQ by remember(book.uri) { mutableStateOf("") }
    var fanOpen by remember { mutableStateOf(false) }
    var gearOpen by remember { mutableStateOf(false) }
    var zoomOn by remember(book.uri) { mutableStateOf(false) }
    var bmOpen by remember { mutableStateOf(false) }
    var showJump by remember { mutableStateOf(false) }
    var uiHidden by remember { mutableStateOf(false) }
    var uiTick by remember { mutableIntStateOf(0) }
    var titleShow by remember { mutableStateOf(true) }
    var curPage by remember(book.uri) { mutableIntStateOf(1) }
    var totPages by remember(book.uri) { mutableIntStateOf(1) }
    var selText by remember { mutableStateOf<String?>(null) }
    var webRef by remember { mutableStateOf<WebView?>(null) }
    var renderKey by remember(book.uri) { mutableIntStateOf(0) }
    var ttsPlaying by remember(book.uri) { mutableStateOf(TtsPlaybackService.playing.value && TtsPlaybackService.book?.uri == book.uri) }
    var ttsPages by remember(book.uri) { mutableStateOf<List<ReflowPage>>(emptyList()) }
    var styledTick by remember(book.uri) { mutableIntStateOf(0) }
    var activeSeg by remember(book.uri) { mutableStateOf("styled.html") }
    var canNavBack by remember(book.uri) { mutableStateOf(false) }
    var canNavFwd by remember(book.uri) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()

    LaunchedEffect(uiHidden) { LeatherColors.immersiveHidden = uiHidden }
    DisposableEffect(Unit) { onDispose { LeatherColors.immersiveHidden = false } }
    LaunchedEffect(
        prefs.autoHideUi, uiTick, fanOpen, gearOpen, searchOpen, bmOpen, showJump, selText
    ) {
        if (!prefs.autoHideUi) {
            uiHidden = false
            return@LaunchedEffect
        }
        if (fanOpen || gearOpen || searchOpen || bmOpen || showJump || selText != null) return@LaunchedEffect
        delay(7.seconds)
        uiHidden = true
    }
    LaunchedEffect(prefs.titleBanner) { if (prefs.titleBanner) titleShow = true }

    val uiAlpha by animateFloatAsState(if (uiHidden) 0f else 1f, tween(220), label = "mua")
    val titleAlpha by animateFloatAsState(
        if (prefs.titleBanner && titleShow && !uiHidden) 1f else 0f, tween(200), label = "mta"
    )
    val vis = rememberReaderVisualFilters(prefs, 1f)
    val topCssDp =
        LeatherColors.sysTopDp.value.toInt() + (if (prefs.titleBanner && (!uiHidden || prefs.musicianMode)) (if (prefs.bigUi) 48 else 40) else 0) + (if (searchOpen) 44 else if (prefs.musicianMode) 46 else 0)
    val botCssDp = LeatherColors.sysBotDp.value.toInt() + (if (prefs.bigUi) 128 else 68)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val chromePx = ((topCssDp + botCssDp) * density).toInt()
    val liveChromePx by rememberUpdatedState(chromePx)

    LaunchedEffect(bundle, activeSeg, ttsPlaying) {
        if (!ttsPlaying) return@LaunchedEffect
        val key = if (activeSeg == "styled.html") "index.html" else activeSeg
        val f = bundle?.assets?.get(key)?.file ?: bundle?.assets?.get("index.html")?.file
        ?: return@LaunchedEffect
        ttsPages = withContext(Dispatchers.IO) {
            runCatching {
                if (!f.exists()) emptyList() else {
                    val paras = Jsoup.parse(f.readText(Charsets.UTF_8).take(1_500_000))
                        .select("p,h1,h2,h3,h4,li,blockquote,td")
                        .map { it.text().trim() }
                        .filter { it.length >= 2 }
                        .distinct()
                        .take(1200)
                        .map { ContentBlock.Paragraph(it) }
                    if (paras.isNotEmpty()) listOf(ReflowPage(1, paras)) else emptyList()
                }
            }.getOrDefault(emptyList())
        }
    }
    LaunchedEffect(
        bundle,
        prefs.theme,
        prefs.font,
        prefs.lineSpacing,
        prefs.marginDp,
        prefs.contrastFix,
        prefs.fontColorArgb,
        prefs.linkColorArgb,
        topCssDp,
        botCssDp
    ) {
        val b = bundle ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                writeStyledMhtml(b, prefs, topCssDp, botCssDp, activeSeg)
            }
        }
        styledTick++
    }

    val ttsCtrl = rememberReaderTts(
        book,
        db,
        prefs,
        curPage,
        totPages,
        {},
        ttsPlaying,
        { ttsPlaying = it },
        { selText = null },
        ttsPages
    )
    LaunchedEffect(book.uri, prefs) { PrefsStore.saveBook(ctx, book.uri, prefs) }
    LaunchedEffect(prefs.orientation) {
        (ctx as? Activity)?.requestedOrientation = when (prefs.orientation) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(prefs.keepAwake, ttsPlaying) {
        val w = (ctx as? Activity)?.window ?: return@LaunchedEffect
        if (prefs.keepAwake || ttsPlaying) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun calcStepPx(vh: Int): Int =
        (vh - liveChromePx).coerceAtLeast((vh * 0.45f).toInt().coerceAtLeast(1))

    fun syncPageMetrics(w: WebView, scrollYPos: Int) {
        val vh = w.height.coerceAtLeast(1)
        val ch = (w.contentHeight * w.scale).toInt().coerceAtLeast(vh)
        val maxY = (ch - vh).coerceAtLeast(0)
        val step = calcStepPx(vh)
        totPages = if (maxY == 0) 1 else ((maxY + step - 1) / step + 1)
        curPage = if (maxY == 0) 1 else ((scrollYPos + step / 2) / step + 1).coerceIn(1, totPages)
    }

    fun jumpToPage(tp: Int) {
        val w = webRef ?: return
        val vh = w.height.coerceAtLeast(1)
        val maxY = ((w.contentHeight * w.scale).toInt() - vh).coerceAtLeast(0)
        val step = calcStepPx(vh)
        val targetY = if (tp >= totPages) maxY else ((tp - 1) * step).coerceIn(0, maxY)
        w.scrollTo(0, targetY)
    }

    BackHandler {
        when {
            showJump -> showJump = false
            gearOpen -> gearOpen = false
            bmOpen -> bmOpen = false
            searchOpen -> {
                searchOpen = false
                searchQ = ""
                webRef?.clearMatches()
            }

            fanOpen -> fanOpen = false
            selText != null -> {
                selText = null
                webRef?.clearFocus()
            }

            webRef?.canGoBack() == true -> webRef?.goBack()
            else -> onBack()
        }
    }

    var initRestored by remember(book.uri) { mutableStateOf(false) }
    var pendingRestorePage by remember(book.uri) { mutableIntStateOf(1) }
    var initRestoreRunnable by remember(book.uri) { mutableStateOf<Runnable?>(null) }
    LaunchedEffect(book.uri) {
        val sp = withContext(Dispatchers.IO) { db.bookDao().getSavedPage(book.uri) }
        val startPg = if (sp != null && sp >= 1) sp else book.currentPage.coerceAtLeast(1)
        pendingRestorePage = startPg
        bundle = withContext(Dispatchers.IO) {
            unpackMhtmlToSandbox(
                ctx, book.uri.toUri(), prefs, topCssDp, botCssDp
            )
        }
        curPage = startPg
    }
    LaunchedEffect(book.uri, curPage, totPages, initRestored) {
        if (initRestored && curPage >= 1) {
            delay(400.milliseconds)
            withContext(Dispatchers.IO) {
                db.bookDao().updateProgress(
                    book.uri, curPage, totPages.coerceAtLeast(curPage), System.currentTimeMillis()
                )
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(vis.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        val loaded = bundle
        if (loaded == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LeatherColors.LeatherDark)
            }
        } else androidx.compose.runtime.key(renderKey) {
            AndroidView(
                factory = { c ->
                val gd = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        uiHidden = !uiHidden
                        if (!uiHidden) uiTick++
                        return true
                    }
                })
                object : WebView(c) {
                    override fun startActionMode(
                        callback: ActionMode.Callback?, type: Int
                    ): ActionMode? = startHiddenWebActionMode(
                        this,
                        callback,
                        { selText = it },
                        { selText = null })

                    override fun performClick(): Boolean {
                        super.performClick()
                        return true
                    }

                    override fun onTouchEvent(event: MotionEvent): Boolean {
                        gd.onTouchEvent(event)
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) uiTick++
                        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                        return super.onTouchEvent(event)
                    }

                }.apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setOnScrollChangeListener { _, _, sy, _, _ -> syncPageMetrics(this, sy) }
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.javaScriptEnabled = false
                    settings.domStorageEnabled = false
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.textZoom = ((prefs.fontSize / 16f) * 100f).toInt().coerceIn(60, 240)
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?, request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val u = request?.url ?: return blockedResp()
                            val sch = u.scheme?.lowercase().orEmpty()
                            if (sch == "data" || sch == "about") return null
                            if (u.host.equals(LOCAL_HOST, true)) {
                                val seg = u.lastPathSegment.orEmpty()
                                if (seg == "papyrus_tile") {
                                    return runCatching {
                                        WebResourceResponse(
                                            "image/jpeg",
                                            "UTF-8",
                                            ByteArrayInputStream(ByteArrayOutputStream().also {
                                                android.graphics.BitmapFactory.decodeResource(
                                                    context.resources,
                                                    com.oleather.app.R.drawable.papyrus_tile
                                                ).compress(
                                                    android.graphics.Bitmap.CompressFormat.JPEG,
                                                    90,
                                                    it
                                                )
                                            }.toByteArray())
                                        )
                                    }.getOrElse { blockedResp() }
                                }
                                if (seg == "custom_font") {
                                    val cf = CustomFontStore.activeFile
                                    if (cf != null && cf.exists()) {
                                        return runCatching {
                                            WebResourceResponse(
                                                "font/ttf", "UTF-8", FileInputStream(cf)
                                            )
                                        }.getOrElse { blockedResp() }
                                    }
                                }
                                if (seg == "styled.html" || seg.isEmpty()) {
                                    val sf = File(
                                        loaded.dir, "styled.html"
                                    ).let { if (it.exists()) it else loaded.assets["index.html"]?.file }
                                    if (sf != null && sf.exists()) {
                                        return runCatching {
                                            WebResourceResponse(
                                                "text/html", "UTF-8", FileInputStream(sf)
                                            )
                                        }.getOrElse { blockedResp() }
                                    }
                                }
                                val hit = loaded.assets[seg]
                                if (hit != null) {
                                    val sf = if (hit.mime == "text/html") prepareSubHtml(
                                        context, loaded, seg, hit, prefs, topCssDp, botCssDp
                                    ) else hit.file
                                    if (sf.exists()) return runCatching {
                                        WebResourceResponse(
                                            hit.mime, "UTF-8", FileInputStream(sf)
                                        )
                                    }.getOrElse { blockedResp() }
                                }
                            }
                            return blockedResp()
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            val w = view ?: return
                            canNavBack = w.canGoBack()
                            canNavFwd = w.canGoForward()
                            val seg =
                                url?.let { runCatching { it.toUri().lastPathSegment }.getOrNull() }
                                    .orEmpty()
                            activeSeg =
                                if (seg.isEmpty() || seg == "index.html") "styled.html" else seg

                            if (!initRestored && activeSeg == "styled.html") {
                                val restorePg = pendingRestorePage
                                initRestoreRunnable?.let {
                                    w.removeCallbacks(
                                        it
                                    )
                                }
                                val r = Runnable {
                                    if (webRef !== w) return@Runnable
                                    syncPageMetrics(w, w.scrollY)
                                    if (restorePg > 1) jumpToPage(restorePg)
                                    syncPageMetrics(w, w.scrollY)
                                    initRestored = true
                                }
                                initRestoreRunnable = r
                                w.postDelayed(r, 60L)
                            } else {
                                syncPageMetrics(w, w.scrollY)
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?, detail: RenderProcessGoneDetail?
                        ): Boolean {
                            runCatching { view?.destroy() }
                            webRef = null
                            renderKey++
                            return true
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?, request: WebResourceRequest?
                        ): Boolean {
                            val u = request?.url ?: return true
                            val raw = u.toString()
                            val frag = u.encodedFragment
                            val seg = u.lastPathSegment.orEmpty()
                            val isRoot = u.path == "/asset/index.html"
                            val isSub =
                                !isRoot && u.path?.startsWith("/asset/") == true && loaded.assets.containsKey(
                                    seg
                                )
                            val curBase =
                                if (activeSeg == "styled.html") LOCAL_ORIGIN else "${LOCAL_ORIGIN}/asset/$activeSeg"
                            val base =
                                if (raw.startsWith('#')) curBase else if (isSub) "${LOCAL_ORIGIN}/asset/$seg" else LOCAL_ORIGIN
                            if (raw.startsWith('#') || (u.host.equals(
                                    LOCAL_HOST, true
                                ) && !frag.isNullOrEmpty())
                            ) {
                                val fVal =
                                    if (raw.startsWith('#')) raw.substring(1) else frag.orEmpty()
                                view?.apply {
                                    loadUrl("$base#$fVal")
                                    postDelayed({
                                        if (webRef === this) syncPageMetrics(
                                            this,
                                            scrollY
                                        )
                                    }, 120L)
                                }
                            } else if (u.host.equals(LOCAL_HOST, true) && isRoot) {
                                view?.loadUrl(LOCAL_ORIGIN)
                            } else if (u.host.equals(LOCAL_HOST, true) && isSub) {
                                view?.loadUrl(raw)
                            }
                            return true
                        }
                    }
                    loadUrl(LOCAL_ORIGIN)
                    webRef = this
                }
            }, update = { wv ->
                val tick = styledTick
                wv.settings.setSupportZoom(zoomOn)
                wv.settings.builtInZoomControls = zoomOn
                wv.settings.textZoom = ((prefs.fontSize / 16f) * 100f).toInt().coerceIn(60, 240)
                if (tick > 0 && wv.tag != tick) {
                    wv.tag = tick
                    wv.loadUrl(if (activeSeg == "styled.html") LOCAL_ORIGIN else "${LOCAL_ORIGIN}/asset/$activeSeg")
                }
            }, modifier = Modifier.fillMaxSize()
            )
        }
        ReaderHudChrome(
            book,
            db,
            prefs,
            { prefs = it },
            curPage,
            totPages,
            { jumpToPage(it) },
            uiAlpha,
            titleAlpha,
            uiHidden,
            { uiHidden = it },
            { uiTick++ },
            {},
            fanOpen,
            { fanOpen = it },
            bmOpen,
            { bmOpen = it },
            searchOpen,
            {
                searchOpen = it
                if (!it) webRef?.clearMatches()
            },
            searchQ,
            {
                searchQ = it
                val q = it.trim()
                if (q.isNotEmpty()) webRef?.findAllAsync(q) else webRef?.clearMatches()
            },
            gearOpen,
            { gearOpen = it },
            { showJump = it },
            zoomOn,
            {
                zoomOn = it
                webRef?.let { w ->
                    w.settings.setSupportZoom(it)
                    w.settings.builtInZoomControls = it
                }
            },
            {
                zoomOn = false
                prefs = prefs.copy(fontSize = 16f)
                webRef?.let { w ->
                    w.settings.textZoom = 100
                    while (w.canZoomOut()) {
                        if (!w.zoomOut()) break
                    }
                }
                Toast.makeText(ctx, "Zoom reset (100%)", Toast.LENGTH_SHORT).show()
            },
            bookmarks,
            emptyList(),
            annotations,
            ttsPlaying,
            { ttsCtrl.toggle(ttsPages.firstOrNull()?.blocks) },
            ttsCtrl.voices,
            ttsCtrl.engines,
            ttsCtrl.enginePkg,
            { pkg ->
                ttsCtrl.setEnginePkg(pkg)
                prefs = prefs.copy(ttsVoiceName = "")
            },
            listState,
            scrollState,
            onBack,
            ttsPages,
            showNavArrows = true,
            canNavBack = canNavBack,
            canNavFwd = canNavFwd,
            onNavBack = { webRef?.goBack() },
            onNavFwd = { webRef?.goForward() })
        ReaderOverlays(
            book.uri,
            curPage,
            totPages,
            { jumpToPage(it) },
            db,
            annotations,
            1f,
            0f,
            if (selText != null) Rect(120f, 180f, 360f, 220f) else null,
            selText?.let { { Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show() } },
            false,
            {},
            ttsPlaying,
            { qt -> ttsCtrl.jumpTo(qt, ttsPages.firstOrNull()?.blocks) },
            selText.orEmpty(),
            {
                selText = null
                webRef?.clearFocus()
            },
            showJump,
            { showJump = false },
            prefs.bigUi
        )
        ReaderMusicianOverlay(
            prefs,
            { prefs = it },
            curPage,
            totPages,
            { jumpToPage(it) },
            listState,
            scrollState,
            searchOpen,
            gearOpen,
            titleAlpha
        )
    }
    DisposableEffect(book.uri) {
        onDispose {
            initRestoreRunnable?.let { webRef?.removeCallbacks(it) }
            initRestoreRunnable = null
            webRef?.destroy()
            webRef = null
            // keep mhtml_sandbox cached
            (ctx as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

private fun blockedResp() = WebResourceResponse(
    "text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))
)

private fun startHiddenWebActionMode(
    wv: WebView, cb: ActionMode.Callback?, onSel: (String) -> Unit, onClear: () -> Unit
): ActionMode? {
    if (cb == null) return null
    val mode = object : ActionMode() {
        private val menuObj = PopupMenu(wv.context, wv).menu
        override fun setTitle(title: CharSequence?) {}
        override fun setTitle(resId: Int) {}
        override fun setSubtitle(title: CharSequence?) {}
        override fun setSubtitle(resId: Int) {}
        override fun setCustomView(view: View?) {}
        override fun invalidate() {
            cb.onPrepareActionMode(this, menuObj)
        }

        override fun finish() {
            cb.onDestroyActionMode(this)
            onClear()
        }

        override fun getMenu(): Menu = menuObj
        override fun getTitle(): CharSequence? = null
        override fun getSubtitle(): CharSequence? = null
        override fun getCustomView(): View? = null
        override fun getMenuInflater(): MenuInflater = MenuInflater(wv.context)
    }
    if (!cb.onCreateActionMode(mode, mode.menu)) return null
    cb.onPrepareActionMode(mode, mode.menu)
    val copyItem = (0 until mode.menu.size).map { mode.menu[it] }
        .firstOrNull { it.title?.toString()?.contains("Copy", true) == true }
    if (copyItem != null) {
        cb.onActionItemClicked(mode, copyItem)
        val cm = wv.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val txt = runCatching {
            cm?.primaryClip?.getItemAt(0)?.coerceToText(wv.context)?.toString()?.trim()
        }.getOrNull().orEmpty()
        if (txt.length >= 2) onSel(txt)
    }
    return mode
}

private fun decodeQpLine(line: ByteArray, len: Int, out: OutputStream) {
    var end = len
    while (end > 0 && (line[end - 1].toInt() == 13 || line[end - 1].toInt() == 10)) end--
    val softBreak = end > 0 && line[end - 1].toInt() == 61
    if (softBreak) end--
    var i = 0
    while (i < end) {
        val b = line[i].toInt() and 0xFF
        if (b == 61 && i + 2 < end) {
            val hi = Character.digit((line[i + 1].toInt() and 0xFF).toChar(), 16)
            val lo = Character.digit((line[i + 2].toInt() and 0xFF).toChar(), 16)
            if (hi >= 0 && lo >= 0) {
                out.write((hi shl 4) or lo)
                i += 3
                continue
            }
        }
        out.write(b)
        i++
    }
    if (!softBreak) out.write(10)
}

private data class StreamPart(
    val id: String,
    val ct: String,
    val cs: String,
    val loc: String,
    val cid: String,
    val file: File,
    val cte: String = "",
    val startByte: Long = -1L,
    val endByte: Long = -1L
)

private fun rewriteMhtmlUrls(src: String, baseLoc: String, aliases: Map<String, String>): String {
    if (aliases.isEmpty() || src.isEmpty()) return src
    fun lkp(rawRef: String): String? {
        val r = rawRef.trim()
        if (r.isEmpty() || r.startsWith("data:", true) || r.startsWith('#')) return null
        val res = runCatching {
            if (baseLoc.isNotEmpty()) java.net.URI(baseLoc).resolve(r).toString() else r
        }.getOrDefault(r)
        return aliases[res] ?: aliases[r] ?: aliases[r.trimStart('/')]
    }

    val sb = StringBuilder(src.length + 1024)
    var i = 0
    val n = src.length
    while (i < n) {
        val c = src[i]
        if ((c == 'u' || c == 'U') && src.regionMatches(i, "url" + 40.toChar(), 0, 4, true)) {
            var j = i + 4
            while (j < n && src[j].isWhitespace()) j++
            val q = if (j < n && (src[j].code == 34 || src[j].code == 39)) src[j++] else '\u0000'
            val st = j
            while (j < n && src[j].code != 41 && src[j] != q && src[j] != '\n') j++
            val hit = if (j < n && j > st) lkp(src.substring(st, j)) else null
            if (hit != null) {
                sb.append("url").append(40.toChar()).append(hit).append(41.toChar())
                if (q != '\u0000' && j < n && src[j] == q) j++
                if (j < n && src[j].code == 41) j++
                i = j
                continue
            }
        }
        sb.append(c)
        i++
    }
    val s1 = sb.toString()
    sb.setLength(0)
    i = 0
    val n2 = s1.length
    while (i < n2) {
        val c = s1[i]
        val prevOk = i == 0 || s1[i - 1].isWhitespace()
        val kw = when {
            !prevOk -> 0
            (c == 's' || c == 'S') && s1.regionMatches(i, "src", 0, 3, true) -> 3
            (c == 'h' || c == 'H') && s1.regionMatches(i, "href", 0, 4, true) -> 4
            (c == 'd' || c == 'D') && s1.regionMatches(i, "data", 0, 4, true) -> 4
            (c == 'p' || c == 'P') && s1.regionMatches(i, "poster", 0, 6, true) -> 6
            (c == 'x' || c == 'X') && s1.regionMatches(i, "xlink:href", 0, 10, true) -> 10
            else -> 0
        }
        if (kw > 0) {
            var j = i + kw
            while (j < n2 && s1[j].isWhitespace()) j++
            if (j < n2 && s1[j] == '=') {
                j++
                while (j < n2 && s1[j].isWhitespace()) j++
                val q = if (j < n2 && (s1[j].code == 34 || s1[j].code == 39)) s1[j++] else '\u0000'
                val st = j
                while (j < n2 && s1[j] != q && (q != '\u0000' || (!s1[j].isWhitespace() && s1[j] != '>')) && s1[j] != '\n') j++
                val hit = if (j > st) lkp(s1.substring(st, j)) else null
                if (hit != null) {
                    sb.append(s1, i, st).append(hit)
                    i = j
                    continue
                }
            }
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

private fun readBoundedText(f: File, cs: Charset, maxChars: Int): String {
    if (!f.exists()) return ""
    java.io.InputStreamReader(FileInputStream(f), cs).use { r ->
        val sb = StringBuilder(minOf(f.length().toInt().coerceAtLeast(1024), maxChars))
        val buf = CharArray(16384)
        while (sb.length < maxChars) {
            val n = r.read(
                buf, 0, minOf(buf.size, maxChars - sb.length)
            )
            if (n < 0) break
            sb.appendRange(
                buf, 0, n
            )
        }
        return sb.toString()
    }
}

private fun trimMhtmlSandbox(cacheDir: File, keepName: String) {
    val dirs = File(cacheDir, "mhtml_sandbox").listFiles()
        ?.filter { it.isDirectory }
        ?.sortedBy { it.lastModified() }
        .orEmpty()

    fun sz(f: File): Long = if (f.isDirectory) f.listFiles().orEmpty().sumOf(::sz) else f.length()
    var tot = dirs.sumOf(::sz)
    for (d in dirs) {
        if (tot <= 150_000_000L) break
        if (d.name == keepName) continue
        tot -= sz(d)
        d.deleteRecursively()
    }
}

private fun unpackMhtmlToSandbox(
    ctx: Context, uri: Uri, prefs: ReaderPrefs, topDp: Int, botDp: Int
): OfflineMhtmlBundle {
    val keepId = uri.toString().hashCode().toUInt().toString(16)
    trimMhtmlSandbox(ctx.cacheDir, keepId)
    val dir = File(ctx.cacheDir, "mhtml_sandbox/$keepId").apply {
        deleteRecursively()
        mkdirs()
    }

    fun errBundle(msg: String): OfflineMhtmlBundle {
        val ef = File(dir, "index.html").apply { writeText(msg, Charsets.UTF_8) }
        return OfflineMhtmlBundle(
            uri, dir, mutableMapOf("index.html" to SandboxAsset(ef, "text/html", "UTF-8"))
        ).also {
            writeStyledMhtml(it, prefs, topDp, botDp)
        }
    }

    val rawStream = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrElse { e ->
        return errBundle(if (e is SecurityException) "Storage permission expired. Re-link this book or folder in Library." else "Unable to read MHTML file.")
    } ?: return errBundle("Unable to read MHTML file.")
    val parts = mutableListOf<StreamPart>()
    var boundary: String? = null
    var totalRead = 0L
    rawStream.use { ins ->
        val buf = ByteArray(65536)
        var bPos = 0
        var bEnd = 0
        val lineBuf = ByteArrayOutputStream(8192)
        fun streamPos(): Long = totalRead - (bEnd - bPos)
        fun readLineBytes(): ByteArray? {
            lineBuf.reset()
            while (true) {
                if (bPos >= bEnd) {
                    bPos = 0
                    bEnd = ins.read(buf)
                    if (bEnd <= 0) return if (lineBuf.size() == 0) null else lineBuf.toByteArray()
                    totalRead += bEnd
                    if (totalRead > 150_000_000L) throw IllegalStateException("LIMIT")
                }
                var i = bPos
                while (i < bEnd && buf[i].toInt() != 10) i++
                if (i < bEnd) {
                    lineBuf.write(buf, bPos, i - bPos + 1)
                    bPos = i + 1
                    return lineBuf.toByteArray()
                }
                lineBuf.write(buf, bPos, bEnd - bPos)
                bPos = bEnd
            }
        }

        val hdrSb = StringBuilder()
        val bRe = Regex(
            """boundary\s*=\s*(?:"([^"\r\n]+)"|\x27([^\x27\r\n]+)\x27|([^\s;\r\n]+))""",
            RegexOption.IGNORE_CASE
        )
        while (hdrSb.length < 16384) {
            val lb = readLineBytes() ?: break
            val ls = String(lb, Charsets.ISO_8859_1)
            hdrSb.append(ls)
            val bm = bRe.find(hdrSb.toString())
            if (bm != null) {
                boundary = bm.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim()
                break
            }
            if (ls.trim().isEmpty() && hdrSb.length > 64) break
        }
        val bnd = boundary ?: run {
            val f = File(dir, "index.html")
            ctx.contentResolver.openInputStream(uri)
                ?.use { i -> FileOutputStream(f).use { o -> i.copyTo(o) } }
            return OfflineMhtmlBundle(
                uri, dir, mutableMapOf("index.html" to SandboxAsset(f, "text/html", "UTF-8"))
            ).also {
                writeStyledMhtml(it, prefs, topDp, botDp)
            }
        }
        val dashBnd = "--$bnd"
        val ctRe = Regex(
            """^Content-Type:\s*([^;\r\n]+)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        )
        val csRe = Regex("""charset\s*=\s*["']?([^"' \r\n;]+)["']?""", RegexOption.IGNORE_CASE)
        val cteRe = Regex(
            """^Content-Transfer-Encoding:\s*([^\r\n]+)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        )
        val locRe = Regex(
            """^Content-Location:\s*([^\r\n]+)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        )
        val cidRe = Regex(
            """^Content-ID:\s*<?([^>\r\n]+)>?""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        )
        var inPart = false
        var inHdr = false
        val pHdr = StringBuilder()
        var pOut: OutputStream? = null
        var pFile: File? = null
        var pCte = ""
        var pStart = -1L
        var pEnd = -1L
        var seenRootHtml = false
        var seq = 0
        val b64Acc = ByteArrayOutputStream(65536)
        fun flushB64(finalFlush: Boolean = false) {
            if (b64Acc.size() > 0) {
                val rawB = b64Acc.toByteArray()
                val clean = ByteArray(rawB.size)
                var cl = 0
                for (by in rawB) {
                    if ((by.toInt() and 0xFF) > 32) clean[cl++] = by
                }
                val decLen = if (finalFlush) cl else (cl and 3.inv())
                b64Acc.reset()
                if (decLen < cl) b64Acc.write(clean, decLen, cl - decLen)
                if (decLen > 0) runCatching {
                    pOut?.write(
                        Base64.decode(
                            clean, 0, decLen, Base64.DEFAULT
                        )
                    )
                }
            }
        }

        fun finishPart() {
            if (pCte == "base64") flushB64(true)
            b64Acc.reset()
            runCatching {
                pOut?.flush()
                pOut?.close()
            }
            val f = pFile
            val h = pHdr.toString()
            val ct = ctRe.find(h)?.groupValues?.get(1)?.trim()?.lowercase() ?: "text/plain"
            if (f != null && ((f.exists() && f.length() > 0L) || (ct == "text/html" && pStart >= 0L && pEnd > pStart))) {
                val cs = csRe.find(h)?.groupValues?.get(1)?.trim() ?: "UTF-8"
                val loc = locRe.find(h)?.groupValues?.get(1)?.trim().orEmpty()
                val cid = cidRe.find(h)?.groupValues?.get(1)?.trim().orEmpty()
                parts.add(StreamPart("p${seq++}", ct, cs, loc, cid, f, pCte, pStart, pEnd))
            }
            pOut = null
            pFile = null
            pStart = -1L
            pEnd = -1L
            pHdr.clear()
        }
        try {
            while (true) {
                val lineStart = streamPos()
                val lb = readLineBytes() ?: break
                if (inPart && !inHdr && !(lb.size >= 2 && lb[0].toInt() == 45 && lb[1].toInt() == 45)) {
                    pEnd = streamPos()
                    val out = pOut ?: continue
                    when (pCte) {
                        "base64" -> {
                            b64Acc.write(lb)
                            if (b64Acc.size() >= 65536) flushB64()
                        }

                        "quoted-printable" -> decodeQpLine(lb, lb.size, out)
                        else -> out.write(lb)
                    }
                    continue
                }
                val tr = String(lb, Charsets.ISO_8859_1).trimEnd('\r', '\n')
                if (tr == dashBnd || tr == "$dashBnd--") {
                    if (inPart) {
                        if (pEnd < 0L) pEnd = lineStart
                        finishPart()
                    }
                    if (tr.endsWith("--")) break
                    inPart = true
                    inHdr = true
                    continue
                }
                if (!inPart) continue
                if (inHdr) {
                    if (tr.isEmpty()) {
                        inHdr = false
                        val hStr = pHdr.toString()
                        pCte = cteRe.find(hStr)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()
                        val pCt = ctRe.find(hStr)?.groupValues?.get(1)?.trim()?.lowercase()
                            ?: "text/plain"
                        pStart = streamPos()
                        pEnd = pStart
                        val f = File(dir, "part_$seq")
                        pFile = f
                        val isSubHtml = pCt == "text/html" && seenRootHtml
                        if (pCt == "text/html") seenRootHtml = true
                        pOut = if (isSubHtml) null else java.io.BufferedOutputStream(
                            FileOutputStream(f), 65536
                        )
                    } else {
                        pHdr.append(tr).append('\n')
                    }
                    continue
                }
                pEnd = streamPos()
                val out = pOut ?: continue
                when (pCte) {
                    "base64" -> {
                        b64Acc.write(lb)
                        if (b64Acc.size() >= 65536) flushB64()
                    }

                    "quoted-printable" -> decodeQpLine(lb, lb.size, out)
                    else -> out.write(lb)
                }
            }
        } catch (_: IllegalStateException) {
            finishPart()
            return errBundle("MHTML exceeds 150 MB safety limit.")
        }
        if (inPart) finishPart()
    }
    val rootIdx = parts.indexOfFirst { it.ct == "text/html" }
    if (rootIdx < 0) return errBundle("No HTML content found in MHTML archive.")
    val rootPart = parts[rootIdx]
    val assetMap = HashMap<String, SandboxAsset>()
    val urlAliases = LinkedHashMap<String, String>()
    for ((idx, sp) in parts.withIndex()) {
        val partId = if (idx == rootIdx) "index.html" else sp.id
        val localUrl = "${LOCAL_ORIGIN}/asset/$partId"
        if (idx != rootIdx) assetMap[sp.id] =
            SandboxAsset(sp.file, sp.ct, sp.cs, sp.loc, false, sp.cte, sp.startByte, sp.endByte)
        if (sp.cid.isNotEmpty()) {
            urlAliases["cid:${sp.cid}"] = localUrl
            urlAliases[sp.cid] = localUrl
        }
        if (sp.loc.isNotEmpty()) {
            urlAliases[sp.loc] = localUrl
            urlAliases[sp.loc.replace("&amp;", "&")] = localUrl
            urlAliases[sp.loc.replace("&", "&amp;")] = localUrl
            runCatching {
                val u = java.net.URI(sp.loc)
                val pq = u.rawPath.orEmpty() + if (u.rawQuery != null) "?${u.rawQuery}" else ""
                if (pq.length >= 2) {
                    urlAliases[pq] = localUrl
                    urlAliases[pq.trimStart('/')] = localUrl
                }
            }
        }
    }
    fun rewriteText(textIn: String, baseLoc: String): String =
        rewriteMhtmlUrls(textIn, baseLoc, urlAliases)
    for ((idx, sp) in parts.withIndex()) {
        if (idx != rootIdx && sp.ct == "text/css" && sp.file.length() <= 1_500_000L) {
            runCatching {
                val cs = runCatching { Charset.forName(sp.cs) }.getOrDefault(Charsets.UTF_8)
                sp.file.writeText(rewriteText(sp.file.readText(cs), sp.loc), Charsets.UTF_8)
                assetMap[sp.id] = SandboxAsset(sp.file, sp.ct, "UTF-8", sp.loc, true)
            }
        }
    }
    val rootCs = runCatching { Charset.forName(rootPart.cs) }.getOrDefault(Charsets.UTF_8)
    val finalHtml = runCatching {
        rewriteText(
            readBoundedText(rootPart.file, rootCs, 3_500_000), rootPart.loc
        )
    }.getOrElse { readBoundedText(rootPart.file, rootCs, 1_000_000) }
    val idxFile = File(dir, "index.html").apply { writeText(finalHtml, Charsets.UTF_8) }
    assetMap["index.html"] = SandboxAsset(idxFile, "text/html", "UTF-8")
    return OfflineMhtmlBundle(uri, dir, assetMap, urlAliases).also {
        writeStyledMhtml(
            it, prefs, topDp, botDp
        )
    }
}

private fun writeStyledMhtml(
    b: OfflineMhtmlBundle, p: ReaderPrefs, topDp: Int, botDp: Int, onlySeg: String = "styled.html"
) {
    fun writeOne(src: File, dstName: String) {
        if (!src.exists()) return
        if (!src.exists()) return
        val customRule =
            if (p.font == ReaderFont.CUSTOM) "@font-face{font-family:OLCustom;src:url($LOCAL_ORIGIN/asset/custom_font);}" else ""
        val ff = when (p.font) {
            ReaderFont.SANS -> "sans-serif"
            ReaderFont.SERIF -> "serif"
            ReaderFont.MONO -> "monospace"
            ReaderFont.CURSIVE -> "cursive"
            ReaderFont.CUSTOM -> "OLCustom,serif"
            else -> "sans-serif-medium,sans-serif"
        }
        val bgHex = when (p.theme) {
            ReaderTheme.LIGHT -> "#FAF8F5"
            ReaderTheme.SEPIA -> "#F3E7D3"
            ReaderTheme.NEWS -> "#D2D3CE"
            ReaderTheme.DARK -> "#333333"
            ReaderTheme.ANTIQUE -> "#DECBA2"
            ReaderTheme.CLEAR -> "transparent"
            ReaderTheme.UI_SKIN -> String.format(
                "#%06X", 0xFFFFFF and LeatherColors.LibBg.value.shr(32).toInt()
            )

            else -> ""
        }
        val defFg = when (p.theme) {
            ReaderTheme.LIGHT -> "#1A1A1A"
            ReaderTheme.SEPIA -> "#2B2118"
            ReaderTheme.NEWS -> "#0E0E0E"
            ReaderTheme.DARK -> "#E6E6E6"
            ReaderTheme.ANTIQUE -> "#241B12"
            ReaderTheme.CLEAR -> "#FAF8F5"
            ReaderTheme.UI_SKIN -> String.format(
                "#%06X", 0xFFFFFF and LeatherColors.OnLibBg.value.shr(32).toInt()
            )

            else -> ""
        }
        val fgHex = if (p.fontColorArgb != 0) String.format(
            "#%06X", 0xFFFFFF and p.fontColorArgb
        ) else defFg
        val lkHex = if (p.linkColorArgb != 0) String.format(
            "#%06X", 0xFFFFFF and p.linkColorArgb
        ) else if (p.theme == ReaderTheme.ORIGINAL) "" else "#0B57D0"
        val colorCss = buildString {
            if (p.theme == ReaderTheme.ANTIQUE) append("html,body{background:#DECBA2 url($LOCAL_ORIGIN/asset/papyrus_tile) repeat!important;}article,section,main,div,p,li,td,th,blockquote,pre{background-color:transparent!important;}") else if (bgHex.isNotEmpty()) append(
                "html,body,article,section,main,div,p,li,td,th,blockquote,pre{background-color:"
            ).append(bgHex).append("!important;}")
            if (fgHex.isNotEmpty()) append("html,body,article,section,main,p,li,td,th,h1,h2,h3,h4,blockquote,pre{color:").append(
                fgHex
            ).append("!important;}")
            if (lkHex.isNotEmpty()) append("a{color:").append(lkHex).append("!important;}")
        }
        val contrastCss = if (p.contrastFix) "html{filter:contrast(1.22)!important;}" else ""
        val css =
            "<style id=oleather-ov>" + customRule + "html,body{height:auto!important;min-height:100%!important;}body{padding-top:${topDp}px!important;padding-left:${p.marginDp}px!important;padding-right:${p.marginDp}px!important;padding-bottom:16px!important;}" + "p,div,span,li,td,th,h1,h2,h3,h4,blockquote,article,section{font-family:$ff!important;line-height:${p.lineSpacing}!important;}" + colorCss + contrastCss + "</style>"
        val rawHtml = src.readText(Charsets.UTF_8)
        val spc =
            "<div style=display:block!important;width:100%!important;height:calc(${botDp}px + 14vh)!important;clear:both!important></div>"
        val bodyEnd = rawHtml.lastIndexOf("</body", ignoreCase = true)
        val withSpc = if (bodyEnd >= 0) rawHtml.substring(
            0, bodyEnd
        ) + spc + rawHtml.substring(bodyEnd) else rawHtml + spc
        val headIdx = withSpc.indexOf("<head", ignoreCase = true)
        val outHtml = if (headIdx >= 0) {
            val gt = withSpc.indexOf('>', headIdx)
            if (gt >= 0) withSpc.substring(
                0, gt + 1
            ) + css + withSpc.substring(gt + 1) else withSpc + css
        } else {
            withSpc + css
        }
        File(b.dir, dstName).writeText(outHtml, Charsets.UTF_8)
    }
    b.assets["index.html"]?.let { writeOne(it.file, "styled.html") }
    if (onlySeg != "styled.html") {
        b.assets[onlySeg]?.takeIf { it.mime == "text/html" }
            ?.let { writeOne(it.file, "styled_${onlySeg}.html") }
    }
}

private fun unloadSubHtml(b: OfflineMhtmlBundle) {
    val prev = b.activeSubSeg ?: return
    b.activeSubSeg = null
    val old = b.assets[prev] ?: return
    old.file.delete()
    File(b.dir, "styled_${prev}.html").delete()
    b.assets[prev] = old.copy(rewritten = false)
}

private fun extractPartRange(ctx: Context, uri: Uri, hit: SandboxAsset) {
    if (hit.startByte < 0L || hit.endByte <= hit.startByte) return
    ctx.contentResolver.openInputStream(uri)?.use { ins ->
        var skip = hit.startByte
        while (skip > 0L) {
            val s = ins.skip(skip)
            if (s <= 0L) break
            skip -= s
        }
        var rem = hit.endByte - hit.startByte
        val buf = ByteArray(32768)
        val lb = ByteArrayOutputStream(4096)
        val b64 = ByteArrayOutputStream(32768)
        FileOutputStream(hit.file).use { out ->
            fun flush64(finalFlush: Boolean = false) {
                val rawB = b64.toByteArray()
                val clean = ByteArray(rawB.size)
                var cl = 0
                for (by in rawB) {
                    if ((by.toInt() and 0xFF) > 32) clean[cl++] = by
                }
                val decLen = if (finalFlush) cl else (cl and 3.inv())
                b64.reset()
                if (decLen < cl) b64.write(
                    clean, decLen, cl - decLen
                )
                if (decLen > 0) runCatching {
                    out.write(
                        Base64.decode(
                            clean, 0, decLen, Base64.DEFAULT
                        )
                    )
                }
            }
            while (rem > 0L) {
                val n = ins.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (n <= 0) break
                rem -= n
                when (hit.cte) {
                    "base64" -> {
                        b64.write(buf, 0, n)
                        if (b64.size() >= 32768) flush64()
                    }

                    "quoted-printable" -> {
                        for (k in 0 until n) {
                            lb.write(buf[k].toInt())
                            if (buf[k].toInt() == 10) {
                                val arr = lb.toByteArray()
                                decodeQpLine(arr, arr.size, out)
                                lb.reset()
                            }
                        }
                    }

                    else -> out.write(buf, 0, n)
                }
            }
            if (hit.cte == "base64") flush64(true)
            if (hit.cte == "quoted-printable" && lb.size() > 0) {
                val arr = lb.toByteArray()
                decodeQpLine(arr, arr.size, out)
            }
        }
    }
}

private fun prepareSubHtml(
    ctx: Context,
    b: OfflineMhtmlBundle,
    seg: String,
    hit: SandboxAsset,
    p: ReaderPrefs,
    topDp: Int,
    botDp: Int
): File {
    if (b.activeSubSeg != null && b.activeSubSeg != seg) unloadSubHtml(b)
    b.activeSubSeg = seg
    var cur = b.assets[seg] ?: hit
    if (!cur.file.exists()) runCatching { extractPartRange(ctx, b.srcUri, cur) }
    if (!cur.rewritten && cur.file.exists() && cur.file.length() <= 3_500_000L) {
        runCatching {
            val cs = runCatching { Charset.forName(cur.charset) }.getOrDefault(Charsets.UTF_8)
            cur.file.writeText(
                rewriteMhtmlUrls(cur.file.readText(cs), cur.loc, b.urlAliases), Charsets.UTF_8
            )
            cur = cur.copy(charset = "UTF-8", rewritten = true)
            b.assets[seg] = cur
        }
    }
    writeStyledMhtml(b, p, topDp, botDp, seg)
    return File(b.dir, "styled_" + seg + ".html").takeIf { it.exists() } ?: cur.file
}
