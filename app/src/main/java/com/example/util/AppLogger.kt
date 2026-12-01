package com.example.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class LogLevel(val labelFa: String, val shortCode: String) {
    INFO("اطلاعات", "INFO"),
    SUCCESS("موفق", "OK"),
    WARN("هشدار", "WARN"),
    ERROR("خطا", "ERR"),
}

data class LogEntry(
    val id: Long,
    val timestampMillis: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val detail: String = "",
)

object AppLogger {

    private const val MAX_ENTRIES = 400
    private val nextId = AtomicLong(1L)
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val sessionCookieRegex =
        Regex("(?i)(sessionid|csrftoken|rur|ds_user_id|mid|datr)=([^;\\s&]+)")
    private val telegramBotTokenRegex =
        Regex("\\bbot(\\d{5,15}):([A-Za-z0-9_-]{12,})\\b")

    fun log(
        level: LogLevel,
        tag: String,
        message: String,
        detail: String = "",
    ) {
        val entry = LogEntry(
            id = nextId.getAndIncrement(),
            timestampMillis = System.currentTimeMillis(),
            level = level,
            tag = tag.trim().ifBlank { "App" },
            message = sanitize(message.trim()),
            detail = sanitize(detail.trim()).take(1500),
        )
        _entries.update { current ->
            (listOf(entry) + current).take(MAX_ENTRIES)
        }
    }

    fun info(tag: String, message: String, detail: String = "") =
        log(LogLevel.INFO, tag, message, detail)

    fun success(tag: String, message: String, detail: String = "") =
        log(LogLevel.SUCCESS, tag, message, detail)

    fun warn(tag: String, message: String, detail: String = "") =
        log(LogLevel.WARN, tag, message, detail)

    fun error(tag: String, message: String, detail: String = "") =
        log(LogLevel.ERROR, tag, message, detail)

    fun clear() {
        _entries.value = emptyList()
    }

    fun sanitize(raw: String): String {
        if (raw.isBlank()) return raw
        var cleaned = sessionCookieRegex.replace(raw) { match ->
            val key = match.groupValues[1]
            val value = match.groupValues[2]
            if (key.equals("ds_user_id", ignoreCase = true)) {
                "$key=$value"
            } else {
                "$key=${maskSecret(value)}"
            }
        }
        cleaned = telegramBotTokenRegex.replace(cleaned) { match ->
            "bot${match.groupValues[1]}:${maskSecret(match.groupValues[2])}"
        }
        return cleaned
    }

    private fun maskSecret(secret: String): String {
        val clean = secret.trim()
        if (clean.length <= 8) return "***"
        return "${clean.take(4)}***${clean.takeLast(4)}"
    }

    fun exportText(entriesList: List<LogEntry> = _entries.value): String {
        if (entriesList.isEmpty()) return "لاگی ثبت نشده است."
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            entriesList.forEach { e ->
                val ts = sdf.format(Date(e.timestampMillis))
                append("[$ts] [${e.level.shortCode}] [${e.tag}] ${e.message}")
                if (e.detail.isNotBlank()) {
                    append("\n  ↳ ${e.detail.replace("\n", " | ")}")
                }
                append("\n")
            }
        }.trim()
    }
}
