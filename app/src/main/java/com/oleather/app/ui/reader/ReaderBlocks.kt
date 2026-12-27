package com.oleather.app.ui.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oleather.app.data.AnnotationEntity
import com.oleather.app.engine.BookDiskCache
import com.oleather.app.engine.ContentBlock
import com.oleather.app.engine.PageAutoCrop
import com.oleather.app.engine.ViewportPaginater
import com.oleather.app.ui.components.MarkerText
import com.oleather.app.ui.theme.LeatherColors
import com.oleather.app.ui.theme.ReaderFont
import com.oleather.app.ui.theme.ReaderTheme

private val SyncPageBmpCache =
    object : android.util.LruCache<String, android.graphics.Bitmap>(36 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

internal fun toAlign(a: Int): TextAlign = when (a) {
    1 -> TextAlign.Center
    2 -> TextAlign.End
    else -> TextAlign.Start
}

@Composable
internal fun PageBlocksView(
    blocks: List<ContentBlock>?,
    fullW: Boolean,
    prefs: ReaderPrefs,
    textInk: Color,
    bg: Color,
    sharpFilter: ColorFilter,
    annotations: List<AnnotationEntity>,
    searchQuery: String,
    allSelected: Boolean = false,
    spokenText: String = "",
    gridFooter: String = "",
    allowGridLinks: Boolean = false,
    onJump: (Int) -> Unit
) {
    val list = blocks ?: return
    val isWide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val totCh = list.sumOf {
        (it as? ContentBlock.Heading)?.label?.length
            ?: (it as? ContentBlock.Paragraph)?.text?.length ?: 120
    }
    if (prefs.twoColumn && !fullW && isWide && totCh >= 240) {
        val (leftBlks, rightBlks) = if (list.size >= 3) {
            var acc = 0
            var cut = 1
            for (idx in list.indices) {
                acc += (list[idx] as? ContentBlock.Heading)?.label?.length
                    ?: (list[idx] as? ContentBlock.Paragraph)?.text?.length ?: 120
                if (acc >= totCh / 2) {
                    cut = (idx + 1).coerceIn(1, list.size - 1)
                    break
                }
            }
            list.take(cut) to list.drop(cut)
        } else {
            val pBlk =
                list.filterIsInstance<ContentBlock.Paragraph>().maxByOrNull { it.text.length }
            if (pBlk != null && pBlk.text.length >= 240) {
                val sp = pBlk.text.indexOf(' ', pBlk.text.length / 2).takeIf { it > 0 }
                    ?: (pBlk.text.length / 2)
                val pre = list.takeWhile { it != pBlk }
                val lTxt = pBlk.text.substring(0, sp).trimEnd()
                val rLead = sp + pBlk.text.substring(sp).takeWhile { it.isWhitespace() }.length
                val rTxt = pBlk.text.substring(rLead).trimEnd()
                (pre + pBlk.copy(
                    text = lTxt, spans = ViewportPaginater.sliceSpans(pBlk.spans, 0, lTxt.length)
                )) to (listOf(
                    pBlk.copy(
                        text = rTxt, spans = ViewportPaginater.sliceSpans(
                            pBlk.spans, rLead, rLead + rTxt.length
                        ), dropCap = false
                    )
                ) + list.drop(pre.size + 1))
            } else list.take(1) to list.drop(1)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                SingleColBlocks(
                    leftBlks,
                    false,
                    prefs,
                    textInk,
                    bg,
                    sharpFilter,
                    annotations,
                    searchQuery,
                    allSelected,
                    spokenText,
                    onJump = onJump
                )
            }
            Box(
                Modifier
                    .width(1.dp)
                    .height(260.dp)
                    .background(LeatherColors.GoldTan.copy(alpha = 0.35f))
            )
            Column(Modifier.weight(1f)) {
                SingleColBlocks(
                    rightBlks,
                    false,
                    prefs,
                    textInk,
                    bg,
                    sharpFilter,
                    annotations,
                    searchQuery,
                    allSelected,
                    spokenText,
                    onJump = onJump
                )
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            SingleColBlocks(
                list,
                fullW,
                prefs,
                textInk,
                bg,
                sharpFilter,
                annotations,
                searchQuery,
                allSelected,
                spokenText,
                gridFooter,
                allowGridLinks,
                onJump
            )
        }
    }
}

@Composable
private fun SingleColBlocks(
    blocks: List<ContentBlock>,
    fullW: Boolean,
    prefs: ReaderPrefs,
    textInk: Color,
    bg: Color,
    sharpFilter: ColorFilter,
    annotations: List<AnnotationEntity>,
    searchQuery: String,
    allSelected: Boolean = false,
    spokenText: String = "",
    gridFooter: String = "",
    allowGridLinks: Boolean = false,
    onJump: (Int) -> Unit
) {
    val bodyInk = if (prefs.fontColorArgb != 0) Color(prefs.fontColorArgb) else textInk
    val linkInk =
        if (prefs.linkColorArgb != 0) Color(prefs.linkColorArgb) else if (bg.luminance() < 0.35f) Color(
            0xFF78C2FF
        ) else Color(0xFF1B5E91)
    val hlBg = if (bodyInk.luminance() < 0.45f) Color(0xFFBDBDBD) else Color.White
    val clearVBrush = androidx.compose.runtime.remember {
        Brush.verticalGradient(
            listOf(
                Color.Transparent,
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.10f),
                Color.Transparent
            )
        )
    }
    val clearHBrush = androidx.compose.runtime.remember {
        Brush.horizontalGradient(
            listOf(
                Color.Transparent,
                Color.White.copy(alpha = 0.05f),
                Color.White.copy(alpha = 0.05f),
                Color.Transparent
            )
        )
    }

    fun isGridLink(b: ContentBlock): Boolean =
        allowGridLinks && b is ContentBlock.Paragraph && b.linkPage != null && b.text.length <= 24 && !b.text.startsWith(
            "\u2190"
        ) && !b.text.startsWith("Next ")

    var bi = 0
    while (bi < blocks.size) {
        if (isGridLink(blocks[bi])) {
            val run = mutableListOf<ContentBlock.Paragraph>()
            while (bi < blocks.size && isGridLink(blocks[bi])) {
                run.add(blocks[bi] as ContentBlock.Paragraph)
                bi++
            }
            val maxLen = run.maxOf { it.text.length }
            val cols = if (maxLen <= 12) 3 else 2
            if (!fullW) Spacer(Modifier.height(8.dp))
            run.chunked(cols).forEach { rowItems ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (cIdx in 0 until cols) {
                        val item = rowItems.getOrNull(cIdx)
                        if (item != null) {
                            val lp = item.linkPage!!
                            Text(
                                item.text,
                                color = linkInk,
                                fontSize = prefs.fontSize.sp,
                                lineHeight = (prefs.fontSize * 1.25f).sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = prefs.font.family,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 3.dp)
                                    .pointerInput(lp) {
                                        awaitEachGesture {
                                            val d = awaitFirstDown(
                                                requireUnconsumed = false,
                                                pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                                            )
                                            val u =
                                                waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                            if (u != null && (u.position - d.position).getDistance() < 24f) {
                                                u.consume()
                                                onJump(lp)
                                            }
                                        }
                                    })
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (gridFooter.isNotEmpty() && prefs.mode == com.oleather.app.ui.theme.ReaderMode.BOOK) {
                Spacer(Modifier.height(8.dp))
                Text(
                    gridFooter,
                    color = textInk.copy(alpha = 0.72f),
                    fontSize = (prefs.fontSize * 0.85f).sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = prefs.font.family,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            continue
        }
        val b = blocks[bi++]
        if (!fullW) Spacer(Modifier.height(10.dp))
        when (b) {
            is ContentBlock.Heading -> {
                MarkerText(
                    b.label,
                    annotations,
                    color = if (b.linkPage != null) linkInk else bodyInk,
                    fontSize = (prefs.fontSize + 4f).sp,
                    lineHeight = ((prefs.fontSize + 4f) * (prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(
                        0f, 1f
                    ) * 0.34f)).sp,
                    fontWeight = if (b.bold || b.linkPage != null) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = prefs.font.family,
                    textAlign = toAlign(b.align),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (b.linkPage != null) Modifier.padding(1.dp)
                            .pointerInput(b.linkPage) {
                                awaitEachGesture {
                                    val d = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                                    )
                                    val u =
                                        waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    if (u != null && (u.position - d.position).getDistance() < 24f) {
                                        u.consume()
                                        onJump(b.linkPage)
                                    }
                                }
                            } else Modifier),
                    searchQuery = searchQuery,
                    allSelected = allSelected,
                    spokenText = spokenText,
                    linkColor = linkInk,
                    onJump = onJump)
            }

            is ContentBlock.Paragraph -> {
                if (b.dropCap && b.text.length >= 2) {
                    val dcText =
                        androidx.compose.runtime.remember(b.text, prefs.fontSize, prefs.font) {
                            androidx.compose.ui.text.buildAnnotatedString {
                                pushStyle(
                                    androidx.compose.ui.text.SpanStyle(
                                        color = LeatherColors.GoldTan,
                                        fontSize = (prefs.fontSize * 2.05f).sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = prefs.font.family
                                    )
                                )
                                append(b.text.substring(0, 1))
                                pop()
                                append(b.text.substring(1))
                            }
                        }
                    Text(
                        dcText,
                        color = bodyInk,
                        fontSize = prefs.fontSize.sp,
                        lineHeight = (prefs.fontSize * prefs.lineSpacing).sp,
                        fontFamily = prefs.font.family,
                        textAlign = toAlign(b.align),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else MarkerText(
                    b.text,
                    annotations,
                    if (b.linkPage != null) linkInk else bodyInk,
                    prefs.fontSize.sp,
                    (prefs.fontSize * (prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(
                        0f, 1f
                    ) * 0.22f)).sp,
                    if (b.bold || b.linkPage != null) FontWeight.Bold else if (prefs.font.label.contains(
                            "Clear", true
                        )
                    ) FontWeight.Medium else FontWeight.Normal,
                    prefs.font.family,
                    toAlign(b.align),
                    Modifier
                        .fillMaxWidth()
                        .then(if (prefs.font == ReaderFont.CLEAR) Modifier.drawBehind {
                                drawRoundRect(
                                    clearVBrush,
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())
                                )
                                drawRoundRect(
                                    clearHBrush,
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())
                                )
                            }.padding(horizontal = 6.dp, vertical = 3.dp) else Modifier)
                        .then(if (b.isQuote) Modifier.padding(start = 12.dp).drawWithContent {
                                drawRect(
                                    LeatherColors.GoldTan.copy(alpha = 0.7f),
                                    size = androidx.compose.ui.geometry.Size(
                                        3.dp.toPx(), size.height
                                    )
                                )
                                drawContent()
                            }.padding(start = 10.dp) else Modifier)
                        .then(
                            if (b.linkPage != null) Modifier.padding(1.dp)
                            .pointerInput(b.linkPage) {
                                awaitEachGesture {
                                    val d = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                                    )
                                    val u =
                                        waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    if (u != null && (u.position - d.position).getDistance() < 24f) {
                                        u.consume()
                                        onJump(b.linkPage)
                                    }
                                }
                            } else Modifier),
                    searchQuery = searchQuery,
                    richSpans = b.spans,
                    allSelected = allSelected,
                    spokenText = spokenText,
                    letterSpacing = if (prefs.font.label == "Clear Type") 0.55.sp else TextUnit.Unspecified,
                    linkColor = linkInk,
                    onJump = onJump)
            }

            is ContentBlock.Illustration -> {
                if (b.imagePath != null && b.imagePath.endsWith(".gif", true)) {
                    val gifDrw =
                        androidx.compose.runtime.produceState<android.graphics.drawable.Drawable?>(
                            null, b.imagePath
                        ) {
                            value =
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    runCatching {
                                        android.graphics.ImageDecoder.decodeDrawable(
                                            android.graphics.ImageDecoder.createSource(
                                                java.io.File(
                                                    b.imagePath
                                                )
                                            )
                                        )
                                    }.getOrNull()
                                }
                        }.value
                    if (gifDrw != null) {
                        androidx.compose.runtime.DisposableEffect(gifDrw) {
                            (gifDrw as? android.graphics.drawable.AnimatedImageDrawable)?.start()
                            onDispose { (gifDrw as? android.graphics.drawable.AnimatedImageDrawable)?.stop() }
                        }
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { c ->
                            android.widget.ImageView(c).apply {
                                adjustViewBounds = true
                                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            }
                        },
                            update = { iv ->
                                iv.setImageDrawable(gifDrw)
                                (gifDrw as? android.graphics.drawable.AnimatedImageDrawable)?.start()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (b.linkPage != null) Modifier.clickable { onJump(b.linkPage) } else Modifier))
                    }
                    continue
                }
                val bmpKey =
                    if (b.imagePath != null) (b.imagePath + "_" + prefs.advancedReflow.toString()) else null
                val initBmp = if (bmpKey != null) SyncPageBmpCache.get(bmpKey)
                    ?.takeIf { !it.isRecycled } else if (!b.bitmap.isRecycled) b.bitmap else null
                val showBmpState = androidx.compose.runtime.produceState(
                    initBmp, b.bitmap, b.imagePath, prefs.advancedReflow
                ) {
                    if (initBmp != null && !initBmp.isRecycled) {
                        value = initBmp
                        return@produceState
                    }
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val rawBmp =
                            if (b.imagePath != null) BookDiskCache.decodeCachedImage(b.imagePath) else b.bitmap
                        val outBmp =
                            if (rawBmp == null || rawBmp.isRecycled) null else if (prefs.advancedReflow) PageAutoCrop.crop(
                                rawBmp
                            ) else rawBmp
                        if (bmpKey != null && outBmp != null && !outBmp.isRecycled) SyncPageBmpCache.put(
                            bmpKey, outBmp
                        )
                        outBmp
                    }
                }
                val showBmp = showBmpState.value ?: continue
                if (showBmp.isRecycled) continue
                val imgBmp = androidx.compose.runtime.remember(showBmp) { showBmp.asImageBitmap() }
                Image(
                    imgBmp,
                    null,
                    Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()
                            if (prefs.blendImages && prefs.theme != ReaderTheme.CLEAR) drawRect(
                                bg, blendMode = BlendMode.Multiply
                            )
                        }
                        .then(if (b.linkPage != null) Modifier.clickable { onJump(b.linkPage) } else Modifier),
                    contentScale = ContentScale.FillWidth,
                    colorFilter = sharpFilter,
                    filterQuality = FilterQuality.High)
            }
        }
    }
}