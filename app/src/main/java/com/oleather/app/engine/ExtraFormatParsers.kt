package com.oleather.app.engine

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

internal object ExtraFormatParsers {
    fun loadMobiOrAzw3(ctx: Context, uri: Uri): LoadedBook = Azw3MobiParser.load(ctx, uri)
    internal fun makeHuff(src: ByteArray, offs: IntArray, startRec: Int, count: Int) =
        HuffCdic(src, offs, startRec, count)

    internal fun trimRec(src: ByteArray, s: Int, end: Int, flags: Int) =
        trimTrailing(src, s, end, flags)

    internal fun palmDoc(src: ByteArray, start: Int, end: Int, out: ByteArrayOutputStream) =
        decompressPalmDoc(src, start, end, out)

    // Strips MOBI/KF8 trailing multibyte overlap and extra record entries indicated by exFlags
    private fun trimTrailing(src: ByteArray, s: Int, end: Int, flags: Int): Int {
        var e = end
        for (bit in 15 downTo 1) if ((flags and (1 shl bit)) != 0 && e > s) {
            var v = 0
            var q = e - 1
            while (q > s && (src[q - 1].toInt() and 0x80) == 0) q--
            for (k in q until e) v = (v shl 7) or (src[k].toInt() and 0x7F)
            if (v > 0 && e - v >= s) e -= v
        }
        if ((flags and 1) != 0 && e > s) {
            val n = (src[e - 1].toInt() and 3) + 1
            if (e - n >= s) e -= n
        }
        return e
    }

    // Canonical Huffman + CDIC phrase-dictionary decoder used by high-compression AZW3/MOBI files
    internal class HuffCdic(src: ByteArray, offs: IntArray, startRec: Int, count: Int) {
        private val dict1 = IntArray(256)
        private val minCode = LongArray(33)
        private val maxCode = LongArray(33)
        private val slices = ArrayList<Pair<ByteArray, Int>>()

        init {
            require(count >= 2 && startRec >= 0 && startRec + count <= offs.size)
            val hb = ByteBuffer.wrap(src)
            val hs = offs[startRec]
            require(hs >= 0 && hs + 24 <= src.size)
            val off1 = hb.getInt(hs + 16)
            val off2 = hb.getInt(hs + 20)
            require(off1 >= 0 && hs.toLong() + off1 + 256 * 4 <= src.size && off2 >= 0 && hs.toLong() + off2 + 32 * 8 <= src.size)
            for (i in 0..255) dict1[i] = hb.getInt(hs + off1 + i * 4)
            for (i in 1..32) {
                val mn = hb.getInt(hs + off2 + (i - 1) * 8).toLong() and 0xFFFFFFFFL
                val mx = hb.getInt(hs + off2 + (i - 1) * 8 + 4).toLong() and 0xFFFFFFFFL
                minCode[i] = mn shl (32 - i)
                maxCode[i] = ((mx + 1L) shl (32 - i)) - 1L
            }
            for (ci in 1 until count) {
                val cs = offs[startRec + ci]
                require(cs >= 0 && cs + 32 <= src.size)
                val phrases = hb.getInt(cs + 12)
                val bits = hb.getInt(cs + 16)
                require(bits in 1..20)
                val n = minOf(phrases - slices.size, 1 shl bits).coerceIn(0, 4096)
                require(cs.toLong() + 32 + n * 2 <= src.size)
                for (pi in 0 until n) {
                    val pOff = hb.getShort(cs + 32 + pi * 2).toInt() and 0xFFFF
                    require(cs.toLong() + 34 + pOff <= src.size)
                    val meta = hb.getShort(cs + 32 + pOff).toInt() and 0xFFFF
                    val len = meta and 0x7FFF
                    val flag = meta and 0x8000
                    slices.add(
                        src.copyOfRange(
                            cs + 34 + pOff, (cs + 34 + pOff + len).coerceAtMost(src.size)
                        ) to flag
                    )
                }
            }
        }

        fun decode(
            src: ByteArray, start: Int, end: Int, out: ByteArrayOutputStream, depth: Int = 0
        ) {
            var bitPos = 0
            val totalBits = (end - start) * 8
            fun peek32(bp: Int): Long {
                var acc = 0L
                for (k in 0..4) {
                    val idx = start + (bp shr 3) + k
                    val b = if (idx < end) (src[idx].toLong() and 0xFFL) else 0L
                    acc = (acc shl 8) or b
                }
                return (acc ushr (8 - (bp and 7))) and 0xFFFFFFFFL
            }

            fun emitSlice(idx: Int, depth: Int) {
                if (idx !in slices.indices || depth > 16) return
                val (sl, flg) = slices[idx]
                if (flg != 0) out.write(sl) else decode(sl, 0, sl.size, out, depth + 1)
            }
            while (bitPos < totalBits) {
                val w = peek32(bitPos)
                val v = dict1[(w ushr 24).toInt() and 0xFF]
                var cLen = v and 0x1F
                val term = (v and 0x80) != 0
                var maxC = (v.toLong() ushr 8) and 0xFFFFFFL
                if (!term) {
                    while (cLen < 32 && w < minCode[cLen]) cLen++
                    maxC = maxCode[cLen] ushr (32 - cLen)
                }
                if (cLen <= 0 || bitPos + cLen > totalBits) break
                val code = w ushr (32 - cLen)
                bitPos += cLen
                emitSlice((maxC - code).toInt(), depth)
            }
        }
    }

