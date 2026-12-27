package com.oleather.app.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.stitchedBox
import kotlin.math.abs

@Composable
fun LeatherEdgeScrollbar(
    currentPage: Int,
    totalPages: Int,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    bigUi: Boolean = false,
    leftHand: Boolean = false,
    onGrabChanged: (Boolean) -> Unit = {}
) {
    if (totalPages <= 1) return
    var grabbed by remember { mutableStateOf(false) }
    val latestOnGrab by rememberUpdatedState(onGrabChanged)
    var trackPx by remember { mutableFloatStateOf(1f) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    val mul = if (bigUi) 1.45f else 1f
    val w by animateDpAsState((if (grabbed) 29f else 14.5f).dp * mul, label = "sbw")
    val h by animateDpAsState((if (grabbed) 104f else 52f).dp * mul, label = "sbh")
    val liveFrac = (currentPage.toFloat() / (totalPages - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
    val latestFrac by rememberUpdatedState(liveFrac)
    val latestOnSelect by rememberUpdatedState(onSelectPage)
    val latestTotal by rememberUpdatedState(totalPages)
    val latestTrack by rememberUpdatedState(trackPx)
    val boxW = if (bigUi) 58.dp else 46.dp
    val restH = if (bigUi) 75.dp else 52.dp
    val dens = androidx.compose.ui.platform.LocalDensity.current
    Box(
        modifier
            .fillMaxHeight()
            .width(boxW)
            .onSizeChanged { trackPx = (it.height - with(dens) { restH.toPx() }).coerceAtLeast(1f) }
            .pointerInput(Unit) {
                val halfThumb = (restH / 2f).toPx()
                val hitSlop = (if (bigUi) 72.dp else 64.dp).toPx()
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                        )
                        val thumbCenter = latestFrac * latestTrack + halfThumb
                        if (abs(down.position.y - thumbCenter) > hitSlop) return@awaitEachGesture
                        var locked = false
                        var curF = latestFrac
                        var lastEmit = 0L
                        while (true) {
                            val ev =
                                awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                if (locked) latestOnSelect(
                                    (curF * (latestTotal - 1)).toInt()
                                        .coerceIn(0, (latestTotal - 1).coerceAtLeast(0))
                                )
                                break
                            }
                            val dy = ch.position.y - ch.previousPosition.y
                            if (!locked) {
                                val totX = abs(ch.position.x - down.position.x)
                                val totY = abs(ch.position.y - down.position.y)
                                if (totX > 10f && totX >= totY) {
                                    grabbed = false
                                    latestOnGrab(false)
                                    break
                                }
                                if (totY > 5f && totY >= totX * 0.85f) {
                                    locked = true
                                    grabbed = true
                                    latestOnGrab(true)
                                    dragFrac = curF
                                }
                            }
                            if (locked) {
                                ev.changes.forEach { it.consume() }
                                curF = (curF + dy / latestTrack).coerceIn(0f, 1f)
                                dragFrac = curF
                                val now = SystemClock.uptimeMillis()
                                if (now - lastEmit >= 35L) {
                                    lastEmit = now
                                    latestOnSelect(
                                        (curF * (latestTotal - 1)).toInt()
                                            .coerceIn(0, (latestTotal - 1).coerceAtLeast(0))
                                    )
                                }
                            }
                        }
                    } finally {
                        grabbed = false
                        latestOnGrab(false)
                    }
                }
            }) {
        val frac = if (grabbed) dragFrac else liveFrac
        Box(Modifier
            .offset {
                val edgePadPx = 6.dp.roundToPx()
                IntOffset(
                    if (leftHand) (boxW.roundToPx() - w.roundToPx() - edgePadPx) else edgePadPx,
                    (frac * trackPx).toInt()
                )
            }
            .size(w, h)
            .stitchedBox(LeatherColors.LeatherDark, 8.dp))
    }
}