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
                override fun onPageFinished(view: WebView?, url: String?) {
                    val finishedUrl = url.orEmpty()
                    if (finishedUrl.contains("instagram.com", ignoreCase = true)) {
                        originReady = true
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

        val domains = listOf("https://www.instagram.com", "https://i.instagram.com")
        // If sessionid changed (e.g. account switched or pasted sessionid), ensure all provided cookies are written.
        val sessionChanged = incomingSid.isNotBlank() && incomingSid != existingSid
        provided.forEach { (k, v) ->
            val currentVal = existing[k].orEmpty()
            if (sessionChanged || currentVal.isBlank() || (k in setOf("sessionid", "ds_user_id", "csrftoken") && currentVal != v)) {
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

            // If target host differs (e.g., i.instagram.com) we still run fetch with credentials
            // though same-origin www.instagram.com is always preferred for Chromium fetch.
            val reqId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<WebViewFetchResult>()
            pendingFetches[reqId] = deferred

            val cmCookies = withContext(Dispatchers.Main) {
                parseCookies(CookieManager.getInstance().getCookie("https://www.instagram.com").orEmpty())
            }
            val effectiveCsrf = csrfToken.ifBlank { cmCookies["csrftoken"].orEmpty() }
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
                    var opts = {
                        method: methodName,
                        credentials: 'include',
                        headers: headersObj
                    };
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
    ): WebViewHtmlSnapshot? {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) return null
        return mutex.withLock {
            withContext(Dispatchers.Main) {
                syncCookiesToManager(cookieHeader)
            }
            val wv = ensureWebViewOnMain(userAgent)
            val loadDeferred = CompletableDeferred<String>()
            withContext(Dispatchers.Main) {
                currentPageLoadDeferred = loadDeferred
                wv.loadUrl(url)
            }
            val loadedUrl = withTimeoutOrNull(18000L) { loadDeferred.await() }
            withContext(Dispatchers.Main) {
                if (currentPageLoadDeferred === loadDeferred) currentPageLoadDeferred = null
            }
            if (loadedUrl == null) {
                AppLogger.warn("WebView", "مهلت بارگذاری صفحه در WebView به پایان رسید", url)
                return@withLock null
            }

            // Give React hydration & data-sjs scripts a short window to settle
            kotlinx.coroutines.delay(950L)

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
                            scripts: scripts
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
                        )
                    }.getOrNull()
                    snapDeferred.complete(parsed)
                }
            }
            val snap = withTimeoutOrNull(6000L) { snapDeferred.await() }
            if (snap != null) {
                AppLogger.info(
                    "WebView",
                    "اسکن DOM صفحه انجام شد",
                    "url=$url -> final=${snap.finalUrl}, scripts=${snap.jsonScripts.size}",
                )
            }
            snap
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
