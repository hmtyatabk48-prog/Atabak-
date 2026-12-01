package com.example.data.remote

import com.example.domain.model.ActivityGatherItem
import com.example.domain.model.ActivityGatherKind
import com.example.domain.model.ActivityGatherReport
import com.example.domain.model.BioLinkItem
import com.example.domain.model.HashtagPost
import com.example.domain.model.InstagramAccount
import com.example.domain.model.InstagramProfileInfo
import com.example.domain.model.ParsedInstagramUrl
import com.example.util.AppLogger
import com.example.util.InstagramUrlParser
import com.example.util.ProfileLookupTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val sharedPosts: List<DmSharedPostMessage>,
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

    private suspend fun tryGetJson(
        url: String,
        account: InstagramAccount,
        tag: String = "API",
        diagnostics: MutableList<String>? = null,
    ): JSONObject? {
        return try {
            coreClient.executeJsonGet(url, account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val shortUrl = url.removePrefix("https://").take(95)
            val errMsg = e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            diagnostics?.add("$shortUrl -> $errMsg")
            AppLogger.warn(tag, "عدم موفقیت اندپوینت؛ تلاش با مسیر بعدی", "$shortUrl | $errMsg")
            null
        }
    }

    private suspend fun tryPostForm(
        url: String,
        formParams: Map<String, String>,
        account: InstagramAccount,
        referer: String = "https://www.instagram.com/",
        tag: String = "API-POST",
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
    ): InstagramProfileInfo = withContext(Dispatchers.IO) {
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

        fun absorbWebUser(u: JSONObject) {
            if (userId.isBlank()) userId = u.optString("id").ifBlank { u.optString("pk") }
            if (username.isBlank()) username = u.optString("username")
            if (fullName.isBlank()) fullName = u.optString("full_name")
            if (biography.isBlank()) biography = u.optString("biography")
            if (externalUrl.isBlank()) externalUrl = u.optString("external_url")
            if (categoryName.isBlank()) categoryName = u.optString("category_name").ifBlank { u.optString("category") }
            if (publicEmail.isBlank()) publicEmail = u.optString("business_email").ifBlank { u.optString("public_email") }
            if (publicPhone.isBlank()) {
                publicPhone = u.optString("business_phone_number")
                    .ifBlank { u.optString("public_phone_number") }
                    .ifBlank { u.optString("contact_phone_number") }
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

            val hdObjUrl = u.optJSONObject("hd_profile_pic_url_info")?.optString("url").orEmpty()
            val bestPic = u.optString("profile_pic_url_hd")
                .ifBlank { hdObjUrl }
                .ifBlank { u.optString("profile_pic_url") }
            if (picHd.isBlank() && bestPic.isNotBlank()) picHd = bestPic

            val linksArr = u.optJSONArray("bio_links")
            if (linksArr != null && bioLinks.isEmpty()) {
                for (i in 0 until linksArr.length()) {
                    val linkObj = linksArr.optJSONObject(i) ?: continue
                    val url = linkObj.optString("url").trim()
                    if (url.isNotBlank()) {
                        bioLinks.add(
                            BioLinkItem(
                                title = linkObj.optString("title").ifBlank { url },
                                url = url,
                            ),
                        )
                    }
                }
            }
        }

        suspend fun enrichFromUserId(uid: String): Boolean {
            if (uid.isBlank()) return false
            val infoUrls = listOf(
                "https://www.instagram.com/api/v1/users/$uid/info/",
                "https://i.instagram.com/api/v1/users/$uid/info/",
            )
            for (url in infoUrls) {
                val u = tryGetJson(url, account, "Profile", attemptErrors)?.optJSONObject("user")
                if (u != null) {
                    absorbWebUser(u)
                    AppLogger.success("Profile", "اطلاعات پایه از users/$uid/info دریافت شد")
                    return true
                }
            }
            return false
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

        fun parseCompactHumanCount(rawCount: String): Int {
            val clean = rawCount.trim().replace(",", "").uppercase()
            val num = clean.trimEnd('K', 'M', 'B').toDoubleOrNull() ?: return 0
            return when {
                clean.endsWith("B") -> (num * 1_000_000_000).toInt()
                clean.endsWith("M") -> (num * 1_000_000).toInt()
                clean.endsWith("K") -> (num * 1_000).toInt()
                else -> num.toInt()
            }
        }

        fun walkJsonForMatchingUser(node: Any?, targetLower: String, depth: Int = 0) {
            if (node == null || depth > 28) return
            when (node) {
                is JSONObject -> {
                    val u = node.optString("username")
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

        when (target) {
            is ProfileLookupTarget.ByUserId -> {
                userId = target.userId
                val fetchedFromId = enrichFromUserId(userId)
                if (username.isNotBlank()) {
                    enrichFromWebProfile(username)
                }
                if (!fetchedFromId && username.isBlank()) {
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

                // 1. web_profile_info (www + i + __a=1)
                enrichFromWebProfile(username)

                // 2. usernameinfo (www + i)
                if (userId.isBlank() || (followers == 0 && biography.isBlank())) {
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

                // 3. topsearch & users/search exact username match -> resolves numeric userId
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
                            if (candidate.optString("username").equals(username, ignoreCase = true)) {
                                absorbWebUser(candidate)
                                break
                            }
                        }
                        if (userId.isNotBlank()) break
                    }
                }

                // 4. WebView / HTML profile page fallback -> SSR JSON script blocks, numeric userId & meta tags
                if (userId.isBlank() || followers == 0 || fullName.isBlank()) {
                    val snap = runCatching {
                        coreClient.fetchHtmlSnapshotWithFallback("https://www.instagram.com/$enc/", account)
                    }.getOrNull()

                    if (snap != null) {
                        snap.jsonScripts.forEach { rawJson ->
                            if (rawJson.contains(username, ignoreCase = true) ||
                                rawJson.contains("edge_followed_by", ignoreCase = true) ||
                                rawJson.contains("profile_pic_url", ignoreCase = true)
                            ) {
                                val parsed = runCatching { JSONTokener(rawJson).nextValue() }.getOrNull()
                                walkJsonForMatchingUser(parsed, username)
                            }
                        }

                        val joinedScripts = snap.jsonScripts.joinToString("\n")
                        if (userId.isBlank() && joinedScripts.isNotBlank()) {
                            val escapedName = Regex.escape(username)
                            val uidMatch = Regex("profilePage_(\\d+)").find(joinedScripts)?.groupValues?.getOrNull(1)
                                ?: Regex("\"profile_id\"\\s*:\\s*\"(\\d+)\"").find(joinedScripts)?.groupValues?.getOrNull(1)
                                ?: Regex("\"target_id\"\\s*:\\s*\"(\\d+)\"").find(joinedScripts)?.groupValues?.getOrNull(1)
                                ?: Regex("\"user_id\"\\s*:\\s*\"(\\d+)\"").find(joinedScripts)?.groupValues?.getOrNull(1)
                                ?: Regex("\"(?:pk|id)\"\\s*:\\s*\"(\\d{4,20})\"\\s*,\\s*\"username\"\\s*:\\s*\"$escapedName\"", RegexOption.IGNORE_CASE)
                                    .find(joinedScripts)?.groupValues?.getOrNull(1)
                                ?: Regex("\"username\"\\s*:\\s*\"$escapedName\"[^}]{0,260}\"(?:pk|id)\"\\s*:\\s*\"(\\d{4,20})\"", RegexOption.IGNORE_CASE)
                                    .find(joinedScripts)?.groupValues?.getOrNull(1)
                                ?: Regex("\"id\"\\s*:\\s*\"(\\d{4,20})\"\\s*,\\s*\"is_business").find(joinedScripts)?.groupValues?.getOrNull(1)
                            if (!uidMatch.isNullOrBlank()) {
                                userId = uidMatch
                            }
                        }

                        if (fullName.isBlank() && snap.ogTitle.contains("(@")) {
                            fullName = snap.ogTitle.substringBefore("(@").trim()
                        } else if (fullName.isBlank() && snap.title.contains("(@")) {
                            fullName = snap.title.substringBefore("(@").trim()
                        }
                        if (picHd.isBlank() && snap.ogImage.isNotBlank()) {
                            picHd = snap.ogImage
                        }
                        if (followers == 0 && following == 0 && posts == 0) {
                            val descMeta = snap.description.ifBlank { snap.ogDescription }
                            Regex("([\\d.,]+[KMBkmb]?)\\s+Followers", RegexOption.IGNORE_CASE)
                                .find(descMeta)?.groupValues?.getOrNull(1)?.let { followers = parseCompactHumanCount(it) }
                            Regex("([\\d.,]+[KMBkmb]?)\\s+Following", RegexOption.IGNORE_CASE)
                                .find(descMeta)?.groupValues?.getOrNull(1)?.let { following = parseCompactHumanCount(it) }
                            Regex("([\\d.,]+[KMBkmb]?)\\s+Posts", RegexOption.IGNORE_CASE)
                                .find(descMeta)?.groupValues?.getOrNull(1)?.let { posts = parseCompactHumanCount(it) }
                        }
                    }
                }

                // 5. Enrich full details by numeric userId once resolved
                if (userId.isNotBlank()) {
                    enrichFromUserId(userId)
                }

                if (userId.isBlank() && fullName.isBlank() && picHd.isBlank() && followers == 0 && !isPrivate) {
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

        val aboutInfo = if (userId.isNotBlank()) {
            fetchAboutAccountDetails(userId, account)
        } else {
            AboutAccountDetails()
        }

        AppLogger.success(
            "Profile",
            "اطلاعات @$username استخراج شد",
            "id=$userId | followers=$followers | private=$isPrivate",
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
        val dateJoinedLabel: String = "توسط اینستاگرام نمایش داده نشده",
        val formerUsernamesCountLabel: String = "توسط اینستاگرام نمایش داده نشده",
        val accountCountryLabel: String = "",
    )

    private suspend fun fetchAboutAccountDetails(
        userId: String,
        account: InstagramAccount,
    ): AboutAccountDetails {
        val rawPayloads = mutableListOf<String>()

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
            "https://www.instagram.com/api/v1/bloks/apps/com.bloks.www.ig.about_this_account/",
            "https://i.instagram.com/api/v1/bloks/apps/com.bloks.www.ig.about_this_account/",
        )
        for (bloksUrl in bloksUrls) {
            val bloksResult = tryPostForm(
                url = bloksUrl,
                formParams = mapOf(
                    "referer_type" to "ProfileMore",
                    "target_user_id" to userId,
                ),
                account = account,
                tag = "ProfileAbout",
            )
            if (bloksResult != null && bloksResult.first in 200..299 && bloksResult.second.isNotBlank()) {
                rawPayloads.add(bloksResult.second)
                break
            }
        }

        if (rawPayloads.isEmpty()) return AboutAccountDetails()

        var dateJoined = "توسط اینستاگرام نمایش داده نشده"
        var formerCount = "توسط اینستاگرام نمایش داده نشده"
        var country = ""

        val monthYearRegex = Regex(
            "(?:January|February|March|April|May|June|July|August|September|October|November|December)\\s+20\\d{2}",
            RegexOption.IGNORE_CASE,
        )

        for (raw in rawPayloads) {
            val normalized = raw
                .replace("\\\"", "\"")
                .replace("\\\\/", "/")
                .replace("\\/", "/")

            if (dateJoined == "توسط اینستاگرام نمایش داده نشده") {
                val directDate = Regex("\"(?:date_joined|joined_date|created_at_str)\"\\s*:\\s*\"([^\"]+)\"")
                    .find(normalized)?.groupValues?.getOrNull(1)
                if (!directDate.isNullOrBlank()) {
                    dateJoined = directDate
                } else {
                    val anchor = normalized.indexOf("Date joined", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("date_joined", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("Joined", ignoreCase = true)
                    if (anchor >= 0) {
                        val window = normalized.substring(anchor, minOf(normalized.length, anchor + 500))
                        monthYearRegex.find(window)?.value?.let { dateJoined = it }
                            ?: Regex("\\b20\\d{2}\\b").find(window)?.value?.let { dateJoined = it }
                    } else {
                        monthYearRegex.find(normalized)?.value?.let { dateJoined = it }
                    }
                }
            }

            if (formerCount == "توسط اینستاگرام نمایش داده نشده") {
                val directNum = Regex("\"(?:former_usernames_count|number_of_previous_usernames|previous_usernames_count)\"\\s*:\\s*\"?(\\d+)\"?")
                    .find(normalized)?.groupValues?.getOrNull(1)
                if (!directNum.isNullOrBlank()) {
                    formerCount = "$directNum بار"
                } else {
                    val anchor = normalized.indexOf("Former usernames", ignoreCase = true).takeIf { it >= 0 }
                        ?: normalized.indexOf("former_usernames", ignoreCase = true)
                    if (anchor >= 0) {
                        val window = normalized.substring(anchor, minOf(normalized.length, anchor + 450))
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
                val directCountry = Regex("\"(?:account_based_in|country|location)\"\\s*:\\s*\"([^\"]{2,40})\"")
                    .find(normalized)?.groupValues?.getOrNull(1)
                if (!directCountry.isNullOrBlank() && !directCountry.equals("null", true)) {
                    country = directCountry
                }
            }
        }

        return AboutAccountDetails(
            dateJoinedLabel = dateJoined,
            formerUsernamesCountLabel = formerCount,
            accountCountryLabel = country,
        )
    }

    suspend fun sendDirectMessageToUser(
        targetUserId: String,
        messageText: String,
        account: InstagramAccount,
    ): DmSendResult = withContext(Dispatchers.IO) {
        AppLogger.info("DM", "تلاش برای ارسال کد تأیید به دایرکت کاربر", "targetUserId=$targetUserId")
        val endpoints = listOf(
            "https://www.instagram.com/api/v1/direct_v2/threads/broadcast/text/",
            "https://i.instagram.com/api/v1/direct_v2/threads/broadcast/text/",
        )
        var lastCode = 0
        var lastErrMsg = ""

        for (endpoint in endpoints) {
            val mutationToken = UUID.randomUUID().toString()
            val res = tryPostForm(
                url = endpoint,
                formParams = mapOf(
                    "action" to "send_item",
                    "client_context" to mutationToken,
                    "mutation_token" to mutationToken,
                    "recipient_users" to "[[$targetUserId]]",
                    "text" to messageText,
                ),
                account = account,
                referer = "https://www.instagram.com/direct/inbox/",
                tag = "DM",
            ) ?: continue

            val (code, body) = res
            lastCode = code
            if (code in 200..299) {
                val json = runCatching { JSONObject(body) }.getOrNull()
                val status = json?.optString("status").orEmpty()
                val threadId = json?.optJSONObject("payload")?.optString("thread_id").orEmpty()
                    .ifBlank { json?.optString("thread_id").orEmpty() }
                if (status == "ok" || threadId.isNotBlank()) {
                    AppLogger.success("DM", "کد تأیید در دایرکت ارسال شد", "targetUserId=$targetUserId | thread=$threadId")
                    return@withContext DmSendResult(
                        sent = true,
                        threadId = threadId,
                        noteFa = "کد تأیید با موفقیت به دایرکت ارسال شد.",
                    )
                }
            }
            lastErrMsg = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
        }

        AppLogger.warn(
            "DM",
            "ارسال خودکار دایرکت انجام نشد (کد $lastCode)",
            lastErrMsg.ifBlank { "fallback to manual copy" },
        )
        DmSendResult(
            sent = false,
            threadId = "",
            noteFa = lastErrMsg.ifBlank {
                "ارسال خودکار دایرکت محدود شد (کد $lastCode). حساب ثبت شد؛ کد را کپی و در پیوی ارسال کنید."
            },
        )
    }

    suspend fun scanDmInbox(
        account: InstagramAccount,
    ): DmInboxScanResult = withContext(Dispatchers.IO) {
        AppLogger.info("DM", "اسکن صندوق پیام‌های دایرکت @${account.username}")
        val inboxUrls = listOf(
            "https://www.instagram.com/api/v1/direct_v2/inbox/?persistentBadging=true&folder=&limit=25&thread_message_limit=20",
            "https://i.instagram.com/api/v1/direct_v2/inbox/?persistentBadging=true&folder=&limit=25&thread_message_limit=20",
        )
        val diagnostics = mutableListOf<String>()
        var json: JSONObject? = null
        for (url in inboxUrls) {
            json = tryGetJson(url, account, "DM", diagnostics)
            if (json != null) break
        }
        if (json == null) {
            if (!coreClient.isSessionActuallyValid(account)) {
                throw InstagramSessionExpiredException(
                    "نشست حساب اینستاگرام منقضی شده است. لطفاً دوباره متصل شوید.",
                )
            }
            AppLogger.error("DM", "خواندن صندوق دایرکت ناموفق بود", diagnostics.joinToString(" || "))
            throw InstagramApiException("خواندن صندوق دایرکت ناموفق بود. جزئیات در بخش لاگر ثبت شد.")
        }

        val threads = json.optJSONObject("inbox")?.optJSONArray("threads") ?: JSONArray()
        val textMap = mutableMapOf<String, MutableList<String>>()
        val threadUsersMap = mutableMapOf<String, Set<String>>()
        val sharedPosts = mutableListOf<DmSharedPostMessage>()

        for (i in 0 until threads.length()) {
            val thread = threads.optJSONObject(i) ?: continue
            val threadId = thread.optString("thread_id")
            val usersArr = thread.optJSONArray("users") ?: JSONArray()
            val userMap = mutableMapOf<String, String>()
            for (uIdx in 0 until usersArr.length()) {
                val u = usersArr.optJSONObject(uIdx) ?: continue
                val pk = u.optString("pk").ifBlank { u.optString("id") }
                val uname = u.optString("username")
                if (pk.isNotBlank() && uname.isNotBlank()) {
                    userMap[pk] = uname.lowercase()
                }
            }
            threadUsersMap[threadId] = userMap.keys.toSet()

            val itemsArr = thread.optJSONArray("items") ?: JSONArray()
            val texts = textMap.getOrPut(threadId) { mutableListOf() }
            for (j in 0 until itemsArr.length()) {
                val item = itemsArr.optJSONObject(j) ?: continue
                val itemId = item.optString("item_id").ifBlank { continue }
                val senderId = item.optString("user_id")
                val senderUsername = userMap[senderId].orEmpty()
                val ts = item.optLong("timestamp", 0L)

                val msgText = item.optString("text")
                if (msgText.isNotBlank()) {
                    texts.add(msgText)
                    InstagramUrlParser.extractPostUrlsFromText(msgText).forEach { parsed ->
                        sharedPosts.add(
                            DmSharedPostMessage(
                                dmItemId = itemId,
                                threadId = threadId,
                                senderUserId = senderId,
                                senderUsername = senderUsername,
                                parsedUrl = parsed,
                                textSnippet = msgText.take(60),
                                timestampMicros = ts,
                            ),
                        )
                    }
                }

                val mediaObj = item.optJSONObject("media_share")
                    ?: item.optJSONObject("clip")?.optJSONObject("clip")
                    ?: item.optJSONObject("felix_share")?.optJSONObject("video")
                if (mediaObj != null) {
                    val code = mediaObj.optString("code")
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
                                        textSnippet = mediaObj.optJSONObject("caption")?.optString("text").orEmpty().take(60),
                                        timestampMicros = ts,
                                    ),
                                )
                            }
                    }
                }

                val xmaTarget = item.optJSONArray("xma_media_share")
                    ?.optJSONObject(0)
                    ?.optString("target_url")
                    .orEmpty()
                if (xmaTarget.isNotBlank()) {
                    InstagramUrlParser.parsePostOrCommentUrl(xmaTarget)?.let { parsed ->
                        sharedPosts.add(
                            DmSharedPostMessage(
                                dmItemId = itemId,
                                threadId = threadId,
                                senderUserId = senderId,
                                senderUsername = senderUsername,
                                parsedUrl = parsed,
                                textSnippet = xmaTarget,
                                timestampMicros = ts,
                            ),
                        )
                    }
                }
            }
        }

        AppLogger.success("DM", "اسکن صندوق دایرکت کامل شد", "${threads.length()} گفتگو • ${sharedPosts.size} پست ارسالی")
        DmInboxScanResult(
            threadMessagesByThreadId = textMap,
            threadUsersByThreadId = threadUsersMap,
            sharedPosts = sharedPosts.distinctBy { "${it.dmItemId}_${it.parsedUrl.shortcode}" },
        )
    }

    suspend fun fetchHashtagPosts(
        rawTag: String,
        account: InstagramAccount,
    ): List<HashtagPost> = withContext(Dispatchers.IO) {
        val cleanTag = InstagramUrlParser.normalizeHashtag(rawTag)
        if (cleanTag.isBlank()) {
            throw InstagramApiException("نام هشتگ معتبر نیست.")
        }
        AppLogger.info("Hashtag", "شروع جستجوی پست‌های هشتگ #$cleanTag")
        val diagnostics = mutableListOf<String>()
        val encodedTag = URLEncoder.encode(cleanTag, "UTF-8")
        val encodedHashQuery = URLEncoder.encode("#$cleanTag", "UTF-8")
        val nowMillis = System.currentTimeMillis()
        val collected = LinkedHashMap<String, HashtagPost>()

        val validShortcodeRegex = Regex("^[A-Za-z0-9_-]{6,32}$")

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
                        node.has("image_versions2") ||
                        node.has("caption") ||
                        node.has("taken_at") ||
                        node.has("taken_at_timestamp") ||
                        node.has("like_count") ||
                        node.has("comment_count") ||
                        node.has("user") ||
                        node.has("owner") ||
                        node.has("thumbnail_src") ||
                        node.has("carousel_media")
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

        val gqlTagVars = URLEncoder.encode(
            JSONObject().apply {
                put("tag_name", cleanTag)
                put("first", 24)
            }.toString(),
            "UTF-8",
        )
        val getUrls = listOf(
            "https://www.instagram.com/api/v1/tags/web_info/?tag_name=$encodedTag",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?enable_metadata=true&query=$encodedHashQuery&search_surface=web_top_search",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?enable_metadata=true&query=$encodedHashQuery",
            "https://www.instagram.com/api/v1/fbsearch/web/top_serp/?query=$encodedTag",
            "https://www.instagram.com/api/v1/feed/tag/$encodedTag/",
            "https://i.instagram.com/api/v1/feed/tag/$encodedTag/",
            "https://i.instagram.com/api/v1/tags/$encodedTag/sections/",
            "https://www.instagram.com/explore/tags/$encodedTag/?__a=1&__d=dis",
            "https://www.instagram.com/graphql/query/?query_hash=9b498c08113f1e09617a1703c22b2f32&variables=$gqlTagVars",
            "https://www.instagram.com/api/v1/tags/logged_out_web_info/?tag_name=$encodedTag",
        )
        for (url in getUrls) {
            val before = collected.size
            val resp = tryGetJson(url, account, "Hashtag", diagnostics)
            if (resp != null) {
                walkJsonForMedias(resp)
                val gained = collected.size - before
                if (gained > 0) {
                    AppLogger.success("Hashtag", "پیدا شد: +$gained پست برای #$cleanTag", url.removePrefix("https://").take(90))
                }
            }
            if (collected.size >= 18) break
        }

        // 2. POST /api/v1/tags/{tag}/sections/ (www + i, recent & top tabs)
        if (collected.size < 12) {
            val sectionUrls = listOf(
                "https://www.instagram.com/api/v1/tags/$encodedTag/sections/",
                "https://i.instagram.com/api/v1/tags/$encodedTag/sections/",
            )
            outer@ for (secUrl in sectionUrls) {
                for (tab in listOf("recent", "top")) {
                    val res = tryPostForm(
                        url = secUrl,
                        formParams = mapOf(
                            "tab" to tab,
                            "include_persistent" to "0",
                        ),
                        account = account,
                        referer = "https://www.instagram.com/explore/tags/$encodedTag/",
                        tag = "Hashtag",
                        diagnostics = diagnostics,
                    ) ?: continue
                    val (code, body) = res
                    if (code in 200..299 && body.isNotBlank()) {
                        val before = collected.size
                        runCatching { JSONObject(body) }.getOrNull()?.let { walkJsonForMedias(it) }
                        val gained = collected.size - before
                        if (gained > 0) {
                            AppLogger.success("Hashtag", "بخش sections ($tab): +$gained پست", secUrl.removePrefix("https://"))
                        }
                    }
                    if (collected.size >= 18) break@outer
                }
            }
        }

        // 3. WebView + HTML SSR fallback on explore/tags and keyword search
        if (collected.size < 6) {
            val pageUrls = listOf(
                "https://www.instagram.com/explore/tags/$encodedTag/",
                "https://www.instagram.com/explore/search/keyword/?q=$encodedHashQuery",
            )
            for (pageUrl in pageUrls) {
                val snap = runCatching {
                    coreClient.fetchHtmlSnapshotWithFallback(pageUrl, account)
                }.getOrNull() ?: continue

                val before = collected.size
                snap.jsonScripts.forEach { rawScript ->
                    if (rawScript.contains("code", ignoreCase = true) ||
                        rawScript.contains("shortcode", ignoreCase = true) ||
                        rawScript.contains("media", ignoreCase = true)
                    ) {
                        val parsed = runCatching { JSONTokener(rawScript).nextValue() }.getOrNull()
                        walkJsonForMedias(parsed)
                    }
                }
                val gained = collected.size - before
                if (gained > 0) {
                    AppLogger.success("Hashtag", "از صفحه وب هشتگ +$gained پست استخراج شد", pageUrl)
                }
                if (collected.size >= 12) break
            }
        }

        if (collected.isEmpty()) {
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
            AppLogger.success("Hashtag", "جستجوی #$cleanTag پایان یافت (${collected.size} پست)")
        }

        collected.values.sortedByDescending { it.takenAtUtc }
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
        onProgress: (ActivityGatherProgress) -> Unit,
        onItemsUpdated: (List<ActivityGatherItem>) -> Unit,
    ): ActivityGatherReport = withContext(Dispatchers.IO) {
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
        val targetProfile = fetchUserProfile(targetInput, account)
        val targetId = targetProfile.userId
        val targetUsername = targetProfile.username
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

    suspend fun sendTelegramMessage(
        botToken: String,
        chatId: String,
        text: String,
    ) = withContext(Dispatchers.IO) {
        val cleanToken = botToken.trim()
        val cleanChatId = chatId.trim()
        if (cleanToken.isBlank() || cleanChatId.isBlank()) {
            throw InstagramApiException("توکن ربات تلگرام یا آیدی عددی ادمین وارد نشده است.")
        }
        val payload = JSONObject().apply {
            put("chat_id", cleanChatId)
            put("text", text)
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
            throw InstagramApiException("خطا در ارتباط با سرور تلگرام: ${e.localizedMessage ?: "بررسی شبکه"}")
        }
        resp.use { r ->
            val body = r.body?.string().orEmpty()
            val ok = runCatching { JSONObject(body).optBoolean("ok", false) }.getOrDefault(false)
            if (!r.isSuccessful || !ok) {
                val desc = runCatching { JSONObject(body).optString("description") }.getOrDefault("")
                AppLogger.error("Telegram", "ارسال پیام تلگرام ناموفق (${r.code})", desc)
                throw InstagramApiException(
                    "ارسال پیام به تلگرام ناموفق بود (${r.code}): ${desc.ifBlank { "توکن یا آیدی عددی ادمین را بررسی کنید." }}",
                )
            }
            AppLogger.success("Telegram", "پیام به ربات تلگرام ارسال شد", "chatId=$cleanChatId")
        }
    }
}
