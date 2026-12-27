package com.oleather.app.ui.reader

import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderMode

@Composable
internal fun Modifier.readerRootGestures(
    bookUri: String,
    prefs: ReaderPrefs,
    page: Int,
    total: Int,
    onPage: (Int) -> Unit,
    uiHidden: Boolean,
    onUiHidden: (Boolean) -> Unit,
    onUiTick: () -> Unit,
    fanOpen: Boolean,
    gearOpen: Boolean,
    bmOpen: Boolean,
    searchOpen: Boolean,
    showJump: Boolean,
    zoomOn: Boolean,
    pageZoom: Float,
    onPageZoom: (Float) -> Unit,
    panX: Float,
    onPanX: (Float) -> Unit,
    panY: Float,
    onPanY: (Float) -> Unit,
    dragX: Float,
    onDragX: (Float) -> Unit,
    onAnchorY: (Float) -> Unit,
    listState: LazyListState,
    scrollState: ScrollState,
    onCurlRelease: ((Float, Int?) -> Unit)? = null,
    selActive: Boolean = false
): Modifier {
    val livePage by rememberUpdatedState(page)
    val liveTotal by rememberUpdatedState(total)
    val liveDragX by rememberUpdatedState(dragX)
    val livePageZoom by rememberUpdatedState(pageZoom)
    val livePanX by rememberUpdatedState(panX)
    val livePanY by rememberUpdatedState(panY)
    val liveZoomOn by rememberUpdatedState(zoomOn)
    val zoomed = pageZoom > 1.12f
    val liveZoomed by rememberUpdatedState(zoomed)
    val liveBlocked by rememberUpdatedState(gearOpen || bmOpen || searchOpen || showJump || selActive)
    val liveCurlRelease by rememberUpdatedState(onCurlRelease)
    val liveUiHidden by rememberUpdatedState(uiHidden)
    val liveFanOpen by rememberUpdatedState(fanOpen)
    return this
        .pointerInput(prefs.autoHideUi) {
            if (!prefs.autoHideUi) return@pointerInput
            var lastTap = 0L
            var lastPos = androidx.compose.ui.geometry.Offset.Zero
            val tapSlop = 32.dp.toPx()
            val dblRadius = 56.dp.toPx()
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var upPos: androidx.compose.ui.geometry.Offset? = null
                var multi = false
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.size > 1) multi = true
                    val ch = ev.changes.firstOrNull { it.id == d.id } ?: break
                    if (!ch.pressed) {
                        upPos = ch.position
                        break
                    }
                }
                val uPos = upPos
                if (!multi && uPos != null && (uPos - d.position).getDistance() < tapSlop) {
                    val t = SystemClock.uptimeMillis()
                    val curHid = liveUiHidden
                    val inUiZone =
                        !curHid && (uPos.y >= size.height - LeatherColors.sysBotDp.toPx() - 88.dp.toPx() || uPos.y <= LeatherColors.sysTopDp.toPx() + 56.dp.toPx())
                    if (inUiZone) {
                        onUiTick()
                        lastTap = 0L
                    } else if (t - lastTap < 460L && (uPos - lastPos).getDistance() < dblRadius && !liveFanOpen && !liveBlocked) {
                        onUiHidden(!curHid)
                        onUiTick()
                        lastTap = 0L
                    } else {
                        lastTap = t
                        lastPos = uPos
                    }
                }
            }
        }
        .pointerInput(bookUri, prefs.mode, zoomOn) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                onAnchorY((down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                if (!uiHidden && (down.position.y >= size.height - 76.dp.toPx() || down.position.y <= 56.dp.toPx())) {
                    onUiTick()
                    return@awaitEachGesture
                }
                val baseBz = (if (size.width > size.height) 88.dp else 50.dp).toPx()
                val fromRight = down.position.x >= size.width - (baseBz + 16.dp.toPx())
                val fromLeft = down.position.x <= (baseBz + 16.dp.toPx())
                var moved = false
                var pinched = false
                var released = false
                try {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (liveBlocked) break
                        val pr = ev.changes.filter { it.pressed }
                        if (!moved && !liveZoomOn && ev.changes.any { it.isConsumed }) {
                            onDragX(0f)
                            break
                        }
                        if (pr.isEmpty()) {
                            if (liveZoomOn && livePageZoom <= 1.04f) {
                                onPageZoom(1f)
                                onPanX(0f)
                                onPanY(0f)
                            }
                            val turnThresh = if (liveZoomed) 48f else 70f
                            val tgtP = if (moved && prefs.mode == ReaderMode.BOOK) {
                                if (liveDragX < -turnThresh && livePage < liveTotal) livePage + 1 else if (liveDragX > turnThresh && livePage > 1) livePage - 1 else null
                            } else null
                            val tgtX = when {
                                tgtP != null && tgtP > livePage -> -size.width * 0.92f
                                tgtP != null -> size.width * 0.92f
                                else -> 0f
                            }
                            released = true
                            if (liveCurlRelease != null) liveCurlRelease?.invoke(tgtX, tgtP) else {
                                tgtP?.let(onPage)
                                onDragX(0f)
                            }
                            break
                        }
                        if (pr.size >= 2 && (liveZoomOn || liveZoomed)) {
                            pinched = true
                            moved = true
                            val z = if (liveZoomOn) ev.calculateZoom() else 1f
                            val pan = ev.calculatePan()
                            pr.forEach { it.consume() }
                            val newZoom = if (liveZoomOn) (livePageZoom * z).coerceIn(
                                1f, 4.6f
                            ) else livePageZoom
                            if (newZoom <= 1.005f) {
                                onPageZoom(1f)
                                onPanX(0f)
                                onPanY(0f)
                            } else {
                                if (liveZoomOn) onPageZoom(newZoom)
                                val mx = size.width * (newZoom - 1f) * 0.5f
                                val my = size.height * (newZoom - 1f) * 0.5f
                                onPanX((livePanX + pan.x).coerceIn(-mx, mx))
                                onPanY((livePanY + pan.y).coerceIn(-my, my))
                            }
                        } else if (!pinched && pr.size == 1) {
                            val ch = pr[0]
                            val dx = ch.position.x - ch.previousPosition.x
                            val dy = ch.position.y - ch.previousPosition.y
                            val slop = viewConfiguration.touchSlop.coerceAtLeast(18f)
                            val earlyDx = kotlin.math.abs(ch.position.x - down.position.x)
                            val earlyDy = kotlin.math.abs(ch.position.y - down.position.y)
                            if (!moved && !(prefs.mode == ReaderMode.BOOK && !zoomOn && earlyDx > 10f && earlyDx > earlyDy * 1.15f) && (ch.position - down.position).getDistance() < slop) continue
                            if (liveZoomed) {
                                moved = true
                                ch.consume()
                                val mx = size.width * (livePageZoom - 1f) * 0.5f
                                val my = size.height * (livePageZoom - 1f) * 0.5f
                                val atRightEdge =
                                    dx < 0f && livePanX <= -mx + 4f && livePage < liveTotal
                                val atLeftEdge = dx > 0f && livePanX >= mx - 4f && livePage > 1
                                if (prefs.mode == ReaderMode.BOOK && (atRightEdge || atLeftEdge || kotlin.math.abs(
                                        liveDragX
                                    ) > 4f)
                                ) {
                                    onDragX(
                                        (liveDragX + dx).coerceIn(
                                            if (livePage < liveTotal) -size.width.toFloat() else 0f,
                                            if (livePage > 1) size.width.toFloat() else 0f
                                        )
                                    )
                                } else {
                                    onPanX((livePanX + dx).coerceIn(-mx, mx))
                                    val ny = livePanY + dy
                                    val ovY = when {
                                        ny > my -> ny - my
                                        ny < -my -> ny + my
                                        else -> 0f
                                    }
                                    onPanY(ny.coerceIn(-my, my))
                                    if (ovY != 0f) {
                                        if (prefs.mode == ReaderMode.SCROLL) listState.dispatchRawDelta(
                                            -ovY / livePageZoom
                                        ) else scrollState.dispatchRawDelta(-ovY / livePageZoom)
                                    }
                                }
                            } else {
                                if (!zoomOn && !moved && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.25f) break
                                val canNext = livePage < liveTotal
                                val canPrev = livePage > 1
                                val totDx = kotlin.math.abs(ch.position.x - down.position.x)
                                val totDy = kotlin.math.abs(ch.position.y - down.position.y)
                                if (prefs.mode == ReaderMode.BOOK && (moved || (totDx > 10f && totDx > totDy * 1.15f && ((dx < 0f && canNext) || (dx > 0f && canPrev))))) {
                                    moved = true
                                    ch.consume()
                                    onAnchorY(
                                        (ch.position.y / size.height.coerceAtLeast(1)).coerceIn(
                                            0f, 1f
                                        )
                                    )
                                    onDragX(
                                        (liveDragX + dx).coerceIn(
                                            if (canNext) -size.width.toFloat() else 0f,
                                            if (canPrev) size.width.toFloat() else 0f
                                        )
                                    )
                                }
                            }
                        }
                    }
                } finally {
                    if (!released && kotlin.math.abs(liveDragX) > 0.5f) {
                        if (liveCurlRelease != null) liveCurlRelease?.invoke(0f, null) else onDragX(
                            0f
                        )
                    }
                }
            }
        }
}
