package com.oleather.app.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FormatLineSpacing
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.oleather.app.ui.components.FanSubMenuTray
import com.oleather.app.ui.theme.CustomFontStore
import com.oleather.app.ui.theme.FanSlot
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderFont
import com.oleather.app.ui.theme.ReaderTheme
import com.oleather.app.ui.theme.stitchedBox
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RadialQuickFan(
    expanded: Boolean,
    onToggle: () -> Unit,
    slots: List<FanSlot>,
    theme: ReaderTheme,
    onTheme: (ReaderTheme) -> Unit,
    font: ReaderFont,
    onFont: (ReaderFont) -> Unit,
    lineSpacing: Float,
    onSpacing: (Float) -> Unit,
    onMarginDelta: (Int) -> Unit,
    showRaw: Boolean,
    onShowRaw: (Boolean) -> Unit,
    ttsPlaying: Boolean,
    onTtsToggle: () -> Unit,
    onContrastToggle: () -> Unit,
    orientation: Int,
    onOrientation: (Int) -> Unit,
    onOpenGear: () -> Unit,
    modifier: Modifier = Modifier,
    bigUi: Boolean = false,
    onBigUi: (Boolean) -> Unit = {},
    advancedReflow: Boolean = false,
    onAdvancedReflow: (Boolean) -> Unit = {},
    leftHand: Boolean = false,
    showReflow: Boolean = true,
    onReflowMode: ((Boolean, Boolean) -> Unit)? = null
) {
    val fanAlign = if (leftHand) Alignment.BottomStart else Alignment.BottomEnd
    var tray by remember { mutableStateOf("none") }
    LaunchedEffect(expanded) { if (!expanded) tray = "none" }
    var trayTopRight by remember { mutableStateOf<Offset?>(null) }
    var boxPos by remember { mutableStateOf(Offset.Zero) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val anim by animateFloatAsState(
        if (expanded) 1f else 0f, androidx.compose.animation.core.tween(
            150, easing = androidx.compose.animation.core.FastOutSlowInEasing
        ), label = "fan"
    )
    val active = slots.distinct().take(6)
    val hubSz = if (bigUi) 65.dp else 56.dp
    val nodeSz = if (bigUi) 46.dp else 40.dp
    val iconSz = if (bigUi) 22.dp else 19.dp
    Box(
        modifier
            .fillMaxSize()
            .padding(
                start = if (leftHand) 20.dp else 0.dp,
                end = if (leftHand) 0.dp else 20.dp,
                bottom = (if (bigUi) 68.dp else 26.dp) + LeatherColors.sysBotDp
            )
            .onGloballyPositioned { boxPos = it.positionInRoot() }, contentAlignment = fanAlign
    ) {
        if (active.isEmpty()) {
            FanNode(Icons.Default.Settings, Modifier, hubSz, iconSz) { onOpenGear() }
            return@Box
        }
        val opts: List<Triple<String, Boolean, () -> Unit>> = when (tray) {
            "THEME" -> ReaderTheme.entries.map { t ->
                Triple(
                    if (t == ReaderTheme.UI_SKIN) "Ui Skin" else if (t == ReaderTheme.ORIGINAL) "Revert" else t.name.lowercase()
                        .replaceFirstChar { it.uppercase() }, theme == t
                ) { onTheme(t) }
            }

            "FONT" -> ReaderFont.entries.map { f ->
                Triple(f.label, font == f) {
                    if (f == ReaderFont.CUSTOM) {
                        CustomFontStore.init(ctx)
                        if (!CustomFontStore.hasCustom) {
                            android.widget.Toast.makeText(
                                ctx,
                                "Import a custom font in Settings first",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            return@Triple
                        }
                    }
                    onFont(f)
                }
            }

            "COMPARE" -> {
                val nrToast = {
                    android.widget.Toast.makeText(
                        ctx,
                        "Reflow is unnecessary on this file type",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                val setRf = { r: Boolean, a: Boolean ->
                    if (onReflowMode != null) onReflowMode(r, a) else {
                        onShowRaw(r)
                        onAdvancedReflow(a)
                    }
                }
                listOf(
                    Triple(
                        "None", showReflow && showRaw && !advancedReflow
                    ) { if (!showReflow) nrToast() else setRf(true, false) }, Triple(
                        "Standard", showReflow && !showRaw && !advancedReflow
                    ) { if (!showReflow) nrToast() else setRf(false, false) }, Triple(
                        "Advanced", showReflow && advancedReflow
                    ) { if (!showReflow) nrToast() else setRf(false, true) })
            }

            "MARGINS" -> listOf(
                Triple("Margin -", false) { onMarginDelta(-4) },
                Triple("Reset", false) { onMarginDelta(-100) },
                Triple("Margin +", false) { onMarginDelta(4) })

            "SPACING" -> listOf(1.25f, 1.45f, 1.65f).map { s ->
                Triple(
                    "${s}x", lineSpacing == s
                ) { onSpacing(s) }
            }

            else -> emptyList()
        }
        val totalNodes = active.size + 1
        val angles =
            remember(totalNodes) { (0 until totalNodes).map { i -> if (totalNodes == 1) 165.0 else 165.0 - (i * (77.0 / (totalNodes - 1))) } }
        val baseR = if (totalNodes >= 6) 196f else if (totalNodes >= 4) 152f else 116f
        val radius = if (bigUi) baseR * 1.16f else baseR
        val vis = anim > 0.01f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer(alpha = if (vis) 1f else 0f),
            contentAlignment = fanAlign
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val hub = Offset(
                    if (leftHand) (hubSz / 2).toPx() else size.width - (hubSz / 2).toPx(),
                    size.height - (hubSz / 2).toPx()
                )
                val r = radius.dp.toPx() * anim
                val centers = angles.map { deg ->
                    val rad = Math.toRadians(if (leftHand) 180.0 - deg else deg)
                    Offset(hub.x + (cos(rad) * r).toFloat(), hub.y - (sin(rad) * r).toFloat())
                }
                centers.forEach { c -> drawLine(LeatherColors.LeatherDark, hub, c, 2.5.dp.toPx()) }
                val selIdx = active.indexOfFirst { it.name == tray }
                val target = if (selIdx >= 0) centers.getOrNull(selIdx + 1) else null
                val tr = trayTopRight
                if (expanded && opts.isNotEmpty() && tr != null && target != null) {
                    drawLine(LeatherColors.LeatherDark, tr, target, 3.dp.toPx())
                    drawLine(LeatherColors.GoldTan, tr, target, 1.2.dp.toPx())
                }
            }
            angles.forEachIndexed { idx, deg ->
                val rad = Math.toRadians(if (leftHand) 180.0 - deg else deg)
                val ox = (cos(rad) * radius * anim).dp + (if (leftHand) 8.dp else (-8).dp)
                val oy = (-sin(rad) * radius * anim).dp + (-8).dp
                if (idx == 0) FanNode(
                    Icons.Default.Settings, Modifier.offset(ox, oy), nodeSz, iconSz
                ) {
                    tray = "none"
                    onOpenGear()
                } else {
                    val sl = active[idx - 1]
                    FanNode(slotIcon(sl, ttsPlaying), Modifier.offset(ox, oy), nodeSz, iconSz) {
                        if (!expanded) return@FanNode
                        if (sl == FanSlot.VOICE) onTtsToggle() else if (sl == FanSlot.CONTRAST) onContrastToggle() else if (sl == FanSlot.BIG_UI) {
                            onBigUi(!bigUi)
                            android.widget.Toast.makeText(
                                ctx,
                                if (!bigUi) "Big UI" else "Small UI",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else if (sl == FanSlot.ORIENTATION) {
                            val nxt = (orientation + 1) % 3
                            onOrientation(nxt)
                            val lbl = when (nxt) {
                                1 -> "Portrait"
                                2 -> "Landscape"
                                else -> "Auto"
                            }
                            android.widget.Toast.makeText(
                                ctx, lbl, android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else tray = if (tray == sl.name) "none" else sl.name
                    }
                }
            }
        }
        if (expanded && opts.isNotEmpty()) {
            val trayTitle = active.firstOrNull { it.name == tray }?.label.orEmpty()
            FanSubMenuTray(
                opts,
                boxPos,
                { trayTopRight = it },
                Modifier.align(if (bigUi) (if (leftHand) Alignment.TopStart else Alignment.TopEnd) else (if (leftHand) Alignment.BottomEnd else Alignment.BottomStart)),
                bigUi,
                trayTitle,
                leftHand
            )
        }
        FanNode(
            if (expanded) Icons.Default.Close else Icons.Default.Menu, Modifier, hubSz, iconSz
        ) {
            if (expanded) tray = "none"
            onToggle()
        }
    }
}

private fun slotIcon(s: FanSlot, playing: Boolean): ImageVector = when (s) {
    FanSlot.THEME -> Icons.Default.Contrast
    FanSlot.MARGINS -> Icons.AutoMirrored.Filled.FormatIndentIncrease
    FanSlot.VOICE -> if (playing) Icons.Default.Stop else Icons.Default.RecordVoiceOver
    FanSlot.SPACING -> Icons.Default.FormatLineSpacing
    FanSlot.FONT -> Icons.Default.TextFields
    FanSlot.COMPARE -> Icons.AutoMirrored.Filled.CompareArrows
    FanSlot.CONTRAST -> Icons.Default.Tonality
    FanSlot.ORIENTATION -> Icons.Default.ScreenRotation
    FanSlot.BIG_UI -> Icons.Default.ZoomOutMap
}

@Composable
private fun FanNode(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    sz: Dp = 40.dp,
    icSz: Dp = 19.dp,
    onClick: (() -> Unit)?
) {
    Box(
        modifier
            .size(sz)
            .stitchedBox(LeatherColors.LeatherDark, 50.dp)
            .clip(CircleShape)
            .clickable(enabled = onClick != null, onClick = { onClick?.invoke() }),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = LeatherColors.GoldTan, modifier = Modifier.size(icSz)) }
}