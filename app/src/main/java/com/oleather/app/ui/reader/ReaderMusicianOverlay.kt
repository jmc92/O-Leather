package com.oleather.app.ui.reader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderMode
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox
import kotlinx.coroutines.delay

@Composable
internal fun BoxScope.ReaderMusicianOverlay(
    prefs: ReaderPrefs,
    onPrefs: (ReaderPrefs) -> Unit,
    page: Int,
    total: Int,
    onPage: (Int) -> Unit,
    listState: LazyListState,
    scrollState: ScrollState,
    searchOpen: Boolean,
    gearOpen: Boolean,
    titleAlpha: Float,
    onAutoEnd: (() -> Boolean)? = null
) {
    var musicianRolling by remember(prefs.musicianMode) { mutableStateOf(false) }
    val curPgState by rememberUpdatedState(page)
    val curTotState by rememberUpdatedState(total)
    val liveAutoEnd by rememberUpdatedState(onAutoEnd)
    LaunchedEffect(prefs.musicianMode, musicianRolling, prefs.musicianSpeed, prefs.mode) {
        var fitAcc = 0f
        var endTicks = 0
        var didScrollPg = false
        while (prefs.musicianMode && musicianRolling) {
            delay(16L)
            val step = prefs.musicianSpeed * 0.75f
            if (prefs.mode == ReaderMode.SCROLL) {
                if (listState.canScrollForward) {
                    listState.dispatchRawDelta(step)
                    endTicks = 0
                } else {
                    endTicks++
                    if (endTicks >= 60) {
                        if (liveAutoEnd?.invoke() == true) {
                            endTicks = 0
                            delay(180L)
                        } else musicianRolling = false
                    }
                }
            } else if (scrollState.maxValue > 4 && scrollState.canScrollForward) {
                scrollState.dispatchRawDelta(step)
                didScrollPg = true
                fitAcc = 0f
            } else if (liveAutoEnd != null || curPgState >= curTotState) {
                endTicks++
                if (endTicks >= 60) {
                    if (liveAutoEnd?.invoke() == true) {
                        endTicks = 0
                        didScrollPg = false
                        fitAcc = 0f
                        delay(180L)
                    } else musicianRolling = false
                }
            } else {
                endTicks = 0
                fitAcc += step
                val turnThresh = if (didScrollPg) 45f else 240f
                if (fitAcc >= turnThresh) {
                    fitAcc = 0f
                    didScrollPg = false
                    val targetPg = curPgState + 1
                    onPage(targetPg)
                    var waitMs = 0
                    while (waitMs < 300 && (curPgState != targetPg || scrollState.value > 0)) {
                        delay(20L)
                        waitMs += 20
                    }
                }
            }
        }
    }
    if (prefs.musicianMode && !searchOpen && !gearOpen) {
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = LeatherColors.sysTopDp + (if (prefs.titleBanner && titleAlpha > 0.01f) (if (prefs.bigUi) 52.dp else 44.dp) else 8.dp))
                .stitchedBox(LeatherColors.LeatherDark, 12.dp)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StitchedPill(
                if (musicianRolling) "Pause" else "Auto-Scroll",
                musicianRolling,
                { musicianRolling = !musicianRolling })
            StitchedPill(
                "-",
                false,
                { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed - 1).coerceIn(1, 10))) })
            Text(
                "Spd ${prefs.musicianSpeed}",
                color = LeatherColors.GoldTan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            StitchedPill(
                "+",
                false,
                { onPrefs(prefs.copy(musicianSpeed = (prefs.musicianSpeed + 1).coerceIn(1, 10))) })
        }
    }
}
