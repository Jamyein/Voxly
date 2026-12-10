package com.voxly.presentation.viewmodel

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.voxly.core.util.PerfLog
import com.voxly.data.local.MusicLibraryCache
import com.voxly.data.local.SafTreeWatcher
import com.voxly.data.local.SettingsDataStore
import com.voxly.data.local.scanner.MediaStoreDataSource
import com.voxly.domain.repository.LibraryRepository
import com.voxly.domain.repository.RefreshStrategy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Process-lifetime watcher that requests a library refresh via
 * [LibraryRepository.refresh] when MediaStore audio content changes are
 * observed.
 *
 * Pattern follows the mainstream open-source music apps (Auxio, Phonograph,
 * NewPipe): a long-lived [ContentObserver] is registered on
 * [MediaStore.Audio.Media.EXTERNAL_CONTENT_URI] with `notifyForDescendants = true`,
 * each change event is pushed into a [MutableSharedFlow] with
 * [BufferOverflow.DROP_OLDEST] (so the binder-thread callback never blocks),
 * and a debounced collector routes the burst to the shared refresh entry point.
 *
 * The observer resolves each changed item URI to its row id, and the debounced
 * collector first tries a **single-file sync** for small bursts: an in-place
 * edit (one file rewritten by this app or another tag editor) is applied to
 * that one cache row instead of re-scanning the whole library. Missing rows
 * (deletions) and large bursts fall back to the incremental scan, which still
 * owns the purge path and the bulk diff.
 *
 * Threading: the ContentObserver is constructed with the main looper [Handler]
 * so `onChange` is cheap and `tryEmit` is lock-free. The downstream debounce +
 * collector runs on [appScope] (the application-scoped CoroutineScope) so
 * it survives individual ViewModel / Activity lifecycles.
 */
@OptIn(FlowPreview::class)
@Singleton
class MediaStoreChangeWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val mediaStoreDataSource: MediaStoreDataSource,
    private val musicLibraryCache: MusicLibraryCache,
    private val safTreeWatcher: SafTreeWatcher,
    private val settingsDataStore: SettingsDataStore,
    @Named("ApplicationScope") private val appScope: CoroutineScope
) {
    private val _changes = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val registered = AtomicBoolean(false)

    /** Item ids observed since the last debounced refresh (single-file fast path). */
    private val changedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /** Perf probe (M4): callbacks folded into the next debounced refresh. */
    private val changeCount = java.util.concurrent.atomic.AtomicInteger()

    /** Perf probe (M4): last changed item URI — tells us if single-file sync is possible. */
    @Volatile
    private var lastChangeUri: String? = null

    /** Last SAF tree walk; the walk is O(entries) and only needs a slow cadence. */
    private var lastSafWalkAt = 0L

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            // selfChange == true means OUR process wrote the change — ignore
            // to avoid echo loops. Voxly never writes to MediaStore today, so
            // this is a forward-compat guard for future write paths.
            if (selfChange) return
            changeCount.incrementAndGet()
            _changes.tryEmit(Unit)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            lastChangeUri = uri?.toString()
            if (selfChange) return
            uri?.lastPathSegment?.toLongOrNull()?.let(changedIds::add)
            changeCount.incrementAndGet()
            _changes.tryEmit(Unit)
        }
    }

    /**
     * Register the ContentObserver and start the debounced collector. Idempotent
     * — calling more than once is a no-op. Should be called once from
     * `MP3TagApplication.onCreate()`.
     */
    fun start() {
        if (!registered.compareAndSet(false, true)) return
        val resolver: ContentResolver = context.contentResolver
        resolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            /* notifyForDescendants = */ true,
            observer
        )
        appScope.launch {
            _changes
                .debounce(DEBOUNCE_MS)
                .collect {
                    val ids = changedIds.toList().also { changedIds.clear() }
                    PerfLog.at(
                        "M4/refresh.requested",
                        "changes=${changeCount.getAndSet(0)} ids=${ids.size} lastUri=${lastChangeUri?.take(90)}"
                    )

                    val refreshedSingleFiles = trySingleFileRefresh(ids)
                    if (!refreshedSingleFiles) {
                        Timber.tag(TAG).d("MediaStore change → incremental refresh")
                        libraryRepository.refresh(RefreshStrategy.INCREMENTAL)
                    }

                    // SAF dirs are not covered by the MediaStore observer. The walk
                    // is O(entries), so after a single-file refresh it runs at most
                    // once per SAF_WALK_INTERVAL_MS; a full refresh keeps the old
                    // "walk right after the scan" behaviour.
                    val now = System.currentTimeMillis()
                    if (!refreshedSingleFiles || now - lastSafWalkAt >= SAF_WALK_INTERVAL_MS) {
                        lastSafWalkAt = now
                        try {
                            val uris = settingsDataStore.selectedDirectoryUris.first()
                            safTreeWatcher.detectChanges(uris)
                        } catch (e: Exception) {
                            Timber.tag(TAG).w(e, "SAF walk failed")
                        }
                    }
                }
        }
        Timber.tag(TAG).i("MediaStore observer started")
    }

    /**
     * Sync only the rows named by [ids]. Returns true only when the burst is a
     * small set of in-place updates and every id still resolves to a path:
     * a missing row means a deletion (needs the incremental purge), and a
     * large burst (import, rescan) is cheaper as one diff scan.
     */
    private suspend fun trySingleFileRefresh(ids: List<Long>): Boolean {
        if (ids.isEmpty() || ids.size > MAX_SINGLE_FILE_REFRESH) return false
        val paths = mediaStoreDataSource.queryPathsForMediaIds(ids)
        if (paths.size != ids.size) return false

        // Only rows already in the cache are in-place updates. An unknown path
        // means an add or a rename: the old row must be purged and the new one
        // created, which only the incremental diff does correctly.
        if (paths.values.any { musicLibraryCache.getCachedFileEntity(it) == null }) return false

        var allSynced = true
        paths.values.forEach { path ->
            val result = libraryRepository.syncFile(path)
            if (result.isFailure) {
                allSynced = false
                Timber.tag(TAG).w("Single-file sync failed for $path: ${result.exceptionOrNull()?.message}")
            }
        }
        PerfLog.at("M4/singleFileSync", "files=${paths.size} allSynced=$allSynced")
        return allSynced
    }

    /**
     * Unregister and stop. Optional — process death cleans up automatically.
     * Provided for symmetry / future lifecycle-aware use.
     */
    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        context.contentResolver.unregisterContentObserver(observer)
        Timber.tag(TAG).i("MediaStore observer stopped")
    }

    companion object {
        private const val TAG = "MediaStoreWatcher"
        private const val DEBOUNCE_MS = 1_200L

        /** Bursts above this are imports/rescans — one incremental diff is cheaper. */
        private const val MAX_SINGLE_FILE_REFRESH = 20

        /** SAF tree walks cost one binder round-trip per entry. */
        private const val SAF_WALK_INTERVAL_MS = 60_000L
    }
}
