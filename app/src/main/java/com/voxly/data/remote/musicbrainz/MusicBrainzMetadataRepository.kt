package com.voxly.data.remote.musicbrainz

import android.os.SystemClock

import timber.log.Timber
import com.voxly.data.remote.mapper.OnlineRecordingMapper
import com.voxly.data.remote.mapper.OnlineRecordingMapper.AlbumInfo
import com.voxly.data.remote.mapper.OnlineRecordingMapper.SingerData
import com.voxly.domain.repository.OnlineRecording
import com.voxly.domain.repository.OnlineRelease
import com.voxly.domain.repository.OnlineReleaseDetails
import com.voxly.domain.repository.OnlineSource
import com.voxly.domain.repository.OnlineSourceResult
import com.voxly.data.remote.downloadImageBytes
import com.voxly.data.remote.NetworkConstants
import com.voxly.data.remote.toUserFriendlyError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "MusicBrainzMetadata"

/**
 * MusicBrainz-specific metadata repository.
 * Wraps MusicBrainzRepository with Flow-based streaming support and settings integration.
 */
@Singleton
class MusicBrainzMetadataRepository @Inject constructor(
    private val musicBrainzRepository: MusicBrainzRepository
) {

    /**
     * Searches releases by artist and album with Flow-based streaming.
     */
    fun searchByArtistAlbumFlow(
        artist: String,
        album: String,
        limit: Int
    ): Flow<OnlineSourceResult> = callbackFlow {
        val startedAt = SystemClock.elapsedRealtime()
        Timber.i(
            "MusicBrainz query start type=artist_album artist=$artist album=$album",
            TAG
        )

        supervisorScope {
            launch {
                try {
                    val result = musicBrainzRepository.searchByArtistAlbum(artist, album)
                    result
                        .map { applyLimit(it, limit) }
                        .onSuccess { releases ->
                            if (releases.isEmpty()) {
                                Timber.w("MusicBrainz: 0 results for artist=$artist album=$album (HTTP 200, no error)")
                            }
                            releases.forEach { release ->
                                trySend(OnlineSourceResult.ReleaseResult(release, OnlineSource.MUSICBRAINZ))
                            }
                        }
                        .onFailure { error ->
                            trySend(OnlineSourceResult.Error(OnlineSource.MUSICBRAINZ, error.message ?: "Failed"))
                        }
                } catch (e: Exception) {
                    trySend(OnlineSourceResult.Error(OnlineSource.MUSICBRAINZ, e.message ?: "Failed"))
                } finally {
                    trySend(OnlineSourceResult.SourceCompleted(OnlineSource.MUSICBRAINZ))
                }
            }
        }

        channel.close()
        awaitClose { }
    }

    /**
     * Searches recordings by track title and artist with Flow-based streaming.
     */
    fun searchByTrackFlow(
        title: String,
        artist: String?,
        limit: Int
    ): Flow<OnlineSourceResult> = callbackFlow {
        val startedAt = SystemClock.elapsedRealtime()
        Timber.i(
            "MusicBrainz query start type=track title=$title artist=${artist ?: ""}",
            TAG
        )

        supervisorScope {
            launch {
                try {
                    val result = musicBrainzRepository.searchByTrack(title, artist)
                    result
                        .map { applyLimit(it, limit) }
                        .onSuccess { recordings ->
                            if (recordings.isEmpty()) {
                                Timber.w("MusicBrainz: 0 results for title=$title artist=${artist ?: ""} (HTTP 200, no error)")
                            }
                            recordings.forEach { recording ->
                                trySend(OnlineSourceResult.RecordingResult(recording, OnlineSource.MUSICBRAINZ))
                            }
                        }
                        .onFailure { error ->
                            trySend(OnlineSourceResult.Error(OnlineSource.MUSICBRAINZ, error.toUserFriendlyError()))
                        }
                } catch (e: Exception) {
                    trySend(OnlineSourceResult.Error(OnlineSource.MUSICBRAINZ, e.toUserFriendlyError()))
                } finally {
                    trySend(OnlineSourceResult.SourceCompleted(OnlineSource.MUSICBRAINZ))
                }
            }
        }

        channel.close()
        awaitClose { }
    }

    /**
     * Searches for recordings with cover art (for cover search) with Flow-based streaming.
     */
    fun searchByTrackForCoverFlow(
        title: String,
        artist: String?,
        limit: Int
    ): Flow<OnlineSourceResult> = callbackFlow {
        supervisorScope {
            launch {
                try {
                    val result = musicBrainzRepository.searchByTrack(title, artist)
                    result.getOrNull()?.forEach { recording ->
                        trySend(OnlineSourceResult.RecordingResult(recording, OnlineSource.MUSICBRAINZ))
                    }
                    if (result.isFailure) {
                        trySend(OnlineSourceResult.Error(OnlineSource.MUSICBRAINZ, result.exceptionOrNull()?.message ?: "Failed"))
                    }
                } catch (e: Exception) {
                    trySend(OnlineSourceResult.Error(OnlineSource.MUSICBRAINZ, e.message ?: "Failed"))
                } finally {
                    trySend(OnlineSourceResult.SourceCompleted(OnlineSource.MUSICBRAINZ))
                }
            }
        }

        channel.close()
        awaitClose { }
    }

    /**
     * Gets detailed metadata for a specific release.
     */
    suspend fun getReleaseDetails(releaseId: String): Result<OnlineReleaseDetails> {
        return musicBrainzRepository.getReleaseDetails(releaseId)
    }

    /**
     * Gets cover art for a release.
     */
    suspend fun getCoverArt(releaseId: String): Result<ByteArray?> {
        return musicBrainzRepository.getCoverArt(releaseId)
    }

    /**
     * Gets cover art bytes from a URL.
     */
    suspend fun getCoverArtBytes(releaseId: String): Result<ByteArray?> = withContext(Dispatchers.IO) {
        try {
            val coverArtUrl = "${MusicBrainzRepository.COVER_ART_ARCHIVE_URL}$releaseId/front"
            val bytes = downloadImageBytes(
                url = coverArtUrl,
                userAgent = NetworkConstants.USER_AGENT_ANDROID,
                referer = "https://musicbrainz.org"
            )
            Result.success(bytes)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun <T> applyLimit(list: List<T>, limit: Int): List<T> {
        return if (limit <= 0) list else list.take(limit)
    }
}
