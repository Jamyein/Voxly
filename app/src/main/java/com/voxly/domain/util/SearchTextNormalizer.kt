package com.voxly.domain.util

import android.icu.text.Transliterator

/**
 * 搜索文本归一化：繁转简、转小写、压缩空白，保留标点以区分完整匹配和弱匹配。
 *
 * 繁简转换使用平台自带的 ICU 转换器（API 29+），不再维护手写映射表。
 * [Transliterator] 实例非线程安全，按线程各持有一个。
 */
object SearchTextNormalizer {

    private const val TRADITIONAL_TO_SIMPLIFIED = "Traditional-Simplified"

    private val traditionalToSimplified: ThreadLocal<Transliterator> = ThreadLocal.withInitial {
        requireNotNull(Transliterator.getInstance(TRADITIONAL_TO_SIMPLIFIED)) {
            "ICU transliterator unavailable: $TRADITIONAL_TO_SIMPLIFIED"
        }
    }

    private val PUNCTUATION_TYPES = setOf(
        Character.CONNECTOR_PUNCTUATION.toInt(),
        Character.DASH_PUNCTUATION.toInt(),
        Character.START_PUNCTUATION.toInt(),
        Character.END_PUNCTUATION.toInt(),
        Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
        Character.FINAL_QUOTE_PUNCTUATION.toInt(),
        Character.OTHER_PUNCTUATION.toInt()
    )

    private val WHITESPACE = Regex("\\s+")

    fun normalize(text: String): String {
        val simplified = traditionalToSimplified.get().transliterate(text)
        return WHITESPACE.replace(simplified.lowercase().trim(), " ")
    }

    fun normalizeIgnoringPunctuation(text: String): String {
        val normalized = normalize(text).map { ch ->
            if (Character.getType(ch) in PUNCTUATION_TYPES) ' ' else ch
        }.joinToString("")
        return WHITESPACE.replace(normalized.trim(), " ")
    }
}
