package com.oleather.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream

object SafScanner {
    private val EXTS = setOf(
        "PDF",
        "EPUB",
        "TXT",
        "CBZ",
        "CBR",
        "FB2",
        "DOCX",
        "MD",
        "HTML",
        "HTM",
        "MOBI",
        "AZW3",
        "RTF",
        "ODT",
        "CB7",
        "DJVU",
        "EPUB3",
        "AZW",
        "PRC",
        "DOC",
        "SQLITE3",
        "SQLITE",
        "DB",
        "MHTML",
        "MHT",
        "IMAGES",
        "ZIP"
    )

    private fun normExt(rawExt: String, name: String): String = when (rawExt) {
        "EPUB3" -> "EPUB"
        "MHT" -> "MHTML"
        "SQLITE", "DB" -> "SQLITE3"
        "IMAGES" -> if (name.contains("kindle", true) || name.contains(
                "kf8", true
            )
        ) "MOBI" else "EPUB"

        else -> rawExt
    }

    private fun cleanTitle(name: String): String = name.substringBeforeLast(".")
        .replace(Regex("\\.(epub|iso|mobi|azw3?|prc|doc|mhtml?)$", RegexOption.IGNORE_CASE), "")

    private fun isSafeUri(ctx: Context, uri: Uri): Boolean {
        if (uri.scheme == "content") {
            return true
        }
        if (uri.scheme == "file") {
            val path = uri.path ?: return false
            return runCatching {
                val root = File(ctx.filesDir, "OBooks").canonicalFile
                val target = File(path).canonicalFile
                target.path == root.path || target.path.startsWith(root.path + File.separator)
            }.getOrDefault(false)
        }
        return false
    }

    fun scanFolders(
        ctx: Context, trees: List<String>, existing: Set<String>
    ): List<DiscoveredBook> {
        return trees.flatMap { t -> scanTree(ctx, t.toUri(), existing) }
    }

    private fun scanTree(ctx: Context, treeUri: Uri, existing: Set<String>): List<DiscoveredBook> {
        val out = mutableListOf<DiscoveredBook>()
        try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val folder = DocumentFile.fromTreeUri(ctx, treeUri)?.name ?: "Folder"
            val q = ArrayDeque<String>()
            q.add(rootId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            while (q.isNotEmpty()) {
                val pid = q.removeFirst()
                val cu = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, pid)
                ctx.contentResolver.query(cu, cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val mime = c.getString(2) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            q.add(id)
                            continue
                        }
                        val rawExt = name.substringAfterLast(".", "").uppercase()
                        if (rawExt !in EXTS) {
                            continue
                        }
                        val ext = normExt(rawExt, name)
                        val docUri =
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString()
                        out.add(DiscoveredBook(docUri, name, ext, folder, docUri in existing))
                    }
                }
            }
        } catch (e: SecurityException) {
            Log.w("OL_SAF", "scanTree permission revoked: $treeUri", e)
        } catch (e: Exception) {
            Log.w("OL_SAF", "scanTree failed: $treeUri", e)
        }
        return out
    }

    private fun probeEmbeddedTitle(ctx: Context, uri: Uri, ext: String): String? {
        return runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins ->
                val b = ByteArray(16384)
                val n = ins.read(b)
                if (n > 0) b.copyOf(n) else null
            } ?: return@runCatching null
            if (bytes.size >= 128 && String(bytes, 60, 8, Charsets.ISO_8859_1) == "BOOKMOBI") {
                val bb = ByteBuffer.wrap(bytes)
                val r0 = bb.getInt(78)
                if (r0 > 0 && r0.toLong() + 92L <= bytes.size) {
                    val fnOff = bb.getInt(r0 + 84)
                    val fnLen = bb.getInt(r0 + 88)
                    if (fnOff >= 0 && fnLen in 2..160 && r0.toLong() + fnOff.toLong() + fnLen.toLong() <= bytes.size) {
                        val t = String(bytes, r0 + fnOff, fnLen, Charsets.UTF_8).trim()
                        if (t.isNotEmpty()) {
                            return@runCatching t
                        }
                    }
                }
            }
            if (ext == "TXT") {
                val head = String(bytes, Charsets.UTF_8)
                val tm = Regex(
                    "^Title:\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
                ).find(head)?.groupValues?.get(1)?.trim()
                if (!tm.isNullOrEmpty()) {
                    return@runCatching tm.take(80)
                }
                val gm =
                    Regex("Project Gutenberg eBook of ([^\\r\\n,]+)", RegexOption.IGNORE_CASE).find(
                        head
                    )?.groupValues?.get(1)?.trim()
                if (!gm.isNullOrEmpty()) {
                    return@runCatching gm.take(80)
                }
            }
            if (ext == "EPUB" && bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    ZipInputStream(ins).use { z ->
                        var e = z.nextEntry
                        while (e != null) {
                            if (e.name.endsWith(".opf", true)) {
                                val out = ByteArrayOutputStream()
                                val buf = ByteArray(8192)
                                var tot = 0
                                while (tot < 524288) {
                                    val n = z.read(buf)
                                    if (n < 0) break
                                    tot += n
                                    out.write(buf, 0, n)
                                }
                                val xml = String(out.toByteArray(), Charsets.UTF_8)
                                val m = Regex(
                                    "<dc:title[^>]*>([^<]+)</dc:title>", RegexOption.IGNORE_CASE
                                ).find(xml)
                                val t = m?.groupValues?.get(1)?.trim()
                                if (!t.isNullOrEmpty()) {
                                    return@runCatching t
                                }
                            }
                            e = z.nextEntry
                        }
                    }
                }
            }
            null
        }.getOrNull()
    }

    fun fromSingleUri(ctx: Context, uri: Uri): BookEntity? {
        if (!isSafeUri(ctx, uri)) {
            return null
        }
        val queriedName = if (uri.scheme == "content") {
            try {
                ctx.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
                }
            } catch (e: SecurityException) {
                Log.w("OL_SAF", "fromSingleUri query permission revoked: $uri", e)
                null
            } catch (e: Exception) {
                Log.w("OL_SAF", "fromSingleUri queried failed: $uri", e)
                null
            }
        } else {
            null
        }
        val name = (if (uri.scheme == "file") {
            uri.path?.let { File(it).name }
        } else {
            queriedName ?: DocumentFile.fromSingleUri(ctx, uri)?.name
        }) ?: uri.lastPathSegment ?: return null
        val rawExt = name.substringAfterLast(".", "").uppercase()
        if (rawExt !in EXTS) {
            return null
        }
        val ext = normExt(rawExt, name)
        val baseTitle = cleanTitle(name)
        val looksOpaque = Regex(
            "^(pg)?\\d+([._-](images|kf8|kindle|epub3|epub|noimages|utf8|h))*$",
            RegexOption.IGNORE_CASE
        ).matches(baseTitle)
        val finalTitle = if (looksOpaque) {
            probeEmbeddedTitle(ctx, uri, ext) ?: baseTitle
        } else {
            baseTitle
        }
        return BookEntity(uri.toString(), finalTitle, ext, "Imports", totalPages = 1)
    }
}
