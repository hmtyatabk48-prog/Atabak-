package com.example.ui.viewmodel

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ExtractionHistoryRepository
import com.example.data.local.SessionRepository
import com.example.data.remote.InstagramApiClient
import com.example.data.remote.InstagramSessionExpiredException
import com.example.data.remote.WebViewUserHint
import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionType
import com.example.domain.model.InstagramAccount
import com.example.domain.model.ParsedInstagramUrl
import com.example.domain.model.SearchCommentResult
import com.example.util.InstagramUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class ExtractStep {
    ENTER_URL,
    CHOOSE_MODE,
    LOADING,
}

enum class ResultViewMode(val labelFa: String) {
    TABLE("نمای جدولی"),
    TREE_CARDS("نمای درختی"),
}

enum class ResultSortOrder(val labelFa: String) {
    DEFAULT_NESTED("ترتیب درختی"),
    MOST_LIKED("بیشترین لایک"),
    NEWEST("جدیدترین"),
    MOST_REPLIES("بیشترین پاسخ"),
}

data class ExtractUiState(
    val urlInput: String = "",
    val urlError: String? = null,
    val parsedUrl: ParsedInstagramUrl? = null,
    val step: ExtractStep = ExtractStep.ENTER_URL,
    val selectedType: ExtractionType? = null,
    val progress: ExtractionProgress = ExtractionProgress(
        phaseTitle = "آماده‌سازی استخراج",
        detailText = "در حال اتصال به سرور اینستاگرام…",
    ),
    val extractionError: String? = null,
    val sessionExpired: Boolean = false,
    val hasPartialItems: Boolean = false,
)

data class ResultsUiState(
    val batch: ExtractionBatch? = null,
    val displayedItems: List<ExtractedRecord> = emptyList(),
    val isLoading: Boolean = false,
    val filterQuery: String = "",
    val kindFilter: ExtractedItemKind? = null,
    val sortOrder: ResultSortOrder = ResultSortOrder.DEFAULT_NESTED,
    val viewMode: ResultViewMode = ResultViewMode.TABLE,
    val collapsedParentIds: Set<String> = emptySet(),
)

data class SearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val error: String? = null,
    val result: SearchCommentResult? = null,
    val recentQueries: List<String> = emptyList(),
)

sealed interface UiEvent {
    data class NavigateToResults(val batchId: String) : UiEvent
    data class ShowMessage(val message: String) : UiEvent
    data object RequireReconnect : UiEvent
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionRepository = SessionRepository(application)
    private val historyRepository = ExtractionHistoryRepository(
        AppDatabase.getInstance(application).extractionDao(),
    )
    private val apiClient = InstagramApiClient()

    private val _isSessionInitialized = MutableStateFlow(false)
    val isSessionInitialized: StateFlow<Boolean> = _isSessionInitialized.asStateFlow()

    private val accountsStoreState = sessionRepository.accountsStateFlow
        .map { store ->
            _isSessionInitialized.value = true
            store
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = com.example.data.local.AccountsStoreState(),
        )

    val savedAccounts: StateFlow<List<InstagramAccount>> = accountsStoreState
        .map { it.accounts }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    val accountState: StateFlow<InstagramAccount?> = accountsStoreState
        .map { it.activeAccount }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    val recentBatches: StateFlow<List<ExtractionBatch>> = historyRepository.recentBatches
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    private val _isVerifyingLogin = MutableStateFlow(false)
    val isVerifyingLogin: StateFlow<Boolean> = _isVerifyingLogin.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _extractState = MutableStateFlow(ExtractUiState())
    val extractState: StateFlow<ExtractUiState> = _extractState.asStateFlow()

    private val _resultsState = MutableStateFlow(ResultsUiState())
    val resultsState: StateFlow<ResultsUiState> = _resultsState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var extractionJob: Job? = null
    private var filterJob: Job? = null
    @Volatile
    private var latestSnapshot: List<ExtractedRecord> = emptyList()

    fun clearLoginError() {
        _loginError.value = null
    }

    fun onInstagramCookiesCaptured(
        cookieHeader: String,
        csrfToken: String,
        dsUserId: String,
        userAgent: String = InstagramApiClient.WEB_DESKTOP_USER_AGENT,
        webViewHint: WebViewUserHint? = null,
        replaceUserId: String? = null,
        onSuccess: () -> Unit,
    ) {
        if (_isVerifyingLogin.value) return
        viewModelScope.launch {
            _isVerifyingLogin.value = true
            _loginError.value = null
            try {
                val account = apiClient.verifySession(
                    cookieHeader = cookieHeader,
                    csrfToken = csrfToken,
                    dsUserId = dsUserId,
                    userAgent = userAgent,
                    webViewHint = webViewHint,
                )
                sessionRepository.saveOrUpdateAccount(
                    account = account,
                    replaceUserId = replaceUserId,
                    setAsActive = true,
                )
                onSuccess()
            } catch (e: Exception) {
                _loginError.value = e.message ?: "خطا در اتصال به حساب اینستاگرام"
            } finally {
                _isVerifyingLogin.value = false
            }
        }
    }

