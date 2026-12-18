package com.oleather.app.ui.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.engine.*
import com.oleather.app.ui.components.MarkerText
import com.oleather.app.ui.theme.*

internal fun toAlign(a: Int): TextAlign = when (a) {
    1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start
}

@Composable
internal fun PageBlocksView(blocks: List<ContentBlock>?, fullW: Boolean, prefs: ReaderPrefs, textInk: Color, bg: Color, sharpFilter: ColorFilter, annotations: List<AnnotationEntity>, searchQuery: String, allSelected: Boolean = false, spokenText: String = "", onJump: (Int) -> Unit) {
    val list = blocks ?: return
    val isWide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val totCh = list.sumOf {
        (it as? ContentBlock.Heading)?.label?.length
                ?: (it as? ContentBlock.Paragraph)?.text?.length ?: 120
    }
    if (prefs.twoColumn && !fullW && isWide && totCh >= 240) {
        val (leftBlks, rightBlks) = if (list.size >= 3) {
            var acc = 0;
            var cut = 1
            for (idx in list.indices) {
                acc += (list[idx] as? ContentBlock.Heading)?.label?.length
                        ?: (list[idx] as? ContentBlock.Paragraph)?.text?.length
                                ?: 120; if (acc >= totCh / 2) {
                    cut = (idx + 1).coerceIn(1, list.size - 1); break
                }
            }
            list.take(cut) to list.drop(cut)
        } else {
            val pBlk = list.filterIsInstance<ContentBlock.Paragraph>().maxByOrNull { it.text.length }
            if (pBlk != null && pBlk.text.length >= 240) {
                val sp = pBlk.text.indexOf(' ', pBlk.text.length / 2).takeIf { it > 0 }
                        ?: (pBlk.text.length / 2)
                val pre = list.takeWhile { it != pBlk }
                val lTxt = pBlk.text.substring(0, sp).trimEnd();
                val rLead = sp + pBlk.text.substring(sp).takeWhile { it.isWhitespace() }.length;
                val rTxt = pBlk.text.substring(rLead).trimEnd(); (pre + pBlk.copy(text = lTxt, spans = ViewportPaginater.sliceSpans(pBlk.spans, 0, lTxt.length))) to listOf(pBlk.copy(text = rTxt, spans = ViewportPaginater.sliceSpans(pBlk.spans, rLead, rLead + rTxt.length), dropCap = false))
            } else list.take(1) to list.drop(1)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) { SingleColBlocks(leftBlks, false, prefs, textInk, bg, sharpFilter, annotations, searchQuery, allSelected, spokenText, onJump) }
            Box(Modifier.width(1.dp).height(260.dp).background(LeatherColors.GoldTan.copy(alpha = 0.35f)))
            Column(Modifier.weight(1f)) { SingleColBlocks(rightBlks, false, prefs, textInk, bg, sharpFilter, annotations, searchQuery, allSelected, spokenText, onJump) }
        }
    } else {
        Column(Modifier.fillMaxWidth()) { SingleColBlocks(list, fullW, prefs, textInk, bg, sharpFilter, annotations, searchQuery, allSelected, spokenText, onJump) }
    }
}

