package com.oleather.app.ui.library

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.oleather.app.data.AppDatabase
import com.oleather.app.data.BookEntity
import com.oleather.app.data.CollectionBgEntity
import com.oleather.app.data.DiscoveredBook
import com.oleather.app.data.SafScanner
import com.oleather.app.data.WatchedFolderEntity
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.LocalUiScale
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(db: AppDatabase, onOpenBook: (BookEntity) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = db.bookDao()
    val books by dao.observeAll().collectAsState(emptyList())
    val folders by dao.observeFolders().collectAsState(emptyList())
    val colBgs by dao.observeColBgs().collectAsState(emptyList())
    var colOpen by remember { mutableStateOf(false) }
    var activeCol by remember { mutableStateOf("") }
    var assignOpen by remember { mutableStateOf(false) }
    val colNames = remember(books, colBgs) {
        (books.map { it.collectionName }
            .filter { it.isNotBlank() } + colBgs.map { it.name }).distinct().sorted()
    }

    val colBgUri = colBgs.firstOrNull { it.name == activeCol }?.bgUri.orEmpty()
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null && activeCol.isNotEmpty()) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    u, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch(Dispatchers.IO) {
                dao.upsertColBg(
                    CollectionBgEntity(
                        activeCol, u.toString()
                    )
                )
            }
        }
    }
    var discovered by remember { mutableStateOf<List<DiscoveredBook>?>(null) }
    var scanStatus by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    val libSp = remember {
        ctx.getSharedPreferences(
            "oleather_prefs", android.content.Context.MODE_PRIVATE
        )
    }
    var isGrid by remember { mutableStateOf(libSp.getBoolean("lib_grid", true)) }
    var listScale by remember {
        mutableFloatStateOf(((libSp.all["lib_scale"] as? Number)?.toFloat() ?: 1f).coerceIn(1f, 2f))
    }
    var gridCols by remember { mutableIntStateOf(libSp.getInt("lib_cols", 2).coerceIn(1, 4)) }
    LaunchedEffect(isGrid, listScale, gridCols) {
        libSp.edit {
            putBoolean("lib_grid", isGrid)
            putFloat("lib_scale", listScale)
            putInt("lib_cols", gridCols)
        }
    }
    val gridState = rememberLazyGridState()
    var scrollTopTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(
        scrollTopTick, books.firstOrNull()?.uri
    ) { if (scrollTopTick > 0) gridState.scrollToItem(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var gearOpen by remember { mutableStateOf(false) }
    var prefs by remember { mutableStateOf(com.oleather.app.ui.reader.PrefsStore.load(ctx)) }
    val lifeOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifeOwner, ctx) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !gearOpen) prefs =
                com.oleather.app.ui.reader.PrefsStore.load(ctx)
        }
        lifeOwner.lifecycle.addObserver(obs)
        onDispose { lifeOwner.lifecycle.removeObserver(obs) }
    }
    val visBooks = remember(
        books, activeCol, prefs.hideCollected
    ) { if (activeCol.isNotEmpty()) books.filter { it.collectionName == activeCol } else if (prefs.hideCollected) books.filter { it.collectionName.isBlank() } else books }
    val uiSc = if (prefs.bigUi) 1.15f else 1f
    var localPool by remember { mutableStateOf<List<DiscoveredBook>>(emptyList()) }
    var infoBook by remember { mutableStateOf<BookEntity?>(null) }
    fun launchBook(bk: BookEntity) {
        scope.launch(Dispatchers.IO) { dao.touchAll(listOf(bk.uri), System.currentTimeMillis()) }
        onOpenBook(bk)
    }

    var deleteBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteFolder by remember { mutableStateOf<WatchedFolderEntity?>(null) }
    var deleteColName by remember { mutableStateOf<String?>(null) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var bulkDeleteConfirm by remember { mutableStateOf(false) }
    val selMode = selectedUris.isNotEmpty()
    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val name = DocumentFile.fromTreeUri(ctx, uri)?.name ?: "Master Folder"
                scope.launch {
                    dao.upsertFolder(WatchedFolderEntity(uri.toString(), name))
                    scanStatus = "Added folder: " + name
                }
            }
        }


    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) scope.launch(Dispatchers.IO) {
                uris.forEach {
                    runCatching {
                        ctx.contentResolver.takePersistableUriPermission(
                            it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
                val seenKeys = books.map {
                    it.title.trim()
                        .lowercase() + "|" + it.format.uppercase() + "|" + it.folderName.trim()
                        .lowercase()
                }.toMutableSet()
                val parsed = uris.mapNotNull { SafScanner.fromSingleUri(ctx, it) }
                val added = parsed.filter {
                    seenKeys.add(
                        it.title.trim()
                            .lowercase() + "|" + it.format.uppercase() + "|" + it.folderName.trim()
                            .lowercase()
                    )
                }
                if (parsed.size < uris.size) withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        ctx, "Unsupported file format", android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else if (added.size < parsed.size) withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        ctx, "Skipped duplicate filename(s)", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                if (added.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    dao.insertAll(added)
                    dao.touchAll(added.map { it.uri }, now)
                    scrollTopTick++
                }
            }
        }
    Box(
        Modifier
            .fillMaxSize()
            .background(LeatherColors.LibBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        if (colBgUri.isNotEmpty()) {
            coil.compose.AsyncImage(
                model = colBgUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
            )
        }
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            ) {
                CompositionLocalProvider(LocalUiScale provides uiSc) {
                    LibraryTopBar(
                        activeCol, isGrid, {
                        selectedUris = emptySet()
                        isGrid = !isGrid
                    }, {
                        selectedUris = emptySet()
                        if (isGrid) gridCols =
                            if (gridCols >= 4) 1 else gridCols + 1 else listScale =
                            when (listScale) {
                                1f -> 1.5f
                                1.5f -> 2f
                                else -> 1f
                            }
                    }, colOpen, {
                        selectedUris = emptySet()
                        colOpen = !colOpen
                        if (colOpen) searchOpen = false
                    }, searchOpen, {
                        selectedUris = emptySet()
                        searchOpen = !searchOpen
                        if (searchOpen) colOpen = false
                    }, uiSc
                    )
                    Spacer(Modifier.height(8.dp))
                    CollectionsPopover(
                        colOpen,
                        colNames,
                        activeCol,
                        colBgUri.isNotEmpty(),
                        prefs.hideCollected,
                        uiSc,
                        { hv ->
                            val nxt = prefs.copy(hideCollected = hv)
                            prefs = nxt
                            com.oleather.app.ui.reader.PrefsStore.save(ctx, nxt)
                        },
                        { activeCol = it },
                        { nm ->
                            activeCol = nm
                            scope.launch(Dispatchers.IO) {
                                dao.upsertColBg(
                                    CollectionBgEntity(
                                        nm, ""
                                    )
                                )
                            }
                        },
                        { newCol ->
                            val old = activeCol
                            activeCol = newCol
                            scope.launch(Dispatchers.IO) {
                                dao.renameBooksCollection(old, newCol)
                                dao.renameColBg(old, newCol)
                            }
                        },
                        { bgPicker.launch(arrayOf("image/*")) },
                        {
                            scope.launch(Dispatchers.IO) {
                                dao.upsertColBg(
                                    CollectionBgEntity(
                                        activeCol, ""
                                    )
                                )
                            }
                        },
                        { deleteColName = activeCol },
                        { colOpen = false })
                    LibrarySearchSheet(searchOpen, books, localPool, {
                        if (folders.isNotEmpty() && localPool.isEmpty()) scope.launch {
                            val existing = withContext(Dispatchers.IO) { dao.getAllUris().toSet() }
                            localPool = withContext(Dispatchers.IO) {
                                SafScanner.scanFolders(
                                    ctx, folders.map { it.treeUri }, existing
                                ).filter { it.uri !in existing }
                            }
                        }
                    }, {
                        selectedUris = emptySet()
                        filePicker.launch(arrayOf("*/*"))
                    }, {
                        searchOpen = false
                        launchBook(it)
                    }, { d ->
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            val ent = SafScanner.fromSingleUri(ctx, d.uri.toUri())
                                ?.copy(folderName = d.relativePath, lastOpened = now) ?: BookEntity(
                                d.uri,
                                d.name.substringBeforeLast("."),
                                d.format,
                                d.relativePath,
                                lastOpened = now
                            )
                            if (books.any {
                                    it.title.trim()
                                        .equals(
                                            ent.title.trim(),
                                            true
                                        ) && it.format.equals(
                                        ent.format,
                                        true
                                    ) && it.folderName.equals(ent.folderName, true)
                                }) {
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                        ctx, "Already in library", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                                return@launch
                            }
                            dao.insertAll(listOf(ent))
                            dao.touchAll(listOf(ent.uri), now)
                            localPool = localPool.filterNot { it.uri == d.uri }
                            scrollTopTick++
                        }
                    }, { gbEnt ->
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            if (books.any {
                                    it.title.trim().equals(
                                        gbEnt.title.trim(), true
                                    ) && it.format.equals(gbEnt.format, true)
                                }) {
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                        ctx, "Already in library", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                                return@launch
                            }
                            dao.insertAll(listOf(gbEnt))
                            dao.touchAll(listOf(gbEnt.uri), now + 60000L)
                            scrollTopTick++
                        }
                    }, prefs.bigUi)
                    LibraryActionBar(scanning, folders, uiSc, {
                        selectedUris = emptySet()
                        folderPicker.launch(null)
                    }, {
                        selectedUris = emptySet()
                        if (!scanning) scope.launch {
                            scanning = true
                            val res = withContext(Dispatchers.IO) {
                                val ex = dao.getAllUris().toSet()
                                val saf = if (folders.isNotEmpty()) SafScanner.scanFolders(
                                    ctx, folders.map { it.treeUri }, ex
                                ) else emptyList()
                                val ub = scanOBooksMediaStore(
                                    ctx, ex
                                )
                                (ub + saf).distinctBy { it.uri }
                            }
                            scanning = false
                            scanStatus = "Scan complete: found " + res.size + " compatible files"
                            if (res.isNotEmpty()) discovered = res
                        }
                    }, {
                        selectedUris = emptySet()
                        filePicker.launch(arrayOf("*/*"))
                    }, {
                        selectedUris = emptySet()
                        gearOpen = true
                    }, {
                        selectedUris = emptySet()
                        deleteFolder = it
                    })
                    scanStatus?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            it,
                            color = LeatherColors.OnLibBg,
                            fontSize = (12f * uiSc).sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val reflowExts = remember {
                        setOf(
                            "EPUB",
                            "FB2",
                            "DOCX",
                            "ODT",
                            "TXT",
                            "MD",
                            "HTML",
                            "HTM",
                            "MOBI",
                            "AZW3",
                            "AZW",
                            "PRC",
                            "DOC",
                            "SQLITE3",
                            "MHTML",
                            "RTF"
                        )
                    }
                    val probedUris = remember { mutableSetOf<String>() }
                    fun isUnread(b: BookEntity): Boolean {
                        return b.format.uppercase() in reflowExts && b.currentPage <= 1 && b.totalPages <= 1
                    }

                    val cols = if (isGrid) gridCols else 1
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(cols),
                        modifier = Modifier
                            .weight(1f)
                            .pointerInput(isGrid) {
                                detectTransformGestures { _, _, zoom, _ ->
                                    if (zoom > 1.15f) {
                                        selectedUris = emptySet()
                                        if (isGrid) gridCols =
                                            (gridCols - 1).coerceIn(1, 4) else listScale =
                                            if (listScale < 1.5f) 1.5f else 2f
                                    } else if (zoom < 0.85f) {
                                        selectedUris = emptySet()
                                        if (isGrid) gridCols =
                                            (gridCols + 1).coerceIn(1, 4) else listScale =
                                            if (listScale > 1.5f) 1.5f else 1f
                                    }
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            visBooks,
                            key = { _, it -> it.uri },
                            contentType = { _, _ -> isGrid }) { idx, b ->
                            val isSel = b.uri in selectedUris
                            LibraryBookItem(
                                b,
                                idx,
                                isGrid,
                                gridCols,
                                listScale,
                                prefs.bigUi,
                                uiSc,
                                selMode,
                                isSel,
                                isUnread(b),
                                probedUris,
                                reflowExts,
                                dao,
                                {
                                    selectedUris =
                                        if (isSel) selectedUris - b.uri else selectedUris + b.uri
                                },
                                { launchBook(b) },
                                { infoBook = b },
                                { deleteBook = b })
                        }
                    }
                }
            }
            LibraryOverlaysAndDialogs(
                selMode,
                selectedUris,
                { selectedUris = it },
                visBooks,
                bulkDeleteConfirm,
                { bulkDeleteConfirm = it },
                assignOpen,
                { assignOpen = it },
                colNames,
                gearOpen,
                { gearOpen = it },
                prefs,
                {
                    prefs = it
                    com.oleather.app.ui.reader.PrefsStore.save(ctx, it)
                },
                infoBook,
                { infoBook = it },
                deleteBook,
                { deleteBook = it },
                dao,
                uiSc
            )
        }
    }

    deleteFolder?.let { wf ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { deleteFolder = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Remove Watched Folder?",
                    color = Color.White,
                    fontSize = (19f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Stop watching [" + wf.displayName + "]? (Books already in your library remain.)",
                    color = Color.White,
                    fontSize = (15f * uiSc).sp
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { deleteFolder = null })
                    StitchedPill("Remove", true, {
                        scope.launch {
                            dao.deleteFolder(wf)
                            deleteFolder = null
                        }
                    })
                }
            }
        }
    }
    deleteColName?.let { cn ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { deleteColName = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Delete Collection?",
                    color = Color.White,
                    fontSize = (19f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Delete collection [" + cn + "]? (Books remain in All Books.)",
                    color = Color.White,
                    fontSize = (15f * uiSc).sp
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { deleteColName = null })
                    StitchedPill("Delete", true, {
                        if (activeCol == cn) activeCol = ""
                        deleteColName = null
                        scope.launch(Dispatchers.IO) {
                            dao.setCollection(books.filter { it.collectionName == cn }
                                .map { it.uri }, "")
                            dao.deleteColBg(cn)
                        }
                    })
                }
            }
        }
    }
    discovered?.let { list ->
        FolderChecklistDialog(list, onDismiss = { discovered = null }, onImport = { picked ->
            scope.launch(Dispatchers.IO) {
                val seenKeys = books.map {
                    it.title.trim()
                        .lowercase() + "|" + it.format.uppercase() + "|" + it.folderName.trim()
                        .lowercase()
                }.toMutableSet()
                val now = System.currentTimeMillis()
                val items = picked.mapIndexed { i, it ->
                    val resolved = SafScanner.fromSingleUri(ctx, it.uri.toUri())?.title
                        ?: it.name.substringBeforeLast(".")
                    BookEntity(it.uri, resolved, it.format, it.relativePath, lastOpened = now + i)
                }
                    .filter {
                        seenKeys.add(
                            it.title.trim()
                                .lowercase() + "|" + it.format.uppercase() + "|" + it.folderName.trim()
                                .lowercase()
                        )
                    }
                if (items.size < picked.size) withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        ctx, "Skipped duplicate filename(s)", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                if (items.isNotEmpty()) {
                    dao.insertAll(items)
                    dao.touchAll(items.map { it.uri }, now)
                    scrollTopTick++
                }
                discovered = null
            }
        })
    }
}

