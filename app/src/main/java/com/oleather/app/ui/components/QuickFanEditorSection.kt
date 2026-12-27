package com.oleather.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.ui.theme.FanSlot
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
fun QuickFanEditorSection(savedSlots: List<FanSlot>, onSaveSlots: (List<FanSlot>) -> Unit) {
    val slots = savedSlots.distinct().take(6)
    val avail = 6 - slots.size
    Text(
        "Quick Fan Editor - Available Custom Slots: $avail of 6 remaining",
        color = LeatherColors.GoldTan,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold
    )
    slots.forEachIndexed { idx, sl ->
        Row(
            Modifier
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${idx + 1}. ${sl.label}", color = Color.White, modifier = Modifier.weight(1f))
            StitchedPill(
                "Up", false, {
                    if (idx > 0) onSaveSlots(
                        slots.toMutableList().apply { add(idx - 1, removeAt(idx)) })
                })
            Spacer(Modifier.width(4.dp))
            StitchedPill(
                "Dn", false, {
                    if (idx < slots.lastIndex) onSaveSlots(
                        slots.toMutableList().apply { add(idx + 1, removeAt(idx)) })
                })
            Spacer(Modifier.width(4.dp))
            StitchedPill("Remove", false, { onSaveSlots(slots - sl) })
        }
    }
    val unmapped = FanSlot.entries.filter { it !in slots }
    if (unmapped.isNotEmpty()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            unmapped.forEach { sl ->
                StitchedPill(
                    "+ " + sl.label, false, { if (slots.size < 6) onSaveSlots(slots + sl) })
            }
        }
    }
}