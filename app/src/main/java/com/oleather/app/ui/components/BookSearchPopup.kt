package com.oleather.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.engine.SearchHit
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
fun BookSearchPopup(
    visible: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    searching: Boolean,
    hits: List<SearchHit>,
    activeIdx: Int,
    onFindNext: () -> Unit,
    onSelectHit: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    bigUi: Boolean = false
) {
    if (!visible) return
    var tab by remember { mutableIntStateOf(0) }
    var collapsed by remember(visible) { mutableStateOf(false) }
    var searchedQ by remember(visible) { mutableStateOf("") }
    val runGo: () -> Unit = {
        searchedQ = query.trim()
        onSubmit()
    }
    val countLbl =
        if (!searching && searchedQ.isNotBlank() && searchedQ == query.trim()) "Count (${hits.size})" else "Count"
    if (bigUi) {
        if (collapsed && hits.isNotEmpty() && activeIdx >= 0) {
            val cur = hits.getOrNull(activeIdx)
            Row(
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(48.dp)
                    .stitchedBox(LeatherColors.LeatherDark, 11.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StitchedPill(
                    "<",
                    false,
                    { onSelectHit((activeIdx - 1 + hits.size) % hits.size) },
                    Modifier.height(38.dp)
                )
                Text(
                    "${activeIdx + 1}/${hits.size} \u00B7 P.${cur?.page ?: 1}",
                    color = LeatherColors.GoldTan,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                StitchedPill(
                    ">", false, { onSelectHit((activeIdx + 1) % hits.size) }, Modifier.height(38.dp)
                )
                StitchedPill("List", false, {
                    tab = 2
                    collapsed = false
                }, Modifier.height(38.dp))
                StitchedPill("X", false, onClose, Modifier.height(38.dp))
            }
            return
        }
        Column(
            modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .stitchedBox(LeatherColors.LeatherMid, 10.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.5.sp),
                        cursorBrush = SolidColor(LeatherColors.GoldTan),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runGo() }),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text(
                                    "Search entire book...",
                                    color = LeatherColors.GoldTan.copy(alpha = 0.65f),
                                    fontSize = 15.5.sp
                                )
                                inner()
                            }
                        })
                    StitchedPill(
                        if (searching) "..." else "Go", false, runGo, Modifier.height(34.dp)
                    )
                }
                StitchedPill("X", false, onClose, Modifier.height(42.dp))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.width(126.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StitchedPill(
                        countLbl, tab == 0, {
                        tab = 0
                        runGo()
                    }, Modifier
                            .fillMaxWidth()
                            .height(36.dp))
                    StitchedPill(
                        "Find Next", tab == 1, {
                        tab = 1
                        if (hits.isNotEmpty()) collapsed = true
                        onFindNext()
                    }, Modifier
                            .fillMaxWidth()
                            .height(36.dp))
                    StitchedPill(
                        "List All", tab == 2, { tab = 2 }, Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 120.dp, max = 185.dp)
                ) {
                    if (tab == 2 && hits.isNotEmpty()) {
                        LazyColumn(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            itemsIndexed(hits) { idx, hit ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .stitchedBox(
                                            if (idx == activeIdx) LeatherColors.LeatherActive else LeatherColors.LeatherMid,
                                            9.dp
                                        )
                                        .clickable {
                                            collapsed = true
                                            onSelectHit(idx)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "P.${hit.page}",
                                        color = LeatherColors.GoldTan,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        hit.snippet,
                                        color = Color.White,
                                        fontSize = 14.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            if (searching) "Searching book..." else if (query.isBlank()) "Enter a word or phrase and press Go." else "Found ${hits.size} occurrence${if (hits.size == 1) "" else "s"} in book.",
                            color = LeatherColors.GoldTan,
                            fontSize = 14.5.sp,
                            lineHeight = 20.sp
                        )
                    }
                }
            }
        }
        return
    }
    if (collapsed && hits.isNotEmpty() && activeIdx >= 0) {
        val cur = hits.getOrNull(activeIdx)
        Row(
            modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(40.dp)
                .stitchedBox(LeatherColors.LeatherDark, 10.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StitchedPill(
                "<",
                false,
                { onSelectHit((activeIdx - 1 + hits.size) % hits.size) },
                Modifier.height(32.dp)
            )
            Text(
                "${activeIdx + 1}/${hits.size} \u00B7 P.${cur?.page ?: 1}",
                color = LeatherColors.GoldTan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            StitchedPill(
                ">", false, { onSelectHit((activeIdx + 1) % hits.size) }, Modifier.height(32.dp)
            )
            StitchedPill("List", false, {
                tab = 2
                collapsed = false
            }, Modifier.height(32.dp))
            StitchedPill("X", false, onClose, Modifier.height(32.dp))
        }
        return
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .stitchedBox(LeatherColors.LeatherDark, 12.dp)
            .padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .stitchedBox(LeatherColors.LeatherMid, 8.dp)
                    .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(LeatherColors.GoldTan),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runGo() }),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text(
                                "Search entire book...",
                                color = LeatherColors.GoldTan.copy(alpha = 0.65f),
                                fontSize = 13.sp
                            )
                            inner()
                        }
                    })
            }
            StitchedPill(if (searching) "..." else "Go", false, runGo, Modifier.height(34.dp))
            StitchedPill("X", false, onClose, Modifier.height(34.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StitchedPill(
                countLbl, tab == 0, {
                tab = 0
                runGo()
            }, Modifier
                    .weight(1f)
                    .height(30.dp))
            StitchedPill(
                "Find Next", tab == 1, {
                tab = 1
                if (hits.isNotEmpty()) collapsed = true
                onFindNext()
            }, Modifier
                    .weight(1f)
                    .height(30.dp))
            StitchedPill(
                "List All", tab == 2, { tab = 2 }, Modifier
                    .weight(1f)
                    .height(30.dp))
        }
        if (tab == 0) {
            Text(
                if (searching) "Searching book..." else if (query.isBlank()) "Enter a word or phrase and press Go." else "Found ${hits.size} occurrence${if (hits.size == 1) "" else "s"} in book.",
                color = LeatherColors.GoldTan,
                fontSize = 12.sp
            )
        } else if (tab == 2 && hits.isEmpty()) {
            Text(
                if (searching) "Searching book..." else "No occurrences found.",
                color = LeatherColors.GoldTan,
                fontSize = 12.sp
            )
        } else if (tab == 2) {
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 148.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(hits) { idx, hit ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .stitchedBox(
                                if (idx == activeIdx) LeatherColors.LeatherActive else LeatherColors.LeatherMid,
                                8.dp
                            )
                            .clickable {
                                collapsed = true
                                onSelectHit(idx)
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "P.${hit.page}",
                            color = LeatherColors.GoldTan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            hit.snippet,
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}