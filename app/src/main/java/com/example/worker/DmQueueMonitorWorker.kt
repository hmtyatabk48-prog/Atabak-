package com.example.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.local.AutomationRepository
import com.example.data.local.ExtractionHistoryRepository
import com.example.data.local.SessionRepository
import com.example.data.remote.InstagramApiClient
import com.example.data.remote.InstagramExtendedApiClient
import com.example.data.remote.InstagramRateLimitException
import com.example.data.remote.InstagramSessionExpiredException
import com.example.domain.model.ExtractionQueueItem
import com.example.domain.model.QueueItemStatus
import com.example.data.remote.DmSharedPostMessage
import com.example.util.AppLogger
import com.example.util.AppNotifier
import com.example.util.DmAutomationSync
import com.example.util.DmBaselineTracker
import com.example.util.InstagramUrlParser
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random

object DmQueueMonitorScheduler {
    private const val PERIODIC_WORK_NAME = "instacomment_dm_queue_monitor"
    private const val IMMEDIATE_WORK_NAME = "instacomment_dm_queue_monitor_now"

    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<DmQueueMonitorWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    fun triggerImmediateCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<DmQueueMonitorWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}

class DmQueueMonitorWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = AppDatabase.getInstance(applicationContext)
        val dao = db.extractionDao()
        val automationRepo = AutomationRepository(applicationContext, dao)
        val historyRepo = ExtractionHistoryRepository(dao)
        val sessionRepo = SessionRepository(applicationContext)

        val partners = automationRepo.getAllDmPartners()
        if (partners.isEmpty() && automationRepo.getNextPendingQueueItem() == null) {
            DmQueueMonitorScheduler.cancelPeriodic(applicationContext)
            return Result.success()
        }

        val account = sessionRepo.accountFlow.first() ?: return Result.success()
        val coreApi = InstagramApiClient(applicationContext)
        val extendedApi = InstagramExtendedApiClient(coreApi)
        AppLogger.info("DMWorker", "اجرای پایش پس‌زمینه دایرکت و صف استخراج")

        try {
            automationRepo.resetStuckRunningQueueItems()
            DmAutomationSync.scanAndVerifyMutex.withLock {
                val freshPartners = automationRepo.getAllDmPartners()
                if (freshPartners.isNotEmpty()) {
                    val inbox = extendedApi.scanDmInbox(account, freshPartners)
                    if (inbox.latestOverallMessage.isNotBlank()) {
                        automationRepo.saveLatestDmMessage(inbox.latestOverallMessage)
                    }

                    fun belongsToPartner(msg: DmSharedPostMessage, p: com.example.domain.model.PairedDmPartner): Boolean {
                        val pUname = p.username.lowercase()
                        return (p.userId.isNotBlank() && msg.senderUserId == p.userId) ||
                            msg.senderUsername.equals(pUname, ignoreCase = true) ||
                            (p.threadId.isNotBlank() && msg.threadId == p.threadId) ||
                            (msg.threadId.startsWith("web_") && msg.threadId.removePrefix("web_").equals(pUname, ignoreCase = true))
                    }

                    val newlyVerifiedUserIds = mutableSetOf<String>()
                    val updatedPartners = freshPartners.map { partner ->
                        var next = partner
                        val unameLower = partner.username.lowercase()
                        val matchingThreadId = inbox.threadUsersByThreadId.entries
                            .firstOrNull { (_, ids) -> partner.userId.isNotBlank() && partner.userId in ids }
                            ?.key
                            ?: inbox.threadUsernamesByThreadId.entries
                                .firstOrNull { (_, names) -> unameLower in names }
                                ?.key
                            ?: partner.threadId

                        if (matchingThreadId.isNotBlank() &&
                            (!matchingThreadId.startsWith("web_") || next.threadId.isBlank()) &&
                            next.threadId != matchingThreadId
                        ) {
                            next = next.copy(threadId = matchingThreadId)
                        }
                        val latestPair = inbox.threadLatestMessageByThreadId[matchingThreadId]
                        if (latestPair != null && latestPair.first.isNotBlank()) {
                            next = next.copy(
                                lastMessageText = latestPair.first,
                                lastMessageAtMillis = latestPair.second.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            )
                        }
                        if (!next.isVerified && matchingThreadId.isNotBlank()) {
                            val msgs = inbox.threadMessagesByThreadId[matchingThreadId].orEmpty()
                            val codeDigits = partner.pairingCode.substringAfter("IC-", "")
                            val matched = msgs.any { msg ->
                                msg.contains(partner.pairingCode, ignoreCase = true) ||
                                    (codeDigits.length >= 4 && Regex("\\b${Regex.escape(codeDigits)}\\b").containsMatchIn(msg))
                            }
                            if (matched) {
                                val existingThreadPosts = inbox.sharedPosts.filter { belongsToPartner(it, next) }
                                val threadScanned = matchingThreadId in inbox.threadMessagesByThreadId ||
                                    matchingThreadId in inbox.threadUsersByThreadId ||
                                    matchingThreadId in inbox.threadUsernamesByThreadId
                                val webInspected = matchingThreadId in inbox.inspectedWebThreadIds ||
                                    "web_$unameLower" in inbox.inspectedWebThreadIds
                                next = DmBaselineTracker.captureBaseline(
                                    partner = next,
                                    currentThreadPosts = existingThreadPosts,
                                    scanSucceededForThread = threadScanned,
                                    verifiedAtMillis = System.currentTimeMillis(),
                                    webScanAttemptedForThread = webInspected,
                                )
                                newlyVerifiedUserIds.add(next.userId)
                                if (!next.welcomeDmSent) {
                                    val sendRes = extendedApi.sendDirectMessageToUser(
                                        targetUserId = next.userId,
                                        messageText = "✅ صفحه شما (@${next.username}) تأیید شد. از این پس هر پستی که در دایرکت ارسال کنید به صورت خودکار استخراج و به شما اطلاع داده می‌شود.",
                                        account = account,
                                        targetUsername = next.username,
                                        existingThreadHint = next.threadId,
                                        maxAttempts = 3,
                                    )
                                    val finalizedVerifyTs = maxOf(next.verifiedAtMillis, System.currentTimeMillis())
                                    next = next.copy(
                                        verifiedAtMillis = finalizedVerifyTs,
                                        welcomeDmSent = sendRes.sent,
                                        dmDeliveryError = if (sendRes.sent) "" else sendRes.noteFa,
                                        threadId = sendRes.threadId.takeIf { it.isNotBlank() && !it.startsWith("web_") } ?: next.threadId,
                                    )
                                }
                                AppNotifier.notifyPartnerAutoVerified(
                                    context = applicationContext,
                                    username = next.username,
                                    lastMessage = next.lastMessageText,
                                )
                            }
                        }
                        if (next != partner) {
                            automationRepo.upsertDmPartner(next)
                        }
                        next
                    }

                    val mode = automationRepo.getQueueExtractionType()
                    updatedPartners.filter { it.isVerified && it.userId !in newlyVerifiedUserIds }.forEach { partner ->
                        val partnerPosts = inbox.sharedPosts.filter { belongsToPartner(it, partner) }
                        val partnerUnameLower = partner.username.lowercase()
                        val threadScanned = partner.threadId.isNotBlank() && (
                            partner.threadId in inbox.threadMessagesByThreadId ||
                                partner.threadId in inbox.threadUsersByThreadId ||
                                partner.threadId in inbox.threadUsernamesByThreadId
                            )
                        val hasApprovalAnchor = (partner.threadId.isNotBlank() && inbox.approvalAnchorFoundByThreadId[partner.threadId] == true) ||
                            inbox.approvalAnchorFoundByThreadId["web_$partnerUnameLower"] == true
                        val approvalServerTs = inbox.threadApprovalServerTsMillis[partner.threadId] ?: 0L
                        val delta = DmBaselineTracker.extractNewPostsForVerifiedPartner(
                            partner = partner,
                            currentThreadPosts = partnerPosts,
                            scanSucceededForThread = threadScanned || partnerPosts.isNotEmpty(),
                            approvalAnchorFound = hasApprovalAnchor,
                            serverApprovalTsMillis = approvalServerTs,
                        )
                        if (delta.updatedPartner != partner) {
                            automationRepo.upsertDmPartner(delta.updatedPartner)
                        }
                        delta.newPostsToEnqueue.forEach { msg ->
                            val tid = msg.threadId.ifBlank { partner.threadId }
                            val inserted = automationRepo.enqueuePostIgnoreDuplicate(
                                ExtractionQueueItem(
                                    queueId = UUID.randomUUID().toString(),
                                    postUrl = msg.parsedUrl.canonicalPostUrl,
                                    postType = msg.parsedUrl.postType,
                                    shortcode = msg.parsedUrl.shortcode,
                                    sourceUsername = partner.username,
                                    dmItemId = msg.dmItemId,
                                    extractionType = mode,
                                    status = QueueItemStatus.PENDING,
                                    resultBatchId = null,
                                    errorMessage = null,
                                    createdAtMillis = System.currentTimeMillis(),
                                    completedAtMillis = null,
                                    sourceThreadId = tid,
                                    dmReplySent = false,
                                ),
                            )
                            if (inserted) {
                                AppNotifier.notifyDmPostEnqueued(
                                    context = applicationContext,
                                    username = partner.username,
                                    shortcode = msg.parsedUrl.shortcode,
                                )
                            }
                        }
                    }
                }
            }

            // Process pending queue items automatically in background, notify, and reply on original DM post
            val partnersByUsername = automationRepo.getAllDmPartners().associateBy { it.username.lowercase() }
            while (true) {
                val next = automationRepo.getNextPendingQueueItem() ?: break
                automationRepo.updateQueueItem(next.copy(status = QueueItemStatus.RUNNING, errorMessage = null))
                val parsed = InstagramUrlParser.parsePostOrCommentUrl(next.postUrl)
                if (parsed == null) {
                    automationRepo.updateQueueItem(
                        next.copy(status = QueueItemStatus.FAILED, errorMessage = "آدرس پست نامعتبر است"),
                    )
                    continue
                }
                try {
                    val batch = coreApi.extractAll(
                        parsedUrl = parsed,
                        extractionType = next.extractionType,
                        account = account,
                        onProgress = {},
                        onSnapshotUpdated = {},
                    )
                    historyRepo.saveBatch(batch)

                    var replied = false
                    val partner = partnersByUsername[next.sourceUsername.lowercase()]
                    if (partner != null) {
                        val replyText = "✅ استخراج شد\n" +
                            "پست: ${next.postUrl}\n" +
                            "کامنت: ${batch.totalComments} • پاسخ: ${batch.totalReplies} • لایک پست: ${batch.totalPostLikes}"
                        val replyRes = runCatching {
                            extendedApi.sendDirectMessageToUser(
                                targetUserId = partner.userId,
                                messageText = replyText,
                                account = account,
                                targetUsername = partner.username,
                                existingThreadHint = next.sourceThreadId.ifBlank { partner.threadId },
                                repliedToItemId = next.dmItemId,
                                maxAttempts = 3,
                            )
                        }.getOrNull()
                        replied = replyRes?.sent == true
                    }

                    automationRepo.updateQueueItem(
                        next.copy(
                            status = QueueItemStatus.COMPLETED,
                            resultBatchId = batch.batchId,
                            errorMessage = null,
                            completedAtMillis = System.currentTimeMillis(),
                            dmReplySent = replied,
                        ),
                    )
                    AppNotifier.notifyQueueItemCompleted(
                        context = applicationContext,
                        username = next.sourceUsername,
                        shortcode = next.shortcode,
                        batchId = batch.batchId,
                        totalRecords = batch.items.size,
                    )
                } catch (e: InstagramSessionExpiredException) {
                    automationRepo.updateQueueItem(next.copy(status = QueueItemStatus.PENDING, errorMessage = e.message))
                    return Result.success()
                } catch (e: InstagramRateLimitException) {
                    automationRepo.updateQueueItem(next.copy(status = QueueItemStatus.PENDING, errorMessage = e.message))
                    return Result.retry()
                } catch (e: Exception) {
                    automationRepo.updateQueueItem(
                        next.copy(
                            status = QueueItemStatus.FAILED,
                            errorMessage = e.message ?: "خطا در استخراج خودکار",
                        ),
                    )
                }

                if (automationRepo.getNextPendingQueueItem() != null) {
                    delay(Random.nextLong(8000L, 14000L))
                }
            }
        } catch (e: InstagramSessionExpiredException) {
            AppLogger.warn("DMWorker", "توقف پایش پس‌زمینه به دلیل انقضای نشست", e.message.orEmpty())
            return Result.success()
        } catch (e: Exception) {
            AppLogger.warn("DMWorker", "خطای موقت در پایش پس‌زمینه دایرکت", e.message.orEmpty())
            if (runAttemptCount < 2) return Result.retry()
        }

        return Result.success()
    }
}
