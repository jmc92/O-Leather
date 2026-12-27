package com.oleather.app.engine.rar

internal class RarPpmdSubAlloc {
    companion object {
        const val UNIT_SIZE = 12
        const val N1 = 4
        const val N2 = 4
        const val N3 = 4
        const val N4 = 26
        const val N_INDEXES = N1 + N2 + N3 + N4
        val INDX2UNITS = IntArray(N_INDEXES).also { a ->
            var k = 0
            var idx = 0
            for (i in 0 until N1) {
                k += 1; a[idx++] = k
            }
            for (i in 0 until N2) {
                k += 2; a[idx++] = k
            }
            for (i in 0 until N3) {
                k += 3; a[idx++] = k
            }
            for (i in 0 until N4) {
                k += 4; a[idx++] = k
            }
        }
        val UNITS2INDX = IntArray(128).also { a ->
            var idx = 0
            for (i in 0 until 128) {
                if (INDX2UNITS[idx] < i + 1) idx++
                a[i] = idx
            }
        }
    }

    var heap = IntArray(0)
    var subAllocatorSize = 0
    var glueCount = 0
    var pText = 0
    var unitsStart = 0
    var loUnit = 0
    var hiUnit = 0
    private val freeList = IntArray(N_INDEXES)

    fun startSubAllocator(sasMb: Int): Boolean {
        val bytes = (sasMb.coerceIn(1, 16)) shl 20
        if (subAllocatorSize != bytes) {
            heap = IntArray(bytes ushr 2)
            subAllocatorSize = bytes
        }
        return heap.isNotEmpty()
    }

    fun initSubAllocator() {
        freeList.fill(0)
        pText = 4
        val size2 = UNIT_SIZE * (subAllocatorSize / 8 / UNIT_SIZE * 7)
        val realSize2 = size2 / UNIT_SIZE * UNIT_SIZE
        val size1 = subAllocatorSize - size2
        val realSize1 = size1 / UNIT_SIZE * UNIT_SIZE + size1 % UNIT_SIZE
        hiUnit = realSize1 + realSize2
        unitsStart = hiUnit - realSize2
        loUnit = unitsStart
        glueCount = 0
    }

    fun getInt(addr: Int): Int = heap[addr ushr 2]
    fun setInt(addr: Int, v: Int) {
        heap[addr ushr 2] = v
    }

    fun getByte(addr: Int): Int = (heap[addr ushr 2] ushr ((addr and 3) shl 3)) and 0xFF
    fun setByte(addr: Int, v: Int) {
        val idx = addr ushr 2
        val sh = (addr and 3) shl 3
        heap[idx] = (heap[idx] and (0xFF shl sh).inv()) or ((v and 0xFF) shl sh)
    }

    fun getShort(addr: Int): Int = getByte(addr) or (getByte(addr + 1) shl 8)
    fun setShort(addr: Int, v: Int) {
        setByte(addr, v); setByte(addr + 1, v ushr 8)
    }

    private fun insertNode(p: Int, indx: Int) {
        setInt(p, freeList[indx]); freeList[indx] = p
    }

    private fun removeNode(indx: Int): Int {
        val p = freeList[indx]; if (p != 0) freeList[indx] = getInt(p); return p
    }

    private fun splitBlock(pv: Int, oldIndx: Int, newIndx: Int) {
        val uDiff = INDX2UNITS[oldIndx] - INDX2UNITS[newIndx]
        val p = pv + INDX2UNITS[newIndx] * UNIT_SIZE
        val i = UNITS2INDX[uDiff - 1]
        if (INDX2UNITS[i] != uDiff) {
            insertNode(p, i - 1)
            val p2 = p + INDX2UNITS[i - 1] * UNIT_SIZE
            insertNode(p2, uDiff - INDX2UNITS[i - 1] - 1)
        } else insertNode(p, i)
    }

    fun allocContext(): Int {
        if (hiUnit != loUnit) {
            hiUnit -= UNIT_SIZE; return hiUnit
        }
        if (freeList[0] != 0) return removeNode(0)
        return allocUnitsRare(0)
    }

    fun allocUnits(nu: Int): Int {
        val indx = UNITS2INDX[nu - 1]
        if (freeList[indx] != 0) return removeNode(indx)
        val retVal = loUnit; loUnit += INDX2UNITS[indx] * UNIT_SIZE
        if (loUnit <= hiUnit) return retVal
        loUnit -= INDX2UNITS[indx] * UNIT_SIZE
        return allocUnitsRare(indx)
    }

    private fun allocUnitsRare(indx: Int): Int {
        if (glueCount == 0) {
            glueFreeBlocks(); if (freeList[indx] != 0) return removeNode(indx)
        }
        var i = indx + 1
        while (i < N_INDEXES && freeList[i] == 0) i++
        if (i == N_INDEXES) return 0
        val retVal = removeNode(i); splitBlock(retVal, i, indx); return retVal
    }

    fun expandUnits(oldPtr: Int, oldNu: Int): Int {
        val i0 = UNITS2INDX[oldNu - 1]
        val i1 = UNITS2INDX[oldNu]
        if (i0 == i1) return oldPtr
        val ptr = allocUnits(oldNu + 1); if (ptr == 0) return 0
        for (k in 0 until oldNu * UNIT_SIZE) setByte(ptr + k, getByte(oldPtr + k))
        insertNode(oldPtr, i0); return ptr
    }

    fun shrinkUnits(oldPtr: Int, oldNu: Int, newNu: Int): Int {
        val i0 = UNITS2INDX[oldNu - 1]
        val i1 = UNITS2INDX[newNu - 1]
        if (i0 == i1) return oldPtr
        if (freeList[i1] != 0) {
            val ptr = removeNode(i1)
            for (k in 0 until newNu * UNIT_SIZE) setByte(ptr + k, getByte(oldPtr + k))
            insertNode(oldPtr, i0); return ptr
        }
        splitBlock(oldPtr, i0, i1); return oldPtr
    }

    fun freeUnits(ptr: Int, oldNu: Int) {
        insertNode(ptr, UNITS2INDX[oldNu - 1])
    }

    private fun glueFreeBlocks() {
        glueCount = 255
        val tag = IntArray(subAllocatorSize / UNIT_SIZE + 2)
        val nuArr = IntArray(tag.size)
        for (i in 0 until N_INDEXES) {
            var p = freeList[i]; freeList[i] = 0
            while (p != 0) {
                val nxt = getInt(p)
                val uIdx = (p - unitsStart) / UNIT_SIZE
                if (uIdx in tag.indices) {
                    tag[uIdx] = 1; nuArr[uIdx] = INDX2UNITS[i]
                }
                p = nxt
            }
        }
        var u = 0
        val maxU = (hiUnit - unitsStart) / UNIT_SIZE
        while (u < maxU) {
            if (tag[u] == 1) {
                var total = nuArr[u]
                var v = u + total
                while (v < maxU && tag[v] == 1) {
                    total += nuArr[v]; tag[v] = 0; v += nuArr[v]
                }
                var p = unitsStart + u * UNIT_SIZE
                var rem = total
                while (rem > 128) {
                    insertNode(p, N_INDEXES - 1); p += 128 * UNIT_SIZE; rem -= 128
                }
                if (rem > 0) {
                    val idx = UNITS2INDX[rem - 1]
                    if (INDX2UNITS[idx] != rem) {
                        val k = INDX2UNITS[idx - 1]; insertNode(
                            p, idx - 1
                        ); insertNode(p + k * UNIT_SIZE, rem - k - 1)
                    } else insertNode(p, idx)
                }
                u = v
            } else u++
        }
    }
}
