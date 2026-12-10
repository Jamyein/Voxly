package com.voxly.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxly.R
import com.voxly.domain.repository.AudioRepository
import com.voxly.domain.repository.LyricsRepository
import com.voxly.domain.repository.LyricsSourceResult
import com.voxly.domain.repository.OnlineLyricsResult
import com.voxly.presentation.navigation.OnlineLyricsSearch
import com.voxly.presentation.viewmodel.SearchSeedHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import timber.log.Timber
import java.io.File

/**
 * ViewModel for online lyrics search screen.
 */
@HiltViewModel(assistedFactory = OnlineLyricsSearchViewModel.Factory::class)
class OnlineLyricsSearchViewModel @AssistedInject constructor(
    @Assisted val navKey: OnlineLyricsSearch,
    @ApplicationContext private val context: android.content.Context,
    private val audioRepository: AudioRepository,
    private val lyricsRepository: LyricsRepository,
    private val searchSeedHolder: SearchSeedHolder,
    private val pendingMetadataHolder: PendingMetadataHolder
) : ViewModel() {

    private val filePath: String = navKey.filePath

    // Search query info (exposed for UI)
    private val _searchTitle = MutableStateFlow("")
    val searchTitle: StateFlow<String> = _searchTitle.asStateFlow()

    private val _searchArtist = MutableStateFlow<String?>(null)
    val searchArtist: StateFlow<String?> = _searchArtist.asStateFlow()

    private val _searchAlbum = MutableStateFlow<String?>(null)
    val searchAlbum: StateFlow<String?> = _searchAlbum.asStateFlow()

    private val _lyricsResults = MutableStateFlow<List<OnlineLyricsResult>>(emptyList())
    val lyricsResults: StateFlow<List<OnlineLyricsResult>> = _lyricsResults.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableSharedFlow<String>(replay = 0)
    val errorMessage: SharedFlow<String> = _errorMessage.asSharedFlow()

    private val _searchState = MutableStateFlow(LyricsSearchState())
    val searchState: StateFlow<LyricsSearchState> = _searchState.asStateFlow()

    private val _selectedLyrics = MutableStateFlow<OnlineLyricsResult?>(null)
    val selectedLyrics: StateFlow<OnlineLyricsResult?> = _selectedLyrics.asStateFlow()

    /**
     * Search for lyrics using the audio file's metadata.
     */
    fun search(path: String) {
        val targetPath = path.ifBlank { filePath }
        Timber.tag("Voxly").i("Search started: path=$targetPath")

        viewModelScope.launch {
            _isLoading.update { true }
            _lyricsResults.update { emptyList() }
            _searchState.update { LyricsSearchState() }

            // 优先从 SearchSeedHolder 获取实时编辑值
            val seed = searchSeedHolder.peekSeed(targetPath)

            val track: String
            val artist: String?
            val album: String?

            if (seed != null) {
                // 使用编辑中的实时值，进行清理；标题缺失时用原始文件名兜底
                track = sanitizeSearchTerm(seed.title).orEmpty()
                    .ifBlank { File(targetPath).nameWithoutExtension }
                artist = sanitizeSearchTerm(seed.artist)
                album = sanitizeSearchTerm(seed.album)
            } else {
                // 兜底：从文件读取
                val result = audioRepository.getAudioFile(targetPath)
                result.fold(
                    onSuccess = { audioFile ->
                        val metadata = audioFile.metadata
                        val rawTitle = metadata.title.orEmpty()
                        val rawArtist = metadata.artist?.takeIf { it.isNotBlank() }
                        val rawAlbum = metadata.album?.takeIf { it.isNotBlank() }
                        track = (sanitizeSearchTerm(rawTitle) ?: rawTitle)
                            .ifBlank { File(targetPath).nameWithoutExtension }
                        artist = sanitizeSearchTerm(rawArtist)
                        album = sanitizeSearchTerm(rawAlbum)

                        _searchTitle.update { track }
                        _searchArtist.update { artist }
                        _searchAlbum.update { album }

                        performLyricsSearch(track, artist, album)
                    },
                    onFailure = { error ->
                        _errorMessage.emit("Failed to load audio file: ${error.message}")
                        _isLoading.update { false }
                    }
                )
                return@launch
            }

            _searchTitle.update { track }
            _searchArtist.update { artist }
            _searchAlbum.update { album }

            performLyricsSearch(track, artist, album)
        }
    }

    private fun sanitizeSearchTerm(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val cleaned = value
            .replace('_', ' ')
            .replace('.', ' ')
            .replace(Regex("^\\s*\\d{1,3}[\\s._-]+"), "")
            .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.takeIf { it.length >= 2 }
    }

    private fun performLyricsSearch(track: String, artist: String?, album: String?) {
        if (track.isBlank()) {
            _errorMessage.tryEmit(context.getString(R.string.error_missing_title))
            _isLoading.update { false }
            return
        }
        viewModelScope.launch {
            try {
                _searchState.update { LyricsSearchState(isSearching = true) }
                lyricsRepository.searchOnlineLyricsFlow(track, artist, album).collect { result ->
                    when (result) {
                        is LyricsSourceResult.Result -> {
                            val newResults = _searchState.value.results + result.lyrics
                            _searchState.update { it.copy(results = newResults.toImmutableList()) }
                            _lyricsResults.update { newResults }
                            // Prefetch lyrics content in background (fire-and-forget)
                            prefetchLyricsContent(result.lyrics)
                        }

                        is LyricsSourceResult.SourceCompleted -> {
                            _searchState.update { state ->
                                state.copy(completedSources = (state.completedSources + result.source).toPersistentSet())
                            }
                        }

                        is LyricsSourceResult.Error -> {
                            _searchState.update { state ->
                                state.copy(
                                    errorSources = (state.errorSources + (result.source to result.message)).toPersistentMap()
                                )
                            }
                            _errorMessage.emit(result.message)
                        }
                    }
                }
            } catch (e: Exception) {
                val message = e.message ?: "Lyrics search failed"
                _errorMessage.emit(message)
                _searchState.update { state ->
                    state.copy(errorSources = (state.errorSources + ("System" to message)).toPersistentMap())
                }
            } finally {
                _searchState.update { it.copy(isSearching = false) }
                _isLoading.update { false }
            }
        }
    }

    /**
     * Select lyrics and fetch the actual lyrics content.
     */
    fun selectLyrics(result: OnlineLyricsResult) {
        _selectedLyrics.update { result }
        pendingMetadataHolder.putLyrics(filePath, result)
    }

    /**
     * Prefetch lyrics content in background (fire-and-forget).
     * This downloads lyrics content when search results arrive,
     * so it's ready when user selects a result.
     */
    private fun prefetchLyricsContent(result: OnlineLyricsResult) {
        viewModelScope.launch {
            try {
                lyricsRepository.getOnlineLyrics(result)
                // Result is cached automatically in getOnlineLyrics()
            } catch (e: Exception) {
                // Silently fail - prefetch is best-effort
                Timber.d("Lyrics prefetch failed: ${e.message}")
            }
        }
    }

    /**
     * Get the lyrics content for the selected result.
     * Now uses cache-first approach (prefetched during search).
     */
    suspend fun getLyricsContent(result: OnlineLyricsResult): String? {
        return try {
            val lyrics = lyricsRepository.getOnlineLyrics(result).getOrNull()
            if (lyrics != null) {
                if (lyrics.isSynced) lyrics.toLrcFormat() else lyrics.text
            } else {
                null
            }
        } catch (e: Exception) {
            _errorMessage.emit("Failed to load lyrics: ${e.message}")
            null
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(navKey: OnlineLyricsSearch): OnlineLyricsSearchViewModel
    }
}
