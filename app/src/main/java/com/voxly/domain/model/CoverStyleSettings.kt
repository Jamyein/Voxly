package com.voxly.domain.model

/**
 * 封面图在「元数据编辑页 / 专辑详情页」的呈现风格。
 *
 * - [SHAPED_CARD]：当前样式——封面按形状设置裁切的卡片。
 * - [IMMERSIVE_COVER]：沉浸式封面——通栏贴顶大图，不套用形状设置，也不做形状形变过渡。
 */
enum class CoverStyle {
    SHAPED_CARD,
    IMMERSIVE_COVER,
}

/** 可单独选择封面风格的页面。 */
enum class CoverStylePage {
    METADATA_EDITOR,
    ALBUM_DETAIL,
}

/**
 * 两个页面的封面风格设置（持久化的是 [CoverStyle.name]，未知值回退到 [CoverStyle.SHAPED_CARD]）。
 */
data class CoverStyleSettings(
    val metadataEditor: CoverStyle = CoverStyle.SHAPED_CARD,
    val albumDetail: CoverStyle = CoverStyle.SHAPED_CARD,
) {
    operator fun get(page: CoverStylePage): CoverStyle = when (page) {
        CoverStylePage.METADATA_EDITOR -> metadataEditor
        CoverStylePage.ALBUM_DETAIL -> albumDetail
    }

    companion object {
        fun styleFromName(name: String?): CoverStyle =
            name?.let { value -> CoverStyle.entries.firstOrNull { it.name == value } }
                ?: CoverStyle.SHAPED_CARD
    }
}
