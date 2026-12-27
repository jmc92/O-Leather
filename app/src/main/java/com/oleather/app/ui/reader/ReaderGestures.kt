package com.oleather.app.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.stitchedBox

@Composable
internal fun BoxScope.ReaderEdgeBrightness(
    lh: Boolean,
    prefs: ReaderPrefs,
    uiHidden: Boolean,
    onAnchorY: (Float) -> Unit,
    onUiTick: () -> Unit
) {
    var brightHud by remember { mutableStateOf<Int?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (prefs.edgeBrightness) Box(
        Modifier
            .align(if (lh) Alignment.CenterStart else Alignment.CenterEnd)
            .fillMaxHeight()
            .width(24.dp)
            .padding(vertical = 84.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down =
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onAnchorY((down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                    if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                        onUiTick()
                        return@awaitEachGesture
                    }
                    var locked = false
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            brightHud = null
                            break
                        }
                        val dy = ch.position.y - ch.previousPosition.y
                        val dxTotal = kotlin.math.abs(ch.position.x - down.position.x)
                        val dyTotal = kotlin.math.abs(ch.position.y - down.position.y)
                        if (!locked && dyTotal > 24.dp.toPx() && dyTotal > dxTotal * 2.4f) locked =
                            true
                        if (!locked && dxTotal > 12.dp.toPx()) break
                        if (locked) {
                            if (ch.position.x < -28.dp.toPx()) {
                                brightHud = null
                                break
                            }
                            ev.changes.forEach { it.consume() }
                            (ctx as? android.app.Activity)?.window?.let { w ->
                                val lp = w.attributes
                                val cur =
                                    if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                val nxt =
                                    (cur - dy / size.height.coerceAtLeast(1)).coerceIn(0.02f, 1f)
                                lp.screenBrightness = nxt
                                w.attributes = lp
                                brightHud = (nxt * 100).toInt()
                            }
                        }
                    }
                }
            })
    brightHud?.let { pct ->
        Box(
            Modifier
                .align(Alignment.Center)
                .stitchedBox(LeatherColors.LeatherDark, 12.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                "\u2600 $pct%",
                color = LeatherColors.GoldTan,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

}
