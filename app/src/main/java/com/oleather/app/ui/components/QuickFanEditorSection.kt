package com.oleather.app.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.oleather.app.ui.theme.*

@Composable
fun QuickFanEditorSection(savedSlots: List<FanSlot>, onSaveSlots: (List<FanSlot>) -> Unit) {
    var draft by remember(savedSlots) { mutableStateOf(savedSlots.take(6)) };
    val avail = 6 - draft.size; Text("Quick Fan Editor - Available Custom Slots: $avail of 6 remaining", color = LeatherColors.GoldTan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold); draft.forEachIndexed { idx, sl -> Row(Modifier.fillMaxWidth().stitchedBox(LeatherColors.LeatherMid, 8.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("${idx + 1}. ${sl.label}", color = Color.White, modifier = Modifier.weight(1f)); StitchedPill("Up", false, { if (idx > 0) draft = draft.toMutableList().apply { add(idx - 1, removeAt(idx)) } }); Spacer(Modifier.width(4.dp)); StitchedPill("Dn", false, { if (idx < draft.lastIndex) draft = draft.toMutableList().apply { add(idx + 1, removeAt(idx)) } }); Spacer(Modifier.width(4.dp)); StitchedPill("Remove", false, { draft = draft - sl }) } };
    val unmapped = FanSlot.entries.filter { it !in draft }; if (unmapped.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { unmapped.forEach { sl -> StitchedPill("+ " + sl.label, false, { if (draft.size < 6) draft = draft + sl }) } }
    }; StitchedPill("Save Quick Fan Layout", draft != savedSlots, { onSaveSlots(draft) }, Modifier.fillMaxWidth())
}