    // PalmDoc LZ77 decompression: 0x09..0x7F literal, 0x01..0x08 raw run, 0x80..0xBF 11-bit back-reference + 3-bit length
    private fun decompressPalmDoc(
        src: ByteArray, start: Int, end: Int, out: ByteArrayOutputStream
    ) {
        var buf = ByteArray(65536)
        var len = 0
        var p = start
        fun put(b: Int) {
            if (len >= buf.size) buf = buf.copyOf(buf.size * 2)
            buf[len++] = b.toByte()
        }
        while (p < end) {
            val c = src[p++].toInt() and 0xFF
            when {
                c == 0 || c in 9..0x7F -> put(c)
                c in 1..8 -> repeat(c) { if (p < end) put(src[p++].toInt() and 0xFF) }
                c in 0x80..0xBF -> if (p < end) {
                    val v = ((c shl 8) or (src[p++].toInt() and 0xFF)) and 0x3FFF
                    val dist = v shr 3
                    val run = (v and 7) + 3
                    if (dist > 0 && dist <= len) repeat(run) { put(buf[len - dist].toInt() and 0xFF) }
                }

                else -> {
                    put(0x20)
                    put(c xor 0x80)
                }
            }
        }
        out.write(buf, 0, len)
    }

    fun loadRtf(ctx: Context, uri: Uri): LoadedBook {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var tot = 0L
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                tot += n
                if (tot > 24_000_000L) return LoadedBook(
                    1, listOf(
                        ReflowPage(
                            1,
                            listOf(ContentBlock.Paragraph("This RTF file exceeds the 24 MB memory safety limit. Split the document before opening."))
                        )
                    )
                )
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return LoadedBook(1, emptyList())
        val cs = java.nio.charset.Charset.forName("windows-1252")
        val raw = String(bytes, cs)
        // RTF control destinations whose entire {...} group should be ignored rather than rendered as body text
        val skipHdrs = setOf(
            "fonttbl",
            "colortbl",
            "stylesheet",
            "info",
            "pict",
            "header",
            "footer",
            "headerl",
            "headerr",
            "footerl",
            "footerr",
            "fldinst",
            "object",
            "shpinst",
            "datastore",
            "themedata",
            "colorschememapping",
            "latentstyles",
            "xmlnstbl",
            "listtable",
            "listoverridetable"
        )
        val sb = StringBuilder()
        var i = 0
        var depth = 0
        var skipDepth = Int.MAX_VALUE
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '{') {
                depth++
                i++
                if (skipDepth == Int.MAX_VALUE) {
                    while (i < raw.length && (raw[i] == ' ' || raw[i] == '\r' || raw[i] == '\n')) i++
                    if (i + 1 < raw.length && raw[i] == '\\' && raw[i + 1] == '*') {
                        skipDepth = depth
                        i += 2
                    } else if (i + 1 < raw.length && raw[i] == '\\' && raw[i + 1].isLetter()) {
                        var j = i + 1
                        while (j < raw.length && raw[j].isLetter()) j++
                        if (raw.substring(i + 1, j).lowercase() in skipHdrs) skipDepth = depth
                    }
                }
            } else if (ch == '}') {
                if (depth == skipDepth) skipDepth = Int.MAX_VALUE
                depth = (depth - 1).coerceAtLeast(0)
                i++
            } else if (skipDepth != Int.MAX_VALUE) {
                if (ch == '\\' && i + 1 < raw.length) i += 2 else i++
            } else if (ch == '\\' && i + 1 < raw.length) {
                val nx = raw[i + 1]
                when {
                    nx == '\\' || nx == '{' || nx == '}' -> {
                        sb.append(nx)
                        i += 2
                    }

                    nx == '\'' && i + 3 < raw.length -> {
                        val h = raw.substring(i + 2, i + 4).toIntOrNull(16)
                        if (h != null) {
                            sb.append(String(byteArrayOf(h.toByte()), cs))
                            i += 4
                        } else i += 2
                    }

                    nx.isLetter() -> {
                        var j = i + 1
                        while (j < raw.length && raw[j].isLetter()) j++
                        val cw = raw.substring(i + 1, j)
                        var k = j
                        if (k < raw.length && raw[k] == '-') k++
                        while (k < raw.length && raw[k].isDigit()) k++
                        val num = if (k > j) raw.substring(j, k).toIntOrNull() else null
                        if (k < raw.length && raw[k] == ' ') k++
                        when {
                            cw == "par" || cw == "line" -> sb.append("\n\n")
                            cw == "tab" -> sb.append("  ")
                            // Map Private Use Area bullets (U+E000..U+F8FF) to standard bullets and skip ANSI fallback chars
                            cw == "u" && num != null -> {
                                val rawUc = if (num < 0) num + 65536 else num
                                val uc = if (rawUc in 0xE000..0xF8FF) 0x2022 else rawUc
                                sb.append(uc.toChar())
                                while (k < raw.length && (raw[k] == '?' || raw[k] == ' ')) k++
                            }
                        }
                        i = k
                    }

                    else -> i += 2
                }
            } else {
                if (ch != '\r' && ch != '\n') sb.append(ch)
                i++
            }
        }
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        for (p in sb.toString()
            .replace("\u2022?", "\u2022 ")
            .replace(Regex("\u2022\\s+"), "\u2022 ")
            .split(Regex("\\n\\s*\\n"))) {
            val t = p.trim()
            if (t.isEmpty()) continue
            if (chars > 2200 && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            cur.add(ContentBlock.Paragraph(t))
            chars += t.length
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        return LoadedBook(pages.size.coerceAtLeast(1), pages)
    }
}