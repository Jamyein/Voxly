package com.voxly.data.local.scanner

import com.voxly.core.util.sortedByName
import com.voxly.domain.model.AudioFile

/**
 * Sorts audio files by their display title using the app-wide name ordering
 * (the same key the UI lists and index bars use).
 */
internal fun List<AudioFile>.sortedByDisplayTitle(): List<AudioFile> =
    sortedByName { it.metadata.getDisplayTitle(it.name) }
