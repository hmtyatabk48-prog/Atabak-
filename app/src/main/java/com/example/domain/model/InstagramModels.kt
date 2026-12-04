package com.example.domain.model

enum class ExtractionType(
    val titleFa: String,
    val subtitleFa: String,
    val includesComments: Boolean,
    val includesPostLikes: Boolean,
    val includesCommentLikes: Boolean,
) {
    COMMENTS_ONLY(
        titleFa = "استخراج کامنت‌ها",
        subtitleFa = "تمامی کامنت‌ها به همراه زیرمجموعه پاسخ‌ها (ریپلای‌ها)",
        includesComments = true,
        includesPostLikes = false,
        includesCommentLikes = false,
    ),
    POST_LIKES_ONLY(
        titleFa = "استخراج لایک‌های پست",
        subtitleFa = "لیست کامل کاربران لایک‌کننده پست یا ریلز",
        includesComments = false,
        includesPostLikes = true,
        includesCommentLikes = false,
    ),
    COMMENT_LIKES_ONLY(
        titleFa = "استخراج لایک‌های کامنت",
        subtitleFa = "شناسایی کاربرانی که کامنت‌های پست را لایک کرده‌اند",
        includesComments = false,
        includesPostLikes = false,
        includesCommentLikes = true,
    ),
    POST_LIKES_AND_COMMENTS(
        titleFa = "استخراج لایک و کامنت پست",
        subtitleFa = "استخراج هم‌زمان لایک‌های پست و تمامی کامنت‌ها و پاسخ‌ها",
        includesComments = true,
        includesPostLikes = true,
        includesCommentLikes = false,
    ),
    ALL(
        titleFa = "استخراج لایک و کامنت و لایک کامنت",
        subtitleFa = "استخراج جامع ۰ تا ۱۰۰: لایک پست، کامنت‌ها، پاسخ‌ها و لایک کامنت‌ها",
        includesComments = true,
        includesPostLikes = true,
        includesCommentLikes = true,
    ),
}

enum class ExtractedItemKind(val labelFa: String) {
    COMMENT("کامنت"),
    REPLY("پاسخ"),
    POST_LIKE("لایک پست"),
    COMMENT_LIKE("لایک کامنت"),
}

data class InstagramAccount(
    val userId: String,
    val username: String,
    val fullName: String,
    val profilePicUrl: String,
    val sessionCookie: String,
    val csrfToken: String,
    val connectedAtMillis: Long,
    val userAgent: String = "",
    val wwwClaim: String = "0",
) {
    fun extractSessionId(): String {
        return sessionCookie.split(";")
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("sessionid=", ignoreCase = true) }
            ?.substringAfter("=")
            ?.trim('"', '\'', ' ')
            .orEmpty()
    }
}

data class ParsedInstagramUrl(
    val postType: String, // "p", "reel", "tv"
    val shortcode: String,
    val mediaId: String,
    val commentId: String? = null,
    val canonicalPostUrl: String,
)

data class PostMetadata(
    val mediaId: String,
    val shortcode: String,
    val postType: String,
    val postUrl: String,
    val ownerUserId: String,
    val ownerUsername: String,
    val ownerFullName: String,
    val ownerAvatarUrl: String,
    val ownerIsVerified: Boolean,
    val caption: String,
    val thumbnailUrl: String,
    val takenAtUtc: Long,
    val likeCount: Int,
    val commentCount: Int,
    val viewOrPlayCount: Int = 0,
    val isVideo: Boolean = false,
    val videoUrl: String = "",
)

data class BioLinkItem(
    val title: String,
    val url: String,
)

data class InstagramProfileInfo(
    val userId: String,
    val username: String,
    val fullName: String,
    val biography: String,
    val externalUrl: String,
    val bioLinks: List<BioLinkItem>,
    val publicPhone: String,
    val publicEmail: String,
    val categoryName: String,
    val followerCount: Int,
    val followingCount: Int,
    val postCount: Int,
    val isPrivate: Boolean,
    val isVerified: Boolean,
    val isBusiness: Boolean,
    val profilePicUrlHd: String,
    val dateJoinedLabel: String,
    val formerUsernamesCountLabel: String = "توسط اینستاگرام نمایش داده نشده",
    val accountCountryLabel: String = "",
)

