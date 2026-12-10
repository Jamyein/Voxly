package com.voxly.presentation.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverUrlTest {

    @Test
    fun `itunes thumbnail keeps the cdn path but downsizes`() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/ab/cd/cover.jpg/300x300bb.jpg",
            toThumbCoverUrl(
                "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/ab/cd/cover.jpg/3000x3000bb.jpg"
            )
        )
    }

    @Test
    fun `qq thumbnail replaces the size segment`() {
        assertEquals(
            "https://y.gtimg.cn/music/photo_new/T002R300x300M000abc.jpg",
            toThumbCoverUrl("https://y.gtimg.cn/music/photo_new/T002R1500x1500M000abc.jpg")
        )
    }

    @Test
    fun `netease thumbnail replaces the param size`() {
        assertEquals(
            "https://p1.music.126.net/abc==.jpg?param=300y300",
            toThumbCoverUrl("https://p1.music.126.net/abc==.jpg?param=3000y3000")
        )
    }

    @Test
    fun `blank url stays null and unknown hosts pass through`() {
        assertNull(toThumbCoverUrl(null))
        assertNull(toThumbCoverUrl("   "))
        assertEquals(
            "https://example.com/cover.jpg",
            toThumbCoverUrl("https://example.com/cover.jpg")
        )
    }
}
