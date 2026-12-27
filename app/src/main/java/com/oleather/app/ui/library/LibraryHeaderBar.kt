package com.oleather.app.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.R
import com.oleather.app.data.WatchedFolderEntity
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
internal fun LibraryTopBar(
    activeCol: String,
    isGrid: Boolean,
    onToggleView: () -> Unit,
    onZoom: () -> Unit,
    colOpen: Boolean,
    onToggleCol: () -> Unit,
    searchOpen: Boolean,
    onToggleSearch: () -> Unit,
    uiSc: Float
) {
    Row(
        Modifier
            .fillMaxWidth()
            .stitchedBox(LeatherColors.LeatherDark, 12.dp)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(painterResource(R.drawable.app_logo), null, modifier = Modifier.size((28f * uiSc).dp))
        Spacer(Modifier.width(8.dp))
        Text(
            activeCol.ifEmpty { "Library" },
            color = Color.White,
            fontSize = (18f * uiSc).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        StitchedPill(if (isGrid) "List" else "Grid", false, onToggleView)
        Spacer(Modifier.width(6.dp))
        StitchedPill("Zoom", false, onZoom)
        Spacer(Modifier.width(6.dp))
        val colActive = colOpen || activeCol.isNotEmpty()
        Box(
            Modifier
                .size((38f * uiSc).dp, (36f * uiSc).dp)
                .stitchedBox(
                    if (colActive) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 10.dp
                )
                .then(
                    if (colActive) Modifier.border(
                        1.dp, Color.Black, RoundedCornerShape(10.dp)
                    ) else Modifier
                )
                .clickable(onClick = onToggleCol), contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Bookmarks,
                "Collections",
                tint = if (colActive) LeatherColors.GoldTan else Color.White,
                modifier = Modifier.size((16f * uiSc).dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size((38f * uiSc).dp, (36f * uiSc).dp)
                .stitchedBox(
                    if (searchOpen) LeatherColors.LeatherActive else LeatherColors.LeatherMid, 10.dp
                )
                .then(
                    if (searchOpen) Modifier.border(
                        1.dp, Color.Black, RoundedCornerShape(10.dp)
                    ) else Modifier
                )
                .clickable(onClick = onToggleSearch), contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Search,
                "Search",
                tint = if (searchOpen) LeatherColors.GoldTan else Color.White,
                modifier = Modifier.size((16f * uiSc).dp)
            )
        }
    }
}

@Composable
internal fun LibraryActionBar(
    scanning: Boolean,
    folders: List<WatchedFolderEntity>,
    uiSc: Float,
    onAddFolder: () -> Unit,
    onScanFolders: () -> Unit,
    onAddFile: () -> Unit,
    onOpenGear: () -> Unit,
    onRemoveFolder: (WatchedFolderEntity) -> Unit
) {
    val btnH = (30f * uiSc).dp
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StitchedPill("+Folders", false, onAddFolder, Modifier.height(btnH))
        StitchedPill(
            if (scanning) "Scanning..." else "Scan Folders",
            false,
            onScanFolders,
            Modifier.height(btnH)
        )
        StitchedPill("Add File", false, onAddFile, Modifier.height(btnH))
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(btnH, btnH)
                .stitchedBox(LeatherColors.LeatherDark, (10f * uiSc).dp)
                .clickable(onClick = onOpenGear), contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Settings,
                "Settings",
                tint = LeatherColors.GoldTan,
                modifier = Modifier.size((16f * uiSc).dp)
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StitchedPill("OBooks", true, {})
        folders.forEach { f -> StitchedPill(f.displayName + " [X]", false, { onRemoveFolder(f) }) }
    }
}
