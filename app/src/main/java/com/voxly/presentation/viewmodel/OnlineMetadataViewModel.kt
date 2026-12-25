package com.voxly.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxly.data.local.SettingsDataStore
import com.voxly.data.repository.AggregatedOnlineMetadataRepository
import com.voxly.domain.repository.OnlineSourceResult
import com.voxly.domain.model.AudioMetadata
import com.voxly.domain.model.Lyrics
import com.voxly.domain.repository.AudioRepository
import com.voxly.domain.repository.LyricsRepository
import com.voxly.domain.repository.OnlineMetadataRepository
import com.voxly.domain.repository.OnlineRecording
import com.voxly.domain.repository.OnlineSource
import com.voxly.domain.repository.OnlineRelease
import com.voxly.domain.repository.OnlineReleaseDetails
import com.voxly.domain.util.OnlineSearchSorter
import com.voxly.presentation.navigation.OnlineMetadata
import com.voxly.presentation.viewmodel.SearchSeedHolder
import com.voxly.presentation.ui.loadImageBytesFromUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber
import java.io.File
import javax.inject.Named

@HiltViewModel(assistedFactory = OnlineMetadataViewModel.Factory::class)
class OnlineMetadataViewModel @AssistedInject constructor(
    @Assisted val navKey: OnlineMetadata,
    private val audioRepository: AudioRepository,
    private val onlineMetadataRepository: OnlineMetadataRepository,
    private val lyricsRepository: LyricsRepository,
    private val settingsDataStore: SettingsDataStore,
    private val searchSeedHolder: SearchSeedHolder,
    private val pendingMetadataHolder: PendingMetadataHolder,
    @Named("ApplicationScope") private val appScope: CoroutineScope
) : ViewModel() {

    private val filePath: String = navKey.filePath

    private val _searchState = MutableStateFlow(SearchProgressState())
    val searchState: StateFlow<SearchProgressState> = _searchState.asStateFlow()

    // 单一状态源：_searchState。UI 使用的其余流均派生自它（lesson #25 派生而非快照），
    // 避免 publishLegacySearchState 手动同步多份副本时的遗漏与重复重组。
    val uiState: StateFlow<OnlineMetadataUiState> = _searchState
        .map { it.toUiState() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, OnlineMetadataUiState.Idle)

    val searchResults: StateFlow<List<OnlineRelease>> = _searchState
        .map { it.results }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // selectRelease 获取详情/封面的独立加载状态（区别于搜索结果加载）
    private val _isSelectingRelease = MutableStateFlow(false)
    val isSelectingRelease: StateFlow<Boolean> = _isSelectingRelease.asStateFlow()

    val isLoading: StateFlow<Boolean> = combine(
        _searchState,
        _isSelectingRelease
    ) { state, selecting ->
        state.isSearching || state.isLyricsSearching || selecting
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _selectedRelease = MutableStateFlow<OnlineReleaseDetails?>(null)
    val selectedRelease: StateFlow<OnlineReleaseDetails?> = _selectedRelease.asStateFlow()

    private val _selectedReleaseCandidate = MutableStateFlow<OnlineRelease?>(null)
    val selectedReleaseCandidate: StateFlow<OnlineRelease?> = _selectedReleaseCandidate.asStateFlow()

    private val _searchQuery = MutableStateFlow(OnlineSearchQuery())
    val searchQuery: StateFlow<OnlineSearchQuery> = _searchQuery.asStateFlow()

    private val _errorMessage = MutableSharedFlow<String>()
    val errorMessage: SharedFlow<String> = _errorMessage.asSharedFlow()

    private val _syncedLyricsByReleaseId = MutableStateFlow<Map<String, Lyrics>>(emptyMap())
    private var selectedSyncedLyrics: Lyrics? = null
    private var activeSearchJob: Job? = null
    private var activeLyricsJob: Job? = null
    private var activeSelectReleaseJob: Job? = null
    private var activeSearchId: Long = 0L
    @Volatile
    private var selectionToken: Long = 0L
    
    // 从设置中获取的元数据源优先级
    private var metadataSourcePriority: List<String> = emptyList()
    private val sourcePriorityReady = CompletableDeferred<Unit>()

    // 批量缓冲：按 200ms/10 条批量合并+排序（首条也走排序，避免"谁先到谁在前"的顺序抖动）
    private companion object {
        private const val BATCH_UPDATE_INTERVAL_MS = 200L
        private const val BATCH_FLUSH_COUNT = 10

        /** Details request budget; past this the row's basic info is applied instead. */
        private const val RELEASE_DETAILS_TIMEOUT_MS = 2_000L

        /** Per-attempt budget for the background 3000x3000 cover download. */
        private const val COVER_DOWNLOAD_TIMEOUT_MS = 10_000L
    }
    
    // 预下载的封面图（在应用元数据之前到达时可一并带上）
    private val _downloadedAlbumArt = MutableStateFlow<ByteArray?>(null)
    val downloadedAlbumArt: StateFlow<ByteArray?> = _downloadedAlbumArt.asStateFlow()

    // 标记是否已为当前选择应用过元数据（防止 LaunchedEffect 多次触发）
    private val _hasAppliedForCurrentSelection = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            // 监听元数据源优先级设置变化，实时更新
            // 初始值由下方 first() 提供；drop(1) 只收后续变更，
            // 避免 debounce 窗口内旧值覆盖新值导致的排序回退
            settingsDataStore.sourceConfigurations
                .drop(1)
                .collect { configs ->
                    metadataSourcePriority = configs.metadata.priority()
                }
        }
        viewModelScope.launch {
            // 初始化时获取元数据源优先级设置
            metadataSourcePriority = settingsDataStore.sourceConfigurations.first().metadata.priority()
            sourcePriorityReady.complete(Unit)
        }
    }

    /**
     * 用最新的编辑值发起一次新搜索。
     * 页面每次进入和刷新按钮都调用它：ViewModel 可能是上次的旧实例，
     * 不能依赖 init 时快照的查询，否则编辑页补完标签后必须退出重进才会重新搜索。
     */
    fun searchWithLatestMetadata() {
        // 同步清掉上次的选择（含“已应用”标记），避免页面重组时 auto-apply 的
        // LaunchedEffect 抢在新搜索前面把旧结果回填回编辑页。
        clearSelection()
        viewModelScope.launch {
            // 首屏触发可能早于设置加载，排序依赖数据源优先级，先等它就绪
            sourcePriorityReady.await()
            // 优先从 SearchSeedHolder 获取实时编辑值（未保存的修改）
            val seed = searchSeedHolder.peekSeed(filePath)
            val metadata = if (seed == null) audioRepository.readMetadata(filePath).getOrNull() else null

            val rawTitle = seed?.title ?: metadata?.title
            val rawArtist = seed?.artist ?: metadata?.artist
            val rawAlbum = seed?.album ?: metadata?.album

            // 只有标题是必需的；标题缺失时直接用原始文件名搜索（不清洗、不拆分）
            val title = rawTitle?.takeIf { it.isNotBlank() }?.let { sanitizeSearchSeed(it) ?: it }
                ?: File(filePath).nameWithoutExtension
            val artist = sanitizeSearchSeed(rawArtist) ?: rawArtist
            val album = sanitizeSearchSeed(rawAlbum) ?: rawAlbum

            _searchQuery.update {
                OnlineSearchQuery(
                    title = title,
                    artist = artist,
                    album = album,
                    fromTags = seed != null || (!rawTitle.isNullOrBlank() && !rawArtist.isNullOrBlank() && !rawAlbum.isNullOrBlank())
                )
            }
            if (title.isBlank()) {
                _searchState.update { SearchProgressState(missingTitle = true) }
                return@launch
            }
            autoSearch()
        }
    }

    private fun autoSearch() {
        val query = _searchQuery.value
        searchInternal(query, autoSearchFlow(query))
    }

    fun searchByArtistAlbum(artist: String, album: String) {
        val updated = _searchQuery.value.copy(artist = artist, album = album)
        _searchQuery.update { updated }
        searchInternal(updated, searchByArtistAlbumFlow(artist, album))
    }

    fun searchByTrack(title: String, artist: String? = null) {
        val updated = _searchQuery.value.copy(title = title, artist = artist)
        _searchQuery.update { updated }
        searchInternal(updated, searchByTrackFlow(title, artist))
    }

    private fun searchInternal(
        query: OnlineSearchQuery,
        searcher: Flow<OnlineSourceResult>
    ) {
        Timber.tag("Voxly").i("OnlineMetadata search started: title=${query.title}, artist=${query.artist}, album=${query.album}")
        activeSearchJob?.cancel()
        activeLyricsJob?.cancel()
        // 新搜索不沿用上一次的选择：否则复用的旧 ViewModel 会带着已选结果，
        // 进入页面时立刻触发自动回填（或沿用旧的"已应用"标记）。
        clearSelection()
        val searchId = nextSearchId()

        activeSearchJob = viewModelScope.launch {
            try {
                _syncedLyricsByReleaseId.update { emptyMap() }
                _searchState.update { SearchProgressState(isSearching = true) }

                // Uniform batching: even the first rows go through the sorter, so the
                // visible order never depends on which source answered first. Sorting
                // runs on Dispatchers.Default (sorting cost stays off the main thread).
                val pending = mutableListOf<OnlineRelease>()
                var lastBatchAt = System.currentTimeMillis()

                suspend fun flushBatch() {
                    if (pending.isEmpty() || isSearchOutdated(searchId)) return
                    val batch = pending.toList()
                    pending.clear()
                    val sorted = withContext(Dispatchers.Default) {
                        val merged = mergeReleases(_searchState.value.results, batch)
                        OnlineSearchSorter.sortReleases(
                            releases = merged,
                            title = query.title,
                            artist = query.artist,
                            album = query.album,
                            sourcePriority = metadataSourcePriority
                        )
                    }
                    if (isSearchOutdated(searchId)) return
                    _searchState.update { state ->
                        state.copy(results = sorted, hasAnyResults = sorted.isNotEmpty())
                    }
                    lastBatchAt = System.currentTimeMillis()
                }

                suspend fun enqueue(release: OnlineRelease, source: OnlineSource) {
                    pending.add(release)
                    _searchState.update { state ->
                        state.copy(startedSources = state.startedSources + source)
                    }
                    val now = System.currentTimeMillis()
                    if (pending.size == 1 ||
                        pending.size >= BATCH_FLUSH_COUNT ||
                        now - lastBatchAt >= BATCH_UPDATE_INTERVAL_MS
                    ) {
                        flushBatch()
                    }
                }

                searcher.collect { result ->
                    // A cancelled search must never keep writing into the new search's state.
                    if (isSearchOutdated(searchId)) return@collect
                    when (result) {
                        is OnlineSourceResult.ReleaseResult -> {
                            val normalized = result.release.copy(
                                albumTitle = result.release.albumTitle ?: result.release.title,
                                source = if (result.release.source == OnlineSource.UNKNOWN) result.source else result.release.source
                            )
                            enqueue(normalized, result.source)
                        }

                        is OnlineSourceResult.RecordingResult -> {
                            val release = result.recording.toOnlineRelease() ?: return@collect
                            enqueue(release, result.source)
                        }

                        is OnlineSourceResult.SourceCompleted -> {
                            flushBatch()
                            _searchState.update { state ->
                                state.copy(
                                    completedSources = state.completedSources + result.source,
                                    startedSources = state.startedSources + result.source
                                )
                            }
                        }

                        is OnlineSourceResult.Error -> {
                            flushBatch()
                            _searchState.update { state ->
                                state.copy(
                                    errorSources = state.errorSources + (result.source to result.message),
                                    startedSources = state.startedSources + result.source
                                )
                            }
                        }
                    }
                }

                flushBatch()

                if (isSearchOutdated(searchId)) {
                    _searchState.update { it.copy(isSearching = false, isLyricsSearching = false) }
                    return@launch
                }

                _searchState.update { it.copy(isSearching = false, isLyricsSearching = true) }
                enrichReleasesWithSyncedLyricsIncremental(query, searchId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!isSearchOutdated(searchId)) {
                    _searchState.update { state ->
                        state.copy(
                            isSearching = false,
                            isLyricsSearching = false,
                            errorSources = state.errorSources + (OnlineSource.UNKNOWN to (e.message ?: "Search failed"))
                        )
                    }
                }
            }
        }
    }

    private fun autoSearchFlow(query: OnlineSearchQuery): Flow<OnlineSourceResult> = flow {
        if (query.title.isNotBlank()) {
            emitAll(searchByTrackFlow(query.title, query.artist))
        }
    }

    private fun mergeRelease(old: OnlineRelease?, incoming: OnlineRelease): OnlineRelease {
        if (old == null) return incoming
        return old.copy(
            title = if (old.title.isBlank()) incoming.title else old.title,
            artist = if (old.artist.isBlank()) incoming.artist else old.artist,
            year = old.year ?: incoming.year,
            format = old.format ?: incoming.format,
            trackCount = old.trackCount ?: incoming.trackCount,
            coverArtUrl = old.coverArtUrl ?: incoming.coverArtUrl,
            source = if (old.source == OnlineSource.UNKNOWN) incoming.source else old.source,
            // 空字符串也是"缺失"：网易云/QQ 可能产出 albumTitle=""，若用 ?: 会堵住后续真实专辑名
            songTitle = old.songTitle?.takeIf { it.isNotBlank() } ?: incoming.songTitle,
            albumTitle = old.albumTitle?.takeIf { it.isNotBlank() } ?: incoming.albumTitle,
            discNumber = old.discNumber ?: incoming.discNumber,
            discCount = old.discCount ?: incoming.discCount
        )
    }

    /**
     * Identity of a search row. The source is part of the key: different providers
     * can return the same numeric id, and merging by id alone let one source's row
     * swallow the other's.
     */
    private fun releaseKey(release: OnlineRelease): String = "${release.source.name}:${release.id}"

    private fun mergeRelease(results: List<OnlineRelease>, incoming: OnlineRelease): List<OnlineRelease> {
        val incomingKey = releaseKey(incoming)
        val existingIndex = results.indexOfFirst { releaseKey(it) == incomingKey }
        if (existingIndex < 0) return results + incoming

        val merged = mergeRelease(results[existingIndex], incoming)
        return results.toMutableList().also { it[existingIndex] = merged }
    }

    /**
     * 批量合并：用 key→index 索引一次性归并多条结果，避免逐条 O(n) 线性查找。
     * 保持现有顺序（已排序列表在前，新结果追加在尾部），稳定性与逐条 mergeRelease 一致。
     */
    private fun mergeReleases(results: List<OnlineRelease>, incoming: List<OnlineRelease>): List<OnlineRelease> {
        if (incoming.isEmpty()) return results
        if (results.isEmpty()) return incoming

        val indexById = HashMap<String, Int>(results.size * 2)
        results.forEachIndexed { index, release ->
            indexById.putIfAbsent(releaseKey(release), index)
        }

        val merged = results.toMutableList()
        incoming.forEach { incomingRelease ->
            val key = releaseKey(incomingRelease)
            val existingIndex = indexById[key]
            if (existingIndex != null) {
                merged[existingIndex] = mergeRelease(merged[existingIndex], incomingRelease)
            } else {
                indexById[key] = merged.size
                merged.add(incomingRelease)
            }
        }
        return merged
    }

    private fun enrichReleasesWithSyncedLyricsIncremental(
        query: OnlineSearchQuery,
        searchId: Long
    ) {
        activeLyricsJob?.cancel()
        activeLyricsJob = viewModelScope.launch {
            try {
                val limited = _searchState.value.results.take(30)
                if (limited.isEmpty()) {
                    if (!isSearchOutdated(searchId)) {
                        _searchState.update { it.copy(isLyricsSearching = false) }
                    }
                    return@launch
                }

                _syncedLyricsByReleaseId.update { emptyMap() }

                // 限制歌词预取的并发（最多 5 个），避免对搜索结果一次性发起 30×3=90 个网络请求
                val lyricsSemaphore = Semaphore(5)
                coroutineScope {
                    val deferred: List<kotlinx.coroutines.Deferred<Pair<String, Lyrics?>>> = limited.map { release ->
                        async {
                            lyricsSemaphore.withPermit {
                                release.id to fetchSyncedLyrics(release)
                            }
                        }
                    }

                    // Await all tasks in parallel, then batch update UI
                    val results: List<Pair<String, Lyrics?>> = deferred.awaitAll()
                    if (isSearchOutdated(searchId)) return@coroutineScope

                    // Batch process all results - filter out nulls
                    val updatedLyricsMap = mutableMapOf<String, Lyrics>()
                    results.forEach { (releaseId, lyrics) ->
                        if (lyrics != null) {
                            updatedLyricsMap[releaseId] = lyrics
                        }
                    }

                    // Single state update for all lyrics
                    if (updatedLyricsMap.isNotEmpty()) {
                        _syncedLyricsByReleaseId.update { current ->
                            current + updatedLyricsMap
                        }
                    }

                    // Lyrics only toggle a flag; the list order stays exactly as the
                    // user already saw it (no second re-sort → no visible reshuffle).
                    val updatedResults = _searchState.value.results.map { release ->
                        release.copy(hasSyncedLyrics = updatedLyricsMap.containsKey(release.id))
                    }
                    _searchState.update { state ->
                        state.copy(results = updatedResults, hasAnyResults = updatedResults.isNotEmpty())
                    }
                }
            } finally {
                if (!isSearchOutdated(searchId)) {
                    _searchState.update { it.copy(isLyricsSearching = false) }
                }
            }
        }
    }

    private suspend fun fetchSyncedLyrics(release: OnlineRelease): Lyrics? {
        val track = release.songTitle ?: release.title
        val artist = release.artist
        val album = release.albumTitle ?: release.title
        val match = lyricsRepository.searchOnlineLyrics(
            trackName = track,
            artistName = artist,
            albumName = album
        ).getOrElse { emptyList() }
            .firstOrNull { it.hasSyncedLyrics }

        if (match == null) return null
        val lyrics = lyricsRepository.getOnlineLyrics(match).getOrNull() ?: return null
        return lyrics.takeIf { it.isSynced }
    }

    private fun searchByArtistAlbumFlow(artist: String, album: String): Flow<OnlineSourceResult> {
        val aggregatedRepo = onlineMetadataRepository as? AggregatedOnlineMetadataRepository
        if (aggregatedRepo != null) {
            return aggregatedRepo.searchByArtistAlbumFlow(artist, album)
        }
        return flow {
            onlineMetadataRepository.searchByArtistAlbum(artist, album)
                .onSuccess { releases ->
                    releases.forEach { emit(OnlineSourceResult.ReleaseResult(it, it.source)) }
                    emit(OnlineSourceResult.SourceCompleted(OnlineSource.UNKNOWN))
                }
                .onFailure { error ->
                    emit(OnlineSourceResult.Error(OnlineSource.UNKNOWN, error.message ?: "Failed"))
                    emit(OnlineSourceResult.SourceCompleted(OnlineSource.UNKNOWN))
                }
        }
    }

    private fun searchByTrackFlow(title: String, artist: String?): Flow<OnlineSourceResult> {
        val aggregatedRepo = onlineMetadataRepository as? AggregatedOnlineMetadataRepository
        if (aggregatedRepo != null) {
            return aggregatedRepo.searchByTrackFlow(title, artist)
        }
        return flow {
            onlineMetadataRepository.searchByTrack(title, artist)
                .onSuccess { recordings ->
                    recordings.forEach { emit(OnlineSourceResult.RecordingResult(it, it.source)) }
                    emit(OnlineSourceResult.SourceCompleted(OnlineSource.UNKNOWN))
                }
                .onFailure { error ->
                    emit(OnlineSourceResult.Error(OnlineSource.UNKNOWN, error.message ?: "Failed"))
                    emit(OnlineSourceResult.SourceCompleted(OnlineSource.UNKNOWN))
                }
        }
    }

    private fun OnlineRecording.toOnlineRelease(): OnlineRelease? {
        // The row id is the track id; the album id travels separately in releaseId so
        // tracks of one album are independent rows and detail lookups still work.
        val rowId = id.takeIf { it.isNotBlank() }
            ?: releaseId?.takeIf { it.isNotBlank() }
            ?: return OnlineRelease(
                id = "unknown-${System.nanoTime()}",
                title = title,
                artist = artist,
                year = this.year,
                format = null,
                trackCount = null,
                coverArtUrl = coverArtUrl,
                source = source,
                songTitle = title,
                albumTitle = album,
                discNumber = discNumber,
                discCount = discCount,
                trackNumber = trackNumber,
                recordLabel = recordLabel,
                comment = comment,
                genre = genre,
                lyrics = lyrics,
                albumArtist = albumArtist,
                releaseId = null
            )

        return OnlineRelease(
            id = rowId,
            title = title,
            artist = artist,
            year = this.year,
            format = null,
            trackCount = null,
            coverArtUrl = coverArtUrl,
            source = source,
            songTitle = title,
            albumTitle = album,
            discNumber = discNumber,
            discCount = discCount,
            trackNumber = trackNumber,
            recordLabel = recordLabel,
            comment = comment,
            genre = genre,
            lyrics = lyrics,
            albumArtist = albumArtist,
            releaseId = releaseId
        )
    }

    private fun nextSearchId(): Long {
        activeSearchId += 1
        return activeSearchId
    }

    private fun isSearchOutdated(searchId: Long): Boolean = searchId != activeSearchId

    fun selectRelease(release: OnlineRelease) {
        Timber.d("selectRelease called: id=${release.id}, title=${release.title}, source=${release.source}")
        val token = ++selectionToken

        // 重置应用状态，允许新的选择触发自动回填
        _hasAppliedForCurrentSelection.update { false }

        // Cancel previous release selection coroutines before starting new ones
        activeSelectReleaseJob?.cancel()

        _selectedReleaseCandidate.update { release }
        _selectedRelease.update { null }
        selectedSyncedLyrics = _syncedLyricsByReleaseId.value[release.id]
        _downloadedAlbumArt.update { null }
        _isSelectingRelease.update { true }

        // The 3000x3000 cover keeps its original resolution but downloads in the
        // BACKGROUND on the application scope: a slow image must not block returning
        // to the editor, and the download survives this screen being popped. If it
        // arrives after the metadata was applied, it is handed to the editor through
        // the pending-cover channel.
        val coverUrl = release.coverArtUrl
        if (!coverUrl.isNullOrBlank()) {
            appScope.launch {
                val bytes = downloadCoverWithRetry(coverUrl)
                if (bytes == null || selectionToken != token) return@launch
                if (_hasAppliedForCurrentSelection.value) {
                    pendingMetadataHolder.putLateCover(filePath, bytes)
                } else {
                    _downloadedAlbumArt.update { bytes }
                }
            }
        }

        activeSelectReleaseJob = viewModelScope.launch {
            supervisorScope {
                launch {
                    try {
                        val detailsId = release.releaseId ?: release.id
                        val aggregated = onlineMetadataRepository as? AggregatedOnlineMetadataRepository
                        val result = withTimeoutOrNull(RELEASE_DETAILS_TIMEOUT_MS) {
                            aggregated?.getReleaseDetailsForSource(release.source, detailsId)
                                ?: onlineMetadataRepository.getReleaseDetails(detailsId)
                        }
                        result?.fold(
                            onSuccess = { details ->
                                if (selectionToken == token) _selectedRelease.update { details }
                            },
                            onFailure = { error ->
                                Timber.w(error, "Failed to get release details for ${release.id} from ${release.source}")
                                if (selectionToken == token) {
                                    _errorMessage.emit("无法获取专辑详情，将应用基本信息 (来源: ${release.source})")
                                    _selectedRelease.update { null }
                                }
                            }
                        ) ?: run {
                            Timber.w("selectRelease: details timed out for ${release.id}")
                            if (selectionToken == token) {
                                _errorMessage.emit("获取专辑详情超时，将应用基本信息 (来源: ${release.source})")
                                _selectedRelease.update { null }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.e(e, "Exception while getting release details for ${release.id}")
                        if (selectionToken == token) {
                            _errorMessage.emit("获取专辑详情失败，将应用基本信息 (来源: ${release.source})")
                            _selectedRelease.update { null }
                        }
                    } finally {
                        if (selectionToken == token) _isSelectingRelease.update { false }
                    }
                }

                launch {
                    try {
                        val lyrics = fetchSyncedLyrics(release)
                        if (lyrics != null) {
                            _syncedLyricsByReleaseId.update {
                                _syncedLyricsByReleaseId.value.toMutableMap().apply {
                                    put(release.id, lyrics)
                                }
                            }
                            if (_selectedReleaseCandidate.value?.id == release.id) {
                                selectedSyncedLyrics = lyrics
                            }
                            Timber.d("selectRelease: lyrics preloaded for ${release.id}")
                        }
                    } catch (e: Exception) {
                        Timber.w(e, "selectRelease: failed to preload lyrics for ${release.id}")
                    }
                }
            }
        }
    }

    /**
     * Downloads the 3000x3000 artwork with one retry. The underlying OkHttp call is
     * cancellable, so a slow connection stops at the timeout instead of blocking for
     * the socket's full read timeout.
     */
    private suspend fun downloadCoverWithRetry(url: String): ByteArray? {
        repeat(2) { attempt ->
            val bytes = withTimeoutOrNull(COVER_DOWNLOAD_TIMEOUT_MS) {
                loadImageBytesFromUrl(url)
            }
            if (bytes != null) return bytes
            if (attempt == 0) delay(800L)
        }
        return null
    }

    /**
     * Get synced lyrics for the selected release.
     * Note: Lyrics should be preloaded in selectRelease, so this only reads from cache.
     */
    private fun getSyncedLyricsForSelected(): Lyrics? {
        val candidate = _selectedReleaseCandidate.value ?: return null

        // Get from cache (should be preloaded in selectRelease)
        return _syncedLyricsByReleaseId.value[candidate.id]
    }

    fun applyMetadata(): AudioMetadata? {
        if (_hasAppliedForCurrentSelection.value) {
            Timber.d("applyMetadata: already applied for current selection, skipping")
            return null
        }

        val details = _selectedRelease.value
        val candidate = _selectedReleaseCandidate.value
        
        val asyncLyrics = getSyncedLyricsForSelected()
        val albumArt = _downloadedAlbumArt.value

        // Prefer the row the user tapped (that exact track) over the album's first
        // track; the old code always applied track #1's title/number.
        val selectedTrack = details?.tracks?.let { tracks ->
            candidate?.trackNumber?.let { number -> tracks.firstOrNull { it.number == number } }
                ?: tracks.firstOrNull()
        }

        val result = if (details != null) {
            val customFields = mutableMapOf<String, String>()
            (candidate?.recordLabel ?: details.recordLabel)?.let { customFields["record_label"] = it }
            (candidate?.comment ?: details.comment)?.let { customFields["comment"] = it }

            AudioMetadata(
                title = candidate?.songTitle?.takeIf { it.isNotBlank() }
                    ?: selectedTrack?.title
                    ?: details.title,
                artist = candidate?.artist?.takeIf { it.isNotBlank() } ?: details.artist,
                album = candidate?.albumTitle?.takeIf { it.isNotBlank() } ?: details.title,
                albumArtist = candidate?.albumArtist?.takeIf { it.isNotBlank() }
                    ?: details.albumArtist ?: details.artist,
                year = candidate?.year?.toString() ?: details.year?.toString(),
                genre = candidate?.genre ?: details.genre,
                trackNumber = candidate?.trackNumber ?: selectedTrack?.number ?: details.trackNumber,
                totalTracks = candidate?.trackCount ?: details.trackCount,
                discNumber = candidate?.discNumber
                    ?: selectedTrack?.discNumber
                    ?: details.discNumber,
                totalDiscs = candidate?.discCount ?: details.discCount,
                comment = candidate?.comment ?: details.comment,
                lyrics = candidate?.lyrics ?: asyncLyrics?.toLrcFormat(),
                albumArt = albumArt,
                customFields = customFields
            )
        } else if (candidate != null) {
            // 构建自定义字段
            val customFields = mutableMapOf<String, String>()
            candidate.recordLabel?.let { customFields["record_label"] = it }
            candidate.comment?.let { customFields["comment"] = it }

            // 优先使用同步获取的歌词（如果有），否则使用异步获取的歌词
            val lyricsText = candidate.lyrics ?: asyncLyrics?.toLrcFormat()

            AudioMetadata(
                title = candidate.songTitle ?: candidate.title,
                artist = candidate.artist,
                album = candidate.albumTitle ?: candidate.title,
                albumArtist = candidate.artist,
                year = candidate.year?.toString(),
                genre = candidate.genre,
                trackNumber = candidate.trackNumber,
                totalTracks = candidate.trackCount,
                discNumber = candidate.discNumber,
                totalDiscs = candidate.discCount,
                comment = candidate.comment,
                lyrics = lyricsText,
                albumArt = albumArt,
                customFields = customFields
            )
        } else {
            null
        }

        if (result != null) {
            _hasAppliedForCurrentSelection.update { true }
            pendingMetadataHolder.put(filePath, result)
            Timber.d("applyMetadata: marked current selection as applied and stored pending metadata")
        }

        return result
    }

    fun clearSelection() {
        selectionToken += 1
        _selectedRelease.update { null }
        _selectedReleaseCandidate.update { null }
        selectedSyncedLyrics = null
        _downloadedAlbumArt.update { null }
        _isSelectingRelease.update { false }
        _hasAppliedForCurrentSelection.update { false }
    }

    fun clearErrorMessage() {
        
    }

    private fun sanitizeSearchSeed(value: String?): String? {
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

    @AssistedFactory
    interface Factory {
        fun create(navKey: OnlineMetadata): OnlineMetadataViewModel
    }
}

data class OnlineSearchQuery(
    val title: String = "",
    val artist: String? = null,
    val album: String? = null,
    val fromTags: Boolean = false
)

data class SearchProgressState(
    val results: List<OnlineRelease> = emptyList(),
    val completedSources: Set<OnlineSource> = emptySet(),
    val errorSources: Map<OnlineSource, String> = emptyMap(),
    val startedSources: Set<OnlineSource> = emptySet(),  // 实际开始搜索的源
    val isSearching: Boolean = false,
    val isLyricsSearching: Boolean = false,
    val hasAnyResults: Boolean = false,
    val missingTitle: Boolean = false
) {
    fun toUiState(): OnlineMetadataUiState = when {
        missingTitle -> OnlineMetadataUiState.MissingTitle
        isSearching && results.isEmpty() -> OnlineMetadataUiState.Searching
        (isSearching || isLyricsSearching) && results.isNotEmpty() -> {
            OnlineMetadataUiState.PartialResults(results)
        }
        results.isNotEmpty() -> OnlineMetadataUiState.Results(results)
        errorSources.isNotEmpty() -> {
            OnlineMetadataUiState.Error(
                errorSources.values.firstOrNull() ?: "Search failed"
            )
        }
        !isSearching && !isLyricsSearching -> OnlineMetadataUiState.NoResults
        else -> OnlineMetadataUiState.Searching
    }
}

sealed class OnlineMetadataUiState {
    data object Idle : OnlineMetadataUiState()
    data object Searching : OnlineMetadataUiState()
    data object MissingTitle : OnlineMetadataUiState()
    data class PartialResults(val releases: List<OnlineRelease>) : OnlineMetadataUiState()
    data object NoResults : OnlineMetadataUiState()
    data class Results(val releases: List<OnlineRelease>) : OnlineMetadataUiState()
    data class Error(val message: String) : OnlineMetadataUiState()
}
