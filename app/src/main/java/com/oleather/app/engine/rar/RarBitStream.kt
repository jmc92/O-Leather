package com.oleather.app.engine.rar

import java.util.zip.CRC32

internal class RarBitStream(
    private val data: ByteArray, private val start: Int = 0, private val end: Int = data.size
) {
    private var bytePos = start
    private var bitBuf = 0L
    private var bitCount = 0

    val position: Int get() = bytePos - (bitCount ushr 3)
    val remainingBytes: Int get() = ((end - bytePos) + ((bitCount + 7) ushr 3)).coerceAtLeast(0)

    fun alignToByte() {
        bytePos = (bytePos - (bitCount ushr 3)).coerceAtLeast(start)
        bitBuf = 0L
        bitCount = 0
    }

    fun skipBytes(n: Int) {
        alignToByte()
        bytePos = (bytePos + n).coerceIn(start, end)
    }

    fun readByte(): Int {
        alignToByte()
        if (bytePos >= end) return -1
        return data[bytePos++].toInt() and 0xFF
    }

    fun readU16Le(): Int {
        val b0 = readByte()
        val b1 = readByte()
        if (b0 < 0 || b1 < 0) return -1
        return b0 or (b1 shl 8)
    }

    fun readU32Le(): Long {
        val b0 = readByte()
        val b1 = readByte()
        val b2 = readByte()
        val b3 = readByte()
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) return -1L
        return (b0.toLong() or (b1.toLong() shl 8) or (b2.toLong() shl 16) or (b3.toLong() shl 24)) and 0xFFFFFFFFL
    }

    fun readVint(): Long {
        alignToByte()
        var res = 0L
        var shift = 0
        while (shift < 63) {
            if (bytePos >= end) return -1L
            val b = data[bytePos++].toInt() and 0xFF
            res = res or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return res
            shift += 7
        }
        return -1L
    }

    private fun fill() {
        while (bitCount <= 56 && bytePos < end) {
            val b = data[bytePos++].toLong() and 0xFFL
            bitBuf = (bitBuf shl 8) or b
            bitCount += 8
        }
    }

    fun peekBits(n: Int): Int {
        if (n <= 0) return 0
        if (bitCount < n) fill()
        if (bitCount < n) {
            val pad = n - bitCount
            return ((bitBuf shl pad) and ((1L shl n) - 1L)).toInt()
        }
        return ((bitBuf ushr (bitCount - n)) and ((1L shl n) - 1L)).toInt()
    }

    fun readBits(n: Int): Int {
        val v = peekBits(n)
        bitCount = (bitCount - n).coerceAtLeast(0)
        return v
    }

    fun skipBits(n: Int) {
        if (bitCount < n) fill()
        bitCount = (bitCount - n).coerceAtLeast(0)
    }

    companion object {
        fun crc32(buf: ByteArray, off: Int = 0, len: Int = buf.size - off): Long {
            if (len <= 0 || off < 0 || off + len > buf.size) return 0L
            val c = CRC32()
            c.update(buf, off, len)
            return c.value and 0xFFFFFFFFL
        }
    }
}
