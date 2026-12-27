package com.oleather.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.oleather.app.data.BookEntity
import com.oleather.app.data.DiscoveredBook
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
internal fun LibraryCatalogSearchTab(
    books: List<BookEntity>,
    fmtFilter: String,
    qLow: String,
    sc: Float,
    onOpenBook: (BookEntity) -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val zipLabels =
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    androidx.compose.runtime.LaunchedEffect(books) {
        val zips = books.filter { it.format.equals("ZIP", true) && it.uri !in zipLabels }
        if (zips.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            zips.forEach { b ->
                zipLabels[b.uri] =
                    if (com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(
                            ctx, b.uri.toUri()
                        )
                    ) "Multi-Zip" else "ZIP"
            }
        }
    }
    val matches = books.filter {
        val effFmt = zipLabels[it.uri] ?: it.format
        (fmtFilter == "ALL" || effFmt.equals(
            fmtFilter, true
        ) || (fmtFilter == "ZIP" && it.format.equals(
            "ZIP", true
        ))) && (qLow.isEmpty() || it.title.lowercase().contains(qLow) || it.folderName.lowercase()
            .contains(qLow))
    }
    LazyColumn(Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (matches.isEmpty()) item {
            Text(
                "No matching books in library.",
                color = LeatherColors.GoldTan,
                fontSize = (12f * sc).sp,
                modifier = Modifier.padding(6.dp)
            )
        }
        items(matches, key = { it.uri }) { b ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                    .clickable { onOpenBook(b) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(
                    b.title,
                    color = Color.White,
                    fontSize = (13f * sc).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    zipLabels[b.uri] ?: b.format,
                    color = LeatherColors.GoldTan,
                    fontSize = (11f * sc).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
internal fun LocalFilesSearchTab(
    books: List<BookEntity>,
    localUnadded: List<DiscoveredBook>,
    fmtFilter: String,
    qLow: String,
    sc: Float,
    onBrowseFiles: () -> Unit,
    onAddLocal: (DiscoveredBook) -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val zipLabels =
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    androidx.compose.runtime.LaunchedEffect(localUnadded) {
        val zips = localUnadded.filter { it.format.equals("ZIP", true) && it.uri !in zipLabels }
        if (zips.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            zips.forEach { d ->
                zipLabels[d.uri] =
                    if (com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(
                            ctx, d.uri.toUri()
                        )
                    ) "Multi-Zip" else "ZIP"
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill("Browse Device Files...", false, onBrowseFiles, Modifier.fillMaxWidth())
        val matches = localUnadded.filter { d ->
            val effFmt = zipLabels[d.uri] ?: d.format
            (fmtFilter == "ALL" || effFmt.equals(
                fmtFilter, true
            ) || (fmtFilter == "ZIP" && d.format.equals(
                "ZIP", true
            ))) && (qLow.isEmpty() || d.name.lowercase()
                .contains(qLow) || d.relativePath.lowercase().contains(qLow)) && books.none {
                it.title.trim().equals(
                    d.name.substringBeforeLast(".").trim(), true
                ) && it.format.equals(d.format, true)
            }
        }
        LazyColumn(
            Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (matches.isEmpty()) item {
                Text(
                    "No unadded files found in watched folders.",
                    color = LeatherColors.GoldTan,
                    fontSize = (12f * sc).sp,
                    modifier = Modifier.padding(6.dp)
                )
            }
            items(matches, key = { it.uri }) { d ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            d.name,
                            color = Color.White,
                            fontSize = (12f * sc).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            d.relativePath,
                            color = LeatherColors.GoldTan,
                            fontSize = (10f * sc).sp,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    StitchedPill("+ Add", false, { onAddLocal(d) }, Modifier)
                }
            }
        }
    }
}
