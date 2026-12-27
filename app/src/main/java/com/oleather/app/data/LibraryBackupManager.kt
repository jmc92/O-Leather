package com.oleather.app.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

object LibraryBackupManager {
    private val sharing = java.util.concurrent.atomic.AtomicBoolean(false)

    private data class ExistingBook(
        val currentPage: Int, val lastOpened: Long, val collectionName: String, val title: String
    )

    private fun isSafeUri(ctx: Context, raw: String): Boolean {
        if (raw.isBlank()) {
            return false
        }
        val u = raw.toUri()
        if (u.scheme == "content") {
            return u.authority == "media" || android.provider.DocumentsContract.isTreeUri(u) || android.provider.DocumentsContract.isDocumentUri(
                ctx, u
            )
        }
        if (u.scheme == "file") {
            val path = u.path ?: return false
            return runCatching {
                val root = File(ctx.filesDir, "OBooks").canonicalFile
                val target = File(path).canonicalFile
                target.path == root.path || target.path.startsWith(root.path + File.separator)
            }.getOrDefault(false)
        }
        return false
    }

    fun buildJson(ctx: Context, db: AppDatabase, stats: IntArray? = null): String {
        val sq = db.openHelper.readableDatabase
        fun dump(table: String): JSONArray {
            val arr = JSONArray()
            runCatching {
                sq.query("SELECT * FROM $table").use { c ->
                    while (c.moveToNext()) {
                        val o = JSONObject()
                        for (i in 0 until c.columnCount) {
                            val k = c.getColumnName(i)
                            when (c.getType(i)) {
                                Cursor.FIELD_TYPE_INTEGER -> o.put(k, c.getLong(i))
                                Cursor.FIELD_TYPE_FLOAT -> o.put(k, c.getDouble(i))
                                Cursor.FIELD_TYPE_STRING -> o.put(k, c.getString(i))
                                Cursor.FIELD_TYPE_BLOB, Cursor.FIELD_TYPE_NULL -> Unit
                            }
                        }
                        arr.put(o)
                    }
                }
            }
            return arr
        }

        val sp = ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE)
        val sObj = JSONObject()
        sp.all.forEach { (k, v) ->
            if (v != null) {
                sObj.put(k, v)
            }
        }
        val bArr = dump("books")
        val fArr = dump("folders")
        val bmArr = dump("bookmarks")
        val anArr = dump("annotations")
        val cbArr = dump("collection_bgs")
        if (stats != null && stats.size >= 2) {
            stats[0] = bArr.length()
            stats[1] = bmArr.length()
        }
        return JSONObject().put("app", "O-Leather")
            .put("version", 2)
            .put("exportedAt", System.currentTimeMillis())
            .put("settings", sObj)
            .put("books", bArr)
            .put("folders", fArr)
            .put("bookmarks", bmArr)
            .put("annotations", anArr)
            .put("collection_bgs", cbArr)
            .toString()
    }

    fun exportToUri(ctx: Context, db: AppDatabase, uri: Uri): String {
        return runCatching {
            val st = IntArray(2)
            val json = buildJson(ctx, db, st)
            val out = ctx.contentResolver.openOutputStream(uri) ?: error("Cannot write file")
            out.use { it.write(json.toByteArray()) }
            "Backed up ${st[0]} books, ${st[1]} bookmarks, notes & settings"
        }.getOrElse {
            "Backup failed: ${it.message}"
        }
    }

    fun autoBackupSession(ctx: Context, db: AppDatabase) {
        runCatching {
            val st = IntArray(2)
            val bytes = buildJson(ctx, db, st).toByteArray()
            if (st[0] == 0) {
                return
            }
            val col = MediaStore.Files.getContentUri("external")
            val sel =
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val existing = ctx.contentResolver.query(
                col,
                arrayOf(MediaStore.MediaColumns._ID),
                sel,
                arrayOf("oleather_autobackup.json", "%OBooks%"),
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    ContentUris.withAppendedId(col, c.getLong(0))
                } else {
                    null
                }
            }
            val target = existing ?: ctx.contentResolver.insert(col, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "oleather_autobackup.json")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/OBooks")
            })
            target?.let { u ->
                ctx.contentResolver.openOutputStream(u, "wt")?.use { it.write(bytes) }
            }
        }
    }

    private fun readBounded(ins: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var tot = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) {
                break
            }
            tot += n
            if (tot > 32_000_000L) {
                error("Backup exceeds 32 MB limit")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    suspend fun importFromUri(ctx: Context, db: AppDatabase, uri: Uri): String {
        return runCatching {
            val ins = ctx.contentResolver.openInputStream(uri) ?: error("Cannot read file")
            val txt = ins.use { String(readBounded(it)) }
            val root = JSONObject(txt)
            if (root.optString("app") != "O-Leather" || root.optInt("version", 0) !in 1..2) {
                error("Invalid or unsupported O-Leather backup file")
            }
            val floatKeys = setOf("fsize", "space", "ttsrate", "ttspitch", "lib_scale")
            root.optJSONObject("settings")?.let { sObj ->
                ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE).edit {
                    val it = sObj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        when (val v = sObj.get(k)) {
                            is Boolean -> putBoolean(k, v)
                            is Number -> {
                                if (k in floatKeys) {
                                    putFloat(k, v.toFloat())
                                } else if (v is Long || v.toLong() !in Int.MIN_VALUE..Int.MAX_VALUE) {
                                    putLong(k, v.toLong())
                                } else {
                                    putInt(k, v.toInt())
                                }
                            }

                            is String -> putString(k, v)
                        }
                    }
                }
            }
            val bArr = root.optJSONArray("books") ?: JSONArray()
            val books = (0 until bArr.length()).mapNotNull { i ->
                val o = bArr.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optString("uri")
                val t = o.optString("title")
                val f = o.optString("format")
                if (!isSafeUri(ctx, u) || t.isEmpty() || f.isEmpty()) {
                    null
                } else {
                    BookEntity(
                        u,
                        t,
                        f,
                        o.optString("folderName", "Imports"),
                        o.optInt("currentPage", 1).coerceAtLeast(1),
                        o.optInt("totalPages", 1).coerceAtLeast(1),
                        o.optLong("lastOpened", 0L),
                        o.optString("collectionName", "")
                    )
                }
            }
            val fArr = root.optJSONArray("folders") ?: JSONArray()
            val bmArr = root.optJSONArray("bookmarks") ?: JSONArray()
            val anArr = root.optJSONArray("annotations") ?: JSONArray()
            val cbArr = root.optJSONArray("collection_bgs") ?: JSONArray()
            var restoredBm = 0
            db.withTransaction {
                val sq = db.openHelper.readableDatabase
                val exBooks = HashMap<String, ExistingBook>()
                runCatching {
                    sq.query("SELECT uri,currentPage,lastOpened,collectionName,title FROM books")
                        .use { c ->
                            while (c.moveToNext()) {
                                exBooks[c.getString(0)] = ExistingBook(
                                    c.getInt(1),
                                    c.getLong(2),
                                    c.getString(3) ?: "",
                                    c.getString(4) ?: ""
                                )
                            }
                        }
                }
                if (books.isNotEmpty()) {
                    db.bookDao().insertAll(books)
                }
                for (b in books) {
                    val ex = exBooks[b.uri] ?: continue
                    val newer =
                        b.lastOpened > ex.lastOpened || (b.lastOpened == ex.lastOpened && b.currentPage > ex.currentPage) || (ex.currentPage <= 1 && b.currentPage > 1)
                    if (newer) {
                        db.bookDao()
                            .updateProgress(b.uri, b.currentPage, b.totalPages, b.lastOpened)
                    }
                    if (ex.collectionName.isBlank() && b.collectionName.isNotBlank()) {
                        db.bookDao().setCollection(listOf(b.uri), b.collectionName)
                    }
                    if (b.title.isNotBlank() && b.title != ex.title) {
                        db.bookDao().renameBook(b.uri, b.title)
                    }
                }
                for (i in 0 until fArr.length()) {
                    val o = fArr.optJSONObject(i) ?: continue
                    val tu = o.optString("treeUri")
                    if (isSafeUri(ctx, tu)) {
                        db.bookDao().upsertFolder(
                            WatchedFolderEntity(tu, o.optString("displayName", "Folder"))
                        )
                    }
                }
                val exBm = HashSet<String>()
                runCatching {
                    sq.query("SELECT bookUri,page,label FROM bookmarks").use { c ->
                        while (c.moveToNext()) {
                            val bUri = c.getString(0) ?: ""
                            val lbl = c.getString(2) ?: ""
                            exBm.add("$bUri|${c.getInt(1)}|$lbl")
                        }
                    }
                }
                for (i in 0 until bmArr.length()) {
                    val o = bmArr.optJSONObject(i) ?: continue
                    val bUri = o.optString("bookUri")
                    val pg = o.optInt("page", 0)
                    val lbl = o.optString("label")
                    if (isSafeUri(ctx, bUri) && pg >= 1 && exBm.add("$bUri|$pg|$lbl")) {
                        restoredBm++
                        db.bookmarkDao().insert(
                            BookmarkEntity(
                                bookUri = bUri,
                                page = pg,
                                label = lbl,
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
                val exAn = HashSet<String>()
                runCatching {
                    sq.query("SELECT bookUri,page,selectedText,note FROM annotations").use { c ->
                        while (c.moveToNext()) {
                            val bUri = c.getString(0) ?: ""
                            val selTxt = c.getString(2) ?: ""
                            val nt = c.getString(3) ?: ""
                            exAn.add("$bUri|${c.getInt(1)}|$selTxt|$nt")
                        }
                    }
                }
                for (i in 0 until anArr.length()) {
                    val o = anArr.optJSONObject(i) ?: continue
                    val bUri = o.optString("bookUri")
                    val pg = o.optInt("page", 0)
                    val selTxt = o.optString("selectedText")
                    val nt = o.optString("note")
                    if (isSafeUri(
                            ctx, bUri
                        ) && pg >= 1 && selTxt.isNotEmpty() && exAn.add("$bUri|$pg|$selTxt|$nt")
                    ) {
                        db.annotationDao().insert(
                            AnnotationEntity(
                                bookUri = bUri,
                                page = pg,
                                selectedText = selTxt,
                                note = nt,
                                colorArgb = o.optLong("colorArgb", 0xFFFFEB3BL),
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
                for (i in 0 until cbArr.length()) {
                    val o = cbArr.optJSONObject(i) ?: continue
                    val nm = o.optString("name")
                    val bg = o.optString("bgUri", "")
                    val safeBg = if (bg.isEmpty() || isSafeUri(ctx, bg)) bg else ""
                    if (nm.isNotEmpty()) {
                        db.bookDao().upsertColBg(CollectionBgEntity(nm, safeBg))
                    }
                }
            }
            "Restored ${books.size} books, $restoredBm bookmarks, notes & settings"
        }.getOrElse {
            "Restore failed: ${it.message}"
        }
    }

    fun openGoogleDrive(ctx: Context) {
        if (!sharing.compareAndSet(false, true)) return
        CoroutineScope(Dispatchers.IO).launch {
            val res = try {
                runCatching {
                    val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
                    val f = File(dir, "oleather_backup.json")
                    val tmp = File(dir, "oleather_backup.tmp")
                    tmp.writeText(buildJson(ctx, AppDatabase.get(ctx)))
                    if (!tmp.renameTo(f)) {
                        tmp.copyTo(f, overwrite = true)
                        tmp.delete()
                    }
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                }
            } finally {
                sharing.set(false)
            }
            withContext(Dispatchers.Main) {
                res.onSuccess { u ->
                    try {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "O-Leather Backup")
                            putExtra(Intent.EXTRA_STREAM, u)
                            clipData = ClipData.newRawUri("O-Leather Backup", u)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val chooser = Intent.createChooser(send, "Share Backup")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(chooser)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(ctx, "No share app available", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}
