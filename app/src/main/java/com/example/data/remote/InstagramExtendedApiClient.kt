package com.example.data.remote

import com.example.domain.model.ActivityGatherItem
import com.example.domain.model.ActivityGatherKind
import com.example.domain.model.ActivityGatherReport
import com.example.domain.model.BioLinkItem
import com.example.domain.model.BulkPostCommentMatch
import com.example.domain.model.BulkPostScanItemResult
import com.example.domain.model.BulkPostScanStatus
import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.HashtagPost
import com.example.domain.model.InstagramAccount
import com.example.domain.model.InstagramProfileInfo
import com.example.domain.model.PairedDmPartner
import com.example.domain.model.ParsedInstagramUrl
import com.example.util.AppLogger
import com.example.util.DmAutomationSync
import com.example.util.DmBaselineTracker
import com.example.util.InstagramProfileTextParser
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter
import com.example.util.ProfileLookupTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID

data class DmSendResult(
    val sent: Boolean,
    val threadId: String,
    val noteFa: String,
)

data class DmSharedPostMessage(
    val dmItemId: String,
    val threadId: String,
    val senderUserId: String,
    val senderUsername: String,
    val parsedUrl: ParsedInstagramUrl,
    val textSnippet: String,
    val timestampMicros: Long,
)

data class DmInboxScanResult(
    val threadMessagesByThreadId: Map<String, List<String>>,
    val threadUsersByThreadId: Map<String, Set<String>>,
    val threadUsernamesByThreadId: Map<String, Set<String>> = emptyMap(),
    val threadLatestMessageByThreadId: Map<String, Pair<String, Long>> = emptyMap(),
    val latestOverallMessage: String = "",
    val sharedPosts: List<DmSharedPostMessage>,
    val inspectedWebThreadIds: Set<String> = emptySet(),
    val approvalAnchorFoundByThreadId: Map<String, Boolean> = emptyMap(),
    val threadApprovalServerTsMillis: Map<String, Long> = emptyMap(),
)

data class HashtagSearchResult(
    val tagName: String,
    val totalMediaCount: Long,
    val posts: List<HashtagPost>,
)

data class ActivityGatherProgress(
    val phaseTitle: String,
    val detailText: String,
    val scannedPosts: Int,
    val totalPosts: Int,
    val foundLikes: Int,
    val foundComments: Int,
)

private data class CandidatePostToScan(
    val mediaId: String,
    val shortcode: String,
    val postType: String,
    val postUrl: String,
    val ownerUsername: String,
    val thumbnailUrl: String,
    val captionSnippet: String,
    val takenAtUtc: Long,
)

