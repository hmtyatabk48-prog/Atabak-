package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.util.AppLogger
import com.example.util.InstagramUrlParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class WebViewFetchResult(
    val status: Int,
    val finalUrl: String,
    val body: String,
    val wwwClaim: String,
    val error: String,
)

data class WebViewPostLink(
    val href: String,
    val imageUrl: String = "",
    val altText: String = "",
)

data class WebViewHtmlSnapshot(
    val finalUrl: String,
    val title: String,
    val ogTitle: String,
    val ogDescription: String,
    val description: String,
    val ogImage: String,
    val ogVideo: String = "",
    val viewerId: String,
    val viewerUsername: String,
    val jsonScripts: List<String>,
    val capturedApiPayloads: List<String> = emptyList(),
    val renderedBodyText: String = "",
    val renderedPostLinks: List<WebViewPostLink> = emptyList(),
    val aboutDialogText: String = "",
)

data class WebViewDmSendResult(
    val sent: Boolean,
    val threadId: String = "",
    val error: String = "",
)

data class WebViewCommentLiker(
    val userId: String = "",
    val username: String,
    val fullName: String = "",
    val profilePicUrl: String = "",
)

data class WebViewCommentLikersResult(
    val users: List<WebViewCommentLiker> = emptyList(),
    val capturedPayloads: List<String> = emptyList(),
)

data class WebViewDmScanResult(
    val capturedPayloads: List<String> = emptyList(),
    val latestInboxSnippet: String = "",
    val latestSnippetByUsername: Map<String, String> = emptyMap(),
    val threadIdByUsername: Map<String, String> = emptyMap(),
    val threadMessagesByThreadId: Map<String, List<String>> = emptyMap(),
    val sharedPostUrlsByThreadId: Map<String, List<String>> = emptyMap(),
    val preApprovalPostUrlsByThreadId: Map<String, List<String>> = emptyMap(),
    val inspectedThreadIds: Set<String> = emptySet(),
    val approvalAnchorFoundByThreadId: Map<String, Boolean> = emptyMap(),
)

/**
 * Executes Instagram HTTP fetch() and full HTML page loads inside an embedded Chromium WebView
 * so requests inherit Chromium's genuine TLS/HTTP2 fingerprint and CookieManager session jar.
 */
