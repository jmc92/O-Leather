package com.oleather.app.ui.library

import android.widget.Toast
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oleather.app.data.BookEntity
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun PublicDomainSearchTab(
    visible: Boolean,
    qLow: String,
    pdLoading: Boolean,
    pdResults: List<PublicBook>,
    books: List<BookEntity>,
    sc: Float,
    onAddDownloaded: (BookEntity) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dlKey by remember { mutableStateOf<String?>(null) }
    var dlPct by remember { mutableStateOf<Int?>(null) }
    var dlJob by remember { mutableStateOf<Job?>(null) }
    var cancelConfirmBook by remember { mutableStateOf<PublicBook?>(null) }
    DisposableEffect(visible) {
        onDispose {
            dlJob?.cancel()
            dlJob = null
            dlKey = null
            dlPct = null
            cancelConfirmBook = null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (pdLoading) Text(
            "Searching public domain catalogs...",
            color = LeatherColors.GoldTan,
            fontSize = (12f * sc).sp
        )
        LazyColumn(
            Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!pdLoading && pdResults.isEmpty()) item {
                Text(
                    if (qLow.length < 2) "Type 2+ letters to search public domain catalogs." else "No public domain matches found.",
                    color = LeatherColors.GoldTan,
                    fontSize = (12f * sc).sp,
                    modifier = Modifier.padding(6.dp)
                )
            }
            items(pdResults, key = { it.key }) { pb ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            pb.title,
                            color = Color.White,
                            fontSize = (12f * sc).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            pb.author + " \u00B7 " + pb.source,
                            color = LeatherColors.GoldTan,
                            fontSize = (10f * sc).sp,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    if (dlKey == pb.key) {
                        Text(dlPct?.let { if (it >= 0) "$it%" else "..." } ?: "0%",
                            color = LeatherColors.GoldTan,
                            fontSize = (11f * sc).sp,
                            fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(5.dp))
                    }
                    StitchedPill(
                        if (dlKey == pb.key) "Saving..." else "Download", dlKey == pb.key, {
                            if (dlKey == pb.key) cancelConfirmBook = pb else if (dlKey == null) {
                                if (books.any { it.title.trim().equals(pb.title.trim(), true) }) {
                                    Toast.makeText(ctx, "Already in library", Toast.LENGTH_SHORT)
                                        .show()
                                    return@StitchedPill
                                }
                                dlKey = pb.key
                                dlPct = 0
                                dlJob = scope.launch {
                                    try {
                                        val res = downloadPublicBook(ctx, pb) { p -> dlPct = p }
                                        if (res != null) {
                                            val dup = books.any {
                                                it.title.trim().equals(
                                                    res.title.trim(), true
                                                ) && it.format.equals(res.format, true)
                                            }
                                            onAddDownloaded(res)
                                            if (!dup) Toast.makeText(
                                                ctx, "Saved to OBooks", Toast.LENGTH_SHORT
                                            ).show()
                                        } else Toast.makeText(
                                            ctx,
                                            "Download unavailable for this title",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } catch (ce: CancellationException) {
                                        Toast.makeText(
                                            ctx, "Download cancelled", Toast.LENGTH_SHORT
                                        ).show()
                                        throw ce
                                    } finally {
                                        dlKey = null
                                        dlPct = null
                                        dlJob = null
                                        cancelConfirmBook = null
                                    }
                                }
                            }
                        }, Modifier
                    )
                }
            }
        }
    }
    cancelConfirmBook?.let { cb ->
        Dialog(onDismissRequest = { cancelConfirmBook = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Cancel Download?",
                    color = Color.White,
                    fontSize = (18f * sc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Stop downloading [${cb.title}]?",
                    color = LeatherColors.GoldTan,
                    fontSize = (14f * sc).sp,
                    lineHeight = (19f * sc).sp
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Keep Downloading", false, { cancelConfirmBook = null })
                    StitchedPill(
                        "Cancel", true, {
                            dlJob?.cancel()
                            dlJob = null
                            dlKey = null
                            dlPct = null
                            cancelConfirmBook = null
                        })
                }
            }
        }
    }
}
