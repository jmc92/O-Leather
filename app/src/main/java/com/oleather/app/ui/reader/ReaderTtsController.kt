package com.oleather.app.ui.reader

import android.speech.tts.TextToSpeech
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.MultiFormatEngine
import com.oleather.app.engine.ReflowPage
import com.oleather.app.engine.TtsPlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal data class TtsControllerState(
    val voices: List<String>,
    val engines: List<Pair<String, String>>,
    val enginePkg: String,
    val setEnginePkg: (String) -> Unit,
    val activeSentence: String,

    val toggle: (List<ContentBlock>?) -> Unit,
    private val jumpWithBlks: (String, List<ContentBlock>?) -> Unit
) {
    fun jumpTo(q: String, curBlks: List<ContentBlock>?) = jumpWithBlks(q, curBlks)
}

@Composable
internal fun rememberReaderTts(
    book: BookEntity,
    db: AppDatabase,
    prefs: ReaderPrefs,
    page: Int,
    total: Int,
    onPage: (Int) -> Unit,
    ttsPlaying: Boolean,
    onTtsPlaying: (Boolean) -> Unit,
    onSelClear: () -> Unit,
    activePages: List<ReflowPage>? = null,
    onAutoEnd: (() -> Boolean)? = null
): TtsControllerState {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingBgStart by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifLauncher =
        androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
            pendingBgStart?.invoke()
            pendingBgStart = null
        }

    fun startBgTts(action: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingBgStart = action
            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val livePrefs by rememberUpdatedState(prefs)
    val liveTtsPlaying by rememberUpdatedState(ttsPlaying)
    val livePage by rememberUpdatedState(page)
    val liveTotal by rememberUpdatedState(total)
    val liveActivePages by rememberUpdatedState(activePages)
    val liveAutoEnd by rememberUpdatedState(onAutoEnd)
    androidx.compose.runtime.SideEffect {
        if (TtsPlaybackService.playing.value) TtsPlaybackService.onAutoEnd = onAutoEnd
    }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsVoices by remember { mutableStateOf<List<String>>(emptyList()) }
    var ttsEngines by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var ttsEnginePkg by remember {
        mutableStateOf(
            ctx.getSharedPreferences("oleather_prefs", 0).getString(
                "ttseng", ""
            ) ?: ""
        )
    }
    var ttsSentences by remember(book.uri) { mutableStateOf<List<String>>(emptyList()) }
    var ttsGen by remember(book.uri) { mutableIntStateOf(0) }
    val liveTtsSentences by rememberUpdatedState(ttsSentences)
    var activeSentence by remember {
        mutableStateOf(
            ""
        )
    }
    var wordJob by remember { mutableStateOf<Job?>(null) }
    fun emitWord(sent: String, s: Int, e: Int) {
        activeSentence = if (sent.isEmpty()) ""
        else sent + "\u0000" + s.coerceIn(0, sent.length) + "\u0000" + e.coerceIn(0, sent.length)
    }

    val lifeOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifeOwner, prefs.ttsBgService) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP && !livePrefs.ttsBgService) {
                TtsPlaybackService.stop(ctx)
                if (liveTtsPlaying) {
                    ttsGen++
                    runCatching { tts?.stop() }
                    wordJob?.cancel()
                    activeSentence = ""
                    onTtsPlaying(false)
                }
            }
        }
        lifeOwner.lifecycle.addObserver(obs)
        onDispose { lifeOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(activePages, total) {
        if (TtsPlaybackService.playing.value) TtsPlaybackService.syncPages(activePages, total)
    }
    LaunchedEffect(ttsEnginePkg) {
        if (TtsPlaybackService.playing.value) TtsPlaybackService.stop(ctx)
    }
    LaunchedEffect(prefs.ttsBgService, ttsPlaying) {
        if (!prefs.ttsBgService && !TtsPlaybackService.playing.value) return@LaunchedEffect
        launch {
            TtsPlaybackService.playing.collect { p ->
                if (p != liveTtsPlaying) onTtsPlaying(p)
            }
        }
        launch {
            TtsPlaybackService.sentence.collect { s ->
                if (TtsPlaybackService.playing.value || livePrefs.ttsBgService) activeSentence = s
            }
        }
        launch {
            TtsPlaybackService.pageFlow.collect { pg ->
                if (TtsPlaybackService.playing.value && pg != livePage && pg in 1..liveTotal) onPage(
                    pg
                )
            }
        }
    }
    fun chunkTts(s: String): List<String> {
        if (s.length <= 3500) return listOf(s)
        val out = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            val end = (i + 3500).coerceAtMost(s.length)
            val cut = if (end == s.length) end else s.lastIndexOf(" ", end).takeIf { it > i } ?: end
            out.add(s.substring(i, cut).trim())
            i = cut
            while (i < s.length && s[i].isWhitespace()) i++
        }
        return out.filter { it.isNotEmpty() }
    }

    fun speakPageBlocks(blks: List<ContentBlock>?, startIdx: Int = 0) {
        val sents = blks?.flatMap { b ->
            val rawStr = (b as? ContentBlock.Heading)?.label
                ?: (b as? ContentBlock.Paragraph)?.text.orEmpty()
            rawStr.split(Regex("(?<=[.!?])\\s+|\\n+"))
                .map { it.trim() }
                .filter { it.any(Char::isLetterOrDigit) }
                .flatMap(::chunkTts)
        }.orEmpty()
        ttsSentences = sents
        if (sents.isEmpty() || tts == null) {
            onTtsPlaying(false)
            wordJob?.cancel()
            activeSentence = ""
            return
        }
        tts?.setSpeechRate(livePrefs.ttsRate)
        tts?.setPitch(livePrefs.ttsPitch)
        if (livePrefs.ttsVoiceName.isNotEmpty()) runCatching {
            tts?.voices?.firstOrNull { it.name == livePrefs.ttsVoiceName }?.let { tts?.voice = it }
        }
        // Increment generation token so stale onDone callbacks from an interrupted queue are ignored
        val gen = ++ttsGen
        val st = startIdx.coerceIn(0, sents.lastIndex)
        for (idx in st..sents.lastIndex) tts?.speak(
            sents[idx],
            if (idx == st) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
            null,
            "g_" + gen + "_s_" + idx
        )
    }

    fun normTtsText(s: String) =
        s.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun jumpTtsTo(q: String, curBlks: List<ContentBlock>?) {
        onSelClear()
        val qFrags =
            q.split(Regex("(?<=[.!?])\\s+|\\n+")).map { normTtsText(it) }.filter { it.length >= 3 }
        val rawNeedle = qFrags.joinToString("  ").take(96)
        val needle = normTtsText(q).take(64)
        if (needle.isEmpty()) return
        val blks = curBlks ?: liveActivePages?.firstOrNull { it.pageNumber == livePage }?.blocks
        if (ttsSentences.isEmpty() && blks != null) ttsSentences = blks.flatMap { b ->
            val rawStr = (b as? ContentBlock.Heading)?.label
                ?: (b as? ContentBlock.Paragraph)?.text.orEmpty()
            rawStr.split(Regex("(?<=[.!?])\\s+|\\n+"))
                .map { it.trim() }
                .filter { it.any(Char::isLetterOrDigit) }
                .flatMap(::chunkTts)
        }
        val tParts = qFrags + listOf(needle)
        val hit = ttsSentences.indexOfFirst { s ->
            val ns = normTtsText(s)
            tParts.any { tp ->
                ns.contains(tp) || (tp.length >= 6 && tp.contains(ns.take(20))) || (ns.length >= 12 && tp.startsWith(
                    ns.takeLast(12)
                ))
            }
        }
        if (livePrefs.ttsBgService) {
            runCatching { tts?.stop() }
            if (hit >= 0) activeSentence = ttsSentences[hit]
            startBgTts {
                onTtsPlaying(true)
                TtsPlaybackService.onAutoEnd = liveAutoEnd
                TtsPlaybackService.start(
                    ctx,
                    book,
                    livePage,
                    liveTotal,
                    livePrefs.ttsAutoTurn,
                    livePrefs.ttsRate,
                    livePrefs.ttsPitch,
                    livePrefs.ttsVoiceName,
                    ttsEnginePkg,
                    rawNeedle,
                    liveActivePages
                )
            }
        } else if (hit >= 0) {
            activeSentence = ttsSentences[hit]
            onTtsPlaying(true)
            tts?.setSpeechRate(livePrefs.ttsRate)
            tts?.setPitch(livePrefs.ttsPitch)
            if (livePrefs.ttsVoiceName.isNotEmpty()) runCatching {
                tts?.voices?.firstOrNull { it.name == livePrefs.ttsVoiceName }
                    ?.let { tts?.voice = it }
            }
            // Increment generation token so stale onDone callbacks from an interrupted queue are ignored
            val gen = ++ttsGen
            for (idx in hit..ttsSentences.lastIndex) tts?.speak(
                ttsSentences[idx],
                if (idx == hit) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                "g_" + gen + "_s_" + idx
            )
        } else if (blks != null) {
            onTtsPlaying(true)
            speakPageBlocks(blks, 0)
        }
    }
    DisposableEffect(ttsEnginePkg) {
        var disposed = false
        val h = arrayOfNulls<TextToSpeech>(1)
        val initCb = TextToSpeech.OnInitListener { st ->
            if (disposed) {
                h[0]?.stop()
                h[0]?.shutdown()
                return@OnInitListener
            }
            if (st == TextToSpeech.SUCCESS) {
                val eng = h[0]
                eng?.language = Locale.getDefault()
                val defLang = Locale.getDefault().language
                ttsEngines = runCatching {
                    eng?.engines?.map { it.name to it.label }.orEmpty()
                }.getOrDefault(emptyList())
                ttsVoices = runCatching {
                    eng?.voices?.sortedWith(
                        compareBy(
                            {
                            !it.locale.language.equals(
                                defLang, true
                            )
                        },
                            { it.isNetworkConnectionRequired },
                            { -it.quality },
                            { it.locale.toString() },
                            { it.name })
                    )?.map { it.name }.orEmpty()
                }.getOrDefault(emptyList())
            }
        }
        val t = if (ttsEnginePkg.isEmpty()) TextToSpeech(
            ctx.applicationContext, initCb
        ) else TextToSpeech(ctx.applicationContext, initCb, ttsEnginePkg)
        h[0] = t
        val mh = android.os.Handler(android.os.Looper.getMainLooper())
        t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            var gotRange = false
            override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) {
                mh.post {
                    if (disposed) return@post
                    gotRange = true
                    wordJob?.cancel()
                    val i = id?.substringAfter("_s_", "")
                        ?.toIntOrNull()
                        ?.takeIf { id.startsWith("g_" + ttsGen + "_s_") }
                    val sent = if (i != null) liveTtsSentences.getOrNull(i)
                        .orEmpty() else activeSentence.substringBefore("\u0000")
                    if (sent.isNotEmpty()) emitWord(sent, start, end)
                }
            }

            override fun onStart(id: String?) {
                mh.post {
                    if (disposed) return@post
                    gotRange = false
                    wordJob?.cancel()
                    val i = id?.substringAfter("_s_", "")
                        ?.toIntOrNull()
                        ?.takeIf { id.startsWith("g_" + ttsGen + "_s_") }
                    val sent = if (i != null) liveTtsSentences.getOrNull(i).orEmpty() else ""
                    if (sent.isEmpty()) {
                        wordJob?.cancel()
                        activeSentence = ""

                        return@post
                    }
                    val words = Regex("\\S+").findAll(sent)
                        .map { it.range.first to (it.range.last + 1) }
                        .toList()
                    val w0 = words.firstOrNull()
                    emitWord(sent, w0?.first ?: 0, w0?.second ?: sent.length)
                    // Fallback word-highlight timer for third-party TTS engines that do not fire onRangeStart
                    if (words.size > 1) {
                        wordJob = scope.launch {
                            val cMs = (56f / livePrefs.ttsRate.coerceIn(0.4f, 3f)).toLong()
                                .coerceAtLeast(18L)
                            for (w in words) {
                                if (gotRange || disposed) break
                                emitWord(sent, w.first, w.second)
                                delay(
                                    ((w.second - w.first).coerceAtLeast(2) * cMs + 45L).coerceIn(
                                        110L, 1400L
                                    )
                                )
                            }
                        }
                    }
                }
            }

            override fun onError(id: String?) {
                mh.post {
                    if (disposed) return@post
                    onTtsPlaying(false)
                    wordJob?.cancel()
                    activeSentence = ""
                }
            }

            override fun onDone(id: String?) {
                mh.post {
                    if (disposed) return@post
                    val i = id?.substringAfter("_s_", "")
                        ?.toIntOrNull()
                        ?.takeIf { id.startsWith("g_" + ttsGen + "_s_") }
                    if (i != null && i >= liveTtsSentences.lastIndex) {
                        wordJob?.cancel()
                        activeSentence = ""
                        if (liveTtsPlaying && livePrefs.ttsAutoTurn && livePage < liveTotal) {
                            scope.launch(Dispatchers.IO) {
                                var nxt = livePage + 1
                                var blks: List<ContentBlock>? = null
                                var skips = 0
                                while (nxt <= liveTotal && skips < 50) {
                                    val cand =
                                        liveActivePages?.firstOrNull { it.pageNumber == nxt }?.blocks
                                            ?: MultiFormatEngine.load(
                                                ctx.applicationContext, book, nxt
                                            ).pages.firstOrNull { it.pageNumber == nxt }?.blocks
                                    if (cand?.any { b -> (b is ContentBlock.Heading && b.label.isNotBlank()) || (b is ContentBlock.Paragraph && b.text.isNotBlank()) } == true) {
                                        blks = cand
                                        break
                                    }
                                    nxt++
                                    skips++
                                }
                                if (blks != null && nxt <= liveTotal) {
                                    db.bookDao().updateProgress(
                                        book.uri, nxt, liveTotal, System.currentTimeMillis()
                                    )
                                    mh.post {
                                        if (!disposed && liveTtsPlaying) {
                                            onPage(nxt)
                                            speakPageBlocks(blks)
                                        }
                                    }
                                } else mh.post { onTtsPlaying(false) }
                            }
                        } else if (liveTtsPlaying && livePrefs.ttsAutoTurn) {
                            val prevPgs = liveActivePages
                            if (liveAutoEnd?.invoke() == true) {
                                scope.launch {
                                    var waited = 0
                                    while (waited < 1500 && liveActivePages === prevPgs) {
                                        delay(30L)
                                        waited += 30
                                    }
                                    delay(40L)
                                    val blks =
                                        liveActivePages?.firstOrNull { it.pageNumber == 1 }?.blocks
                                    if (!disposed && liveTtsPlaying && blks != null) speakPageBlocks(
                                        blks, 0
                                    ) else onTtsPlaying(false)
                                }
                            } else onTtsPlaying(false)
                        } else onTtsPlaying(false)
                    }
                }
            }
        })
        tts = t
        onDispose {
            disposed = true
            mh.removeCallbacksAndMessages(null)
            runCatching {
                t.stop()
                t.shutdown()
            }
        }
    }
    val toggleFn: (List<ContentBlock>?) -> Unit = { curBlks ->
        if (ttsPlaying) {
            runCatching { tts?.stop() }
            if (livePrefs.ttsBgService || TtsPlaybackService.playing.value) TtsPlaybackService.stop(
                ctx
            )
            onTtsPlaying(false)
            wordJob?.cancel()
            activeSentence = ""
        } else if (livePrefs.ttsBgService) {
            runCatching { tts?.stop() }
            startBgTts {
                onTtsPlaying(true)
                TtsPlaybackService.onAutoEnd = liveAutoEnd
                TtsPlaybackService.start(
                    ctx,
                    book,
                    livePage,
                    liveTotal,
                    livePrefs.ttsAutoTurn,
                    livePrefs.ttsRate,
                    livePrefs.ttsPitch,
                    livePrefs.ttsVoiceName,
                    ttsEnginePkg,
                    pages = liveActivePages
                )
            }
        } else {
            onTtsPlaying(true)
            scope.launch {
                val blks =
                    curBlks?.takeIf { it.any { b -> b is ContentBlock.Paragraph || b is ContentBlock.Heading } }
                        ?: withContext(Dispatchers.IO) {
                            MultiFormatEngine.load(
                                ctx, book, page
                            ).pages.firstOrNull { it.pageNumber == page }?.blocks
                        }
                if (blks != null && tts != null) speakPageBlocks(blks) else {
                    onTtsPlaying(false)
                    android.widget.Toast.makeText(
                        ctx, "No readable text on page", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
    return TtsControllerState(
        ttsVoices,
        ttsEngines,
        ttsEnginePkg,
        { ttsEnginePkg = it },
        activeSentence,
        toggleFn,
        ::jumpTtsTo
    )
}
