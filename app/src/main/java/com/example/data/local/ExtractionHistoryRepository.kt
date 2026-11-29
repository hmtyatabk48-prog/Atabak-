package com.example.data.local

import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.ExtractionType
import com.example.domain.model.SearchCommentResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ExtractionHistoryRepository(private val dao: ExtractionDao) {

    val recentBatches: Flow<List<ExtractionBatch>> = dao.observeAllBatches().map { entities ->
        entities.map { entity ->
            ExtractionBatch(
                batchId = entity.batchId,
                postUrl = entity.postUrl,
                postType = entity.postType,
                shortcode = entity.shortcode,
                mediaId = entity.mediaId,
                extractionType = runCatching {
                    ExtractionType.valueOf(entity.extractionTypeName)
                }.getOrDefault(ExtractionType.COMMENTS_ONLY),
                extractedAtMillis = entity.extractedAtMillis,
                totalComments = entity.totalComments,
                totalReplies = entity.totalReplies,
                totalPostLikes = entity.totalPostLikes,
                totalCommentLikes = entity.totalCommentLikes,
                items = emptyList(),
            )
        }
    }

    suspend fun saveBatch(batch: ExtractionBatch) {
        val batchEntity = ExtractionBatchEntity(
            batchId = batch.batchId,
            postUrl = batch.postUrl,
            postType = batch.postType,
            shortcode = batch.shortcode,
            mediaId = batch.mediaId,
            extractionTypeName = batch.extractionType.name,
            extractedAtMillis = batch.extractedAtMillis,
            totalComments = batch.totalComments,
            totalReplies = batch.totalReplies,
            totalPostLikes = batch.totalPostLikes,
            totalCommentLikes = batch.totalCommentLikes,
        )
        val recordEntities = batch.items.map { item ->
            ExtractedRecordEntity(
                batchId = batch.batchId,
                uniqueKey = item.uniqueKey,
                kindName = item.kind.name,
                itemId = item.itemId,
                parentCommentId = item.parentCommentId,
                targetCommentId = item.targetCommentId,
                userId = item.userId,
                username = item.username,
                fullName = item.fullName,
                profilePicUrl = item.profilePicUrl,
                isVerified = item.isVerified,
                text = item.text,
                createdAtUtc = item.createdAtUtc,
                likeCount = item.likeCount,
                replyCount = item.replyCount,
                referenceUrl = item.referenceUrl,
            )
        }
        dao.saveFullBatch(batchEntity, recordEntities)
    }

    suspend fun loadBatchWithItems(batchId: String): ExtractionBatch? {
        val batchEntity = dao.getBatchById(batchId) ?: return null
        val items = dao.getRecordsForBatch(batchId).map { it.toDomain() }
        return ExtractionBatch(
            batchId = batchEntity.batchId,
            postUrl = batchEntity.postUrl,
            postType = batchEntity.postType,
            shortcode = batchEntity.shortcode,
            mediaId = batchEntity.mediaId,
            extractionType = runCatching {
                ExtractionType.valueOf(batchEntity.extractionTypeName)
            }.getOrDefault(ExtractionType.COMMENTS_ONLY),
            extractedAtMillis = batchEntity.extractedAtMillis,
            totalComments = batchEntity.totalComments,
            totalReplies = batchEntity.totalReplies,
            totalPostLikes = batchEntity.totalPostLikes,
            totalCommentLikes = batchEntity.totalCommentLikes,
            items = items,
        )
    }

    suspend fun findLocalComment(commentId: String): SearchCommentResult? {
        val targetEntity = dao.findFirstRecordByItemId(commentId) ?: return null
        val target = targetEntity.toDomain()
        val parent = target.parentCommentId?.let { parentId ->
            dao.findFirstRecordByItemId(parentId)?.toDomain()
        }
        val replies = dao.findRepliesForComment(target.itemId).map { it.toDomain() }
        return SearchCommentResult(
            targetComment = target,
            parentComment = parent,
            replies = replies,
            sourceLabel = "یافت‌شده در حافظه استخراج‌های قبلی",
        )
    }

    suspend fun deleteBatch(batchId: String) {
        dao.deleteBatch(batchId)
    }

    private fun ExtractedRecordEntity.toDomain(): ExtractedRecord {
        return ExtractedRecord(
            uniqueKey = uniqueKey,
            kind = runCatching { ExtractedItemKind.valueOf(kindName) }
                .getOrDefault(ExtractedItemKind.COMMENT),
            itemId = itemId,
            parentCommentId = parentCommentId,
            targetCommentId = targetCommentId,
            userId = userId,
            username = username,
            fullName = fullName,
            profilePicUrl = profilePicUrl,
            isVerified = isVerified,
            text = text,
            createdAtUtc = createdAtUtc,
            likeCount = likeCount,
            replyCount = replyCount,
            referenceUrl = referenceUrl,
        )
    }
}
