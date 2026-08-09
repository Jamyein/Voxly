package com.voxly.domain.model

/**
 * Per-source lyrics search settings, shared by all lyrics repositories
 * (previously duplicated as private data classes in two repository files).
 */
data class LyricsSourceSettings(
    val enableNetease: Boolean,
    val enableQQMusic: Boolean,
    val searchLimit: Int,
    val priority: List<String>
) {
    val hasAnyEnabledSource: Boolean
        get() = enableNetease || enableQQMusic
}
