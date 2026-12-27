package com.oleather.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "annotations", indices = [Index("bookUri")])
data class AnnotationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookUri: String,
    val page: Int,
    val selectedText: String,
    val note: String = "",
    val colorArgb: Long = 0xFFFFEB3B,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE bookUri = :uri ORDER BY page ASC, createdAt DESC")
    fun observeForBook(uri: String): Flow<List<AnnotationEntity>>

    @Insert
    suspend fun insert(item: AnnotationEntity)

    @Update
    suspend fun update(item: AnnotationEntity)

    @Delete
    suspend fun delete(item: AnnotationEntity)
}