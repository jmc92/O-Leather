package com.oleather.app.engine

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

internal object DocLegacyParser {
    private const val MAX_BYTES = 24_000_000L
    private const val ENDOFCHAIN = 0xFFFFFFFE.toInt()

    private data class DirEntry(val name: String, val type: Int, val startSect: Int, val size: Long)

    private fun msgBook(text: String): LoadedBook =
        LoadedBook(1, listOf(ReflowPage(1, listOf(ContentBlock.Paragraph(text)))))

    fun load(ctx: Context, uri: Uri): LoadedBook {
        MultiFormatEngine.textBookCache.get(uri.toString())?.let { return it }
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var tot = 0L
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                tot += n
                if (tot > MAX_BYTES) return msgBook("This DOC file exceeds the 24 MB memory safety limit.")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return LoadedBook(1, emptyList())
        if (bytes.size < 512) return msgBook("Invalid or empty DOC file.")
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.getLong(0) != 0xE11AB1A1E011CFD0uL.toLong()) return returnFallback(bytes)
        val secShift = (bb.getShort(30).toInt() and 0xFFFF).coerceIn(9, 12)
        val miniShift = (bb.getShort(32).toInt() and 0xFFFF).coerceIn(3, 9)
        val secSize = 1 shl secShift
        val miniSize = 1 shl miniShift
        val maxSect = ((bytes.size - 512) / secSize).coerceAtLeast(0)
        fun sectOff(s: Int): Int = 512 + s * secSize
        fun readInt32(off: Int): Int =
            if (off >= 0 && off + 4 <= bytes.size) bb.getInt(off) else ENDOFCHAIN

        val numFatSect = bb.getInt(44).coerceIn(0, maxSect)
        val firstDirSect = bb.getInt(48)
        val miniCutoff = bb.getInt(56)
        val firstMiniFatSect = bb.getInt(60)
        val numMiniFatSect = bb.getInt(64).coerceIn(0, maxSect)
        var difatS = bb.getInt(68)
        val numDifatSect = bb.getInt(72).coerceIn(0, maxSect)
        val fatSectors = ArrayList<Int>(numFatSect)
        for (i in 0 until 109) {
            if (fatSectors.size >= numFatSect) break
            val s = bb.getInt(76 + i * 4)
            if (s in 0 until maxSect) fatSectors.add(s)
        }
        var difatHops = 0
        val perSectInts = secSize / 4
        while (difatS in 0 until maxSect && fatSectors.size < numFatSect && difatHops++ < numDifatSect + 2) {
            val base = sectOff(difatS)
            for (i in 0 until perSectInts - 1) {
                if (fatSectors.size >= numFatSect) break
                val s = readInt32(base + i * 4)
                if (s in 0 until maxSect) fatSectors.add(s)
            }
            difatS = readInt32(base + (perSectInts - 1) * 4)
        }
        val fat = IntArray(fatSectors.size * perSectInts) { ENDOFCHAIN }
        for ((idx, fs) in fatSectors.withIndex()) {
            val base = sectOff(fs)
            for (j in 0 until perSectInts) fat[idx * perSectInts + j] = readInt32(base + j * 4)
        }
        fun readStream(start: Int, limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            var cur = start
            var steps = 0
            while (cur in 0 until maxSect && steps++ <= maxSect && out.size() < limit) {
                val off = sectOff(cur)
                val len = minOf(secSize, minOf(bytes.size - off, limit - out.size()))
                if (len <= 0) break
                out.write(bytes, off, len)
                cur = if (cur < fat.size) fat[cur] else ENDOFCHAIN
            }
            return out.toByteArray()
        }

        val dirBytes = readStream(firstDirSect, 4_000_000)
        val entries = mutableListOf<DirEntry>()
        val db = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (off in 0 until (dirBytes.size - 127) step 128) {
            val nLen = (db.getShort(off + 64).toInt() and 0xFFFF).coerceIn(0, 64)
            val tp = db.get(off + 66).toInt() and 0xFF
            val sec = db.getInt(off + 116)
            val sz = db.getLong(off + 120)
            if (nLen >= 2) {
                val name =
                    String(dirBytes, off, nLen - 2, Charsets.UTF_16LE).filter { it.code >= 32 }
                entries.add(DirEntry(name, tp, sec, sz))
            }
        }
        val root = entries.firstOrNull { it.type == 5 }
        val miniStream = if (root != null && root.size > 0L) readStream(
            root.startSect, root.size.coerceAtMost(16_000_000L).toInt()
        ) else ByteArray(0)
        val miniFatBytes = if (numMiniFatSect > 0) readStream(
            firstMiniFatSect, numMiniFatSect * secSize
        ) else ByteArray(0)
        val miniFat = IntArray(miniFatBytes.size / 4) { i ->
            ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(i * 4)
        }

        fun openEntry(ent: DirEntry): ByteArray {
            val lim = ent.size.coerceAtMost(20_000_000L).toInt()
            if (lim <= 0) return ByteArray(0)
            if (lim < miniCutoff && miniStream.isNotEmpty() && miniFat.isNotEmpty()) {
                val out = ByteArrayOutputStream()
                var cur = ent.startSect
                var steps = 0
                val maxMini = miniStream.size / miniSize
                while (cur in 0 until maxMini && steps++ <= maxMini && out.size() < lim) {
                    val off = cur * miniSize
                    val len = minOf(miniSize, minOf(miniStream.size - off, lim - out.size()))
                    if (len <= 0) break
                    out.write(miniStream, off, len)
                    cur = if (cur < miniFat.size) miniFat[cur] else ENDOFCHAIN
                }
                return out.toByteArray()
            }
            return readStream(ent.startSect, lim)
        }

