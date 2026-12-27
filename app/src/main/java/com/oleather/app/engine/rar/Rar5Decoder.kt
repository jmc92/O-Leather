package com.oleather.app.engine.rar

import java.io.RandomAccessFile

internal object Rar5Decoder {
    @Volatile
    var why: String = ""
    private val L_BASE = intArrayOf(
        0,
        1,
        2,
        3,
        4,
        5,
        6,
        7,
        8,
        10,
        12,
        14,
        16,
        20,
        24,
        28,
        32,
        40,
        48,
        56,
        64,
        80,
        96,
        112,
        128,
        160,
        192,
        224,
        256,
        320,
        384,
        448,
        512,
        640,
        768,
        896,
        1024,
        1280,
        1536,
        1792,
        2048,
        2560,
        3072,
        3584
    )
    private val L_BITS = intArrayOf(
        0,
        0,
        0,
        0,
        0,
        0,
        0,
        0,
        1,
        1,
        1,
        1,
        2,
        2,
        2,
        2,
        3,
        3,
        3,
        3,
        4,
        4,
        4,
        4,
        5,
        5,
        5,
        5,
        6,
        6,
        6,
        6,
        7,
        7,
        7,
        7,
        8,
        8,
        8,
        8,
        9,
        9,
        9,
        9
    )

    fun scanEntries(raf: RandomAccessFile): List<RarFileEntry> {
        val fileLen = raf.length()
        if (fileLen < 16L) return emptyList()
        val out = mutableListOf<RarFileEntry>()
        var pos = 8L
        val hdrBuf = ByteArray(2048)
        while (pos + 6L <= fileLen) {
            raf.seek(pos)
            val toRead = minOf(hdrBuf.size.toLong(), fileLen - pos).toInt()
            val n = raf.read(hdrBuf, 0, toRead)
            if (n < 6) break
            val bs = RarBitStream(hdrBuf, 0, n)
            if (bs.readU32Le() < 0L) break
            val hdrSize = bs.readVint()
            val hdrOff = bs.position
            if (hdrSize <= 0L || pos + hdrOff.toLong() + hdrSize > fileLen) break
            val type = bs.readVint().toInt()
            val flags = bs.readVint()
            val extraSize = if ((flags and 0x01L) != 0L) bs.readVint() else 0L
            val dataSize = if ((flags and 0x02L) != 0L) bs.readVint() else 0L
            if (type == 2) {
                val fFlags = bs.readVint()
                val unpSize = bs.readVint()
                bs.readVint()
                if ((fFlags and 0x02L) != 0L) bs.readU32Le()
                val crc = if ((fFlags and 0x04L) != 0L) bs.readU32Le() else 0L
                val compInfo = bs.readVint()
                val hostOs = bs.readVint().toInt()
                val nameLen = bs.readVint().toInt().coerceIn(0, 1024)
                val nb = ByteArray(nameLen)
                for (i in nb.indices) nb[i] = (bs.readByte() and 0xFF).toByte()
                val name = String(nb, Charsets.UTF_8)
                val isDir = (fFlags and 0x01L) != 0L
                val method = ((compInfo ushr 7) and 7).toInt()
                val dictBits = ((compInfo ushr 10) and 15).toInt()
                val dictSize = 131072 shl dictBits.coerceIn(0, 6)
                val isSolid = (compInfo and 0x40L) != 0L
                val extraOff = hdrOff + hdrSize.toInt() - extraSize.toInt()
                val isEnc = extraSize > 0L && hasCryptExtra(
                    hdrBuf, extraOff, extraSize.toInt().coerceAtMost(n - extraOff.coerceAtLeast(0))
                )
                val dataOff = pos + hdrOff.toLong() + hdrSize
                if (!isDir && dataOff + dataSize <= fileLen) {
                    out.add(
                        RarFileEntry(
                            name,
                            unpSize,
                            dataSize,
                            dataOff,
                            method,
                            isSolid,
                            isEnc,
                            dictSize,
                            crc,
                            true,
                            hostOs
                        )
                    )
                }
            }
            val nextPos = pos + hdrOff.toLong() + hdrSize + dataSize
            if (nextPos <= pos || nextPos > fileLen) break
            pos = nextPos
            if (type == 5) break
        }
        return out
    }

