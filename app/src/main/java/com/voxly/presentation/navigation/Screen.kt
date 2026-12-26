package com.voxly.presentation.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Navigation3 routes using @Serializable + NavKey interface.
 * Each route is a data object/class that implements NavKey.
 */

/**
 * Bottom navigation items that show bottom bar.
 */
@Serializable
data object FileBrowser : NavKey

@Serializable
data object Albums : NavKey

@Serializable
data object Artists : NavKey

@Serializable
data object Settings : NavKey

/** 设置 → 外观 → 个性化：封面样式与动态专辑颜色。 */
@Serializable
data object PersonalizationPage : NavKey

/** 设置 → 封面形状：六个页面各自的封面形状选择子页面。 */
@Serializable
data object CoverShapeSettingsPage : NavKey

/**
 * Routes with arguments using @Serializable data classes.
 */
@Serializable
data class DirectoryContent(
    val directoryUri: String,
    val directoryName: String
) : NavKey

@Serializable
data class MetadataEditor(
    val filePath: String,
    val coverTag: String = "",
    // 列表行已解析的封面 URI（folder/内嵌场景）。编辑器首帧用它作 fallbackUri → 与列表行
    // 同 memoryCacheKey → 命中内存缓存 → 共享过渡首帧直接出图，无占位闪烁。
    // 可空默认值，旧存档反序列化向后兼容。
    val coverUri: String = "",
    // 共享封面飞入的来源页面形状槽位名（CoverShapeSlot.name；如 SONG_LIST / ARTIST_DETAIL）。
    // 决定编辑器端共享过渡的起始形状；空串 = 没有共享封面来源（旧存档向后兼容）。
    val coverShapeFrom: String = "",
) : NavKey

@Serializable
data class ReplayGainScanner(
    val filePaths: List<String>
) : NavKey

/**
 * Human-readable route name for crash/stall reports — "which screen was the app on".
 * Keeps file-bearing routes short (file name only, not the full path).
 */
fun describeNavKey(key: NavKey): String = when (key) {
    is DirectoryContent -> "DirectoryContent(${key.directoryName})"
    is MetadataEditor -> "MetadataEditor(${key.filePath.substringAfterLast('/')})"
    is OnlineMetadata -> "OnlineMetadata(${key.filePath.substringAfterLast('/')})"
    is OnlineLyricsSearch -> "OnlineLyricsSearch(${key.filePath.substringAfterLast('/')})"
    is OnlineCoverSearch -> "OnlineCoverSearch(${key.filePath.substringAfterLast('/')})"
    is LyricsSelector -> "LyricsSelector(${key.filePath.substringAfterLast('/')})"
    is LyricsPoster -> "LyricsPoster(${key.filePath.substringAfterLast('/')})"
    is AlbumDetail -> "AlbumDetail(${key.albumName})"
    is ArtistDetail -> "ArtistDetail(${key.artistName})"
    is ReplayGainScanner -> "ReplayGainScanner"
    else -> key::class.simpleName ?: key.toString()
}

@Serializable
data class OnlineMetadata(
    val filePath: String
) : NavKey

@Serializable
data class OnlineLyricsSearch(
    val filePath: String
) : NavKey

@Serializable
data class OnlineCoverSearch(
    val filePath: String
) : NavKey

@Serializable
data class LyricsSelector(
    val filePath: String,
    val title: String = "",
    val artist: String = "",
    val album: String = ""
) : NavKey

@Serializable
data class LyricsPoster(
    val filePath: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val lyricsText: String = "",
    val selectedLyricsIndices: List<Int> = emptyList()
) : NavKey

@Serializable
data class AlbumDetail(
    val albumName: String,
    val albumArtist: String = "",
    // 封面快速通道：导航时带上列表页已解析的封面来源，详情页首帧即可命中 Coil 内存缓存
    // （同一 memoryCacheKey 的位图直接画出，无需解码）。可空默认值，旧存档反序列化向后兼容。
    val initialCoverAlbumId: Long = 0,
    val initialCoverPath: String = "",
) : NavKey

@Serializable
data class ArtistDetail(
    val artistName: String
) : NavKey

@Serializable
data object ScanDirectorySettings : NavKey

@Serializable
data object SourceSettings : NavKey

@Serializable
data object LogViewer : NavKey

/**
 * Bottom navigation items for the main screen.
 */
enum class BottomNavItem(
    val key: NavKey,
    val label: String,
    val iconName: String
) {
    FILE_BROWSER(FileBrowser, "Files", "folder"),
    ALBUMS(Albums, "Albums", "album"),
    ARTISTS(Artists, "Artists", "person"),
    SETTINGS(Settings, "Settings", "settings")
}
