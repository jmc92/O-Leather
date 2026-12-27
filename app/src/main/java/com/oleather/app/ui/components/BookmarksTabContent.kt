package com.oleather.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oleather.app.data.BookmarkEntity
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ColumnScope.BookmarksTabContent(
    currentPage: Int,
    totalPages: Int,
    bookmarks: List<BookmarkEntity>,
    sc: Float,
    onJump: (Int) -> Unit,
    onAdd: (String) -> Unit,
    onUpdate: (BookmarkEntity) -> Unit,
    onDelete: (BookmarkEntity) -> Unit
) {
    var selected by remember { mutableStateOf<BookmarkEntity?>(null) }
    var editTarget by remember { mutableStateOf<BookmarkEntity?>(null) }
    var confirmDel by remember { mutableStateOf<BookmarkEntity?>(null) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    LazyColumn(
        Modifier
            .weight(1f, fill = false)
            .heightIn(min = 80.dp, max = 175.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (bookmarks.isEmpty()) item {
            Text(
                "No bookmarks yet. Tap + Add below.",
                color = LeatherColors.GoldTan,
                fontSize = (12f * sc).sp,
                modifier = Modifier.padding(8.dp)
            )
        }
        items(bookmarks, key = { it.id }) { bm ->
            val isSel = selected?.id == bm.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(
                        if (isSel) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 8.dp
                    )
                    .clickable {
                        selected = bm
                        onJump(bm.page)
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Page ${bm.page}: ${bm.label}",
                    color = Color.White,
                    fontSize = (12f * sc).sp,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { editTarget = bm }, modifier = Modifier.size(26.dp)) {
                    Icon(
                        Icons.Default.Edit,
                        null,
                        tint = LeatherColors.GoldTan,
                        modifier = Modifier.size((15f * sc).dp)
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    val removeTarget = selected ?: bookmarks.firstOrNull { it.page == currentPage }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StitchedPill(
            "+ Add",
            false,
            { onAdd(fmt.format(Date()).lowercase()) },
            Modifier
                .weight(1f)
                .height((32f * sc).dp)
        )
        StitchedPill(
            "- Remove",
            false,
            { if (removeTarget != null) confirmDel = removeTarget },
            Modifier
                .weight(1f)
                .height((32f * sc).dp)
                .then(if (removeTarget == null) Modifier.alpha(0.45f) else Modifier)
        )
    }
    editTarget?.let { bm ->
        var name by remember(bm.id) { mutableStateOf(bm.label) }
        var pg by remember(bm.id) { mutableStateOf(bm.page.toString()) }
        Dialog(onDismissRequest = { editTarget = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Edit Bookmark",
                    color = Color.White,
                    fontSize = (17.5f * sc).sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(10.dp)
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = (15.5f * sc).sp),
                        cursorBrush = SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(10.dp)
                ) {
                    BasicTextField(
                        value = pg,
                        onValueChange = { pg = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = (15.5f * sc).sp),
                        cursorBrush = SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { editTarget = null })
                    StitchedPill(
                        "Save", true, {
                            onUpdate(
                                bm.copy(
                                    label = name.ifBlank { bm.label },
                                    page = (pg.toIntOrNull() ?: bm.page).coerceIn(1, totalPages)
                                )
                            )
                            editTarget = null
                        })
                }
            }
        }
    }
    confirmDel?.let { bm ->
        Dialog(onDismissRequest = { confirmDel = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Remove Bookmark?",
                    color = Color.White,
                    fontSize = (17.5f * sc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Delete ${bm.label} (Page ${bm.page})?",
                    color = LeatherColors.GoldTan,
                    fontSize = (15f * sc).sp
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { confirmDel = null })
                    StitchedPill(
                        "Delete", true, {
                            onDelete(bm)
                            if (selected?.id == bm.id) selected = null
                            confirmDel = null
                        })
                }
            }
        }
    }
}
