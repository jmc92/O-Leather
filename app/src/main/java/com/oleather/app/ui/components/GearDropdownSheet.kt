package com.oleather.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.LibraryBackupManager
import com.oleather.app.ui.reader.ReaderPrefs
import com.oleather.app.ui.theme.CustomFontStore
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.LocalUiScale
import com.oleather.app.ui.theme.ReaderFont
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GearDropdownSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    prefs: ReaderPrefs,
    onPrefs: (ReaderPrefs) -> Unit,
    ttsPlaying: Boolean,
    onTtsToggle: () -> Unit,
    ttsVoices: List<String>,
    ttsEngines: List<Pair<String, String>>,
    ttsEnginePkg: String,
    onTtsEngine: (String) -> Unit,
    onPrefsReloaded: () -> Unit,
    showReflow: Boolean = true,
    showTtsToggle: Boolean = true,
    showPageMode: Boolean = true
) {
    if (!visible) return
    var dragUp by remember { mutableFloatStateOf(0f) }
    var tab by remember { mutableIntStateOf(0) }
    var tipsOpen by remember { mutableStateOf(false) }
    val gCtx = LocalContext.current
    val gScope = rememberCoroutineScope()
    val gDb = remember { AppDatabase.get(gCtx) }
    val gBackupPick =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
            if (u != null) gScope.launch {
                val msg =
                    withContext(Dispatchers.IO) { LibraryBackupManager.exportToUri(gCtx, gDb, u) }
                Toast.makeText(gCtx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    val gRestorePick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
            if (u != null) gScope.launch {
                val msg =
                    withContext(Dispatchers.IO) { LibraryBackupManager.importFromUri(gCtx, gDb, u) }
                onPrefsReloaded()
                Toast.makeText(gCtx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    val fontPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            if (CustomFontStore.importUri(gCtx, u)) {
                onPrefs(prefs.copy(font = ReaderFont.CUSTOM))
                Toast.makeText(gCtx, "Custom font loaded", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(gCtx, "Invalid font file (.ttf / .otf)", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val gSc = if (prefs.bigUi) 1.22f else 1f
    CompositionLocalProvider(LocalUiScale provides gSc) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = LeatherColors.sysTopDp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(0.86f)
                    .offset { IntOffset(0, dragUp.coerceAtMost(0f).toInt()) }
                    .stitchedBox(LeatherColors.LeatherDark, 16.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "Reader Settings & Quick Fan",
                        color = Color.White,
                        fontSize = (16.5f * gSc).sp,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    StitchedPill("?", false, { tipsOpen = true })
                    StitchedPill("X", false, onDismiss)
                }
                if (tipsOpen) GearTipsDialog(gSc) { tipsOpen = false }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StitchedPill("Settings", tab == 0, { tab = 0 }, Modifier.weight(1f))
                    StitchedPill("TTS Listen", tab == 1, { tab = 1 }, Modifier.weight(1f))
                    StitchedPill("Quick Fan", tab == 2, { tab = 2 }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (tab) {
                        0 -> GearSettingsTab(
                            prefs,
                            onPrefs,
                            showReflow,
                            showTtsToggle,
                            showPageMode,
                            gSc,
                            { fontPick.launch(arrayOf("*/*")) },
                            { gBackupPick.launch("oleather_backup.json") },
                            { gRestorePick.launch(arrayOf("application/json", "*/*")) })

                        1 -> GearTtsTab(
                            prefs,
                            onPrefs,
                            ttsPlaying,
                            onTtsToggle,
                            ttsVoices,
                            ttsEngines,
                            ttsEnginePkg,
                            onTtsEngine,
                            showTtsToggle,
                            gSc
                        )

                        else -> QuickFanEditorSection(prefs.fanSlots) { onPrefs(prefs.copy(fanSlots = it)) }
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(onDragEnd = {
                                if (dragUp < -40f) onDismiss() else dragUp = 0f
                            }, onDragCancel = { dragUp = 0f }) { ch, dy ->
                                ch.consume()
                                dragUp = (dragUp + dy).coerceAtMost(0f)
                            }
                        }, contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(56.dp, 4.dp)
                            .background(LeatherColors.GoldTan, RoundedCornerShape(2.dp))
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(0.14f)
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { onDismiss() }) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(onDragEnd = {
                            if (dragUp < -40f) onDismiss() else dragUp = 0f
                        }, onDragCancel = { dragUp = 0f }) { ch, dy ->
                            ch.consume()
                            dragUp = (dragUp + dy).coerceAtMost(0f)
                        }
                    })
        }
    }
}
