package com.oleather.app.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
internal fun CollectionsPopover(
    visible: Boolean,
    collections: List<String>,
    activeCol: String,
    hasBg: Boolean,
    hideCollected: Boolean,
    uiSc: Float,
    onHideToggle: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (String) -> Unit,
    onPickBg: () -> Unit,
    onClearBg: () -> Unit,
    onDeleteCol: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    var newName by remember { mutableStateOf("") }
    var renamingCol by remember(activeCol) { mutableStateOf(false) }
    var editName by remember(activeCol) { mutableStateOf(activeCol) }
    Column(
        Modifier
            .fillMaxWidth()
            .stitchedBox(LeatherColors.LeatherDark, 12.dp)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                "Collections",
                color = LeatherColors.GoldTan,
                fontSize = (14f * uiSc).sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            StitchedPill("Hide Collected", hideCollected, { onHideToggle(!hideCollected) })
            StitchedPill("Close", false, onDismiss)
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StitchedPill("All Books", activeCol.isEmpty(), { onSelect("") })
            collections.forEach { c -> StitchedPill(c, activeCol == c, { onSelect(c) }) }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = newName,
                    onValueChange = { newName = it.take(32) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = (13f * uiSc).sp),
                    cursorBrush = SolidColor(LeatherColors.GoldTan),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (newName.isEmpty()) Text(
                                "New collection name...",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = (13f * uiSc).sp
                            )
                            inner()
                        }
                    })
            }
            StitchedPill("+ Create", newName.isNotBlank(), {
                val t = newName.trim()
                if (t.isNotEmpty()) {
                    onCreate(collections.firstOrNull { it.equals(t, true) } ?: t)
                    newName = ""
                }
            })
        }
        if (activeCol.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StitchedPill("Rename", false, {
                    editName = activeCol
                    renamingCol = true
                })
                StitchedPill("Set Background", false, onPickBg, Modifier.weight(1f))
                if (hasBg) StitchedPill("Clear Bg", false, onClearBg)
                StitchedPill("Delete", false, onDeleteCol)
            }
        }
    }
    if (renamingCol && activeCol.isNotEmpty()) {
        Dialog(onDismissRequest = { renamingCol = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Rename Collection",
                    color = Color.White,
                    fontSize = (17f * uiSc).sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    BasicTextField(
                        value = editName,
                        onValueChange = { editName = it.take(32) },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = (14f * uiSc).sp),
                        cursorBrush = SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    StitchedPill("Cancel", false, { renamingCol = false })
                    StitchedPill("Save", editName.isNotBlank(), {
                        val t = editName.trim()
                        if (t.isNotEmpty() && t != activeCol) onRename(t)
                        renamingCol = false
                    })
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
internal fun AssignCollectionDialog(
    visible: Boolean,
    count: Int,
    collections: List<String>,
    hideCollected: Boolean,
    uiSc: Float,
    onHideToggle: (Boolean) -> Unit,
    onAssign: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    var custom by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Add $count Book(s) to Collection",
                color = Color.White,
                fontSize = (17f * uiSc).sp,
                fontWeight = FontWeight.Bold
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StitchedPill("None", false, { onAssign("") })
                collections.forEach { c -> StitchedPill(c, false, { onAssign(c) }) }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = custom,
                        onValueChange = { custom = it.take(32) },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = (14f * uiSc).sp),
                        cursorBrush = SolidColor(LeatherColors.GoldTan),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                if (custom.isEmpty()) Text(
                                    "Or new collection...",
                                    color = Color.White.copy(alpha = 0.5f),
                                    fontSize = (14f * uiSc).sp
                                )
                                inner()
                            }
                        })
                }
                StitchedPill("Add", custom.isNotBlank(), {
                    val t = custom.trim()
                    if (t.isNotEmpty()) onAssign(t)
                })
            }
            StitchedPill(
                "Hide collected books in Library",
                hideCollected,
                { onHideToggle(!hideCollected) },
                Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End
            ) { StitchedPill("Cancel", false, onDismiss) }
        }
    }
}
