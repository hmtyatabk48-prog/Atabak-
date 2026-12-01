package com.example.util

import java.util.Locale

data class ParsedProfileDomInfo(
    val fullName: String = "",
    val biography: String = "",
    val followerCount: Int = 0,
    val followingCount: Int = 0,
    val postCount: Int = 0,
    val isPrivate: Boolean = false,
)

object InstagramProfileTextParser {

    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
                '٬', '،' -> sb.append(',')
                '٫' -> sb.append('.')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parseHumanCount(rawCount: String): Int {
        val normalized = normalizeDigits(rawCount)
            .trim()
            .replace(",", "")
            .replace(" ", "")
        if (normalized.isBlank()) return 0

        val lower = normalized.lowercase(Locale.US)
        val multiplier = when {
            lower.endsWith("b") || lower.endsWith("میلیارد") -> 1_000_000_000.0
            lower.endsWith("m") || lower.endsWith("میلیون") -> 1_000_000.0
            lower.endsWith("k") || lower.endsWith("هزار") -> 1_000.0
            else -> 1.0
        }
        val numStr = lower
            .removeSuffix("میلیارد")
            .removeSuffix("میلیون")
            .removeSuffix("هزار")
            .trimEnd('k', 'm', 'b')
        val value = numStr.toDoubleOrNull() ?: return 0
        return (value * multiplier).toInt().coerceAtLeast(0)
    }

    fun extractFromProfileSnapshot(
        username: String,
        title: String,
        ogTitle: String,
        ogDescription: String,
        description: String,
        renderedBodyText: String,
    ): ParsedProfileDomInfo {
        var fullName = ""
        var biography = ""
        var followers = 0
        var following = 0
        var posts = 0
        var isPrivate = false

        val titleCandidate = ogTitle.ifBlank { title }
        if (titleCandidate.contains("(@")) {
            fullName = titleCandidate.substringBefore("(@").trim()
        }

        val combinedMeta = listOf(ogDescription, description)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val normalizedMeta = normalizeDigits(combinedMeta)
        val normalizedBody = normalizeDigits(renderedBodyText)
        val combinedAll = "$normalizedMeta\n$normalizedBody"

        // English & Persian follower/following/post extraction
        val countToken = "([\\d.,]+\\s*(?:[KMBkmb]|هزار|میلیون|میلیارد)?)"

        if (followers == 0) {
            val m = Regex("$countToken\\s*(?:Followers|followers|فالوور|دنبال[\\s\\u200C]*کننده)", RegexOption.IGNORE_CASE)
                .find(combinedAll)
                ?: Regex("(?:Followers|فالوور|دنبال[\\s\\u200C]*کننده)[\\s:]+$countToken", RegexOption.IGNORE_CASE)
                    .find(combinedAll)
            m?.groupValues?.getOrNull(1)?.let { followers = parseHumanCount(it) }
        }

        if (following == 0) {
            val m = Regex("$countToken\\s*(?:Following|following|فالوینگ|دنبال[\\s\\u200C]*شونده|دنبال[\\s\\u200C]*شده)", RegexOption.IGNORE_CASE)
                .find(combinedAll)
                ?: Regex("(?:Following|فالوینگ|دنبال[\\s\\u200C]*شونده)[\\s:]+$countToken", RegexOption.IGNORE_CASE)
                    .find(combinedAll)
            m?.groupValues?.getOrNull(1)?.let { following = parseHumanCount(it) }
        }

        if (posts == 0) {
            val m = Regex("$countToken\\s*(?:Posts|posts|پست)", RegexOption.IGNORE_CASE)
                .find(combinedAll)
                ?: Regex("(?:Posts|پست)[\\s:]+$countToken", RegexOption.IGNORE_CASE)
                    .find(combinedAll)
            m?.groupValues?.getOrNull(1)?.let { posts = parseHumanCount(it) }
        }

        if (combinedAll.contains("This account is private", ignoreCase = true) ||
            combinedAll.contains("این حساب خصوصی است") ||
            combinedAll.contains("این صفحه خصوصی است") ||
            combinedAll.contains("حساب خصوصی است")
        ) {
            isPrivate = true
        }

        // Meta biography pattern: "... on Instagram: \"bio text\""
        val quoteBioMatch = Regex("on Instagram:\\s*[\"«](.+?)[\"»]\\s*$", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(combinedMeta)
        if (quoteBioMatch != null) {
            biography = quoteBioMatch.groupValues[1].trim()
        }

        // Body text fallback for bio if still blank: look between following/followers block and action buttons
        if (biography.isBlank() && renderedBodyText.isNotBlank()) {
            val lines = renderedBodyText.lines().map { it.trim() }.filter { it.isNotBlank() }
            val anchorIdx = lines.indexOfFirst { line ->
                val norm = normalizeDigits(line)
                norm.contains("following", ignoreCase = true) ||
                    norm.contains("دنبال") ||
                    norm.contains("فالوینگ")
            }
            if (anchorIdx >= 0) {
                val skipTokens = setOf(
                    "follow", "following", "message", "posts", "reels", "tagged",
                    "دنبال کردن", "ارسال پیام", "پیام", "پست‌ها", "ریلز", "برچسب‌خورده",
                    "this account is private", "این حساب خصوصی است",
                )
                val collected = mutableListOf<String>()
                for (i in (anchorIdx + 1) until minOf(lines.size, anchorIdx + 8)) {
                    val line = lines[i]
                    val lower = line.lowercase(Locale.US)
                    if (lower in skipTokens ||
                        lower == username.lowercase(Locale.US) ||
                        lower == "@${username.lowercase(Locale.US)}" ||
                        line.startsWith("Followed by", ignoreCase = true) ||
                        line.startsWith("دنبال‌شده توسط")
                    ) {
                        continue
                    }
                    if (line.equals("Posts", ignoreCase = true) ||
                        line.equals("Reels", ignoreCase = true) ||
                        line.equals("پست‌ها", ignoreCase = true)
                    ) {
                        break
                    }
                    collected.add(line)
                }
                if (collected.isNotEmpty() && fullName.isBlank() && collected.size >= 2) {
                    fullName = collected.first()
                    biography = collected.drop(1).joinToString("\n")
                } else if (collected.isNotEmpty()) {
                    biography = collected.joinToString("\n")
                }
            }
        }

        return ParsedProfileDomInfo(
            fullName = fullName,
            biography = biography,
            followerCount = followers,
            followingCount = following,
            postCount = posts,
            isPrivate = isPrivate,
        )
    }
}
