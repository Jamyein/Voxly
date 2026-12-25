package com.voxly.domain.util

import com.voxly.domain.repository.OnlineLyricsResult
import com.voxly.domain.repository.OnlineRecording
import com.voxly.domain.repository.OnlineRelease
import com.voxly.domain.repository.OnlineSource

/**
 * 统一的在线搜索结果排序工具（封面 / 元数据 / 歌词各链路内部使用同一套规则）。
 *
 * 排序键按优先级依次为：
 * 1. 相关性档位：只由标题、歌手、专辑名的匹配证据决定（强 > 较好 > 可能 > 无关）。
 *    缺失字段按“未知”处理，不当作矛盾；查询未提供的字段不参与判断。
 * 2. 用户来源优先级：只在同一档位内生效，不能把更低档位的结果顶上来。
 * 3. 字段完整度：同一来源（或同优先级）内，字段更齐的结果排前。
 * 4. 稳定兜底键：保证结果分批回流、重复排序时顺序确定。
 */
object OnlineSearchSorter {

    /** 由弱到强排列，ordinal 越大越相关。 */
    private enum class RelevanceTier {
        UNRELATED,
        POSSIBLE,
        GOOD,
        STRONG
    }

    /** 单个字段的匹配证据；“未知”与“矛盾”分开：来源缺字段不应被当作写错。 */
    private enum class FieldMatch {
        UNKNOWN,
        MISMATCH,
        CONTAINS,
        PREFIX,
        EXACT
    }

    private class Query(title: String, artist: String?, album: String?) {
        val titleNeedle = SearchTextNormalizer.normalizeIgnoringPunctuation(title)
        val artistNeedle = SearchTextNormalizer.normalizeIgnoringPunctuation(artist.orEmpty())
        val albumNeedle = SearchTextNormalizer.normalizeIgnoringPunctuation(album.orEmpty())

        val hasTitle = titleNeedle.isNotEmpty()
    }

    private class PriorityRanks(
        priority: List<String>,
        private val normalize: (String) -> String
    ) {
        private val ranks: Map<String, Int> =
            priority.withIndex().associate { (index, name) -> normalize(name) to index }
        private val fallback: Int = priority.size

        fun rankOf(source: String): Int = ranks[normalize(source)] ?: fallback
    }

    private data class RankKey(
        val tier: RelevanceTier,
        val sourceRank: Int,
        val completeness: Int,
        val stableKey: String
    )

    private val RANK_KEY_COMPARATOR: Comparator<RankKey> =
        compareByDescending<RankKey> { it.tier.ordinal }
            .thenBy { it.sourceRank }
            .thenByDescending { it.completeness }
            .thenBy { it.stableKey }

    /**
     * 排序 OnlineRecording 列表（封面搜索，标题 + 歌手）
     */
    fun sortRecordings(
        recordings: List<OnlineRecording>,
        title: String,
        artist: String?,
        sourcePriority: List<String>
    ): List<OnlineRecording> {
        return sortItems(
            items = recordings,
            query = Query(title, artist, album = null),
            priorityRanks = PriorityRanks(sourcePriority) { it.lowercase() },
            sourceOf = { it.source.name },
            titleOf = { it.title },
            artistOf = { it.artist },
            albumOf = { null },
            completenessOf = { it.completeness() },
            stableKeyOf = { "${it.source.name}|${it.id}" }
        )
    }

    /**
     * 排序 OnlineRelease 列表（元数据搜索，标题 + 歌手 + 专辑）
     */
    fun sortReleases(
        releases: List<OnlineRelease>,
        title: String,
        artist: String?,
        album: String? = null,
        sourcePriority: List<String>
    ): List<OnlineRelease> {
        return sortItems(
            items = releases,
            query = Query(title, artist, album),
            priorityRanks = PriorityRanks(sourcePriority) { it.lowercase() },
            sourceOf = { it.source.name },
            titleOf = { (it.songTitle ?: it.albumTitle ?: it.title).trim() },
            artistOf = { it.artist },
            albumOf = { it.albumTitle },
            completenessOf = { it.completeness() },
            stableKeyOf = { "${it.source.name}|${it.id}" }
        )
    }

    /**
     * 排序 OnlineLyricsResult 列表（歌词搜索，标题 + 歌手）
     */
    fun sortLyrics(
        lyrics: List<OnlineLyricsResult>,
        title: String,
        artist: String?,
        sourcePriority: List<String>
    ): List<OnlineLyricsResult> {
        return sortItems(
            items = lyrics,
            query = Query(title, artist, album = null),
            priorityRanks = PriorityRanks(sourcePriority, ::normalizeLyricsSourceName),
            sourceOf = { it.source },
            titleOf = { it.trackName },
            artistOf = { it.artistName },
            albumOf = { null },
            completenessOf = { 0 },
            stableKeyOf = { "${it.source}|${it.sourceKey.orEmpty()}|${it.id}" }
        )
    }

    private inline fun <T> sortItems(
        items: List<T>,
        query: Query,
        priorityRanks: PriorityRanks,
        crossinline sourceOf: (T) -> String,
        crossinline titleOf: (T) -> String?,
        crossinline artistOf: (T) -> String?,
        crossinline albumOf: (T) -> String?,
        crossinline completenessOf: (T) -> Int,
        crossinline stableKeyOf: (T) -> String
    ): List<T> {
        if (items.isEmpty()) return emptyList()

        return items
            .map { item ->
                val key = RankKey(
                    tier = relevanceTier(
                        query = query,
                        title = fieldMatch(titleOf(item), query.titleNeedle),
                        artist = fieldMatch(artistOf(item), query.artistNeedle),
                        album = fieldMatch(albumOf(item), query.albumNeedle)
                    ),
                    sourceRank = priorityRanks.rankOf(sourceOf(item)),
                    completeness = completenessOf(item),
                    stableKey = stableKeyOf(item)
                )
                item to key
            }
            .sortedWith(Comparator { a, b -> RANK_KEY_COMPARATOR.compare(a.second, b.second) })
            .map { it.first }
    }

