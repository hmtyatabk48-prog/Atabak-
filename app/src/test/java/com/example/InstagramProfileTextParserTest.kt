package com.example

import com.example.util.InstagramProfileTextParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramProfileTextParserTest {

    @Test
    fun parsesEnglishMetaCountsAndQuoteBio() {
        val parsed = InstagramProfileTextParser.extractFromProfileSnapshot(
            username = "atajsgf",
            title = "Ata (@atajsgf) • Instagram photos and videos",
            ogTitle = "Ata (@atajsgf) • Instagram photos and videos",
            ogDescription = "1,250 Followers, 340 Following, 42 Posts - See Instagram photos and videos from Ata (@atajsgf) on Instagram: \"Android & AI developer\"",
            description = "",
            renderedBodyText = "",
        )
        assertEquals("Ata", parsed.fullName)
        assertEquals(1250, parsed.followerCount)
        assertEquals(340, parsed.followingCount)
        assertEquals(42, parsed.postCount)
        assertEquals("Android & AI developer", parsed.biography)
    }

    @Test
    fun parsesPersianBodyTextCountsAndPrivateStatus() {
        val parsed = InstagramProfileTextParser.extractFromProfileSnapshot(
            username = "test_page",
            title = "",
            ogTitle = "",
            ogDescription = "",
            description = "",
            renderedBodyText = """
                test_page
                ۱۸ پست
                ۲٫۵ هزار دنبال‌کننده
                ۱۴۵ دنبال‌شده
                توضیحات بیوگرافی تست
                این حساب خصوصی است
            """.trimIndent(),
        )
        assertEquals(18, parsed.postCount)
        assertEquals(2500, parsed.followerCount)
        assertEquals(145, parsed.followingCount)
        assertTrue(parsed.isPrivate)
    }

    @Test
    fun normalizesPersianAndArabicDigits() {
        assertEquals(1500000, InstagramProfileTextParser.parseHumanCount("۱.۵M"))
        assertEquals(4820, InstagramProfileTextParser.parseHumanCount("۴٬۸۲۰"))
    }
}
