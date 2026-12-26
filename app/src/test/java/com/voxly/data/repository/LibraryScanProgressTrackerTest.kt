package com.voxly.data.repository

import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanState
import com.voxly.domain.repository.LibraryScanSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScanProgressTrackerTest {

    private val tracker = LibraryScanProgressTracker()

    @Test
    fun `start publishes preparing running state`() {
        val session = tracker.start()
        val state = tracker.state.value
        assertTrue(state is LibraryScanState.Running)
        state as LibraryScanState.Running
        assertEquals(LibraryScanPhase.PREPARING, state.phase)
        assertNull(state.fraction)
        assertTrue(session.isActive())
        assertEquals(session, tracker.activeSession())
    }

    @Test
    fun `phase directory and file updates are published`() {
        val session = tracker.start()

        session.onPhase(LibraryScanPhase.FINDING_FILES, totalFiles = null, totalDirectories = 3)
        session.onDirectoryEnumerated(1, 3)
        var running = tracker.state.value as LibraryScanState.Running
        assertEquals(LibraryScanPhase.FINDING_FILES, running.phase)
        assertEquals(1, running.processedDirectories)
        assertEquals(3, running.totalDirectories)
        assertNull(running.totalFiles)
        assertNull(running.fraction)

        session.onPhase(LibraryScanPhase.READING_METADATA, totalFiles = 4, totalDirectories = 3)
        session.onFileProcessed(2, 4, "/music/a.flac")
        running = tracker.state.value as LibraryScanState.Running
        assertEquals(LibraryScanPhase.READING_METADATA, running.phase)
        assertEquals(2, running.processedFiles)
        assertEquals(4, running.totalFiles)
        assertEquals("/music/a.flac", running.currentFile)
        assertEquals(0.5f, running.fraction!!, 0.0001f)
        // Directory counters survive the phase switch.
        assertEquals(1, running.processedDirectories)
        assertEquals(3, running.totalDirectories)

        session.onPhase(LibraryScanPhase.SAVING, totalFiles = 4)
        running = tracker.state.value as LibraryScanState.Running
        assertEquals(4, running.processedFiles)
        assertEquals(1f, running.fraction!!, 0.0001f)
    }

    @Test
    fun `processed count never goes backwards`() {
        val session = tracker.start()
        session.onPhase(LibraryScanPhase.READING_METADATA, totalFiles = 10)
        session.onFileProcessed(5, 10, "a.flac")
        session.onFileProcessed(4, 10, "b.flac")

        val running = tracker.state.value as LibraryScanState.Running
        assertEquals(5, running.processedFiles)
    }

    @Test
    fun `complete publishes completed with summary and duration`() {
        val session = tracker.start()
        val summary = LibraryScanSummary(addedFiles = 3, updatedFiles = 1, removedFiles = 2, failedFiles = 4)
        session.onSummary(summary)

        session.complete()

        val state = tracker.state.value
        assertTrue(state is LibraryScanState.Completed)
        state as LibraryScanState.Completed
        assertEquals(summary, state.summary)
        assertTrue(state.durationMs >= 0L)
        assertFalse(session.isActive())
        assertNull(tracker.activeSession())
    }

    @Test
    fun `fail publishes failed and ignores later completion`() {
        val session = tracker.start()
        session.fail("boom")

        assertEquals(LibraryScanState.Failed("boom"), tracker.state.value)
        assertFalse(session.isActive())

        session.onSummary(LibraryScanSummary(addedFiles = 9))
        session.complete()
        assertEquals(LibraryScanState.Failed("boom"), tracker.state.value)
    }

    @Test
    fun `starting a new session invalidates the previous one`() {
        val first = tracker.start()
        val second = tracker.start()
        assertFalse(first.isActive())

        first.onPhase(LibraryScanPhase.SAVING, totalFiles = 99)
        first.onDirectoryEnumerated(9, 9)
        first.onSummary(LibraryScanSummary(addedFiles = 10))
        first.complete()
        first.fail("late")
        first.abandonIfActive()

        assertTrue(tracker.state.value is LibraryScanState.Running)
        val running = tracker.state.value as LibraryScanState.Running
        assertEquals(LibraryScanPhase.PREPARING, running.phase)
        assertNull(running.totalFiles)
        assertEquals(0, running.processedDirectories)
        assertEquals(second, tracker.activeSession())

        second.onSummary(LibraryScanSummary(addedFiles = 1))
        second.complete()
        assertEquals(1, (tracker.state.value as LibraryScanState.Completed).summary.addedFiles)
    }

    @Test
    fun `cancel detaches active session and ignores late callbacks`() {
        val session = tracker.start()
        assertTrue(tracker.cancel(session))
        assertEquals(LibraryScanState.Idle, tracker.state.value)

        session.onPhase(LibraryScanPhase.READING_METADATA, totalFiles = 2)
        session.onSummary(LibraryScanSummary(addedFiles = 1))
        session.complete()
        session.fail("late")

        assertEquals(LibraryScanState.Idle, tracker.state.value)
        assertFalse(session.isActive())
        assertFalse(tracker.cancel(session))
    }

    @Test
    fun `clearResult only dismisses terminal states`() {
        val session = tracker.start()
        session.onPhase(LibraryScanPhase.READING_METADATA, totalFiles = 2)
        tracker.clearResult()
        assertTrue(tracker.state.value is LibraryScanState.Running)

        session.onSummary(LibraryScanSummary(addedFiles = 2))
        session.complete()
        assertTrue(tracker.state.value is LibraryScanState.Completed)
        tracker.clearResult()
        assertEquals(LibraryScanState.Idle, tracker.state.value)

        val second = tracker.start()
        second.fail("boom")
        assertEquals(LibraryScanState.Failed("boom"), tracker.state.value)
        tracker.clearResult()
        assertEquals(LibraryScanState.Idle, tracker.state.value)
    }

    @Test
    fun `abandonIfActive returns state to idle without a result`() {
        val session = tracker.start()
        session.abandonIfActive()

        assertEquals(LibraryScanState.Idle, tracker.state.value)
        assertFalse(session.isActive())

        session.onPhase(LibraryScanPhase.SAVING, totalFiles = 1)
        session.complete()
        assertEquals(LibraryScanState.Idle, tracker.state.value)
    }

    @Test
    fun `fraction handles unknown zero and overflowing totals`() {
        val running = LibraryScanState.Running(
            phase = LibraryScanPhase.READING_METADATA,
            processedFiles = 7,
            totalFiles = 0
        )
        assertEquals(1f, running.fraction!!, 0f)
        assertEquals(1f, running.copy(processedFiles = 20, totalFiles = 10).fraction!!, 0f)
        assertEquals(0f, running.copy(processedFiles = 0, totalFiles = 10).fraction!!, 0f)
        assertNull(running.copy(totalFiles = null).fraction)
    }
}
