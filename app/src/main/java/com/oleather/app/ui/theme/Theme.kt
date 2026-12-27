package com.oleather.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class UiSkin(val label: String) { BROWN("Brown"), BLUE("Blue"), PINK("Pink"), SLATE("Slate") }
enum class ReaderTheme { LIGHT, SEPIA, NEWS, DARK, ANTIQUE, CLEAR, UI_SKIN, ORIGINAL }
enum class ReaderMode(val label: String) { BOOK("Book"), SCROLL("Scroll") }
enum class ReaderFont(val label: String, private val baseFamily: FontFamily) {
    CLEAR(
        "Clear Type", FontFamily(
            android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL
            )
        )
    ),
    SANS("Sans", FontFamily.SansSerif), MONO("Mono", FontFamily.Monospace), SERIF(
        "Serif", FontFamily.Serif
    ),
    CUSTOM("Custom", FontFamily.Serif), CURSIVE("Cursive", FontFamily.Cursive);

    val family: FontFamily get() = if (this == CUSTOM) CustomFontStore.family else baseFamily
}

enum class FanSlot(val label: String) {
    THEME("Page BG"), MARGINS("Margins"), FONT("Font"), COMPARE("Reflow"), SPACING(
        "Line Spacing"
    ),
    VOICE("TTS Audio"), CONTRAST("Contrast Fix"), ORIENTATION("Orientation"), BIG_UI("Big UI")
}

object LeatherColors {
    var immersiveHidden by androidx.compose.runtime.mutableStateOf(false)
    var cameraCutout by androidx.compose.runtime.mutableStateOf(false)
    var sysTopDp by androidx.compose.runtime.mutableStateOf(Dp(0f))
    var sysBotDp by androidx.compose.runtime.mutableStateOf(Dp(0f))
    var activeSkin by androidx.compose.runtime.mutableStateOf(UiSkin.BROWN)
    val LeatherDark: Color
        get() = when (activeSkin) {
            UiSkin.BLUE -> Color(0xFF072C46)
            UiSkin.PINK -> Color(0xFF983240)
            UiSkin.SLATE -> Color(0xFF2F424E)
            else -> Color(0xFF3A2416)
        }
    val LeatherMid: Color
        get() = when (activeSkin) {
            UiSkin.BLUE -> Color(0xFF154261)
            UiSkin.PINK -> Color(0xFFB04655)
            UiSkin.SLATE -> Color(0xFF415867)
            else -> Color(0xFF4D3220)
        }
    val LeatherActive: Color
        get() = when (activeSkin) {
            UiSkin.BLUE -> Color(0xFF235B82)
            UiSkin.PINK -> Color(0xFFC95B6B)
            UiSkin.SLATE -> Color(0xFF536D7E)
            else -> Color(0xFF70523D)
        }
    val StitchCream: Color
        get() = when (activeSkin) {
            UiSkin.BLUE -> Color(0xFFC2E0FA)
            UiSkin.PINK -> Color(0xFFFFD4DC)
            UiSkin.SLATE -> Color(0xFFC4C4C4)
            else -> Color(0xFFD9C3A3)
        }
    val GoldTan: Color
        get() = when (activeSkin) {
            UiSkin.BLUE -> Color(0xFF99D0FF)
            UiSkin.PINK -> Color(0xFFFFE2E8)
            UiSkin.SLATE -> Color(0xFFB8B8B8)
            else -> Color(0xFFD9BE8C)
        }
    val Dash9_6: PathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 6f), 0f)
    val SepiaBg = Color(0xFFF3E7D3)
    val SepiaInk = Color(0xFF2B2118)
    val LightBg = Color(0xFFFAF8F5)
    val LightInk = Color(0xFF1A1A1A)
    val DarkBg = Color(0xFFD2D3CE)
    val DarkInk = Color(0xFF0E0E0E)
    val NightBg = Color(0xFF333333)
    val NightInk = Color(0xFFE6E6E6)
    val AntiqueBg = Color(0xFFDECBA2)
    val AntiqueInk = Color(0xFF241B12)
    val LibBg: Color
        get() = when (activeSkin) {
            UiSkin.BROWN -> Color(0xFFF3E7D3)
            UiSkin.BLUE -> Color(0xFFDCEBFA)
            UiSkin.PINK -> Color(0xFFFFD1DC)
            UiSkin.SLATE -> Color(0xFFE5EBEF)
        }
    val OnLibBg: Color
        get() = when (activeSkin) {
            UiSkin.PINK -> Color(0xFF111111)
            UiSkin.BLUE -> Color(0xFF072C46)
            UiSkin.SLATE -> Color(0xFF2F424E)
            else -> Color(0xFF3A2416)
        }

    fun pageBg(t: ReaderTheme) = when (t) {
        ReaderTheme.LIGHT -> LightBg
        ReaderTheme.SEPIA -> SepiaBg
        ReaderTheme.NEWS -> DarkBg
        ReaderTheme.DARK -> NightBg
        ReaderTheme.ANTIQUE -> AntiqueBg
        ReaderTheme.CLEAR -> Color.Transparent
        ReaderTheme.UI_SKIN -> LibBg
        ReaderTheme.ORIGINAL -> Color.White
    }

    fun pageInk(t: ReaderTheme) = when (t) {
        ReaderTheme.LIGHT -> LightInk
        ReaderTheme.SEPIA -> SepiaInk
        ReaderTheme.NEWS -> DarkInk
        ReaderTheme.DARK -> NightInk
        ReaderTheme.ANTIQUE -> AntiqueInk
        ReaderTheme.CLEAR -> Color.White
        ReaderTheme.UI_SKIN -> OnLibBg
        ReaderTheme.ORIGINAL -> Color(0xFF1A1A1A)
    }
}

