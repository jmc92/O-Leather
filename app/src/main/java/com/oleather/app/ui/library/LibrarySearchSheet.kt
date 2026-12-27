package com.oleather.app.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.data.BookEntity
import com.oleather.app.data.DiscoveredBook
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LibrarySearchSheet(
    visible: Boolean,
    books: List<BookEntity>,
    localUnadded: List<DiscoveredBook>,
    onScanLocal: () -> Unit,
    onBrowseFiles: () -> Unit,
    onOpenBook: (BookEntity) -> Unit,
    onAddLocal: (DiscoveredBook) -> Unit,
    onAddDownloaded: (BookEntity) -> Unit,
    bigUi: Boolean = false
) {
    val sc = if (bigUi) 1.15f else 1f
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") }
        var scopeTab by remember { mutableIntStateOf(0) }
        var fmtFilter by remember { mutableStateOf("ALL") }
        var pdSource by remember { mutableStateOf("All Sources") }
        var showDonateInfo by remember { mutableStateOf(false) }
        var pdResults by remember { mutableStateOf<List<PublicBook>>(emptyList()) }
        var pdLoading by remember { mutableStateOf(false) }
        var searchJob by remember { mutableStateOf<Job?>(null) }
        DisposableEffect(visible) {
            onDispose {
                searchJob?.cancel()
                pdLoading = false
            }
        }
        LaunchedEffect(scopeTab, query, pdSource) {
            searchJob?.cancel()
            if (scopeTab == 2 && query.trim().length >= 2) {
                searchJob = scope.launch {
                    delay(350)
                    pdLoading = true
                    pdResults = coroutineScope {
                        val g = if (pdSource == "All Sources" || pdSource == "Gutenberg") async {
                            searchGutenberg(query)
                        } else null
                        val ia =
                            if (pdSource == "All Sources" || pdSource == "Internet Archive") async {
                                searchInternetArchive(query)
                            } else null
                        val se =
                            if (pdSource == "All Sources" || pdSource == "Open Library") async {
                                searchOpenLibrary(query)
                            } else null
                        listOfNotNull(g?.await(), ia?.await(), se?.await()).flatten()
                    }
                    pdLoading = false
                }
            } else {
                pdLoading = false
                if (query.trim().length < 2) pdResults = emptyList()
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .stitchedBox(LeatherColors.LeatherDark, 12.dp)
                .padding(10.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    null,
                    tint = LeatherColors.GoldTan,
                    modifier = Modifier.size((16f * sc).dp)
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = (14f * sc).sp),
                    cursorBrush = SolidColor(LeatherColors.GoldTan),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text(
                                when (scopeTab) {
                                    0 -> "Search your library..."
                                    1 -> "Filter local folder files..."
                                    else -> "Search public domain books..."
                                }, color = Color.White.copy(alpha = 0.55f), fontSize = (13f * sc).sp
                            )
                            inner()
                        }
                    })
                if (query.isNotEmpty()) IconButton(
                    onClick = { query = "" }, modifier = Modifier.size((22f * sc).dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        null,
                        tint = LeatherColors.GoldTan,
                        modifier = Modifier.size((14f * sc).dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                StitchedPill("Library", scopeTab == 0, { scopeTab = 0 }, Modifier.weight(0.82f))
                StitchedPill(
                    "Local Files", scopeTab == 1, {
                        scopeTab = 1
                        onScanLocal()
                    }, Modifier.weight(0.98f)
                )
                StitchedPill(
                    "Public Domain", scopeTab == 2, { scopeTab = 2 }, Modifier.weight(1.2f)
                )
            }
            Spacer(Modifier.height(6.dp))
            if (scopeTab != 2) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    listOf(
                        "ALL",
                        "PDF",
                        "EPUB",
                        "CBZ",
                        "CBR",
                        "Multi-Zip",
                        "ZIP",
                        "FB2",
                        "DOCX",
                        "CB7",
                        "DJVU",
                        "DOC",
                        "ODT",
                        "TXT",
                        "MD",
                        "HTML",
                        "HTM",
                        "MHTML",
                        "MOBI",
                        "AZW3",
                        "AZW",
                        "PRC",
                        "RTF",
                        "SQLITE3"
                    ).forEach { f -> StitchedPill(f, fmtFilter == f, { fmtFilter = f }, Modifier) }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            "All Sources", "Gutenberg", "Internet Archive", "Open Library"
                        ).forEach { s ->
                            StitchedPill(
                                s, pdSource == s, { pdSource = s }, Modifier
                            )
                        }
                    }
                    Box(
                        Modifier
                            .size((28f * sc).dp)
                            .stitchedBox(LeatherColors.LeatherMid, 6.dp)
                            .clickable { showDonateInfo = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "i",
                            color = LeatherColors.GoldTan,
                            fontSize = (13f * sc).sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val qLow = query.trim().lowercase()
            when (scopeTab) {
                0 -> LibraryCatalogSearchTab(books, fmtFilter, qLow, sc, onOpenBook)
                1 -> LocalFilesSearchTab(
                    books, localUnadded, fmtFilter, qLow, sc, onBrowseFiles, onAddLocal
                )

                else -> PublicDomainSearchTab(
                    visible, qLow, pdLoading, pdResults, books, sc, onAddDownloaded
                )
            }
        }
        DonateInfoDialog(showDonateInfo, sc) { showDonateInfo = false }
    }
}
