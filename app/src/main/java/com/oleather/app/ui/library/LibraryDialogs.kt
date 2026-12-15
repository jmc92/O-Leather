package com.oleather.app.ui.library
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.oleather.app.data.*
import com.oleather.app.ui.theme.*
import kotlinx.coroutines.*
@Composable internal fun BoxScope.LibraryOverlaysAndDialogs(selMode: Boolean, selectedUris: Set<String>, onSelectedUris: (Set<String>) -> Unit, visBooks: List<BookEntity>, bulkDeleteConfirm: Boolean, onBulkDeleteConfirm: (Boolean) -> Unit, assignOpen: Boolean, onAssignOpen: (Boolean) -> Unit, colNames: List<String>, gearOpen: Boolean, onGearOpen: (Boolean) -> Unit, prefs: com.oleather.app.ui.reader.ReaderPrefs, onPrefs: (com.oleather.app.ui.reader.ReaderPrefs) -> Unit, infoBook: BookEntity?, onInfoBook: (BookEntity?) -> Unit, deleteBook: BookEntity?, onDeleteBook: (BookEntity?) -> Unit, dao: BookDao, uiSc: Float) {
  val ctx = androidx.compose.ui.platform.LocalContext.current; val scope = rememberCoroutineScope()
  if (selMode) {
    Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill("All", selectedUris.size == visBooks.size, { onSelectedUris(visBooks.map { it.uri }.toSet()) }, Modifier.weight(1f))
        StitchedPill("None", false, { onSelectedUris(emptySet()) }, Modifier.weight(1f))
        StitchedPill("Cancel", false, { onSelectedUris(emptySet()) }, Modifier.weight(1f))
      }
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1.15f).stitchedBox(LeatherColors.LeatherMid, 10.dp).clickable { onAssignOpen(true) }.padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.BookmarkAdd, null, tint = LeatherColors.GoldTan, modifier = Modifier.size((15f * uiSc).dp))
          Text("Collection", color = Color.White, fontSize = (12.5f * uiSc).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        StitchedPill("Remove (${selectedUris.size})", true, { onBulkDeleteConfirm(true) }, Modifier.weight(1f))
      }
    }
  }
  if (bulkDeleteConfirm && selMode) {
    androidx.compose.ui.window.Dialog(onDismissRequest = { onBulkDeleteConfirm(false) }) {
      Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Remove Selected Books?", color = Color.White, fontSize = (19f * uiSc).sp, fontWeight = FontWeight.Bold)
        Text("Remove ${selectedUris.size} book(s) from your O-Leather library? (Original files stay on device.)", color = Color.White, fontSize = (15f * uiSc).sp, lineHeight = (21f * uiSc).sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
          StitchedPill("Cancel", false, { onBulkDeleteConfirm(false) })
          StitchedPill("Remove", true, { val victims = selectedUris.toList(); onSelectedUris(emptySet()); onBulkDeleteConfirm(false); scope.launch(Dispatchers.IO) { dao.deleteByUris(victims) } })
        }
      }
    }
  }
  AssignCollectionDialog(assignOpen && selMode, selectedUris.size, colNames, uiSc, { col -> val targets = selectedUris.toList(); onSelectedUris(emptySet()); onAssignOpen(false); scope.launch(Dispatchers.IO) { if (col.isNotEmpty() && col !in colNames) dao.upsertColBg(CollectionBgEntity(col, "")); dao.setCollection(targets, col) } }, { onAssignOpen(false) })
  var libVoices by remember { mutableStateOf<List<String>>(emptyList()) }; LaunchedEffect(gearOpen) { if (gearOpen && libVoices.isEmpty()) { val h = arrayOfNulls<android.speech.tts.TextToSpeech>(1); h[0] = android.speech.tts.TextToSpeech(ctx.applicationContext) { st -> val eng = h[0]; if (st == android.speech.tts.TextToSpeech.SUCCESS) { val dl = java.util.Locale.getDefault().language; libVoices = runCatching { eng?.voices?.sortedWith(compareBy({ !it.locale.language.equals(dl, true) }, { it.isNetworkConnectionRequired }, { -it.quality }, { it.locale.toString() }, { it.name }))?.map { it.name }.orEmpty() }.getOrDefault(emptyList()) }; runCatching { eng?.shutdown() } } } }; com.oleather.app.ui.components.GearDropdownSheet(gearOpen, { onGearOpen(false) }, prefs.mode, { onPrefs(prefs.copy(mode = it)) }, prefs.theme, { onPrefs(prefs.copy(theme = it)) }, prefs.font, { onPrefs(prefs.copy(font = it)) }, prefs.fontSize, { onPrefs(prefs.copy(fontSize = 18f)) }, prefs.contrastFix, { onPrefs(prefs.copy(contrastFix = it)) }, prefs.lineSpacing, { onPrefs(prefs.copy(lineSpacing = it)) }, prefs.marginDp, { dl -> onPrefs(prefs.copy(marginDp = (prefs.marginDp + dl).coerceIn(6, 48))) }, prefs.centerOffsetDp, { dl -> onPrefs(prefs.copy(centerOffsetDp = (prefs.centerOffsetDp + dl).coerceIn(-40, 40))) }, prefs.ttsRate, { onPrefs(prefs.copy(ttsRate = it)) }, prefs.ttsPitch, { onPrefs(prefs.copy(ttsPitch = it)) }, prefs.ttsAutoTurn, { onPrefs(prefs.copy(ttsAutoTurn = it)) }, libVoices, prefs.ttsVoiceName, { onPrefs(prefs.copy(ttsVoiceName = it)); com.oleather.app.ui.reader.PrefsStore.save(ctx, prefs) }, prefs.musicianMode, { onPrefs(prefs.copy(musicianMode = it)) }, prefs.musicianSpeed, { onPrefs(prefs.copy(musicianSpeed = it)) }, prefs.autoBackup, { onPrefs(prefs.copy(autoBackup = it)) }, { onPrefs(com.oleather.app.ui.reader.PrefsStore.load(ctx)) }, false, {}, prefs.fanSlots, { onPrefs(prefs.copy(fanSlots = it)) }, prefs.beforeReflow, { onPrefs(prefs.copy(beforeReflow = it)) }, prefs.dynamicFill, { onPrefs(prefs.copy(dynamicFill = it)) }, prefs.blendImages, { onPrefs(prefs.copy(blendImages = it)) }, prefs.titleBanner, { onPrefs(prefs.copy(titleBanner = it)) }, prefs.autoHideUi, { onPrefs(prefs.copy(autoHideUi = it)) }, prefs.orientation, { onPrefs(prefs.copy(orientation = it)) }, prefs.edgeBrightness, { onPrefs(prefs.copy(edgeBrightness = it)) }, prefs.keepAwake, { onPrefs(prefs.copy(keepAwake = it)) }, prefs.twoColumn, { onPrefs(prefs.copy(twoColumn = it)) }, { onPrefs(prefs.copy(fontSize = it)) }, prefs.bigUi, { onPrefs(prefs.copy(bigUi = it)) }, prefs.advancedReflow, { onPrefs(prefs.copy(advancedReflow = it)) }, prefs.ttsBgService, { onPrefs(prefs.copy(ttsBgService = it)); com.oleather.app.ui.reader.PrefsStore.save(ctx, prefs) }, uiSkin = prefs.uiSkin, onUiSkin = { onPrefs(prefs.copy(uiSkin = it)); com.oleather.app.ui.reader.PrefsStore.save(ctx, prefs) })
  infoBook?.let { ib ->
    var editTitle by remember(ib.uri) { mutableStateOf(ib.title) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { onInfoBook(null) }) {
      Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Book Title", color = LeatherColors.GoldTan, fontSize = (13f * uiSc).sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (17f * uiSc).sp, fontWeight = FontWeight.Bold), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = LeatherColors.GoldTan, unfocusedBorderColor = LeatherColors.GoldTan.copy(alpha = 0.45f), cursorColor = LeatherColors.GoldTan), modifier = Modifier.fillMaxWidth())
        HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.3f))
        Text("Format: ${ib.format}", color = LeatherColors.GoldTan, fontSize = (16f * uiSc).sp, fontWeight = FontWeight.SemiBold)
        Text("Page: ${ib.currentPage} / ${ib.totalPages}", color = Color.White, fontSize = (16f * uiSc).sp)
        Text("Folder: ${ib.folderName}", color = Color.White, fontSize = (16f * uiSc).sp)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
          StitchedPill("Cancel", false, { onInfoBook(null) })
          StitchedPill("Save", true, { val nt = editTitle.trim(); if (nt.isNotEmpty()) scope.launch(Dispatchers.IO) { dao.renameBook(ib.uri, nt) }; onInfoBook(null) })
        }
      }
    }
  }
  deleteBook?.let { dbk ->
    androidx.compose.ui.window.Dialog(onDismissRequest = { onDeleteBook(null) }) {
      Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Remove Book?", color = Color.White, fontSize = (19f * uiSc).sp, fontWeight = FontWeight.Bold)
        Text("Remove [${dbk.title}] from your O-Leather library? (Original file stays on device.)", color = Color.White, fontSize = (15f * uiSc).sp, lineHeight = (21f * uiSc).sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { StitchedPill(text = "Cancel", selected = false, onClick = { onDeleteBook(null) }); StitchedPill(text = "Remove", selected = true, onClick = { scope.launch { dao.deleteByUri(dbk.uri); onDeleteBook(null) } }) }
      }
    }
  }
}
