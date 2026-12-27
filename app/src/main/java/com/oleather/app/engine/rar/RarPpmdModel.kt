package com.oleather.app.engine.rar

internal class RarPpmdModel {
    companion object {
        private const val TOP = 1L shl 24
        private const val BOT = 1L shl 15
        private const val INT_BITS = 7
        private const val PERIOD_BITS = 7
        private const val TOT_BITS = INT_BITS + PERIOD_BITS
        private const val INTERVAL = 1 shl INT_BITS
        private const val BIN_SCALE = 1 shl TOT_BITS
        private const val MAX_FREQ = 124
        private val INIT_BIN_ESC =
            intArrayOf(0x3CDD, 0x1F3F, 0x59BF, 0x48F3, 0x64A1, 0x5ABC, 0x6632, 0x6051)
        private val EXP_ESCAPE = intArrayOf(25, 14, 9, 7, 5, 5, 4, 4, 4, 3, 3, 3, 2, 2, 2, 2)
        private val NS2BS_INDX = IntArray(256).also { a ->
            a[0] = 0; a[1] = 2; for (i in 2 until 11) a[i] = 4; for (i in 11 until 256) a[i] = 6
        }
        private val NS2INDX = IntArray(256).also { a ->
            for (i in 0 until 3) a[i] = i
            var m = 3
            var k = 1
            var step = 1
            for (i in 3 until 256) {
                a[i] = m; if (--k == 0) {
                    step++; k = step; m++
                }
            }
        }
    }

    private class See2 {
        var summ = 0
        var shift = 0
        var count = 0
        fun init(initVal: Int) {
            shift = PERIOD_BITS - 4; summ = initVal shl shift; count = 4
        }

        fun getMean(): Int {
            val ret = summ ushr shift; summ -= ret; return ret + if (ret == 0) 1 else 0
        }

        fun update() {
            if (shift < PERIOD_BITS && --count == 0) {
                summ += summ; count = 3 shl shift++
            }
        }
    }

    val sa = RarPpmdSubAlloc()
    private val see2 = Array(25) { Array(16) { See2() } }
    private val dummySee2 = See2().apply { summ = 0; shift = PERIOD_BITS; count = 64 }
    private val binSumm = Array(128) { IntArray(64) }
    private val charMask = IntArray(256)
    private var escCount = 1
    private var prevSuccess = 0
    private var hiBitsFlag = 0
    private var initEsc = 0
    private var runLength = 0
    private var initRl = 0
    private var maxOrder = 0
    private var orderFall = 0
    private var escChar = 2
    private var minContext = 0
    private var maxContext = 0
    private var foundState = 0
    private var numMasked = 0
    private var low = 0L
    private var code = 0L
    private var range = 0xFFFFFFFFL
    private fun rcInit(bs: RarBitStream): Boolean {
        bs.alignToByte(); low = 0L; code = 0L; range = 0xFFFFFFFFL
        for (i in 0 until 4) {
            val b = bs.readByte(); if (b < 0) return false; code =
                ((code shl 8) or b.toLong()) and 0xFFFFFFFFL
        }
        return true
    }

    private fun rcNorm(bs: RarBitStream) {
        while (((low xor ((low + range) and 0xFFFFFFFFL)) < TOP) || (range < BOT && run {
                range = ((-low) and (BOT - 1)).let { if (it == 0L) BOT else it }; true
            })) {
            val b = bs.readByte()
            val nb = if (b < 0) 0L else b.toLong()
            code = ((code shl 8) or nb) and 0xFFFFFFFFL
            range = (range shl 8) and 0xFFFFFFFFL
            low = (low shl 8) and 0xFFFFFFFFL
        }
    }

    private fun rcGetCurrentCount(scale: Int): Int {
        range /= scale.toLong(); return ((code - low) / range).toInt()
    }

    private fun rcGetCurrentShiftCount(): Int {
        range = range ushr TOT_BITS; return ((code - low) / range).toInt()
    }

    private fun rcRemoveSubrange(lowCnt: Int, highCnt: Int) {
        low = (low + range * lowCnt.toLong()) and 0xFFFFFFFFL; range =
            (range * (highCnt - lowCnt).toLong()) and 0xFFFFFFFFL
    }

