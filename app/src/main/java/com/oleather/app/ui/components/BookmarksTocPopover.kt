package com.oleather.app.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.oleather.app.data.*
import com.oleather.app.engine.TocItem
import com.oleather.app.ui.theme.*
import java.util.*

@Composable
fun BookmarksTocPopover(visible: Boolean, currentPage: Int, totalPages: Int, bookmarks: List<BookmarkEntity>, chapters: List<TocItem>, annotations: List<AnnotationEntity>, onJump: (Int) -> Unit, onAdd: (String) -> Unit, onUpdate: (BookmarkEntity) -> Unit, onDelete: (BookmarkEntity) -> Unit, onUpdateAnn: (AnnotationEntity) -> Unit, onDeleteAnn: (AnnotationEntity) -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier, bigUi: Boolean = false) {
    if (!visible) return
    var tab by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<BookmarkEntity?>(null) }
    var editTarget by remember { mutableStateOf<BookmarkEntity?>(null) }
    var confirmDel by remember { mutableStateOf<BookmarkEntity?>(null) }
    val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
    val sc = if (bigUi) 1.15f else 1f
    CompositionLocalProvider(LocalUiScale provides sc) {
        Column(modifier.width((280f * sc).dp).heightIn(max = (280f * sc).dp).stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("B-Marks (${bookmarks.size})", "Chapters", "Notes (${annotations.count { it.note.isNotBlank() }})").forEachIndexed { i, lbl ->
                    Box(Modifier.weight(if (i == 0) 1.22f else 0.90f).height((28f * sc).dp).stitchedBox(if (tab == i) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 9.dp).then(if (tab == i) Modifier.border(1.dp, Color.Black, androidx.compose.foundation.shape.RoundedCornerShape(9.dp)) else Modifier).clickable { tab = i }.padding(horizontal = if (i == 0) 2.dp else 0.dp), contentAlignment = Alignment.Center) {
                        Text(lbl, color = if (tab == i) LeatherColors.GoldTan else Color.White, fontSize = (11.5f * sc).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
                Box(Modifier.width((24f * sc).dp).height((28f * sc).dp).stitchedBox(LeatherColors.LeatherMid, 9.dp).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Text("X", color = Color.White, fontSize = (12f * sc).sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (tab == 0) {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 80.dp, max = 175.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (bookmarks.isEmpty()) item { Text("No bookmarks yet. Tap + Add below.", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp, modifier = Modifier.padding(8.dp)) }
                    items(bookmarks, key = { it.id }) { bm ->
                        val isSel = selected?.id == bm.id
                        Row(Modifier.fillMaxWidth().stitchedBox(if (isSel) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 8.dp).clickable { selected = bm; onJump(bm.page) }.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Page ${bm.page}: ${bm.label}", color = Color.White, fontSize = (12f * sc).sp, maxLines = 2, modifier = Modifier.weight(1f))
                            IconButton(onClick = { editTarget = bm }, modifier = Modifier.size(26.dp)) { Icon(Icons.Default.Edit, null, tint = LeatherColors.GoldTan, modifier = Modifier.size((15f * sc).dp)) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val removeTarget = selected ?: bookmarks.firstOrNull { it.page == currentPage }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StitchedPill("+ Add", false, { onAdd(fmt.format(Date()).lowercase()) }, Modifier.weight(1f).height((32f * sc).dp))
                    StitchedPill("- Remove", false, { if (removeTarget != null) confirmDel = removeTarget }, Modifier.weight(1f).height((32f * sc).dp).then(if (removeTarget == null) Modifier.alpha(0.45f) else Modifier))
                }
            } else if (tab == 1) {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 80.dp, max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (chapters.isEmpty()) item { Text("No embedded chapter index found.", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp, modifier = Modifier.padding(8.dp)) }
                    itemsIndexed(chapters) { idx, ch ->
                        val active = ch.page <= currentPage && (chapters.getOrNull(idx + 1)?.page
                                ?: Int.MAX_VALUE) > currentPage
                        Column(Modifier.fillMaxWidth().clickable { onJump(ch.page); onDismiss() }) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(ch.title, color = if (active) LeatherColors.GoldTan else Color.White, fontSize = (13f * sc).sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                Text("p.${ch.page}", color = LeatherColors.GoldTan.copy(alpha = 0.85f), fontSize = (11f * sc).sp)
                            }
                            if (idx < chapters.lastIndex) HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.2f), thickness = 1.dp)
                        }
                    }
                }
            } else {
                var editAnn by remember { mutableStateOf<AnnotationEntity?>(null) }
                var pickColorAnn by remember { mutableStateOf<AnnotationEntity?>(null) }
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 80.dp, max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val notesOnly = annotations.filter { it.note.isNotBlank() }
                    if (notesOnly.isEmpty()) item { Text("Long-press text on any page and tap + Note to save a note.", color = LeatherColors.GoldTan, fontSize = (12f * sc).sp, modifier = Modifier.padding(8.dp)) }
                    items(annotations.filter { it.note.isNotBlank() }, key = { it.id }) { ann ->
                        Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).clickable { onJump(ann.page); onDismiss() }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size((14f * sc).dp).background(Color(ann.colorArgb), androidx.compose.foundation.shape.CircleShape).border(1.dp, Color.Black, androidx.compose.foundation.shape.CircleShape).clickable { pickColorAnn = ann })
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text("p.${ann.page}: ${ann.selectedText}", color = Color.White, fontSize = (12f * sc).sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if (ann.note.isNotBlank()) Text(ann.note, color = LeatherColors.GoldTan, fontSize = (11f * sc).sp, maxLines = 2)
                            }
                            IconButton(onClick = { editAnn = ann }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Edit, null, tint = LeatherColors.GoldTan, modifier = Modifier.size((14f * sc).dp)) }
                            IconButton(onClick = { onDeleteAnn(ann) }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Delete, null, tint = LeatherColors.GoldTan, modifier = Modifier.size((14f * sc).dp)) }
                        }
                    }
                }
                editAnn?.let { ann ->
                    var nt by remember(ann.id) { mutableStateOf(ann.note) }
                    androidx.compose.ui.window.Dialog(onDismissRequest = { editAnn = null }) {
                        Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Edit Note", color = Color.White, fontSize = (18.5f * sc).sp, fontWeight = FontWeight.Bold)
                            Text(ann.selectedText, color = LeatherColors.GoldTan, fontSize = (14.5f * sc).sp, lineHeight = (19.5f * sc).sp, maxLines = 3)
                            Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(10.dp)) {
                                androidx.compose.foundation.text.BasicTextField(value = nt, onValueChange = { nt = it }, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (16.5f * sc).sp, lineHeight = (21.5f * sc).sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan), modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp), decorationBox = { inner -> if (nt.isEmpty()) Text("Write your note...", color = Color.White.copy(alpha = 0.5f), fontSize = (15.5f * sc).sp); inner() })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                StitchedPill("Cancel", false, { editAnn = null })
                                StitchedPill("Save", true, { onUpdateAnn(ann.copy(note = nt)); editAnn = null })
                            }
                        }
                    }
                }
                pickColorAnn?.let { ann -> MarkerColorPickerDialog(ann.colorArgb, { c -> onUpdateAnn(ann.copy(colorArgb = c)); pickColorAnn = null }, { pickColorAnn = null }) }
            }
        }
        editTarget?.let { bm ->
            var name by remember(bm.id) { mutableStateOf(bm.label) }
            var pg by remember(bm.id) { mutableStateOf(bm.page.toString()) }
            androidx.compose.ui.window.Dialog(onDismissRequest = { editTarget = null }) {
                Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Edit Bookmark", color = Color.White, fontSize = (17.5f * sc).sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(10.dp)) {
                        androidx.compose.foundation.text.BasicTextField(value = name, onValueChange = { name = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (15.5f * sc).sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan), modifier = Modifier.fillMaxWidth())
                    }
                    Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(10.dp)) {
                        androidx.compose.foundation.text.BasicTextField(value = pg, onValueChange = { pg = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (15.5f * sc).sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan), modifier = Modifier.fillMaxWidth())
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        StitchedPill("Cancel", false, { editTarget = null })
                        StitchedPill("Save", true, {
                            onUpdate(bm.copy(label = name.ifBlank { bm.label }, page = (pg.toIntOrNull()
                                    ?: bm.page).coerceIn(1, totalPages))); editTarget = null
                        })
                    }
                }
            }
        }
    }
    confirmDel?.let { bm ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmDel = null }) {
            Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Remove Bookmark?", color = Color.White, fontSize = (17.5f * sc).sp, fontWeight = FontWeight.Bold)
                Text("Delete ${bm.label} (Page ${bm.page})?", color = LeatherColors.GoldTan, fontSize = (15f * sc).sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    StitchedPill("Cancel", false, { confirmDel = null })
                    StitchedPill("Delete", true, { onDelete(bm); if (selected?.id == bm.id) selected = null; confirmDel = null })
                }
            }
        }
    }
}