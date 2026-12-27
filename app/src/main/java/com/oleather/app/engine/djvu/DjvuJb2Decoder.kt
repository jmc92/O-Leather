package com.oleather.app.engine.djvu

internal class DjvuJb2Dict(
    val shapes: ArrayList<DjvuJb2Bitmap> = ArrayList(), var totalBytes: Long = 0L
)

internal class DjvuJb2Bitmap(
    val width: Int, val height: Int, val bits: ByteArray, val colors: IntArray? = null
)

internal object DjvuJb2Decoder {
    private const val MAX_SHAPES = 65536
    private const val MAX_DICT_BYTES = 24L * 1024L * 1024L
    private const val BIG_POSITIVE = 262142
    private const val BIG_NEGATIVE = -262143

    private class LibRect(
        var left: Int = 0, var bottom: Int = 0, var right: Int = -1, var top: Int = -1
    ) {
        fun compute(bm: DjvuJb2Bitmap) {
            val w = bm.width
            val h = bm.height
            val b = bm.bits
            right = w - 1; while (right >= 0) {
                var hit = false; for (y in 0 until h) if (b[y * w + right].toInt() != 0) {
                    hit = true; break
                }; if (hit) break; right--
            }
            top = h - 1; while (top >= 0) {
                var hit = false; for (x in 0 until w) if (b[top * w + x].toInt() != 0) {
                    hit = true; break
                }; if (hit) break; top--
            }
            left = 0; while (left <= right) {
                var hit = false; for (y in 0 until h) if (b[y * w + left].toInt() != 0) {
                    hit = true; break
                }; if (hit) break; left++
            }
            bottom = 0; while (bottom <= top) {
                var hit = false; for (x in 0 until w) if (b[bottom * w + x].toInt() != 0) {
                    hit = true; break
                }; if (hit) break; bottom++
            }
        }
    }

    fun decodeDictionary(data: ByteArray, gen: Long = 0L): DjvuJb2Dict {
        val dict = DjvuJb2Dict()
        if (data.isEmpty()) return dict
        decodeStream(DjvuZpDecoder(data), Jb2Contexts(), dict, null, 1, 0, 0, gen, null, null)
        return dict
    }

    fun decodePageMask(
        data: ByteArray,
        width: Int,
        height: Int,
        subsample: Int,
        sharedDict: DjvuJb2Dict? = null,
        gen: Long = 0L,
        fgPalette: IntArray? = null,
        fgIndices: IntArray? = null
    ): DjvuJb2Bitmap {
        val outW = (width / subsample).coerceAtLeast(1)
        val outH = (height / subsample).coerceAtLeast(1)
        DjvuGuard.requireBudget(outW.toLong() * outH.toLong(), "jb2_mask")
        val maskColors = if (fgPalette != null && fgIndices != null) IntArray(outW * outH) else null
        val mask = DjvuJb2Bitmap(outW, outH, ByteArray(outW * outH), maskColors)
        if (data.isEmpty()) return mask
        val dict = DjvuJb2Dict()
        if (sharedDict != null) {
            dict.shapes.addAll(sharedDict.shapes); dict.totalBytes = sharedDict.totalBytes
        }
        decodeStream(
            DjvuZpDecoder(data),
            Jb2Contexts(),
            dict,
            mask,
            subsample,
            width,
            height,
            gen,
            fgPalette,
            fgIndices
        )
        return mask
    }

