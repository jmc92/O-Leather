package com.oleather.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.data.BookmarkEntity
import com.oleather.app.engine.TocItem
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.LocalUiScale
import com.oleather.app.ui.theme.stitchedBox

@Composable
fun BookmarksTocPopover(
    visible: Boolean,
    currentPage: Int,
    totalPages: Int,
    bookmarks: List<BookmarkEntity>,
    chapters: List<TocItem>,
    annotations: List<AnnotationEntity>,
    onJump: (Int) -> Unit,
    onAdd: (String) -> Unit,
    onUpdate: (BookmarkEntity) -> Unit,
    onDelete: (BookmarkEntity) -> Unit,
    onUpdateAnn: (AnnotationEntity) -> Unit,
    onDeleteAnn: (AnnotationEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    bigUi: Boolean = false
) {
    if (!visible) return
    var tab by remember { mutableIntStateOf(0) }
    val sc = if (bigUi) 1.15f else 1f
    CompositionLocalProvider(LocalUiScale provides sc) {
        Column(
            modifier
                .width((280f * sc).dp)
                .heightIn(max = (280f * sc).dp)
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    "B-Marks (${bookmarks.size})",
                    "Chapters",
                    "Notes (${annotations.count { it.note.isNotBlank() }})"
                ).forEachIndexed { i, lbl ->
                    Box(
                        Modifier
                            .weight(if (i == 0) 1.22f else 0.90f)
                            .height((28f * sc).dp)
                            .stitchedBox(
                                if (tab == i) LeatherColors.LeatherActive else LeatherColors.LeatherMid,
                                9.dp
                            )
                            .then(
                                if (tab == i) Modifier.border(
                                    1.dp, Color.Black, RoundedCornerShape(9.dp)
                                ) else Modifier
                            )
                            .clickable { tab = i }
                            .padding(horizontal = if (i == 0) 2.dp else 0.dp),
                        contentAlignment = Alignment.Center) {
                        Text(
                            lbl,
                            color = if (tab == i) LeatherColors.GoldTan else Color.White,
                            fontSize = (11.5f * sc).sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Box(
                    Modifier
                        .width((24f * sc).dp)
                        .height((28f * sc).dp)
                        .stitchedBox(LeatherColors.LeatherMid, 9.dp)
                        .clickable(onClick = onDismiss), contentAlignment = Alignment.Center
                ) {
                    Text(
                        "X",
                        color = Color.White,
                        fontSize = (12f * sc).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            when (tab) {
                0 -> BookmarksTabContent(
                    currentPage, totalPages, bookmarks, sc, onJump, onAdd, onUpdate, onDelete
                )

                1 -> ChaptersTabContent(currentPage, chapters, sc, onJump, onDismiss)
                else -> NotesTabContent(
                    annotations, sc, onJump, onUpdateAnn, onDeleteAnn, onDismiss
                )
            }
        }
    }
}
