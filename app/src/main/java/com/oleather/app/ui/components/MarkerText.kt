package com.oleather.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.engine.RichSpan
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
fun MarkerText(
    text: String,
    annotations: List<AnnotationEntity>,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontWeight: FontWeight,
    fontFamily: FontFamily,
    textAlign: TextAlign,
    modifier: Modifier = Modifier,
    searchQuery: String = "",
    richSpans: List<RichSpan> = emptyList(),
    allSelected: Boolean = false,
    spokenText: String = "",
    letterSpacing: TextUnit = TextUnit.Unspecified,
    linkColor: Color = Color(0xFF1B5E91),
    onJump: ((Int) -> Unit)? = null
) {
    val toolbar = androidx.compose.ui.platform.LocalTextToolbar.current
    var touching by remember { mutableStateOf(false) }
    var heldSpoken by remember { mutableStateOf(spokenText) }
    if (!touching && toolbar.status != androidx.compose.ui.platform.TextToolbarStatus.Shown) heldSpoken =
        spokenText
    val effSpoken = heldSpoken
    var lay by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val touchMod = Modifier.pointerInput(text) {
        awaitPointerEventScope {
            while (true) {
                val ev =
                    awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                val pressed = ev.changes.firstOrNull { it.pressed }
                touching = pressed != null
                if (pressed != null) {
                    lay?.let { l ->
                        val off = l.getOffsetForPosition(pressed.position).coerceIn(0, text.length)
                        var s0 = off
                        while (s0 > 0 && text[s0 - 1] != '.' && text[s0 - 1] != '!' && text[s0 - 1] != '?' && text[s0 - 1] != '\n') s0--
                        var e0 = off
                        while (e0 < text.length && text[e0] != '.' && text[e0] != '!' && text[e0] != '?' && text[e0] != '\n') e0++
                        val sn = text.substring(s0, e0).trim()
                        if (sn.length >= 3) com.oleather.app.engine.TtsPlaybackService.lastTouchedSentence =
                            sn
                    }
                }
            }
        }
    }
    val q = searchQuery.trim()
    if (annotations.isEmpty() && q.isEmpty() && richSpans.isEmpty() && !allSelected && effSpoken.isBlank()) {
        Text(
            text,
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            letterSpacing = letterSpacing,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign,
            onTextLayout = { lay = it },
            modifier = modifier.then(touchMod)
        )
        return
    }
    val styled = buildAnnotatedString {
        append(text)
        if (letterSpacing != TextUnit.Unspecified && text.isNotEmpty()) addStyle(
            SpanStyle(
                letterSpacing = letterSpacing
            ), 0, text.length
        )
        if (allSelected && text.isNotEmpty()) addStyle(
            SpanStyle(
                background = Color(0xFF4A78B8).copy(
                    alpha = 0.35f
                )
            ), 0, text.length
        )
        for (rs in richSpans) {
            val s = rs.start.coerceIn(0, text.length)
            val e = rs.end.coerceIn(0, text.length)
            if (e <= s) continue
            addStyle(
                SpanStyle(
                    color = if (rs.linkPage != null) linkColor else Color.Unspecified,
                    fontWeight = if (rs.bold || rs.linkPage != null) FontWeight.Bold else null,
                    fontStyle = if (rs.italic) FontStyle.Italic else null,
                    textDecoration = if (rs.underline || rs.linkPage != null) TextDecoration.Underline else null,
                    fontFamily = if (rs.code) FontFamily.Monospace else null,
                    background = if (rs.code) color.copy(alpha = 0.10f) else Color.Unspecified
                ), s, e
            )
        }
        for (ann in annotations) {
            val k = ann.selectedText.trim()
            if (k.length < 2) continue
            var from = 0
            while (from < text.length) {
                val idx = text.indexOf(k, from, ignoreCase = true)
                if (idx < 0) break
                addStyle(
                    SpanStyle(background = Color(ann.colorArgb).copy(alpha = 0.45f)),
                    idx,
                    idx + k.length
                )
                from = idx + k.length
            }
        }
        if (q.isNotEmpty()) {
            var from = 0
            while (from < text.length) {
                val idx = text.indexOf(q, from, ignoreCase = true)
                if (idx < 0) break
                addStyle(
                    SpanStyle(
                        background = if (color.luminance() < 0.45f) Color(0xFFBDBDBD) else Color.White,
                        color = Color(0xFF14110E)
                    ), idx, idx + q.length
                )
                from = idx + q.length
            }
        }
        val parts = effSpoken.split('\u0000')
        val spk = parts[0].trim()
        val wS = parts.getOrNull(1)?.toIntOrNull() ?: -1
        val wE = parts.getOrNull(2)?.toIntOrNull() ?: -1
        if (spk.length >= 2) {
            val leadTrim = parts[0].indexOf(spk).coerceAtLeast(0)
            var from = 0
            while (from < text.length) {
                val idx = text.indexOf(spk, from, ignoreCase = true)
                if (idx < 0) break
                addStyle(
                    SpanStyle(background = LeatherColors.GoldTan.copy(alpha = 0.22f)),
                    idx,
                    idx + spk.length
                )
                if (wE > wS && wS >= leadTrim) {
                    val ws = (idx + wS - leadTrim).coerceIn(idx, idx + spk.length)
                    val we = (idx + wE - leadTrim).coerceIn(ws, idx + spk.length)
                    if (we > ws) addStyle(
                        SpanStyle(
                            background = LeatherColors.GoldTan.copy(alpha = 0.68f),
                            fontWeight = FontWeight.Bold
                        ), ws, we
                    )
                }
                from = idx + spk.length
            }
        }
    }
    val linkSpans = remember(richSpans) { richSpans.filter { it.linkPage != null } }
    val tapMod =
        if (onJump != null && linkSpans.isNotEmpty()) modifier.pointerInput(text, linkSpans) {
            awaitEachGesture {
                val d = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                )
                val u =
                    waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (u != null && (u.position - d.position).getDistance() < 24f) {
                    val l = lay ?: return@awaitEachGesture
                    val pad = 1.dp.toPx()
                    val off = l.getOffsetForPosition(u.position)
                    val hit = linkSpans.firstOrNull { off in it.start until it.end }?.linkPage
                        ?: linkSpans.firstOrNull { sp ->
                            val s0 = sp.start.coerceIn(0, text.length)
                            val e0 = sp.end.coerceAtMost(text.length)
                            if (e0 <= s0) false else {
                                val l0 = l.getLineForOffset(s0)
                                val l1 = l.getLineForOffset((e0 - 1).coerceAtLeast(s0))
                                (l0..l1).any { ln ->
                                    u.position.y in (l.getLineTop(ln) - pad)..(l.getLineBottom(
                                        ln
                                    ) + pad)
                                } && (s0 until e0).any { ci ->
                                    l.getBoundingBox(ci).inflate(pad).contains(u.position)
                                }
                            }
                        }?.linkPage
                    if (hit != null) {
                        u.consume()
                        onJump(hit)
                    }
                }
            }
        } else modifier
    Text(
        styled,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        textAlign = textAlign,
        onTextLayout = { lay = it },
        modifier = tapMod.then(touchMod)
    )
}

