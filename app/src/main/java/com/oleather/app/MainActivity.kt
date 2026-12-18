package com.oleather.app

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.*
import androidx.compose.runtime.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.oleather.app.data.*
import com.oleather.app.ui.library.LibraryScreen
import com.oleather.app.ui.reader.ReaderScreen
import kotlinx.coroutines.*

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); if (android.os.Build.VERSION.SDK_INT <= 32 && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 701); if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 702); window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)); window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        com.oleather.app.ui.reader.PrefsStore.load(this);
        val db = AppDatabase.get(this)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false); window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        setContent {
            val topDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding();
            val botDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); com.oleather.app.ui.theme.LeatherColors.sysTopDp = topDp; com.oleather.app.ui.theme.LeatherColors.sysBotDp = botDp
            @Suppress("DEPRECATION") SideEffect { window.statusBarColor = android.graphics.Color.TRANSPARENT;window.navigationBarColor = android.graphics.Color.TRANSPARENT;androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = false;isAppearanceLightNavigationBars = false } }
            LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { PDFBoxResourceLoader.init(applicationContext) } } }
            MaterialTheme {
                val hid = com.oleather.app.ui.theme.LeatherColors.immersiveHidden;
                val barCol = if (hid) androidx.compose.ui.graphics.Color.Transparent else com.oleather.app.ui.theme.LeatherColors.LeatherDark
                Box(Modifier.fillMaxSize()) {
                    var active by remember { mutableStateOf<BookEntity?>(null) };
                    val b = active;
                    var lastExitBack by remember { mutableLongStateOf(0L) }
                    Box(Modifier.fillMaxSize().padding(top = if (b == null) topDp else androidx.compose.ui.unit.Dp(0f), bottom = if (b == null) botDp else androidx.compose.ui.unit.Dp(0f))) {
                        if (b == null) {
                            androidx.activity.compose.BackHandler {
                                val now = android.os.SystemClock.uptimeMillis();if (now - lastExitBack < 2000L) finish() else {
                                lastExitBack = now;android.widget.Toast.makeText(this@MainActivity, "Press back again to exit O-Leather", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            };LibraryScreen(db) { active = it }
                        } else ReaderScreen(b, db) { active = null }
                    }
                    Spacer(Modifier.align(androidx.compose.ui.Alignment.TopCenter).fillMaxWidth().height(topDp).background(barCol))
                    Spacer(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth().height(botDp).background(barCol))
                }
            }
        }
    }
}