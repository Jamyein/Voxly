package com.voxly.data.local

import android.app.ActivityManager
import android.content.Context
import com.voxly.domain.usecase.MemoryPressureMonitor
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [AndroidMemoryPressureMonitor]'s concurrency-recommendation logic.
 *
 * Previously this file was a placeholder marked @Ignore("Requires Android
 * runtime") — the concurrency thresholds were completely untested. The logic is
 * pure (given a mocked [ActivityManager.MemoryInfo]), so it belongs in the JVM
 * unit test suite, not on-device.
 */
class MemoryPressureMonitorTest {

    private fun monitorWith(
        availMem: Long,
        totalMem: Long,
        lowMemory: Boolean = false,
        isLowRamDevice: Boolean = false
    ): MemoryPressureMonitor {
        val activityManager = mockk<ActivityManager>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(Context.ACTIVITY_SERVICE) } returns activityManager
        every { activityManager.isLowRamDevice } returns isLowRamDevice

        // Capture the MemoryInfo instance written by getMemoryInfo and pre-fill it.
        val memoryInfo = ActivityManager.MemoryInfo().apply {
            this.availMem = availMem
            this.totalMem = totalMem
            this.lowMemory = lowMemory
        }
        every { activityManager.getMemoryInfo(any()) } answers {
            val target = firstArg<ActivityManager.MemoryInfo>()
            target.availMem = memoryInfo.availMem
            target.totalMem = memoryInfo.totalMem
            target.lowMemory = memoryInfo.lowMemory
            target.threshold = memoryInfo.threshold
        }
        return AndroidMemoryPressureMonitor(context)
    }

    @Test
    fun `getCurrentConcurrency returns max when memory above 50 percent`() {
        val monitor = monitorWith(availMem = 6_000, totalMem = 8_000) // 75%

        assertEquals(4, monitor.getCurrentConcurrency(4))
    }

    @Test
    fun `getCurrentConcurrency returns 2 when memory between 30 and 50 percent`() {
        val monitor = monitorWith(availMem = 3_200, totalMem = 8_000) // 40%

        assertEquals(2, monitor.getCurrentConcurrency(4))
    }

    @Test
    fun `getCurrentConcurrency returns 1 when memory below 15 percent`() {
        val monitor = monitorWith(availMem = 800, totalMem = 8_000) // 10%

        assertEquals(1, monitor.getCurrentConcurrency(4))
    }

    @Test
    fun `getCurrentConcurrency returns 1 when system in low memory state`() {
        val monitor = monitorWith(availMem = 6_000, totalMem = 8_000, lowMemory = true)

        assertEquals(1, monitor.getCurrentConcurrency(4))
    }

    @Test
    fun `getCurrentConcurrency caps at 2 on low RAM device`() {
        val monitor = monitorWith(
            availMem = 6_000,
            totalMem = 8_000,
            isLowRamDevice = true
        )

        assertEquals(2, monitor.getCurrentConcurrency(4))
    }

    @Test
    fun `canContinueBatch returns false when lowMemory`() {
        val monitor = monitorWith(availMem = 6_000, totalMem = 8_000, lowMemory = true)

        assertFalse(monitor.canContinueBatch())
    }

    @Test
    fun `canContinueBatch returns true when memory healthy`() {
        val monitor = monitorWith(availMem = 6_000, totalMem = 8_000)

        assertTrue(monitor.canContinueBatch())
    }

    @Test
    fun `getMemoryStatus exposes availPercent and lowMemory`() {
        val monitor = monitorWith(availMem = 4_000, totalMem = 8_000)

        val status = monitor.getMemoryStatus()

        assertEquals(8_000, status.totalMem)
        assertEquals(4_000, status.availMem)
        assertEquals(0.5f, status.availPercent, 0.001f)
        assertFalse(status.lowMemory)
    }
}
