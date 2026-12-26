package com.voxly.data.repository

import com.voxly.data.local.scanner.ScanProgressSink
import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanState
import com.voxly.domain.repository.LibraryScanSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the UI-facing state of the single progress-tracked library scan.
 *
 * A scan is represented by a [TrackedScanSession]. Starting, cancelling or
 * finishing a session detaches the previous session, so callbacks arriving
 * late from a cancelled or superseded scan are ignored and can never overwrite
 * the current state.
 */
@Singleton
class LibraryScanProgressTracker @Inject constructor() {

    private val _state = MutableStateFlow<LibraryScanState>(LibraryScanState.Idle)
    val state: StateFlow<LibraryScanState> = _state.asStateFlow()

    private val lock = Any()
    private var nextSessionId = 0L
    private var activeSession: TrackedScanSession? = null

    /** Starts a fresh session in PREPARING, invalidating any previous one. */
    fun start(): TrackedScanSession = synchronized(lock) {
        val session = TrackedScanSession(++nextSessionId)
        activeSession = session
        _state.value = LibraryScanState.Running()
        session
    }

    /** The session currently allowed to publish state, if any. */
    fun activeSession(): TrackedScanSession? = synchronized(lock) { activeSession }

    /**
     * Cancels [session] when it is the active one: publishes Idle and detaches
     * it. Returns true when the session was active.
     */
    fun cancel(session: TrackedScanSession): Boolean = synchronized(lock) {
        if (activeSession !== session) return false
        activeSession = null
        _state.value = LibraryScanState.Idle
        true
    }

    /** Dismisses a terminal result (Completed / Failed) back to Idle. */
    fun clearResult() {
        synchronized(lock) {
            when (_state.value) {
                is LibraryScanState.Completed,
                is LibraryScanState.Failed -> _state.value = LibraryScanState.Idle
                else -> Unit
            }
        }
    }

    private fun isActiveLocked(session: TrackedScanSession): Boolean = activeSession === session

    /** One tracked scan attempt. All publication goes through the enclosing tracker. */
    inner class TrackedScanSession internal constructor(val id: Long) : ScanProgressSink {
        private val startedAtNanos = System.nanoTime()
        private val summary = AtomicReference(LibraryScanSummary())

        fun isActive(): Boolean = synchronized(lock) { isActiveLocked(this) }

        private fun publish(transform: (LibraryScanState.Running) -> LibraryScanState.Running) {
            synchronized(lock) {
                if (!isActiveLocked(this)) return
                val running = _state.value as? LibraryScanState.Running ?: return
                val next = transform(running)
                if (next != running) _state.value = next
            }
        }

        override fun onPhase(phase: LibraryScanPhase, totalFiles: Int?, totalDirectories: Int) {
            publish { running ->
                running.copy(
                    phase = phase,
                    processedFiles = if (phase == LibraryScanPhase.SAVING) totalFiles ?: 0 else 0,
                    totalFiles = totalFiles,
                    currentFile = null,
                    processedDirectories = if (phase == LibraryScanPhase.FINDING_FILES) {
                        0
                    } else {
                        running.processedDirectories
                    },
                    totalDirectories = if (totalDirectories > 0) totalDirectories else running.totalDirectories
                )
            }
        }

        override fun onDirectoryEnumerated(done: Int, total: Int) {
            publish { running ->
                running.copy(processedDirectories = done, totalDirectories = total)
            }
        }

        override fun onFileProcessed(processed: Int, total: Int?, filePath: String) {
            publish { running ->
                running.copy(
                    processedFiles = maxOf(running.processedFiles, processed),
                    totalFiles = total ?: running.totalFiles,
                    currentFile = filePath
                )
            }
        }

        override fun onSummary(summary: LibraryScanSummary) {
            this.summary.set(summary)
        }

        /** Publishes Completed when this session is still the active one. */
        fun complete() {
            synchronized(lock) {
                if (!isActiveLocked(this)) return
                activeSession = null
                _state.value = LibraryScanState.Completed(
                    summary = summary.get(),
                    durationMs = (System.nanoTime() - startedAtNanos) / 1_000_000L
                )
            }
        }

        /** Publishes Failed and detaches the session when it is still active. */
        fun fail(message: String) {
            synchronized(lock) {
                if (!isActiveLocked(this)) return
                activeSession = null
                _state.value = LibraryScanState.Failed(message)
            }
        }

        /**
         * Detaches the session without publishing a result. Used when an
         * untracked scan superseded this one, so the progress card just goes
         * away instead of showing a false completion.
         */
        fun abandonIfActive() {
            synchronized(lock) {
                if (!isActiveLocked(this)) return
                activeSession = null
                _state.value = LibraryScanState.Idle
            }
        }
    }
}
