package com.oleather.app.engine.rar


internal class RarHuffman(lengths: IntArray) {
    private val maxBits = 16
    private val fastBits = 10
    private val fastSize = 1 shl fastBits
    private val fastSym = IntArray(fastSize) { -1 }
    private val fastLen = IntArray(fastSize)
    private val counts = IntArray(maxBits + 1)
    private val firstCode = IntArray(maxBits + 1)
    private val firstSym = IntArray(maxBits + 1)
    private val symbols = IntArray(lengths.size)

    init {
        for (l in lengths) if (l in 1..maxBits) counts[l]++
        var code = 0
        var symIdx = 0
        for (bits in 1..maxBits) {
            code = (code + counts[bits - 1]) shl 1
            firstCode[bits] = code
            firstSym[bits] = symIdx
            symIdx += counts[bits]
        }
        val offs = IntArray(maxBits + 1) { firstSym[it] }
        for (i in lengths.indices) {
            val l = lengths[i]
            if (l in 1..maxBits) {
                val slot = offs[l]++
                symbols[slot] = i
                if (l <= fastBits) {
                    val c = firstCode[l] + (slot - firstSym[l])
                    val pref = c shl (fastBits - l)
                    val rep = 1 shl (fastBits - l)
                    for (k in 0 until rep) {
                        val fi = pref + k
                        if (fi in 0 until fastSize) {
                            fastSym[fi] = i
                            fastLen[fi] = l
                        }
                    }
                }
            }
        }
    }

    fun decode(bs: RarBitStream): Int {
        val idx = bs.peekBits(fastBits)
        val fl = fastLen[idx]
        if (fl > 0) {
            bs.skipBits(fl)
            return fastSym[idx]
        }
        var code = idx
        for (bits in (fastBits + 1)..maxBits) {
            code = (code shl 1) or bs.peekBits(bits).and(1)
            val diff = code - firstCode[bits]
            if (diff >= 0 && diff < counts[bits]) {
                bs.skipBits(bits)
                return symbols[firstSym[bits] + diff]
            }
        }
        bs.skipBits(1)
        return -1
    }
}

internal class RarWindow(dictSize: Int) {
    private val size = Integer.highestOneBit((dictSize - 1).coerceIn(4095, 8_388_607)) shl 1
    private val mask = size - 1
    private val buf = ByteArray(size)
    private var writePos = 0L
    private var entryBuf: ByteArray? = null
    private var entryPos = 0
    val outputSize: Int get() = writePos.toInt()
    fun beginEntry(expectedLen: Int) {
        entryBuf = if (expectedLen > 0) ByteArray(expectedLen) else null
        entryPos = 0
    }

    fun putByte(b: Int) {
        val bb = b.toByte()
        buf[(writePos and mask.toLong()).toInt()] = bb
        writePos++
        val eb = entryBuf
        if (eb != null && entryPos < eb.size) eb[entryPos++] = bb
    }

    fun copyMatch(dist: Int, len: Int) {
        if (dist <= 0 || dist > size || len <= 0) return
        var src = writePos - dist.toLong()
        val eb = entryBuf
        for (i in 0 until len) {
            val bb = buf[(src and mask.toLong()).toInt()]
            buf[(writePos and mask.toLong()).toInt()] = bb
            writePos++
            src++
            if (eb != null && entryPos < eb.size) eb[entryPos++] = bb
        }
    }

    fun finishEntry(): ByteArray? {
        val eb = entryBuf
        val ep = entryPos
        entryBuf = null
        entryPos = 0
        return if (eb != null && ep == eb.size) eb else null
    }

    fun toByteArray(): ByteArray = entryBuf?.copyOf(entryPos) ?: ByteArray(0)
}
