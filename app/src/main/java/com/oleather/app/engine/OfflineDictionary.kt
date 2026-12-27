package com.oleather.app.engine

import android.content.Context
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

object OfflineDictionary {
    private val hitCache = LruCache<String, String>(64)
    private val edgeTrim = Regex("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$")
    private val irregulars = mapOf(
        "children" to "child",
        "men" to "man",
        "women" to "woman",
        "feet" to "foot",
        "teeth" to "tooth",
        "geese" to "goose",
        "mice" to "mouse",
        "people" to "person",
        "leaves" to "leaf",
        "lives" to "life",
        "knives" to "knife",
        "wives" to "wife",
        "wolves" to "wolf",
        "thieves" to "thief",
        "halves" to "half",
        "went" to "go",
        "gone" to "go",
        "was" to "be",
        "were" to "be",
        "been" to "be",
        "had" to "have",
        "has" to "have",
        "did" to "do",
        "done" to "do",
        "said" to "say",
        "made" to "make",
        "knew" to "know",
        "known" to "know",
        "thought" to "think",
        "took" to "take",
        "taken" to "take",
        "saw" to "see",
        "seen" to "see",
        "came" to "come",
        "gave" to "give",
        "given" to "give",
        "found" to "find",
        "told" to "tell",
        "felt" to "feel",
        "left" to "leave",
        "brought" to "bring",
        "began" to "begin",
        "begun" to "begin",
        "kept" to "keep",
        "held" to "hold",
        "wrote" to "write",
        "written" to "write",
        "stood" to "stand",
        "heard" to "hear",
        "let" to "let",
        "meant" to "mean",
        "met" to "meet",
        "ran" to "run",
        "paid" to "pay",
        "sat" to "sit",
        "spoke" to "speak",
        "spoken" to "speak",
        "led" to "lead",
        "grew" to "grow",
        "grown" to "grow",
        "fell" to "fall",
        "fallen" to "fall",
        "sent" to "send",
        "built" to "build",
        "spent" to "spend",
        "caught" to "catch",
        "taught" to "teach",
        "bought" to "buy",
        "fought" to "fight",
        "sought" to "seek",
        "better" to "good",
        "best" to "good",
        "worse" to "bad",
        "worst" to "bad",
        "further" to "far",
        "furthest" to "far"
    )

    private fun compareUnsignedUtf8(a: ByteArray, b: ByteArray): Int {
        val minLen = minOf(a.size, b.size)
        for (i in 0 until minLen) {
            val av = a[i].toInt() and 0xFF
            val bv = b[i].toInt() and 0xFF
            if (av != bv) return av - bv
        }
        return a.size - b.size
    }

    // Seeks backward to the nearest newline and reads one full TSV record from the uncompressed asset
    private fun readLineAt(
        ch: FileChannel, base: Long, end: Long, pos: Long
    ): Triple<Long, Long, String>? {
        if (pos < base || pos >= end) return null
        val chunk = 4096
        var lineStart = pos
        val backBuf = ByteBuffer.allocate(chunk)
        while (lineStart > base) {
            val readStart = maxOf(base, lineStart - chunk)
            val len = (lineStart - readStart).toInt()
            backBuf.clear()
            backBuf.limit(len)
            ch.read(backBuf, readStart)
            val arr = backBuf.array()
            var foundNl = -1
            for (i in len - 1 downTo 0) {
                if (arr[i] == 10.toByte()) {
                    foundNl = i
                    break
                }
            }
            if (foundNl >= 0) {
                lineStart = readStart + foundNl + 1
                break
            }
            lineStart = readStart
        }
        val out = ByteArrayOutputStream()
        val fwdBuf = ByteBuffer.allocate(chunk)
        var cursor = lineStart
        while (cursor < end) {
            val len = minOf(chunk.toLong(), end - cursor).toInt()
            fwdBuf.clear()
            fwdBuf.limit(len)
            val n = ch.read(fwdBuf, cursor)
            if (n <= 0) break
            val arr = fwdBuf.array()
            var nlIdx = -1
            for (i in 0 until n) {
                if (arr[i] == 10.toByte()) {
                    nlIdx = i
                    break
                }
            }
            if (nlIdx >= 0) {
                out.write(arr, 0, nlIdx)
                cursor += nlIdx + 1
                break
            }
            out.write(arr, 0, n)
            cursor += n
            if (out.size() > 16384) break
        }
        val text = out.toString("UTF-8").trimEnd('\r')
        return Triple(lineStart, cursor, text)
    }

