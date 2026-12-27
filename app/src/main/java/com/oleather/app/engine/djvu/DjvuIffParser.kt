package com.oleather.app.engine.djvu

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

internal data class DjvuChunk(
    val id: String,
    val formType: String? = null,
    val headerOffset: Long,
    val dataOffset: Long,
    val dataSize: Long,
    val children: List<DjvuChunk> = emptyList()
)

internal data class DjvuPageInfo(
    val width: Int,
    val height: Int,
    val minorVersion: Int,
    val majorVersion: Int,
    val dpi: Int,
    val gamma: Double,
    val rotation: Int
)

internal class DjvuIffParser(file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val fileLength = raf.length()

    fun parseRoot(): DjvuChunk {
        if (fileLength < 16L) throw IOException("Truncated DjVu file")
        raf.seek(0L)
        val magic = readFourCC()
        if (magic != "AT&T") throw IOException("Invalid DjVu magic: " + magic)
        return readChunk(4L, fileLength, 0)
    }

    private fun readChunk(offset: Long, boundaryEnd: Long, depth: Int): DjvuChunk {
        if (depth > 8) throw IOException("IFF85 nesting depth exceeded")
        if (offset + 8L > boundaryEnd) throw IOException("Truncated chunk header at " + offset)
        raf.seek(offset)
        val id = readFourCC()
        val size = raf.readInt().toLong() and 0xffffffffL
        val payloadStart = offset + 8L
        val payloadEnd = payloadStart + size
        if (payloadEnd > boundaryEnd) throw IOException("Chunk " + id + " exceeds boundary")
        if (id == "FORM") {
            if (size < 4L) throw IOException("Invalid FORM size")
            val formType = readFourCC()
            val children = ArrayList<DjvuChunk>()
            var cursor = payloadStart + 4L
            while (cursor < payloadEnd) {
                val child = readChunk(cursor, payloadEnd, depth + 1)
                children.add(child)
                val rawSpan = child.dataOffset - child.headerOffset + child.dataSize
                val padded = if (rawSpan % 2L == 1L) rawSpan + 1L else rawSpan
                cursor = child.headerOffset + padded
            }
            return DjvuChunk(id, formType, offset, payloadStart + 4L, size - 4L, children)
        }
        return DjvuChunk(id, null, offset, payloadStart, size, emptyList())
    }

    fun readPageInfo(info: DjvuChunk): DjvuPageInfo {
        if (info.id != "INFO" || info.dataSize < 10L) throw IOException("Invalid INFO chunk")
        raf.seek(info.dataOffset)
        val w = raf.readUnsignedShort()
        val h = raf.readUnsignedShort()
        val minor = raf.readUnsignedByte()
        val major = raf.readUnsignedByte()
        val dpiLo = raf.readUnsignedByte()
        val dpiHi = raf.readUnsignedByte()
        val dpiRaw = (dpiHi shl 8) or dpiLo
        val gammaRaw = raf.readUnsignedByte()
        val flags = raf.readUnsignedByte()
        val rot = when (flags and 0x07) {
            6 -> 90
            2 -> 180
            5 -> 270
            else -> 0
        }
        return DjvuPageInfo(
            width = w.coerceAtLeast(1),
            height = h.coerceAtLeast(1),
            minorVersion = minor,
            majorVersion = major,
            dpi = if (dpiRaw in 25..6000) dpiRaw else 300,
            gamma = if (gammaRaw in 1..100) gammaRaw / 10.0 else 2.2,
            rotation = rot
        )
    }

    fun readChunkBytes(chunk: DjvuChunk): ByteArray {
        if (chunk.dataSize > DjvuGuard.MAX_CHUNK_BYTES.toLong()) {
            throw OutOfMemoryError("Chunk " + chunk.id + " exceeds 24MB limit: " + chunk.dataSize)
        }
        DjvuGuard.requireBudget(chunk.dataSize, "chunk_" + chunk.id)
        val out = ByteArray(chunk.dataSize.toInt())
        raf.seek(chunk.dataOffset)
        raf.readFully(out)
        return out
    }

    private fun readFourCC(): String {
        val b = ByteArray(4)
        raf.readFully(b)
        return String(b, StandardCharsets.US_ASCII)
    }

    override fun close() {
        raf.close()
    }
}