package com.voxly.core.util

import com.voxly.presentation.components.indexbar.AlphabetIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Name ordering depends on the platform's ICU transliterator and collators, so
 * these run against the real Android implementation through Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SortUtilTest {

    @Test
    fun `index labels follow the primary key`() {
        assertEquals('Z', SortUtil.indexLabel("周杰伦"))
        assertEquals('Q', SortUtil.indexLabel("晴天"))
        assertEquals('C', SortUtil.indexLabel("陈奕迅"))
        // Polyphonic characters follow the phrase reading (重 = chong here).
        assertEquals('C', SortUtil.indexLabel("重庆森林"))
        assertEquals('A', SortUtil.indexLabel("abc"))
        assertEquals('B', SortUtil.indexLabel("Beat It"))
        assertEquals('E', SortUtil.indexLabel("éclair"))
        // Pure Han is still romanised to pinyin.
        assertEquals('D', SortUtil.indexLabel("東京"))
    }

    @Test
    fun `leading punctuation and symbols do not decide the bucket`() {
        assertEquals('Q', SortUtil.indexLabel("《晴天》"))
        assertEquals('H', SortUtil.indexLabel("(Hello)"))
        assertEquals('W', SortUtil.indexLabel("!!!Wow"))
        assertEquals('L', SortUtil.indexLabel("   leading space"))
        assertEquals('H', SortUtil.indexLabel("🔥Hot"))
        assertEquals('A', SortUtil.indexLabel("《ＡＢＣ》"))
    }

    @Test
    fun `digits map to zero`() {
        assertEquals('0', SortUtil.indexLabel("2012年的第一场雪"))
        assertEquals('0', SortUtil.indexLabel("7 Rings"))
        assertEquals('0', SortUtil.indexLabel("２０１２"))
        assertEquals('0', SortUtil.indexLabel("-7 Rings"))
    }

    @Test
    fun `symbol-only and blank names map to hash`() {
        assertEquals('#', SortUtil.indexLabel("!!!"))
        assertEquals('#', SortUtil.indexLabel(""))
        assertEquals('#', SortUtil.indexLabel("   "))
        assertEquals('#', SortUtil.indexLabel("🔥🔥"))
    }

    @Test
    fun `non-Latin script titles map to hash as a whole`() {
        assertEquals('#', SortUtil.indexLabel("Кино"))
        assertEquals('#', SortUtil.indexLabel("Ελλάδα"))
        assertEquals('#', SortUtil.indexLabel("あした"))
        assertEquals('#', SortUtil.indexLabel("방탄소년단"))
        // Kana keeps a mixed Han title out of the pinyin A-Z block.
        assertEquals('#', SortUtil.indexLabel("東京の歌"))
    }

    @Test
    fun `mixed names sort by digits then letters then other scripts`() {
        val names = listOf(
            "周杰伦", "Кино", "Adele", "7 Rings", "あした", "《晴天》", "晴天", "21 Guns",
            "Ёлка", "《阿刁》", "2012年的第一场雪", "A-Lin", "방탄소년단", "!!!Wow", "(Hello)",
            "Zara Larsson", "🔥🔥", "Ελλάδα", "张惠妹"
        )

        val expected = listOf(
            // digits, natural numeric order
            "7 Rings", "21 Guns", "2012年的第一场雪",
            // letters: pinyin mixes with Latin; punctuation is ignored; ties break on raw text
            "Adele", "《阿刁》", "A-Lin", "(Hello)", "《晴天》", "晴天", "!!!Wow",
            "Zara Larsson", "张惠妹", "周杰伦",
            // other scripts by writing system, then Cyrillic, Greek, Japanese, Hangul
            "Ёлка", "Кино", "Ελλάδα", "あした", "방탄소년단",
            // symbol/emoji-only last
            "🔥🔥"
        )

        assertEquals(expected, names.sortedByName { it })
    }

    @Test
    fun `leading punctuation tie breaks after identical primary keys`() {
        assertEquals(
            listOf("《晴天》", "晴天"),
            listOf("晴天", "《晴天》").sortedByName { it }
        )
    }

    @Test
    fun `descending reverses inside blocks but keeps hash at the end`() {
        val names = listOf(
            "Adele", "周杰伦", "Кино", "7 Rings", "21 Guns",
            "2012年的第一场雪", "あした", "🔥🔥", "A-Lin"
        )

        val expected = listOf(
            "周杰伦", "A-Lin", "Adele",
            "2012年的第一场雪", "21 Guns", "7 Rings",
            "🔥🔥", "あした", "Кино"
        )

        assertEquals(expected, names.sortedByName(descending = true) { it })
    }

    @Test
    fun `unknown sentinel stays last in both directions`() {
        val unknown = SortUtil.UNKNOWN_SORT_KEY
        assertTrue(SortUtil.compareSortKeys(unknown, SortUtil.sortKey("Adele")) > 0)
        assertTrue(SortUtil.compareSortKeys(unknown, SortUtil.sortKey("Adele"), descending = true) > 0)
        assertTrue(SortUtil.compareSortKeys(unknown, SortUtil.sortKey("🔥🔥"), descending = true) > 0)
    }

    @Test
    fun `each script sorts in its own dictionary order`() {
        assertEquals(
            listOf("Анна", "Ёлка", "Яблоко"),
            listOf("Яблоко", "Ёлка", "Анна").sortedByName { it }
        )
        assertEquals(
            listOf("Α", "Β", "Ω"),
            listOf("Ω", "Α", "Β").sortedByName { it }
        )
        assertEquals(
            listOf("あした", "かぜ", "さくら"),
            listOf("さくら", "あした", "かぜ").sortedByName { it }
        )
        assertEquals(
            listOf("가나", "나비", "하늘"),
            listOf("하늘", "가나", "나비").sortedByName { it }
        )
    }

    @Test
    fun `sorted buckets are contiguous and match index bar jumps`() {
        val names = listOf(
            "周杰伦", "Кино", "Adele", "7 Rings", "あした", "《晴天》", "晴天", "21 Guns",
            "《阿刁》", "2012年的第一场雪", "A-Lin", "방탄소년단", "!!!Wow", "(Hello)",
            "Zara Larsson", "🔥🔥"
        )

        val ascending = names.sortedByName { it }
        assertEquals(
            listOf('0', 'A', 'H', 'Q', 'W', 'Z', '#'),
            ascending.map { SortUtil.indexLabel(it) }.distinct()
        )
        val ascendingIndex = AlphabetIndex.build(ascending) { SortUtil.indexLabel(it) }
        assertEquals(0, ascendingIndex.firstItemIndex("0"))
        assertEquals(3, ascendingIndex.firstItemIndex("A"))
        assertEquals(6, ascendingIndex.firstItemIndex("H"))
        assertEquals(7, ascendingIndex.firstItemIndex("Q"))
        assertEquals(10, ascendingIndex.firstItemIndex("Z"))
        assertEquals(12, ascendingIndex.firstItemIndex("#"))
        ascending.forEachIndexed { index, name ->
            assertEquals(SortUtil.indexLabel(name).toString(), ascendingIndex.labelForItem(index))
        }

        val descending = names.sortedByName(descending = true) { it }
        assertEquals(
            listOf('Z', 'W', 'Q', 'H', 'A', '0', '#'),
            descending.map { SortUtil.indexLabel(it) }.distinct()
        )
        val descendingIndex = AlphabetIndex.build(descending, descending = true) {
            SortUtil.indexLabel(it)
        }
        assertEquals(0, descendingIndex.firstItemIndex("Z"))
        assertEquals(6, descendingIndex.firstItemIndex("A"))
        assertEquals(9, descendingIndex.firstItemIndex("0"))
        assertEquals(12, descendingIndex.firstItemIndex("#"))
        descending.forEachIndexed { index, name ->
            assertEquals(SortUtil.indexLabel(name).toString(), descendingIndex.labelForItem(index))
        }
    }
}
