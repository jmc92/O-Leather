package com.oleather.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.FragmentActivity
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.ui.library.LibraryScreen
import com.oleather.app.ui.reader.ReaderScreen
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT <= 32 && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(
            arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 701
        )
        window.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        com.oleather.app.ui.reader.PrefsStore.load(this)
        val db = AppDatabase.get(this)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        setContent {
            val rawTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val cutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
            var lastTopDp by remember { mutableStateOf(androidx.compose.ui.unit.Dp(0f)) }
            if (rawTop > androidx.compose.ui.unit.Dp(0f)) lastTopDp = rawTop
            val camCutout = com.oleather.app.ui.theme.LeatherColors.cameraCutout
            val topDp = if (camCutout) maxOf(
                rawTop, cutTop, lastTopDp, androidx.compose.ui.unit.Dp(28f)
            ) else maxOf(rawTop, lastTopDp)
            val rawBot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            var lastBotDp by remember { mutableStateOf(androidx.compose.ui.unit.Dp(0f)) }
            if (rawBot > androidx.compose.ui.unit.Dp(0f)) lastBotDp = rawBot
            val botDp = maxOf(rawBot, lastBotDp)
            com.oleather.app.ui.theme.LeatherColors.sysTopDp = topDp
            com.oleather.app.ui.theme.LeatherColors.sysBotDp = botDp
            @Suppress("DEPRECATION") SideEffect {
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                    .apply {
                        isAppearanceLightStatusBars = false
                        isAppearanceLightNavigationBars = false
                    }
            }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        PDFBoxResourceLoader.init(
                            applicationContext
                        )
                    }
                }
            }
            MaterialTheme {
                val hid = com.oleather.app.ui.theme.LeatherColors.immersiveHidden
                var active by remember { mutableStateOf<BookEntity?>(null) }
                val b = active
                val topBarCol =
                    if (hid && !camCutout) androidx.compose.ui.graphics.Color.Transparent else com.oleather.app.ui.theme.LeatherColors.LeatherDark
                val botBarCol =
                    if (hid) androidx.compose.ui.graphics.Color.Transparent else com.oleather.app.ui.theme.LeatherColors.LeatherDark
                Box(Modifier.fillMaxSize()) {
                    var lastExitBack by remember { mutableLongStateOf(0L) }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(
                                top = if (b == null) topDp else androidx.compose.ui.unit.Dp(0f),
                                bottom = if (b == null) botDp else androidx.compose.ui.unit.Dp(0f)
                            )
                    ) {
                        if (b == null) {
                            androidx.activity.compose.BackHandler {
                                val now = android.os.SystemClock.uptimeMillis()
                                if (now - lastExitBack < 2000L) finish() else {
                                    lastExitBack = now
                                    android.widget.Toast.makeText(
                                        this@MainActivity,
                                        "Press back again to exit O-Leather",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            LibraryScreen(db) { active = it }
                        } else if (b.format.equals("MHTML", true) || b.format.equals(
                                "MHT", true
                            )
                        ) com.oleather.app.ui.reader.MhtmlViewer(b, db) {
                            active = null
                        } else ReaderScreen(b, db) { active = null }
                    }
                    Spacer(
                        Modifier
                            .align(androidx.compose.ui.Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(topDp)
                            .background(topBarCol)
                    )
                    Spacer(
                        Modifier
                            .align(androidx.compose.ui.Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(botDp)
                            .background(botBarCol)
                    )
                }
            }
        }
    }
}