@Composable
private fun SingleColBlocks(blocks: List<ContentBlock>, fullW: Boolean, prefs: ReaderPrefs, textInk: Color, bg: Color, sharpFilter: ColorFilter, annotations: List<AnnotationEntity>, searchQuery: String, allSelected: Boolean = false, spokenText: String = "", onJump: (Int) -> Unit) {
    blocks.forEach { b ->
        if (!fullW) Spacer(Modifier.height(10.dp))
        when (b) {
            is ContentBlock.Heading -> {
                val bodyInk = if (prefs.fontColorArgb != 0) Color(prefs.fontColorArgb) else textInk;
                val hlBg = if (bodyInk.luminance() < 0.45f) Color(0xFFBDBDBD) else Color.White;
                val hStr = androidx.compose.runtime.remember(b.label, searchQuery, hlBg) {
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(b.label);
                        val q = searchQuery.trim(); if (q.isNotEmpty()) {
                        var from = 0; while (from < b.label.length) {
                            val idx = b.label.indexOf(q, from, ignoreCase = true); if (idx < 0) break; addStyle(androidx.compose.ui.text.SpanStyle(background = hlBg, color = Color(0xFF14110E)), idx, idx + q.length); from = idx + q.length
                        }
                    }
                    }
                };
                val linkInkH = if (prefs.linkColorArgb != 0) Color(prefs.linkColorArgb) else if (bg.luminance() < 0.35f) Color(0xFF78C2FF) else Color(0xFF1B5E91); Text(hStr, color = if (b.linkPage != null) linkInkH else bodyInk, fontSize = (prefs.fontSize + 4f).sp, lineHeight = ((prefs.fontSize + 4f) * (prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(0f, 1f) * 0.34f)).sp, fontWeight = if (b.bold || b.linkPage != null) FontWeight.Bold else FontWeight.Normal, textDecoration = if (b.linkPage != null) androidx.compose.ui.text.style.TextDecoration.Underline else null, fontFamily = prefs.font.family, textAlign = toAlign(b.align), modifier = Modifier.fillMaxWidth().then(if (allSelected) Modifier.background(Color(0xFF4A78B8).copy(alpha = 0.35f)) else Modifier).then(if (b.linkPage != null) Modifier.padding(1.dp).pointerInput(b.linkPage) {
                    awaitEachGesture {
                        val d = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial);
                        val u = waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (u != null && (u.position - d.position).getDistance() < 24f) {
                        u.consume(); onJump(b.linkPage)
                    }
                    }
                } else Modifier))
            }
            is ContentBlock.Paragraph -> {
                val bodyInk = if (prefs.fontColorArgb != 0) Color(prefs.fontColorArgb) else textInk;
                val linkInk = if (prefs.linkColorArgb != 0) Color(prefs.linkColorArgb) else if (bg.luminance() < 0.35f) Color(0xFF78C2FF) else Color(0xFF1B5E91)
                if (b.dropCap && b.text.length >= 2) {
                    val dcText = androidx.compose.runtime.remember(b.text, prefs.fontSize, prefs.font) {
                        androidx.compose.ui.text.buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = LeatherColors.GoldTan, fontSize = (prefs.fontSize * 2.05f).sp, fontWeight = FontWeight.Bold, fontFamily = prefs.font.family))
                            append(b.text.substring(0, 1))
                            pop()
                            append(b.text.substring(1))
                        }
                    }
                    Text(dcText, color = bodyInk, fontSize = prefs.fontSize.sp, lineHeight = (prefs.fontSize * prefs.lineSpacing).sp, fontFamily = prefs.font.family, textAlign = toAlign(b.align), modifier = Modifier.fillMaxWidth())
                } else MarkerText(b.text, annotations, if (b.linkPage != null) linkInk else bodyInk, prefs.fontSize.sp, (prefs.fontSize * (prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(0f, 1f) * 0.22f)).sp, if (b.bold || b.linkPage != null) FontWeight.Bold else if (prefs.font.label.contains("Clear", true)) FontWeight.Medium else FontWeight.Normal, prefs.font.family, toAlign(b.align), Modifier.fillMaxWidth().then(if (prefs.font == ReaderFont.CLEAR) Modifier.drawBehind {
                    val w = size.width;
                    val h = size.height; drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.10f), Color.Transparent)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())); drawRoundRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.05f), Color.Transparent)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
                }.padding(horizontal = 6.dp, vertical = 3.dp) else Modifier).then(if (b.isQuote) Modifier.padding(start = 12.dp).drawWithContent { drawRect(LeatherColors.GoldTan.copy(alpha = 0.7f), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)); drawContent() }.padding(start = 10.dp) else Modifier).then(if (b.linkPage != null) Modifier.padding(1.dp).pointerInput(b.linkPage) {
                    awaitEachGesture {
                        val d = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial);
                        val u = waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (u != null && (u.position - d.position).getDistance() < 24f) {
                        u.consume(); onJump(b.linkPage)
                    }
                    }
                } else Modifier), searchQuery = searchQuery, richSpans = b.spans, allSelected = allSelected, spokenText = spokenText, letterSpacing = if (prefs.font.label == "Clear Type") 0.55.sp else TextUnit.Unspecified, linkColor = linkInk, onJump = onJump)
            }
            is ContentBlock.Illustration -> {
                val baseBmp = androidx.compose.runtime.remember(b.bitmap, b.imagePath) {
                    if (b.imagePath != null) (BookDiskCache.decodeCachedImage(b.imagePath)
                            ?: b.bitmap) else b.bitmap
                }; if (baseBmp.isRecycled) return@forEach;
                val showBmp = androidx.compose.runtime.remember(baseBmp, prefs.advancedReflow) { if (prefs.advancedReflow) PageAutoCrop.crop(baseBmp) else baseBmp }; if (showBmp.isRecycled) return@forEach;
                val imgBmp = androidx.compose.runtime.remember(showBmp) { showBmp.asImageBitmap() }; Image(imgBmp, null, Modifier.fillMaxWidth().drawWithContent { drawContent(); if (prefs.blendImages && prefs.theme != ReaderTheme.CLEAR) drawRect(bg, blendMode = BlendMode.Multiply) }, contentScale = ContentScale.FillWidth, colorFilter = sharpFilter, filterQuality = FilterQuality.High)
            }
        }
    }
}