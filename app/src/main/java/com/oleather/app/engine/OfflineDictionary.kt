package com.oleather.app.engine
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import java.net.URL
internal object OfflineDictionary {
  private var assetRef: java.lang.ref.SoftReference<Map<String, String>>? = null
  private fun loadAssets(ctx: Context): Map<String, String> {
    assetRef?.get()?.let { return it }
    val m = HashMap<String, StringBuilder>(32768)
    runCatching {
      ctx.assets.open("offline_dict.tsv").bufferedReader().useLines { lines ->
        lines.forEach { ln ->
          val parts = ln.split('\t', limit = 3)
          if (parts.size >= 3) {
            val k = parts[0].trim().lowercase()
            val sb = m.getOrPut(k) { StringBuilder() }
            if (sb.length < 900) {
              if (sb.isNotEmpty()) sb.append("\n\n")
              if (parts[1].isNotBlank()) sb.append("[${parts[1]}]\n")
              sb.append("\u2022 ${parts[2]}")
            }
          }
        }
      }
    }
    return m.mapValues { it.value.toString() }.also { assetRef = java.lang.ref.SoftReference(it) }
  }
  private fun candidates(w: String): List<String> = buildList {
    add(w)
    if (w.endsWith("ies") && w.length > 4) add(w.dropLast(3) + "y")
    if (w.endsWith("es") && w.length > 3) add(w.dropLast(2))
    if (w.endsWith("s") && w.length > 3) add(w.dropLast(1))
    if (w.endsWith("ed") && w.length > 4) { add(w.dropLast(2)); add(w.dropLast(1)) }
    if (w.endsWith("ing") && w.length > 5) { add(w.dropLast(3)); add(w.dropLast(3) + "e") }
    if (w.endsWith("ly") && w.length > 4) add(w.dropLast(2))
  }
  fun lookup(ctx: Context, rawWord: String): String {
    val clean = rawWord.trim().split(Regex("\\s+")).first().replace(Regex("[^A-Za-z-]"), "").lowercase()
    if (clean.isEmpty()) return "Select a word to define."
    val aMap = loadAssets(ctx)
    for (c in candidates(clean)) {
      aMap[c]?.let { return "$it\n\n(Offline Dictionary)" }
    }
    return "No offline definition found for \"$rawWord\"."
  }
}