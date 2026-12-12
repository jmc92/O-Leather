package com.oleather.app
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.oleather.app.data.*
import com.oleather.app.ui.library.LibraryScreen
import com.oleather.app.ui.reader.ReaderScreen
import kotlinx.coroutines.*
class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)); window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
    com.oleather.app.ui.reader.PrefsStore.load(this); val db = AppDatabase.get(this)
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false); if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    val stRes = resources.getIdentifier("status_bar_height", "dimen", "android"); val topPx = if (stRes > 0) resources.getDimensionPixelSize(stRes) else 0
    val nbRes = resources.getIdentifier("navigation_bar_height", "dimen", "android"); val botPx = if (nbRes > 0) resources.getDimensionPixelSize(nbRes) else 0
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
    setContent {
      val dens = androidx.compose.ui.platform.LocalDensity.current; val topDp = with(dens) { topPx.toDp() }; val botDp = with(dens) { botPx.toDp() }; com.oleather.app.ui.theme.LeatherColors.sysTopDp = topDp; com.oleather.app.ui.theme.LeatherColors.sysBotDp = botDp
      val imm = com.oleather.app.ui.theme.LeatherColors.immersiveHidden
      @Suppress("DEPRECATION") SideEffect { window.statusBarColor = android.graphics.Color.TRANSPARENT; window.navigationBarColor = android.graphics.Color.TRANSPARENT; androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false } }
      LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { PDFBoxResourceLoader.init(applicationContext) } } }
      MaterialTheme {
        val hid = com.oleather.app.ui.theme.LeatherColors.immersiveHidden; val barCol = if (hid) androidx.compose.ui.graphics.Color.Transparent else com.oleather.app.ui.theme.LeatherColors.LeatherDark
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
          androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().padding(top = if (true) androidx.compose.ui.unit.Dp(0f) else topDp, bottom = if (true) androidx.compose.ui.unit.Dp(0f) else botDp)) {
            var active by remember { mutableStateOf<BookEntity?>(null) }; val b = active; var lastExitBack by remember { mutableLongStateOf(0L) }
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().padding(top = if (b == null) topDp else androidx.compose.ui.unit.Dp(0f), bottom = if (b == null) botDp else androidx.compose.ui.unit.Dp(0f))) { if (b == null) { androidx.activity.compose.BackHandler { val now = android.os.SystemClock.uptimeMillis(); if (now - lastExitBack < 2000L) finish() else { lastExitBack = now; android.widget.Toast.makeText(this@MainActivity, "Press back again to exit O-Leather", android.widget.Toast.LENGTH_SHORT).show() } }; LibraryScreen(db) { active = it } } else ReaderScreen(b, db) { active = null } }
          }
          androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopCenter).fillMaxWidth().height(topDp).background(barCol))
          androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth().height(botDp).background(barCol))
        }
      }
    }
  }
}