data class ExtractedRecord(
    val uniqueKey: String,
    val kind: ExtractedItemKind,
    val itemId: String,
    val parentCommentId: String? = null,
    val targetCommentId: String? = null,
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

data class ExtractionProgress(
    val phaseTitle: String,
    val detailText: String,
    val fetchedComments: Int = 0,
    val fetchedReplies: Int = 0,
    val fetchedPostLikes: Int = 0,
    val fetchedCommentLikes: Int = 0,
    val pagesCompleted: Int = 0,
    val fraction: Float? = null,
)

data class ExtractionBatch(
    val batchId: String,
    val postUrl: String,
    val postType: String,
    val shortcode: String,
    val mediaId: String,
    val extractionType: ExtractionType,
    val extractedAtMillis: Long,
    val totalComments: Int,
    val totalReplies: Int,
    val totalPostLikes: Int,
    val totalCommentLikes: Int,
    val items: List<ExtractedRecord>,
    val postMetadata: PostMetadata? = null,
)

data class HistoricalCommentMatch(
    val batchId: String,
    val postUrl: String,
    val shortcode: String,
    val extractedAtMillis: Long,
    val record: ExtractedRecord,
)

data class SearchCommentResult(
    val targetComment: ExtractedRecord,
    val parentComment: ExtractedRecord? = null,
    val replies: List<ExtractedRecord> = emptyList(),
    val sourceLabel: String,
    val postMetadata: PostMetadata? = null,
    val databaseMatches: List<HistoricalCommentMatch> = emptyList(),
    val userHistoryMatches: List<HistoricalCommentMatch> = emptyList(),
)

enum class QueueItemStatus(val labelFa: String) {
    PENDING("در صف انتظار"),
    RUNNING("در حال استخراج"),
    COMPLETED("تکمیل‌شده"),
    FAILED("خطا (قابل تلاش مجدد)"),
}

data class PairedDmPartner(
    val userId: String,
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

data class ExtractionQueueItem(
    val queueId: String,
    val postUrl: String,
    val postType: String,
    val shortcode: String,
    val sourceUsername: String,
    val dmItemId: String,
    val extractionType: ExtractionType,
    val status: QueueItemStatus,
    val resultBatchId: String?,
    val errorMessage: String?,
    val createdAtMillis: Long,
    val completedAtMillis: Long?,
    val sourceThreadId: String = "",
    val dmReplySent: Boolean = false,
)

enum class RefreshIntervalUnit(val labelFa: String, val multiplierSeconds: Long) {
    SECONDS("ثانیه", 1L),
    MINUTES("دقیقه", 60L),
    HOURS("ساعت", 3600L),
}

data class RssRefreshConfig(
    val amount: Int = 2,
    val unit: RefreshIntervalUnit = RefreshIntervalUnit.HOURS,
) {
    val safeAmount: Int
        get() = if (unit == RefreshIntervalUnit.SECONDS) amount.coerceIn(10, 3600) else amount.coerceIn(1, 720)

    fun intervalMillis(): Long = safeAmount.toLong() * unit.multiplierSeconds * 1000L

    fun formatFa(): String = "هر $safeAmount ${unit.labelFa}"
}

data class MonitoredHashtag(
    val tagName: String,
    val isActive: Boolean,
    val lastCheckedMillis: Long,
    val totalPostsFound: Int,
    val createdAtMillis: Long,
    val hashtagMediaCount: Long = 0L,
)

data class HashtagPost(
    val id: String,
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

data class TelegramConfig(
    val botToken: String = "",
    val adminChatId: String = "",
    val isEnabled: Boolean = false,
) {
    val isConfigured: Boolean
        get() = botToken.isNotBlank() && adminChatId.isNotBlank()
}

enum class ActivityGatherKind(val labelFa: String) {
    LIKED_POST("پست لایک‌شده"),
    COMMENT_MADE("کامنت ثبت‌شده"),
    COMMENT_LIKE_MADE("لایک کامنت"),
}

data class ActivityGatherItem(
    val uniqueKey: String,
    val kind: ActivityGatherKind,
    val postUrl: String,
    val postShortcode: String,
    val postOwnerUsername: String,
    val postThumbnailUrl: String,
    val postCaptionSnippet: String,
    val commentText: String,
    val commentId: String,
    val referenceUrl: String,
    val timestampUtc: Long,
    val sourceLabel: String,
)

data class ActivityGatherReport(
    val targetProfile: InstagramProfileInfo,
    val isOwnAccount: Boolean,
    val scannedPostsCount: Int,
    val items: List<ActivityGatherItem>,
)

enum class BulkPostScanStatus(val labelFa: String) {
    PENDING("در انتظار"),
    SCANNING("در حال بررسی"),
    MATCHED("یافت شد"),
    NOT_FOUND("یافت نشد"),
    ERROR("خطا"),
}

data class BulkPostCommentMatch(
    val uniqueKey: String,
    val isReply: Boolean,
    val isPostLike: Boolean = false,
    val commentId: String,
    val parentCommentId: String? = null,
    val username: String,
    val userId: String,
    val text: String,
    val createdAtUtc: Long,
    val likeCount: Int,
    val referenceUrl: String,
)

data class BulkPostScanItemResult(
    val postUrl: String,
    val shortcode: String,
    val postType: String,
    val status: BulkPostScanStatus = BulkPostScanStatus.PENDING,
    val postOwnerUsername: String = "",
    val scannedCommentCount: Int = 0,
    val matches: List<BulkPostCommentMatch> = emptyList(),
    val errorMessage: String = "",
)
