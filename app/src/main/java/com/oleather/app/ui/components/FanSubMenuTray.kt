package com.oleather.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill

@Composable
fun FanSubMenuTray(
    opts: List<Triple<String, Boolean, () -> Unit>>,
    boxPos: Offset,
    onTopRight: (Offset) -> Unit,
    modifier: Modifier = Modifier,
    bigUi: Boolean = false,
    title: String = "",
    leftHand: Boolean = false
) {
    val cols = if (bigUi && opts.size > 4) 2 else 1
    val rows = opts.chunked(cols)
    val sc = if (bigUi) 1.18f else 1f
    val pillW =
        if (bigUi) (if (cols == 2) 104f else 132f).dp * sc else (if (cols == 2) 84.dp else 118.dp)
    val sh = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val top20 = (sh * 0.20f).coerceAtMost((sh - 440f).coerceAtLeast(sh * 0.12f)).dp
    val padMod = if (bigUi) modifier.padding(
        top = top20, start = if (leftHand) 4.dp else 0.dp, end = if (leftHand) 0.dp else 4.dp
    ) else modifier.padding(
        start = if (leftHand) 0.dp else 10.dp, end = if (leftHand) 10.dp else 0.dp, bottom = 46.dp
    )
    Column(padMod
        .onGloballyPositioned { c ->
            val p = c.positionInRoot() - boxPos
            onTopRight(
                if (bigUi) Offset(
                    p.x + c.size.width * 0.5f, p.y + c.size.height
                ) else Offset(if (leftHand) p.x else p.x + c.size.width, p.y)
            )
        }
        .drawBehind {
            val w = size.width
            val h = size.height
            drawRect(LeatherColors.LeatherMid.copy(alpha = 0.95f))
            drawLine(LeatherColors.LeatherDark, Offset(0f, 0f), Offset(w, 0f), 3.dp.toPx())
            drawLine(LeatherColors.LeatherDark, Offset(0f, 0f), Offset(0f, h), 3.dp.toPx())
            drawLine(LeatherColors.LeatherDark, Offset(w, 0f), Offset(w, h), 3.dp.toPx())
            val ins = 3.dp.toPx()
            drawLine(
                LeatherColors.GoldTan, Offset(ins, ins), Offset(w - ins, ins), 1.2.dp.toPx()
            )
            drawLine(LeatherColors.GoldTan, Offset(ins, ins), Offset(ins, h), 1.2.dp.toPx())
            drawLine(
                LeatherColors.GoldTan, Offset(w - ins, ins), Offset(w - ins, h), 1.2.dp.toPx()
            )
            if (bigUi) {
                drawLine(LeatherColors.LeatherDark, Offset(0f, h), Offset(w, h), 3.dp.toPx())
                drawLine(
                    LeatherColors.GoldTan,
                    Offset(ins, h - ins),
                    Offset(w - ins, h - ins),
                    1.2.dp.toPx()
                )
            }
        }
        .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (title.isNotEmpty()) androidx.compose.material3.Text(
            title,
            color = LeatherColors.GoldTan,
            fontSize = (12f * sc).sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.width(pillW * cols + (6 * (cols - 1)).dp)
        )
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (lb, sel, act) ->
                    StitchedPill(
                        lb, sel, act, Modifier.width(pillW), sc
                    )
                }
            }
        }
    }
}