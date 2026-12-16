package com.oleather.app.engine
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.speech.tts.*
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.*
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.oleather.app.data.BookEntity
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
class TtsPlaybackService : Service() {
  private var wl: PowerManager.WakeLock? = null
  private var ms: MediaSessionCompat? = null
  private var sents = emptyList<String>()
  private var sIdx = 0
  private val mh = Handler(Looper.getMainLooper())
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  override fun onBind(i: Intent?): IBinder? = null
  private fun attachListener() {
    sharedTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String?) { val i = id?.removePrefix("s_")?.toIntOrNull() ?: return; sIdx = i; _sentence.value = sents.getOrNull(i).orEmpty() }
      override fun onError(id: String?) { mh.post { stopAll() } }
      override fun onDone(id: String?) {
        val i = id?.removePrefix("s_")?.toIntOrNull() ?: return
        mh.post {
          if (!_playing.value) return@post
          if (i + 1 <= sents.lastIndex) speakOne(i + 1)
          else if (autoTurn && curPage < totalPages) { _sentence.value = ""; curPage++; _page.value = curPage; notify("Page $curPage/$totalPages \u2022 ${book?.title.orEmpty()}"); loadAndSpeak(curPage) }
          else stopAll()
        }
      }
    })
  }
  private fun speakOne(idx: Int) {
    val txt = sents.getOrNull(idx) ?: return
    sharedTts?.setSpeechRate(rate); sharedTts?.setPitch(pitch)
    if (voiceName.isNotEmpty()) runCatching { sharedTts?.voices?.firstOrNull { it.name == voiceName }?.let { sharedTts?.voice = it } }
    sharedTts?.speak(txt, TextToSpeech.QUEUE_FLUSH, null, "s_$idx")
  }
  private fun loadAndSpeak(pg: Int) {
    val bk = book ?: return
    scope.launch {
      val blks = MultiFormatEngine.load(applicationContext, bk, pg).pages.firstOrNull { it.pageNumber == pg }?.blocks
      val list = blks?.flatMap { b -> val s = (b as? ContentBlock.Heading)?.label ?: (b as? ContentBlock.Paragraph)?.text.orEmpty(); s.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length >= 2 } }.orEmpty()
      mh.post { sents = list; if (!_playing.value || list.isEmpty()) stopAll() else speakOne(0) }
    }
  }
  private fun stepPage(d: Int) { val n = (curPage + d).coerceIn(1, totalPages); curPage = n; _page.value = n; notify("Page $n/$totalPages \u2022 ${book?.title.orEmpty()}"); loadAndSpeak(n) }
  private fun stopAll() { _playing.value = false; _sentence.value = ""; runCatching { sharedTts?.stop() }; runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }; stopSelf() }
  private fun notify(sub: String) {
    getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel("oleather_tts", "O-Leather TTS", NotificationManager.IMPORTANCE_LOW))
    fun pi(c: Int, a: String) = PendingIntent.getService(this, c, Intent(this, TtsPlaybackService::class.java).setAction(a), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    ms?.setMetadata(MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, book?.title ?: "O-Leather TTS").putString(MediaMetadataCompat.METADATA_KEY_ARTIST, sub).build())
    val n = NotificationCompat.Builder(this, "oleather_tts").setContentTitle(book?.title ?: "O-Leather TTS").setContentText(sub).setSmallIcon(android.R.drawable.ic_media_play).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setOngoing(true).addAction(android.R.drawable.ic_media_previous, "Prev", pi(2, "PREV")).addAction(android.R.drawable.ic_media_pause, "Stop", pi(1, "STOP")).addAction(android.R.drawable.ic_media_next, "Next", pi(3, "NEXT")).setStyle(MediaStyle().setMediaSession(ms?.sessionToken).setShowActionsInCompactView(0, 1, 2)).build()
    runCatching { startForeground(4041, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }.onFailure { stopAll() }
  }
  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    MediaButtonReceiver.handleIntent(ms, intent)
    when (intent?.action) { "STOP" -> { stopAll(); return START_NOT_STICKY }; "PREV" -> { stepPage(-1); return START_STICKY }; "NEXT" -> { stepPage(1); return START_STICKY } }
    if (wl == null) wl = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "O-Leather:TTS")?.apply { setReferenceCounted(false) }; if (wl?.isHeld != true) wl?.acquire(4 * 3600_000L)
    if (ms == null) ms = MediaSessionCompat(this, "O-LeatherTTS").apply { setCallback(object : MediaSessionCompat.Callback() { override fun onPause() { stopAll() }; override fun onStop() { stopAll() }; override fun onSkipToPrevious() { stepPage(-1) }; override fun onSkipToNext() { stepPage(1) } }); setPlaybackState(PlaybackStateCompat.Builder().setActions(PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SKIP_TO_NEXT).setState(PlaybackStateCompat.STATE_PLAYING, 0L, 1f).build()); isActive = true }
    notify("Page $curPage/$totalPages \u2022 ${book?.title.orEmpty()}")
    ensureTts(applicationContext) { attachListener(); if (_playing.value) loadAndSpeak(curPage) }
    return START_STICKY
  }
  override fun onDestroy() { scope.cancel(); runCatching { sharedTts?.stop(); sharedTts?.shutdown() }; sharedTts = null; ttsReady = false; runCatching { ms?.isActive = false; ms?.release() }; runCatching { if (wl?.isHeld == true) wl?.release() }; super.onDestroy() }
  companion object {
    var sharedTts: TextToSpeech? = null; var ttsReady = false
    private val _playing = MutableStateFlow(false); val playing: StateFlow<Boolean> = _playing
    private val _sentence = MutableStateFlow(""); val sentence: StateFlow<String> = _sentence
    private val _page = MutableStateFlow(1); val pageFlow: StateFlow<Int> = _page
    var book: BookEntity? = null; var curPage = 1; var totalPages = 1; var autoTurn = true; var rate = 1f; var pitch = 1f; var voiceName = ""
    fun ensureTts(ctx: Context, onReady: (TextToSpeech) -> Unit) {
      val cur = sharedTts; if (cur != null && ttsReady) { onReady(cur); return }
      val app = ctx.applicationContext; val h = arrayOfNulls<TextToSpeech>(1)
      val t = TextToSpeech(app) { st -> if (st == TextToSpeech.SUCCESS) { ttsReady = true; h[0]?.language = Locale.getDefault(); h[0]?.let(onReady) } }
      h[0] = t; sharedTts = t
    }
    fun start(ctx: Context, bk: BookEntity, pg: Int, tot: Int, auto: Boolean, r: Float, pt: Float, vn: String) {
      book = bk; curPage = pg; totalPages = tot; autoTurn = auto; rate = r; pitch = pt; voiceName = vn; _page.value = pg; _playing.value = true
      val i = Intent(ctx, TtsPlaybackService::class.java)
      runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
    }
    fun stop(ctx: Context) { _playing.value = false; _sentence.value = ""; runCatching { ctx.stopService(Intent(ctx, TtsPlaybackService::class.java)) } }
  }
}