    private fun decodeStream(
        zp: DjvuZpDecoder,
        ctx: Jb2Contexts,
        dict: DjvuJb2Dict,
        target: DjvuJb2Bitmap?,
        subsample: Int,
        pageW: Int,
        pageH: Int,
        gen: Long,
        fgPalette: IntArray?,
        fgIndices: IntArray?
    ) {
        val st = DecoderState(pageW, pageH)
        val lib2shape = ArrayList<Int>()
        val libinfo = ArrayList<LibRect>()
        fun initLib() {
            lib2shape.clear(); libinfo.clear(); for (i in dict.shapes.indices) {
                lib2shape.add(i); libinfo.add(LibRect().apply { compute(dict.shapes[i]) })
            }
        }

        fun addLib(shpIdx: Int, bm: DjvuJb2Bitmap) {
            lib2shape.add(shpIdx); libinfo.add(LibRect().apply { compute(bm) })
        }

        var records = 0
        while (records < 200000 && !zp.isEof) {
            if (gen != 0L && (records and 0xff) == 0) DjvuGuard.checkCancelled(gen)
            records++
            val rec = decodeNum(zp, ctx.recordType, 0, 11)
            if (zp.isEof || rec == 11) break
            if (rec == 11) break
            when (rec) {
                0 -> {
                    val iw = decodeNum(zp, ctx.imageSize, 0, BIG_POSITIVE)
                    val ih = decodeNum(zp, ctx.imageSize, 0, BIG_POSITIVE)
                    zp.decode(ctx.rawFlag, 0)
                    st.onStart(if (iw > 0) iw else pageW, if (ih > 0) ih else pageH)
                    initLib()
                }

                1, 2, 3 -> {
                    val wRaw = decodeNum(zp, ctx.absSizeX, 0, BIG_POSITIVE)
                    val hRaw = decodeNum(zp, ctx.absSizeY, 0, BIG_POSITIVE)
                    if (wRaw <= 0 || hRaw <= 0) break
                    val w = wRaw.coerceAtMost(4096)
                    val h = hRaw.coerceAtMost(4096)
                    val shp = decodeDirectBitmap(zp, ctx.direct, w, h)
                    val shpIdx = addShape(dict, shp)
                    if (rec == 1 || rec == 2) addLib(shpIdx, shp)
                    if (rec == 1 || rec == 3) st.placeAndBlit(
                        zp, ctx, shp, target, subsample, fgPalette, fgIndices
                    )
                }

                4, 5, 6 -> {
                    val maxLib = (lib2shape.size - 1).coerceAtLeast(0)
                    val match = decodeNum(zp, ctx.matchIdx, 0, maxLib)
                    val pIdx = lib2shape.getOrNull(match) ?: break
                    val base = dict.shapes[pIdx]
                    val l = libinfo[match]
                    val dw = decodeNum(zp, ctx.relSizeX, BIG_NEGATIVE, BIG_POSITIVE)
                    val dh = decodeNum(zp, ctx.relSizeY, BIG_NEGATIVE, BIG_POSITIVE)
                    val w = (l.right - l.left + 1 + dw).coerceIn(1, 4096)
                    val h = (l.top - l.bottom + 1 + dh).coerceIn(1, 4096)
                    val shp = decodeCrossBitmap(zp, ctx.refine, base, l, w, h)
                    val shpIdx = addShape(dict, shp)
                    if (rec == 4 || rec == 5) addLib(shpIdx, shp)
                    if (rec == 4 || rec == 6) st.placeAndBlit(
                        zp, ctx, shp, target, subsample, fgPalette, fgIndices
                    )
                }

                7 -> {
                    val maxLib = (lib2shape.size - 1).coerceAtLeast(0)
                    val match = decodeNum(zp, ctx.matchIdx, 0, maxLib)
                    val pIdx = lib2shape.getOrNull(match) ?: break
                    val shp = dict.shapes[pIdx]
                    val l = libinfo[match]
                    st.placeMatchedCopy(zp, ctx, shp, l, target, subsample, fgPalette, fgIndices)
                }

                8 -> {
                    val w = decodeNum(zp, ctx.absSizeX, 0, BIG_POSITIVE).coerceIn(1, 8192)
                    val h = decodeNum(zp, ctx.absSizeY, 0, BIG_POSITIVE).coerceIn(1, 8192)
                    val left1 = decodeNum(zp, ctx.absLocX, 1, st.imgW.coerceAtLeast(1))
                    val top1 = decodeNum(zp, ctx.absLocY, 1, st.imgH.coerceAtLeast(1))
                    val shp = decodeDirectBitmap(zp, ctx.direct, w, h)
                    addShape(dict, shp)
                    if (target != null) {
                        val c = pickFgColor(fgPalette, fgIndices, st.blitIdx++)
                        blit(shp, target, left1 - 1, st.imgH - (top1 - h + 1) - h, subsample, c)
                    }
                }

                9 -> if (!st.gotStart) decodeNum(
                    zp, ctx.inheritedCount, 0, BIG_POSITIVE
                ) else ctx.resetNums()

                10 -> {
                    val len = decodeNum(zp, ctx.commentLen, 0, BIG_POSITIVE).coerceAtMost(65535)
                    for (i in 0 until len) decodeNum(zp, ctx.commentChar, 0, 255)
                }
            }
        }
    }

