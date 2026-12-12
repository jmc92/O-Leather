package com.oleather.app.engine
import android.graphics.Bitmap
import android.util.LruCache
internal object PageAutoCrop {
  private val cache = LruCache<Bitmap, Bitmap>(12)
  fun crop(src: Bitmap): Bitmap {
    val key = src
    cache.get(key)?.let { return it }
    val w = src.width; val h = src.height
    if (w < 80 || h < 80) return src
    val px = IntArray(w * h)
    runCatching { src.getPixels(px, 0, w, 0, 0, w, h) }.onFailure { return src }
    var minX = w; var minY = h; var maxX = 0; var maxY = 0
    var y = 0
    while (y < h) {
      val row = y * w
      var x = 0
      while (x < w) {
        val c = px[row + x]
        val lum = (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
        if (lum < 242) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y }
        x += 6
      }
      y += 6
    }
    if (maxX <= minX + 40 || maxY <= minY + 40) return src
    val l = (minX - 12).coerceAtLeast(0); val t = (minY - 12).coerceAtLeast(0)
    val cw = (maxX + 12).coerceAtMost(w) - l; val ch = (maxY + 12).coerceAtMost(h) - t
    val out = if (cw >= w - 16 && ch >= h - 16) src else runCatching { Bitmap.createBitmap(src, l, t, cw, ch) }.getOrDefault(src)
    cache.put(key, out); return out
  }
}