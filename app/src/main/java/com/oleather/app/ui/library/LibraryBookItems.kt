package com.oleather.app.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.oleather.app.data.BookDao
import com.oleather.app.data.BookEntity
import com.oleather.app.engine.CoverCache
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun LibraryBookItem(
    b: BookEntity,
    idx: Int,
    isGrid: Boolean,
    gridCols: Int,
    listScale: Float,
    bigUi: Boolean,
    uiSc: Float,
    selMode: Boolean,
    isSel: Boolean,
    unread: Boolean,
    probedUris: MutableSet<String>,
    reflowExts: Set<String>,
    dao: BookDao,
    onToggleSel: () -> Unit,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit
) {
    val ctx = LocalContext.current
    var covBmp by remember(b.uri) { mutableStateOf<Bitmap?>(CoverCache.memCache.get(b.uri)) }
    var fmtLabel by remember(b.uri, b.format) { mutableStateOf(b.format) }
    LaunchedEffect(b.uri) {
        if (b.format.equals("ZIP", true)) {
            val isMulti = withContext(Dispatchers.IO) {
                runCatching {
                    com.oleather.app.engine.NestedComicZipEngine.isNestedComicZip(
                        ctx, b.uri.toUri()
                    )
                }.getOrDefault(false)
            }
            if (isMulti) fmtLabel = "Multi-Zip"
        }
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                CoverCache.loadBitmap(
                    ctx, b.uri
                )
            }.getOrNull()
        }
        if (cached != null) covBmp = cached
        if (cached == null || (b.totalPages <= 1 && b.format.uppercase() !in reflowExts && probedUris.add(
                b.uri
            ))
        ) {
            withContext(Dispatchers.IO) {
                delay(80L + (idx % 12) * 30L)
                val res = runCatching { CoverCache.probe(ctx, b) }.getOrNull()
                if (res != null) {
                    val (bmp, cnt) = res
                    if (bmp != null) covBmp = bmp
                    if (cnt > 1 && cnt != b.totalPages && b.format.uppercase() !in reflowExts) {
                        dao.updateProgress(b.uri, b.currentPage, cnt, b.lastOpened)
                    }
                }
            }
        }
    }
    if (isGrid) {
        LibraryGridCard(
            b,
            fmtLabel,
            covBmp,
            gridCols >= 3,
            uiSc,
            selMode,
            isSel,
            unread,
            onToggleSel,
            onOpen,
            onInfo,
            onDelete
        )
    } else {
        LibraryListRow(
            b,
            fmtLabel,
            covBmp,
            listScale,
            bigUi,
            uiSc,
            selMode,
            isSel,
            unread,
            onToggleSel,
            onOpen,
            onInfo,
            onDelete
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryGridCard(
    b: BookEntity,
    fmtLabel: String,
    bmp: Bitmap?,
    dense: Boolean,
    uiSc: Float,
    selMode: Boolean,
    isSel: Boolean,
    unread: Boolean,
    onToggleSel: () -> Unit,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .stitchedBox(
                if (isSel) LeatherColors.LeatherActive else LeatherColors.LeatherDark, 10.dp
            )
            .combinedClickable(
                onClick = { if (selMode) onToggleSel() else onOpen() }, onLongClick = onToggleSel
            )
            .padding(if (dense) 5.dp else 8.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height((if (dense) 78f else 110f * uiSc).dp)
                .stitchedBox(LeatherColors.LeatherMid, 6.dp), contentAlignment = Alignment.Center
        ) {
            if (bmp != null) Image(
                bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop
            ) else Text(
                fmtLabel,
                color = LeatherColors.GoldTan,
                fontSize = (if (dense) 11f else 13f * uiSc).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            if (selMode) Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size((22f * uiSc).dp)
                    .stitchedBox(
                        if (isSel) LeatherColors.GoldTan else LeatherColors.LeatherDark, 5.dp
                    ), contentAlignment = Alignment.Center
            ) {
                if (isSel) Text(
                    "\u2713",
                    color = Color.Black,
                    fontSize = (13f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            b.title,
            color = Color.White,
            fontSize = (if (dense) 11f else 12f * uiSc).sp,
            lineHeight = (if (dense) 14f else 16f * uiSc).sp,
            fontWeight = FontWeight.Bold,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        val progTxt = if (unread) "Unread" else "${b.currentPage}/${b.totalPages}"
        if (dense) {
            Text(
                progTxt,
                color = LeatherColors.GoldTan,
                fontSize = (10f * uiSc).sp,
                maxLines = 1,
                softWrap = false
            )
            Spacer(Modifier.height(3.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height((24f * uiSc).dp)
                        .stitchedBox(LeatherColors.LeatherMid, 7.dp)
                        .clickable(onClick = onInfo), contentAlignment = Alignment.Center
                ) {
                    Text(
                        "i",
                        color = Color.White,
                        fontSize = (11f * uiSc).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height((24f * uiSc).dp)
                        .stitchedBox(LeatherColors.LeatherMid, 7.dp)
                        .clickable(onClick = onDelete), contentAlignment = Alignment.Center
                ) {
                    Text(
                        "X",
                        color = Color.White,
                        fontSize = (11f * uiSc).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    progTxt,
                    color = LeatherColors.GoldTan,
                    fontSize = (10f * uiSc).sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f)
                )
                StitchedPill("i", false, onInfo)
                Spacer(Modifier.width(4.dp))
                StitchedPill("X", false, onDelete)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryListRow(
    b: BookEntity,
    fmtLabel: String,
    bmp: Bitmap?,
    sc: Float,
    bigUi: Boolean,
    uiSc: Float,
    selMode: Boolean,
    isSel: Boolean,
    unread: Boolean,
    onToggleSel: () -> Unit,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .stitchedBox(
                if (isSel) LeatherColors.LeatherActive else LeatherColors.LeatherDark, 12.dp
            )
            .combinedClickable(
                onClick = { if (selMode) onToggleSel() else onOpen() }, onLongClick = onToggleSel
            )
            .padding((10f * sc).dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size((46f * sc * uiSc).dp, (62f * sc * uiSc).dp)
                .stitchedBox(LeatherColors.LeatherMid, 6.dp), contentAlignment = Alignment.Center
        ) {
            if (bmp != null) Image(
                bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop
            ) else Text(
                fmtLabel,
                color = LeatherColors.GoldTan,
                fontSize = (9.5f * sc * uiSc).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            if (selMode) Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(2.dp)
                    .size((20f * uiSc).dp)
                    .stitchedBox(
                        if (isSel) LeatherColors.GoldTan else LeatherColors.LeatherDark, 4.dp
                    ), contentAlignment = Alignment.Center
            ) {
                if (isSel) Text(
                    "\u2713",
                    color = Color.Black,
                    fontSize = (12f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            val lSc = sc * (if (bigUi) 1.08f else 1f)
            Text(
                b.title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (14f * lSc).sp,
                lineHeight = (19f * lSc).sp,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (unread) "Unread" else "Page ${b.currentPage} / ${b.totalPages}",
                color = LeatherColors.GoldTan,
                fontSize = (12f * sc * uiSc).sp
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StitchedPill("i", false, onInfo)
            StitchedPill("X", false, onDelete)
        }
    }
}