private fun scanOBooksMediaStore(
    ctx: android.content.Context, existing: Set<String>
): List<DiscoveredBook> = buildList {
    val exts = setOf(
        "PDF",
        "EPUB",
        "CBZ",
        "CBR",
        "FB2",
        "DOCX",
        "TXT",
        "MD",
        "HTML",
        "HTM",
        "MOBI",
        "AZW3",
        "RTF",
        "ODT",
        "CB7",
        "DJVU",
        "EPUB3",
        "AZW",
        "PRC",
        "DOC",
        "SQLITE3",
        "SQLITE",
        "DB",
        "MHTML",
        "MHT",
        "IMAGES",
        "ZIP"
    )
    runCatching {
        val uri = android.provider.MediaStore.Files.getContentUri("external")
        ctx.contentResolver.query(
            uri,
            arrayOf(
                android.provider.MediaStore.MediaColumns._ID,
                android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH
            ),
            "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("%OBooks%"),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val nm = c.getString(1) ?: continue
                val rawExt = nm.substringAfterLast(".", "").uppercase()
                if (rawExt in exts) {
                    val ext = when (rawExt) {
                        "EPUB3" -> "EPUB"
                        "MHT" -> "MHTML"
                        "SQLITE", "DB" -> "SQLITE3"
                        "IMAGES" -> if (nm.contains("kindle", true) || nm.contains(
                                "kf8", true
                            )
                        ) "MOBI" else "EPUB"

                        else -> rawExt
                    }
                    val uStr =
                        android.content.ContentUris.withAppendedId(uri, c.getLong(0)).toString()
                    add(DiscoveredBook(uStr, nm, ext, "OBooks", uStr in existing))
                }
            }
        }
    }
}
