package com.voxly.data.local.scanner

import com.voxly.core.util.SortUtil
import com.voxly.domain.model.AudioFile

/**
 * Sorts audio files by their display title using the Chinese collator.
 *
 * Shared by all scan strategies — previously each kept its own
 * `private val chineseCollator = SortUtil.chineseCollator` alias plus an
 * identical `sortedWith(compareBy(...))` call.
 */
internal fun List<AudioFile>.sortedByDisplayTitle(): List<AudioFile> =
    sortedWith(compareBy(SortUtil.chineseCollator) { it.metadata.getDisplayTitle(it.name) })
