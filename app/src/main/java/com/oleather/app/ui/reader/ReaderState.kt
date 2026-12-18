package com.oleather.app.ui.reader

import android.content.Context
import com.oleather.app.ui.theme.*
import java.security.MessageDigest

data class ReaderPrefs(
        val mode: ReaderMode = ReaderMode.BOOK,
        val theme: ReaderTheme = ReaderTheme.SEPIA,
        val font: ReaderFont = ReaderFont.SERIF,
        val fontSize: Float = 18f,
        val marginDp: Int = 8,
        val lineSpacing: Float = 1.45f,
        val beforeReflow: Boolean = true,
        val dynamicFill: Boolean = true,
        val blendImages: Boolean = true,
        val contrastFix: Boolean = false,
        val autoHideUi: Boolean = false,
        val titleBanner: Boolean = true,
        val orientation: Int = 0,
        val edgeBrightness: Boolean = true,
        val fanSlots: List<FanSlot> = emptyList(),
        val keepAwake: Boolean = true,
        val twoColumn: Boolean = false,
        val bigUi: Boolean = false,
        val advancedReflow: Boolean = false,
        val centerOffsetDp: Int = 0,
        val ttsRate: Float = 1.0f,
        val ttsPitch: Float = 1.0f,
        val ttsAutoTurn: Boolean = true,
        val ttsVoiceName: String = ""
        ,
        val musicianMode: Boolean = false,
        val musicianSpeed: Int = 3,
        val autoBackup: Boolean = true,
        val ttsBgService: Boolean = false,
        val uiSkin: UiSkin = UiSkin.BROWN,
        val leftHandUi: Boolean = false,
        val fontColorArgb: Int = 0,
        val linkColorArgb: Int = 0,
        val perBookPrefs: Boolean = false
)

private fun android.content.SharedPreferences.gf(k: String, d: Float): Float = (all[k] as? Number)?.toFloat()
        ?: d

private fun android.content.SharedPreferences.gi(k: String, d: Int): Int = (all[k] as? Number)?.toInt()
        ?: d

