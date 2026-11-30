package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.theme.CoralPrimary
import kotlinx.coroutines.delay

private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private const val DESKTOP_CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InstagramAuthScreen(
    isVerifying: Boolean,
    onBack: () -> Unit,
    onSwitchToSessionId: () -> Unit,
    onCookiesCaptured: (cookieHeader: String, csrfToken: String, dsUserId: String) -> Unit,
) {
    BackHandler { onBack() }

    var pageProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var desktopMode by remember { mutableStateOf(true) }
    var capturedOnce by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadErrorText by remember { mutableStateOf<String?>(null) }
    var showSlowWarning by remember { mutableStateOf(false) }
    var statusTip by remember { mutableStateOf("ورود مستقیم درون‌برنامه‌ای اینستاگرام") }

    fun inspectCookiesAndComplete(forceNotifyMissing: Boolean = false) {
        if (capturedOnce) return
        val cm = CookieManager.getInstance()
        val rawCookies = listOf(
            cm.getCookie("https://www.instagram.com").orEmpty(),
            cm.getCookie("https://instagram.com").orEmpty(),
            cm.getCookie("https://i.instagram.com").orEmpty(),
        ).firstOrNull { it.contains("sessionid=") }.orEmpty()

        if (rawCookies.isNotBlank()) {
            val map = rawCookies.split(";")
                .map { it.trim() }
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx > 0) part.substring(0, idx).trim() to part.substring(idx + 1).trim()
                    else null
                }
                .toMap()

            val sessionId = map["sessionid"].orEmpty()
            val dsUserId = map["ds_user_id"].orEmpty()
            val csrfToken = map["csrftoken"].orEmpty()

            if (sessionId.isNotBlank()) {
                capturedOnce = true
                cm.flush()
                onCookiesCaptured(rawCookies, csrfToken, dsUserId)
                return
            }
        }
        if (forceNotifyMissing) {
            statusTip = "هنوز ورود تکمیل نشده است. پس از لاگین، تأیید خودکار انجام می‌شود."
        }
    }

    LaunchedEffect(Unit) {
        while (!capturedOnce) {
            delay(1000L)
            inspectCookiesAndComplete(forceNotifyMissing = false)
        }
    }

    LaunchedEffect(isLoading) {
        if (isLoading) {
            showSlowWarning = false
            delay(10000L)
            if (isLoading && !capturedOnce) {
                showSlowWarning = true
            }
        } else {
            showSlowWarning = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "اتصال به اینستاگرام",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = statusTip,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("close_webview_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "بازگشت",
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        desktopMode = !desktopMode
                        loadErrorText = null
                        webViewRef?.let { wv ->
                            wv.settings.userAgentString =
                                if (desktopMode) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                            wv.loadUrl("https://www.instagram.com/accounts/login/")
                        }
                    },
                ) {
                    Icon(
                        imageVector = if (desktopMode) Icons.Rounded.Smartphone else Icons.Rounded.Computer,
                        contentDescription = if (desktopMode) "تغییر به نمای موبایل" else "تغییر به نمای دسکتاپ",
                    )
                }
                IconButton(
                    onClick = {
                        loadErrorText = null
                        webViewRef?.reload()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "بارگذاری مجدد",
                    )
                }
                FilledTonalButton(
                    onClick = { inspectCookiesAndComplete(forceNotifyMissing = true) },
                    enabled = !isVerifying,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .testTag("verify_login_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("تأیید", style = MaterialTheme.typography.labelMedium)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        )

        if (isLoading || pageProgress in 1..99) {
            LinearProgressIndicator(
                progress = { (pageProgress.coerceIn(5, 100)) / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = CoralPrimary,
            )
        }

        AnimatedVisibility(visible = loadErrorText != null || showSlowWarning) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = loadErrorText
                            ?: "بارگذاری صفحه کند است؛ در صورت نیاز VPN را بررسی کنید یا با Session ID متصل شوید.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(onClick = onSwitchToSessionId) {
                        Text("اتصال با Session ID")
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        webViewRef = this
                        setBackgroundColor(android.graphics.Color.WHITE)
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)

                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            loadsImagesAutomatically = true
                            blockNetworkImage = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            javaScriptCanOpenWindowsAutomatically = true
                            setSupportMultipleWindows(false)
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = if (desktopMode) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                                if (newProgress >= 95) {
                                    isLoading = false
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val url = request?.url ?: return false
                                return !isAllowedInstagramAuthUri(url)
                            }

                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: Bitmap?,
                            ) {
                                isLoading = true
                                loadErrorText = null
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                inspectCookiesAndComplete(forceNotifyMissing = false)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true) {
                                    isLoading = false
                                    loadErrorText =
                                        "عدم دسترسی به صفحه ورود اینستاگرام (${error?.description ?: "خطای شبکه"}). از روشن بودن اینترنت/VPN مطمئن شوید یا از Session ID استفاده کنید."
                                }
                            }
                        }

                        loadUrl("https://www.instagram.com/accounts/login/")
                    }
                },
            )
        }
    }
}

private fun isAllowedInstagramAuthUri(uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme == "about") return true
    if (scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return host == "instagram.com" ||
        host.endsWith(".instagram.com") ||
        host == "cdninstagram.com" ||
        host.endsWith(".cdninstagram.com") ||
        host == "facebook.com" ||
        host.endsWith(".facebook.com") ||
        host == "meta.com" ||
        host.endsWith(".meta.com") ||
        host.endsWith(".fbcdn.net")
}
