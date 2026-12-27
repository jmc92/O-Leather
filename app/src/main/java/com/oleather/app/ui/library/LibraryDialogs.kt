package com.oleather.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.oleather.app.data.BookDao
import com.oleather.app.data.BookEntity
import com.oleather.app.data.CollectionBgEntity
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private fun isObookItem(b: BookEntity): Boolean =
    b.folderName.equals("OBooks", true) || b.uri.contains("/OBooks/", true)

private fun deleteObookFile(ctx: android.content.Context, uriStr: String) {
    runCatching {
        val u = uriStr.toUri()
        if (u.scheme == "file") {
            val root = java.io.File(ctx.filesDir, "OBooks").canonicalFile
            val f = java.io.File(u.path ?: return).canonicalFile
            if (f.path.startsWith(root.path + java.io.File.separator)) f.delete()
        } else if (u.scheme == "content") {
            if (android.provider.DocumentsContract.isDocumentUri(ctx, u)) {
                android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, u)
            } else if (u.authority == "media") {
                ctx.contentResolver.delete(u, null, null)
            }
        }
    }
}

@Composable
private fun ObookDeleteToggle(checked: Boolean, onToggle: () -> Unit, uiSc: Float) {
    Row(
        Modifier
            .fillMaxWidth()
            .stitchedBox(
                if (checked) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 10.dp
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .size((20f * uiSc).dp)
                .stitchedBox(
                    if (checked) LeatherColors.GoldTan else LeatherColors.LeatherDark, 5.dp
                ), contentAlignment = Alignment.Center
        ) {
            if (checked) Text(
                "\u2713",
                color = Color.Black,
                fontSize = (13f * uiSc).sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            "Also delete downloaded file from OBooks",
            color = if (checked) LeatherColors.GoldTan else Color.White,
            fontSize = (13.5f * uiSc).sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun BoxScope.LibraryOverlaysAndDialogs(
    selMode: Boolean,
    selectedUris: Set<String>,
    onSelectedUris: (Set<String>) -> Unit,
    visBooks: List<BookEntity>,
    bulkDeleteConfirm: Boolean,
    onBulkDeleteConfirm: (Boolean) -> Unit,
    assignOpen: Boolean,
    onAssignOpen: (Boolean) -> Unit,
    colNames: List<String>,
    gearOpen: Boolean,
    onGearOpen: (Boolean) -> Unit,
    prefs: com.oleather.app.ui.reader.ReaderPrefs,
    onPrefs: (com.oleather.app.ui.reader.ReaderPrefs) -> Unit,
    infoBook: BookEntity?,
    onInfoBook: (BookEntity?) -> Unit,
    deleteBook: BookEntity?,
    onDeleteBook: (BookEntity?) -> Unit,
    dao: BookDao,
    uiSc: Float
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    if (selMode) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StitchedPill(
                    "All",
                    selectedUris.size == visBooks.size,
                    { onSelectedUris(visBooks.map { it.uri }.toSet()) },
                    Modifier.weight(1f)
                )
                StitchedPill("None", false, { onSelectedUris(emptySet()) }, Modifier.weight(1f))
                StitchedPill("Cancel", false, { onSelectedUris(emptySet()) }, Modifier.weight(1f))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .weight(1.15f)
                        .stitchedBox(LeatherColors.LeatherMid, 10.dp)
                        .clickable { onAssignOpen(true) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(
                        5.dp, Alignment.CenterHorizontally
                    ),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.BookmarkAdd,
                        null,
                        tint = LeatherColors.GoldTan,
                        modifier = Modifier.size((15f * uiSc).dp)
                    )
                    Text(
                        "Collection",
                        color = Color.White,
                        fontSize = (12.5f * uiSc).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                StitchedPill(
                    "Remove (${selectedUris.size})",
                    true,
                    { onBulkDeleteConfirm(true) },
                    Modifier.weight(1f)
                )
            }
        }
    }
    if (bulkDeleteConfirm && selMode) {
        val targetBooks = visBooks.filter { it.uri in selectedUris }
        val hasObooks = targetBooks.any(::isObookItem)
        var alsoDeleteFile by remember(selectedUris) { mutableStateOf(false) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { onBulkDeleteConfirm(false) }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Remove Selected Books?",
                    color = Color.White,
                    fontSize = (19f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (alsoDeleteFile) "Remove ${selectedUris.size} book(s) from your library and delete OBooks files from device?" else "Remove ${selectedUris.size} book(s) from your O-Leather library? (Original files stay on device.)",
                    color = Color.White,
                    fontSize = (15f * uiSc).sp,
                    lineHeight = (21f * uiSc).sp
                )
                if (hasObooks) ObookDeleteToggle(
                    alsoDeleteFile, { alsoDeleteFile = !alsoDeleteFile }, uiSc
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { onBulkDeleteConfirm(false) })
                    StitchedPill("Remove", true, {
                        val victims = selectedUris.toList()
                        val delDisk = alsoDeleteFile
                        onSelectedUris(emptySet())
                        onBulkDeleteConfirm(false)
                        scope.launch(Dispatchers.IO) {
                            if (delDisk) targetBooks.filter(::isObookItem)
                                .forEach { deleteObookFile(ctx, it.uri) }
                            dao.deleteByUris(victims)
                        }
                    })
                }
            }
        }
    }
    AssignCollectionDialog(
        assignOpen && selMode,
        selectedUris.size,
        colNames,
        prefs.hideCollected,
        uiSc,
        { hv ->
            val nxt = prefs.copy(hideCollected = hv)
            onPrefs(nxt)
            com.oleather.app.ui.reader.PrefsStore.save(
                ctx, nxt
            )
        },
        { col ->
            val targets = selectedUris.toList()
            onSelectedUris(emptySet())
            onAssignOpen(false)
            scope.launch(Dispatchers.IO) {
                if (col.isNotEmpty() && col !in colNames) dao.upsertColBg(
                    CollectionBgEntity(
                        col, ""
                    )
                )
                dao.setCollection(targets, col)
            }
        },
        { onAssignOpen(false) })
    var libVoices by remember { mutableStateOf<List<String>>(emptyList()) }
    var libEngines by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var libEnginePkg by remember {
        mutableStateOf(
            ctx.getSharedPreferences("oleather_prefs", 0)
                .getString("ttseng", "")
                .orEmpty()
        )
    }
    DisposableEffect(gearOpen, libEnginePkg) {
        val holder = arrayOfNulls<android.speech.tts.TextToSpeech>(1)
        if (gearOpen) {
            holder[0] = android.speech.tts.TextToSpeech(ctx.applicationContext, { st ->
                if (st == android.speech.tts.TextToSpeech.SUCCESS) {
                    val dl = java.util.Locale.getDefault().language
                    libEngines = runCatching {
                        holder[0]?.engines?.map { it.name to it.label }
                            .orEmpty()
                    }.getOrDefault(emptyList())
                    libVoices = runCatching {
                        holder[0]?.voices?.sortedWith(
                            compareBy(
                                {
                                !it.locale.language.equals(
                                    dl, true
                                )
                            },
                                { it.isNetworkConnectionRequired },
                                { -it.quality },
                                { it.locale.toString() },
                                { it.name })
                        )?.map { it.name }.orEmpty()
                    }.getOrDefault(emptyList())
                }
                runCatching { holder[0]?.shutdown() }
            }, libEnginePkg.ifEmpty { null })
        }
        onDispose { runCatching { holder[0]?.shutdown() } }
    }
    com.oleather.app.ui.components.GearDropdownSheet(
        gearOpen,
        { onGearOpen(false) },
        prefs,
        { nxt ->
            onPrefs(nxt)
            com.oleather.app.ui.reader.PrefsStore.save(ctx, nxt)
        },
        false,
        {},
        libVoices,
        libEngines,
        libEnginePkg,
        { pkg ->
            libEnginePkg = pkg
            ctx.getSharedPreferences("oleather_prefs", 0).edit().putString("ttseng", pkg).apply()
            val nxt = prefs.copy(ttsVoiceName = "")
            onPrefs(nxt)
            com.oleather.app.ui.reader.PrefsStore.save(ctx, nxt)
        },
        { onPrefs(com.oleather.app.ui.reader.PrefsStore.load(ctx)) },
        showReflow = false,
        showTtsToggle = false
    )
    infoBook?.let { ib ->
        var editTitle by remember(ib.uri) { mutableStateOf(ib.title) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { onInfoBook(null) }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Book Title",
                    color = LeatherColors.GoldTan,
                    fontSize = (13f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = editTitle,
                    onValueChange = { editTitle = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = (17f * uiSc).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LeatherColors.GoldTan,
                        unfocusedBorderColor = LeatherColors.GoldTan.copy(alpha = 0.45f),
                        cursorColor = LeatherColors.GoldTan
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                val infoFmt = remember(ib.uri, ib.format) {
                    if (ib.format.equals(
                            "ZIP", true
                        ) && com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(
                            ctx, ib.uri.toUri()
                        )
                    ) "Multi-Zip" else ib.format
                }
                HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.3f))
                Text(
                    "Format: $infoFmt",
                    color = LeatherColors.GoldTan,
                    fontSize = (16f * uiSc).sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Page: ${ib.currentPage} / ${ib.totalPages}",
                    color = Color.White,
                    fontSize = (16f * uiSc).sp
                )
                Text("Folder: ${ib.folderName}", color = Color.White, fontSize = (16f * uiSc).sp)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { onInfoBook(null) })
                    StitchedPill("Save", true, {
                        val nt = editTitle.trim()
                        if (nt.isNotEmpty()) scope.launch(Dispatchers.IO) {
                            dao.renameBook(
                                ib.uri, nt
                            )
                        }
                        onInfoBook(null)
                    })
                }
            }
        }
    }
    deleteBook?.let { dbk ->
        val canDeleteFile = isObookItem(dbk)
        var alsoDeleteFile by remember(dbk.uri) { mutableStateOf(false) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { onDeleteBook(null) }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Remove Book?",
                    color = Color.White,
                    fontSize = (19f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (alsoDeleteFile) "Remove [${dbk.title}] from your library and delete the file from OBooks?" else "Remove [${dbk.title}] from your O-Leather library? (Original file stays on device.)",
                    color = Color.White,
                    fontSize = (15f * uiSc).sp,
                    lineHeight = (21f * uiSc).sp
                )
                if (canDeleteFile) ObookDeleteToggle(
                    alsoDeleteFile, { alsoDeleteFile = !alsoDeleteFile }, uiSc
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill(
                        text = "Cancel", selected = false, onClick = { onDeleteBook(null) })
                    StitchedPill(text = "Remove", selected = true, onClick = {
                        val delDisk = alsoDeleteFile
                        scope.launch(Dispatchers.IO) {
                            if (delDisk && canDeleteFile) deleteObookFile(ctx, dbk.uri)
                            dao.deleteByUri(dbk.uri)
                            kotlinx.coroutines.withContext(Dispatchers.Main) { onDeleteBook(null) }
                        }
                    })
                }
            }
        }
    }
}
