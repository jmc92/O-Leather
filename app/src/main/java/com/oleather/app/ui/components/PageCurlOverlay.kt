package com.oleather.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun PageCurlOverlay(
    dragX: Float,
    modifier: Modifier = Modifier,
    paperColor: Color = Color(0xFFEADBC4),
    isNews: Boolean = false,
    dragStartY: Float = 0.5f
) {
    Canvas(modifier.fillMaxSize()) {
        if (abs(dragX) < 4f) return@Canvas
        val w = size.width
        val h = size.height
        if (paperColor.alpha < 0.1f) {
            val p2 = (abs(dragX) / (w * 0.85f)).coerceIn(0f, 1f)
            val fx2 = if (dragX < 0f) w * (1f - p2) else w * p2
            val fw2 = (w * 0.14f * sin(p2 * Math.PI)).toFloat().coerceAtLeast(8f)
            val fl2 = if (dragX < 0f) fx2 else (fx2 - fw2).coerceAtLeast(0f)
            val fr2 = if (dragX < 0f) (fx2 + fw2).coerceAtMost(w) else fx2
            if (fr2 > fl2) drawRect(
                Brush.horizontalGradient(
                    listOf(
                        Color(0x55000000), Color(0x22FFFFFF), Color(0x55000000)
                    ), fl2, fr2
                ), Offset(fl2, 0f), Size(fr2 - fl2, h)
            )
            return@Canvas
        }
        val prog = (abs(dragX) / (w * 0.85f)).coerceIn(0f, 1f)
        val toLeft = dragX < 0f
        val foldX = if (toLeft) w * (1f - prog) else w * prog
        // Tilt the fold line based on vertical touch position so top/bottom drags curl naturally from that corner
        val sf = when {
            dragStartY < 0.45f -> -((0.45f - dragStartY) / 0.45f).coerceIn(0f, 1f)
            dragStartY > 0.55f -> ((dragStartY - 0.55f) / 0.45f).coerceIn(0f, 1f)
            else -> 0f
        }
        val hs = w * 0.14f * sin(prog * Math.PI).toFloat() * sf
        val topX = (foldX + if (toLeft) hs else -hs).coerceIn(0f, w)
        val botX = (foldX + if (toLeft) -hs else hs).coerceIn(0f, w)
        val flapW = (w * 0.18f * sin(prog * Math.PI)).toFloat().coerceAtLeast(10f)
        val shPath = Path().apply {
            if (toLeft) {
                moveTo(topX, 0f)
                lineTo((topX + flapW).coerceAtMost(w), 0f)
                lineTo((botX + flapW).coerceAtMost(w), h)
                lineTo(botX, h)
            } else {
                moveTo((topX - flapW).coerceAtLeast(0f), 0f)
                lineTo(topX, 0f)
                lineTo(botX, h)
                lineTo((botX - flapW).coerceAtLeast(0f), h)
            }
            close()
        }
        val shStart = (minOf(topX, botX) - (if (toLeft) 0f else flapW)).coerceAtLeast(0f)
        val shEnd = (maxOf(topX, botX) + (if (toLeft) flapW else 0f)).coerceAtLeast(shStart + 1f)
        drawPath(
            shPath, Brush.horizontalGradient(
                if (toLeft) listOf(
                    Color(0x6E000000), Color(0x22000000), Color.Transparent
                ) else listOf(Color.Transparent, Color(0x22000000), Color(0x6E000000)),
                shStart,
                shEnd
            )
        )
        val flapPath = Path().apply {
            moveTo((topX - flapW * 1.15f).coerceAtLeast(0f), 0f)
            lineTo(topX, 0f)
            lineTo(botX, h)
            lineTo((botX - flapW * 0.85f).coerceAtLeast(0f), h)
            close()
        }
        drawPath(flapPath, if (paperColor.alpha < 0.5f) Color(0xFFFDFDFD) else paperColor)
        val hiCol = if (isNews) Color(0x78C8CAC4) else Color(0x78E6D2B5)
        val edgeCol = if (isNews) Color(0x884E504C) else Color(0x885C4128)
        val flStart = (minOf(topX, botX) - flapW * 1.15f).coerceAtLeast(0f)
        val flEnd = maxOf(topX, botX).coerceAtLeast(flStart + 1f)
        drawPath(
            flapPath,
            Brush.horizontalGradient(listOf(hiCol, Color.Transparent, edgeCol), flStart, flEnd)
        )
    }
}