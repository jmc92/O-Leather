package com.oleather.app.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class TtsPlaybackService : Service() {
    private var wl: PowerManager.WakeLock? = null
    private var ms: MediaSessionCompat? = null
    private var afReq: AudioFocusRequest? = null
    private var sents = emptyList<String>()
    private var sIdx = 0
    private var utteranceGen = 0
    private val mh = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun reqFocus(): Boolean {
        val am = getSystemService(AudioManager::class.java) ?: return true
        if (afReq == null) afReq =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            ).setOnAudioFocusChangeListener { if (it <= 0) mh.post(::stopAll) }.build()
        return am.requestAudioFocus(afReq!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abFocus() {
        afReq?.let { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        afReq = null
    }

    private fun attachListener() {
        sharedTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                val p = id?.split("_s_") ?: return
                if (p.size != 2 || p[0] != "g_$utteranceGen") return
                val i = p[1].toIntOrNull() ?: return
                sIdx = i
                _sentence.value = sents.getOrNull(i).orEmpty()
            }

            override fun onError(id: String?) {
                mh.post { stopAll() }
            }

            override fun onDone(id: String?) {
                val p = id?.split("_s_") ?: return
                if (p.size != 2 || p[0] != "g_$utteranceGen") return
                val i = p[1].toIntOrNull() ?: return
                val gen = utteranceGen
                mh.post { if (gen == utteranceGen) onUtteranceDone(i) }
            }
        })
    }

    private fun onUtteranceDone(i: Int) {
        if (!_playing.value) return
        if (i + 1 <= sents.lastIndex) {
            speakOne(i + 1)
            return
        }
        if (!autoTurn) {
            stopAll()
            return
        }
        if (curPage >= totalPages) {
            val prevPgs = activePages
            if (onAutoEnd?.invoke() == true) {
                _sentence.value = ""
                scope.launch {
                    var waited = 0
                    while (waited < 1500 && activePages === prevPgs) {
                        kotlinx.coroutines.delay(30L)
                        waited += 30
                    }
                    kotlinx.coroutines.delay(40L)
                    mh.post {
                        if (_playing.value) {
                            curPage = 1
                            _page.value = 1
                            notify("Page 1/$totalPages \u2022 ${book?.title.orEmpty()}")
                            loadAndSpeak(
                                1
                            )
                        }
                    }
                }
                return
            }
            stopAll()
            return
        }
        _sentence.value = ""
        curPage++
        _page.value = curPage
        book?.let { bk ->
            val pg = curPage
            val tot = totalPages
            scope.launch {
                AppDatabase.get(applicationContext)
                    .bookDao()
                    .updateProgress(bk.uri, pg, tot, System.currentTimeMillis())
            }
        }
        notify("Page $curPage/$totalPages \u2022 ${book?.title.orEmpty()}")
        loadAndSpeak(curPage)
    }

    private fun speakOne(idx: Int) {
        val txt = sents.getOrNull(idx) ?: return
        if (!reqFocus()) {
            stopAll()
            return
        }
        sharedTts?.setSpeechRate(rate)
        sharedTts?.setPitch(pitch)
        if (voiceName.isNotEmpty()) runCatching {
            sharedTts?.voices?.firstOrNull { it.name == voiceName }?.let { sharedTts?.voice = it }
        }
        sharedTts?.speak(txt, TextToSpeech.QUEUE_FLUSH, null, "g_${utteranceGen}_s_$idx")
    }

    private fun chunkTts(s: String): List<String> {
        if (s.length <= 3500) return listOf(s)
        val out = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            val end = (i + 3500).coerceAtMost(s.length)
            val cut = if (end == s.length) end else s.lastIndexOf(' ', end).takeIf { it > i } ?: end
            out.add(s.substring(i, cut).trim())
            i = cut
            while (i < s.length && s[i].isWhitespace()) i++
        }
        return out.filter { it.isNotEmpty() }
    }

    private fun normAlpha(s: String) =
        s.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun loadAndSpeak(pg: Int, skips: Int = 0) {
        val bk = book ?: return
        utteranceGen++
        val gen = utteranceGen
        val target = normAlpha(initSentence)
        initSentence = ""
        scope.launch {
            val cachedBlks = activePages?.firstOrNull { it.pageNumber == pg }?.blocks
            val blks = cachedBlks ?: MultiFormatEngine.load(
                applicationContext, bk, pg
            ).pages.firstOrNull { it.pageNumber == pg }?.blocks
            val list = blks?.flatMap { b ->
                val s = (b as? ContentBlock.Heading)?.label
                    ?: (b as? ContentBlock.Paragraph)?.text.orEmpty()
                s.split(Regex("(?<!\\b(?:Mr|Mrs|Ms|Dr|St|vs))\\.(?=\\s)|(?<=[!?])\\s+|\\n+"))
                    .map { it.trim() }
                    .filter { it.any(Char::isLetterOrDigit) }
                    .flatMap(::chunkTts)
            }.orEmpty()
            val tParts = if (target.isEmpty()) emptyList() else target.split(Regex("\\s{2,}"))
                .filter { it.length >= 3 } + listOf(target)
            val startIdx = if (target.isEmpty()) 0 else list.indexOfFirst {
                val ns = normAlpha(it)
                tParts.any { tp ->
                    ns.contains(tp) || (tp.length >= 6 && tp.contains(ns.take(20))) || (ns.length >= 12 && tp.startsWith(
                        ns.takeLast(12)
                    ))
                }
            }.coerceAtLeast(0)
            mh.post {
                if (gen != utteranceGen) return@post
                if (!_playing.value) {
                    stopAll()
                    return@post
                }
                if (list.isEmpty()) {
                    if (autoTurn && pg < totalPages && skips < 50) {
                        curPage = pg + 1
                        _page.value = curPage
                        val nextPg = curPage
                        val tot = totalPages
                        scope.launch {
                            AppDatabase.get(applicationContext)
                                .bookDao()
                                .updateProgress(bk.uri, nextPg, tot, System.currentTimeMillis())
                        }
                        notify("Page $curPage/$totalPages \u2022 ${book?.title.orEmpty()}")
                        loadAndSpeak(curPage, skips + 1)
                    } else stopAll()
                    return@post
                }
                sents = list
                speakOne(startIdx)
            }
        }
    }

    private fun stepPage(d: Int) {
        val n = (curPage + d).coerceIn(1, totalPages)
        curPage = n
        _page.value = n
        book?.let { bk ->
            val tot = totalPages
            scope.launch {
                AppDatabase.get(applicationContext)
                    .bookDao()
                    .updateProgress(bk.uri, n, tot, System.currentTimeMillis())
            }
        }
        notify("Page $n/$totalPages \u2022 ${book?.title.orEmpty()}")
        loadAndSpeak(n)
    }

    private fun stopAll() {
        utteranceGen++
        onAutoEnd = null
        _playing.value = false
        _sentence.value = ""
        abFocus()
        runCatching { sharedTts?.stop() }
        runCatching {
            ms?.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setState(PlaybackStateCompat.STATE_STOPPED, 0L, 0f)
                    .build()
            )
            ms?.isActive = false
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun notify(sub: String) {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel("oleather_tts", "O-Leather TTS", NotificationManager.IMPORTANCE_LOW)
        )
        fun pi(c: Int, a: String) = PendingIntent.getService(
            this,
            c,
            Intent(this, TtsPlaybackService::class.java).setAction(a),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        ms?.setMetadata(
            MediaMetadataCompat.Builder().putString(
                MediaMetadataCompat.METADATA_KEY_TITLE, book?.title ?: "O-Leather TTS"
            ).putString(MediaMetadataCompat.METADATA_KEY_ARTIST, sub).build()
        )
        val n = NotificationCompat.Builder(this, "oleather_tts")
            .setContentTitle(
                book?.title ?: "O-Leather TTS"
            )
            .setContentText(sub)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_previous, "Prev", pi(2, "PREV"))
            .addAction(android.R.drawable.ic_media_pause, "Stop", pi(1, "STOP"))
            .addAction(android.R.drawable.ic_media_next, "Next", pi(3, "NEXT"))
            .setStyle(
                MediaStyle().setMediaSession(ms?.sessionToken).setShowActionsInCompactView(0, 1, 2)
            )
            .build()
        runCatching {
            startForeground(
                4041, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        }.onFailure { stopAll() }
    }

    private fun ensureMs() {
        if (ms == null) ms = MediaSessionCompat(this, "O-LeatherTTS").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPause() {
                    stopAll()
                }

                override fun onStop() {
                    stopAll()
                }

                override fun onSkipToPrevious() {
                    stepPage(-1)
                }

                override fun onSkipToNext() {
                    stepPage(1)
                }
            })
        }
        ms?.apply {
            setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SKIP_TO_NEXT)
                    .setState(PlaybackStateCompat.STATE_PLAYING, 0L, 1f)
                    .build()
            )
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureMs()
        MediaButtonReceiver.handleIntent(ms, intent)
        notify("Page $curPage/$totalPages \u2022 ${book?.title.orEmpty()}")
        if (intent == null || book == null || intent.action == "STOP") {
            stopAll()
            return START_NOT_STICKY
        }
        when (intent.action) {
            "PREV" -> {
                stepPage(-1)
                return START_STICKY
            }

            "NEXT" -> {
                stepPage(1)
                return START_STICKY
            }

            Intent.ACTION_MEDIA_BUTTON -> if (sharedTts != null && ttsReady) return START_STICKY
        }
        if (wl == null) wl = getSystemService(PowerManager::class.java)?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "O-Leather:TTS"
        )?.apply { setReferenceCounted(false) }
        if (wl?.isHeld != true) wl?.acquire(4 * 3600_000L)
        ensureTts(applicationContext, enginePkg) {
            attachListener()
            if (_playing.value) loadAndSpeak(curPage)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        utteranceGen++
        mh.removeCallbacksAndMessages(null)
        scope.cancel()
        abFocus()
        _playing.value = false
        _sentence.value = ""
        book = null
        activeEnginePkg = ""
        initSentence = ""
        runCatching {
            sharedTts?.setOnUtteranceProgressListener(null)
            sharedTts?.stop()
            sharedTts?.shutdown()
        }
        sharedTts = null
        ttsReady = false
        runCatching {
            ms?.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setState(PlaybackStateCompat.STATE_STOPPED, 0L, 0f)
                    .build()
            )
            ms?.isActive = false
            ms?.release()
        }
        runCatching { if (wl?.isHeld == true) wl?.release() }
        super.onDestroy()
    }

    companion object {
        var sharedTts: TextToSpeech? = null
        var ttsReady = false
        private val _playing = MutableStateFlow(false)
        val playing: StateFlow<Boolean> = _playing
        private val _sentence = MutableStateFlow("")
        val sentence: StateFlow<String> = _sentence
        private val _page = MutableStateFlow(1)
        val pageFlow: StateFlow<Int> = _page
        private var activeInstance: TtsPlaybackService? = null

        @Volatile
        var lastTouchedSentence: String = ""
        var book: BookEntity? = null
        var activePages: List<ReflowPage>? = null

        @Volatile
        var onAutoEnd: (() -> Boolean)? = null
        var curPage = 1
        var totalPages = 1
        var autoTurn = true
        var rate = 1f
        var pitch = 1f
        var voiceName = ""
        var enginePkg = ""
        private var activeEnginePkg = ""
        private var initSentence = ""
        fun ensureTts(ctx: Context, pkg: String = enginePkg, onReady: (TextToSpeech) -> Unit) {
            val cur = sharedTts
            if (cur != null && ttsReady && activeEnginePkg == pkg) {
                onReady(cur)
                return
            }
            if (cur != null) {
                runCatching {
                    cur.stop()
                    cur.shutdown()
                }
                sharedTts = null
                ttsReady = false
            }
            activeEnginePkg = pkg
            val app = ctx.applicationContext
            val h = arrayOfNulls<TextToSpeech>(1)
            val cb = TextToSpeech.OnInitListener { st ->
                if (st == TextToSpeech.SUCCESS) {
                    if (sharedTts !== h[0]) {
                        runCatching { h[0]?.shutdown() }
                        return@OnInitListener
                    }
                    ttsReady = true
                    h[0]?.language = Locale.getDefault()
                    h[0]?.let(onReady)
                } else if (sharedTts === h[0]) {
                    runCatching { h[0]?.shutdown() }
                    sharedTts = null
                    ttsReady = false
                    activeEnginePkg = ""
                    activeInstance?.stopAll()
                }
            }
            val t = if (pkg.isEmpty()) TextToSpeech(app, cb) else TextToSpeech(app, cb, pkg)
            h[0] = t
            sharedTts = t
        }

        fun start(
            ctx: Context,
            bk: BookEntity,
            pg: Int,
            tot: Int,
            auto: Boolean,
            r: Float,
            pt: Float,
            vn: String,
            ep: String = "",
            startSentence: String = "",
            pages: List<ReflowPage>? = null
        ) {
            val sameEngine = (activeEnginePkg == ep) && sharedTts != null && ttsReady
            runCatching { sharedTts?.stop() }
            book = bk
            activePages = pages
            curPage = pg
            totalPages = tot
            autoTurn = auto
            rate = r
            pitch = pt
            voiceName = vn
            enginePkg = ep
            initSentence = startSentence
            _page.value = pg
            _playing.value = true
            val inst = activeInstance
            if (inst != null && sameEngine) {
                inst.attachListener()
                inst.notify("Page $pg/$tot \u2022 ${bk.title}")
                inst.loadAndSpeak(pg)
                return
            }
            val i = Intent(ctx, TtsPlaybackService::class.java)
            runCatching {
                ctx.startForegroundService(i)
            }.onFailure {
                _playing.value = false
                _sentence.value = ""
            }
        }

        fun syncPages(pages: List<ReflowPage>?, tot: Int) {
            activePages = pages
            if (tot >= 1) totalPages = tot
        }

        fun stop(ctx: Context) {
            _playing.value = false
            _sentence.value = ""
            runCatching { sharedTts?.stop() }
            activeInstance?.stopAll()
            runCatching { ctx.stopService(Intent(ctx, TtsPlaybackService::class.java)) }
        }
    }
}