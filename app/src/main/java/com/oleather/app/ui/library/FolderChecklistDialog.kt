package com.oleather.app.ui.library

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.oleather.app.data.DiscoveredBook
import com.oleather.app.ui.theme.*

@Composable
fun FolderChecklistDialog(items: List<DiscoveredBook>, onDismiss: () -> Unit, onImport: (List<DiscoveredBook>) -> Unit) {
    var query by remember { mutableStateOf("") };
    val filtered = remember(items, query) { items.filter { it.name.contains(query, true) || it.relativePath.contains(query, true) } };
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).stitchedBox(LeatherColors.LeatherDark, 14.dp).padding(14.dp)) {
            Text("Select Books to Import (${filtered.size} compatible)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp); Spacer(Modifier.height(8.dp))
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search compatible books...", color = LeatherColors.StitchCream) }, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White), modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { StitchedPill("Select All", false, { filtered.forEach { if (!it.alreadyInLibrary) selected[it.uri] = true } }); StitchedPill("Select None", false, { selected.clear() }) }; Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { items(filtered, key = { it.uri }) { b -> val chk = selected[b.uri] == true; Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).clickable { if (!b.alreadyInLibrary) selected[b.uri] = !chk }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(chk || b.alreadyInLibrary, enabled = !b.alreadyInLibrary, onCheckedChange = { selected[b.uri] = it }); Column(Modifier.weight(1f)) { Text(b.name, color = Color.White, fontSize = 13.sp, maxLines = 1); Text(if (b.alreadyInLibrary) "Already in Library \u2022 ${b.relativePath}" else "${b.format} \u2022 ${b.relativePath}", color = LeatherColors.GoldTan, fontSize = 11.sp, maxLines = 1) } } } }
            Spacer(Modifier.height(8.dp));
            val picked = items.filter { selected[it.uri] == true }; Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { StitchedPill("Cancel", false, onDismiss, Modifier.weight(1f)); StitchedPill("Add Selected (${picked.size})", picked.isNotEmpty(), { onImport(picked) }, Modifier.weight(1f)) }
        }
    }
}