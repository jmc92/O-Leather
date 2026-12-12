package com.oleather.app.ui.reader
import androidx.compose.foundation.*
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
internal fun toAlign(a: Int): TextAlign = when (a) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
@Composable internal fun PageBlocksView(blocks: List<ContentBlock>?, fullW: Boolean, prefs: ReaderPrefs, textInk: Color, bg: Color, sharpFilter: ColorFilter, annotations: List<AnnotationEntity>, searchQuery: String, allSelected: Boolean = false, spokenText: String = "", onJump: (Int) -> Unit) {
  val list = blocks ?: return
  val isWide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
val totCh = list.sumOf { (it as? ContentBlock.Heading)?.label?.length ?: (it as? ContentBlock.Paragraph)?.text?.length ?: 120 }
  if (prefs.twoColumn && !fullW && isWide && totCh >= 240) {
    val (leftBlks, rightBlks) = if (list.size >= 3) {
      var acc = 0; var cut = 1
      for (idx in list.indices) { acc += (list[idx] as? ContentBlock.Heading)?.label?.length ?: (list[idx] as? ContentBlock.Paragraph)?.text?.length ?: 120; if (acc >= totCh / 2) { cut = (idx + 1).coerceIn(1, list.size - 1); break } }
      list.take(cut) to list.drop(cut)
    } else {
      val pBlk = list.filterIsInstance<ContentBlock.Paragraph>().maxByOrNull { it.text.length }
      if (pBlk != null && pBlk.text.length >= 240) {
        val sp = pBlk.text.indexOf(' ', pBlk.text.length / 2).takeIf { it > 0 } ?: (pBlk.text.length / 2)
        val pre = list.takeWhile { it != pBlk }
        (pre + pBlk.copy(text = pBlk.text.substring(0, sp).trim(), spans = emptyList())) to listOf(pBlk.copy(text = pBlk.text.substring(sp).trim(), spans = emptyList()))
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
@Composable private fun SingleColBlocks(blocks: List<ContentBlock>, fullW: Boolean, prefs: ReaderPrefs, textInk: Color, bg: Color, sharpFilter: ColorFilter, annotations: List<AnnotationEntity>, searchQuery: String, allSelected: Boolean = false, spokenText: String = "", onJump: (Int) -> Unit) {
  blocks.forEach { b ->
    if (!fullW) Spacer(Modifier.height(10.dp))
    when (b) {
      is ContentBlock.Heading -> Text(b.label, color = if (b.linkPage != null) (if (bg.luminance() < 0.35f) Color(0xFF78C2FF) else Color(0xFF1B5E91)) else textInk, fontSize = (prefs.fontSize + 4f).sp, lineHeight = ((prefs.fontSize + 4f) * (prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(0f, 1f) * 0.34f)).sp, fontWeight = if (b.bold) FontWeight.Bold else FontWeight.Normal, fontFamily = prefs.font.family, textAlign = toAlign(b.align), modifier = Modifier.fillMaxWidth().then(if (allSelected) Modifier.background(Color(0xFF4A78B8).copy(alpha = 0.35f)) else Modifier).then(if (b.linkPage != null) Modifier.clickable { onJump(b.linkPage) } else Modifier))
      is ContentBlock.Paragraph -> {
        val linkInk = if (bg.luminance() < 0.35f) Color(0xFF78C2FF) else Color(0xFF1B5E91)
        if (b.dropCap && b.text.length >= 2) {
          val dcText = androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = LeatherColors.GoldTan, fontSize = (prefs.fontSize * 2.05f).sp, fontWeight = FontWeight.Bold, fontFamily = prefs.font.family))
            append(b.text.substring(0, 1))
            pop()
            append(b.text.substring(1))
          }
          Text(dcText, color = textInk, fontSize = prefs.fontSize.sp, lineHeight = (prefs.fontSize * prefs.lineSpacing).sp, fontFamily = prefs.font.family, textAlign = toAlign(b.align), modifier = Modifier.fillMaxWidth())
        } else MarkerText(b.text, annotations, if (b.linkPage != null) linkInk else textInk, prefs.fontSize.sp, (prefs.fontSize * (prefs.lineSpacing + ((prefs.fontSize - 22f) / 14f).coerceIn(0f, 1f) * 0.22f)).sp, if (b.bold) FontWeight.Bold else if (prefs.font.label.contains("Clear", true)) FontWeight.Medium else FontWeight.Normal, prefs.font.family, toAlign(b.align), Modifier.fillMaxWidth().then(if (prefs.font == ReaderFont.CLEAR) Modifier.drawBehind { val w = size.width; val h = size.height; drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.10f), Color.Transparent)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())); drawRoundRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.05f), Color.Transparent)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())) }.padding(horizontal = 6.dp, vertical = 3.dp) else Modifier).then(if (b.isQuote) Modifier.padding(start = 12.dp).drawWithContent { drawRect(LeatherColors.GoldTan.copy(alpha = 0.7f), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)); drawContent() }.padding(start = 10.dp) else Modifier).then(if (b.linkPage != null) Modifier.clickable { onJump(b.linkPage) } else Modifier), searchQuery = searchQuery, richSpans = b.spans, allSelected = allSelected, outline = prefs.theme == ReaderTheme.CLEAR, spokenText = spokenText, letterSpacing = if (prefs.font.label == "Clear Type") 0.55.sp else TextUnit.Unspecified) }
      is ContentBlock.Illustration -> { val showBmp = if (prefs.advancedReflow) PageAutoCrop.crop(b.bitmap) else b.bitmap; Image(showBmp.asImageBitmap(), null, Modifier.fillMaxWidth().drawWithContent { drawContent(); if (prefs.blendImages && true && prefs.theme != ReaderTheme.CLEAR) drawRect(bg, blendMode = BlendMode.Multiply) }, contentScale = ContentScale.FillWidth, colorFilter = sharpFilter, filterQuality = FilterQuality.High) }
    }
  }
}