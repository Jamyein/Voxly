@file:Suppress("DEPRECATION")

package com.voxly.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.voxly.core.util.Constants
import com.voxly.domain.model.CoverShapeSettings
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.domain.model.CoverStyle
import com.voxly.domain.model.CoverStylePage
import com.voxly.domain.model.CoverStyleSettings
import com.voxly.domain.model.DEFAULT_COVER_SHAPE_ID
import com.voxly.domain.model.DataSourceConfig
import com.voxly.domain.model.DataSourceType
import com.voxly.domain.model.RootTabPreference
import com.voxly.domain.model.SourceConfigurations
import com.voxly.domain.model.SourceTypeConfig
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * DataStore manager for application settings.
 * Provides persistent storage for user preferences.
 */
@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "SettingsDataStore"

        object Theme {
            val DARK = booleanPreferencesKey("dark_theme")
            val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
            val METADATA_EDITOR_DYNAMIC_ALBUM_COLOR = booleanPreferencesKey("metadata_editor_dynamic_album_color")
            val MODE = stringPreferencesKey("theme_mode")
            val LANGUAGE_TAG = stringPreferencesKey("language_tag")
            val SELECTED_DIRECTORY_URIS = stringPreferencesKey("selected_directory_uris")
            val APPLE_COUNTRY_CODE = stringPreferencesKey("apple_country_code")
            val FILE_BROWSER_ROOT_TAB = stringPreferencesKey("file_browser_root_tab")
        }

        /**
         * 六页封面形状（MaterialShapes 的 id 字符串）。未设置的键读作默认 Square。
         */
        object CoverShape {
            val SONG_LIST = stringPreferencesKey("cover_shape_song_list")
            val METADATA_EDITOR = stringPreferencesKey("cover_shape_metadata_editor")
            val ALBUM_LIST = stringPreferencesKey("cover_shape_album_list")
            val ALBUM_DETAIL = stringPreferencesKey("cover_shape_album_detail")
            val ARTIST_LIST = stringPreferencesKey("cover_shape_artist_list")
            val ARTIST_DETAIL = stringPreferencesKey("cover_shape_artist_detail")
        }

        /** 两个页面的封面呈现风格（SHAPED_CARD / IMMERSIVE_COVER）。 */
        object CoverStyleKeys {
            val METADATA_EDITOR = stringPreferencesKey("cover_style_metadata_editor")
            val ALBUM_DETAIL = stringPreferencesKey("cover_style_album_detail")
        }

        object OnlineSearch {
            val LIMIT = intPreferencesKey("online_search_limit")
            val LIMIT_MUSICBRAINZ = intPreferencesKey("online_search_limit_musicbrainz")
            val LIMIT_ITUNES = intPreferencesKey("online_search_limit_itunes")
            val LIMIT_NETEASE = intPreferencesKey("online_search_limit_netease")
            val LIMIT_QQ_MUSIC = intPreferencesKey("online_search_limit_qq_music")
        }

        object Source {
            val ENABLED_MUSICBRAINZ = booleanPreferencesKey("source_enabled_musicbrainz")
            val ENABLED_ITUNES = booleanPreferencesKey("source_enabled_itunes")
            val ENABLED_NETEASE = booleanPreferencesKey("source_enabled_netease")
            val ENABLED_QQ_MUSIC = booleanPreferencesKey("source_enabled_qq_music")
        }

        object MetadataSource {
            val ENABLED_MUSICBRAINZ = booleanPreferencesKey("metadata_source_enabled_musicbrainz")
            val ENABLED_ITUNES = booleanPreferencesKey("metadata_source_enabled_itunes")
            val ENABLED_NETEASE = booleanPreferencesKey("metadata_source_enabled_netease")
            val ENABLED_QQ_MUSIC = booleanPreferencesKey("metadata_source_enabled_qq_music")
        }

        object LyricsSource {
            val ENABLED_MUSICBRAINZ = booleanPreferencesKey("lyrics_source_enabled_musicbrainz")
            val ENABLED_ITUNES = booleanPreferencesKey("lyrics_source_enabled_itunes")
            val ENABLED_NETEASE = booleanPreferencesKey("lyrics_source_enabled_netease")
            val ENABLED_QQ_MUSIC = booleanPreferencesKey("lyrics_source_enabled_qq_music")
        }

        object CoverSource {
            val ENABLED_MUSICBRAINZ = booleanPreferencesKey("cover_source_enabled_musicbrainz")
            val ENABLED_ITUNES = booleanPreferencesKey("cover_source_enabled_itunes")
            val ENABLED_NETEASE = booleanPreferencesKey("cover_source_enabled_netease")
            val ENABLED_QQ_MUSIC = booleanPreferencesKey("cover_source_enabled_qq_music")
        }

        object SourcePriority {
            val METADATA = stringPreferencesKey("priority_metadata_sources")
            val LYRICS = stringPreferencesKey("priority_lyrics_sources")
            val COVER = stringPreferencesKey("priority_cover_sources")
        }

        object Logging {
            val ENABLED = booleanPreferencesKey("logging_enabled")
        }

        object ReplayGain {
            val TARGET_LOUDNESS = floatPreferencesKey("replay_gain_target_loudness")
            val SCAN_MODE = stringPreferencesKey("scan_mode")
            val CLIP_MODE = stringPreferencesKey("replay_gain_clip_mode")
        }

        object Filter {
            val MIN_DURATION_ENABLED = booleanPreferencesKey("min_duration_filter_enabled")
            val MIN_DURATION_THRESHOLD_MS = intPreferencesKey("min_duration_filter_threshold_ms")
        }

        object SourceConfig {
            val CONFIGURATIONS = stringPreferencesKey("source_configurations")
            val MIGRATED = booleanPreferencesKey("source_configurations_migrated")
        }

        object Whitelist {
            val ENABLED = booleanPreferencesKey("whitelist_enabled")
            val DIRECTORY_URIS = stringPreferencesKey("blacklist_directory_uris")
        }

        object Blacklist {
            val ENABLED = booleanPreferencesKey("blacklist_enabled")
        }

        object Proxy {
            val ENABLED = booleanPreferencesKey("proxy_enabled")
            val TYPE = stringPreferencesKey("proxy_type")
            // NOTE: PROXY_HOST and PROXY_PORT are stored in EncryptedSharedPreferences, not DataStore
        }

        object Artist {
            val SEPARATOR_ENABLED = booleanPreferencesKey("artist_separator_enabled")
            val SEPARATORS = stringPreferencesKey("artist_separators")
        }

        object Lyrics {
            val TIMESTAMP_FORMAT_ENABLED = booleanPreferencesKey("lyrics_timestamp_format_enabled")
        }

        object Library {
            /**
             * Last-seen [android.provider.MediaStore.getVersion] for the audio
             * collection. Used by [MediaStoreVersionCache] + incremental scan
             * to short-circuit when the collection is unchanged.
             */
            val LAST_KNOWN_MEDIASTORE_VERSION = stringPreferencesKey("last_known_mediastore_version")
            val FILE_COUNT = intPreferencesKey("last_known_file_count")

            /**
             * Wall-clock time (epoch millis) of the last COMPLETED global
             * incremental scan. The incremental strategy compares MediaStore
             * `DATE_MODIFIED` against this (NOT against the per-row
             * `lastScannedAt` cache-write timestamp, which single-file edits
             * can push forward and hide real external changes).
             */
            val LAST_SCAN_COMPLETED_AT = longPreferencesKey("last_scan_completed_at")
        }
    }

    /**
     * Dark theme preference flow
     */
    val darkTheme: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.DARK] ?: false
        }

    /**
     * Dynamic colors preference flow
     */
    val dynamicColors: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.DYNAMIC_COLORS] ?: true
        }

    /**
     * Metadata editor dynamic album color preference flow
     */
    val metadataEditorDynamicAlbumColor: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.METADATA_EDITOR_DYNAMIC_ALBUM_COLOR] ?: true
        }

    /**
     * Theme mode preference flow (system | light | dark)
     */
    val themeMode: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.MODE] ?: "system"
        }

    /**
     * Language tag preference flow (null means system default)
     */
    val languageTag: Flow<String?> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.LANGUAGE_TAG]
        }

    /**
     * Selected directory URI list for file browser multi-folder mode.
     */
    val selectedDirectoryUris: Flow<List<String>> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.SELECTED_DIRECTORY_URIS]
                ?.split('\n')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
        }

    /**
     * Apple Music country code preference flow (ISO 2 code).
     */
    val appleCountryCode: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            normalizeAppleCountry(preferences[Theme.APPLE_COUNTRY_CODE])
        }

    /**
     * Online search result limit preference flow.
     */
    val onlineSearchLimit: Flow<Int> = context.settingsDataStore.data
        .map { preferences ->
            normalizeOnlineSearchLimit(preferences[OnlineSearch.LIMIT] ?: 25)
        }

    val loggingEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Logging.ENABLED] ?: true
        }

    /**
     * ReplayGain target loudness preference flow (in LUFS, default -18.0)
     * foobar2000 modern default is -18 LUFS
     */
    val replayGainTargetLoudness: Flow<Float> = context.settingsDataStore.data
        .map { preferences ->
            preferences[ReplayGain.TARGET_LOUDNESS] ?: -18f
        }

    /**
     * ReplayGain scan mode preference flow (Track Only, Album Only, Track & Album)
     */
    val scanMode: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[ReplayGain.SCAN_MODE] ?: "TRACK_ONLY"
        }

    /**
     * ReplayGain clip mode preference flow (n=none, p=positive, a=always)
     */
    val replayGainClipMode: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[ReplayGain.CLIP_MODE] ?: "p"
        }

    /**
     * Minimum duration filter enabled preference flow
     */
    val minDurationFilterEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Filter.MIN_DURATION_ENABLED] ?: true
        }

    /**
     * Minimum duration filter threshold (in milliseconds) preference flow
     */
    val minDurationFilterThresholdMs: Flow<Int> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Filter.MIN_DURATION_THRESHOLD_MS] ?: Constants.MIN_DURATION_FILTER_THRESHOLD_MS.toInt()
        }

    /**
     * Whitelist mode enabled preference flow
     */
    val whitelistEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Whitelist.ENABLED] ?: false
        }

    /**
     * Blacklist mode enabled preference flow
     */
    val blacklistEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Blacklist.ENABLED] ?: false
        }

    /**
     * Blacklist directory URI list flow
     */
    val blacklistDirectoryUris: Flow<List<String>> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Whitelist.DIRECTORY_URIS]
                ?.split('\n')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
        }

    // Json instance for serialization (Kotlinx Serialization)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Cache for migrated source configurations to avoid repeated migration work
    @Volatile
    private var cachedSourceConfigurations: SourceConfigurations? = null

    /**
     * Unified source configurations flow (new approach - stores enabled, priority, and extra options together)
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val sourceConfigurations: Flow<SourceConfigurations> = context.settingsDataStore.data
        .map { preferences ->
            val jsonString = preferences[SourceConfig.CONFIGURATIONS]
            if (!jsonString.isNullOrBlank()) {
                try {
                    return@map json.decodeFromString<SourceConfigurations>(jsonString)
                } catch (e: Exception) {
                    // Fall through to migration
                }
            }
            // Use cached migration result if available to avoid repeated work
            cachedSourceConfigurations?.let { return@map it }
            // Run migration and cache the result
            migrateToNewFormat(preferences).also { cachedSourceConfigurations = it }
        }
        .distinctUntilChanged()

    /**
     * Migrate from old format to new unified format
     */
    private fun migrateToNewFormat(preferences: Preferences): SourceConfigurations {
        val metadataPriority = parsePriority(preferences[SourcePriority.METADATA], defaultSourcePriority())
        val lyricsPriority = parsePriority(preferences[SourcePriority.LYRICS], lyricsDefaultSourcePriority())
        val coverPriority = parsePriority(preferences[SourcePriority.COVER], defaultSourcePriority())

        val appleCountryCode = normalizeAppleCountry(preferences[Theme.APPLE_COUNTRY_CODE])

        // Build metadata sources
        val metadataSources = metadataPriority.mapIndexed { index, sourceId ->
            val enabled = when (sourceId) {
                "musicbrainz" -> preferences[MetadataSource.ENABLED_MUSICBRAINZ] ?: true
                "itunes" -> preferences[MetadataSource.ENABLED_ITUNES] ?: true
                "netease" -> preferences[MetadataSource.ENABLED_NETEASE] ?: true
                "qq_music" -> preferences[MetadataSource.ENABLED_QQ_MUSIC] ?: true
                else -> true
            }
            val extraOptions = if (sourceId == "itunes") {
                mapOf("countryCode" to appleCountryCode)
            } else {
                emptyMap()
            }
            DataSourceConfig(
                sourceId = sourceId,
                enabled = enabled,
                order = index,
                searchLimit = preferences.searchLimitFor(sourceId),
                extraOptions = extraOptions
            )
        }

        // Build lyrics sources
        val lyricsSources = lyricsPriority.mapIndexed { index, sourceId ->
            val enabled = when (sourceId) {
                "musicbrainz" -> preferences[LyricsSource.ENABLED_MUSICBRAINZ] ?: true
                "itunes" -> preferences[LyricsSource.ENABLED_ITUNES] ?: true
                "netease" -> preferences[LyricsSource.ENABLED_NETEASE] ?: true
                "qq_music" -> preferences[LyricsSource.ENABLED_QQ_MUSIC] ?: true
                else -> true
            }
            DataSourceConfig(
                sourceId = sourceId,
                enabled = enabled,
                order = index,
                searchLimit = preferences.searchLimitFor(sourceId)
            )
        }

        // Build cover sources
        val coverSources = coverPriority.mapIndexed { index, sourceId ->
            val enabled = when (sourceId) {
                "musicbrainz" -> preferences[CoverSource.ENABLED_MUSICBRAINZ] ?: true
                "itunes" -> preferences[CoverSource.ENABLED_ITUNES] ?: true
                "netease" -> preferences[CoverSource.ENABLED_NETEASE] ?: true
                "qq_music" -> preferences[CoverSource.ENABLED_QQ_MUSIC] ?: true
                else -> true
            }
            val extraOptions = if (sourceId == "itunes") {
                mapOf("countryCode" to appleCountryCode)
            } else {
                emptyMap()
            }
            DataSourceConfig(
                sourceId = sourceId,
                enabled = enabled,
                order = index,
                searchLimit = preferences.searchLimitFor(sourceId),
                extraOptions = extraOptions
            )
        }

        return SourceConfigurations(
            metadata = SourceTypeConfig(DataSourceType.METADATA, metadataSources),
            lyrics = SourceTypeConfig(DataSourceType.LYRICS, lyricsSources),
            cover = SourceTypeConfig(DataSourceType.COVER, coverSources)
        )
    }

    /**
     * Update a single source within a source type configuration
     * Also updates legacy preference keys for backward compatibility
     */
    suspend fun updateSourceConfig(type: DataSourceType, source: DataSourceConfig) {
        context.settingsDataStore.edit { preferences ->
            // First try to read from existing JSON, only migrate if no JSON exists
            val current = try {
                val jsonString = preferences[SourceConfig.CONFIGURATIONS]
                if (!jsonString.isNullOrBlank()) {
                    json.decodeFromString<SourceConfigurations>(jsonString)
                } else {
                    migrateToNewFormat(preferences)
                }
            } catch (e: Exception) {
                migrateToNewFormat(preferences)
            }
            val typeConfig = current.getConfig(type)
            val updated = typeConfig.updateSource(source)
            val newConfig = current.updateConfig(updated)
            preferences[SourceConfig.CONFIGURATIONS] = json.encodeToString(newConfig)

            // Sync per-source search limit to its legacy key (limit is type-agnostic).
            // Callers always pass the current config via copy(), so this never clobbers
            // an unrelated value; searchLimit == 0 keeps the legacy key untouched.
            if (source.searchLimit > 0) {
                sourceSearchLimitKey(source.sourceId)?.let { key ->
                    preferences[key] = normalizeOnlineSearchLimit(source.searchLimit)
                }
            }
        }
    }

    /**
     * Reorder sources within a source type
     * Also updates legacy priority strings for backward compatibility
     */
    suspend fun reorderSources(type: DataSourceType, orderedSourceIds: List<String>) {
        context.settingsDataStore.edit { preferences ->
            // First try to read from existing JSON, only migrate if no JSON exists
            val current = try {
                val jsonString = preferences[SourceConfig.CONFIGURATIONS]
                if (!jsonString.isNullOrBlank()) {
                    json.decodeFromString<SourceConfigurations>(jsonString)
                } else {
                    migrateToNewFormat(preferences)
                }
            } catch (e: Exception) {
                migrateToNewFormat(preferences)
            }
            val typeConfig = current.getConfig(type)
            val reordered = typeConfig.reorderSources(orderedSourceIds)
            val newConfig = current.updateConfig(reordered)
            preferences[SourceConfig.CONFIGURATIONS] = json.encodeToString(newConfig)
        }
    }

    /**
     * Save dark theme preference
     */
    suspend fun setDarkTheme(enabled: Boolean) {
        Timber.d("$TAG: setDarkTheme: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Theme.DARK] = enabled
        }
    }

    /**
     * Save dynamic colors preference
     */
    suspend fun setDynamicColors(enabled: Boolean) {
        Timber.d("$TAG: setDynamicColors: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Theme.DYNAMIC_COLORS] = enabled
        }
    }

    /**
     * Save metadata editor dynamic album color preference
     */
    suspend fun setMetadataEditorDynamicAlbumColor(enabled: Boolean) {
        Timber.d("$TAG: setMetadataEditorDynamicAlbumColor: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Theme.METADATA_EDITOR_DYNAMIC_ALBUM_COLOR] = enabled
        }
    }

    /**
     * Save theme mode preference
     */
    suspend fun setThemeMode(mode: String) {
        Timber.d("$TAG: setThemeMode: $mode")
        context.settingsDataStore.edit { preferences ->
            preferences[Theme.MODE] = mode
        }
    }

    /**
     * Save language tag preference (null for system default)
     */
    suspend fun setLanguageTag(tag: String?) {
        context.settingsDataStore.edit { preferences ->
            if (tag == null) {
                preferences.remove(Theme.LANGUAGE_TAG)
            } else {
                preferences[Theme.LANGUAGE_TAG] = tag
            }
        }
    }

    /**
     * Save selected directory URI list. Empty list clears the key.
     */
    suspend fun setSelectedDirectoryUris(uris: List<String>) {
        context.settingsDataStore.edit { preferences ->
            if (uris.isEmpty()) {
                preferences.remove(Theme.SELECTED_DIRECTORY_URIS)
            } else {
                preferences[Theme.SELECTED_DIRECTORY_URIS] = uris.joinToString("\n")
            }
        }
    }

    suspend fun setAppleCountryCode(code: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[Theme.APPLE_COUNTRY_CODE] = normalizeAppleCountry(code)
        }
    }

    suspend fun setOnlineSearchLimit(limit: Int) {
        context.settingsDataStore.edit { preferences ->
            preferences[OnlineSearch.LIMIT] = normalizeOnlineSearchLimit(limit)
        }
    }





    private fun normalizeOnlineSearchLimit(limit: Int): Int {
        return if (limit <= 0) 0 else limit.coerceIn(5, 200)
    }

    /**
     * Apple Search API storefront (lowercase ISO country code).
     *
     * `cn` was removed from the picker: from this network the CN storefront returns
     * zero results for every query (even international catalogues), so a persisted
     * legacy value is normalized to `hk`. Blank falls back to `us`.
     */
    private fun normalizeAppleCountry(code: String?): String {
        val normalized = code?.trim()?.lowercase().orEmpty()
        return when {
            normalized.isEmpty() -> "us"
            normalized == "cn" -> "hk"
            else -> normalized
        }
    }

    /** Per-source search-limit legacy key, or null for unknown source ids. */
    private fun sourceSearchLimitKey(sourceId: String): Preferences.Key<Int>? = when (sourceId) {
        "musicbrainz" -> OnlineSearch.LIMIT_MUSICBRAINZ
        "itunes" -> OnlineSearch.LIMIT_ITUNES
        "netease" -> OnlineSearch.LIMIT_NETEASE
        "qq_music" -> OnlineSearch.LIMIT_QQ_MUSIC
        else -> null
    }

    /** Reads the per-source search limit from the legacy keys (0 = unset). */
    private fun Preferences.searchLimitFor(sourceId: String): Int =
        sourceSearchLimitKey(sourceId)?.let { this[it] } ?: 0

    suspend fun setLoggingEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[Logging.ENABLED] = enabled
        }
    }

    /**
     * Save ReplayGain target loudness preference
     */
    suspend fun setReplayGainTargetLoudness(loudness: Float) {
        Timber.d("$TAG: setReplayGainTargetLoudness: $loudness LUFS")
        context.settingsDataStore.edit { preferences ->
            preferences[ReplayGain.TARGET_LOUDNESS] = loudness.coerceIn(-24f, -14f)
        }
    }

    /**
     * Save scan mode preference
     */
    suspend fun setScanMode(mode: String) {
        Timber.d("$TAG: setScanMode: $mode")
        context.settingsDataStore.edit { preferences ->
            preferences[ReplayGain.SCAN_MODE] = mode
        }
    }

    /**
     * Save ReplayGain clip mode preference
     */
    suspend fun setReplayGainClipMode(mode: String) {
        Timber.d("$TAG: setReplayGainClipMode: $mode")
        context.settingsDataStore.edit { preferences ->
            preferences[ReplayGain.CLIP_MODE] = mode
        }
    }


    /**
     * Save minimum duration filter enabled preference
     */
    suspend fun setMinDurationFilterEnabled(enabled: Boolean) {
        Timber.d("$TAG: setMinDurationFilterEnabled: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Filter.MIN_DURATION_ENABLED] = enabled
        }
    }

    /**
     * Save minimum duration filter threshold preference (in milliseconds)
     */
    suspend fun setMinDurationFilterThresholdMs(thresholdMs: Int) {
        Timber.d("$TAG: setMinDurationFilterThresholdMs: $thresholdMs")
        context.settingsDataStore.edit { preferences ->
            preferences[Filter.MIN_DURATION_THRESHOLD_MS] = thresholdMs.coerceAtLeast(0)
        }
    }


    /**
     * Save whitelist enabled preference
     */
    suspend fun setWhitelistEnabled(enabled: Boolean) {
        Timber.d("$TAG: setWhitelistEnabled: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Whitelist.ENABLED] = enabled
        }
    }

    /**
     * Save blacklist enabled preference
     */
    suspend fun setBlacklistEnabled(enabled: Boolean) {
        Timber.d("$TAG: setBlacklistEnabled: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Blacklist.ENABLED] = enabled
        }
    }

    /**
     * Save blacklist directory URI list. Empty list clears the key.
     */
    suspend fun setBlacklistDirectoryUris(uris: List<String>) {
        context.settingsDataStore.edit { preferences ->
            if (uris.isEmpty()) {
                preferences.remove(Whitelist.DIRECTORY_URIS)
            } else {
                preferences[Whitelist.DIRECTORY_URIS] = uris.joinToString("\n")
            }
        }
    }

    private fun parsePriority(raw: String?, fallback: List<String>): List<String> {
        if (raw.isNullOrBlank()) return fallback
        return normalizePriority(
            raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        )
    }

    private fun normalizePriority(priority: List<String>): List<String> {
        val allowed = defaultSourcePriority()
        val normalized = priority.map { it.lowercase() }.filter { it in allowed }
        return (normalized + allowed).distinct()
    }

    private fun defaultSourcePriority(): List<String> {
        return listOf("itunes", "musicbrainz", "netease", "qq_music")
    }

    private fun lyricsDefaultSourcePriority(): List<String> {
        return listOf("netease", "qq_music")
    }

    // ==================== Proxy Settings (Encrypted) ====================

    /**
     * Encrypted SharedPreferences for sensitive proxy settings.
     * Uses Android Keystore for encryption to protect proxy credentials at rest.
     * 
     * Note: This encrypts proxy host and port. If proxy authentication (username/password)
     * is added in the future, those should also be stored here.
     */
    @Suppress("DEPRECATION")
    private val encryptedProxyPrefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "proxy_settings_encrypted",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /**
     * Proxy enabled state (stored in regular DataStore - not sensitive)
     */
    val proxyEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Proxy.ENABLED] ?: false
        }

    /**
     * Proxy type state (stored in regular DataStore - not sensitive)
     */
    val proxyType: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Proxy.TYPE] ?: "HTTP"
        }

    /**
     * Proxy host state (ENCRYPTED at rest)
     * Reads from EncryptedSharedPreferences for security.
     */
    val proxyHost: Flow<String> = context.settingsDataStore.data
        .map {
            // Read from encrypted storage
            encryptedProxyPrefs.getString(ProxyKeys.KEY_PROXY_HOST, "") ?: ""
        }

    /**
     * Proxy port state (ENCRYPTED at rest)
     * Reads from EncryptedSharedPreferences for security.
     */
    val proxyPort: Flow<Int> = context.settingsDataStore.data
        .map {
            // Read from encrypted storage
            encryptedProxyPrefs.getInt(ProxyKeys.KEY_PROXY_PORT, 0)
        }

    private object ProxyKeys {
        const val KEY_PROXY_HOST = "proxy_host"
        const val KEY_PROXY_PORT = "proxy_port"
    }

    /**
     * Lyrics timestamp format enabled preference flow (3-digit to 2-digit)
     */
    val lyricsTimestampFormatEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Lyrics.TIMESTAMP_FORMAT_ENABLED] ?: true
        }

    /**
     * Artist separator enabled preference flow
     */
    val artistSeparatorEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Artist.SEPARATOR_ENABLED] ?: true
        }

    /**
     * Artist custom separators preference flow
     */
    val artistSeparators: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Artist.SEPARATORS] ?: """["&","/","\\"]"""
        }

    /**
     * Artist separators as Set<String> — exposed for ViewModel use
     * Handles migration from old format automatically
     */
    val artistSeparatorsSet: Flow<Set<String>> = context.settingsDataStore.data
        .map { preferences ->
            val raw = preferences[Artist.SEPARATORS] ?: """["&","/","\\"]"""
            migrateArtistSeparators(raw)
        }

    // ==================== Input Validation ====================

    /**
     * Validates a proxy host string.
     * Proxy host should be a valid hostname or IP address.
     *
     * @param host The proxy host to validate
     * @return true if the host is valid, false otherwise
     */
    fun isValidProxyHost(host: String): Boolean {
        if (host.isBlank()) return false
        // Basic hostname pattern: starts and ends with alphanumeric, allows hyphens and dots in middle
        val hostPattern = Regex("^[a-zA-Z0-9][a-zA-Z0-9.-]{0,253}[a-zA-Z0-9]$")
        return hostPattern.matches(host)
    }

    /**
     * Validates a proxy port number.
     * Valid ports are in the range 1-65535.
     *
     * @param port The port number to validate
     * @return true if the port is valid, false otherwise
     */
    fun isValidProxyPort(port: Int): Boolean = port in 1..65535

    /**
     * Save proxy enabled preference
     */
    suspend fun setProxyEnabled(enabled: Boolean) {
        Timber.d("$TAG: setProxyEnabled: $enabled")
        context.settingsDataStore.edit { preferences ->
            preferences[Proxy.ENABLED] = enabled
        }
    }

    /**
     * Save proxy type preference
     */
    suspend fun setProxyType(type: String) {
        Timber.d("$TAG: setProxyType: $type")
        context.settingsDataStore.edit { preferences ->
            preferences[Proxy.TYPE] = type
        }
    }

    /**
     * Save proxy host preference (ENCRYPTED at rest)
     * @param host The proxy host to save (will be trimmed and validated)
     */
    suspend fun setProxyHost(host: String) {
        // Write to encrypted storage (synchronous, call from suspend context)
        encryptedProxyPrefs.edit()
            .putString(ProxyKeys.KEY_PROXY_HOST, host.trim())
            .apply()
    }

    /**
     * Save proxy port preference (ENCRYPTED at rest)
     * @param port The port to save (will be validated, must be in 1-65535)
     */
    suspend fun setProxyPort(port: Int) {
        // Write to encrypted storage (synchronous, call from suspend context)
        // Validate port range - only allow valid ports when enabling proxy
        val validPort = if (isValidProxyPort(port)) port else 0
        encryptedProxyPrefs.edit()
            .putInt(ProxyKeys.KEY_PROXY_PORT, validPort)
            .apply()
    }

    /**
     * Save artist separator enabled preference
     */
    suspend fun setArtistSeparatorEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[Artist.SEPARATOR_ENABLED] = enabled
        }
    }

    /**
     * Save lyrics timestamp format enabled preference
     */
    suspend fun setLyricsTimestampFormatEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[Lyrics.TIMESTAMP_FORMAT_ENABLED] = enabled
        }
    }

    /**
     * Save artist separators preference (legacy String version for backward compat)
     */
    suspend fun setArtistSeparators(separators: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[Artist.SEPARATORS] = separators.ifBlank { """["&","/","\\"]""" }
        }
    }

    /**
     * Save artist separators preference (Set version — JSON serialization)
     */
    suspend fun setArtistSeparators(separators: Set<String>) {
        context.settingsDataStore.edit { preferences ->
            preferences[Artist.SEPARATORS] = json.encodeToString(separators)
        }
    }

    /**
     * Migrate artist separators from old string format to new Set<String> format.
     * Old format: "&\\" (concatenated chars)
     * New format: ["&","/","\\"] (JSON array)
     */
    private fun migrateArtistSeparators(raw: String): Set<String> {
        return if (raw.startsWith("[")) {
            // New JSON format — parse directly
            try {
                json.decodeFromString<Set<String>>(raw)
            } catch (e: Exception) {
                // Parse failed, return default
                setOf("&", "/", "\\")
            }
        } else {
            // Old format: split by character (filter whitespace)
            raw.toCharArray().filter { !it.isWhitespace() }.map { it.toString() }.toSet()
        }
    }

    // ==================== File Browser Settings ====================

    /**
     * File browser root tab preference flow. [RootTabPreference.AUTO] means the user never
     * picked a view, so the presentation layer derives the default from the whitelist size.
     */
    val fileBrowserRootTab: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Theme.FILE_BROWSER_ROOT_TAB] ?: RootTabPreference.AUTO
        }

    /**
     * Save file browser root tab preference
     */
    suspend fun setFileBrowserRootTab(tab: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[Theme.FILE_BROWSER_ROOT_TAB] = tab
        }
    }

    // ==================== Cover Shape Settings ====================

    /**
     * 六页封面形状设置。缺失/空值按默认 Square 读取；形状 id 的合法性由展示层
     * （CoverShapeOption.fromId）兜底解析，这里保持原始字符串以便未来新增形状。
     */
    val coverShapeSettings: Flow<CoverShapeSettings> = context.settingsDataStore.data
        .map { preferences ->
            CoverShapeSettings(
                songList = preferences[CoverShape.SONG_LIST].orDefaultCoverShapeId(),
                metadataEditor = preferences[CoverShape.METADATA_EDITOR].orDefaultCoverShapeId(),
                albumList = preferences[CoverShape.ALBUM_LIST].orDefaultCoverShapeId(),
                albumDetail = preferences[CoverShape.ALBUM_DETAIL].orDefaultCoverShapeId(),
                artistList = preferences[CoverShape.ARTIST_LIST].orDefaultCoverShapeId(),
                artistDetail = preferences[CoverShape.ARTIST_DETAIL].orDefaultCoverShapeId(),
            )
        }
        .distinctUntilChanged()

    private fun String?.orDefaultCoverShapeId(): String =
        this?.takeIf { it.isNotBlank() } ?: DEFAULT_COVER_SHAPE_ID

    /**
     * 保存某一页的封面形状（MaterialShapes 形状 id，如 "Square" / "Cookie9Sided"）。
     */
    suspend fun setCoverShape(slot: CoverShapeSlot, shapeId: String) {
        val key = when (slot) {
            CoverShapeSlot.SONG_LIST -> CoverShape.SONG_LIST
            CoverShapeSlot.METADATA_EDITOR -> CoverShape.METADATA_EDITOR
            CoverShapeSlot.ALBUM_LIST -> CoverShape.ALBUM_LIST
            CoverShapeSlot.ALBUM_DETAIL -> CoverShape.ALBUM_DETAIL
            CoverShapeSlot.ARTIST_LIST -> CoverShape.ARTIST_LIST
            CoverShapeSlot.ARTIST_DETAIL -> CoverShape.ARTIST_DETAIL
        }
        Timber.tag(TAG).d("setCoverShape: ${slot.name} = $shapeId")
        context.settingsDataStore.edit { preferences ->
            preferences[key] = shapeId
        }
    }

    // ==================== Cover Style Settings ====================

    /**
     * 元数据编辑页 / 专辑详情页的封面风格。缺失或未知值按 SHAPED_CARD 读取。
     */
    val coverStyleSettings: Flow<CoverStyleSettings> = context.settingsDataStore.data
        .map { preferences ->
            CoverStyleSettings(
                metadataEditor = CoverStyleSettings.styleFromName(
                    preferences[CoverStyleKeys.METADATA_EDITOR]
                ),
                albumDetail = CoverStyleSettings.styleFromName(
                    preferences[CoverStyleKeys.ALBUM_DETAIL]
                ),
            )
        }
        .distinctUntilChanged()

    /**
     * 保存某一页的封面风格。
     */
    suspend fun setCoverStyle(page: CoverStylePage, style: CoverStyle) {
        val key = when (page) {
            CoverStylePage.METADATA_EDITOR -> CoverStyleKeys.METADATA_EDITOR
            CoverStylePage.ALBUM_DETAIL -> CoverStyleKeys.ALBUM_DETAIL
        }
        Timber.tag(TAG).d("setCoverStyle: ${page.name} = ${style.name}")
        context.settingsDataStore.edit { preferences ->
            preferences[key] = style.name
        }
    }

    /**
     * Last-seen [android.provider.MediaStore.getVersion] for the audio
     * collection. Compared against the current value to short-circuit the
     * incremental scan when the collection is unchanged.
     *
     * Empty string sentinel means "never recorded" — first scan always runs.
     */
    val lastKnownMediaStoreVersion: Flow<String> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Library.LAST_KNOWN_MEDIASTORE_VERSION] ?: ""
        }
        .distinctUntilChanged()

    suspend fun setLastKnownMediaStoreVersion(version: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[Library.LAST_KNOWN_MEDIASTORE_VERSION] = version
        }
    }

    /**
     * Epoch millis of the last completed global incremental scan.
     * 0 = never recorded (first run / legacy).
     */
    val lastScanCompletedAt: Flow<Long> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Library.LAST_SCAN_COMPLETED_AT] ?: 0L
        }
        .distinctUntilChanged()

    suspend fun setLastScanCompletedAt(timestamp: Long) {
        context.settingsDataStore.edit { preferences ->
            preferences[Library.LAST_SCAN_COMPLETED_AT] = timestamp
        }
    }

    /**
     * Number of cached audio files recorded after the last successful deletion
     * cleanup. Compared against the current Room count in
     * [IncrementalScanStrategy] to skip the full path-only MediaStore query
     * when no deletions are likely.
     */
    val lastKnownFileCount: Flow<Int> = context.settingsDataStore.data
        .map { preferences ->
            preferences[Library.FILE_COUNT] ?: -1
        }
        .distinctUntilChanged()

    suspend fun setLastKnownFileCount(count: Int) {
        context.settingsDataStore.edit { preferences ->
            preferences[Library.FILE_COUNT] = count
        }
    }
}
