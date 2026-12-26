package com.voxly.domain.repository

import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.ArtistGroup
import com.voxly.domain.model.AudioFile
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Controls how aggressively a library refresh request is honoured.
 *
 * [LAZY] — skip the scan entirely if the MediaStore version hasn't changed
 *   since the last successful scan. For resume callbacks and periodic workers
 *   where a no-op is the common case.
 *
 * [INCREMENTAL] — always run the incremental scan (mtime-based diff), even
 *   when the version hasn't changed. For MediaStore observer fires where real
 *   filesystem changes are suspected.
 *
 * [FORCE] — full rescan, bypassing every cache/short-circuit. For user-initiated
 *   pull-to-refresh.
 */
enum class RefreshStrategy {
    LAZY,
    INCREMENTAL,
    FORCE
}

/**
 * Centralized library repository — the single entry point for all
 * library refresh / sync related operations.
 *
 * Designed after BoomingMusic's Repository pattern (see
 * docs/scan-三方对比报告.md — recommendation B1).
 * Encapsulates LibraryDataHolder (event bus + refresh counter) and
 * AudioFileScanner (scan implementation) behind a single interface
 * so that ViewModels depend on one abstraction instead of N.
 */
interface LibraryRepository {

    // ─── Data flows (consumed by multiple screens) ─────────

    val allAudios: StateFlow<List<AudioFile>>
    val albums: StateFlow<List<AlbumGroup>>
    val artists: StateFlow<List<ArtistGroup>>

    // ─── Reactive scan state ───────────────────────────────

    /** True while any scan is in flight. */
    val isRefreshing: StateFlow<Boolean>

    /** Emitted on scan errors — UI collects and shows Snackbar. */
    val scanError: SharedFlow<String>

    // ─── Progress-tracked scan ─────────────────────────────

    /**
     * Progress and result of the scan started by [refreshWithProgress].
     * [LibraryScanState.Idle] whenever no tracked scan is running or awaiting
     * acknowledgement. Tracked scans run on the application scope, so the state
     * survives the screen that started them.
     */
    val scanProgress: StateFlow<LibraryScanState>

    // ─── Scan trigger (fire-and-forget) ────────────────────

    /**
     * Request a library refresh. Deduplicated via conflated SharedFlow
     * + collectLatest so concurrent requests collapse into one scan.
     */
    fun refresh(strategy: RefreshStrategy = RefreshStrategy.LAZY)

    /**
     * Request an incremental refresh whose progress and result are published on
     * [scanProgress]. Used after the user adds a whitelist directory so the
     * settings screen can show a determinate scan progress card.
     *
     * Starting a tracked refresh supersedes any tracked refresh already running
     * or pending.
     */
    fun refreshWithProgress()

    /**
     * Cancels the in-flight (or pending) refresh started by [refreshWithProgress]
     * and returns [scanProgress] to [LibraryScanState.Idle]. No-op when no
     * tracked refresh is active.
     */
    fun cancelTrackedScan()

    /**
     * Consumes a terminal [scanProgress] state ([LibraryScanState.Completed] /
     * [LibraryScanState.Failed]) back to [LibraryScanState.Idle].
     */
    fun clearScanResult()

    // ─── Single-file sync (metadata edit) ──────────────────

    /**
     * Syncs a single file to cache after metadata edit
     *
     * @param filePath Path to the file to sync
     * @return Result containing the updated AudioFile
     */
    suspend fun syncFile(filePath: String): Result<AudioFile>

    // ─── Settings-driven auto-refresh ──────────────────────

    /**
     * Starts watching settings changes for auto-refresh.
     * Should be called once at app startup.
     */
    fun startWatchingSettings()

    // ─── Scan coordination (data-layer owner) ──────────────

    /** Directories currently being scanned (URI set) — drives per-dir loading UI. */
    val directoryLoadingState: StateFlow<Set<String>>

    /**
     * True until the library has settled once (first scan finished or data
     * rendered). UI must follow this, not the scan pipeline (lesson #28): it is
     * released on data readiness AND in scan finally blocks, so a cancelled /
     * failed scan can never leave a screen stuck on its skeleton.
     */
    val isInitialLoad: StateFlow<Boolean>

    /** Cold-start entry: request the initial snapshot-check scan. */
    fun initializeApp()

    /**
     * Incremental refresh on activity resume. Throttled; SAF whitelist dirs
     * have no change notification, so resume stays the guaranteed purge point
     * (lesson #14).
     */
    fun refreshOnResume()

    /** Incremental scan of a single whitelist directory (directory-content pull-to-refresh). */
    fun refreshDirectoryIncremental(directoryUri: String)
}
