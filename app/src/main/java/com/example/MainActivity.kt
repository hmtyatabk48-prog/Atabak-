package com.example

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
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.ConnectScreen
import com.example.ui.screens.ExtractScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.InstagramAuthScreen
import com.example.ui.screens.ResultsTableScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.InstaCommentTheme
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.UiEvent

object AppRoutes {
    const val ROUTE_HOME = "home"
    const val ROUTE_EXTRACT = "extract"
    const val ROUTE_RESULTS = "results"
    const val ROUTE_SEARCH = "search"
    const val ROUTE_ACCOUNTS = "accounts"
}

private sealed interface AccountAuthOverlay {
    data object AddNew : AccountAuthOverlay
    data class UpdateExisting(val userId: String) : AccountAuthOverlay
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            InstaCommentTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    InstaCommentRoot()
                }
            }
        }
    }
}

@Composable
fun InstaCommentRoot(viewModel: MainViewModel = viewModel()) {
    val isSessionInitialized by viewModel.isSessionInitialized.collectAsStateWithLifecycle()
    val account by viewModel.accountState.collectAsStateWithLifecycle()
    val savedAccounts by viewModel.savedAccounts.collectAsStateWithLifecycle()
    val isVerifyingLogin by viewModel.isVerifyingLogin.collectAsStateWithLifecycle()
    val loginError by viewModel.loginError.collectAsStateWithLifecycle()
    val recentBatches by viewModel.recentBatches.collectAsStateWithLifecycle()
    val extractState by viewModel.extractState.collectAsStateWithLifecycle()
    val resultsState by viewModel.resultsState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()

    if (!isSessionInitialized) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = CoralPrimary)
        }
        return
    }

    val activeAccount = account
    if (activeAccount == null) {
        var showInAppAuthScreen by remember { mutableStateOf(false) }
        var openSessionDialog by remember { mutableStateOf(false) }

        if (showInAppAuthScreen) {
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
                onOpenExtract = {
                    viewModel.resetExtractFlow()
                    navController.navigate(AppRoutes.ROUTE_EXTRACT)
                },
                onOpenSearch = {
                    navController.navigate(AppRoutes.ROUTE_SEARCH)
                },
                onOpenAccounts = {
                    viewModel.clearLoginError()
                    navController.navigate(AppRoutes.ROUTE_ACCOUNTS)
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
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable(AppRoutes.ROUTE_SEARCH) {
            SearchScreen(
                state = searchState,
                onQueryChange = viewModel::updateSearchQuery,
                onSearchSubmit = viewModel::performSearch,
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
