package com.oleather.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.engine.TocItem
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
internal fun ColumnScope.ChaptersTabContent(
    currentPage: Int,
    chapters: List<TocItem>,
    sc: Float,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    LazyColumn(
        Modifier
            .weight(1f, fill = false)
            .heightIn(min = 80.dp, max = 210.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (chapters.isEmpty()) item {
            Text(
                "No embedded chapter index found.",
                color = LeatherColors.GoldTan,
                fontSize = (12f * sc).sp,
                modifier = Modifier.padding(8.dp)
            )
        }
        itemsIndexed(chapters) { idx, ch ->
            val active = ch.page <= currentPage && (chapters.getOrNull(idx + 1)?.page
                ?: Int.MAX_VALUE) > currentPage
            Column(Modifier
                .fillMaxWidth()
                .clickable {
                    onJump(ch.page)
                    onDismiss()
                }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        ch.title,
                        color = if (active) LeatherColors.GoldTan else Color.White,
                        fontSize = (13f * sc).sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "p.${ch.page}",
                        color = LeatherColors.GoldTan.copy(alpha = 0.85f),
                        fontSize = (11f * sc).sp
                    )
                }
                if (idx < chapters.lastIndex) HorizontalDivider(
                    color = LeatherColors.GoldTan.copy(
                        alpha = 0.2f
                    ), thickness = 1.dp
                )
            }
        }
    }
}

@Composable
internal fun ColumnScope.NotesTabContent(
    annotations: List<AnnotationEntity>,
    sc: Float,
    onJump: (Int) -> Unit,
    onUpdateAnn: (AnnotationEntity) -> Unit,
    onDeleteAnn: (AnnotationEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var editAnn by remember { mutableStateOf<AnnotationEntity?>(null) }
    var pickColorAnn by remember { mutableStateOf<AnnotationEntity?>(null) }
    LazyColumn(
        Modifier
            .weight(1f, fill = false)
            .heightIn(min = 80.dp, max = 210.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val notesOnly = annotations.filter { it.note.isNotBlank() }
        if (notesOnly.isEmpty()) item {
            Text(
                "Long-press text on any page and tap + Note to save a note.",
                color = LeatherColors.GoldTan,
                fontSize = (12f * sc).sp,
                modifier = Modifier.padding(8.dp)
            )
        }
        items(notesOnly, key = { it.id }) { ann ->
            Row(Modifier
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                .clickable {
                    onJump(ann.page)
                    onDismiss()
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size((14f * sc).dp)
                        .background(Color(ann.colorArgb), CircleShape)
                        .border(1.dp, Color.Black, CircleShape)
                        .clickable { pickColorAnn = ann })
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "p.${ann.page}: ${ann.selectedText}",
                        color = Color.White,
                        fontSize = (12f * sc).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (ann.note.isNotBlank()) Text(
                        ann.note,
                        color = LeatherColors.GoldTan,
                        fontSize = (11f * sc).sp,
                        maxLines = 2
                    )
                }
                IconButton(onClick = { editAnn = ann }, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.Default.Edit,
                        null,
                        tint = LeatherColors.GoldTan,
                        modifier = Modifier.size((14f * sc).dp)
                    )
                }
                IconButton(onClick = { onDeleteAnn(ann) }, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        null,
                        tint = LeatherColors.GoldTan,
                        modifier = Modifier.size((14f * sc).dp)
                    )
                }
            }
        }
    }
    editAnn?.let { ann ->
        var nt by remember(ann.id) { mutableStateOf(ann.note) }
        Dialog(onDismissRequest = { editAnn = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Edit Note",
                    color = Color.White,
                    fontSize = (18.5f * sc).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    ann.selectedText,
                    color = LeatherColors.GoldTan,
                    fontSize = (14.5f * sc).sp,
                    lineHeight = (19.5f * sc).sp,
                    maxLines = 3
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(10.dp)
                ) {
                    BasicTextField(
                        value = nt,
                        onValueChange = { nt = it },
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = (16.5f * sc).sp,
                            lineHeight = (21.5f * sc).sp
                        ),
                        cursorBrush = SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                        decorationBox = { inner ->
                            if (nt.isEmpty()) Text(
                                "Write your note...",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = (15.5f * sc).sp
                            )
                            inner()
                        })
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { editAnn = null })
                    StitchedPill("Save", true, {
                        onUpdateAnn(ann.copy(note = nt))
                        editAnn = null
                    })
                }
            }
        }
    }
    pickColorAnn?.let { ann ->
        MarkerColorPickerDialog(ann.colorArgb, { c ->
            onUpdateAnn(ann.copy(colorArgb = c))
            pickColorAnn = null
        }, { pickColorAnn = null })
    }
}
