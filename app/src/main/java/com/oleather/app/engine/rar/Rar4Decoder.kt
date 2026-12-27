package com.oleather.app.engine.rar

import java.io.RandomAccessFile

internal data class RarFileEntry(
    val name: String,
    val unpackedSize: Long,
    val packedSize: Long,
    val dataOffset: Long,
    val method: Int,
    val isSolid: Boolean,
    val isEncrypted: Boolean,
    val dictSize: Int,
    val crc32: Long,
    val isRar5: Boolean,
    val hostOs: Int = 0,
    val unpVer: Int = 29,
    val flags: Int = 0
)

internal object Rar4Decoder {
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
        224
    )
    private val L_BITS = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5
    )
    private val D_BASE = intArrayOf(
        0,
        1,
        2,
        3,
        4,
        6,
        8,
        12,
        16,
        24,
        32,
        48,
        64,
        96,
        128,
        192,
        256,
        384,
        512,
        768,
        1024,
        1536,
        2048,
        3072,
        4096,
        6144,
        8192,
        12288,
        16384,
        24576,
        32768,
        49152,
        65536,
        98304,
        131072,
        196608,
        262144,
        327680,
        393216,
        458752,
        524288,
        589824,
        655360,
        720896,
        786432,
        851968,
        917504,
        983040,
        1048576,
        1310720,
        1572864,
        1835008,
        2097152,
        2359296,
        2621440,
        2883584,
        3145728,
        3407872,
        3670016,
        3932160
    )
    private val D_BITS = intArrayOf(
        0,
        0,
        0,
        0,
        1,
        1,
        2,
        2,
        3,
        3,
        4,
        4,
        5,
        5,
        6,
        6,
        7,
        7,
        8,
        8,
        9,
        9,
        10,
        10,
        11,
        11,
        12,
        12,
        13,
        13,
        14,
        14,
        15,
        15,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        16,
        18,
        18,
        18,
        18,
        18,
        18,
        18,
        18,
        18,
        18,
        18,
        18
    )
    private val DB_BASE = intArrayOf(0, 4, 8, 16, 32, 64, 128, 192)
    private val DB_BITS = intArrayOf(2, 2, 3, 4, 5, 6, 6, 6)
    fun scanEntries(raf: RandomAccessFile): List<RarFileEntry> {
        val fileLen = raf.length(); if (fileLen < 14L) return emptyList()
        val out = mutableListOf<RarFileEntry>()
        var pos = 7L
        val hdrBuf = ByteArray(1100)
        while (pos + 7L <= fileLen) {
            raf.seek(pos)
            val toRead = minOf(hdrBuf.size.toLong(), fileLen - pos).toInt()
            val n = raf.read(hdrBuf, 0, toRead); if (n < 7) break
            val bs = RarBitStream(hdrBuf, 0, n); bs.readU16Le()
            val type = bs.readByte()
            val flags = bs.readU16Le()
            val hdrSize = bs.readU16Le()
            if (type < 0 || hdrSize < 7 || pos + hdrSize > fileLen) break
            var addSize =
                if ((flags and 0x8000) != 0 || type == 0x74) bs.readU32Le() else 0L; if (addSize < 0L) break
            if (type == 0x74 && hdrSize >= 32 && n >= 32) {
                val unpSize = bs.readU32Le()
                val hostOs = bs.readByte()
                val crc = bs.readU32Le(); bs.skipBytes(4)
                val unpVer = bs.readByte()
                val method = bs.readByte()
                val nameSize = bs.readU16Le(); bs.skipBytes(4)
                val highPack = if ((flags and 0x0100) != 0) bs.readU32Le() else 0L
                val highUnp = if ((flags and 0x0100) != 0) bs.readU32Le() else 0L
                val fullPack = addSize or (highPack shl 32)
                val fullUnp = unpSize or (highUnp shl 32)
                val nb = ByteArray(nameSize.coerceIn(0, 1024)); for (i in nb.indices) nb[i] =
                    (bs.readByte() and 0xFF).toByte()
                val rawName = decodeRar4Name(nb, flags)
                val isDir = (flags and 0x00E0) == 0x00E0
                val dictSize = 65536 shl ((flags ushr 5) and 7)
                val dataOff = pos + hdrSize.toLong()
                if (!isDir && unpVer <= 36 && dataOff + fullPack <= fileLen) out.add(
                    RarFileEntry(
                        rawName,
                        fullUnp,
                        fullPack,
                        dataOff,
                        method,
                        (flags and 0x0010) != 0,
                        (flags and 0x0004) != 0,
                        dictSize,
                        crc,
                        false,
                        hostOs,
                        unpVer,
                        flags
                    )
                )
                addSize = fullPack
            }
            val nextPos =
                pos + hdrSize.toLong() + addSize; if (nextPos <= pos || nextPos > fileLen) break; pos =
                nextPos
        }
        return out
    }

    class Session(dictSize: Int) {
        val win = RarWindow(Integer.highestOneBit((dictSize - 1).coerceAtLeast(4095)) shl 1)
        val oldDist = IntArray(4)
        var oldDistPtr = 0
        var lastDist = 0
        var lastLen = 0
        val oldLens = IntArray(404)
        var ld: RarHuffman? = null
        var dd: RarHuffman? = null
        var ldd: RarHuffman? = null
        var rd: RarHuffman? = null
        val ppmd = RarPpmdModel()
        var isPpmMode = false
        val vmProgs = mutableMapOf<Int, Long>()
        val vmQueue = mutableListOf<LongArray>()
    }

    private fun decodeRar4Name(nb: ByteArray, flags: Int): String {
        val nul = nb.indexOf(0)
        if (nul < 0 || (flags and 0x0200) == 0) return String(
            nb, 0, if (nul >= 0) nul else nb.size, Charsets.UTF_8
        )
        var encPos = nul + 1
        if (encPos >= nb.size) return String(nb, 0, nul, Charsets.UTF_8)
        val highByte = nb[encPos++].toInt() and 0xFF
        var flagBits = 0
        var flagsByte = 0
        var namePos = 0
        val sb = StringBuilder(nul)
        while (encPos < nb.size) {
            if (flagBits == 0) {
                flagsByte = nb[encPos++].toInt() and 0xFF; flagBits = 8
            }
            val mode = (flagsByte ushr 6) and 3
            flagsByte = (flagsByte shl 2) and 0xFF
            flagBits -= 2
            when (mode) {
                0 -> if (encPos < nb.size) {
                    sb.append((nb[encPos++].toInt() and 0xFF).toChar()); namePos++
                }

                1 -> if (encPos < nb.size) {
                    sb.append(((highByte shl 8) or (nb[encPos++].toInt() and 0xFF)).toChar()); namePos++
                }

                2 -> if (encPos + 1 < nb.size) {
                    val lo = nb[encPos++].toInt() and 0xFF
                    val hi =
                        nb[encPos++].toInt() and 0xFF; sb.append(((hi shl 8) or lo).toChar()); namePos++
                }

                3 -> if (encPos < nb.size) {
                    val rawLen = nb[encPos++].toInt() and 0xFF
                    val len = (rawLen and 0x7F) + 2
                    val corr =
                        if ((rawLen and 0x80) != 0 && encPos < nb.size) (nb[encPos++].toInt() and 0xFF) else 0
                    repeat(len) {
                        if (namePos < nul) {
                            val ch =
                                if ((rawLen and 0x80) != 0) ((highByte shl 8) or (((nb[namePos].toInt() and 0xFF) + corr) and 0xFF)) else (nb[namePos].toInt() and 0xFF); sb.append(
                                ch.toChar()
                            ); namePos++
                        }
                    }
                }
            }
        }
        return if (sb.isNotEmpty()) sb.toString() else String(nb, 0, nul, Charsets.UTF_8)
    }

    private fun readSlice(raf: RandomAccessFile, off: Long, len: Long): ByteArray? {
        if (len !in 0L..16_000_000L || off < 0L || off + len > raf.length()) return null
        val buf = ByteArray(len.toInt()); raf.seek(off); raf.readFully(buf); return buf
    }

    fun extractEntry(raf: RandomAccessFile, e: RarFileEntry, ses: Session): ByteArray? {
        if (e.isEncrypted || e.unpackedSize !in 1L..16_000_000L) return null
        val slice =
            readSlice(raf, e.dataOffset, e.packedSize) ?: run { why = "SLICE_OR_SYM"; return null }
        if (e.method == 0x30) {
            ses.win.beginEntry(0)
            for (b in slice) ses.win.putByte(b.toInt() and 0xFF)
            return slice
        }
        if (e.method !in 0x31..0x35) return null
        val bs = RarBitStream(slice, 0, slice.size)
        val startOut = ses.win.outputSize
        val targetOut = startOut + e.unpackedSize.toInt()
        ses.win.beginEntry(e.unpackedSize.toInt()); if (e.unpVer == 20) return decodeLz20(
            bs, ses, startOut, targetOut, e
        )
        if (!e.isSolid || (ses.ld == null && !ses.isPpmMode)) {
            ses.oldDist.fill(0); ses.oldDistPtr = 0; ses.lastDist = 0; ses.lastLen =
                0; ses.oldLens.fill(0)
        }
        why = ""; if (!e.isSolid || (ses.ld == null && !ses.isPpmMode)) {
            if (!readTables(bs, ses)) {
                if (why.isEmpty()) why = "TABLES"; return null
            }
        }
        return decodeLz(bs, ses, startOut, targetOut, e)
    }

    private fun readTables(bs: RarBitStream, s: Session): Boolean {
        bs.alignToByte()
        if (bs.readBits(1) != 0) {
            val fl = 0x80 or bs.readBits(7); s.isPpmMode = true; if (!s.ppmd.decodeInit(bs, fl)) {
                why = "PPMD_INIT_f" + fl.toString(16); return false
            }; return true
        }
        s.isPpmMode = false; if (bs.readBits(1) == 0) s.oldLens.fill(0)
        val bitLens = IntArray(20)
        var i = 0
        while (i < 20) {
            val len = bs.readBits(4); if (len == 15) {
                val z = bs.readBits(4); if (z == 0) bitLens[i++] = 15 else {
                    val end = (i + z + 2).coerceAtMost(20); while (i < end) bitLens[i++] = 0
                }
            } else bitLens[i++] = len
        }
        val pre = RarHuffman(bitLens)
        val table = IntArray(404); i = 0
        while (i < 404) {
            val num = pre.decode(bs); if (num < 0) {
                why = "PRE_NEG"; return false
            }
            if (num < 16) {
                table[i] = (num + s.oldLens[i]) and 15; i++
            } else if (num < 18) {
                val n = if (num == 16) bs.readBits(3) + 3 else bs.readBits(7) + 11; if (i == 0) {
                    why = "TAB_I0"; return false
                }
                val v = table[i - 1]
                val end = (i + n).coerceAtMost(404); while (i < end) table[i++] = v
            } else {
                val n = if (num == 18) bs.readBits(3) + 3 else bs.readBits(7) + 11
                val end = (i + n).coerceAtMost(404); while (i < end) table[i++] = 0
            }
        }
        System.arraycopy(table, 0, s.oldLens, 0, 404)
        s.ld = RarHuffman(table.copyOfRange(0, 299)); s.dd =
            RarHuffman(table.copyOfRange(299, 359)); s.ldd =
            RarHuffman(table.copyOfRange(359, 376)); s.rd =
            RarHuffman(table.copyOfRange(376, 404)); return true
    }

    private fun decodeLz(
        bs: RarBitStream, s: Session, startOut: Int, targetOut: Int, e: RarFileEntry
    ): ByteArray? {
        var lowDistRep = 0
        var prevLowDist = 0
        var lastSym = -9
        while (s.win.outputSize < targetOut && bs.remainingBytes > 0) {
            if (s.isPpmMode) {
                val rc = s.ppmd.decodeStream(bs, s.win, targetOut); if (rc < 0) {
                    why = "PPMD_ERR"; return null
                }; if (rc == 1 || rc == 2) break; if (!readTables(bs, s)) {
                    if (why.isEmpty()) why = "TBL_SUB"; return null
                }; continue
            }
            val sym = s.ld?.decode(bs) ?: run { why = "SLICE_OR_SYM"; return null }; lastSym = sym
            if (sym < 0) {
                why = "SYM_NEG"; return null
            }
            if (sym < 256) {
                s.win.putByte(sym); continue
            }
            if (sym >= 271) {
                val lIdx = sym - 271; if (lIdx !in L_BASE.indices) {
                    why = "L_IDX_" + lIdx; return null
                }
                var len = L_BASE[lIdx] + 3 + bs.readBits(L_BITS[lIdx])
                val dIdx = s.dd?.decode(bs) ?: run {
                    why = "SLICE_OR_SYM"; return null
                }; if (dIdx !in D_BASE.indices) {
                    why = "D_IDX_" + dIdx; return null
                }
                var dist = D_BASE[dIdx] + 1
                val dbits = D_BITS[dIdx]
                if (dbits > 0) {
                    if (dIdx > 9) {
                        if (dbits > 4) dist += bs.readBits(dbits - 4) shl 4; if (lowDistRep > 0) {
                            lowDistRep--; dist += prevLowDist
                        } else {
                            val ldSym = s.ldd?.decode(bs) ?: run {
                                why = "SLICE_OR_SYM"; return null
                            }; if (ldSym == 16) {
                                lowDistRep = 15; dist += prevLowDist
                            } else {
                                dist += ldSym; prevLowDist = ldSym
                            }
                        }
                    } else dist += bs.readBits(dbits)
                }
                if (dist >= 0x2000) {
                    len++; if (dist >= 0x40000) len++
                }
                s.oldDist[s.oldDistPtr and 3] = dist; s.oldDistPtr++; s.lastDist = dist; s.lastLen =
                    len; s.win.copyMatch(dist, len); continue
            }
            if (sym == 256) {
                if (bs.readBits(1) == 0) break; if (!readTables(bs, s)) {
                    if (why.isEmpty()) why = "TBL_SUB"; return null
                }; continue
            }
            if (sym == 257) {
                if (!readFilter(bs, s, startOut)) {
                    why = "FILT"; return null
                }; continue
            }
            if (sym == 258) {
                if (s.lastLen != 0) s.win.copyMatch(s.lastDist, s.lastLen); continue
            }
            if (sym < 263) {
                val dNum = sym - 259
                val dist = s.oldDist[(s.oldDistPtr - dNum - 1) and 3]
                for (j in dNum downTo 1) s.oldDist[(s.oldDistPtr - j - 1) and 3] =
                    s.oldDist[(s.oldDistPtr - j) and 3]
                s.oldDist[(s.oldDistPtr - 1) and 3] = dist
                val rIdx = s.rd?.decode(bs) ?: run {
                    why = "SLICE_OR_SYM"; return null
                }; if (rIdx !in L_BASE.indices) {
                    why = "R_IDX_" + rIdx; return null
                }
                val len = L_BASE[rIdx] + 2 + bs.readBits(L_BITS[rIdx]); s.lastDist =
                    dist; s.lastLen = len; s.win.copyMatch(dist, len); continue
            }
            val idx = sym - 263
            val dist = DB_BASE[idx] + 1 + bs.readBits(DB_BITS[idx])
            s.oldDist[s.oldDistPtr and 3] = dist; s.oldDistPtr++; s.lastDist = dist; s.lastLen =
                2; s.win.copyMatch(dist, 2)
        }
        val res = s.win.finishEntry() ?: run {
            if (why.isEmpty()) why =
                "u" + e.unpVer + "_f" + e.flags.toString(16) + "_p" + e.packedSize + "_SHORT_" + s.win.outputSize + "/" + targetOut + "_r" + bs.remainingBytes + "_s" + lastSym
            return null
        }
        if (s.vmQueue.isNotEmpty()) {
            for (f in s.vmQueue) RarFilters.applyRar3VmFilter(
                res, f[0].toInt(), f[1].toInt(), f[2], f[3].toInt(), f[4].toInt()
            ); s.vmQueue.clear()
        }; return res
    }

    private fun readVUint(bs: RarBitStream): Int {
        val b = bs.readBits(2); return when (b) {
            0 -> bs.readBits(4); 1 -> bs.readBits(8); 2 -> bs.readBits(16); else -> (bs.readBits(16) shl 16) or bs.readBits(
                16
            )
        }
    }

    private fun readFilter(bs: RarBitStream, s: Session, startOut: Int): Boolean {
        val fb = bs.readBits(8)
        var len = (fb and 7) + 1; if (len == 7) len = bs.readBits(8) + 7 else if (len == 8) len =
            bs.readBits(16)
        if (len <= 0) return false
        val code = ByteArray(len); for (i in 0 until len) {
            val v = bs.readBits(8); if (v < 0) return false; code[i] = v.toByte()
        }
        val vbs = RarBitStream(code, 0, len)
        val slot = if ((fb and 0x80) != 0) readVUint(vbs) else (fb ushr 4) and 7
        val bStart = readVUint(vbs) + (s.win.outputSize - startOut)
        val bLen = readVUint(vbs)
        var r0 = 0
        var r4 = 0
        if ((fb and 0x40) != 0) {
            for (r in 0 until 7) {
                val rv = readVUint(vbs); if (r == 0) r0 = rv else if (r == 4) r4 = rv
            }
        }
        if ((fb and 0x80) != 0) {
            val cSz = readVUint(vbs); if (cSz > 0 && vbs.remainingBytes >= cSz) {
                val bc = ByteArray(cSz); for (i in 0 until cSz) bc[i] =
                    vbs.readBits(8).toByte(); s.vmProgs[slot] = RarBitStream.crc32(bc)
            }
        }
        val crc = s.vmProgs[slot] ?: 0L; if (crc != 0L && bLen > 0) s.vmQueue.add(
            longArrayOf(
                bStart.toLong(), bLen.toLong(), crc, r0.toLong(), r4.toLong()
            )
        ); return true
    }

    private fun decodeLz20(
        bs: RarBitStream, s: Session, startOut: Int, targetOut: Int, e: RarFileEntry
    ): ByteArray? {
        if (!e.isSolid || s.ld == null) {
            val t = IntArray(374); for (i in 0 until 374) t[i] = bs.readBits(4); s.ld =
                RarHuffman(t.copyOfRange(0, 298)); s.dd =
                RarHuffman(t.copyOfRange(298, 346)); s.rd = RarHuffman(t.copyOfRange(346, 374))
        }
        while (s.win.outputSize < targetOut && bs.remainingBytes > 0) {
            val sym = s.ld?.decode(bs) ?: return null; if (sym < 0) return null
            if (sym < 256) {
                s.win.putByte(sym); continue
            }
            if (sym == 256) {
                if (bs.readBits(1) == 0) break
                val t = IntArray(374); for (i in 0 until 374) t[i] = bs.readBits(4); s.ld =
                    RarHuffman(t.copyOfRange(0, 298)); s.dd =
                    RarHuffman(t.copyOfRange(298, 346)); s.rd =
                    RarHuffman(t.copyOfRange(346, 374)); continue
            }
            if (sym == 257) {
                if (s.lastLen > 0) s.win.copyMatch(s.lastDist, s.lastLen); continue
            }
            if (sym < 262) {
                val dNum = sym - 258
                val dist =
                    s.oldDist[(s.oldDistPtr - dNum - 1) and 3]; for (j in dNum downTo 1) s.oldDist[(s.oldDistPtr - j - 1) and 3] =
                    s.oldDist[(s.oldDistPtr - j) and 3]; s.oldDist[(s.oldDistPtr - 1) and 3] = dist
                val rIdx = s.rd?.decode(bs) ?: return null
                val len = L_BASE[rIdx] + 2 + bs.readBits(L_BITS[rIdx]); s.lastDist =
                    dist; s.lastLen = len; s.win.copyMatch(dist, len); continue
            }
            if (sym < 270) {
                val idx = sym - 262
                val dist =
                    DB_BASE[idx] + 1 + bs.readBits(DB_BITS[idx]); s.oldDist[s.oldDistPtr and 3] =
                    dist; s.oldDistPtr++; s.lastDist = dist; s.lastLen = 2; s.win.copyMatch(
                    dist, 2
                ); continue
            }
            val lIdx = sym - 270; if (lIdx !in L_BASE.indices) return null
            var len = L_BASE[lIdx] + 3 + bs.readBits(L_BITS[lIdx])
            val dIdx = s.dd?.decode(bs) ?: return null; if (dIdx !in D_BASE.indices) return null
            val dist = D_BASE[dIdx] + 1 + bs.readBits(D_BITS[dIdx]); if (dist >= 0x2000) {
                len++; if (dist >= 0x40000) len++
            }; s.oldDist[s.oldDistPtr and 3] = dist; s.oldDistPtr++; s.lastDist = dist; s.lastLen =
                len; s.win.copyMatch(dist, len)
        }
        return s.win.finishEntry()
    }
}