    // Binary-searches offline_dict.tsv directly on disk via FileChannel so we never load the dictionary into RAM
    private fun binaryLookup(ctx: Context, key: String): String? {
        hitCache.get(key)?.let { return it }
        val targetBytes = key.toByteArray(Charsets.UTF_8)
        val found = runCatching {
            ctx.assets.openFd("offline_dict.tsv").use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val base = afd.startOffset
                    val end = afd.startOffset + afd.length
                    var lo = base
                    var hi = end - 1
                    var steps = 0
                    while (lo <= hi && steps++ < 64) {
                        val mid = lo + ((hi - lo) ushr 1)
                        val lineInfo = readLineAt(ch, base, end, mid) ?: break
                        val (lStart, lNext, line) = lineInfo
                        val tab = line.indexOf("\t")
                        val wBytes = (if (tab > 0) line.substring(
                            0, tab
                        ) else line).toByteArray(Charsets.UTF_8)
                        val cmp = compareUnsignedUtf8(wBytes, targetBytes)
                        if (cmp == 0 && tab > 0) {
                            return@use line.substring(tab + 1).trim()
                        } else if (cmp < 0) {
                            if (lNext <= lo) break
                            lo = lNext
                        } else {
                            if (lStart - 1 >= hi) break
                            hi = lStart - 1
                        }
                    }
                    null
                }
            }
        }.getOrElse {
            runCatching {
                ctx.assets.open("offline_dict.tsv").bufferedReader().useLines { lines ->
                    val pref = "$key\t"
                    lines.firstOrNull { it.startsWith(pref) }?.substringAfter("\t")?.trim()
                }
            }.getOrNull()
        }
        if (!found.isNullOrEmpty()) hitCache.put(key, found)
        return found
    }

    private fun candidatesFor(w: String): List<String> = buildList {
        add(w)
        irregulars[w]?.let { add(it) }
        if (w.endsWith("ies") && w.length > 4) add(w.dropLast(3) + "y")
        if (w.endsWith("ied") && w.length > 4) add(w.dropLast(3) + "y")
        if (w.endsWith("es") && w.length > 3) add(w.dropLast(2))
        if (w.endsWith("s") && w.length > 2) add(w.dropLast(1))
        if (w.endsWith("ed") && w.length > 3) {
            add(w.dropLast(2))
            add(w.dropLast(1))
            if (w.length > 4 && w[w.length - 3] == w[w.length - 4]) add(w.dropLast(3))
        }
        if (w.endsWith("ing") && w.length > 4) {
            val stem = w.dropLast(3)
            add(stem)
            add(stem + "e")
            if (stem.length > 2 && stem.last() == stem[stem.length - 2]) add(stem.dropLast(1))
        }
        if (w.endsWith("ly") && w.length > 4) add(w.dropLast(2))
        if (w.endsWith("er") && w.length > 4) {
            add(w.dropLast(2))
            add(w.dropLast(1))
        }
        if (w.endsWith("est") && w.length > 5) {
            add(w.dropLast(3))
            add(w.dropLast(2))
        }
        if (w.endsWith("ness") && w.length > 6) add(w.dropLast(4))
        if (w.endsWith("ment") && w.length > 6) add(w.dropLast(4))
        if (w.endsWith("ful") && w.length > 5) add(w.dropLast(3))
        if (w.endsWith("less") && w.length > 6) add(w.dropLast(4))
    }.distinct()

    private fun lookupSingle(ctx: Context, token: String): String? {
        val w = token.trim().replace(edgeTrim, "").lowercase()
        if (w.isEmpty()) return null
        for (cand in candidatesFor(w)) {
            val def = binaryLookup(ctx, cand)
            if (!def.isNullOrEmpty()) return if (cand == w) def else "($cand) $def"
        }
        return null
    }

    fun lookup(ctx: Context, raw: String): String? {
        val cleaned = raw.trim().replace(edgeTrim, "")
        if (cleaned.isEmpty()) return null
        lookupSingle(ctx, cleaned)?.let { return it }
        val parts = cleaned.split(Regex("\\s+"))
            .map { it.replace(edgeTrim, "") }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .take(4)
        if (parts.size <= 1) return null
        val hits = parts.mapNotNull { part ->
            lookupSingle(
                ctx, part
            )?.let { def -> "• ${part.lowercase()}: $def" }
        }
        return hits.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }
}