    private fun numStats(c: Int) = sa.getShort(c)
    private fun setNumStats(c: Int, v: Int) = sa.setShort(c, v)
    private fun summFreq(c: Int) = sa.getShort(c + 2)
    private fun setSummFreq(c: Int, v: Int) = sa.setShort(c + 2, v)
    private fun statsPtr(c: Int) = sa.getInt(c + 4)
    private fun setStatsPtr(c: Int, v: Int) = sa.setInt(c + 4, v)
    private fun suffix(c: Int) = sa.getInt(c + 8)
    private fun setSuffix(c: Int, v: Int) = sa.setInt(c + 8, v)
    private fun stSym(s: Int) = sa.getByte(s)
    private fun setStSym(s: Int, v: Int) = sa.setByte(s, v)
    private fun stFreq(s: Int) = sa.getByte(s + 1)
    private fun setStFreq(s: Int, v: Int) = sa.setByte(s + 1, v)
    private fun stSucc(s: Int) = sa.getInt(s + 2)
    private fun setStSucc(s: Int, v: Int) = sa.setInt(s + 2, v)

    fun decodeInit(bs: RarBitStream, flagsByte: Int): Boolean {
        if (flagsByte < 0) return false
        val reset = (flagsByte and 0x20) != 0
        val maxOrd = (flagsByte and 0x1F) + 1
        val memMb = if (reset) {
            val m = bs.readByte(); if (m < 0) return false; m + 1
        } else 0
        if ((flagsByte and 0x40) != 0) {
            val ec = bs.readByte(); if (ec < 0) return false; escChar = ec
        }
        if (!rcInit(bs)) return false
        if (reset || minContext == 0) {
            if (!sa.startSubAllocator(if (reset) memMb else 16)) return false
            startModelRare(maxOrd)
        }
        return minContext != 0
    }

    private fun startModelRare(maxOrd: Int) {
        escCount = 1; maxOrder = maxOrd; restartModelRare()
        NS2BS_INDX[0] = 0; NS2BS_INDX[1] = 2
        for (i in 0 until 25) for (k in 0 until 16) see2[i][k].init(5 * i + 10)
    }

    private fun restartModelRare() {
        charMask.fill(0); sa.initSubAllocator()
        initRl = -(if (maxOrder < 12) maxOrder else 12) - 1
        minContext = sa.allocContext(); maxContext = minContext
        setSuffix(minContext, 0); orderFall = maxOrder
        setNumStats(minContext, 256); setSummFreq(minContext, 257)
        foundState = sa.allocUnits(256 / 2); setStatsPtr(minContext, foundState)
        runLength = initRl; prevSuccess = 0
        for (i in 0 until 256) {
            val s = foundState + i * 6; setStSym(s, i); setStFreq(s, 1); setStSucc(s, 0)
        }
        for (i in 0 until 128) for (k in 0 until 64) binSumm[i][k] =
            BIN_SCALE - INIT_BIN_ESC[k and 7] / (i + 2)
    }

    fun decodeChar(bs: RarBitStream): Int {
        if (minContext <= sa.pText || minContext > sa.hiUnit) return -1
        if (numStats(minContext) != 1) {
            val s = statsPtr(minContext); if (s <= sa.pText || s > sa.hiUnit) return -1
            if (!decodeSymbol1(bs)) return -1
        } else decodeBinSymbol(bs)
        rcNorm(bs)
        while (foundState == 0) {
            do {
                orderFall++; minContext = suffix(minContext)
                if (minContext <= sa.pText || minContext > sa.hiUnit) return -1
            } while (numStats(minContext) == numMasked)
            if (!decodeSymbol2(bs)) return -1
            rcNorm(bs)
        }
        val sym = stSym(foundState)
        if (orderFall == 0 && stSucc(foundState) > sa.pText) {
            minContext = stSucc(foundState); maxContext = minContext
        } else {
            updateModel(); if (escCount == 0) {
                charMask.fill(0); escCount = 1
            }
        }
        return sym
    }