    private class DecoderState(var imgW: Int, var imgH: Int) {
        var gotStart = false
        var blitIdx = 0
        var lastBottom = 0
        var lastLeft = 0
        var lastRight = 0
        var lastRowBottom = 0
        var lastRowLeft = 0
        private val shortList = IntArray(3)
        private var shortPos = 0
        fun onStart(w: Int, h: Int) {
            imgW = w; imgH = h; lastLeft = 1 + w; lastRowLeft = 0; lastRowBottom = h; lastRight = 0
            shortList[0] = h; shortList[1] = h; shortList[2] = h; shortPos = 0; gotStart = true
        }

        private fun updateShortList(v: Int): Int {
            if (++shortPos == 3) shortPos = 0
            shortList[shortPos] = v
            val a = shortList[0]
            val b = shortList[1]
            val c = shortList[2]
            return if (a >= b) {
                if (a > c) (if (b >= c) b else c) else a
            } else {
                if (a < c) (if (b >= c) c else b) else a
            }
        }

        fun placeAndBlit(
            zp: DjvuZpDecoder,
            ctx: Jb2Contexts,
            shp: DjvuJb2Bitmap,
            target: DjvuJb2Bitmap?,
            sub: Int,
            pal: IntArray?,
            idx: IntArray?
        ) {
            val pos = decodeRelLoc(zp, ctx, shp.height, shp.width)
            if (target != null) {
                val c = pickFgColor(pal, idx, blitIdx++)
                blit(shp, target, pos[0], imgH - pos[1] - shp.height, sub, c)
            }
        }

        fun placeMatchedCopy(
            zp: DjvuZpDecoder,
            ctx: Jb2Contexts,
            shp: DjvuJb2Bitmap,
            l: LibRect,
            target: DjvuJb2Bitmap?,
            sub: Int,
            pal: IntArray?,
            idx: IntArray?
        ) {
            val pos = decodeRelLoc(zp, ctx, l.top - l.bottom + 1, l.right - l.left + 1)
            val bltL = pos[0] - l.left
            val bltB = pos[1] - l.bottom
            if (target != null) {
                val c = pickFgColor(pal, idx, blitIdx++)
                blit(shp, target, bltL, imgH - bltB - shp.height, sub, c)
            }
        }

        private fun decodeRelLoc(
            zp: DjvuZpDecoder, ctx: Jb2Contexts, rows: Int, cols: Int
        ): IntArray {
            val newRow = zp.decode(ctx.offsetType, 0) != 0
            val left: Int
            val bottom: Int
            val right: Int
            if (newRow) {
                val dx = decodeNum(zp, ctx.newRowX, BIG_NEGATIVE, BIG_POSITIVE)
                val dy = decodeNum(zp, ctx.newRowY, BIG_NEGATIVE, BIG_POSITIVE)
                left = lastRowLeft + dx
                val top = lastRowBottom + dy
                right = left + cols - 1
                bottom = top - rows + 1
                lastLeft = left; lastRowLeft = left; lastRight = right; lastBottom =
                    bottom; lastRowBottom = bottom
                shortList[0] = bottom; shortList[1] = bottom; shortList[2] = bottom; shortPos = 0
            } else {
                val dx = decodeNum(zp, ctx.sameRowX, BIG_NEGATIVE, BIG_POSITIVE)
                val dy = decodeNum(zp, ctx.sameRowY, BIG_NEGATIVE, BIG_POSITIVE)
                left = lastRight + dx
                bottom = lastBottom + dy
                right = left + cols - 1
                lastLeft = left; lastRight = right; lastBottom = updateShortList(bottom)
            }
            return intArrayOf(left - 1, bottom - 1)
        }
    }