class WebViewInstagramBridge private constructor(
    private val appContext: Context,
) {
    private val mutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingFetches = ConcurrentHashMap<String, CompletableDeferred<WebViewFetchResult>>()
    private var webView: WebView? = null
    private var lastSyncedUserAgent: String = ""
    private var originReady: Boolean = false
    private var currentPageLoadDeferred: CompletableDeferred<String>? = null

    private val captureInterceptorJs: String = """
        (function() {
            try {
                if (window.__igHookInstalled) return;
                window.__igHookInstalled = true;
                window.__igCapturedPayloads = window.__igCapturedPayloads || [];
                function pushPayload(txt) {
                    if (!txt || typeof txt !== 'string') return;
                    if (txt.length < 60 || txt.length > 1500000) return;
                    var trimmed = txt.trim();
                    if (!(trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[')) return;
                    if (window.__igCapturedPayloads.length < 100) {
                        window.__igCapturedPayloads.push(txt);
                    }
                }
                if (window.fetch) {
                    var origFetch = window.fetch;
                    window.fetch = function() {
                        return origFetch.apply(this, arguments).then(function(resp) {
                            try {
                                var cloned = resp.clone();
                                cloned.text().then(pushPayload).catch(function(){});
                            } catch (e) {}
                            return resp;
                        });
                    };
                }
                if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {
                    var origOpen = window.XMLHttpRequest.prototype.open;
                    var origSend = window.XMLHttpRequest.prototype.send;
                    window.XMLHttpRequest.prototype.open = function(method, url) {
                        this.__igUrl = String(url || '');
                        return origOpen.apply(this, arguments);
                    };
                    window.XMLHttpRequest.prototype.send = function() {
                        this.addEventListener('load', function() {
                            try {
                                if (!this.responseType || this.responseType === '' || this.responseType === 'text') {
                                    pushPayload(this.responseText);
                                }
                            } catch (e) {}
                        });
                        return origSend.apply(this, arguments);
                    };
                }
            } catch (e) {}
        })();
    """.trimIndent()

    private fun ensureNonZeroLayout(wv: WebView) {
        if (wv.width < 320 || wv.height < 480) {
            val wSpec = android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY)
            val hSpec = android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY)
            wv.measure(wSpec, hSpec)
            wv.layout(0, 0, 1280, 900)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureWebViewOnMain(userAgent: String): WebView = withContext(Dispatchers.Main) {
        val existing = webView
        if (existing != null) {
            if (userAgent.isNotBlank() && lastSyncedUserAgent != userAgent) {
                existing.settings.userAgentString = userAgent
                lastSyncedUserAgent = userAgent
            }
            ensureNonZeroLayout(existing)
            return@withContext existing
        }

        val created = WebView(appContext).apply {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                loadsImagesAutomatically = false
                blockNetworkImage = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                if (userAgent.isNotBlank()) {
                    userAgentString = userAgent
                    lastSyncedUserAgent = userAgent
                } else {
                    lastSyncedUserAgent = userAgentString
                }
            }
            addJavascriptInterface(BridgeJsInterface(), "IgBridge")
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(
                    view: WebView?,
                    url: String?,
                    favicon: android.graphics.Bitmap?,
                ) {
                    if (url.orEmpty().contains("instagram.com", ignoreCase = true)) {
                        view?.evaluateJavascript(captureInterceptorJs, null)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    val finishedUrl = url.orEmpty()
                    if (finishedUrl.contains("instagram.com", ignoreCase = true)) {
                        originReady = true
                        view?.evaluateJavascript(captureInterceptorJs, null)
                    }
                    currentPageLoadDeferred?.complete(finishedUrl)
                }
            }
        }
        ensureNonZeroLayout(created)
        webView = created
        created
    }

    private fun syncCookiesToManager(cookieHeader: String) {
        if (cookieHeader.isBlank()) return
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        val existing = parseCookies(cm.getCookie("https://www.instagram.com").orEmpty())
        val provided = parseCookies(cookieHeader)
        val incomingSid = provided["sessionid"].orEmpty()
        val existingSid = existing["sessionid"].orEmpty()
        val incomingUid = provided["ds_user_id"].orEmpty()
        val existingUid = existing["ds_user_id"].orEmpty()

        val domains = listOf("https://www.instagram.com", "https://i.instagram.com")
        // If sessionid or account changed, write provided cookies and reload origin page on next fetch.
        val sessionChanged = (incomingSid.isNotBlank() && incomingSid != existingSid) ||
            (incomingUid.isNotBlank() && incomingUid != existingUid)
        if (sessionChanged) {
            originReady = false
        }
        provided.forEach { (k, v) ->
            val currentVal = existing[k].orEmpty()
            if (sessionChanged || currentVal.isBlank() || (k in setOf("sessionid", "ds_user_id") && currentVal != v)) {
                domains.forEach { domain ->
                    cm.setCookie(domain, "$k=$v; Path=/; Domain=.instagram.com; Secure")
                }
            }
        }
        cm.flush()
    }

    private fun parseCookies(raw: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (raw.isBlank()) return map
        raw.split(";").forEach { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                val k = trimmed.substring(0, eq).trim()
                val v = trimmed.substring(eq + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
        return map
    }

    private suspend fun ensureInstagramOrigin(
        wv: WebView,
        forceReload: Boolean = false,
    ) {
        val currentUrl = withContext(Dispatchers.Main) { wv.url.orEmpty() }
        if (!forceReload && originReady && currentUrl.startsWith("https://www.instagram.com", ignoreCase = true)) {
            return
        }
        val loadDeferred = CompletableDeferred<String>()
        withContext(Dispatchers.Main) {
            currentPageLoadDeferred = loadDeferred
            wv.loadUrl("https://www.instagram.com/accounts/edit/")
        }
        withTimeoutOrNull(14000L) { loadDeferred.await() }
        withContext(Dispatchers.Main) {
            if (currentPageLoadDeferred === loadDeferred) currentPageLoadDeferred = null
        }
    }

    private suspend fun navigateAndWait(wv: WebView, url: String, timeoutMs: Long = 18000L): String? {
        val loadDeferred = CompletableDeferred<String>()
        withContext(Dispatchers.Main) {
            ensureNonZeroLayout(wv)
            currentPageLoadDeferred = loadDeferred
            wv.loadUrl(url)
        }
        val loadedUrl = withTimeoutOrNull(timeoutMs) { loadDeferred.await() }
        withContext(Dispatchers.Main) {
            if (currentPageLoadDeferred === loadDeferred) currentPageLoadDeferred = null
        }
        return loadedUrl
    }

    private suspend fun evalJsString(wv: WebView, js: String, timeoutMs: Long = 3000L): String? {
        val deferred = CompletableDeferred<String?>()
        withContext(Dispatchers.Main) {
            wv.evaluateJavascript(js) { raw ->
                val clean = runCatching {
                    val v = JSONTokener(raw ?: "null").nextValue()
                    when (v) {
                        is String -> v
                        JSONObject.NULL -> null
                        else -> v?.toString()
                    }
                }.getOrNull()
                deferred.complete(clean)
            }
        }
        return withTimeoutOrNull(timeoutMs) { deferred.await() }
    }

    suspend fun fetch(
        url: String,
        method: String = "GET",
        formParams: Map<String, String> = emptyMap(),
        cookieHeader: String,
        csrfToken: String,
        wwwClaim: String,
        referer: String = "https://www.instagram.com/",
        userAgent: String = "",
    ): WebViewFetchResult? {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) return null
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)
            ensureInstagramOrigin(wv)

            val reqId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<WebViewFetchResult>()
            pendingFetches[reqId] = deferred

            val cmCookies = withContext(Dispatchers.Main) {
                parseCookies(CookieManager.getInstance().getCookie("https://www.instagram.com").orEmpty())
            }
            // Prefer live CookieManager csrftoken because Chromium sends that cookie with credentials: 'include'
            val effectiveCsrf = cmCookies["csrftoken"]?.takeIf { it.isNotBlank() } ?: csrfToken
            val effectiveClaim = wwwClaim.ifBlank { "0" }
            val formBodyStr = if (method.equals("POST", ignoreCase = true) && formParams.isNotEmpty()) {
                formParams.entries.joinToString("&") { (k, v) ->
                    "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
                }
            } else {
                ""
            }

            val headersJson = JSONObject().apply {
                put("Accept", "*/*")
                put("X-IG-App-ID", InstagramApiClient.IG_APP_ID)
                put("X-ASBD-ID", InstagramApiClient.IG_ASBD_ID)
                put("X-Requested-With", "XMLHttpRequest")
                put("X-IG-WWW-Claim", effectiveClaim)
                if (effectiveCsrf.isNotBlank()) {
                    put("X-CSRFToken", effectiveCsrf)
                }
                if (method.equals("POST", ignoreCase = true)) {
                    put("Content-Type", "application/x-www-form-urlencoded")
                }
            }.toString()

            val js = """
                (function() {
                    var reqId = ${JSONObject.quote(reqId)};
                    var targetUrl = ${JSONObject.quote(url)};
                    var methodName = ${JSONObject.quote(method.uppercase())};
                    var headersObj = $headersJson;
                    var bodyStr = ${JSONObject.quote(formBodyStr)};
                    var refererStr = ${JSONObject.quote(referer)};
                    try {
                        var m = document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
                        if (m && m[1]) {
                            headersObj['X-CSRFToken'] = decodeURIComponent(m[1]);
                        }
                        if (!headersObj['X-IG-WWW-Claim'] || headersObj['X-IG-WWW-Claim'] === '0') {
                            var storedClaim = window.localStorage ? window.localStorage.getItem('www-claim-v2') : '';
                            if (storedClaim) headersObj['X-IG-WWW-Claim'] = storedClaim;
                        }
                    } catch (e) {}
                    var opts = {
                        method: methodName,
                        credentials: 'include',
                        headers: headersObj
                    };
                    if (refererStr && refererStr.indexOf('https://www.instagram.com') === 0) {
                        opts.referrer = refererStr;
                    }
                    if (methodName === 'POST' && bodyStr) {
                        opts.body = bodyStr;
                    }
                    fetch(targetUrl, opts).then(function(resp) {
                        var claim = resp.headers.get('x-ig-set-www-claim') || '';
                        var finalUrl = resp.url || targetUrl;
                        var status = resp.status || 0;
                        return resp.text().then(function(txt) {
                            window.IgBridge.onFetchDone(reqId, status, finalUrl, claim, txt || '', '');
                        });
                    }).catch(function(err) {
                        window.IgBridge.onFetchDone(reqId, 0, targetUrl, '', '', String(err || 'fetch_error'));
                    });
                })();
            """.trimIndent()

            withContext(Dispatchers.Main) {
                wv.evaluateJavascript(js, null)
            }

            val result = withTimeoutOrNull(22000L) { deferred.await() }
            pendingFetches.remove(reqId)
            if (result == null) {
                AppLogger.warn("WebView", "مهلت درخواست WebView به پایان رسید", url)
            }
            result
        }
    }

    suspend fun loadHtmlPage(
        url: String,
        cookieHeader: String,
        userAgent: String = "",
        clickAboutDialog: Boolean = false,
    ): WebViewHtmlSnapshot? {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) return null
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)
            val loadedUrl = navigateAndWait(wv, url, 18000L)
            if (loadedUrl == null) {
                AppLogger.warn("WebView", "مهلت بارگذاری صفحه در WebView به پایان رسید", url)
                return@withLock null
            }

            val isTagOrExplore = url.contains("/explore/", ignoreCase = true) || url.contains("/tags/", ignoreCase = true)
            val isAccountsPage = url.contains("/accounts/", ignoreCase = true)

            // Wait and poll until React/Relay hydrates live data & XHR/fetch payloads
            val probeScript = """
                (function() {
                    try {
                        var pCount = (window.__igCapturedPayloads || []).length;
                        var linkCount = document.querySelectorAll('a[href*="/p/"], a[href*="/reel/"], a[href*="/tv/"], a[href*="/share/"]').length;
                        var txt = (document.body && document.body.innerText) ? document.body.innerText : '';
                        var hasStats = /followers|following|posts|فالوور|دنبال|پست|private|خصوصی/i.test(txt);
                        return JSON.stringify({
                            ready: document.readyState || '',
                            pCount: pCount,
                            linkCount: linkCount,
                            bodyLen: txt.length,
                            hasStats: hasStats
                        });
                    } catch (e) {
                        return '{}';
                    }
                })();
            """.trimIndent()

            val maxSteps = if (isTagOrExplore) 22 else 11
            for (step in 0 until maxSteps) {
                kotlinx.coroutines.delay(if (step == 0) 1000L else 600L)
                if (isTagOrExplore && step in listOf(2, 4, 6, 9, 12, 15, 18)) {
                    withContext(Dispatchers.Main) {
                        wv.evaluateJavascript("try { window.scrollBy(0, 950); } catch(e){}", null)
                    }
                } else if ((step == 2 || step == 4 || step == 7) && !isAccountsPage) {
                    withContext(Dispatchers.Main) {
                        wv.evaluateJavascript("try { window.scrollBy(0, 650); } catch(e){}", null)
                    }
                }
                val rawProbe = evalJsString(wv, probeScript, 2000L) ?: continue
                val probe = runCatching { JSONObject(rawProbe) }.getOrNull() ?: continue
                val pCount = probe.optInt("pCount", 0)
                val linkCount = probe.optInt("linkCount", 0)
                val bodyLen = probe.optInt("bodyLen", 0)
                val hasStats = probe.optBoolean("hasStats", false)

                val hydrated = when {
                    isAccountsPage -> bodyLen > 40 && (pCount > 0 || step >= 1)
                    isTagOrExplore -> (linkCount >= 32 && step >= 6) || (linkCount >= 18 && step >= 12) || (linkCount >= 6 && step >= 18)
                    else -> (hasStats && pCount >= 1 && step >= 1) || (hasStats && bodyLen > 120 && step >= 2)
                }
                if (hydrated) break
            }

            // Capture full hydrated scripts, payloads & DOM BEFORE clicking any profile modal
            // so modal navigation or overlay cannot wipe profile header stats.
            val extractScript = """
                (function() {
                    try {
                        function metaVal(attr, key) {
                            var el = document.querySelector('meta[' + attr + '="' + key + '"]');
                            return el ? (el.getAttribute('content') || '') : '';
                        }
                        var scripts = [];
                        var nodes = document.querySelectorAll('script[type="application/json"]');
                        for (var i = 0; i < nodes.length; i++) {
                            var txt = nodes[i].textContent || '';
                            if (txt.length > 20) scripts.push(txt);
                        }
                        var links = [];
                        var seenHref = {};
                        var anchors = document.querySelectorAll('a[href*="/p/"], a[href*="/reel/"], a[href*="/tv/"], a[href*="/share/"]');
                        for (var j = 0; j < anchors.length && links.length < 96; j++) {
                            var a = anchors[j];
                            var href = a.href || a.getAttribute('href') || '';
                            if (!href || seenHref[href]) continue;
                            seenHref[href] = true;
                            var img = a.querySelector('img');
                            links.push({
                                href: href,
                                imageUrl: img ? (img.currentSrc || img.src || '') : '',
                                altText: img ? (img.getAttribute('alt') || '') : ''
                            });
                        }
                        var vidEl = document.querySelector('video');
                        var ogVid = metaVal('property', 'og:video:secure_url') || metaVal('property', 'og:video') || (vidEl ? (vidEl.currentSrc || vidEl.src || '') : '');
                        var bodyText = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 7500) : '';
                        var html = document.documentElement ? document.documentElement.innerHTML : '';
                        var vMatch = html.match(/"viewerId":"(\d+)"/) || html.match(/"actorID":"(\d+)"/);
                        var pvIdx = html.indexOf('PolarisViewer');
                        var slice = pvIdx >= 0 ? html.slice(pvIdx, pvIdx + 800) : '';
                        var uMatch = slice ? slice.match(/"username":"([A-Za-z0-9._]+)"/) : null;
                        return JSON.stringify({
                            finalUrl: window.location.href || '',
                            title: document.title || '',
                            ogTitle: metaVal('property', 'og:title'),
                            ogDescription: metaVal('property', 'og:description'),
                            description: metaVal('name', 'description'),
                            ogImage: metaVal('property', 'og:image'),
                            ogVideo: ogVid || '',
                            viewerId: vMatch ? vMatch[1] : '',
                            viewerUsername: uMatch ? uMatch[1] : '',
                            scripts: scripts,
                            capturedPayloads: (window.__igCapturedPayloads || []).slice(0, 90),
                            bodyText: bodyText,
                            postLinks: links
                        });
                    } catch (e) {
                        return '{}';
                    }
                })();
            """.trimIndent()

            val snapDeferred = CompletableDeferred<WebViewHtmlSnapshot?>()
            withContext(Dispatchers.Main) {
                wv.evaluateJavascript(extractScript) { raw ->
                    val parsed = runCatching {
                        val unwrapped = JSONTokener(raw ?: "{}").nextValue()
                        val jsonStr = unwrapped as? String ?: raw ?: "{}"
                        val obj = JSONObject(jsonStr)
                        val arr = obj.optJSONArray("scripts") ?: JSONArray()
                        val list = buildList {
                            for (i in 0 until arr.length()) {
                                val s = arr.optString(i)
                                if (s.isNotBlank()) add(s)
                            }
                        }
                        val capArr = obj.optJSONArray("capturedPayloads") ?: JSONArray()
                        val capList = buildList {
                            for (i in 0 until capArr.length()) {
                                val s = capArr.optString(i)
                                if (s.isNotBlank()) add(s)
                            }
                        }
                        val linksArr = obj.optJSONArray("postLinks") ?: JSONArray()
                        val postLinks = buildList {
                            for (i in 0 until linksArr.length()) {
                                val l = linksArr.optJSONObject(i) ?: continue
                                val href = l.optString("href")
                                if (href.isNotBlank()) {
                                    add(
                                        WebViewPostLink(
                                            href = href,
                                            imageUrl = l.optString("imageUrl"),
                                            altText = l.optString("altText"),
                                        ),
                                    )
                                }
                            }
                        }
                        WebViewHtmlSnapshot(
                            finalUrl = obj.optString("finalUrl"),
                            title = obj.optString("title"),
                            ogTitle = obj.optString("ogTitle"),
                            ogDescription = obj.optString("ogDescription"),
                            description = obj.optString("description"),
                            ogImage = obj.optString("ogImage"),
                            ogVideo = obj.optString("ogVideo"),
                            viewerId = obj.optString("viewerId"),
                            viewerUsername = obj.optString("viewerUsername"),
                            jsonScripts = list,
                            capturedApiPayloads = capList,
                            renderedBodyText = obj.optString("bodyText"),
                            renderedPostLinks = postLinks,
                            aboutDialogText = "",
                        )
                    }.getOrNull()
                    snapDeferred.complete(parsed)
                }
            }
            var snap = withTimeoutOrNull(7000L) { snapDeferred.await() }

            // Optionally click the top clickable username heading (or Options -> About this account) AFTER base snapshot capture
            var aboutDialogText = ""
            if (clickAboutDialog && !isTagOrExplore && !isAccountsPage && snap != null) {
                dismissBlockingDialogs(wv)
                val readDialogJs = """
                    (function() {
                        try {
                            var dialogs = document.querySelectorAll('[role="dialog"]');
                            var texts = [];
                            for (var i = 0; i < dialogs.length; i++) {
                                var t = (dialogs[i].innerText || '').trim();
                                if (t.length > 0) texts.push(t);
                            }
                            return texts.join('\n---\n');
                        } catch (e) {
                            return '';
                        }
                    })();
                """.trimIndent()

                val clickAboutScript = """
                    (function() {
                        try {
                            window.scrollTo(0, 0);
                            var pathPart = (window.location.pathname || '').split('/').filter(Boolean)[0] || '';
                            var targetName = pathPart.toLowerCase();
                            var candidates = document.querySelectorAll('header h1, header h2, header [role="button"], header span, main [role="button"] h2, main [role="button"] span');
                            for (var i = 0; i < candidates.length; i++) {
                                var el = candidates[i];
                                var raw = (el.innerText || el.textContent || '').replace(/[\u200e\u200f\u200c\s]+/g, ' ').trim();
                                var clean = raw.replace(/^@/, '').toLowerCase();
                                var firstLine = clean.split('\n')[0].trim();
                                if (targetName && (clean === targetName || firstLine === targetName || (clean.indexOf(targetName) === 0 && clean.length <= targetName.length + 6))) {
                                    var btn = el.closest('[role="button"], button');
                                    var targetEl = btn || el;
                                    if (targetEl.tagName === 'A') {
                                        var href = targetEl.getAttribute('href') || '';
                                        if (href && href !== '#' && href.indexOf('about') < 0) continue;
                                    }
                                    targetEl.click();
                                    return 'clicked_username';
                                }
                            }
                            return 'no_username_btn';
                        } catch (e) {
                            return 'err';
                        }
                    })();
                """.trimIndent()

                suspend fun tryClickOptionsMenu(): String {
                    val optRes = evalJsString(
                        wv,
                        """
                        (function(){
                            var moreBtn = document.querySelector('header svg[aria-label*="Options"], header svg[aria-label*="More"], header svg[aria-label*="گزینه"], header svg[aria-label*="بیشتر"], header [aria-label*="Options"], header [aria-label*="More"]');
                            if (moreBtn) {
                                (moreBtn.closest('[role="button"], button') || moreBtn).click();
                                return 'clicked_options';
                            }
                            return 'not_found';
                        })();
                        """.trimIndent(),
                        2000L,
                    ).orEmpty()
                    if (optRes == "clicked_options") {
                        kotlinx.coroutines.delay(950L)
                        evalJsString(
                            wv,
                            """
                            (function() {
                                var items = document.querySelectorAll('[role="dialog"] button, [role="dialog"] [role="button"], [role="menu"] [role="menuitem"], button');
                                for (var i = 0; i < items.length; i++) {
                                    var txt = (items[i].innerText || '').trim();
                                    if (/about this account|درباره این حساب/i.test(txt)) {
                                        items[i].click();
                                        return 'clicked_about_menu';
                                    }
                                }
                                return 'no_menu_item';
                            })();
                            """.trimIndent(),
                            2000L,
                        )
                    }
                    return optRes
                }

                val clickRes = evalJsString(wv, clickAboutScript, 2500L).orEmpty()
                if (clickRes == "clicked_username") {
                    kotlinx.coroutines.delay(900L)
                    val initialDlg = evalJsString(wv, readDialogJs, 1800L).orEmpty()
                    if (initialDlg.isBlank()) {
                        // Username heading was not clickable; fall back to Options (...) -> About this account
                        tryClickOptionsMenu()
                    }
                } else {
                    tryClickOptionsMenu()
                }

                for (step in 0 until 8) {
                    kotlinx.coroutines.delay(if (step == 0) 850L else 550L)
                    val dlg = evalJsString(wv, readDialogJs, 2000L).orEmpty()
                    if (dlg.contains("Date joined", ignoreCase = true) ||
                        dlg.contains("Former usernames", ignoreCase = true) ||
                        dlg.contains("Account based in", ignoreCase = true) ||
                        dlg.contains("تاریخ پیوستن") ||
                        dlg.contains("نام‌های کاربری قبلی") ||
                        dlg.contains("حساب مستقر در")
                    ) {
                        aboutDialogText = dlg
                        break
                    }
                    if (dlg.contains("About this account", ignoreCase = true) || dlg.contains("درباره این حساب")) {
                        evalJsString(
                            wv,
                            """
                            (function(){
                                var btns = document.querySelectorAll('[role="dialog"] button, [role="dialog"] [role="button"], [role="dialog"] a');
                                for (var i = 0; i < btns.length; i++) {
                                    var txt = (btns[i].innerText || '').trim();
                                    if (/about this account|درباره این حساب/i.test(txt)) { btns[i].click(); return '1'; }
                                }
                                return '0';
                            })();
                            """.trimIndent(),
                            1500L,
                        )
                    }
                }

                if (aboutDialogText.isNotBlank()) {
                    AppLogger.success("WebView", "مودال «درباره این حساب» خوانده شد")
                }
                // Grab any new payloads triggered by opening About this account (e.g. Bloks / GraphQL)
                val extraRaw = evalJsString(
                    wv,
                    "JSON.stringify((window.__igCapturedPayloads || []).slice(0, 100));",
                    1800L,
                ).orEmpty()
                val extraList = runCatching {
                    val arr = JSONArray(extraRaw)
                    buildList {
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i)
                            if (s.isNotBlank() && s !in snap!!.capturedApiPayloads) add(s)
                        }
                    }
                }.getOrDefault(emptyList())
                snap = snap.copy(
                    aboutDialogText = aboutDialogText,
                    capturedApiPayloads = snap.capturedApiPayloads + extraList,
                )
            }

            if (snap != null) {
                AppLogger.info(
                    "WebView",
                    "اسکن DOM و API صفحه انجام شد",
                    "url=$url -> scripts=${snap.jsonScripts.size}, captured=${snap.capturedApiPayloads.size}, links=${snap.renderedPostLinks.size}",
                )
            }
            snap
        }
    }

    private suspend fun dismissBlockingDialogs(wv: WebView) {
        for (attempt in 0 until 2) {
            val res = evalJsString(
                wv,
                """
                (function(){
                    var dialogs = document.querySelectorAll('[role="dialog"]');
                    for (var d = 0; d < dialogs.length; d++) {
                        var dlg = dialogs[d];
                        // Never close a New Message / Share recipient search dialog
                        if (dlg.querySelector('input[name="queryBox"], input[placeholder*="Search"], input[placeholder*="جستجو"]')) {
                            continue;
                        }
                        var btns = dlg.querySelectorAll('button, [role="button"]');
                        for (var i = 0; i < btns.length; i++) {
                            var t = (btns[i].innerText || btns[i].getAttribute('aria-label') || '').replace(/[\u200e\u200f\u200c]/g, '').trim();
                            if (/^(not now|maybe later|turn off|cancel|skip|close|dismiss|later|continue|بعدا|بعداً|فعلا نه|فعلاً نه|الان نه|نه الان|متوجه شدم|صرف نظر|رد کردن|لغو|بستن)$/i.test(t) ||
                                (/turn on notifications|save info|save your login|اعلان/i.test(dlg.innerText || '') && /not now|بعداً|بعدا|الان نه/i.test(t))) {
                                btns[i].click();
                                return 'dismissed:' + t;
                            }
                        }
                        var closeSvg = dlg.querySelector('svg[aria-label="Close"], svg[aria-label="بستن"]');
                        if (closeSvg && /pin|encrypt|code|رمزگذاری|کد/i.test(dlg.innerText || '')) {
                            (closeSvg.closest('[role="button"], button') || closeSvg).click();
                            return 'closed_e2ee';
                        }
                    }
                    return 'none';
                })();
                """.trimIndent(),
                1800L,
            )
            if (res.isNullOrBlank() || res == "none") break
            kotlinx.coroutines.delay(450L)
        }
    }

    /**
     * Sends a DM using Instagram's live web UI inside Chromium (tries direct thread, profile Message button,
     * and inbox New Message compose flow).
     */
    suspend fun sendDmViaWebUi(
        targetUsername: String,
        existingThreadId: String,
        messageText: String,
        cookieHeader: String,
        userAgent: String = "",
    ): WebViewDmSendResult {
        val cleanTarget = targetUsername.removePrefix("@").trim()
        if (existingThreadId.isBlank() && cleanTarget.isBlank()) {
            return WebViewDmSendResult(sent = false, error = "نام کاربری یا شناسه گفتگو نامشخص است")
        }
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)

            val composerSelector =
                "div[role=\"textbox\"][data-lexical-editor=\"true\"], " +
                    "div[role=\"textbox\"][contenteditable=\"true\"], " +
                    "div[contenteditable=\"true\"][aria-label*=\"Message\"], " +
                    "div[contenteditable=\"true\"][aria-label*=\"پیام\"], " +
                    "div[contenteditable=\"true\"], " +
                    "textarea[placeholder*=\"Message\"], " +
                    "textarea[placeholder*=\"پیام\"]"

            suspend fun pollForComposer(maxSteps: Int = 8): Pair<Boolean, String> {
                var resolvedTid = existingThreadId
                for (step in 0 until maxSteps) {
                    kotlinx.coroutines.delay(if (step == 0) 900L else 650L)
                    if (step == 0 || step == 2) dismissBlockingDialogs(wv)
                    val statusJson = evalJsString(
                        wv,
                        """
                        (function(){
                            var box = document.querySelector(${JSONObject.quote(composerSelector)});
                            var href = window.location.href || '';
                            var m = href.match(/\/direct\/t\/(\d+)/);
                            return JSON.stringify({ hasBox: !!box, threadId: m ? m[1] : '' });
                        })();
                        """.trimIndent(),
                        1800L,
                    )
                    val obj = runCatching { JSONObject(statusJson ?: "{}") }.getOrNull()
                    val tid = obj?.optString("threadId").orEmpty()
                    if (tid.isNotBlank()) resolvedTid = tid
                    if (obj?.optBoolean("hasBox", false) == true) {
                        return true to resolvedTid
                    }
                }
                return false to resolvedTid
            }

            val cleanTidHint = existingThreadId.trim().takeUnless { it.startsWith("web_") }.orEmpty()
            var resolvedThreadId = cleanTidHint
            var composerReady = false

            // Strategy 1: Open known thread directly if we already have a real numeric threadId
            if (cleanTidHint.isNotBlank()) {
                val loaded = navigateAndWait(wv, "https://www.instagram.com/direct/t/$cleanTidHint/", 20000L)
                if (loaded != null && loaded.contains("accounts/login", ignoreCase = true)) {
                    return@withLock WebViewDmSendResult(sent = false, error = "نیاز به ورود مجدد به اینستاگرام در مرورگر")
                }
                if (loaded != null) {
                    val (ready, tid) = pollForComposer(9)
                    composerReady = ready
                    if (tid.isNotBlank()) resolvedThreadId = tid
                }
            }

            // Strategy 2: Open target user's profile page and click the "Message / پیام" button
            if (!composerReady && cleanTarget.isNotBlank()) {
                val profileUrl = "https://www.instagram.com/${java.net.URLEncoder.encode(cleanTarget, "UTF-8")}/"
                val loadedProfile = navigateAndWait(wv, profileUrl, 20000L)
                if (loadedProfile != null && loadedProfile.contains("accounts/login", ignoreCase = true)) {
                    return@withLock WebViewDmSendResult(sent = false, error = "نیاز به ورود مجدد به اینستاگرام در مرورگر")
                }
                if (loadedProfile != null) {
                    var clickedMessage = false
                    for (step in 0 until 8) {
                        kotlinx.coroutines.delay(if (step == 0) 1100L else 650L)
                        dismissBlockingDialogs(wv)
                        val clickMsgRes = evalJsString(
                            wv,
                            """
                            (function(){
                                var btns = document.querySelectorAll('header [role="button"], header button, main [role="button"], main button, [role="button"], button');
                                for (var i = 0; i < btns.length; i++) {
                                    var t = (btns[i].innerText || btns[i].getAttribute('aria-label') || '').trim();
                                    if (/^(message|send message|پیام|ارسال پیام)$/i.test(t)) {
                                        btns[i].click();
                                        return 'clicked:' + t;
                                    }
                                }
                                return 'no_btn';
                            })();
                            """.trimIndent(),
                            2000L,
                        ).orEmpty()
                        if (clickMsgRes.startsWith("clicked:")) {
                            clickedMessage = true
                            break
                        }
                    }
                    if (clickedMessage) {
                        val (ready, tid) = pollForComposer(10)
                        composerReady = ready
                        if (tid.isNotBlank()) resolvedThreadId = tid
                    }
                }
            }

            // Strategy 2.5 & Strategy 3: /direct/new/ directly OR /direct/inbox/ -> Compose -> search username -> Chat
            if (!composerReady && cleanTarget.isNotBlank()) {
                val composeEntryUrls = listOf(
                    "https://www.instagram.com/direct/new/",
                    "https://www.instagram.com/direct/inbox/",
                )
                for (entryUrl in composeEntryUrls) {
                    if (composerReady) break
                    val loadedEntry = navigateAndWait(wv, entryUrl, 20000L) ?: continue
                    if (loadedEntry.contains("accounts/login", ignoreCase = true)) {
                        return@withLock WebViewDmSendResult(sent = false, error = "نیاز به ورود مجدد به اینستاگرام در مرورگر")
                    }
                    kotlinx.coroutines.delay(1800L)
                    dismissBlockingDialogs(wv)
                    if (!entryUrl.contains("/direct/new/")) {
                        evalJsString(
                            wv,
                            """
                            (function(){
                                var b = document.querySelector('[aria-label*="New message"], [aria-label*="پیام جدید"], a[href*="/direct/new"], svg[aria-label*="New message"]');
                                if (b) { (b.closest('[role="button"], button, a') || b).click(); return 'opened_compose'; }
                                var all = document.querySelectorAll('[role="button"], button, a');
                                for (var i = 0; i < all.length; i++) {
                                    var t = (all[i].innerText || all[i].getAttribute('aria-label') || '').replace(/[\u200c\u200e\u200f]/g, '').trim();
                                    if (/^(send message|new message|ارسال پیام|پیام جدید)$/i.test(t)) {
                                        all[i].click();
                                        return 'opened_compose';
                                    }
                                }
                                return 'none';
                            })();
                            """.trimIndent(),
                            2000L,
                        )
                        kotlinx.coroutines.delay(1200L)
                    }

                    val typedQuery = evalJsString(
                        wv,
                        """
                        (function(){
                            var uname = ${JSONObject.quote(cleanTarget)};
                            var inp = document.querySelector('input[name="queryBox"], [role="dialog"] input[type="text"], [role="dialog"] input, input[placeholder*="Search"], input[placeholder*="جستجو"]');
                            if (!inp) return 'no_input';
                            inp.focus();
                            try {
                                var tracker = inp._valueTracker;
                                if (tracker) tracker.setValue('');
                            } catch (e) {}
                            var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                            setter.call(inp, uname);
                            inp.dispatchEvent(new Event('input', { bubbles: true }));
                            inp.dispatchEvent(new Event('change', { bubbles: true }));
                            return 'typed';
                        })();
                        """.trimIndent(),
                        2500L,
                    ).orEmpty()

                    if (typedQuery == "typed") {
                        var selectRes = "not_picked"
                        for (pollStep in 0 until 7) {
                            kotlinx.coroutines.delay(if (pollStep == 0) 1100L else 650L)
                            selectRes = evalJsString(
                                wv,
                                """
                                (function(){
                                    var targetLower = ${JSONObject.quote(cleanTarget.lowercase())};
                                    var rows = document.querySelectorAll('[role="dialog"] [role="button"], [role="dialog"] label, [role="option"], [role="listitem"], main [role="button"], main label');
                                    for (var i = 0; i < rows.length; i++) {
                                        if (rows[i].querySelector('input[type="text"], input[name="queryBox"]')) continue;
                                        var txt = (rows[i].innerText || '').trim().toLowerCase();
                                        if (!txt) continue;
                                        var lines = txt.split('\n').map(function(s){ return s.trim().replace(/^@/, ''); });
                                        if (lines.indexOf(targetLower) >= 0) {
                                            var cb = rows[i].querySelector('input[type="checkbox"], input[type="radio"]');
                                            if (cb) cb.click();
                                            rows[i].click();
                                            return 'picked_exact';
                                        }
                                    }
                                    for (var j = 0; j < rows.length; j++) {
                                        if (rows[j].querySelector('input[type="text"], input[name="queryBox"]')) continue;
                                        var txt2 = (rows[j].innerText || '').trim().toLowerCase();
                                        if (txt2.indexOf(targetLower) >= 0 && txt2.length < 110) {
                                            rows[j].click();
                                            return 'picked_partial';
                                        }
                                    }
                                    return 'not_picked';
                                })();
                                """.trimIndent(),
                                2000L,
                            ).orEmpty()
                            if (selectRes.startsWith("picked")) break
                        }

                        if (selectRes.startsWith("picked")) {
                            kotlinx.coroutines.delay(750L)
                            evalJsString(
                                wv,
                                """
                                (function(){
                                    var btns = document.querySelectorAll('[role="dialog"] [role="button"], [role="dialog"] button, [role="button"], button');
                                    for (var i = 0; i < btns.length; i++) {
                                        var t = (btns[i].innerText || '').replace(/[\u200c\u200e\u200f]/g, '').trim();
                                        if (/^(chat|next|create chat|گفتگو|بعدی|شروع چت)$/i.test(t)) {
                                            btns[i].click();
                                            return 'clicked_chat';
                                        }
                                    }
                                    return 'no_chat_btn';
                                })();
                                """.trimIndent(),
                                2000L,
                            )
                            val (ready, tid) = pollForComposer(9)
                            composerReady = ready
                            if (tid.isNotBlank()) resolvedThreadId = tid
                        }
                    }
                }
            }

            if (!composerReady) {
                val diagJson = evalJsString(
                    wv,
                    """
                    (function(){
                        return JSON.stringify({
                            url: window.location.href || '',
                            title: document.title || '',
                            body: (document.body && document.body.innerText) ? document.body.innerText.slice(0, 180) : ''
                        });
                    })();
                    """.trimIndent(),
                    1500L,
                ).orEmpty()
                AppLogger.warn("WebViewDM", "کادر تایپ پیام در دایرکت وب پیدا نشد", "$cleanTarget | $diagJson")
                return@withLock WebViewDmSendResult(
                    sent = false,
                    threadId = resolvedThreadId,
                    error = "کادر ارسال پیام در نسخه وب دایرکت پیدا نشد.",
                )
            }

            // Guard: if the confirmation / approval text is already the most recent bubble in thread, skip duplicate send
            val checkSnippet = messageText.trim().take(36)
            val alreadyDeliveredJson = evalJsString(
                wv,
                """
                (function(){
                    var snip = ${JSONObject.quote(checkSnippet)};
                    var href = window.location.href || '';
                    var m = href.match(/\/direct\/t\/(\d+)/);
                    var rows = document.querySelectorAll('[role="row"], [role="gridcell"]');
                    var tail = [];
                    for (var i = Math.max(0, rows.length - 4); i < rows.length; i++) {
                        tail.push(rows[i].innerText || '');
                    }
                    var tailJoined = tail.join('\n');
                    return JSON.stringify({
                        threadId: m ? m[1] : '',
                        alreadyPresent: snip.length >= 16 && tailJoined.indexOf(snip) >= 0
                    });
                })();
                """.trimIndent(),
                1800L,
            )
            val preObj = runCatching { JSONObject(alreadyDeliveredJson ?: "{}") }.getOrNull()
            val preTid = preObj?.optString("threadId").orEmpty()
            if (preTid.isNotBlank()) resolvedThreadId = preTid
            if (preObj?.optBoolean("alreadyPresent", false) == true &&
                (messageText.contains("✅ صفحه شما") || messageText.contains("کد اتصال هوشمند"))
            ) {
                AppLogger.info("WebViewDM", "پیام تأیید قبلاً در انتهای چت وجود دارد؛ جلوگیری از ارسال تکراری", "@$cleanTarget")
                return@withLock WebViewDmSendResult(sent = true, threadId = resolvedThreadId)
            }

            // Step 1: Clear composer cleanly before typing so old drafts / previous attempts never concatenate
            val prepareRes = evalJsString(
                wv,
                """
                (function(){
                    var box = document.querySelector('div[role="textbox"][data-lexical-editor="true"], div[role="textbox"][contenteditable="true"], div[contenteditable="true"]');
                    var ta = document.querySelector('textarea[placeholder*="Message"], textarea[placeholder*="پیام"]');
                    if (box) {
                        box.click();
                        box.focus();
                        try {
                            document.execCommand('selectAll', false, null);
                            document.execCommand('delete', false, null);
                        } catch (e) {}
                        return 'box_ready';
                    } else if (ta) {
                        ta.focus();
                        var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
                        setter.call(ta, '');
                        ta.dispatchEvent(new Event('input', { bubbles: true }));
                        return 'ta_ready';
                    }
                    return 'no_box';
                })();
                """.trimIndent(),
                2000L,
            ).orEmpty()

            if (prepareRes == "no_box") {
                return@withLock WebViewDmSendResult(sent = false, threadId = resolvedThreadId, error = "خطا در پیدا کردن کادر متن پیام")
            }

            kotlinx.coroutines.delay(120L)

            // Step 2: Single async-verified Lexical / React insertion (NEVER double-fire in the same JS tick)
            evalJsString(
                wv,
                """
                (function(){
                    var msg = ${JSONObject.quote(messageText)};
                    var box = document.querySelector('div[role="textbox"][data-lexical-editor="true"], div[role="textbox"][contenteditable="true"], div[contenteditable="true"]');
                    var ta = document.querySelector('textarea[placeholder*="Message"], textarea[placeholder*="پیام"]');
                    if (box) {
                        box.focus();
                        try {
                            document.execCommand('insertText', false, msg);
                        } catch (e) {}
                        return 'inserted';
                    } else if (ta) {
                        ta.focus();
                        var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
                        setter.call(ta, msg);
                        ta.dispatchEvent(new Event('input', { bubbles: true }));
                        return 'inserted';
                    }
                    return 'no_box';
                })();
                """.trimIndent(),
                2200L,
            )

            // Wait for Lexical's internal microtask flush before checking text length
            kotlinx.coroutines.delay(240L)

            val inspectTyped = evalJsString(
                wv,
                """
                (function(){
                    var msg = ${JSONObject.quote(messageText)};
                    var box = document.querySelector('div[role="textbox"][data-lexical-editor="true"], div[role="textbox"][contenteditable="true"], div[contenteditable="true"]');
                    var ta = document.querySelector('textarea[placeholder*="Message"], textarea[placeholder*="پیام"]');
                    if (box) {
                        var cur = (box.innerText || '').trim();
                        if (cur.length === 0) {
                            box.focus();
                            try {
                                box.dispatchEvent(new InputEvent('beforeinput', { bubbles: true, cancelable: true, inputType: 'insertText', data: msg }));
                            } catch (e2) {}
                            return 'fallback_dispatched';
                        }
                        if (cur.length > Math.floor(msg.length * 1.45)) {
                            box.focus();
                            try {
                                document.execCommand('selectAll', false, null);
                                document.execCommand('delete', false, null);
                            } catch (e3) {}
                            return 'was_duplicated_cleared';
                        }
                        return 'ok:' + cur.length;
                    } else if (ta) {
                        return 'ok:' + ((ta.value || '').trim().length);
                    }
                    return 'no_box';
                })();
                """.trimIndent(),
                2000L,
            ).orEmpty()

            if (inspectTyped == "was_duplicated_cleared") {
                kotlinx.coroutines.delay(140L)
                evalJsString(
                    wv,
                    """
                    (function(){
                        var msg = ${JSONObject.quote(messageText)};
                        var box = document.querySelector('div[role="textbox"][data-lexical-editor="true"], div[role="textbox"][contenteditable="true"], div[contenteditable="true"]');
                        if (box) {
                            box.focus();
                            try {
                                box.dispatchEvent(new InputEvent('beforeinput', { bubbles: true, cancelable: true, inputType: 'insertText', data: msg }));
                            } catch (e) {}
                            if ((box.innerText || '').trim().length === 0) {
                                box.textContent = msg;
                                box.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: msg }));
                            }
                        }
                        return 'done';
                    })();
                    """.trimIndent(),
                    2000L,
                )
            } else if (inspectTyped == "fallback_dispatched") {
                kotlinx.coroutines.delay(150L)
                evalJsString(
                    wv,
                    """
                    (function(){
                        var msg = ${JSONObject.quote(messageText)};
                        var box = document.querySelector('div[role="textbox"][data-lexical-editor="true"], div[role="textbox"][contenteditable="true"], div[contenteditable="true"]');
                        if (box && (box.innerText || '').trim().length === 0) {
                            box.textContent = msg;
                            box.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: msg }));
                        }
                        return 'done';
                    })();
                    """.trimIndent(),
                    2000L,
                )
            }

            kotlinx.coroutines.delay(450L)

            evalJsString(
                wv,
                """
                (function(){
                    var sendBtns = document.querySelectorAll('[role="button"], button');
                    for (var i = 0; i < sendBtns.length; i++) {
                        var t = (sendBtns[i].innerText || sendBtns[i].getAttribute('aria-label') || '').replace(/[\u200c\u200e\u200f]/g, '').trim();
                        if (/^(send|ارسال)$/i.test(t)) {
                            sendBtns[i].click();
                            return 'clicked_send';
                        }
                    }
                    var sendSvg = document.querySelector('svg[aria-label*="Send"], svg[aria-label*="ارسال"]');
                    if (sendSvg) {
                        (sendSvg.closest('[role="button"], button') || sendSvg).click();
                        return 'clicked_send_svg';
                    }
                    var box = document.querySelector('div[role="textbox"][contenteditable="true"], div[contenteditable="true"], textarea');
                    if (box) {
                        box.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                        box.dispatchEvent(new KeyboardEvent('keypress', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                        box.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                        return 'enter_pressed';
                    }
                    return 'no_send_action';
                })();
                """.trimIndent(),
                2500L,
            )

            var sentConfirmed = false
            var finalTid = resolvedThreadId
            val shortVerifySnippet = messageText.trim().take(24)
            for (vStep in 0 until 5) {
                kotlinx.coroutines.delay(if (vStep == 0) 1100L else 600L)
                val verifyJson = evalJsString(
                    wv,
                    """
                    (function(){
                        var box = document.querySelector('div[role="textbox"][contenteditable="true"], div[contenteditable="true"], textarea');
                        var remaining = box ? (box.innerText || box.value || '').trim() : '';
                        var href = window.location.href || '';
                        var m = href.match(/\/direct\/t\/(\d+)/);
                        var bodyTxt = (document.body && document.body.innerText) ? document.body.innerText : '';
                        return JSON.stringify({
                            remainingLen: remaining.length,
                            threadId: m ? m[1] : '',
                            hasBodySnippet: bodyTxt.indexOf(${JSONObject.quote(shortVerifySnippet)}) >= 0
                        });
                    })();
                    """.trimIndent(),
                    2000L,
                )
                val vObj = runCatching { JSONObject(verifyJson ?: "{}") }.getOrNull()
                val tCandidate = vObj?.optString("threadId").orEmpty()
                if (tCandidate.isNotBlank()) finalTid = tCandidate
                val cleared = (vObj?.optInt("remainingLen", 99) ?: 99) <= 2
                val appeared = vObj?.optBoolean("hasBodySnippet", false) == true
                if (cleared || appeared) {
                    sentConfirmed = true
                    break
                }
            }

            if (sentConfirmed) {
                AppLogger.success("WebViewDM", "پیام از طریق رابط وب دایرکت ارسال شد", "@$cleanTarget | thread=$finalTid")
                WebViewDmSendResult(sent = true, threadId = finalTid)
            } else {
                AppLogger.warn("WebViewDM", "ارسال پیام در دایرکت وب تأیید نشد", "@$cleanTarget")
                WebViewDmSendResult(sent = false, threadId = finalTid, error = "تأییدیه ارسال دایرکت در نسخه وب دریافت نشد")
            }
        }
    }

    /**
     * Scans https://www.instagram.com/direct/inbox/, /direct/requests/, and partner threads inside WebView
     * to capture XHR/GraphQL/LightSpeed payloads, latest message previews, and shared post URLs.
     */
    suspend fun scanDmInboxViaWebUi(
        partnerUsernames: List<String>,
        knownThreadIdsByUsername: Map<String, String>,
        cookieHeader: String,
        userAgent: String = "",
        partnerFullNamesByUsername: Map<String, String> = emptyMap(),
    ): WebViewDmScanResult {
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)

            val targetNamesLower = partnerUsernames.map { it.removePrefix("@").trim().lowercase() }.filter { it.isNotBlank() }.distinct()
            val targetNamesJson = JSONArray(targetNamesLower).toString()
            val fullNamesMapObj = JSONObject().apply {
                targetNamesLower.forEach { uname ->
                    val fname = partnerFullNamesByUsername[uname]?.trim()?.lowercase().orEmpty()
                    if (fname.length >= 2) put(uname, fname)
                }
            }
            val fullNamesMapJson = fullNamesMapObj.toString()

            val latestByUsername = mutableMapOf<String, String>()
            val threadIdByUsername = mutableMapOf<String, String>()
            val matchedInInbox = mutableSetOf<String>()
            val allPayloads = mutableListOf<String>()
            var latestOverall = ""

            suspend fun clearCapturedPayloads() {
                evalJsString(wv, "try{window.__igCapturedPayloads=[];}catch(e){}", 800L)
            }

            suspend fun scanFolderPage(folderUrl: String) {
                clearCapturedPayloads()
                val loaded = navigateAndWait(wv, folderUrl, 20000L) ?: return
                if (loaded.contains("accounts/login", ignoreCase = true)) return

                // Poll up to 9s for thread rows to hydrate in the 1280x900 desktop viewport
                for (step in 0 until 12) {
                    kotlinx.coroutines.delay(if (step == 0) 1100L else 650L)
                    if (step == 0 || step == 2) dismissBlockingDialogs(wv)
                    val readyCount = evalJsString(
                        wv,
                        """
                        (function(){
                            return String(document.querySelectorAll('a[href*="/direct/t/"], [role="listitem"], [role="grid"] [role="button"], [role="list"] [role="button"]').length);
                        })();
                        """.trimIndent(),
                        1500L,
                    )?.toIntOrNull() ?: 0
                    if (readyCount >= 2 && step >= 2) break
                }

                val inboxScanJs = """
                    (function(){
                        try {
                            var targets = $targetNamesJson;
                            var fullNames = $fullNamesMapJson;
                            var navIgnore = /^(primary|general|requests|hidden requests|messages|chats|home|search|explore|reels|notifications|create|profile|note|your note|new message|اصلی|عمومی|درخواست‌ها|درخواست‌های پیام|پیام‌ها|صفحه اصلی|جستجو|اکسپلور|ریلز|اعلان‌ها|ایجاد|پروفایل|یادداشت|یادداشت شما|پیام جدید)$/i;
                            var rows = document.querySelectorAll('a[href*="/direct/t/"], [role="listitem"], [role="grid"] [role="button"], [role="list"] [role="button"]');
                            var previews = {};
                            var threadIds = {};
                            var matchedNames = [];
                            var latestOverall = '';
                            for (var i = 0; i < rows.length; i++) {
                                var row = rows[i];
                                var href = row.getAttribute('href') || '';
                                var tidMatch = href.match(/\/direct\/t\/(\d+)/);
                                var tid = tidMatch ? tidMatch[1] : '';
                                var txt = (row.innerText || '').trim();
                                if (!txt || txt.length < 3 || txt.length > 420) continue;
                                var lines = txt.split('\n').map(function(s){ return s.trim(); }).filter(Boolean);
                                if (lines.length === 0) continue;
                                if (navIgnore.test(lines[0])) continue;
                                if (!latestOverall && (lines.length >= 2 || tid)) {
                                    latestOverall = lines.slice(0, 3).join(' — ');
                                }
                                var lowerTxt = txt.toLowerCase();
                                for (var t = 0; t < targets.length; t++) {
                                    var uname = targets[t];
                                    var fname = fullNames[uname] || '';
                                    if (lowerTxt.indexOf(uname) >= 0 || (fname && lowerTxt.indexOf(fname) >= 0)) {
                                        if (matchedNames.indexOf(uname) < 0) matchedNames.push(uname);
                                        if (!previews[uname]) previews[uname] = lines.slice(0, 3).join(' • ');
                                        if (tid && !threadIds[uname]) threadIds[uname] = tid;
                                    }
                                }
                            }
                            return JSON.stringify({
                                latestOverall: latestOverall,
                                previews: previews,
                                threadIds: threadIds,
                                matchedNames: matchedNames,
                                payloads: (window.__igCapturedPayloads || []).slice(0, 100)
                            });
                        } catch (e) {
                            return '{}';
                        }
                    })();
                """.trimIndent()

                val inboxRaw = evalJsString(wv, inboxScanJs, 4000L).orEmpty()
                val inboxObj = runCatching { JSONObject(inboxRaw) }.getOrNull() ?: JSONObject()
                if (latestOverall.isBlank()) {
                    latestOverall = inboxObj.optString("latestOverall")
                }
                inboxObj.optJSONObject("previews")?.let { pObj ->
                    val keys = pObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = pObj.optString(k)
                        if (v.isNotBlank() && !latestByUsername.containsKey(k)) latestByUsername[k] = v
                    }
                }
                inboxObj.optJSONObject("threadIds")?.let { tObj ->
                    val keys = tObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = tObj.optString(k)
                        if (v.isNotBlank() && !threadIdByUsername.containsKey(k)) threadIdByUsername[k] = v
                    }
                }
                inboxObj.optJSONArray("matchedNames")?.let { mArr ->
                    for (i in 0 until mArr.length()) {
                        val u = mArr.optString(i)
                        if (u.isNotBlank()) matchedInInbox.add(u)
                    }
                }
                inboxObj.optJSONArray("payloads")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val p = arr.optString(i)
                        if (p.isNotBlank() && p !in allPayloads) allPayloads.add(p)
                    }
                }
            }

            scanFolderPage("https://www.instagram.com/direct/inbox/")

            // Check Message Requests folder too if any partners haven't been spotted yet
            val missingFromPrimary = targetNamesLower.any { uname ->
                !matchedInInbox.contains(uname) && knownThreadIdsByUsername[uname].isNullOrBlank()
            }
            if (missingFromPrimary) {
                scanFolderPage("https://www.instagram.com/direct/requests/")
            }

            val threadMessagesByThreadId = mutableMapOf<String, List<String>>()
            val sharedPostUrlsByThreadId = mutableMapOf<String, List<String>>()
            val preApprovalPostUrlsByThreadId = mutableMapOf<String, List<String>>()
            val inspectedThreadIds = mutableSetOf<String>()
            val approvalAnchorFoundByThreadId = mutableMapOf<String, Boolean>()

            suspend fun readCurrentlyOpenThread(uname: String, fallbackTid: String): String {
                for (poll in 0 until 8) {
                    kotlinx.coroutines.delay(if (poll == 0) 900L else 600L)
                    if (poll == 0 || poll == 2) dismissBlockingDialogs(wv)
                    val probeCount = evalJsString(
                        wv,
                        """
                        (function(){
                            var scrollers = document.querySelectorAll('[role="grid"], [role="log"], [role="main"] div');
                            for (var sc = 0; sc < scrollers.length; sc++) {
                                var el = scrollers[sc];
                                if (el.scrollHeight > el.clientHeight + 20) {
                                    var fd = (window.getComputedStyle(el).flexDirection || '').toLowerCase();
                                    if (fd.indexOf('reverse') >= 0) {
                                        el.scrollTop = 0;
                                    } else {
                                        el.scrollTop = el.scrollHeight;
                                    }
                                }
                            }
                            return String(document.querySelectorAll('[role="row"], [role="gridcell"], a[href*="/p/"], a[href*="/reel/"]').length);
                        })();
                        """.trimIndent(),
                        1600L,
                    )?.toIntOrNull() ?: 0
                    if (probeCount >= 2 && poll >= 2) break
                }

                val readThreadJs = """
                    (function(){
                        try {
                            var href = window.location.href || '';
                            var m = href.match(/\/direct\/t\/(\d+)/);
                            var tid = m ? m[1] : '';
                            var preUrls = [];
                            var postUrls = [];

                            // Locate the lowest (most recent) confirmation bubble by actual visual bounding rect
                            var confirmBottom = -1;
                            var mainRoot = document.querySelector('[role="main"]') || document.body;
                            var textWalk = mainRoot ? mainRoot.querySelectorAll('div, span, p') : [];
                            for (var cw = 0; cw < textWalk.length; cw++) {
                                var ct = (textWalk[cw].innerText || '');
                                if (ct.length > 0 && ct.length < 360 &&
                                    (ct.indexOf('صفحه شما (@') >= 0 || ct.indexOf('از این پس هر پستی') >= 0)) {
                                    var cr = textWalk[cw].getBoundingClientRect();
                                    if (cr && (cr.height > 0 || cr.bottom > 0) && cr.bottom > confirmBottom) {
                                        confirmBottom = cr.bottom;
                                    }
                                }
                            }

                            var topRows = document.querySelectorAll('[role="row"]');
                            var rawRows = topRows.length > 0 ? topRows : document.querySelectorAll('[role="gridcell"]');
                            var sortedRows = [];
                            for (var ri = 0; ri < rawRows.length; ri++) {
                                var rr = rawRows[ri].getBoundingClientRect();
                                if (rr && (rr.height > 4 || rr.width > 20 || rr.top !== 0 || rr.bottom !== 0)) {
                                    sortedRows.push({ el: rawRows[ri], top: rr.top, bottom: rr.bottom });
                                }
                            }
                            // CRITICAL: Instagram Web renders chat with CSS column-reverse / virtualized translateY,
                            // so DOM order can be inverted! Sorting by rect.top guarantees genuine oldest->newest order.
                            sortedRows.sort(function(a, b) {
                                if (a.top !== b.top) return a.top - b.top;
                                return a.bottom - b.bottom;
                            });

                            var confirmIdx = -1;
                            if (sortedRows.length > 0) {
                                for (var r = 0; r < sortedRows.length; r++) {
                                    var rt = (sortedRows[r].el.innerText || '');
                                    if (rt.indexOf('صفحه شما (@') >= 0 || rt.indexOf('از این پس هر پستی') >= 0) {
                                        confirmIdx = r;
                                        if (sortedRows[r].bottom > confirmBottom) {
                                            confirmBottom = sortedRows[r].bottom;
                                        }
                                    }
                                }
                                for (var r2 = 0; r2 < sortedRows.length; r2++) {
                                    var rowObj = sortedRows[r2];
                                    var rowTxt = (rowObj.el.innerText || '');
                                    // Never treat our own bot replies or system bubbles as partner-shared posts
                                    if (rowTxt.indexOf('✅ استخراج شد') >= 0 ||
                                        rowTxt.indexOf('صفحه شما (@') >= 0 ||
                                        rowTxt.indexOf('از این پس هر پستی') >= 0 ||
                                        rowTxt.indexOf('کد اتصال هوشمند') >= 0) {
                                        continue;
                                    }
                                    var isPreByVisual = (confirmIdx >= 0 && r2 <= confirmIdx) ||
                                        (confirmBottom >= 0 && rowObj.top < (confirmBottom - 6));
                                    var rowSeen = {};
                                    var rowAnchors = rowObj.el.querySelectorAll('a[href*="/p/"], a[href*="/reel/"], a[href*="/tv/"], a[href*="/share/"], a[href*="l.instagram.com"], [href*="/p/"], [href*="/reel/"], [href*="/tv/"]');
                                    for (var aIdx = 0; aIdx < rowAnchors.length; aIdx++) {
                                        var rh = rowAnchors[aIdx].href || rowAnchors[aIdx].getAttribute('href') || '';
                                        if (rh && !rowSeen[rh]) {
                                            rowSeen[rh] = true;
                                            if (isPreByVisual) {
                                                preUrls.push(rh);
                                            } else {
                                                postUrls.push(rh);
                                            }
                                        }
                                    }
                                }
                            } else {
                                var anchors = document.querySelectorAll('a[href*="/p/"], a[href*="/reel/"], a[href*="/tv/"], a[href*="/share/"], a[href*="l.instagram.com"], [href*="/p/"], [href*="/reel/"], [href*="/tv/"]');
                                var sortedAnchors = [];
                                for (var ai = 0; ai < anchors.length; ai++) {
                                    var anc = anchors[ai];
                                    var h = anc.href || anc.getAttribute('href') || '';
                                    if (!h) continue;
                                    var bubble = anc.closest('[role="row"], [role="presentation"], div');
                                    var bTxt = bubble ? (bubble.innerText || '') : '';
                                    if (bTxt.indexOf('✅ استخراج شد') >= 0 ||
                                        bTxt.indexOf('صفحه شما (@') >= 0 ||
                                        bTxt.indexOf('کد اتصال هوشمند') >= 0) {
                                        continue;
                                    }
                                    var ar = anc.getBoundingClientRect();
                                    var topVal = ar ? ar.top : 0;
                                    sortedAnchors.push({ href: h, top: topVal });
                                }
                                sortedAnchors.sort(function(a, b) { return a.top - b.top; });
                                for (var i = 0; i < sortedAnchors.length; i++) {
                                    if (confirmBottom >= 0 && sortedAnchors[i].top < (confirmBottom - 6)) {
                                        preUrls.push(sortedAnchors[i].href);
                                    } else {
                                        postUrls.push(sortedAnchors[i].href);
                                    }
                                }
                            }
                            var msgs = [];
                            var seenMsg = {};
                            var msgEls = [];
                            var nodes = document.querySelectorAll('[role="row"] [dir="auto"], [role="gridcell"] [dir="auto"], main [dir="auto"]');
                            for (var j = 0; j < nodes.length; j++) {
                                var nr = nodes[j].getBoundingClientRect();
                                msgEls.push({ txt: (nodes[j].innerText || '').trim(), top: nr ? nr.top : j });
                            }
                            msgEls.sort(function(a, b) { return a.top - b.top; });
                            for (var mj = 0; mj < msgEls.length; mj++) {
                                var t = msgEls[mj].txt;
                                if (t.length >= 2 && t.length <= 450 && !seenMsg[t]) {
                                    seenMsg[t] = true;
                                    msgs.push(t);
                                }
                            }
                            var payloads = (window.__igCapturedPayloads || []).slice(0, 100);
                            var scripts = document.querySelectorAll('script[type="application/json"]');
                            for (var s = 0; s < scripts.length && payloads.length < 130; s++) {
                                var st = scripts[s].textContent || '';
                                if (st.length > 60 && (st.indexOf('xma') >= 0 || st.indexOf('thread') >= 0 || st.indexOf('shortcode') >= 0 || st.indexOf('code') >= 0)) {
                                    payloads.push(st);
                                }
                            }
                            return JSON.stringify({
                                threadId: tid,
                                rowCount: sortedRows.length,
                                approvalAnchorFound: (confirmIdx >= 0 || confirmBottom >= 0),
                                preUrls: preUrls,
                                urls: postUrls,
                                msgs: msgs.slice(-40),
                                payloads: payloads
                            });
                        } catch (e) {
                            return '{}';
                        }
                    })();
                """.trimIndent()
                val rawThread = evalJsString(wv, readThreadJs, 3500L).orEmpty()
                val tObj = runCatching { JSONObject(rawThread) }.getOrNull() ?: return fallbackTid
                val liveUrlTid = tObj.optString("threadId")
                val rowCount = tObj.optInt("rowCount", 0)
                val approvalAnchorFound = tObj.optBoolean("approvalAnchorFound", false)
                val actualTid = liveUrlTid.ifBlank { fallbackTid }.ifBlank { "web_$uname" }
                if (actualTid.isNotBlank() && !actualTid.startsWith("web_")) {
                    threadIdByUsername[uname] = actualTid
                }
                val preList = mutableListOf<String>()
                tObj.optJSONArray("preUrls")?.let { uArr ->
                    for (i in 0 until uArr.length()) {
                        val u = uArr.optString(i)
                        if (u.isNotBlank()) preList.add(u)
                    }
                }
                if (preList.isNotEmpty()) {
                    val existingPre = preApprovalPostUrlsByThreadId.getOrPut(actualTid) { mutableListOf() }.toMutableList()
                    existingPre.addAll(preList)
                    preApprovalPostUrlsByThreadId[actualTid] = existingPre
                }

                val urlList = mutableListOf<String>()
                tObj.optJSONArray("urls")?.let { uArr ->
                    for (i in 0 until uArr.length()) {
                        val u = uArr.optString(i)
                        if (u.isNotBlank()) urlList.add(u)
                    }
                }
                if (urlList.isNotEmpty()) {
                    val existing = sharedPostUrlsByThreadId.getOrPut(actualTid) { mutableListOf() }.toMutableList()
                    existing.addAll(urlList)
                    sharedPostUrlsByThreadId[actualTid] = existing
                }

                val msgList = mutableListOf<String>()
                tObj.optJSONArray("msgs")?.let { mArr ->
                    for (i in 0 until mArr.length()) {
                        val m = mArr.optString(i)
                        if (m.isNotBlank()) msgList.add(m)
                    }
                }
                if (msgList.isNotEmpty()) {
                    threadMessagesByThreadId[actualTid] = msgList
                    msgList.lastOrNull()?.let { latest ->
                        latestByUsername[uname] = latest.take(140)
                        if (latestOverall.isBlank()) latestOverall = "@$uname: ${latest.take(140)}"
                    }
                }
                tObj.optJSONArray("payloads")?.let { pArr ->
                    for (i in 0 until pArr.length()) {
                        val p = pArr.optString(i)
                        if (p.isNotBlank() && p !in allPayloads) allPayloads.add(p)
                    }
                }
                val actuallyInspected = rowCount > 0 || msgList.isNotEmpty() || preList.isNotEmpty() || urlList.isNotEmpty() || liveUrlTid.isNotBlank()
                if (actuallyInspected && actualTid.isNotBlank()) {
                    inspectedThreadIds.add(actualTid)
                    inspectedThreadIds.add("web_$uname")
                    approvalAnchorFoundByThreadId[actualTid] = approvalAnchorFound
                    approvalAnchorFoundByThreadId["web_$uname"] = approvalAnchorFound
                }
                return actualTid
            }

            var inspectedCount = 0
            for (uname in targetNamesLower.take(6)) {
                val knownTid = threadIdByUsername[uname].orEmpty()
                    .ifBlank { knownThreadIdsByUsername[uname].orEmpty() }
                    .takeUnless { it.startsWith("web_") }.orEmpty()
                if (knownTid.isNotBlank()) {
                    clearCapturedPayloads()
                    val threadLoaded = navigateAndWait(wv, "https://www.instagram.com/direct/t/$knownTid/", 16000L)
                    if (threadLoaded != null) {
                        readCurrentlyOpenThread(uname, knownTid)
                        inspectedCount++
                    }
                } else {
                    val fname = partnerFullNamesByUsername[uname]?.trim()?.lowercase().orEmpty()
                    // Click the conversation row directly inside inbox/requests if no <a href="/direct/t/..."> existed
                    var clickedRow = false
                    for (folderUrl in listOf("https://www.instagram.com/direct/inbox/", "https://www.instagram.com/direct/requests/")) {
                        clearCapturedPayloads()
                        val loaded = navigateAndWait(wv, folderUrl, 16000L) ?: continue
                        if (loaded.contains("accounts/login", ignoreCase = true)) continue
                        kotlinx.coroutines.delay(1800L)
                        dismissBlockingDialogs(wv)
                        val clickRes = evalJsString(
                            wv,
                            """
                            (function(){
                                var uname = ${JSONObject.quote(uname)};
                                var fname = ${JSONObject.quote(fname)};
                                var rows = document.querySelectorAll('a[href*="/direct/t/"], [role="listitem"], [role="grid"] [role="button"], [role="list"] [role="button"]');
                                for (var i = 0; i < rows.length; i++) {
                                    var t = (rows[i].innerText || '').toLowerCase();
                                    if (t.indexOf(uname) >= 0 || (fname && fname.length >= 2 && t.indexOf(fname) >= 0)) {
                                        rows[i].click();
                                        return 'clicked';
                                    }
                                }
                                return 'not_found';
                            })();
                            """.trimIndent(),
                            2000L,
                        ).orEmpty()
                        if (clickRes == "clicked") {
                            clickedRow = true
                            break
                        }
                    }
                    // Final fallback: open profile page and click Message / پیام so the DM thread opens directly
                    if (!clickedRow) {
                        clearCapturedPayloads()
                        val profLoaded = navigateAndWait(wv, "https://www.instagram.com/$uname/", 18000L)
                        if (profLoaded != null && !profLoaded.contains("accounts/login", ignoreCase = true)) {
                            for (pStep in 0 until 4) {
                                kotlinx.coroutines.delay(if (pStep == 0) 1500L else 700L)
                                dismissBlockingDialogs(wv)
                                val msgClick = evalJsString(
                                    wv,
                                    """
                                    (function(){
                                        var btns = document.querySelectorAll('header [role="button"], header button, main [role="button"], main button, [role="button"], button');
                                        for (var i = 0; i < btns.length; i++) {
                                            var t = (btns[i].innerText || btns[i].getAttribute('aria-label') || '').trim();
                                            if (/^(message|send message|پیام|ارسال پیام)$/i.test(t)) {
                                                btns[i].click();
                                                return 'clicked';
                                            }
                                        }
                                        return 'no_btn';
                                    })();
                                    """.trimIndent(),
                                    1800L,
                                ).orEmpty()
                                if (msgClick == "clicked") {
                                    for (wStep in 0 until 8) {
                                        kotlinx.coroutines.delay(700L)
                                        val inThread = evalJsString(
                                            wv,
                                            """
                                            (function(){
                                                var href = window.location.href || '';
                                                return /\/direct\/t\/\d+/.test(href) ? 'yes' : 'no';
                                            })();
                                            """.trimIndent(),
                                            1000L,
                                        ).orEmpty()
                                        if (inThread == "yes") {
                                            clickedRow = true
                                            break
                                        }
                                    }
                                    break
                                }
                            }
                        }
                    }
                    if (clickedRow) {
                        readCurrentlyOpenThread(uname, "")
                        inspectedCount++
                    }
                }
            }

            AppLogger.info(
                "WebViewDM",
                "اسکن وب دایرکت انجام شد",
                "threads=$inspectedCount • inspected=${inspectedThreadIds.size} • pre=${preApprovalPostUrlsByThreadId.values.sumOf { it.size }} • post=${sharedPostUrlsByThreadId.values.sumOf { it.size }} • payloads=${allPayloads.size}",
            )
            WebViewDmScanResult(
                capturedPayloads = allPayloads,
                latestInboxSnippet = latestOverall,
                latestSnippetByUsername = latestByUsername,
                threadIdByUsername = threadIdByUsername,
                threadMessagesByThreadId = threadMessagesByThreadId,
                sharedPostUrlsByThreadId = sharedPostUrlsByThreadId,
                preApprovalPostUrlsByThreadId = preApprovalPostUrlsByThreadId,
                inspectedThreadIds = inspectedThreadIds,
                approvalAnchorFoundByThreadId = approvalAnchorFoundByThreadId,
            )
        }
    }

    /**
     * Opens a comment permalink in WebView, expands comments if needed, scrolls target comment row into
     * view, performs a real 2.3-second Android MotionEvent + JS long-press on its heart icon (and
     * falls back to clicking "N likes"), paginates the likers dialog, and returns DOM + XHR likers.
     */
    suspend fun fetchCommentLikersViaWebUi(
        commentUrl: String,
        commentId: String,
        commentUsername: String,
        cookieHeader: String,
        userAgent: String = "",
    ): WebViewCommentLikersResult {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(commentUrl)) return WebViewCommentLikersResult()
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)
            val loaded = navigateAndWait(wv, commentUrl, 19000L) ?: return@withLock WebViewCommentLikersResult()
            if (loaded.contains("accounts/login", ignoreCase = true)) return@withLock WebViewCommentLikersResult()

            kotlinx.coroutines.delay(1900L)
            dismissBlockingDialogs(wv)

            // 1. Expand "View all comments" / "View replies" if collapsed
            evalJsString(
                wv,
                """
                (function(){
                    var btns = document.querySelectorAll('button, [role="button"], a, span');
                    for (var i = 0; i < btns.length; i++) {
                        var t = (btns[i].innerText || '').trim();
                        if (/^(view all|view hidden|load more|view \d+ repl|مشاهده همه|بارگذاری|نمایش پاسخ)/i.test(t) && t.length < 60) {
                            try { (btns[i].closest('button, [role="button"], a') || btns[i]).click(); } catch (e) {}
                        }
                    }
                    return 'expanded';
                })();
                """.trimIndent(),
                1800L,
            )
            kotlinx.coroutines.delay(900L)

            // 2. Locate target comment row, scroll into center, and extract normalized heart coordinates
            val targetCoordsJson = evalJsString(
                wv,
                """
                (function(){
                    try {
                        var cid = ${JSONObject.quote(commentId)};
                        var uname = ${JSONObject.quote(commentUsername.lowercase())};
                        var row = null;
                        var cLink = cid ? document.querySelector('a[href*="/c/' + cid + '"]') : null;
                        if (cLink) {
                            row = cLink.closest('li, ul, article > div, div[role="button"]') || cLink.parentElement;
                            if (row && row.parentElement && (row.innerText || '').length < 25) {
                                row = row.parentElement;
                            }
                        }
                        if (!row && uname) {
                            var nodes = document.querySelectorAll('li, ul, div');
                            for (var i = 0; i < nodes.length; i++) {
                                var txt = (nodes[i].innerText || '').toLowerCase();
                                if (txt.indexOf(uname) >= 0 && txt.length >= 6 && txt.length < 480) {
                                    var hasHeart = nodes[i].querySelector('svg[aria-label*="Like"], svg[aria-label*="Unlike"], svg[aria-label*="پسند"]');
                                    if (hasHeart) {
                                        row = nodes[i];
                                        break;
                                    }
                                }
                            }
                        }
                        if (row && row.scrollIntoView) {
                            row.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
                        }
                        var scope = row || document;
                        var heart = scope.querySelector('svg[aria-label*="Like"], svg[aria-label*="Unlike"], svg[aria-label*="پسند"]');
                        if (!heart) {
                            var btns = scope.querySelectorAll('button, [role="button"]');
                            for (var b = 0; b < btns.length; b++) {
                                var al = (btns[b].getAttribute('aria-label') || '').toLowerCase();
                                if (al.indexOf('like') >= 0 || al.indexOf('پسند') >= 0) {
                                    heart = btns[b];
                                    break;
                                }
                            }
                        }
                        if (!heart) return JSON.stringify({ found: false });
                        var rect = heart.getBoundingClientRect();
                        if (!rect || rect.width <= 0 || rect.height <= 0) return JSON.stringify({ found: false });
                        var vw = Math.max(window.innerWidth || 1280, 1);
                        var vh = Math.max(window.innerHeight || 900, 1);
                        var nx = (rect.left + rect.width / 2) / vw;
                        var ny = (rect.top + rect.height / 2) / vh;
                        // Trigger JS hold start simultaneously
                        var targetEl = heart.closest('button, [role="button"]') || heart;
                        var cx = rect.left + rect.width / 2;
                        var cy = rect.top + rect.height / 2;
                        try {
                            targetEl.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, clientX: cx, clientY: cy, button: 0, pressure: 0.7 }));
                            targetEl.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, clientX: cx, clientY: cy }));
                        } catch (e) {}
                        window.__icHeartHoldEl = targetEl;
                        window.__icHeartHoldCx = cx;
                        window.__icHeartHoldCy = cy;
                        return JSON.stringify({ found: true, nx: nx, ny: ny });
                    } catch (err) {
                        return JSON.stringify({ found: false });
                    }
                })();
                """.trimIndent(),
                2500L,
            ).orEmpty()

            val coordObj = runCatching { JSONObject(targetCoordsJson) }.getOrNull()
            if (coordObj?.optBoolean("found", false) == true) {
                val nx = coordObj.optDouble("nx", 0.5).toFloat().coerceIn(0.02f, 0.98f)
                val ny = coordObj.optDouble("ny", 0.5).toFloat().coerceIn(0.02f, 0.98f)
                val downTime = SystemClock.uptimeMillis()
                withContext(Dispatchers.Main) {
                    val px = nx * wv.width.coerceAtLeast(320)
                    val py = ny * wv.height.coerceAtLeast(480)
                    val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, px, py, 0)
                    wv.dispatchTouchEvent(downEvent)
                    downEvent.recycle()
                }
                // Real 2.35s hold on comment heart icon as Instagram mobile/web recognizes long-press
                kotlinx.coroutines.delay(2350L)
                withContext(Dispatchers.Main) {
                    val upTime = SystemClock.uptimeMillis()
                    val px = nx * wv.width.coerceAtLeast(320)
                    val py = ny * wv.height.coerceAtLeast(480)
                    val upEvent = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, px, py, 0)
                    wv.dispatchTouchEvent(upEvent)
                    upEvent.recycle()
                }
                evalJsString(
                    wv,
                    """
                    (function(){
                        try {
                            var el = window.__icHeartHoldEl;
                            var cx = window.__icHeartHoldCx || 0;
                            var cy = window.__icHeartHoldCy || 0;
                            if (el) {
                                el.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, clientX: cx, clientY: cy }));
                                el.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, clientX: cx, clientY: cy }));
                            }
                        } catch (e) {}
                        return 'released';
                    })();
                    """.trimIndent(),
                    1200L,
                )
                kotlinx.coroutines.delay(1100L)
            }

            // 3. Check if likers modal opened from the heart hold; if not, click explicit "N likes / پسند" text link
            val dialogAlreadyOpen = evalJsString(
                wv,
                "String(document.querySelectorAll('[role=\"dialog\"]').length > 0)",
                1200L,
            ) == "true"

            if (!dialogAlreadyOpen) {
                val clickLikesJs = """
                    (function(){
                        var cid = ${JSONObject.quote(commentId)};
                        var uname = ${JSONObject.quote(commentUsername.lowercase())};
                        var targetedLink = cid ? document.querySelector('a[href*="/c/' + cid + '"]') : null;
                        var container = targetedLink ? (targetedLink.closest('li, ul, div[role="button"], div') || document) : document;
                        var candidates = container.querySelectorAll('a[href*="liked_by"], button, [role="button"], span');
                        for (var i = 0; i < candidates.length; i++) {
                            var t = (candidates[i].innerText || '').trim();
                            if (/^\d[\d,.\s]*\s*(likes?|پسند)/i.test(t) || /^(1\s*like|1\s*پسند)$/i.test(t)) {
                                (candidates[i].closest('a, button, [role="button"]') || candidates[i]).click();
                                return 'clicked_targeted:' + t;
                            }
                        }
                        var all = document.querySelectorAll('a[href*="/c/' + cid + '"], li, div');
                        for (var j = 0; j < all.length; j++) {
                            var blockTxt = (all[j].innerText || '').toLowerCase();
                            if (uname && blockTxt.indexOf(uname) >= 0 && blockTxt.length < 400) {
                                var subBtns = all[j].querySelectorAll('button, [role="button"], span, a');
                                for (var k = 0; k < subBtns.length; k++) {
                                    var st = (subBtns[k].innerText || '').trim();
                                    if (/^\d[\d,.\s]*\s*(likes?|پسند)/i.test(st)) {
                                        (subBtns[k].closest('a, button, [role="button"]') || subBtns[k]).click();
                                        return 'clicked_uname:' + st;
                                    }
                                }
                            }
                        }
                        return 'not_clicked';
                    })();
                """.trimIndent()
                val clickRes = evalJsString(wv, clickLikesJs, 2500L).orEmpty()
                if (clickRes.startsWith("clicked_")) {
                    kotlinx.coroutines.delay(1500L)
                }
            }

            // 4. Scroll the open [role="dialog"] up to 4 times to paginate liker lists
            for (scrollStep in 0 until 4) {
                val scrolled = evalJsString(
                    wv,
                    """
                    (function(){
                        var dialogs = document.querySelectorAll('[role="dialog"]');
                        if (dialogs.length === 0) return 'no_dialog';
                        var dlg = dialogs[dialogs.length - 1];
                        var divs = dlg.querySelectorAll('div');
                        var best = null;
                        for (var i = 0; i < divs.length; i++) {
                            if (divs[i].scrollHeight > divs[i].clientHeight + 20) {
                                best = divs[i];
                                break;
                            }
                        }
                        if (best) {
                            var prev = best.scrollTop;
                            best.scrollTop = best.scrollTop + best.clientHeight * 0.85;
                            return best.scrollTop > prev ? 'scrolled' : 'at_end';
                        }
                        return 'no_scroller';
                    })();
                    """.trimIndent(),
                    1500L,
                ).orEmpty()
                if (scrolled == "no_dialog" || scrolled == "at_end") break
                kotlinx.coroutines.delay(650L)
            }

            val scrapeRaw = evalJsString(
                wv,
                """
                (function(){
                    var users = [];
                    var seen = {};
                    var dialogs = document.querySelectorAll('[role="dialog"]');
                    for (var d = 0; d < dialogs.length; d++) {
                        var links = dialogs[d].querySelectorAll('a[href^="/"]');
                        for (var i = 0; i < links.length; i++) {
                            var href = links[i].getAttribute('href') || '';
                            var m = href.match(/^\/([A-Za-z0-9._]{2,35})\/?$/);
                            if (!m) continue;
                            var uname = m[1];
                            if (/^(explore|p|reel|tv|direct|accounts|stories)$/i.test(uname)) continue;
                            if (seen[uname.toLowerCase()]) continue;
                            seen[uname.toLowerCase()] = true;
                            var row = links[i].closest('div[role="button"], div') || links[i].parentElement;
                            var img = row ? row.querySelector('img') : null;
                            var rowLines = row ? (row.innerText || '').split('\n').map(function(s){ return s.trim(); }).filter(Boolean) : [];
                            var fullName = '';
                            for (var l = 0; l < rowLines.length; l++) {
                                if (rowLines[l].toLowerCase() !== uname.toLowerCase() && !/^(follow|following|دنبال کردن|دنبال شده)$/i.test(rowLines[l])) {
                                    fullName = rowLines[l];
                                    break;
                                }
                            }
                            users.push({
                                username: uname,
                                fullName: fullName,
                                profilePicUrl: img ? (img.currentSrc || img.src || '') : ''
                            });
                        }
                    }
                    return JSON.stringify({
                        users: users,
                        payloads: (window.__igCapturedPayloads || []).slice(0, 100)
                    });
                })();
                """.trimIndent(),
                3000L,
            ).orEmpty()

            val parsedObj = runCatching { JSONObject(scrapeRaw) }.getOrNull() ?: JSONObject()
            val usersArr = parsedObj.optJSONArray("users") ?: JSONArray()
            val domUsers = buildList {
                for (i in 0 until usersArr.length()) {
                    val u = usersArr.optJSONObject(i) ?: continue
                    val uname = u.optString("username")
                    if (uname.isNotBlank()) {
                        add(
                            WebViewCommentLiker(
                                username = uname,
                                fullName = u.optString("fullName"),
                                profilePicUrl = u.optString("profilePicUrl"),
                            ),
                        )
                    }
                }
            }
            val payArr = parsedObj.optJSONArray("payloads") ?: JSONArray()
            val payloads = buildList {
                for (i in 0 until payArr.length()) {
                    val p = payArr.optString(i)
                    if (p.isNotBlank()) add(p)
                }
            }
            WebViewCommentLikersResult(users = domUsers, capturedPayloads = payloads)
        }
    }

    private inner class BridgeJsInterface {
        @JavascriptInterface
        fun onFetchDone(
            reqId: String,
            status: Int,
            finalUrl: String,
            claim: String,
            body: String,
            error: String,
        ) {
            val deferred = pendingFetches[reqId] ?: return
            mainHandler.post {
                deferred.complete(
                    WebViewFetchResult(
                        status = status,
                        finalUrl = finalUrl,
                        body = body,
                        wwwClaim = claim,
                        error = error,
                    ),
                )
            }
        }
    }

    companion object {
        @Volatile
        private var instance: WebViewInstagramBridge? = null

        fun getInstance(context: Context): WebViewInstagramBridge {
            return instance ?: synchronized(this) {
                instance ?: WebViewInstagramBridge(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
