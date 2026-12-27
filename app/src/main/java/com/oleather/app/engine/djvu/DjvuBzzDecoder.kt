package com.oleather.app.engine.djvu

import java.io.ByteArrayOutputStream
import java.io.IOException

internal object DjvuBzzDecoder {
    private const val MAX_BLOCK = 4096 * 1024
    private const val CTXIDS = 3
    private const val FREQMAX = 4

    @JvmOverloads
    fun decode(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ByteArray {
        if (length <= 0) return ByteArray(0)
        val zp = DjvuZpDecoder(data, offset, offset + length)
        val ctx = ByteArray(300)
        val out = ByteArrayOutputStream(length.coerceAtMost(65536) * 2)
        var blocks = 0
        while (blocks < 256) {
            blocks++
            val xsize = decodeRaw(zp, 24)
            if (xsize == 0) break
            if (xsize < 0 || xsize > MAX_BLOCK) throw IOException("Invalid BZZ block size: " + xsize)
            var fshift = 0
            if (zp.decodeRaw() != 0) {
                fshift++
                if (zp.decodeRaw() != 0) fshift++
            }
            val mtf = IntArray(256) { it }
            val freq = IntArray(FREQMAX)
            var fadd = 4
            var mtfno = 3
            var markerpos = -1
            val outbuf = ByteArray(xsize)
            for (i in 0 until xsize) {
                val ctxid = (CTXIDS - 1).coerceAtMost(mtfno)
                mtfno = when {
                    zp.decode(ctx, ctxid) != 0 -> 0
                    zp.decode(ctx, ctxid + CTXIDS) != 0 -> 1
                    zp.decode(ctx, 2 * CTXIDS) != 0 -> 2 + decodeTree(zp, ctx, 2 * CTXIDS + 1, 1)
                    zp.decode(ctx, 2 * CTXIDS + 2) != 0 -> 4 + decodeTree(
                        zp, ctx, 2 * CTXIDS + 3, 2
                    )

                    zp.decode(ctx, 2 * CTXIDS + 6) != 0 -> 8 + decodeTree(
                        zp, ctx, 2 * CTXIDS + 7, 3
                    )

                    zp.decode(ctx, 2 * CTXIDS + 14) != 0 -> 16 + decodeTree(
                        zp, ctx, 2 * CTXIDS + 15, 4
                    )

                    zp.decode(ctx, 2 * CTXIDS + 30) != 0 -> 32 + decodeTree(
                        zp, ctx, 2 * CTXIDS + 31, 5
                    )

                    zp.decode(ctx, 2 * CTXIDS + 62) != 0 -> 64 + decodeTree(
                        zp, ctx, 2 * CTXIDS + 63, 6
                    )

                    zp.decode(ctx, 2 * CTXIDS + 126) != 0 -> 128 + decodeTree(
                        zp, ctx, 2 * CTXIDS + 127, 7
                    )

                    else -> 256
                }
                if (mtfno == 256) {
                    outbuf[i] = 0
                    markerpos = i
                    continue
                }
                outbuf[i] = mtf[mtfno].toByte()
                fadd += fadd shr fshift
                if (fadd > 268435456) {
                    fadd = fadd shr 24
                    for (k in 0 until FREQMAX) freq[k] = freq[k] shr 24
                }
                var fc = fadd
                if (mtfno < FREQMAX) fc += freq[mtfno]
                var k = mtfno
                while (k >= FREQMAX) {
                    mtf[k] = mtf[k - 1]
                    k--
                }
                while (k > 0 && fc >= freq[k - 1]) {
                    mtf[k] = mtf[k - 1]
                    freq[k] = freq[k - 1]
                    k--
                }
                mtf[k] = outbuf[i].toInt() and 0xff
                freq[k] = fc
            }
            if (markerpos < 0 || markerpos >= xsize) throw IOException("Corrupt BZZ marker")
            val posn = IntArray(xsize)
            val count = IntArray(256)
            for (i in 0 until markerpos) {
                val c = outbuf[i].toInt() and 0xff
                posn[i] = (c shl 24) or (count[c] and 0xffffff)
                count[c]++
            }
            for (i in markerpos + 1 until xsize) {
                val c = outbuf[i].toInt() and 0xff
                posn[i] = (c shl 24) or (count[c] and 0xffffff)
                count[c]++
            }
            var last = 1
            for (i in 0 until 256) {
                val tmp = count[i]
                count[i] = last
                last += tmp
            }
            var idx = 0
            last = xsize - 1
            val decoded = ByteArray(last)
            while (last > 0) {
                val n = posn[idx]
                val c = n ushr 24
                last--
                decoded[last] = c.toByte()
                idx = count[c] + (n and 0xffffff)
            }
            if (idx != markerpos) throw IOException("Corrupt BZZ BWT chain")
            out.write(decoded)
            if (out.size() > 16 * 1024 * 1024) throw IOException("BZZ output exceeds 16MB")
        }
        return out.toByteArray()
    }

    private fun decodeRaw(zp: DjvuZpDecoder, bits: Int): Int {
        var n = 1
        val m = 1 shl bits
        while (n < m) n = (n shl 1) or zp.decodeRaw()
        return n - m
    }

    private fun decodeTree(zp: DjvuZpDecoder, ctx: ByteArray, base: Int, bits: Int): Int {
        var n = 1
        val m = 1 shl bits
        while (n < m) n = (n shl 1) or zp.decode(ctx, base + n - 1)
        return n - m
    }
}