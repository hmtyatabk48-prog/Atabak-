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
import com.example.data.local.SessionRepository
import com.example.data.remote.InstagramApiClient
import com.example.data.remote.InstagramExtendedApiClient
import com.example.data.remote.InstagramSessionExpiredException
import com.example.domain.model.HashtagPost
import com.example.util.AppLogger
import com.example.util.PersianDateFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

object HashtagMonitorScheduler {
    private const val PERIODIC_WORK_NAME = "instacomment_hashtag_monitor_2h"
    private const val IMMEDIATE_WORK_NAME = "instacomment_hashtag_monitor_now"

    fun scheduleEvery2Hours(context: Context) {
        scheduleWithConfig(context, com.example.domain.model.RssRefreshConfig())
    }

    fun scheduleWithConfig(context: Context, config: com.example.domain.model.RssRefreshConfig) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val intervalMinutes = (config.intervalMillis() / 60_000L).coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<HashtagMonitorWorker>(intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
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
        val request = OneTimeWorkRequestBuilder<HashtagMonitorWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}

class HashtagMonitorWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = AppDatabase.getInstance(applicationContext)
        val automationRepo = AutomationRepository(applicationContext, db.extractionDao())
        val sessionRepo = SessionRepository(applicationContext)

        val activeTags = automationRepo.getActiveMonitoredHashtags()
        if (activeTags.isEmpty()) {
            HashtagMonitorScheduler.cancelPeriodic(applicationContext)
            return Result.success()
        }

        val account = sessionRepo.accountFlow.first() ?: return Result.success()
        val telegramConfig = automationRepo.getTelegramConfig()
        val coreApi = InstagramApiClient(applicationContext)
        val extendedApi = InstagramExtendedApiClient(coreApi)
        AppLogger.info("Worker", "اجرای پایش زمان‌بندی‌شده هشتگ‌ها (${activeTags.size} هشتگ)")

        for ((idx, tag) in activeTags.withIndex()) {
            try {
                val searchRes = extendedApi.searchHashtagDetails(tag.tagName, account)
                val newlyDiscovered = automationRepo.saveDiscoveredHashtagPosts(tag.tagName, searchRes.posts)
                val allStored = automationRepo.getPostsForHashtag(tag.tagName)
                automationRepo.upsertMonitoredHashtag(
                    tag.copy(
                        lastCheckedMillis = System.currentTimeMillis(),
                        totalPostsFound = allStored.size,
                        hashtagMediaCount = maxOf(tag.hashtagMediaCount, searchRes.totalMediaCount),
                    ),
                )

                if (telegramConfig.isEnabled && telegramConfig.isConfigured && newlyDiscovered.isNotEmpty()) {
                    for (post in newlyDiscovered.take(10)) {
                        val msg = formatTelegramHashtagAlert(post)
                        val sendRes = runCatching {
                            extendedApi.sendTelegramMessage(
                                botToken = telegramConfig.botToken,
                                chatId = telegramConfig.adminChatId,
                                text = msg,
                            )
                        }
                        if (sendRes.isSuccess) {
                            automationRepo.markPostSentToTelegram(post.id)
                        } else {
                            AppLogger.error(
                                "Telegram",
                                "خطای ارسال پست #${tag.tagName} به تلگرام در پس‌زمینه",
                                sendRes.exceptionOrNull()?.message.orEmpty(),
                            )
                        }
                        delay(1100L)
                    }
                }
            } catch (e: InstagramSessionExpiredException) {
                AppLogger.error("Worker", "توقف پایش هشتگ به دلیل انقضای نشست", e.message.orEmpty())
                return Result.success()
            } catch (e: Exception) {
                AppLogger.warn("Worker", "خطای موقت در پایش #${tag.tagName}", e.message.orEmpty())
                if (runAttemptCount < 2) return Result.retry()
            }
            if (idx < activeTags.lastIndex) {
                delay(4500L)
            }
        }

        return Result.success()
    }

    companion object {
        fun formatTelegramHashtagAlert(post: HashtagPost): String {
            val captionSnippet = post.caption.trim().take(240).let {
                if (post.caption.length > 240) "$it…" else it
            }
            val dateText = if (post.takenAtUtc > 0L) {
                PersianDateFormatter.formatCompactJalali(post.takenAtUtc)
            } else {
                "جدید"
            }
            return buildString {
                appendLine("پست جدید در مانیتورینگ #${post.tagName}")
                appendLine("صفحه: @${post.ownerUsername}")
                if (captionSnippet.isNotBlank()) {
                    appendLine()
                    appendLine(captionSnippet)
                }
                appendLine()
                appendLine("لایک: ${post.likeCount} | کامنت: ${post.commentCount}")
                appendLine("زمان: $dateText")
                append("لینک: ${post.postUrl}")
            }
        }
    }
}
