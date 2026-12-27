package com.voxly.domain.model

/**
 * Resolves the Files page root tab from the stored preference.
 *
 * The stored value is either an explicit [RootTab] name (the user toggled the view) or
 * [AUTO] (never chosen — the state of every install created before this preference was
 * written explicitly). Under [AUTO] a single whitelist directory opens straight into its
 * song list because the directory overview would only hold one entry; two or more
 * directories still land on the overview. An explicit choice always wins so the toggle
 * stays available.
 */
object RootTabPreference {
    /** Stored sentinel: derive the default from the current whitelist. */
    const val AUTO = "AUTO"

    fun resolve(stored: String?, whitelistDirectoryCount: Int): RootTab {
        if (whitelistDirectoryCount <= 0) return RootTab.ALL
        val explicit = RootTab.entries.firstOrNull { it.name == stored }
        if (explicit != null) return explicit
        return if (whitelistDirectoryCount == 1) RootTab.ALL else RootTab.DIRECTORIES
    }
}