@Composable
fun MarkerColorPickerDialog(current: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val initHsv = remember(current) {
        FloatArray(3).also {
            android.graphics.Color.colorToHSV(
                current.toInt(), it
            )
        }
    }
    var hue by remember(current) { mutableFloatStateOf(initHsv[0]) }
    var tone by remember(current) { mutableFloatStateOf(0.55f) }
    var sel by remember(current) { mutableLongStateOf(current) }
    fun recompute(h: Float, t: Float): Long {
        val sat = when {
            t < 0.5f -> 1f
            t < 0.82f -> (1f - (t - 0.5f) / 0.32f * 0.65f)
            else -> 0.35f
        }
        val valB = if (t < 0.5f) (0.25f + t / 0.5f * 0.75f) else 1f
        val alp =
            if (t > 0.80f) (255 - ((t - 0.80f) / 0.20f * 190f).toInt()).coerceIn(60, 255) else 255
        val rgb = android.graphics.Color.HSVToColor(alp, floatArrayOf(h, sat, valB))
        return rgb.toLong() and 0xFFFFFFFFL
    }

    val colors =
        listOf(0xFFFFEB3BL, 0xFFA5D6A7L, 0xFF90CAF9L, 0xFFF48FB1L, 0xFFFFCC80L, 0xFFCE93D8L)
    val rainbow = listOf(
        Color(0xFFFF1744),
        Color(0xFFFFEA00),
        Color(0xFF00E676),
        Color(0xFF00E5FF),
        Color(0xFF2979FF),
        Color(0xFFD500F9),
        Color(0xFFFF1744)
    )
    val pureHue = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val darkHue = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 0.22f)))
    val tintHue = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.35f, 1f)))
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Marker Color", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                colors.forEach { c ->
                    Box(
                        Modifier
                            .size(32.dp)
                            .background(Color(c), CircleShape)
                            .border(
                                if (sel == c) 2.dp else 1.dp,
                                if (sel == c) Color.White else Color.Black,
                                CircleShape
                            )
                            .clickable {
                                sel = c
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(c.toInt(), hsv)
                                hue = hsv[0]
                                tone = 0.55f
                            })
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(Color(sel), CircleShape)
                        .border(2.dp, LeatherColors.GoldTan, CircleShape)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ColorGradSlider(hue / 360f, rainbow) { f ->
                        hue = (f * 360f).coerceIn(0f, 359.9f)
                        sel = recompute(hue, tone)
                    }
                    ColorGradSlider(
                        tone, listOf(darkHue, pureHue, tintHue, tintHue.copy(alpha = 0.25f))
                    ) { f ->
                        tone = f
                        sel = recompute(hue, tone)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                StitchedPill("Cancel", false, onDismiss)
                StitchedPill("Apply", true, { onPick(sel) })
            }
        }
    }
}

@Composable
private fun ColorGradSlider(frac: Float, stops: List<Color>, onFrac: (Float) -> Unit) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onFrac((down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        onFrac((ch.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                }
            }, contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(stops), CircleShape
                )
                .border(1.dp, LeatherColors.StitchCream.copy(alpha = 0.7f), CircleShape)
        )
        val xOff = ((this.maxWidth - 20.dp) * frac.coerceIn(0f, 1f))
        Box(
            Modifier
                .offset(x = xOff)
                .size(20.dp)
                .background(LeatherColors.LeatherDark, CircleShape)
                .border(2.dp, LeatherColors.GoldTan, CircleShape)
        )
    }
}