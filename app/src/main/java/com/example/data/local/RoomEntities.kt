package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "extraction_batches")
data class ExtractionBatchEntity(
    @PrimaryKey val batchId: String,
    val postUrl: String,
    val postType: String,
    val shortcode: String,
    val mediaId: String,
    val extractionTypeName: String,
    val extractedAtMillis: Long,
    val totalComments: Int,
    val totalReplies: Int,
    val totalPostLikes: Int,
    val totalCommentLikes: Int,
)

@Entity(
    tableName = "extracted_records",
    foreignKeys = [
        ForeignKey(
            entity = ExtractionBatchEntity::class,
            parentColumns = ["batchId"],
            childColumns = ["batchId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["itemId"]),
        Index(value = ["parentCommentId"]),
    ],
)
data class ExtractedRecordEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0L,
    val batchId: String,
    val uniqueKey: String,
    val kindName: String,
    val itemId: String,
    val parentCommentId: String?,
    val targetCommentId: String?,
    val userId: String,
    val username: String,
    val fullName: String,
    val profilePicUrl: String,
    val isVerified: Boolean,
    val text: String,
    val createdAtUtc: Long,
    val likeCount: Int,
    val replyCount: Int,
    val referenceUrl: String,
)
