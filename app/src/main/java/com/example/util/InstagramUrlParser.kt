package com.example.util

import com.example.domain.model.ParsedInstagramUrl
import java.math.BigInteger
import java.net.URI

sealed interface ProfileLookupTarget {
    data class ByUserId(val userId: String) : ProfileLookupTarget
    data class ByUsername(val username: String) : ProfileLookupTarget
}

object InstagramUrlParser {

    private const val IG_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private val ALLOWED_HOSTS = setOf(
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "l.instagram.com",
        "instagr.am",
        "www.instagr.am",
    )

    private val POST_PATH_REGEX =
        Regex("^/(?:share/|reels/audio/|[A-Za-z0-9._]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]{5,32})(?:/comments|/c/(\\d+)(?:/r/(\\d+))?)?/?$")

    private val COMMENT_ID_REGEX = Regex("^\\d{10,25}$")
    private val NUMERIC_USER_ID_REGEX = Regex("^\\d{3,20}$")
    private val USERNAME_REGEX = Regex("^[A-Za-z0-9._]{1,30}$")
    private val RESERVED_PATH_SEGMENTS = setOf(
        "p", "reel", "reels", "tv", "share", "stories", "explore", "accounts", "direct", "about", "developer",
    )
    private val INLINE_POST_URL_REGEX =
        Regex("(?:https?://)?(?:www\\.|m\\.|l\\.)?(?:instagram\\.com|instagr\\.am)/(?:\\?u=[^\\s]+|(?:share/|reels/audio/|[A-Za-z0-9._]+/)?(?:p|reel|reels|tv)/[A-Za-z0-9_-]{5,32}/?[^\\s]*)")

    private fun stripBidiAndSpaces(raw: String): String {
        return raw.replace(Regex("[\\u200B\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]"), "").trim()
    }

    private fun unwrapRedirectUri(uri: URI): URI {
        val host = uri.host?.lowercase().orEmpty()
        if (host != "l.instagram.com") return uri
        val query = uri.rawQuery ?: return uri
        val uParam = query.split("&")
            .firstOrNull { it.startsWith("u=") }
            ?.substringAfter("u=")
            ?: return uri
        val decoded = runCatching { java.net.URLDecoder.decode(uParam, "UTF-8") }.getOrNull() ?: return uri
        return runCatching { URI(decoded) }.getOrNull() ?: uri
    }

    fun parsePostOrCommentUrl(rawInput: String): ParsedInstagramUrl? {
        val trimmed = stripBidiAndSpaces(rawInput)
        if (trimmed.isEmpty()) return null

        val normalized = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) ->
                "https://" + trimmed.substring(7)
            trimmed.startsWith("instagram.com", ignoreCase = true) ||
                trimmed.startsWith("www.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("m.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("l.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("instagr.am", ignoreCase = true) ||
                trimmed.startsWith("www.instagr.am", ignoreCase = true) ->
                "https://$trimmed"
            trimmed.startsWith("/") -> "https://www.instagram.com$trimmed"
            else -> return null
        }

        val initialUri = try {
            URI(normalized)
        } catch (_: Exception) {
            return null
        }
        val uri = unwrapRedirectUri(initialUri)

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null

        val host = uri.host?.lowercase() ?: return null
        if (host !in ALLOWED_HOSTS || host == "l.instagram.com") return null

        val path = uri.path ?: return null
        val match = POST_PATH_REGEX.matchEntire(path) ?: return null

        val rawType = match.groupValues[1].lowercase()
        val normalizedType = if (rawType == "reels") "reel" else rawType
        val shortcode = match.groupValues[2]
        val replyId = match.groupValues[4].takeIf { it.isNotBlank() }
        val commentId = replyId ?: match.groupValues[3].takeIf { it.isNotBlank() }

        val mediaId = shortcodeToMediaId(shortcode)?.toString() ?: return null
        val canonicalPostUrl = "https://www.instagram.com/$normalizedType/$shortcode/"

        return ParsedInstagramUrl(
            postType = normalizedType,
            shortcode = shortcode,
            mediaId = mediaId,
            commentId = commentId,
            canonicalPostUrl = canonicalPostUrl,
        )
    }

