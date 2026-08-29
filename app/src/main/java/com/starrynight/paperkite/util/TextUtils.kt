package com.starrynight.paperkite.util

import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan

object TextUtils {

    /**
     * 将 [keyword] 在 [text] 中的所有出现（不区分大小写）上色为 [color]。
     * 直接用 Spannable + ForegroundColorSpan，避免 Html.fromHtml 的解析开销，
     * 也避免「关键字命中 HTML 实体内部」导致的错误高亮。
     */
    fun highlight(text: String?, keyword: String?, color: Int): CharSequence {
        val source = text ?: ""
        val spannable = SpannableString(source)
        if (keyword.isNullOrEmpty()) return spannable
        var idx = source.indexOf(keyword, ignoreCase = true)
        while (idx >= 0) {
            spannable.setSpan(
                ForegroundColorSpan(color), idx, idx + keyword.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            idx = source.indexOf(keyword, idx + keyword.length, ignoreCase = true)
        }
        return spannable
    }

    /** 按 Unicode 码点截断，避免在 4 字节 emoji 中间切断产生乱码。 */
    fun truncateByCodePoints(s: String, max: Int): String {
        if (s.codePointCount(0, s.length) <= max) return s
        return s.substring(0, s.offsetByCodePoints(0, max))
    }
}
