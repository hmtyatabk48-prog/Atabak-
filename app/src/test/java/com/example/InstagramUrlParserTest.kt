package com.example

import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramUrlParserTest {

    @Test
    fun parsePostUrl_extractsShortcodeAndMediaId() {
        val parsed = InstagramUrlParser.parsePostOrCommentUrl(
            "https://www.instagram.com/p/DdURPsZsMYj/?igsh=abc",
        )
        assertNotNull(parsed)
        assertEquals("p", parsed?.postType)
        assertEquals("DdURPsZsMYj", parsed?.shortcode)
        assertNull(parsed?.commentId)
        assertEquals("https://www.instagram.com/p/DdURPsZsMYj/", parsed?.canonicalPostUrl)
    }

    @Test
    fun parseReelUrl_normalizesReelsToReel() {
        val parsed = InstagramUrlParser.parsePostOrCommentUrl(
            "https://instagram.com/reels/C8xYzAb1234/",
        )
        assertNotNull(parsed)
        assertEquals("reel", parsed?.postType)
        assertEquals("C8xYzAb1234", parsed?.shortcode)
    }

    @Test
    fun parseCommentUrl_extractsCommentId() {
        val parsed = InstagramUrlParser.parsePostOrCommentUrl(
            "https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905",
        )
        assertNotNull(parsed)
        assertEquals("DdURPsZsMYj", parsed?.shortcode)
        assertEquals("18116096213055905", parsed?.commentId)
    }

    @Test
    fun parseReplyUrl_extractsReplyId() {
        val parsed = InstagramUrlParser.parsePostOrCommentUrl(
            "https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905/r/18099988877766655/",
        )
        assertNotNull(parsed)
        assertEquals("DdURPsZsMYj", parsed?.shortcode)
        assertEquals("18099988877766655", parsed?.commentId)
    }

    @Test
    fun parseInvalidUrl_returnsNull() {
        assertNull(InstagramUrlParser.parsePostOrCommentUrl("https://google.com/p/DdURPsZsMYj"))
        assertNull(InstagramUrlParser.parsePostOrCommentUrl("https://www.instagram.com/cristiano/"))
        assertNull(InstagramUrlParser.parsePostOrCommentUrl("javascript:alert(1)"))
        assertNull(InstagramUrlParser.parsePostOrCommentUrl(""))
    }

    @Test
    fun standaloneCommentId_validatesNumericIds() {
        assertTrue(InstagramUrlParser.isStandaloneCommentId("18116096213055905"))
        assertFalse(InstagramUrlParser.isStandaloneCommentId("abc123"))
        assertFalse(InstagramUrlParser.isStandaloneCommentId("123"))
    }

    @Test
    fun jalaliFormatter_formatsValidEpoch() {
        val formatted = PersianDateFormatter.formatCompactJalali(1735689600L)
        assertTrue(formatted.startsWith("1403/10/12"))
    }

    @Test
    fun parseProfileInput_handlesNumericIdUsernameAndUrl() {
        val numeric = InstagramUrlParser.parseProfileInput("25025320")
        assertTrue(numeric is com.example.util.ProfileLookupTarget.ByUserId)
        assertEquals("25025320", (numeric as com.example.util.ProfileLookupTarget.ByUserId).userId)

        val atUser = InstagramUrlParser.parseProfileInput("@Cristiano")
        assertTrue(atUser is com.example.util.ProfileLookupTarget.ByUsername)
        assertEquals("cristiano", (atUser as com.example.util.ProfileLookupTarget.ByUsername).username)

        val urlUser = InstagramUrlParser.parseProfileInput("https://www.instagram.com/nasa/?igsh=123")
        assertTrue(urlUser is com.example.util.ProfileLookupTarget.ByUsername)
        assertEquals("nasa", (urlUser as com.example.util.ProfileLookupTarget.ByUsername).username)

        val lqvpUser = InstagramUrlParser.parseProfileInput("https://www.instagram.com/atajsgf?lqvp=MXZnb3k3Ymtjdm5weA==")
        assertTrue(lqvpUser is com.example.util.ProfileLookupTarget.ByUsername)
        assertEquals("atajsgf", (lqvpUser as com.example.util.ProfileLookupTarget.ByUsername).username)

        val avptBidiUser = InstagramUrlParser.parseProfileInput("\u200Fhttps://www.instagram.com/atajsgf?avpt=MXZnb3k3Ymtjdm5weA==\u200E")
        assertTrue(avptBidiUser is com.example.util.ProfileLookupTarget.ByUsername)
        assertEquals("atajsgf", (avptBidiUser as com.example.util.ProfileLookupTarget.ByUsername).username)

        assertNull(InstagramUrlParser.parseProfileInput("https://www.instagram.com/p/DdURPsZsMYj/"))
    }

    @Test
    fun normalizeHashtag_stripsHashWhitespaceAndLowercases() {
        assertEquals("tehran", InstagramUrlParser.normalizeHashtag("#Tehran"))
        assertEquals("ai_news", InstagramUrlParser.normalizeHashtag(" ai_news "))
        assertEquals("تهران", InstagramUrlParser.normalizeHashtag("#تهران"))
        assertEquals("مشهدی", InstagramUrlParser.normalizeHashtag("\u200F#مشهدی\u200E"))
        assertEquals("برنامه_نویسی", InstagramUrlParser.normalizeHashtag("  #برنامه_نویسی "))
    }

    @Test
    fun extractPostUrlsFromText_findsMultipleInstagramLinks() {
        val text = "سلام این پست‌ها رو ببین https://www.instagram.com/p/DdURPsZsMYj/ و https://instagram.com/reel/C8xYzAb1234/?utm_source=ig"
        val found = InstagramUrlParser.extractPostUrlsFromText(text)
        assertEquals(2, found.size)
        assertEquals("DdURPsZsMYj", found[0].shortcode)
        assertEquals("C8xYzAb1234", found[1].shortcode)
    }

    @Test
    fun parseShareAndRedirectUrls_extractsShortcode() {
        val shareReel = InstagramUrlParser.parsePostOrCommentUrl("https://www.instagram.com/share/reel/C8xYzAb1234/")
        assertNotNull(shareReel)
        assertEquals("reel", shareReel?.postType)
        assertEquals("C8xYzAb1234", shareReel?.shortcode)

        val lRedirect = InstagramUrlParser.parsePostOrCommentUrl(
            "https://l.instagram.com/?u=https%3A%2F%2Fwww.instagram.com%2Fp%2FDdURPsZsMYj%2F%3Figsh%3D123",
        )
        assertNotNull(lRedirect)
        assertEquals("p", lRedirect?.postType)
        assertEquals("DdURPsZsMYj", lRedirect?.shortcode)
    }

    @Test
    fun mediaIdToShortcode_roundTripsWithShortcodeToMediaId() {
        val shortcode = "DdURPsZsMYj"
        val mediaId = InstagramUrlParser.shortcodeToMediaId(shortcode)?.toString().orEmpty()
        assertEquals(shortcode, InstagramUrlParser.mediaIdToShortcode("${mediaId}_12345678"))
    }

    @Test
    fun extractPostUrlsFromText_handlesMultilineCommasDuplicatesAndShareLinks() {
        val multi = """
            https://www.instagram.com/p/DdURPsZsMYj/
            https://www.instagram.com/p/DdURPsZsMYj/?utm_source=ig
            https://instagram.com/reel/C8xYzAb1234/
            https://www.instagram.com/share/reel/AbCdEf98765/
        """.trimIndent()
        val found = InstagramUrlParser.extractPostUrlsFromText(multi)
        assertEquals(3, found.size)
        assertEquals(listOf("DdURPsZsMYj", "C8xYzAb1234", "AbCdEf98765"), found.map { it.shortcode })
    }
}
