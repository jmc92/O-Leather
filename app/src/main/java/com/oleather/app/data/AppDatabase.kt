package com.oleather.app.data
import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
@Database(entities = [BookEntity::class, WatchedFolderEntity::class, BookmarkEntity::class, AnnotationEntity::class, CollectionBgEntity::class], version = 5, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
  abstract fun bookDao(): BookDao
  abstract fun bookmarkDao(): BookmarkDao
  abstract fun annotationDao(): AnnotationDao
  companion object {
    private val M2_3 = object : Migration(2, 3) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS bookmarks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bookUri TEXT NOT NULL, page INTEGER NOT NULL, label TEXT NOT NULL, createdAt INTEGER NOT NULL)") } }
    private val M3_4 = object : Migration(3, 4) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS annotations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bookUri TEXT NOT NULL, page INTEGER NOT NULL, selectedText TEXT NOT NULL, note TEXT NOT NULL, colorArgb INTEGER NOT NULL, createdAt INTEGER NOT NULL)") } }
    private val M4_5 = object : Migration(4, 5) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE books ADD COLUMN collectionName TEXT NOT NULL DEFAULT ''"); db.execSQL("CREATE TABLE IF NOT EXISTS collection_bgs (name TEXT PRIMARY KEY NOT NULL, bgUri TEXT NOT NULL)") } }
    @Volatile private var inst: AppDatabase? = null
    fun get(ctx: Context): AppDatabase = inst ?: synchronized(this) { inst ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, "oleather.db").addMigrations(M2_3, M3_4, M4_5).fallbackToDestructiveMigrationOnDowngrade().build().also { inst = it } }
  }
}