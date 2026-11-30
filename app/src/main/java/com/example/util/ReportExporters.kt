package com.example.util

import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractionBatch
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ExcelXlsxExporter {

    fun writeXlsx(batch: ExtractionBatch, outputStream: OutputStream) {
        ZipOutputStream(outputStream).use { zip ->
            zip.writeEntry("[Content_Types].xml", contentTypesXml())
            zip.writeEntry("_rels/.rels", rootRelsXml())
            zip.writeEntry("xl/workbook.xml", workbookXml())
            zip.writeEntry("xl/_rels/workbook.xml.rels", workbookRelsXml())
            zip.writeEntry("xl/styles.xml", stylesXml())
            zip.writeEntry("xl/worksheets/sheet1.xml", sheet1Xml(batch))
        }
    }

    private fun ZipOutputStream.writeEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun contentTypesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
          <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
          <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
          <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
        </Types>
    """.trimIndent()

    private fun rootRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
        </Relationships>
    """.trimIndent()

    private fun workbookXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <sheets>
            <sheet name="InstaComment" sheetId="1" r:id="rId1"/>
          </sheets>
        </workbook>
    """.trimIndent()

    private fun workbookRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
          <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
        </Relationships>
    """.trimIndent()

    private fun stylesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
          <fonts count="2">
            <font><sz val="11"/><name val="Tahoma"/></font>
            <font><b/><color rgb="FFFFFFFF"/><sz val="11"/><name val="Tahoma"/></font>
          </fonts>
          <fills count="3">
            <fill><patternFill patternType="none"/></fill>
            <fill><patternFill patternType="gray125"/></fill>
            <fill><patternFill patternType="solid"><fgColor rgb="FF2A143B"/><bgColor indexed="64"/></patternFill></fill>
          </fills>
          <borders count="1">
            <border><left/><right/><top/><bottom/><diagonal/></border>
          </borders>
          <cellStyleXfs count="1">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
          </cellStyleXfs>
          <cellXfs count="2">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
            <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
          </cellXfs>
        </styleSheet>
    """.trimIndent()

    private fun sheet1Xml(batch: ExtractionBatch): String {
        val sb = StringBuilder(batch.items.size * 380 + 1024)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        sb.append("<sheetViews><sheetView tabSelected=\"1\" rightToLeft=\"1\" workbookViewId=\"0\"/></sheetViews>")
        sb.append("<cols>")
        sb.append("<col min=\"1\" max=\"1\" width=\"8\" customWidth=\"1\"/>")
        sb.append("<col min=\"2\" max=\"2\" width=\"14\" customWidth=\"1\"/>")
        sb.append("<col min=\"3\" max=\"3\" width=\"22\" customWidth=\"1\"/>")
        sb.append("<col min=\"4\" max=\"4\" width=\"22\" customWidth=\"1\"/>")
        sb.append("<col min=\"5\" max=\"5\" width=\"22\" customWidth=\"1\"/>")
        sb.append("<col min=\"6\" max=\"6\" width=\"48\" customWidth=\"1\"/>")
        sb.append("<col min=\"7\" max=\"7\" width=\"20\" customWidth=\"1\"/>")
        sb.append("<col min=\"8\" max=\"8\" width=\"12\" customWidth=\"1\"/>")
        sb.append("<col min=\"9\" max=\"9\" width=\"12\" customWidth=\"1\"/>")
        sb.append("<col min=\"10\" max=\"10\" width=\"54\" customWidth=\"1\"/>")
        sb.append("<col min=\"11\" max=\"11\" width=\"22\" customWidth=\"1\"/>")
        sb.append("<col min=\"12\" max=\"12\" width=\"44\" customWidth=\"1\"/>")
        sb.append("</cols>")
        sb.append("<sheetData>")

        val headers = listOf(
            "ردیف",
            "نوع",
            "شناسه والد",
            "نام کاربری",
            "نام کامل",
            "متن کامنت",
            "زمان ثبت (شمسی)",
            "تعداد لایک",
            "تعداد پاسخ",
            "لینک مستقیم کامنت / مرجع",
            "شناسه آیتم",
            "لینک آواتار",
        )
        sb.append("<row r=\"1\">")
        headers.forEachIndexed { colIdx, title ->
            sb.appendStringCell(colRef(colIdx, 1), title, style = 1)
        }
        sb.append("</row>")

        batch.items.forEachIndexed { index, item ->
            val rowNum = index + 2
            sb.append("<row r=\"").append(rowNum).append("\">")
            sb.appendNumberCell(colRef(0, rowNum), index + 1)
            sb.appendStringCell(colRef(1, rowNum), item.kind.labelFa)
            sb.appendStringCell(colRef(2, rowNum), item.parentCommentId.orEmpty())
            sb.appendStringCell(colRef(3, rowNum), "@${item.username}")
            sb.appendStringCell(colRef(4, rowNum), item.fullName)
            sb.appendStringCell(colRef(5, rowNum), item.text)
            sb.appendStringCell(
                colRef(6, rowNum),
                if (item.createdAtUtc > 0L) PersianDateFormatter.formatCompactJalali(item.createdAtUtc) else "—",
            )
            sb.appendNumberCell(colRef(7, rowNum), item.likeCount)
            sb.appendNumberCell(colRef(8, rowNum), item.replyCount)
            sb.appendStringCell(colRef(9, rowNum), item.referenceUrl)
            sb.appendStringCell(colRef(10, rowNum), item.itemId)
            sb.appendStringCell(colRef(11, rowNum), item.profilePicUrl)
            sb.append("</row>")
        }

        sb.append("</sheetData>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun colRef(colIndexZeroBased: Int, rowOneBased: Int): String {
        val letter = ('A'.code + colIndexZeroBased).toChar()
        return "$letter$rowOneBased"
    }

    private fun StringBuilder.appendNumberCell(ref: String, number: Int) {
        append("<c r=\"").append(ref).append("\"><v>").append(number).append("</v></c>")
    }

    private fun StringBuilder.appendStringCell(ref: String, raw: String, style: Int = 0) {
        append("<c r=\"").append(ref).append("\" t=\"inlineStr\"")
        if (style > 0) append(" s=\"").append(style).append("\"")
        append("><is><t xml:space=\"preserve\">")
        append(xmlEscape(raw))
        append("</t></is></c>")
    }

    private fun xmlEscape(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            val code = ch.code
            val validXmlChar = code == 0x9 || code == 0xA || code == 0xD ||
                (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)
            if (!validXmlChar) continue
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

object JsonExporter {

    fun toJson(batch: ExtractionBatch): String {
        val sb = StringBuilder(batch.items.size * 320 + 512)
        sb.appendLine("{")
        sb.appendField("app", "اینستاکامینت", indent = 2, comma = true)
        sb.appendField("postUrl", batch.postUrl, indent = 2, comma = true)
        sb.appendField("postType", batch.postType, indent = 2, comma = true)
        sb.appendField("shortcode", batch.shortcode, indent = 2, comma = true)
        sb.appendField("mediaId", batch.mediaId, indent = 2, comma = true)
        sb.appendField("extractionType", batch.extractionType.name, indent = 2, comma = true)
        sb.appendField("extractionTypeFa", batch.extractionType.titleFa, indent = 2, comma = true)
        sb.appendNumberField("extractedAtMillis", batch.extractedAtMillis, indent = 2, comma = true)
        sb.appendField(
            "extractedAtJalali",
            PersianDateFormatter.formatJalaliMonthDay(batch.extractedAtMillis),
            indent = 2,
            comma = true,
        )
        sb.appendLine("  \"summary\": {")
        sb.appendNumberField("totalItems", batch.items.size.toLong(), indent = 4, comma = true)
        sb.appendNumberField("totalComments", batch.totalComments.toLong(), indent = 4, comma = true)
        sb.appendNumberField("totalReplies", batch.totalReplies.toLong(), indent = 4, comma = true)
        sb.appendNumberField("totalPostLikes", batch.totalPostLikes.toLong(), indent = 4, comma = true)
        sb.appendNumberField("totalCommentLikes", batch.totalCommentLikes.toLong(), indent = 4, comma = false)
        sb.appendLine("  },")
        sb.appendLine("  \"items\": [")
        batch.items.forEachIndexed { idx, item ->
            sb.appendLine("    {")
            sb.appendNumberField("index", (idx + 1).toLong(), indent = 6, comma = true)
            sb.appendField("kind", item.kind.name, indent = 6, comma = true)
            sb.appendField("kindFa", item.kind.labelFa, indent = 6, comma = true)
            sb.appendField("itemId", item.itemId, indent = 6, comma = true)
            sb.appendNullableField("parentCommentId", item.parentCommentId, indent = 6, comma = true)
            sb.appendNullableField("targetCommentId", item.targetCommentId, indent = 6, comma = true)
            sb.appendField("userId", item.userId, indent = 6, comma = true)
            sb.appendField("username", item.username, indent = 6, comma = true)
            sb.appendField("fullName", item.fullName, indent = 6, comma = true)
            sb.appendField("profilePicUrl", item.profilePicUrl, indent = 6, comma = true)
            sb.appendBooleanField("isVerified", item.isVerified, indent = 6, comma = true)
            sb.appendField("text", item.text, indent = 6, comma = true)
            sb.appendNumberField("createdAtUtc", item.createdAtUtc, indent = 6, comma = true)
            sb.appendField(
                "createdAtJalali",
                if (item.createdAtUtc > 0L) PersianDateFormatter.formatCompactJalali(item.createdAtUtc) else "",
                indent = 6,
                comma = true,
            )
            sb.appendNumberField("likeCount", item.likeCount.toLong(), indent = 6, comma = true)
            sb.appendNumberField("replyCount", item.replyCount.toLong(), indent = 6, comma = true)
            sb.appendField("referenceUrl", item.referenceUrl, indent = 6, comma = false)
            sb.append("    }")
            if (idx < batch.items.lastIndex) sb.appendLine(",") else sb.appendLine()
        }
        sb.appendLine("  ]")
        sb.append("}")
        return sb.toString()
    }

    private fun StringBuilder.appendField(key: String, value: String, indent: Int, comma: Boolean) {
        append(" ".repeat(indent)).append('"').append(jsonEscape(key)).append("\": \"")
        append(jsonEscape(value)).append('"')
        if (comma) append(',')
        appendLine()
    }

    private fun StringBuilder.appendNullableField(key: String, value: String?, indent: Int, comma: Boolean) {
        append(" ".repeat(indent)).append('"').append(jsonEscape(key)).append("\": ")
        if (value == null) append("null") else append('"').append(jsonEscape(value)).append('"')
        if (comma) append(',')
        appendLine()
    }

    private fun StringBuilder.appendNumberField(key: String, value: Long, indent: Int, comma: Boolean) {
        append(" ".repeat(indent)).append('"').append(jsonEscape(key)).append("\": ").append(value)
        if (comma) append(',')
        appendLine()
    }

    private fun StringBuilder.appendBooleanField(key: String, value: Boolean, indent: Int, comma: Boolean) {
        append(" ".repeat(indent)).append('"').append(jsonEscape(key)).append("\": ").append(value)
        if (comma) append(',')
        appendLine()
    }

    private fun jsonEscape(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }
}

object HtmlReportExporter {

    fun toHtml(batch: ExtractionBatch): String {
        val safeEmbeddedJson = escapeJsonForHtmlScript(JsonExporter.toJson(batch))
        val titlePost = htmlEscape("/${batch.postType}/${batch.shortcode}")
        val extractionTitle = htmlEscape(batch.extractionType.titleFa)
        val extractedDate = htmlEscape(PersianDateFormatter.formatJalaliMonthDay(batch.extractedAtMillis))
        val safePostUrl = batch.postUrl.takeIf { InstagramUrlParser.isSafeInstagramHttpsUrl(it) }
            ?: "https://www.instagram.com/"

        return """
<!DOCTYPE html>
<html lang="fa" dir="rtl" data-theme="dark">
<head>
<meta charset="UTF-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1.0"/>
<title>گزارش اینستاکامینت • $titlePost</title>
<style>
  :root {
    --bg: #0f0918;
    --bg-2: #191028;
    --surface: rgba(29, 19, 46, 0.78);
    --surface-solid: #1e1430;
    --surface-soft: rgba(255, 255, 255, 0.05);
    --border: rgba(255, 255, 255, 0.11);
    --text: #f7f3ff;
    --muted: #b8aacf;
    --coral: #ff4d6d;
    --amber: #ff9f1c;
    --indigo: #7c5cff;
    --emerald: #10b981;
    --shadow: 0 20px 50px rgba(0, 0, 0, 0.45);
  }
  html[data-theme="light"] {
    --bg: #faf7ff;
    --bg-2: #f1eafb;
    --surface: rgba(255, 255, 255, 0.88);
    --surface-solid: #ffffff;
    --surface-soft: rgba(56, 30, 114, 0.05);
    --border: rgba(56, 30, 114, 0.12);
    --text: #1c1030;
    --muted: #655580;
    --shadow: 0 14px 36px rgba(45, 22, 85, 0.10);
  }
  * { box-sizing: border-box; }
  html { scroll-behavior: smooth; }
  body {
    margin: 0;
    min-height: 100vh;
    font-family: Vazirmatn, "IRANSans", system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    background: radial-gradient(circle at 12% 10%, rgba(255, 77, 109, 0.16), transparent 40%),
                radial-gradient(circle at 88% 15%, rgba(124, 92, 255, 0.18), transparent 42%),
                linear-gradient(160deg, var(--bg), var(--bg-2));
    color: var(--text);
    overflow-x: hidden;
    line-height: 1.65;
  }
  .ambient-orb {
    position: fixed;
    border-radius: 50%;
    filter: blur(75px);
    opacity: 0.35;
    pointer-events: none;
    z-index: 0;
    animation: floatOrb 16s ease-in-out infinite alternate;
  }
  .orb-1 { width: 340px; height: 340px; top: -80px; right: -80px; background: var(--coral); }
  .orb-2 { width: 300px; height: 300px; bottom: -60px; left: -60px; background: var(--indigo); animation-delay: -6s; }
  @keyframes floatOrb {
    0% { transform: translate(0, 0) scale(1); }
    100% { transform: translate(-28px, 24px) scale(1.12); }
  }
  @keyframes fadeSlideUp {
    from { opacity: 0; transform: translateY(16px); }
    to { opacity: 1; transform: translateY(0); }
  }
  @keyframes shimmerLine {
    0% { background-position: 200% 0; }
    100% { background-position: -200% 0; }
  }
  .container {
    position: relative;
    z-index: 1;
    max-width: 1180px;
    margin: 0 auto;
    padding: 24px 16px 70px;
  }
  .hero {
    position: relative;
    overflow: hidden;
    border-radius: 28px;
    padding: 26px;
    background: linear-gradient(135deg, rgba(255, 77, 109, 0.22), rgba(124, 92, 255, 0.24), rgba(255, 159, 28, 0.14));
    border: 1px solid var(--border);
    box-shadow: var(--shadow);
    backdrop-filter: blur(18px);
    animation: fadeSlideUp 0.55s ease-out both;
  }
  .hero::after {
    content: "";
    position: absolute;
    inset: 0 0 auto 0;
    height: 3px;
    background: linear-gradient(90deg, transparent, var(--coral), var(--amber), var(--indigo), transparent);
    background-size: 200% 100%;
    animation: shimmerLine 5s linear infinite;
  }
  .hero-top {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
  }
  .brand-pill {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    padding: 6px 14px;
    border-radius: 999px;
    background: rgba(255, 77, 109, 0.18);
    border: 1px solid rgba(255, 77, 109, 0.35);
    color: #fff;
    font-size: 0.82rem;
    font-weight: 700;
  }
  html[data-theme="light"] .brand-pill { color: #9c1638; }
  .hero-actions { display: flex; gap: 8px; flex-wrap: wrap; }
  .btn {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    padding: 9px 15px;
    border-radius: 14px;
    cursor: pointer;
    font-family: inherit;
    font-size: 0.85rem;
    font-weight: 600;
    text-decoration: none;
    transition: transform 0.18s ease, background 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
  }
  .btn:hover { transform: translateY(-2px); border-color: var(--coral); box-shadow: 0 8px 20px rgba(255, 77, 109, 0.22); }
  .btn:active { transform: scale(0.97); }
  .btn-primary {
    background: linear-gradient(135deg, var(--coral), #e6395b);
    border-color: transparent;
    color: #fff;
  }
  .hero h1 { margin: 14px 0 6px; font-size: clamp(1.35rem, 3vw, 2rem); font-weight: 800; }
  .hero-meta { color: var(--muted); font-size: 0.9rem; display: flex; flex-wrap: wrap; gap: 14px; align-items: center; }
  .ltr { direction: ltr; unicode-bidi: embed; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; }
  .stats-grid {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
    gap: 12px;
    margin-top: 20px;
  }
  .stat-card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 18px;
    padding: 14px 16px;
    backdrop-filter: blur(12px);
    transition: transform 0.2s ease, border-color 0.2s ease;
  }
  .stat-card:hover { transform: translateY(-3px); border-color: rgba(255, 159, 28, 0.45); }
  .stat-val { font-size: 1.55rem; font-weight: 800; line-height: 1.2; }
  .stat-label { font-size: 0.8rem; color: var(--muted); margin-top: 2px; }
  .controls {
    position: sticky;
    top: 10px;
    z-index: 20;
    margin-top: 20px;
    padding: 14px;
    border-radius: 22px;
    background: var(--surface);
    border: 1px solid var(--border);
    backdrop-filter: blur(18px);
    box-shadow: var(--shadow);
    display: flex;
    flex-direction: column;
    gap: 12px;
    animation: fadeSlideUp 0.65s ease-out 0.1s both;
  }
  .controls-row { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
  .search-input {
    flex: 1 1 260px;
    min-width: 210px;
    padding: 11px 15px;
    border-radius: 14px;
    border: 1px solid var(--border);
    background: var(--surface-soft);
    color: var(--text);
    font-family: inherit;
    font-size: 0.9rem;
    outline: none;
    transition: border-color 0.2s ease, box-shadow 0.2s ease;
  }
  .search-input:focus { border-color: var(--coral); box-shadow: 0 0 0 3px rgba(255, 77, 109, 0.18); }
  .select-box {
    padding: 10px 14px;
    border-radius: 14px;
    border: 1px solid var(--border);
    background: var(--surface-solid);
    color: var(--text);
    font-family: inherit;
    font-size: 0.85rem;
    cursor: pointer;
  }
  .chips { display: flex; flex-wrap: wrap; gap: 8px; }
  .chip {
    border: 1px solid var(--border);
    background: var(--surface-soft);
    color: var(--muted);
    padding: 7px 13px;
    border-radius: 999px;
    cursor: pointer;
    font-family: inherit;
    font-size: 0.82rem;
    font-weight: 600;
    transition: all 0.18s ease;
  }
  .chip.active {
    background: linear-gradient(135deg, var(--coral), var(--amber));
    color: #fff;
    border-color: transparent;
    box-shadow: 0 6px 16px rgba(255, 77, 109, 0.28);
  }
  .cards-list {
    display: flex;
    flex-direction: column;
    gap: 12px;
    margin-top: 18px;
  }
  .record-card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 20px;
    padding: 16px;
    backdrop-filter: blur(12px);
    transition: transform 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
    animation: fadeSlideUp 0.4s ease-out both;
  }
  .record-card:hover { transform: translateY(-2px); border-color: rgba(124, 92, 255, 0.45); box-shadow: 0 10px 26px rgba(0,0,0,0.22); }
  .record-card.is-reply {
    margin-right: 28px;
    border-right: 3px solid var(--coral);
    background: rgba(255, 77, 109, 0.06);
  }
  .card-head { display: flex; align-items: center; gap: 12px; }
  .avatar {
    width: 44px;
    height: 44px;
    border-radius: 50%;
    object-fit: cover;
    flex-shrink: 0;
    background: linear-gradient(135deg, var(--indigo), var(--coral));
    display: inline-flex;
    align-items: center;
    justify-content: center;
    color: #fff;
    font-weight: 700;
    font-size: 1rem;
  }
  .user-meta { flex: 1; min-width: 0; }
  .username-row { display: flex; align-items: center; gap: 6px; font-weight: 700; flex-wrap: wrap; }
  .kind-badge {
    font-size: 0.75rem;
    padding: 3px 10px;
    border-radius: 999px;
    background: rgba(124, 92, 255, 0.2);
    color: #cbbdff;
    font-weight: 600;
  }
  html[data-theme="light"] .kind-badge { color: #4f2dc9; background: rgba(124, 92, 255, 0.14); }
  .card-text { margin: 12px 0; font-size: 0.96rem; white-space: pre-wrap; word-break: break-word; }
  .card-foot {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    font-size: 0.82rem;
    color: var(--muted);
  }
  .link-pill {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    max-width: 100%;
    padding: 7px 12px;
    border-radius: 12px;
    background: var(--surface-soft);
    border: 1px dashed var(--border);
    color: #9dc5ff;
    cursor: pointer;
    font-size: 0.78rem;
    transition: all 0.18s ease;
  }
  html[data-theme="light"] .link-pill { color: #2b4db8; }
  .link-pill:hover { border-color: var(--emerald); background: rgba(16, 185, 129, 0.12); color: var(--emerald); }
  .link-pill.copied { border-color: var(--emerald); background: rgba(16, 185, 129, 0.2); color: var(--emerald); }
  .link-url { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 280px; }
  .table-wrap {
    margin-top: 18px;
    border-radius: 22px;
    overflow: auto;
    border: 1px solid var(--border);
    background: var(--surface);
    box-shadow: var(--shadow);
    animation: fadeSlideUp 0.4s ease-out both;
  }
  table { width: 100%; border-collapse: collapse; min-width: 920px; }
  th, td { padding: 12px 14px; text-align: right; border-bottom: 1px solid var(--border); vertical-align: middle; font-size: 0.86rem; }
  th { background: var(--surface-soft); font-weight: 700; color: var(--muted); position: sticky; top: 0; }
  tr:hover td { background: var(--surface-soft); }
  tr.reply-row td:first-child { border-right: 3px solid var(--coral); }
  .toast {
    position: fixed;
    bottom: 24px;
    left: 50%;
    transform: translateX(-50%) translateY(20px);
    background: linear-gradient(135deg, #10b981, #059669);
    color: #fff;
    padding: 11px 20px;
    border-radius: 999px;
    font-weight: 700;
    font-size: 0.88rem;
    box-shadow: 0 12px 28px rgba(16, 185, 129, 0.35);
    opacity: 0;
    pointer-events: none;
    transition: opacity 0.25s ease, transform 0.25s ease;
    z-index: 999;
  }
  .toast.show { opacity: 1; transform: translateX(-50%) translateY(0); }
  .empty-state { text-align: center; padding: 48px 20px; color: var(--muted); }
  @media (max-width: 640px) {
    .hero { padding: 18px; border-radius: 22px; }
    .record-card.is-reply { margin-right: 14px; }
    .link-url { max-width: 190px; }
  }
</style>
</head>
<body>
<div class="ambient-orb orb-1"></div>
<div class="ambient-orb orb-2"></div>

<div class="container">
  <header class="hero">
    <div class="hero-top">
      <span class="brand-pill">اینستاکامینت • گزارش تعاملی استخراج</span>
      <div class="hero-actions">
        <button id="themeToggle" class="btn" type="button">تغییر تم روشن/تیره</button>
        <a class="btn btn-primary" href="${htmlEscape(safePostUrl)}" target="_blank" rel="noopener noreferrer">مشاهده پست در اینستاگرام</a>
      </div>
    </div>
    <h1>$extractionTitle — <span class="ltr">$titlePost</span></h1>
    <div class="hero-meta">
      <span>تاریخ استخراج: <strong>$extractedDate</strong></span>
      <span>کل رکوردها: <strong id="totalCountMeta">0</strong></span>
    </div>
    <div class="stats-grid">
      <div class="stat-card"><div class="stat-val" data-count="${batch.totalComments}" style="color:var(--coral)">0</div><div class="stat-label">کامنت‌ها</div></div>
      <div class="stat-card"><div class="stat-val" data-count="${batch.totalReplies}" style="color:var(--indigo)">0</div><div class="stat-label">پاسخ‌ها</div></div>
      <div class="stat-card"><div class="stat-val" data-count="${batch.totalPostLikes}" style="color:var(--amber)">0</div><div class="stat-label">لایک‌های پست</div></div>
      <div class="stat-card"><div class="stat-val" data-count="${batch.totalCommentLikes}" style="color:var(--emerald)">0</div><div class="stat-label">لایک‌های کامنت</div></div>
    </div>
  </header>

  <section class="controls">
    <div class="controls-row">
      <input id="searchInput" class="search-input" type="search" placeholder="جستجو در نام کاربری، متن کامنت، شناسه یا لینک…"/>
      <select id="sortSelect" class="select-box">
        <option value="DEFAULT">ترتیب درختی اصلی</option>
        <option value="LIKES">بیشترین لایک</option>
        <option value="NEWEST">جدیدترین</option>
        <option value="REPLIES">بیشترین پاسخ</option>
      </select>
      <button id="viewToggleBtn" class="btn" type="button">تغییر به نمای جدولی</button>
    </div>
    <div id="filterChips" class="chips"></div>
  </section>

  <main id="contentArea"></main>
</div>

<div id="toast" class="toast">لینک مستقیم کامنت کپی شد!</div>

<script id="report-data" type="application/json">$safeEmbeddedJson</script>
<script>
(function() {
  const data = JSON.parse(document.getElementById('report-data').textContent || '{}');
  const items = Array.isArray(data.items) ? data.items : [];
  document.getElementById('totalCountMeta').textContent = items.length.toLocaleString('fa-IR');

  // Animated counters
  document.querySelectorAll('.stat-val[data-count]').forEach(el => {
    const target = Number(el.getAttribute('data-count')) || 0;
    const start = performance.now();
    const dur = 750;
    function step(now) {
      const p = Math.min(1, (now - start) / dur);
      const eased = 1 - Math.pow(1 - p, 3);
      el.textContent = Math.round(target * eased).toLocaleString('fa-IR');
      if (p < 1) requestAnimationFrame(step);
    }
    requestAnimationFrame(step);
  });

  // Theme toggle
  const htmlEl = document.documentElement;
  const savedTheme = localStorage.getItem('instacomment_theme');
  if (savedTheme === 'light' || savedTheme === 'dark') htmlEl.setAttribute('data-theme', savedTheme);
  document.getElementById('themeToggle').addEventListener('click', () => {
    const next = htmlEl.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
    htmlEl.setAttribute('data-theme', next);
    localStorage.setItem('instacomment_theme', next);
  });

  let activeKind = 'ALL';
  let searchQuery = '';
  let sortMode = 'DEFAULT';
  let viewMode = 'CARDS';
  const collapsedParents = new Set();

  const kinds = [
    { key: 'ALL', label: 'همه (' + items.length + ')' },
    { key: 'COMMENT', label: 'کامنت (' + items.filter(i => i.kind === 'COMMENT').length + ')' },
    { key: 'REPLY', label: 'پاسخ (' + items.filter(i => i.kind === 'REPLY').length + ')' },
    { key: 'POST_LIKE', label: 'لایک پست (' + items.filter(i => i.kind === 'POST_LIKE').length + ')' },
    { key: 'COMMENT_LIKE', label: 'لایک کامنت (' + items.filter(i => i.kind === 'COMMENT_LIKE').length + ')' },
  ];

  const chipsWrap = document.getElementById('filterChips');
  function renderChips() {
    chipsWrap.innerHTML = '';
    kinds.forEach(k => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'chip' + (activeKind === k.key ? ' active' : '');
      btn.textContent = k.label;
      btn.addEventListener('click', () => {
        activeKind = k.key;
        renderChips();
        renderContent();
      });
      chipsWrap.appendChild(btn);
    });
  }

  let toastTimer = null;
  function showToast(msg) {
    const t = document.getElementById('toast');
    t.textContent = msg;
    t.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => t.classList.remove('show'), 2100);
  }

  function copyLink(url, pillEl) {
    if (!url) return;
    const onDone = () => {
      showToast('لینک مستقیم کامنت در کلیپ‌بورد کپی شد!');
      if (pillEl) {
        pillEl.classList.add('copied');
        setTimeout(() => pillEl.classList.remove('copied'), 1200);
      }
    };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(url).then(onDone).catch(() => fallbackCopy(url, onDone));
    } else {
      fallbackCopy(url, onDone);
    }
  }

  function fallbackCopy(text, cb) {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    try { document.execCommand('copy'); } catch (_) {}
    document.body.removeChild(ta);
    cb();
  }

  function safeHttps(url) {
    return typeof url === 'string' && /^https:\/\//i.test(url) ? url : '';
  }

  function makeAvatar(item, sizePx) {
    const pic = safeHttps(item.profilePicUrl);
    if (pic) {
      const img = document.createElement('img');
      img.className = 'avatar';
      img.style.width = sizePx + 'px';
      img.style.height = sizePx + 'px';
      img.loading = 'lazy';
      img.alt = item.username || '';
      img.src = pic;
      img.addEventListener('error', () => {
        const fb = makeFallbackAvatar(item.username, sizePx);
        img.replaceWith(fb);
      });
      return img;
    }
    return makeFallbackAvatar(item.username, sizePx);
  }

  function makeFallbackAvatar(username, sizePx) {
    const div = document.createElement('div');
    div.className = 'avatar';
    div.style.width = sizePx + 'px';
    div.style.height = sizePx + 'px';
    div.textContent = (username || '?').slice(0, 1).toUpperCase();
    return div;
  }

  function makeLinkPill(url) {
    const wrap = document.createElement('div');
    wrap.style.display = 'inline-flex';
    wrap.style.alignItems = 'center';
    wrap.style.gap = '6px';
    wrap.style.maxWidth = '100%';

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'link-pill';
    btn.title = 'کلیک برای کپی لینک مستقیم';
    const iconSpan = document.createElement('span');
    iconSpan.textContent = '📋';
    const urlSpan = document.createElement('span');
    urlSpan.className = 'link-url ltr';
    urlSpan.textContent = url || '';
    btn.appendChild(iconSpan);
    btn.appendChild(urlSpan);
    btn.addEventListener('click', (e) => {
      e.stopPropagation();
      copyLink(url, btn);
    });
    wrap.appendChild(btn);

    const safeUrl = safeHttps(url);
    if (safeUrl) {
      const openA = document.createElement('a');
      openA.href = safeUrl;
      openA.target = '_blank';
      openA.rel = 'noopener noreferrer';
      openA.className = 'btn';
      openA.style.padding = '5px 9px';
      openA.style.fontSize = '0.75rem';
      openA.textContent = '↗';
      openA.title = 'باز کردن لینک';
      wrap.appendChild(openA);
    }
    return wrap;
  }

  function getFilteredItems() {
    const q = searchQuery.trim().toLowerCase();
    let list = items.filter(item => {
      if (activeKind !== 'ALL' && item.kind !== activeKind) return false;
      if (q) {
        const hay = [item.username, item.fullName, item.text, item.itemId, item.referenceUrl]
          .filter(Boolean).join(' ').toLowerCase();
        if (!hay.includes(q)) return false;
      }
      if (sortMode === 'DEFAULT' && activeKind === 'ALL' && !q) {
        if (item.kind === 'REPLY' && item.parentCommentId && collapsedParents.has(item.parentCommentId)) {
          return false;
        }
      }
      return true;
    });
    if (sortMode === 'LIKES') list = [...list].sort((a, b) => (b.likeCount || 0) - (a.likeCount || 0));
    if (sortMode === 'NEWEST') list = [...list].sort((a, b) => (b.createdAtUtc || 0) - (a.createdAtUtc || 0));
    if (sortMode === 'REPLIES') list = [...list].sort((a, b) => (b.replyCount || 0) - (a.replyCount || 0));
    return list;
  }

  function renderContent() {
    const area = document.getElementById('contentArea');
    area.innerHTML = '';
    const list = getFilteredItems();
    if (!list.length) {
      const empty = document.createElement('div');
      empty.className = 'empty-state';
      empty.textContent = 'هیچ موردی با فیلتر فعلی پیدا نشد.';
      area.appendChild(empty);
      return;
    }

    if (viewMode === 'CARDS') {
      const wrap = document.createElement('div');
      wrap.className = 'cards-list';
      list.slice(0, 1500).forEach((item, idx) => {
        const card = document.createElement('article');
        card.className = 'record-card' + (item.kind === 'REPLY' ? ' is-reply' : '');
        card.style.animationDelay = Math.min(idx * 18, 320) + 'ms';

        const head = document.createElement('div');
        head.className = 'card-head';
        head.appendChild(makeAvatar(item, item.kind === 'REPLY' ? 36 : 44));

        const meta = document.createElement('div');
        meta.className = 'user-meta';
        const uRow = document.createElement('div');
        uRow.className = 'username-row';
        const uname = document.createElement('span');
        uname.className = 'ltr';
        uname.textContent = '@' + (item.username || 'unknown');
        uRow.appendChild(uname);
        if (item.isVerified) {
          const ver = document.createElement('span');
          ver.textContent = '✓';
          ver.style.color = '#3897f0';
          uRow.appendChild(ver);
        }
        const badge = document.createElement('span');
        badge.className = 'kind-badge';
        badge.textContent = item.kindFa || item.kind;
        uRow.appendChild(badge);
        meta.appendChild(uRow);

        const timeDiv = document.createElement('div');
        timeDiv.style.fontSize = '0.78rem';
        timeDiv.style.color = 'var(--muted)';
        timeDiv.textContent = (item.fullName ? item.fullName + ' • ' : '') + (item.createdAtJalali || '—');
        meta.appendChild(timeDiv);

        head.appendChild(meta);
        card.appendChild(head);

        if (item.text) {
          const txt = document.createElement('p');
          txt.className = 'card-text';
          txt.textContent = item.text;
          card.appendChild(txt);
        }

        const foot = document.createElement('div');
        foot.className = 'card-foot';
        const leftStats = document.createElement('div');
        leftStats.style.display = 'flex';
        leftStats.style.gap = '12px';
        leftStats.style.alignItems = 'center';
        const likesSpan = document.createElement('span');
        likesSpan.textContent = '❤️ ' + (item.likeCount || 0);
        leftStats.appendChild(likesSpan);

        if (item.kind === 'COMMENT' && (item.replyCount || 0) > 0) {
          const repBtn = document.createElement('button');
          repBtn.type = 'button';
          repBtn.className = 'chip';
          const isCollapsed = collapsedParents.has(item.itemId);
          repBtn.textContent = (isCollapsed ? 'نمایش ' : 'بستن ') + item.replyCount + ' پاسخ';
          repBtn.addEventListener('click', () => {
            if (collapsedParents.has(item.itemId)) collapsedParents.delete(item.itemId);
            else collapsedParents.add(item.itemId);
            renderContent();
          });
          leftStats.appendChild(repBtn);
        }
        foot.appendChild(leftStats);
        foot.appendChild(makeLinkPill(item.referenceUrl));
        card.appendChild(foot);
        wrap.appendChild(card);
      });
      area.appendChild(wrap);
    } else {
      const tableWrap = document.createElement('div');
      tableWrap.className = 'table-wrap';
      const table = document.createElement('table');
      const thead = document.createElement('thead');
      const hr = document.createElement('tr');
      ['پروفایل', 'نام کاربری', 'نوع', 'متن کامنت', 'زمان ثبت', 'لایک', 'پاسخ', 'لینک مستقیم (کلیک = کپی)']
        .forEach(t => {
          const th = document.createElement('th');
          th.textContent = t;
          hr.appendChild(th);
        });
      thead.appendChild(hr);
      table.appendChild(thead);

      const tbody = document.createElement('tbody');
      list.slice(0, 2000).forEach(item => {
        const tr = document.createElement('tr');
        if (item.kind === 'REPLY') tr.className = 'reply-row';

        const tdAv = document.createElement('td');
        tdAv.appendChild(makeAvatar(item, 34));
        tr.appendChild(tdAv);

        const tdUser = document.createElement('td');
        tdUser.className = 'ltr';
        tdUser.textContent = '@' + (item.username || '');
        tr.appendChild(tdUser);

        const tdKind = document.createElement('td');
        tdKind.textContent = item.kindFa || '';
        tr.appendChild(tdKind);

        const tdText = document.createElement('td');
        tdText.textContent = item.text || '—';
        tr.appendChild(tdText);

        const tdTime = document.createElement('td');
        tdTime.textContent = item.createdAtJalali || '—';
        tr.appendChild(tdTime);

        const tdLikes = document.createElement('td');
        tdLikes.textContent = String(item.likeCount || 0);
        tr.appendChild(tdLikes);

        const tdReplies = document.createElement('td');
        tdReplies.textContent = String(item.replyCount || 0);
        tr.appendChild(tdReplies);

        const tdLink = document.createElement('td');
        tdLink.appendChild(makeLinkPill(item.referenceUrl));
        tr.appendChild(tdLink);

        tbody.appendChild(tr);
      });
      table.appendChild(tbody);
      tableWrap.appendChild(table);
      area.appendChild(tableWrap);
    }
  }

  document.getElementById('searchInput').addEventListener('input', (e) => {
    searchQuery = e.target.value || '';
    renderContent();
  });
  document.getElementById('sortSelect').addEventListener('change', (e) => {
    sortMode = e.target.value;
    renderContent();
  });
  const viewBtn = document.getElementById('viewToggleBtn');
  viewBtn.addEventListener('click', () => {
    viewMode = viewMode === 'CARDS' ? 'TABLE' : 'CARDS';
    viewBtn.textContent = viewMode === 'CARDS' ? 'تغییر به نمای جدولی' : 'تغییر به نمای کارتی';
    renderContent();
  });

  renderChips();
  renderContent();
})();
</script>
</body>
</html>
        """.trimIndent()
    }

    private fun escapeJsonForHtmlScript(json: String): String {
        return json
            .replace("<", "\\u003c")
            .replace(">", "\\u003e")
            .replace("&", "\\u0026")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
    }

    private fun htmlEscape(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
