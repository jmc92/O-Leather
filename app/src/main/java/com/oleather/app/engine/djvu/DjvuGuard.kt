package com.oleather.app.engine.djvu

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.oleather.app.engine.BookDiskCache
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal object DjvuGuard {
    const val MAX_FILE_BYTES = 1536L * 1024L * 1024L
    const val MAX_CHUNK_BYTES = 24 * 1024 * 1024
    private const val MIN_FREE_HEAP = 44L * 1024L * 1024L
    private const val MAX_TMP_DISK_BYTES = 512L * 1024L * 1024L
    private const val MAX_PAGE_DISK_BYTES = 120L * 1024L * 1024L
    private val activeGen = AtomicLong(0L)
    private val keyGens = ConcurrentHashMap<String, Long>()

    private val bmpCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun nextGeneration(pageKey: String = "global"): Long {
        val g = activeGen.incrementAndGet()
        keyGens[pageKey] = g
        if (keyGens.size > 32) keyGens.clear()
        return g
    }

    fun checkCancelled(gen: Long) {
        if (Thread.currentThread().isInterrupted) {
            throw CancellationException("Stale DjVu decode cancelled")
        }
    }

    fun freeHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        return (rt.maxMemory() - used).coerceAtLeast(0L)
    }

    fun isLowSystemRam(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.lowMemory || mi.availMem < 220L * 1024L * 1024L
    }

    fun maxTargetDim(ctx: Context? = null): Int {
        val free = freeHeapBytes()
        val lowSys = ctx != null && isLowSystemRam(ctx)
        return when {
            lowSys || free < 62L * 1024L * 1024L -> 780
            free < 92L * 1024L * 1024L -> 1100
            BookDiskCache.highRes -> 2000
            else -> 1350
        }
    }

    fun canAllocate(bytes: Long): Boolean {
        if (bytes <= 0L) return true
        if (bytes > MAX_CHUNK_BYTES) return false
        return freeHeapBytes() - bytes >= MIN_FREE_HEAP
    }

    fun requireBudget(bytes: Long, tag: String) {
        if (!canAllocate(bytes)) {
            bmpCache.evictAll()
            System.gc()
            if (!canAllocate(bytes)) {
                throw OutOfMemoryError("DjvuGuard blocked " + bytes + " bytes at " + tag)
            }
        }
    }

    fun computeSubsample(width: Int, height: Int, ctx: Context? = null): Int {
        val lim = maxTargetDim(ctx)
        var s = 1
        while (width / s > lim || height / s > lim) {
            s *= 2
        }
        val bpp = if (BookDiskCache.highRes && lim >= 1350) 4L else 2L
        while (s < 32) {
            val est =
                (width / s).coerceAtLeast(1).toLong() * (height / s).coerceAtLeast(1).toLong() * bpp
            if (canAllocate(est * 2L)) break
            s *= 2
        }
        return s
    }

    fun getCachedBitmap(key: String): Bitmap? = bmpCache.get(key)?.takeIf { !it.isRecycled }

    fun putCachedBitmap(key: String, bmp: Bitmap) {
        if (!bmp.isRecycled && bmp.allocationByteCount <= 12 * 1024 * 1024) {
            bmpCache.put(key, bmp)
        }
    }

    fun loadDiskPage(ctx: Context, key: String): Bitmap? {
        val f = pageDiskFile(ctx, key)
        if (!f.exists() || f.length() < 32L) return null
        f.setLastModified(System.currentTimeMillis())
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig =
                if (BookDiskCache.highRes && freeHeapBytes() >= 92L * 1024L * 1024L) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeFile(f.absolutePath, opts) }.getOrNull()
    }

    fun saveDiskPage(ctx: Context, key: String, bmp: Bitmap) {
        if (bmp.isRecycled) return
        runCatching {
            val f = pageDiskFile(ctx, key)
            val tmp = File(f.parentFile, f.name + ".tmp")
            FileOutputStream(tmp).use { out ->
                @Suppress("DEPRECATION") bmp.compress(Bitmap.CompressFormat.WEBP, 90, out)
            }
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
            trimDir(f.parentFile, MAX_PAGE_DISK_BYTES, f.name)
        }
    }

    private fun pageDiskFile(ctx: Context, key: String): File {
        val dir = File(ctx.cacheDir, "djvu_pages").apply { mkdirs() }
        val h1 = key.hashCode().toLong() and 0xffffffffL
        val h2 = key.reversed().hashCode().toLong() and 0xffffffffL
        return File(dir, "pg_" + h1 + "_" + h2 + ".webp")
    }

    fun evictAll() {
        bmpCache.evictAll()
    }

    fun materializeTempFile(ctx: Context, uri: Uri): File? {
        val dir = File(ctx.cacheDir, "djvu_tmp").apply { mkdirs() }
        val dst = File(dir, "dj_" + (uri.toString().hashCode().toLong() and 0xffffffffL) + ".djvu")
        if (dst.exists() && dst.length() >= 16L) {
            dst.setLastModified(System.currentTimeMillis())
            return dst
        }
        val tmp = File(dir, dst.name + ".tmp")
        val ins = ctx.contentResolver.openInputStream(uri) ?: return null
        var total = 0L
        ins.use { input ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_FILE_BYTES) {
                        tmp.delete()
                        return null
                    }
                    out.write(buf, 0, n)
                }
            }
        }
        if (total < 16L) {
            tmp.delete()
            return null
        }
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
        trimDir(dir, MAX_TMP_DISK_BYTES, dst.name)
        return dst
    }

    private fun trimDir(dir: File?, capBytes: Long, keepName: String) {
        val files = dir?.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= capBytes) break
            if (f.name == keepName) continue
            total -= f.length()
            f.delete()
        }
    }
}