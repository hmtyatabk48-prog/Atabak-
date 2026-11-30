package com.example.data.remote

import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionType
import com.example.domain.model.InstagramAccount
import com.example.domain.model.ParsedInstagramUrl
import com.example.domain.model.SearchCommentResult
import com.example.util.InstagramUrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

class InstagramSessionExpiredException(message: String) : Exception(message)
class InstagramApiException(message: String) : Exception(message)

data class WebViewUserHint(
    val userId: String = "",
    val username: String = "",
    val fullName: String = "",
    val profilePicUrl: String = "",
)

class InstagramApiClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    companion object {
        private const val IG_APP_ID = "936619743392459"
        private const val IG_ASBD_ID = "129477"
        const val WEB_DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    suspend fun verifySession(
        cookieHeader: String,
        csrfToken: String = "",
        dsUserId: String = "",
        userAgent: String = WEB_DESKTOP_USER_AGENT,
        webViewHint: WebViewUserHint? = null,
    ): InstagramAccount = withContext(Dispatchers.IO) {
        val rawInput = cookieHeader.trim().replace("\n", " ").replace("\r", "")
        if (rawInput.isBlank()) {
            throw InstagramSessionExpiredException("لطفاً سشن آیدی یا کوکی معتبر اینستاگرام را وارد کنید.")
        }

        // Support either full cookie string ("sessionid=...; ds_user_id=...") OR raw sessionid token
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
        var firstMeaningfulError: Throwable? = null

        fun recordError(err: Throwable) {
            if (err is kotlinx.coroutines.CancellationException) throw err
            if (firstMeaningfulError == null) {
                firstMeaningfulError = err
            } else if (err is InstagramSessionExpiredException &&
                firstMeaningfulError !is InstagramSessionExpiredException
            ) {
                firstMeaningfulError = err
            }
        }

        var resolvedUserId = cleanUserId
        var resolvedUsername = ""
        var resolvedFullName = ""
        var resolvedProfilePic = ""

        // Step 1: Official web current_user endpoint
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
            if (!currentUserResp.capturedCsrf.isNullOrBlank()) {
                cleanCsrf = currentUserResp.capturedCsrf
                workingCookie = upsertCookie(workingCookie, "csrftoken", cleanCsrf)
            }
            val u = currentUserResp.json.optJSONObject("user")
            if (u != null) {
                resolvedUserId = u.optString("pk").ifBlank { u.optString("id") }.ifBlank { resolvedUserId }
                resolvedUsername = u.optString("username")
                resolvedFullName = u.optString("full_name")
                resolvedProfilePic = u.optString("profile_pic_url")
            }
        }