    fun connectWithSessionIdOrCookie(
        rawInput: String,
        replaceUserId: String? = null,
        onSuccess: () -> Unit = {},
    ) {
        if (_isVerifyingLogin.value) return
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            _loginError.value = "لطفاً مقدار Session ID یا کوکی اینستاگرام را وارد کنید."
            return
        }
        viewModelScope.launch {
            _isVerifyingLogin.value = true
            _loginError.value = null
            try {
                val account = apiClient.verifySession(cookieHeader = trimmed)
                sessionRepository.saveOrUpdateAccount(
                    account = account,
                    replaceUserId = replaceUserId,
                    setAsActive = true,
                )
                onSuccess()
            } catch (e: Exception) {
                _loginError.value = e.message ?: "سشن آیدی واردشده معتبر نیست."
            } finally {
                _isVerifyingLogin.value = false
            }
        }
    }

    fun selectActiveAccount(userId: String) {
        viewModelScope.launch {
            sessionRepository.setActiveAccount(userId)
            _events.emit(UiEvent.ShowMessage("حساب فعال تغییر یافت"))
        }
    }

    fun deleteSavedAccount(userId: String) {
        viewModelScope.launch {
            val isDeletingActive = accountState.value?.userId == userId
            if (isDeletingActive) {
                extractionJob?.cancel()
            }
            sessionRepository.deleteAccount(userId)
            _events.emit(UiEvent.ShowMessage("حساب کاربری حذف شد"))
        }
    }

    fun disconnectAccount() {
        extractionJob?.cancel()
        viewModelScope.launch {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
            sessionRepository.clearAccount()
            resetExtractFlow()
        }
    }

    fun updateUrlInput(value: String) {
        _extractState.update {
            it.copy(
                urlInput = value,
                urlError = null,
                extractionError = null,
            )
        }
    }

    fun validateAndProceedUrl() {
        val raw = _extractState.value.urlInput.trim()
        if (raw.isEmpty()) {
            _extractState.update {
                it.copy(urlError = "لطفاً لینک پست یا ریلز اینستاگرام را وارد کنید.")
            }
            return
        }
        val parsed = InstagramUrlParser.parsePostOrCommentUrl(raw)
        if (parsed == null) {
            _extractState.update {
                it.copy(
                    urlError = "لینک واردشده معتبر نیست! نمونه صحیح: https://www.instagram.com/p/DdURPsZsMYj/",
                )
            }
            return
        }
        _extractState.update {
            it.copy(
                parsedUrl = parsed,
                urlError = null,
                extractionError = null,
                step = ExtractStep.CHOOSE_MODE,
            )
        }
    }

    fun backToUrlStep() {
        _extractState.update {
            it.copy(
                step = ExtractStep.ENTER_URL,
                extractionError = null,
                sessionExpired = false,
            )
        }
    }

    fun resetExtractFlow() {
        extractionJob?.cancel()
        latestSnapshot = emptyList()
        _extractState.value = ExtractUiState()
    }

    fun startExtraction(type: ExtractionType) {
        val account = accountState.value
        val parsedUrl = _extractState.value.parsedUrl
        if (account == null) {
            viewModelScope.launch { _events.emit(UiEvent.RequireReconnect) }
            return
        }
        if (parsedUrl == null) {
            _extractState.update { it.copy(step = ExtractStep.ENTER_URL) }
            return
        }

        extractionJob?.cancel()
        latestSnapshot = emptyList()
        _extractState.update {
            it.copy(
                step = ExtractStep.LOADING,
                selectedType = type,
                extractionError = null,
                sessionExpired = false,
                hasPartialItems = false,
                progress = ExtractionProgress(
                    phaseTitle = "شروع استخراج (${type.titleFa})",
                    detailText = "در حال برقراری ارتباط امن با اینستاگرام…",
                ),
            )
        }

        extractionJob = viewModelScope.launch {
            try {
                val batch = apiClient.extractAll(
                    parsedUrl = parsedUrl,
                    extractionType = type,
                    account = account,
                    onProgress = { progress ->
                        _extractState.update { it.copy(progress = progress) }
                    },
                    onSnapshotUpdated = { snapshot ->
                        latestSnapshot = snapshot
                        if (!_extractState.value.hasPartialItems && snapshot.isNotEmpty()) {
                            _extractState.update { it.copy(hasPartialItems = true) }
                        }
                    },
                )
                historyRepository.saveBatch(batch)
                setActiveBatch(batch)
                _extractState.update { it.copy(step = ExtractStep.ENTER_URL, urlInput = "") }
                _events.emit(UiEvent.NavigateToResults(batch.batchId))
            } catch (_: CancellationException) {
                // Handled by stopAndShowPartialResults or flow reset
            } catch (e: InstagramSessionExpiredException) {
                _extractState.update {
                    it.copy(
                        extractionError = e.message ?: "نشست اینستاگرام منقضی شده است.",
                        sessionExpired = true,
                    )
                }
            } catch (e: Exception) {
                _extractState.update {
                    it.copy(
                        extractionError = e.message ?: "خطا در استخراج اطلاعات از اینستاگرام",
                        sessionExpired = false,
                    )
                }
            }
        }
    }

    fun stopAndShowPartialResults() {
        val parsedUrl = _extractState.value.parsedUrl ?: return
        val type = _extractState.value.selectedType ?: ExtractionType.COMMENTS_ONLY
        val snapshot = latestSnapshot
        extractionJob?.cancel()
        if (snapshot.isEmpty()) {
            _extractState.update {
                it.copy(
                    step = ExtractStep.CHOOSE_MODE,
                    extractionError = null,
                )
            }
            return
        }
        viewModelScope.launch {
            val batch = ExtractionBatch(
                batchId = UUID.randomUUID().toString(),
                postUrl = parsedUrl.canonicalPostUrl,
                postType = parsedUrl.postType,
                shortcode = parsedUrl.shortcode,
                mediaId = parsedUrl.mediaId,
                extractionType = type,
                extractedAtMillis = System.currentTimeMillis(),
                totalComments = snapshot.count { it.kind == ExtractedItemKind.COMMENT },
                totalReplies = snapshot.count { it.kind == ExtractedItemKind.REPLY },
                totalPostLikes = snapshot.count { it.kind == ExtractedItemKind.POST_LIKE },
                totalCommentLikes = snapshot.count { it.kind == ExtractedItemKind.COMMENT_LIKE },
                items = snapshot,
            )
            historyRepository.saveBatch(batch)
            setActiveBatch(batch)
            _extractState.update { it.copy(step = ExtractStep.ENTER_URL, urlInput = "") }
            _events.emit(UiEvent.NavigateToResults(batch.batchId))
        }
    }

    fun loadBatchById(batchId: String) {
        val current = _resultsState.value.batch
        if (current != null && current.batchId == batchId && current.items.isNotEmpty()) {
            return
        }
        viewModelScope.launch {
            _resultsState.update { it.copy(isLoading = true) }
            val loaded = withContext(Dispatchers.IO) {
                historyRepository.loadBatchWithItems(batchId)
            }
            if (loaded != null) {
                setActiveBatch(loaded)
            } else {
                _resultsState.update { it.copy(isLoading = false) }
                _events.emit(UiEvent.ShowMessage("اطلاعات این استخراج یافت نشد."))
            }
        }
    }

    fun deleteBatch(batchId: String) {
        viewModelScope.launch {
            historyRepository.deleteBatch(batchId)
        }
    }

    private fun setActiveBatch(batch: ExtractionBatch) {
        filterJob?.cancel()
        _resultsState.value = ResultsUiState(
            batch = batch,
            displayedItems = computeDisplayedItems(
                batch = batch,
                filterQuery = "",
                kindFilter = null,
                sortOrder = ResultSortOrder.DEFAULT_NESTED,
                collapsedParentIds = emptySet(),
            ),
            isLoading = false,
        )
    }

    fun updateResultsFilter(query: String) {
        _resultsState.update { it.copy(filterQuery = query) }
        recomputeResultsAsync()
    }

    fun updateKindFilter(kind: ExtractedItemKind?) {
        _resultsState.update { it.copy(kindFilter = kind) }
        recomputeResultsAsync()
    }

    fun updateSortOrder(order: ResultSortOrder) {
        _resultsState.update { it.copy(sortOrder = order) }
        recomputeResultsAsync()
    }

    fun updateViewMode(mode: ResultViewMode) {
        _resultsState.update { it.copy(viewMode = mode) }
    }

    fun toggleParentCollapsed(parentCommentId: String) {
        _resultsState.update { state ->
            val nextCollapsed = if (parentCommentId in state.collapsedParentIds) {
                state.collapsedParentIds - parentCommentId
            } else {
                state.collapsedParentIds + parentCommentId
            }
            state.copy(collapsedParentIds = nextCollapsed)
        }
        recomputeResultsAsync()
    }

    private fun recomputeResultsAsync() {
        val snapshotState = _resultsState.value
        val batch = snapshotState.batch ?: return
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            val computed = withContext(Dispatchers.Default) {
                computeDisplayedItems(
                    batch = batch,
                    filterQuery = snapshotState.filterQuery,
                    kindFilter = snapshotState.kindFilter,
                    sortOrder = snapshotState.sortOrder,
                    collapsedParentIds = snapshotState.collapsedParentIds,
                )
            }
            _resultsState.update { it.copy(displayedItems = computed) }
        }
    }

    private fun computeDisplayedItems(
        batch: ExtractionBatch,
        filterQuery: String,
        kindFilter: ExtractedItemKind?,
        sortOrder: ResultSortOrder,
        collapsedParentIds: Set<String>,
    ): List<ExtractedRecord> {
        val q = filterQuery.trim().lowercase()
        var list = batch.items

        if (kindFilter != null) {
            list = list.filter { it.kind == kindFilter }
        }

        if (q.isNotEmpty()) {
            list = list.filter { item ->
                item.username.lowercase().contains(q) ||
                    item.fullName.lowercase().contains(q) ||
                    item.text.lowercase().contains(q) ||
                    item.itemId.contains(q) ||
                    item.referenceUrl.lowercase().contains(q)
            }
        }

        if (sortOrder == ResultSortOrder.DEFAULT_NESTED && q.isEmpty() && kindFilter == null) {
            if (collapsedParentIds.isNotEmpty()) {
                list = list.filter { item ->
                    !(item.kind == ExtractedItemKind.REPLY && item.parentCommentId in collapsedParentIds)
                }
            }
            return list
        }

        return when (sortOrder) {
            ResultSortOrder.DEFAULT_NESTED -> list
            ResultSortOrder.MOST_LIKED -> list.sortedByDescending { it.likeCount }
            ResultSortOrder.NEWEST -> list.sortedByDescending { it.createdAtUtc }
            ResultSortOrder.MOST_REPLIES -> list.sortedByDescending { it.replyCount }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchState.update { it.copy(query = query, error = null) }
    }

    fun performSearch(overrideQuery: String? = null) {
        val raw = (overrideQuery ?: _searchState.value.query).trim()
        if (overrideQuery != null) {
            _searchState.update { it.copy(query = raw) }
        }
        if (raw.isEmpty()) {
            _searchState.update {
                it.copy(error = "لطفاً لینک کامل کامنت یا شناسه عددی کامنت را وارد کنید.")
            }
            return
        }

        val parsed = InstagramUrlParser.parsePostOrCommentUrl(raw)
        val targetCommentId = when {
            parsed?.commentId != null -> parsed.commentId
            InstagramUrlParser.isStandaloneCommentId(raw) -> raw
            else -> null
        }

        if (targetCommentId == null) {
            _searchState.update {
                it.copy(
                    error = "فرمت ورودی معتبر نیست! نمونه لینک: https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905 یا شناسه عددی مثل 18116096213055905",
                )
            }
            return
        }

        viewModelScope.launch {
            _searchState.update {
                it.copy(
                    isSearching = true,
                    error = null,
                    result = null,
                    recentQueries = (listOf(raw) + it.recentQueries).distinct().take(6),
                )
            }

            // 1. Check local Room extraction history first for instant match
            val localMatch = withContext(Dispatchers.IO) {
                historyRepository.findLocalComment(targetCommentId)
            }
            if (localMatch != null) {
                _searchState.update { it.copy(isSearching = false, result = localMatch) }
                return@launch
            }

            // 2. If a post shortcode is present in the URL, query Instagram live
            if (parsed != null) {
                val account = accountState.value
                if (account == null) {
                    _searchState.update {
                        it.copy(
                            isSearching = false,
                            error = "برای جستجوی آنلاین در اینستاگرام ابتدا به حساب خود متصل شوید.",
                        )
                    }
                    return@launch
                }
                try {
                    val liveMatch = apiClient.searchCommentLive(parsed, targetCommentId, account)
                    if (liveMatch != null) {
                        _searchState.update { it.copy(isSearching = false, result = liveMatch) }
                    } else {
                        _searchState.update {
                            it.copy(
                                isSearching = false,
                                error = "کامنت با شناسه $targetCommentId در این پست یافت نشد (ممکن است حذف شده یا در صفحه‌های انتهایی باشد).",
                            )
                        }
                    }
                } catch (e: InstagramSessionExpiredException) {
                    _searchState.update {
                        it.copy(
                            isSearching = false,
                            error = e.message ?: "نشست اینستاگرام منقضی شده است.",
                        )
                    }
                } catch (e: Exception) {
                    _searchState.update {
                        it.copy(
                            isSearching = false,
                            error = e.message ?: "خطا در جستجوی کامنت از اینستاگرام",
                        )
                    }
                }
            } else {
                _searchState.update {
                    it.copy(
                        isSearching = false,
                        error = "کامنت با شناسه $targetCommentId در استخراج‌های ذخیره‌شده یافت نشد. برای جستجوی آنلاین در اینستاگرام، لینک کامل کامنت (شامل آدرس پست و /c/شناسه) را وارد کنید.",
                    )
                }
            }
        }
    }
}
