package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ExtractionDao {

    @Query("SELECT * FROM extraction_batches ORDER BY extractedAtMillis DESC")
    fun observeAllBatches(): Flow<List<ExtractionBatchEntity>>

    @Query("SELECT * FROM extraction_batches WHERE batchId = :batchId LIMIT 1")
    suspend fun getBatchById(batchId: String): ExtractionBatchEntity?

    @Query("SELECT * FROM extracted_records WHERE batchId = :batchId ORDER BY rowId ASC")
    suspend fun getRecordsForBatch(batchId: String): List<ExtractedRecordEntity>

    @Query("SELECT * FROM extracted_records WHERE itemId = :itemId LIMIT 1")
    suspend fun findFirstRecordByItemId(itemId: String): ExtractedRecordEntity?

    @Query("SELECT * FROM extracted_records WHERE parentCommentId = :parentId ORDER BY createdAtUtc ASC")
    suspend fun findRepliesForComment(parentId: String): List<ExtractedRecordEntity>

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
}
