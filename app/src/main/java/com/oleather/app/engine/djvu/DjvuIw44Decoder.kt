package com.oleather.app.engine.djvu

import java.io.IOException

internal class DjvuIw44Plane(val width: Int, val height: Int, val pixels: IntArray)

internal object DjvuIw44Decoder {
    private val BAND_START = intArrayOf(0, 1, 2, 3, 4, 8, 12, 16, 32, 48)
    private val BAND_SIZE = intArrayOf(1, 1, 1, 1, 4, 4, 4, 16, 16, 16)
    private val IW_QUANT = intArrayOf(
        0x004000,
        0x008000,
        0x008000,
        0x010000,
        0x010000,
        0x010000,
        0x020000,
        0x020000,
        0x020000,
        0x040000,
        0x040000,
        0x040000,
        0x080000,
        0x040000,
        0x040000,
        0x080000
    )
    private val ZIGZAG = IntArray(1024) { n ->
        var x = 0
        var y = 0
        var t = n; for (i in 0 until 5) {
        x = (x shl 1) or (t and 1); t = t shr 1; y = (y shl 1) or (t and 1); t = t shr 1
    }; (y shl 5) + x
    }

    private class CodecState(val numBlocks: Int) {
        val blocks = Array(numBlocks) { ShortArray(1024) }
        val buckAlloc = Array(numBlocks) { BooleanArray(64) }
        val quantLo = IntArray(16) { i ->
            when {
                i < 4 -> IW_QUANT[i]; i < 8 -> IW_QUANT[4]; i < 12 -> IW_QUANT[5]; else -> IW_QUANT[6]
            }
        }
        val quantHi = IntArray(10) { j -> if (j == 0) 0 else IW_QUANT[6 + j] }
        val ctxStart = ByteArray(16)
        val ctxBucket = ByteArray(80)
        val ctxMant = ByteArray(1)
        val ctxRoot = ByteArray(1)
        val coeffState = IntArray(256)
        val bucketState = IntArray(16)
        var curBand = 0
        var curBit = 1
    }

