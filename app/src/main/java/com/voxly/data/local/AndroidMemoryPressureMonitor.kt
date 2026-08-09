package com.voxly.data.local

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import com.voxly.domain.usecase.MemoryPressureMonitor
import com.voxly.domain.usecase.MemoryStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject

/**
 * Platform implementation of [MemoryPressureMonitor] backed by
 * [ActivityManager.getMemoryInfo].
 *
 * Optimized with memory info caching to reduce system call overhead.
 * Lives in the data layer so `domain/` stays free of Android framework types.
 */
class AndroidMemoryPressureMonitor @Inject constructor(
    @ApplicationContext context: Context
) : MemoryPressureMonitor {
    companion object {
        private const val TAG = "MemoryPressureMonitor"
    }

    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    // Low memory device flag from system
    private val isLowRamDevice = activityManager.isLowRamDevice

    // Cached memory info to reduce system call overhead
    @Volatile
    private var cachedMemoryInfo: ActivityManager.MemoryInfo? = null
    private var lastRefreshTime = 0L
    private val cacheValidityMs = 1000L // 1 second cache validity

    /**
     * Gets recommended concurrency level based on available memory.
     *
     * @param maxConcurrency Maximum concurrency allowed (default 4)
     * @return Recommended concurrency level (1 to maxConcurrency)
     */
    override fun getCurrentConcurrency(maxConcurrency: Int): Int {
        refreshMemoryInfoIfNeeded()
        val memoryInfo = cachedMemoryInfo ?: return 1

        val availablePercent = memoryInfo.availMem.toFloat() / memoryInfo.totalMem

        // Limit max concurrency for low RAM devices
        val effectiveMax = if (isLowRamDevice) {
            minOf(maxConcurrency, 2)
        } else {
            maxConcurrency
        }

        val concurrency = when {
            memoryInfo.lowMemory -> {
                Timber.w("$TAG: Low memory detected! Available: ${"%.1f".format(availablePercent * 100)}%")
                1 // System is in low memory state
            }
            availablePercent > 0.5f -> effectiveMax
            availablePercent > 0.3f -> 2
            availablePercent > 0.15f -> 1
            else -> 1
        }

        Timber.d("$TAG: getCurrentConcurrency=$concurrency (max=$effectiveMax, avail=${"%.1f".format(availablePercent * 100)}%)")
        return concurrency
    }

    /**
     * Checks if batch operations should continue.
     * Returns false when system is in low memory state.
     *
     * @return true if operations can continue, false otherwise
     */
    override fun canContinueBatch(): Boolean {
        refreshMemoryInfoIfNeeded()
        val canContinue = cachedMemoryInfo?.lowMemory != true
        if (!canContinue) {
            Timber.w("$TAG: canContinueBatch=false (low memory)")
        }
        return canContinue
    }

    /**
     * Gets current memory status for logging/debugging.
     *
     * @return MemoryStatus with detailed information
     */
    override fun getMemoryStatus(): MemoryStatus {
        refreshMemoryInfoIfNeeded()
        val info = cachedMemoryInfo ?: ActivityManager.MemoryInfo().also {
            activityManager.getMemoryInfo(it)
        }

        return MemoryStatus(
            totalMem = info.totalMem,
            availMem = info.availMem,
            availPercent = info.availMem.toFloat() / info.totalMem,
            lowMemory = info.lowMemory,
            threshold = info.threshold,
            isLowRamDevice = isLowRamDevice
        )
    }

    /**
     * Refreshes memory info if cache is expired or empty.
     * Uses double-checked locking for thread safety.
     */
    private fun refreshMemoryInfoIfNeeded() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRefreshTime > cacheValidityMs || cachedMemoryInfo == null) {
            synchronized(this) {
                // Inner check must ALSO handle the null case: when the cache is
                // empty the first caller must refresh even if uptime has not
                // advanced past cacheValidityMs (e.g. uptime < 1s). Without it,
                // the monitor silently returns concurrency=1 forever.
                if (now - lastRefreshTime > cacheValidityMs || cachedMemoryInfo == null) {
                    val info = ActivityManager.MemoryInfo()
                    activityManager.getMemoryInfo(info)
                    cachedMemoryInfo = info
                    lastRefreshTime = now
                }
            }
        }
    }
}