    private fun hasCryptExtra(data: ByteArray, start: Int, len: Int): Boolean {
        if (len <= 0 || start < 0 || start + len > data.size) return false
        val bs = RarBitStream(data, start, start + len)
        while (bs.remainingBytes > 1) {
            val sz = bs.readVint()
            if (sz <= 0L || sz > bs.remainingBytes) break
            val endRec = bs.position + sz.toInt()
            if (bs.readVint() == 1L) return true
            bs.skipBytes(endRec - bs.position)
        }
        return false
    }

    class Session(dictSize: Int) {
        val win = RarWindow(Integer.highestOneBit((dictSize - 1).coerceAtLeast(4095)) shl 1)
        val oldDist = IntArray(4)
        var lastLen = 0
        var ld: RarHuffman? = null
        var dd: RarHuffman? = null
        var ldd: RarHuffman? = null
        var rd: RarHuffman? = null
    }

    private fun readSlice(raf: RandomAccessFile, off: Long, len: Long): ByteArray? {
        if (len !in 0L..16_000_000L || off < 0L || off + len > raf.length()) return null
        val buf = ByteArray(len.toInt())
        raf.seek(off)
        raf.readFully(buf)
        return buf
    }

    fun extractEntry(raf: RandomAccessFile, e: RarFileEntry, ses: Session): ByteArray? {
        why = ""
        if (e.isEncrypted || e.unpackedSize !in 1L..16_000_000L) {
            why = if (e.isEncrypted) "r5_enc" else "r5_size_" + e.unpackedSize; return null
        }
        val slice =
            readSlice(raf, e.dataOffset, e.packedSize) ?: run { why = "r5_slice"; return null }
        if (e.method == 0) {
            ses.win.beginEntry(0)
            for (b in slice) ses.win.putByte(b.toInt() and 0xFF)
            return slice
        }
        if (e.method !in 1..5) {
            why = "r5_method_" + e.method
            return null
        }
        val bs = RarBitStream(slice, 0, slice.size)
        val startOut = ses.win.outputSize
        val targetOut = startOut + e.unpackedSize.toInt()
        ses.win.beginEntry(e.unpackedSize.toInt())
        if (!e.isSolid) {
            ses.oldDist.fill(0); ses.lastLen = 0; ses.ld = null
        }
        return decodeBlocks(bs, ses, startOut, targetOut)
    }

    private fun readTables(bs: RarBitStream, s: Session): Boolean {
        val bitLens = IntArray(20)
        var i = 0
        while (i < 20) {
            val len = bs.readBits(4)
            if (len == 15) {
                val z = bs.readBits(4)
                if (z == 0) bitLens[i++] = 15 else {
                    val end = (i + z + 2).coerceAtMost(20); while (i < end) bitLens[i++] = 0
                }
            } else bitLens[i++] = len
        }
        val pre = RarHuffman(bitLens)
        val table = IntArray(430); i = 0
        while (i < 430) {
            val num = pre.decode(bs)
            if (num < 0) return false
            if (num < 16) table[i++] = num else if (num < 18) {
                val n = if (num == 16) bs.readBits(3) + 3 else bs.readBits(7) + 11
                if (i == 0) return false
                val v = table[i - 1]
                val end = (i + n).coerceAtMost(430); while (i < end) table[i++] = v
            } else {
                val n = if (num == 18) bs.readBits(3) + 3 else bs.readBits(7) + 11
                val end = (i + n).coerceAtMost(430); while (i < end) table[i++] = 0
            }
        }
        s.ld = RarHuffman(table.copyOfRange(0, 306)); s.dd =
            RarHuffman(table.copyOfRange(306, 370)); s.ldd =
            RarHuffman(table.copyOfRange(370, 386)); s.rd = RarHuffman(table.copyOfRange(386, 430))
        return true
    }

