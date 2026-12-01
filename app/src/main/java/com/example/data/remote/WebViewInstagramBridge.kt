package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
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

data class WebViewDmScanResult(
    val capturedPayloads: List<String> = emptyList(),
    val latestInboxSnippet: String = "",
    val latestSnippetByUsername: Map<String, String> = emptyMap(),
    val threadIdByUsername: Map<String, String> = emptyMap(),
    val threadMessagesByThreadId: Map<String, List<String>> = emptyMap(),
    val sharedPostUrlsByThreadId: Map<String, List<String>> = emptyMap(),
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
                    if (txt.length < 60 || txt.length > 650000) return;
                    var trimmed = txt.trim();
                    if (!(trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[')) return;
                    if (window.__igCapturedPayloads.length < 65) {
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

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureWebViewOnMain(userAgent: String): WebView = withContext(Dispatchers.Main) {
        val existing = webView
        if (existing != null) {
            if (userAgent.isNotBlank() && lastSyncedUserAgent != userAgent) {
                existing.settings.userAgentString = userAgent
                lastSyncedUserAgent = userAgent
            }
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

            val maxSteps = if (isTagOrExplore) 12 else 10
            for (step in 0 until maxSteps) {
                kotlinx.coroutines.delay(if (step == 0) 850L else 540L)
                if ((step == 2 || step == 5) && !isAccountsPage) {
                    withContext(Dispatchers.Main) {
                        wv.evaluateJavascript("try { window.scrollBy(0, 480); } catch(e){}", null)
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
                    isTagOrExplore -> (linkCount >= 6 && step >= 2) || (pCount >= 3 && step >= 3) || (linkCount >= 1 && step >= 6)
                    else -> (hasStats && pCount >= 1 && step >= 1) || (hasStats && bodyLen > 120 && step >= 2)
                }
                if (hydrated) break
            }

            // Optionally click the top username heading (or Options -> About this account) on profile pages
            var aboutDialogText = ""
            if (clickAboutDialog && !isTagOrExplore && !isAccountsPage) {
                val clickAboutScript = """
                    (function() {
                        try {
                            window.scrollTo(0, 0);
                            var pathPart = (window.location.pathname || '').split('/').filter(Boolean)[0] || '';
                            var targetName = pathPart.toLowerCase();
                            var candidates = document.querySelectorAll('header h1, header h2, header [role="button"], header span, main h2, main h1');
                            for (var i = 0; i < candidates.length; i++) {
                                var el = candidates[i];
                                var t = (el.innerText || el.textContent || '').trim().replace(/^@/, '').toLowerCase();
                                if (t && targetName && (t === targetName || t.indexOf(targetName) === 0) && t.length <= targetName.length + 4) {
                                    var clickable = el.closest('[role="button"], button, a') || el;
                                    clickable.click();
                                    return 'clicked_username';
                                }
                            }
                            var moreBtn = document.querySelector('header svg[aria-label*="Options"], header svg[aria-label*="More"], header svg[aria-label*="گزینه"], header [aria-label*="Options"], header [aria-label*="More"]');
                            if (moreBtn) {
                                var btnParent = moreBtn.closest('[role="button"], button') || moreBtn;
                                btnParent.click();
                                return 'clicked_options';
                            }
                            return 'not_found';
                        } catch (e) {
                            return 'err';
                        }
                    })();
                """.trimIndent()

                val clickRes = evalJsString(wv, clickAboutScript, 2500L).orEmpty()
                if (clickRes == "clicked_options") {
                    kotlinx.coroutines.delay(900L)
                    val clickMenuItemJs = """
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
                    """.trimIndent()
                    evalJsString(wv, clickMenuItemJs, 2000L)
                }

                if (clickRes != "not_found" && clickRes != "err") {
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

                    for (step in 0 until 7) {
                        kotlinx.coroutines.delay(if (step == 0) 950L else 550L)
                        val dlg = evalJsString(wv, readDialogJs, 2000L).orEmpty()
                        if (dlg.contains("Date joined", ignoreCase = true) ||
                            dlg.contains("Former usernames", ignoreCase = true) ||
                            dlg.contains("تاریخ پیوستن") ||
                            dlg.contains("نام‌های کاربری قبلی")
                        ) {
                            aboutDialogText = dlg
                            break
                        }
                        if (dlg.contains("About this account", ignoreCase = true) || dlg.contains("درباره این حساب")) {
                            // Sometimes Instagram shows an intermediate sheet where you click "About this account"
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
                        AppLogger.success("WebView", "مودال «درباره این حساب» با کلیک روی نام کاربری خوانده شد")
                    }
                }
            }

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
                        for (var j = 0; j < anchors.length && links.length < 48; j++) {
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
                        var bodyText = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 7000) : '';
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
                            viewerId: vMatch ? vMatch[1] : '',
                            viewerUsername: uMatch ? uMatch[1] : '',
                            scripts: scripts,
                            capturedPayloads: (window.__igCapturedPayloads || []).slice(0, 65),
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
                            viewerId = obj.optString("viewerId"),
                            viewerUsername = obj.optString("viewerUsername"),
                            jsonScripts = list,
                            capturedApiPayloads = capList,
                            renderedBodyText = obj.optString("bodyText"),
                            renderedPostLinks = postLinks,
                            aboutDialogText = aboutDialogText,
                        )
                    }.getOrNull()
                    snapDeferred.complete(parsed)
                }
            }
            val snap = withTimeoutOrNull(7000L) { snapDeferred.await() }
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

    /**
     * Sends a DM using Instagram's live web UI inside Chromium (works even when REST broadcast/text is disabled or LightSpeed is active).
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

            val startUrl = if (existingThreadId.isNotBlank()) {
                "https://www.instagram.com/direct/t/$existingThreadId/"
            } else {
                "https://www.instagram.com/direct/new/"
            }
            val loaded = navigateAndWait(wv, startUrl, 20000L)
                ?: return@withLock WebViewDmSendResult(sent = false, error = "مهلت بارگذاری صفحه دایرکت تمام شد")
            if (loaded.contains("accounts/login", ignoreCase = true)) {
                return@withLock WebViewDmSendResult(sent = false, error = "نیاز به ورود مجدد به اینستاگرام در مرورگر")
            }

            kotlinx.coroutines.delay(2200L)

            // Dismiss any "Turn on Notifications" modal if present
            evalJsString(
                wv,
                """
                (function(){
                    var btns = document.querySelectorAll('[role="dialog"] button');
                    for (var i = 0; i < btns.length; i++) {
                        var t = (btns[i].innerText || '').trim();
                        if (/not now|cancel|بعداً|الان نه|لغو/i.test(t)) { btns[i].click(); return 'dismissed'; }
                    }
                    return 'none';
                })();
                """.trimIndent(),
                1500L,
            )

            // If we opened /direct/new/, search for targetUsername and open the chat
            if (existingThreadId.isBlank()) {
                val searchRes = evalJsString(
                    wv,
                    """
                    (function(){
                        var uname = ${JSONObject.quote(cleanTarget)};
                        var inp = document.querySelector('input[name="queryBox"], input[placeholder*="Search"], input[placeholder*="جستجو"]');
                        if (!inp) return 'no_input';
                        inp.focus();
                        var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                        setter.call(inp, uname);
                        inp.dispatchEvent(new Event('input', { bubbles: true }));
                        inp.dispatchEvent(new Event('change', { bubbles: true }));
                        return 'typed';
                    })();
                    """.trimIndent(),
                    2500L,
                ).orEmpty()

                if (searchRes == "no_input") {
                    // Maybe /direct/new/ wasn't opened on mobile layout; try /direct/inbox/ and New Message button
                    navigateAndWait(wv, "https://www.instagram.com/direct/inbox/", 16000L)
                    kotlinx.coroutines.delay(1800L)
                    evalJsString(
                        wv,
                        """
                        (function(){
                            var b = document.querySelector('[aria-label*="New message"], [aria-label*="پیام جدید"], svg[aria-label*="New message"]');
                            if (b) { (b.closest('[role="button"], button, a') || b).click(); return 'opened_compose'; }
                            var all = document.querySelectorAll('[role="button"], button');
                            for (var i=0;i<all.length;i++){
                                if (/send message|ارسال پیام/i.test(all[i].innerText || '')) { all[i].click(); return 'opened_compose'; }
                            }
                            return 'none';
                        })();
                        """.trimIndent(),
                        2000L,
                    )
                    kotlinx.coroutines.delay(1200L)
                    evalJsString(
                        wv,
                        """
                        (function(){
                            var uname = ${JSONObject.quote(cleanTarget)};
                            var inp = document.querySelector('input[name="queryBox"], input[placeholder*="Search"], input[placeholder*="جستجو"]');
                            if (!inp) return 'no_input';
                            inp.focus();
                            var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                            setter.call(inp, uname);
                            inp.dispatchEvent(new Event('input', { bubbles: true }));
                            return 'typed';
                        })();
                        """.trimIndent(),
                        2000L,
                    )
                }

                kotlinx.coroutines.delay(2100L)

                val selectRes = evalJsString(
                    wv,
                    """
                    (function(){
                        var targetLower = ${JSONObject.quote(cleanTarget.lowercase())};
                        var rows = document.querySelectorAll('[role="dialog"] [role="button"], [role="dialog"] label, div[role="button"], [role="option"]');
                        var picked = false;
                        for (var i = 0; i < rows.length; i++) {
                            var txt = (rows[i].innerText || '').trim().toLowerCase();
                            if (!txt) continue;
                            var lines = txt.split('\n').map(function(s){ return s.trim().replace(/^@/, ''); });
                            if (lines.indexOf(targetLower) >= 0) {
                                rows[i].click();
                                picked = true;
                                break;
                            }
                        }
                        if (!picked) {
                            for (var j = 0; j < rows.length; j++) {
                                var txt2 = (rows[j].innerText || '').trim().toLowerCase();
                                if (txt2.indexOf(targetLower) >= 0 && txt2.length < 100) {
                                    rows[j].click();
                                    picked = true;
                                    break;
                                }
                            }
                        }
                        return picked ? 'picked' : 'not_picked';
                    })();
                    """.trimIndent(),
                    2500L,
                ).orEmpty()

                if (selectRes == "picked") {
                    kotlinx.coroutines.delay(700L)
                    evalJsString(
                        wv,
                        """
                        (function(){
                            var btns = document.querySelectorAll('[role="dialog"] [role="button"], [role="dialog"] button, [role="button"], button');
                            for (var i = 0; i < btns.length; i++) {
                                var t = (btns[i].innerText || '').trim();
                                if (/^(chat|next|گفتگو|بعدی|شروع چت)$/i.test(t)) {
                                    btns[i].click();
                                    return 'clicked_chat';
                                }
                            }
                            return 'no_chat_btn';
                        })();
                        """.trimIndent(),
                        2000L,
                    )
                }
            }

            // Wait up to 4.5s for the message composer textbox to appear
            var resolvedThreadId = existingThreadId
            var composerReady = false
            for (step in 0 until 8) {
                kotlinx.coroutines.delay(650L)
                val statusJson = evalJsString(
                    wv,
                    """
                    (function(){
                        var box = document.querySelector('div[role="textbox"][contenteditable="true"], div[contenteditable="true"], textarea[placeholder*="Message"], textarea[placeholder*="پیام"]');
                        var href = window.location.href || '';
                        var m = href.match(/\/direct\/t\/(\d+)/);
                        return JSON.stringify({ hasBox: !!box, threadId: m ? m[1] : '' });
                    })();
                    """.trimIndent(),
                    1800L,
                )
                val obj = runCatching { JSONObject(statusJson ?: "{}") }.getOrNull()
                val tid = obj?.optString("threadId").orEmpty()
                if (tid.isNotBlank()) resolvedThreadId = tid
                if (obj?.optBoolean("hasBox", false) == true) {
                    composerReady = true
                    break
                }
            }

            if (!composerReady) {
                AppLogger.warn("WebViewDM", "کادر تایپ پیام در دایرکت وب پیدا نشد", cleanTarget)
                return@withLock WebViewDmSendResult(
                    sent = false,
                    threadId = resolvedThreadId,
                    error = "کادر ارسال پیام در نسخه وب دایرکت پیدا نشد.",
                )
            }

            // Type messageText into composer and click Send / press Enter
            val sendRes = evalJsString(
                wv,
                """
                (function(){
                    var msg = ${JSONObject.quote(messageText)};
                    var box = document.querySelector('div[role="textbox"][contenteditable="true"], div[contenteditable="true"]');
                    var ta = document.querySelector('textarea[placeholder*="Message"], textarea[placeholder*="پیام"]');
                    if (box) {
                        box.focus();
                        try {
                            document.execCommand('selectAll', false, null);
                            document.execCommand('insertText', false, msg);
                        } catch (e) {}
                        if ((box.innerText || '').trim().length === 0) {
                            box.textContent = msg;
                            box.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: msg }));
                        }
                    } else if (ta) {
                        ta.focus();
                        var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
                        setter.call(ta, msg);
                        ta.dispatchEvent(new Event('input', { bubbles: true }));
                    } else {
                        return 'no_box';
                    }
                    return 'typed_msg';
                })();
                """.trimIndent(),
                2500L,
            ).orEmpty()

            if (sendRes != "typed_msg") {
                return@withLock WebViewDmSendResult(sent = false, threadId = resolvedThreadId, error = "خطا در وارد کردن متن پیام")
            }

            kotlinx.coroutines.delay(550L)

            evalJsString(
                wv,
                """
                (function(){
                    var sendBtns = document.querySelectorAll('[role="button"], button');
                    for (var i = 0; i < sendBtns.length; i++) {
                        var t = (sendBtns[i].innerText || sendBtns[i].getAttribute('aria-label') || '').trim();
                        if (/^(send|ارسال)$/i.test(t)) {
                            sendBtns[i].click();
                            return 'clicked_send';
                        }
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

            kotlinx.coroutines.delay(1400L)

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
                        hasBodySnippet: bodyTxt.indexOf(${JSONObject.quote(messageText.take(24))}) >= 0
                    });
                })();
                """.trimIndent(),
                2000L,
            )
            val vObj = runCatching { JSONObject(verifyJson ?: "{}") }.getOrNull()
            val finalTid = vObj?.optString("threadId").orEmpty().ifBlank { resolvedThreadId }
            val cleared = (vObj?.optInt("remainingLen", 99) ?: 99) == 0
            val appeared = vObj?.optBoolean("hasBodySnippet", false) == true
            val sent = cleared || appeared

            if (sent) {
                AppLogger.success("WebViewDM", "پیام از طریق رابط وب دایرکت ارسال شد", "@$cleanTarget | thread=$finalTid")
                WebViewDmSendResult(sent = true, threadId = finalTid)
            } else {
                AppLogger.warn("WebViewDM", "ارسال پیام در دایرکت وب تأیید نشد", "@$cleanTarget")
                WebViewDmSendResult(sent = false, threadId = finalTid, error = "تأییدیه ارسال دایرکت در نسخه وب دریافت نشد")
            }
        }
    }

    /**
     * Scans https://www.instagram.com/direct/inbox/ and partner threads inside WebView
     * to capture XHR/LightSpeed payloads, latest message previews, and shared post URLs.
     */
    suspend fun scanDmInboxViaWebUi(
        partnerUsernames: List<String>,
        knownThreadIdsByUsername: Map<String, String>,
        cookieHeader: String,
        userAgent: String = "",
    ): WebViewDmScanResult {
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)
            val loaded = navigateAndWait(wv, "https://www.instagram.com/direct/inbox/", 20000L)
                ?: return@withLock WebViewDmScanResult()
            if (loaded.contains("accounts/login", ignoreCase = true)) {
                return@withLock WebViewDmScanResult()
            }

            kotlinx.coroutines.delay(3200L)

            // Read inbox list & captured API payloads
            val targetNamesJson = JSONArray(partnerUsernames.map { it.lowercase() }).toString()
            val inboxScanJs = """
                (function(){
                    try {
                        var targets = $targetNamesJson;
                        var rows = document.querySelectorAll('a[href*="/direct/t/"], [role="listitem"], [role="button"]');
                        var previews = {};
                        var threadIds = {};
                        var latestOverall = '';
                        for (var i = 0; i < rows.length; i++) {
                            var row = rows[i];
                            var href = row.getAttribute('href') || '';
                            var tidMatch = href.match(/\/direct\/t\/(\d+)/);
                            var tid = tidMatch ? tidMatch[1] : '';
                            var txt = (row.innerText || '').trim();
                            if (!txt || txt.length < 3 || txt.length > 350) continue;
                            var lines = txt.split('\n').map(function(s){ return s.trim(); }).filter(Boolean);
                            if (lines.length === 0) continue;
                            if (!latestOverall && lines.length >= 2 && !/^(Primary|General|Requests|اصلی|عمومی|درخواست)/i.test(lines[0])) {
                                latestOverall = lines.join(' — ');
                            }
                            var lowerTxt = txt.toLowerCase();
                            for (var t = 0; t < targets.length; t++) {
                                var uname = targets[t];
                                if (lowerTxt.indexOf(uname) >= 0) {
                                    if (!previews[uname]) previews[uname] = lines.slice(0, 3).join(' • ');
                                    if (tid && !threadIds[uname]) threadIds[uname] = tid;
                                }
                            }
                        }
                        return JSON.stringify({
                            latestOverall: latestOverall,
                            previews: previews,
                            threadIds: threadIds,
                            payloads: (window.__igCapturedPayloads || []).slice(0, 65)
                        });
                    } catch (e) {
                        return '{}';
                    }
                })();
            """.trimIndent()

            val inboxRaw = evalJsString(wv, inboxScanJs, 4000L).orEmpty()
            val inboxObj = runCatching { JSONObject(inboxRaw) }.getOrNull() ?: JSONObject()

            val latestOverall = inboxObj.optString("latestOverall")
            val latestByUsername = mutableMapOf<String, String>()
            val threadIdByUsername = mutableMapOf<String, String>()
            val allPayloads = mutableListOf<String>()

            inboxObj.optJSONObject("previews")?.let { pObj ->
                val keys = pObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = pObj.optString(k)
                    if (v.isNotBlank()) latestByUsername[k] = v
                }
            }
            inboxObj.optJSONObject("threadIds")?.let { tObj ->
                val keys = tObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = tObj.optString(k)
                    if (v.isNotBlank()) threadIdByUsername[k] = v
                }
            }
            inboxObj.optJSONArray("payloads")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i)
                    if (p.isNotBlank()) allPayloads.add(p)
                }
            }

            // Visit known/discovered partner threads (up to 4) to read post share links and recent messages
            val threadMessagesByThreadId = mutableMapOf<String, List<String>>()
            val sharedPostUrlsByThreadId = mutableMapOf<String, List<String>>()

            val threadsToInspect = linkedMapOf<String, String>() // username -> threadId
            partnerUsernames.forEach { rawName ->
                val lower = rawName.lowercase()
                val tid = threadIdByUsername[lower].orEmpty()
                    .ifBlank { knownThreadIdsByUsername[lower].orEmpty() }
                if (tid.isNotBlank()) {
                    threadsToInspect[lower] = tid
                }
            }

            for ((uname, tid) in threadsToInspect.entries.take(4)) {
                val threadLoaded = navigateAndWait(wv, "https://www.instagram.com/direct/t/$tid/", 16000L)
                if (threadLoaded == null) continue
                kotlinx.coroutines.delay(2200L)
                val readThreadJs = """
                    (function(){
                        try {
                            var urls = [];
                            var seenUrl = {};
                            var anchors = document.querySelectorAll('a[href*="/p/"], a[href*="/reel/"], a[href*="/tv/"], a[href*="/share/"]');
                            for (var i = 0; i < anchors.length; i++) {
                                var h = anchors[i].href || anchors[i].getAttribute('href') || '';
                                if (h && !seenUrl[h]) { seenUrl[h] = true; urls.push(h); }
                            }
                            var msgs = [];
                            var seenMsg = {};
                            var nodes = document.querySelectorAll('[role="row"] [dir="auto"], [role="gridcell"] [dir="auto"], main [dir="auto"]');
                            for (var j = 0; j < nodes.length; j++) {
                                var t = (nodes[j].innerText || '').trim();
                                if (t.length >= 2 && t.length <= 450 && !seenMsg[t]) {
                                    seenMsg[t] = true;
                                    msgs.push(t);
                                }
                            }
                            return JSON.stringify({
                                urls: urls,
                                msgs: msgs.slice(-25),
                                payloads: (window.__igCapturedPayloads || []).slice(0, 65)
                            });
                        } catch (e) {
                            return '{}';
                        }
                    })();
                """.trimIndent()
                val rawThread = evalJsString(wv, readThreadJs, 3500L).orEmpty()
                val tObj = runCatching { JSONObject(rawThread) }.getOrNull() ?: continue
                val urlList = mutableListOf<String>()
                tObj.optJSONArray("urls")?.let { uArr ->
                    for (i in 0 until uArr.length()) {
                        val u = uArr.optString(i)
                        if (u.isNotBlank()) urlList.add(u)
                    }
                }
                if (urlList.isNotEmpty()) sharedPostUrlsByThreadId[tid] = urlList

                val msgList = mutableListOf<String>()
                tObj.optJSONArray("msgs")?.let { mArr ->
                    for (i in 0 until mArr.length()) {
                        val m = mArr.optString(i)
                        if (m.isNotBlank()) msgList.add(m)
                    }
                }
                if (msgList.isNotEmpty()) {
                    threadMessagesByThreadId[tid] = msgList
                    msgList.lastOrNull()?.let { latest ->
                        latestByUsername[uname] = latest.take(120)
                    }
                }
                tObj.optJSONArray("payloads")?.let { pArr ->
                    for (i in 0 until pArr.length()) {
                        val p = pArr.optString(i)
                        if (p.isNotBlank() && p !in allPayloads) allPayloads.add(p)
                    }
                }
            }

            AppLogger.info(
                "WebViewDM",
                "اسکن وب دایرکت انجام شد",
                "threads=${threadsToInspect.size} • previews=${latestByUsername.size} • urls=${sharedPostUrlsByThreadId.values.sumOf { it.size }}",
            )
            WebViewDmScanResult(
                capturedPayloads = allPayloads,
                latestInboxSnippet = latestOverall,
                latestSnippetByUsername = latestByUsername,
                threadIdByUsername = threadIdByUsername,
                threadMessagesByThreadId = threadMessagesByThreadId,
                sharedPostUrlsByThreadId = sharedPostUrlsByThreadId,
            )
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
