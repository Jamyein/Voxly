package com.voxly.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 归一化依赖平台的 android.icu 转换器，纯 JVM 单测里它只是返回默认值的桩，
 * 因此这里用 Robolectric 跑真实的 Android ICU 实现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchTextNormalizerTest {

    @Test
    fun `normalize folds traditional characters beyond the old hand-written table`() {
        assertEquals(
            "爱情 发现 台湾 一只 干脆 轻松",
            SearchTextNormalizer.normalize("愛情 發現 臺灣 一隻 乾脆 輕鬆")
        )
    }

    @Test
    fun `normalize respects context when a character has several simplified forms`() {
        assertEquals("著作 著名 着急", SearchTextNormalizer.normalize("著作 著名 著急"))
    }

    @Test
    fun `normalize lowercases collapses whitespace and keeps punctuation`() {
        assertEquals(
            "爱情 song（live）",
            SearchTextNormalizer.normalize("  愛情   Song（Live）  ")
        )
    }

    @Test
    fun `normalizeIgnoringPunctuation drops punctuation and collapses whitespace`() {
        assertEquals(
            "爱情 song live",
            SearchTextNormalizer.normalizeIgnoringPunctuation("愛情 Song（Live）！")
        )
    }
}
