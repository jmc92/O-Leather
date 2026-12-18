package com.oleather.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.LibraryBackupManager
import com.oleather.app.ui.reader.*
import com.oleather.app.ui.theme.*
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
        showTtsToggle: Boolean = true
) {
    if (!visible) return
    var dragUp by remember { mutableFloatStateOf(0f) }
    var tab by remember { mutableIntStateOf(0) }
    var tipsOpen by remember { mutableStateOf(false) }
    val gCtx = LocalContext.current
    val gScope = rememberCoroutineScope()
    val gDb = remember { AppDatabase.get(gCtx) }
    val gBackupPick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) gScope.launch {
            val msg = withContext(Dispatchers.IO) { LibraryBackupManager.exportToUri(gCtx, gDb, u) }
            Toast.makeText(gCtx, msg, Toast.LENGTH_SHORT).show()
        }
    }
    val gRestorePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) gScope.launch {
            val msg = withContext(Dispatchers.IO) { LibraryBackupManager.importFromUri(gCtx, gDb, u) }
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
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = LeatherColors.sysTopDp)) {
            Column(Modifier.fillMaxWidth().weight(0.86f).offset { IntOffset(0, dragUp.coerceAtMost(0f).toInt()) }.stitchedBox(LeatherColors.LeatherDark, 16.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Reader Settings & Quick Fan", color = Color.White, fontSize = (16.5f * gSc).sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    StitchedPill("?", false, { tipsOpen = true })
                    StitchedPill("X", false, onDismiss)
                }
                if (tipsOpen) Dialog(onDismissRequest = { tipsOpen = false }) {
                    Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Supported Formats", color = LeatherColors.GoldTan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("PDF, EPUB, CBZ, CB7, FB2, DOCX, ODT, TXT, MD, HTML, MOBI, AZW3, RTF", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
                        Text("Gestures & Info", color = LeatherColors.GoldTan, fontSize = (18f * gSc).sp, fontWeight = FontWeight.Bold)
                        Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("\u2022 Edge Page Turn: Drag from the left or right edge to turn pages (curl slant follows top, middle, or bottom touch).", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Zoom Icon: Tap to enable pinch/pan zoom (1x\u20134x); long-press to reset back to 100%.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Long-Press Text: Opens Offline Dictionary, Highlight Colors, and Notes.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Auto-Hide UI: Hides bars after 7s or on page turn; double-tap the page or shake the phone to toggle UI.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Edge Brightness: Slide vertically along the side strip to adjust brightness.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Radial Quick Fan (\u2261) & Gear: 6 customizable shortcuts; swipe up or long-press below Gear sheet to close.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Double-Press Back: Confirms before closing a book or exiting O-Leather.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Custom Fonts, Colors & Per-Book Settings: Import .ttf/.otf fonts, pick custom font/link colors, or save settings per book.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            Text("\u2022 Edge Scrollbar & Popovers: Dragging the edge scrollbar immediately halts kinetic scroll; swipe 2\u2033 or long-press outside popovers to dismiss.", color = Color.White, fontSize = (13.5f * gSc).sp)
                            HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
                            Text("About", color = LeatherColors.GoldTan, fontSize = (17f * gSc).sp, fontWeight = FontWeight.Bold)
                            val ghUri = Uri.Builder().scheme("https").authority("github.com").appendPath("jmc92").appendPath("O-Leather").build()
                            val abTxt = buildAnnotatedString {
                                append("O-Leather was made by ")
                                pushStyle(SpanStyle(color = Color(0xFFE8CFA0), fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline))
                                append("jmc92 of github")
                                pop()
                                append(". If you have any issues or comments, send them to me there.")
                            }
                            Text(abTxt, color = Color.White, fontSize = (13.5f * gSc).sp, modifier = Modifier.clickable { runCatching { gCtx.startActivity(Intent(Intent.ACTION_VIEW, ghUri)) } })
                            Text("O-Leather never collects any data and never connects to the internet unless you run a Public Domain book search, which queries Project Gutenberg, Internet Archive, and Open Library directly.", color = Color.White.copy(alpha = 0.9f), fontSize = (13f * gSc).sp)
                            Text("O-Leather is free, open-source software licensed under GPL-3.0 and provided as-is without warranty.", color = Color.White.copy(alpha = 0.85f), fontSize = (12.5f * gSc).sp)
                            Text("Open-Source Libraries: AndroidX & Jetpack Compose (Apache-2.0), Apache PDFBox-Android (Apache-2.0), Jsoup (MIT), Apache Commons Compress (Apache-2.0), XZ for Java (Public Domain), and Coil (Apache-2.0).", color = Color.White.copy(alpha = 0.8f), fontSize = (12f * gSc).sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            StitchedPill("Got It", true, { tipsOpen = false })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StitchedPill("Settings", tab == 0, { tab = 0 }, Modifier.weight(1f))
                    StitchedPill("TTS Listen", tab == 1, { tab = 1 }, Modifier.weight(1f))
                    StitchedPill("Quick Fan", tab == 2, { tab = 2 }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (tab == 0) {
                        Text("APPEARANCE", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        Text("Display Options", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Title Banner", prefs.titleBanner, { onPrefs(prefs.copy(titleBanner = !prefs.titleBanner)) }, Modifier.weight(1f))
                            StitchedPill(if (prefs.bigUi) "Big UI" else "Small UI", prefs.bigUi, { onPrefs(prefs.copy(bigUi = !prefs.bigUi)) }, Modifier.weight(1f))
                        }
                        StitchedPill(if (prefs.leftHandUi) "Left Hand UI" else "Right Hand UI", prefs.leftHandUi, { onPrefs(prefs.copy(leftHandUi = !prefs.leftHandUi)) }, Modifier.fillMaxWidth())
                        Text("UI Skin", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            UiSkin.entries.forEach { sk ->
                                StitchedPill(sk.label, prefs.uiSkin == sk, {
                                    LeatherColors.activeSkin = sk
                                    gCtx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE).edit().putString("uiskin", sk.name).apply()
                                    onPrefs(prefs.copy(uiSkin = sk))
                                }, Modifier.weight(1f))
                            }
                        }
                        Text("BACKGROUND", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(ReaderTheme.LIGHT, ReaderTheme.SEPIA, ReaderTheme.NEWS).forEach { th ->
                                val lbl = th.name.lowercase().replaceFirstChar { it.uppercase() }
                                StitchedPill(lbl, prefs.theme == th, { onPrefs(prefs.copy(theme = th)) }, Modifier.weight(1f))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Clear", prefs.theme == ReaderTheme.CLEAR, { onPrefs(prefs.copy(theme = ReaderTheme.CLEAR)) }, Modifier.weight(1f))
                            StitchedPill("Ui Skin", prefs.theme == ReaderTheme.UI_SKIN, { onPrefs(prefs.copy(theme = ReaderTheme.UI_SKIN)) }, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Contrast Fix", prefs.contrastFix, { onPrefs(prefs.copy(contrastFix = !prefs.contrastFix)) }, Modifier.weight(1f))
                            StitchedPill("Fill Screen", prefs.dynamicFill, { onPrefs(prefs.copy(dynamicFill = !prefs.dynamicFill)) }, Modifier.weight(1f))
                        }
                        StitchedPill("Edge Brightness", prefs.edgeBrightness, { onPrefs(prefs.copy(edgeBrightness = !prefs.edgeBrightness)) }, Modifier.fillMaxWidth())
                        Text("TYPOGRAPHY", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        Text("Font Family", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        val fOrd = listOf("Clear Type", "Sans", "Mono", "Serif", "Cursive", "Custom").mapNotNull { lbl -> ReaderFont.entries.firstOrNull { it.label == lbl } }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            fOrd.take(3).forEach { f ->
                                StitchedPill(f.label, prefs.font == f, { onPrefs(prefs.copy(font = f, fontSize = if (f != ReaderFont.CLEAR && prefs.fontSize > 36f) 36f else prefs.fontSize)) }, Modifier.weight(1f))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            fOrd.drop(3).forEach { f ->
                                StitchedPill(f.label, prefs.font == f, { onPrefs(prefs.copy(font = f, fontSize = if (f != ReaderFont.CLEAR && prefs.fontSize > 36f) 36f else prefs.fontSize)) }, Modifier.weight(1f))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("+ Import Custom Font", prefs.font == ReaderFont.CUSTOM && CustomFontStore.hasCustom, { fontPick.launch(arrayOf("*/*")) }, Modifier.weight(1f))
                            StitchedPill("Reset", CustomFontStore.hasCustom || prefs.font == ReaderFont.CUSTOM, {
                                CustomFontStore.reset(gCtx)
                                if (prefs.font == ReaderFont.CUSTOM) onPrefs(prefs.copy(font = ReaderFont.SERIF))
                                Toast.makeText(gCtx, "Custom font reset", Toast.LENGTH_SHORT).show()
                            })
                        }
                        val fCols = listOf(0 to Color.Transparent, 0xFF1A1A1A.toInt() to Color(0xFF1A1A1A), 0xFF2B2118.toInt() to Color(0xFF2B2118), 0xFFF3E7D3.toInt() to Color(0xFFF3E7D3), 0xFFD9BE8C.toInt() to Color(0xFFD9BE8C), 0xFF983240.toInt() to Color(0xFF983240), 0xFFFFB6C1.toInt() to Color(0xFFFFB6C1), 0xFF1B5E91.toInt() to Color(0xFF1B5E91), 0xFF2E6F40.toInt() to Color(0xFF2E6F40), 0xFF9E2A2B.toInt() to Color(0xFF9E2A2B))
                        Text("Font Color", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            fCols.forEach { (argb, col) ->
                                if (argb == 0) StitchedPill("Auto", prefs.fontColorArgb == 0, { onPrefs(prefs.copy(fontColorArgb = 0)) })
                                else Box(Modifier.size((28f * gSc).dp).background(col, CircleShape).border(if (prefs.fontColorArgb == argb) 2.5.dp else 1.dp, if (prefs.fontColorArgb == argb) LeatherColors.GoldTan else Color.White.copy(alpha = 0.55f), CircleShape).clickable { onPrefs(prefs.copy(fontColorArgb = argb)) })
                            }
                        }
                        val lCols = listOf(0 to Color.Transparent, 0xFF1B5E91.toInt() to Color(0xFF1B5E91), 0xFF78C2FF.toInt() to Color(0xFF78C2FF), 0xFF983240.toInt() to Color(0xFF983240), 0xFFFFB6C1.toInt() to Color(0xFFFFB6C1), 0xFFD9BE8C.toInt() to Color(0xFFD9BE8C), 0xFF2E8B57.toInt() to Color(0xFF2E8B57), 0xFFE06D53.toInt() to Color(0xFFE06D53), 0xFF8A5CF6.toInt() to Color(0xFF8A5CF6))
                        Text("Link Color", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            lCols.forEach { (argb, col) ->
                                if (argb == 0) StitchedPill("Auto", prefs.linkColorArgb == 0, { onPrefs(prefs.copy(linkColorArgb = 0)) })
                                else Box(Modifier.size((28f * gSc).dp).background(col, CircleShape).border(if (prefs.linkColorArgb == argb) 2.5.dp else 1.dp, if (prefs.linkColorArgb == argb) LeatherColors.GoldTan else Color.White.copy(alpha = 0.55f), CircleShape).clickable { onPrefs(prefs.copy(linkColorArgb = argb)) })
                            }
                        }
                        Text("Text Size", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StitchedPill("-", false, { onPrefs(prefs.copy(fontSize = (prefs.fontSize - 2f).coerceAtLeast(12f))) })
                            Text("${prefs.fontSize.toInt()}sp", color = Color.White, fontSize = (13f * gSc).sp, fontWeight = FontWeight.Bold)
                            StitchedPill("+", false, { onPrefs(prefs.copy(fontSize = (prefs.fontSize + 2f).coerceAtMost(if (prefs.font == ReaderFont.CLEAR) 38f else 36f))) })
                            StitchedPill("Reset to Default (18sp)", prefs.fontSize != 18f, { onPrefs(prefs.copy(fontSize = 18f)) })
                        }
                        Text("Line Spacing", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1.25f, 1.45f, 1.65f).forEach { s ->
                                StitchedPill("${s}x", prefs.lineSpacing == s, { onPrefs(prefs.copy(lineSpacing = s)) })
                            }
                        }
                        Text("PAGE LAYOUT", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        StitchedPill("Per-Book Settings: " + (if (prefs.perBookPrefs) "ON" else "OFF"), prefs.perBookPrefs, { onPrefs(if (!prefs.perBookPrefs) prefs.copy(perBookPrefs = true) else PrefsStore.load(gCtx).copy(perBookPrefs = false)) }, Modifier.fillMaxWidth())
                        Text("Reading Mode", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ReaderMode.entries.forEach { m ->
                                StitchedPill(m.label, prefs.mode == m, { onPrefs(prefs.copy(mode = m)) }, Modifier.weight(1f))
                            }
                            StitchedPill("2-Column", prefs.twoColumn, { onPrefs(prefs.copy(twoColumn = !prefs.twoColumn)) }, Modifier.weight(1f))
                        }
                        Text("Page Margins & Centering", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Margin -", false, { onPrefs(prefs.copy(marginDp = (prefs.marginDp - 4).coerceIn(6, 48), dynamicFill = false)) }, Modifier.weight(1f))
                            StitchedPill("${prefs.marginDp}dp", prefs.marginDp != 8, { onPrefs(prefs.copy(marginDp = 8)) })
                            StitchedPill("Margin +", false, { onPrefs(prefs.copy(marginDp = (prefs.marginDp + 4).coerceIn(6, 48), dynamicFill = false)) }, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Center -", false, { onPrefs(prefs.copy(centerOffsetDp = (prefs.centerOffsetDp - 4).coerceIn(-40, 40))) }, Modifier.weight(1f))
                            StitchedPill("${prefs.centerOffsetDp}dp", prefs.centerOffsetDp != 0, { onPrefs(prefs.copy(centerOffsetDp = 0)) })
                            StitchedPill("Center +", false, { onPrefs(prefs.copy(centerOffsetDp = (prefs.centerOffsetDp + 4).coerceIn(-40, 40))) }, Modifier.weight(1f))
                        }
                        Text("Screen Orientation", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Auto", 1 to "Portrait", 2 to "Landscape").forEach { (id, lbl) ->
                                StitchedPill(lbl, prefs.orientation == id, { onPrefs(prefs.copy(orientation = id)) })
                            }
                        }
                        Text("Reflow Mode", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        val nrToast = { Toast.makeText(gCtx, if (!showTtsToggle) "No book loaded" else "Reflow is unnecessary on this file type", Toast.LENGTH_SHORT).show() }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val setRf = { r: Boolean, a: Boolean -> onPrefs(prefs.copy(beforeReflow = r, advancedReflow = a)) }
                            StitchedPill("No Reflow", showReflow && prefs.beforeReflow && !prefs.advancedReflow, { if (!showReflow) nrToast() else setRf(true, false) }, Modifier.weight(1f))
                            StitchedPill("Standard Reflow", showReflow && !prefs.beforeReflow && !prefs.advancedReflow, { if (!showReflow) nrToast() else setRf(false, false) }, Modifier.weight(1.2f))
                        }
                        StitchedPill("Advanced Reflow", showReflow && prefs.advancedReflow, { if (!showReflow) nrToast() else onPrefs(prefs.copy(beforeReflow = false, advancedReflow = true)) }, Modifier.fillMaxWidth())
                        Text("BEHAVIOR & MISC", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Musician's Mode", prefs.musicianMode, { onPrefs(prefs.copy(musicianMode = !prefs.musicianMode)) }, Modifier.weight(1f))
                            StitchedPill("Keep Awake", prefs.keepAwake, { onPrefs(prefs.copy(keepAwake = !prefs.keepAwake)) }, Modifier.weight(1f))
                        }
                        if (prefs.musicianMode) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Speed -", false, { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed - 1).coerceIn(1, 10))) }, Modifier.weight(1f))
                            StitchedPill("Spd ${prefs.musicianSpeed}", prefs.musicianSpeed != 3, { onPrefs(prefs.copy(musicianSpeed = 3)) })
                            StitchedPill("Speed +", false, { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed + 1).coerceIn(1, 10))) }, Modifier.weight(1f))
                        }
                        StitchedPill("Auto-Hide Interface", prefs.autoHideUi, { onPrefs(prefs.copy(autoHideUi = !prefs.autoHideUi)) }, Modifier.fillMaxWidth())
                        Text("BACKUP LIBRARY", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Backup All", false, { gBackupPick.launch("oleather_backup.json") }, Modifier.weight(1f))
                            StitchedPill("Restore All", false, { gRestorePick.launch(arrayOf("application/json", "*/*")) }, Modifier.weight(1f))
                            StitchedPill("Export Backup", false, { LibraryBackupManager.openGoogleDrive(gCtx) }, Modifier.weight(1.12f))
                        }
                        StitchedPill("Auto-Backup Session (OBooks): " + (if (prefs.autoBackup) "ON" else "OFF"), prefs.autoBackup, { onPrefs(prefs.copy(autoBackup = !prefs.autoBackup)) }, Modifier.fillMaxWidth())
                    } else if (tab == 1) {
                        Text("TEXT-TO-SPEECH PLAYBACK", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                        if (showTtsToggle) StitchedPill(if (ttsPlaying) "Stop Reading Aloud" else "Start Reading Aloud", ttsPlaying, onTtsToggle, Modifier.fillMaxWidth())
                        StitchedPill("Auto-Advance Pages: " + (if (prefs.ttsAutoTurn) "ON" else "OFF"), prefs.ttsAutoTurn, { onPrefs(prefs.copy(ttsAutoTurn = !prefs.ttsAutoTurn)) }, Modifier.fillMaxWidth())
                        StitchedPill("Background Audio: " + (if (prefs.ttsBgService) "ON" else "OFF"), prefs.ttsBgService, { onPrefs(prefs.copy(ttsBgService = !prefs.ttsBgService)) }, Modifier.fillMaxWidth())
                        if (ttsEngines.size > 1) {
                            Text("TTS Engine", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ttsEngines.forEach { (pkg, lbl) ->
                                    StitchedPill(lbl.substringBefore(" ").take(14), ttsEnginePkg == pkg || (ttsEnginePkg.isEmpty() && pkg.contains("google", true)), { onTtsEngine(pkg) })
                                }
                            }
                        }
                        StitchedPill("Install / Switch System TTS Voices", false, { runCatching { gCtx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, Modifier.fillMaxWidth())
                        Text("Speech Speed", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Slower", false, { onPrefs(prefs.copy(ttsRate = (prefs.ttsRate - 0.15f).coerceIn(0.5f, 2.0f))) }, Modifier.weight(1f))
                            StitchedPill(String.format("%.2fx", prefs.ttsRate), prefs.ttsRate != 1.0f, { onPrefs(prefs.copy(ttsRate = 1.0f)) })
                            StitchedPill("Faster", false, { onPrefs(prefs.copy(ttsRate = (prefs.ttsRate + 0.15f).coerceIn(0.5f, 2.0f))) }, Modifier.weight(1f))
                        }
                        Text("Voice Pitch", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StitchedPill("Lower", false, { onPrefs(prefs.copy(ttsPitch = (prefs.ttsPitch - 0.1f).coerceIn(0.7f, 1.3f))) }, Modifier.weight(1f))
                            StitchedPill(String.format("%.2fx", prefs.ttsPitch), prefs.ttsPitch != 1.0f, { onPrefs(prefs.copy(ttsPitch = 1.0f)) })
                            StitchedPill("Higher", false, { onPrefs(prefs.copy(ttsPitch = (prefs.ttsPitch + 0.1f).coerceIn(0.7f, 1.3f))) }, Modifier.weight(1f))
                        }
                        var femOn by remember { mutableStateOf(false) }
                        var malOn by remember { mutableStateOf(false) }
                        var selCountry by remember { mutableStateOf("EN") }
                        var countryMenu by remember { mutableStateOf(false) }
                        val fKeys = setOf("female", "woman", "sfg", "tpc", "iol", "fis", "gba", "gbd", "wba", "wbc")
                        val mKeys = setOf("male", "man", "iom", "tpd", "gbb", "gbc", "wbb", "wbd")
                        val isFem = { s: String -> s.lowercase().split('-', '_', ' ').any { it in fKeys } }
                        val isMal = { s: String -> s.lowercase().split('-', '_', ' ').any { it in mKeys } }
                        val regCode = { s: String ->
                            val pts = s.split('-', '_')
                            if (pts.size >= 2 && pts[1].length == 2) (pts[0] + "-" + pts[1]).uppercase() else pts[0].uppercase()
                        }
                        val countries = (listOf("EN", "ALL") + ttsVoices.map { regCode(it) }.distinct().sorted()).distinct()
                        Text("Voice Filter", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.weight(1.35f)) {
                                StitchedPill("Country: $selCountry \u25BC", selCountry != "ALL", { countryMenu = true }, Modifier.fillMaxWidth())
                                DropdownMenu(expanded = countryMenu, onDismissRequest = { countryMenu = false }, modifier = Modifier.background(LeatherColors.LeatherDark)) {
                                    countries.forEach { cc ->
                                        DropdownMenuItem(
                                                text = { Text(if (cc == "EN") "English (EN)" else if (cc == "ALL") "All Countries" else cc, color = if (selCountry == cc) LeatherColors.GoldTan else Color.White, fontWeight = FontWeight.SemiBold) },
                                                onClick = { selCountry = cc; countryMenu = false }
                                        )
                                    }
                                }
                            }
                            StitchedPill("Female", femOn, {
                                femOn = !femOn
                                if (femOn && !malOn) {
                                    val fv = ttsVoices.firstOrNull { isFem(it) && (selCountry == "ALL" || regCode(it).startsWith(selCountry)) }
                                    if (fv != null) onPrefs(prefs.copy(ttsVoiceName = fv)) else onPrefs(prefs.copy(ttsPitch = 1.08f))
                                }
                            }, Modifier.weight(1f))
                            StitchedPill("Male", malOn, {
                                malOn = !malOn
                                if (malOn && !femOn) {
                                    val mv = ttsVoices.firstOrNull { isMal(it) && (selCountry == "ALL" || regCode(it).startsWith(selCountry)) }
                                    if (mv != null) onPrefs(prefs.copy(ttsVoiceName = mv)) else onPrefs(prefs.copy(ttsPitch = 0.88f))
                                }
                            }, Modifier.weight(1f))
                        }
                        val byCountry = ttsVoices.filter { selCountry == "ALL" || regCode(it).startsWith(selCountry) }.ifEmpty { ttsVoices }
                        val shownVoices = when {
                            femOn && !malOn -> byCountry.filter { isFem(it) }.ifEmpty { byCountry }
                            malOn && !femOn -> byCountry.filter { isMal(it) }.ifEmpty { byCountry }
                            else -> byCountry
                        }
                        if (shownVoices.isNotEmpty()) {
                            Text("System Voice (${shownVoices.size})", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
                            shownVoices.take(20).forEachIndexed { vi, vn ->
                                val gTag = when {
                                    isFem(vn) -> " [F]"; isMal(vn) -> " [M]"; else -> ""
                                }
                                val cleanV = vn.removeSuffix("-local").replace("-x-", " ").uppercase() + gTag
                                StitchedPill("Voice ${vi + 1}: $cleanV", prefs.ttsVoiceName == vn, { onPrefs(prefs.copy(ttsVoiceName = vn)) }, Modifier.fillMaxWidth())
                            }
                        }
                    } else {
                        QuickFanEditorSection(prefs.fanSlots) { onPrefs(prefs.copy(fanSlots = it)) }
                    }
                }
                Box(Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (dragUp < -60f) onDismiss() else dragUp = 0f }, onDragCancel = { dragUp = 0f }) { ch, dy -> ch.consume(); dragUp = (dragUp + dy).coerceAtMost(0f) } }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(56.dp, 4.dp).background(LeatherColors.GoldTan, RoundedCornerShape(2.dp)))
                }
            }
            Box(Modifier.fillMaxWidth().weight(0.14f).pointerInput(Unit) { detectTapGestures(onLongPress = { onDismiss() }) })
        }
    }
}
