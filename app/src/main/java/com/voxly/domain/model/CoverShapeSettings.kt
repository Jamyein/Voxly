package com.voxly.domain.model

/**
 * 六个可独立设置封面形状的页面（设置页按此顺序展示）。
 *
 * 存储层只保存形状 id 字符串（[CoverShapeSettings]），与 UI 层的形状目录解耦；
 * 取值在展示层解析，未知/损坏的值回退到默认形状。
 */
enum class CoverShapeSlot {
    /** 歌曲列表行封面（文件页「全部歌曲」/ 文件夹内容列表） */
    SONG_LIST,

    /** 元数据编辑页顶部大封面 */
    METADATA_EDITOR,

    /** 专辑列表页的专辑卡片封面（网格 / 年分组网格；书脊模式保持条形） */
    ALBUM_LIST,

    /** 专辑详情页顶部大封面 */
    ALBUM_DETAIL,

    /** 艺术家列表页的头像 */
    ARTIST_LIST,

    /** 艺术家详情页的头像、歌曲行封面（专辑轮播卡片保持原圆角，不受此设置影响） */
    ARTIST_DETAIL;

    companion object {
        /** 反序列化 NavKey 的可选来源槽位；空串/未知值返回 null。 */
        fun fromNameOrNull(name: String?): CoverShapeSlot? =
            name?.takeIf { it.isNotEmpty() }?.let { value -> entries.firstOrNull { it.name == value } }
    }
}

/** 六页统一默认形状：MaterialShapes.Square（圆角方形）。 */
const val DEFAULT_COVER_SHAPE_ID: String = "Square"

/**
 * 六个页面的封面形状选择，每个字段存 MaterialShapes 形状的 id（如 "Square"、"Cookie9Sided"）。
 * 未设置的页面使用 [DEFAULT_COVER_SHAPE_ID]。
 */
data class CoverShapeSettings(
    val songList: String = DEFAULT_COVER_SHAPE_ID,
    val metadataEditor: String = DEFAULT_COVER_SHAPE_ID,
    val albumList: String = DEFAULT_COVER_SHAPE_ID,
    val albumDetail: String = DEFAULT_COVER_SHAPE_ID,
    val artistList: String = DEFAULT_COVER_SHAPE_ID,
    val artistDetail: String = DEFAULT_COVER_SHAPE_ID,
) {
    operator fun get(slot: CoverShapeSlot): String = when (slot) {
        CoverShapeSlot.SONG_LIST -> songList
        CoverShapeSlot.METADATA_EDITOR -> metadataEditor
        CoverShapeSlot.ALBUM_LIST -> albumList
        CoverShapeSlot.ALBUM_DETAIL -> albumDetail
        CoverShapeSlot.ARTIST_LIST -> artistList
        CoverShapeSlot.ARTIST_DETAIL -> artistDetail
    }
}
