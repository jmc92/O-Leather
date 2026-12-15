package com.oleather.app.ui.reader
import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import com.oleather.app.engine.*
import com.oleather.app.ui.theme.*
import java.io.ByteArrayInputStream
import kotlinx.coroutines.*
@SuppressLint("SetJavaScriptEnabled") @Composable internal fun EpubWebReader(archive: EpubWebEngine.Archive, prefs: ReaderPrefs, page: Int, topPad: Dp, zoomed: Boolean, pageZoom: Float, panX: Float, panY: Float, onPage: (Int) -> Unit, onMetricsReady: (Int, List<TocItem>) -> Unit, onPageText: (String) -> Unit) {
  val ctx = LocalContext.current
  val bgCol = LeatherColors.pageBg(prefs.theme); val inkCol = LeatherColors.pageInk(prefs.theme)
  val bgHex = String.format("#%06X", 0xFFFFFF and bgCol.toArgb())
  val inkHex = String.format("#%06X", 0xFFFFFF and (if (prefs.fontColorArgb != 0) prefs.fontColorArgb else inkCol.toArgb()))
  val linkHex = if (prefs.linkColorArgb != 0) String.format("#%06X", 0xFFFFFF and prefs.linkColorArgb) else if (bgCol.red * 0.299f + bgCol.green * 0.587f + bgCol.blue * 0.114f < 0.35f) "#78C2FF" else "#1B5E91"
  val cFont = if (prefs.font == ReaderFont.CUSTOM) CustomFontStore.activeFile else null; val fontCss = when (prefs.font) { ReaderFont.SANS -> "sans-serif"; ReaderFont.MONO -> "monospace"; ReaderFont.CURSIVE -> "cursive"; ReaderFont.CUSTOM -> if (cFont != null) "'UserCustom',serif" else "serif"; else -> "serif" }; val fontFace = if (cFont != null) "@font-face{font-family:'UserCustom';src:url('https://epub.local/__font__.ttf');}" else ""
  val padH = if (prefs.dynamicFill) 16 else (prefs.marginDp + 10)
  val isBook = prefs.mode == ReaderMode.BOOK
  var spinePageStarts by remember(archive.cacheFile.path) { mutableStateOf(intArrayOf(1)) }
  var spinePageCounts by remember(archive.cacheFile.path) { mutableStateOf(intArrayOf(1)) }
  var pendingFrag by remember { mutableStateOf<String?>(null) }
  var webRef by remember { mutableStateOf<WebView?>(null) }
  val styleSig = "${prefs.font}_${cFont?.lastModified() ?: 0L}_${prefs.fontSize}_${prefs.lineSpacing}_${padH}_${prefs.twoColumn}_${isBook}_${prefs.fontColorArgb}_${prefs.linkColorArgb}"
  fun buildCss(wPx: Int, hPx: Int): String {
    val cols = if (isBook && prefs.twoColumn && wPx >= 900) 2 else 1
    return fontFace + if (isBook) "html,body{margin:0!important;padding:0!important;width:${wPx}px!important;height:${hPx}px!important;overflow:hidden!important;background:$bgHex!important;color:$inkHex!important;font-family:$fontCss!important;font-size:${prefs.fontSize}px!important;line-height:${prefs.lineSpacing}!important;column-width:${wPx/cols}px!important;column-gap:0px!important;column-fill:auto!important;box-sizing:border-box!important;}body>*{padding-left:${padH}px!important;padding-right:${padH}px!important;box-sizing:border-box!important;}img,svg{max-width:100%!important;max-height:${(hPx-24).coerceAtLeast(120)}px!important;height:auto!important;object-fit:contain!important;}a,a *{color:$linkHex!important;font-weight:bold!important;padding:1px!important;text-decoration:underline!important;}" else "html,body{margin:0!important;padding:12px ${padH}px 96px ${padH}px!important;background:$bgHex!important;color:$inkHex!important;font-family:$fontCss!important;font-size:${prefs.fontSize}px!important;line-height:${prefs.lineSpacing}!important;box-sizing:border-box!important;}img,svg{max-width:100%!important;height:auto!important;}a,a *{color:$linkHex!important;font-weight:bold!important;padding:1px!important;text-decoration:underline!important;}"
  }
  fun spineForPage(p: Int): Int { val st = spinePageStarts; var lo = 0; var hi = st.size - 1; var ans = 0; while (lo <= hi) { val m = (lo + hi) ushr 1; if (st[m] <= p) { ans = m; lo = m + 1 } else hi = m - 1 }; return ans }
  fun jumpHref(curDocPath: String, rawHref: String) {
    val dec = runCatching { java.net.URLDecoder.decode(rawHref, "UTF-8") }.getOrDefault(rawHref)
    val frag = dec.substringAfter("#", "")
    val base = curDocPath.substringBeforeLast("/", "")
    val tgt = if (dec.startsWith("#")) curDocPath.lowercase() else EpubWebEngine.normPath(base, dec).lowercase()
    val sIdx = archive.pathToSpine[tgt] ?: archive.pathToSpine[tgt.substringAfterLast("/")] ?: return
    pendingFrag = frag.ifEmpty { null }
    onPage(spinePageStarts.getOrElse(sIdx) { 1 })
  }
  var measureWeb by remember { mutableStateOf<WebView?>(null) }
  var viewSize by remember { mutableStateOf(0 to 0) }
  androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) { AndroidView(modifier = Modifier.fillMaxSize(), factory = { c -> WebView(c).apply { alpha = 0f; settings.javaScriptEnabled = true; settings.blockNetworkLoads = false; settings.allowFileAccess = false; measureWeb = this } }, onRelease = { it.stopLoading(); it.loadUrl("about:blank"); it.destroy() }) }
  LaunchedEffect(archive.cacheFile.path, styleSig, viewSize, measureWeb) {
    val (vw, vh) = viewSize; if (vw < 100 || vh < 100 || archive.spine.isEmpty()) return@LaunchedEffect
    val n = archive.spine.size; val counts = IntArray(n) { 1 }
    if (isBook) {
      val mWv = measureWeb ?: return@LaunchedEffect
      mWv.layout(0, 0, vw, vh); val css = buildCss(vw, vh)
      for (i in 0 until n) {
        val raw = archive.readEntry(archive.spine[i].path)?.let { String(it, Charsets.UTF_8) }.orEmpty()
        val body = run { val bi = raw.indexOf("<body", ignoreCase = true); val ei = raw.lastIndexOf("</body", ignoreCase = true); if (bi >= 0 && ei > bi) raw.substring(raw.indexOf(">", bi) + 1, ei) else raw }
        val html = "<!DOCTYPE html><html><head><meta name=viewport content=width=device-width,initial-scale=1><style>$css</style></head><body>" + body + "</body></html>"
        val done = CompletableDeferred<Int>()
        mWv.webViewClient = object : WebViewClient() { override fun shouldInterceptRequest(v: WebView?, r: WebResourceRequest?): WebResourceResponse? { if (r?.url?.host != "epub.local") return WebResourceResponse("text/plain", "UTF-8", 403, "Offline", emptyMap(), ByteArrayInputStream(ByteArray(0))); val p = r.url.path?.removePrefix("/") ?: return null; if (p == "__font__.ttf") return CustomFontStore.activeFile?.takeIf { it.exists() }?.let { WebResourceResponse("font/ttf", "UTF-8", it.inputStream()) }; val bytes = archive.readEntry(p) ?: return null; return WebResourceResponse(EpubWebEngine.mimeFor(p), "UTF-8", ByteArrayInputStream(bytes)) }; override fun onPageFinished(v: WebView?, u: String?) { v?.evaluateJavascript("Math.max(1, Math.ceil(document.documentElement.scrollWidth / $vw))") { s -> done.complete(s?.toIntOrNull()?.coerceAtLeast(1) ?: 1) } } }
        mWv.loadDataWithBaseURL("https://epub.local/${archive.spine[i].path}", html, "text/html", "UTF-8", null)
        counts[i] = withTimeoutOrNull(1200L) { done.await() } ?: 1
      }
      
    }
    val starts = IntArray(n); var acc = 1; for (i in 0 until n) { starts[i] = acc; acc += counts[i] }
    spinePageStarts = starts; spinePageCounts = counts
    val mappedToc = archive.toc.map { TocItem(it.title, starts.getOrElse(it.spineIndex) { 1 }, it.href) }
    onMetricsReady((acc - 1).coerceAtLeast(1), mappedToc)
  }
  AndroidView(modifier = Modifier.fillMaxSize(), factory = { c -> WebView(c).apply { setBackgroundColor(AColor.TRANSPARENT); settings.javaScriptEnabled = true; settings.blockNetworkLoads = false; settings.allowFileAccess = false; settings.builtInZoomControls = false; isHorizontalScrollBarEnabled = false; isVerticalScrollBarEnabled = !isBook; addOnLayoutChangeListener { _, l, t, ri, bo, _, _, _, _ -> val w = ri - l; val h = bo - t; if (w > 0 && h > 0 && viewSize != (w to h)) viewSize = w to h }; webRef = this } }, onRelease = { it.stopLoading(); it.loadUrl("about:blank"); it.destroy() }, update = { wv -> val (vw, vh) = viewSize; if (vw <= 0 || vh <= 0 || archive.spine.isEmpty()) return@AndroidView; val sIdx = spineForPage(page).coerceIn(0, archive.spine.lastIndex); val doc = archive.spine[sIdx]; val localPg = (page - spinePageStarts.getOrElse(sIdx) { 1 }).coerceAtLeast(0); val css = buildCss(vw, vh); val frag = pendingFrag; wv.webViewClient = object : WebViewClient() { override fun shouldInterceptRequest(v: WebView?, req: WebResourceRequest?): WebResourceResponse? { if (req?.url?.host != "epub.local") return WebResourceResponse("text/plain", "UTF-8", 403, "Offline", emptyMap(), ByteArrayInputStream(ByteArray(0))); val p = req.url.path?.removePrefix("/") ?: return null; if (p == "__font__.ttf") return CustomFontStore.activeFile?.takeIf { it.exists() }?.let { WebResourceResponse("font/ttf", "UTF-8", it.inputStream()) }; val bytes = archive.readEntry(p) ?: return null; return WebResourceResponse(EpubWebEngine.mimeFor(p), "UTF-8", ByteArrayInputStream(bytes)) }; override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean { val u = req?.url ?: return true; val raw = if (u.host == "epub.local") (u.path?.removePrefix("/").orEmpty() + if (u.fragment != null) "#"+u.fragment else "") else u.toString(); jumpHref(doc.path, raw); return true }; override fun onPageFinished(v: WebView?, u: String?) { val js = if (!frag.isNullOrEmpty()) "(function(){var e=document.getElementById('$frag');if(e){var x=e.getBoundingClientRect().left+window.scrollX;var pg=Math.floor(x/$vw);window.scrollTo(pg*$vw,0);return pg;}window.scrollTo(${localPg*vw},0);return $localPg;})()" else "(function(){window.scrollTo(${localPg*vw},0);return $localPg;})()"; v?.evaluateJavascript(js) { res -> val pgOff = res?.toIntOrNull() ?: localPg; if (!frag.isNullOrEmpty()) { pendingFrag = null; val exact = spinePageStarts.getOrElse(sIdx) { 1 } + pgOff; if (exact != page) onPage(exact) }; v?.evaluateJavascript("document.body.innerText") { tx -> onPageText(tx?.trim(34.toChar()).orEmpty()) } } } }; val renderSig = "${sIdx}_$styleSig"; if (wv.tag != renderSig) { wv.tag = renderSig; val raw = archive.readEntry(doc.path)?.let { String(it, Charsets.UTF_8) }.orEmpty(); val body = run { val bi = raw.indexOf("<body", ignoreCase = true); val ei = raw.lastIndexOf("</body", ignoreCase = true); if (bi >= 0 && ei > bi) raw.substring(raw.indexOf(">", bi) + 1, ei) else raw }; val html = "<!DOCTYPE html><html><head><meta name=viewport content=width=device-width,initial-scale=1><style>$css</style></head><body>" + body + "</body></html>"; wv.loadDataWithBaseURL("https://epub.local/${doc.path}", html, "text/html", "UTF-8", null) } else if (isBook) { wv.evaluateJavascript("window.scrollTo(${localPg*vw},0)", null) } })
}