    private fun decodeBlocks(
        bs: RarBitStream, s: Session, startOut: Int, targetOut: Int
    ): ByteArray? {
        val filters = mutableListOf<Triple<Int, Int, IntArray>>()
        while (s.win.outputSize < targetOut && bs.remainingBytes > 1) {
            bs.alignToByte()
            val bFlags = bs.readByte(); if (bFlags < 0) break; bs.readByte()
            val szBytes = ((bFlags ushr 3) and 3) + 1; if (szBytes == 4) {
                why = "r5_sz4"; return null
            }
            var blkSize = 0; for (k in 0 until szBytes) blkSize =
                blkSize or (bs.readByte() shl (k * 8))
            val blkEnd = (bs.position + blkSize).coerceAtMost(bs.position + bs.remainingBytes)
            if ((bFlags and 0x80) != 0 && !readTables(bs, s)) {
                why = "r5_tables"; return null
            }
            while (s.win.outputSize < targetOut && bs.position < blkEnd) {
                val sym = s.ld?.decode(bs) ?: return null; if (sym < 0) return null
                if (sym < 256) {
                    s.win.putByte(sym); continue
                }
                if (sym == 256) {
                    val fStart = readFilterVint(bs) + (s.win.outputSize - startOut)
                    val fLen = readFilterVint(bs)
                    val fType = bs.readBits(3)
                    val ch = if (fType == 0) bs.readBits(5) + 1 else 0
                    filters.add(Triple(fStart, fLen, intArrayOf(fType, ch))); continue
                }
                if (sym == 257) {
                    if (s.lastLen > 0) s.win.copyMatch(s.oldDist[0], s.lastLen); continue
                }
                if (sym < 262) {
                    val idx = sym - 258
                    val dist = s.oldDist[idx]
                    for (j in idx downTo 1) s.oldDist[j] = s.oldDist[j - 1]; s.oldDist[0] = dist
                    val rIdx =
                        s.rd?.decode(bs) ?: return null; if (rIdx !in L_BASE.indices) return null
                    val len = L_BASE[rIdx] + 2 + bs.readBits(L_BITS[rIdx])
                    s.lastLen = len; s.win.copyMatch(dist, len); continue
                }
                val lIdx = sym - 262; if (lIdx !in L_BASE.indices) return null
                var len = L_BASE[lIdx] + 2 + bs.readBits(L_BITS[lIdx])
                val dSlot = s.dd?.decode(bs) ?: return null
                if (dSlot !in 0..63) return null
                val dist = 1 + if (dSlot < 4) dSlot else {
                    val extra = (dSlot ushr 1) - 1
                    val base = (2 or (dSlot and 1)) shl extra
                    base + if (extra >= 4) ((bs.readBits(extra - 4) shl 4) + (s.ldd?.decode(bs)
                        ?: 0)) else bs.readBits(extra)
                }
                if (dist > 0x100) {
                    len++; if (dist > 0x2000) {
                        len++; if (dist > 0x40000) len++
                    }
                }
                for (j in 3 downTo 1) s.oldDist[j] = s.oldDist[j - 1]; s.oldDist[0] =
                    dist; s.lastLen = len; s.win.copyMatch(dist, len)
            }
            if ((bFlags and 0x40) != 0) break
        }
        val out = s.win.finishEntry() ?: run {
            why = "r5_short_" + s.win.outputSize + "_" + targetOut
            return null
        }
        for ((fOff, fLen, meta) in filters) {
            if (fOff >= 0 && fLen > 0 && fOff + fLen <= out.size) {
                val sub = out.copyOfRange(fOff, fOff + fLen)
                when (meta[0]) {
                    0 -> System.arraycopy(RarFilters.applyDelta(sub, meta[1]), 0, out, fOff, fLen)
                    1, 2 -> {
                        RarFilters.applyE8E9(
                            sub, fOff.toLong(), meta[0] == 2
                        ); System.arraycopy(sub, 0, out, fOff, fLen)
                    }

                    3 -> {
                        RarFilters.applyArm(sub, fOff.toLong()); System.arraycopy(
                            sub, 0, out, fOff, fLen
                        )
                    }
                }
            }
        }
        return out
    }

    private fun readFilterVint(bs: RarBitStream): Int {
        val cnt = bs.readBits(2) + 1
        var v = 0; for (i in 0 until cnt) v = v or (bs.readBits(8) shl (i * 8)); return v
    }
}
