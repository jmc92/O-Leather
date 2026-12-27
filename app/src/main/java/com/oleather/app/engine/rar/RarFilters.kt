package com.oleather.app.engine.rar

internal object RarFilters {
    fun applyDelta(src: ByteArray, channels: Int): ByteArray {
        if (channels <= 0 || src.isEmpty()) return src
        val dst = ByteArray(src.size)
        var pos = 0
        for (ch in 0 until channels) {
            var prev = 0
            var idx = ch
            while (idx < src.size && pos < src.size) {
                prev = (prev - (src[pos++].toInt() and 0xFF)) and 0xFF
                dst[idx] = prev.toByte()
                idx += channels
            }
        }
        return dst
    }

    fun applyE8E9(data: ByteArray, fileOffset: Long, handleE9: Boolean) {
        if (data.size < 5) return
        val fileSize = 0x1000000L
        val limit = data.size - 4
        var i = 0
        while (i < limit) {
            val op = data[i++].toInt() and 0xFF
            if (op == 0xE8 || (handleE9 && op == 0xE9)) {
                val curPos = i + fileOffset
                val addr =
                    (data[i].toInt() and 0xFF) or ((data[i + 1].toInt() and 0xFF) shl 8) or ((data[i + 2].toInt() and 0xFF) shl 16) or (data[i + 3].toInt() shl 24)
                if (addr < 0) {
                    if (addr + curPos >= 0) {
                        val fixed = addr + fileSize.toInt()
                        writeLe32(data, i, fixed)
                    }
                } else if (addr < fileSize) {
                    val fixed = addr - curPos.toInt()
                    writeLe32(data, i, fixed)
                }
                i += 4
            }
        }
    }

    fun applyArm(data: ByteArray, fileOffset: Long) {
        if (data.size < 4) return
        var i = 0
        while (i + 3 < data.size) {
            if ((data[i + 3].toInt() and 0xFF) == 0xEB) {
                val offset =
                    (data[i].toInt() and 0xFF) or ((data[i + 1].toInt() and 0xFF) shl 8) or ((data[i + 2].toInt() and 0xFF) shl 16)
                val fixed = offset - ((fileOffset.toInt() + i) ushr 2)
                data[i] = (fixed and 0xFF).toByte()
                data[i + 1] = ((fixed ushr 8) and 0xFF).toByte()
                data[i + 2] = ((fixed ushr 16) and 0xFF).toByte()
            }
            i += 4
        }
    }

    fun applyRgb(src: ByteArray, width: Int, channels: Int): ByteArray {
        if (width <= 0 || channels < 3 || src.size < channels) return src
        val dst = ByteArray(src.size)
        var pos = 0
        for (ch in 0 until channels) {
            var upper = 0
            var upperLeft = 0
            var i = ch
            while (i < src.size && pos < src.size) {
                val left = if (i >= width) (dst[i - width].toInt() and 0xFF) else 0
                val pred = if (i >= width) (left + upper - upperLeft).coerceIn(0, 255) else upper
                val v = (pred - (src[pos++].toInt() and 0xFF)) and 0xFF
                dst[i] = v.toByte(); upperLeft = left; upper = v; i += channels
            }
        }
        if (channels >= 3) {
            var j = 0; while (j + 2 < dst.size) {
                val g = dst[j + 1].toInt() and 0xFF; dst[j] =
                    ((dst[j].toInt() + g) and 0xFF).toByte(); dst[j + 2] =
                    ((dst[j + 2].toInt() + g) and 0xFF).toByte(); j += channels
            }
        }
        return dst
    }

    fun applyRar3VmFilter(out: ByteArray, off: Int, len: Int, codeCrc: Long, r0: Int, r4: Int) {
        if (off < 0 || len <= 0 || off > out.size || len > out.size - off) return
        val sub = out.copyOfRange(off, off + len)
        when (codeCrc) {
            0x1D0E0607L -> System.arraycopy(applyDelta(sub, r0.coerceIn(1, 32)), 0, out, off, len)
            0xD8BC85E7L -> System.arraycopy(
                applyRgb(sub, r0.coerceAtLeast(3), r4.coerceIn(3, 4)), 0, out, off, len
            )

            0xE8207220L, 0x393CD7E5L -> {
                applyE8E9(sub, r4.toLong(), codeCrc == 0x393CD7E5L); System.arraycopy(
                    sub, 0, out, off, len
                )
            }
        }
    }

    private fun writeLe32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
        b[off + 2] = ((v ushr 16) and 0xFF).toByte()
        b[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}
