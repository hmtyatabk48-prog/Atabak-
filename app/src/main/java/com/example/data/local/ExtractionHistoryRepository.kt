package com.example.data.local

import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.ExtractionType
import com.example.domain.model.HistoricalCommentMatch
import com.example.domain.model.PostMetadata
import com.example.domain.model.SearchCommentResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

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
                postMetadata = deserializePostMetadata(entity.postMetadataJson),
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
            postMetadataJson = serializePostMetadata(batch.postMetadata),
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
            postMetadata = deserializePostMetadata(batchEntity.postMetadataJson),
        )
    }

    suspend fun findLocalComment(commentId: String): SearchCommentResult? {
        val allRows = dao.findAllRecordsByItemId(commentId)
        val firstRow = allRows.firstOrNull() ?: return null
        val target = firstRow.record.toDomain()
        val parent = target.parentCommentId?.let { parentId ->
            dao.findFirstRecordByItemId(parentId)?.toDomain()
        }
        val replies = dao.findRepliesForComment(target.itemId).map { it.toDomain() }
        val batch = dao.getBatchById(firstRow.record.batchId)
        val postMeta = batch?.let { deserializePostMetadata(it.postMetadataJson) }
        val userHistory = findUserHistoryMatches(
            userId = target.userId,
            username = target.username,
            excludeItemId = target.itemId,
        )
        return SearchCommentResult(
            targetComment = target,
            parentComment = parent,
            replies = replies,
            sourceLabel = "یافت‌شده در حافظه استخراج‌های قبلی",
            postMetadata = postMeta,
            databaseMatches = allRows.map { row ->
                HistoricalCommentMatch(
                    batchId = row.record.batchId,
                    postUrl = row.postUrl,
                    shortcode = row.shortcode,
                    extractedAtMillis = row.extractedAtMillis,
                    record = row.record.toDomain(),
                )
            },
            userHistoryMatches = userHistory,
        )
    }

    suspend fun findAllDatabaseMatchesForComment(commentId: String): List<HistoricalCommentMatch> {
        return dao.findAllRecordsByItemId(commentId).map { row ->
            HistoricalCommentMatch(
                batchId = row.record.batchId,
                postUrl = row.postUrl,
                shortcode = row.shortcode,
                extractedAtMillis = row.extractedAtMillis,
                record = row.record.toDomain(),
            )
        }
    }

    suspend fun findUserHistoryMatches(
        userId: String,
        username: String,
        excludeItemId: String,
    ): List<HistoricalCommentMatch> {
        if (userId.isBlank() && username.isBlank()) return emptyList()
        return dao.findUserCommentHistory(
            userId = userId,
            username = username,
            excludeItemId = excludeItemId,
        ).map { row ->
            HistoricalCommentMatch(
                batchId = row.record.batchId,
                postUrl = row.postUrl,
                shortcode = row.shortcode,
                extractedAtMillis = row.extractedAtMillis,
                record = row.record.toDomain(),
            )
        }
    }

    suspend fun findSavedPostMetadataByShortcode(shortcode: String): PostMetadata? {
        return dao.getBatchesByShortcode(shortcode)
            .firstNotNullOfOrNull { deserializePostMetadata(it.postMetadataJson) }
    }

    suspend fun findSavedRecordsByShortcode(shortcode: String): List<ExtractedRecord> {
        val batches = dao.getBatchesByShortcode(shortcode)
        if (batches.isEmpty()) return emptyList()
        val deduped = LinkedHashMap<String, ExtractedRecord>()
        batches.forEach { batch ->
            dao.getRecordsForBatch(batch.batchId).forEach { entity ->
                val domain = entity.toDomain()
                deduped.putIfAbsent(domain.uniqueKey, domain)
            }
        }
        return deduped.values.toList()
    }

    suspend fun findAllUserActivity(
        userId: String,
        username: String,
    ): List<HistoricalCommentMatch> {
        if (userId.isBlank() && username.isBlank()) return emptyList()
        return dao.findAllUserActivity(userId = userId, username = username).map { row ->
            HistoricalCommentMatch(
                batchId = row.record.batchId,
                postUrl = row.postUrl,
                shortcode = row.shortcode,
                extractedAtMillis = row.extractedAtMillis,
                record = row.record.toDomain(),
            )
        }
    }

    suspend fun findBestUsernameForUserId(userId: String): String? {
        val clean = userId.trim()
        if (clean.isBlank()) return null
        return dao.findBestUsernameForUserId(clean)?.takeIf { it.isNotBlank() }
    }

    suspend fun getRecentSavedBatches(limit: Int = 40): List<ExtractionBatch> {
        return dao.getRecentBatchesOnce(limit).map { entity ->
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
                postMetadata = deserializePostMetadata(entity.postMetadataJson),
            )
        }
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

    companion object {
        fun serializePostMetadata(meta: PostMetadata?): String {
            if (meta == null) return ""
            return JSONObject().apply {
                put("mediaId", meta.mediaId)
                put("shortcode", meta.shortcode)
                put("postType", meta.postType)
                put("postUrl", meta.postUrl)
                put("ownerUserId", meta.ownerUserId)
                put("ownerUsername", meta.ownerUsername)
                put("ownerFullName", meta.ownerFullName)
                put("ownerAvatarUrl", meta.ownerAvatarUrl)
                put("ownerIsVerified", meta.ownerIsVerified)
                put("caption", meta.caption)
                put("thumbnailUrl", meta.thumbnailUrl)
                put("takenAtUtc", meta.takenAtUtc)
                put("likeCount", meta.likeCount)
                put("commentCount", meta.commentCount)
                put("viewOrPlayCount", meta.viewOrPlayCount)
                put("isVideo", meta.isVideo)
                put("videoUrl", meta.videoUrl)
            }.toString()
        }

        fun deserializePostMetadata(jsonStr: String): PostMetadata? {
            if (jsonStr.isBlank()) return null
            return runCatching {
                val o = JSONObject(jsonStr)
                PostMetadata(
                    mediaId = o.optString("mediaId"),
                    shortcode = o.optString("shortcode"),
                    postType = o.optString("postType", "p"),
                    postUrl = o.optString("postUrl"),
                    ownerUserId = o.optString("ownerUserId"),
                    ownerUsername = o.optString("ownerUsername"),
                    ownerFullName = o.optString("ownerFullName"),
                    ownerAvatarUrl = o.optString("ownerAvatarUrl"),
                    ownerIsVerified = o.optBoolean("ownerIsVerified", false),
                    caption = o.optString("caption"),
                    thumbnailUrl = o.optString("thumbnailUrl"),
                    takenAtUtc = o.optLong("takenAtUtc", 0L),
                    likeCount = o.optInt("likeCount", 0),
                    commentCount = o.optInt("commentCount", 0),
                    viewOrPlayCount = o.optInt("viewOrPlayCount", 0),
                    isVideo = o.optBoolean("isVideo", false),
                    videoUrl = o.optString("videoUrl"),
                )
            }.getOrNull()
        }
    }
}
