package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.remote.InstagramApiClient
import com.example.data.remote.WebViewUserHint
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.util.AppLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private const val DESKTOP_CHROME_UA = InstagramApiClient.WEB_DESKTOP_USER_AGENT

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InstagramAuthScreen(
    isVerifying: Boolean,
    loginError: String?,
    clearCookiesOnStart: Boolean = false,
    onClearError: () -> Unit,
    onBack: () -> Unit,
    onSwitchToSessionId: () -> Unit,
    onCookiesCaptured: (
        cookieHeader: String,
        csrfToken: String,
        dsUserId: String,
        userAgent: String,
        webViewHint: WebViewUserHint?,
    ) -> Unit,
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var pageProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var desktopMode by remember { mutableStateOf(true) }
    var isCollectingConfirm by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadErrorText by remember { mutableStateOf<String?>(null) }
    var inlineWarningText by remember { mutableStateOf<String?>(null) }
    var showSlowWarning by remember { mutableStateOf(false) }
    var hasDetectedSession by remember { mutableStateOf(false) }

    val activeBusy = isVerifying || isCollectingConfirm

    fun refreshSessionIndicatorOnly() {
        val cookies = readMergedInstagramCookies()
        hasDetectedSession = !cookies["sessionid"].isNullOrBlank()
    }

    fun copySessionIdToClipboard(sessionId: String) {
        runCatching {
            val clipboardManager =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Instagram Session ID", sessionId)
            clipboardManager.setPrimaryClip(clip)
            Toast.makeText(
                context,
                "سشن آیدی در کلیپ‌بورد ذخیره شد",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun confirmAndFinishLogin() {
        if (activeBusy) return
        onClearError()
        inlineWarningText = null

        coroutineScope.launch {
            isCollectingConfirm = true
            try {
                val cm = CookieManager.getInstance()
                cm.flush()

                // Probe live page state (document.cookie + DOM/viewer info) from the active WebView
                val domProbe = webViewRef?.let { wv ->
                    probeWebViewSessionState(wv)
                }

                val cookies = readMergedInstagramCookies(extraDocumentCookie = domProbe?.documentCookie)
                val sessionId = cookies["sessionid"].orEmpty()
                if (sessionId.isBlank()) {
                    inlineWarningText =
                        "هنوز ورود کامل نشده است. لطفاً ورود و تأیید دو مرحله‌ای را تمام کنید و سپس دکمه «تأیید» را بزنید."
                    return@launch
                }

                // Copy sessionid to clipboard right as the user confirms login
                copySessionIdToClipboard(sessionId)

                val cookieHeader = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                val csrfToken = cookies["csrftoken"].orEmpty()
                val dsUserId = cookies["ds_user_id"].orEmpty()
                val activeUa = webViewRef?.settings?.userAgentString?.takeIf { it.isNotBlank() }
                    ?: if (desktopMode) DESKTOP_CHROME_UA else MOBILE_CHROME_UA

                AppLogger.info(
                    "Auth",
                    "کوکی‌های ورود WebView دریافت شد",
                    "keys=${cookies.keys.joinToString(",")}, hasUserHint=${domProbe?.userHint != null}, hasClaim=${!domProbe?.userHint?.wwwClaim.isNullOrBlank()}",
                )

                onCookiesCaptured(
                    cookieHeader,
                    csrfToken,
                    dsUserId,
                    activeUa,
                    domProbe?.userHint,
                )
            } finally {
                isCollectingConfirm = false
            }
        }
    }

    // Passively update UI status badge only — NEVER auto-close or auto-exit this screen.
    LaunchedEffect(Unit) {
        while (true) {
            refreshSessionIndicatorOnly()
            delay(1500L)
        }
    }

    LaunchedEffect(isLoading) {
        if (isLoading) {
            showSlowWarning = false
            delay(10000L)
            if (isLoading) {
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
            .navigationBarsPadding()
            .imePadding(),
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "ورود به اینستاگرام",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = if (hasDetectedSession) {
                            "ورود شناسایی شد • پس از اتمام مراحل، «تأیید» را بزنید"
                        } else {
                            "تا زدن دکمه «تأیید» در همین صفحه می‌مانید"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasDetectedSession) {
                            EmeraldConnected
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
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
                        inlineWarningText = null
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
                        inlineWarningText = null
                        webViewRef?.reload()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "بارگذاری مجدد",
                    )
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

        val bannerError = loginError ?: inlineWarningText ?: loadErrorText
        AnimatedVisibility(visible = bannerError != null || showSlowWarning) {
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
                        text = bannerError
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
                factory = { ctx ->
                    WebView(ctx).apply {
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
                                refreshSessionIndicatorOnly()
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

                        if (clearCookiesOnStart) {
                            cookieManager.removeAllCookies {
                                cookieManager.flush()
                                post {
                                    loadUrl("https://www.instagram.com/accounts/login/")
                                }
                            }
                        } else {
                            loadUrl("https://www.instagram.com/accounts/login/")
                        }
                    }
                },
            )
        }

        Surface(
            tonalElevation = 8.dp,
            shadowElevation = 10.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (hasDetectedSession) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.ContentCopy
                        },
                        contentDescription = null,
                        tint = if (hasDetectedSession) {
                            EmeraldConnected
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (hasDetectedSession) {
                            "نشست اینستاگرام آماده است! هر زمان دو مرحله‌ای را تمام کردید «تأیید» را بزنید تا سشن آیدی کپی و وارد برنامه شوید."
                        } else {
                            "پس از ورود کامل و تأیید دو مرحله‌ای، دکمه «تأیید» زیر را بزنید تا سشن آیدی در کلیپ‌بورد ذخیره شود."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasDetectedSession) {
                            EmeraldConnected
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Button(
                    onClick = { confirmAndFinishLogin() },
                    enabled = !activeBusy,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasDetectedSession) EmeraldConnected else CoralPrimary,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("verify_login_button"),
                ) {
                    if (activeBusy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "در حال تأیید حساب و کپی سشن آیدی…",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "تأیید و ذخیره سشن آیدی",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

private data class WebViewProbeResult(
    val documentCookie: String,
    val userHint: WebViewUserHint?,
)

private suspend fun probeWebViewSessionState(webView: WebView): WebViewProbeResult? {
    val script = """
        (function() {
            try {
                var out = { cookie: document.cookie || '', username: '', userId: '', fullName: '', pic: '', wwwClaim: '' };
                try {
                    out.wwwClaim = window.localStorage.getItem('www-claim-v2') || window.sessionStorage.getItem('www-claim-v2') || '';
                } catch (_ignored) {}
                var html = document.documentElement ? document.documentElement.innerHTML : '';
                var viewerMatch = html.match(/"viewerId":"(\d+)"/) || html.match(/"actorID":"(\d+)"/);
                if (viewerMatch) out.userId = viewerMatch[1];
                var pvIdx = html.indexOf('PolarisViewer');
                var slice = pvIdx >= 0 ? html.slice(pvIdx, pvIdx + 900) : html.slice(0, 4000);
                var uMatch = slice.match(/"username":"([A-Za-z0-9._]+)"/);
                if (uMatch) out.username = uMatch[1];
                var fMatch = slice.match(/"full_name":"([^"]*)"/);
                if (fMatch) out.fullName = fMatch[1];
                var pMatch = slice.match(/"profile_pic_url":"([^"]+)"/);
                if (pMatch) out.pic = pMatch[1].replace(/\\\//g, '/');
                return JSON.stringify(out);
            } catch (e) {
                return '{}';
            }
        })();
    """.trimIndent()

    return withTimeoutOrNull(1800L) {
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(script) { rawResult ->
                if (!cont.isActive) return@evaluateJavascript
                val parsed = runCatching {
                    val unwrapped = JSONTokener(rawResult ?: "{}").nextValue()
                    val jsonStr = unwrapped as? String ?: rawResult ?: "{}"
                    val json = JSONObject(jsonStr)
                    val cookie = json.optString("cookie")
                    val username = json.optString("username")
                    val userId = json.optString("userId")
                    val fullName = json.optString("fullName")
                    val pic = json.optString("pic")
                    val wwwClaim = json.optString("wwwClaim")
                    val hint = if (username.isNotBlank() || userId.isNotBlank() || wwwClaim.isNotBlank()) {
                        WebViewUserHint(
                            userId = userId,
                            username = username,
                            fullName = fullName,
                            profilePicUrl = pic,
                            wwwClaim = wwwClaim,
                        )
                    } else {
                        null
                    }
                    WebViewProbeResult(documentCookie = cookie, userHint = hint)
                }.getOrNull()
                cont.resume(parsed)
            }
        }
    }
}

private fun readMergedInstagramCookies(
    extraDocumentCookie: String? = null,
): Map<String, String> {
    val cm = CookieManager.getInstance()
    val urls = listOf(
        "https://www.instagram.com",
        "https://www.instagram.com/accounts/login/",
        "https://instagram.com",
        "https://i.instagram.com",
        "https://m.instagram.com",
    )
    val merged = linkedMapOf<String, String>()
    for (url in urls) {
        mergeCookieStringInto(cm.getCookie(url).orEmpty(), merged)
    }
    if (!extraDocumentCookie.isNullOrBlank()) {
        mergeCookieStringInto(extraDocumentCookie, merged)
    }
    return merged
}

private fun mergeCookieStringInto(raw: String, target: MutableMap<String, String>) {
    if (raw.isBlank()) return
    raw.split(";").forEach { part ->
        val trimmed = part.trim()
        val idx = trimmed.indexOf('=')
        if (idx > 0) {
            val key = trimmed.substring(0, idx).trim()
            val value = trimmed.substring(idx + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty() && !target.containsKey(key)) {
                target[key] = value
            }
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