object PrefsStore {
    private fun bookKey(uri: String): String = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray(Charsets.UTF_8)).take(16).joinToString(""
    ) { "%02x".format(it) }

    fun load(ctx: Context): ReaderPrefs {
        CustomFontStore.init(ctx)
        val p = ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE)
        val slots = p.getString("slots", null)?.split(",")?.mapNotNull { runCatching { FanSlot.valueOf(it) }.getOrNull() }.orEmpty()
        return ReaderPrefs(runCatching {
            ReaderMode.valueOf((p.getString("mode", "BOOK") ?: "BOOK"))
        }.getOrDefault(ReaderMode.BOOK), runCatching {
            ReaderTheme.valueOf((p.getString("theme", "SEPIA") ?: "SEPIA"))
        }.getOrDefault(ReaderTheme.SEPIA), runCatching {
            ReaderFont.valueOf((p.getString("font", "SERIF") ?: "SERIF"))
        }.getOrDefault(ReaderFont.SERIF), p.gf("fsize", 18f), p.gi("margin", 8), p.gf("space", 1.45f), p.getBoolean("raw", true), p.getBoolean("fill", true), p.getBoolean("blend", true), p.getBoolean("cfix", false), p.getBoolean("autohide", false), p.getBoolean("tbanner", true), p.gi("orient", 0), p.getBoolean("ebright", true), slots, p.getBoolean("kawake", true), p.getBoolean("twocol", false), p.getBoolean("bigui", false), p.getBoolean("advreflow", false), p.gi("coff", 0), p.gf("ttsrate", 1.0f), p.gf("ttspitch", 1.0f), p.getBoolean("ttsauto", true), p.getString("ttsvoice", ""
        ) ?: ""
                , p.getBoolean("musician", false), p.gi("mspeed", 3), p.getBoolean("autobkp", true), p.getBoolean("ttsbg", false), runCatching {
            UiSkin.valueOf(p.getString("uiskin", "BROWN") ?: "BROWN")
        }.getOrDefault(UiSkin.BROWN), p.getBoolean("lefthand", false), p.gi("fcol", 0), p.gi("lcol", 0), false).also { LeatherColors.activeSkin = it.uiSkin }
    }

    fun save(ctx: Context, r: ReaderPrefs) {
        ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE).edit().putString("mode", r.mode.name).putString("theme", r.theme.name).putString("font", r.font.name).putFloat("fsize", r.fontSize).putInt("margin", r.marginDp).putFloat("space", r.lineSpacing).putBoolean("raw", r.beforeReflow).putBoolean("fill", r.dynamicFill).putBoolean("blend", r.blendImages).putBoolean("cfix", r.contrastFix).putBoolean("autohide", r.autoHideUi).putBoolean("tbanner", r.titleBanner).putInt("orient", r.orientation).putBoolean("ebright", r.edgeBrightness).putBoolean("kawake", r.keepAwake).putBoolean("twocol", r.twoColumn).putBoolean("bigui", r.bigUi).putBoolean("advreflow", r.advancedReflow).putInt("coff", r.centerOffsetDp).putFloat("ttsrate", r.ttsRate).putFloat("ttspitch", r.ttsPitch).putBoolean("ttsauto", r.ttsAutoTurn).putString("ttsvoice", r.ttsVoiceName).putBoolean("musician", r.musicianMode).putInt("mspeed", r.musicianSpeed).putBoolean("autobkp", r.autoBackup).putBoolean("ttsbg", r.ttsBgService).putString("uiskin", r.uiSkin.name).putBoolean("lefthand", r.leftHandUi).putInt("fcol", r.fontColorArgb).putInt("lcol", r.linkColorArgb).putString("slots", r.fanSlots.joinToString(",") { it.name }).apply()
    }

    fun loadBook(ctx: Context, uri: String): ReaderPrefs {
        val g = load(ctx);
        val bp = ctx.getSharedPreferences("oleather_book_prefs", Context.MODE_PRIVATE);
        val sk = bookKey(uri);
        val lk = uri.hashCode().toString();
        val k = if (bp.getBoolean(sk + "_on", false)) sk else if (bp.getBoolean(lk + "_on", false)) lk else return g; return g.copy(mode = runCatching {
            ReaderMode.valueOf(bp.getString(k + "_mode", g.mode.name) ?: g.mode.name)
        }.getOrDefault(g.mode), theme = runCatching {
            ReaderTheme.valueOf(bp.getString(k + "_theme", g.theme.name) ?: g.theme.name)
        }.getOrDefault(g.theme), font = runCatching {
            ReaderFont.valueOf(bp.getString(k + "_font", g.font.name) ?: g.font.name)
        }.getOrDefault(g.font), fontSize = bp.gf(k + "_fsize", g.fontSize), marginDp = bp.gi(k + "_margin", g.marginDp), lineSpacing = bp.gf(k + "_space", g.lineSpacing), beforeReflow = bp.getBoolean(k + "_raw", g.beforeReflow), dynamicFill = bp.getBoolean(k + "_fill", g.dynamicFill), contrastFix = bp.getBoolean(k + "_cfix", g.contrastFix), twoColumn = bp.getBoolean(k + "_twocol", g.twoColumn), advancedReflow = bp.getBoolean(k + "_advreflow", g.advancedReflow), centerOffsetDp = bp.gi(k + "_coff", g.centerOffsetDp), fontColorArgb = bp.gi(k + "_fcol", g.fontColorArgb), linkColorArgb = bp.gi(k + "_lcol", g.linkColorArgb), perBookPrefs = true)
    }

    fun saveBook(ctx: Context, uri: String, r: ReaderPrefs) {
        val bp = ctx.getSharedPreferences("oleather_book_prefs", Context.MODE_PRIVATE);
        val k = bookKey(uri);
        val lk = uri.hashCode().toString(); if (!r.perBookPrefs) {
            bp.edit().remove(k + "_on").remove(lk + "_on").apply(); save(ctx, r); return
        }; bp.edit().remove(lk + "_on").putBoolean(k + "_on", true).putString(k + "_mode", r.mode.name).putString(k + "_theme", r.theme.name).putString(k + "_font", r.font.name).putFloat(k + "_fsize", r.fontSize).putInt(k + "_margin", r.marginDp).putFloat(k + "_space", r.lineSpacing).putBoolean(k + "_raw", r.beforeReflow).putBoolean(k + "_fill", r.dynamicFill).putBoolean(k + "_cfix", r.contrastFix).putBoolean(k + "_twocol", r.twoColumn).putBoolean(k + "_advreflow", r.advancedReflow).putInt(k + "_coff", r.centerOffsetDp).putInt(k + "_fcol", r.fontColorArgb).putInt(k + "_lcol", r.linkColorArgb).apply(); ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE).edit().putFloat("ttsrate", r.ttsRate).putFloat("ttspitch", r.ttsPitch).putBoolean("ttsauto", r.ttsAutoTurn).putString("ttsvoice", r.ttsVoiceName).putBoolean("ttsbg", r.ttsBgService).putBoolean("musician", r.musicianMode).putInt("mspeed", r.musicianSpeed).putBoolean("autohide", r.autoHideUi).putBoolean("tbanner", r.titleBanner).putInt("orient", r.orientation).putBoolean("ebright", r.edgeBrightness).putBoolean("kawake", r.keepAwake).putBoolean("bigui", r.bigUi).putBoolean("lefthand", r.leftHandUi).putBoolean("autobkp", r.autoBackup).putString("uiskin", r.uiSkin.name).putString("slots", r.fanSlots.joinToString(",") { it.name }).apply()
    }
}
