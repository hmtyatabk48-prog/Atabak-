package com.example.data.remote

import android.content.Context
import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionType
import com.example.domain.model.InstagramAccount
import com.example.domain.model.ParsedInstagramUrl
import com.example.domain.model.PostMetadata
import com.example.domain.model.SearchCommentResult
import com.example.util.AppLogger
import com.example.util.InstagramUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class InstagramSessionExpiredException(message: String) : Exception(message)
open class InstagramApiException(message: String) : Exception(message)
class InstagramEndpointBlockedException(val httpCode: Int, message: String) : InstagramApiException(message)
class InstagramRateLimitException(message: String) : InstagramApiException(message)

data class WebViewUserHint(
    val userId: String = "",
    val username: String = "",
    val fullName: String = "",
    val profilePicUrl: String = "",
    val wwwClaim: String = "",
)

class InstagramApiClient(appContext: Context? = null) {

    internal val webViewBridge: WebViewInstagramBridge? =
        appContext?.let { WebViewInstagramBridge.getInstance(it) }

    internal val serverManager: PersonalServerManager? =
        appContext?.let { PersonalServerManager.getInstance(it) }

    private val sessionClaims = ConcurrentHashMap<String, String>()

    internal val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .apply {
            serverManager?.let { proxySelector(it.okHttpProxySelector) }
        }
        .build()

    internal suspend fun ensureNetworkTunnelReady() {
        serverManager?.ensureTunnelReadyIfPersonalMode(forceInstallIfMissing = false)
    }

    internal data class RedirectCallOutcome(
        val code: Int,
        val finalUrl: String,
        val finalPath: String,
        val body: String,
        val capturedCookies: Map<String, String>,
        val capturedClaim: String?,
        val redirectedToLoginOrChallenge: Boolean,
        val locationHeader: String,
    )

