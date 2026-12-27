package com.oleather.app.engine.rar

import java.io.File
import java.io.RandomAccessFile

internal object RarArchive {
    private val tlErr = ThreadLocal<String>()
    var lastError: String get() = tlErr.get() ?: ""; set(v) = tlErr.set(v)
    private val RAR4_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val RAR5_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    private fun detectVersion(raf: RandomAccessFile): Int {
        if (raf.length() < 14L) return 0
        val hdr = ByteArray(8); raf.seek(0L)
        val n = raf.read(hdr)
        if (n >= 8 && RAR5_MAGIC.indices.all { hdr[it] == RAR5_MAGIC[it] }) return 5
        if (n >= 7 && RAR4_MAGIC.indices.all { hdr[it] == RAR4_MAGIC[it] }) return 4
        return 0
    }

    fun listEntries(file: File): List<RarFileEntry> = runCatching {
        if (!file.exists() || file.length() < 14L) return@runCatching emptyList()
        RandomAccessFile(file, "r").use { raf ->
            when (detectVersion(raf)) {
                4 -> Rar4Decoder.scanEntries(raf); 5 -> Rar5Decoder.scanEntries(raf); else -> emptyList()
            }
        }
    }.getOrDefault(emptyList())

    fun extractEntry(
        file: File, allEntries: List<RarFileEntry>, targetEntry: RarFileEntry
    ): ByteArray? = runCatching {
        val idx =
            allEntries.indexOfFirst { it === targetEntry || (it.name == targetEntry.name && it.dataOffset == targetEntry.dataOffset) }
        if (idx < 0 || !file.exists()) return@runCatching null
        val target = allEntries[idx]
        lastError = "OK"; if (target.isEncrypted) {
        lastError = "ENCRYPTED"; return@runCatching null
    }; if (target.unpackedSize !in 1L..16_000_000L) {
        lastError = "SIZE_" + target.unpackedSize; return@runCatching null
    }
        RandomAccessFile(file, "r").use { raf ->
            val ver = detectVersion(raf)
            var start = idx; while (start > 0 && allEntries[start].isSolid) start--
            val maxDict =
                allEntries.subList(start, idx + 1).maxOfOrNull { it.dictSize } ?: target.dictSize
            if (ver == 4) {
                val ses = Rar4Decoder.Session(maxDict)
                for (i in start..idx) {
                    val bytes = Rar4Decoder.extractEntry(raf, allEntries[i], ses) ?: run {
                        lastError =
                            "DECODE_NULL_v" + ver + "_m" + target.method + ":" + Rar4Decoder.why; return@runCatching null
                    }
                    if (i == idx) return@runCatching if (target.crc32 == 0L || RarBitStream.crc32(
                            bytes
                        ) == target.crc32
                    ) bytes else run { lastError = "CRC_MISMATCH"; null }
                }
            } else if (ver == 5) {
                val ses = Rar5Decoder.Session(maxDict)
                for (i in start..idx) {
                    val bytes = Rar5Decoder.extractEntry(raf, allEntries[i], ses) ?: run {
                        lastError =
                            "DECODE_NULL_v" + ver + "_m" + target.method + ":" + Rar5Decoder.why; return@runCatching null
                    }
                    if (i == idx) return@runCatching if (target.crc32 == 0L || RarBitStream.crc32(
                            bytes
                        ) == target.crc32
                    ) bytes else run { lastError = "CRC_MISMATCH"; null }
                }
            }
            null
        }
    }.onFailure {
        lastError =
            "EX_" + it.javaClass.simpleName + ":" + (it.stackTrace.firstOrNull()?.lineNumber ?: 0)
    }.getOrNull()
}