package com.voxly.data.remote.itunes

import com.voxly.data.remote.SearchQueryBuilder
import com.voxly.data.remote.mapper.OnlineRecordingMapper
import com.voxly.data.local.SettingsDataStore
import com.voxly.data.remote.downloadImageBytes
import com.voxly.domain.repository.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import retrofit2.Response
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of OnlineMetadataRepository using iTunes Search API.
 * Provides access to Apple's music catalog metadata.
 * 
 * Advantages:
 * - No API key required (public API)
 * - High-quality artwork images
 * - Fast response times
 * - Comprehensive metadata
 */
@Singleton
class ITunesRepository @Inject constructor(
    private val iTunesApi: ITunesApi,
    private val settingsDataStore: SettingsDataStore
) : OnlineMetadataRepository {

    companion object {
        const val DEFAULT_LIMIT = 25
        const val MAX_LIMIT = 200

        private const val CACHE_TTL_MS = 10 * 60 * 1000L
        private const val CACHE_MAX_ENTRIES = 64
        private const val RETRY_DELAY_MS = 800L
        private const val RETRY_DELAY_FORBIDDEN_MS = 2_000L

        /** Transient statuses worth one retry (rate limit, timeouts, server hiccups). */
        private val RETRYABLE_STATUS = setOf(403, 408, 429, 500, 502, 503, 504)
    }

    private data class CacheEntry(val expiresAt: Long, val value: Any)

    /**
     * Small in-memory LRU for identical searches/details so a repeated query is
     * instant and always returns the same rows (Apple itself is deterministic).
     */
    private val cache = object : LinkedHashMap<String, CacheEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>): Boolean =
            size > CACHE_MAX_ENTRIES
    }

    private fun <T> cacheGet(key: String): T? = synchronized(cache) {
        val entry = cache[key] ?: return@synchronized null
        if (entry.expiresAt < System.currentTimeMillis()) {
            cache.remove(key)
            return@synchronized null
        }
        @Suppress("UNCHECKED_CAST")
        entry.value as T
    }

    private fun cachePut(key: String, value: Any) = synchronized(cache) {
        cache[key] = CacheEntry(System.currentTimeMillis() + CACHE_TTL_MS, value)
    }

    /**
     * Performs one request with a single retry for transient failures (network
     * errors, rate limiting, 5xx). Cancellation always propagates immediately.
     */
    private suspend fun <T> requestWithRetry(block: suspend () -> Response<T>): Response<T> {
        var lastFailure: Exception? = null
        for (attempt in 0..1) {
            try {
                val response = block()
                if (response.isSuccessful || response.code() !in RETRYABLE_STATUS) {
                    return response
                }
                if (attempt == 1) return response
                val waitMs = if (response.code() == 403 || response.code() == 429) {
                    RETRY_DELAY_FORBIDDEN_MS
                } else {
                    RETRY_DELAY_MS
                }
                Timber.w("iTunes transient HTTP ${response.code()}, retrying in ${waitMs}ms")
                delay(waitMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFailure = e
                if (attempt == 1) break
                Timber.w(e, "iTunes request failed, retrying once")
                delay(RETRY_DELAY_MS)
            }
        }
        throw lastFailure ?: IllegalStateException("iTunes request failed")
    }

    override suspend fun searchByArtistAlbum(
        artist: String,
        album: String
    ): Result<List<OnlineRelease>> = withContext(Dispatchers.IO) {
        try {
            val searchTerm = buildString {
                append(artist)
                if (album.isNotBlank()) {
                    append(" ")
                    append(album)
                }
            }
            val searchSettings = getSearchSettings()
            val cacheKey = "album|$searchTerm|${searchSettings.countryCode}|${searchSettings.limit}"
            cacheGet<List<OnlineRelease>>(cacheKey)?.let { return@withContext Result.success(it) }

            val response = requestWithRetry {
                iTunesApi.searchAlbums(
                    term = searchTerm,
                    limit = searchSettings.limit,
                    country = searchSettings.countryCode
                )
            }

            if (response.isSuccessful) {
                val results = response.body()?.results ?: emptyList()
                
                // Filter and map to OnlineRelease
                val releases = results
                    .filter { it.wrapperType == "collection" || it.collectionId != null }
                    .map { result ->
                        OnlineRelease(
                            id = result.collectionId?.toString() ?: result.artistId.toString(),
                            title = result.collectionName ?: "Unknown Album",
                            artist = result.artistName ?: "Unknown Artist",
                            year = result.getReleaseYear(),
                            format = "iTunes Album",
                            trackCount = result.trackCount,
                            coverArtUrl = getHighResArtworkUrl(result.getBestArtworkUrl(), 3000),
                            source = OnlineSource.ITUNES,
                            albumTitle = result.collectionName,
                            genre = result.primaryGenreName,
                            albumArtist = result.collectionArtistName ?: result.artistName,
                            discNumber = result.discNumber,
                            discCount = result.discCount,
                            trackNumber = result.trackNumber
                        )
                    }
                    .distinctBy { it.id } // Remove duplicates

                cachePut(cacheKey, releases)
                Result.success(releases)
            } else {
                Result.failure(Exception("iTunes search failed: ${response.errorBody()?.string()}"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun searchByTrack(
        title: String,
        artist: String?
    ): Result<List<OnlineRecording>> = withContext(Dispatchers.IO) {
        try {
            // 统一查询格式：title artist (title在前，空格分隔)
            val searchTerm = SearchQueryBuilder.build(title, artist)
            val searchSettings = getSearchSettings()
            val cacheKey = "track|$searchTerm|${searchSettings.countryCode}|${searchSettings.limit}"
            cacheGet<List<OnlineRecording>>(cacheKey)?.let { return@withContext Result.success(it) }

            val response = requestWithRetry {
                iTunesApi.searchSongs(
                    term = searchTerm,
                    limit = searchSettings.limit,
                    country = searchSettings.countryCode
                )
            }

            if (response.isSuccessful) {
                val results = response.body()?.results ?: emptyList()
                
                val recordings = results
                    .filter { it.wrapperType == "track" }
                    .map { result ->
                        OnlineRecordingMapper.fromITunes(
                            trackId = result.trackId,
                            trackName = result.trackName,
                            artistName = result.artistName,
                            durationMs = result.trackTimeMillis,
                            collectionId = result.collectionId,
                            artworkUrl100 = result.artworkUrl100,
                            primaryGenreName = result.primaryGenreName,
                            collectionArtistName = result.collectionArtistName,
                            discNumber = result.discNumber,
                            discCount = result.discCount,
                            trackNumber = result.trackNumber,
                            trackCount = result.trackCount,
                            collectionName = result.collectionName,  // 传递专辑名
                            releaseDate = result.releaseDate  // 传递发布日期
                        )
                    }
                    .filter { it.id.isNotBlank() }

                cachePut(cacheKey, recordings)
                Result.success(recordings)
            } else {
                Result.failure(Exception("iTunes track search failed: ${response.errorBody()?.string()}"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getReleaseDetails(
        releaseId: String
    ): Result<OnlineReleaseDetails> = withContext(Dispatchers.IO) {
        try {
            Timber.d("ITunesRepository.getReleaseDetails: releaseId=$releaseId")
            val searchSettings = getSearchSettings()
            val cacheKey = "details|$releaseId|${searchSettings.countryCode}"
            cacheGet<OnlineReleaseDetails>(cacheKey)?.let { return@withContext Result.success(it) }

            // ONE request: `lookup` with entity=song returns the collection AND its tracks
            // (Apple docs: "Look up an album ... including the tracks"). The old flow did a
            // lookup + a full search sequentially, doubling the latency.
            val lookupResponse = requestWithRetry {
                iTunesApi.lookup(
                    id = releaseId.toLongOrNull() ?: 0L,
                    entity = ITunesEntity.MUSIC_TRACK.value,
                    country = searchSettings.countryCode
                )
            }

            if (!lookupResponse.isSuccessful) {
                return@withContext Result.failure(
                    Exception("Failed to lookup release: ${lookupResponse.errorBody()?.string()}")
                )
            }

            val lookupResults = lookupResponse.body()?.results.orEmpty()
            val albumResult = lookupResults.firstOrNull { it.wrapperType == "collection" }
                ?: lookupResults.firstOrNull()
                ?: return@withContext Result.failure(Exception("Release not found in iTunes: results is empty"))
            val collectionId = albumResult.collectionId?.toString() ?: releaseId

            val collectionTracks = lookupResults
                .filter { it.wrapperType == "track" && it.collectionId?.toString() == collectionId }
                .sortedBy { it.trackNumber ?: 0 }
                .map { track ->
                    OnlineTrack(
                        number = track.trackNumber ?: 0,
                        title = track.trackName ?: "Unknown Track",
                        duration = track.getDurationSeconds(),
                        artist = track.artistName,
                        discNumber = track.discNumber
                    )
                }

            val tracks = if (collectionTracks.isNotEmpty()) {
                collectionTracks
            } else {
                // Storefront returned no collection children (e.g. an id that is really a
                // track id): fall back to one search, filtered to this collection.
                val tracksResponse = requestWithRetry {
                    iTunesApi.search(
                        term = "${albumResult.artistName} ${albumResult.collectionName}",
                        entity = ITunesEntity.MUSIC_TRACK.value,
                        limit = MAX_LIMIT,
                        country = searchSettings.countryCode
                    )
                }
                if (tracksResponse.isSuccessful) {
                    tracksResponse.body()?.results
                        ?.filter { it.collectionId?.toString() == collectionId }
                        ?.sortedBy { it.trackNumber ?: 0 }
                        ?.map { track ->
                            OnlineTrack(
                                number = track.trackNumber ?: 0,
                                title = track.trackName ?: "Unknown Track",
                                duration = track.getDurationSeconds(),
                                artist = track.artistName,
                                discNumber = track.discNumber
                            )
                        } ?: emptyList()
                } else {
                    emptyList()
                }
            }

            val details = OnlineReleaseDetails(
                id = releaseId,
                title = albumResult.collectionName ?: "Unknown Album",
                artist = albumResult.artistName ?: "Unknown Artist",
                year = albumResult.getReleaseYear(),
                genre = albumResult.primaryGenreName,
                trackCount = albumResult.trackCount ?: tracks.size,
                tracks = tracks,
                coverArtUrl = getHighResArtworkUrl(albumResult.getBestArtworkUrl(), 3000),
                discCount = albumResult.discCount,
                albumArtist = albumResult.collectionArtistName ?: albumResult.artistName
            )

            cachePut(cacheKey, details)
            Result.success(details)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getCoverArt(releaseId: String): Result<ByteArray?> =
        withContext(Dispatchers.IO) {
            try {
                val searchSettings = getSearchSettings()
                // One lookup (collection + children) to find the best artwork URL.
                val lookupResponse = requestWithRetry {
                    iTunesApi.lookup(
                        id = releaseId.toLongOrNull() ?: 0L,
                        entity = ITunesEntity.MUSIC_TRACK.value,
                        country = searchSettings.countryCode
                    )
                }

                if (!lookupResponse.isSuccessful) {
                    return@withContext Result.success(null)
                }

                val artworkUrl = lookupResponse.body()?.results
                    ?.firstOrNull { it.wrapperType == "collection" || it.collectionId != null }
                    ?.getBestArtworkUrl()
                    ?.let { getHighResArtworkUrl(it, 3000) } // Keep the 3000x3000 original

                if (artworkUrl.isNullOrBlank()) {
                    return@withContext Result.success(null)
                }

                // The 3000x3000 image is large; give it one retry.
                var bytes: ByteArray? = null
                for (attempt in 0..1) {
                    bytes = runCatching {
                        downloadImageBytes(
                            url = artworkUrl,
                            userAgent = "MP3TagAndroid/1.0",
                            referer = "https://music.apple.com"
                        )
                    }.getOrNull()
                    if (bytes != null) break
                }

                Result.success(bytes)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Searches for songs with advanced filtering options.
     * iTunes-specific extension.
     * 
     * @param term Search term
     * @param entity Entity type (song, album, artist)
     * @param limit Maximum results (1-200)
     * @param country Country code
     * @return Search results
     */
    suspend fun searchAdvanced(
        term: String,
        entity: ITunesEntity = ITunesEntity.MUSIC_TRACK,
        limit: Int = DEFAULT_LIMIT,
        country: ITunesCountry? = null
    ): Result<List<ITunesResult>> = withContext(Dispatchers.IO) {
        try {
            val fallbackCountry = getSearchSettings().countryCode
            val response = iTunesApi.search(
                term = term,
                entity = entity.value,
                limit = limit.coerceIn(1, MAX_LIMIT),
                country = country?.code ?: fallbackCountry
            )

            if (response.isSuccessful) {
                Result.success(response.body()?.results ?: emptyList())
            } else {
                Result.failure(Exception("Search failed: ${response.errorBody()?.string()}"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Gets high-resolution artwork URL for a track or album.
     * iTunes provides high-quality artwork that can be accessed by modifying the URL.
     * 
     * @param artworkUrl Original artwork URL (100x100)
     * @param size Desired size (e.g., 600, 1200, 1400)
     * @return High-resolution artwork URL
     */
    fun getHighResArtworkUrl(artworkUrl: String?, size: Int = 3000): String? {
        return artworkUrl
            ?.replace(Regex("\\d+x\\d+"), "${size}x${size}")
            ?.replace("http://", "https://")
    }

    private suspend fun getSearchSettings(): SearchSettings {
        val countryCode = settingsDataStore.appleCountryCode.first()
            .trim()
            .uppercase()
            .ifBlank { "US" }
        val rawLimit = settingsDataStore.onlineSearchLimit.first()
        val limit = if (rawLimit <= 0) MAX_LIMIT else rawLimit.coerceIn(1, MAX_LIMIT)
        return SearchSettings(countryCode, limit)
    }

    private data class SearchSettings(
        val countryCode: String,
        val limit: Int
    )
}
