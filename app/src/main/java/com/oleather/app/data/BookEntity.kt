package com.oleather.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val format: String,
    val folderName: String,
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val lastOpened: Long = 0L,
    val collectionName: String = ""
)

@Entity(tableName = "folders")
data class WatchedFolderEntity(@PrimaryKey val treeUri: String, val displayName: String)
data class DiscoveredBook(
    val uri: String,
    val name: String,
    val format: String,
    val relativePath: String,
    val alreadyInLibrary: Boolean
)

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastOpened DESC, title ASC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT uri FROM books")
    suspend fun getAllUris(): List<String>

    @Query("SELECT currentPage FROM books WHERE uri = :u LIMIT 1")
    suspend fun getSavedPage(u: String): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<BookEntity>)

    @Query("UPDATE books SET lastOpened = :ts WHERE uri IN (:uris)")
    suspend fun touchAll(uris: List<String>, ts: Long)

    @Query("UPDATE books SET currentPage = :p, totalPages = :t, lastOpened = :ts WHERE uri = :u")
    suspend fun updateProgress(u: String, p: Int, t: Int, ts: Long)

    @Query("DELETE FROM books WHERE uri = :u")
    suspend fun deleteByUri(u: String)

    @Query("DELETE FROM books WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("UPDATE books SET title = :title WHERE uri = :u")
    suspend fun renameBook(u: String, title: String)

    @Query("SELECT * FROM folders ORDER BY displayName ASC")
    fun observeFolders(): Flow<List<WatchedFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(f: WatchedFolderEntity)

    @Delete
    suspend fun deleteFolder(f: WatchedFolderEntity)

    @Query("UPDATE books SET collectionName = :col WHERE uri IN (:uris)")
    suspend fun setCollection(uris: List<String>, col: String)

    @Query("SELECT * FROM collection_bgs")
    fun observeColBgs(): Flow<List<CollectionBgEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertColBg(c: CollectionBgEntity)

    @Query("DELETE FROM collection_bgs WHERE name = :name")
    suspend fun deleteColBg(name: String)

    @Query("UPDATE books SET collectionName = :newName WHERE collectionName = :oldName")
    suspend fun renameBooksCollection(oldName: String, newName: String)

    @Query("UPDATE OR REPLACE collection_bgs SET name = :newName WHERE name = :oldName")
    suspend fun renameColBg(oldName: String, newName: String)
}

@Entity(tableName = "bookmarks", indices = [Index("bookUri")])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookUri: String,
    val page: Int,
    val label: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookUri = :uri ORDER BY page ASC, createdAt DESC")
    fun observeForBook(uri: String): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insert(item: BookmarkEntity)

    @Update
    suspend fun update(item: BookmarkEntity)

    @Delete
    suspend fun delete(item: BookmarkEntity)
}

@Entity(tableName = "collection_bgs")
data class CollectionBgEntity(@PrimaryKey val name: String, val bgUri: String)