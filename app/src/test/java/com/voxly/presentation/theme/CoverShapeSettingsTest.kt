package com.voxly.presentation.theme

import com.voxly.domain.model.CoverShapeSettings
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.domain.model.CoverStyle
import com.voxly.domain.model.CoverStylePage
import com.voxly.domain.model.CoverStyleSettings
import com.voxly.domain.model.DEFAULT_COVER_SHAPE_ID
import androidx.graphics.shapes.Morph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverShapeSettingsTest {

    @Test
    fun `default settings resolve to Square for every page`() {
        assertEquals(CoverShapeOption.Square, CoverShapeOption.fromId(DEFAULT_COVER_SHAPE_ID))
        val shapes = CoverShapes.from(CoverShapeSettings())
        CoverShapeSlot.entries.forEach { slot ->
            assertEquals(CoverShapeOption.Square, shapes[slot])
        }
    }

    @Test
    fun `catalog exposes all 35 unique MaterialShapes`() {
        assertEquals(35, CoverShapeOption.entries.size)
        assertEquals(35, CoverShapeOption.entries.map { it.id }.toSet().size)
        assertEquals(CoverShapeOption.Square, CoverShapeOption.Default)
    }

    @Test
    fun `each page resolves independently and unknown ids fall back to default`() {
        val shapes = CoverShapes.from(
            CoverShapeSettings(
                songList = "Cookie9Sided",
                metadataEditor = "Heart",
                albumList = "not-a-shape",
                albumDetail = "",
                artistList = "Circle",
                artistDetail = "Clover4Leaf",
            )
        )
        assertEquals(CoverShapeOption.Cookie9Sided, shapes[CoverShapeSlot.SONG_LIST])
        assertEquals(CoverShapeOption.Heart, shapes[CoverShapeSlot.METADATA_EDITOR])
        assertEquals(CoverShapeOption.Square, shapes[CoverShapeSlot.ALBUM_LIST])
        assertEquals(CoverShapeOption.Square, shapes[CoverShapeSlot.ALBUM_DETAIL])
        assertEquals(CoverShapeOption.Circle, shapes[CoverShapeSlot.ARTIST_LIST])
        assertEquals(CoverShapeOption.Clover4Leaf, shapes[CoverShapeSlot.ARTIST_DETAIL])
    }

    @Test
    fun `slot names round trip for nav keys`() {
        CoverShapeSlot.entries.forEach { slot ->
            assertEquals(slot, CoverShapeSlot.fromNameOrNull(slot.name))
        }
        assertNull(CoverShapeSlot.fromNameOrNull(""))
        assertNull(CoverShapeSlot.fromNameOrNull(null))
        assertNull(CoverShapeSlot.fromNameOrNull("NOT_A_SLOT"))
    }

    @Test
    fun `shared-element transitions can morph between any pair of catalog shapes`() {
        val shapes = CoverShapeOption.entries
        // 不同顶点数的代表形状两两组合：Morph 内部会切分曲线对齐，任意两形状都应可构造。
        val representative = listOf(
            CoverShapeOption.Square,
            CoverShapeOption.Cookie9Sided,
            CoverShapeOption.Circle,
            CoverShapeOption.Heart,
            CoverShapeOption.Sunny,
            CoverShapeOption.Triangle,
            CoverShapeOption.Pill,
        )
        representative.forEach { from ->
            representative.forEach { to ->
                Morph(from.polygon, to.polygon)
            }
        }
        assertEquals(35, shapes.size)
    }

    @Test
    fun `cover style defaults to shaped card and unknown names fall back`() {
        val styles = CoverStyleSettings()
        assertEquals(CoverStyle.SHAPED_CARD, styles[CoverStylePage.METADATA_EDITOR])
        assertEquals(CoverStyle.SHAPED_CARD, styles[CoverStylePage.ALBUM_DETAIL])
        assertEquals(CoverStyle.IMMERSIVE_COVER, CoverStyleSettings.styleFromName("IMMERSIVE_COVER"))
        assertEquals(CoverStyle.SHAPED_CARD, CoverStyleSettings.styleFromName("NOT_A_STYLE"))
        assertEquals(CoverStyle.SHAPED_CARD, CoverStyleSettings.styleFromName(null))
    }

    @Test
    fun `immersive cover style resolves to sharp rectangle for that page only`() {
        val shapes = CoverShapes.from(
            CoverShapeSettings(metadataEditor = "Heart", albumDetail = "Cookie9Sided"),
            CoverStyleSettings(
                metadataEditor = CoverStyle.IMMERSIVE_COVER,
                albumDetail = CoverStyle.SHAPED_CARD,
            ),
        )
        assertTrue(shapes.isImmersive(CoverShapeSlot.METADATA_EDITOR))
        assertFalse(shapes.isImmersive(CoverShapeSlot.ALBUM_DETAIL))
        assertFalse(shapes.isImmersive(CoverShapeSlot.SONG_LIST))

        // The stored shape choice is preserved for when the page switches back to the shaped card.
        assertEquals(CoverShapeOption.Heart, shapes[CoverShapeSlot.METADATA_EDITOR])
        assertNotSame(
            shapes[CoverShapeSlot.METADATA_EDITOR].polygon,
            shapes.polygonFor(CoverShapeSlot.METADATA_EDITOR),
        )
        assertSame(
            shapes[CoverShapeSlot.ALBUM_DETAIL].polygon,
            shapes.polygonFor(CoverShapeSlot.ALBUM_DETAIL),
        )
        assertSame(
            shapes[CoverShapeSlot.SONG_LIST].polygon,
            shapes.polygonFor(CoverShapeSlot.SONG_LIST),
        )
    }
}
