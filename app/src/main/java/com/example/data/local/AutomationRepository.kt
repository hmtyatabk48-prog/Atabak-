package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ExtractionQueueItem
import com.example.domain.model.ExtractionType
import com.example.domain.model.HashtagPost
import com.example.domain.model.MonitoredHashtag
import com.example.domain.model.PairedDmPartner
import com.example.domain.model.QueueItemStatus
import com.example.domain.model.RefreshIntervalUnit
import com.example.domain.model.RssRefreshConfig
import com.example.domain.model.TelegramConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.botPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "instacomment_bot_prefs",
)

class AutomationRepository(
    private val context: Context,
    private val dao: ExtractionDao,
) {
    private object Keys {
        val ENC_TELEGRAM_TOKEN = stringPreferencesKey("tg_enc_bot_token")
        val TELEGRAM_ADMIN_CHAT_ID = stringPreferencesKey("tg_admin_chat_id")
        val TELEGRAM_ENABLED = booleanPreferencesKey("tg_enabled")
        val QUEUE_EXTRACTION_TYPE = stringPreferencesKey("dm_queue_extraction_type")
        val LATEST_DM_MESSAGE = stringPreferencesKey("dm_latest_inbox_message")
        val RSS_REFRESH_AMOUNT = intPreferencesKey("rss_refresh_amount")
        val RSS_REFRESH_UNIT = stringPreferencesKey("rss_refresh_unit")
    }

    val telegramConfigFlow: Flow<TelegramConfig> = context.botPrefsDataStore.data.map { prefs ->
        val token = SessionCrypto.decrypt(prefs[Keys.ENC_TELEGRAM_TOKEN].orEmpty())
        val chatId = prefs[Keys.TELEGRAM_ADMIN_CHAT_ID].orEmpty()
        val enabled = prefs[Keys.TELEGRAM_ENABLED] ?: false
        TelegramConfig(
            botToken = token,
            adminChatId = chatId,
            isEnabled = enabled,
        )
    }

    val rssRefreshConfigFlow: Flow<RssRefreshConfig> = context.botPrefsDataStore.data.map { prefs ->
        val unit = runCatching {
            RefreshIntervalUnit.valueOf(prefs[Keys.RSS_REFRESH_UNIT].orEmpty())
        }.getOrDefault(RefreshIntervalUnit.HOURS)
        val rawAmount = prefs[Keys.RSS_REFRESH_AMOUNT] ?: 2
        RssRefreshConfig(amount = rawAmount, unit = unit)
    }

    val queueExtractionTypeFlow: Flow<ExtractionType> = context.botPrefsDataStore.data.map { prefs ->
        val name = prefs[Keys.QUEUE_EXTRACTION_TYPE].orEmpty()
        runCatching { ExtractionType.valueOf(name) }.getOrDefault(ExtractionType.COMMENTS_ONLY)
    }

    val latestDmMessageFlow: Flow<String> = context.botPrefsDataStore.data.map { prefs ->
        prefs[Keys.LATEST_DM_MESSAGE].orEmpty()
    }

    suspend fun getRssRefreshConfig(): RssRefreshConfig = rssRefreshConfigFlow.first()

    suspend fun saveRssRefreshConfig(config: RssRefreshConfig) {
        context.botPrefsDataStore.edit { prefs ->
            prefs[Keys.RSS_REFRESH_AMOUNT] = config.safeAmount
            prefs[Keys.RSS_REFRESH_UNIT] = config.unit.name
        }
    }

    suspend fun getQueueExtractionType(): ExtractionType = queueExtractionTypeFlow.first()

    suspend fun saveQueueExtractionType(type: ExtractionType) {
        context.botPrefsDataStore.edit { prefs ->
            prefs[Keys.QUEUE_EXTRACTION_TYPE] = type.name
        }
    }

    suspend fun saveLatestDmMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        context.botPrefsDataStore.edit { prefs ->
            prefs[Keys.LATEST_DM_MESSAGE] = trimmed.take(220)
        }
    }

    suspend fun getTelegramConfig(): TelegramConfig = telegramConfigFlow.first()

    suspend fun saveTelegramConfig(botToken: String, adminChatId: String, isEnabled: Boolean) {
        val cleanToken = botToken.trim()
        val cleanChatId = adminChatId.trim()
        val encryptedToken = if (cleanToken.isNotEmpty()) SessionCrypto.encrypt(cleanToken) else ""
        context.botPrefsDataStore.edit { prefs ->
            if (encryptedToken.isNotBlank()) {
                prefs[Keys.ENC_TELEGRAM_TOKEN] = encryptedToken
            } else {
                prefs.remove(Keys.ENC_TELEGRAM_TOKEN)
            }
            prefs[Keys.TELEGRAM_ADMIN_CHAT_ID] = cleanChatId
            prefs[Keys.TELEGRAM_ENABLED] = isEnabled
        }
    }

    // --- DM Pairing & FIFO Queue ---
    val dmPartnersFlow: Flow<List<PairedDmPartner>> = dao.observeDmPartners().map { list ->
        list.map { it.toDomain() }
    }

    val queueItemsFlow: Flow<List<ExtractionQueueItem>> = dao.observeQueueItems().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getAllDmPartners(): List<PairedDmPartner> = dao.getAllDmPartners().map { it.toDomain() }

    suspend fun upsertDmPartner(partner: PairedDmPartner) {
        dao.upsertDmPartner(partner.toEntity())
    }

    suspend fun deleteDmPartner(userId: String) {
        dao.deleteDmPartner(userId)
    }

    suspend fun enqueuePostIgnoreDuplicate(item: ExtractionQueueItem): Boolean {
        val rowId = dao.insertQueueItemIgnore(item.toEntity())
        return rowId != -1L
    }

    suspend fun getNextPendingQueueItem(): ExtractionQueueItem? {
        return dao.getNextPendingQueueItem()?.toDomain()
    }

    suspend fun resetStuckRunningQueueItems() {
        dao.resetStuckRunningQueueItems()
    }

    suspend fun updateQueueItem(item: ExtractionQueueItem) {
        dao.updateQueueItem(item.toEntity())
    }

    suspend fun deleteQueueItem(queueId: String) {
        dao.deleteQueueItem(queueId)
    }

    suspend fun clearCompletedQueueItems() {
        dao.clearCompletedQueueItems()
    }

    // --- Hashtag Monitoring ---
    val monitoredHashtagsFlow: Flow<List<MonitoredHashtag>> = dao.observeMonitoredHashtags().map { list ->
        list.map { it.toDomain() }
    }

    val allHashtagPostsFlow: Flow<List<HashtagPost>> = dao.observeAllHashtagPosts().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getActiveMonitoredHashtags(): List<MonitoredHashtag> {
        return dao.getActiveMonitoredHashtags().map { it.toDomain() }
    }

    suspend fun upsertMonitoredHashtag(tag: MonitoredHashtag) {
        dao.upsertMonitoredHashtag(tag.toEntity())
    }

    suspend fun deleteMonitoredHashtag(tagName: String) {
        dao.deletePostsForHashtag(tagName)
        dao.deleteMonitoredHashtag(tagName)
    }

    suspend fun getPostsForHashtag(tagName: String): List<HashtagPost> {
        return dao.getPostsForHashtag(tagName).map { it.toDomain() }
    }

    suspend fun saveDiscoveredHashtagPosts(tagName: String, fetched: List<HashtagPost>): List<HashtagPost> {
        val existingIds = dao.getExistingPostIdsForHashtag(tagName).toHashSet()
        val isFirstSeed = existingIds.isEmpty()
        val newlyDiscovered = fetched.filter { it.id !in existingIds }.map { post ->
            // On initial seed, mark as seen unless desired, or mark isNew=true only for subsequent discoveries
            post.copy(isNew = !isFirstSeed)
        }
        if (newlyDiscovered.isNotEmpty()) {
            dao.insertHashtagPostsIgnore(newlyDiscovered.map { it.toEntity() })
        }
        return newlyDiscovered
    }

    suspend fun markPostSentToTelegram(postId: String) {
        dao.markHashtagPostSentToTelegram(postId)
    }

    suspend fun markTagPostsSeen(tagName: String) {
        dao.markHashtagPostsSeen(tagName)
    }

    private fun PairedDmPartnerEntity.toDomain() = PairedDmPartner(
        userId = userId,
        username = username,
        fullName = fullName,
        profilePicUrl = profilePicUrl,
        pairingCode = pairingCode,
        isVerified = isVerified,
        dmSent = dmSent,
        threadId = threadId,
        lastSeenItemId = lastSeenItemId,
        createdAtMillis = createdAtMillis,
        lastMessageText = lastMessageText,
        lastMessageAtMillis = lastMessageAtMillis,
        verifiedAtMillis = verifiedAtMillis,
        baselinePostKeys = baselinePostKeys,
        welcomeDmSent = welcomeDmSent,
        dmDeliveryError = dmDeliveryError,
    )

    private fun PairedDmPartner.toEntity() = PairedDmPartnerEntity(
        userId = userId,
        username = username,
        fullName = fullName,
        profilePicUrl = profilePicUrl,
        pairingCode = pairingCode,
        isVerified = isVerified,
        dmSent = dmSent,
        threadId = threadId,
        lastSeenItemId = lastSeenItemId,
        createdAtMillis = createdAtMillis,
        lastMessageText = lastMessageText,
        lastMessageAtMillis = lastMessageAtMillis,
        verifiedAtMillis = verifiedAtMillis,
        baselinePostKeys = baselinePostKeys,
        welcomeDmSent = welcomeDmSent,
        dmDeliveryError = dmDeliveryError,
    )

    private fun ExtractionQueueEntity.toDomain() = ExtractionQueueItem(
        queueId = queueId,
        postUrl = postUrl,
        postType = postType,
        shortcode = shortcode,
        sourceUsername = sourceUsername,
        dmItemId = dmItemId,
        extractionType = runCatching { ExtractionType.valueOf(extractionTypeName) }
            .getOrDefault(ExtractionType.COMMENTS_ONLY),
        status = runCatching { QueueItemStatus.valueOf(statusName) }
            .getOrDefault(QueueItemStatus.PENDING),
        resultBatchId = resultBatchId,
        errorMessage = errorMessage,
        createdAtMillis = createdAtMillis,
        completedAtMillis = completedAtMillis,
        sourceThreadId = sourceThreadId,
        dmReplySent = dmReplySent,
    )

    private fun ExtractionQueueItem.toEntity() = ExtractionQueueEntity(
        queueId = queueId,
        postUrl = postUrl,
        postType = postType,
        shortcode = shortcode,
        sourceUsername = sourceUsername,
        dmItemId = dmItemId,
        extractionTypeName = extractionType.name,
        statusName = status.name,
        resultBatchId = resultBatchId,
        errorMessage = errorMessage,
        createdAtMillis = createdAtMillis,
        completedAtMillis = completedAtMillis,
        sourceThreadId = sourceThreadId,
        dmReplySent = dmReplySent,
    )

    private fun MonitoredHashtagEntity.toDomain() = MonitoredHashtag(
        tagName = tagName,
        isActive = isActive,
        lastCheckedMillis = lastCheckedMillis,
        totalPostsFound = totalPostsFound,
        createdAtMillis = createdAtMillis,
        hashtagMediaCount = hashtagMediaCount,
    )

    private fun MonitoredHashtag.toEntity() = MonitoredHashtagEntity(
        tagName = tagName,
        isActive = isActive,
        lastCheckedMillis = lastCheckedMillis,
        totalPostsFound = totalPostsFound,
        createdAtMillis = createdAtMillis,
        hashtagMediaCount = hashtagMediaCount,
    )

    private fun HashtagPostEntity.toDomain() = HashtagPost(
        id = id,
        tagName = tagName,
        mediaId = mediaId,
        shortcode = shortcode,
        postUrl = postUrl,
        ownerUsername = ownerUsername,
        ownerFullName = ownerFullName,
        caption = caption,
        thumbnailUrl = thumbnailUrl,
        takenAtUtc = takenAtUtc,
        likeCount = likeCount,
        commentCount = commentCount,
        discoveredAtMillis = discoveredAtMillis,
        isNew = isNew,
        sentToTelegram = sentToTelegram,
    )

    private fun HashtagPost.toEntity() = HashtagPostEntity(
        id = id,
        tagName = tagName,
        mediaId = mediaId,
        shortcode = shortcode,
        postUrl = postUrl,
        ownerUsername = ownerUsername,
        ownerFullName = ownerFullName,
        caption = caption,
        thumbnailUrl = thumbnailUrl,
        takenAtUtc = takenAtUtc,
        likeCount = likeCount,
        commentCount = commentCount,
        discoveredAtMillis = discoveredAtMillis,
        isNew = isNew,
        sentToTelegram = sentToTelegram,
    )
}
