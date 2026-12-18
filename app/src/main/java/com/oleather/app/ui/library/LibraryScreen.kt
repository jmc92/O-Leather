package com.oleather.app.ui.library

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.documentfile.provider.DocumentFile
import com.oleather.app.data.*
import com.oleather.app.engine.CoverCache
import com.oleather.app.ui.theme.*
import kotlinx.coroutines.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(db: AppDatabase, onOpenBook: (BookEntity) -> Unit) {
    val ctx = LocalContext.current;
    val scope = rememberCoroutineScope();
    val dao = db.bookDao()
    val books by dao.observeAll().collectAsState(emptyList());
    val folders by dao.observeFolders().collectAsState(emptyList());
    val colBgs by dao.observeColBgs().collectAsState(emptyList());
    var colOpen by remember { mutableStateOf(false) };
    var activeCol by remember { mutableStateOf("") };
    var assignOpen by remember { mutableStateOf(false) };
    val colNames = remember(books, colBgs) { (books.map { it.collectionName }.filter { it.isNotBlank() } + colBgs.map { it.name }).distinct().sorted() };
    val visBooks = remember(books, activeCol) { if (activeCol.isEmpty()) books else books.filter { it.collectionName == activeCol } };
    val colBgUri = colBgs.firstOrNull { it.name == activeCol }?.bgUri.orEmpty();
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null && activeCol.isNotEmpty()) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; scope.launch(Dispatchers.IO) { dao.upsertColBg(CollectionBgEntity(activeCol, u.toString())) }
        }
    }
    var discovered by remember { mutableStateOf<List<DiscoveredBook>?>(null) };
    var scanStatus by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) };
    val libSp = remember { ctx.getSharedPreferences("oleather_prefs", android.content.Context.MODE_PRIVATE) }
    var isGrid by remember { mutableStateOf(libSp.getBoolean("lib_grid", true)) }
    var listScale by remember {
        mutableFloatStateOf(((libSp.all["lib_scale"] as? Number)?.toFloat() ?: 1f).coerceIn(1f, 2f))
    }
    var gridCols by remember { mutableIntStateOf(libSp.getInt("lib_cols", 2).coerceIn(1, 4)) }
    LaunchedEffect(isGrid, listScale, gridCols) { libSp.edit().putBoolean("lib_grid", isGrid).putFloat("lib_scale", listScale).putInt("lib_cols", gridCols).apply() }
    val gridState = rememberLazyGridState();
    var scrollTopTick by remember { mutableIntStateOf(0) }; LaunchedEffect(scrollTopTick, books.firstOrNull()?.uri) { if (scrollTopTick > 0) gridState.scrollToItem(0) }
    var searchOpen by remember { mutableStateOf(false) };
    var gearOpen by remember { mutableStateOf(false) };
    var prefs by remember { mutableStateOf(com.oleather.app.ui.reader.PrefsStore.load(ctx)) };
    val uiSc = if (prefs.bigUi) 1.15f else 1f;
    var localPool by remember { mutableStateOf<List<DiscoveredBook>>(emptyList()) };
    var infoBook by remember { mutableStateOf<BookEntity?>(null) }; fun launchBook(bk: BookEntity) {
        onOpenBook(bk)
    };
    var deleteBook by remember { mutableStateOf<BookEntity?>(null) };
    var deleteFolder by remember { mutableStateOf<WatchedFolderEntity?>(null) };
    var deleteColName by remember { mutableStateOf<String?>(null) };
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) };
    var bulkDeleteConfirm by remember { mutableStateOf(false) };
    val selMode = selectedUris.isNotEmpty()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) };
            val name = DocumentFile.fromTreeUri(ctx, uri)?.name
                    ?: "Master Folder"; scope.launch { dao.upsertFolder(WatchedFolderEntity(uri.toString(), name)); scanStatus = "Added folder: " + name }
        }
    }


    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch(Dispatchers.IO) {
            uris.forEach { runCatching { ctx.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } };
            val seenKeys = books.map { it.title.trim().lowercase() + "|" + it.format.uppercase() }.toMutableSet();
            val parsed = uris.mapNotNull { SafScanner.fromSingleUri(ctx, it) };
            val added = parsed.filter { seenKeys.add(it.title.trim().lowercase() + "|" + it.format.uppercase()) }; if (parsed.size < uris.size) withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, "Unsupported file format", android.widget.Toast.LENGTH_SHORT).show() } else if (added.size < parsed.size) withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, "Skipped duplicate filename(s)", android.widget.Toast.LENGTH_SHORT).show() }; if (added.isNotEmpty()) {
            val now = System.currentTimeMillis(); dao.insertAll(added); dao.touchAll(added.map { it.uri }, now); scrollTopTick++
        }
        }
    }
    Box(Modifier.fillMaxSize().background(LeatherColors.LibBg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        if (colBgUri.isNotEmpty()) {
            coil.compose.AsyncImage(model = colBgUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)))
        }; Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            CompositionLocalProvider(LocalUiScale provides uiSc) {
                Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 12.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(androidx.compose.ui.res.painterResource(com.oleather.app.R.drawable.app_logo), null, modifier = Modifier.size((28f * uiSc).dp)); Spacer(Modifier.width(8.dp)); Text(if (activeCol.isEmpty()) "Library" else activeCol, color = Color.White, fontSize = (18f * uiSc).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); StitchedPill(if (isGrid) "List" else "Grid", false, { selectedUris = emptySet(); isGrid = !isGrid }); Spacer(Modifier.width(6.dp)); StitchedPill("Zoom", false, {
                    selectedUris = emptySet(); if (isGrid) gridCols = if (gridCols >= 4) 1 else gridCols + 1 else listScale = when (listScale) {
                    1f -> 1.5f; 1.5f -> 2f; else -> 1f
                }
                }); Spacer(Modifier.width(6.dp)); Box(Modifier.size((38f * uiSc).dp, (36f * uiSc).dp).stitchedBox(if (colOpen || activeCol.isNotEmpty()) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 10.dp).then(if (colOpen || activeCol.isNotEmpty()) Modifier.border(1.dp, Color.Black, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)) else Modifier).clickable { selectedUris = emptySet(); colOpen = !colOpen; if (colOpen) searchOpen = false }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Bookmarks, "Collections", tint = if (colOpen || activeCol.isNotEmpty()) LeatherColors.GoldTan else Color.White, modifier = Modifier.size((16f * uiSc).dp)) }; Spacer(Modifier.width(6.dp)); Box(Modifier.size((38f * uiSc).dp, (36f * uiSc).dp).stitchedBox(if (searchOpen) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 10.dp).then(if (searchOpen) Modifier.border(1.dp, Color.Black, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)) else Modifier).clickable { selectedUris = emptySet(); searchOpen = !searchOpen; if (searchOpen) colOpen = false }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Search, "Search", tint = if (searchOpen) LeatherColors.GoldTan else Color.White, modifier = Modifier.size((16f * uiSc).dp)) }
                }; Spacer(Modifier.height(8.dp))
                CollectionsPopover(colOpen, colNames, activeCol, colBgUri.isNotEmpty(), uiSc, { activeCol = it }, { nm -> activeCol = nm; scope.launch(Dispatchers.IO) { dao.upsertColBg(CollectionBgEntity(nm, "")) } }, { bgPicker.launch(arrayOf("image/*")) }, { scope.launch(Dispatchers.IO) { dao.upsertColBg(CollectionBgEntity(activeCol, "")) } }, { deleteColName = activeCol }, { colOpen = false })
                LibrarySearchSheet(searchOpen, books, localPool, { if (folders.isNotEmpty() && localPool.isEmpty()) scope.launch { val existing = withContext(Dispatchers.IO) { dao.getAllUris().toSet() }; localPool = withContext(Dispatchers.IO) { SafScanner.scanFolders(ctx, folders.map { it.treeUri }, existing).filter { it.uri !in existing } } } }, { selectedUris = emptySet(); filePicker.launch(arrayOf("*/*")) }, { searchOpen = false; launchBook(it) }, { d ->
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis();
                        val ent = BookEntity(d.uri, d.name.substringBeforeLast("."), d.format, d.relativePath, lastOpened = now); if (books.any { it.title.trim().equals(ent.title.trim(), true) && it.format.equals(ent.format, true) }) {
                        withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, "Already in library", android.widget.Toast.LENGTH_SHORT).show() }; return@launch
                    }; dao.insertAll(listOf(ent)); dao.touchAll(listOf(ent.uri), now); localPool = localPool.filterNot { it.uri == d.uri }; scrollTopTick++
                    }
                }, { gbEnt ->
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis(); if (books.any { it.title.trim().equals(gbEnt.title.trim(), true) && it.format.equals(gbEnt.format, true) }) {
                        withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, "Already in library", android.widget.Toast.LENGTH_SHORT).show() }; return@launch
                    }; dao.insertAll(listOf(gbEnt)); dao.touchAll(listOf(gbEnt.uri), now + 60000L); scrollTopTick++
                    }
                }, prefs.bigUi);
                val btnH = (30f * uiSc).dp
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StitchedPill("+Folders", false, { selectedUris = emptySet(); folderPicker.launch(null) }, Modifier.height(btnH))
                    StitchedPill(if (scanning) "Scanning..." else "Scan Folders", false, {
                        selectedUris = emptySet(); if (!scanning) scope.launch {
                        scanning = true;
                        val res = withContext(Dispatchers.IO) {
                            val ex = dao.getAllUris().toSet();
                            val saf = if (folders.isNotEmpty()) SafScanner.scanFolders(ctx, folders.map { it.treeUri }, ex) else emptyList();
                            val ub = buildList {
                                runCatching {
                                    val q = ctx.contentResolver.query(android.provider.MediaStore.Files.getContentUri("external"), arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME, android.provider.MediaStore.MediaColumns.RELATIVE_PATH), "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("%OBooks%"), null); q?.use { c ->
                                    while (c.moveToNext()) {
                                        val nm = c.getString(1) ?: continue;
                                        val ext = nm.substringAfterLast('.', "").uppercase(); if (ext in setOf("PDF", "EPUB", "CBZ", "FB2", "DOCX", "TXT", "MD", "HTML", "HTM", "MOBI", "AZW3", "RTF", "ODT", "CB7", "DJVU")) {
                                            val uStr = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Files.getContentUri("external"), c.getLong(0)).toString(); add(DiscoveredBook(uStr, nm, ext, "OBooks", uStr in ex))
                                        }
                                    }
                                }
                                }
                            }; (ub + saf).distinctBy { it.name.lowercase() }
                        }; scanning = false; scanStatus = "Scan complete: found ${res.size} compatible files"; if (res.isNotEmpty()) discovered = res
                    }
                    }, Modifier.height(btnH))
                    StitchedPill("Add File", false, { selectedUris = emptySet(); filePicker.launch(arrayOf("*/*")) }, Modifier.height(btnH))
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(btnH, btnH).stitchedBox(LeatherColors.LeatherDark, (10f * uiSc).dp).clickable { selectedUris = emptySet(); gearOpen = true }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Settings, "Settings", tint = LeatherColors.GoldTan, modifier = Modifier.size((16f * uiSc).dp)) }
                }
                Spacer(Modifier.height(6.dp)); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { StitchedPill("OBooks", true, {}); folders.forEach { f -> StitchedPill(f.displayName + " [X]", false, { selectedUris = emptySet(); deleteFolder = f }) } }
                scanStatus?.let { Spacer(Modifier.height(6.dp)); Text(it, color = LeatherColors.OnLibBg, fontSize = (12f * uiSc).sp, fontWeight = FontWeight.SemiBold) }; Spacer(Modifier.height(8.dp))
                val reflowExts = remember { setOf("EPUB", "FB2", "DOCX", "ODT", "TXT", "MD", "HTML", "HTM", "MOBI", "AZW3", "RTF") };
                val probedUris = remember { mutableSetOf<String>() }; fun isUnread(b: BookEntity): Boolean {
                return b.format.uppercase() in reflowExts && b.currentPage <= 1 && b.totalPages <= 1
            };
                val cols = if (isGrid) gridCols else 1; LazyVerticalGrid(state = gridState, columns = GridCells.Fixed(cols), modifier = Modifier.weight(1f).pointerInput(isGrid) {
                detectTransformGestures { _, _, zoom, _ ->
                    if (zoom > 1.15f) {
                        selectedUris = emptySet(); if (isGrid) gridCols = (gridCols - 1).coerceIn(1, 4) else listScale = if (listScale < 1.5f) 1.5f else 2f
                    } else if (zoom < 0.85f) {
                        selectedUris = emptySet(); if (isGrid) gridCols = (gridCols + 1).coerceIn(1, 4) else listScale = if (listScale > 1.5f) 1.5f else 1f
                    }
                }
            }, verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(visBooks, key = { _, it -> it.uri }, contentType = { _, _ -> isGrid }) { idx, b ->
                    val sc = if (isGrid) 1f else listScale;
                    var covBmp by remember(b.uri) { mutableStateOf<Bitmap?>(CoverCache.memCache.get(b.uri)) }; LaunchedEffect(b.uri) {
                    val cached = withContext(Dispatchers.IO) { runCatching { CoverCache.loadBitmap(ctx, b.uri) }.getOrNull() }; if (cached != null) covBmp = cached; if (cached == null || (b.totalPages <= 1 && b.format.uppercase() !in reflowExts && probedUris.add(b.uri))) withContext(Dispatchers.IO) {
                    kotlinx.coroutines.delay((80L + (idx % 12) * 30L));
                    val res = runCatching { CoverCache.probe(ctx, b) }.getOrNull(); if (res != null) {
                    val (bmp, cnt) = res; if (bmp != null) covBmp = bmp; if (cnt > 1 && cnt != b.totalPages && b.format.uppercase() !in reflowExts) dao.updateProgress(b.uri, b.currentPage, cnt, b.lastOpened)
                }
                }
                };
                    val bmp = covBmp
                    if (isGrid) {
                        val dense = gridCols >= 3;
                        val isSel = b.uri in selectedUris; fun toggleSel() {
                            selectedUris = if (isSel) selectedUris - b.uri else selectedUris + b.uri
                        }; Column(Modifier.fillMaxWidth().stitchedBox(if (isSel) LeatherColors.LeatherActive else LeatherColors.LeatherDark, 10.dp).combinedClickable(onClick = { if (selMode) toggleSel() else launchBook(b) }, onLongClick = { toggleSel() }).padding(if (dense) 5.dp else 8.dp)) {
                            Box(Modifier.fillMaxWidth().height((if (dense) 78f else 110f * uiSc).dp).stitchedBox(LeatherColors.LeatherMid, 6.dp), contentAlignment = Alignment.Center) { if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text(b.format, color = LeatherColors.GoldTan, fontWeight = FontWeight.Bold); if (selMode) Box(Modifier.align(Alignment.TopStart).padding(4.dp).size((22f * uiSc).dp).stitchedBox(if (isSel) LeatherColors.GoldTan else LeatherColors.LeatherDark, 5.dp), contentAlignment = Alignment.Center) { if (isSel) Text("\u2713", color = Color.Black, fontSize = (13f * uiSc).sp, fontWeight = FontWeight.Bold) } }; Spacer(Modifier.height(4.dp)); Text(b.title, color = Color.White, fontSize = (if (dense) 11f else 12f * uiSc).sp, lineHeight = (if (dense) 14f else 16f * uiSc).sp, fontWeight = FontWeight.Bold, minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Spacer(Modifier.height(3.dp)); if (dense) {
                            Text(if (isUnread(b)) "Unread" else "${b.currentPage}/${b.totalPages}", color = LeatherColors.GoldTan, fontSize = (10f * uiSc).sp, maxLines = 1, softWrap = false); Spacer(Modifier.height(3.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) { Box(Modifier.weight(1f).height((24f * uiSc).dp).stitchedBox(LeatherColors.LeatherMid, 7.dp).clickable { infoBook = b }, contentAlignment = Alignment.Center) { Text("i", color = Color.White, fontSize = (11f * uiSc).sp, fontWeight = FontWeight.Bold) }; Box(Modifier.weight(1f).height((24f * uiSc).dp).stitchedBox(LeatherColors.LeatherMid, 7.dp).clickable { deleteBook = b }, contentAlignment = Alignment.Center) { Text("X", color = Color.White, fontSize = (11f * uiSc).sp, fontWeight = FontWeight.Bold) } }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(if (isUnread(b)) "Unread" else "${b.currentPage}/${b.totalPages}", color = LeatherColors.GoldTan, fontSize = (10f * uiSc).sp, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f)); StitchedPill("i", false, { infoBook = b }); Spacer(Modifier.width(4.dp)); StitchedPill("X", false, { deleteBook = b }) }
                        }
                        }
                    } else {
                        val isSel = b.uri in selectedUris; fun toggleSel() {
                            selectedUris = if (isSel) selectedUris - b.uri else selectedUris + b.uri
                        }; Row(Modifier.fillMaxWidth().stitchedBox(if (isSel) LeatherColors.LeatherActive else LeatherColors.LeatherDark, 12.dp).combinedClickable(onClick = { if (selMode) toggleSel() else launchBook(b) }, onLongClick = { toggleSel() }).padding((10f * sc).dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size((46f * sc * uiSc).dp, (62f * sc * uiSc).dp).stitchedBox(LeatherColors.LeatherMid, 6.dp), contentAlignment = Alignment.Center) { if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text(b.format, color = LeatherColors.GoldTan, fontSize = (11f * sc * uiSc).sp, fontWeight = FontWeight.Bold); if (selMode) Box(Modifier.align(Alignment.TopStart).padding(2.dp).size((20f * uiSc).dp).stitchedBox(if (isSel) LeatherColors.GoldTan else LeatherColors.LeatherDark, 4.dp), contentAlignment = Alignment.Center) { if (isSel) Text("\u2713", color = Color.Black, fontSize = (12f * uiSc).sp, fontWeight = FontWeight.Bold) } }; Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { val lSc = sc * (if (prefs.bigUi) 1.08f else 1f); Text(b.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (14f * lSc).sp, lineHeight = (19f * lSc).sp, minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Text(if (isUnread(b)) "Unread" else "Page ${b.currentPage} / ${b.totalPages}", color = LeatherColors.GoldTan, fontSize = (12f * sc * uiSc).sp) }; Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { StitchedPill("i", false, { infoBook = b }); StitchedPill("X", false, { deleteBook = b }) }
                        }
                    }
                }
            }
            }
        };
        LibraryOverlaysAndDialogs(selMode, selectedUris, { selectedUris = it }, visBooks, bulkDeleteConfirm, { bulkDeleteConfirm = it }, assignOpen, { assignOpen = it }, colNames, gearOpen, { gearOpen = it }, prefs, { prefs = it; com.oleather.app.ui.reader.PrefsStore.save(ctx, it) }, infoBook, { infoBook = it }, deleteBook, { deleteBook = it }, dao, uiSc)
    }
    }

    deleteFolder?.let { wf -> androidx.compose.ui.window.Dialog(onDismissRequest = { deleteFolder = null }) { Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("Remove Watched Folder?", color = Color.White, fontSize = (19f * uiSc).sp, fontWeight = FontWeight.Bold); Text("Stop watching [" + wf.displayName + "]? (Books already in your library remain.)", color = Color.White, fontSize = (15f * uiSc).sp); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { StitchedPill("Cancel", false, { deleteFolder = null }); StitchedPill("Remove", true, { scope.launch { dao.deleteFolder(wf); deleteFolder = null } }) } } } }; deleteColName?.let { cn -> androidx.compose.ui.window.Dialog(onDismissRequest = { deleteColName = null }) { Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("Delete Collection?", color = Color.White, fontSize = (19f * uiSc).sp, fontWeight = FontWeight.Bold); Text("Delete collection [" + cn + "]? (Books remain in All Books.)", color = Color.White, fontSize = (15f * uiSc).sp); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { StitchedPill("Cancel", false, { deleteColName = null }); StitchedPill("Delete", true, { if (activeCol == cn) activeCol = ""; deleteColName = null; scope.launch(Dispatchers.IO) { dao.setCollection(books.filter { it.collectionName == cn }.map { it.uri }, ""); dao.deleteColBg(cn) } }) } } } }; discovered?.let { list ->
        FolderChecklistDialog(list, onDismiss = { discovered = null }, onImport = { picked ->
            scope.launch(Dispatchers.IO) {
                val seenKeys = books.map { it.title.trim().lowercase() + "|" + it.format.uppercase() }.toMutableSet();
                val now = System.currentTimeMillis();
                val items = picked.mapIndexed { i, it ->
                    val resolved = SafScanner.fromSingleUri(ctx, android.net.Uri.parse(it.uri))?.title
                            ?: it.name.substringBeforeLast("."); BookEntity(it.uri, resolved, it.format, it.relativePath, lastOpened = now + i)
                }.filter { seenKeys.add(it.title.trim().lowercase() + "|" + it.format.uppercase()) }; if (items.size < picked.size) withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, "Skipped duplicate filename(s)", android.widget.Toast.LENGTH_SHORT).show() }; if (items.isNotEmpty()) {
                dao.insertAll(items); dao.touchAll(items.map { it.uri }, now); scrollTopTick++
            }; discovered = null
            }
        })
    }
}