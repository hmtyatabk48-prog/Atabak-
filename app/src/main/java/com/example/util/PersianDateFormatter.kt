package com.example.util

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

object PersianDateFormatter {

    private val PERSIAN_MONTHS = arrayOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    fun formatTimestamp(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return "نامشخص"
        val millis = epochSeconds * 1000L
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = millis
        }
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)

        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        val dateStr = "%04d/%02d/%02d - %02d:%02d".format(jy, jm, jd, hour, minute)
        val rel = formatRelative(epochSeconds)
        return if (rel.isNotEmpty()) "$dateStr ($rel)" else dateStr
    }

    fun formatCompactJalali(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return "نامشخص"
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = epochSeconds * 1000L
        }
        val (jy, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        return "%04d/%02d/%02d %02d:%02d".format(jy, jm, jd, hour, minute)
    }

    fun formatJalaliMonthDay(epochMillis: Long): String {
        if (epochMillis <= 0L) return "نامشخص"
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = epochMillis
        }
        val (jy, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
        val monthName = PERSIAN_MONTHS.getOrElse(jm - 1) { jm.toString() }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        return "$jd $monthName $jy • %02d:%02d".format(hour, minute)
    }

    fun formatRelative(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return ""
        val nowSeconds = System.currentTimeMillis() / 1000L
        val diff = nowSeconds - epochSeconds
        if (diff < 0) return ""
        return when {
            diff < 60 -> "هم‌اکنون"
            diff < 3600 -> "${diff / 60} دقیقه پیش"
            diff < 86400 -> "${diff / 3600} ساعت پیش"
            diff < 2592000 -> "${diff / 86400} روز پیش"
            diff < 31536000 -> "${diff / 2592000} ماه پیش"
            else -> "${diff / 31536000} سال پیش"
        }
    }

    fun formatCount(value: Int): String {
        return when {
            value >= 1_000_000 -> "%.1fM".format(value / 1_000_000.0)
            value >= 10_000 -> "%.1fK".format(value / 1_000.0)
            else -> value.toString()
        }
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        var gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
            ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + 33 * (days / 12053)
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm: Int
        val jd: Int
        if (days < 186) {
            jm = 1 + (days / 31)
            jd = 1 + (days % 31)
        } else {
            jm = 7 + ((days - 186) / 30)
            jd = 1 + ((days - 186) % 30)
        }
        return Triple(abs(jy), jm, jd)
    }
}
