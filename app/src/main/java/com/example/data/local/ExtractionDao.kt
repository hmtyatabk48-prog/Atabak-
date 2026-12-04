package com.example.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class RecordWithBatchRow(
    @Embedded val record: ExtractedRecordEntity,
    val postUrl: String,
    val shortcode: String,
    val extractedAtMillis: Long,
)

@Dao
interface ExtractionDao {

    @Query("SELECT * FROM extraction_batches ORDER BY extractedAtMillis DESC")
    fun observeAllBatches(): Flow<List<ExtractionBatchEntity>>

    @Query("SELECT * FROM extraction_batches WHERE batchId = :batchId LIMIT 1")
    suspend fun getBatchById(batchId: String): ExtractionBatchEntity?

    @Query("SELECT * FROM extraction_batches WHERE shortcode = :shortcode ORDER BY extractedAtMillis DESC")
    suspend fun getBatchesByShortcode(shortcode: String): List<ExtractionBatchEntity>

    @Query("SELECT * FROM extracted_records WHERE batchId = :batchId ORDER BY rowId ASC")
    suspend fun getRecordsForBatch(batchId: String): List<ExtractedRecordEntity>

    @Query("SELECT * FROM extracted_records WHERE itemId = :itemId LIMIT 1")
    suspend fun findFirstRecordByItemId(itemId: String): ExtractedRecordEntity?

    @Query(
        """
        SELECT r.*, b.postUrl, b.shortcode, b.extractedAtMillis
        FROM extracted_records r
        INNER JOIN extraction_batches b ON r.batchId = b.batchId
        WHERE r.itemId = :itemId
        ORDER BY b.extractedAtMillis DESC
        """,
    )
    suspend fun findAllRecordsByItemId(itemId: String): List<RecordWithBatchRow>

    @Query(
        """
        SELECT r.*, b.postUrl, b.shortcode, b.extractedAtMillis
        FROM extracted_records r
        INNER JOIN extraction_batches b ON r.batchId = b.batchId
        WHERE ((:userId != '' AND r.userId = :userId) OR (:username != '' AND LOWER(r.username) = LOWER(:username)))
          AND r.itemId != :excludeItemId
          AND (r.kindName = 'COMMENT' OR r.kindName = 'REPLY')
        ORDER BY b.extractedAtMillis DESC
        LIMIT 25
        """,
    )
    suspend fun findUserCommentHistory(
        userId: String,
        username: String,
        excludeItemId: String,
    ): List<RecordWithBatchRow>

    @Query(
        """
        SELECT r.*, b.postUrl, b.shortcode, b.extractedAtMillis
        FROM extracted_records r
        INNER JOIN extraction_batches b ON r.batchId = b.batchId
        WHERE ((:userId != '' AND r.userId = :userId) OR (:username != '' AND LOWER(r.username) = LOWER(:username)))
        ORDER BY b.extractedAtMillis DESC, r.createdAtUtc DESC
        LIMIT 500
        """,
    )
    suspend fun findAllUserActivity(
        userId: String,
        username: String,
    ): List<RecordWithBatchRow>

    @Query("SELECT * FROM extraction_batches ORDER BY extractedAtMillis DESC LIMIT :limit")
    suspend fun getRecentBatchesOnce(limit: Int = 50): List<ExtractionBatchEntity>

    @Query("SELECT * FROM extracted_records WHERE parentCommentId = :parentId ORDER BY createdAtUtc ASC")
    suspend fun findRepliesForComment(parentId: String): List<ExtractedRecordEntity>

