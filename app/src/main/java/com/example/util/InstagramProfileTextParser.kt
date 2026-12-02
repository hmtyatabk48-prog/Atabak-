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

data class ParsedAboutAccountDomInfo(
    val dateJoinedLabel: String = "",
    val formerUsernamesCountLabel: String = "",
    val accountCountryLabel: String = "",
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
                '\u200E', '\u200F', in '\u202A'..'\u202E', in '\u2066'..'\u2069' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parseHumanCountLong(rawCount: String): Long {
        val normalized = normalizeDigits(rawCount)
            .trim()
            .replace(",", "")
            .replace(" ", "")
        if (normalized.isBlank()) return 0L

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
        val value = numStr.toDoubleOrNull() ?: return 0L
        return (value * multiplier).toLong().coerceAtLeast(0L)
    }

    fun parseHumanCount(rawCount: String): Int {
        return parseHumanCountLong(rawCount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun extractHashtagTotalCount(text: String, tagName: String = ""): Long {
        if (text.isBlank()) return 0L
        val normalized = normalizeDigits(text)
        val countToken = "([\\d.,]+\\s*(?:[KMBkmb]|هزار|میلیون|میلیارد)?)"

        val directMatch = Regex(
            "$countToken\\s*(?:posts?|پست[‌\\u200C\\s]*ها|پست)",
            RegexOption.IGNORE_CASE,
        ).find(normalized)
            ?: Regex(
                "(?:posts?|پست[‌\\u200C\\s]*ها|پست)[\\s:]+$countToken",
                RegexOption.IGNORE_CASE,
            ).find(normalized)

        val directCount = directMatch?.groupValues?.getOrNull(1)?.let { parseHumanCountLong(it) } ?: 0L
        if (directCount > 0L) return directCount

        if (tagName.isNotBlank()) {
            val clean = Regex.escape(tagName.removePrefix("#"))
            val nearTag = Regex("#?$clean[^\\n]{0,80}?$countToken", RegexOption.IGNORE_CASE)
                .find(normalized)
                ?.groupValues
                ?.getOrNull(1)
                ?.let { parseHumanCountLong(it) } ?: 0L
            if (nearTag > 0L) return nearTag
        }
        return 0L
    }

    fun extractAboutAccountFromDialogText(dialogText: String): ParsedAboutAccountDomInfo {
        if (dialogText.isBlank()) return ParsedAboutAccountDomInfo()
        val normalized = normalizeDigits(dialogText)
        val lines = normalized.lines().map { it.trim() }.filter { it.isNotBlank() }

        var dateJoined = ""
        var formerCount = ""
        var country = ""

        val monthYearRegex = Regex(
            "(?:January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\\s+20\\d{2}",
            RegexOption.IGNORE_CASE,
        )
        val persianDateRegex = Regex(
            "(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند)(?:\\s+[0-9]{4})?",
        )

        for (i in lines.indices) {
            val line = lines[i]
            val nextLine = lines.getOrNull(i + 1).orEmpty()

            if (dateJoined.isBlank() &&
                (line.contains("Date joined", ignoreCase = true) ||
                    line.contains("تاریخ پیوستن") ||
                    line.contains("تاریخ عضویت") ||
                    line.contains("سال ساخت"))
            ) {
                val combined = "$line $nextLine"
                dateJoined = monthYearRegex.find(combined)?.value
                    ?: persianDateRegex.find(combined)?.value
                    ?: Regex("\\b20\\d{2}\\b|\\b13[89]\\d\\b|\\b14[01]\\d\\b").find(combined)?.value
                    ?: nextLine.takeIf {
                        it.isNotBlank() &&
                            it.length <= 42 &&
                            !it.contains("Former", ignoreCase = true) &&
                            !it.contains("Account based", ignoreCase = true) &&
                            !it.contains("حساب مستقر")
                    }.orEmpty()
            }

            if (formerCount.isBlank() &&
                (line.contains("Former usernames", ignoreCase = true) ||
                    line.contains("نام‌های کاربری قبلی") ||
                    line.contains("نام کاربری قبلی") ||
                    line.contains("تغییر نام کاربری") ||
                    line.contains("تغییر آیدی"))
            ) {
                val inlineNum = Regex("(\\d{1,3})").find(line)?.groupValues?.getOrNull(1)
                    ?: Regex("(\\d{1,3})").find(nextLine)?.groupValues?.getOrNull(1)
                if (!inlineNum.isNullOrBlank()) {
                    formerCount = "$inlineNum بار"
                } else if (nextLine.contains("None", ignoreCase = true) ||
                    nextLine.contains("هیچ") ||
                    nextLine.contains("ندارد") ||
                    nextLine.contains("No former", ignoreCase = true)
                ) {
                    formerCount = "0 بار"
                }
            }

            if (country.isBlank() &&
                (line.contains("Account based in", ignoreCase = true) ||
                    line.contains("حساب مستقر در") ||
                    line.contains("کشور مدیریت") ||
                    line.contains("موقعیت حساب") ||
                    line.contains("محل سکونت") ||
                    line.contains("مستقر در") ||
                    line.contains("کشور"))
            ) {
                val afterColon = line.substringAfter(":", "").trim()
                val candidate = afterColon.ifBlank { nextLine }
                if (candidate.contains("Not shared", ignoreCase = true) ||
                    candidate.contains("منتشر نشده") ||
                    candidate.contains("نمایش داده نشده")
                ) {
                    country = "توسط اینستاگرام منتشر نشده"
                } else if (candidate.isNotBlank() &&
                    !candidate.contains("Date joined", ignoreCase = true) &&
                    !candidate.contains("Former usernames", ignoreCase = true) &&
                    !candidate.contains("تاریخ پیوستن") &&
                    !candidate.contains("نام‌های کاربری قبلی") &&
                    candidate.length <= 60
                ) {
                    country = candidate
                }
            }
        }

        if (dateJoined.isBlank()) {
            dateJoined = monthYearRegex.find(normalized)?.value
                ?: persianDateRegex.find(normalized)?.value
                ?: ""
        }

        return ParsedAboutAccountDomInfo(
            dateJoinedLabel = dateJoined,
            formerUsernamesCountLabel = formerCount,
            accountCountryLabel = country,
        )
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
