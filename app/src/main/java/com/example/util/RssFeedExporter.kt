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

    fun toRssXml(
        tagName: String,
        posts: List<HashtagPost>,
        refreshIntervalLabel: String = "هر ۲ ساعت",
        ttlMinutes: Int = 120,
    ): String {
        val cleanTag = InstagramUrlParser.normalizeHashtag(tagName).ifBlank { "instagram" }
        val channelLink = "https://www.instagram.com/explore/tags/$cleanTag/"
        val sb = StringBuilder(posts.size * 512 + 512)
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" xmlns:atom=\"http://www.w3.org/2005/Atom\">")
        sb.appendLine("  <channel>")
        sb.appendLine("    <title>${xmlEscape("#$cleanTag • فید آنلاین RSS اینستاکامینت")}</title>")
        sb.appendLine("    <link>${xmlEscape(channelLink)}</link>")
        sb.appendLine("    <description>${xmlEscape("پست‌های پایش‌شده برای هشتگ #$cleanTag (بروزرسانی خودکار $refreshIntervalLabel)")}</description>")
        sb.appendLine("    <language>fa-IR</language>")
        sb.appendLine("    <lastBuildDate>${rfc822Date(System.currentTimeMillis())}</lastBuildDate>")
        sb.appendLine("    <ttl>${ttlMinutes.coerceAtLeast(1)}</ttl>")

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

    fun toLiveHtmlPage(
        tagName: String,
        posts: List<HashtagPost>,
        rssUrl: String,
        refreshSeconds: Int = 30,
    ): String {
        val cleanTag = InstagramUrlParser.normalizeHashtag(tagName)
        val title = if (cleanTag.isBlank()) "فید زنده RSS اینستاکامینت" else "#$cleanTag • فید زنده RSS"
        val itemsHtml = posts.take(100).joinToString("\n") { post ->
            val user = xmlEscape(post.ownerUsername.ifBlank { "instagram" })
            val cap = xmlEscape(post.caption.take(260))
            val link = xmlEscape(post.postUrl)
            val tagBadge = xmlEscape("#${post.tagName}")
            val thumbHtml = if (post.thumbnailUrl.isNotBlank()) {
                "<img src=\"${xmlEscape(post.thumbnailUrl)}\" style=\"width:72px;height:72px;object-fit:cover;border-radius:10px;\"/>"
            } else {
                ""
            }
            """
            <article style="background:#fff;border:1px solid #eceef2;border-radius:14px;padding:12px;margin-bottom:10px;display:flex;gap:12px;align-items:flex-start;">
              $thumbHtml
              <div style="flex:1;min-width:0;">
                <div style="font-weight:700;color:#111827;">@$user <span style="font-size:12px;color:#0ea5e9;">$tagBadge</span></div>
                <p style="margin:6px 0;color:#374151;font-size:14px;white-space:pre-line;">$cap</p>
                <div style="font-size:12px;color:#6b7280;">❤️ ${post.likeCount} &nbsp;|&nbsp; 💬 ${post.commentCount} &nbsp;|&nbsp; <a href="$link" target="_blank">مشاهده در اینستاگرام</a></div>
              </div>
            </article>
            """.trimIndent()
        }.ifBlank {
            "<p style=\"color:#6b7280;\">هنوز پستی در این فید ثبت نشده است.</p>"
        }

        return """
            <!DOCTYPE html>
            <html lang="fa" dir="rtl">
            <head>
              <meta charset="UTF-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <meta http-equiv="refresh" content="${refreshSeconds.coerceIn(10, 3600)}"/>
              <title>${xmlEscape(title)}</title>
            </head>
            <body style="font-family:sans-serif;background:#f7f8fb;margin:0;padding:16px;color:#111827;">
              <div style="max-width:740px;margin:0 auto;">
                <h2 style="margin:0 0 6px;">${xmlEscape(title)}</h2>
                <div style="font-size:13px;color:#4b5563;margin-bottom:14px;">
                  آدرس XML برای فیدخوان‌ها: <a href="${xmlEscape(rssUrl)}" dir="ltr">${xmlEscape(rssUrl)}</a>
                </div>
                $itemsHtml
              </div>
            </body>
            </html>
        """.trimIndent()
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
