package com.oleather.app.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.oleather.app.data.LibraryBackupManager
import com.oleather.app.ui.reader.PrefsStore
import com.oleather.app.ui.reader.ReaderPrefs
import com.oleather.app.ui.theme.CustomFontStore
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderFont
import com.oleather.app.ui.theme.ReaderMode
import com.oleather.app.ui.theme.ReaderTheme
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.UiSkin

@Composable
internal fun GearSettingsTab(
    prefs: ReaderPrefs,
    onPrefs: (ReaderPrefs) -> Unit,
    showReflow: Boolean,
    showTtsToggle: Boolean,
    showPageMode: Boolean = true,
    gSc: Float,
    onImportFont: () -> Unit,
    onBackupAll: () -> Unit,
    onRestoreAll: () -> Unit
) {
    val gCtx = LocalContext.current
    Text(
        "APPEARANCE",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    Text("Display Options", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "Title Banner",
            prefs.titleBanner,
            { onPrefs(prefs.copy(titleBanner = !prefs.titleBanner)) },
            Modifier.weight(1f)
        )
        StitchedPill(
            if (prefs.bigUi) "Big UI" else "Small UI",
            prefs.bigUi,
            { onPrefs(prefs.copy(bigUi = !prefs.bigUi)) },
            Modifier.weight(1f)
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "Camera Cutout", prefs.cameraCutout, {
                val nxt = !prefs.cameraCutout
                LeatherColors.cameraCutout = nxt
                gCtx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE)
                    .edit { putBoolean("camcutout", nxt) }
                onPrefs(prefs.copy(cameraCutout = nxt))
            }, Modifier.weight(1f)
        )
        StitchedPill(
            if (prefs.leftHandUi) "Left Hand UI" else "Right Hand UI",
            prefs.leftHandUi,
            { onPrefs(prefs.copy(leftHandUi = !prefs.leftHandUi)) },
            Modifier.weight(1f)
        )
    }
    Text("UI Skin", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        UiSkin.entries.forEach { sk ->
            StitchedPill(sk.label, prefs.uiSkin == sk, {
                LeatherColors.activeSkin = sk
                gCtx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE)
                    .edit { putString("uiskin", sk.name) }
                onPrefs(prefs.copy(uiSkin = sk))
            }, Modifier.weight(1f))
        }
    }
    Text(
        "PAGE BACKGROUND",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            ReaderTheme.LIGHT, ReaderTheme.SEPIA, ReaderTheme.NEWS, ReaderTheme.DARK
        ).forEach { th ->
            val lbl = th.name.lowercase().replaceFirstChar { it.uppercase() }
            StitchedPill(
                lbl, prefs.theme == th, { onPrefs(prefs.copy(theme = th)) }, Modifier.weight(1f)
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "Antique",
            prefs.theme == ReaderTheme.ANTIQUE,
            { onPrefs(prefs.copy(theme = ReaderTheme.ANTIQUE)) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "Clear",
            prefs.theme == ReaderTheme.CLEAR,
            { onPrefs(prefs.copy(theme = ReaderTheme.CLEAR)) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "Ui Skin",
            prefs.theme == ReaderTheme.UI_SKIN,
            { onPrefs(prefs.copy(theme = ReaderTheme.UI_SKIN)) },
            Modifier.weight(1f)
        )
    }
    StitchedPill(
        "Revert",
        prefs.theme == ReaderTheme.ORIGINAL,
        { onPrefs(prefs.copy(theme = ReaderTheme.ORIGINAL, fontColorArgb = 0, linkColorArgb = 0)) },
        Modifier.fillMaxWidth()
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "Contrast Fix",
            prefs.contrastFix,
            { onPrefs(prefs.copy(contrastFix = !prefs.contrastFix)) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "Fill Screen",
            prefs.dynamicFill,
            { onPrefs(prefs.copy(dynamicFill = !prefs.dynamicFill)) },
            Modifier.weight(1f)
        )
    }
    StitchedPill(
        "Edge Brightness",
        prefs.edgeBrightness,
        { onPrefs(prefs.copy(edgeBrightness = !prefs.edgeBrightness)) },
        Modifier.fillMaxWidth()
    )
    Text(
        "TYPOGRAPHY",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    Text("Font Family", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    val fOrd = listOf(
        "Clear Type", "Sans", "Mono", "Serif", "Cursive", "Custom"
    ).mapNotNull { lbl -> ReaderFont.entries.firstOrNull { it.label == lbl } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fOrd.take(3).forEach { f ->
            StitchedPill(
                f.label, prefs.font == f, {
                    onPrefs(
                        prefs.copy(
                            font = f,
                            fontSize = if (f != ReaderFont.CLEAR && prefs.fontSize > 36f) 36f else prefs.fontSize
                        )
                    )
                }, Modifier.weight(1f)
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fOrd.drop(3).forEach { f ->
            StitchedPill(
                f.label, prefs.font == f, {
                    onPrefs(
                        prefs.copy(
                            font = f,
                            fontSize = if (f != ReaderFont.CLEAR && prefs.fontSize > 36f) 36f else prefs.fontSize
                        )
                    )
                }, Modifier.weight(1f)
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "+ Import Custom Font",
            prefs.font == ReaderFont.CUSTOM && CustomFontStore.hasCustom,
            onImportFont,
            Modifier.weight(1f)
        )
        StitchedPill("Reset", CustomFontStore.hasCustom || prefs.font == ReaderFont.CUSTOM, {
            CustomFontStore.reset(gCtx)
            if (prefs.font == ReaderFont.CUSTOM) onPrefs(prefs.copy(font = ReaderFont.SERIF))
            Toast.makeText(gCtx, "Custom font reset", Toast.LENGTH_SHORT).show()
        })
    }
    val fCols = listOf(
        0 to Color.Transparent,
        0xFF1A1A1A.toInt() to Color(0xFF1A1A1A),
        0xFF2B2118.toInt() to Color(0xFF2B2118),
        0xFFF3E7D3.toInt() to Color(0xFFF3E7D3),
        0xFFD9BE8C.toInt() to Color(0xFFD9BE8C),
        0xFF983240.toInt() to Color(0xFF983240),
        0xFFFFB6C1.toInt() to Color(0xFFFFB6C1),
        0xFF1B5E91.toInt() to Color(0xFF1B5E91),
        0xFF2E6F40.toInt() to Color(0xFF2E6F40),
        0xFF9E2A2B.toInt() to Color(0xFF9E2A2B)
    )
    Text("Font Color", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        fCols.forEach { (argb, col) ->
            if (argb == 0) {
                StitchedPill(
                    "Auto", prefs.fontColorArgb == 0, { onPrefs(prefs.copy(fontColorArgb = 0)) })
            } else {
                Box(
                    Modifier
                        .size((28f * gSc).dp)
                        .background(col, CircleShape)
                        .border(
                            if (prefs.fontColorArgb == argb) 2.5.dp else 1.dp,
                            if (prefs.fontColorArgb == argb) LeatherColors.GoldTan else Color.White.copy(
                                alpha = 0.55f
                            ),
                            CircleShape
                        )
                        .clickable { onPrefs(prefs.copy(fontColorArgb = argb)) })
            }
        }
    }
    val lCols = listOf(
        0 to Color.Transparent,
        0xFF1B5E91.toInt() to Color(0xFF1B5E91),
        0xFF78C2FF.toInt() to Color(0xFF78C2FF),
        0xFF983240.toInt() to Color(0xFF983240),
        0xFFFFB6C1.toInt() to Color(0xFFFFB6C1),
        0xFFD9BE8C.toInt() to Color(0xFFD9BE8C),
        0xFF2E8B57.toInt() to Color(0xFF2E8B57),
        0xFFE06D53.toInt() to Color(0xFFE06D53),
        0xFF8A5CF6.toInt() to Color(0xFF8A5CF6)
    )
    Text("Link Color", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lCols.forEach { (argb, col) ->
            if (argb == 0) {
                StitchedPill(
                    "Auto", prefs.linkColorArgb == 0, { onPrefs(prefs.copy(linkColorArgb = 0)) })
            } else {
                Box(
                    Modifier
                        .size((28f * gSc).dp)
                        .background(col, CircleShape)
                        .border(
                            if (prefs.linkColorArgb == argb) 2.5.dp else 1.dp,
                            if (prefs.linkColorArgb == argb) LeatherColors.GoldTan else Color.White.copy(
                                alpha = 0.55f
                            ),
                            CircleShape
                        )
                        .clickable { onPrefs(prefs.copy(linkColorArgb = argb)) })
            }
        }
    }
    Text("Text Size", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StitchedPill(
            "-",
            false,
            { onPrefs(prefs.copy(fontSize = (prefs.fontSize - 2f).coerceAtLeast(12f))) })
        Text(
            "${prefs.fontSize.toInt()}sp",
            color = Color.White,
            fontSize = (13f * gSc).sp,
            fontWeight = FontWeight.Bold
        )
        StitchedPill(
            "+",
            false,
            { onPrefs(prefs.copy(fontSize = (prefs.fontSize + 2f).coerceAtMost(if (prefs.font == ReaderFont.CLEAR) 38f else 36f))) })
        StitchedPill(
            "Reset to Default (18sp)",
            prefs.fontSize != 18f,
            { onPrefs(prefs.copy(fontSize = 18f)) })
    }
    Text("Line Spacing", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1.25f, 1.45f, 1.65f).forEach { s ->
            StitchedPill(
                "${s}x", prefs.lineSpacing == s, { onPrefs(prefs.copy(lineSpacing = s)) })
        }
    }
    Text(
        "PAGE LAYOUT",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    StitchedPill(
        "Per-Book Settings: " + (if (prefs.perBookPrefs) "ON" else "OFF"), prefs.perBookPrefs, {
            onPrefs(
                if (!prefs.perBookPrefs) prefs.copy(perBookPrefs = true) else PrefsStore.load(gCtx)
                    .copy(perBookPrefs = false)
            )
        }, Modifier.fillMaxWidth()
    )
    if (showPageMode) {
        Text("Reading Mode", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReaderMode.entries.forEach { m ->
                StitchedPill(
                    m.label, prefs.mode == m, { onPrefs(prefs.copy(mode = m)) }, Modifier.weight(1f)
                )
            }
            StitchedPill(
                "2-Column",
                prefs.twoColumn,
                { onPrefs(prefs.copy(twoColumn = !prefs.twoColumn)) },
                Modifier.weight(1f)
            )
        }
    }
    Text(
        "Page Margins & Centering",
        color = Color.White.copy(alpha = 0.85f),
        fontSize = (12f * gSc).sp
    )
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StitchedPill(
            "Margin -", false, {
                onPrefs(
                    prefs.copy(
                        marginDp = (prefs.marginDp - 4).coerceIn(6, 48), dynamicFill = false
                    )
                )
            }, Modifier.weight(1f)
        )
        StitchedPill(
            "${prefs.marginDp}dp", prefs.marginDp != 14, { onPrefs(prefs.copy(marginDp = 14)) })
        StitchedPill(
            "Margin +", false, {
                onPrefs(
                    prefs.copy(
                        marginDp = (prefs.marginDp + 4).coerceIn(6, 48), dynamicFill = false
                    )
                )
            }, Modifier.weight(1f)
        )
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StitchedPill(
            "Center -",
            false,
            { onPrefs(prefs.copy(centerOffsetDp = (prefs.centerOffsetDp - 4).coerceIn(-40, 40))) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "${prefs.centerOffsetDp}dp",
            prefs.centerOffsetDp != 0,
            { onPrefs(prefs.copy(centerOffsetDp = 0)) })
        StitchedPill(
            "Center +",
            false,
            { onPrefs(prefs.copy(centerOffsetDp = (prefs.centerOffsetDp + 4).coerceIn(-40, 40))) },
            Modifier.weight(1f)
        )
    }
    Text("Screen Orientation", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "Auto", 1 to "Portrait", 2 to "Landscape").forEach { (id, lbl) ->
            StitchedPill(
                lbl, prefs.orientation == id, { onPrefs(prefs.copy(orientation = id)) })
        }
    }
    Text("Reflow Mode", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    val nrToast = {
        Toast.makeText(
            gCtx,
            if (!showTtsToggle) "No book loaded" else "Reflow is unnecessary on this file type",
            Toast.LENGTH_SHORT
        ).show()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val setRf =
            { r: Boolean, a: Boolean -> onPrefs(prefs.copy(beforeReflow = r, advancedReflow = a)) }
        StitchedPill(
            "No Reflow",
            showReflow && prefs.beforeReflow && !prefs.advancedReflow,
            { if (!showReflow) nrToast() else setRf(true, false) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "Standard Reflow",
            showReflow && !prefs.beforeReflow && !prefs.advancedReflow,
            { if (!showReflow) nrToast() else setRf(false, false) },
            Modifier.weight(1.2f)
        )
    }
    StitchedPill(
        "Advanced Reflow", showReflow && prefs.advancedReflow, {
            if (!showReflow) nrToast() else onPrefs(
                prefs.copy(
                    beforeReflow = false, advancedReflow = true
                )
            )
        }, Modifier.fillMaxWidth()
    )
    Text(
        "BEHAVIOR & MISC",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "Musician's Mode",
            prefs.musicianMode,
            { onPrefs(prefs.copy(musicianMode = !prefs.musicianMode)) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "Keep Awake",
            prefs.keepAwake,
            { onPrefs(prefs.copy(keepAwake = !prefs.keepAwake)) },
            Modifier.weight(1f)
        )
    }
    if (prefs.musicianMode) Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StitchedPill(
            "Speed -",
            false,
            { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed - 1).coerceIn(1, 10))) },
            Modifier.weight(1f)
        )
        StitchedPill(
            "Spd ${prefs.musicianSpeed}",
            prefs.musicianSpeed != 3,
            { onPrefs(prefs.copy(musicianSpeed = 3)) })
        StitchedPill(
            "Speed +",
            false,
            { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed + 1).coerceIn(1, 10))) },
            Modifier.weight(1f)
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill(
            "Auto-Hide Interface",
            prefs.autoHideUi,
            { onPrefs(prefs.copy(autoHideUi = !prefs.autoHideUi)) },
            Modifier.weight(1f)
        )
        StitchedPill("High Resolution", prefs.highRes, {
            val nxt = !prefs.highRes
            if (nxt) Toast.makeText(gCtx, "Potentially uses alot of ram", Toast.LENGTH_LONG).show()
            onPrefs(prefs.copy(highRes = nxt))
        }, Modifier.weight(1f))
    }
    Text(
        "BACKUP LIBRARY",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StitchedPill("Backup All", false, onBackupAll, Modifier.weight(1f))
        StitchedPill("Restore All", false, onRestoreAll, Modifier.weight(1f))
        StitchedPill(
            "Export Backup",
            false,
            { LibraryBackupManager.openGoogleDrive(gCtx) },
            Modifier.weight(1.12f)
        )
    }
    StitchedPill(
        "Auto-Backup Session (OBooks): " + (if (prefs.autoBackup) "ON" else "OFF"),
        prefs.autoBackup,
        { onPrefs(prefs.copy(autoBackup = !prefs.autoBackup)) },
        Modifier.fillMaxWidth()
    )
}
