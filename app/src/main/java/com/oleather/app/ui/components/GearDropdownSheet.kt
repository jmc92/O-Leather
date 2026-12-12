package com.oleather.app.ui.components
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.oleather.app.ui.theme.*
import kotlinx.coroutines.launch
@Composable fun GearDropdownSheet(visible: Boolean, onDismiss: () -> Unit, mode: ReaderMode, onMode: (ReaderMode) -> Unit, theme: ReaderTheme, onTheme: (ReaderTheme) -> Unit, font: ReaderFont, onFont: (ReaderFont) -> Unit, fontSize: Float, onResetZoom: () -> Unit, contrastFix: Boolean, onContrastFix: (Boolean) -> Unit, lineSpacing: Float, onSpacing: (Float) -> Unit, marginDp: Int, onMarginDelta: (Int) -> Unit, centerOffsetDp: Int = 0, onCenterOffsetDelta: (Int) -> Unit = {}, ttsRate: Float = 1.0f, onTtsRate: (Float) -> Unit = {}, ttsPitch: Float = 1.0f, onTtsPitch: (Float) -> Unit = {}, ttsAutoTurn: Boolean = true, onTtsAutoTurn: (Boolean) -> Unit = {}, ttsVoices: List<String> = emptyList(), ttsVoiceName: String = "", onTtsVoice: (String) -> Unit = {}, musicianMode: Boolean = false, onMusicianMode: (Boolean) -> Unit = {}, musicianSpeed: Int = 3, onMusicianSpeed: (Int) -> Unit = {}, autoBackup: Boolean = true, onAutoBackup: (Boolean) -> Unit = {}, onPrefsReloaded: () -> Unit = {}, ttsPlaying: Boolean, onTtsToggle: () -> Unit, savedSlots: List<FanSlot>, onSaveSlots: (List<FanSlot>) -> Unit, showRaw: Boolean, onShowRaw: (Boolean) -> Unit, dynamicFill: Boolean, onDynamicFill: (Boolean) -> Unit, blendImages: Boolean, onBlendImages: (Boolean) -> Unit, titleBanner: Boolean, onTitleBanner: (Boolean) -> Unit, autoHideUi: Boolean, onAutoHideUi: (Boolean) -> Unit, orientation: Int, onOrientation: (Int) -> Unit, edgeBrightness: Boolean, onEdgeBrightness: (Boolean) -> Unit, keepAwake: Boolean, onKeepAwake: (Boolean) -> Unit, twoColumn: Boolean = false, onTwoColumn: (Boolean) -> Unit = {}, onFontSize: (Float) -> Unit = {}, bigUi: Boolean = false, onBigUi: (Boolean) -> Unit = {}, advancedReflow: Boolean = false, onAdvancedReflow: (Boolean) -> Unit = {}, ttsBgService: Boolean = false, onTtsBgService: (Boolean) -> Unit = {}, ttsEngines: List<Pair<String, String>> = emptyList(), ttsEnginePkg: String = "", onTtsEngine: (String) -> Unit = {}, uiSkin: UiSkin = UiSkin.BROWN, onUiSkin: (UiSkin) -> Unit = {}, leftHandUi: Boolean = false, onLeftHandUi: (Boolean) -> Unit = {}) {
  if (!visible) return
  var dragUp by remember { mutableFloatStateOf(0f) }
  var tab by remember { mutableIntStateOf(0) }; var tipsOpen by remember { mutableStateOf(false) }
  val gCtx = LocalContext.current
  val gScope = rememberCoroutineScope()
  val gDb = remember { com.oleather.app.data.AppDatabase.get(gCtx) }
  val gBackupPick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) gScope.launch { val msg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.oleather.app.data.LibraryBackupManager.exportToUri(gCtx, gDb, u) }; Toast.makeText(gCtx, msg, Toast.LENGTH_SHORT).show() } }
  val gRestorePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) gScope.launch { val msg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.oleather.app.data.LibraryBackupManager.importFromUri(gCtx, gDb, u) }; onPrefsReloaded(); Toast.makeText(gCtx, msg, Toast.LENGTH_SHORT).show() } }
  val fontPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null && CustomFontStore.importUri(gCtx, u)) { onFont(ReaderFont.CUSTOM); Toast.makeText(gCtx, "Custom font loaded", Toast.LENGTH_SHORT).show() } }
  val gSc = if (bigUi) 1.22f else 1f; androidx.compose.runtime.CompositionLocalProvider(LocalUiScale provides gSc) { Column(Modifier.fillMaxSize().padding(top = LeatherColors.sysTopDp)) {
    Column(Modifier.fillMaxWidth().weight(0.86f).offset { IntOffset(0, dragUp.coerceAtMost(0f).toInt()) }.stitchedBox(LeatherColors.LeatherDark, 16.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text("Reader Settings & Quick Fan", color = Color.White, fontSize = (16.5f * gSc).sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); StitchedPill("?", false, { tipsOpen = true }); StitchedPill("X", false, onDismiss) }
      if (tipsOpen) androidx.compose.ui.window.Dialog(onDismissRequest = { tipsOpen = false }) {
        Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Supported Formats", color = LeatherColors.GoldTan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
          Text("PDF, EPUB, CBZ, CB7, FB2, DOCX, ODT, TXT, MD, HTML, MOBI, AZW3, RTF", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
          androidx.compose.material3.HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
          Text("Gestures & Shortcuts", color = LeatherColors.GoldTan, fontSize = (18f * gSc).sp, fontWeight = FontWeight.Bold)
          Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("• Edge Page Turn: Drag from the left or right edge to turn pages (curl slant follows top, middle, or bottom touch).", color = Color.White, fontSize = (13.5f * gSc).sp)
            Text("• Zoom Icon: Tap to enable pinch/pan zoom (1x–4x); long-press to reset back to 100%.", color = Color.White, fontSize = (13.5f * gSc).sp)
            Text("• Long-Press Text: Opens Offline Dictionary, Highlight Colors, and Notes.", color = Color.White, fontSize = (13.5f * gSc).sp)
            Text("• Auto-Hide UI: Hides bars after 7s or on page turn; double-tap the page or shake the phone to toggle UI.", color = Color.White, fontSize = (13.5f * gSc).sp)
            Text("• Edge Brightness: Slide vertically along the side strip to adjust brightness.", color = Color.White, fontSize = (13.5f * gSc).sp)
            Text("• Radial Quick Fan (≡) & Gear: 6 customizable shortcuts; swipe up or long-press below Gear sheet to close.", color = Color.White, fontSize = (13.5f * gSc).sp)
            Text("• Double-Press Back: Confirms before closing a book or exiting O-Leather.", color = Color.White, fontSize = (13.5f * gSc).sp)
            androidx.compose.material3.HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
            Text("About", color = LeatherColors.GoldTan, fontSize = (17f * gSc).sp, fontWeight = FontWeight.Bold)
            val ghUri = android.net.Uri.parse("https://github.com/jmc92/O-Leather")
            val abTxt = androidx.compose.ui.text.buildAnnotatedString { append("O-Leather was made by "); pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFE8CFA0), fontWeight = FontWeight.Bold, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)); append("jmc92 of github"); pop(); append(". If you have any issues or comments, send them to me there.") }
            Text(abTxt, color = Color.White, fontSize = (13.5f * gSc).sp, modifier = Modifier.clickable { runCatching { gCtx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, ghUri)) } })
            Text("O-Leather never collects any data, and never connects to the internet for anything unless you choose to do a public domain book search, which connects to project gutenberg and the servers of internet archive in order to find the books you're looking for.", color = Color.White.copy(alpha = 0.9f), fontSize = (13f * gSc).sp)
            Text("O-Leather is free, open-source software licensed under GPL-3.0 and provided as-is without warranty.", color = Color.White.copy(alpha = 0.85f), fontSize = (12.5f * gSc).sp)
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { StitchedPill("Got It", true, { tipsOpen = false }) }
        }
      }
      Spacer(Modifier.height(8.dp))
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Settings", tab == 0, { tab = 0 }, Modifier.weight(1f)); StitchedPill("TTS Listen", tab == 1, { tab = 1 }, Modifier.weight(1f)); StitchedPill("Quick Fan", tab == 2, { tab = 2 }, Modifier.weight(1f)) }
      Spacer(Modifier.height(10.dp))
      Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tab == 0) {
          Text("APPEARANCE", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          Text("Display Options", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Title Banner", titleBanner, { onTitleBanner(!titleBanner) }, Modifier.weight(1f)); StitchedPill(if (bigUi) "Big UI" else "Small UI", bigUi, { onBigUi(!bigUi) }, Modifier.weight(1f)) }
          StitchedPill(if (leftHandUi) "Left Hand UI" else "Right Hand UI", leftHandUi, { onLeftHandUi(!leftHandUi) }, Modifier.fillMaxWidth())
          Text("UI Skin", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { UiSkin.entries.forEach { sk -> StitchedPill(sk.label, uiSkin == sk, { LeatherColors.activeSkin = sk; onUiSkin(sk) }, Modifier.weight(1f)) } }
          Text("BACKGROUND", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(ReaderTheme.LIGHT, ReaderTheme.SEPIA, ReaderTheme.NEWS).forEach { th -> val lbl = th.name.lowercase().replaceFirstChar { it.uppercase() }; StitchedPill(lbl, theme == th, { onTheme(th) }, Modifier.weight(1f)) } }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Clear", theme == ReaderTheme.CLEAR, { onTheme(ReaderTheme.CLEAR) }, Modifier.weight(1f)); StitchedPill("Ui Skin", theme == ReaderTheme.UI_SKIN, { onTheme(ReaderTheme.UI_SKIN) }, Modifier.weight(1f)) }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Contrast Fix", contrastFix, { onContrastFix(!contrastFix) }, Modifier.weight(1f)); StitchedPill("Fill Screen", dynamicFill, { onDynamicFill(!dynamicFill) }, Modifier.weight(1f)) }
          StitchedPill("Edge Brightness", edgeBrightness, { onEdgeBrightness(!edgeBrightness) }, Modifier.fillMaxWidth())
          Text("TYPOGRAPHY", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          Text("Font Family", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          val fOrd = listOf("Clear Type", "Sans", "Mono", "Serif", "Cursive", "Custom").mapNotNull { lbl -> ReaderFont.entries.firstOrNull { it.label == lbl } }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { fOrd.take(3).forEach { f -> StitchedPill(f.label, font == f, { onFont(f); if (f != ReaderFont.CLEAR && fontSize > 36f) onFontSize(36f) }, Modifier.weight(1f)) } }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { fOrd.drop(3).forEach { f -> StitchedPill(f.label, font == f, { onFont(f); if (f != ReaderFont.CLEAR && fontSize > 36f) onFontSize(36f) }, Modifier.weight(1f)) } }
          StitchedPill("+ Import Custom Font (.ttf / .otf)", font == ReaderFont.CUSTOM, { fontPick.launch(arrayOf("*/*")) })
          Text("Text Size", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { StitchedPill("-", false, { onFontSize((fontSize - 2f).coerceAtLeast(12f)) }); Text("${fontSize.toInt()}sp", color = Color.White, fontSize = (13f * gSc).sp, fontWeight = FontWeight.Bold); StitchedPill("+", false, { onFontSize((fontSize + 2f).coerceAtMost(if (font == ReaderFont.CLEAR) 38f else 36f)) }); StitchedPill("Reset to Default (18sp)", fontSize != 18f, onResetZoom) }
          Text("Line Spacing", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1.25f, 1.45f, 1.65f).forEach { s -> StitchedPill("${s}x", lineSpacing == s, { onSpacing(s) }) } }
          Text("PAGE LAYOUT", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          Text("Reading Mode", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { ReaderMode.entries.forEach { m -> StitchedPill(m.label, mode == m, { onMode(m) }, Modifier.weight(1f)) }; StitchedPill("2-Column", twoColumn, { onTwoColumn(!twoColumn) }, Modifier.weight(1f)) }
          Text("Page Margins & Centering", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Margin -", false, { onMarginDelta(-4) }, Modifier.weight(1f)); Text("${marginDp}dp", color = Color.White, fontSize = (13f * gSc).sp, fontWeight = FontWeight.Bold); StitchedPill("Margin +", false, { onMarginDelta(4) }, Modifier.weight(1f)) }
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Center -", false, { onCenterOffsetDelta(-4) }, Modifier.weight(1f)); StitchedPill("${centerOffsetDp}dp", centerOffsetDp != 0, { onCenterOffsetDelta(-centerOffsetDp) }); StitchedPill("Center +", false, { onCenterOffsetDelta(4) }, Modifier.weight(1f)) }
          Text("Screen Orientation", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0 to "Auto", 1 to "Portrait", 2 to "Landscape").forEach { (id, lbl) -> StitchedPill(lbl, orientation == id, { onOrientation(id) }) } }
          Text("Reflow Mode", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("No Reflow", showRaw && !advancedReflow, { onShowRaw(true); onAdvancedReflow(false) }, Modifier.weight(1f)); StitchedPill("Standard Reflow", !showRaw && !advancedReflow, { onShowRaw(false); onAdvancedReflow(false) }, Modifier.weight(1.2f)) }
          StitchedPill("Advanced Reflow", advancedReflow, { onShowRaw(false); onAdvancedReflow(true) }, Modifier.fillMaxWidth())
          
          Text("BEHAVIOR & AUDIO", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Musician's Mode", musicianMode, { onMusicianMode(!musicianMode) }, Modifier.weight(1f)); StitchedPill("Keep Awake", keepAwake, { onKeepAwake(!keepAwake) }, Modifier.weight(1f)) }
          if (musicianMode) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Speed -", false, { onMusicianSpeed((musicianSpeed - 1).coerceIn(1, 10)) }, Modifier.weight(1f)); StitchedPill("Spd $musicianSpeed", musicianSpeed != 3, { onMusicianSpeed(3) }); StitchedPill("Speed +", false, { onMusicianSpeed((musicianSpeed + 1).coerceIn(1, 10)) }, Modifier.weight(1f)) }
          StitchedPill("Auto-Hide Interface", autoHideUi, { onAutoHideUi(!autoHideUi) }, Modifier.fillMaxWidth())
          Text("BACKUP LIBRARY", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Backup All", false, { gBackupPick.launch("oleather_backup.json") }, Modifier.weight(1f)); StitchedPill("Restore All", false, { gRestorePick.launch(arrayOf("application/json", "*/*")) }, Modifier.weight(1f)); StitchedPill("Open Drive", false, { com.oleather.app.data.LibraryBackupManager.openGoogleDrive(gCtx) }, Modifier.weight(1f)) }
          StitchedPill("Auto-Backup Session (UBooks): " + (if (autoBackup) "ON" else "OFF"), autoBackup, { onAutoBackup(!autoBackup) }, Modifier.fillMaxWidth())
        } else if (tab == 1) {
          Text("TEXT-TO-SPEECH PLAYBACK", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold)
          StitchedPill(if (ttsPlaying) "Stop Reading Aloud" else "Start Reading Aloud", ttsPlaying, onTtsToggle, Modifier.fillMaxWidth())
          StitchedPill("Auto-Advance Pages: " + (if (ttsAutoTurn) "ON" else "OFF"), ttsAutoTurn, { onTtsAutoTurn(!ttsAutoTurn) }, Modifier.fillMaxWidth())
          if (ttsEngines.size > 1) { Text("TTS Engine", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp); Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { ttsEngines.forEach { (pkg, lbl) -> StitchedPill(lbl.substringBefore(" ").take(14), ttsEnginePkg == pkg || (ttsEnginePkg.isEmpty() && pkg.contains("google", true)), { onTtsEngine(pkg) }) } } }
          StitchedPill("Install / Switch System TTS Voices", false, { runCatching { gCtx.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }, Modifier.fillMaxWidth())
          Text("Speech Speed", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Slower", false, { onTtsRate((ttsRate - 0.15f).coerceIn(0.5f, 2.0f)) }, Modifier.weight(1f)); StitchedPill(String.format("%.2fx", ttsRate), ttsRate != 1.0f, { onTtsRate(1.0f) }); StitchedPill("Faster", false, { onTtsRate((ttsRate + 0.15f).coerceIn(0.5f, 2.0f)) }, Modifier.weight(1f)) }
          Text("Voice Pitch", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("Lower", false, { onTtsPitch((ttsPitch - 0.1f).coerceIn(0.7f, 1.3f)) }, Modifier.weight(1f)); StitchedPill(String.format("%.2fx", ttsPitch), ttsPitch != 1.0f, { onTtsPitch(1.0f) }); StitchedPill("Higher", false, { onTtsPitch((ttsPitch + 0.1f).coerceIn(0.7f, 1.3f)) }, Modifier.weight(1f)) }
          var femOn by remember { mutableStateOf(false) }; var malOn by remember { mutableStateOf(false) }; var selCountry by remember { mutableStateOf("EN") }; var countryMenu by remember { mutableStateOf(false) }; val fKeys = setOf("female","woman","sfg","tpc","iol","fis","gba","gbd","wba","wbc"); val mKeys = setOf("male","man","iom","tpd","gbb","gbc","wbb","wbd"); val isFem = { s: String -> s.lowercase().split('-', '_', ' ').any { it in fKeys } }; val isMal = { s: String -> s.lowercase().split('-', '_', ' ').any { it in mKeys } }; val regCode = { s: String -> val pts = s.split('-', '_'); if (pts.size >= 2 && pts[1].length == 2) (pts[0] + "-" + pts[1]).uppercase() else pts[0].uppercase() }; val countries = (listOf("EN", "ALL") + ttsVoices.map { regCode(it) }.distinct().sorted()).distinct(); Text("Voice Filter", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.weight(1.35f)) { StitchedPill("Country: $selCountry ▼", selCountry != "ALL", { countryMenu = true }, Modifier.fillMaxWidth()); androidx.compose.material3.DropdownMenu(expanded = countryMenu, onDismissRequest = { countryMenu = false }, modifier = Modifier.background(LeatherColors.LeatherDark)) { countries.forEach { cc -> androidx.compose.material3.DropdownMenuItem(text = { Text(if (cc == "EN") "English (EN)" else if (cc == "ALL") "All Countries" else cc, color = if (selCountry == cc) LeatherColors.GoldTan else Color.White, fontWeight = FontWeight.SemiBold) }, onClick = { selCountry = cc; countryMenu = false }) } } }; StitchedPill("Female", femOn, { femOn = !femOn; if (femOn && !malOn) { val fv = ttsVoices.firstOrNull { isFem(it) && (selCountry == "ALL" || regCode(it).startsWith(selCountry)) }; if (fv != null) onTtsVoice(fv) else onTtsPitch(1.08f) } }, Modifier.weight(1f)); StitchedPill("Male", malOn, { malOn = !malOn; if (malOn && !femOn) { val mv = ttsVoices.firstOrNull { isMal(it) && (selCountry == "ALL" || regCode(it).startsWith(selCountry)) }; if (mv != null) onTtsVoice(mv) else onTtsPitch(0.88f) } }, Modifier.weight(1f)) }; val byCountry = ttsVoices.filter { selCountry == "ALL" || regCode(it).startsWith(selCountry) }.ifEmpty { ttsVoices }; val shownVoices = when { femOn && !malOn -> byCountry.filter { isFem(it) }.ifEmpty { byCountry }; malOn && !femOn -> byCountry.filter { isMal(it) }.ifEmpty { byCountry }; else -> byCountry }; if (shownVoices.isNotEmpty()) { Text("System Voice (${shownVoices.size})", color = LeatherColors.GoldTan, fontSize = (12f * gSc).sp, fontWeight = FontWeight.Bold); shownVoices.take(20).forEachIndexed { vi, vn -> val gTag = when { isFem(vn) -> " [F]"; isMal(vn) -> " [M]"; else -> "" }; val cleanV = vn.removeSuffix("-local").replace("-x-", " ").uppercase() + gTag; StitchedPill("Voice ${vi + 1}: $cleanV", ttsVoiceName == vn, { onTtsVoice(vn) }, Modifier.fillMaxWidth()) } }
        } else {
          QuickFanEditorSection(savedSlots, onSaveSlots)
        }
      }
      Box(Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (dragUp < -60f) onDismiss() else dragUp = 0f }, onDragCancel = { dragUp = 0f }) { ch, dy -> ch.consume(); dragUp = (dragUp + dy).coerceAtMost(0f) } }, contentAlignment = Alignment.Center) { Box(Modifier.size(56.dp, 4.dp).background(LeatherColors.GoldTan, RoundedCornerShape(2.dp))) }
    }
    Box(Modifier.fillMaxWidth().weight(0.14f).pointerInput(Unit) { detectTapGestures(onLongPress = { onDismiss() }) })
  } }
}
