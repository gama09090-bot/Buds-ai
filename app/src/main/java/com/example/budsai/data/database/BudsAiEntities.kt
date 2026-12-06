package com.example.budsai.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "command_history")
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawTranscript: String,
    val commandCategory: String,
    val assistantResponse: String,
    val languageTag: String,
    val confidence: Float,
    val succeeded: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "pdf_documents")
data class PdfDocumentEntity(
    @PrimaryKey val uriString: String,
    val fileName: String,
    val normalizedName: String,
    val folderName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val pageCount: Int = 0,
    val lastReadPage: Int = 0,
    val isScannedOnly: Boolean = false,
    val lastOpenedAt: Long = 0L
)

@Entity(tableName = "custom_aliases")
data class CustomAliasEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val spokenAlias: String,
    val normalizedAlias: String,
    val targetCommand: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notification_records")
data class NotificationRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notificationKey: String,
    val packageName: String,
    val appName: String,
    val sender: String,
    val messageText: String,
    val canDirectReply: Boolean,
    val isGroupConversation: Boolean,
    val receivedAt: Long = System.currentTimeMillis(),
    val isReadAloud: Boolean = false
)

@Entity(tableName = "favorite_apps")
data class FavoriteAppEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val isFavorite: Boolean = false,
    val launchCount: Int = 0,
    val lastLaunchedAt: Long = System.currentTimeMillis()
)
