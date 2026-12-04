package com.example

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.domain.model.ServerModeChoice
import com.example.ui.components.ProfileInfoDialog
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.BulkCommentSearchScreen
import com.example.ui.screens.ConnectScreen
import com.example.ui.screens.DmQueueScreen
import com.example.ui.screens.ExtractScreen
import com.example.ui.screens.ExtractedPostsScreen
import com.example.ui.screens.HashtagMonitorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.InfoGatherScreen
import com.example.ui.screens.InstagramAuthScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.ProfileLookupScreen
import com.example.ui.screens.ResultsTableScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.ServerModeScreen
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.InstaCommentTheme
import com.example.ui.viewmodel.AutomationUiEvent
import com.example.ui.viewmodel.AutomationViewModel
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.UiEvent
import com.example.util.AppLogger
import com.example.util.AppNotifier
import com.example.util.LogLevel

object AppRoutes {
    const val ROUTE_HOME = "home"
    const val ROUTE_EXTRACT = "extract"
    const val ROUTE_RESULTS = "results"
    const val ROUTE_SEARCH = "search"
    const val ROUTE_BULK_COMMENT_SEARCH = "bulk_comment_search"
    const val ROUTE_SERVER_MODE = "server_mode"
    const val ROUTE_ACCOUNTS = "accounts"
    const val ROUTE_PROFILE_LOOKUP = "profile_lookup"
    const val ROUTE_INFO_GATHER = "info_gather"
    const val ROUTE_DM_QUEUE = "dm_queue"
    const val ROUTE_HASHTAG_MONITOR = "hashtag_monitor"
    const val ROUTE_EXTRACTED_POSTS = "extracted_posts"
    const val ROUTE_LOGS = "logs"
}

private sealed interface AccountAuthOverlay {
    data object AddNew : AccountAuthOverlay
    data class UpdateExisting(val userId: String) : AccountAuthOverlay
}