    private fun decodeSymbol1(bs: RarBitStream): Boolean {
        val sf = summFreq(minContext)
        val count = rcGetCurrentCount(sf); if (count >= sf) return false
        var p = statsPtr(minContext)
        var hiCnt = stFreq(p)
        if (count < hiCnt) {
            rcRemoveSubrange(0, hiCnt); foundState = p
            val f = hiCnt + 4; setStFreq(p, f); setSummFreq(minContext, sf + 4)
            prevSuccess = if (2 * hiCnt > sf) 1 else 0; runLength += prevSuccess
            if (f > MAX_FREQ) rescale(); return true
        }
        prevSuccess = 0
        val ns = numStats(minContext)
        var i = ns - 1
        while (i > 0) {
            p += 6; hiCnt += stFreq(p)
            if (hiCnt > count) {
                rcRemoveSubrange(hiCnt - stFreq(p), hiCnt); update1(p); return true
            }
            i--
        }
        hiBitsFlag = if (foundState != 0 && stSym(foundState) >= 0x40) 0x08 else 0
        p = statsPtr(minContext); for (k in 0 until ns) charMask[stSym(p + k * 6)] = escCount
        numMasked = ns; foundState = 0; rcRemoveSubrange(hiCnt, sf); return true
    }

    private fun decodeBinSymbol(bs: RarBitStream) {
        val rs = minContext + 2
        val ns = numStats(suffix(minContext))
        if (ns !in 1..256) return
        val bsIdx =
            NS2BS_INDX[ns - 1] + hiBitsFlag + (if (stSym(rs) >= 0x40) 0x10 else 0) + ((runLength ushr 26) and 0x20)
        val fIdx = stFreq(rs) - 1
        val pr = binSumm[fIdx][bsIdx and 63]
        if (rcGetCurrentShiftCount() < pr) {
            foundState = rs; setStFreq(rs, stFreq(rs) + if (stFreq(rs) < 128) 1 else 0)
            rcRemoveSubrange(0, pr); binSumm[fIdx][bsIdx and 63] =
                pr + INTERVAL - ((pr + (1 shl (PERIOD_BITS - 2))) ushr PERIOD_BITS)
            prevSuccess = 1; runLength++
        } else {
            rcRemoveSubrange(pr, BIN_SCALE); binSumm[fIdx][bsIdx and 63] =
                pr - ((pr + (1 shl (PERIOD_BITS - 2))) ushr PERIOD_BITS)
            initEsc = EXP_ESCAPE[pr ushr 10]; numMasked = 1; charMask[stSym(rs)] =
                escCount; prevSuccess = 0; foundState = 0
        }
    }

    private fun decodeSymbol2(bs: RarBitStream): Boolean {
        val diff = numStats(minContext) - numMasked
        val psee2 = if (numStats(minContext) != 256) see2[NS2INDX[diff - 1]][(if (diff < numStats(
                suffix(minContext)
            ) - numStats(minContext)
        ) 1 else 0) + (if (summFreq(minContext) < 11 * numStats(minContext)) 2 else 0) + (if (numMasked > diff) 4 else 0) + hiBitsFlag] else dummySee2
        var p = statsPtr(minContext) - 6
        var hiCnt = 0
        val sl = IntArray(diff)
        var idx = 0
        while (idx < diff) {
            do {
                p += 6
            } while (charMask[stSym(p)] == escCount); hiCnt += stFreq(p); sl[idx++] = p
        }
        val escFreq = psee2.getMean()
        val tot = hiCnt + escFreq
        val count = rcGetCurrentCount(tot); if (count >= tot) return false
        if (count < hiCnt) {
            hiCnt = 0; idx = 0; while (hiCnt <= count) {
                p = sl[idx++]; hiCnt += stFreq(p)
            }
            rcRemoveSubrange(hiCnt - stFreq(p), hiCnt); psee2.update(); update2(p); return true
        }
        rcRemoveSubrange(hiCnt, tot); psee2.summ += tot
        for (k in 0 until diff) charMask[stSym(sl[k])] = escCount
        numMasked = numStats(minContext); return true
    }

