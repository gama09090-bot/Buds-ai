package com.example.budsai.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CommandHistoryDao {
    @Query("SELECT * FROM command_history ORDER BY timestamp DESC LIMIT 60")
    fun observeRecentCommands(): Flow<List<CommandHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: CommandHistoryEntity)

    @Query("DELETE FROM command_history WHERE id NOT IN (SELECT id FROM command_history ORDER BY timestamp DESC LIMIT 60)")
    suspend fun pruneOld()

    @Query("DELETE FROM command_history")
    suspend fun clearAll()
}

@Dao
interface PdfDocumentDao {
    @Query("SELECT * FROM pdf_documents ORDER BY fileName COLLATE NOCASE ASC")
    fun observeAllByName(): Flow<List<PdfDocumentEntity>>

    @Query("SELECT * FROM pdf_documents ORDER BY lastModified DESC")
    fun observeAllByDate(): Flow<List<PdfDocumentEntity>>

    @Query("SELECT * FROM pdf_documents WHERE lastOpenedAt > 0 ORDER BY lastOpenedAt DESC LIMIT 10")
    fun observeRecent(): Flow<List<PdfDocumentEntity>>

    @Query("SELECT * FROM pdf_documents")
    suspend fun getAllSnapshot(): List<PdfDocumentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(docs: List<PdfDocumentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(doc: PdfDocumentEntity)

    @Query("UPDATE pdf_documents SET lastReadPage = :page, pageCount = :pageCount, isScannedOnly = :isScanned, lastOpenedAt = :openedAt WHERE uriString = :uri")
    suspend fun updateReadingProgress(uri: String, page: Int, pageCount: Int, isScanned: Boolean, openedAt: Long)

    @Query("DELETE FROM pdf_documents WHERE uriString = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM pdf_documents")
    suspend fun clearAll()
}

@Dao
interface CustomAliasDao {
    @Query("SELECT * FROM custom_aliases ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CustomAliasEntity>>

    @Query("SELECT * FROM custom_aliases")
    suspend fun getAllSnapshot(): List<CustomAliasEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alias: CustomAliasEntity)

    @Query("DELETE FROM custom_aliases WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM custom_aliases")
    suspend fun clearAll()
}

@Dao
interface NotificationRecordDao {
    @Query("SELECT * FROM notification_records ORDER BY receivedAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<NotificationRecordEntity>>

    @Query("SELECT * FROM notification_records ORDER BY receivedAt DESC LIMIT 50")
    suspend fun getRecentSnapshot(): List<NotificationRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: NotificationRecordEntity)

    @Query("UPDATE notification_records SET isReadAloud = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("DELETE FROM notification_records WHERE id NOT IN (SELECT id FROM notification_records ORDER BY receivedAt DESC LIMIT 50)")
    suspend fun pruneOld()

    @Query("DELETE FROM notification_records")
    suspend fun clearAll()
}

@Dao
interface FavoriteAppDao {
    @Query("SELECT * FROM favorite_apps WHERE isFavorite = 1 ORDER BY appLabel COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<FavoriteAppEntity>>

    @Query("SELECT * FROM favorite_apps ORDER BY lastLaunchedAt DESC LIMIT 12")
    fun observeRecent(): Flow<List<FavoriteAppEntity>>

    @Query("SELECT * FROM favorite_apps WHERE packageName = :pkg LIMIT 1")
    suspend fun findByPackage(pkg: String): FavoriteAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: FavoriteAppEntity)

    @Query("DELETE FROM favorite_apps")
    suspend fun clearAll()
}