    fun parseProfileInput(rawInput: String): ProfileLookupTarget? {
        val trimmed = InstagramProfileTextParser.normalizeDigits(stripBidiAndSpaces(rawInput))
        if (trimmed.isEmpty()) return null

        if (NUMERIC_USER_ID_REGEX.matches(trimmed)) {
            return ProfileLookupTarget.ByUserId(trimmed)
        }

        val noAt = trimmed.removePrefix("@").trim()
        if (USERNAME_REGEX.matches(noAt) && !trimmed.contains("/")) {
            return ProfileLookupTarget.ByUsername(noAt.lowercase())
        }

        val normalizedUrl = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.startsWith("instagram.com", ignoreCase = true) ||
                trimmed.startsWith("www.instagram.com", ignoreCase = true) ||
                trimmed.startsWith("m.instagram.com", ignoreCase = true) -> "https://$trimmed"
            else -> return null
        }

        val uri = runCatching { URI(normalizedUrl) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in ALLOWED_HOSTS) return null

        val segments = uri.path.orEmpty()
            .split('/')
            .filter { it.isNotBlank() }
        val first = segments.firstOrNull() ?: return null
        if (first.lowercase() in RESERVED_PATH_SEGMENTS) return null
        val clean = first.removePrefix("@")
        return if (USERNAME_REGEX.matches(clean)) {
            ProfileLookupTarget.ByUsername(clean.lowercase())
        } else {
            null
        }
    }

    fun normalizeHashtag(rawInput: String): String {
        return stripBidiAndSpaces(rawInput)
            .removePrefix("#")
            .trim()
            .replace(" ", "")
            .lowercase()
    }

    fun extractPostUrlsFromText(text: String): List<ParsedInstagramUrl> {
        if (text.isBlank()) return emptyList()
        return INLINE_POST_URL_REGEX.findAll(text)
            .mapNotNull { parsePostOrCommentUrl(it.value.trimEnd(',', '.', ')', ']')) }
            .distinctBy { it.shortcode }
            .toList()
    }

    fun isStandaloneCommentId(rawInput: String): Boolean {
        return COMMENT_ID_REGEX.matches(rawInput.trim())
    }

    fun shortcodeToMediaId(shortcode: String): BigInteger? {
        if (shortcode.isBlank()) return null
        var id = BigInteger.ZERO
        val base = BigInteger.valueOf(64L)
        for (ch in shortcode) {
            val idx = IG_ALPHABET.indexOf(ch)
            if (idx < 0) return null
            id = id.multiply(base).add(BigInteger.valueOf(idx.toLong()))
        }
        return if (id > BigInteger.ZERO) id else null
    }

    fun mediaIdToShortcode(rawMediaId: String): String? {
        val numericPart = rawMediaId.trim().substringBefore("_")
        if (numericPart.isBlank() || !numericPart.all(Char::isDigit)) return null
        var value = runCatching { BigInteger(numericPart) }.getOrNull() ?: return null
        if (value <= BigInteger.ZERO) return null
        val base = BigInteger.valueOf(64L)
        val sb = StringBuilder()
        while (value > BigInteger.ZERO) {
            val divRem = value.divideAndRemainder(base)
            sb.append(IG_ALPHABET[divRem[1].toInt()])
            value = divRem[0]
        }
        return sb.reverse().toString().takeIf { it.length >= 5 }
    }

    fun buildCommentUrl(postType: String, shortcode: String, commentId: String): String {
        val safeType = if (postType == "reels") "reel" else postType
        return "https://www.instagram.com/$safeType/$shortcode/c/$commentId"
    }

    fun buildPostLikeReference(
        postType: String,
        shortcode: String,
        userId: String,
    ): String {
        val safeType = if (postType == "reels") "reel" else postType
        return "https://www.instagram.com/$safeType/$shortcode/l/$userId"
    }

    fun buildCommentLikeReference(
        postType: String,
        shortcode: String,
        commentId: String,
        userId: String,
    ): String {
        val safeType = if (postType == "reels") "reel" else postType
        return "https://www.instagram.com/$safeType/$shortcode/c/$commentId/l/$userId"
    }

    fun isSafeInstagramHttpsUrl(url: String): Boolean {
        return try {
            val uri = URI(url)
            uri.scheme.equals("https", ignoreCase = true) &&
                (uri.host?.lowercase() in ALLOWED_HOSTS ||
                    uri.host?.lowercase()?.endsWith(".instagram.com") == true ||
                    uri.host?.lowercase()?.endsWith(".cdninstagram.com") == true ||
                    uri.host?.lowercase()?.endsWith(".fbcdn.net") == true)
        } catch (_: Exception) {
            false
        }
    }
}