    private fun decodeNum(zp: DjvuZpDecoder, nc: NumCtx, lowIn: Int, highIn: Int): Int {
        var low = lowIn
        var high = highIn
        var node = 0
        var negative = false
        var cutoff = 0
        var phase = 1
        var range = -1
        while (range != 1) {
            val decision = when {
                low >= cutoff -> true
                high < cutoff -> false
                else -> zp.decode(nc.ctx, node) != 0
            }
            node = if (decision) nc.getRight(node) else nc.getLeft(node)
            when (phase) {
                1 -> {
                    negative = !decision; if (negative) {
                        val t = -low - 1; low = -high - 1; high = t
                    }; phase = 2; cutoff = 1
                }

                2 -> if (!decision) {
                    phase = 3; range = (cutoff + 1) ushr 1; if (range == 1) cutoff =
                        0 else cutoff -= (range ushr 1)
                } else {
                    cutoff += cutoff + 1; if (cutoff >= BIG_POSITIVE) break
                }

                3 -> {
                    range = range ushr 1; if (range != 1) {
                        if (!decision) cutoff -= (range ushr 1) else cutoff += (range ushr 1)
                    } else if (!decision) cutoff--
                }
            }
        }
        return if (negative) -cutoff - 1 else cutoff
    }

    private fun addShape(dict: DjvuJb2Dict, shp: DjvuJb2Bitmap): Int {
        if (dict.shapes.size >= MAX_SHAPES) throw OutOfMemoryError("JB2 shape limit exceeded")
        val bytes = shp.bits.size.toLong() + 64L
        if (dict.totalBytes + bytes > MAX_DICT_BYTES) throw OutOfMemoryError("JB2 dict exceeds 24MB")
        val idx = dict.shapes.size; dict.shapes.add(shp); dict.totalBytes += bytes; return idx
    }

    private fun decodeDirectBitmap(
        zp: DjvuZpDecoder, ctx: ByteArray, w: Int, h: Int
    ): DjvuJb2Bitmap {
        DjvuGuard.requireBudget(w.toLong() * h.toLong() + 64L, "jb2_glyph")
        val bits = ByteArray(w * h)
        val stride = w + 4
        val pad = ByteArray(stride * (h + 3))
        for (y in h - 1 downTo 0) {
            val u2 = (y + 2) * stride + 2
            val u1 = (y + 1) * stride + 2
            val u0 = y * stride + 2
            val dst = y * w
            var c =
                ((pad[u2 - 1].toInt() and 1) shl 9) or ((pad[u2].toInt() and 1) shl 8) or ((pad[u2 + 1].toInt() and 1) shl 7) or ((pad[u1 - 2].toInt() and 1) shl 6) or ((pad[u1 - 1].toInt() and 1) shl 5) or ((pad[u1].toInt() and 1) shl 4) or ((pad[u1 + 1].toInt() and 1) shl 3) or ((pad[u1 + 2].toInt() and 1) shl 2) or ((pad[u0 - 2].toInt() and 1) shl 1) or (pad[u0 - 1].toInt() and 1)
            var x = 0
            while (x < w) {
                val n = zp.decode(ctx, c) and 1
                pad[u0 + x] = n.toByte(); bits[dst + x] = n.toByte()
                x++
                c =
                    ((c shl 1) and 0x37a) or ((pad[u1 + x + 2].toInt() and 1) shl 2) or ((pad[u2 + x + 1].toInt() and 1) shl 7) or n
            }
        }
        return DjvuJb2Bitmap(w, h, bits)
    }

    private fun decodeCrossBitmap(
        zp: DjvuZpDecoder, ctx: ByteArray, base: DjvuJb2Bitmap, l: LibRect, w: Int, h: Int
    ): DjvuJb2Bitmap {
        DjvuGuard.requireBudget(w.toLong() * h.toLong() + 64L, "jb2_refine")
        val bits = ByteArray(w * h)
        val xd2c = (w / 2 - w + 1) - ((l.right - l.left + 1) / 2 - l.right)
        val yd2c = (h / 2 - h + 1) - ((l.top - l.bottom + 1) / 2 - l.top)
        val bw = base.width
        val bh = base.height
        val bBits = base.bits
        val stride = w + 4
        val pad = ByteArray(stride * (h + 2))
        fun cAt(px: Int, py: Int): Int =
            if (px in 0 until bw && py in 0 until bh) bBits[py * bw + px].toInt() and 1 else 0
        for (y in h - 1 downTo 0) {
            val u1 = (y + 1) * stride + 2
            val u0 = y * stride + 2
            val dst = y * w
            val cy = y + yd2c
            var c =
                ((pad[u1 - 1].toInt() and 1) shl 10) or ((pad[u1].toInt() and 1) shl 9) or ((pad[u1 + 1].toInt() and 1) shl 8) or ((pad[u0 - 1].toInt() and 1) shl 7) or (cAt(
                    xd2c, cy + 1
                ) shl 6) or (cAt(xd2c - 1, cy) shl 5) or (cAt(xd2c, cy) shl 4) or (cAt(
                    xd2c + 1, cy
                ) shl 3) or (cAt(xd2c - 1, cy - 1) shl 2) or (cAt(
                    xd2c, cy - 1
                ) shl 1) or cAt(xd2c + 1, cy - 1)
            var x = 0
            while (x < w) {
                val n = zp.decode(ctx, c) and 1
                pad[u0 + x] = n.toByte(); bits[dst + x] = n.toByte()
                x++
                val cx = x + xd2c
                c = ((c shl 1) and 0x636) or ((pad[u1 + x + 1].toInt() and 1) shl 8) or (cAt(
                    cx, cy + 1
                ) shl 6) or (cAt(cx + 1, cy) shl 3) or cAt(cx + 1, cy - 1) or (n shl 7)
            }
        }
        return DjvuJb2Bitmap(w, h, bits)
    }

