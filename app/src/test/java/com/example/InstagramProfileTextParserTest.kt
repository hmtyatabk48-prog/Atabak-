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

    @Test
    fun extractsHashtagTotalCount_inEnglishAndPersian() {
        assertEquals(
            125000L,
            InstagramProfileTextParser.extractHashtagTotalCount("#mashhadi\n125K posts", "mashhadi"),
        )
        assertEquals(
            48200L,
            InstagramProfileTextParser.extractHashtagTotalCount("#مشهدی\n۴۸٫۲ هزار پست", "مشهدی"),
        )
    }

    @Test
    fun extractsAboutAccountDetailsFromModalText() {
        val en = InstagramProfileTextParser.extractAboutAccountFromDialogText(
            """
            About this account
            Date joined
            September 2019
            Account based in
            Iran
            Former usernames
            3
            """.trimIndent(),
        )
        assertEquals("September 2019", en.dateJoinedLabel)
        assertEquals("3 بار", en.formerUsernamesCountLabel)
        assertEquals("Iran", en.accountCountryLabel)

        val fa = InstagramProfileTextParser.extractAboutAccountFromDialogText(
            """
            درباره این حساب
            تاریخ پیوستن
            مهر ۱۳۹۹
            نام‌های کاربری قبلی
            ۲
            حساب مستقر در
            توسط اینستاگرام منتشر نشده
            """.trimIndent(),
        )
        assertEquals("مهر 1399", fa.dateJoinedLabel)
        assertEquals("2 بار", fa.formerUsernamesCountLabel)
        assertEquals("توسط اینستاگرام منتشر نشده", fa.accountCountryLabel)

        val notSharedEn = InstagramProfileTextParser.extractAboutAccountFromDialogText(
            """
            About this account
            Date joined
            August 2021
            Account based in
            Not shared
            Former usernames
            None
            """.trimIndent(),
        )
        assertEquals("August 2021", notSharedEn.dateJoinedLabel)
        assertEquals("0 بار", notSharedEn.formerUsernamesCountLabel)
        assertEquals("توسط اینستاگرام منتشر نشده", notSharedEn.accountCountryLabel)
    }

    @Test
    fun stripsBidiMarkersAndNormalizesNumericId() {
        val raw = "\u200F۱۷۳\u202A۵۶۰\u202C۴۲۰\u200E"
        assertEquals("173560420", InstagramProfileTextParser.normalizeDigits(raw))
    }
}
