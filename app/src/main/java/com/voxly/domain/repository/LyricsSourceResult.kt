package com.voxly.domain.repository

import com.voxly.domain.model.Lyrics


/**
 * Sealed class representing the result of an online lyrics search operation.
 * Used for flow-based streaming results from multiple sources.
 */
sealed class LyricsSourceResult {
    /**
     * A successful result containing lyrics data.
     */
    data class Result(
        val lyrics: OnlineLyricsResult,
        val source: String
    ) : LyricsSourceResult()

    /**
     * Indicates that a source has completed sending results.
     */
    data class SourceCompleted(val source: String) : LyricsSourceResult()

    /**
     * An error occurred while searching a source.
     */
    data class Error(val source: String, val message: String) : LyricsSourceResult()
}