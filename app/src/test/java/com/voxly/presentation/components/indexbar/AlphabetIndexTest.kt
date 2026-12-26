package com.voxly.presentation.components.indexbar

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlphabetIndexTest {

    private val ascendingLabels = listOf("0") + ('A'..'Z').map(Char::toString) + "#"
    private val descendingLabels = ('Z' downTo 'A').map(Char::toString) + listOf("0", "#")

    @Test
    fun `index strip is slim and folds the list margin instead of adding to it`() {
        assertEquals(20.dp, AlphabetIndexBarWidth)
        // Library (12dp) and audio-list (8dp) margins fold into the strip.
        assertEquals(20.dp, alphabetIndexContentPadding(12.dp))
        assertEquals(20.dp, alphabetIndexContentPadding(8.dp))
        // A list with an even wider trailing margin keeps it.
        assertEquals(24.dp, alphabetIndexContentPadding(24.dp))
    }

    private fun build(labels: List<Char>, descending: Boolean = false): AlphabetIndex =
        AlphabetIndex.build(labels, descending) { it }

    @Test
    fun `empty list yields the full disabled bar`() {
        val index = build(emptyList())

        assertFalse(index.hasContent)
        assertEquals(28, index.entries.size)
        assertEquals(ascendingLabels, index.entries.map { it.label })
        assertTrue(index.entries.all { it.firstItemIndex == null })
        assertNull(index.labelForItem(0))
    }

    @Test
    fun `ascending bar shows 0 then A to Z then hash and disables absent labels`() {
        val index = build(listOf('A', 'A', 'C', '#'))

        assertTrue(index.hasContent)
        assertEquals(ascendingLabels, index.entries.map { it.label })
        assertNull(index.firstItemIndex("0"))
        assertEquals(0, index.firstItemIndex("A"))
        assertNull(index.firstItemIndex("B"))
        assertEquals(2, index.firstItemIndex("C"))
        assertEquals(3, index.firstItemIndex("#"))
        assertEquals("A", index.labelForItem(0))
        assertEquals("A", index.labelForItem(1))
        assertEquals("C", index.labelForItem(2))
        assertEquals("#", index.labelForItem(3))
    }

    @Test
    fun `digits sit under 0 before A`() {
        val index = build(listOf('7', 'A'))

        assertEquals(0, index.firstItemIndex("0"))
        assertEquals(1, index.firstItemIndex("A"))
        assertEquals(ascendingLabels, index.entries.map { it.label })
        assertEquals("0", index.labelForItem(0))
        assertEquals("A", index.labelForItem(1))
    }

    @Test
    fun `descending bar follows the list direction with 0 after A and hash last`() {
        val index = build(listOf('Z', 'Z', 'M', 'A', '7', '#'), descending = true)

        assertEquals(descendingLabels, index.entries.map { it.label })
        assertEquals(0, index.firstItemIndex("Z"))
        assertNull(index.firstItemIndex("Y"))
        assertEquals(2, index.firstItemIndex("M"))
        assertEquals(3, index.firstItemIndex("A"))
        assertEquals(4, index.firstItemIndex("0"))
        assertEquals(5, index.firstItemIndex("#"))
        assertEquals("Z", index.labelForItem(0))
        assertEquals("M", index.labelForItem(2))
        assertEquals("A", index.labelForItem(3))
        assertEquals("0", index.labelForItem(4))
        assertEquals("#", index.labelForItem(5))
    }

    @Test
    fun `labels are normalised to upper case digit zero or hash`() {
        val index = build(listOf('a', 'z', '?', '7', '9'))

        assertEquals(0, index.firstItemIndex("A"))
        assertEquals(1, index.firstItemIndex("Z"))
        assertEquals(2, index.firstItemIndex("#"))
        assertEquals(3, index.firstItemIndex("0"))
        assertEquals("#", index.labelForItem(2))
        assertEquals("0", index.labelForItem(3))
        assertEquals("0", index.labelForItem(4))
    }

    @Test
    fun `tracking resolves an item that sorts outside its label block to the preceding section`() {
        val index = build(listOf('A', 'C', 'A'))

        assertEquals(0, index.firstItemIndex("A"))
        assertEquals(1, index.firstItemIndex("C"))
        assertEquals("C", index.labelForItem(2))
    }

    @Test
    fun `negative indices resolve to no label`() {
        val index = build(listOf('B'))

        assertNull(index.labelForItem(-1))
        assertEquals("B", index.labelForItem(0))
        assertEquals("B", index.labelForItem(100))
    }
}