    @Query(
        """
        SELECT username FROM extracted_records
        WHERE userId = :userId AND username != ''
        ORDER BY rowId DESC
        LIMIT 1
        """,
    )
    suspend fun findBestUsernameForUserId(userId: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatch(batch: ExtractionBatchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(records: List<ExtractedRecordEntity>)

    @Transaction
    suspend fun saveFullBatch(
        batch: ExtractionBatchEntity,
        records: List<ExtractedRecordEntity>,
    ) {
        insertBatch(batch)
        // Insert in chunks to avoid SQLite bind parameter limits on large extractions
        records.chunked(500).forEach { chunk ->
            insertRecords(chunk)
        }
    }

    @Query("DELETE FROM extraction_batches WHERE batchId = :batchId")
    suspend fun deleteBatch(batchId: String)

    // --- DM Partners ---
    @Query("SELECT * FROM paired_dm_partners ORDER BY createdAtMillis DESC")
    fun observeDmPartners(): Flow<List<PairedDmPartnerEntity>>

    @Query("SELECT * FROM paired_dm_partners ORDER BY createdAtMillis DESC")
    suspend fun getAllDmPartners(): List<PairedDmPartnerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDmPartner(partner: PairedDmPartnerEntity)

    @Query("DELETE FROM paired_dm_partners WHERE userId = :userId")
    suspend fun deleteDmPartner(userId: String)

    // --- FIFO Extraction Queue ---
    @Query("SELECT * FROM extraction_queue ORDER BY createdAtMillis ASC")
    fun observeQueueItems(): Flow<List<ExtractionQueueEntity>>

    @Query("SELECT * FROM extraction_queue WHERE statusName = 'PENDING' ORDER BY createdAtMillis ASC LIMIT 1")
    suspend fun getNextPendingQueueItem(): ExtractionQueueEntity?

    @Query("UPDATE extraction_queue SET statusName = 'PENDING' WHERE statusName = 'RUNNING'")
    suspend fun resetStuckRunningQueueItems()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertQueueItemIgnore(item: ExtractionQueueEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun updateQueueItem(item: ExtractionQueueEntity)

    @Query("DELETE FROM extraction_queue WHERE queueId = :queueId")
    suspend fun deleteQueueItem(queueId: String)

    @Query("DELETE FROM extraction_queue WHERE statusName = 'COMPLETED'")
    suspend fun clearCompletedQueueItems()

    // --- Monitored Hashtags & Posts ---
    @Query("SELECT * FROM monitored_hashtags ORDER BY createdAtMillis DESC")
    fun observeMonitoredHashtags(): Flow<List<MonitoredHashtagEntity>>

    @Query("SELECT * FROM monitored_hashtags WHERE isActive = 1 ORDER BY createdAtMillis DESC")
    suspend fun getActiveMonitoredHashtags(): List<MonitoredHashtagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMonitoredHashtag(tag: MonitoredHashtagEntity)

    @Query("DELETE FROM monitored_hashtags WHERE tagName = :tagName")
    suspend fun deleteMonitoredHashtag(tagName: String)

    @Query("DELETE FROM hashtag_posts WHERE tagName = :tagName")
    suspend fun deletePostsForHashtag(tagName: String)

    @Query("SELECT * FROM hashtag_posts ORDER BY discoveredAtMillis DESC, takenAtUtc DESC LIMIT 300")
    fun observeAllHashtagPosts(): Flow<List<HashtagPostEntity>>

    @Query("SELECT * FROM hashtag_posts WHERE tagName = :tagName ORDER BY takenAtUtc DESC, discoveredAtMillis DESC LIMIT 200")
    suspend fun getPostsForHashtag(tagName: String): List<HashtagPostEntity>

    @Query("SELECT id FROM hashtag_posts WHERE tagName = :tagName")
    suspend fun getExistingPostIdsForHashtag(tagName: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHashtagPostsIgnore(posts: List<HashtagPostEntity>)

    @Query("UPDATE hashtag_posts SET sentToTelegram = 1 WHERE id = :id")
    suspend fun markHashtagPostSentToTelegram(id: String)

    @Query("UPDATE hashtag_posts SET isNew = 0 WHERE tagName = :tagName")
    suspend fun markHashtagPostsSeen(tagName: String)
}
