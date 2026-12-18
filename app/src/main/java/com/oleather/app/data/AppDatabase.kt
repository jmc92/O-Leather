package com.oleather.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
        entities = [
            BookEntity::class,
            WatchedFolderEntity::class,
            BookmarkEntity::class,
            AnnotationEntity::class,
            CollectionBgEntity::class
        ],
        version = 7,
        exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun annotationDao(): AnnotationDao

    companion object {
        private val M1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS books (uri TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, format TEXT NOT NULL, folderName TEXT NOT NULL, currentPage INTEGER NOT NULL, totalPages INTEGER NOT NULL, lastOpened INTEGER NOT NULL, collectionName TEXT NOT NULL DEFAULT '')")
                db.execSQL("CREATE TABLE IF NOT EXISTS folders (treeUri TEXT PRIMARY KEY NOT NULL, displayName TEXT NOT NULL)")
            }
        }
        private val M2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS bookmarks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bookUri TEXT NOT NULL, page INTEGER NOT NULL, label TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            }
        }
        private val M3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS annotations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bookUri TEXT NOT NULL, page INTEGER NOT NULL, selectedText TEXT NOT NULL, note TEXT NOT NULL, colorArgb INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
            }
        }
        private val M4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                var hasCol = false
                db.query("PRAGMA table_info(books)").use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(1) == "collectionName") hasCol = true
                    }
                }
                if (!hasCol) {
                    db.execSQL("ALTER TABLE books ADD COLUMN collectionName TEXT NOT NULL DEFAULT ''")
                }
                db.execSQL("CREATE TABLE IF NOT EXISTS collection_bgs (name TEXT PRIMARY KEY NOT NULL, bgUri TEXT NOT NULL)")
            }
        }
        private val M5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_bookmarks_bookUri ON bookmarks(bookUri)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_annotations_bookUri ON annotations(bookUri)")
            }
        }
        private val M6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        @Volatile
        private var inst: AppDatabase? = null

        fun get(ctx: Context): AppDatabase =
                inst ?: synchronized(this) {
                    inst
                            ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, "oleather.db")
                                    .addMigrations(M1_2, M2_3, M3_4, M4_5, M5_6, M6_7)
                                    .fallbackToDestructiveMigrationOnDowngrade()
                                    .build()
                                    .also { inst = it }
                }
    }
}
