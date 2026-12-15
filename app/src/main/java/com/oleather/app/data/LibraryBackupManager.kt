package com.oleather.app.data
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import org.json.*
object LibraryBackupManager {
  fun buildJson(ctx: Context, db: AppDatabase): String {
    val sq = db.openHelper.readableDatabase
    fun dump(table: String): JSONArray = JSONArray().apply {
      runCatching { sq.query("SELECT * FROM $table").use { c ->
        while (c.moveToNext()) {
          val o = JSONObject()
          for (i in 0 until c.columnCount) {
            val k = c.getColumnName(i)
            when (c.getType(i)) {
              android.database.Cursor.FIELD_TYPE_INTEGER -> o.put(k, c.getLong(i))
              android.database.Cursor.FIELD_TYPE_FLOAT -> o.put(k, c.getDouble(i))
              android.database.Cursor.FIELD_TYPE_STRING -> o.put(k, c.getString(i))
            }
          }
          put(o)
        }
      } }
    }
    val sp = ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE)
    val sObj = JSONObject(); sp.all.forEach { (k, v) -> if (v != null) sObj.put(k, v) }
    val bArr = dump("books"); val fArr = dump("folders"); val bmArr = dump("bookmarks"); val anArr = dump("annotations"); val cbArr = dump("collection_bgs")
    return JSONObject().put("app", "O-Leather").put("version", 2).put("exportedAt", System.currentTimeMillis()).put("settings", sObj).put("books", bArr).put("folders", fArr).put("bookmarks", bmArr).put("annotations", anArr).put("collection_bgs", cbArr).toString(2)
  }
  fun exportToUri(ctx: Context, db: AppDatabase, uri: Uri): String = runCatching {
    val json = buildJson(ctx, db); val root = JSONObject(json)
    ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: error("Cannot write file")
    "Backed up ${root.getJSONArray("books").length()} books, ${root.getJSONArray("bookmarks").length()} bookmarks, notes & settings"
  }.getOrElse { "Backup failed: ${it.message}" }
  fun autoBackupSession(ctx: Context, db: AppDatabase) {
    runCatching {
      val bytes = buildJson(ctx, db).toByteArray()
      val col = MediaStore.Files.getContentUri("external")
      val sel = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
      val existing = ctx.contentResolver.query(col, arrayOf(MediaStore.MediaColumns._ID), sel, arrayOf("oleather_autobackup.json", "%UBooks%"), null)?.use { c -> if (c.moveToFirst()) android.content.ContentUris.withAppendedId(col, c.getLong(0)) else null }
      val target = existing ?: ctx.contentResolver.insert(col, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "oleather_autobackup.json"); put(MediaStore.MediaColumns.MIME_TYPE, "application/json"); put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/UBooks") })
      target?.let { u -> ctx.contentResolver.openOutputStream(u, "wt")?.use { it.write(bytes) } }
    }
  }
  suspend fun importFromUri(ctx: Context, db: AppDatabase, uri: Uri): String = runCatching {
    val txt = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: error("Cannot read file")
    val root = JSONObject(txt)
    root.optJSONObject("settings")?.let { sObj ->
      val ed = ctx.getSharedPreferences("oleather_prefs", Context.MODE_PRIVATE).edit()
      val it = sObj.keys(); while (it.hasNext()) { val k = it.next(); when (val v = sObj.get(k)) { is Boolean -> ed.putBoolean(k, v); is Number -> if (k in setOf("fsize","space","ttsrate","ttspitch","lib_scale")) ed.putFloat(k, v.toFloat()) else if (v is Long) ed.putLong(k, v) else ed.putInt(k, v.toInt()); is String -> ed.putString(k, v) } }
      ed.apply()
    }
    val bArr = root.optJSONArray("books") ?: JSONArray()
    val books = (0 until bArr.length()).map { i -> val o = bArr.getJSONObject(i); BookEntity(o.getString("uri"), o.getString("title"), o.getString("format"), o.optString("folderName", "Imports"), o.optInt("currentPage", 1), o.optInt("totalPages", 1), o.optLong("lastOpened", 0L), o.optString("collectionName", "")) }
    if (books.isNotEmpty()) db.bookDao().insertAll(books)
    val fArr = root.optJSONArray("folders") ?: JSONArray()
    for (i in 0 until fArr.length()) { val o = fArr.getJSONObject(i); db.bookDao().upsertFolder(WatchedFolderEntity(o.getString("treeUri"), o.getString("displayName"))) }
    val sq = db.openHelper.readableDatabase; val exBm = HashSet<String>(); runCatching { sq.query("SELECT bookUri,page,label FROM bookmarks").use { c -> while (c.moveToNext()) exBm.add(c.getString(0)+"|"+c.getInt(1)+"|"+c.getString(2)) } }; val exAn = HashSet<String>(); runCatching { sq.query("SELECT bookUri,page,selectedText,note FROM annotations").use { c -> while (c.moveToNext()) exAn.add(c.getString(0)+"|"+c.getInt(1)+"|"+c.getString(2)+"|"+c.getString(3)) } }; val bmArr = root.optJSONArray("bookmarks") ?: JSONArray()
    for (i in 0 until bmArr.length()) { val o = bmArr.getJSONObject(i); if (exBm.add(o.getString("bookUri")+"|"+o.getInt("page")+"|"+o.getString("label"))) db.bookmarkDao().insert(BookmarkEntity(bookUri = o.getString("bookUri"), page = o.getInt("page"), label = o.getString("label"), createdAt = o.optLong("createdAt", System.currentTimeMillis()))) }
    val anArr = root.optJSONArray("annotations") ?: JSONArray()
    for (i in 0 until anArr.length()) { val o = anArr.getJSONObject(i); if (exAn.add(o.getString("bookUri")+"|"+o.getInt("page")+"|"+o.getString("selectedText")+"|"+o.optString("note"))) db.annotationDao().insert(AnnotationEntity(bookUri = o.getString("bookUri"), page = o.getInt("page"), selectedText = o.getString("selectedText"), note = o.optString("note"), colorArgb = o.optLong("colorArgb", 0xFFFFEB3BL), createdAt = o.optLong("createdAt", System.currentTimeMillis()))) }
    val cbArr = root.optJSONArray("collection_bgs") ?: JSONArray()
    for (i in 0 until cbArr.length()) { val o = cbArr.getJSONObject(i); db.bookDao().upsertColBg(CollectionBgEntity(o.getString("name"), o.optString("bgUri", ""))) }
    "Restored ${books.size} books, ${bmArr.length()} bookmarks, notes & settings"
  }.getOrElse { "Restore failed: ${it.message}" }
  fun openGoogleDrive(ctx: Context) {
    runCatching { val send = Intent(Intent.ACTION_SEND).apply { type = "application/json"; putExtra(Intent.EXTRA_SUBJECT, "O-Leather Backup"); putExtra(Intent.EXTRA_TEXT, buildJson(ctx, AppDatabase.get(ctx))) }; ctx.startActivity(Intent.createChooser(send, "Share Backup").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
  }
}