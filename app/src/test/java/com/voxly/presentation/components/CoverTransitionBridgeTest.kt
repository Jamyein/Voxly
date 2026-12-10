package com.voxly.presentation.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CoverTransitionBridgeTest {

    private val painter = ColorPainter(Color.Red)

    @Test
    fun `source painter is consumed exactly once`() {
        CoverTransitionBridge.publishSource("enter-once", painter)
        assertSame(painter, CoverTransitionBridge.takeSource("enter-once"))
        assertNull(CoverTransitionBridge.takeSource("enter-once"))
    }

    @Test
    fun `enter and pop tables do not overwrite each other`() {
        CoverTransitionBridge.publishSource("enter-two", painter)
        CoverTransitionBridge.publish("pop-two", painter)
        assertSame(painter, CoverTransitionBridge.coverByPath["pop-two"])
        assertSame(painter, CoverTransitionBridge.takeSource("enter-two"))
        assertSame(painter, CoverTransitionBridge.coverByPath["pop-two"])
        CoverTransitionBridge.clear("pop-two")
        assertNull(CoverTransitionBridge.coverByPath["pop-two"])
    }

    @Test
    fun `source table evicts oldest entries`() {
        repeat(20) { CoverTransitionBridge.publishSource("evict-$it", painter) }
        assertNull(CoverTransitionBridge.takeSource("evict-0"))
        assertNull(CoverTransitionBridge.takeSource("evict-3"))
        assertSame(painter, CoverTransitionBridge.takeSource("evict-4"))
        assertEquals(15, (4 until 20).count { CoverTransitionBridge.takeSource("evict-$it") == painter })
    }
}