        val wordEnt =
            entries.firstOrNull { it.name.equals("worddocument", true) } ?: return returnFallback(
                bytes
            )
        val wordDoc = openEntry(wordEnt)
        if (wordDoc.size < 1472) return returnFallback(bytes)
        val wb = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        if ((wb.getShort(0)
                .toInt() and 0xFFFF) != 0xA5EC
        ) return msgBook("Unsupported legacy DOC version (requires Word 97-2003 format).")
        val flags = wb.getShort(10).toInt() and 0xFFFF
        if ((flags and 0x0100) != 0) return msgBook("This DOC document is encrypted or password-protected.")
        val tableName = if ((flags and 0x0200) != 0) "1Table" else "0Table"
        val tableEnt =
            entries.firstOrNull { it.name.equals(tableName, true) } ?: entries.firstOrNull {
                it.name.equals("1Table", true) || it.name.equals(
                    "0Table", true
                )
            } ?: return returnFallback(wordDoc)
        val tableBytes = openEntry(tableEnt)
        val rawText = extractPieceText(wordDoc, tableBytes, wb.getInt(0x01A2), wb.getInt(0x01A6))
            ?: return returnFallback(wordDoc)
        return buildBook(rawText).also { MultiFormatEngine.textBookCache.put(uri.toString(), it) }
    }

    private fun extractPieceText(
        wordDoc: ByteArray, tableB: ByteArray, fcClx: Int, lcbClx: Int
    ): String? {
        if (fcClx < 0 || lcbClx <= 0 || fcClx.toLong() + lcbClx.toLong() > tableB.size.toLong()) return null
        var pos = fcClx
        val end = fcClx + lcbClx
        val tb = ByteBuffer.wrap(tableB).order(ByteOrder.LITTLE_ENDIAN)
        while (pos < end) {
            val tag = tableB[pos++].toInt() and 0xFF
            if (tag == 0x01) {
                if (pos + 2 > end) return null
                pos += 2 + (tb.getShort(pos).toInt() and 0xFFFF)
            } else if (tag == 0x02) {
                if (pos + 4 > end) return null
                val lcb = tb.getInt(pos)
                pos += 4
                if (lcb < 4 || pos + lcb > end) return null
                val n = (lcb - 4) / 12
                if (n <= 0) return null
                val sb = StringBuilder()
                val pcdStart = pos + (n + 1) * 4
                if (pcdStart + n * 8 > end) return null
                val cp1252 = Charset.forName("windows-1252")
                for (i in 0 until n) {
                    val chCnt = tb.getInt(pos + (i + 1) * 4) - tb.getInt(pos + i * 4)
                    if (chCnt <= 0) continue
                    val fcRaw = tb.getInt(pcdStart + i * 8 + 2)
                    val fc = fcRaw and 0x3FFFFFFF
                    if ((fcRaw and 0x40000000) != 0) {
                        val off = fc ushr 1
                        if (off < wordDoc.size) {
                            val len =
                                chCnt.coerceAtMost(wordDoc.size - off); if (len > 0) sb.append(
                                String(wordDoc, off, len, cp1252)
                            )
                        }
                    } else {
                        if (fc < wordDoc.size) {
                            val byteLen =
                                (chCnt * 2).coerceAtMost(wordDoc.size - fc); if (byteLen >= 2) sb.append(
                                String(wordDoc, fc, byteLen, Charsets.UTF_16LE)
                            )
                        }
                    }
                }
                return sb.toString()
            } else break
        }
        return null
    }

    private fun returnFallback(bytes: ByteArray): LoadedBook =
        buildBook(String(bytes, Charsets.UTF_8))

    private fun buildBook(raw: String): LoadedBook {
        val cleaned = raw.replace(Regex("\\u0013[^\\u0015]*\\u0015"), "")
            .replace('\u0007', '\n')
            .replace('\r', '\n')
            .replace(Regex("[\\x00-\\x08\\x0B-\\x1F]"), "")
        val pages = mutableListOf<ReflowPage>()
        val cur = mutableListOf<ContentBlock>()
        var chars = 0
        for (line in cleaned.split('\n')) {
            val t = line.trim()
            if (t.isEmpty()) continue
            val isH = t.length < 72 && (t == t.uppercase() || t.startsWith(
                "CHAPTER", true
            ) || t.startsWith("PART ", true))
            if ((isH || chars > 2200) && cur.isNotEmpty()) {
                pages.add(ReflowPage(pages.size + 1, cur.toList()))
                cur.clear()
                chars = 0
            }
            cur.add(if (isH) ContentBlock.Heading(t) else ContentBlock.Paragraph(t))
            chars += t.length
        }
        if (cur.isNotEmpty()) pages.add(ReflowPage(pages.size + 1, cur))
        return LoadedBook(pages.size.coerceAtLeast(1), pages)
    }
}
