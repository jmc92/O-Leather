package com.oleather.app.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.oleather.app.ui.theme.LeatherColors

internal data class ReaderVisualFilters(
    val bg: Color, val textInk: Color, val sharpFilter: ColorFilter
)

@Composable
internal fun rememberReaderVisualFilters(prefs: ReaderPrefs, pageZoom: Float): ReaderVisualFilters {
    return remember(prefs.theme, prefs.contrastFix, prefs.font, pageZoom) {
        val bg = LeatherColors.pageBg(prefs.theme)
        val ink = LeatherColors.pageInk(prefs.theme)
        val sharpPct = 0.10f + ((pageZoom - 1f) / 3f).coerceIn(
            0f, 1f
        ) * 0.90f + (if (prefs.font.label == "Clear Type") 0.05f else 0f)
        val cGain = 1f + sharpPct * 0.42f
        val bBoost = if (prefs.contrastFix) 12.75f else 0f
        val fixMul = if (prefs.contrastFix) 1.28f else 1f
        val tGain = cGain * fixMul
        val tOff = 128f * (1f - tGain) + bBoost
        val sharpFilter = ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    tGain,
                    0f,
                    0f,
                    0f,
                    tOff,
                    0f,
                    tGain,
                    0f,
                    0f,
                    tOff,
                    0f,
                    0f,
                    tGain,
                    0f,
                    tOff,
                    0f,
                    0f,
                    0f,
                    1f,
                    0f
                )
            )
        )
        val textInk = if (prefs.contrastFix || prefs.font.label == "Clear Type") {
            val f = 1.28f
            val b = 0.05f
            Color(
                ((ink.red - 0.5f) * f + 0.5f + b).coerceIn(0f, 1f),
                ((ink.green - 0.5f) * f + 0.5f + b).coerceIn(0f, 1f),
                ((ink.blue - 0.5f) * f + 0.5f + b).coerceIn(0f, 1f),
                ink.alpha
            )
        } else ink
        ReaderVisualFilters(bg, textInk, sharpFilter)
    }
}
