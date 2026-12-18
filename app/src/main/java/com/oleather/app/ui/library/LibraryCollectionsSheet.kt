package com.oleather.app.ui.library

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.oleather.app.ui.theme.*

@Composable
internal fun CollectionsPopover(visible: Boolean, collections: List<String>, activeCol: String, hasBg: Boolean, uiSc: Float, onSelect: (String) -> Unit, onCreate: (String) -> Unit, onPickBg: () -> Unit, onClearBg: () -> Unit, onDeleteCol: () -> Unit, onDismiss: () -> Unit) {
    if (!visible) return
    var newName by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 12.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Collections", color = LeatherColors.GoldTan, fontSize = (14f * uiSc).sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); StitchedPill("Close", false, onDismiss) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StitchedPill("All Books", activeCol.isEmpty(), { onSelect("") })
            collections.forEach { c -> StitchedPill(c, activeCol == c, { onSelect(c) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { androidx.compose.foundation.text.BasicTextField(value = newName, onValueChange = { newName = it.take(32) }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (13f * uiSc).sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan), modifier = Modifier.fillMaxWidth(), decorationBox = { inner -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) { if (newName.isEmpty()) Text("New collection name...", color = Color.White.copy(alpha = 0.5f), fontSize = (13f * uiSc).sp); inner() } }) }
            StitchedPill("+ Create", newName.isNotBlank(), {
                val t = newName.trim(); if (t.isNotEmpty()) {
                onCreate(collections.firstOrNull { it.equals(t, true) } ?: t); newName = ""
            }
            })
        }
        if (activeCol.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StitchedPill("Set Background", false, onPickBg, Modifier.weight(1f))
                if (hasBg) StitchedPill("Clear Bg", false, onClearBg)
                StitchedPill("Delete", false, onDeleteCol)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
internal fun AssignCollectionDialog(visible: Boolean, count: Int, collections: List<String>, uiSc: Float, onAssign: (String) -> Unit, onDismiss: () -> Unit) {
    if (!visible) return
    var custom by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Add $count Book(s) to Collection", color = Color.White, fontSize = (17f * uiSc).sp, fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StitchedPill("None", false, { onAssign("") })
                collections.forEach { c -> StitchedPill(c, false, { onAssign(c) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { androidx.compose.foundation.text.BasicTextField(value = custom, onValueChange = { custom = it.take(32) }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = (14f * uiSc).sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(LeatherColors.GoldTan), modifier = Modifier.fillMaxWidth(), decorationBox = { inner -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) { if (custom.isEmpty()) Text("Or new collection...", color = Color.White.copy(alpha = 0.5f), fontSize = (14f * uiSc).sp); inner() } }) }
                StitchedPill("Add", custom.isNotBlank(), { val t = custom.trim(); if (t.isNotEmpty()) onAssign(t) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { StitchedPill("Cancel", false, onDismiss) }
        }
    }
}