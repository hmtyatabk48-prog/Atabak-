package com.example.util

import com.example.domain.model.ExtractionBatch

object CsvExporter {

    fun toCsv(batch: ExtractionBatch): String {
        val sb = StringBuilder()
        // UTF-8 BOM for proper Persian rendering in Excel
        sb.append('\uFEFF')
        sb.appendLine("نوع,شناسه والد,نام کاربری,نام کامل,متن کامنت,زمان ثبت,تعداد لایک,تعداد پاسخ,لینک / شناسه,لینک آواتار")
        for (item in batch.items) {
            sb.append(escape(item.kind.labelFa)).append(',')
            sb.append(escape(item.parentCommentId.orEmpty())).append(',')
            sb.append(escape("@${item.username}")).append(',')
            sb.append(escape(item.fullName)).append(',')
            sb.append(escape(item.text)).append(',')
            sb.append(escape(PersianDateFormatter.formatCompactJalali(item.createdAtUtc))).append(',')
            sb.append(item.likeCount).append(',')
            sb.append(item.replyCount).append(',')
            sb.append(escape(item.referenceUrl)).append(',')
            sb.append(escape(item.profilePicUrl))
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun escape(value: String): String {
        val cleaned = value.replace("\r\n", " ").replace("\n", " ")
        return "\"${cleaned.replace("\"", "\"\"")}\""
    }
}