private var cachedPapyrusBrush: androidx.compose.ui.graphics.ShaderBrush? = null

@Composable
fun Modifier.papyrusTileBg(active: Boolean): Modifier {
    if (!active) return this
    val brush = cachedPapyrusBrush ?: run {
        val img = ImageBitmap.imageResource(com.oleather.app.R.drawable.papyrus_tile)
        androidx.compose.ui.graphics.ShaderBrush(
            androidx.compose.ui.graphics.ImageShader(
                img,
                androidx.compose.ui.graphics.TileMode.Repeated,
                androidx.compose.ui.graphics.TileMode.Repeated
            )
        ).also { cachedPapyrusBrush = it }
    }
    return this.background(brush)
}

fun Modifier.stitchedBox(bg: Color = LeatherColors.LeatherDark, radius: Dp = 10.dp): Modifier =
    this
        .clip(RoundedCornerShape(radius))
        .background(bg)
        .drawBehind {
            val pad = 3.dp.toPx()
            val r = (radius - 2.dp).coerceAtLeast(2.dp).toPx()
            drawRoundRect(
                LeatherColors.StitchCream.copy(alpha = 0.78f),
                Offset(pad, pad),
                Size(size.width - pad * 2, size.height - pad * 2),
                CornerRadius(r, r),
                style = Stroke(1.2.dp.toPx(), pathEffect = LeatherColors.Dash9_6)
            )
        }

val LocalUiScale = compositionLocalOf { 1f }

@Composable
fun StitchedPill(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    scale: Float = LocalUiScale.current
) {
    Box(
        modifier
            .stitchedBox(
                if (selected) LeatherColors.LeatherMid else LeatherColors.LeatherDark,
                (10f * scale).dp
            )
            .border(
                if (selected) 1.5.dp else 0.dp,
                LeatherColors.GoldTan,
                RoundedCornerShape((10f * scale).dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = (9f * scale).dp, vertical = (6f * scale).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (selected) LeatherColors.GoldTan else Color.White,
            fontSize = (13f * scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
            )
        )
    }
}

object CustomFontStore {
    var family by androidx.compose.runtime.mutableStateOf<FontFamily>(FontFamily.Serif)
    var hasCustom by androidx.compose.runtime.mutableStateOf(false)
    var activeFile: java.io.File? = null
    private var scanned = false
    private fun valid(f: java.io.File): Boolean =
        f.exists() && f.length() in 1024L..52_428_800L && runCatching {
            val tf = android.graphics.Typeface.createFromFile(f)
            tf != null && tf != android.graphics.Typeface.DEFAULT
        }.getOrDefault(false)

    private fun fontFiles(dir: java.io.File): List<java.io.File> = dir.listFiles { f ->
        f.isFile && f.name.startsWith("user_custom_font_") && (f.name.endsWith(".ttf") || f.name.endsWith(
            ".otf"
        ))
    }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun init(ctx: android.content.Context) {
        if (activeFile != null && activeFile!!.exists()) return
        if (scanned) return
        scanned = true
        val f = fontFiles(ctx.filesDir).firstOrNull { valid(it) } ?: return
        runCatching {
            family = FontFamily(android.graphics.Typeface.createFromFile(f))
            activeFile = f
            hasCustom = true
        }
    }

    fun importUri(ctx: android.content.Context, uri: android.net.Uri): Boolean = runCatching {
        val tmp = java.io.File(ctx.filesDir, "user_custom_font.tmp")
        val ok = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(16384)
                var tot = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    tot += n
                    if (tot > 52_428_800L) return@use false
                    out.write(buf, 0, n)
                }
                true
            }
        } ?: false
        if (!ok || !valid(tmp)) {
            tmp.delete()
            return false
        }
        val hdr = tmp.inputStream().use {
            val b = ByteArray(4)
            if (it.read(b) == 4) String(b, Charsets.US_ASCII) else ""
        }
        val ext = if (hdr == "OTTO" || uri.toString().endsWith(".otf", true)) "otf" else "ttf"
        val dst = java.io.File(ctx.filesDir, "user_custom_font_${System.currentTimeMillis()}.$ext")
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
        fontFiles(ctx.filesDir).filter { it.name != dst.name }.forEach { it.delete() }
        val tf = android.graphics.Typeface.createFromFile(dst)
        family = FontFamily(tf)
        activeFile = dst
        hasCustom = true
        true
    }.getOrDefault(false)

    fun reset(ctx: android.content.Context) {
        runCatching {
            fontFiles(ctx.filesDir).forEach { it.delete() }
            java.io.File(ctx.filesDir, "user_custom_font.tmp").delete()
        }
        activeFile = null
        hasCustom = false
        family = FontFamily.Serif
    }
}
