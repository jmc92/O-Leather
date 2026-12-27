package com.oleather.app.ui.components

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.ui.reader.ReaderPrefs
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import java.util.Locale

@Composable
internal fun GearTtsTab(
    prefs: ReaderPrefs,
    onPrefs: (ReaderPrefs) -> Unit,
    ttsPlaying: Boolean,
    onTtsToggle: () -> Unit,
    ttsVoices: List<String>,
    ttsEngines: List<Pair<String, String>>,
    ttsEnginePkg: String,
    onTtsEngine: (String) -> Unit,
    showTtsToggle: Boolean,
    gSc: Float
) {
    val gCtx = LocalContext.current
    Text(
        "TEXT-TO-SPEECH PLAYBACK",
        color = LeatherColors.GoldTan,
        fontSize = (12f * gSc).sp,
        fontWeight = FontWeight.Bold
    )
    if (showTtsToggle) {
        StitchedPill(
            if (ttsPlaying) "Stop Reading Aloud" else "Start Reading Aloud",
            ttsPlaying,
            onTtsToggle,
            Modifier.fillMaxWidth()
        )
    }
    StitchedPill(
        "Auto-Advance Pages: " + (if (prefs.ttsAutoTurn) "ON" else "OFF"),
        prefs.ttsAutoTurn,
        { onPrefs(prefs.copy(ttsAutoTurn = !prefs.ttsAutoTurn)) },
        Modifier.fillMaxWidth()
    )
    StitchedPill(
        "Background Audio: " + (if (prefs.ttsBgService) "ON" else "OFF"),
        prefs.ttsBgService,
        { onPrefs(prefs.copy(ttsBgService = !prefs.ttsBgService)) },
        Modifier.fillMaxWidth()
    )
    if (ttsEngines.size > 1) {
        Text("TTS Engine", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ttsEngines.forEach { (pkg, lbl) ->
                StitchedPill(
                    lbl.substringBefore(" ").take(14),
                    ttsEnginePkg == pkg || (ttsEnginePkg.isEmpty() && pkg.contains("google", true)),
                    { onTtsEngine(pkg) })
            }
        }
    }
    StitchedPill(
        "Install / Switch System TTS Voices", false, {
            runCatching {
                gCtx.startActivity(
                    Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }, Modifier.fillMaxWidth()
    )
    Text("Speech Speed", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StitchedPill(
            "Slower",
            false,
            { onPrefs(prefs.copy(ttsRate = (prefs.ttsRate - 0.15f).coerceIn(0.5f, 2.0f))) },
            Modifier.weight(1f)
        )
        StitchedPill(
            String.format(Locale.US, "%.2fx", prefs.ttsRate),
            prefs.ttsRate != 1.0f,
            { onPrefs(prefs.copy(ttsRate = 1.0f)) })
        StitchedPill(
            "Faster",
            false,
            { onPrefs(prefs.copy(ttsRate = (prefs.ttsRate + 0.15f).coerceIn(0.5f, 2.0f))) },
            Modifier.weight(1f)
        )
    }
    Text("Voice Pitch", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StitchedPill(
            "Lower",
            false,
            { onPrefs(prefs.copy(ttsPitch = (prefs.ttsPitch - 0.1f).coerceIn(0.7f, 1.3f))) },
            Modifier.weight(1f)
        )
        StitchedPill(
            String.format(Locale.US, "%.2fx", prefs.ttsPitch),
            prefs.ttsPitch != 1.0f,
            { onPrefs(prefs.copy(ttsPitch = 1.0f)) })
        StitchedPill(
            "Higher",
            false,
            { onPrefs(prefs.copy(ttsPitch = (prefs.ttsPitch + 0.1f).coerceIn(0.7f, 1.3f))) },
            Modifier.weight(1f)
        )
    }
    var femOn by remember { mutableStateOf(false) }
    var malOn by remember { mutableStateOf(false) }
    var selCountry by remember { mutableStateOf("EN") }
    var countryMenu by remember { mutableStateOf(false) }
    val fKeys = setOf("female", "woman", "sfg", "tpc", "iol", "fis", "gba", "gbd", "wba", "wbc")
    val mKeys = setOf("male", "man", "iom", "tpd", "gbb", "gbc", "wbb", "wbd")
    val isFem = { s: String -> s.lowercase().split('-', '_', ' ').any { it in fKeys } }
    val isMal = { s: String -> s.lowercase().split('-', '_', ' ').any { it in mKeys } }
    val regCode = { s: String ->
        val pts = s.split('-', '_')
        if (pts.size >= 2 && pts[1].length == 2) (pts[0] + "-" + pts[1]).uppercase() else pts[0].uppercase()
    }
    val countries =
        (listOf("EN", "ALL") + ttsVoices.map { regCode(it) }.distinct().sorted()).distinct()
    Text("Voice Filter", color = Color.White.copy(alpha = 0.85f), fontSize = (12f * gSc).sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1.35f)) {
            StitchedPill(
                "Country: " + selCountry + " \u25BC",
                selCountry != "ALL",
                { countryMenu = true },
                Modifier.fillMaxWidth()
            )
            DropdownMenu(
                expanded = countryMenu,
                onDismissRequest = { countryMenu = false },
                modifier = Modifier.background(LeatherColors.LeatherDark)
            ) {
                countries.forEach { cc ->
                    DropdownMenuItem(text = {
                        Text(
                            if (cc == "EN") "English (EN)" else if (cc == "ALL") "All Countries" else cc,
                            color = if (selCountry == cc) LeatherColors.GoldTan else Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }, onClick = {
                        selCountry = cc
                        countryMenu = false
                    })
                }
            }
        }
        StitchedPill("Female", femOn, {
            femOn = !femOn
            if (femOn && !malOn) {
                val fv = ttsVoices.firstOrNull {
                    isFem(it) && (selCountry == "ALL" || regCode(it).startsWith(selCountry))
                }
                if (fv != null) onPrefs(prefs.copy(ttsVoiceName = fv)) else onPrefs(
                    prefs.copy(
                        ttsPitch = 1.08f
                    )
                )
            }
        }, Modifier.weight(1f))
        StitchedPill("Male", malOn, {
            malOn = !malOn
            if (malOn && !femOn) {
                val mv = ttsVoices.firstOrNull {
                    isMal(it) && (selCountry == "ALL" || regCode(it).startsWith(selCountry))
                }
                if (mv != null) onPrefs(prefs.copy(ttsVoiceName = mv)) else onPrefs(
                    prefs.copy(
                        ttsPitch = 0.88f
                    )
                )
            }
        }, Modifier.weight(1f))
    }
    val byCountry = ttsVoices.filter { selCountry == "ALL" || regCode(it).startsWith(selCountry) }
        .ifEmpty { ttsVoices }
    val shownVoices = when {
        femOn && !malOn -> byCountry.filter { isFem(it) }.ifEmpty { byCountry }
        malOn && !femOn -> byCountry.filter { isMal(it) }.ifEmpty { byCountry }
        else -> byCountry
    }
    if (shownVoices.isNotEmpty()) {
        Text(
            "System Voice (${shownVoices.size})",
            color = LeatherColors.GoldTan,
            fontSize = (12f * gSc).sp,
            fontWeight = FontWeight.Bold
        )
        shownVoices.take(20).forEachIndexed { vi, vn ->
            val gTag = when {
                isFem(vn) -> " [F]"
                isMal(vn) -> " [M]"
                else -> ""
            }
            val cleanV = vn.removeSuffix("-local").replace("-x-", " ").uppercase() + gTag
            StitchedPill(
                "Voice ${vi + 1}: $cleanV",
                prefs.ttsVoiceName == vn,
                { onPrefs(prefs.copy(ttsVoiceName = vn)) },
                Modifier.fillMaxWidth()
            )
        }
    }
}
