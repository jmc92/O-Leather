package com.oleather.app.data
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
object SafScanner {
  private val EXTS = setOf("PDF","EPUB","TXT","CBZ","FB2","DOCX","MD","HTML","HTM","MOBI","AZW3","RTF","ODT","CB7","DJVU","IMAGES","ZIP")
  fun scanFolders(ctx: Context, trees: List<String>, existing: Set<String>): List<DiscoveredBook> = trees.flatMap { t -> scanTree(ctx, Uri.parse(t), existing) }
  private fun scanTree(ctx: Context, treeUri: Uri, existing: Set<String>): List<DiscoveredBook> {
    val out = mutableListOf<DiscoveredBook>()
    runCatching {
      val rootId = DocumentsContract.getTreeDocumentId(treeUri); val folder = DocumentFile.fromTreeUri(ctx, treeUri)?.name ?: "Folder"
      val q = ArrayDeque<String>(); q.add(rootId)
      val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
      while (q.isNotEmpty()) { val pid = q.removeFirst(); val cu = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, pid)
        ctx.contentResolver.query(cu, cols, null, null, null)?.use { c -> while (c.moveToNext()) {
          val id = c.getString(0) ?: continue; val name = c.getString(1) ?: continue; val mime = c.getString(2) ?: ""
          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { q.add(id); continue }
          val rawExt = name.substringAfterLast(".","").uppercase(); if (rawExt !in EXTS) continue; val ext = if (rawExt == "IMAGES") (if (name.contains("kindle", true) || name.contains("kf8", true)) "MOBI" else "EPUB") else rawExt
          val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString()
          out.add(DiscoveredBook(docUri, name, ext, folder, docUri in existing))
        } } }
    }
    return out
  }
  private fun probeEmbeddedTitle(ctx: Context, uri: Uri, ext: String): String? = runCatching {
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins -> val b = ByteArray(16384); val n = ins.read(b); if (n > 0) b.copyOf(n) else null } ?: return@runCatching null
    if (bytes.size >= 128 && String(bytes, 60, 8, Charsets.ISO_8859_1) == "BOOKMOBI") {
      val bb = java.nio.ByteBuffer.wrap(bytes)
      val r0 = bb.getInt(78)
      if (r0 > 0 && r0 + 92 <= bytes.size) {
        val fnOff = bb.getInt(r0 + 84); val fnLen = bb.getInt(r0 + 88)
        if (fnOff > 0 && fnLen in 2..160 && r0 + fnOff + fnLen <= bytes.size) {
          val t = String(bytes, r0 + fnOff, fnLen, Charsets.UTF_8).trim()
          if (t.isNotEmpty()) return@runCatching t
        }
      }
    }
    if (ext == "TXT") {
      val head = String(bytes, Charsets.UTF_8)
      val tm = Regex("^Title:\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(head)?.groupValues?.get(1)?.trim()
      if (!tm.isNullOrEmpty()) return@runCatching tm.take(80)
      val gm = Regex("Project Gutenberg eBook of ([^\r\n,]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.trim()
      if (!gm.isNullOrEmpty()) return@runCatching gm.take(80)
    }
    if (ext == "EPUB" && bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
      ctx.contentResolver.openInputStream(uri)?.use { ins -> java.util.zip.ZipInputStream(ins).use { z ->
        var e = z.nextEntry
        while (e != null) {
          if (e.name.endsWith(".opf", true)) {
            val xml = String(z.readBytes(), Charsets.UTF_8)
            val m = Regex("<dc:title[^>]*>([^<]+)</dc:title>", RegexOption.IGNORE_CASE).find(xml)
            val t = m?.groupValues?.get(1)?.trim()
            if (!t.isNullOrEmpty()) return@runCatching t
          }
          e = z.nextEntry
        }
      } }
    }
    null
  }.getOrNull()
  fun fromSingleUri(ctx: Context, uri: Uri): BookEntity? {
    val name = (if (uri.scheme == "file") uri.path?.let { java.io.File(it).name } else DocumentFile.fromSingleUri(ctx, uri)?.name) ?: uri.lastPathSegment ?: return null
    val rawExt = name.substringAfterLast(".","").uppercase(); if (rawExt !in EXTS) return null; val ext = if (rawExt == "IMAGES") (if (name.contains("kindle", true) || name.contains("kf8", true)) "MOBI" else "EPUB") else rawExt
    val baseTitle = name.substringBeforeLast(".")
    val looksOpaque = Regex("^(pg)?\\d+([._-](images|kf8|kindle|epub3|epub|noimages|utf8|h))*$", RegexOption.IGNORE_CASE).matches(baseTitle)
    val finalTitle = if (looksOpaque) (probeEmbeddedTitle(ctx, uri, ext) ?: runCatching { val lb = com.oleather.app.engine.MultiFormatEngine.load(ctx, BookEntity(uri.toString(), baseTitle, ext, "Imports"), 1); val pg1 = lb.pages.firstOrNull(); (pg1?.blocks?.filterIsInstance<com.oleather.app.engine.ContentBlock.Heading>()?.firstOrNull()?.label ?: pg1?.blocks?.filterIsInstance<com.oleather.app.engine.ContentBlock.Paragraph>()?.firstOrNull()?.text)?.trim()?.take(80)?.takeIf { it.length >= 2 } }.getOrNull() ?: baseTitle) else baseTitle
    return BookEntity(uri.toString(), finalTitle, ext, "Imports", totalPages = 1)
  }
}