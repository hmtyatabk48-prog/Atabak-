package com.example.data.remote

import com.example.domain.model.BioLinkItem
import com.example.domain.model.HashtagPost
import com.example.domain.model.InstagramAccount
import com.example.domain.model.InstagramProfileInfo
import com.example.domain.model.ParsedInstagramUrl
import com.example.util.InstagramUrlParser
import com.example.util.ProfileLookupTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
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

class InstagramExtendedApiClient(
    private val coreClient: InstagramApiClient = InstagramApiClient(),
) {

    suspend fun fetchUserProfile(
        rawInput: String,
        account: InstagramAccount,
    ): InstagramProfileInfo = withContext(Dispatchers.IO) {
        val target = InstagramUrlParser.parseProfileInput(rawInput)
            ?: throw InstagramApiException("فرمت نام کاربری، لینک پروفایل یا آیدی عددی معتبر نیست.")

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

        when (target) {
            is ProfileLookupTarget.ByUserId -> {
                userId = target.userId
                val infoUrls = listOf(
                    "https://www.instagram.com/api/v1/users/$userId/info/",
                    "https://i.instagram.com/api/v1/users/$userId/info/",
                )
                var fetchedFromId = false
                for (url in infoUrls) {
                    val resp = try {
                        coreClient.executeJsonGet(url, account.sessionCookie, account.csrfToken)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: InstagramSessionExpiredException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    val u = resp?.optJSONObject("user")
                    if (u != null) {
                        absorbWebUser(u)
                        fetchedFromId = true
                        break
                    }
                }
                if (!fetchedFromId || username.isBlank()) {
                    throw InstagramApiException("کاربری با آیدی عددی $userId یافت نشد.")
                }
                // Enrich with web_profile_info for bio_links / external_url / HD avatar
                val webResp = runCatching {
                    coreClient.executeJsonGet(
                        "https://www.instagram.com/api/v1/users/web_profile_info/?username=" +
                            URLEncoder.encode(username, "UTF-8"),
                        account.sessionCookie,
                        account.csrfToken,
                    )
                }.getOrNull()
                webResp?.optJSONObject("data")?.optJSONObject("user")?.let { absorbWebUser(it) }
            }

            is ProfileLookupTarget.ByUsername -> {
                username = target.username
                val webResp = coreClient.executeJsonGet(
                    "https://www.instagram.com/api/v1/users/web_profile_info/?username=" +
                        URLEncoder.encode(username, "UTF-8"),
                    account.sessionCookie,
                    account.csrfToken,
                )
                val webUser = webResp.optJSONObject("data")?.optJSONObject("user")
                    ?: throw InstagramApiException("صفحه @$username یافت نشد.")
                absorbWebUser(webUser)

                if (userId.isNotBlank()) {
                    val infoUrls = listOf(
                        "https://www.instagram.com/api/v1/users/$userId/info/",
                        "https://i.instagram.com/api/v1/users/$userId/info/",
                    )
                    for (url in infoUrls) {
                        val infoResp = runCatching {
                            coreClient.executeJsonGet(url, account.sessionCookie, account.csrfToken)
                        }.getOrNull()
                        val u = infoResp?.optJSONObject("user")
                        if (u != null) {
                            absorbWebUser(u)
                            break
                        }
                    }
                }
            }
        }

        if (externalUrl.isNotBlank() && bioLinks.none { it.url == externalUrl }) {
            bioLinks.add(0, BioLinkItem(title = "لینک اصلی بیو", url = externalUrl))
        }

        val dateJoined = if (userId.isNotBlank()) {
            fetchAccountCreationDateLabel(userId, account)
        } else {
            "توسط اینستاگرام نمایش داده نشده"
        }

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
            dateJoinedLabel = dateJoined,
        )
    }

    private suspend fun fetchAccountCreationDateLabel(
        userId: String,
        account: InstagramAccount,
    ): String {
        val bloksResult = runCatching {
            coreClient.executeRawPostForm(
                url = "https://www.instagram.com/api/v1/bloks/apps/com.bloks.www.ig.about_this_account/",
                formParams = mapOf(
                    "referer_type" to "ProfileMore",
                    "target_user_id" to userId,
                ),
                cookieHeader = account.sessionCookie,
                csrfToken = account.csrfToken,
            )
        }.getOrNull() ?: return "توسط اینستاگرام نمایش داده نشده"

        val body = bloksResult.second
        if (bloksResult.first !in 200..299 || body.isBlank()) {
            return "توسط اینستاگرام نمایش داده نشده"
        }

        // Look for date joined strings returned inside Bloks payload (e.g. "January 2018", "March 2021")
        val jsonDateJoined = Regex("\"date_joined\"\\s*:\\s*\"([^\"]+)\"")
            .find(body)?.groupValues?.getOrNull(1)
        if (!jsonDateJoined.isNullOrBlank()) return jsonDateJoined

        val monthYearRegex = Regex(
            "(?:January|February|March|April|May|June|July|August|September|October|November|December)\\s+20\\d{2}",
            RegexOption.IGNORE_CASE,
        )
        val joinedAnchorIndex = body.indexOf("Date joined", ignoreCase = true)
            .takeIf { it >= 0 }
            ?: body.indexOf("date_joined", ignoreCase = true)
            .takeIf { it >= 0 }
            ?: body.indexOf("Joined", ignoreCase = true)
        if (joinedAnchorIndex >= 0) {
            val window = body.substring(joinedAnchorIndex, minOf(body.length, joinedAnchorIndex + 400))
            monthYearRegex.find(window)?.value?.let { return it }
            Regex("\\b20\\d{2}\\b").find(window)?.value?.let { return it }
        }
        monthYearRegex.find(body)?.value?.let { return it }

        return "توسط اینستاگرام نمایش داده نشده"
    }

    suspend fun sendDirectMessageToUser(
        targetUserId: String,
        messageText: String,
        account: InstagramAccount,
    ): DmSendResult = withContext(Dispatchers.IO) {
        val mutationToken = UUID.randomUUID().toString()
        val (code, body) = try {
            coreClient.executeRawPostForm(
                url = "https://www.instagram.com/api/v1/direct_v2/threads/broadcast/text/",
                formParams = mapOf(
                    "action" to "send_item",
                    "client_context" to mutationToken,
                    "mutation_token" to mutationToken,
                    "recipient_users" to "[[$targetUserId]]",
                    "text" to messageText,
                ),
                cookieHeader = account.sessionCookie,
                csrfToken = account.csrfToken,
                referer = "https://www.instagram.com/direct/inbox/",
            )
        } catch (e: Exception) {
            return@withContext DmSendResult(
                sent = false,
                threadId = "",
                noteFa = e.message ?: "خطا در ارسال دایرکت",
            )
        }

        if (code in 200..299) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            val status = json?.optString("status").orEmpty()
            val threadId = json?.optJSONObject("payload")?.optString("thread_id").orEmpty()
                .ifBlank { json?.optString("thread_id").orEmpty() }
            if (status == "ok" || threadId.isNotBlank()) {
                return@withContext DmSendResult(
                    sent = true,
                    threadId = threadId,
                    noteFa = "کد تأیید با موفقیت به دایرکت ارسال شد.",
                )
            }
        }
        val errMsg = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
        DmSendResult(
            sent = false,
            threadId = "",
            noteFa = errMsg.ifBlank {
                "ارسال خودکار دایرکت از وب اینستاگرام محدود شد (کد $code). می‌توانید کد را کپی کرده و در دایرکت ارسال کنید."
            },
        )
    }

    suspend fun scanDmInbox(
        account: InstagramAccount,
    ): DmInboxScanResult = withContext(Dispatchers.IO) {
        val inboxUrl =
            "https://www.instagram.com/api/v1/direct_v2/inbox/?persistentBadging=true&folder=&limit=25&thread_message_limit=20"
        val json = coreClient.executeJsonGet(inboxUrl, account.sessionCookie, account.csrfToken)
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

                // Direct media share / clip / felix / xma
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
        val encodedTag = URLEncoder.encode(cleanTag, "UTF-8")
        val nowMillis = System.currentTimeMillis()
        val collected = LinkedHashMap<String, HashtagPost>()

        fun absorbSections(sections: JSONArray?) {
            if (sections == null) return
            for (sIdx in 0 until sections.length()) {
                val section = sections.optJSONObject(sIdx) ?: continue
                val medias = section.optJSONObject("layout_content")?.optJSONArray("medias") ?: continue
                for (mIdx in 0 until medias.length()) {
                    val mediaObj = medias.optJSONObject(mIdx)?.optJSONObject("media") ?: continue
                    val shortcode = mediaObj.optString("code")
                    if (shortcode.isBlank()) continue
                    val mediaId = mediaObj.optString("pk").ifBlank { mediaObj.optString("id") }
                    val productType = mediaObj.optString("product_type")
                    val postType = if (productType == "clips") "reel" else "p"
                    val postUrl = "https://www.instagram.com/$postType/$shortcode/"
                    val user = mediaObj.optJSONObject("user")
                    val ownerUsername = user?.optString("username").orEmpty()
                    val ownerFullName = user?.optString("full_name").orEmpty()
                    val caption = mediaObj.optJSONObject("caption")?.optString("text").orEmpty()
                    val thumb = coreClient.extractBestThumbnail(mediaObj)
                    val takenAt = mediaObj.optLong("taken_at", 0L)
                    val likeCount = mediaObj.optInt("like_count", 0)
                    val commentCount = mediaObj.optInt("comment_count", 0)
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
            }
        }

        // Primary: tags/web_info/
        val webInfo = try {
            coreClient.executeJsonGet(
                "https://www.instagram.com/api/v1/tags/web_info/?tag_name=$encodedTag",
                account.sessionCookie,
                account.csrfToken,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstagramSessionExpiredException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val dataObj = webInfo?.optJSONObject("data")
        absorbSections(dataObj?.optJSONObject("recent")?.optJSONArray("sections"))
        absorbSections(dataObj?.optJSONObject("top")?.optJSONArray("sections"))

        // Secondary fallback: POST /api/v1/tags/{tag}/sections/
        if (collected.isEmpty()) {
            val (code, body) = coreClient.executeRawPostForm(
                url = "https://www.instagram.com/api/v1/tags/$encodedTag/sections/",
                formParams = mapOf(
                    "tab" to "recent",
                    "include_persistent" to "0",
                ),
                cookieHeader = account.sessionCookie,
                csrfToken = account.csrfToken,
                referer = "https://www.instagram.com/explore/tags/$encodedTag/",
            )
            if (code in 200..299 && body.isNotBlank()) {
                val secJson = runCatching { JSONObject(body) }.getOrNull()
                absorbSections(secJson?.optJSONArray("sections"))
            }
        }

        collected.values.sortedByDescending { it.takenAtUtc }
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
            throw InstagramApiException("خطا در ارتباط با سرور تلگرام: ${e.localizedMessage ?: "بررسی شبکه"}")
        }
        resp.use { r ->
            val body = r.body?.string().orEmpty()
            val ok = runCatching { JSONObject(body).optBoolean("ok", false) }.getOrDefault(false)
            if (!r.isSuccessful || !ok) {
                val desc = runCatching { JSONObject(body).optString("description") }.getOrDefault("")
                throw InstagramApiException(
                    "ارسال پیام به تلگرام ناموفق بود (${r.code}): ${desc.ifBlank { "توکن یا آیدی عددی ادمین را بررسی کنید." }}",
                )
            }
        }
    }
}