    private fun swapStates(s1: Int, s2: Int) {
        val sym = stSym(s1)
        val fr = stFreq(s1)
        val su = stSucc(s1)
        setStSym(s1, stSym(s2)); setStFreq(s1, stFreq(s2)); setStSucc(s1, stSucc(s2))
        setStSym(s2, sym); setStFreq(s2, fr); setStSucc(s2, su)
    }

    private fun update1(p: Int) {
        foundState = p; setStFreq(p, stFreq(p) + 4); setSummFreq(
            minContext, summFreq(minContext) + 4
        )
        if (stFreq(p) > stFreq(p - 6)) {
            swapStates(p, p - 6); foundState = p - 6; if (stFreq(foundState) > MAX_FREQ) rescale()
        }
    }

    private fun update2(p: Int) {
        foundState = p; setStFreq(p, stFreq(p) + 4); setSummFreq(
            minContext, summFreq(minContext) + 4
        )
        if (stFreq(foundState) > MAX_FREQ) rescale(); escCount++; runLength = initRl
    }

    private fun rescale() {
        val ns = numStats(minContext)
        val st = statsPtr(minContext)
        var p = st + (ns - 1) * 6
        while (p != st) {
            var q = p; while (q != st && stFreq(q) > stFreq(q - 6)) {
                swapStates(q, q - 6); q -= 6
            }; p -= 6
        }
        var escF = summFreq(minContext) - stFreq(st)
        val adder = if (orderFall != 0) 1 else 0
        setStFreq(st, (stFreq(st) + adder) ushr 1)
        var sf = stFreq(st)
        var alive = 1
        for (i in 1 until ns) {
            val s = st + i * 6; escF -= stFreq(s)
            val f = (stFreq(s) + adder) ushr 1; setStFreq(s, f)
            if (f != 0) {
                sf += f; if (i != alive) swapStates(s, st + alive * 6); alive++
            }
        }
        if (alive == 1) {
            val sym = stSym(st)
            var fr = stFreq(st)
            val su = stSucc(st)
            do {
                fr -= (fr ushr 1); escF = escF ushr 1
            } while (escF > 1)
            sa.freeUnits(st, (ns + 1) ushr 1); setNumStats(minContext, 1)
            val rs = minContext + 2; setStSym(rs, sym); setStFreq(rs, fr); setStSucc(
                rs, su
            ); foundState = rs
        } else {
            sf += (escF + 1) ushr 1; setSummFreq(minContext, sf)
            val oldNu = (ns + 1) ushr 1
            val newNu = (alive + 1) ushr 1
            if (oldNu != newNu) setStatsPtr(minContext, sa.shrinkUnits(st, oldNu, newNu))
            setNumStats(minContext, alive); foundState = statsPtr(minContext)
        }
    }

    private fun createSuccessors(initSu: Int): Int {
        val ps = IntArray(64)
        var psp = 0
        var c = minContext
        val upBranch = initSu
        ps[psp++] = foundState
        while (suffix(c) != 0) {
            c = suffix(c)
            var s: Int
            if (numStats(c) != 1) {
                s = statsPtr(c); while (stSym(s) != stSym(foundState)) s += 6
            } else s = c + 2
            if (stSucc(s) != upBranch) {
                c = stSucc(s); break
            }
            ps[psp++] = s
        }
        val upSym = sa.getByte(upBranch)
        val upSucc = upBranch + 1
        val upFreq = if (numStats(c) != 1) {
            var s = statsPtr(c); while (stSym(s) != upSym) s += 6
            val cf = stFreq(s) - 1
            val s0 =
                summFreq(c) - numStats(c) - cf; 1 + if (2 * cf <= s0) (if (5 * cf > s0) 1 else 0) else ((2 * cf + 3 * s0 - 1) / (2 * s0))
        } else stFreq(c + 2)
        while (psp > 0) {
            val nc = sa.allocContext(); if (nc == 0) return 0
            setNumStats(nc, 1); setSuffix(nc, c)
            val rs = nc + 2
            setStSym(rs, upSym); setStFreq(rs, upFreq); setStSucc(rs, upSucc)
            setStSucc(ps[--psp], nc); c = nc
        }
        return c
    }

