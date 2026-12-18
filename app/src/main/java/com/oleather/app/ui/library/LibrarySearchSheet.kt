package com.oleather.app.ui.library

import android.content.Context
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.oleather.app.data.*
import com.oleather.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.net.*

@Composable
fun LibrarySearchSheet(visible: Boolean, books: List<BookEntity>, localUnadded: List<DiscoveredBook>, onScanLocal: () -> Unit, onBrowseFiles: () -> Unit, onOpenBook: (BookEntity) -> Unit, onAddLocal: (DiscoveredBook) -> Unit, onAddDownloaded: (BookEntity) -> Unit, bigUi: Boolean = false) {
    val sc = if (bigUi) 1.15f else 1f;
    AnimatedVisibility(visible = visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val ctx = LocalContext.current;
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") };
        var scopeTab by remember { mutableIntStateOf(0) };
        var fmtFilter by remember { mutableStateOf("ALL") };
        var pdSource by remember { mutableStateOf("All Sources") }
        var showDonateInfo by remember { mutableStateOf(false) };
        var pdResults by remember { mutableStateOf<List<PublicBook>>(emptyList()) };
        var pdLoading by remember { mutableStateOf(false) };
        var dlKey by remember { mutableStateOf<String?>(null) };
        var dlPct by remember { mutableStateOf<Int?>(null) };
        var dlJob by remember { mutableStateOf<Job?>(null) };
        var cancelConfirmBook by remember { mutableStateOf<PublicBook?>(null) }
        var searchJob by remember { mutableStateOf<Job?>(null) }; DisposableEffect(visible) { onDispose { searchJob?.cancel(); dlJob?.cancel(); dlJob = null; dlKey = null; dlPct = null; cancelConfirmBook = null; pdLoading = false } }; LaunchedEffect(scopeTab, query, pdSource) {
        searchJob?.cancel(); if (scopeTab == 2 && query.trim().length >= 2) {
        searchJob = scope.launch {
            delay(350); pdLoading = true; pdResults = coroutineScope {
            val g = if (pdSource == "All Sources" || pdSource == "Gutenberg") async { searchGutenberg(query) } else null;
            val ia = if (pdSource == "All Sources" || pdSource == "Internet Archive") async { searchInternetArchive(query) } else null;
            val se = if (pdSource == "All Sources" || pdSource == "Open Library") async { searchOpenLibrary(query) } else null; listOfNotNull(g?.await(), ia?.await(), se?.await()).flatten()
        }; pdLoading = false
        }
    } else {
        pdLoading = false; if (query.trim().length < 2) pdResults = emptyList()
    }
    }
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).stitchedBox(LeatherColors.LeatherDark, 12.dp).padding(10.dp)) {
            Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = LeatherColors.GoldTan, modifier = Modifier.size((16f * sc).dp)); Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(value = query, onValueChange = { query = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (14f * sc).sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan), modifier = Modifier.weight(1f), decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(when (scopeTab) {
                            0 -> "Search your library..."; 1 -> "Filter local folder files..."; else -> "Search public domain books..."
                        }, color = Color.White.copy(alpha = 0.55f), fontSize = (13f * sc).sp); inner()
                    }
                })
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }, modifier = Modifier.size((22f * sc).dp)) { Icon(Icons.Default.Close, null, tint = LeatherColors.GoldTan, modifier = Modifier.size((14f * sc).dp)) }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { StitchedPill("Library", scopeTab == 0, { scopeTab = 0 }, Modifier.weight(0.82f)); StitchedPill("Local Files", scopeTab == 1, { scopeTab = 1; onScanLocal() }, Modifier.weight(0.98f)); StitchedPill("Public Domain", scopeTab == 2, { scopeTab = 2 }, Modifier.weight(1.2f)) }
            Spacer(Modifier.height(6.dp))
            if (scopeTab != 2) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf("ALL", "PDF", "EPUB", "CBZ", "FB2", "DOCX", "TXT", "MD").forEach { f -> StitchedPill(f, fmtFilter == f, { fmtFilter = f }, Modifier) } }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { listOf("All Sources", "Gutenberg", "Internet Archive", "Open Library").forEach { s -> StitchedPill(s, pdSource == s, { pdSource = s }, Modifier) } }; Box(Modifier.size((28f * sc).dp).stitchedBox(LeatherColors.LeatherMid, 6.dp).clickable { showDonateInfo = true }, contentAlignment = Alignment.Center) { Text("i", color = LeatherColors.GoldTan, fontSize = (13f * sc).sp, fontWeight = FontWeight.Bold) } }
            }
            Spacer(Modifier.height(8.dp))
            val qLow = query.trim().lowercase()
            when (scopeTab) {
                0 -> {
                    val matches = books.filter { (fmtFilter == "ALL" || it.format.equals(fmtFilter, true)) && (qLow.isEmpty() || it.title.lowercase().contains(qLow) || it.folderName.lowercase().contains(qLow)) }; LazyColumn(Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { if (matches.isEmpty()) item { Text("No matching books in library.", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp, modifier = Modifier.padding(6.dp)) }; items(matches, key = { it.uri }) { b -> Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).clickable { onOpenBook(b) }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(b.title, color = Color.White, fontSize = (13f * sc).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(6.dp)); Text(b.format, color = LeatherColors.GoldTan, fontSize = (11f * sc).sp, fontWeight = FontWeight.Bold) } } }
                }
                1 -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StitchedPill("Browse Device Files...", false, onBrowseFiles, Modifier.fillMaxWidth());
                    val matches = localUnadded.filter { d -> (fmtFilter == "ALL" || d.format.equals(fmtFilter, true)) && (qLow.isEmpty() || d.name.lowercase().contains(qLow) || d.relativePath.lowercase().contains(qLow)) && books.none { it.title.trim().equals(d.name.substringBeforeLast(".").trim(), true) && it.format.equals(d.format, true) } }; LazyColumn(Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { if (matches.isEmpty()) item { Text("No unadded files found in watched folders.", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp, modifier = Modifier.padding(6.dp)) }; items(matches, key = { it.uri }) { d -> Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(d.name, color = Color.White, fontSize = (12f * sc).sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(d.relativePath, color = LeatherColors.GoldTan, fontSize = (10f * sc).sp, maxLines = 1) }; Spacer(Modifier.width(6.dp)); StitchedPill("+ Add", false, { onAddLocal(d) }, Modifier) } } }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (pdLoading) Text("Searching public domain catalogs...", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp); LazyColumn(Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!pdLoading && pdResults.isEmpty()) item { Text(if (qLow.length < 2) "Type 2+ letters to search public domain catalogs." else "No public domain matches found.", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp, modifier = Modifier.padding(6.dp)) }; items(pdResults, key = { it.key }) { pb ->
                    Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(pb.title, color = Color.White, fontSize = (12f * sc).sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(pb.author + " \u00B7 " + pb.source, color = LeatherColors.GoldTan, fontSize = (10f * sc).sp, maxLines = 1) }; Spacer(Modifier.width(6.dp)); if (dlKey == pb.key) {
                        val pctTxt = dlPct?.let { if (it >= 0) "$it%" else "..." }
                                ?: "0%"; Text(pctTxt, color = LeatherColors.GoldTan, fontSize = (11f * sc).sp, fontWeight = FontWeight.Bold); Spacer(Modifier.width(5.dp))
                    }; StitchedPill(if (dlKey == pb.key) "Saving..." else "Download", dlKey == pb.key, {
                        if (dlKey == pb.key) {
                            cancelConfirmBook = pb
                        } else if (dlKey == null) {
                            if (books.any { it.title.trim().equals(pb.title.trim(), true) }) {
                                android.widget.Toast.makeText(ctx, "Already in library", android.widget.Toast.LENGTH_SHORT).show(); return@StitchedPill
                            }; dlKey = pb.key; dlPct = 0; dlJob = scope.launch {
                                try {
                                    val res = downloadPublicBook(ctx, pb) { p -> dlPct = p }; if (res != null) {
                                        val dup = books.any { it.title.trim().equals(res.title.trim(), true) && it.format.equals(res.format, true) }; onAddDownloaded(res); if (!dup) android.widget.Toast.makeText(ctx, "Saved to OBooks", android.widget.Toast.LENGTH_SHORT).show()
                                    } else {
                                        android.widget.Toast.makeText(ctx, "Download unavailable for this title", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                } catch (_: CancellationException) {
                                    android.widget.Toast.makeText(ctx, "Download cancelled", android.widget.Toast.LENGTH_SHORT).show()
                                } finally {
                                    dlKey = null; dlPct = null; dlJob = null; cancelConfirmBook = null
                                }
                            }
                        }
                    }, Modifier)
                    }
                }
                }
                }
            }
        }
        DonateInfoDialog(showDonateInfo, sc) { showDonateInfo = false }; cancelConfirmBook?.let { cb -> androidx.compose.ui.window.Dialog(onDismissRequest = { cancelConfirmBook = null }) { Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("Cancel Download?", color = Color.White, fontSize = (18f * sc).sp, fontWeight = FontWeight.Bold); Text("Stop downloading [${cb.title}]?", color = LeatherColors.GoldTan, fontSize = (14f * sc).sp, lineHeight = (19f * sc).sp); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { StitchedPill("Keep Downloading", false, { cancelConfirmBook = null }); StitchedPill("Cancel", true, { dlJob?.cancel(); dlJob = null; dlKey = null; dlPct = null; cancelConfirmBook = null }) } } } }
    }
}