    fun decodeLayer(
        chunks: List<ByteArray>, targetW: Int, targetH: Int, gen: Long = 0L
    ): DjvuIw44Plane? {
        if (chunks.isEmpty()) return null
        if (gen != 0L) DjvuGuard.checkCancelled(gen)
        val first = chunks[0]
        if (first.size < 9) return null
        if ((first[0].toInt() and 0xff) != 0) throw IOException("IW44 stream must start at serial 0")
        val majorByte = first[2].toInt() and 0xff
        val major = majorByte and 0x7f
        val isGray = (majorByte and 0x80) != 0
        val minor = first[3].toInt() and 0xff
        if (major != 1) throw IOException("Unsupported IW44 version: " + major)
        val w = ((first[4].toInt() and 0xff) shl 8) or (first[5].toInt() and 0xff)
        val h = ((first[6].toInt() and 0xff) shl 8) or (first[7].toInt() and 0xff)
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192) throw IOException("Invalid IW44 dimensions: " + w + "x" + h)
        val crcbByte = if (minor >= 2) (first[8].toInt() and 0xff) else 0
        val crcbDelay = if (isGray) -1 else if (minor >= 2) (crcbByte and 0x7f) else 0
        val crcbHalf = if (!isGray && minor >= 2 && (crcbByte and 0x80) == 0) 1 else 0
        val bCols = (w + 31) shr 5
        val bRows = (h + 31) shr 5
        val numBlocks = bCols * bRows
        val channels = if (crcbDelay < 0) 1 else 3
        DjvuGuard.requireBudget(
            numBlocks.toLong() * 2112L * channels + (bCols shl 5).toLong() * (bRows shl 5).toLong() * 2L + targetW.toLong() * targetH.toLong() * 4L,
            "iw44_layer"
        )
        var codecs: Array<CodecState>? = Array(channels) { CodecState(numBlocks) }
        var cSlice = 0
        for (cIdx in chunks.indices) {
            if (gen != 0L) DjvuGuard.checkCancelled(gen)
            val raw = chunks[cIdx]
            val hdrOff = if (cIdx == 0) 9 else 2
            if (raw.size <= hdrOff) continue
            val nSlices = cSlice + (raw[1].toInt() and 0xff)
            val zp = DjvuZpDecoder(raw, hdrOff, raw.size)
            var flag = 1
            while (flag != 0 && cSlice < nSlices) {
                if (gen != 0L) DjvuGuard.checkCancelled(gen)
                flag = codeSlice(zp, codecs!![0])
                if (channels == 3 && crcbDelay <= cSlice) {
                    flag = flag or codeSlice(zp, codecs[1])
                    flag = flag or codeSlice(zp, codecs[2])
                }
                cSlice++
            }
        }
        val cArr = codecs!!
        val yPlane = reconstructPlane(cArr[0], w, h, bCols, bRows, 0)
        val cbPlane =
            if (channels == 3) reconstructPlane(cArr[1], w, h, bCols, bRows, crcbHalf) else null
        val crPlane =
            if (channels == 3) reconstructPlane(cArr[2], w, h, bCols, bRows, crcbHalf) else null
        codecs = null
        val out = IntArray(targetW * targetH)
        for (ty in 0 until targetH) {
            val sy = (h - 1 - ((ty.toLong() * h) / targetH).toInt()).coerceIn(0, h - 1)
            val sRow = sy * w
            val dRow = ty * targetW
            for (tx in 0 until targetW) {
                val sx = ((tx.toLong() * w) / targetW).toInt().coerceIn(0, w - 1)
                val idx = sRow + sx
                if (cbPlane == null || crPlane == null) {
                    val g = (127 - yPlane[idx].toInt()).coerceIn(0, 255)
                    out[dRow + tx] = (0xff shl 24) or (g shl 16) or (g shl 8) or g
                } else {
                    val y = yPlane[idx].toInt()
                    val b = cbPlane[idx].toInt()
                    val r = crPlane[idx].toInt()
                    val t1 = b shr 2
                    val t2 = r + (r shr 1)
                    val t3 = y + 128 - t1
                    val tr = (y + 128 + t2).coerceIn(0, 255)
                    val tg = (t3 - (t2 shr 1)).coerceIn(0, 255)
                    val tb = (t3 + (b shl 1)).coerceIn(0, 255)
                    out[dRow + tx] = (0xff shl 24) or (tr shl 16) or (tg shl 8) or tb
                }
            }
        }
        return DjvuIw44Plane(targetW, targetH, out)
    }

    private fun codeSlice(zp: DjvuZpDecoder, cs: CodecState): Int {
        if (cs.curBit < 0) return 0
        val band = cs.curBand
        if (!isNullSlice(cs, band)) {
            val fb = BAND_START[band]
            val nb = BAND_SIZE[band]
            for (bno in 0 until cs.numBlocks) decodeBuckets(zp, cs, band, bno, fb, nb)
        }
        return finishCodeSlice(cs)
    }

    private fun isNullSlice(cs: CodecState, band: Int): Boolean {
        if (band == 0) {
            var isNull = true
            for (i in 0 until 16) {
                val th = cs.quantLo[i]; cs.coeffState[i] = 1
                if (th in 1 until 0x8000) {
                    cs.coeffState[i] = 2; isNull = false
                }
            }
            return isNull
        }
        val th = cs.quantHi[band]
        return th !in 1 until 0x8000
    }

    private fun finishCodeSlice(cs: CodecState): Int {
        cs.quantHi[cs.curBand] = cs.quantHi[cs.curBand] shr 1
        if (cs.curBand == 0) for (i in 0 until 16) cs.quantLo[i] = cs.quantLo[i] shr 1
        if (++cs.curBand >= 10) {
            cs.curBand = 0; cs.curBit++
            if (cs.quantHi[9] == 0) {
                cs.curBit = -1; return 0
            }
        }
        return 1
    }

    private fun decodePrepare(cs: CodecState, fb: Int, nb: Int, bno: Int): Int {
        var bb = 0
        val blk = cs.blocks[bno]
        val alloc = cs.buckAlloc[bno]
        if (fb != 0) {
            for (bk in 0 until nb) {
                val cOff = bk shl 4
                val bIdx = fb + bk
                var bt = 0
                if (!alloc[bIdx]) bt = 2 else {
                    val dOff = bIdx shl 4
                    for (i in 0 until 16) {
                        val st = if (blk[dOff + i].toInt() != 0) 4 else 2; cs.coeffState[cOff + i] =
                            st; bt = bt or st
                    }
                }
                cs.bucketState[bk] = bt; bb = bb or bt
            }
        } else {
            if (!alloc[0]) bb = 2 else {
                for (i in 0 until 16) {
                    var st = cs.coeffState[i]
                    if (st != 1) st = if (blk[i].toInt() != 0) 4 else 2
                    cs.coeffState[i] = st; bb = bb or st
                }
            }
            cs.bucketState[0] = bb
        }
        return bb
    }

    private fun decodeBuckets(
        zp: DjvuZpDecoder, cs: CodecState, band: Int, bno: Int, fb: Int, nb: Int
    ) {
        var bb = decodePrepare(cs, fb, nb, bno)
        if (nb < 16 || (bb and 4) != 0) bb =
            bb or 8 else if ((bb and 2) != 0 && zp.decode(cs.ctxRoot, 0) != 0) bb = bb or 8
        val blk = cs.blocks[bno]
        val alloc = cs.buckAlloc[bno]
        if ((bb and 8) != 0) {
            for (bk in 0 until nb) {
                if ((cs.bucketState[bk] and 2) != 0) {
                    var ctx = 0
                    if (band > 0) {
                        val k = (fb + bk) shl 2
                        val upB = k shr 4
                        if (alloc[upB]) {
                            val uOff = (upB shl 4) + (k and 15)
                            if (blk[uOff].toInt() != 0) ctx++
                            if (blk[uOff + 1].toInt() != 0) ctx++
                            if (blk[uOff + 2].toInt() != 0) ctx++
                            if (ctx < 3 && blk[uOff + 3].toInt() != 0) ctx++
                        }
                    }
                    if ((bb and 4) != 0) ctx = ctx or 4
                    if (zp.decode(cs.ctxBucket, band * 8 + ctx) != 0) cs.bucketState[bk] =
                        cs.bucketState[bk] or 8
                }
            }
            var thres = cs.quantHi[band]
            for (bk in 0 until nb) if ((cs.bucketState[bk] and 8) != 0) {
                val cOff = bk shl 4
                val bIdx = fb + bk
                val dOff = bIdx shl 4
                if (!alloc[bIdx]) {
                    alloc[bIdx] = true
                    if (fb == 0) {
                        for (i in 0 until 16) if (cs.coeffState[i] != 1) cs.coeffState[i] = 2
                    } else {
                        for (i in 0 until 16) cs.coeffState[cOff + i] = 2
                    }
                }
                var gotcha = 0
                for (i in 0 until 16) if ((cs.coeffState[cOff + i] and 2) != 0) gotcha++
                for (i in 0 until 16) if ((cs.coeffState[cOff + i] and 2) != 0) {
                    if (band == 0) thres = cs.quantLo[i]
                    var ctx = gotcha.coerceAtMost(7)
                    if ((cs.bucketState[bk] and 4) != 0) ctx = ctx or 8
                    if (zp.decode(cs.ctxStart, ctx) != 0) {
                        cs.coeffState[cOff + i] = cs.coeffState[cOff + i] or 8
                        val ht = thres shr 1
                        val cf = thres + ht - (ht shr 2)
                        blk[dOff + i] = (if (zp.decodeIw() != 0) -cf else cf).toShort()
                    }
                    if ((cs.coeffState[cOff + i] and 8) != 0) gotcha =
                        0 else if (gotcha > 0) gotcha--
                }
            }
        }
        if ((bb and 4) != 0) {
            var thres = cs.quantHi[band]
            for (bk in 0 until nb) if ((cs.bucketState[bk] and 4) != 0) {
                val cOff = bk shl 4
                val dOff = (fb + bk) shl 4
                for (i in 0 until 16) if ((cs.coeffState[cOff + i] and 4) != 0) {
                    var cf = blk[dOff + i].toInt()
                    val neg = cf < 0; if (neg) cf = -cf
                    if (band == 0) thres = cs.quantLo[i]
                    if (cf <= 3 * thres) {
                        cf += thres shr 2
                        cf = if (zp.decode(
                                cs.ctxMant, 0
                            ) != 0
                        ) cf + (thres shr 1) else cf - thres + (thres shr 1)
                    } else {
                        cf =
                            if (zp.decodeIw() != 0) cf + (thres shr 1) else cf - thres + (thres shr 1)
                    }
                    blk[dOff + i] = (if (neg) -cf else cf).toShort()
                }
            }
        }
    }

    private fun reconstructPlane(
        cs: CodecState, w: Int, h: Int, bCols: Int, bRows: Int, fast: Int
    ): ByteArray {
        val bw = bCols shl 5
        val bh = bRows shl 5
        val data = ShortArray(bw * bh)
        for (br in 0 until bRows) for (bc in 0 until bCols) {
            val bno = br * bCols + bc
            val blk = cs.blocks[bno]
            val alloc = cs.buckAlloc[bno]
            val bx = bc shl 5
            val by = br shl 5
            for (bIdx in 0 until 64) if (alloc[bIdx]) {
                val dOff = bIdx shl 4
                for (i in 0 until 16) {
                    val z = ZIGZAG[dOff + i]; data[(by + (z shr 5)) * bw + bx + (z and 31)] =
                        blk[dOff + i]
                }
            }
        }
        val endScale = if (fast != 0) 2 else 1
        var scale = 16
        while (scale >= endScale) {
            filterBv(data, w, h, bw, scale); filterBh(data, w, h, bw, scale); scale = scale shr 1
        }
        if (fast != 0) {
            var y = 0; while (y < bh) {
                val r0 = y * bw
                val r1 = (y + 1) * bw
                var x = 0; while (x < bw) {
                    val v = data[r0 + x]; data[r0 + x + 1] = v; if (y + 1 < bh) {
                        data[r1 + x] = v; data[r1 + x + 1] = v
                    }; x += 2
                }; y += 2
            }
        }
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val sOff = y * bw
            val dOff = y * w; for (x in 0 until w) out[dOff + x] =
                ((data[sOff + x].toInt() + 32) shr 6).coerceIn(-128, 127).toByte()
        }
        return out
    }

    private fun filterBv(p: ShortArray, w: Int, hIn: Int, rowSize: Int, scale: Int) {
        val s = scale * rowSize
        val s3 = s * 3
        val h = ((hIn - 1) / scale) + 1
        var y = 0
        var pOff = 0
        while (y - 3 < h) {
            if (y in 3 until h - 3) {
                var x = 0; while (x < w) {
                    val q = pOff + x
                    val a = p[q - s].toInt() + p[q + s].toInt()
                    val b = p[q - s3].toInt() + p[q + s3].toInt(); p[q] =
                        (p[q].toInt() - (((a shl 3) + a - b + 16) shr 5)).toShort(); x += scale
                }
            } else if (y < h) {
                var x = 0; while (x < w) {
                    val q = pOff + x
                    val a =
                        (if (y >= 1) p[q - s].toInt() else 0) + (if (y + 1 < h) p[q + s].toInt() else 0)
                    val b =
                        (if (y >= 3) p[q - s3].toInt() else 0) + (if (y + 3 < h) p[q + s3].toInt() else 0); p[q] =
                        (p[q].toInt() - (((a shl 3) + a - b + 16) shr 5)).toShort(); x += scale
                }
            }
            if (y in 6 until h) {
                var x = 0; while (x < w) {
                    val q = pOff - s3 + x
                    val a = p[q - s].toInt() + p[q + s].toInt()
                    val b = p[q - s3].toInt() + p[q + s3].toInt(); p[q] =
                        (p[q].toInt() + (((a shl 3) + a - b + 8) shr 4)).toShort(); x += scale
                }
            } else if (y >= 3) {
                var x = 0; while (x < w) {
                    val q = pOff - s3 + x
                    val q1 = if (y - 2 < h) p[q + s].toInt() else p[q - s].toInt(); p[q] =
                        (p[q].toInt() + ((p[q - s].toInt() + q1 + 1) shr 1)).toShort(); x += scale
                }
            }
            y += 2; pOff += s + s
        }
    }

    private fun filterBh(p: ShortArray, w: Int, h: Int, rowIn: Int, scale: Int) {
        val s = scale
        val s3 = s * 3
        val step2 = s + s
        val rowSize = rowIn * scale
        var y = 0
        var rOff = 0
        while (y < h) {
            var q = rOff
            val e = rOff + w
            var a0 = 0
            var a1 = 0
            var a2 = 0
            var a3 = 0
            var b0 = 0
            var b1 = 0
            var b2 = 0
            var b3 = 0
            if (q < e) {
                if (q + s < e) a2 = p[q + s].toInt(); if (q + s3 < e) a3 = p[q + s3].toInt(); b3 =
                    p[q].toInt() - ((((a1 + a2) shl 3) + (a1 + a2) - a0 - a3 + 16) shr 5); b2 =
                    b3; p[q] = b3.toShort(); q += step2
            }
            if (q < e) {
                a0 = a1; a1 = a2; a2 = a3; a3 = if (q + s3 < e) p[q + s3].toInt() else 0; b3 =
                    p[q].toInt() - ((((a1 + a2) shl 3) + (a1 + a2) - a0 - a3 + 16) shr 5); p[q] =
                    b3.toShort(); q += step2
            }
            if (q < e) {
                b1 = b2; b2 = b3; a0 = a1; a1 = a2; a2 = a3; a3 =
                    if (q + s3 < e) p[q + s3].toInt() else 0; b3 =
                    p[q].toInt() - ((((a1 + a2) shl 3) + (a1 + a2) - a0 - a3 + 16) shr 5); p[q] =
                    b3.toShort(); p[q - s3] =
                    (p[q - s3].toInt() + ((b1 + b2 + 1) shr 1)).toShort(); q += step2
            }
            while (q + s3 < e) {
                a0 = a1; a1 = a2; a2 = a3; a3 = p[q + s3].toInt(); b0 = b1; b1 = b2; b2 = b3; b3 =
                    p[q].toInt() - ((((a1 + a2) shl 3) + (a1 + a2) - a0 - a3 + 16) shr 5); p[q] =
                    b3.toShort(); p[q - s3] =
                    (p[q - s3].toInt() + ((((b1 + b2) shl 3) + (b1 + b2) - b0 - b3 + 8) shr 4)).toShort(); q += step2
            }
            while (q < e) {
                a0 = a1; a1 = a2; a2 = a3; a3 = 0; b0 = b1; b1 = b2; b2 = b3; b3 =
                    p[q].toInt() - ((((a1 + a2) shl 3) + (a1 + a2) - a0 - a3 + 16) shr 5); p[q] =
                    b3.toShort(); p[q - s3] =
                    (p[q - s3].toInt() + ((((b1 + b2) shl 3) + (b1 + b2) - b0 - b3 + 8) shr 4)).toShort(); q += step2
            }
            while (q - s3 < e) {
                b0 = b1; b1 = b2; b2 = b3; if (q - s3 >= rOff) p[q - s3] =
                    (p[q - s3].toInt() + ((b1 + b2 + 1) shr 1)).toShort(); q += step2
            }
            y += scale; rOff += rowSize
        }
    }
}
