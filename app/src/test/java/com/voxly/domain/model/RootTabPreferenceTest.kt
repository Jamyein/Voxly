package com.voxly.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class RootTabPreferenceTest {

    @Test
    fun `auto with a single whitelist directory opens the song list`() {
        assertEquals(RootTab.ALL, RootTabPreference.resolve(RootTabPreference.AUTO, 1))
    }

    @Test
    fun `auto with multiple whitelist directories opens the directory overview`() {
        assertEquals(RootTab.DIRECTORIES, RootTabPreference.resolve(RootTabPreference.AUTO, 2))
        assertEquals(RootTab.DIRECTORIES, RootTabPreference.resolve(RootTabPreference.AUTO, 5))
    }

    @Test
    fun `auto without whitelist directories opens the song list`() {
        assertEquals(RootTab.ALL, RootTabPreference.resolve(RootTabPreference.AUTO, 0))
    }

    @Test
    fun `missing stored preference resolves from the whitelist size`() {
        assertEquals(RootTab.ALL, RootTabPreference.resolve(null, 1))
        assertEquals(RootTab.DIRECTORIES, RootTabPreference.resolve(null, 3))
    }

    @Test
    fun `explicit directory choice wins over the single directory default`() {
        assertEquals(RootTab.DIRECTORIES, RootTabPreference.resolve(RootTab.DIRECTORIES.name, 1))
    }

    @Test
    fun `explicit all choice wins over the multiple directory default`() {
        assertEquals(RootTab.ALL, RootTabPreference.resolve(RootTab.ALL.name, 3))
    }

    @Test
    fun `zero whitelist directories always show the song list`() {
        assertEquals(RootTab.ALL, RootTabPreference.resolve(RootTab.DIRECTORIES.name, 0))
        assertEquals(RootTab.ALL, RootTabPreference.resolve(RootTab.ALL.name, 0))
    }

    @Test
    fun `unrecognized stored value falls back to the whitelist size default`() {
        assertEquals(RootTab.ALL, RootTabPreference.resolve("garbage", 1))
        assertEquals(RootTab.DIRECTORIES, RootTabPreference.resolve("garbage", 2))
    }
}
