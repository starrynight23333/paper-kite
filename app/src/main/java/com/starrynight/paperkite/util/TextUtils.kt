package com.starrynight.paperkite.util

import java.util.regex.Pattern

object TextUtils {

    private val URL_REGEX = Pattern.compile(
        "https?://[^\\s<>\"'{}|\\\\^`\\[\\]]+|www\\.[^\\s<>\"'{}|\\\\^`\\[\\]]+\\.\\w{2,}[^\\s<>\"'{}|\\\\^`\\[\\]]*",
        Pattern.CASE_INSENSITIVE
    )

    fun escapeHtml(str: String): String {
        return str
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    fun highlightText(text: String?, keyword: String?): String {
        if (keyword.isNullOrEmpty() || text.isNullOrEmpty()) return escapeHtml(text ?: "")
        val safeText = escapeHtml(text)
        val safeKw = escapeHtml(keyword)
        val escaped = Pattern.quote(safeKw)
        return safeText.replace(
            Regex("($escaped)", RegexOption.IGNORE_CASE),
            "<font color='#FF6B35'>$1</font>"
        )
    }

    fun parseLinks(text: String?): List<TextSegment> {
        if (text.isNullOrEmpty()) return listOf(TextSegment.TextSeg(""))
        val segments = mutableListOf<TextSegment>()
        val matcher = URL_REGEX.matcher(text)
        var lastIdx = 0
        while (matcher.find()) {
            if (matcher.start() > lastIdx) {
                segments.add(TextSegment.TextSeg(text.substring(lastIdx, matcher.start())))
            }
            segments.add(TextSegment.UrlSeg(matcher.group()))
            lastIdx = matcher.end()
        }
        if (lastIdx < text.length) {
            segments.add(TextSegment.TextSeg(text.substring(lastIdx)))
        }
        if (segments.isEmpty()) {
            segments.add(TextSegment.TextSeg(text))
        }
        return segments
    }

    fun hasLinks(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        return URL_REGEX.matcher(text).find()
    }

    fun isHtml(text: String?): Boolean {
        return text?.contains("<span class=\"highlight\">") == true
    }
}

sealed class TextSegment {
    data class TextSeg(val text: String) : TextSegment()
    data class UrlSeg(val url: String) : TextSegment()
}
