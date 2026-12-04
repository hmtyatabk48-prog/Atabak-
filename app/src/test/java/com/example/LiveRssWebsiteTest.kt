package com.example

import com.example.domain.model.HashtagPost
import com.example.util.RssFeedExporter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveRssWebsiteTest {

    @Test
    fun toLiveHtmlPage_outputsInteractiveHtmlCssJsPollingDashboard() {
        val samplePosts = listOf(
            HashtagPost(
                id = "p_1",
                tagName = "tehran",
                mediaId = "11223344",
                shortcode = "DdURPsZsMYj",
                postUrl = "https://www.instagram.com/p/DdURPsZsMYj/",
                ownerUsername = "ali_dev",
                ownerFullName = "علی",
                caption = "پست تستی اول </script>",
                thumbnailUrl = "https://example.com/1.jpg",
                takenAtUtc = 1735689600L,
                likeCount = 25,
                commentCount = 4,
                discoveredAtMillis = 1735689600000L,
                isNew = true,
                sentToTelegram = false,
            ),
        )

        val html = RssFeedExporter.toLiveHtmlPage(
            tagName = "tehran",
            posts = samplePosts,
            rssUrl = "http://127.0.0.1:8765/rss.xml?tag=tehran",
            refreshSeconds = 30,
        )

        assertTrue(html.contains("<!DOCTYPE html>"))
        assertTrue(html.contains("dir=\"rtl\""))
        assertTrue(html.contains("/api/posts.json"))
        assertTrue(html.contains("<style>"))
        assertTrue(html.contains("<script>"))
        assertTrue(html.contains("localStorage"))
        assertTrue(html.contains("DdURPsZsMYj"))
        assertFalse(html.contains("<meta http-equiv=\"refresh\""))
        assertFalse(html.contains("پست تستی اول </script>"))
        assertTrue(html.contains("<\\/script>"))
    }
}
