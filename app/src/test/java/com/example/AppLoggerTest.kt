package com.example

import com.example.util.AppLogger
import com.example.util.LogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppLoggerTest {

    @Before
    fun reset() {
        AppLogger.clear()
    }

    @Test
    fun sanitizeMasksSensitiveCookiesAndBotTokens() {
        val rawCookie = "ds_user_id=123456; sessionid=9988776655%3AabcDEF123456%3A24; csrftoken=xyzTokenSecret9988; rur=PRN"
        val sanitizedCookie = AppLogger.sanitize(rawCookie)

        assertTrue(sanitizedCookie.contains("ds_user_id=123456"))
        assertFalse(sanitizedCookie.contains("9988776655%3AabcDEF123456%3A24"))
        assertFalse(sanitizedCookie.contains("xyzTokenSecret9988"))

        val rawTelegram = "https://api.telegram.org/bot712345678:AAHSecretBotTokenKey998877/sendMessage"
        val sanitizedTelegram = AppLogger.sanitize(rawTelegram)
        assertTrue(sanitizedTelegram.contains("bot712345678:"))
        assertFalse(sanitizedTelegram.contains("AAHSecretBotTokenKey998877"))
    }

    @Test
    fun ringBufferCapsAt400InReverseChronologicalOrder() {
        for (i in 1..450) {
            AppLogger.info("Test", "msg $i", "detail $i")
        }
        val items = AppLogger.entries.value
        assertEquals(400, items.size)
        assertEquals("msg 450", items.first().message)
        assertEquals("msg 51", items.last().message)
    }

    @Test
    fun exportTextFormatsEntriesCleanly() {
        AppLogger.error("Auth", "نشست منقضی شد", "HTTP 401")
        val exported = AppLogger.exportText()
        assertTrue(exported.contains("[ERR] [Auth] نشست منقضی شد"))
        assertTrue(exported.contains("HTTP 401"))
        assertEquals(LogLevel.ERROR, AppLogger.entries.value.first().level)
    }
}
