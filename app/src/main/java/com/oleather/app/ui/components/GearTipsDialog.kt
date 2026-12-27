package com.oleather.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.StitchedPill
import com.oleather.app.ui.theme.stitchedBox

@Composable
internal fun GearTipsDialog(gSc: Float, onDismiss: () -> Unit) {
    val gCtx = LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .stitchedBox(LeatherColors.LeatherDark, 14.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Supported Formats",
                color = LeatherColors.GoldTan,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "PDF, EPUB, EPUB3, CBZ, CBR/RAR4-5 (Unencrypted), CB7, DJVU, Multi-Zip, ZIP, FB2, DOCX, DOC, ODT, TXT, MD, HTML, HTM, MHTML/MHT (Offline), MOBI, AZW3, AZW, PRC, RTF, SQLITE3 / SQLITE / DB",
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
            Text(
                "Gestures & Info",
                color = LeatherColors.GoldTan,
                fontSize = (18f * gSc).sp,
                fontWeight = FontWeight.Bold
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    "\u2022 Edge Page Swipe: Drag from the left or right edge to turn pages in book mode only.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Zoom Icon: Tap to enable pinch/pan zoom (1x\u20134.6x); long-press to reset back to 100%. If you zoom in and uncheck the zoom icon, you can stay zoomed in while you pan.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Long-Press Text: Opens options for the dictionary, highlights, and notes. When using TTS, this allows you to select a section of text to read from.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Auto-Hide UI: Hides the interface and bars after 7s or on scroll or page turn; double-tap the page or shake the phone to toggle UI back into sight. Checking Camera Cutout will allow you to still see your notifications and clock.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 High Resolution: Attempts to render higher quality images with minimal compression. Potentially uses a lot of RAM on large files.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Edge Brightness: Slide vertically along the right side of the screen to adjust brightness.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Radial Quick Fan (\u2261) settings: You can choose up to 6 quick settings which will become available to you when pressing the circular gear that appears in place of the menu button.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Double-Press to exit: Confirms before closing a book or exiting O-Leather.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                Text(
                    "\u2022 Scrollbar: Drag the scrollbar to scroll through whole pages at once.",
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp
                )
                HorizontalDivider(color = LeatherColors.GoldTan.copy(alpha = 0.25f))
                Text(
                    "About",
                    color = LeatherColors.GoldTan,
                    fontSize = (17f * gSc).sp,
                    fontWeight = FontWeight.Bold
                )
                val ghUri = Uri.Builder()
                    .scheme("https")
                    .authority("github.com")
                    .appendPath("Jmc92")
                    .appendPath("O-Leather")
                    .build()
                val abTxt = buildAnnotatedString {
                    append("O-Leather was made by ")
                    pushStyle(
                        SpanStyle(
                            color = Color(0xFFE8CFA0),
                            fontWeight = FontWeight.Bold,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                    append("jmc92 of github")
                    pop()
                    append(". If you have any issues or comments, send them to me there.")
                }
                Text(
                    abTxt,
                    color = Color.White,
                    fontSize = (13.5f * gSc).sp,
                    modifier = Modifier.clickable {
                        runCatching {
                            gCtx.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW, ghUri
                                )
                            )
                        }
                    })
                Text(
                    "O-Leather never collects any data and never connects to the internet unless you run a Public Domain book search, which queries Project Gutenberg, Internet Archive, and Open Library directly.",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = (13f * gSc).sp
                )
                Text(
                    "O-Leather is free, open-source software licensed under GPL-3.0 and provided as-is without warranty.",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = (12.5f * gSc).sp
                )
                Text(
                    "Open-Source Libraries: AndroidX & Jetpack Compose (Apache-2.0), Apache PDFBox-Android (Apache-2.0), Jsoup (MIT), Apache Commons Compress (Apache-2.0), XZ for Java (Public Domain), Coil (Apache-2.0), and pure-Kotlin DjVu v3 decoder algorithms derived from DjVuLibre (GPL-2.0+).",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = (12f * gSc).sp
                )
            }
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End
            ) { StitchedPill("Got It", true, onDismiss) }
        }
    }
}
