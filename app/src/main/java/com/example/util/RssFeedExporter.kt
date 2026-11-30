package com.example.util

import com.example.domain.model.HashtagPost
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object RssFeedExporter {

    private fun rfc822Date(epochMillis: Long): String {
        val safeMillis = if (epochMillis > 0L) epochMillis else System.currentTimeMillis()
        val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(safeMillis))
    }

    fun toRssXml(tagName: String, posts: List<HashtagPost>): String {
        val cleanTag = InstagramUrlParser.normalizeHashtag(tagName).ifBlank { "instagram" }
        val channelLink = "https://www.instagram.com/explore/tags/$cleanTag/"
        val sb = StringBuilder(posts.size * 512 + 512)
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\">")
        sb.appendLine("  <channel>")
        sb.appendLine("    <title>${xmlEscape("#$cleanTag • فید RSS اینستاکامینت")}</title>")
        sb.appendLine("    <link>${xmlEscape(channelLink)}</link>")
        sb.appendLine("    <description>${xmlEscape("پست‌های پایش‌شده برای هشتگ #$cleanTag (بروزرسانی خودکار هر ۲ ساعت)")}</description>")
        sb.appendLine("    <language>fa-IR</language>")
        sb.appendLine("    <lastBuildDate>${rfc822Date(System.currentTimeMillis())}</lastBuildDate>")
        sb.appendLine("    <ttl>120</ttl>")

        posts.forEach { post ->
            val titleSnippet = post.caption.lineSequence().firstOrNull()?.take(90)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "پست جدید از @${post.ownerUsername}"
            val itemDateMillis = if (post.takenAtUtc > 0L) post.takenAtUtc * 1000L else post.discoveredAtMillis
            val descHtml = buildString {
                if (post.ownerUsername.isNotBlank()) {
                    append("کاربر: @").append(post.ownerUsername)
                    if (post.ownerFullName.isNotBlank()) append(" (${post.ownerFullName})")
                    append("\n")
                }
                if (post.caption.isNotBlank()) {
                    append(post.caption).append("\n\n")
                }
                append("لایک: ").append(post.likeCount)
                append(" | کامنت: ").append(post.commentCount)
                append("\nلینک: ").append(post.postUrl)
            }
            sb.appendLine("    <item>")
            sb.appendLine("      <title>${xmlEscape("@${post.ownerUsername}: $titleSnippet")}</title>")
            sb.appendLine("      <link>${xmlEscape(post.postUrl)}</link>")
            sb.appendLine("      <guid isPermaLink=\"true\">${xmlEscape(post.postUrl)}</guid>")
            sb.appendLine("      <pubDate>${rfc822Date(itemDateMillis)}</pubDate>")
            sb.appendLine("      <description>${xmlEscape(descHtml)}</description>")
            if (post.thumbnailUrl.isNotBlank()) {
                sb.appendLine("      <media:content url=\"${xmlEscape(post.thumbnailUrl)}\" medium=\"image\"/>")
            }
            sb.appendLine("    </item>")
        }

        sb.appendLine("  </channel>")
        sb.append("</rss>")
        return sb.toString()
    }

    private fun xmlEscape(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (ch in value) {
            val code = ch.code
            val validXmlChar = code == 0x9 || code == 0xA || code == 0xD ||
                (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)
            if (!validXmlChar) continue
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
