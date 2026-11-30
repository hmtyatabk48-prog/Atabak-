package com.example

import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.ExtractionType
import com.example.domain.model.HashtagPost
import com.example.domain.model.InstagramAccount
import com.example.util.ExcelXlsxExporter
import com.example.util.HtmlReportExporter
import com.example.util.JsonExporter
import com.example.util.RssFeedExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ReportExportersTest {

    private fun sampleBatch(): ExtractionBatch {
        val commentUrl = "https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905"
        return ExtractionBatch(
            batchId = "b1",
            postUrl = "https://www.instagram.com/p/DdURPsZsMYj/",
            postType = "p",
            shortcode = "DdURPsZsMYj",
            mediaId = "1234567890",
            extractionType = ExtractionType.ALL,
            extractedAtMillis = 1735689600000L,
            totalComments = 1,
            totalReplies = 1,
            totalPostLikes = 0,
            totalCommentLikes = 0,
            items = listOf(
                ExtractedRecord(
                    uniqueKey = "COMMENT_1",
                    kind = ExtractedItemKind.COMMENT,
                    itemId = "18116096213055905",
                    parentCommentId = null,
                    targetCommentId = null,
                    userId = "1001",
                    username = "ali_test",
                    fullName = "علی تستی",
                    profilePicUrl = "https://example.com/a.jpg",
                    isVerified = true,
                    text = "عالی بود! </script><script>alert(1)</script> & عالی",
                    createdAtUtc = 1735689600L,
                    likeCount = 14,
                    replyCount = 1,
                    referenceUrl = commentUrl,
                ),
                ExtractedRecord(
                    uniqueKey = "REPLY_2",
                    kind = ExtractedItemKind.REPLY,
                    itemId = "18116096213055999",
                    parentCommentId = "18116096213055905",
                    targetCommentId = null,
                    userId = "1002",
                    username = "sara_test",
                    fullName = "سارا",
                    profilePicUrl = "",
                    isVerified = false,
                    text = "ممنون!",
                    createdAtUtc = 1735689700L,
                    likeCount = 3,
                    replyCount = 0,
                    referenceUrl = "https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055999",
                ),
            ),
        )
    }

    @Test
    fun xlsxExporter_createsValidOpenXmlZipEntries() {
        val batch = sampleBatch()
        val baos = ByteArrayOutputStream()
        ExcelXlsxExporter.writeXlsx(batch, baos)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        val sheet = entries["xl/worksheets/sheet1.xml"].orEmpty()
        assertTrue(sheet.contains("rightToLeft=\"1\""))
        assertTrue(sheet.contains("@ali_test"))
        assertTrue(sheet.contains("https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905"))
    }

    @Test
    fun jsonExporter_producesValidStructuredJson() {
        val jsonStr = JsonExporter.toJson(sampleBatch())
        assertTrue(jsonStr.contains("\"shortcode\": \"DdURPsZsMYj\""))
        assertTrue(jsonStr.contains("\"username\": \"ali_test\""))
        assertTrue(jsonStr.contains("\"totalItems\": 2"))
        assertTrue(jsonStr.contains("https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905"))
    }

    @Test
    fun htmlReportExporter_escapesScriptsAndIncludesInteractiveControls() {
        val html = HtmlReportExporter.toHtml(sampleBatch())
        assertTrue(html.contains("dir=\"rtl\""))
        assertTrue(html.contains("id=\"report-data\""))
        assertTrue(html.contains("copyLink"))
        assertFalse(html.contains("</script><script>alert(1)</script>"))
    }

    @Test
    fun instagramAccount_extractSessionIdReadsToken() {
        val acc = InstagramAccount(
            userId = "123",
            username = "tester",
            fullName = "Tester",
            profilePicUrl = "",
            sessionCookie = "csrftoken=abc; sessionid=123%3Axyz%3A27; ds_user_id=123",
            csrfToken = "abc",
            connectedAtMillis = 0L,
        )
        assertEquals("123%3Axyz%3A27", acc.extractSessionId())
    }

    @Test
    fun rssFeedExporter_generatesValidRss20XmlAndEscapesSpecialChars() {
        val posts = listOf(
            HashtagPost(
                id = "t1",
                tagName = "tehran",
                mediaId = "999",
                shortcode = "DdURPsZsMYj",
                postUrl = "https://www.instagram.com/p/DdURPsZsMYj/",
                ownerUsername = "ali_dev",
                ownerFullName = "علی توسعه‌دهنده",
                caption = "تست <بزرگ> & \"کوتیشن\"",
                thumbnailUrl = "https://example.com/pic.jpg",
                takenAtUtc = 1735689600L,
                likeCount = 42,
                commentCount = 7,
                discoveredAtMillis = 1735689600000L,
                isNew = true,
                sentToTelegram = false,
            ),
        )
        val xml = RssFeedExporter.toRssXml("tehran", posts)
        assertTrue(xml.contains("<rss version=\"2.0\""))
        assertTrue(xml.contains("<channel>"))
        assertTrue(xml.contains("<ttl>120</ttl>"))
        assertTrue(xml.contains("<item>"))
        assertTrue(xml.contains("https://www.instagram.com/p/DdURPsZsMYj/"))
        assertTrue(xml.contains("&lt;بزرگ&gt; &amp;"))
    }
}