    internal fun executeWithManualRedirects(
        initialRequest: Request,
        initialCookieHeader: String = "",
        maxHops: Int = 5,
    ): RedirectCallOutcome {
        val mergedCookies = LinkedHashMap<String, String>()
        initialCookieHeader.split(";").forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k.isNotBlank() && v.isNotBlank()) mergedCookies[k] = v
            }
        }
        val extraCapturedCookies = LinkedHashMap<String, String>()
        var capturedClaim: String? = null
        var currentRequest = initialRequest

        for (hop in 0..maxHops) {
            val cookieStr = mergedCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
            val hopRequest = if (hop == 0 && cookieStr.isBlank()) {
                currentRequest
            } else {
                currentRequest.newBuilder().apply {
                    if (cookieStr.isNotBlank()) header("Cookie", cookieStr)
                }.build()
            }

            client.newCall(hopRequest).execute().use { resp ->
                val hopSetCookies = parseSetCookieMap(resp.headers("Set-Cookie"))
                hopSetCookies.forEach { (k, v) ->
                    mergedCookies[k] = v
                    extraCapturedCookies[k] = v
                }
                val claimHdr = resp.header("x-ig-set-www-claim")
                if (!claimHdr.isNullOrBlank() && claimHdr != "0") {
                    capturedClaim = claimHdr
                }

                val code = resp.code
                val location = resp.header("Location").orEmpty()
                if (code in setOf(301, 302, 303, 307, 308) && location.isNotBlank()) {
                    val resolvedUrl = resp.request.url.resolve(location)?.toString().orEmpty()
                    val isAuthWall = resolvedUrl.contains("accounts/login", ignoreCase = true) ||
                        resolvedUrl.contains("/challenge", ignoreCase = true) ||
                        resolvedUrl.contains("/checkpoint", ignoreCase = true)
                    if (isAuthWall || hop == maxHops || !InstagramUrlParser.isSafeInstagramHttpsUrl(resolvedUrl)) {
                        return RedirectCallOutcome(
                            code = code,
                            finalUrl = resolvedUrl.ifBlank { resp.request.url.toString() },
                            finalPath = resolvedUrl,
                            body = "",
                            capturedCookies = extraCapturedCookies,
                            capturedClaim = capturedClaim,
                            redirectedToLoginOrChallenge = isAuthWall,
                            locationHeader = resolvedUrl.ifBlank { location },
                        )
                    }
                    currentRequest = if (code == 303 || code == 301 || code == 302) {
                        currentRequest.newBuilder()
                            .url(resolvedUrl)
                            .get()
                            .build()
                    } else {
                        currentRequest.newBuilder()
                            .url(resolvedUrl)
                            .build()
                    }
                } else {
                    return RedirectCallOutcome(
                        code = code,
                        finalUrl = resp.request.url.toString(),
                        finalPath = resp.request.url.encodedPath,
                        body = resp.body?.string().orEmpty(),
                        capturedCookies = extraCapturedCookies,
                        capturedClaim = capturedClaim,
                        redirectedToLoginOrChallenge = false,
                        locationHeader = location,
                    )
                }
            }
        }

        return RedirectCallOutcome(
            code = 302,
            finalUrl = initialRequest.url.toString(),
            finalPath = initialRequest.url.encodedPath,
            body = "",
            capturedCookies = extraCapturedCookies,
            capturedClaim = capturedClaim,
            redirectedToLoginOrChallenge = false,
            locationHeader = "",
        )
    }

    companion object {
        internal const val IG_APP_ID = "936619743392459"
        internal const val ANDROID_IG_APP_ID = "567067343352427"
        internal const val IG_ASBD_ID = "129477"
        const val WEB_DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val MOBILE_APP_USER_AGENT =
            "Instagram 317.0.0.34.109 Android (33/13; 420dpi; 1080x2400; " +
                "Google/google; Pixel 7; panther; gs201; en_US; 567236401)"
    }

    private fun claimKey(cookieHeader: String): String {
        val sid = extractCookieValue(cookieHeader, "sessionid")
        return sid.take(24).ifBlank { "default" }
    }

    internal fun effectiveClaim(cookieHeader: String, explicitClaim: String): String {
        val cached = sessionClaims[claimKey(cookieHeader)].orEmpty()
        return when {
            cached.isNotBlank() && cached != "0" -> cached
            explicitClaim.isNotBlank() && explicitClaim != "0" -> explicitClaim
            else -> "0"
        }
    }

    private fun recordClaim(cookieHeader: String, claim: String?) {
        val clean = claim?.trim().orEmpty()
        if (clean.isNotBlank() && clean != "0") {
            sessionClaims[claimKey(cookieHeader)] = clean
        }
    }

    private fun shortUrlForLog(url: String): String {
        return url.removePrefix("https://").take(110)
    }

    internal suspend fun antiBanPause(minMs: Long = 350L, maxMs: Long = 700L, pageCount: Int = 0) {
        val jitter = Random.nextLong(minMs, maxMs + 1L)
        delay(jitter)
        if (pageCount > 0 && pageCount % 25 == 0) {
            delay(Random.nextLong(1400L, 2400L))
        }
    }

    suspend fun refreshAccountSession(account: InstagramAccount): InstagramAccount = withContext(Dispatchers.IO) {
        ensureNetworkTunnelReady()
        AppLogger.info("Auth", "شروع بروزرسانی خودکار نشست @${account.username}")
        var workingCookie = account.sessionCookie
        var workingCsrf = account.csrfToken
        val ua = account.userAgent.ifBlank { WEB_DESKTOP_USER_AGENT }

        val homeInfo = runCatching {
            fetchHomeViewerInfo(cookieHeader = workingCookie, userAgent = ua)
        }.getOrNull()
        if (homeInfo != null) {
            homeInfo.capturedCookies.forEach { (k, v) ->
                workingCookie = upsertCookie(workingCookie, k, v)
            }
            if (!homeInfo.csrfToken.isNullOrBlank()) {
                workingCsrf = homeInfo.csrfToken
                workingCookie = upsertCookie(workingCookie, "csrftoken", workingCsrf)
            }
        }

        val hint = WebViewUserHint(
            userId = account.userId,
            username = account.username,
            fullName = account.fullName,
            profilePicUrl = account.profilePicUrl,
            wwwClaim = account.wwwClaim,
        )
        verifySession(
            cookieHeader = workingCookie,
            csrfToken = workingCsrf,
            dsUserId = account.userId,
            userAgent = ua,
            webViewHint = hint,
        )
    }

    suspend fun verifySession(
        cookieHeader: String,
        csrfToken: String = "",
        dsUserId: String = "",
        userAgent: String = WEB_DESKTOP_USER_AGENT,
        webViewHint: WebViewUserHint? = null,
    ): InstagramAccount = withContext(Dispatchers.IO) {
        ensureNetworkTunnelReady()
        val rawInput = cookieHeader.trim().replace("\n", " ").replace("\r", "")
        if (rawInput.isBlank()) {
            throw InstagramSessionExpiredException("لطفاً سشن آیدی یا کوکی معتبر اینستاگرام را وارد کنید.")
        }

        val normalizedCookie = if (rawInput.contains("sessionid=", ignoreCase = true)) {
            rawInput
        } else if (!rawInput.contains("=")) {
            "sessionid=${rawInput.trim('"', '\'')}"
        } else {
            rawInput
        }

        val extractedSessionId = extractCookieValue(normalizedCookie, "sessionid").trim('"', '\'')
        if (extractedSessionId.isBlank()) {
            throw InstagramSessionExpiredException("مقدار sessionid در اطلاعات واردشده یافت نشد.")
        }

        var cleanCsrf = csrfToken.ifBlank { extractCookieValue(normalizedCookie, "csrftoken") }
            .trim('"', '\'')

        val decodedUserIdFromSession = runCatching {
            val normalizedSep = extractedSessionId
                .replace("%3A", ":")
                .replace("%3a", ":")
            normalizedSep.substringBefore(":")
        }.getOrDefault("").takeIf { it.all(Char::isDigit) && it.isNotEmpty() }.orEmpty()

        var cleanUserId = dsUserId.ifBlank {
            extractCookieValue(normalizedCookie, "ds_user_id")
                .ifBlank { webViewHint?.userId.orEmpty() }
                .ifBlank { decodedUserIdFromSession }
        }.trim('"', '\'')

        var workingCookie = upsertCookie(normalizedCookie, "sessionid", extractedSessionId)
        if (cleanUserId.isNotBlank()) {
            workingCookie = upsertCookie(workingCookie, "ds_user_id", cleanUserId)
        }
        if (cleanCsrf.isNotBlank()) {
            workingCookie = upsertCookie(workingCookie, "csrftoken", cleanCsrf)
        }

        val effectiveUa = userAgent.ifBlank { WEB_DESKTOP_USER_AGENT }
        var effectiveClaim = webViewHint?.wwwClaim?.takeIf { it.isNotBlank() } ?: "0"
        recordClaim(workingCookie, effectiveClaim)
        var firstMeaningfulError: Throwable? = null

        fun recordError(err: Throwable) {
            if (err is CancellationException) throw err
            if (firstMeaningfulError == null) {
                firstMeaningfulError = err
            } else if (err is InstagramSessionExpiredException &&
                firstMeaningfulError !is InstagramSessionExpiredException
            ) {
                firstMeaningfulError = err
            }
        }

        fun absorbCapturedCookies(resp: JsonResponseWithCookies?) {
            if (resp == null) return
            resp.capturedCookies.forEach { (k, v) ->
                workingCookie = upsertCookie(workingCookie, k, v)
            }
            if (!resp.capturedCsrf.isNullOrBlank()) {
                cleanCsrf = resp.capturedCsrf
                workingCookie = upsertCookie(workingCookie, "csrftoken", cleanCsrf)
            }
            if (!resp.capturedWwwClaim.isNullOrBlank() && resp.capturedWwwClaim != "0") {
                effectiveClaim = resp.capturedWwwClaim
                recordClaim(workingCookie, effectiveClaim)
            }
        }

        var resolvedUserId = cleanUserId
        var resolvedUsername = ""
        var resolvedFullName = ""
        var resolvedProfilePic = ""

        val currentUserResp = try {
            executeJsonGetWithCookies(
                url = "https://www.instagram.com/api/v1/accounts/current_user/?edit=true",
                cookieHeader = workingCookie,
                csrfToken = cleanCsrf,
                userAgent = effectiveUa,
            )
        } catch (e: Exception) {
            recordError(e)
            null
        }
        if (currentUserResp != null) {
            absorbCapturedCookies(currentUserResp)
            val u = currentUserResp.json.optJSONObject("user")
            if (u != null) {
                resolvedUserId = u.optString("pk").ifBlank { u.optString("id") }.ifBlank { resolvedUserId }
                resolvedUsername = u.optString("username")
                resolvedFullName = u.optString("full_name")
                resolvedProfilePic = u.optString("profile_pic_url")
            }
        }

        if (resolvedUsername.isBlank()) {
            val formResp = try {
                executeJsonGetWithCookies(
                    url = "https://www.instagram.com/api/v1/accounts/edit/web_form_data/",
                    cookieHeader = workingCookie,
                    csrfToken = cleanCsrf,
                    userAgent = effectiveUa,
                )
            } catch (e: Exception) {
                recordError(e)
                null
            }
            if (formResp != null) {
                absorbCapturedCookies(formResp)
                val formData = formResp.json.optJSONObject("form_data")
                val formUsername = formData?.optString("username").orEmpty()
                if (formUsername.isNotBlank()) {
                    resolvedUsername = formUsername
                    resolvedFullName = formData?.optString("first_name").orEmpty()
                }
            }
        }

        if (resolvedUsername.isNotBlank() && (resolvedProfilePic.isBlank() || resolvedUserId.isBlank())) {
            val profileResp = runCatching {
                executeJsonGetWithCookies(
                    url = "https://www.instagram.com/api/v1/users/web_profile_info/?username=" +
                        URLEncoder.encode(resolvedUsername, "UTF-8"),
                    cookieHeader = workingCookie,
                    csrfToken = cleanCsrf,
                    userAgent = effectiveUa,
                )
            }.getOrNull()
            absorbCapturedCookies(profileResp)
            val u = profileResp?.json?.optJSONObject("data")?.optJSONObject("user")
            if (u != null) {
                if (resolvedUserId.isBlank()) resolvedUserId = u.optString("id")
                if (resolvedFullName.isBlank()) resolvedFullName = u.optString("full_name")
                if (resolvedProfilePic.isBlank()) resolvedProfilePic = u.optString("profile_pic_url")
            }
        }

        if (resolvedUsername.isBlank() && resolvedUserId.isNotBlank()) {
            val userInfoUrls = listOf(
                "https://www.instagram.com/api/v1/users/$resolvedUserId/info/",
                "https://i.instagram.com/api/v1/users/$resolvedUserId/info/",
            )
            for (infoUrl in userInfoUrls) {
                if (resolvedUsername.isNotBlank()) break
                val infoResp = try {
                    executeJsonGetWithCookies(
                        url = infoUrl,
                        cookieHeader = workingCookie,
                        csrfToken = cleanCsrf,
                        userAgent = effectiveUa,
                    )
                } catch (e: Exception) {
                    recordError(e)
                    null
                }
                if (infoResp != null) {
                    absorbCapturedCookies(infoResp)
                    val u = infoResp.json.optJSONObject("user")
                    if (u != null) {
                        resolvedUsername = u.optString("username")
                        if (resolvedFullName.isBlank()) resolvedFullName = u.optString("full_name")
                        if (resolvedProfilePic.isBlank()) resolvedProfilePic = u.optString("profile_pic_url")
                    }
                }
            }
        }

        if (resolvedUsername.isBlank()) {
            val htmlSession = try {
                fetchHomeViewerInfo(
                    cookieHeader = workingCookie,
                    userAgent = effectiveUa,
                )
            } catch (e: Exception) {
                recordError(e)
                null
            }
            if (htmlSession != null) {
                htmlSession.capturedCookies.forEach { (k, v) ->
                    workingCookie = upsertCookie(workingCookie, k, v)
                }
                if (!htmlSession.csrfToken.isNullOrBlank()) {
                    cleanCsrf = htmlSession.csrfToken
                    workingCookie = upsertCookie(workingCookie, "csrftoken", cleanCsrf)
                }
                if (!htmlSession.userId.isNullOrBlank() && resolvedUserId.isBlank()) {
                    resolvedUserId = htmlSession.userId
                }
                if (!htmlSession.username.isNullOrBlank()) {
                    resolvedUsername = htmlSession.username
                }
                if (resolvedFullName.isBlank() && !htmlSession.fullName.isNullOrBlank()) {
                    resolvedFullName = htmlSession.fullName
                }
                if (resolvedProfilePic.isBlank() && !htmlSession.profilePicUrl.isNullOrBlank()) {
                    resolvedProfilePic = htmlSession.profilePicUrl
                }
            }
        }

        if (resolvedUsername.isBlank() && webViewHint != null && webViewHint.username.isNotBlank()) {
            resolvedUsername = webViewHint.username
            if (resolvedFullName.isBlank()) resolvedFullName = webViewHint.fullName
            if (resolvedProfilePic.isBlank()) resolvedProfilePic = webViewHint.profilePicUrl
            if (resolvedUserId.isBlank()) resolvedUserId = webViewHint.userId
        }

        if (resolvedUsername.isBlank() && resolvedUserId.isNotBlank() && webViewHint != null) {
            resolvedUsername = "user_$resolvedUserId"
        }

        if (resolvedUsername.isBlank()) {
            val err = firstMeaningfulError
            AppLogger.error(
                "Auth",
                "تأیید حساب اینستاگرام ناموفق بود",
                err?.message ?: "نام کاربری استخراج نشد",
            )
            if (err is InstagramSessionExpiredException || err is InstagramApiException) {
                throw err
            }
            throw InstagramSessionExpiredException(
                "امکان تأیید حساب اینستاگرام وجود ندارد. لطفاً از اتصال اینترنت/VPN مطمئن شوید یا دوباره وارد شوید.",
            )
        }

        val finalUserId = resolvedUserId.ifBlank { decodedUserIdFromSession }
        if (finalUserId.isNotBlank()) {
            workingCookie = upsertCookie(workingCookie, "ds_user_id", finalUserId)
        }

        val resolvedClaim = effectiveClaim(workingCookie, effectiveClaim)
        AppLogger.success(
            "Auth",
            "حساب @$resolvedUsername تأیید و ذخیره شد",
            "userId=${finalUserId.ifBlank { resolvedUsername }}, hasClaim=${resolvedClaim != "0"}",
        )

        InstagramAccount(
            userId = finalUserId.ifBlank { resolvedUsername },
            username = resolvedUsername,
            fullName = resolvedFullName,
            profilePicUrl = resolvedProfilePic,
            sessionCookie = workingCookie,
            csrfToken = cleanCsrf,
            connectedAtMillis = System.currentTimeMillis(),
            userAgent = effectiveUa,
            wwwClaim = resolvedClaim,
        )
    }

    suspend fun fetchPostMetadata(
        parsedUrl: ParsedInstagramUrl,
        account: InstagramAccount,
    ): PostMetadata = withContext(Dispatchers.IO) {
        val candidateId = parsedUrl.mediaId
        val infoUrls = listOf(
            "https://www.instagram.com/api/v1/media/$candidateId/info/",
            "https://i.instagram.com/api/v1/media/$candidateId/info/",
        )
        for (infoUrl in infoUrls) {
            val infoResponse = try {
                executeJsonGet(infoUrl, account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: InstagramSessionExpiredException) {
                if (!isSessionActuallyValid(account)) throw e
                null
            } catch (e: Exception) {
                AppLogger.warn("PostMeta", "خطا در دریافت متادیتا از ${shortUrlForLog(infoUrl)}", e.message.orEmpty())
                null
            }

            val items = infoResponse?.optJSONArray("items")
            if (items != null && items.length() > 0) {
                val mediaObj = items.optJSONObject(0)
                if (mediaObj != null) {
                    return@withContext parseMediaInfoObject(mediaObj, parsedUrl)
                }
            }
        }

        val postJsonUrl =
            "https://www.instagram.com/${parsedUrl.postType}/${parsedUrl.shortcode}/?__a=1&__d=dis"
        val postJson = try {
            executeJsonGet(postJsonUrl, account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstagramSessionExpiredException) {
            if (!isSessionActuallyValid(account)) throw e
            null
        } catch (e: Exception) {
            AppLogger.warn("PostMeta", "خطا در دریافت متادیتا از __a=1", e.message.orEmpty())
            null
        }

        val altItems = postJson?.optJSONArray("items")
        if (altItems != null && altItems.length() > 0) {
            val mediaObj = altItems.optJSONObject(0)
            if (mediaObj != null) {
                return@withContext parseMediaInfoObject(mediaObj, parsedUrl)
            }
        }

        val gql = postJson?.optJSONObject("graphql")?.optJSONObject("shortcode_media")
        if (gql != null) {
            return@withContext parseGraphqlMediaObject(gql, parsedUrl)
        }

        // HTML / WebView snapshot fallback for post metadata
        val snap = runCatching {
            fetchHtmlSnapshotWithFallback(parsedUrl.canonicalPostUrl, account)
        }.getOrNull()
        if (snap != null) {
            for (raw in snap.jsonScripts) {
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val mediaNode = findMediaObjectByShortcode(obj, parsedUrl.shortcode)
                if (mediaNode != null) {
                    return@withContext parseMediaInfoObject(mediaNode, parsedUrl)
                }
            }
            if (snap.ogDescription.isNotBlank() || snap.ogImage.isNotBlank() || snap.ogVideo.isNotBlank()) {
                return@withContext PostMetadata(
                    mediaId = candidateId,
                    shortcode = parsedUrl.shortcode,
                    postType = parsedUrl.postType,
                    postUrl = parsedUrl.canonicalPostUrl,
                    ownerUserId = "",
                    ownerUsername = "",
                    ownerFullName = "",
                    ownerAvatarUrl = "",
                    ownerIsVerified = false,
                    caption = snap.ogDescription.take(300),
                    thumbnailUrl = snap.ogImage,
                    takenAtUtc = 0L,
                    likeCount = 0,
                    commentCount = 0,
                    viewOrPlayCount = 0,
                    isVideo = snap.ogVideo.isNotBlank() || parsedUrl.postType == "reel" || parsedUrl.postType == "tv",
                    videoUrl = snap.ogVideo,
                )
            }
        }

        PostMetadata(
            mediaId = candidateId,
            shortcode = parsedUrl.shortcode,
            postType = parsedUrl.postType,
            postUrl = parsedUrl.canonicalPostUrl,
            ownerUserId = "",
            ownerUsername = "",
            ownerFullName = "",
            ownerAvatarUrl = "",
            ownerIsVerified = false,
            caption = "",
            thumbnailUrl = "",
            takenAtUtc = 0L,
            likeCount = 0,
            commentCount = 0,
            viewOrPlayCount = 0,
            isVideo = parsedUrl.postType == "reel" || parsedUrl.postType == "tv",
            videoUrl = "",
        )
    }

    private fun findMediaObjectByShortcode(node: Any?, targetCode: String, depth: Int = 0): JSONObject? {
        if (node == null || depth > 24) return null
        when (node) {
            is JSONObject -> {
                val c = node.optString("code").ifBlank { node.optString("shortcode") }
                if (c.equals(targetCode, ignoreCase = true) &&
                    (node.has("pk") || node.has("id") || node.has("caption") || node.has("user") || node.has("owner"))
                ) {
                    return node
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findMediaObjectByShortcode(node.opt(keys.next()), targetCode, depth + 1)?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findMediaObjectByShortcode(node.opt(i), targetCode, depth + 1)?.let { return it }
                }
            }
        }
        return null
    }

    internal fun parseMediaInfoObject(
        mediaObj: JSONObject,
        parsedUrl: ParsedInstagramUrl,
    ): PostMetadata {
        val pk = mediaObj.optString("pk").ifBlank { parsedUrl.mediaId }
        val user = mediaObj.optJSONObject("user") ?: mediaObj.optJSONObject("owner")
        val ownerId = user?.optString("pk").orEmpty().ifBlank { user?.optString("id").orEmpty() }
        val ownerUsername = user?.optString("username").orEmpty()
        val ownerFullName = user?.optString("full_name").orEmpty()
        val ownerAvatar = user?.optString("profile_pic_url").orEmpty()
        val ownerVerified = user?.optBoolean("is_verified", false) ?: false

        val caption = mediaObj.optJSONObject("caption")?.optString("text").orEmpty()
        val thumb = extractBestThumbnail(mediaObj)
        val vidUrl = extractBestVideoUrl(mediaObj)
        val isVideo = vidUrl.isNotBlank() ||
            mediaObj.optBoolean("is_video", false) ||
            mediaObj.optInt("media_type", 0) == 2 ||
            mediaObj.optString("product_type") == "clips"
        val takenAt = mediaObj.optLong("taken_at", 0L)
        val likeCount = mediaObj.optInt("like_count", 0)
        val commentCount = mediaObj.optInt("comment_count", 0)
        val viewCount = mediaObj.optInt("play_count", mediaObj.optInt("view_count", 0))
        val code = mediaObj.optString("code").ifBlank { parsedUrl.shortcode }

        return PostMetadata(
            mediaId = pk,
            shortcode = code,
            postType = parsedUrl.postType,
            postUrl = parsedUrl.canonicalPostUrl,
            ownerUserId = ownerId,
            ownerUsername = ownerUsername,
            ownerFullName = ownerFullName,
            ownerAvatarUrl = ownerAvatar,
            ownerIsVerified = ownerVerified,
            caption = caption,
            thumbnailUrl = thumb,
            takenAtUtc = takenAt,
            likeCount = likeCount,
            commentCount = commentCount,
            viewOrPlayCount = viewCount,
            isVideo = isVideo,
            videoUrl = vidUrl,
        )
    }

    private fun parseGraphqlMediaObject(
        gql: JSONObject,
        parsedUrl: ParsedInstagramUrl,
    ): PostMetadata {
        val id = gql.optString("id").ifBlank { parsedUrl.mediaId }
        val owner = gql.optJSONObject("owner")
        val captionEdges = gql.optJSONObject("edge_media_to_caption")?.optJSONArray("edges")
        val caption = captionEdges?.optJSONObject(0)?.optJSONObject("node")?.optString("text").orEmpty()
        val vidUrl = extractBestVideoUrl(gql)
        return PostMetadata(
            mediaId = id,
            shortcode = gql.optString("shortcode").ifBlank { parsedUrl.shortcode },
            postType = parsedUrl.postType,
            postUrl = parsedUrl.canonicalPostUrl,
            ownerUserId = owner?.optString("id").orEmpty(),
            ownerUsername = owner?.optString("username").orEmpty(),
            ownerFullName = owner?.optString("full_name").orEmpty(),
            ownerAvatarUrl = owner?.optString("profile_pic_url").orEmpty(),
            ownerIsVerified = owner?.optBoolean("is_verified", false) ?: false,
            caption = caption,
            thumbnailUrl = gql.optString("display_url"),
            takenAtUtc = gql.optLong("taken_at_timestamp", 0L),
            likeCount = gql.optJSONObject("edge_media_preview_like")?.optInt("count", 0) ?: 0,
            commentCount = gql.optJSONObject("edge_media_to_parent_comment")?.optInt("count", 0)
                ?: gql.optJSONObject("edge_media_to_comment")?.optInt("count", 0) ?: 0,
            viewOrPlayCount = gql.optInt("video_view_count", 0),
            isVideo = vidUrl.isNotBlank() || gql.optBoolean("is_video", false),
            videoUrl = vidUrl,
        )
    }

    internal fun extractBestVideoUrl(mediaObj: JSONObject): String {
        val versions = mediaObj.optJSONArray("video_versions")
        val directUrl = versions?.optJSONObject(0)?.optString("url").orEmpty()
        if (directUrl.isNotBlank()) return directUrl

        val gqlUrl = mediaObj.optString("video_url")
        if (gqlUrl.isNotBlank()) return gqlUrl

        val carousel = mediaObj.optJSONArray("carousel_media")
        if (carousel != null) {
            for (i in 0 until carousel.length()) {
                val item = carousel.optJSONObject(i) ?: continue
                val cVid = item.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url").orEmpty()
                    .ifBlank { item.optString("video_url") }
                if (cVid.isNotBlank()) return cVid
            }
        }
        return ""
    }

    internal fun extractBestThumbnail(mediaObj: JSONObject): String {
        val directCandidates = mediaObj.optJSONObject("image_versions2")?.optJSONArray("candidates")
        val directUrl = directCandidates?.optJSONObject(0)?.optString("url").orEmpty()
        if (directUrl.isNotBlank()) return directUrl

        val carousel = mediaObj.optJSONArray("carousel_media")
        val firstCarouselUrl = carousel?.optJSONObject(0)
            ?.optJSONObject("image_versions2")
            ?.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optString("url")
            .orEmpty()
        if (firstCarouselUrl.isNotBlank()) return firstCarouselUrl

        return mediaObj.optString("thumbnail_url").ifBlank { mediaObj.optString("display_url") }
    }

    suspend fun extractAll(
        parsedUrl: ParsedInstagramUrl,
        extractionType: ExtractionType,
        account: InstagramAccount,
        onProgress: (ExtractionProgress) -> Unit,
        onSnapshotUpdated: (List<ExtractedRecord>) -> Unit,
    ): ExtractionBatch = withContext(Dispatchers.IO) {
        val records = ArrayList<ExtractedRecord>(512)
        val seenKeys = HashSet<String>(1024)

        fun addRecord(record: ExtractedRecord): Boolean {
            return if (seenKeys.add(record.uniqueKey)) {
                records.add(record)
                true
            } else {
                false
            }
        }

        var pagesCompleted = 0
        var commentCount = 0
        var replyCount = 0
        var postLikeCount = 0
        var commentLikeCount = 0

        fun emitProgress(phaseTitle: String, detailText: String, fraction: Float? = null) {
            onProgress(
                ExtractionProgress(
                    phaseTitle = phaseTitle,
                    detailText = detailText,
                    fetchedComments = commentCount,
                    fetchedReplies = replyCount,
                    fetchedPostLikes = postLikeCount,
                    fetchedCommentLikes = commentLikeCount,
                    pagesCompleted = pagesCompleted,
                    fraction = fraction,
                ),
            )
        }

        AppLogger.info(
            "Extract",
            "شروع استخراج ${extractionType.titleFa} برای /${parsedUrl.postType}/${parsedUrl.shortcode}",
        )
        emitProgress("بررسی پست در اینستاگرام", "در حال دریافت مشخصات پست ${parsedUrl.shortcode}…")
        val postMeta = fetchPostMetadata(parsedUrl, account)
        val resolvedMediaId = postMeta.mediaId.ifBlank { parsedUrl.mediaId }

        // Step 1: Post Likes (if requested)
        if (extractionType.includesPostLikes) {
            emitProgress("در حال استخراج لایک‌های پست", "دریافت فهرست کامل کاربران لایک‌کننده…")
            var maxId: String? = null
            val seenCursors = HashSet<String>()
            var likePages = 0
            do {
                currentCoroutineContext().ensureActive()
                var json: JSONObject? = null
                var lastErr: Exception? = null
                for (host in listOf("www.instagram.com", "i.instagram.com")) {
                    val url = buildString {
                        append("https://$host/api/v1/media/$resolvedMediaId/likers/")
                        if (!maxId.isNullOrBlank()) {
                            append("?max_id=").append(URLEncoder.encode(maxId, "UTF-8"))
                        }
                    }
                    json = try {
                        executeJsonGet(url, account)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: InstagramRateLimitException) {
                        throw e
                    } catch (e: InstagramEndpointBlockedException) {
                        lastErr = e
                        null
                    } catch (e: InstagramSessionExpiredException) {
                        lastErr = e
                        null
                    } catch (e: Exception) {
                        lastErr = e
                        null
                    }
                    if (json != null) break
                }
                if (json == null) {
                    val err = lastErr
                    if (err is InstagramSessionExpiredException && !isSessionActuallyValid(account)) {
                        throw err
                    }
                    AppLogger.warn("Extract", "توقف بخش لایک‌های پست", err?.message ?: "پاسخی دریافت نشد")
                    if (records.isEmpty() && extractionType == ExtractionType.POST_LIKES_ONLY && err != null) {
                        throw err
                    }
                    break
                }
                pagesCompleted++
                likePages++

                val users = json.optJSONArray("users") ?: JSONArray()
                for (i in 0 until users.length()) {
                    val user = users.optJSONObject(i) ?: continue
                    val uid = user.optString("pk").ifBlank { user.optString("id") }
                    if (uid.isBlank()) continue
                    val username = user.optString("username")
                    val added = addRecord(
                        ExtractedRecord(
                            uniqueKey = "post_like_$uid",
                            kind = ExtractedItemKind.POST_LIKE,
                            itemId = uid,
                            parentCommentId = null,
                            targetCommentId = null,
                            userId = uid,
                            username = username,
                            fullName = user.optString("full_name"),
                            profilePicUrl = user.optString("profile_pic_url"),
                            isVerified = user.optBoolean("is_verified", false),
                            text = "لایک پست",
                            createdAtUtc = 0L,
                            likeCount = 0,
                            replyCount = 0,
                            referenceUrl = InstagramUrlParser.buildPostLikeReference(
                                parsedUrl.postType,
                                parsedUrl.shortcode,
                                uid,
                            ),
                        ),
                    )
                    if (added) postLikeCount++
                }
                onSnapshotUpdated(records.toList())
                val expectedLikes = postMeta.likeCount.takeIf { it > 0 }
                val progressFraction = expectedLikes?.let { (postLikeCount.toFloat() / it).coerceIn(0f, 0.99f) }
                emitProgress(
                    "در حال استخراج لایک‌های پست",
                    "صفحه $likePages دریافت شد ($postLikeCount لایک)",
                    fraction = progressFraction,
                )

                val nextCursor = json.optString("next_max_id").takeIf {
                    it.isNotBlank() && it != "null" && seenCursors.add(it)
                }
                maxId = nextCursor
                if (maxId != null) antiBanPause(360L, 680L, pagesCompleted)
            } while (maxId != null && likePages < 1200)
        }

        // Step 2: Comments & Nested Replies (needed if includesComments OR includesCommentLikes)
        val commentTargetsForLikes = ArrayList<ExtractedRecord>()
        val seenLikeTargetIds = HashSet<String>()
        if (extractionType.includesComments || extractionType.includesCommentLikes) {
            emitProgress(
                if (extractionType.includesComments) "در حال استخراج کامنت‌ها"
                else "در حال شناسایی کامنت‌های دارای لایک",
                "دریافت صفحه ۱ کامنت‌ها…",
            )

            // Pair of (cursorParamName, cursorValue) to support both min_id and max_id pagination
            var nextCursorParam: Pair<String, String>? = null
            val seenCommentCursors = HashSet<String>()
            var pageIndex = 0
            val commentsNeedingMoreReplies = ArrayList<Triple<String, String?, String?>>() // (commentId, maxChildCursor, minChildCursor)

            do {
                currentCoroutineContext().ensureActive()
                var json: JSONObject? = null
                var lastErr: Exception? = null
                for (host in listOf("www.instagram.com", "i.instagram.com")) {
                    val url = buildString {
                        append("https://$host/api/v1/media/$resolvedMediaId/comments/")
                        append("?can_support_threading=true&permalink_enabled=false")
                        if (nextCursorParam != null) {
                            append("&${nextCursorParam.first}=")
                                .append(URLEncoder.encode(nextCursorParam.second, "UTF-8"))
                        }
                    }
                    json = try {
                        executeJsonGet(url, account)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: InstagramRateLimitException) {
                        throw e
                    } catch (e: InstagramEndpointBlockedException) {
                        lastErr = e
                        null
                    } catch (e: InstagramSessionExpiredException) {
                        lastErr = e
                        null
                    } catch (e: Exception) {
                        lastErr = e
                        null
                    }
                    if (json != null) break
                }
                if (json == null) {
                    val err = lastErr
                    if (err is InstagramSessionExpiredException && !isSessionActuallyValid(account)) {
                        throw err
                    }
                    AppLogger.warn("Extract", "توقف دریافت صفحه ${pageIndex + 1} کامنت‌ها", err?.message ?: "بدون پاسخ")
                    if (pageIndex == 0 && records.isEmpty() && err != null) {
                        throw err
                    }
                    break
                }
                pagesCompleted++
                pageIndex++

                val commentsArray = json.optJSONArray("comments") ?: JSONArray()
                for (i in 0 until commentsArray.length()) {
                    val obj = commentsArray.optJSONObject(i) ?: continue
                    val commentRecord = parseCommentObject(
                        obj = obj,
                        postType = parsedUrl.postType,
                        shortcode = parsedUrl.shortcode,
                        parentCommentId = null,
                    ) ?: continue

                    if (extractionType.includesComments) {
                        if (addRecord(commentRecord)) commentCount++
                    } else if (seenKeys.add("scan_${commentRecord.uniqueKey}")) {
                        commentCount++
                    }
                    if (commentRecord.likeCount > 0 && seenLikeTargetIds.add(commentRecord.itemId)) {
                        commentTargetsForLikes.add(commentRecord)
                    }

                    val previewChildren = obj.optJSONArray("preview_child_comments") ?: JSONArray()
                    for (j in 0 until previewChildren.length()) {
                        val childObj = previewChildren.optJSONObject(j) ?: continue
                        val childRecord = parseCommentObject(
                            obj = childObj,
                            postType = parsedUrl.postType,
                            shortcode = parsedUrl.shortcode,
                            parentCommentId = commentRecord.itemId,
                        ) ?: continue
                        if (extractionType.includesComments) {
                            if (addRecord(childRecord)) replyCount++
                        } else if (seenKeys.add("scan_${childRecord.uniqueKey}")) {
                            replyCount++
                        }
                        if (childRecord.likeCount > 0 && seenLikeTargetIds.add(childRecord.itemId)) {
                            commentTargetsForLikes.add(childRecord)
                        }
                    }

                    val expectedChildren = obj.optInt("child_comment_count", 0)
                    val hasMoreTail = obj.optBoolean("has_more_tail_child_comments", false)
                    val hasMoreHead = obj.optBoolean("has_more_head_child_comments", false)
                    val nextMaxChild = obj.optString("next_max_child_cursor").takeIf {
                        it.isNotBlank() && it != "null"
                    }
                    val nextMinChild = obj.optString("next_min_child_cursor").takeIf {
                        it.isNotBlank() && it != "null"
                    }
                    if (expectedChildren > previewChildren.length() ||
                        hasMoreTail || hasMoreHead ||
                        nextMaxChild != null || nextMinChild != null
                    ) {
                        commentsNeedingMoreReplies.add(
                            Triple(commentRecord.itemId, nextMaxChild, nextMinChild),
                        )
                    }
                }

                onSnapshotUpdated(records.toList())
                val expectedTotal = postMeta.commentCount.takeIf { it > 0 }
                val progressFraction = expectedTotal?.let {
                    ((commentCount + replyCount).toFloat() / it).coerceIn(0f, 0.99f)
                }
                emitProgress(
                    if (extractionType.includesComments) "در حال استخراج کامنت‌ها"
                    else "در حال اسکن کامنت‌ها برای لایک",
                    "صفحه $pageIndex — $commentCount کامنت و $replyCount پاسخ",
                    fraction = progressFraction,
                )

                val nextMin = json.optString("next_min_id").takeIf {
                    it.isNotBlank() && it != "null"
                }
                val nextMax = json.optString("next_max_id").takeIf {
                    it.isNotBlank() && it != "null"
                }
                nextCursorParam = when {
                    nextMin != null && seenCommentCursors.add("min:$nextMin") -> "min_id" to nextMin
                    nextMax != null && seenCommentCursors.add("max:$nextMax") -> "max_id" to nextMax
                    else -> null
                }
                if (nextCursorParam != null) antiBanPause(400L, 760L, pagesCompleted)
            } while (nextCursorParam != null && pageIndex < 3000)

            // Step 2B: Fetch 100% of remaining nested child replies (tail + head cursors)
            if (commentsNeedingMoreReplies.isNotEmpty()) {
                val uniqueParents = commentsNeedingMoreReplies.distinctBy { it.first }
                val totalParents = uniqueParents.size
                uniqueParents.forEachIndexed { idx, (parentId, initialMaxCursor, initialMinCursor) ->
                    currentCoroutineContext().ensureActive()
                    emitProgress(
                        "در حال استخراج پاسخ‌های تو در تو",
                        "بررسی زیرمجموعه پاسخ‌های کامنت ${idx + 1} از $totalParents…",
                        fraction = (idx + 1).toFloat() / totalParents.toFloat(),
                    )

                    val childCursorsToFetch = ArrayDeque<Pair<String, String>?>()
                    if (initialMaxCursor != null) {
                        childCursorsToFetch.add("max_id" to initialMaxCursor)
                    } else if (initialMinCursor != null) {
                        childCursorsToFetch.add("min_id" to initialMinCursor)
                    } else {
                        childCursorsToFetch.add(null)
                    }

                    val seenChildCursors = HashSet<String>()
                    var childPage = 0
                    while (childCursorsToFetch.isNotEmpty() && childPage < 500) {
                        currentCoroutineContext().ensureActive()
                        val cursorPair = childCursorsToFetch.removeFirst()
                        if (cursorPair != null && !seenChildCursors.add("${cursorPair.first}:${cursorPair.second}")) {
                            continue
                        }
                        val childUrl = buildString {
                            append("https://www.instagram.com/api/v1/media/$resolvedMediaId/comments/$parentId/child_comments/")
                            if (cursorPair != null) {
                                append("?${cursorPair.first}=").append(URLEncoder.encode(cursorPair.second, "UTF-8"))
                            }
                        }
                        val childJson = try {
                            executeJsonGet(childUrl, account)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: InstagramRateLimitException) {
                            throw e
                        } catch (e: Exception) {
                            AppLogger.warn("Extract", "خطا در پاسخ‌های کامنت $parentId", e.message.orEmpty())
                            null
                        } ?: break
                        pagesCompleted++
                        childPage++

                        val children = childJson.optJSONArray("child_comments") ?: JSONArray()
                        for (k in 0 until children.length()) {
                            val cObj = children.optJSONObject(k) ?: continue
                            val childRecord = parseCommentObject(
                                obj = cObj,
                                postType = parsedUrl.postType,
                                shortcode = parsedUrl.shortcode,
                                parentCommentId = parentId,
                            ) ?: continue

                            if (extractionType.includesComments) {
                                if (addRecord(childRecord)) replyCount++
                            } else if (seenKeys.add("scan_${childRecord.uniqueKey}")) {
                                replyCount++
                            }
                            if (childRecord.likeCount > 0 && seenLikeTargetIds.add(childRecord.itemId)) {
                                commentTargetsForLikes.add(childRecord)
                            }
                        }
                        onSnapshotUpdated(records.toList())

                        val nextMax = childJson.optString("next_max_child_cursor").takeIf {
                            it.isNotBlank() && it != "null"
                        }
                        val nextMin = childJson.optString("next_min_child_cursor").takeIf {
                            it.isNotBlank() && it != "null"
                        }
                        if (nextMax != null && !seenChildCursors.contains("max_id:$nextMax")) {
                            childCursorsToFetch.add("max_id" to nextMax)
                        }
                        if (nextMin != null && !seenChildCursors.contains("min_id:$nextMin")) {
                            childCursorsToFetch.add("min_id" to nextMin)
                        }
                        if (childCursorsToFetch.isNotEmpty()) {
                            antiBanPause(300L, 580L, pagesCompleted)
                        }
                    }
                }
            }
        }

        // Step 3: Comment Likes (if requested)
        if (extractionType.includesCommentLikes && commentTargetsForLikes.isNotEmpty()) {
            val sortedTargets = commentTargetsForLikes.sortedByDescending { it.likeCount }
            val totalTargets = sortedTargets.size
            AppLogger.info(
                "Extract",
                "شروع استخراج لایک کامنت‌ها برای $totalTargets کامنت دارای لایک",
            )
            var rateLimitHitDuringCommentLikes = false
            var webViewFallbackAttempts = 0
            for ((idx, targetComment) in sortedTargets.withIndex()) {
                if (rateLimitHitDuringCommentLikes) break
                currentCoroutineContext().ensureActive()
                emitProgress(
                    "در حال استخراج لایک‌های کامنت",
                    "کامنت ${idx + 1} از $totalTargets (@${targetComment.username} • ${targetComment.likeCount} لایک)…",
                    fraction = (idx + 1).toFloat() / totalTargets.toFloat(),
                )
                var maxId: String? = null
                val seenLikeCursors = HashSet<String>()
                var likePage = 0
                var fetchedUsersForThisComment = 0
                val shortSnippet = targetComment.text.take(40).let {
                    if (targetComment.text.length > 40) "$it…" else it
                }

                fun absorbCommentLiker(uid: String, username: String, fullName: String, pic: String, verified: Boolean) {
                    val safeUid = uid.ifBlank { username }
                    if (safeUid.isBlank()) return
                    val added = addRecord(
                        ExtractedRecord(
                            uniqueKey = "comment_like_${targetComment.itemId}_$safeUid",
                            kind = ExtractedItemKind.COMMENT_LIKE,
                            itemId = safeUid,
                            parentCommentId = targetComment.itemId,
                            targetCommentId = targetComment.itemId,
                            userId = uid,
                            username = username,
                            fullName = fullName,
                            profilePicUrl = pic,
                            isVerified = verified,
                            text = "لایک کامنت @${targetComment.username}: «$shortSnippet»",
                            createdAtUtc = targetComment.createdAtUtc,
                            likeCount = 0,
                            replyCount = 0,
                            referenceUrl = InstagramUrlParser.buildCommentLikeReference(
                                parsedUrl.postType,
                                parsedUrl.shortcode,
                                targetComment.itemId,
                                safeUid,
                            ),
                        ),
                    )
                    if (added) {
                        commentLikeCount++
                        fetchedUsersForThisComment++
                    }
                }

                do {
                    currentCoroutineContext().ensureActive()
                    val restUrls = buildList {
                        for (host in listOf("www.instagram.com", "i.instagram.com")) {
                            add(
                                buildString {
                                    append("https://$host/api/v1/comments/${targetComment.itemId}/likers/")
                                    if (!maxId.isNullOrBlank()) {
                                        append("?max_id=").append(URLEncoder.encode(maxId, "UTF-8"))
                                    }
                                },
                            )
                        }
                        if (likePage == 0) {
                            add("https://www.instagram.com/api/v1/comments/${targetComment.itemId}/comment_likers/")
                            add("https://i.instagram.com/api/v1/comments/${targetComment.itemId}/comment_likers/")
                        }
                    }
                    var likersJson: JSONObject? = null
                    for (likersUrl in restUrls) {
                        likersJson = try {
                            executeJsonGet(likersUrl, account)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: InstagramRateLimitException) {
                            AppLogger.warn("CommentLikes", "محدودیت سرعت در لایک کامنت‌ها؛ نتایج قبلی حفظ شد", e.message.orEmpty())
                            rateLimitHitDuringCommentLikes = true
                            null
                        } catch (e: Exception) {
                            AppLogger.warn(
                                "CommentLikes",
                                "تلاش ناموفق برای لایک کامنت ${targetComment.itemId}",
                                "${shortUrlForLog(likersUrl)} | ${e.message.orEmpty()}",
                            )
                            null
                        }
                        if (rateLimitHitDuringCommentLikes) break
                        if (likersJson != null && (likersJson.optJSONArray("users")?.length() ?: 0) > 0) {
                            break
                        }
                    }
                    if (rateLimitHitDuringCommentLikes) break

                    // GraphQL fallback with WebView retry + pagination
                    if ((likersJson == null || (likersJson.optJSONArray("users")?.length() ?: 0) == 0) &&
                        targetComment.likeCount > 0
                    ) {
                        var gqlAfter: String? = if (likePage == 0) null else maxId
                        val vars = JSONObject().apply {
                            put("comment_id", targetComment.itemId)
                            put("first", 50)
                            if (!gqlAfter.isNullOrBlank()) put("after", gqlAfter)
                        }.toString()
                        val gqlUrl = "https://www.instagram.com/graphql/query/?query_hash=5f0b1f6281e72053cbc07909c8d154ae&variables=" +
                            URLEncoder.encode(vars, "UTF-8")
                        var gqlResp = runCatching { executeJsonGet(gqlUrl, account) }.getOrNull()
                        var likedByObj = gqlResp?.optJSONObject("data")?.optJSONObject("comment")?.optJSONObject("edge_liked_by")
                        var edges = likedByObj?.optJSONArray("edges")
                        if ((edges == null || edges.length() == 0) && webViewBridge != null) {
                            val wvDirect = runCatching {
                                webViewBridge.fetch(
                                    url = gqlUrl,
                                    method = "GET",
                                    cookieHeader = account.sessionCookie,
                                    csrfToken = account.csrfToken,
                                    wwwClaim = effectiveClaim(account.sessionCookie, account.wwwClaim),
                                    referer = parsedUrl.canonicalPostUrl,
                                    userAgent = account.userAgent.ifBlank { WEB_DESKTOP_USER_AGENT },
                                )
                            }.getOrNull()
                            if (wvDirect != null && wvDirect.status in 200..299) {
                                gqlResp = runCatching { JSONObject(wvDirect.body) }.getOrNull()
                                likedByObj = gqlResp?.optJSONObject("data")?.optJSONObject("comment")?.optJSONObject("edge_liked_by")
                                edges = likedByObj?.optJSONArray("edges")
                            }
                        }
                        if (edges != null && edges.length() > 0) {
                            val synthUsers = JSONArray()
                            for (eIdx in 0 until edges.length()) {
                                edges.optJSONObject(eIdx)?.optJSONObject("node")?.let { synthUsers.put(it) }
                            }
                            val pageInfo = likedByObj?.optJSONObject("page_info")
                            val hasNext = pageInfo?.optBoolean("has_next_page", false) == true
                            val endCursor = pageInfo?.optString("end_cursor").orEmpty()
                            likersJson = JSONObject().put("users", synthUsers).apply {
                                if (hasNext && endCursor.isNotBlank()) put("next_max_id", endCursor)
                            }
                        }
                    }

                    // Live Chromium WebView fallback: open comment permalink, long-press heart & click likes dialog
                    if ((likersJson == null || (likersJson.optJSONArray("users")?.length() ?: 0) == 0) &&
                        likePage == 0 &&
                        targetComment.likeCount > 0 &&
                        webViewBridge != null &&
                        webViewFallbackAttempts < 25
                    ) {
                        webViewFallbackAttempts++
                        val wvRes = runCatching {
                            webViewBridge.fetchCommentLikersViaWebUi(
                                commentUrl = targetComment.referenceUrl,
                                commentId = targetComment.itemId,
                                commentUsername = targetComment.username,
                                cookieHeader = account.sessionCookie,
                                userAgent = account.userAgent.ifBlank { WEB_DESKTOP_USER_AGENT },
                            )
                        }.getOrNull()
                        if (wvRes != null) {
                            wvRes.capturedPayloads.forEach { rawPayload ->
                                val pObj = runCatching { JSONObject(rawPayload) }.getOrNull()
                                val arr = pObj?.optJSONArray("users")
                                    ?: pObj?.optJSONObject("data")?.optJSONObject("comment")?.optJSONObject("edge_liked_by")?.optJSONArray("edges")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val node = arr.optJSONObject(i)?.let { it.optJSONObject("node") ?: it } ?: continue
                                        val uid = node.optString("pk").ifBlank { node.optString("id") }
                                        val uname = node.optString("username")
                                        if (uname.isNotBlank()) {
                                            absorbCommentLiker(
                                                uid = uid,
                                                username = uname,
                                                fullName = node.optString("full_name"),
                                                pic = node.optString("profile_pic_url"),
                                                verified = node.optBoolean("is_verified", false),
                                            )
                                        }
                                    }
                                }
                            }
                            wvRes.users.forEach { domUser ->
                                absorbCommentLiker(
                                    uid = domUser.userId,
                                    username = domUser.username,
                                    fullName = domUser.fullName,
                                    pic = domUser.profilePicUrl,
                                    verified = false,
                                )
                            }
                        }
                        onSnapshotUpdated(records.toList())
                        antiBanPause(450L, 850L, webViewFallbackAttempts)
                    }

                    if (likersJson == null) break
                    pagesCompleted++
                    likePage++

                    val users = likersJson.optJSONArray("users") ?: JSONArray()
                    for (i in 0 until users.length()) {
                        val user = users.optJSONObject(i) ?: continue
                        val uid = user.optString("pk").ifBlank { user.optString("id") }
                        val username = user.optString("username")
                        absorbCommentLiker(
                            uid = uid,
                            username = username,
                            fullName = user.optString("full_name"),
                            pic = user.optString("profile_pic_url"),
                            verified = user.optBoolean("is_verified", false),
                        )
                    }
                    onSnapshotUpdated(records.toList())
                    val nextMax = likersJson.optString("next_max_id").takeIf {
                        it.isNotBlank() && it != "null" && seenLikeCursors.add(it)
                    }
                    maxId = nextMax
                    if (maxId != null) antiBanPause(320L, 580L, pagesCompleted)
                } while (maxId != null && likePage < 600)
                if (fetchedUsersForThisComment > 0) {
                    antiBanPause(220L, 420L, pagesCompleted)
                } else {
                    antiBanPause(120L, 240L, pagesCompleted)
                }
            }
            if (rateLimitHitDuringCommentLikes && records.isEmpty()) {
                throw InstagramRateLimitException(
                    "محدودیت سرعت اینستاگرام در دریافت لایک کامنت‌ها اعمال شد. چند دقیقه بعد تلاش کنید.",
                )
            }
            if (extractionType == ExtractionType.COMMENT_LIKES_ONLY && commentLikeCount == 0 && records.isEmpty()) {
                AppLogger.warn("CommentLikes", "اینستاگرام لیست لایک‌کنندگان کامنت‌های این پست را برنگرداند")
                throw InstagramApiException(
                    "برای ${commentTargetsForLikes.size} کامنت دارای لایک، اینستاگرام اجازه دسترسی به لیست لایک‌کنندگان کامنت را نداد یا لیست مخفی است.",
                )
            }
        } else if (extractionType.includesCommentLikes) {
            AppLogger.info("CommentLikes", "کامنتی با لایک بیشتر از ۰ در این پست یافت نشد یا محدود شده است")
            if (extractionType == ExtractionType.COMMENT_LIKES_ONLY) {
                throw InstagramApiException("هیچ کامنتی با لایک بیشتر از صفر در این پست یافت نشد.")
            }
        }

        AppLogger.success(
            "Extract",
            "استخراج تکمیل شد: $commentCount کامنت، $replyCount پاسخ، $postLikeCount لایک پست، $commentLikeCount لایک کامنت",
        )

        val ordered = orderWithNestedReplies(records)
        val actualComments = ordered.count { it.kind == ExtractedItemKind.COMMENT }
        val actualReplies = ordered.count { it.kind == ExtractedItemKind.REPLY }
        val actualPostLikes = ordered.count { it.kind == ExtractedItemKind.POST_LIKE }
        val actualCommentLikes = ordered.count { it.kind == ExtractedItemKind.COMMENT_LIKE }

        ExtractionBatch(
            batchId = UUID.randomUUID().toString(),
            postUrl = parsedUrl.canonicalPostUrl,
            postType = parsedUrl.postType,
            shortcode = parsedUrl.shortcode,
            mediaId = resolvedMediaId,
            extractionType = extractionType,
            extractedAtMillis = System.currentTimeMillis(),
            totalComments = actualComments,
            totalReplies = actualReplies,
            totalPostLikes = actualPostLikes,
            totalCommentLikes = actualCommentLikes,
            items = ordered,
            postMetadata = postMeta,
        )
    }

    suspend fun searchCommentLive(
        parsedUrl: ParsedInstagramUrl,
        targetCommentId: String,
        account: InstagramAccount,
    ): SearchCommentResult? = withContext(Dispatchers.IO) {
        val postMeta = fetchPostMetadata(parsedUrl, account)
        val mediaId = postMeta.mediaId.ifBlank { parsedUrl.mediaId }

        val targetedUrl =
            "https://www.instagram.com/api/v1/media/$mediaId/comments/" +
                "?can_support_threading=true&permalink_enabled=false&target_comment_id=$targetCommentId"

        val firstJson = executeJsonGet(targetedUrl, account)
        findCommentInResponse(
            json = firstJson,
            targetCommentId = targetCommentId,
            parsedUrl = parsedUrl,
            mediaId = mediaId,
            account = account,
            postMeta = postMeta,
        )?.let { return@withContext it }

        var cursorParam: Pair<String, String>? = nextCommentCursor(firstJson, hashSetOf())
        val seenCursors = HashSet<String>()
        cursorParam?.let { seenCursors.add("${it.first}:${it.second}") }
        var page = 0
        while (cursorParam != null && page < 60) {
            currentCoroutineContext().ensureActive()
            page++
            val nextUrl =
                "https://www.instagram.com/api/v1/media/$mediaId/comments/" +
                    "?can_support_threading=true&permalink_enabled=false&${cursorParam.first}=" +
                    URLEncoder.encode(cursorParam.second, "UTF-8")
            val json = executeJsonGet(nextUrl, account)
            findCommentInResponse(
                json = json,
                targetCommentId = targetCommentId,
                parsedUrl = parsedUrl,
                mediaId = mediaId,
                account = account,
                postMeta = postMeta,
            )?.let { return@withContext it }
            cursorParam = nextCommentCursor(json, seenCursors)
            if (cursorParam != null) antiBanPause(300L, 550L, page)
        }
        null
    }

    private fun nextCommentCursor(json: JSONObject, seen: MutableSet<String>): Pair<String, String>? {
        val nextMin = json.optString("next_min_id").takeIf { it.isNotBlank() && it != "null" }
        val nextMax = json.optString("next_max_id").takeIf { it.isNotBlank() && it != "null" }
        return when {
            nextMin != null && seen.add("min_id:$nextMin") -> "min_id" to nextMin
            nextMax != null && seen.add("max_id:$nextMax") -> "max_id" to nextMax
            else -> null
        }
    }

    private suspend fun findCommentInResponse(
        json: JSONObject,
        targetCommentId: String,
        parsedUrl: ParsedInstagramUrl,
        mediaId: String,
        account: InstagramAccount,
        postMeta: PostMetadata,
    ): SearchCommentResult? {
        val comments = json.optJSONArray("comments") ?: JSONArray()
        for (i in 0 until comments.length()) {
            val obj = comments.optJSONObject(i) ?: continue
            val parent = parseCommentObject(
                obj = obj,
                postType = parsedUrl.postType,
                shortcode = parsedUrl.shortcode,
                parentCommentId = null,
            ) ?: continue

            val previewChildren = obj.optJSONArray("preview_child_comments") ?: JSONArray()
            val childRecords = mutableListOf<ExtractedRecord>()
            for (j in 0 until previewChildren.length()) {
                val cObj = previewChildren.optJSONObject(j) ?: continue
                parseCommentObject(
                    obj = cObj,
                    postType = parsedUrl.postType,
                    shortcode = parsedUrl.shortcode,
                    parentCommentId = parent.itemId,
                )?.let { childRecords.add(it) }
            }

            if (parent.itemId == targetCommentId) {
                if (parent.replyCount > childRecords.size) {
                    val more = fetchAllChildReplies(
                        mediaId = mediaId,
                        parentId = parent.itemId,
                        postType = parsedUrl.postType,
                        shortcode = parsedUrl.shortcode,
                        account = account,
                    )
                    val existingIds = childRecords.map { it.itemId }.toSet()
                    childRecords.addAll(more.filter { it.itemId !in existingIds })
                }
                return SearchCommentResult(
                    targetComment = parent,
                    parentComment = null,
                    replies = childRecords,
                    sourceLabel = "دریافت مستقیم از اینستاگرام",
                    postMetadata = postMeta,
                )
            }

            val matchedChild = childRecords.firstOrNull { it.itemId == targetCommentId }
            if (matchedChild != null) {
                return SearchCommentResult(
                    targetComment = matchedChild,
                    parentComment = parent,
                    replies = emptyList(),
                    sourceLabel = "دریافت مستقیم از اینستاگرام",
                    postMetadata = postMeta,
                )
            }
        }
        return null
    }

    private suspend fun fetchAllChildReplies(
        mediaId: String,
        parentId: String,
        postType: String,
        shortcode: String,
        account: InstagramAccount,
    ): List<ExtractedRecord> {
        val list = mutableListOf<ExtractedRecord>()
        var cursor: String? = null
        val seen = HashSet<String>()
        var page = 0
        do {
            val url = buildString {
                append("https://www.instagram.com/api/v1/media/$mediaId/comments/$parentId/child_comments/")
                if (!cursor.isNullOrBlank()) {
                    append("?max_id=").append(URLEncoder.encode(cursor, "UTF-8"))
                }
            }
            val json = runCatching {
                executeJsonGet(url, account)
            }.getOrNull() ?: break
            val children = json.optJSONArray("child_comments") ?: JSONArray()
            for (k in 0 until children.length()) {
                val cObj = children.optJSONObject(k) ?: continue
                parseCommentObject(cObj, postType, shortcode, parentId)?.let { list.add(it) }
            }
            cursor = json.optString("next_max_child_cursor").takeIf {
                it.isNotBlank() && it != "null" && seen.add(it)
            }
            page++
            if (cursor != null) antiBanPause(250L, 450L, page)
        } while (cursor != null && page < 100)
        return list
    }

    internal fun parseCommentObject(
        obj: JSONObject,
        postType: String,
        shortcode: String,
        parentCommentId: String?,
    ): ExtractedRecord? {
        val pk = obj.optString("pk").ifBlank { obj.optString("id") }
        if (pk.isBlank()) return null
        val user = obj.optJSONObject("user") ?: obj.optJSONObject("owner")
        val uid = user?.optString("pk").orEmpty()
            .ifBlank { user?.optString("id").orEmpty() }
            .ifBlank { obj.optString("user_id") }
        val username = user?.optString("username").orEmpty().ifBlank { "unknown" }
        val fullName = user?.optString("full_name").orEmpty()
        val pic = user?.optString("profile_pic_url").orEmpty()
        val verified = user?.optBoolean("is_verified", false) ?: false
        val text = obj.optString("text")
        val createdAt = obj.optLong("created_at_utc", obj.optLong("created_at", 0L))
        val likeCount = obj.optInt("comment_like_count", -1).takeIf { it >= 0 }
            ?: obj.optInt("like_count", -1).takeIf { it >= 0 }
            ?: obj.optJSONObject("edge_liked_by")?.optInt("count", 0)
            ?: 0
        val childCount = obj.optInt("child_comment_count", -1).takeIf { it >= 0 }
            ?: obj.optJSONObject("edge_threaded_comments")?.optInt("count", 0)
            ?: 0
        val kind = if (parentCommentId == null) ExtractedItemKind.COMMENT else ExtractedItemKind.REPLY

        return ExtractedRecord(
            uniqueKey = "${kind.name}_$pk",
            kind = kind,
            itemId = pk,
            parentCommentId = parentCommentId,
            targetCommentId = null,
            userId = uid,
            username = username,
            fullName = fullName,
            profilePicUrl = pic,
            isVerified = verified,
            text = text,
            createdAtUtc = createdAt,
            likeCount = likeCount,
            replyCount = childCount,
            referenceUrl = InstagramUrlParser.buildCommentUrl(postType, shortcode, pk),
        )
    }

    private fun orderWithNestedReplies(records: List<ExtractedRecord>): List<ExtractedRecord> {
        val comments = records.filter { it.kind == ExtractedItemKind.COMMENT }
        val repliesByParent = records.filter { it.kind == ExtractedItemKind.REPLY }
            .groupBy { it.parentCommentId }
        val postLikes = records.filter { it.kind == ExtractedItemKind.POST_LIKE }
        val commentLikes = records.filter { it.kind == ExtractedItemKind.COMMENT_LIKE }

        val result = ArrayList<ExtractedRecord>(records.size)
        for (comment in comments) {
            result.add(comment)
            result.addAll(repliesByParent[comment.itemId].orEmpty())
        }
        val addedReplyKeys = result.asSequence().filter { it.kind == ExtractedItemKind.REPLY }
            .map { it.uniqueKey }.toSet()
        records.filter { it.kind == ExtractedItemKind.REPLY && it.uniqueKey !in addedReplyKeys }
            .forEach { result.add(it) }

        result.addAll(postLikes)
        result.addAll(commentLikes)
        return result
    }

    internal data class JsonResponseWithCookies(
        val json: JSONObject,
        val capturedCsrf: String?,
        val capturedCookies: Map<String, String> = emptyMap(),
        val capturedWwwClaim: String? = null,
    )

    private data class HtmlViewerSession(
        val userId: String?,
        val username: String?,
        val fullName: String?,
        val profilePicUrl: String?,
        val csrfToken: String?,
        val capturedCookies: Map<String, String> = emptyMap(),
    )

    private suspend fun fetchHomeViewerInfo(
        cookieHeader: String,
        userAgent: String,
    ): HtmlViewerSession? {
        val request = Request.Builder()
            .url("https://www.instagram.com/")
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .apply {
                if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
            }
            .build()

        val outcome = try {
            executeWithManualRedirects(request, cookieHeader, maxHops = 5)
        } catch (e: IOException) {
            throw InstagramApiException("خطا در اتصال به اینترنت: ${e.localizedMessage ?: "بررسی شبکه"}")
        }

        if (outcome.redirectedToLoginOrChallenge) {
            throw InstagramSessionExpiredException("نشست اینستاگرام معتبر نیست. لطفاً دوباره وارد شوید.")
        }
        if (outcome.code !in 200..299 || outcome.body.isBlank()) {
            return null
        }
        val html = outcome.body
        val capturedCookies = outcome.capturedCookies
        val setCookieCsrf = capturedCookies["csrftoken"]
        val htmlCsrf = Regex("\"csrf_token\"\\s*:\\s*\"([^\"]+)\"")
            .find(html)?.groupValues?.getOrNull(1)
        val csrf = setCookieCsrf ?: htmlCsrf

        val viewerId = Regex("\"(?:viewerId|actorID)\"\\s*:\\s*\"(\\d+)\"")
            .find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it != "0" }

        val viewerBlock = Regex("PolarisViewer.{0,800}", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.value ?: html
        val username = Regex("\"username\"\\s*:\\s*\"([A-Za-z0-9._]+)\"")
            .find(viewerBlock)?.groupValues?.getOrNull(1)
        val fullName = Regex("\"full_name\"\\s*:\\s*\"([^\"]*)\"")
            .find(viewerBlock)?.groupValues?.getOrNull(1)
            ?.let { decodeJsonEscapes(it) }
        val profilePic = Regex("\"profile_pic_url\"\\s*:\\s*\"([^\"]+)\"")
            .find(viewerBlock)?.groupValues?.getOrNull(1)
            ?.replace("\\/", "/")

        if (viewerId.isNullOrBlank() && username.isNullOrBlank()) {
            return null
        }

        return HtmlViewerSession(
            userId = viewerId,
            username = username,
            fullName = fullName,
            profilePicUrl = profilePic,
            csrfToken = csrf,
            capturedCookies = capturedCookies,
        )
    }

    private fun parseSetCookieMap(headers: List<String>): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        headers.forEach { header ->
            val pair = header.split(";").firstOrNull()?.trim().orEmpty()
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (key.isNotBlank() && value.isNotBlank() && value != "\"\"" && value != "deleted") {
                    map[key] = value
                }
            }
        }
        return map
    }

    private fun decodeJsonEscapes(input: String): String {
        return runCatching {
            JSONObject("{\"v\":\"$input\"}").getString("v")
        }.getOrDefault(input)
    }

    suspend fun isSessionActuallyValid(account: InstagramAccount): Boolean = withContext(Dispatchers.IO) {
        ensureNetworkTunnelReady()
        val checkUrl = "https://www.instagram.com/api/v1/accounts/current_user/?edit=true"
        val viaApi = runCatching {
            val resp = executeJsonGetWithCookies(
                url = checkUrl,
                cookieHeader = account.sessionCookie,
                csrfToken = account.csrfToken,
                userAgent = account.userAgent.ifBlank { WEB_DESKTOP_USER_AGENT },
                wwwClaim = account.wwwClaim.ifBlank { "0" },
            )
            val userObj = resp.json.optJSONObject("user")
            userObj != null && (userObj.optString("pk").isNotBlank() || userObj.optString("username").isNotBlank())
        }.getOrNull()
        if (viaApi == true) {
            AppLogger.info("Auth", "بررسی سلامت نشست: سشن @${account.username} همچنان فعال است")
            return@withContext true
        }

        val snap = runCatching {
            fetchHtmlSnapshotWithFallback("https://www.instagram.com/accounts/edit/", account, preferWebView = webViewBridge != null)
        }.getOrNull()
        if (snap != null) {
            val onLoginWall = snap.finalUrl.contains("accounts/login", ignoreCase = true) ||
                snap.finalUrl.contains("/challenge", ignoreCase = true) ||
                snap.title.contains("Login", ignoreCase = true) ||
                snap.renderedBodyText.contains("Sign up for Instagram", ignoreCase = true)
            val validViewerId = snap.viewerId.isNotBlank() && snap.viewerId != "0" && snap.viewerId.all(Char::isDigit)
            val validViewerName = snap.viewerUsername.isNotBlank() &&
                !snap.viewerUsername.equals("null", ignoreCase = true)
            val valid = !onLoginWall && (validViewerId || validViewerName)
            AppLogger.info(
                "Auth",
                if (valid) "نشست @${account.username} فعال تشخیص داده شد" else "نشست @${account.username} منقضی شده است",
                "finalUrl=${snap.finalUrl}, viewerId=${snap.viewerId}, viewerUser=${snap.viewerUsername}",
            )
            return@withContext valid
        }
        false
    }

    private fun hasHydratedInstagramData(snap: WebViewHtmlSnapshot): Boolean {
        val desc = snap.ogDescription.ifBlank { snap.description }
        if (desc.contains("Followers", ignoreCase = true) || desc.contains("فالوور")) {
            return true
        }
        val hasViewer = snap.viewerId.isNotBlank() && snap.viewerId != "0" && snap.viewerUsername.isNotBlank()
        val hasDomainScript = snap.jsonScripts.any { raw ->
            raw.contains("edge_followed_by", ignoreCase = true) ||
                raw.contains("follower_count", ignoreCase = true) ||
                raw.contains("shortcode_media", ignoreCase = true) ||
                raw.contains("edge_hashtag_to_media", ignoreCase = true)
        }
        return hasViewer || hasDomainScript
    }

    internal suspend fun fetchHtmlSnapshotWithFallback(
        url: String,
        account: InstagramAccount,
        preferWebView: Boolean = false,
    ): WebViewHtmlSnapshot? {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) return null
        ensureNetworkTunnelReady()
        val ua = account.userAgent.ifBlank { WEB_DESKTOP_USER_AGENT }
        val shortUrl = shortUrlForLog(url)

        if (!preferWebView) {
            val (code, html) = runCatching {
                executeTextGet(url, account.sessionCookie, ua)
            }.getOrDefault(0 to "")

            if (code in 200..299 && html.isNotBlank() && !html.contains("accounts/login", ignoreCase = true)) {
                val parsed = parseHtmlToSnapshot(url, html)
                if (hasHydratedInstagramData(parsed)) {
                    return parsed
                }
            }
            AppLogger.info("HTML", "صفحه نیاز به اجرای جاوااسکریپت در WebView دارد (کد $code)", shortUrl)
        }

        val bridge = webViewBridge ?: return null
        return bridge.loadHtmlPage(url, account.sessionCookie, ua)
    }

    private fun parseHtmlToSnapshot(url: String, html: String): WebViewHtmlSnapshot {
        val scripts = mutableListOf<String>()
        val scriptRegex = Regex(
            "<script[^>]*type=[\"']application/json[\"'][^>]*>(.*?)</script>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        scriptRegex.findAll(html).forEach { match ->
            val raw = match.groupValues.getOrNull(1).orEmpty()
            if (raw.length > 20) scripts.add(raw)
        }
        fun metaVal(attr: String, key: String): String {
            return Regex("<meta\\s+[^>]*$attr=[\"']$key[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
                ?: Regex("<meta\\s+[^>]*content=[\"']([^\"']*)[\"'][^>]*$attr=[\"']$key[\"']", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.getOrNull(1)
                ?: ""
        }
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.getOrNull(1).orEmpty().trim()
        val viewerId = Regex("\"(?:viewerId|actorID)\"\\s*:\\s*\"(\\d+)\"")
            .find(html)?.groupValues?.getOrNull(1).orEmpty()
        val viewerBlock = Regex("PolarisViewer.{0,800}", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.value ?: ""
        val viewerUsername = Regex("\"username\"\\s*:\\s*\"([A-Za-z0-9._]+)\"")
            .find(viewerBlock)?.groupValues?.getOrNull(1).orEmpty()

        return WebViewHtmlSnapshot(
            finalUrl = url,
            title = title,
            ogTitle = metaVal("property", "og:title"),
            ogDescription = metaVal("property", "og:description"),
            description = metaVal("name", "description"),
            ogImage = metaVal("property", "og:image"),
            ogVideo = metaVal("property", "og:video:secure_url").ifBlank { metaVal("property", "og:video") },
            viewerId = viewerId,
            viewerUsername = viewerUsername,
            jsonScripts = scripts,
        )
    }

    internal suspend fun executeTextGet(
        url: String,
        cookieHeader: String,
        userAgent: String = WEB_DESKTOP_USER_AGENT,
    ): Pair<Int, String> {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) {
            throw InstagramApiException("آدرس درخواست نامعتبر است.")
        }
        ensureNetworkTunnelReady()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", "https://www.instagram.com/")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "same-origin")
            .header("Sec-Fetch-User", "?1")
            .header("Upgrade-Insecure-Requests", "1")
            .apply {
                if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
            }
            .build()
        val outcome = try {
            executeWithManualRedirects(request, cookieHeader, maxHops = 5)
        } catch (e: IOException) {
            AppLogger.warn("HTTP", "خطای شبکه در دریافت صفحه", "${shortUrlForLog(url)}: ${e.localizedMessage}")
            throw InstagramApiException("خطا در اتصال به اینترنت: ${e.localizedMessage ?: "بررسی شبکه"}")
        }
        return if (outcome.redirectedToLoginOrChallenge) {
            outcome.code to "accounts/login"
        } else {
            outcome.code to outcome.body
        }
    }

    internal suspend fun executeJsonGet(
        url: String,
        account: InstagramAccount,
    ): JSONObject = executeJsonGetWithCookies(
        url = url,
        cookieHeader = account.sessionCookie,
        csrfToken = account.csrfToken,
        userAgent = account.userAgent.ifBlank { WEB_DESKTOP_USER_AGENT },
        wwwClaim = account.wwwClaim.ifBlank { "0" },
    ).json

    internal suspend fun executeJsonGet(
        url: String,
        cookieHeader: String,
        csrfToken: String,
        userAgent: String = WEB_DESKTOP_USER_AGENT,
        wwwClaim: String = "0",
    ): JSONObject = executeJsonGetWithCookies(url, cookieHeader, csrfToken, userAgent, wwwClaim).json

    private suspend fun tryWebViewJsonFallback(
        url: String,
        cookieHeader: String,
        csrfToken: String,
        userAgent: String,
        wwwClaim: String,
        reason: String,
    ): JsonResponseWithCookies? {
        val bridge = webViewBridge ?: return null
        if (!url.startsWith("https://www.instagram.com", ignoreCase = true)) return null
        val shortUrl = shortUrlForLog(url)
        AppLogger.info("WebView", "اجرای درخواست جایگزین از طریق WebView ($reason)", shortUrl)

        val wvResult = bridge.fetch(
            url = url,
            method = "GET",
            cookieHeader = cookieHeader,
            csrfToken = csrfToken,
            wwwClaim = effectiveClaim(cookieHeader, wwwClaim),
            userAgent = userAgent,
        ) ?: return null

        if (wvResult.wwwClaim.isNotBlank()) {
            recordClaim(cookieHeader, wvResult.wwwClaim)
        }
        if (wvResult.error.isNotBlank()) {
            AppLogger.warn("WebView", "خطای fetch در WebView", "$shortUrl -> ${wvResult.error}")
            return null
        }

        val status = wvResult.status
        val body = wvResult.body
        if (status == 429) {
            throw InstagramRateLimitException(
                "اینستاگرام موقتاً محدودیت سرعت اعمال کرده است (429). چند دقیقه صبر کنید.",
            )
        }

        val parsedJson = runCatching { JSONObject(body) }.getOrNull()
        val msg = parsedJson?.optString("message").orEmpty()

        if (msg.contains("challenge", ignoreCase = true) || msg.contains("checkpoint", ignoreCase = true)) {
            AppLogger.error("WebView", "نیاز به تأیید امنیتی (Challenge)", "$shortUrl -> $msg")
            throw InstagramSessionExpiredException(
                "اینستاگرام درخواست تأیید امنیتی (Challenge) داده است. داخل صفحه ورود تأیید را انجام دهید.",
            )
        }
        if (parsedJson?.optBoolean("require_login", false) == true || msg == "login_required") {
            AppLogger.error("WebView", "سرور در پاسخ WebView وضعیت login_required داد", shortUrl)
            throw InstagramSessionExpiredException("نشست اینستاگرام منقضی شده است. لطفاً دوباره متصل شوید.")
        }

        if (status in 200..299 && parsedJson != null) {
            if (parsedJson.optString("status") == "fail") {
                val failMsg = msg.ifBlank { "خطا در پاسخ سرور" }
                AppLogger.warn("WebView", "پاسخ fail از WebView", "$shortUrl -> $failMsg")
                throw InstagramApiException(failMsg)
            }
            AppLogger.success("WebView", "دریافت موفق از WebView ($status)", shortUrl)
            return JsonResponseWithCookies(
                json = parsedJson,
                capturedCsrf = null,
                capturedCookies = emptyMap(),
                capturedWwwClaim = wvResult.wwwClaim.takeIf { it.isNotBlank() },
            )
        }

        AppLogger.warn(
            "WebView",
            "پاسخ غیرموفق WebView (کد $status)",
            "$shortUrl | msg=${msg.ifBlank { body.take(160) }}",
        )
        return null
    }

    internal suspend fun executeJsonGetWithCookies(
        url: String,
        cookieHeader: String,
        csrfToken: String,
        userAgent: String = WEB_DESKTOP_USER_AGENT,
        wwwClaim: String = "0",
    ): JsonResponseWithCookies {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) {
            throw InstagramApiException("آدرس درخواست نامعتبر است.")
        }
        ensureNetworkTunnelReady()
        val isSubdomainApi = url.startsWith("https://i.instagram.com", ignoreCase = true)
        val effectiveUa = if (isSubdomainApi) {
            MOBILE_APP_USER_AGENT
        } else {
            userAgent.ifBlank { WEB_DESKTOP_USER_AGENT }
        }
        val activeClaim = effectiveClaim(cookieHeader, wwwClaim)
        val shortUrl = shortUrlForLog(url)

        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", effectiveUa)
                .header("Accept", "*/*")
                .header("Accept-Language", "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7")
                .header("X-IG-App-ID", if (isSubdomainApi) ANDROID_IG_APP_ID else IG_APP_ID)
                .header("X-IG-WWW-Claim", activeClaim)
                .apply {
                    if (isSubdomainApi) {
                        header("X-IG-Capabilities", "3brTv10=")
                        header("X-IG-Connection-Type", "WIFI")
                    } else {
                        header("Referer", "https://www.instagram.com/")
                        header("Origin", "https://www.instagram.com")
                        header("X-ASBD-ID", IG_ASBD_ID)
                        header("X-Requested-With", "XMLHttpRequest")
                        header("Sec-Fetch-Dest", "empty")
                        header("Sec-Fetch-Mode", "cors")
                        header("Sec-Fetch-Site", "same-origin")
                    }
                    if (csrfToken.isNotBlank()) header("X-CSRFToken", csrfToken)
                    if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
                }
                .build()

            val response = try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                if (attempt < 2) {
                    attempt++
                    delay(1200L * attempt)
                    continue
                }
                AppLogger.warn("HTTP", "خطای اتصال شبکه", "$shortUrl -> ${e.localizedMessage}")
                throw InstagramApiException("خطا در اتصال به اینترنت: ${e.localizedMessage ?: "بررسی شبکه"}")
            }

            var rateLimited = false
            var webViewFallbackReason: String? = null
            val result = response.use { resp ->
                val code = resp.code
                val body = resp.body?.string().orEmpty()
                val capturedCookies = parseSetCookieMap(resp.headers("Set-Cookie"))
                val capturedCsrf = capturedCookies["csrftoken"]
                val capturedClaim = resp.header("x-ig-set-www-claim")
                recordClaim(cookieHeader, capturedClaim)

                if (code == 429) {
                    if (attempt < 2) {
                        rateLimited = true
                        return@use null
                    }
                    webViewFallbackReason = "HTTP 429"
                    return@use null
                }

                if (code == 401 || code == 403) {
                    val parsedErrJson = runCatching { JSONObject(body) }.getOrNull()
                    val bodyMsg = parsedErrJson?.optString("message").orEmpty()
                    AppLogger.warn(
                        "HTTP",
                        "مسدودسازی موقت یا عدم دسترسی ($code)",
                        "$shortUrl | msg=${bodyMsg.ifBlank { body.take(150) }}",
                    )
                    if (bodyMsg.contains("challenge", ignoreCase = true) ||
                        bodyMsg.contains("checkpoint", ignoreCase = true)
                    ) {
                        throw InstagramSessionExpiredException(
                            "اینستاگرام درخواست تأیید امنیتی (Challenge) داده است. داخل صفحه اینستاگرام تأیید را انجام دهید.",
                        )
                    }
                    if (!isSubdomainApi && webViewBridge != null) {
                        webViewFallbackReason = "HTTP $code"
                        return@use null
                    }
                    if (parsedErrJson?.optBoolean("require_login", false) == true || bodyMsg == "login_required") {
                        throw InstagramSessionExpiredException(
                            "نشست حساب اینستاگرام منقضی شده است. لطفاً دوباره متصل شوید.",
                        )
                    }
                    throw InstagramEndpointBlockedException(
                        code,
                        "دسترسی به این بخش محدود شد (کد $code${if (bodyMsg.isNotBlank()) ": $bodyMsg" else ""}).",
                    )
                }

                if (code == 400 || code == 404) {
                    AppLogger.warn("HTTP", "پاسخ $code از OkHttp", "$shortUrl -> ${body.take(180)}")
                    if (!isSubdomainApi && webViewBridge != null) {
                        webViewFallbackReason = "HTTP $code"
                        return@use null
                    }
                    if (code == 404) {
                        throw InstagramApiException("پست یا منبع مورد نظر یافت نشد یا صفحه خصوصی است.")
                    }
                    throw InstagramApiException("پاسخ نامعتبر از سرور اینستاگرام (کد $code).")
                }
                if (code !in 200..299) {
                    AppLogger.warn("HTTP", "پاسخ نامعتبر سرور ($code)", shortUrl)
                    if (!isSubdomainApi && webViewBridge != null) {
                        webViewFallbackReason = "HTTP $code"
                        return@use null
                    }
                    throw InstagramApiException("پاسخ نامعتبر از سرور اینستاگرام (کد $code).")
                }

                val json = try {
                    JSONObject(body)
                } catch (_: Exception) {
                    if (body.contains("login", ignoreCase = true) && body.contains("accounts/login", ignoreCase = true)) {
                        AppLogger.warn("HTTP", "ریدایرکت به صفحه لاگین در پاسخ JSON", shortUrl)
                        if (!isSubdomainApi && webViewBridge != null) {
                            webViewFallbackReason = "HTML login redirect"
                            return@use null
                        }
                        throw InstagramSessionExpiredException(
                            "نیاز به ورود مجدد به اینستاگرام است.",
                        )
                    }
                    AppLogger.warn("HTTP", "پاسخ غیر JSON دریافت شد", "$shortUrl -> ${body.take(140)}")
                    if (!isSubdomainApi && webViewBridge != null) {
                        webViewFallbackReason = "Non-JSON response"
                        return@use null
                    }
                    throw InstagramApiException("پاسخ دریافتی از اینستاگرام قابل پردازش نبود.")
                }

                val message = json.optString("message")
                if (message.contains("challenge", ignoreCase = true) ||
                    message.contains("checkpoint", ignoreCase = true)
                ) {
                    AppLogger.error("HTTP", "چالش امنیتی اینستاگرام", "$shortUrl -> $message")
                    throw InstagramSessionExpiredException(
                        "اینستاگرام نیاز به تأیید امنیتی (Challenge) دارد. ابتدا آن را در صفحه ورود تأیید کنید.",
                    )
                }

                if (json.optBoolean("require_login", false) ||
                    message == "login_required"
                ) {
                    AppLogger.warn("HTTP", "پاسخ require_login/login_required از OkHttp", shortUrl)
                    if (!isSubdomainApi && webViewBridge != null) {
                        webViewFallbackReason = "login_required"
                        return@use null
                    }
                    throw InstagramSessionExpiredException(
                        "نشست اینستاگرام شما منقضی شده است. لطفاً دوباره متصل شوید.",
                    )
                }

                if (json.optString("status") == "fail") {
                    val msg = message.ifBlank { "خطا در دریافت اطلاعات از اینستاگرام" }
                    AppLogger.warn("HTTP", "پاسخ fail از سرور", "$shortUrl -> $msg")
                    if (msg.contains("wait", ignoreCase = true) || msg.contains("rate", ignoreCase = true)) {
                        if (attempt < 2) {
                            rateLimited = true
                            return@use null
                        }
                        throw InstagramRateLimitException("محدودیت موقت اینستاگرام: $msg")
                    }
                    throw InstagramApiException(msg)
                }

                JsonResponseWithCookies(json, capturedCsrf, capturedCookies, capturedClaim)
            }

            val fallbackReason = webViewFallbackReason
            if (fallbackReason != null) {
                tryWebViewJsonFallback(
                    url = url,
                    cookieHeader = cookieHeader,
                    csrfToken = csrfToken,
                    userAgent = effectiveUa,
                    wwwClaim = activeClaim,
                    reason = fallbackReason,
                )?.let { return it }

                if (fallbackReason == "HTTP 429") {
                    throw InstagramRateLimitException(
                        "اینستاگرام موقتاً محدودیت سرعت اعمال کرده است (429). چند دقیقه صبر کنید.",
                    )
                }
                if (fallbackReason == "login_required" || fallbackReason == "HTML login redirect") {
                    throw InstagramSessionExpiredException(
                        "نشست اینستاگرام شما منقضی شده است. لطفاً دوباره متصل شوید.",
                    )
                }
                val codeVal = fallbackReason.removePrefix("HTTP ").toIntOrNull() ?: 403
                if (codeVal == 404) {
                    throw InstagramApiException("پست یا منبع مورد نظر یافت نشد یا صفحه خصوصی است.")
                }
                throw InstagramEndpointBlockedException(
                    codeVal,
                    "دسترسی به $shortUrl مسدود شد ($fallbackReason).",
                )
            }

            if (rateLimited) {
                attempt++
                delay(2800L * attempt)
                continue
            }
            if (result != null) return result
        }
    }

    internal suspend fun executeRawPostForm(
        url: String,
        formParams: Map<String, String>,
        cookieHeader: String,
        csrfToken: String,
        referer: String = "https://www.instagram.com/",
        userAgent: String = WEB_DESKTOP_USER_AGENT,
        wwwClaim: String = "0",
        preferWebView: Boolean = false,
    ): Pair<Int, String> {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) {
            throw InstagramApiException("آدرس درخواست نامعتبر است.")
        }
        ensureNetworkTunnelReady()
        val isSubdomainApi = url.startsWith("https://i.instagram.com", ignoreCase = true)
        val effectiveUa = if (isSubdomainApi) {
            MOBILE_APP_USER_AGENT
        } else {
            userAgent.ifBlank { WEB_DESKTOP_USER_AGENT }
        }
        val activeClaim = effectiveClaim(cookieHeader, wwwClaim)
        val shortUrl = shortUrlForLog(url)

        if (preferWebView && !isSubdomainApi && webViewBridge != null) {
            val wvDirect = webViewBridge.fetch(
                url = url,
                method = "POST",
                formParams = formParams,
                cookieHeader = cookieHeader,
                csrfToken = csrfToken,
                wwwClaim = activeClaim,
                referer = referer,
                userAgent = effectiveUa,
            )
            if (wvDirect != null) {
                if (wvDirect.wwwClaim.isNotBlank()) recordClaim(cookieHeader, wvDirect.wwwClaim)
                if (wvDirect.status in 200..299) {
                    AppLogger.success("WebView", "درخواست POST مستقیم WebView موفق بود", shortUrl)
                    return wvDirect.status to wvDirect.body
                }
                AppLogger.warn("WebView", "پاسخ POST مستقیم WebView (${wvDirect.status})", shortUrl)
                if (wvDirect.status > 0) return wvDirect.status to wvDirect.body
            }
        }

        val bodyBuilder = FormBody.Builder()
        formParams.forEach { (k, v) -> bodyBuilder.add(k, v) }
        val request = Request.Builder()
            .url(url)
            .post(bodyBuilder.build())
            .header("User-Agent", effectiveUa)
            .header("Accept", "*/*")
            .header("Accept-Language", "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("X-IG-App-ID", if (isSubdomainApi) ANDROID_IG_APP_ID else IG_APP_ID)
            .header("X-IG-WWW-Claim", activeClaim)
            .apply {
                if (isSubdomainApi) {
                    header("X-IG-Capabilities", "3brTv10=")
                    header("X-IG-Connection-Type", "WIFI")
                } else {
                    header("Referer", referer)
                    header("Origin", "https://www.instagram.com")
                    header("X-ASBD-ID", IG_ASBD_ID)
                    header("X-Requested-With", "XMLHttpRequest")
                    header("Sec-Fetch-Dest", "empty")
                    header("Sec-Fetch-Mode", "cors")
                    header("Sec-Fetch-Site", "same-origin")
                }
                if (csrfToken.isNotBlank()) header("X-CSRFToken", csrfToken)
                if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
            }
            .build()

        val resp = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            AppLogger.warn("HTTP-POST", "خطای اتصال POST", "$shortUrl -> ${e.localizedMessage}")
            throw InstagramApiException("خطا در اتصال به اینترنت: ${e.localizedMessage ?: "بررسی شبکه"}")
        }
        val (code, body) = resp.use { r ->
            recordClaim(cookieHeader, r.header("x-ig-set-www-claim"))
            r.code to (r.body?.string().orEmpty())
        }

        if (code !in 200..299 && !isSubdomainApi && webViewBridge != null) {
            AppLogger.warn("HTTP-POST", "خطای POST ($code)؛ تلاش با WebView", shortUrl)
            val wv = webViewBridge.fetch(
                url = url,
                method = "POST",
                formParams = formParams,
                cookieHeader = cookieHeader,
                csrfToken = csrfToken,
                wwwClaim = activeClaim,
                referer = referer,
                userAgent = effectiveUa,
            )
            if (wv != null) {
                if (wv.wwwClaim.isNotBlank()) recordClaim(cookieHeader, wv.wwwClaim)
                if (wv.status in 200..299) {
                    AppLogger.success("WebView", "درخواست POST از WebView موفق بود", shortUrl)
                    return wv.status to wv.body
                }
                AppLogger.warn("WebView", "پاسخ POST در WebView (${wv.status})", shortUrl)
                if (wv.status > 0) return wv.status to wv.body
            }
        } else if (code !in 200..299) {
            AppLogger.warn("HTTP-POST", "پاسخ ناموفق POST ($code)", "$shortUrl -> ${body.take(140)}")
        }
        return code to body
    }

    private fun extractCookieValue(cookieHeader: String, name: String): String {
        return cookieHeader.split(";")
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=", ignoreCase = true) }
            ?.substringAfter("=")
            ?.trim()
            .orEmpty()
    }

    private fun upsertCookie(cookieHeader: String, name: String, value: String): String {
        if (value.isBlank()) return cookieHeader
        val entries = cookieHeader.split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("$name=", ignoreCase = true) }
            .toMutableList()
        entries.add("$name=$value")
        return entries.joinToString("; ")
    }
}