class MainActivity : ComponentActivity() {
    private var pendingBatchId by mutableStateOf<String?>(null)
    private var pendingOpenDmQueue by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            InstaCommentTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    InstaCommentRoot(
                        pendingOpenBatchId = pendingBatchId,
                        pendingOpenDmQueue = pendingOpenDmQueue,
                        onConsumeNotificationNavigation = {
                            pendingBatchId = null
                            pendingOpenDmQueue = false
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val batchId = intent?.getStringExtra(AppNotifier.EXTRA_OPEN_BATCH_ID)
        if (!batchId.isNullOrBlank()) {
            pendingBatchId = batchId
        }
        if (intent?.getBooleanExtra(AppNotifier.EXTRA_OPEN_DM_QUEUE, false) == true) {
            pendingOpenDmQueue = true
        }
    }
}

@Composable
fun InstaCommentRoot(
    pendingOpenBatchId: String? = null,
    pendingOpenDmQueue: Boolean = false,
    onConsumeNotificationNavigation: () -> Unit = {},
    viewModel: MainViewModel = viewModel(),
    automationViewModel: AutomationViewModel = viewModel(),
) {
    val isSessionInitialized by viewModel.isSessionInitialized.collectAsStateWithLifecycle()
    val serverConfig by viewModel.serverConfig.collectAsStateWithLifecycle()
    val serverStatus by viewModel.serverStatus.collectAsStateWithLifecycle()
    val account by viewModel.accountState.collectAsStateWithLifecycle()
    val savedAccounts by viewModel.savedAccounts.collectAsStateWithLifecycle()
    val isVerifyingLogin by viewModel.isVerifyingLogin.collectAsStateWithLifecycle()
    val refreshingAccountUserId by viewModel.refreshingAccountUserId.collectAsStateWithLifecycle()
    val loginError by viewModel.loginError.collectAsStateWithLifecycle()
    val recentBatches by viewModel.recentBatches.collectAsStateWithLifecycle()
    val extractState by viewModel.extractState.collectAsStateWithLifecycle()
    val resultsState by viewModel.resultsState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val bulkSearchState by viewModel.bulkSearchState.collectAsStateWithLifecycle()
    val profileLookupState by viewModel.profileLookupState.collectAsStateWithLifecycle()
    val profileSheetState by viewModel.profileSheetState.collectAsStateWithLifecycle()
    val infoGatherState by viewModel.infoGatherState.collectAsStateWithLifecycle()

    val dmUiState by automationViewModel.dmUiState.collectAsStateWithLifecycle()
    val dmPartners by automationViewModel.dmPartners.collectAsStateWithLifecycle()
    val queueItems by automationViewModel.queueItems.collectAsStateWithLifecycle()
    val hashtagUiState by automationViewModel.hashtagUiState.collectAsStateWithLifecycle()
    val monitoredHashtags by automationViewModel.monitoredHashtags.collectAsStateWithLifecycle()
    val hashtagPosts by automationViewModel.hashtagPosts.collectAsStateWithLifecycle()
    val logEntries by AppLogger.entries.collectAsStateWithLifecycle()
    val logErrorCount = remember(logEntries) {
        logEntries.count { it.level == LogLevel.ERROR }
    }

    val loadedServerConfig = serverConfig
    if (!isSessionInitialized || loadedServerConfig == null) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = CoralPrimary)
        }
        return
    }

    if (!loadedServerConfig.hasChosenMode || loadedServerConfig.modeChoice == ServerModeChoice.UNDECIDED) {
        ServerModeScreen(
            initialConfig = loadedServerConfig,
            status = serverStatus,
            allowBackDismiss = false,
            onSelectDirectMode = { viewModel.selectDirectServerMode() },
            onSetupPersonalServer = { host, port, user, pass ->
                viewModel.setupAndConnectPersonalServer(host, port, user, pass)
            },
            onDismiss = {},
        )
        return
    }

    val activeAccount = account
    if (activeAccount == null) {
        var showInAppAuthScreen by remember { mutableStateOf(false) }
        var openSessionDialog by remember { mutableStateOf(false) }
        var showPreLoginLogs by remember { mutableStateOf(false) }
        var showPreLoginServerMode by remember { mutableStateOf(false) }

        if (showPreLoginServerMode) {
            ServerModeScreen(
                initialConfig = loadedServerConfig,
                status = serverStatus,
                allowBackDismiss = true,
                onSelectDirectMode = {
                    viewModel.selectDirectServerMode {
                        showPreLoginServerMode = false
                    }
                },
                onSetupPersonalServer = { host, port, user, pass ->
                    viewModel.setupAndConnectPersonalServer(host, port, user, pass) {
                        showPreLoginServerMode = false
                    }
                },
                onDismiss = { showPreLoginServerMode = false },
            )
        } else if (showPreLoginLogs) {
            LogsScreen(onNavigateBack = { showPreLoginLogs = false })
        } else if (showInAppAuthScreen) {
            InstagramAuthScreen(
                isVerifying = isVerifyingLogin,
                loginError = loginError,
                clearCookiesOnStart = false,
                onClearError = { viewModel.clearLoginError() },
                onBack = {
                    viewModel.clearLoginError()
                    showInAppAuthScreen = false
                },
                onSwitchToSessionId = {
                    viewModel.clearLoginError()
                    showInAppAuthScreen = false
                    openSessionDialog = true
                },
                onCookiesCaptured = { cookieHeader, csrfToken, dsUserId, userAgent, webViewHint ->
                    viewModel.onInstagramCookiesCaptured(
                        cookieHeader = cookieHeader,
                        csrfToken = csrfToken,
                        dsUserId = dsUserId,
                        userAgent = userAgent,
                        webViewHint = webViewHint,
                        onSuccess = { showInAppAuthScreen = false },
                    )
                },
            )
        } else {
            ConnectScreen(
                isVerifying = isVerifyingLogin,
                loginError = loginError,
                openSessionDialogInitially = openSessionDialog,
                serverConfig = loadedServerConfig,
                serverStatus = serverStatus,
                onOpenServerMode = { showPreLoginServerMode = true },
                onOpenInAppAuth = {
                    openSessionDialog = false
                    showInAppAuthScreen = true
                },
                onConnectWithSessionIdOrCookie = { rawInput ->
                    openSessionDialog = false
                    viewModel.connectWithSessionIdOrCookie(rawInput)
                },
                onClearError = {
                    openSessionDialog = false
                    viewModel.clearLoginError()
                },
                onOpenLogs = { showPreLoginLogs = true },
            )
        }
        return
    }

    val navController = rememberNavController()
    val context = LocalContext.current
    var accountAuthOverlay by remember { mutableStateOf<AccountAuthOverlay?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.NavigateToResults -> {
                    navController.navigate("${AppRoutes.ROUTE_RESULTS}/${event.batchId}") {
                        popUpTo(AppRoutes.ROUTE_HOME)
                    }
                }
                is UiEvent.ShowMessage -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
                UiEvent.RequireReconnect -> {
                    viewModel.disconnectAccount()
                }
            }
        }
    }

    LaunchedEffect(automationViewModel) {
        automationViewModel.events.collect { event ->
            when (event) {
                is AutomationUiEvent.ShowMessage -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
                is AutomationUiEvent.OpenBatchResults -> {
                    navController.navigate("${AppRoutes.ROUTE_RESULTS}/${event.batchId}")
                }
            }
        }
    }

    LaunchedEffect(pendingOpenBatchId, pendingOpenDmQueue) {
        if (!pendingOpenBatchId.isNullOrBlank()) {
            navController.navigate("${AppRoutes.ROUTE_RESULTS}/$pendingOpenBatchId") {
                launchSingleTop = true
            }
            onConsumeNotificationNavigation()
        } else if (pendingOpenDmQueue) {
            navController.navigate(AppRoutes.ROUTE_DM_QUEUE) {
                launchSingleTop = true
            }
            onConsumeNotificationNavigation()
        }
    }

    val currentOverlay = accountAuthOverlay
    if (currentOverlay != null) {
        val replaceUserId = (currentOverlay as? AccountAuthOverlay.UpdateExisting)?.userId
        InstagramAuthScreen(
            isVerifying = isVerifyingLogin,
            loginError = loginError,
            clearCookiesOnStart = true,
            onClearError = { viewModel.clearLoginError() },
            onBack = {
                viewModel.clearLoginError()
                accountAuthOverlay = null
            },
            onSwitchToSessionId = {
                viewModel.clearLoginError()
                accountAuthOverlay = null
            },
            onCookiesCaptured = { cookieHeader, csrfToken, dsUserId, userAgent, webViewHint ->
                viewModel.onInstagramCookiesCaptured(
                    cookieHeader = cookieHeader,
                    csrfToken = csrfToken,
                    dsUserId = dsUserId,
                    userAgent = userAgent,
                    webViewHint = webViewHint,
                    replaceUserId = replaceUserId,
                    onSuccess = {
                        accountAuthOverlay = null
                        Toast.makeText(context, "حساب کاربری با موفقیت ثبت شد", Toast.LENGTH_SHORT).show()
                    },
                )
            },
        )
        return
    }

    NavHost(
        navController = navController,
        startDestination = AppRoutes.ROUTE_HOME,
    ) {
        composable(AppRoutes.ROUTE_HOME) {
            HomeScreen(
                account = activeAccount,
                accountCount = savedAccounts.size,
                recentBatches = recentBatches,
                logErrorCount = logErrorCount,
                serverConfig = loadedServerConfig,
                serverStatus = serverStatus,
                onOpenExtract = {
                    viewModel.resetExtractFlow()
                    navController.navigate(AppRoutes.ROUTE_EXTRACT)
                },
                onOpenSearch = {
                    navController.navigate(AppRoutes.ROUTE_SEARCH)
                },
                onOpenBulkCommentSearch = {
                    navController.navigate(AppRoutes.ROUTE_BULK_COMMENT_SEARCH)
                },
                onOpenProfileLookup = {
                    navController.navigate(AppRoutes.ROUTE_PROFILE_LOOKUP)
                },
                onOpenInfoGather = {
                    navController.navigate(AppRoutes.ROUTE_INFO_GATHER)
                },
                onOpenDmQueue = {
                    navController.navigate(AppRoutes.ROUTE_DM_QUEUE)
                },
                onOpenHashtagMonitor = {
                    navController.navigate(AppRoutes.ROUTE_HASHTAG_MONITOR)
                },
                onOpenExtractedPosts = {
                    navController.navigate(AppRoutes.ROUTE_EXTRACTED_POSTS)
                },
                onOpenServerMode = {
                    navController.navigate(AppRoutes.ROUTE_SERVER_MODE)
                },
                onOpenAccounts = {
                    viewModel.clearLoginError()
                    navController.navigate(AppRoutes.ROUTE_ACCOUNTS)
                },
                onOpenLogs = {
                    navController.navigate(AppRoutes.ROUTE_LOGS)
                },
                onOpenBatch = { batchId ->
                    navController.navigate("${AppRoutes.ROUTE_RESULTS}/$batchId")
                },
                onDeleteBatch = viewModel::deleteBatch,
                onDisconnect = viewModel::disconnectAccount,
            )
        }

        composable(AppRoutes.ROUTE_ACCOUNTS) {
            AccountsScreen(
                accounts = savedAccounts,
                activeUserId = activeAccount.userId,
                isVerifying = isVerifyingLogin,
                refreshingUserId = refreshingAccountUserId,
                loginError = loginError,
                onClearError = viewModel::clearLoginError,
                onAddAccountViaWebView = {
                    accountAuthOverlay = AccountAuthOverlay.AddNew
                },
                onAddAccountViaSessionId = { raw ->
                    viewModel.connectWithSessionIdOrCookie(rawInput = raw) {
                        Toast.makeText(context, "حساب جدید با موفقیت اضافه شد", Toast.LENGTH_SHORT).show()
                    }
                },
                onSelectActive = viewModel::selectActiveAccount,
                onAutoRefreshSession = viewModel::autoRefreshAccountSession,
                onUpdateSessionViaWebView = { acc ->
                    accountAuthOverlay = AccountAuthOverlay.UpdateExisting(acc.userId)
                },
                onUpdateSessionViaInput = { targetUserId, rawSession ->
                    viewModel.connectWithSessionIdOrCookie(
                        rawInput = rawSession,
                        replaceUserId = targetUserId,
                    ) {
                        Toast.makeText(context, "سشن آیدی حساب به‌روزرسانی شد", Toast.LENGTH_SHORT).show()
                    }
                },
                onDeleteAccount = viewModel::deleteSavedAccount,
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_EXTRACT) {
            ExtractScreen(
                state = extractState,
                onUrlChange = viewModel::updateUrlInput,
                onContinueUrl = viewModel::validateAndProceedUrl,
                onSelectMode = viewModel::startExtraction,
                onBackToUrl = viewModel::backToUrlStep,
                onStopAndShowPartial = viewModel::stopAndShowPartialResults,
                onRetry = {
                    extractState.selectedType?.let { viewModel.startExtraction(it) }
                },
                onReconnect = viewModel::disconnectAccount,
                onInspectProfile = viewModel::inspectProfile,
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(
            route = "${AppRoutes.ROUTE_RESULTS}/{batchId}",
            arguments = listOf(navArgument("batchId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val batchId = backStackEntry.arguments?.getString("batchId").orEmpty()
            LaunchedEffect(batchId) {
                if (batchId.isNotBlank()) {
                    viewModel.loadBatchById(batchId)
                }
            }
            ResultsTableScreen(
                state = resultsState,
                onFilterChange = viewModel::updateResultsFilter,
                onKindFilterChange = viewModel::updateKindFilter,
                onSortChange = viewModel::updateSortOrder,
                onViewModeChange = viewModel::updateViewMode,
                onToggleParentCollapsed = viewModel::toggleParentCollapsed,
                onInspectInSearch = { url ->
                    navController.navigate(AppRoutes.ROUTE_SEARCH)
                    viewModel.performSearch(url)
                },
                onInspectProfile = viewModel::inspectProfile,
                onRefreshMedia = viewModel::refreshPostMetadataForBatch,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_SEARCH) {
            SearchScreen(
                state = searchState,
                onQueryChange = viewModel::updateSearchQuery,
                onSearchSubmit = viewModel::performSearch,
                onInspectProfile = viewModel::inspectProfile,
                onOpenBatch = { batchId ->
                    navController.navigate("${AppRoutes.ROUTE_RESULTS}/$batchId")
                },
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_PROFILE_LOOKUP) {
            ProfileLookupScreen(
                state = profileLookupState,
                onQueryChange = viewModel::updateProfileLookupQuery,
                onSubmit = viewModel::submitProfileLookup,
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_INFO_GATHER) {
            InfoGatherScreen(
                state = infoGatherState,
                onQueryChange = viewModel::updateInfoGatherQuery,
                onExtraScopesChange = viewModel::updateInfoGatherExtraScopes,
                onFilterChange = viewModel::updateInfoGatherFilter,
                onStartGather = { viewModel.startInfoGather() },
                onStopGather = viewModel::stopInfoGather,
                onInspectProfile = viewModel::inspectProfile,
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_DM_QUEUE) {
            DmQueueScreen(
                state = dmUiState,
                partners = dmPartners,
                queueItems = queueItems,
                onUsernamesChange = automationViewModel::updateDmUsernamesInput,
                onPairSubmit = automationViewModel::pairUsernamesFromInput,
                onConfirmPartner = automationViewModel::confirmPartnerVerified,
                onResendCode = automationViewModel::resendPairingCode,
                onResendWelcomeDm = automationViewModel::resendWelcomeConfirmationDm,
                onDeletePartner = automationViewModel::deletePartner,
                onScanInbox = { automationViewModel.scanDmInboxAndEnqueue(autoStartQueue = true) },
                onManualPostUrlChange = automationViewModel::updateManualQueueUrl,
                onManualEnqueue = automationViewModel::enqueueManualPostUrl,
                onSelectExtractionType = automationViewModel::updateQueueExtractionType,
                onStartQueue = automationViewModel::startQueueProcessing,
                onPauseQueue = automationViewModel::pauseQueueProcessing,
                onRetryItem = automationViewModel::retryQueueItem,
                onDeleteQueueItem = automationViewModel::deleteQueueItem,
                onClearCompleted = automationViewModel::clearCompletedQueueItems,
                onOpenBatchResults = { batchId ->
                    navController.navigate("${AppRoutes.ROUTE_RESULTS}/$batchId")
                },
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_HASHTAG_MONITOR) {
            HashtagMonitorScreen(
                state = hashtagUiState,
                monitoredTags = monitoredHashtags,
                discoveredPosts = hashtagPosts,
                onSearchInputChange = automationViewModel::updateHashtagSearchInput,
                onSearchPreview = automationViewModel::searchHashtagPreview,
                onConfirmMonitorTag = automationViewModel::confirmAndMonitorPreviewTag,
                onOpenRss = automationViewModel::openRssForTag,
                onCloseRss = automationViewModel::closeRssPreview,
                onToggleActive = automationViewModel::toggleHashtagActive,
                onDeleteTag = automationViewModel::deleteMonitoredHashtag,
                onRefreshNow = automationViewModel::refreshMonitoredHashtagsNow,
                onRefreshAmountChange = automationViewModel::updateRefreshAmountInput,
                onRefreshUnitChange = automationViewModel::updateRefreshUnit,
                onApplyRefreshConfig = automationViewModel::applyRefreshConfig,
                onTelegramTokenChange = { automationViewModel.updateTelegramFields(token = it) },
                onTelegramChatIdChange = { automationViewModel.updateTelegramFields(chatId = it) },
                onTelegramEnabledChange = { automationViewModel.updateTelegramFields(enabled = it) },
                onSaveAndTestTelegram = automationViewModel::saveAndTestTelegram,
                onInspectOwner = viewModel::inspectProfile,
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_EXTRACTED_POSTS) {
            ExtractedPostsScreen(
                batches = recentBatches,
                onOpenBatchResults = { batchId ->
                    navController.navigate("${AppRoutes.ROUTE_RESULTS}/$batchId")
                },
                onDeleteBatch = viewModel::deleteBatch,
                onRefreshMedia = viewModel::refreshPostMetadataForBatch,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_BULK_COMMENT_SEARCH) {
            BulkCommentSearchScreen(
                state = bulkSearchState,
                onLinksInputChange = viewModel::updateBulkLinksInput,
                onTargetUserInputChange = viewModel::updateBulkTargetInput,
                onIncludeLikesChange = viewModel::updateBulkIncludeLikes,
                onOnlyShowMatchedChange = viewModel::updateBulkOnlyShowMatched,
                onStartSearch = viewModel::startBulkCommentSearch,
                onStopSearch = viewModel::stopBulkCommentSearch,
                onExtractPost = { postUrl ->
                    viewModel.prefillExtractUrl(postUrl)
                    navController.navigate(AppRoutes.ROUTE_EXTRACT)
                },
                onInspectProfile = viewModel::inspectProfile,
                onOpenLogs = { navController.navigate(AppRoutes.ROUTE_LOGS) },
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_SERVER_MODE) {
            ServerModeScreen(
                initialConfig = loadedServerConfig,
                status = serverStatus,
                allowBackDismiss = true,
                onSelectDirectMode = {
                    viewModel.selectDirectServerMode {
                        navController.popBackStack()
                    }
                },
                onSetupPersonalServer = { host, port, user, pass ->
                    viewModel.setupAndConnectPersonalServer(host, port, user, pass) {
                        navController.popBackStack()
                    }
                },
                onDismiss = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_LOGS) {
            LogsScreen(onNavigateBack = { navController.popBackStack() })
        }
    }

    ProfileInfoDialog(
        state = profileSheetState,
        onDismiss = viewModel::dismissProfileSheet,
    )
}