class InstagramExtendedApiClient(
    private val coreClient: InstagramApiClient = InstagramApiClient(),
) {

    @Volatile
    private var mobileDmBlockedUntilMs: Long = 0L

    private fun isMobileDmHostBlocked(url: String): Boolean {
        return url.contains("://i.instagram.com/api/v1/direct_v2/") &&
            System.currentTimeMillis() < mobileDmBlockedUntilMs
    }

    private fun noteMobileDmHostFailure(url: String, detail: String) {
        if (url.contains("://i.instagram.com/api/v1/direct_v2/") &&
            (detail.contains("400") || detail.contains("403") || detail.contains("challenge") || detail.contains("login"))
        ) {
            mobileDmBlockedUntilMs = System.currentTimeMillis() + 30 * 60_000L
            AppLogger.warn("DM", "مسیر موبایل i.instagram.com موقتاً مسدود است؛ استفاده مستقیم از وب و WebView به مدت ۳۰ دقیقه")
        }
    }

    private suspend fun tryGetJson(
        url: String,
        account: InstagramAccount,
        tag: String = "API",
        diagnostics: MutableList<String>? = null,
    ): JSONObject? {
        if (isMobileDmHostBlocked(url)) return null
        return try {
            coreClient.executeJsonGet(url, account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val shortUrl = url.removePrefix("https://").take(95)
            val errMsg = e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            diagnostics?.add("$shortUrl -> $errMsg")
            noteMobileDmHostFailure(url, errMsg)
            AppLogger.warn(tag, "عدم موفقیت اندپوینت؛ تلاش با مسیر بعدی", "$shortUrl | $errMsg")
            null
        }
    }

    private fun optCleanString(obj: JSONObject?, key: String): String {
        if (obj == null || obj.isNull(key)) return ""
        val value = obj.optString(key).trim()
        return if (value.equals("null", ignoreCase = true)) "" else value
    }

    private suspend fun tryPostForm(
        url: String,
        formParams: Map<String, String>,
        account: InstagramAccount,
        referer: String = "https://www.instagram.com/",
        tag: String = "API-POST",
        preferWebView: Boolean = false,
        diagnostics: MutableList<String>? = null,
    ): Pair<Int, String>? {
        return try {
            coreClient.executeRawPostForm(
                url = url,
                formParams = formParams,
                cookieHeader = account.sessionCookie,
                csrfToken = account.csrfToken,
                referer = referer,
                userAgent = account.userAgent.ifBlank { InstagramApiClient.WEB_DESKTOP_USER_AGENT },
                wwwClaim = account.wwwClaim.ifBlank { "0" },
                preferWebView = preferWebView,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val shortUrl = url.removePrefix("https://").take(95)
            val errMsg = e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            diagnostics?.add("$shortUrl -> $errMsg")
            AppLogger.warn(tag, "خطای POST در اندپوینت", "$shortUrl | $errMsg")
            null
        }
    }

    suspend fun fetchUserProfile(
        rawInput: String,
        account: InstagramAccount,
        knownUsernameHint: String = "",
    ): InstagramProfileInfo = withContext(Dispatchers.IO) {
        coreClient.ensureNetworkTunnelReady()
        val target = InstagramUrlParser.parseProfileInput(rawInput)
            ?: throw InstagramApiException("فرمت نام کاربری، لینک پروفایل یا آیدی عددی معتبر نیست.")

        AppLogger.info("Profile", "شروع استعلام اطلاعات کاربر", rawInput.trim())
        val attemptErrors = mutableListOf<String>()

        var userId = ""
        var username = ""
        var fullName = ""
        var biography = ""
        var externalUrl = ""
        val bioLinks = mutableListOf<BioLinkItem>()
        var publicPhone = ""
        var publicEmail = ""
        var categoryName = ""
        var followers = 0
        var following = 0
        var posts = 0
        var isPrivate = false
        var isVerified = false
        var isBusiness = false
        var picHd = ""
        val capturedProfilePayloads = mutableListOf<String>()

        fun absorbWebUser(u: JSONObject) {
            if (userId.isBlank()) userId = optCleanString(u, "id").ifBlank { optCleanString(u, "pk") }
            if (username.isBlank()) username = optCleanString(u, "username")
            if (fullName.isBlank()) fullName = optCleanString(u, "full_name")
            if (biography.isBlank()) biography = optCleanString(u, "biography")
            if (externalUrl.isBlank()) {
                externalUrl = optCleanString(u, "external_url").ifBlank { optCleanString(u, "external_lynx_url") }
            }
            if (categoryName.isBlank()) {
                categoryName = optCleanString(u, "category_name").ifBlank { optCleanString(u, "category") }
            }
            if (publicEmail.isBlank()) {
                publicEmail = optCleanString(u, "business_email").ifBlank { optCleanString(u, "public_email") }
            }
            if (publicPhone.isBlank()) {
                publicPhone = optCleanString(u, "business_phone_number")
                    .ifBlank { optCleanString(u, "public_phone_number") }
                    .ifBlank { optCleanString(u, "contact_phone_number") }
            }
            if (followers == 0) {
                followers = u.optJSONObject("edge_followed_by")?.optInt("count", 0)
                    ?: u.optInt("follower_count", 0)
            }
            if (following == 0) {
                following = u.optJSONObject("edge_follow")?.optInt("count", 0)
                    ?: u.optInt("following_count", 0)
            }
            if (posts == 0) {
                posts = u.optJSONObject("edge_owner_to_timeline_media")?.optInt("count", 0)
                    ?: u.optInt("media_count", 0)
            }
            isPrivate = isPrivate || u.optBoolean("is_private", false)
            isVerified = isVerified || u.optBoolean("is_verified", false)
            isBusiness = isBusiness || u.optBoolean("is_business_account", false) ||
                u.optBoolean("is_professional_account", false) || u.optBoolean("is_business", false)

            val hdObjUrl = optCleanString(u.optJSONObject("hd_profile_pic_url_info"), "url")
            val bestPic = optCleanString(u, "profile_pic_url_hd")
                .ifBlank { hdObjUrl }
                .ifBlank { optCleanString(u, "profile_pic_url") }
            if (picHd.isBlank() && bestPic.isNotBlank()) picHd = bestPic

            val linksArr = u.optJSONArray("bio_links")
            if (linksArr != null && bioLinks.isEmpty()) {
                for (i in 0 until linksArr.length()) {
                    val linkObj = linksArr.optJSONObject(i) ?: continue
                    val url = optCleanString(linkObj, "url")
                    if (url.isNotBlank()) {
                        bioLinks.add(
                            BioLinkItem(
                                title = optCleanString(linkObj, "title").ifBlank { url },
                                url = url,
                            ),
                        )
                    }
                }
            }
        }

        fun hasRichStats(): Boolean {
            return (followers > 0 || following > 0 || posts > 0 || biography.isNotBlank()) && picHd.isNotBlank()
        }

        suspend fun enrichFromUserId(uid: String): Boolean {
            if (uid.isBlank()) return false
            var gotAny = false
            val infoUrls = listOf(
                "https://www.instagram.com/api/v1/users/$uid/info/",
                "https://www.instagram.com/api/v1/users/$uid/usernameinfo/",
                "https://i.instagram.com/api/v1/users/$uid/info/",
                "https://i.instagram.com/api/v1/users/$uid/usernameinfo/",
                "https://www.instagram.com/api/v1/users/$uid/full_detail_info/",
                "https://i.instagram.com/api/v1/users/$uid/full_detail_info/",
            )
            for (url in infoUrls) {
                val resp = tryGetJson(url, account, "Profile", attemptErrors) ?: continue
                val u = resp.optJSONObject("user")
                    ?: resp.optJSONObject("user_detail")?.optJSONObject("user")
                if (u != null) {
                    absorbWebUser(u)
                    AppLogger.success("Profile", "اطلاعات پایه از users/$uid دریافت شد")
                    gotAny = true
                    if (username.isNotBlank() && hasRichStats()) return true
                }
            }

            // Fallback 0: Direct WebView fetch for /users/{uid}/info/ and /feed/reels_media/
            if (username.isBlank() && coreClient.webViewBridge != null) {
                val bridge = coreClient.webViewBridge
                val wvPaths = listOf(
                    "https://www.instagram.com/api/v1/users/$uid/info/",
                    "https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$uid",
                )
                for (wUrl in wvPaths) {
                    val wRes = runCatching {
                        bridge.fetch(
                            url = wUrl,
                            method = "GET",
                            cookieHeader = account.sessionCookie,
                            csrfToken = account.csrfToken,
                            wwwClaim = coreClient.effectiveClaim(account.sessionCookie, account.wwwClaim),
                            userAgent = account.userAgent.ifBlank { InstagramApiClient.WEB_DESKTOP_USER_AGENT },
                        )
                    }.getOrNull()
                    if (wRes != null && wRes.status in 200..299 && wRes.body.startsWith("{")) {
                        val j = runCatching { JSONObject(wRes.body) }.getOrNull()
                        val uObj = j?.optJSONObject("user")
                            ?: j?.optJSONObject("reels")?.optJSONObject(uid)?.optJSONObject("user")
                            ?: j?.optJSONArray("reels_media")?.optJSONObject(0)?.optJSONObject("user")
                        if (uObj != null) {
                            absorbWebUser(uObj)
                            if (username.isNotBlank()) gotAny = true
                        }
                    }
                    if (username.isNotBlank()) break
                }
            }

            // Fallback 1: Reels media user info (reliably exposes username + avatar from numeric user ID)
            if (username.isBlank()) {
                val reelsMediaUrls = listOf(
                    "https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$uid",
                    "https://i.instagram.com/api/v1/feed/reels_media/?reel_ids=$uid",
                )
                for (rUrl in reelsMediaUrls) {
                    val rResp = tryGetJson(rUrl, account, "Profile", attemptErrors) ?: continue
                    val uObj = rResp.optJSONObject("reels")?.optJSONObject(uid)?.optJSONObject("user")
                        ?: rResp.optJSONArray("reels_media")?.optJSONObject(0)?.optJSONObject("user")
                    if (uObj != null) {
                        absorbWebUser(uObj)
                        if (username.isNotBlank()) {
                            gotAny = true
                            break
                        }
                    }
                }
            }

            // Fallback 2: GraphQL user reel query (works reliably on web cookies to resolve username + avatar from numeric ID)
            if (username.isBlank() || !hasRichStats()) {
                val reelVars = URLEncoder.encode(
                    JSONObject().apply {
                        put("user_id", uid)
                        put("include_chaining", false)
                        put("include_reel", true)
                        put("include_suggested_users", false)
                        put("include_logged_out_extras", false)
                        put("include_highlight_reels", false)
                        put("include_live_status", false)
                    }.toString(),
                    "UTF-8",
                )
                val gqlReelUrl = "https://www.instagram.com/graphql/query/?query_hash=c9100bf9110dd6361671f113dd02e7d6&variables=$reelVars"
                val gqlResp = tryGetJson(gqlReelUrl, account, "Profile", attemptErrors)
                val reelUser = gqlResp?.optJSONObject("data")?.optJSONObject("user")?.optJSONObject("reel")?.optJSONObject("user")
                    ?: gqlResp?.optJSONObject("data")?.optJSONObject("user")?.optJSONObject("reel")?.optJSONObject("owner")
                    ?: gqlResp?.optJSONObject("data")?.optJSONObject("user")
                if (reelUser != null) {
                    absorbWebUser(reelUser)
                    if (username.isNotBlank()) gotAny = true
                }
            }

            // Fallback 3: User feed by numeric ID (/api/v1/feed/user/{uid}/)
            if (username.isBlank() || !hasRichStats()) {
                val feedUrls = listOf(
                    "https://www.instagram.com/api/v1/feed/user/$uid/?count=12",
                    "https://i.instagram.com/api/v1/feed/user/$uid/?count=12",
                )
                for (fUrl in feedUrls) {
                    val fResp = tryGetJson(fUrl, account, "Profile", attemptErrors) ?: continue
                    fResp.optJSONObject("user")?.let {
                        absorbWebUser(it)
                        gotAny = true
                    }
                    val firstItem = fResp.optJSONArray("items")?.optJSONObject(0)
                    firstItem?.optJSONObject("user")?.let {
                        absorbWebUser(it)
                        gotAny = true
                    }
                    if (username.isNotBlank()) break
                }
            }

            // Fallback 4: Direct participants lookup (exposes username + avatar for numeric ID even on private accounts!)
            if (username.isBlank()) {
                val directLookupUrls = listOf(
                    "https://www.instagram.com/api/v1/direct_v2/threads/get_by_participants/?recipient_users=" + URLEncoder.encode("[$uid]", "UTF-8"),
                    "https://i.instagram.com/api/v1/direct_v2/threads/get_by_participants/?recipient_users=" + URLEncoder.encode("[$uid]", "UTF-8"),
                )
                for (dUrl in directLookupUrls) {
                    val dResp = tryGetJson(dUrl, account, "Profile", attemptErrors) ?: continue
                    val uArr = dResp.optJSONObject("thread")?.optJSONArray("users") ?: JSONArray()
                    for (i in 0 until uArr.length()) {
                        val candidate = uArr.optJSONObject(i) ?: continue
                        val cPk = optCleanString(candidate, "pk").ifBlank { optCleanString(candidate, "id") }
                        if (cPk == uid) {
                            absorbWebUser(candidate)
                            gotAny = true
                            break
                        }
                    }
                    if (username.isNotBlank()) break
                }
            }

            // Fallback 5: Legacy GraphQL user timeline query (resolves owner username from numeric ID)
            if (username.isBlank()) {
                val tlVars = URLEncoder.encode(
                    JSONObject().apply {
                        put("id", uid)
                        put("first", 12)
                    }.toString(),
                    "UTF-8",
                )
                val tlUrl = "https://www.instagram.com/graphql/query/?query_hash=69cba40317214236af40e7efa697781d&variables=$tlVars"
                val tlResp = tryGetJson(tlUrl, account, "Profile", attemptErrors)
                val edges = tlResp?.optJSONObject("data")?.optJSONObject("user")
                    ?.optJSONObject("edge_owner_to_timeline_media")?.optJSONArray("edges")
                val ownerObj = edges?.optJSONObject(0)?.optJSONObject("node")?.optJSONObject("owner")
                if (ownerObj != null) {
                    absorbWebUser(ownerObj)
                    if (username.isNotBlank()) gotAny = true
                }
            }

            // Fallback 6: Ranked recipients / Friendships show / users/search
            if (username.isBlank()) {
                val relUrls = listOf(
                    "https://www.instagram.com/api/v1/friendships/show/$uid/",
                    "https://www.instagram.com/api/v1/direct_v2/ranked_recipients/?mode=raven&query=$uid",
                    "https://www.instagram.com/api/v1/users/search/?q=$uid",
                )
                for (relUrl in relUrls) {
                    val relResp = tryGetJson(relUrl, account, "Profile", attemptErrors) ?: continue
                    relResp.optJSONObject("user")?.let {
                        absorbWebUser(it)
                        if (username.isNotBlank()) gotAny = true
                    }
                    val rankedArr = relResp.optJSONArray("ranked_recipients") ?: relResp.optJSONArray("users") ?: JSONArray()
                    for (i in 0 until rankedArr.length()) {
                        val item = rankedArr.optJSONObject(i) ?: continue
                        val candidate = item.optJSONObject("user") ?: item
                        val cPk = optCleanString(candidate, "pk").ifBlank { optCleanString(candidate, "id") }
                        if (cPk == uid) {
                            absorbWebUser(candidate)
                            gotAny = true
                            break
                        }
                    }
                    if (username.isNotBlank()) break
                }
            }

            return gotAny
        }

        suspend fun enrichFromWebProfile(uname: String): Boolean {
            if (uname.isBlank()) return false
            val enc = URLEncoder.encode(uname, "UTF-8")
            val candidates = listOf(
                "https://www.instagram.com/api/v1/users/web_profile_info/?username=$enc",
                "https://i.instagram.com/api/v1/users/web_profile_info/?username=$enc",
                "https://www.instagram.com/$enc/?__a=1&__d=dis",
            )
            for (url in candidates) {
                val resp = tryGetJson(url, account, "Profile", attemptErrors) ?: continue
                val u = resp.optJSONObject("data")?.optJSONObject("user")
                    ?: resp.optJSONObject("graphql")?.optJSONObject("user")
                    ?: resp.optJSONObject("user")
                if (u != null) {
                    absorbWebUser(u)
                    AppLogger.success("Profile", "اطلاعات پروفایل از web_profile_info دریافت شد", "@$uname")
                    return true
                }
            }
            return false
        }

        fun walkJsonForMatchingUser(node: Any?, targetLower: String, depth: Int = 0) {
            if (node == null || depth > 28) return
            when (node) {
                is JSONObject -> {
                    val u = optCleanString(node, "username")
                    if (u.equals(targetLower, ignoreCase = true) &&
                        (
                            node.has("pk") ||
                                node.has("id") ||
                                node.has("full_name") ||
                                node.has("follower_count") ||
                                node.has("edge_followed_by")
                            )
                    ) {
                        absorbWebUser(node)
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        walkJsonForMatchingUser(node.opt(keys.next()), targetLower, depth + 1)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walkJsonForMatchingUser(node.opt(i), targetLower, depth + 1)
                    }
                }
            }
        }

        var capturedAboutDialogText = ""

        suspend fun enrichFromWebViewProfilePage(uname: String, withAboutClick: Boolean = true) {
            if (uname.isBlank()) return
            val enc = URLEncoder.encode(uname, "UTF-8")
            val ua = account.userAgent.ifBlank { InstagramApiClient.WEB_DESKTOP_USER_AGENT }
            val snap = runCatching {
                val bridge = coreClient.webViewBridge
                if (bridge != null) {
                    bridge.loadHtmlPage(
                        url = "https://www.instagram.com/$enc/",
                        cookieHeader = account.sessionCookie,
                        userAgent = ua,
                        clickAboutDialog = withAboutClick,
                    )
                } else {
                    coreClient.fetchHtmlSnapshotWithFallback(
                        url = "https://www.instagram.com/$enc/",
                        account = account,
                        preferWebView = true,
                    )
                }
            }.getOrNull() ?: return

            if (snap.aboutDialogText.isNotBlank()) {
                capturedAboutDialogText = snap.aboutDialogText
            }
            capturedProfilePayloads.addAll(snap.capturedApiPayloads)
            (snap.jsonScripts + snap.capturedApiPayloads).forEach { rawJson ->
                if (rawJson.contains(uname, ignoreCase = true) ||
                    rawJson.contains("edge_followed_by", ignoreCase = true) ||
                    rawJson.contains("follower_count", ignoreCase = true) ||
                    rawJson.contains("profile_pic_url", ignoreCase = true)
                ) {
                    val parsed = runCatching { JSONTokener(rawJson).nextValue() }.getOrNull()
                    walkJsonForMatchingUser(parsed, uname)
                }
            }

            val joinedScripts = (snap.jsonScripts + snap.capturedApiPayloads).joinToString("\n")
            if (userId.isBlank() && joinedScripts.isNotBlank()) {
                val escapedName = Regex.escape(uname)
                val uidMatch = Regex("profilePage_(\\d+)").find(joinedScripts)?.groupValues?.getOrNull(1)
                    ?: Regex("\"profile_id\"\\s*:\\s*\"(\\d+)\"").find(joinedScripts)?.groupValues?.getOrNull(1)
                    ?: Regex("\"target_id\"\\s*:\\s*\"(\\d+)\"").find(joinedScripts)?.groupValues?.getOrNull(1)
                    ?: Regex("\"user_id\"\\s*:\\s*\"(\\d+)\"").find(joinedScripts)?.groupValues?.getOrNull(1)
                    ?: Regex("\"(?:pk|id)\"\\s*:\\s*\"(\\d{4,20})\"\\s*,\\s*\"username\"\\s*:\\s*\"$escapedName\"", RegexOption.IGNORE_CASE)
                        .find(joinedScripts)?.groupValues?.getOrNull(1)
                    ?: Regex("\"username\"\\s*:\\s*\"$escapedName\"[^}]{0,320}\"(?:pk|id)\"\\s*:\\s*\"(\\d{4,20})\"", RegexOption.IGNORE_CASE)
                        .find(joinedScripts)?.groupValues?.getOrNull(1)
                    ?: Regex("\"id\"\\s*:\\s*\"(\\d{4,20})\"\\s*,\\s*\"is_business").find(joinedScripts)?.groupValues?.getOrNull(1)
                if (!uidMatch.isNullOrBlank()) {
                    userId = uidMatch
                }
            }

            if (picHd.isBlank() && snap.ogImage.isNotBlank()) {
                picHd = snap.ogImage
            }

            val domParsed = InstagramProfileTextParser.extractFromProfileSnapshot(
                username = uname,
                title = snap.title,
                ogTitle = snap.ogTitle,
                ogDescription = snap.ogDescription,
                description = snap.description,
                renderedBodyText = snap.renderedBodyText,
            )
            if (fullName.isBlank() && domParsed.fullName.isNotBlank()) fullName = domParsed.fullName
            if (biography.isBlank() && domParsed.biography.isNotBlank()) biography = domParsed.biography
            if (followers == 0 && domParsed.followerCount > 0) followers = domParsed.followerCount
            if (following == 0 && domParsed.followingCount > 0) following = domParsed.followingCount
            if (posts == 0 && domParsed.postCount > 0) posts = domParsed.postCount
            if (!isPrivate && domParsed.isPrivate) isPrivate = true
        }

        when (target) {
            is ProfileLookupTarget.ByUserId -> {
                userId = target.userId
                var fetchedFromId = enrichFromUserId(userId)
                if (username.isBlank() && knownUsernameHint.isNotBlank()) {
                    username = knownUsernameHint.removePrefix("@").trim()
                    fetchedFromId = true
                }
                if (username.isNotBlank() && !hasRichStats()) {
                    enrichFromWebProfile(username)
                }
                if (username.isNotBlank() && !hasRichStats()) {
                    enrichFromWebViewProfilePage(username)
                }
                if (!fetchedFromId && username.isBlank() && fullName.isBlank()) {
                    if (!coreClient.isSessionActuallyValid(account)) {
                        throw InstagramSessionExpiredException(
                            "نشست حساب اینستاگرام منقضی شده یا نیاز به ورود مجدد دارد. لطفاً دوباره متصل شوید.",
                        )
                    }
                    AppLogger.error(
                        "Profile",
                        "آیدی عددی $userId یافت نشد",
                        attemptErrors.joinToString(" || "),
                    )
                    throw InstagramApiException("کاربری با آیدی عددی $userId یافت نشد یا دسترسی مسدود شد.")
                }
            }

            is ProfileLookupTarget.ByUsername -> {
                username = target.username
                val enc = URLEncoder.encode(username, "UTF-8")

                // 1. web_profile_info (www + i + __a=1; www now also falls back to WebView on 400/403/404)
                enrichFromWebProfile(username)

                // 2. usernameinfo (www + i)
                if (userId.isBlank() || !hasRichStats()) {
                    val unameInfoUrls = listOf(
                        "https://www.instagram.com/api/v1/users/$enc/usernameinfo/",
                        "https://i.instagram.com/api/v1/users/$enc/usernameinfo/",
                    )
                    for (url in unameInfoUrls) {
                        val u = tryGetJson(url, account, "Profile", attemptErrors)?.optJSONObject("user")
                        if (u != null) {
                            absorbWebUser(u)
                            break
                        }
                    }
                }

                // 3. topsearch & users/search exact username match -> resolves numeric userId + partial flags
                if (userId.isBlank()) {
                    val searchUrls = listOf(
                        "https://www.instagram.com/api/v1/web/search/topsearch/?context=blended&query=$enc",
                        "https://www.instagram.com/api/v1/users/search/?q=$enc",
                        "https://i.instagram.com/api/v1/users/search/?q=$enc",
                    )
                    for (sUrl in searchUrls) {
                        val searchResp = tryGetJson(sUrl, account, "Profile", attemptErrors) ?: continue
                        val usersArr = searchResp.optJSONArray("users") ?: JSONArray()
                        for (i in 0 until usersArr.length()) {
                            val item = usersArr.optJSONObject(i) ?: continue
                            val candidate = item.optJSONObject("user") ?: item
                            if (optCleanString(candidate, "username").equals(username, ignoreCase = true)) {
                                absorbWebUser(candidate)
                                break
                            }
                        }
                        if (userId.isNotBlank()) break
                    }
                }

                // 4. Enrich full details by numeric userId once resolved
                if (userId.isNotBlank() && !hasRichStats()) {
                    enrichFromUserId(userId)
                }

                // 5. Full Chromium WebView load + live GraphQL/XHR capture + rendered DOM stats/bio fallback
                if (userId.isBlank() || !hasRichStats()) {
                    enrichFromWebViewProfilePage(username)
                    if (userId.isNotBlank() && !hasRichStats()) {
                        enrichFromUserId(userId)
                    }
                }

                if (userId.isBlank() && fullName.isBlank() && picHd.isBlank() && followers == 0 && posts == 0 && !isPrivate) {
                    val sessionValid = coreClient.isSessionActuallyValid(account)
                    if (!sessionValid) {
                        throw InstagramSessionExpiredException(
                            "نشست حساب اینستاگرام منقضی شده یا دسترسی محدود شده است. لطفاً دوباره متصل شوید.",
                        )
                    }
                    AppLogger.error(
                        "Profile",
                        "دریافت مشخصات @$username از همه مسیرها ناموفق بود",
                        attemptErrors.joinToString(" || "),
                    )
                    throw InstagramApiException(
                        "صفحه @$username یافت نشد یا اینستاگرام دسترسی به آن را محدود کرد (برای جزئیات، بخش لاگر را بررسی کنید).",
                    )
                }
            }
        }

        if (externalUrl.isNotBlank() && bioLinks.none { it.url == externalUrl }) {
            bioLinks.add(0, BioLinkItem(title = "لینک اصلی بیو", url = externalUrl))
        }

        var aboutInfo = if (userId.isNotBlank() || username.isNotBlank()) {
            fetchAboutAccountDetails(
                userId = userId,
                username = username,
                account = account,
                extraPayloads = capturedProfilePayloads,
                aboutDialogText = capturedAboutDialogText,
            )
        } else {
            AboutAccountDetails()
        }

        // If Date Joined, Former Usernames, or Account Based In are still unavailable and we haven't clicked the profile username/about modal yet, do it now!
        if (username.isNotBlank() &&
            capturedAboutDialogText.isBlank() &&
            (
                aboutInfo.dateJoinedLabel == "توسط اینستاگرام منتشر نشده" ||
                    aboutInfo.formerUsernamesCountLabel == "توسط اینستاگرام منتشر نشده" ||
                    aboutInfo.accountCountryLabel == "توسط اینستاگرام منتشر نشده"
                ) &&
            coreClient.webViewBridge != null
        ) {
            enrichFromWebViewProfilePage(username, withAboutClick = true)
            aboutInfo = fetchAboutAccountDetails(
                userId = userId,
                username = username,
                account = account,
                extraPayloads = capturedProfilePayloads,
                aboutDialogText = capturedAboutDialogText,
            )
        }

        AppLogger.success(
            "Profile",
            "اطلاعات @$username استخراج شد",
            "id=$userId | followers=$followers | following=$following | posts=$posts | private=$isPrivate | joined=${aboutInfo.dateJoinedLabel} | changes=${aboutInfo.formerUsernamesCountLabel} | country=${aboutInfo.accountCountryLabel}",
        )

        InstagramProfileInfo(
            userId = userId,
            username = username,
            fullName = fullName,
            biography = biography,
            externalUrl = externalUrl,
            bioLinks = bioLinks,
            publicPhone = publicPhone,
            publicEmail = publicEmail,
            categoryName = categoryName,
            followerCount = followers,
            followingCount = following,
            postCount = posts,
            isPrivate = isPrivate,
            isVerified = isVerified,
            isBusiness = isBusiness,
            profilePicUrlHd = picHd,
            dateJoinedLabel = aboutInfo.dateJoinedLabel,
            formerUsernamesCountLabel = aboutInfo.formerUsernamesCountLabel,
            accountCountryLabel = aboutInfo.accountCountryLabel,
        )
    }

    private data class AboutAccountDetails(
        val dateJoinedLabel: String = "توسط اینستاگرام منتشر نشده",
        val formerUsernamesCountLabel: String = "توسط اینستاگرام منتشر نشده",
        val accountCountryLabel: String = "توسط اینستاگرام منتشر نشده",
    )

    private suspend fun fetchAboutAccountDetails(
        userId: String,
        username: String,
        account: InstagramAccount,
        extraPayloads: List<String> = emptyList(),
        aboutDialogText: String = "",
    ): AboutAccountDetails {
        val rawPayloads = mutableListOf<String>()
        rawPayloads.addAll(extraPayloads)

        var dateJoined = "توسط اینستاگرام منتشر نشده"
        var formerCount = "توسط اینستاگرام منتشر نشده"
        var country = ""

        if (aboutDialogText.isNotBlank()) {
            val domAbout = InstagramProfileTextParser.extractAboutAccountFromDialogText(aboutDialogText)
            if (domAbout.dateJoinedLabel.isNotBlank()) dateJoined = domAbout.dateJoinedLabel
            if (domAbout.formerUsernamesCountLabel.isNotBlank()) formerCount = domAbout.formerUsernamesCountLabel
            if (domAbout.accountCountryLabel.isNotBlank()) country = domAbout.accountCountryLabel
        }

        if (userId.isNotBlank() &&
            (
                dateJoined == "توسط اینستاگرام منتشر نشده" ||
                    formerCount == "توسط اینستاگرام منتشر نشده" ||
                    country.isBlank()
                )
        ) {
            val jsonUrls = listOf(
                "https://www.instagram.com/api/v1/users/$userId/about_this_account/",
                "https://i.instagram.com/api/v1/users/$userId/about_this_account/",
            )
            for (url in jsonUrls) {
                val json = tryGetJson(url, account, "ProfileAbout")
                if (json != null) {
                    rawPayloads.add(json.toString())
                    break
                }
            }

            val bloksUrls = listOf(
                "https://www.instagram.com/api/v1/bloks/apps/com.bloks.www.ig.about_this_account/" to true,
                "https://i.instagram.com/api/v1/bloks/apps/com.bloks.www.ig.about_this_account/" to false,
            )
            val profileReferer = if (username.isNotBlank()) "https://www.instagram.com/$username/" else "https://www.instagram.com/"
            for ((bloksUrl, useWebView) in bloksUrls) {
                val bloksResult = tryPostForm(
                    url = bloksUrl,
                    formParams = mapOf(
                        "referer_type" to "ProfileMore",
                        "target_user_id" to userId,
                        "params" to """{"target_user_id":"$userId","referer_type":"ProfileMore"}""",
                    ),
                    account = account,
                    referer = profileReferer,
                    tag = "ProfileAbout",
                    preferWebView = useWebView,
                )
                if (bloksResult != null && bloksResult.first in 200..299 && bloksResult.second.isNotBlank()) {
                    rawPayloads.add(bloksResult.second)
                    break
                }
            }
        }

        val monthYearRegex = Regex(
            "(?:January|February|March|April|May|June|July|August|September|October|November|December)\\s+20\\d{2}",
            RegexOption.IGNORE_CASE,
        )
        val persianMonthYearRegex = Regex(
            "(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند)\\s+[۰-۹0-9]{4}",
        )

        for (raw in rawPayloads) {
            val normalized = raw
                .replace("\\\"", "\"")
                .replace("\\\\/", "/")
                .replace("\\/", "/")

            if (dateJoined == "توسط اینستاگرام منتشر نشده") {
                val directDate = Regex("\"(?:date_joined|joined_date|created_at_str|date_joined_str)\"\\s*:\\s*\"([^\"]+)\"")
                    .find(normalized)?.groupValues?.getOrNull(1)
                val tsMatch = Regex("\"(?:date_joined_timestamp|joined_timestamp|created_at_timestamp)\"\\s*:\\s*(\\d{9,11})")
                    .find(normalized)?.groupValues?.getOrNull(1)?.toLongOrNull()

                if (!directDate.isNullOrBlank() && !directDate.equals("null", true)) {
                    dateJoined = directDate
                } else if (tsMatch != null && tsMatch > 1_200_000_000L) {
                    dateJoined = PersianDateFormatter.formatCompactJalali(tsMatch)
                } else {
                    val anchor = normalized.indexOf("Date joined", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("date_joined", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("تاریخ پیوستن").takeIf { it >= 0 }
                        ?: normalized.indexOf("Joined", ignoreCase = true)
                    if (anchor >= 0) {
                        val window = normalized.substring(anchor, minOf(normalized.length, anchor + 550))
                        monthYearRegex.find(window)?.value?.let { dateJoined = it }
                            ?: persianMonthYearRegex.find(window)?.value?.let { dateJoined = it }
                            ?: Regex("\\b20\\d{2}\\b").find(window)?.value?.let { dateJoined = it }
                    } else {
                        monthYearRegex.find(normalized)?.value?.let { dateJoined = it }
                            ?: persianMonthYearRegex.find(normalized)?.value?.let { dateJoined = it }
                    }
                }
            }

            if (formerCount == "توسط اینستاگرام منتشر نشده") {
                val directNum = Regex("\"(?:former_usernames_count|number_of_previous_usernames|previous_usernames_count|num_former_usernames)\"\\s*:\\s*\"?(\\d+)\"?")
                    .find(normalized)?.groupValues?.getOrNull(1)
                if (!directNum.isNullOrBlank()) {
                    formerCount = "$directNum بار"
                } else {
                    val anchor = normalized.indexOf("Former usernames", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("former_usernames", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("نام‌های کاربری قبلی")
                    if (anchor >= 0) {
                        val window = InstagramProfileTextParser.normalizeDigits(
                            normalized.substring(anchor, minOf(normalized.length, anchor + 450)),
                        )
                        val countMatch = Regex("(?:\\\"text\\\"\\s*:\\s*\\\"|>)(\\d{1,3})(?:\\\"|<|\\s|$)")
                            .find(window)?.groupValues?.getOrNull(1)
                            ?: Regex("\\b(\\d{1,2})\\b").find(window)?.groupValues?.getOrNull(1)
                        if (!countMatch.isNullOrBlank()) {
                            formerCount = "$countMatch بار"
                        }
                    }
                }
            }

            if (country.isBlank()) {
                val directCountry = Regex("\"(?:account_based_in|country|about_this_account_country|country_name|primary_country)\"\\s*:\\s*\"([^\"]{2,60})\"")
                    .find(normalized)?.groupValues?.getOrNull(1)
                if (!directCountry.isNullOrBlank() && !directCountry.equals("null", true)) {
                    country = if (directCountry.equals("Not shared", true)) {
                        "توسط اینستاگرام منتشر نشده"
                    } else {
                        directCountry
                    }
                } else {
                    val anchor = normalized.indexOf("Account based in", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("حساب مستقر در").takeIf { it >= 0 }
                        ?: normalized.indexOf("کشور").takeIf { it >= 0 }
                        ?: normalized.indexOf("موقعیت مکانی حساب")
                    if (anchor >= 0) {
                        val window = normalized.substring(anchor, minOf(normalized.length, anchor + 400))
                        val parsedAbout = InstagramProfileTextParser.extractAboutAccountFromDialogText(window)
                        if (parsedAbout.accountCountryLabel.isNotBlank()) {
                            country = parsedAbout.accountCountryLabel
                        }
                    }
                }
            }
        }

        return AboutAccountDetails(
            dateJoinedLabel = dateJoined,
            formerUsernamesCountLabel = formerCount,
            accountCountryLabel = country.ifBlank { "توسط اینستاگرام منتشر نشده" },
        )
    }

    suspend fun sendDirectMessageToUser(
        targetUserId: String,
        messageText: String,
        account: InstagramAccount,
        targetUsername: String = "",
        existingThreadHint: String = "",
        repliedToItemId: String = "",
        maxAttempts: Int = 3,
    ): DmSendResult = DmAutomationSync.sendDmMutex.withLock {
        withContext(Dispatchers.IO) {
            coreClient.ensureNetworkTunnelReady()
            AppLogger.info("DM", "تلاش برای ارسال پیام به دایرکت کاربر", "targetUserId=$targetUserId | @$targetUsername | replyTo=${repliedToItemId.take(20)}")

        var existingThreadId = existingThreadHint.trim().takeUnless { it.startsWith("web_") }.orEmpty()
        if (existingThreadId.isBlank() && targetUserId.isNotBlank() && !isMobileDmHostBlocked("https://i.instagram.com/api/v1/direct_v2/")) {
            val lookupUrl = "https://i.instagram.com/api/v1/direct_v2/threads/get_by_participants/?recipient_users=" +
                URLEncoder.encode("[$targetUserId]", "UTF-8")
            val existingResp = tryGetJson(lookupUrl, account, "DM")
            existingThreadId = optCleanString(existingResp?.optJSONObject("thread"), "thread_id")
        }

        var lastCode = 0
        var lastErrMsg = ""
        val validReplyItemId = repliedToItemId.trim().takeIf {
            it.isNotBlank() &&
                !it.startsWith("web") &&
                !it.startsWith("manual_") &&
                it.all { ch -> ch.isDigit() }
        }.orEmpty()
        var allowReplyParam = validReplyItemId.isNotBlank()

        for (attempt in 1..maxAttempts.coerceIn(1, 4)) {
            currentCoroutineContext().ensureActive()

            if ((targetUserId.isNotBlank() || existingThreadId.isNotBlank()) &&
                !isMobileDmHostBlocked("https://i.instagram.com/api/v1/direct_v2/")
            ) {
                val mutationToken = UUID.randomUUID().toString()
                val offlineThreadingId = (System.currentTimeMillis() shl 22).toString()
                val deviceUuid = UUID.randomUUID().toString()
                val cleanUid = account.userId.trim()
                val params = linkedMapOf(
                    "action" to "send_item",
                    "client_context" to mutationToken,
                    "mutation_token" to mutationToken,
                    "offline_threading_id" to offlineThreadingId,
                    "is_shh_mode" to "0",
                    "send_attribution" to "direct_thread",
                    "_uuid" to deviceUuid,
                    "device_id" to "android-${cleanUid.ifBlank { "1234567890abcdef" }.take(16)}",
                    "text" to messageText,
                )
                if (cleanUid.isNotBlank()) {
                    params["_uid"] = cleanUid
                }
                if (existingThreadId.isNotBlank()) {
                    params["thread_ids"] = "[\"$existingThreadId\"]"
                } else {
                    params["recipient_users"] = "[[$targetUserId]]"
                }
                if (allowReplyParam && validReplyItemId.isNotBlank()) {
                    params["replied_to_item_id"] = validReplyItemId
                    params["replied_to_client_context"] = validReplyItemId
                }

                val endpointUrl = "https://i.instagram.com/api/v1/direct_v2/threads/broadcast/text/"
                val res = tryPostForm(
                    url = endpointUrl,
                    formParams = params,
                    account = account,
                    referer = "https://www.instagram.com/direct/inbox/",
                    tag = "DM",
                    preferWebView = false,
                )
                if (res != null) {
                    val (code, body) = res
                    lastCode = code
                    if (code in 200..299) {
                        val json = runCatching { JSONObject(body) }.getOrNull()
                        val status = json?.optString("status").orEmpty()
                        val threadId = optCleanString(json?.optJSONObject("payload"), "thread_id")
                            .ifBlank { optCleanString(json, "thread_id") }
                            .ifBlank { existingThreadId }
                        if (status == "ok" || threadId.isNotBlank()) {
                            AppLogger.success(
                                "DM",
                                "پیام در دایرکت ارسال شد (تلاش $attempt)",
                                "targetUserId=$targetUserId | thread=$threadId | replied=${allowReplyParam && validReplyItemId.isNotBlank()}",
                            )
                            return@withContext DmSendResult(
                                sent = true,
                                threadId = threadId,
                                noteFa = "پیام با موفقیت به دایرکت ارسال شد.",
                            )
                        }
                    } else {
                        noteMobileDmHostFailure(endpointUrl, "HTTP $code $body")
                    }
                    lastErrMsg = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                    // If reply parameter was rejected with 400, disable reply metadata and send plain message in next step/attempt
                    if (code == 400 && allowReplyParam) {
                        allowReplyParam = false
                    }
                }
            }

            // WebView Direct UI send (runs both when REST fails OR when i.instagram.com direct_v2 is blocked)
            val bridge = coreClient.webViewBridge
            if (bridge != null && (targetUsername.isNotBlank() || existingThreadId.isNotBlank())) {
                val webUiRes = bridge.sendDmViaWebUi(
                    targetUsername = targetUsername,
                    existingThreadId = existingThreadId,
                    messageText = messageText,
                    cookieHeader = account.sessionCookie,
                    userAgent = account.userAgent.ifBlank { InstagramApiClient.WEB_DESKTOP_USER_AGENT },
                )
                if (webUiRes.sent) {
                    AppLogger.success("DM", "پیام از طریق رابط وب دایرکت ارسال شد (تلاش $attempt)", "@$targetUsername")
                    return@withContext DmSendResult(
                        sent = true,
                        threadId = webUiRes.threadId.ifBlank { existingThreadId },
                        noteFa = "پیام با موفقیت از طریق رابط وب دایرکت ارسال شد.",
                    )
                }
                if (webUiRes.error.isNotBlank()) {
                    lastErrMsg = webUiRes.error
                }
                if (webUiRes.threadId.isNotBlank()) {
                    existingThreadId = webUiRes.threadId
                }
            }

            if (attempt < maxAttempts) {
                kotlinx.coroutines.delay(1300L * attempt)
            }
        }

        AppLogger.warn(
            "DM",
            "ارسال خودکار دایرکت پس از $maxAttempts تلاش انجام نشد (کد $lastCode)",
            lastErrMsg.ifBlank { "fallback to manual copy" },
        )
        DmSendResult(
            sent = false,
            threadId = existingThreadId,
            noteFa = lastErrMsg.ifBlank {
                "ارسال خودکار دایرکت محدود شد (کد $lastCode). می‌توانید دکمه ارسال مجدد را بزنید یا کد را دستی بفرستید."
            },
        )
        }
    }

    suspend fun scanDmInbox(
        account: InstagramAccount,
        knownPartners: List<PairedDmPartner> = emptyList(),
        forceWebScan: Boolean = false,
    ): DmInboxScanResult = withContext(Dispatchers.IO) {
        coreClient.ensureNetworkTunnelReady()
        AppLogger.info("DM", "اسکن صندوق دایرکت و درخواست‌های پیام @${account.username}")
        val primaryUrls = listOf(
            "https://www.instagram.com/api/v1/direct_v2/inbox/?visual_message_return_type=unseen&thread_message_limit=20&persistentBadging=true&limit=20&is_prefetching=false",
            "https://i.instagram.com/api/v1/direct_v2/inbox/?visual_message_return_type=unseen&thread_message_limit=20&persistentBadging=true&limit=20&is_prefetching=false",
        )
        val pendingUrls = listOf(
            "https://www.instagram.com/api/v1/direct_v2/pending_inbox/?visual_message_return_type=unseen&limit=20&thread_message_limit=20",
            "https://i.instagram.com/api/v1/direct_v2/pending_inbox/?visual_message_return_type=unseen&limit=20&thread_message_limit=20",
        )
        val diagnostics = mutableListOf<String>()
        val allThreads = mutableListOf<JSONObject>()

        var primaryJson: JSONObject? = null
        for (url in primaryUrls) {
            primaryJson = tryGetJson(url, account, "DM", diagnostics)
            if (primaryJson != null) break
        }
        primaryJson?.optJSONObject("inbox")?.optJSONArray("threads")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(allThreads::add)
        }

        var pendingJson: JSONObject? = null
        for (url in pendingUrls) {
            pendingJson = tryGetJson(url, account, "DM", diagnostics)
            if (pendingJson != null) break
        }
        pendingJson?.optJSONObject("inbox")?.optJSONArray("threads")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(allThreads::add)
        }

        // Direct fetch for known partner numeric thread IDs (gets up to 40 items instead of inbox's 20)
        knownPartners
            .mapNotNull { it.threadId.takeIf { tid -> tid.isNotBlank() && !tid.startsWith("web_") && tid.all(Char::isDigit) } }
            .distinct()
            .take(8)
            .forEach { tid ->
                val threadUrls = listOf(
                    "https://www.instagram.com/api/v1/direct_v2/threads/$tid/?limit=40&visual_message_limit=40",
                    "https://i.instagram.com/api/v1/direct_v2/threads/$tid/?limit=40&visual_message_limit=40",
                )
                for (tUrl in threadUrls) {
                    val thJson = tryGetJson(tUrl, account, "DM", diagnostics)
                    val thObj = thJson?.optJSONObject("thread")
                    if (thObj != null) {
                        allThreads.add(thObj)
                        break
                    }
                }
            }

        val textMap = mutableMapOf<String, MutableList<String>>()
        val threadUsersMap = mutableMapOf<String, MutableSet<String>>()
        val threadUsernamesMap = mutableMapOf<String, MutableSet<String>>()
        val threadLatestMap = mutableMapOf<String, Pair<String, Long>>()
        val threadApprovalServerTsMap = mutableMapOf<String, Long>()
        val inspectedWebThreadIds = mutableSetOf<String>()
        val approvalAnchorFoundMap = mutableMapOf<String, Boolean>()
        var latestOverallMsg = ""
        var latestOverallTs = 0L
        val sharedPosts = mutableListOf<DmSharedPostMessage>()

        val ignoredFallbackKeys = setOf(
            "replied_to_message",
            "replied_to_item",
            "quoted_message",
            "preview_data",
            "reply_to_message",
        )

        fun extractFallbackPostUrlsFromItem(node: Any?, found: MutableList<ParsedInstagramUrl>, depth: Int = 0) {
            if (node == null || depth > 14) return
            when (node) {
                is String -> {
                    if (node.contains("instagram.com/", ignoreCase = true) || node.contains("instagr.am/", ignoreCase = true)) {
                        found.addAll(InstagramUrlParser.extractPostUrlsFromText(node))
                    }
                }
                is JSONObject -> {
                    val code = optCleanString(node, "code").ifBlank { optCleanString(node, "shortcode") }
                        .ifBlank {
                            if (node.has("media_type") || node.has("product_type") || node.has("caption")) {
                                val rawPk = optCleanString(node, "pk").ifBlank { optCleanString(node, "id") }
                                InstagramUrlParser.mediaIdToShortcode(rawPk).orEmpty()
                            } else {
                                ""
                            }
                        }
                    if (code.matches(Regex("^[A-Za-z0-9_-]{6,32}$")) &&
                        (node.has("pk") || node.has("id") || node.has("media_type") || node.has("product_type") || node.has("taken_at"))
                    ) {
                        val type = if (node.optString("product_type") == "clips") "reel" else "p"
                        InstagramUrlParser.parsePostOrCommentUrl("https://www.instagram.com/$type/$code/")?.let(found::add)
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k in ignoredFallbackKeys) continue
                        extractFallbackPostUrlsFromItem(node.opt(k), found, depth + 1)
                    }
                }
                is JSONArray -> {
                    for (idx in 0 until node.length()) {
                        extractFallbackPostUrlsFromItem(node.opt(idx), found, depth + 1)
                    }
                }
            }
        }

        fun absorbThreadObject(thread: JSONObject) {
            val threadId = optCleanString(thread, "thread_id")
                .ifBlank { optCleanString(thread, "thread_v2_id") }
                .ifBlank { optCleanString(thread, "thread_fbid") }
            if (threadId.isBlank()) return
            val userMap = mutableMapOf<String, String>()
            val idsSet = threadUsersMap.getOrPut(threadId) { mutableSetOf() }
            val namesSet = threadUsernamesMap.getOrPut(threadId) { mutableSetOf() }

            fun registerUser(u: JSONObject?) {
                if (u == null) return
                val pk = optCleanString(u, "pk").ifBlank { optCleanString(u, "id") }
                val uname = optCleanString(u, "username").lowercase()
                if (pk.isNotBlank()) idsSet.add(pk)
                if (uname.isNotBlank()) namesSet.add(uname)
                if (pk.isNotBlank() && uname.isNotBlank()) userMap[pk] = uname
            }

            val usersArr = thread.optJSONArray("users") ?: JSONArray()
            for (uIdx in 0 until usersArr.length()) registerUser(usersArr.optJSONObject(uIdx))
            val leftArr = thread.optJSONArray("left_users") ?: JSONArray()
            for (uIdx in 0 until leftArr.length()) registerUser(leftArr.optJSONObject(uIdx))
            registerUser(thread.optJSONObject("inviter"))

            val itemsArr = thread.optJSONArray("items")
                ?: thread.optJSONArray("thread_items")
                ?: JSONArray()
            val texts = textMap.getOrPut(threadId) { mutableListOf() }
            data class ParsedThreadItem(val item: JSONObject, val itemId: String, val tsMillis: Long, val tsMicrosCanonical: Long)
            val parsedItems = buildList {
                for (j in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(j) ?: continue
                    val itemId = optCleanString(item, "item_id")
                        .ifBlank { optCleanString(item, "id") }
                        .ifBlank { optCleanString(item, "offline_threading_id") }
                    if (itemId.isBlank()) continue
                    val rawTs = item.opt("timestamp")
                        ?: item.opt("timestamp_ms")
                        ?: item.opt("timestamp_in_ms")
                        ?: item.opt("timestamp_micro")
                        ?: item.opt("created_at_utc")
                        ?: item.opt("created_at")
                        ?: item.opt("creation_time")
                        ?: item.opt("ts")
                    val rawLong = when (rawTs) {
                        is Number -> rawTs.toLong()
                        is String -> rawTs.trim().toLongOrNull() ?: 0L
                        else -> 0L
                    }
                    val tsMillis = when {
                        rawLong > 1_000_000_000_000_000_000L -> rawLong / 1_000_000L
                        rawLong > 1_000_000_000_000_000L -> rawLong / 1000L
                        rawLong in 1_000_000_000L..9_999_999_999L -> rawLong * 1000L
                        else -> rawLong
                    }
                    add(ParsedThreadItem(item, itemId, tsMillis, if (tsMillis > 0L) tsMillis * 1000L else 0L))
                }
            }.sortedBy { it.tsMillis }

            for ((item, itemId, tsMillis, tsMicros) in parsedItems) {
                val senderId = optCleanString(item, "user_id").ifBlank { optCleanString(item, "sender_id") }
                val senderUsername = userMap[senderId].orEmpty()

                val candidateTexts = listOfNotNull(
                    optCleanString(item, "text").takeIf { it.isNotBlank() },
                    optCleanString(item.optJSONObject("link"), "text").takeIf { it.isNotBlank() },
                    optCleanString(item.optJSONObject("reel_share"), "text").takeIf { it.isNotBlank() },
                    optCleanString(item.optJSONObject("story_share"), "text").takeIf { it.isNotBlank() },
                    optCleanString(item.optJSONObject("media_share")?.optJSONObject("caption"), "text")
                        .takeIf { it.isNotBlank() }?.let { "پست ارسالی: ${it.take(50)}" },
                    optCleanString(item.optJSONObject("clip")?.optJSONObject("clip")?.optJSONObject("caption"), "text")
                        .takeIf { it.isNotBlank() }?.let { "ریلز ارسالی: ${it.take(50)}" },
                )
                val isApprovalConfirmItem = candidateTexts.any {
                    it.contains("صفحه شما (@") || it.contains("از این پس هر پستی")
                }
                if (isApprovalConfirmItem && tsMillis > 0L) {
                    val prevApproval = threadApprovalServerTsMap[threadId] ?: 0L
                    if (tsMillis > prevApproval) {
                        threadApprovalServerTsMap[threadId] = tsMillis
                    }
                }
                val isBotOrSystemItem = isApprovalConfirmItem || candidateTexts.any {
                    it.contains("✅ استخراج شد") || it.contains("کد اتصال هوشمند")
                }

                candidateTexts.forEach { txt ->
                    texts.add(txt)
                    val prevLatest = threadLatestMap[threadId]
                    if (prevLatest == null || tsMillis >= prevLatest.second) {
                        val display = if (senderUsername.isNotBlank() && senderId != account.userId) {
                            "@$senderUsername: $txt"
                        } else {
                            txt
                        }
                        threadLatestMap[threadId] = display.take(140) to tsMillis
                        if (tsMillis >= latestOverallTs) {
                            latestOverallTs = tsMillis
                            latestOverallMsg = display.take(160)
                        }
                    }
                    if (!isBotOrSystemItem) {
                        InstagramUrlParser.extractPostUrlsFromText(txt).forEach { parsed ->
                            sharedPosts.add(
                                DmSharedPostMessage(
                                    dmItemId = itemId,
                                    threadId = threadId,
                                    senderUserId = senderId,
                                    senderUsername = senderUsername,
                                    parsedUrl = parsed,
                                    textSnippet = txt.take(60),
                                    timestampMicros = tsMicros,
                                ),
                            )
                        }
                    }
                }

                // Never scan shared post attachments or replied-to posts inside our own bot/system replies
                if (isBotOrSystemItem) continue

                val mediaObj = item.optJSONObject("media_share")
                    ?: item.optJSONObject("clip")?.optJSONObject("clip")
                    ?: item.optJSONObject("felix_share")?.optJSONObject("video")
                    ?: item.optJSONObject("direct_media_share")?.optJSONObject("media")
                    ?: item.optJSONObject("story_share")?.optJSONObject("media")
                if (mediaObj != null) {
                    val rawMediaId = optCleanString(mediaObj, "pk").ifBlank { optCleanString(mediaObj, "id") }
                    val code = optCleanString(mediaObj, "code")
                        .ifBlank { optCleanString(mediaObj, "shortcode") }
                        .ifBlank { InstagramUrlParser.mediaIdToShortcode(rawMediaId).orEmpty() }
                    if (code.isNotBlank()) {
                        val isReel = item.has("clip") || mediaObj.optString("product_type") == "clips"
                        val type = if (isReel) "reel" else "p"
                        InstagramUrlParser.parsePostOrCommentUrl("https://www.instagram.com/$type/$code/")
                            ?.let { parsed ->
                                sharedPosts.add(
                                    DmSharedPostMessage(
                                        dmItemId = itemId,
                                        threadId = threadId,
                                        senderUserId = senderId,
                                        senderUsername = senderUsername,
                                        parsedUrl = parsed,
                                        textSnippet = optCleanString(mediaObj.optJSONObject("caption"), "text").take(60),
                                        timestampMicros = tsMicros,
                                    ),
                                )
                            }
                    }
                }

                val xmaCandidates = mutableListOf<String>()
                item.optJSONArray("xma_media_share")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        arr.optJSONObject(k)?.let { x ->
                            xmaCandidates.add(optCleanString(x, "target_url"))
                            xmaCandidates.add(optCleanString(x, "preview_url"))
                        }
                    }
                }
                item.optJSONObject("xma_media_share")?.let { x ->
                    xmaCandidates.add(optCleanString(x, "target_url"))
                }
                item.optJSONArray("xma_share")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        arr.optJSONObject(k)?.let { x -> xmaCandidates.add(optCleanString(x, "target_url")) }
                    }
                }
                item.optJSONObject("xma_share")?.let { x ->
                    xmaCandidates.add(optCleanString(x, "target_url"))
                }
                item.optJSONObject("link")?.optJSONObject("link_context")?.let { lc ->
                    xmaCandidates.add(optCleanString(lc, "link_url"))
                }
                xmaCandidates.filter { it.isNotBlank() }.forEach { xUrl ->
                    InstagramUrlParser.parsePostOrCommentUrl(xUrl)?.let { parsed ->
                        sharedPosts.add(
                            DmSharedPostMessage(
                                dmItemId = itemId,
                                threadId = threadId,
                                senderUserId = senderId,
                                senderUsername = senderUsername,
                                parsedUrl = parsed,
                                textSnippet = xUrl,
                                timestampMicros = tsMicros,
                            ),
                        )
                    }
                }

                // Fallback recursive scan of the DM item in case Instagram wrapped the share in a new XMA shape
                val fallbackUrls = mutableListOf<ParsedInstagramUrl>()
                extractFallbackPostUrlsFromItem(item, fallbackUrls)
                fallbackUrls.distinctBy { it.shortcode }.forEach { parsed ->
                    sharedPosts.add(
                        DmSharedPostMessage(
                            dmItemId = itemId,
                            threadId = threadId,
                            senderUserId = senderId,
                            senderUsername = senderUsername,
                            parsedUrl = parsed,
                            textSnippet = parsed.canonicalPostUrl,
                            timestampMicros = tsMicros,
                        ),
                    )
                }
            }
        }

        fun walkCapturedPayloadForThreads(node: Any?, depth: Int = 0) {
            if (node == null || depth > 16) return
            when (node) {
                is JSONObject -> {
                    val hasTid = optCleanString(node, "thread_id").isNotBlank() ||
                        optCleanString(node, "thread_v2_id").isNotBlank()
                    if (hasTid && (node.has("items") || node.has("users"))) {
                        absorbThreadObject(node)
                    }
                    node.optJSONArray("threads")?.let { arr ->
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(::absorbThreadObject)
                    }
                    node.optJSONObject("thread")?.let(::absorbThreadObject)
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        walkCapturedPayloadForThreads(node.opt(keys.next()), depth + 1)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walkCapturedPayloadForThreads(node.opt(i), depth + 1)
                    }
                }
            }
        }

        allThreads.forEach { absorbThreadObject(it) }

        val missingPartnerThreadOrPreview = knownPartners.any { p ->
            val uname = p.username.lowercase()
            val matchedTid = threadUsernamesMap.entries.firstOrNull { uname in it.value }?.key
                ?: threadUsersMap.entries.firstOrNull { p.userId.isNotBlank() && p.userId in it.value }?.key
                ?: p.threadId.takeUnless { it.startsWith("web_") }.orEmpty()
            matchedTid.isBlank() || threadLatestMap[matchedTid] == null
        }
        val anyVerifiedPartner = knownPartners.any { it.isVerified }
        val verifiedPartnerMissingPostsInRest = anyVerifiedPartner && knownPartners.any { p ->
            if (!p.isVerified) return@any false
            val uname = p.username.lowercase()
            val hasPostForPartner = sharedPosts.any { sp ->
                (p.userId.isNotBlank() && sp.senderUserId == p.userId) ||
                    sp.senderUsername.equals(uname, ignoreCase = true) ||
                    (p.threadId.isNotBlank() && sp.threadId == p.threadId)
            }
            p.threadId.startsWith("web_") || !hasPostForPartner
        }

        val needsWebBaseline = knownPartners.any { p ->
            val st = DmBaselineTracker.parse(p.baselinePostKeys)
            !st.webInitialized
        }

        // WebView Direct UI fallback/enrichment when REST returned empty, failed, missed LightSpeed/E2EE threads, or needs baseline snapshot
        val shouldRunWebUiFallback = forceWebScan ||
            needsWebBaseline ||
            (primaryJson == null && pendingJson == null) ||
            allThreads.isEmpty() ||
            (knownPartners.isNotEmpty() && sharedPosts.isEmpty()) ||
            missingPartnerThreadOrPreview ||
            verifiedPartnerMissingPostsInRest
        val bridge = coreClient.webViewBridge
        if (shouldRunWebUiFallback && bridge != null) {
            val partnerNames = knownPartners.map { it.username.lowercase() }.distinct()
            val knownThreadsMap = knownPartners
                .filter { it.threadId.isNotBlank() && !it.threadId.startsWith("web_") }
                .associate { it.username.lowercase() to it.threadId }
            val partnerFullNames = knownPartners
                .filter { it.fullName.isNotBlank() }
                .associate { it.username.lowercase() to it.fullName }
            val webScan = runCatching {
                bridge.scanDmInboxViaWebUi(
                    partnerUsernames = partnerNames,
                    knownThreadIdsByUsername = knownThreadsMap,
                    cookieHeader = account.sessionCookie,
                    userAgent = account.userAgent.ifBlank { InstagramApiClient.WEB_DESKTOP_USER_AGENT },
                    partnerFullNamesByUsername = partnerFullNames,
                )
            }.getOrNull()

            if (webScan != null) {
                val nowMs = System.currentTimeMillis()
                inspectedWebThreadIds.addAll(webScan.inspectedThreadIds)
                approvalAnchorFoundMap.putAll(webScan.approvalAnchorFoundByThreadId)

                webScan.capturedPayloads.forEach { rawPayload ->
                    val parsed = runCatching { JSONTokener(rawPayload).nextValue() }.getOrNull()
                    if (parsed != null) {
                        walkCapturedPayloadForThreads(parsed)
                    }
                }
                if (latestOverallMsg.isBlank() && webScan.latestInboxSnippet.isNotBlank()) {
                    latestOverallMsg = webScan.latestInboxSnippet.take(160)
                }
                webScan.threadIdByUsername.forEach { (uname, tid) ->
                    threadUsernamesMap.getOrPut(tid) { mutableSetOf() }.add(uname)
                    if (tid in webScan.inspectedThreadIds || "web_$uname" in webScan.inspectedThreadIds) {
                        inspectedWebThreadIds.add(tid)
                        inspectedWebThreadIds.add("web_$uname")
                    }
                    val anchorFlag = webScan.approvalAnchorFoundByThreadId[tid]
                        ?: webScan.approvalAnchorFoundByThreadId["web_$uname"]
                    if (anchorFlag != null) {
                        approvalAnchorFoundMap[tid] = anchorFlag
                        approvalAnchorFoundMap["web_$uname"] = anchorFlag
                    }
                }
                webScan.latestSnippetByUsername.forEach { (uname, snippet) ->
                    val tid = webScan.threadIdByUsername[uname]
                        ?: knownThreadsMap[uname]
                        ?: "web_$uname"
                    threadUsernamesMap.getOrPut(tid) { mutableSetOf() }.add(uname)
                    if (snippet.isNotBlank() && !threadLatestMap.containsKey(tid)) {
                        threadLatestMap[tid] = snippet.take(140) to nowMs
                    }
                    if (latestOverallMsg.isBlank() && snippet.isNotBlank()) {
                        latestOverallMsg = "@$uname: ${snippet.take(140)}"
                    }
                }
                webScan.threadMessagesByThreadId.forEach { (tid, msgs) ->
                    if (tid.startsWith("web_")) {
                        val inferredUname = tid.removePrefix("web_").lowercase()
                        if (inferredUname.isNotBlank()) {
                            threadUsernamesMap.getOrPut(tid) { mutableSetOf() }.add(inferredUname)
                        }
                    }
                    val list = textMap.getOrPut(tid) { mutableListOf() }
                    msgs.forEach { m -> if (m !in list) list.add(m) }
                    msgs.lastOrNull()?.takeIf { it.isNotBlank() }?.let { last ->
                        if (!threadLatestMap.containsKey(tid)) {
                            threadLatestMap[tid] = last.take(140) to nowMs
                        }
                    }
                }
                webScan.preApprovalPostUrlsByThreadId.forEach { (tid, urls) ->
                    val inferredUname = if (tid.startsWith("web_")) tid.removePrefix("web_").lowercase() else ""
                    val partner = knownPartners.firstOrNull {
                        it.threadId == tid ||
                            webScan.threadIdByUsername[it.username.lowercase()] == tid ||
                            (inferredUname.isNotBlank() && it.username.equals(inferredUname, ignoreCase = true))
                    }
                    urls.forEachIndexed { posIdx, rawUrl ->
                        InstagramUrlParser.parsePostOrCommentUrl(rawUrl)?.let { parsed ->
                            sharedPosts.add(
                                DmSharedPostMessage(
                                    dmItemId = "webdm_pre_${tid}_pos${posIdx}_${parsed.shortcode}",
                                    threadId = tid,
                                    senderUserId = partner?.userId.orEmpty(),
                                    senderUsername = partner?.username.orEmpty(),
                                    parsedUrl = parsed,
                                    textSnippet = rawUrl,
                                    timestampMicros = 1L,
                                ),
                            )
                        }
                    }
                }
                webScan.sharedPostUrlsByThreadId.forEach { (tid, urls) ->
                    val inferredUname = if (tid.startsWith("web_")) tid.removePrefix("web_").lowercase() else ""
                    val partner = knownPartners.firstOrNull {
                        it.threadId == tid ||
                            webScan.threadIdByUsername[it.username.lowercase()] == tid ||
                            (inferredUname.isNotBlank() && it.username.equals(inferredUname, ignoreCase = true))
                    }
                    urls.forEachIndexed { posIdx, rawUrl ->
                        InstagramUrlParser.parsePostOrCommentUrl(rawUrl)?.let { parsed ->
                            sharedPosts.add(
                                DmSharedPostMessage(
                                    dmItemId = "webdm_${tid}_pos${posIdx}_${parsed.shortcode}",
                                    threadId = tid,
                                    senderUserId = partner?.userId.orEmpty(),
                                    senderUsername = partner?.username.orEmpty(),
                                    parsedUrl = parsed,
                                    textSnippet = rawUrl,
                                    timestampMicros = (nowMs + posIdx) * 1000L,
                                ),
                            )
                        }
                    }
                }
            }
        } else if (primaryJson == null && pendingJson == null && bridge == null) {
            if (!coreClient.isSessionActuallyValid(account)) {
                throw InstagramSessionExpiredException(
                    "نشست حساب اینستاگرام منقضی شده است. لطفاً دوباره متصل شوید.",
                )
            }
            AppLogger.error("DM", "خواندن صندوق دایرکت ناموفق بود", diagnostics.joinToString(" || "))
            throw InstagramApiException("خواندن صندوق دایرکت ناموفق بود. جزئیات در بخش لاگر ثبت شد.")
        }

        val uniqueShared = sharedPosts.distinctBy { "${it.dmItemId}_${it.parsedUrl.shortcode}" }
        AppLogger.success(
            "DM",
            "اسکن صندوق دایرکت کامل شد",
            "${allThreads.size} گفتگو + وب (${inspectedWebThreadIds.size}) • ${uniqueShared.size} پست ارسالی",
        )
        DmInboxScanResult(
            threadMessagesByThreadId = textMap,
            threadUsersByThreadId = threadUsersMap,
            threadUsernamesByThreadId = threadUsernamesMap,
            threadLatestMessageByThreadId = threadLatestMap,
            latestOverallMessage = latestOverallMsg,
            sharedPosts = uniqueShared,
            inspectedWebThreadIds = inspectedWebThreadIds,
            approvalAnchorFoundByThreadId = approvalAnchorFoundMap,
            threadApprovalServerTsMillis = threadApprovalServerTsMap,
        )
    }

    suspend fun fetchHashtagPosts(
        rawTag: String,
        account: InstagramAccount,
    ): List<HashtagPost> = searchHashtagDetails(rawTag, account).posts

    suspend fun searchHashtagDetails(
        rawTag: String,
        account: InstagramAccount,
    ): HashtagSearchResult = withContext(Dispatchers.IO) {
        val cleanTag = InstagramUrlParser.normalizeHashtag(rawTag)
        if (cleanTag.isBlank()) {
            throw InstagramApiException("نام هشتگ معتبر نیست.")
        }
        AppLogger.info("Hashtag", "شروع جستجوی پست‌ها و آمار هشتگ #$cleanTag")
        val diagnostics = mutableListOf<String>()
        val encodedTag = android.net.Uri.encode(cleanTag)
        val encodedHashQuery = URLEncoder.encode("#$cleanTag", "UTF-8")
        val rankToken = UUID.randomUUID().toString()
        val nowMillis = System.currentTimeMillis()
        val collected = LinkedHashMap<String, HashtagPost>()
        var totalMediaCount = 0L

        val validShortcodeRegex = Regex("^[A-Za-z0-9_-]{6,32}$")

        fun recordMediaCount(candidate: Long) {
            if (candidate > totalMediaCount) {
                totalMediaCount = candidate
            }
        }

        fun walkJsonForTagCount(node: Any?, depth: Int = 0) {
            if (node == null || depth > 22) return
            when (node) {
                is JSONObject -> {
                    val objName = optCleanString(node, "name")
                    val directMediaCount = node.optLong("media_count", 0L)
                    if (directMediaCount > 0L && (objName.isBlank() || objName.equals(cleanTag, ignoreCase = true))) {
                        recordMediaCount(directMediaCount)
                    }
                    node.optJSONObject("edge_hashtag_to_media")?.optLong("count", 0L)?.let(::recordMediaCount)
                    val formattedSub = optCleanString(node, "formatted_media_count")
                        .ifBlank { optCleanString(node, "search_result_subtitle") }
                    if (formattedSub.isNotBlank() && (objName.isBlank() || objName.equals(cleanTag, ignoreCase = true))) {
                        recordMediaCount(InstagramProfileTextParser.extractHashtagTotalCount(formattedSub, cleanTag))
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        walkJsonForTagCount(node.opt(keys.next()), depth + 1)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walkJsonForTagCount(node.opt(i), depth + 1)
                    }
                }
            }
        }

        fun addMediaNode(mediaObj: JSONObject) {
            val shortcode = mediaObj.optString("code").ifBlank { mediaObj.optString("shortcode") }
            if (shortcode.isBlank() || !validShortcodeRegex.matches(shortcode)) return
            val mediaId = mediaObj.optString("pk").ifBlank { mediaObj.optString("id") }
            val productType = mediaObj.optString("product_type")
            val isVideo = mediaObj.optBoolean("is_video", false)
            val postType = if (productType == "clips" || (isVideo && mediaObj.optString("media_type") == "2")) "reel" else "p"
            val postUrl = "https://www.instagram.com/$postType/$shortcode/"
            val user = mediaObj.optJSONObject("user") ?: mediaObj.optJSONObject("owner")
            val ownerUsername = user?.optString("username").orEmpty()
            val ownerFullName = user?.optString("full_name").orEmpty()
            val caption = mediaObj.optJSONObject("caption")?.optString("text")
                ?: mediaObj.optJSONObject("edge_media_to_caption")?.optJSONArray("edges")
                    ?.optJSONObject(0)?.optJSONObject("node")?.optString("text")
                ?: ""
            val thumb = coreClient.extractBestThumbnail(mediaObj)
            val takenAt = mediaObj.optLong("taken_at", mediaObj.optLong("taken_at_timestamp", 0L))
            val likeCount = mediaObj.optInt(
                "like_count",
                mediaObj.optJSONObject("edge_liked_by")?.optInt("count", 0)
                    ?: mediaObj.optJSONObject("edge_media_preview_like")?.optInt("count", 0)
                    ?: 0,
            )
            val commentCount = mediaObj.optInt(
                "comment_count",
                mediaObj.optJSONObject("edge_media_to_comment")?.optInt("count", 0) ?: 0,
            )
            val id = "${cleanTag}_$shortcode"

            collected.putIfAbsent(
                id,
                HashtagPost(
                    id = id,
                    tagName = cleanTag,
                    mediaId = mediaId,
                    shortcode = shortcode,
                    postUrl = postUrl,
                    ownerUsername = ownerUsername,
                    ownerFullName = ownerFullName,
                    caption = caption,
                    thumbnailUrl = thumb,
                    takenAtUtc = takenAt,
                    likeCount = likeCount,
                    commentCount = commentCount,
                    discoveredAtMillis = nowMillis,
                    isNew = true,
                    sentToTelegram = false,
                ),
            )
        }

        fun walkJsonForMedias(node: Any?, depth: Int = 0) {
            if (node == null || depth > 28) return
            when (node) {
                is JSONObject -> {
                    val hasCode = node.has("code") || node.has("shortcode")
                    val hasMediaMarker = node.has("pk") ||
                        node.has("id") ||
                        node.has("media_type") ||
                        node.has("display_url") ||
                        node.has("display_uri") ||
                        node.has("image_versions2") ||
                        node.has("video_versions") ||
                        node.has("caption") ||
                        node.has("accessibility_caption") ||
                        node.has("taken_at") ||
                        node.has("taken_at_timestamp") ||
                        node.has("like_count") ||
                        node.has("comment_count") ||
                        node.has("user") ||
                        node.has("owner") ||
                        node.has("thumbnail_src") ||
                        node.has("carousel_media") ||
                        node.has("__typename")
                    if (hasCode && hasMediaMarker) {
                        addMediaNode(node)
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        walkJsonForMedias(node.opt(keys.next()), depth + 1)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walkJsonForMedias(node.opt(i), depth + 1)
                    }
                }
            }
        }

        // 0. Dedicated search endpoints first to grab exact total media_count (including "list", "hashtags", and "results")
        val tagSearchUrls = listOf(
            "https://www.instagram.com/api/v1/web/search/topsearch/?context=hashtag&query=$encodedTag",
            "https://www.instagram.com/api/v1/tags/search/?q=$encodedTag&count=20",
            "https://www.instagram.com/api/v1/web/search/topsearch/?context=blended&query=$encodedHashQuery",
            "https://i.instagram.com/api/v1/tags/search/?q=$encodedTag&count=20",
        )
        for (sUrl in tagSearchUrls) {
            val sJson = tryGetJson(sUrl, account, "Hashtag", diagnostics) ?: continue
            listOfNotNull(
                sJson.optJSONArray("results"),
                sJson.optJSONArray("hashtags"),
                sJson.optJSONArray("list"),
            ).forEach { arr ->
                for (i in 0 until arr.length()) {
                    val holder = arr.optJSONObject(i) ?: continue
                    val obj = holder.optJSONObject("hashtag") ?: holder
                    val name = optCleanString(obj, "name")
                    if (name.equals(cleanTag, ignoreCase = true) || (i == 0 && totalMediaCount == 0L && name.isNotBlank())) {
                        recordMediaCount(obj.optLong("media_count", 0L))
                        val sub = optCleanString(obj, "search_result_subtitle")
                            .ifBlank { optCleanString(obj, "formatted_media_count") }
                        recordMediaCount(InstagramProfileTextParser.extractHashtagTotalCount(sub, cleanTag))
                    }
                }
            }
            if (totalMediaCount > 0L) break
        }

        val gqlTagVars = URLEncoder.encode(
            JSONObject().apply {
                put("tag_name", cleanTag)
                put("first", 36)
            }.toString(),
            "UTF-8",
        )
        val getUrls = listOf(
            "https://www.instagram.com/api/v1/tags/web_info/?tag_name=$encodedTag",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?enable_metadata=true&query=$encodedHashQuery&rank_token=$rankToken&search_surface=web_top_search",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?enable_metadata=true&query=$encodedTag&rank_token=$rankToken&search_surface=web_top_search",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?enable_metadata=true&query=$encodedHashQuery",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?enable_metadata=true&query=$encodedTag",
            "https://www.instagram.com/api/v1/feed/tag/$encodedTag/",
            "https://i.instagram.com/api/v1/feed/tag/$encodedTag/",
            "https://i.instagram.com/api/v1/tags/$encodedTag/sections/",
            "https://www.instagram.com/explore/tags/$encodedTag/?__a=1&__d=dis",
            "https://www.instagram.com/graphql/query/?query_hash=9b498c08113f1e09617a1703c22b2f32&variables=$gqlTagVars",
            "https://www.instagram.com/api/v1/tags/logged_out_web_info/?tag_name=$encodedTag",
        )
        var gqlEndCursor: String? = null
        for (url in getUrls) {
            val before = collected.size
            val resp = tryGetJson(url, account, "Hashtag", diagnostics)
            if (resp != null) {
                walkJsonForTagCount(resp)
                walkJsonForMedias(resp)
                val gained = collected.size - before
                if (gained > 0) {
                    AppLogger.success("Hashtag", "پیدا شد: +$gained پست برای #$cleanTag", url.removePrefix("https://").take(90))
                }
                if (url.contains("graphql/query")) {
                    val pageInfo = resp.optJSONObject("data")?.optJSONObject("hashtag")
                        ?.optJSONObject("edge_hashtag_to_media")?.optJSONObject("page_info")
                    if (pageInfo?.optBoolean("has_next_page", false) == true) {
                        gqlEndCursor = optCleanString(pageInfo, "end_cursor")
                    }
                }
            }
            if (collected.size >= 45 && totalMediaCount > 0L) break
        }

        // Paginate GraphQL cursor if available and more posts needed
        var gqlPage = 1
        while (!gqlEndCursor.isNullOrBlank() && gqlPage < 3 && collected.size < 45) {
            val nextVars = URLEncoder.encode(
                JSONObject().apply {
                    put("tag_name", cleanTag)
                    put("first", 36)
                    put("after", gqlEndCursor)
                }.toString(),
                "UTF-8",
            )
            val nextUrl = "https://www.instagram.com/graphql/query/?query_hash=9b498c08113f1e09617a1703c22b2f32&variables=$nextVars"
            val nextResp = tryGetJson(nextUrl, account, "Hashtag", diagnostics) ?: break
            walkJsonForMedias(nextResp)
            val pageInfo = nextResp.optJSONObject("data")?.optJSONObject("hashtag")
                ?.optJSONObject("edge_hashtag_to_media")?.optJSONObject("page_info")
            gqlEndCursor = if (pageInfo?.optBoolean("has_next_page", false) == true) {
                optCleanString(pageInfo, "end_cursor").takeIf { it.isNotBlank() }
            } else {
                null
            }
            gqlPage++
            coreClient.antiBanPause(280L, 520L, gqlPage)
        }

        // 2. POST /api/v1/tags/{tag}/sections/ with multi-page pagination (www via WebView + i, recent & top tabs)
        if (collected.size < 42) {
            val sectionUrls = listOf(
                "https://www.instagram.com/api/v1/tags/$encodedTag/sections/" to true,
                "https://i.instagram.com/api/v1/tags/$encodedTag/sections/" to false,
            )
            outer@ for ((secUrl, useWebView) in sectionUrls) {
                for (tab in listOf("recent", "top")) {
                    var nextMaxId: String? = null
                    var nextPage = 0
                    val seenCursors = HashSet<String>()
                    do {
                        val params = linkedMapOf(
                            "tab" to tab,
                            "include_persistent" to "0",
                        )
                        if (!nextMaxId.isNullOrBlank()) {
                            params["max_id"] = nextMaxId
                        }
                        if (nextPage > 0) {
                            params["page"] = nextPage.toString()
                        }
                        val res = tryPostForm(
                            url = secUrl,
                            formParams = params,
                            account = account,
                            referer = "https://www.instagram.com/explore/tags/$encodedTag/",
                            tag = "Hashtag",
                            preferWebView = useWebView,
                            diagnostics = diagnostics,
                        ) ?: break
                        val (code, body) = res
                        if (code !in 200..299 || body.isBlank()) break
                        val before = collected.size
                        val obj = runCatching { JSONObject(body) }.getOrNull() ?: break
                        walkJsonForTagCount(obj)
                        walkJsonForMedias(obj)
                        val gained = collected.size - before
                        if (gained > 0) {
                            AppLogger.success("Hashtag", "بخش sections ($tab صفحه ${nextPage + 1}): +$gained پست", secUrl.removePrefix("https://"))
                        }
                        val candidateMax = optCleanString(obj, "next_max_id")
                            .takeIf { it.isNotBlank() && seenCursors.add(it) }
                        val moreAvailable = obj.optBoolean("more_available", candidateMax != null)
                        nextMaxId = if (moreAvailable) candidateMax else null
                        nextPage++
                        if (collected.size >= 45) break@outer
                        if (nextMaxId != null) coreClient.antiBanPause(300L, 550L, nextPage)
                    } while (nextMaxId != null && nextPage < 3)
                }
            }
        }

        // 3. Chromium WebView live HTML + GraphQL/XHR interception + rendered DOM post grid + header count fallback
        if (collected.size < 36 || totalMediaCount == 0L) {
            val pageUrls = listOf(
                "https://www.instagram.com/explore/tags/$encodedTag/",
                "https://www.instagram.com/explore/search/keyword/?q=$encodedHashQuery",
                "https://www.instagram.com/explore/search/keyword/?q=$encodedTag",
            )
            for (pageUrl in pageUrls) {
                val snap = runCatching {
                    coreClient.fetchHtmlSnapshotWithFallback(
                        url = pageUrl,
                        account = account,
                        preferWebView = true,
                    )
                }.getOrNull() ?: continue

                recordMediaCount(
                    InstagramProfileTextParser.extractHashtagTotalCount(
                        "${snap.title}\n${snap.ogDescription}\n${snap.renderedBodyText}",
                        cleanTag,
                    ),
                )

                val before = collected.size
                (snap.jsonScripts + snap.capturedApiPayloads).forEach { rawScript ->
                    if (rawScript.contains("code", ignoreCase = true) ||
                        rawScript.contains("shortcode", ignoreCase = true) ||
                        rawScript.contains("media", ignoreCase = true)
                    ) {
                        val parsed = runCatching { JSONTokener(rawScript).nextValue() }.getOrNull()
                        walkJsonForTagCount(parsed)
                        walkJsonForMedias(parsed)
                    }
                }

                // Fallback directly from rendered <a> post/reel grid tiles in WebView DOM
                snap.renderedPostLinks.forEach { link ->
                    val parsedUrl = InstagramUrlParser.parsePostOrCommentUrl(link.href) ?: return@forEach
                    val id = "${cleanTag}_${parsedUrl.shortcode}"
                    collected.putIfAbsent(
                        id,
                        HashtagPost(
                            id = id,
                            tagName = cleanTag,
                            mediaId = parsedUrl.mediaId,
                            shortcode = parsedUrl.shortcode,
                            postUrl = parsedUrl.canonicalPostUrl,
                            ownerUsername = "",
                            ownerFullName = "",
                            caption = link.altText.take(240),
                            thumbnailUrl = link.imageUrl,
                            takenAtUtc = 0L,
                            likeCount = 0,
                            commentCount = 0,
                            discoveredAtMillis = nowMillis,
                            isNew = true,
                            sentToTelegram = false,
                        ),
                    )
                }

                val gained = collected.size - before
                if (gained > 0) {
                    AppLogger.success("Hashtag", "از صفحه وب هشتگ +$gained پست استخراج شد", pageUrl)
                }
                if (collected.size >= 36 && totalMediaCount > 0L) break
            }
        }

        if (totalMediaCount == 0L && collected.isNotEmpty()) {
            totalMediaCount = collected.size.toLong()
        }

        if (collected.isEmpty() && totalMediaCount == 0L) {
            if (!coreClient.isSessionActuallyValid(account)) {
                throw InstagramSessionExpiredException(
                    "نشست حساب اینستاگرام منقضی شده است. لطفاً دوباره متصل شوید.",
                )
            }
            AppLogger.warn(
                "Hashtag",
                "هیچ پستی برای #$cleanTag یافت نشد",
                diagnostics.take(6).joinToString(" || "),
            )
        } else {
            AppLogger.success("Hashtag", "جستجوی #$cleanTag پایان یافت (کل=$totalMediaCount • نمونه=${collected.size} پست)")
        }

        HashtagSearchResult(
            tagName = cleanTag,
            totalMediaCount = totalMediaCount,
            posts = collected.values.sortedWith(
                compareByDescending<HashtagPost> { it.takenAtUtc > 0L }
                    .thenByDescending { it.takenAtUtc },
            ),
        )
    }

    /**
     * OSINT / Activity Gatherer ("کسب اطلاعات"):
     * Resolves target user, gathers own liked posts (if own account), scans target's posts, tagged posts,
     * optional user-supplied pages/posts, and local DB records for real likes & comments authored by target.
     */
    suspend fun gatherUserActivity(
        targetInput: String,
        extraScopesInput: String,
        savedPostsToInclude: List<Pair<String, String>>,
        account: InstagramAccount,
        knownUsernameHint: String = "",
        hasLocalDbRecords: Boolean = false,
        onProgress: (ActivityGatherProgress) -> Unit,
        onItemsUpdated: (List<ActivityGatherItem>) -> Unit,
    ): ActivityGatherReport = withContext(Dispatchers.IO) {
        coreClient.ensureNetworkTunnelReady()
        AppLogger.info("InfoGather", "شروع کسب اطلاعات برای کاربر", targetInput.trim())
        onProgress(
            ActivityGatherProgress(
                phaseTitle = "شناسایی حساب هدف",
                detailText = "در حال دریافت پروفایل و آیدی عددی کاربر…",
                scannedPosts = 0,
                totalPosts = 0,
                foundLikes = 0,
                foundComments = 0,
            ),
        )
        val parsedLookup = InstagramUrlParser.parseProfileInput(targetInput)
        val targetProfile = try {
            fetchUserProfile(targetInput, account, knownUsernameHint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstagramSessionExpiredException) {
            throw e
        } catch (e: Exception) {
            if (parsedLookup is ProfileLookupTarget.ByUserId &&
                (hasLocalDbRecords || extraScopesInput.isNotBlank() || savedPostsToInclude.isNotEmpty())
            ) {
                AppLogger.warn(
                    "InfoGather",
                    "ادامه کسب اطلاعات با آیدی عددی ${parsedLookup.userId} بدون پروفایل آنلاین کامل",
                    e.message.orEmpty(),
                )
                InstagramProfileInfo(
                    userId = parsedLookup.userId,
                    username = knownUsernameHint.ifBlank { "user_${parsedLookup.userId}" },
                    fullName = "",
                    biography = "",
                    externalUrl = "",
                    bioLinks = emptyList(),
                    publicPhone = "",
                    publicEmail = "",
                    categoryName = "",
                    followerCount = 0,
                    followingCount = 0,
                    postCount = 0,
                    isPrivate = true,
                    isVerified = false,
                    isBusiness = false,
                    profilePicUrlHd = "",
                    dateJoinedLabel = "توسط اینستاگرام منتشر نشده",
                )
            } else {
                throw e
            }
        }
        val targetId = targetProfile.userId
        val targetUsername = targetProfile.username.takeUnless { it.startsWith("user_") && it.removePrefix("user_") == targetId }.orEmpty()
        val isOwnAccount = targetId.isNotBlank() && targetId == account.userId

        val items = ArrayList<ActivityGatherItem>()
        val seenKeys = HashSet<String>()
        var foundLikes = 0
        var foundComments = 0

        fun addItem(item: ActivityGatherItem) {
            if (seenKeys.add(item.uniqueKey)) {
                items.add(item)
                when (item.kind) {
                    ActivityGatherKind.LIKED_POST -> foundLikes++
                    ActivityGatherKind.COMMENT_MADE -> foundComments++
                    ActivityGatherKind.COMMENT_LIKE_MADE -> Unit
                }
            }
        }

        // Step A: If inspecting own account, try /api/v1/feed/liked/ on www and i
        if (isOwnAccount) {
            onProgress(
                ActivityGatherProgress(
                    phaseTitle = "دریافت پست‌های لایک‌شده حساب",
                    detailText = "در حال دریافت فهرست پست‌های لایک‌شده…",
                    scannedPosts = 0,
                    totalPosts = 0,
                    foundLikes = foundLikes,
                    foundComments = foundComments,
                ),
            )
            var nextMaxId: String? = null
            var likedPage = 0
            val seenCursors = HashSet<String>()
            var preferredHost = "https://www.instagram.com"
            do {
                currentCoroutineContext().ensureActive()
                val suffix = buildString {
                    append("/api/v1/feed/liked/")
                    if (!nextMaxId.isNullOrBlank()) {
                        append("?max_id=").append(URLEncoder.encode(nextMaxId, "UTF-8"))
                    }
                }
                var json = tryGetJson("$preferredHost$suffix", account, "InfoGather")
                if (json == null && preferredHost.contains("www.")) {
                    preferredHost = "https://i.instagram.com"
                    json = tryGetJson("$preferredHost$suffix", account, "InfoGather")
                }
                if (json == null) break
                likedPage++
                val arr = json.optJSONArray("items") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val code = m.optString("code")
                    if (code.isBlank()) continue
                    val productType = m.optString("product_type")
                    val postType = if (productType == "clips") "reel" else "p"
                    val postUrl = "https://www.instagram.com/$postType/$code/"
                    val owner = m.optJSONObject("user")?.optString("username").orEmpty()
                    val caption = m.optJSONObject("caption")?.optString("text").orEmpty().take(90)
                    val thumb = coreClient.extractBestThumbnail(m)
                    val takenAt = m.optLong("taken_at", 0L)
                    addItem(
                        ActivityGatherItem(
                            uniqueKey = "liked_$code",
                            kind = ActivityGatherKind.LIKED_POST,
                            postUrl = postUrl,
                            postShortcode = code,
                            postOwnerUsername = owner,
                            postThumbnailUrl = thumb,
                            postCaptionSnippet = caption,
                            commentText = "",
                            commentId = "",
                            referenceUrl = postUrl,
                            timestampUtc = takenAt,
                            sourceLabel = "فهرست لایک‌های مستقیم اکانت",
                        ),
                    )
                }
                onItemsUpdated(items.toList())
                nextMaxId = json.optString("next_max_id").takeIf {
                    it.isNotBlank() && it != "null" && seenCursors.add(it)
                }
                if (nextMaxId != null) coreClient.antiBanPause(320L, 600L, likedPage)
            } while (nextMaxId != null && likedPage < 8)
        }

        // Step B: Gather candidate posts to scan live
        val candidates = LinkedHashMap<String, CandidatePostToScan>()
        fun absorbFeedItems(arr: JSONArray?, fallbackOwner: String = "") {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val raw = arr.optJSONObject(i) ?: continue
                val m = raw.optJSONObject("node") ?: raw
                val code = m.optString("code").ifBlank { m.optString("shortcode") }
                if (code.isBlank() || candidates.containsKey(code)) continue
                val mediaId = m.optString("pk").ifBlank { m.optString("id") }
                if (mediaId.isBlank()) continue
                val productType = m.optString("product_type")
                val postType = if (productType == "clips" || m.optBoolean("is_video", false) && m.optString("media_type") == "2") "reel" else "p"
                val postUrl = "https://www.instagram.com/$postType/$code/"
                val owner = (m.optJSONObject("user") ?: m.optJSONObject("owner"))
                    ?.optString("username").orEmpty().ifBlank { fallbackOwner }
                val thumb = coreClient.extractBestThumbnail(m)
                val caption = m.optJSONObject("caption")?.optString("text")
                    ?: m.optJSONObject("edge_media_to_caption")?.optJSONArray("edges")
                        ?.optJSONObject(0)?.optJSONObject("node")?.optString("text")
                    ?: ""
                val takenAt = m.optLong("taken_at", m.optLong("taken_at_timestamp", 0L))
                candidates[code] = CandidatePostToScan(
                    mediaId = mediaId,
                    shortcode = code,
                    postType = postType,
                    postUrl = postUrl,
                    ownerUsername = owner,
                    thumbnailUrl = thumb,
                    captionSnippet = caption.take(90),
                    takenAtUtc = takenAt,
                )
            }
        }

        if (targetId.isNotBlank() && !targetProfile.isPrivate) {
            onProgress(
                ActivityGatherProgress(
                    phaseTitle = "جمع‌آوری پست‌های مرتبط با @$targetUsername",
                    detailText = "بررسی پست‌های خود پیج و پست‌های تگ‌شده…",
                    scannedPosts = 0,
                    totalPosts = 0,
                    foundLikes = foundLikes,
                    foundComments = foundComments,
                ),
            )
            var feedMax: String? = null
            var feedPages = 0
            var feedHost = "https://www.instagram.com"
            do {
                val suffix = buildString {
                    append("/api/v1/feed/user/$targetId/?count=24")
                    if (!feedMax.isNullOrBlank()) append("&max_id=").append(URLEncoder.encode(feedMax, "UTF-8"))
                }
                var json = tryGetJson("$feedHost$suffix", account, "InfoGather")
                if (json == null && feedHost.contains("www.")) {
                    feedHost = "https://i.instagram.com"
                    json = tryGetJson("$feedHost$suffix", account, "InfoGather")
                }
                if (json == null) break
                absorbFeedItems(json.optJSONArray("items"), targetUsername)
                feedMax = json.optString("next_max_id").takeIf { it.isNotBlank() && it != "null" }
                feedPages++
                if (feedMax != null) coreClient.antiBanPause(280L, 500L, feedPages)
            } while (feedMax != null && feedPages < 3 && candidates.size < 45)

            // Fallback: web_profile_info timeline edges if feed/user returned nothing
            if (candidates.isEmpty() && targetUsername.isNotBlank()) {
                val encU = URLEncoder.encode(targetUsername, "UTF-8")
                val wp = tryGetJson(
                    "https://www.instagram.com/api/v1/users/web_profile_info/?username=$encU",
                    account,
                    "InfoGather",
                )
                val edges = wp?.optJSONObject("data")?.optJSONObject("user")
                    ?.optJSONObject("edge_owner_to_timeline_media")?.optJSONArray("edges")
                absorbFeedItems(edges, targetUsername)
            }

            // Tagged posts
            val taggedJson = tryGetJson("https://www.instagram.com/api/v1/usertags/$targetId/feed/", account, "InfoGather")
                ?: tryGetJson("https://i.instagram.com/api/v1/usertags/$targetId/feed/", account, "InfoGather")
            absorbFeedItems(taggedJson?.optJSONArray("items"))
        }

        // Extra user-specified pages or post links
        if (extraScopesInput.isNotBlank()) {
            val tokens = extraScopesInput.split(',', '،', '\n', ' ')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            for (token in tokens.take(10)) {
                currentCoroutineContext().ensureActive()
                val parsedPost = InstagramUrlParser.parsePostOrCommentUrl(token)
                if (parsedPost != null) {
                    val meta = runCatching { coreClient.fetchPostMetadata(parsedPost, account) }.getOrNull()
                    candidates.putIfAbsent(
                        parsedPost.shortcode,
                        CandidatePostToScan(
                            mediaId = meta?.mediaId?.ifBlank { parsedPost.mediaId } ?: parsedPost.mediaId,
                            shortcode = parsedPost.shortcode,
                            postType = parsedPost.postType,
                            postUrl = parsedPost.canonicalPostUrl,
                            ownerUsername = meta?.ownerUsername.orEmpty(),
                            thumbnailUrl = meta?.thumbnailUrl.orEmpty(),
                            captionSnippet = meta?.caption.orEmpty().take(90),
                            takenAtUtc = meta?.takenAtUtc ?: 0L,
                        ),
                    )
                } else {
                    val extraProfile = runCatching { fetchUserProfile(token, account) }.getOrNull()
                    if (extraProfile != null && extraProfile.userId.isNotBlank() && !extraProfile.isPrivate) {
                        val extraFeed = tryGetJson(
                            "https://www.instagram.com/api/v1/feed/user/${extraProfile.userId}/?count=18",
                            account,
                            "InfoGather",
                        ) ?: tryGetJson(
                            "https://i.instagram.com/api/v1/feed/user/${extraProfile.userId}/?count=18",
                            account,
                            "InfoGather",
                        )
                        absorbFeedItems(extraFeed?.optJSONArray("items"), extraProfile.username)
                    }
                }
            }
        }

        // Include recent saved posts from local DB
        for ((savedUrl, savedOwner) in savedPostsToInclude.take(25)) {
            val parsed = InstagramUrlParser.parsePostOrCommentUrl(savedUrl) ?: continue
            candidates.putIfAbsent(
                parsed.shortcode,
                CandidatePostToScan(
                    mediaId = parsed.mediaId,
                    shortcode = parsed.shortcode,
                    postType = parsed.postType,
                    postUrl = parsed.canonicalPostUrl,
                    ownerUsername = savedOwner,
                    thumbnailUrl = "",
                    captionSnippet = "",
                    takenAtUtc = 0L,
                ),
            )
        }

        // Step C: Live scan candidate posts for target user's likes & comments
        val postList = candidates.values.toList()
        val totalPosts = postList.size
        AppLogger.info("InfoGather", "تعداد $totalPosts پست کاندید برای بررسی لایک و کامنت @$targetUsername آماده شد")

        postList.forEachIndexed { idx, post ->
            currentCoroutineContext().ensureActive()
            onProgress(
                ActivityGatherProgress(
                    phaseTitle = "بررسی زنده پست‌ها برای یافتن لایک و کامنت",
                    detailText = "بررسی پست ${idx + 1} از $totalPosts (${post.shortcode})…",
                    scannedPosts = idx + 1,
                    totalPosts = totalPosts,
                    foundLikes = foundLikes,
                    foundComments = foundComments,
                ),
            )

            if (!seenKeys.contains("liked_${post.shortcode}")) {
                val likersJson = tryGetJson(
                    "https://www.instagram.com/api/v1/media/${post.mediaId}/likers/",
                    account,
                    "InfoGather",
                ) ?: tryGetJson(
                    "https://i.instagram.com/api/v1/media/${post.mediaId}/likers/",
                    account,
                    "InfoGather",
                )
                val users = likersJson?.optJSONArray("users") ?: JSONArray()
                for (uIdx in 0 until users.length()) {
                    val u = users.optJSONObject(uIdx) ?: continue
                    val pk = u.optString("pk").ifBlank { u.optString("id") }
                    val uname = u.optString("username")
                    if ((targetId.isNotBlank() && pk == targetId) ||
                        (targetUsername.isNotBlank() && uname.equals(targetUsername, ignoreCase = true))
                    ) {
                        addItem(
                            ActivityGatherItem(
                                uniqueKey = "liked_${post.shortcode}",
                                kind = ActivityGatherKind.LIKED_POST,
                                postUrl = post.postUrl,
                                postShortcode = post.shortcode,
                                postOwnerUsername = post.ownerUsername,
                                postThumbnailUrl = post.thumbnailUrl,
                                postCaptionSnippet = post.captionSnippet,
                                commentText = "",
                                commentId = "",
                                referenceUrl = post.postUrl,
                                timestampUtc = post.takenAtUtc,
                                sourceLabel = "اسکن زنده لایک‌های پست",
                            ),
                        )
                        break
                    }
                }
            }

            var commentCursor: Pair<String, String>? = null
            var cPage = 0
            val seenCommentCursors = HashSet<String>()
            var commentHost = "https://www.instagram.com"
            do {
                currentCoroutineContext().ensureActive()
                val suffix = buildString {
                    append("/api/v1/media/${post.mediaId}/comments/?can_support_threading=true&permalink_enabled=false")
                    if (commentCursor != null) {
                        append("&${commentCursor.first}=").append(URLEncoder.encode(commentCursor.second, "UTF-8"))
                    }
                }
                var cJson = tryGetJson("$commentHost$suffix", account, "InfoGather")
                if (cJson == null && commentHost.contains("www.")) {
                    commentHost = "https://i.instagram.com"
                    cJson = tryGetJson("$commentHost$suffix", account, "InfoGather")
                }
                if (cJson == null) break
                cPage++
                val arr = cJson.optJSONArray("comments") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val cObj = arr.optJSONObject(i) ?: continue
                    coreClient.parseCommentObject(cObj, post.postType, post.shortcode, null)?.let { rec ->
                        if ((targetId.isNotBlank() && rec.userId == targetId) ||
                            (targetUsername.isNotBlank() && rec.username.equals(targetUsername, ignoreCase = true))
                        ) {
                            addItem(
                                ActivityGatherItem(
                                    uniqueKey = "comment_${rec.itemId}",
                                    kind = ActivityGatherKind.COMMENT_MADE,
                                    postUrl = post.postUrl,
                                    postShortcode = post.shortcode,
                                    postOwnerUsername = post.ownerUsername,
                                    postThumbnailUrl = post.thumbnailUrl,
                                    postCaptionSnippet = post.captionSnippet,
                                    commentText = rec.text,
                                    commentId = rec.itemId,
                                    referenceUrl = rec.referenceUrl,
                                    timestampUtc = rec.createdAtUtc,
                                    sourceLabel = "اسکن زنده کامنت‌های پست",
                                ),
                            )
                        }
                    }
                    val children = cObj.optJSONArray("preview_child_comments") ?: JSONArray()
                    for (j in 0 until children.length()) {
                        val childObj = children.optJSONObject(j) ?: continue
                        coreClient.parseCommentObject(childObj, post.postType, post.shortcode, cObj.optString("pk"))?.let { rec ->
                            if ((targetId.isNotBlank() && rec.userId == targetId) ||
                                (targetUsername.isNotBlank() && rec.username.equals(targetUsername, ignoreCase = true))
                            ) {
                                addItem(
                                    ActivityGatherItem(
                                        uniqueKey = "comment_${rec.itemId}",
                                        kind = ActivityGatherKind.COMMENT_MADE,
                                        postUrl = post.postUrl,
                                        postShortcode = post.shortcode,
                                        postOwnerUsername = post.ownerUsername,
                                        postThumbnailUrl = post.thumbnailUrl,
                                        postCaptionSnippet = post.captionSnippet,
                                        commentText = rec.text,
                                        commentId = rec.itemId,
                                        referenceUrl = rec.referenceUrl,
                                        timestampUtc = rec.createdAtUtc,
                                        sourceLabel = "اسکن زنده پاسخ‌های پست",
                                    ),
                                )
                            }
                        }
                    }
                }
                val nMin = cJson.optString("next_min_id").takeIf { it.isNotBlank() && it != "null" }
                val nMax = cJson.optString("next_max_id").takeIf { it.isNotBlank() && it != "null" }
                commentCursor = when {
                    nMin != null && seenCommentCursors.add("min:$nMin") -> "min_id" to nMin
                    nMax != null && seenCommentCursors.add("max:$nMax") -> "max_id" to nMax
                    else -> null
                }
                if (commentCursor != null) coreClient.antiBanPause(240L, 420L, idx + cPage)
            } while (commentCursor != null && cPage < 4)

            onItemsUpdated(items.toList())
            if (idx < postList.lastIndex) {
                coreClient.antiBanPause(300L, 560L, idx + 1)
            }
        }

        AppLogger.success(
            "InfoGather",
            "جمع‌آوری اطلاعات @$targetUsername پایان یافت",
            "likes=$foundLikes | comments=$foundComments | scanned=$totalPosts",
        )

        ActivityGatherReport(
            targetProfile = targetProfile,
            isOwnAccount = isOwnAccount,
            scannedPostsCount = totalPosts,
            items = items.sortedByDescending { it.timestampUtc },
        )
    }

    /**
     * Bulk Post Links × Target User Comment Finder (#7):
     * Resolves target user (by username / profile URL / numeric ID) and scans each provided post's
     * live comments, child replies, local DB cache, and optionally post likes for activity by target.
     */
    suspend fun searchTargetUserInBulkPosts(
        postUrls: List<ParsedInstagramUrl>,
        targetInput: String,
        knownUsernameHint: String = "",
        includePostLikes: Boolean = false,
        savedRecordsByShortcode: Map<String, List<ExtractedRecord>> = emptyMap(),
        account: InstagramAccount,
        onItemUpdated: (BulkPostScanItemResult) -> Unit,
    ): Pair<InstagramProfileInfo, List<BulkPostScanItemResult>> = withContext(Dispatchers.IO) {
        coreClient.ensureNetworkTunnelReady()
        val parsedTarget = InstagramUrlParser.parseProfileInput(targetInput)
            ?: throw InstagramApiException("شناسه، نام کاربری یا لینک پروفایل کاربر هدف معتبر نیست.")

        val resolvedProfile = runCatching {
            fetchUserProfile(targetInput, account, knownUsernameHint)
        }.getOrElse { err ->
            if (err is InstagramSessionExpiredException) throw err
            when (parsedTarget) {
                is ProfileLookupTarget.ByUserId -> InstagramProfileInfo(
                    userId = parsedTarget.userId,
                    username = knownUsernameHint.ifBlank { "user_${parsedTarget.userId}" },
                    fullName = "",
                    biography = "",
                    externalUrl = "",
                    bioLinks = emptyList(),
                    publicPhone = "",
                    publicEmail = "",
                    categoryName = "",
                    followerCount = 0,
                    followingCount = 0,
                    postCount = 0,
                    isPrivate = false,
                    isVerified = false,
                    isBusiness = false,
                    profilePicUrlHd = "",
                    dateJoinedLabel = "",
                )
                is ProfileLookupTarget.ByUsername -> InstagramProfileInfo(
                    userId = "",
                    username = parsedTarget.username,
                    fullName = "",
                    biography = "",
                    externalUrl = "",
                    bioLinks = emptyList(),
                    publicPhone = "",
                    publicEmail = "",
                    categoryName = "",
                    followerCount = 0,
                    followingCount = 0,
                    postCount = 0,
                    isPrivate = false,
                    isVerified = false,
                    isBusiness = false,
                    profilePicUrlHd = "",
                    dateJoinedLabel = "",
                )
            }
        }

        val targetUid = resolvedProfile.userId.trim()
        val targetUname = resolvedProfile.username
            .takeUnless { targetUid.isNotBlank() && it == "user_$targetUid" }
            .orEmpty()
            .trim()
            .lowercase()

        fun matchesTarget(uid: String, uname: String): Boolean {
            val uidMatch = targetUid.isNotBlank() && uid.trim() == targetUid
            val unameMatch = targetUname.isNotBlank() && uname.trim().equals(targetUname, ignoreCase = true)
            return uidMatch || unameMatch
        }

        AppLogger.info(
            "BulkSearch",
            "شروع جستجوی کامنت کاربر در ${postUrls.size} لینک پست",
            "target=@${targetUname.ifBlank { targetUid }}",
        )

        val finalResults = mutableListOf<BulkPostScanItemResult>()
        postUrls.forEachIndexed { idx, parsed ->
            currentCoroutineContext().ensureActive()
            val baseItem = BulkPostScanItemResult(
                postUrl = parsed.canonicalPostUrl,
                shortcode = parsed.shortcode,
                postType = parsed.postType,
                status = BulkPostScanStatus.SCANNING,
            )
            onItemUpdated(baseItem)

            try {
                val meta = runCatching { coreClient.fetchPostMetadata(parsed, account) }.getOrNull()
                val mediaId = meta?.mediaId?.ifBlank { parsed.mediaId } ?: parsed.mediaId
                val postOwner = meta?.ownerUsername.orEmpty()

                val matchesByKey = LinkedHashMap<String, BulkPostCommentMatch>()
                fun addMatch(match: BulkPostCommentMatch) {
                    matchesByKey.putIfAbsent(match.uniqueKey, match)
                }

                // 1. Check cached DB records for this post shortcode first
                savedRecordsByShortcode[parsed.shortcode].orEmpty().forEach { rec ->
                    if (matchesTarget(rec.userId, rec.username)) {
                        when (rec.kind) {
                            ExtractedItemKind.COMMENT, ExtractedItemKind.REPLY -> addMatch(
                                BulkPostCommentMatch(
                                    uniqueKey = "c_${rec.itemId}",
                                    isReply = rec.kind == ExtractedItemKind.REPLY,
                                    commentId = rec.itemId,
                                    parentCommentId = rec.parentCommentId,
                                    username = rec.username,
                                    userId = rec.userId,
                                    text = rec.text,
                                    createdAtUtc = rec.createdAtUtc,
                                    likeCount = rec.likeCount,
                                    referenceUrl = rec.referenceUrl,
                                ),
                            )
                            ExtractedItemKind.POST_LIKE -> if (includePostLikes) {
                                addMatch(
                                    BulkPostCommentMatch(
                                        uniqueKey = "plike_${parsed.shortcode}",
                                        isReply = false,
                                        isPostLike = true,
                                        commentId = "",
                                        username = rec.username,
                                        userId = rec.userId,
                                        text = "این پست را لایک کرده است",
                                        createdAtUtc = rec.createdAtUtc,
                                        likeCount = 0,
                                        referenceUrl = parsed.canonicalPostUrl,
                                    ),
                                )
                            }
                            ExtractedItemKind.COMMENT_LIKE -> Unit
                        }
                    }
                }

                // 2. Fetch live comments + nested child replies
                var scannedCount = 0
                var cursor: Pair<String, String>? = null
                var page = 0
                val seenCursors = HashSet<String>()
                var host = "https://www.instagram.com"
                val parentsNeedingChildFetch = mutableListOf<String>()

                do {
                    currentCoroutineContext().ensureActive()
                    val suffix = buildString {
                        append("/api/v1/media/$mediaId/comments/?can_support_threading=true&permalink_enabled=false")
                        if (cursor != null) {
                            append("&${cursor.first}=").append(URLEncoder.encode(cursor.second, "UTF-8"))
                        }
                    }
                    var cJson = tryGetJson("$host$suffix", account, "BulkSearch")
                    if (cJson == null && host.contains("www.")) {
                        host = "https://i.instagram.com"
                        cJson = tryGetJson("$host$suffix", account, "BulkSearch")
                    }
                    if (cJson == null) break
                    page++
                    val arr = cJson.optJSONArray("comments") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val cObj = arr.optJSONObject(i) ?: continue
                        scannedCount++
                        val parentRec = coreClient.parseCommentObject(cObj, parsed.postType, parsed.shortcode, null)
                        if (parentRec != null) {
                            if (matchesTarget(parentRec.userId, parentRec.username)) {
                                addMatch(
                                    BulkPostCommentMatch(
                                        uniqueKey = "c_${parentRec.itemId}",
                                        isReply = false,
                                        commentId = parentRec.itemId,
                                        username = parentRec.username,
                                        userId = parentRec.userId,
                                        text = parentRec.text,
                                        createdAtUtc = parentRec.createdAtUtc,
                                        likeCount = parentRec.likeCount,
                                        referenceUrl = parentRec.referenceUrl,
                                    ),
                                )
                            }
                            val previewChildren = cObj.optJSONArray("preview_child_comments") ?: JSONArray()
                            for (j in 0 until previewChildren.length()) {
                                val childObj = previewChildren.optJSONObject(j) ?: continue
                                scannedCount++
                                coreClient.parseCommentObject(childObj, parsed.postType, parsed.shortcode, parentRec.itemId)?.let { ch ->
                                    if (matchesTarget(ch.userId, ch.username)) {
                                        addMatch(
                                            BulkPostCommentMatch(
                                                uniqueKey = "c_${ch.itemId}",
                                                isReply = true,
                                                commentId = ch.itemId,
                                                parentCommentId = parentRec.itemId,
                                                username = ch.username,
                                                userId = ch.userId,
                                                text = ch.text,
                                                createdAtUtc = ch.createdAtUtc,
                                                likeCount = ch.likeCount,
                                                referenceUrl = ch.referenceUrl,
                                            ),
                                        )
                                    }
                                }
                            }
                            if (parentRec.replyCount > previewChildren.length() && parentsNeedingChildFetch.size < 25) {
                                parentsNeedingChildFetch.add(parentRec.itemId)
                            }
                        }
                    }

                    val nMin = cJson.optString("next_min_id").takeIf { it.isNotBlank() && it != "null" }
                    val nMax = cJson.optString("next_max_id").takeIf { it.isNotBlank() && it != "null" }
                    cursor = when {
                        nMin != null && seenCursors.add("min:$nMin") -> "min_id" to nMin
                        nMax != null && seenCursors.add("max:$nMax") -> "max_id" to nMax
                        else -> null
                    }
                    if (cursor != null) coreClient.antiBanPause(220L, 420L, idx + page)
                } while (cursor != null && page < 12)

                // Fetch nested child replies for parents with unshown replies
                for (parentId in parentsNeedingChildFetch) {
                    currentCoroutineContext().ensureActive()
                    val childResp = tryGetJson(
                        "https://www.instagram.com/api/v1/media/$mediaId/comments/$parentId/child_comments/",
                        account,
                        "BulkSearch",
                    ) ?: tryGetJson(
                        "https://i.instagram.com/api/v1/media/$mediaId/comments/$parentId/child_comments/",
                        account,
                        "BulkSearch",
                    )
                    val childArr = childResp?.optJSONArray("child_comments") ?: JSONArray()
                    for (j in 0 until childArr.length()) {
                        val cObj = childArr.optJSONObject(j) ?: continue
                        scannedCount++
                        coreClient.parseCommentObject(cObj, parsed.postType, parsed.shortcode, parentId)?.let { ch ->
                            if (matchesTarget(ch.userId, ch.username)) {
                                addMatch(
                                    BulkPostCommentMatch(
                                        uniqueKey = "c_${ch.itemId}",
                                        isReply = true,
                                        commentId = ch.itemId,
                                        parentCommentId = parentId,
                                        username = ch.username,
                                        userId = ch.userId,
                                        text = ch.text,
                                        createdAtUtc = ch.createdAtUtc,
                                        likeCount = ch.likeCount,
                                        referenceUrl = ch.referenceUrl,
                                    ),
                                )
                            }
                        }
                    }
                }

                // 3. Optional Post Likes check
                if (includePostLikes && !matchesByKey.containsKey("plike_${parsed.shortcode}")) {
                    val likersJson = tryGetJson(
                        "https://www.instagram.com/api/v1/media/$mediaId/likers/",
                        account,
                        "BulkSearch",
                    ) ?: tryGetJson(
                        "https://i.instagram.com/api/v1/media/$mediaId/likers/",
                        account,
                        "BulkSearch",
                    )
                    val usersArr = likersJson?.optJSONArray("users") ?: JSONArray()
                    for (uIdx in 0 until usersArr.length()) {
                        val uObj = usersArr.optJSONObject(uIdx) ?: continue
                        val uPk = uObj.optString("pk").ifBlank { uObj.optString("id") }
                        val uName = uObj.optString("username")
                        if (matchesTarget(uPk, uName)) {
                            addMatch(
                                BulkPostCommentMatch(
                                    uniqueKey = "plike_${parsed.shortcode}",
                                    isReply = false,
                                    isPostLike = true,
                                    commentId = "",
                                    username = uName.ifBlank { targetUname },
                                    userId = uPk.ifBlank { targetUid },
                                    text = "این پست را لایک کرده است",
                                    createdAtUtc = meta?.takenAtUtc ?: 0L,
                                    likeCount = 0,
                                    referenceUrl = parsed.canonicalPostUrl,
                                ),
                            )
                            break
                        }
                    }
                }

                val matchList = matchesByKey.values.toList()
                val doneItem = baseItem.copy(
                    status = if (matchList.isNotEmpty()) BulkPostScanStatus.MATCHED else BulkPostScanStatus.NOT_FOUND,
                    postOwnerUsername = postOwner,
                    scannedCommentCount = scannedCount,
                    matches = matchList,
                )
                onItemUpdated(doneItem)
                finalResults.add(doneItem)
            } catch (e: CancellationException) {
                throw e
            } catch (e: InstagramSessionExpiredException) {
                throw e
            } catch (e: Exception) {
                val errItem = baseItem.copy(
                    status = BulkPostScanStatus.ERROR,
                    errorMessage = e.message ?: "خطا در بررسی پست",
                )
                onItemUpdated(errItem)
                finalResults.add(errItem)
            }

            if (idx < postUrls.lastIndex) {
                coreClient.antiBanPause(320L, 620L, idx + 1)
            }
        }

        AppLogger.success(
            "BulkSearch",
            "جستجوی دسته‌جمعی پایان یافت",
            "posts=${finalResults.size} | matchedPosts=${finalResults.count { it.status == BulkPostScanStatus.MATCHED }}",
        )
        resolvedProfile to finalResults
    }

    suspend fun sendTelegramMessage(
        botToken: String,
        chatId: String,
        text: String,
    ) = withContext(Dispatchers.IO) {
        coreClient.ensureNetworkTunnelReady()
        val rawToken = InstagramProfileTextParser.normalizeDigits(botToken).trim()
        val cleanToken = if (rawToken.startsWith("bot", ignoreCase = true) && rawToken.drop(3).contains(":")) {
            rawToken.substring(3).trim()
        } else {
            rawToken
        }
        val cleanChatId = InstagramProfileTextParser.normalizeDigits(chatId).trim()
        if (cleanToken.isBlank() || cleanChatId.isBlank()) {
            throw InstagramApiException("توکن ربات تلگرام یا آیدی عددی ادمین وارد نشده است.")
        }
        if (!cleanToken.contains(":")) {
            throw InstagramApiException("فرمت توکن ربات تلگرام معتبر نیست (باید شامل : باشد، مانند 123456:AAH...).")
        }
        val chunks = if (text.length <= 4000) listOf(text) else text.chunked(3900)
        for ((index, chunk) in chunks.withIndex()) {
            val payload = JSONObject().apply {
                put("chat_id", cleanChatId)
                put("text", chunk)
                put("disable_web_page_preview", false)
            }.toString()

            val request = Request.Builder()
                .url("https://api.telegram.org/bot$cleanToken/sendMessage")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val resp = try {
                coreClient.client.newCall(request).execute()
            } catch (e: IOException) {
                AppLogger.error("Telegram", "خطای اتصال به سرور تلگرام", e.localizedMessage.orEmpty())
                throw InstagramApiException("خطا در ارتباط با سرور تلگرام: ${e.localizedMessage ?: "اتصال شبکه یا فیلترشکن را بررسی کنید"}")
            }
            resp.use { r ->
                val body = r.body?.string().orEmpty()
                val ok = runCatching { JSONObject(body).optBoolean("ok", false) }.getOrDefault(false)
                if (!r.isSuccessful || !ok) {
                    val desc = runCatching { JSONObject(body).optString("description") }.getOrDefault("")
                    val hintFa = when {
                        r.code == 401 || r.code == 404 || desc.contains("Not Found", true) || desc.contains("Unauthorized", true) ->
                            "توکن ربات تلگرام اشتباه است یا منقضی شده."
                        desc.contains("chat not found", true) ->
                            "چت یا کاربر یافت نشد! ابتدا در تلگرام به ربات خود پیام /start بفرستید (یا اگر کانال است ربات را ادمین کنید) و آیدی عددی را صحیح وارد نمایید."
                        desc.contains("blocked", true) ->
                            "ربات توسط کاربر در تلگرام بلاک شده است."
                        desc.contains("not enough rights", true) ->
                            "ربات دسترسی ارسال پیام در این گروه/کانال را ندارد."
                        else -> desc.ifBlank { "توکن یا آیدی عددی ادمین را بررسی کنید." }
                    }
                    AppLogger.error("Telegram", "ارسال پیام تلگرام ناموفق (HTTP ${r.code})", "desc=$desc | body=$body")
                    throw InstagramApiException("ارسال به تلگرام ناموفق بود (کد ${r.code}): $hintFa")
                }
            }
            if (index < chunks.lastIndex) {
                kotlinx.coroutines.delay(400L)
            }
        }
        AppLogger.success("Telegram", "پیام به ربات تلگرام ارسال شد", "chatId=$cleanChatId | parts=${chunks.size}")
    }
}