        // Step 2: Fallback to web_form_data (works reliably for web cookies even when current_user is picky)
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
                if (!formResp.capturedCsrf.isNullOrBlank()) {
                    cleanCsrf = formResp.capturedCsrf
                    workingCookie = upsertCookie(workingCookie, "csrftoken", cleanCsrf)
                }
                val formData = formResp.json.optJSONObject("form_data")
                val formUsername = formData?.optString("username").orEmpty()
                if (formUsername.isNotBlank()) {
                    resolvedUsername = formUsername
                    resolvedFullName = formData?.optString("first_name").orEmpty()
                }
            }
        }

        // Enrich profile pic / pk via web_profile_info if we have username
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
            val u = profileResp?.json?.optJSONObject("data")?.optJSONObject("user")
            if (u != null) {
                if (resolvedUserId.isBlank()) resolvedUserId = u.optString("id")
                if (resolvedFullName.isBlank()) resolvedFullName = u.optString("full_name")
                if (resolvedProfilePic.isBlank()) resolvedProfilePic = u.optString("profile_pic_url")
            }
        }

        // Step 3: Fallback to /users/{id}/info/ on both www and i subdomains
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
                    if (!infoResp.capturedCsrf.isNullOrBlank()) {
                        cleanCsrf = infoResp.capturedCsrf
                        workingCookie = upsertCookie(workingCookie, "csrftoken", cleanCsrf)
                    }
                    val u = infoResp.json.optJSONObject("user")
                    if (u != null) {
                        resolvedUsername = u.optString("username")
                        if (resolvedFullName.isBlank()) resolvedFullName = u.optString("full_name")
                        if (resolvedProfilePic.isBlank()) resolvedProfilePic = u.optString("profile_pic_url")
                    }
                }
            }
        }

        // Step 4: Fallback to Instagram web homepage HTML viewer extraction & session validation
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

        // Step 5: If WebView itself proved authenticated user & sessionid carries valid numeric userId
        if (resolvedUsername.isBlank() && webViewHint != null && webViewHint.username.isNotBlank()) {
            resolvedUsername = webViewHint.username
            if (resolvedFullName.isBlank()) resolvedFullName = webViewHint.fullName
            if (resolvedProfilePic.isBlank()) resolvedProfilePic = webViewHint.profilePicUrl
            if (resolvedUserId.isBlank()) resolvedUserId = webViewHint.userId
        }

        // Last resort when sessionid encodes a valid numeric ds_user_id and WebView logged in cleanly
        // without Instagram redirecting to login
        if (resolvedUsername.isBlank() && resolvedUserId.isNotBlank() && webViewHint != null) {
            resolvedUsername = "user_$resolvedUserId"
        }

        if (resolvedUsername.isBlank()) {
            val err = firstMeaningfulError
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

        InstagramAccount(
            userId = finalUserId.ifBlank { resolvedUsername },
            username = resolvedUsername,
            fullName = resolvedFullName,
            profilePicUrl = resolvedProfilePic,
            sessionCookie = workingCookie,
            csrfToken = cleanCsrf,
            connectedAtMillis = System.currentTimeMillis(),
        )
    }

    suspend fun extractAll(
        parsedUrl: ParsedInstagramUrl,
        extractionType: ExtractionType,
        account: InstagramAccount,
        onProgress: (ExtractionProgress) -> Unit,
        onSnapshotUpdated: (List<ExtractedRecord>) -> Unit,
    ): ExtractionBatch = withContext(Dispatchers.IO) {
        val records = ArrayList<ExtractedRecord>(256)
        val seenKeys = HashSet<String>(512)

        fun addRecord(record: ExtractedRecord) {
            if (seenKeys.add(record.uniqueKey)) {
                records.add(record)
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

        // Verify media accessibility & confirm canonical mediaId when possible
        emitProgress("بررسی پست در اینستاگرام", "در حال دریافت اطلاعات اولیه پست ${parsedUrl.shortcode}…")
        val resolvedMediaId = resolveVerifiedMediaId(parsedUrl, account)

        // Step 1: Post Likes (if requested)
        if (extractionType.includesPostLikes) {
            emitProgress("در حال استخراج لایک‌های پست", "دریافت فهرست کاربران لایک‌کننده پست…")
            var maxId: String? = null
            var safetyPages = 0
            do {
                currentCoroutineContext().ensureActive()
                val url = buildString {
                    append("https://www.instagram.com/api/v1/media/$resolvedMediaId/likers/")
                    if (!maxId.isNullOrBlank()) {
                        append("?max_id=").append(URLEncoder.encode(maxId, "UTF-8"))
                    }
                }
                val json = executeJsonGet(url, account.sessionCookie, account.csrfToken)
                pagesCompleted++
                val users = json.optJSONArray("users") ?: JSONArray()
                for (i in 0 until users.length()) {
                    val user = users.optJSONObject(i) ?: continue
                    val uid = user.optString("pk").ifBlank { user.optString("id") }
                    if (uid.isBlank()) continue
                    val username = user.optString("username")
                    addRecord(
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
                    postLikeCount++
                }
                onSnapshotUpdated(records.toList())
                emitProgress(
                    "در حال استخراج لایک‌های پست",
                    "صفحه ${safetyPages + 1} دریافت شد ($postLikeCount لایک)",
                )
                val nextCursor = json.optString("next_max_id").takeIf {
                    it.isNotBlank() && it != "null"
                }
                maxId = nextCursor
                safetyPages++
                if (maxId != null) delay(220L)
            } while (maxId != null && safetyPages < 250)
        }

        // Step 2: Comments & Nested Replies (needed if includesComments OR includesCommentLikes)
        val commentTargetsForLikes = ArrayList<ExtractedRecord>()
        if (extractionType.includesComments || extractionType.includesCommentLikes) {
            emitProgress(
                if (extractionType.includesComments) "در حال استخراج کامنت‌ها"
                else "در حال شناسایی کامنت‌های دارای لایک",
                "دریافت صفحه ۱ کامنت‌ها…",
            )

            var minId: String? = null
            var pageIndex = 0
            val commentsNeedingMoreReplies = ArrayList<Pair<String, String?>>() // commentId to initial cursor

            do {
                currentCoroutineContext().ensureActive()
                val url = buildString {
                    append("https://www.instagram.com/api/v1/media/$resolvedMediaId/comments/")
                    append("?can_support_threading=true&permalink_enabled=false")
                    if (!minId.isNullOrBlank()) {
                        append("&min_id=").append(URLEncoder.encode(minId, "UTF-8"))
                    }
                }
                val json = executeJsonGet(url, account.sessionCookie, account.csrfToken)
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
                        addRecord(commentRecord)
                    }
                    if (commentRecord.likeCount > 0) {
                        commentTargetsForLikes.add(commentRecord)
                    }
                    commentCount++

                    // Extract preview_child_comments immediately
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
                            addRecord(childRecord)
                        }
                        if (childRecord.likeCount > 0) {
                            commentTargetsForLikes.add(childRecord)
                        }
                        replyCount++
                    }

                    val expectedChildren = obj.optInt("child_comment_count", 0)
                    val hasMoreTail = obj.optBoolean("has_more_tail_child_comments", false)
                    val hasMoreHead = obj.optBoolean("has_more_head_child_comments", false)
                    if (expectedChildren > previewChildren.length() || hasMoreTail || hasMoreHead) {
                        val cursor = obj.optString("next_max_child_cursor").takeIf {
                            it.isNotBlank() && it != "null"
                        }
                        commentsNeedingMoreReplies.add(commentRecord.itemId to cursor)
                    }
                }

                onSnapshotUpdated(records.toList())
                emitProgress(
                    if (extractionType.includesComments) "در حال استخراج کامنت‌ها"
                    else "در حال اسکن کامنت‌ها برای لایک",
                    "صفحه $pageIndex — $commentCount کامنت و $replyCount پاسخ",
                )

                val hasMore = json.optBoolean("has_more_comments", false)
                val nextMinId = json.optString("next_min_id").takeIf {
                    it.isNotBlank() && it != "null"
                }
                minId = if (hasMore || nextMinId != null) nextMinId else null
                if (minId != null) delay(240L)
            } while (minId != null && pageIndex < 400)

            // Step 2B: Fetch 100% of remaining nested child replies
            if (commentsNeedingMoreReplies.isNotEmpty()) {
                val totalParents = commentsNeedingMoreReplies.size
                commentsNeedingMoreReplies.forEachIndexed { idx, (parentId, initialCursor) ->
                    currentCoroutineContext().ensureActive()
                    emitProgress(
                        "در حال استخراج پاسخ‌های تو در تو",
                        "بررسی زیرمجموعه پاسخ‌های کامنت ${idx + 1} از $totalParents…",
                        fraction = (idx + 1).toFloat() / totalParents.toFloat(),
                    )
                    var cursor: String? = initialCursor
                    var childPage = 0
                    do {
                        currentCoroutineContext().ensureActive()
                        val childUrl = buildString {
                            append("https://www.instagram.com/api/v1/media/$resolvedMediaId/comments/$parentId/child_comments/")
                            if (!cursor.isNullOrBlank()) {
                                append("?max_id=").append(URLEncoder.encode(cursor, "UTF-8"))
                            }
                        }
                        val childJson = try {
                            executeJsonGet(childUrl, account.sessionCookie, account.csrfToken)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: InstagramSessionExpiredException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        } ?: break
                        pagesCompleted++
                        childPage++

                        val children = childJson.optJSONArray("child_comments") ?: JSONArray()
                        var newlyAdded = 0
                        for (k in 0 until children.length()) {
                            val cObj = children.optJSONObject(k) ?: continue
                            val childRecord = parseCommentObject(
                                obj = cObj,
                                postType = parsedUrl.postType,
                                shortcode = parsedUrl.shortcode,
                                parentCommentId = parentId,
                            ) ?: continue

                            if (extractionType.includesComments) {
                                val before = records.size
                                addRecord(childRecord)
                                if (records.size > before) {
                                    replyCount++
                                    newlyAdded++
                                }
                            } else {
                                newlyAdded++
                            }
                            if (childRecord.likeCount > 0 && commentTargetsForLikes.none { it.itemId == childRecord.itemId }) {
                                commentTargetsForLikes.add(childRecord)
                            }
                        }
                        onSnapshotUpdated(records.toList())
                        val hasMoreTail = childJson.optBoolean("has_more_tail_child_comments", false)
                        val nextMax = childJson.optString("next_max_child_cursor").takeIf {
                            it.isNotBlank() && it != "null"
                        }
                        cursor = if ((hasMoreTail || nextMax != null) && newlyAdded > 0) nextMax else null
                        if (cursor != null) delay(200L)
                    } while (cursor != null && childPage < 50)
                }
            }
        }

        // Step 3: Comment Likes (if requested)
        if (extractionType.includesCommentLikes && commentTargetsForLikes.isNotEmpty()) {
            val totalTargets = commentTargetsForLikes.size
            commentTargetsForLikes.forEachIndexed { idx, targetComment ->
                currentCoroutineContext().ensureActive()
                emitProgress(
                    "در حال استخراج لایک‌های کامنت",
                    "کامنت ${idx + 1} از $totalTargets (@${targetComment.username})…",
                    fraction = (idx + 1).toFloat() / totalTargets.toFloat(),
                )
                var maxId: String? = null
                var likePage = 0
                do {
                    currentCoroutineContext().ensureActive()
                    val likersUrl = buildString {
                        append("https://www.instagram.com/api/v1/comments/${targetComment.itemId}/likers/")
                        if (!maxId.isNullOrBlank()) {
                            append("?max_id=").append(URLEncoder.encode(maxId, "UTF-8"))
                        }
                    }
                    val likersJson = try {
                        executeJsonGet(likersUrl, account.sessionCookie, account.csrfToken)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: InstagramSessionExpiredException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    } ?: break
                    pagesCompleted++
                    likePage++

                    val users = likersJson.optJSONArray("users") ?: JSONArray()
                    for (i in 0 until users.length()) {
                        val user = users.optJSONObject(i) ?: continue
                        val uid = user.optString("pk").ifBlank { user.optString("id") }
                        if (uid.isBlank()) continue
                        val username = user.optString("username")
                        val shortSnippet = targetComment.text.take(40).let {
                            if (targetComment.text.length > 40) "$it…" else it
                        }
                        addRecord(
                            ExtractedRecord(
                                uniqueKey = "comment_like_${targetComment.itemId}_$uid",
                                kind = ExtractedItemKind.COMMENT_LIKE,
                                itemId = uid,
                                parentCommentId = targetComment.itemId,
                                targetCommentId = targetComment.itemId,
                                userId = uid,
                                username = username,
                                fullName = user.optString("full_name"),
                                profilePicUrl = user.optString("profile_pic_url"),
                                isVerified = user.optBoolean("is_verified", false),
                                text = "لایک کامنت @${targetComment.username}: «$shortSnippet»",
                                createdAtUtc = targetComment.createdAtUtc,
                                likeCount = 0,
                                replyCount = 0,
                                referenceUrl = InstagramUrlParser.buildCommentLikeReference(
                                    parsedUrl.postType,
                                    parsedUrl.shortcode,
                                    targetComment.itemId,
                                    uid,
                                ),
                            ),
                        )
                        commentLikeCount++
                    }
                    onSnapshotUpdated(records.toList())
                    val nextMax = likersJson.optString("next_max_id").takeIf {
                        it.isNotBlank() && it != "null"
                    }
                    maxId = nextMax
                    if (maxId != null) delay(180L)
                } while (maxId != null && likePage < 40)
                delay(140L)
            }
        }

        // Order comments with their replies directly underneath as nested subsets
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
        )
    }

    suspend fun searchCommentLive(
        parsedUrl: ParsedInstagramUrl,
        targetCommentId: String,
        account: InstagramAccount,
    ): SearchCommentResult? = withContext(Dispatchers.IO) {
        val mediaId = resolveVerifiedMediaId(parsedUrl, account)

        // First try Instagram's direct target_comment_id permalink endpoint
        val targetedUrl =
            "https://www.instagram.com/api/v1/media/$mediaId/comments/" +
                "?can_support_threading=true&permalink_enabled=false&target_comment_id=$targetCommentId"

        val firstJson = executeJsonGet(targetedUrl, account.sessionCookie, account.csrfToken)
        findCommentInResponse(
            json = firstJson,
            targetCommentId = targetCommentId,
            parsedUrl = parsedUrl,
            mediaId = mediaId,
            account = account,
        )?.let { return@withContext it }

        // Fallback: paginate through comments to find it
        var minId = firstJson.optString("next_min_id").takeIf { it.isNotBlank() && it != "null" }
        var page = 0
        while (minId != null && page < 25) {
            currentCoroutineContext().ensureActive()
            page++
            val nextUrl =
                "https://www.instagram.com/api/v1/media/$mediaId/comments/" +
                    "?can_support_threading=true&permalink_enabled=false&min_id=" +
                    URLEncoder.encode(minId, "UTF-8")
            val json = executeJsonGet(nextUrl, account.sessionCookie, account.csrfToken)
            findCommentInResponse(
                json = json,
                targetCommentId = targetCommentId,
                parsedUrl = parsedUrl,
                mediaId = mediaId,
                account = account,
            )?.let { return@withContext it }
            val hasMore = json.optBoolean("has_more_comments", false)
            val nextMin = json.optString("next_min_id").takeIf { it.isNotBlank() && it != "null" }
            minId = if (hasMore || nextMin != null) nextMin else null
            if (minId != null) delay(200L)
        }
        null
    }

    private suspend fun findCommentInResponse(
        json: JSONObject,
        targetCommentId: String,
        parsedUrl: ParsedInstagramUrl,
        mediaId: String,
        account: InstagramAccount,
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
                // Also load extra child replies if needed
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
                )
            }

            val matchedChild = childRecords.firstOrNull { it.itemId == targetCommentId }
            if (matchedChild != null) {
                return SearchCommentResult(
                    targetComment = matchedChild,
                    parentComment = parent,
                    replies = emptyList(),
                    sourceLabel = "دریافت مستقیم از اینستاگرام",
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
        var page = 0
        do {
            val url = buildString {
                append("https://www.instagram.com/api/v1/media/$mediaId/comments/$parentId/child_comments/")
                if (!cursor.isNullOrBlank()) {
                    append("?max_id=").append(URLEncoder.encode(cursor, "UTF-8"))
                }
            }
            val json = runCatching {
                executeJsonGet(url, account.sessionCookie, account.csrfToken)
            }.getOrNull() ?: break
            val children = json.optJSONArray("child_comments") ?: JSONArray()
            for (k in 0 until children.length()) {
                val cObj = children.optJSONObject(k) ?: continue
                parseCommentObject(cObj, postType, shortcode, parentId)?.let { list.add(it) }
            }
            cursor = json.optString("next_max_child_cursor").takeIf {
                it.isNotBlank() && it != "null"
            }
            page++
        } while (cursor != null && page < 20)
        return list
    }

    private suspend fun resolveVerifiedMediaId(
        parsedUrl: ParsedInstagramUrl,
        account: InstagramAccount,
    ): String {
        val candidateId = parsedUrl.mediaId
        val infoUrl = "https://www.instagram.com/api/v1/media/$candidateId/info/"
        val infoResponse = try {
            executeJsonGet(infoUrl, account.sessionCookie, account.csrfToken)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: InstagramSessionExpiredException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val items = infoResponse?.optJSONArray("items")
        if (items != null && items.length() > 0) {
            val mediaObj = items.optJSONObject(0)
            val pk = mediaObj?.optString("pk")
            if (!pk.isNullOrBlank()) return pk
        }

        // Secondary fallback via web post JSON endpoint
        val postJsonUrl =
            "https://www.instagram.com/${parsedUrl.postType}/${parsedUrl.shortcode}/?__a=1&__d=dis"
        val postJson = runCatching {
            executeJsonGet(postJsonUrl, account.sessionCookie, account.csrfToken)
        }.getOrNull()
        val altItems = postJson?.optJSONArray("items")
        if (altItems != null && altItems.length() > 0) {
            val pk = altItems.optJSONObject(0)?.optString("pk")
            if (!pk.isNullOrBlank()) return pk
        }
        val graphqlId = postJson?.optJSONObject("graphql")
            ?.optJSONObject("shortcode_media")
            ?.optString("id")
        if (!graphqlId.isNullOrBlank()) return graphqlId

        return candidateId
    }

    private fun parseCommentObject(
        obj: JSONObject,
        postType: String,
        shortcode: String,
        parentCommentId: String?,
    ): ExtractedRecord? {
        val pk = obj.optString("pk").ifBlank { obj.optString("id") }
        if (pk.isBlank()) return null
        val user = obj.optJSONObject("user")
        val uid = user?.optString("pk").orEmpty().ifBlank { obj.optString("user_id") }
        val username = user?.optString("username").orEmpty().ifBlank { "unknown" }
        val fullName = user?.optString("full_name").orEmpty()
        val pic = user?.optString("profile_pic_url").orEmpty()
        val verified = user?.optBoolean("is_verified", false) ?: false
        val text = obj.optString("text")
        val createdAt = obj.optLong("created_at_utc", obj.optLong("created_at", 0L))
        val likeCount = obj.optInt("comment_like_count", 0)
        val childCount = obj.optInt("child_comment_count", 0)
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
            val children = repliesByParent[comment.itemId].orEmpty()
            result.addAll(children)
        }
        // Any orphan replies (if parent wasn't included)
        val addedReplyKeys = result.asSequence().filter { it.kind == ExtractedItemKind.REPLY }
            .map { it.uniqueKey }.toSet()
        records.filter { it.kind == ExtractedItemKind.REPLY && it.uniqueKey !in addedReplyKeys }
            .forEach { result.add(it) }

        result.addAll(postLikes)
        result.addAll(commentLikes)
        return result
    }

    private data class JsonResponseWithCookies(
        val json: JSONObject,
        val capturedCsrf: String?,
    )

    private data class HtmlViewerSession(
        val userId: String?,
        val username: String?,
        val fullName: String?,
        val profilePicUrl: String?,
        val csrfToken: String?,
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

        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw InstagramApiException("خطا در اتصال به اینترنت: ${e.localizedMessage ?: "بررسی شبکه"}")
        }

        return response.use { resp ->
            val finalPath = resp.request.url.encodedPath
            if (finalPath.contains("accounts/login", ignoreCase = true)) {
                throw InstagramSessionExpiredException("نشست اینستاگرام معتبر نیست. لطفاً دوباره وارد شوید.")
            }
            if (resp.code !in 200..299) {
                return@use null
            }
            val html = resp.body?.string().orEmpty()
            if (html.isBlank()) return@use null

            val setCookieCsrf = resp.headers("Set-Cookie").firstNotNullOfOrNull { header ->
                header.split(";").firstOrNull()?.trim()
                    ?.takeIf { it.startsWith("csrftoken=") }
                    ?.substringAfter("csrftoken=")
                    ?.takeIf { it.isNotBlank() }
            }
            val htmlCsrf = Regex("\"csrf_token\"\\s*:\\s*\"([^\"]+)\"")
                .find(html)?.groupValues?.getOrNull(1)
            val csrf = setCookieCsrf ?: htmlCsrf

            val viewerId = Regex("\"(?:viewerId|actorID)\"\\s*:\\s*\"(\\d+)\"")
                .find(html)?.groupValues?.getOrNull(1)

            // Look near PolarisViewer / viewer JSON for username/full_name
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
                return@use null
            }

            HtmlViewerSession(
                userId = viewerId,
                username = username,
                fullName = fullName,
                profilePicUrl = profilePic,
                csrfToken = csrf,
            )
        }
    }

    private fun decodeJsonEscapes(input: String): String {
        return runCatching {
            JSONObject("{\"v\":\"$input\"}").getString("v")
        }.getOrDefault(input)
    }

    private suspend fun executeJsonGet(
        url: String,
        cookieHeader: String,
        csrfToken: String,
    ): JSONObject = executeJsonGetWithCookies(url, cookieHeader, csrfToken).json

    private suspend fun executeJsonGetWithCookies(
        url: String,
        cookieHeader: String,
        csrfToken: String,
        userAgent: String = WEB_DESKTOP_USER_AGENT,
    ): JsonResponseWithCookies {
        if (!InstagramUrlParser.isSafeInstagramHttpsUrl(url)) {
            throw InstagramApiException("آدرس درخواست نامعتبر است.")
        }

        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
                .header("Accept-Language", "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7")
                .header("Referer", "https://www.instagram.com/")
                .header("Origin", "https://www.instagram.com")
                .header("X-IG-App-ID", IG_APP_ID)
                .header("X-ASBD-ID", IG_ASBD_ID)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Sec-Fetch-Dest", "empty")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Site", "same-origin")
                .apply {
                    if (csrfToken.isNotBlank()) header("X-CSRFToken", csrfToken)
                    if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
                }
                .build()

            val response = try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                if (attempt < 2) {
                    attempt++
                    delay(1000L * attempt)
                    continue
                }
                throw InstagramApiException("خطا در اتصال به اینترنت: ${e.localizedMessage ?: "بررسی شبکه"}")
            }

            var rateLimited = false
            val result = response.use { resp ->
                val code = resp.code
                val body = resp.body?.string().orEmpty()
                val setCookies = resp.headers("Set-Cookie")
                val capturedCsrf = setCookies.firstNotNullOfOrNull { header ->
                    header.split(";").firstOrNull()?.trim()
                        ?.takeIf { it.startsWith("csrftoken=") }
                        ?.substringAfter("csrftoken=")
                        ?.takeIf { it.isNotBlank() }
                }

                if (code == 429 && attempt < 2) {
                    rateLimited = true
                    return@use null
                }

                if (code == 401 || code == 403) {
                    val bodyMsg = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                    if (bodyMsg.contains("challenge", ignoreCase = true) ||
                        bodyMsg.contains("checkpoint", ignoreCase = true)
                    ) {
                        throw InstagramSessionExpiredException(
                            "اینستاگرام درخواست تأیید امنیتی (Challenge) داده است. داخل صفحه اینستاگرام تأیید را انجام دهید.",
                        )
                    }
                    throw InstagramSessionExpiredException(
                        "نشست حساب اینستاگرام منقضی شده یا دسترسی محدود شده است. لطفاً دوباره متصل شوید.",
                    )
                }
                if (code == 404) {
                    throw InstagramApiException("پست یا منبع مورد نظر یافت نشد یا صفحه خصوصی است.")
                }
                if (code !in 200..299) {
                    throw InstagramApiException("پاسخ نامعتبر از سرور اینستاگرام (کد $code).")
                }

                val json = try {
                    JSONObject(body)
                } catch (_: Exception) {
                    if (body.contains("login", ignoreCase = true) && body.contains("accounts/login", ignoreCase = true)) {
                        throw InstagramSessionExpiredException(
                            "نیاز به ورود مجدد به اینستاگرام است.",
                        )
                    }
                    throw InstagramApiException("پاسخ دریافتی از اینستاگرام قابل پردازش نبود.")
                }

                val message = json.optString("message")
                if (message.contains("challenge", ignoreCase = true) ||
                    message.contains("checkpoint", ignoreCase = true)
                ) {
                    throw InstagramSessionExpiredException(
                        "اینستاگرام نیاز به تأیید امنیتی (Challenge) دارد. ابتدا آن را در صفحه ورود تأیید کنید.",
                    )
                }

                if (json.optBoolean("require_login", false) ||
                    message == "login_required"
                ) {
                    throw InstagramSessionExpiredException(
                        "نشست اینستاگرام شما منقضی شده است. لطفاً دوباره متصل شوید.",
                    )
                }

                if (json.optString("status") == "fail") {
                    val msg = message.ifBlank { "خطا در دریافت اطلاعات از اینستاگرام" }
                    throw InstagramApiException(msg)
                }

                JsonResponseWithCookies(json, capturedCsrf)
            }

            if (rateLimited) {
                attempt++
                delay(2000L * attempt)
                continue
            }
            if (result != null) return result
        }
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
