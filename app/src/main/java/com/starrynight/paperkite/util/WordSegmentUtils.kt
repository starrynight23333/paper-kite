package com.starrynight.paperkite.util

import android.icu.text.BreakIterator
import java.util.Locale

object WordSegmentUtils {

    /** 超过此长度的文本不参与分词：超大文本在主线程分词 + 渲染 chips 会卡顿甚至 ANR。 */
    const val MAX_TOKENIZE_LENGTH = 20_000

    /**
     * 分词模式：使用 ICU BreakIterator 进行中文词边界识别。
     * 中文按词组拆分，英文按单词拆分，标点独立成 token。
     * 纯空白 token 会被过滤掉。
     */
    fun tokenizeWords(text: String): List<String> {
        if (text.length > MAX_TOKENIZE_LENGTH) return emptyList()
        val iterator = BreakIterator.getWordInstance(Locale.CHINESE)
        iterator.setText(text)
        val tokens = mutableListOf<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val token = text.substring(start, end)
            if (token.isNotBlank()) {
                tokens.add(token)
            }
            start = end
            end = iterator.next()
        }
        return tokens
    }

    /**
     * 逐字模式：每个非空白字符单独拆分（含每个字母、数字、标点、CJK 字符）。
     * 例如 "Hello世界" → ["H", "e", "l", "l", "o", "世", "界"]
     */
    fun tokenizeByChar(text: String): List<String> {
        if (text.length > MAX_TOKENIZE_LENGTH) return emptyList()
        val tokens = mutableListOf<String>()
        // Iterate by code point so emoji / surrogate pairs stay intact.
        text.codePoints().forEach { cp ->
            if (!Character.isWhitespace(cp)) {
                tokens.add(String(Character.toChars(cp)))
            }
        }
        return tokens
    }
}
