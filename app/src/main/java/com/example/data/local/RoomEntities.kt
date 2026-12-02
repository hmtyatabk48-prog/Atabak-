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
    val postMetadataJson: String = "",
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

@Entity(tableName = "paired_dm_partners")
data class PairedDmPartnerEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val fullName: String,
    val profilePicUrl: String,
    val pairingCode: String,
    val isVerified: Boolean,
    val dmSent: Boolean,
    val threadId: String,
    val lastSeenItemId: String,
    val createdAtMillis: Long,
    val lastMessageText: String = "",
    val lastMessageAtMillis: Long = 0L,
    val verifiedAtMillis: Long = 0L,
    val baselinePostKeys: String = "",
    val welcomeDmSent: Boolean = false,
    val dmDeliveryError: String = "",
)

@Entity(
    tableName = "extraction_queue",
    indices = [
        Index(value = ["dmItemId", "shortcode"], unique = true),
    ],
)
data class ExtractionQueueEntity(
    @PrimaryKey val queueId: String,
    val postUrl: String,
    val postType: String,
    val shortcode: String,
    val sourceUsername: String,
    val dmItemId: String,
    val extractionTypeName: String,
    val statusName: String,
    val resultBatchId: String?,
    val errorMessage: String?,
    val createdAtMillis: Long,
    val completedAtMillis: Long?,
    val sourceThreadId: String = "",
    val dmReplySent: Boolean = false,
)

@Entity(tableName = "monitored_hashtags")
data class MonitoredHashtagEntity(
    @PrimaryKey val tagName: String,
    val isActive: Boolean,
    val lastCheckedMillis: Long,
    val totalPostsFound: Int,
    val createdAtMillis: Long,
    val hashtagMediaCount: Long = 0L,
)

@Entity(
    tableName = "hashtag_posts",
    indices = [
        Index(value = ["tagName"]),
    ],
)
data class HashtagPostEntity(
    @PrimaryKey val id: String,
    val tagName: String,
    val mediaId: String,
    val shortcode: String,
    val postUrl: String,
    val ownerUsername: String,
    val ownerFullName: String,
    val caption: String,
    val thumbnailUrl: String,
    val takenAtUtc: Long,
    val likeCount: Int,
    val commentCount: Int,
    val discoveredAtMillis: Long,
    val isNew: Boolean,
    val sentToTelegram: Boolean,
)
