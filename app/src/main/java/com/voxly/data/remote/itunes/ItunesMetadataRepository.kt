package com.voxly.data.remote.itunes

import android.os.SystemClock

import timber.log.Timber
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

private const val TAG = "ItunesMetadata"

/**
 * iTunes/Apple Music-specific metadata repository.
 * Wraps ITunesRepository with Flow-based streaming support and settings integration.
 */
@Singleton
class ItunesMetadataRepository @Inject constructor(
    private val iTunesRepository: ITunesRepository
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
            "iTunes query start type=artist_album artist=$artist album=$album",
            TAG
        )

        supervisorScope {
            launch {
                try {
                    val result = iTunesRepository.searchByArtistAlbum(artist, album)
                    result
                        .map { applyLimit(it, limit) }
                        .onSuccess { releases ->
                            if (releases.isEmpty()) {
                                Timber.w("iTunes: 0 results for artist=$artist album=$album (HTTP 200, no error)")
                            }
                            releases.forEach { release ->
                                trySend(OnlineSourceResult.ReleaseResult(release, OnlineSource.ITUNES))
                            }
                        }
                        .onFailure { error ->
                            trySend(OnlineSourceResult.Error(OnlineSource.ITUNES, error.message ?: "Failed"))
                        }
                } catch (e: Exception) {
                    trySend(OnlineSourceResult.Error(OnlineSource.ITUNES, e.message ?: "Failed"))
                } finally {
                    trySend(OnlineSourceResult.SourceCompleted(OnlineSource.ITUNES))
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
            "iTunes query start type=track title=$title artist=${artist ?: ""}",
            TAG
        )

        supervisorScope {
            launch {
                try {
                    val result = iTunesRepository.searchByTrack(title, artist)
                    Timber.d("iTunes raw results count: ${result.getOrNull()?.size ?: 0}")
                    result
                        .map { applyLimit(it, limit) }
                        .onSuccess { recordings ->
                            if (recordings.isEmpty()) {
                                Timber.w("iTunes: 0 results for title=$title artist=${artist ?: ""} (HTTP 200, no error)")
                            }
                            recordings.forEach { recording ->
                                trySend(OnlineSourceResult.RecordingResult(recording, OnlineSource.ITUNES))
                            }
                        }
                        .onFailure { error ->
                            trySend(OnlineSourceResult.Error(OnlineSource.ITUNES, error.toUserFriendlyError()))
                        }
                } catch (e: Exception) {
                    trySend(OnlineSourceResult.Error(OnlineSource.ITUNES, e.toUserFriendlyError()))
                } finally {
                    trySend(OnlineSourceResult.SourceCompleted(OnlineSource.ITUNES))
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
                    val result = iTunesRepository.searchByTrack(title, artist)
                    result.getOrNull()?.forEach { recording ->
                        trySend(OnlineSourceResult.RecordingResult(recording, OnlineSource.ITUNES))
                    }
                    if (result.isFailure) {
                        trySend(OnlineSourceResult.Error(OnlineSource.ITUNES, result.exceptionOrNull()?.message ?: "Failed"))
                    }
                } catch (e: Exception) {
                    trySend(OnlineSourceResult.Error(OnlineSource.ITUNES, e.message ?: "Failed"))
                } finally {
                    trySend(OnlineSourceResult.SourceCompleted(OnlineSource.ITUNES))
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
        return iTunesRepository.getReleaseDetails(releaseId)
    }

    /**
     * Gets cover art bytes from a URL.
     */
    suspend fun getCoverArtBytes(releaseId: String): Result<ByteArray?> = withContext(Dispatchers.IO) {
        iTunesRepository.getCoverArt(releaseId)
    }

    private fun <T> applyLimit(list: List<T>, limit: Int): List<T> {
        return if (limit <= 0) list else list.take(limit)
    }
}