    /**
     * 对一个字段归一化后判定匹配程度。查询为空白时该字段不参与判断（UNKNOWN）；
     * 候选缺失同样是 UNKNOWN，而不是矛盾。
     */
    private fun fieldMatch(haystack: String?, needle: String): FieldMatch {
        if (needle.isEmpty()) return FieldMatch.UNKNOWN
        val value = SearchTextNormalizer.normalizeIgnoringPunctuation(haystack.orEmpty())
        if (value.isEmpty()) return FieldMatch.UNKNOWN
        return when {
            value == needle -> FieldMatch.EXACT
            value.startsWith(needle) -> FieldMatch.PREFIX
            value.contains(needle) -> FieldMatch.CONTAINS
            else -> FieldMatch.MISMATCH
        }
    }

    /**
     * 标题在场时由标题领衔定档：
     * - 标题完全一致且歌手、专辑均不矛盾 → 强匹配；
     * - 标题完全一致但专辑矛盾，或标题只是前缀且无矛盾 → 较好；
     * - 标题完全一致但歌手矛盾、标题只是包含、或标题只是前缀且另有矛盾 → 可能；
     * - 标题对不上 → 无关。
     */
    private fun relevanceTier(
        query: Query,
        title: FieldMatch,
        artist: FieldMatch,
        album: FieldMatch
    ): RelevanceTier {
        if (!query.hasTitle) {
            return auxiliaryLedTier(artist, album)
        }
        return when (title) {
            FieldMatch.EXACT -> when {
                artist == FieldMatch.MISMATCH -> RelevanceTier.POSSIBLE
                album == FieldMatch.MISMATCH -> RelevanceTier.GOOD
                else -> RelevanceTier.STRONG
            }
            FieldMatch.PREFIX -> {
                if (artist == FieldMatch.MISMATCH || album == FieldMatch.MISMATCH) {
                    RelevanceTier.POSSIBLE
                } else {
                    RelevanceTier.GOOD
                }
            }
            FieldMatch.CONTAINS -> {
                if (artist == FieldMatch.MISMATCH) RelevanceTier.UNRELATED else RelevanceTier.POSSIBLE
            }
            FieldMatch.MISMATCH -> RelevanceTier.UNRELATED
            FieldMatch.UNKNOWN -> {
                // 查询给了标题但候选没有：只能靠歌手/专辑佐证，最高到“可能”。
                if (artist == FieldMatch.EXACT || album == FieldMatch.EXACT) {
                    RelevanceTier.POSSIBLE
                } else {
                    RelevanceTier.UNRELATED
                }
            }
        }
    }

    /**
     * 没有标题可依时（如按“歌手 + 专辑”搜索），由歌手与专辑定档：
     * 两者完全一致 → 强；只有部分匹配 → 较好/可能；任一矛盾则至多“可能”。
     */
    private fun auxiliaryLedTier(artist: FieldMatch, album: FieldMatch): RelevanceTier {
        if (artist == FieldMatch.MISMATCH || album == FieldMatch.MISMATCH) {
            val other = if (artist == FieldMatch.MISMATCH) album else artist
            return if (other == FieldMatch.UNKNOWN || other == FieldMatch.MISMATCH) {
                RelevanceTier.UNRELATED
            } else {
                RelevanceTier.POSSIBLE
            }
        }
        if (artist == FieldMatch.UNKNOWN && album == FieldMatch.UNKNOWN) {
            return RelevanceTier.UNRELATED
        }
        if (artist == FieldMatch.UNKNOWN || album == FieldMatch.UNKNOWN) {
            val single = if (artist == FieldMatch.UNKNOWN) album else artist
            return when (single) {
                FieldMatch.EXACT -> RelevanceTier.GOOD
                FieldMatch.PREFIX, FieldMatch.CONTAINS -> RelevanceTier.POSSIBLE
                else -> RelevanceTier.UNRELATED
            }
        }
        if (artist == FieldMatch.EXACT && album == FieldMatch.EXACT) {
            return RelevanceTier.STRONG
        }
        if (artist == FieldMatch.CONTAINS || album == FieldMatch.CONTAINS) {
            return RelevanceTier.POSSIBLE
        }
        return RelevanceTier.GOOD
    }

    /** 同来源/同优先级排序时只看结果携带的元数据是否齐全，不影响相关性档位。 */
    private fun OnlineRelease.completeness(): Int = listOf(
        !albumTitle.isNullOrBlank(),
        year != null,
        !coverArtUrl.isNullOrBlank(),
        trackNumber != null,
        discNumber != null,
        trackCount != null,
        !recordLabel.isNullOrBlank(),
        !genre.isNullOrBlank(),
        !albumArtist.isNullOrBlank()
    ).count { it }

    private fun OnlineRecording.completeness(): Int = listOf(
        !album.isNullOrBlank(),
        duration != null,
        year != null,
        !coverArtUrl.isNullOrBlank() || coverArtBytes?.isNotEmpty() == true,
        trackNumber != null,
        discNumber != null,
        !recordLabel.isNullOrBlank(),
        !genre.isNullOrBlank(),
        !albumArtist.isNullOrBlank()
    ).count { it }

    private val SOURCE_NAME_NORMALIZER = Regex("[\\s_-]+")

    private fun normalizeLyricsSourceName(source: String): String {
        return source.lowercase().replace(SOURCE_NAME_NORMALIZER, "").replace("music", "")
    }
}
