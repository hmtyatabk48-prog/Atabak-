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
}
