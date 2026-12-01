package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.AutomationRepository
import com.example.data.local.ExtractionHistoryRepository
import com.example.data.local.SessionRepository
import com.example.data.remote.InstagramApiClient
import com.example.data.remote.InstagramExtendedApiClient
import com.example.data.remote.InstagramRateLimitException
import com.example.data.remote.InstagramSessionExpiredException
import com.example.domain.model.ExtractionQueueItem
import com.example.domain.model.ExtractionType
import com.example.domain.model.HashtagPost
import com.example.domain.model.InstagramAccount
import com.example.domain.model.MonitoredHashtag
import com.example.domain.model.PairedDmPartner
import com.example.domain.model.QueueItemStatus
import com.example.domain.model.TelegramConfig
import com.example.util.AppLogger
import com.example.util.AppNotifier
import com.example.util.InstagramUrlParser
import com.example.util.RssFeedExporter
import com.example.worker.DmQueueMonitorScheduler
import com.example.worker.HashtagMonitorScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random

data class DmQueueUiState(
    val usernamesInput: String = "",
    val manualPostUrlInput: String = "",
    val selectedExtractionType: ExtractionType = ExtractionType.COMMENTS_ONLY,
    val isPairing: Boolean = false,
    val isScanningInbox: Boolean = false,
    val isQueueRunning: Boolean = false,
    val activeQueueStatusText: String = "",
    val latestInboxMessageText: String = "",
    val backgroundAutoMonitorActive: Boolean = true,
    val error: String? = null,
    val statusBanner: String? = null,
)

data class HashtagMonitorUiState(
    val searchInput: String = "",
    val isSearchingTag: Boolean = false,
    val isRefreshingAll: Boolean = false,
    val previewTag: String = "",
    val previewTotalMediaCount: Long = 0L,
    val previewPosts: List<HashtagPost> = emptyList(),
    val selectedRssTag: String? = null,
    val rssXmlPreview: String = "",
    val botTokenInput: String = "",
    val adminChatIdInput: String = "",
    val telegramEnabled: Boolean = false,
    val isTestingTelegram: Boolean = false,
    val error: String? = null,
    val statusMessage: String? = null,
)

sealed interface AutomationUiEvent {
    data class ShowMessage(val message: String) : AutomationUiEvent
    data class OpenBatchResults(val batchId: String) : AutomationUiEvent
}

class AutomationViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val dao = db.extractionDao()
    private val sessionRepository = SessionRepository(application)
    private val historyRepository = ExtractionHistoryRepository(dao)
    private val automationRepo = AutomationRepository(application, dao)
    private val coreApi = InstagramApiClient(application)
    private val extendedApi = InstagramExtendedApiClient(coreApi)

    val dmPartners: StateFlow<List<PairedDmPartner>> = automationRepo.dmPartnersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val queueItems: StateFlow<List<ExtractionQueueItem>> = automationRepo.queueItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val monitoredHashtags: StateFlow<List<MonitoredHashtag>> = automationRepo.monitoredHashtagsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hashtagPosts: StateFlow<List<HashtagPost>> = automationRepo.allHashtagPostsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val telegramConfig: StateFlow<TelegramConfig> = automationRepo.telegramConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TelegramConfig())

    private val _dmUiState = MutableStateFlow(DmQueueUiState())
    val dmUiState: StateFlow<DmQueueUiState> = _dmUiState.asStateFlow()

    private val _hashtagUiState = MutableStateFlow(HashtagMonitorUiState())
    val hashtagUiState: StateFlow<HashtagMonitorUiState> = _hashtagUiState.asStateFlow()

    private val _events = MutableSharedFlow<AutomationUiEvent>()
    val events: SharedFlow<AutomationUiEvent> = _events.asSharedFlow()

    private var queueProcessorJob: Job? = null
    private var dmAutoPollingJob: Job? = null

    init {
        viewModelScope.launch {
            automationRepo.resetStuckRunningQueueItems()
            val cfg = automationRepo.getTelegramConfig()
            val savedMode = automationRepo.getQueueExtractionType()
            val savedLatestDm = automationRepo.latestDmMessageFlow.first()
            _dmUiState.update {
                it.copy(
                    selectedExtractionType = savedMode,
                    latestInboxMessageText = savedLatestDm,
                )
            }
            _hashtagUiState.update {
                it.copy(
                    botTokenInput = cfg.botToken,
                    adminChatIdInput = cfg.adminChatId,
                    telegramEnabled = cfg.isEnabled,
                )
            }
            val activeTags = automationRepo.getActiveMonitoredHashtags()
            if (activeTags.isNotEmpty()) {
                HashtagMonitorScheduler.scheduleEvery2Hours(getApplication())
            }
            val partners = automationRepo.getAllDmPartners()
            if (partners.isNotEmpty() || automationRepo.getNextPendingQueueItem() != null) {
                DmQueueMonitorScheduler.schedulePeriodic(getApplication())
            }
            ensureInAppDmPollingRunning()
        }
    }

    private fun ensureInAppDmPollingRunning() {
        if (dmAutoPollingJob?.isActive == true) return
        dmAutoPollingJob = viewModelScope.launch {
            while (isActive) {
                delay(25_000L)
                val partners = automationRepo.getAllDmPartners()
                val account = requireActiveAccount()
                if (partners.isNotEmpty() &&
                    account != null &&
                    !_dmUiState.value.isScanningInbox &&
                    !_dmUiState.value.isQueueRunning &&
                    !_dmUiState.value.isPairing
                ) {
                    runCatching {
                        performDmInboxScan(account = account, autoStartQueue = true, silent = true)
                    }
                }
            }
        }
    }

    private suspend fun requireActiveAccount(): InstagramAccount? {
        return sessionRepository.accountFlow.first()
    }

    // ===================== DM Pairing & FIFO Queue =====================

    fun updateDmUsernamesInput(value: String) {
        _dmUiState.update { it.copy(usernamesInput = value, error = null) }
    }

    fun updateManualQueueUrl(value: String) {
        _dmUiState.update { it.copy(manualPostUrlInput = value, error = null) }
    }

    fun updateQueueExtractionType(type: ExtractionType) {
        _dmUiState.update { it.copy(selectedExtractionType = type) }
        viewModelScope.launch {
            automationRepo.saveQueueExtractionType(type)
        }
    }

    private suspend fun sendApprovalConfirmationDm(
        partner: PairedDmPartner,
        account: InstagramAccount,
    ): Pair<Boolean, String> {
        val approvalMsg = "✅ صفحه شما (@${partner.username}) تأیید شد. از این پس هر پستی که در دایرکت ارسال کنید به صورت خودکار استخراج و اعلان آن ارسال می‌شود."
        val res = runCatching {
            extendedApi.sendDirectMessageToUser(
                targetUserId = partner.userId,
                messageText = approvalMsg,
                account = account,
                targetUsername = partner.username,
                existingThreadHint = partner.threadId,
            )
        }.getOrNull()
        return (res?.sent == true) to (res?.threadId.orEmpty().ifBlank { partner.threadId })
    }

    fun pairUsernamesFromInput() {
        val raw = _dmUiState.value.usernamesInput.trim()
        if (raw.isBlank()) {
            _dmUiState.update { it.copy(error = "حداقل یک نام کاربری یا لینک پیج اینستاگرام وارد کنید.") }
            return
        }
        val tokens = raw.split(Regex("[\\s,،]+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        viewModelScope.launch {
            val account = requireActiveAccount()
            if (account == null) {
                _dmUiState.update { it.copy(error = "ابتدا به حساب اینستاگرام متصل شوید.") }
                return@launch
            }
            _dmUiState.update { it.copy(isPairing = true, error = null, statusBanner = null) }
            var addedCount = 0
            var dmSentCount = 0
            val failures = mutableListOf<String>()

            for ((idx, token) in tokens.withIndex()) {
                try {
                    val profile = extendedApi.fetchUserProfile(token, account)
                    val code = "IC-${Random.nextInt(100000, 999999)}"
                    val dmText = "کد اتصال هوشمند اینستاکامینت: $code\nبرای فعال‌سازی استخراج خودکار، این کد را در چت تأیید یا پست را ارسال کنید."
                    val sendRes = extendedApi.sendDirectMessageToUser(
                        targetUserId = profile.userId,
                        messageText = dmText,
                        account = account,
                        targetUsername = profile.username,
                    )
                    if (sendRes.sent) dmSentCount++

                    automationRepo.upsertDmPartner(
                        PairedDmPartner(
                            userId = profile.userId,
                            username = profile.username,
                            fullName = profile.fullName,
                            profilePicUrl = profile.profilePicUrlHd,
                            pairingCode = code,
                            isVerified = false,
                            dmSent = sendRes.sent,
                            threadId = sendRes.threadId,
                            lastSeenItemId = "",
                            createdAtMillis = System.currentTimeMillis(),
                        ),
                    )
                    addedCount++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.message ?: "خطا"
                    AppLogger.error("DMQueue", "خطا در معرفی پیج $token", msg)
                    failures.add("$token: $msg")
                }
                if (idx < tokens.lastIndex) delay(1200L)
            }

            if (addedCount > 0) {
                DmQueueMonitorScheduler.schedulePeriodic(getApplication())
                ensureInAppDmPollingRunning()
            }

            val banner = when {
                addedCount > 0 && dmSentCount == addedCount ->
                    "$addedCount حساب ثبت شد و کد تأیید به دایرکت آن‌ها ارسال گردید."
                addedCount > 0 ->
                    "$addedCount حساب ثبت شد (ارسال خودکار برای $dmSentCount مورد انجام شد؛ برای بقیه کد را کپی و در پیوی بفرستید)."
                else -> null
            }
            _dmUiState.update {
                it.copy(
                    isPairing = false,
                    usernamesInput = if (addedCount > 0 && failures.isEmpty()) "" else it.usernamesInput,
                    statusBanner = banner,
                    error = if (failures.isNotEmpty()) failures.joinToString("\n") else null,
                )
            }
        }
    }

    fun confirmPartnerVerified(partner: PairedDmPartner) {
        viewModelScope.launch {
            val verifiedPartner = partner.copy(isVerified = true)
            automationRepo.upsertDmPartner(verifiedPartner)
            DmQueueMonitorScheduler.schedulePeriodic(getApplication())
            ensureInAppDmPollingRunning()

            val account = requireActiveAccount()
            var dmNote = ""
            if (account != null) {
                val (sent, tid) = sendApprovalConfirmationDm(verifiedPartner, account)
                if (tid.isNotBlank() && tid != verifiedPartner.threadId) {
                    automationRepo.upsertDmPartner(verifiedPartner.copy(threadId = tid))
                }
                dmNote = if (sent) {
                    " و پیام «صفحه شما تأیید شد» به دایرکت ارسال گردید"
                } else {
                    " (پیام تأیید در دایرکت با خطا مواجه شد)"
                }
            }
            _events.emit(AutomationUiEvent.ShowMessage("اتصال @${partner.username} تأیید شد$dmNote"))
            scanDmInboxAndEnqueue(autoStartQueue = true)
        }
    }

    fun resendPairingCode(partner: PairedDmPartner) {
        viewModelScope.launch {
            val account = requireActiveAccount()
            if (account == null) {
                _dmUiState.update { it.copy(error = "ابتدا به حساب اینستاگرام متصل شوید.") }
                return@launch
            }
            _dmUiState.update { it.copy(isPairing = true, error = null) }
            try {
                val dmText = "کد اتصال هوشمند اینستاکامینت: ${partner.pairingCode}\nبرای فعال‌سازی استخراج خودکار، این کد را در چت تأیید یا پست را ارسال کنید."
                val sendRes = extendedApi.sendDirectMessageToUser(
                    targetUserId = partner.userId,
                    messageText = dmText,
                    account = account,
                    targetUsername = partner.username,
                    existingThreadHint = partner.threadId,
                )
                automationRepo.upsertDmPartner(
                    partner.copy(
                        dmSent = partner.dmSent || sendRes.sent,
                        threadId = sendRes.threadId.ifBlank { partner.threadId },
                    ),
                )
                _dmUiState.update {
                    it.copy(
                        isPairing = false,
                        statusBanner = if (sendRes.sent) {
                            "کد تأیید برای @${partner.username} در دایرکت ارسال شد."
                        } else {
                            sendRes.noteFa
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _dmUiState.update {
                    it.copy(isPairing = false, error = e.message ?: "خطا در ارسال مجدد کد")
                }
            }
        }
    }

    fun deletePartner(userId: String) {
        viewModelScope.launch {
            automationRepo.deleteDmPartner(userId)
        }
    }

    fun scanDmInboxAndEnqueue(autoStartQueue: Boolean = true) {
        viewModelScope.launch {
            val account = requireActiveAccount()
            if (account == null) {
                _dmUiState.update { it.copy(error = "ابتدا به حساب اینستاگرام متصل شوید.") }
                return@launch
            }
            performDmInboxScan(account = account, autoStartQueue = autoStartQueue, silent = false)
        }
    }

    private suspend fun performDmInboxScan(
        account: InstagramAccount,
        autoStartQueue: Boolean,
        silent: Boolean,
    ) {
        if (!silent) {
            _dmUiState.update { it.copy(isScanningInbox = true, error = null) }
        }
        try {
            val partners = automationRepo.getAllDmPartners()
            if (partners.isEmpty()) {
                if (!silent) {
                    _dmUiState.update {
                        it.copy(isScanningInbox = false, error = "ابتدا حداقل یک پیج در لیست ارسال‌کنندگان اضافه کنید.")
                    }
                }
                return
            }

            val inbox = extendedApi.scanDmInbox(account, partners)
            if (inbox.latestOverallMessage.isNotBlank()) {
                automationRepo.saveLatestDmMessage(inbox.latestOverallMessage)
            }

            var verifiedNow = 0
            val updatedPartners = partners.map { partner ->
                var nextPartner = partner
                val partnerUsernameLower = partner.username.lowercase()
                val matchingThreadId = inbox.threadUsersByThreadId.entries
                    .firstOrNull { (_, userIds) -> partner.userId in userIds }
                    ?.key
                    ?: inbox.threadUsernamesByThreadId.entries
                        .firstOrNull { (_, usernames) -> partnerUsernameLower in usernames }
                        ?.key
                    ?: partner.threadId

                if (matchingThreadId.isNotBlank() &&
                    (!matchingThreadId.startsWith("web_") || nextPartner.threadId.isBlank()) &&
                    nextPartner.threadId != matchingThreadId
                ) {
                    nextPartner = nextPartner.copy(threadId = matchingThreadId)
                }
                val latestThreadPair = inbox.threadLatestMessageByThreadId[matchingThreadId]
                if (latestThreadPair != null && latestThreadPair.first.isNotBlank()) {
                    nextPartner = nextPartner.copy(
                        lastMessageText = latestThreadPair.first,
                        lastMessageAtMillis = latestThreadPair.second.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    )
                }

                if (!nextPartner.isVerified && matchingThreadId.isNotBlank()) {
                    val msgs = inbox.threadMessagesByThreadId[matchingThreadId].orEmpty()
                    val codeDigits = partner.pairingCode.substringAfter("IC-", "")
                    val codeMatched = msgs.any { msg ->
                        msg.contains(partner.pairingCode, ignoreCase = true) ||
                            (codeDigits.length >= 4 && Regex("\\b${Regex.escape(codeDigits)}\\b").containsMatchIn(msg))
                    }
                    if (codeMatched) {
                        nextPartner = nextPartner.copy(isVerified = true)
                        verifiedNow++
                        val (_, approvalTid) = sendApprovalConfirmationDm(nextPartner, account)
                        if (approvalTid.isNotBlank() && !approvalTid.startsWith("web_")) {
                            nextPartner = nextPartner.copy(threadId = approvalTid)
                        }
                        AppNotifier.notifyPartnerAutoVerified(
                            context = getApplication(),
                            username = nextPartner.username,
                            lastMessage = nextPartner.lastMessageText,
                        )
                    }
                }
                if (nextPartner != partner) {
                    automationRepo.upsertDmPartner(nextPartner)
                }
                nextPartner
            }

            val verifiedById = updatedPartners.filter { it.isVerified && it.userId.isNotBlank() }.associateBy { it.userId }
            val verifiedByUsername = updatedPartners.filter { it.isVerified }
                .associateBy { it.username.lowercase() }
            val verifiedByThread = updatedPartners.filter { it.isVerified && it.threadId.isNotBlank() }
                .associateBy { it.threadId }

            val extractionType = _dmUiState.value.selectedExtractionType
            var enqueued = 0
            inbox.sharedPosts.forEach { msg ->
                val matchedPartner = verifiedById[msg.senderUserId]
                    ?: verifiedByUsername[msg.senderUsername.lowercase()]
                    ?: verifiedByThread[msg.threadId]
                    ?: if (msg.threadId.startsWith("web_")) {
                        verifiedByUsername[msg.threadId.removePrefix("web_").lowercase()]
                    } else {
                        null
                    }
                if (matchedPartner != null) {
                    val inserted = automationRepo.enqueuePostIgnoreDuplicate(
                        ExtractionQueueItem(
                            queueId = UUID.randomUUID().toString(),
                            postUrl = msg.parsedUrl.canonicalPostUrl,
                            postType = msg.parsedUrl.postType,
                            shortcode = msg.parsedUrl.shortcode,
                            sourceUsername = matchedPartner.username,
                            dmItemId = msg.dmItemId,
                            extractionType = extractionType,
                            status = QueueItemStatus.PENDING,
                            resultBatchId = null,
                            errorMessage = null,
                            createdAtMillis = System.currentTimeMillis(),
                            completedAtMillis = null,
                        ),
                    )
                    if (inserted) {
                        enqueued++
                        AppNotifier.notifyDmPostEnqueued(
                            context = getApplication(),
                            username = matchedPartner.username,
                            shortcode = msg.parsedUrl.shortcode,
                        )
                    }
                }
            }

            val latestOverallDisplay = inbox.latestOverallMessage
                .ifBlank { updatedPartners.firstOrNull { it.lastMessageText.isNotBlank() }?.lastMessageText.orEmpty() }

            val banner = buildString {
                append("بررسی دایرکت انجام شد: $enqueued پست جدید به صف اضافه شد")
                if (verifiedNow > 0) append(" • $verifiedNow حساب با کد تأیید فعال شد و پیام تأیید ارسال گردید")
                if (enqueued == 0 && verifiedNow == 0) {
                    val unverifiedCount = updatedPartners.count { !it.isVerified }
                    if (unverifiedCount > 0) {
                        append(" • اگر کد را در پیوی فرستاده‌اید، دکمه «تأیید اتصال» روی کارت پیج را بزنید.")
                    }
                }
            }
            _dmUiState.update { state ->
                state.copy(
                    isScanningInbox = false,
                    latestInboxMessageText = latestOverallDisplay.ifBlank { state.latestInboxMessageText },
                    statusBanner = if (!silent || enqueued > 0 || verifiedNow > 0) banner else state.statusBanner,
                )
            }
            if (autoStartQueue && (enqueued > 0 || (!silent && automationRepo.getNextPendingQueueItem() != null))) {
                startQueueProcessing()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.error("DMQueue", "خطا در اسکن صندوق دایرکت", e.message.orEmpty())
            if (!silent) {
                _dmUiState.update {
                    it.copy(
                        isScanningInbox = false,
                        error = e.message ?: "خطا در خواندن صندوق دایرکت اینستاگرام",
                    )
                }
            }
        }
    }

    fun enqueueManualPostUrl() {
        val raw = _dmUiState.value.manualPostUrlInput.trim()
        val parsed = InstagramUrlParser.parsePostOrCommentUrl(raw)
        if (parsed == null) {
            _dmUiState.update { it.copy(error = "لینک پست یا ریلز معتبر نیست.") }
            return
        }
        viewModelScope.launch {
            automationRepo.enqueuePostIgnoreDuplicate(
                ExtractionQueueItem(
                    queueId = UUID.randomUUID().toString(),
                    postUrl = parsed.canonicalPostUrl,
                    postType = parsed.postType,
                    shortcode = parsed.shortcode,
                    sourceUsername = "افزودن دستی",
                    dmItemId = "manual_${UUID.randomUUID()}",
                    extractionType = _dmUiState.value.selectedExtractionType,
                    status = QueueItemStatus.PENDING,
                    resultBatchId = null,
                    errorMessage = null,
                    createdAtMillis = System.currentTimeMillis(),
                    completedAtMillis = null,
                ),
            )
            _dmUiState.update {
                it.copy(
                    manualPostUrlInput = "",
                    statusBanner = "پست /${parsed.postType}/${parsed.shortcode} به صف استخراج اضافه شد.",
                )
            }
        }
    }

    fun startQueueProcessing() {
        if (queueProcessorJob?.isActive == true) return
        queueProcessorJob = viewModelScope.launch {
            val account = requireActiveAccount()
            if (account == null) {
                _dmUiState.update { it.copy(error = "ابتدا به حساب اینستاگرام متصل شوید.") }
                return@launch
            }
            if (automationRepo.getNextPendingQueueItem() == null) {
                _dmUiState.update {
                    it.copy(
                        statusBanner = "صف در حال حاضر خالی است؛ ابتدا در دایرکت پست بفرستید و «بررسی دایرکت» را بزنید یا لینک پست را دستی اضافه کنید.",
                    )
                }
                return@launch
            }
            _dmUiState.update { it.copy(isQueueRunning = true, error = null) }

            try {
                while (true) {
                    val next = automationRepo.getNextPendingQueueItem() ?: break
                    automationRepo.updateQueueItem(next.copy(status = QueueItemStatus.RUNNING, errorMessage = null))
                    _dmUiState.update {
                        it.copy(activeQueueStatusText = "در حال استخراج صف: ${next.shortcode} (@${next.sourceUsername})…")
                    }

                    val parsed = InstagramUrlParser.parsePostOrCommentUrl(next.postUrl)
                    if (parsed == null) {
                        automationRepo.updateQueueItem(
                            next.copy(
                                status = QueueItemStatus.FAILED,
                                errorMessage = "آدرس پست نامعتبر است",
                            ),
                        )
                        continue
                    }

                    try {
                        val batch = coreApi.extractAll(
                            parsedUrl = parsed,
                            extractionType = next.extractionType,
                            account = account,
                            onProgress = { prog ->
                                _dmUiState.update {
                                    it.copy(
                                        activeQueueStatusText =
                                            "${next.shortcode}: ${prog.phaseTitle} (${prog.fetchedComments} کامنت • ${prog.fetchedReplies} پاسخ)",
                                    )
                                }
                            },
                            onSnapshotUpdated = {},
                        )
                        historyRepository.saveBatch(batch)
                        automationRepo.updateQueueItem(
                            next.copy(
                                status = QueueItemStatus.COMPLETED,
                                resultBatchId = batch.batchId,
                                errorMessage = null,
                                completedAtMillis = System.currentTimeMillis(),
                            ),
                        )
                        AppNotifier.notifyQueueItemCompleted(
                            context = getApplication(),
                            username = next.sourceUsername,
                            shortcode = next.shortcode,
                            batchId = batch.batchId,
                            totalRecords = batch.items.size,
                        )
                    } catch (e: CancellationException) {
                        automationRepo.updateQueueItem(next.copy(status = QueueItemStatus.PENDING))
                        throw e
                    } catch (e: InstagramSessionExpiredException) {
                        automationRepo.updateQueueItem(
                            next.copy(status = QueueItemStatus.PENDING, errorMessage = e.message),
                        )
                        _dmUiState.update { it.copy(error = e.message) }
                        break
                    } catch (e: InstagramRateLimitException) {
                        automationRepo.updateQueueItem(
                            next.copy(status = QueueItemStatus.PENDING, errorMessage = e.message),
                        )
                        _dmUiState.update {
                            it.copy(
                                error = "محدودیت موقت اینستاگرام برای محافظت از حساب؛ صف متوقف شد و داده‌ها محفوظ هستند.",
                            )
                        }
                        break
                    } catch (e: Exception) {
                        automationRepo.updateQueueItem(
                            next.copy(
                                status = QueueItemStatus.FAILED,
                                errorMessage = e.message ?: "خطا در استخراج",
                            ),
                        )
                    }

                    // Mandatory anti-ban cooldown between queued posts
                    val hasAnother = automationRepo.getNextPendingQueueItem() != null
                    if (hasAnother) {
                        val cooldownSec = Random.nextInt(8, 15)
                        for (sec in cooldownSec downTo 1) {
                            _dmUiState.update {
                                it.copy(activeQueueStatusText = "استراحت ضد مسدودیت بین صف‌ها: $sec ثانیه…")
                            }
                            delay(1000L)
                        }
                    }
                }
            } finally {
                _dmUiState.update { it.copy(isQueueRunning = false, activeQueueStatusText = "") }
            }
        }
    }

    fun pauseQueueProcessing() {
        queueProcessorJob?.cancel()
        queueProcessorJob = null
        viewModelScope.launch {
            automationRepo.resetStuckRunningQueueItems()
            _dmUiState.update { it.copy(isQueueRunning = false, activeQueueStatusText = "") }
        }
    }

    fun retryQueueItem(item: ExtractionQueueItem) {
        viewModelScope.launch {
            automationRepo.updateQueueItem(
                item.copy(status = QueueItemStatus.PENDING, errorMessage = null),
            )
            startQueueProcessing()
        }
    }

    fun deleteQueueItem(queueId: String) {
        viewModelScope.launch {
            automationRepo.deleteQueueItem(queueId)
        }
    }

    fun clearCompletedQueueItems() {
        viewModelScope.launch {
            automationRepo.clearCompletedQueueItems()
        }
    }

    // ===================== Hashtag Monitoring + RSS + Telegram =====================

    fun updateHashtagSearchInput(value: String) {
        _hashtagUiState.update { it.copy(searchInput = value, error = null) }
    }

    fun searchHashtagPreview() {
        val cleanTag = InstagramUrlParser.normalizeHashtag(_hashtagUiState.value.searchInput)
        if (cleanTag.isBlank()) {
            _hashtagUiState.update { it.copy(error = "لطفاً نام هشتگ را وارد کنید (مثلاً تهران یا ai).") }
            return
        }
        viewModelScope.launch {
            val account = requireActiveAccount()
            if (account == null) {
                _hashtagUiState.update { it.copy(error = "ابتدا به حساب اینستاگرام متصل شوید.") }
                return@launch
            }
            _hashtagUiState.update {
                it.copy(
                    isSearchingTag = true,
                    error = null,
                    previewPosts = emptyList(),
                    previewTotalMediaCount = 0L,
                    statusMessage = null,
                )
            }
            try {
                val res = extendedApi.searchHashtagDetails(cleanTag, account)
                val totalStr = String.format("%,d", res.totalMediaCount)
                _hashtagUiState.update {
                    it.copy(
                        isSearchingTag = false,
                        previewTag = cleanTag,
                        previewTotalMediaCount = res.totalMediaCount,
                        previewPosts = res.posts,
                        statusMessage = when {
                            res.totalMediaCount > 0L && res.posts.isNotEmpty() ->
                                "کل پست‌های #$cleanTag: $totalStr پست • ${res.posts.size} پست نمونه استخراج شد."
                            res.totalMediaCount > 0L ->
                                "هشتگ #$cleanTag پیدا شد (کل پست‌های ثبت‌شده: $totalStr پست). برای دریافت خودکار پست‌های جدید، RSS و مانیتورینگ ۲ ساعته را فعال کنید."
                            else ->
                                "پستی برای #$cleanTag یافت نشد"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.error("Hashtag", "خطا در جستجوی هشتگ #$cleanTag", e.message.orEmpty())
                _hashtagUiState.update {
                    it.copy(
                        isSearchingTag = false,
                        error = e.message ?: "خطا در جستجوی هشتگ",
                    )
                }
            }
        }
    }

    fun confirmAndMonitorPreviewTag() {
        val tag = _hashtagUiState.value.previewTag.ifBlank {
            InstagramUrlParser.normalizeHashtag(_hashtagUiState.value.searchInput)
        }
        if (tag.isBlank()) return
        val posts = _hashtagUiState.value.previewPosts
        val totalMediaCount = _hashtagUiState.value.previewTotalMediaCount

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            automationRepo.saveDiscoveredHashtagPosts(tag, posts)
            val stored = automationRepo.getPostsForHashtag(tag)
            automationRepo.upsertMonitoredHashtag(
                MonitoredHashtag(
                    tagName = tag,
                    isActive = true,
                    lastCheckedMillis = now,
                    totalPostsFound = stored.size,
                    createdAtMillis = now,
                    hashtagMediaCount = totalMediaCount,
                ),
            )
            HashtagMonitorScheduler.scheduleEvery2Hours(getApplication())
            val xml = RssFeedExporter.toRssXml(tag, stored)
            _hashtagUiState.update {
                it.copy(
                    searchInput = "",
                    previewTag = "",
                    previewTotalMediaCount = 0L,
                    previewPosts = emptyList(),
                    selectedRssTag = tag,
                    rssXmlPreview = xml,
                    statusMessage = "مانیتورینگ #$tag فعال شد (بروزرسانی خودکار هر ۲ ساعت + فید RSS آماده شد).",
                )
            }
        }
    }

    fun openRssForTag(tagName: String) {
        viewModelScope.launch {
            val posts = withContext(Dispatchers.IO) {
                automationRepo.markTagPostsSeen(tagName)
                automationRepo.getPostsForHashtag(tagName)
            }
            val xml = RssFeedExporter.toRssXml(tagName, posts)
            _hashtagUiState.update {
                it.copy(selectedRssTag = tagName, rssXmlPreview = xml)
            }
        }
    }

    fun closeRssPreview() {
        _hashtagUiState.update { it.copy(selectedRssTag = null, rssXmlPreview = "") }
    }

    fun toggleHashtagActive(tag: MonitoredHashtag) {
        viewModelScope.launch {
            val next = tag.copy(isActive = !tag.isActive)
            automationRepo.upsertMonitoredHashtag(next)
            val anyActive = automationRepo.getActiveMonitoredHashtags().isNotEmpty()
            if (anyActive) {
                HashtagMonitorScheduler.scheduleEvery2Hours(getApplication())
            } else {
                HashtagMonitorScheduler.cancelPeriodic(getApplication())
            }
        }
    }

    fun deleteMonitoredHashtag(tagName: String) {
        viewModelScope.launch {
            automationRepo.deleteMonitoredHashtag(tagName)
            if (_hashtagUiState.value.selectedRssTag == tagName) {
                closeRssPreview()
            }
            if (automationRepo.getActiveMonitoredHashtags().isEmpty()) {
                HashtagMonitorScheduler.cancelPeriodic(getApplication())
            }
        }
    }

    fun refreshMonitoredHashtagsNow() {
        viewModelScope.launch {
            val account = requireActiveAccount()
            if (account == null) {
                _hashtagUiState.update { it.copy(error = "ابتدا به حساب اینستاگرام متصل شوید.") }
                return@launch
            }
            val activeTags = automationRepo.getActiveMonitoredHashtags()
            if (activeTags.isEmpty()) {
                _hashtagUiState.update { it.copy(error = "هشتگ فعالی برای بروزرسانی ثبت نشده است.") }
                return@launch
            }
            _hashtagUiState.update { it.copy(isRefreshingAll = true, error = null) }
            var newPostsTotal = 0
            var telegramSentTotal = 0
            val tgConfig = automationRepo.getTelegramConfig()

            try {
                for ((idx, tag) in activeTags.withIndex()) {
                    val searchRes = extendedApi.searchHashtagDetails(tag.tagName, account)
                    val newly = automationRepo.saveDiscoveredHashtagPosts(tag.tagName, searchRes.posts)
                    newPostsTotal += newly.size
                    val allStored = automationRepo.getPostsForHashtag(tag.tagName)
                    automationRepo.upsertMonitoredHashtag(
                        tag.copy(
                            lastCheckedMillis = System.currentTimeMillis(),
                            totalPostsFound = allStored.size,
                            hashtagMediaCount = maxOf(tag.hashtagMediaCount, searchRes.totalMediaCount),
                        ),
                    )
                    if (tgConfig.isEnabled && tgConfig.isConfigured && newly.isNotEmpty()) {
                        for (post in newly.take(10)) {
                            val ok = runCatching {
                                extendedApi.sendTelegramMessage(
                                    botToken = tgConfig.botToken,
                                    chatId = tgConfig.adminChatId,
                                    text = com.example.worker.HashtagMonitorWorker.formatTelegramHashtagAlert(post),
                                )
                            }.isSuccess
                            if (ok) {
                                automationRepo.markPostSentToTelegram(post.id)
                                telegramSentTotal++
                            }
                            delay(900L)
                        }
                    }
                    if (idx < activeTags.lastIndex) delay(3500L)
                }

                // Refresh currently opened RSS preview if any
                _hashtagUiState.value.selectedRssTag?.let { openTag ->
                    val posts = automationRepo.getPostsForHashtag(openTag)
                    _hashtagUiState.update { it.copy(rssXmlPreview = RssFeedExporter.toRssXml(openTag, posts)) }
                }

                _hashtagUiState.update {
                    it.copy(
                        isRefreshingAll = false,
                        statusMessage = "بروزرسانی انجام شد: $newPostsTotal پست جدید شناسایی شد" +
                            if (telegramSentTotal > 0) " و $telegramSentTotal پیام به تلگرام ارسال شد." else ".",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.error("Hashtag", "خطا در بروزرسانی هشتگ‌ها", e.message.orEmpty())
                _hashtagUiState.update {
                    it.copy(isRefreshingAll = false, error = e.message ?: "خطا در بروزرسانی هشتگ‌ها")
                }
            }
        }
    }

    fun updateTelegramFields(token: String? = null, chatId: String? = null, enabled: Boolean? = null) {
        _hashtagUiState.update { state ->
            state.copy(
                botTokenInput = token ?: state.botTokenInput,
                adminChatIdInput = chatId ?: state.adminChatIdInput,
                telegramEnabled = enabled ?: state.telegramEnabled,
                error = null,
            )
        }
    }

    fun saveAndTestTelegram(sendTestMessage: Boolean) {
        val state = _hashtagUiState.value
        val token = state.botTokenInput.trim()
        val chatId = state.adminChatIdInput.trim()
        if (sendTestMessage && (token.isBlank() || chatId.isBlank())) {
            _hashtagUiState.update { it.copy(error = "توکن ربات تلگرام و آیدی عددی ادمین را وارد کنید.") }
            return
        }
        viewModelScope.launch {
            _hashtagUiState.update { it.copy(isTestingTelegram = true, error = null) }
            try {
                automationRepo.saveTelegramConfig(
                    botToken = token,
                    adminChatId = chatId,
                    isEnabled = state.telegramEnabled,
                )
                if (sendTestMessage) {
                    extendedApi.sendTelegramMessage(
                        botToken = token,
                        chatId = chatId,
                        text = "✅ اتصال ربات تلگرام به مانیتورینگ هشتگ اینستاکامینت با موفقیت برقرار شد.",
                    )
                }
                _hashtagUiState.update {
                    it.copy(
                        isTestingTelegram = false,
                        statusMessage = if (sendTestMessage) "پیام آزمایشی با موفقیت به ربات تلگرام ارسال و تنظیمات ذخیره شد." else "تنظیمات تلگرام ذخیره شد.",
                    )
                }
            } catch (e: Exception) {
                _hashtagUiState.update {
                    it.copy(isTestingTelegram = false, error = e.message ?: "خطا در ذخیره یا تست ربات تلگرام")
                }
            }
        }
    }
}