    private fun pickFgColor(pal: IntArray?, idx: IntArray?, blitIdx: Int): Int =
        if (pal != null && idx != null && blitIdx in idx.indices && idx[blitIdx] in pal.indices) pal[idx[blitIdx]] else 0

    private fun blit(
        src: DjvuJb2Bitmap, dst: DjvuJb2Bitmap, dstX: Int, dstY: Int, sub: Int, argb: Int
    ) {
        val dCol = dst.colors
        for (sy in 0 until src.height) {
            val dy = (dstY + src.height - 1 - sy) / sub
            if (dy !in 0 until dst.height) continue
            val sRow = sy * src.width
            val dRow = dy * dst.width
            for (sx in 0 until src.width) {
                if (src.bits[sRow + sx].toInt() != 0) {
                    val dx = (dstX + sx) / sub
                    if (dx in 0 until dst.width) {
                        dst.bits[dRow + dx] = 1; if (dCol != null && argb != 0) dCol[dRow + dx] =
                            argb
                    }
                }
            }
        }
    }

    private class NumCtx {
        var ctx = ByteArray(64)
        var left = IntArray(64) { -1 }
        var right = IntArray(64) { -1 }
        private var used = 1
        private fun alloc(): Int {
            if (used >= ctx.size) {
                val ns = (ctx.size * 2).coerceAtMost(32768); if (used >= ns) return used - 1; ctx =
                    ctx.copyOf(ns); left = IntArray(ns) { -1 }.also { left.copyInto(it) }; right =
                    IntArray(ns) { -1 }.also { right.copyInto(it) }
            }
            return used++
        }

        fun getLeft(n: Int): Int {
            var v = left[n]; if (v < 0) {
                v = alloc(); left[n] = v
            }; return v
        }

        fun getRight(n: Int): Int {
            var v = right[n]; if (v < 0) {
                v = alloc(); right[n] = v
            }; return v
        }
    }

    private class Jb2Contexts {
        val recordType = NumCtx()
        val imageSize = NumCtx()
        val inheritedCount = NumCtx()
        val absSizeX = NumCtx()
        val absSizeY = NumCtx()
        val relSizeX = NumCtx()
        val relSizeY = NumCtx()
        val newRowX = NumCtx()
        val newRowY = NumCtx()
        val sameRowX = NumCtx()
        val sameRowY = NumCtx()
        val absLocX = NumCtx()
        val absLocY = NumCtx()
        val matchIdx = NumCtx()
        val commentLen = NumCtx()
        val commentChar = NumCtx()
        val rawFlag = ByteArray(4)
        val offsetType = ByteArray(4)
        val direct = ByteArray(1024)
        val refine = ByteArray(2048)
        fun resetNums() {
            for (n in arrayOf(
                recordType,
                imageSize,
                inheritedCount,
                absSizeX,
                absSizeY,
                relSizeX,
                relSizeY,
                newRowX,
                newRowY,
                sameRowX,
                sameRowY,
                absLocX,
                absLocY,
                matchIdx,
                commentLen,
                commentChar
            )) {
                n.ctx.fill(0); n.left.fill(-1); n.right.fill(-1)
            }
        }
    }
}
