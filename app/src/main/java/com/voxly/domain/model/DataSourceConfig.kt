package com.voxly.domain.model

import kotlinx.serialization.Serializable

/**
 * Represents a data source configuration that includes:
 * - enabled state (switch)
 * - priority/order index
 * - extra options (e.g., country code for iTunes)
 */
@Serializable
data class DataSourceConfig(
    val sourceId: String,           // e.g., "itunes", "musicbrainz", "netease", "qq_music"
    val enabled: Boolean = true,
    val order: Int = 0,
    val searchLimit: Int = 0,       // 0 = fall back to the global default limit
    val extraOptions: Map<String, String> = emptyMap()  // e.g., mapOf("countryCode" to "us")
) {
    fun getExtraOption(key: String, default: String = ""): String {
        return extraOptions[key] ?: default
    }

    fun withExtraOption(key: String, value: String): DataSourceConfig {
        return copy(extraOptions = extraOptions + (key to value))
    }

    companion object {
        fun defaultSources(sourceIds: List<String>): List<DataSourceConfig> {
            return sourceIds.mapIndexed { index, id ->
                DataSourceConfig(
                    sourceId = id,
                    enabled = true,
                    order = index
                )
            }
        }

        fun defaultMetadataSources() = defaultSources(listOf("itunes", "musicbrainz", "netease", "qq_music"))
        fun defaultLyricsSources() = defaultSources(listOf("netease", "qq_music"))
        fun defaultCoverSources() = defaultSources(listOf("itunes", "musicbrainz", "netease", "qq_music"))
    }
}

/**
 * Type of data source (metadata, lyrics, cover)
 */
@Serializable
enum class DataSourceType {
    METADATA,
    LYRICS,
    COVER
}

/**
 * Full source configuration for a specific type
 */
@Serializable
data class SourceTypeConfig(
    val type: DataSourceType,
    val sources: List<DataSourceConfig> = emptyList()
) {
    fun getSource(sourceId: String): DataSourceConfig? {
        return sources.find { it.sourceId == sourceId }
    }

    fun updateSource(source: DataSourceConfig): SourceTypeConfig {
        return copy(sources = sources.map {
            if (it.sourceId == source.sourceId) source else it
        })
    }

    fun reorderSources(orderedIds: List<String>): SourceTypeConfig {
        val sourceMap = sources.associateBy { it.sourceId }
        val reordered = orderedIds.mapIndexedNotNull { index, id ->
            sourceMap[id]?.copy(order = index)
        }
        return copy(sources = reordered)
    }

    /** Whether a source is enabled (defaults to enabled when absent). */
    fun isSourceEnabled(sourceId: String): Boolean = getSource(sourceId)?.enabled ?: true

    /** Source ids ordered by their priority/order index. */
    fun priority(): List<String> = sources.sortedBy { it.order }.map { it.sourceId }

    /** Per-source search limit, falling back to the global default when unset. */
    fun searchLimitFor(sourceId: String, globalLimit: Int): Int =
        getSource(sourceId)?.searchLimit?.takeIf { it > 0 } ?: globalLimit
}

/**
 * All source configurations combined
 */
@Serializable
data class SourceConfigurations(
    val metadata: SourceTypeConfig = SourceTypeConfig(DataSourceType.METADATA, DataSourceConfig.defaultMetadataSources()),
    val lyrics: SourceTypeConfig = SourceTypeConfig(DataSourceType.LYRICS, DataSourceConfig.defaultLyricsSources()),
    val cover: SourceTypeConfig = SourceTypeConfig(DataSourceType.COVER, DataSourceConfig.defaultCoverSources())
) {
    fun getConfig(type: DataSourceType): SourceTypeConfig {
        return when (type) {
            DataSourceType.METADATA -> metadata
            DataSourceType.LYRICS -> lyrics
            DataSourceType.COVER -> cover
        }
    }

    fun updateConfig(config: SourceTypeConfig): SourceConfigurations {
        return when (config.type) {
            DataSourceType.METADATA -> copy(metadata = config)
            DataSourceType.LYRICS -> copy(lyrics = config)
            DataSourceType.COVER -> copy(cover = config)
        }
    }
}
