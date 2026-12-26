package com.voxly.data.repository

import com.voxly.core.util.Constants
import com.voxly.core.util.PerfLog
import com.voxly.data.local.AudioFileScanner
import com.voxly.data.local.MediaStoreVersionCache
import com.voxly.data.local.MusicLibraryCache
import com.voxly.data.local.SettingsDataStore
import com.voxly.data.local.groupFilesBySelectedDirectory
import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.ArtistGroup
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.WhitelistDirectory
import com.voxly.domain.repository.LibraryChangeEvent
import com.voxly.domain.repository.LibraryDataHolder
import com.voxly.domain.repository.LibraryRepository
import com.voxly.domain.repository.LibraryScanState
import com.voxly.domain.repository.RefreshStrategy
import com.voxly.domain.repository.WhitelistRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.File
import java.util.LinkedHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Real implementation of [LibraryRepository].
 *
 * Wires together [LibraryDataHolder] (event bus + refresh counter),
 * [AudioFileScanner] (data flows + scan implementation), and the unified
 * scan coordination behind a single interface. ViewModels that inject this
 * class depend on one abstraction instead of multiple data-layer classes.
 *
 * This class is the **single owner of scan coordination** (moved from
 * `LibraryScanViewModel`): it consumes the unified change-event bus, merges
 * refresh requests, runs the scan jobs, owns the initial-load/skeleton signal
 * and the MediaStore version short-circuit. It runs on the application scope,
 * so scanning is fully decoupled from Activity/ViewModel lifecycles.
 *
 * The selected (whitelist) directory set is NOT mirrored here — every scan
 * decision reads [WhitelistRepository] synchronously (zero-copy, lesson #24),
 * and the display projections live in [AudioFileScanner].
 *
 * Provides unified scanning operations for:
 * - Global device scan
 * - Incremental scan (new/modified files)
 * - Directory-specific scan
 * - Single file sync (after metadata edit)
 *
 * Also watches settings changes for auto-refresh.
 */
@Singleton
class LibraryRepositoryImpl @Inject constructor(
    private val libraryDataHolder: LibraryDataHolder,
    private val audioFileScanner: AudioFileScanner,
    private val musicLibraryCache: MusicLibraryCache,
    private val settingsDataStore: SettingsDataStore,
    private val mediaStoreVersionCache: MediaStoreVersionCache,
    private val whitelistRepository: WhitelistRepository,
    private val scanProgressTracker: LibraryScanProgressTracker,
    @Named("ApplicationScope") private val scope: CoroutineScope,
) : LibraryRepository {

    companion object {
        private const val TAG = "LibraryRepository"
        private const val RESUME_REFRESH_THROTTLE_MS = 3_000L
        private const val EVENT_MERGE_WINDOW_MS = 400L
    }

    // Flag to prevent duplicate settings watching
    private var isWatchingSettings = false

    // Settings change tracking (null = baseline not yet established)
    private var lastMinDurationFilterEnabled: Boolean? = null
    private var lastWhitelistEnabled: Boolean? = null
    private var lastBlacklistEnabled: Boolean? = null

    override val isRefreshing: StateFlow<Boolean> = libraryDataHolder.isRefreshing
    override val scanError: SharedFlow<String> = libraryDataHolder.scanError
    override val scanProgress: StateFlow<LibraryScanState> = scanProgressTracker.state

    // Data flows delegate to the scanner.
    // allAudios reads the shared filtered library (filteredAllAudios) so callers
    // see exactly what the library displays — whitelist/blacklist/min-duration
    // applied, including files without an album key. Album / artist flows
    // continue to come from the aggregator.
    override val allAudios: StateFlow<List<AudioFile>> = audioFileScanner.filteredAllAudios
    override val albums: StateFlow<List<AlbumGroup>> = audioFileScanner.albums
    override val artists: StateFlow<List<ArtistGroup>> = audioFileScanner.artists

    // ─── Scan coordination state ─────────────────────────────────────────
    private val _directoryLoadingState = MutableStateFlow<Set<String>>(emptySet())
    override val directoryLoadingState: StateFlow<Set<String>> = _directoryLoadingState.asStateFlow()

    private val _isInitialLoad = MutableStateFlow(true)
    override val isInitialLoad: StateFlow<Boolean> = _isInitialLoad.asStateFlow()

    private var scanJob: Job? = null
    private var directoryScanJob: Job? = null

    /**
     * The tracked session whose scan is currently executing in [scanJob], if
     * any. Set inside the job so a cancel request can cancel exactly that job.
     */
    @Volatile
    private var activeTrackedScan: LibraryScanProgressTracker.TrackedScanSession? = null

    /**
     * Timestamp of the last [refreshOnResume] dispatch. Throttles ON_RESUME
     * refresh requests so rapid resume/pause cycles (notification shade,
     * permission dialogs, system dialogs) don't spam scans.
     */
    private var lastResumeRefreshAt = 0L

    /**
     * True until the first ON_RESUME fires. The first resume happens during
     * onCreate, while the cold-start SnapshotCheck (checkDirectorySnapshotsOnStart)
     * already requests the identical INCREMENTAL scan — emitting a second one
     * only delays the merge flush. Skipping it leaves the SnapshotCheck as the
     * single cold-start trigger.
     */
    private var isFirstResume = true

    // ─── Unified change-event bus merge state ───────────────────────────
    // Incoming LibraryChangeEvents are coalesced here before a scan runs:
    // a pending Global supersedes all pending Directory events (it covers
    // them), and Directory events for different URIs merge into one scan.
    private var pendingGlobal: LibraryChangeEvent.Global? = null
    private val pendingDirectories = LinkedHashMap<String, LibraryChangeEvent.Directory>()
    private var flushJob: Job? = null

    init {
        // Unified change-event bus consumer — every refresh trigger
        // (MediaStore observer, SAF watcher, pull-to-refresh, batch edits,
        // metadata save, on-resume, cold start, directory management) emits a
        // LibraryChangeEvent via LibraryDataHolder; this coordinator merges and
        // runs the scan. Previously consumed by LibraryScanViewModel — the data
        // layer owns scan coordination (application scope), ViewModels only
        // read its flows / call its entry points.
        scope.launch {
            libraryDataHolder.changeEvents()
                .collect { event -> handleChangeEvent(event) }
        }

        // Cache confirmed → release the initial-load skeleton IMMEDIATELY, not
        // when the scan finally runs. The scan pipeline (event-bus merge
        // window + hasCachedData probes) can take >1s to reach loadAudioFiles,
        // during which the Directory/All overview would flash the skeleton even
        // though the aggregator already rendered the cached library. Display is
        // fully independent of the scan (lesson #28).
        scope.launch {
            audioFileScanner.libraryInitialized.first { it }
            if (audioFileScanner.hasCachedData()) {
                _isInitialLoad.update { false }
            }
        }

        // Release the skeleton on DATA readiness, not scan completion (lesson
        // #28): whenever the filtered library materializes non-empty rows —
        // even from a partial/progressive scan whose job was later cancelled —
        // the skeleton must go away. This is the primary release; the finally
        // blocks in loadAudioFiles / launchDirectoryScan are the backup for the
        // empty-library first scan.
        scope.launch {
            audioFileScanner.filteredAllAudios.collect { files ->
                if (files.isNotEmpty()) {
                    _isInitialLoad.update { false }
                }
            }
        }

        scope.launch {
            // D10: let the first frame render from the cache before the cold-start
            // incremental scan competes for disk/binder. The aggregator publishes
            // libraryInitialized as soon as the cache is materialized (true even on
            // an empty first install), so this waits for data readiness, not for
            // the scan itself; the timeout keeps a stuck build from skipping the
            // scan entirely.
            withTimeoutOrNull(3_000L) { audioFileScanner.libraryInitialized.first { it } }
            delay(500L)
            startWatchingSettings()
            checkDirectorySnapshotsOnStart()
        }
    }

    private suspend fun checkDirectorySnapshotsOnStart() {
        // Zero-copy: no selection restore needed — scans read the
        // WhitelistRepository live. Unconditionally request an incremental scan
        // on cold start: the previous snapshot-count gate was unreliable for
        // external deletions (both values reflected the pre-deletion state),
        // and SAF-only deletions never change the MediaStore version, so no
        // watcher fires. SnapshotCheck maps to Global(INCREMENTAL) — a diff
        // scan, not a full rescan, and the skeleton is released by data
        // readiness / loadAudioFiles so cold start stays instant.
        libraryDataHolder.requestSnapshotCheck()
    }

    // ─── Event merge ─────────────────────────────────────────────────────

    /**
     * Merges a [LibraryChangeEvent] into the pending state.
     *  - [LibraryChangeEvent.Directory] coalesces per directory URI.
     *  - [LibraryChangeEvent.Global] supersede all pending directory work and
     *    schedule one merged scan. Merge rule: the strongest pending strategy
     *    wins — a later LAZY request (e.g. ON_RESUME after the folder picker
     *    closes) must NOT downgrade a pending INCREMENTAL/FORCE scan, or the
     *    whitelist-add scan gets replaced by a LAZY no-op and never runs.
     *  - [LibraryChangeEvent.SnapshotCheck] schedules the cold-start incremental
     *    scan (see [checkDirectorySnapshotsOnStart]).
     */
    private fun handleChangeEvent(event: LibraryChangeEvent) {
        when (event) {
            is LibraryChangeEvent.Directory -> {
                if (pendingGlobal != null) return
                pendingDirectories[event.directoryUri] = event
                scheduleFlush()
            }
            is LibraryChangeEvent.Global -> {
                val existing = pendingGlobal
                // Strategy strengths by enum ordinal: LAZY(0) < INCREMENTAL(1) < FORCE(2).
                // A weaker request must not downgrade a pending stronger scan, but
                // its progress-tracking flags still merge into the pending work.
                val merged = LibraryChangeEvent.Global(
                    strategy = if (existing == null || event.strategy.ordinal >= existing.strategy.ordinal) {
                        event.strategy
                    } else {
                        existing.strategy
                    },
                    trackProgress = existing?.trackProgress == true || event.trackProgress,
                    untracked = existing?.untracked == true || event.untracked
                )
                if (merged != existing) {
                    pendingGlobal = merged
                    pendingDirectories.clear()
                    scheduleFlush()
                }
            }
            is LibraryChangeEvent.SnapshotCheck -> {
                if (pendingGlobal == null) {
                    // Cold-start snapshot check. With cached data the aggregator
                    // already rendered the library, but this incremental scan is
                    // the guaranteed purge point for external deletions: SAF
                    // trees have no change notification and the MediaStore version
                    // never changes for SAF-only deletions (lesson #14).
                    // INCREMENTAL is a diff scan, NOT a full rescan — unchanged
                    // files are retained from the cache, only changed files are
                    // re-read. loadAudioFiles releases the skeleton as soon as
                    // cache is confirmed, so this does not flash the loading state.
                    pendingGlobal = LibraryChangeEvent.Global(RefreshStrategy.INCREMENTAL)
                }
                scheduleFlush()
            }
        }
    }

    private fun scheduleFlush() {
        flushJob?.cancel()
        flushJob = scope.launch {
            delay(EVENT_MERGE_WINDOW_MS)
            flushPendingEvents()
        }
    }

    private suspend fun flushPendingEvents() {
        val global = pendingGlobal
        pendingGlobal = null
        if (global != null) {
            val session = if (global.trackProgress) scanProgressTracker.activeSession() else null
            if (global.trackProgress && session == null && !global.untracked) {
                // The tracked request was cancelled during the merge window and
                // nothing else asked for this scan.
                return
            }
            loadAudioFiles(global.strategy, session)
            return
        }

        val dirs = pendingDirectories.values.toList()
        pendingDirectories.clear()
        if (dirs.isEmpty()) return

        val uris = dirs.map { it.directoryUri }.toSet()
        val selected = currentSelectedDirectories().filter { it.uri in uris }
        if (selected.isEmpty()) return

        launchDirectoryScan(
            directories = selected,
            isIncremental = true,
            forceRefresh = dirs.any { it.forceRefresh }
        )
    }

    /**
     * Runs a directory-scoped scan with proper cancellation of any prior run.
     */
    private fun launchDirectoryScan(
        directories: List<WhitelistDirectory>,
        isIncremental: Boolean,
        forceRefresh: Boolean
    ) {
        directoryScanJob?.cancel()
        directoryScanJob = scope.launch {
            libraryDataHolder.beginScan()
            try {
                scanSelectedDirectories(directories, isIncremental, forceRefresh)
            } finally {
                libraryDataHolder.endScan()
                // Same data-readiness rule as loadAudioFiles (lesson #28): a
                // directory-scoped scan that completes or is cancelled must not
                // leave the Files skeleton up while the aggregator renders data.
                _isInitialLoad.update { false }
            }
        }
    }

    // ─── Entry points ────────────────────────────────────────────────────

    override fun refresh(strategy: RefreshStrategy) {
        Timber.tag("Voxly").i("DIAG refresh($strategy) from=${Thread.currentThread().stackTrace.getOrNull(4)?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" }}")
        scope.launch {
            // LAZY: skip the scan entirely when cached data exists. This covers
            // cold start (no recorded MediaStore version yet → version compare
            // can't short-circuit) and resume when nothing changed. The cache is
            // already rendered by the aggregator's direct cache read; external
            // changes are caught by the MediaStore observer / SAF watcher, which
            // request INCREMENTAL.
            if (strategy == RefreshStrategy.LAZY && audioFileScanner.hasCachedData()) {
                Timber.d(TAG, "LAZY refresh with cached data, skipping scan")
                return@launch
            }
            libraryDataHolder.requestGlobalRefresh(strategy)
        }
    }

    override fun refreshWithProgress() {
        // Start the visible session immediately so the settings screen can show
        // the card during the event-merge window; the coordinator picks this
        // session up when the merged scan actually starts.
        scanProgressTracker.start()
        libraryDataHolder.requestGlobalRefresh(
            strategy = RefreshStrategy.INCREMENTAL,
            trackProgress = true
        )
    }

    override fun cancelTrackedScan() {
        val session = scanProgressTracker.activeSession() ?: return
        val running = activeTrackedScan
        // Detach first: anything the cancelling job still reports is ignored.
        scanProgressTracker.cancel(session)
        if (running === session) {
            scanJob?.cancel()
        }
        // A still-pending tracked request is dropped by flushPendingEvents (no
        // active session left); an untracked request merged with it still runs.
    }

    override fun clearScanResult() {
        scanProgressTracker.clearResult()
    }

    override fun initializeApp() {
        // Selection is read from the whitelist repository live (zero-copy);
        // cold start just needs the snapshot-check scan through the unified bus
        // (coalesced with the one requested by checkDirectorySnapshotsOnStart).
        libraryDataHolder.requestSnapshotCheck()
    }

    /**
     * Triggered from MainActivity's ON_RESUME lifecycle event.
     *
     * SAF-picked whitelist directories have no filesystem change notification
     * (no inotify for content:// URIs), so the MediaStore observer in
     * [MediaStoreChangeWatcher] never fires for them. This covers the common
     * "delete a song in the system file manager → switch back to Voxly" flow
     * by requesting an incremental scan on resume. Throttled to coalesce
     * sub-[RESUME_REFRESH_THROTTLE_MS] resume/pause bursts (notification
     * shade, permission dialogs) while still firing for any meaningful
     * backgrounding (>3s).
     *
     * Uses [RefreshStrategy.INCREMENTAL] (not LAZY): LAZY would skip the scan
     * whenever cache exists, silently breaking external-deletion sync — SAF
     * trees have no change notification and SAF-only deletions never change
     * the MediaStore version, so resume is the guaranteed purge point
     * (lesson #14).
     */
    override fun refreshOnResume() {
        // The first ON_RESUME fires during onCreate; the cold-start SnapshotCheck
        // already requests the identical INCREMENTAL scan, so skip the duplicate
        // and let the merge window coalesce the real events.
        if (isFirstResume) {
            isFirstResume = false
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastResumeRefreshAt < RESUME_REFRESH_THROTTLE_MS) return
        lastResumeRefreshAt = now
        libraryDataHolder.requestGlobalRefresh(RefreshStrategy.INCREMENTAL)
    }

    override fun refreshDirectoryIncremental(directoryUri: String) {
        val dir = currentSelectedDirectories().firstOrNull { it.uri == directoryUri } ?: return
        libraryDataHolder.requestDirectoryRefresh(
            directoryUri = dir.uri,
            directoryPath = dir.path,
            forceRefresh = false
        )
    }

    // ─── Scan execution ──────────────────────────────────────────────────

    /**
     * Current whitelist directories read synchronously (zero-copy — the
     * repository is the single source of truth; there is no VM-side mirror to
     * go stale). WhitelistRepository publishes every add/remove synchronously
     * (lesson #24), so a just-added directory is always visible to scan
     * decisions.
     */
    private fun currentSelectedDirectories(): List<WhitelistDirectory> =
        whitelistRepository.getWhitelistDirectoriesOnce()

    /**
     * Loads all audio files from device storage.
     *
     * At startup: prefer cache, no incremental scan by default.
     * User manual refresh (pull-to-refresh) triggers incremental scan.
     * Force refresh triggers full rescan.
     *
     * @param strategy LAZY skips the scan when cache exists; INCREMENTAL always
     *   runs the diff scan (mtime-based, unchanged files retained); FORCE does a
     *   full rescan. Cold-start snapshot checks and resume callbacks use
     *   INCREMENTAL so external deletions in SAF whitelist dirs are purged
     *   (lesson #14).
     * @param trackedSession session of a progress-tracked refresh
     *   ([refreshWithProgress]); null for every untracked scan. When the scan
     *   completes the session publishes Completed, on failure Failed, and on
     *   cancellation (after being detached) it just abandons itself.
     */
    private fun loadAudioFiles(
        strategy: RefreshStrategy = RefreshStrategy.LAZY,
        trackedSession: LibraryScanProgressTracker.TrackedScanSession? = null
    ) {
        // A LAZY no-op must never cancel an in-flight scan. loadAudioFiles used
        // to cancel scanJob unconditionally, so a resume/periodic LAZY event
        // arriving mid-scan killed the whitelist incremental before it wrote to
        // the cache — logs showed the scan, the UI never updated. LAZY means
        // "nothing to do if cache exists", so an in-flight INCREMENTAL is always
        // more valuable; let it finish.
        if (strategy == RefreshStrategy.LAZY && scanJob?.isActive == true) return
        scanJob?.cancel()
        scanJob = scope.launch {
            // A tracked request can be cancelled between the coordinator's
            // "session is active" check and this job actually starting.
            if (trackedSession != null && !trackedSession.isActive()) return@launch
            if (trackedSession != null) activeTrackedScan = trackedSession
            try {
                val loadStart = PerfLog.now()
                val forceRefresh = strategy == RefreshStrategy.FORCE
                val isIncremental = strategy != RefreshStrategy.FORCE
                val hasCacheNow = audioFileScanner.hasCachedData()
                Timber.tag("Voxly").i("DIAG loadAudioFiles strategy=$strategy hasCache=$hasCacheNow force=$forceRefresh")
                PerfLog.at("M2/loadAudioFiles.start", "strategy=$strategy hasCache=$hasCacheNow")
                // LAZY + cached data = nothing to scan: the aggregator already
                // rendered the cache. Short-circuit BEFORE beginScan so the
                // skeleton / pull-to-refresh never flashes on cold start.
                if (strategy == RefreshStrategy.LAZY && hasCacheNow) {
                    PerfLog.at("M2/scan.skip.lazyCached")
                    _isInitialLoad.update { false }
                    trackedSession?.complete()
                    return@launch
                }
                // MediaStore version short-circuit: when the collection is
                // provably unchanged since the last successful scan, the diff
                // inside the incremental scan would find nothing anyway — skip
                // the two full MediaStore queries + purge entirely. Skipped when
                // FORCE (user asked for a real rescan) and when SAF whitelist
                // dirs are configured (their deletions never bump the MediaStore
                // version, so they are the guaranteed purge point — lesson #14).
                // The MediaStore observer / SAF watcher fire only on real
                // changes, so a changed version always lets this pass.
                if (isIncremental && hasCacheNow && shouldSkipScanForUnchangedMediaStore()) {
                    Timber.tag("Voxly").i("DIAG MediaStore version unchanged, skipping cold-start/resume scan")
                    PerfLog.at("M2/scan.skip.versionUnchanged")
                    _isInitialLoad.update { false }
                    trackedSession?.complete()
                    return@launch
                }
                // Cache is already rendered by the aggregator's kickOffInitialBuild —
                // release the skeleton immediately so the cold-start INCREMENTAL scan
                // runs silently in the background instead of flashing the skeleton /
                // spinner. A first install (no cache) keeps the skeleton until the
                // full scan finishes.
                if (hasCacheNow) {
                    _isInitialLoad.update { false }
                }
                val shouldShowRefresh = forceRefresh || _isInitialLoad.value
                if (shouldShowRefresh) {
                    libraryDataHolder.beginScan()
                }
                try {
                    // Read the whitelist synchronously (zero-copy): a just-added
                    // directory must be scanned directory-scoped, or the scan falls
                    // to the global path and the DIRECTORIES tab stays card-less.
                    val selectedDirs = currentSelectedDirectories()
                    if (selectedDirs.isNotEmpty()) {
                        val hasCache = audioFileScanner.hasCachedData()
                        if (forceRefresh || !hasCache || strategy == RefreshStrategy.INCREMENTAL) {
                            val useIncremental = isIncremental && hasCache
                            scanSelectedDirectories(
                                directories = selectedDirs,
                                isIncremental = useIncremental,
                                forceRefresh = forceRefresh,
                                trackedSession = trackedSession
                            )
                        }
                        _isInitialLoad.update { false }
                    } else {
                        if (forceRefresh || !audioFileScanner.hasCachedData()) {
                            audioFileScanner.scan(
                                directoryPaths = emptyList(),
                                incremental = isIncremental,
                                forceRefresh = forceRefresh,
                                progress = trackedSession
                            )
                        } else if (isIncremental) {
                            // Diff-based incremental scan (MediaStore DATE_MODIFIED >
                            // last scan time): re-reads only changed files, retains the
                            // rest from cache, purges files deleted from MediaStore.
                            // Runs whenever the user, a system trigger, or a cold-start
                            // snapshot check asks for one.
                            audioFileScanner.scan(
                                directoryPaths = emptyList(),
                                incremental = true,
                                forceRefresh = false,
                                progress = trackedSession
                            )
                        }
                        _isInitialLoad.update { false }

                        // Persist the current MediaStore version AFTER a successful
                        // scan so subsequent calls can short-circuit. This is safe
                        // even on the cache-served path: the cache IS the current
                        // MediaStore state at the recorded version.
                        if (!forceRefresh) {
                            val v = mediaStoreVersionCache.current()
                            if (v.isNotEmpty()) settingsDataStore.setLastKnownMediaStoreVersion(v)
                        }
                    }
                    trackedSession?.complete()
                } catch (e: CancellationException) {
                    Timber.tag(TAG).d("Audio files load cancelled")
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).e(e, "Failed to load audio files")
                    val msg = e.message ?: "Unknown scan error"
                    libraryDataHolder.emitScanError(msg)
                    trackedSession?.fail(msg)
                } finally {
                    PerfLog.took("M2/loadAudioFiles", loadStart, "strategy=$strategy")
                    if (shouldShowRefresh) {
                        libraryDataHolder.endScan()
                    }
                    // Release the skeleton even when this scan was cancelled or
                    // failed (lesson #28 — data readiness decides, not scan
                    // completion). A cancelled scan may still have left partial
                    // cache that the aggregator already rendered (Albums/Artists
                    // show data); keeping the Files skeleton up in that case is
                    // exactly the reported bug.
                    _isInitialLoad.update { false }
                }
            } finally {
                if (trackedSession != null) {
                    if (activeTrackedScan === trackedSession) activeTrackedScan = null
                    // No-op when complete()/fail() already detached the session;
                    // otherwise (cancelled / superseded) the card just goes away.
                    trackedSession.abandonIfActive()
                }
            }
        }
    }

    /**
     * True when the MediaStore audio collection is provably unchanged since
     * the last successful scan: cache exists, a version was recorded, and the
     * current [MediaStore.getVersion] matches it.
     *
     * Never returns true when SAF whitelist directories are configured — their
     * external deletions do not bump the MediaStore version, so the per-dir
     * incremental scan on resume/start stays the guaranteed purge point
     * (lesson #14). The check reads DataStore deterministically (first() waits
     * for the stored value), so persisted whitelist dirs are never missed on
     * cold start even while the WhitelistRepository's initial load is still in
     * flight.
     */
    private suspend fun shouldSkipScanForUnchangedMediaStore(): Boolean {
        // SAF-picked dirs bypass the version check entirely.
        if (settingsDataStore.selectedDirectoryUris.first().isNotEmpty()) return false
        val lastVersion = settingsDataStore.lastKnownMediaStoreVersion.first()
        if (lastVersion.isEmpty()) return false
        return runCatching { mediaStoreVersionCache.current() }.getOrDefault("") == lastVersion
    }

    private suspend fun scanSelectedDirectories(
        directories: List<WhitelistDirectory>,
        isIncremental: Boolean = false,
        forceRefresh: Boolean = false,
        trackedSession: LibraryScanProgressTracker.TrackedScanSession? = null
    ) {
        Timber.d(TAG, "Scanning ${directories.size} directories (incremental=$isIncremental, force=$forceRefresh)")
        Timber.tag("Voxly").i("DIAG scanSelectedDirectories incremental=$isIncremental force=$forceRefresh")

        val dirUris = directories.map { it.uri }.toSet()
        _directoryLoadingState.update { it + dirUris }

        try {
            val paths = directories.map { it.path }.filter { it.isNotBlank() }
            val filesByDir = if (paths.isEmpty()) {
                emptyMap<String, List<AudioFile>>()
            } else {
                val files = audioFileScanner.scan(
                    directoryPaths = paths,
                    incremental = isIncremental,
                    forceRefresh = forceRefresh,
                    progress = trackedSession
                )

                withContext(Dispatchers.Default) {
                    groupFilesBySelectedDirectory(files, directories)
                }
            }

            // directoryFiles is derived from filteredAllAudios (Room cache),
            // which the scan above has already updated — nothing to write here.

            directories.forEach { dir ->
                val fileCount = filesByDir[dir.uri]?.size ?: 0
                musicLibraryCache.saveDirectorySnapshot(dir.uri, fileCount)
            }
        } catch (e: CancellationException) {
            Timber.tag(TAG).d("Directory scan cancelled")
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).e("Directory scan failed for ${directories.joinToString { it.path }}", e)
            val msg = e.message ?: "Directory scan failed"
            libraryDataHolder.emitScanError(msg)
            trackedSession?.fail(msg)
        } finally {
            _directoryLoadingState.update { it - dirUris }
        }
    }

    override suspend fun syncFile(filePath: String): Result<AudioFile> {
        return try {
            Timber.d(TAG, "Syncing file to cache: $filePath")
            // Get existing cached entity to preserve mediaStoreAlbumId/ArtistId and audio properties
            val existingEntity = musicLibraryCache.getCachedFileEntity(filePath)

            // Cheap no-op guard: the cached row can only be stale when the file's
            // mtime moved (every tag write updates it). Without this guard the
            // MediaStore observer turns every save into a redundant TagLib
            // re-parse of the file that was just written.
            val fileMtime = File(filePath).lastModified()
            if (existingEntity != null && fileMtime > 0L &&
                existingEntity.fileLastModifiedAt == fileMtime
            ) {
                musicLibraryCache.getCachedFile(filePath)?.let { cached ->
                    PerfLog.at("M4/syncFile.skipUnchanged", "file=$filePath")
                    return Result.success(cached)
                }
            }

            // Re-scan the single file to get updated metadata
            val metadata = audioFileScanner.loadDetailedMetadata(filePath, includeAlbumArt = false)
                ?: throw IllegalStateException("Failed to read metadata for: $filePath")
            val audioInfo = audioFileScanner.loadAudioProperties(filePath)
            val fileSize = File(filePath).length()

            val audioFile = AudioFile(
                path = filePath,
                name = filePath.substringAfterLast('/'),
                size = fileSize,
                duration = audioInfo?.durationMs ?: existingEntity?.duration ?: 0L,
                format = AudioFormat.fromExtension(filePath.substringAfterLast('.', "")),
                bitrate = audioInfo?.bitrate?.let { it / Constants.BPS_TO_KBPS } ?: existingEntity?.bitrate ?: 0,
                sampleRate = audioInfo?.sampleRate ?: existingEntity?.sampleRate ?: 0,
                channels = audioInfo?.channels ?: existingEntity?.channels ?: 0,
                mediaStoreAlbumId = audioFileScanner.queryMediaStoreAlbumId(filePath)
                    ?: existingEntity?.albumId,
                mediaStoreArtistId = existingEntity?.artistId,
                dateAdded = existingEntity?.dateAdded ?: System.currentTimeMillis() / 1000,
                metadata = metadata
            )

            withContext(NonCancellable) {
                audioFileScanner.syncFileToCache(audioFile)
            }

            Timber.d(TAG, "File synced to cache: $filePath")
            Result.success(audioFile)
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Failed to sync file: $filePath")
            Result.failure(e)
        }
    }

    override fun startWatchingSettings() {
        // Prevent duplicate watching
        if (isWatchingSettings) {
            Timber.d(TAG, "Settings watching already active, skipping duplicate start")
            return
        }
        isWatchingSettings = true

        // Use the raw DataStore flows (first emission IS the stored value, no
        // stateIn `false` sentinel). Baseline = first combined emission; only
        // changes after that baseline trigger a FORCE refresh.
        val minDurationFilterEnabled = settingsDataStore.minDurationFilterEnabled
        val whitelistEnabled = settingsDataStore.whitelistEnabled
        val blacklistEnabled = settingsDataStore.blacklistEnabled

        scope.launch {
            combine(
                minDurationFilterEnabled,
                whitelistEnabled,
                blacklistEnabled
            ) { minDuration, whitelist, blacklist ->
                Triple(minDuration, whitelist, blacklist)
            }.collect { (minDuration, whitelist, blacklist) ->
                if (lastWhitelistEnabled == null) {
                    // First combined emission = baseline.
                    lastMinDurationFilterEnabled = minDuration
                    lastWhitelistEnabled = whitelist
                    lastBlacklistEnabled = blacklist
                    return@collect
                }
                // Check and trigger refresh for each setting that changed.
                // Routed through refresh() so settings changes take the same
                // event-bus path as every other trigger (merge window, version
                // short-circuit) instead of a parallel scan.
                if (lastMinDurationFilterEnabled != minDuration) {
                    lastMinDurationFilterEnabled = minDuration
                    Timber.d(TAG, "Min duration filter changed, triggering refresh")
                    refresh(RefreshStrategy.FORCE)
                }
                if (lastWhitelistEnabled != whitelist) {
                    lastWhitelistEnabled = whitelist
                    Timber.d(TAG, "Whitelist enabled changed, triggering refresh")
                    refresh(RefreshStrategy.FORCE)
                }
                if (lastBlacklistEnabled != blacklist) {
                    lastBlacklistEnabled = blacklist
                    Timber.d(TAG, "Blacklist enabled changed, triggering refresh")
                    refresh(RefreshStrategy.FORCE)
                }
            }
        }
    }
}
