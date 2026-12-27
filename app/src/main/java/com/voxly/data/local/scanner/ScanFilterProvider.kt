package com.voxly.data.local.scanner

import com.voxly.data.local.SettingsDataStore
import com.voxly.domain.repository.WhitelistRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single-shot reader for [FilterEngine.FilterSettings].
 *
 * Reads the whitelist/blacklist/min-duration settings ONCE per scan lifecycle
 * so the strategies stay pure. Every scan also carries the minimum-duration
 * condition into its pre-parsing filter; the read stage still applies the full
 * settings so cached rows react instantly to whitelist/blacklist toggles.
 */
@Singleton
class ScanFilterProvider @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val whitelistRepository: WhitelistRepository,
) {
    suspend fun current(): FilterEngine.FilterSettings {
        val whitelistEnabled = settingsDataStore.whitelistEnabled.first()
        val blacklistEnabled = settingsDataStore.blacklistEnabled.first()
        val minDurationEnabled = settingsDataStore.minDurationFilterEnabled.first()
        val minDurationMs = settingsDataStore.minDurationFilterThresholdMs.first().toLong()
        val whitelistPaths = if (whitelistEnabled) whitelistRepository.getValidWhitelistPathsOnce() else emptyList()
        val blacklistPaths = if (blacklistEnabled) whitelistRepository.getValidBlacklistPathsOnce() else emptyList()

        return FilterEngine.FilterSettings(
            whitelistEnabled = whitelistEnabled && whitelistPaths.isNotEmpty(),
            blacklistEnabled = blacklistEnabled && blacklistPaths.isNotEmpty(),
            minDurationEnabled = minDurationEnabled,
            whitelistPaths = whitelistPaths,
            blacklistPaths = blacklistPaths,
            minDurationMs = minDurationMs
        )
    }
}