    private fun updateModel() {
        val sym = stSym(foundState)
        val fr = stFreq(foundState)
        var su = stSucc(foundState)
        if (su == 0) {
            if (sa.pText >= sa.unitsStart) {
                restartModelRare(); return
            }
            sa.setByte(sa.pText, sym); sa.pText++; su = sa.pText; setStSucc(foundState, su)
        } else if (su <= sa.pText) {
            su = createSuccessors(su); if (su == 0) {
                restartModelRare(); return
            }
        }
        if (orderFall == 0) {
            if (su <= sa.pText) {
                val nc = sa.allocContext(); if (nc == 0) {
                    restartModelRare(); return
                }; setNumStats(nc, 1); setSuffix(nc, minContext); setStSym(nc + 2, sym); setStFreq(
                    nc + 2, 1
                ); setStSucc(nc + 2, 0); setStSucc(foundState, nc); su = nc
            }; minContext = su; maxContext = su; return
        }
        var c = maxContext
        val target = minContext
        while (c != target && c > sa.pText) {
            val ns = numStats(c)
            if (ns != 1) {
                if ((ns and 1) == 0) {
                    val np = sa.expandUnits(statsPtr(c), ns ushr 1); if (np == 0) {
                        restartModelRare(); return
                    }; setStatsPtr(c, np)
                }
                setSummFreq(c, summFreq(c) + if (2 * ns < numStats(suffix(c))) 1 else 0)
            } else {
                val p = sa.allocUnits(1); if (p == 0) {
                    restartModelRare(); return
                }
                val rs = c + 2; setStSym(p, stSym(rs))
                val f = stFreq(rs); setStFreq(p, if (f < 4 * 11) f + f else 120); setStSucc(
                    p, stSucc(rs)
                )
                setStatsPtr(c, p); setNumStats(c, 2); setSummFreq(
                    c, stFreq(p) + initEsc + if (ns > 3) 1 else 0
                )
            }
            val sf = 2 * (fr + 6) * summFreq(c) / (summFreq(minContext) + fr)
            val nf = if (sf < 6) 1 + (if (sf > 1) 1 else 0) + (if (sf >= 4) 1 else 0) else 4
            setSummFreq(c, summFreq(c) + nf)
            val s = statsPtr(c) + numStats(c) * 6
            setStSym(s, sym); setStFreq(s, nf); setStSucc(s, su); setNumStats(
                c, numStats(c) + 1
            ); c = suffix(c)
        }
        maxContext = su; minContext = su; orderFall = 0
    }

    fun decodeStream(bs: RarBitStream, win: RarWindow, targetOut: Int): Int {
        while (win.outputSize < targetOut) {
            val c = decodeChar(bs); if (c < 0) return -1
            if (c == escChar) {
                val next = decodeChar(bs); if (next < 0) return -1
                if (next == 0) return 0
                if (next == 2) return 2; if (next == 3) {
                    val fl = decodeChar(bs); if (fl < 0) return -1
                    var ln = (fl and 7) + 1; if (ln == 7) {
                        val b = decodeChar(bs); if (b < 0) return -1; ln = b + 7
                    } else if (ln == 8) {
                        val b1 = decodeChar(bs)
                        val b2 = decodeChar(bs); if (b1 < 0 || b2 < 0) return -1; ln =
                            (b1 shl 8) or b2
                    }; for (k in 0 until ln) if (decodeChar(bs) < 0) return -1; continue
                }
                if (next == 4) {
                    var d = 0; for (k in 0 until 3) {
                        val b = decodeChar(bs); if (b < 0) return -1; d = (d shl 8) or b
                    }
                    val ln = decodeChar(bs); if (ln < 0) return -1; win.copyMatch(
                        d + 2, ln + 32
                    ); continue
                }
                if (next == 5) {
                    val ln = decodeChar(bs); if (ln < 0) return -1; win.copyMatch(
                        1, ln + 4
                    ); continue
                }
            }
            win.putByte(c)
        }
        return 1
    }
}
