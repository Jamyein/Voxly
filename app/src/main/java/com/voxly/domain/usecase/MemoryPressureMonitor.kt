package com.voxly.domain.usecase

/**
 * Monitors system memory pressure and provides concurrency recommendations.
 *
 * Pure-Kotlin interface so domain-layer consumers ([BatchEngine]) never depend
 * on Android framework types. The platform implementation lives in the data
 * layer (`com.voxly.data.local.AndroidMemoryPressureMonitor`) and is bound via
 * Hilt in [com.voxly.di.AppModule].
 */
interface MemoryPressureMonitor {

    /**
     * Gets recommended concurrency level based on available memory.
     *
     * @param maxConcurrency Maximum concurrency allowed (default 4)
     * @return Recommended concurrency level (1 to maxConcurrency)
     */
    fun getCurrentConcurrency(maxConcurrency: Int = 4): Int

    /**
     * Checks if batch operations should continue.
     * Returns false when system is in low memory state.
     *
     * @return true if operations can continue, false otherwise
     */
    fun canContinueBatch(): Boolean

    /**
     * Gets current memory status for logging/debugging.
     *
     * @return MemoryStatus with detailed information
     */
    fun getMemoryStatus(): MemoryStatus
}

/**
 * Data class for memory status reporting.
 */
data class MemoryStatus(
    val totalMem: Long,
    val availMem: Long,
    val availPercent: Float,
    val lowMemory: Boolean,
    val threshold: Long,
    val isLowRamDevice: Boolean
) {
    fun toLogString(): String {
        return "Memory: ${availMem / 1024 / 1024}MB/${totalMem / 1024 / 1024}MB (${"%.1f".format(availPercent * 100)}%), " +
                "lowMemory=$lowMemory, isLowRamDevice=$isLowRamDevice"
    }
}
