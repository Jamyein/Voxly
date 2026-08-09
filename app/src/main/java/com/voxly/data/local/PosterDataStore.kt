package com.voxly.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.posterDataStore: DataStore<Preferences> by preferencesDataStore(name = "poster_settings")

/**
 * 歌词海报编辑配置的持久化（UI 状态记忆）。
 * 只存原始类型（枚举存 name / 颜色存 ARGB Long），枚举/Color 的映射在 ViewModel 完成，
 * 保持数据层不依赖 presentation 类型。
 */
data class PosterPrefs(
    val style: String? = null,               // PosterStyle.name
    val coverShape: String? = null,          // PosterShape.name
    val colorTheme: String? = null,          // PosterColorTheme.name
    val customColorArgb: Long? = null,       // Color.toArgb() 的 Long
    val fontWeight: String? = null,          // PosterFontWeight.name
    val fontSizeScale: Float? = null,
    val lyricsAlignment: String? = null,     // LyricsAlignment.name
    val watermarkPosition: String? = null,   // WatermarkPosition.name
    val lineSpacingMultiplier: Float? = null,
    val showWatermark: Boolean? = null
)

/**
 * DataStore manager for lyrics poster editor settings.
 */
@Singleton
class PosterDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val STYLE = stringPreferencesKey("poster_style")
        private val COVER_SHAPE = stringPreferencesKey("poster_cover_shape")
        private val COLOR_THEME = stringPreferencesKey("poster_color_theme")
        private val CUSTOM_COLOR = longPreferencesKey("poster_custom_color_argb")
        private val FONT_WEIGHT = stringPreferencesKey("poster_font_weight")
        private val FONT_SIZE_SCALE = floatPreferencesKey("poster_font_size_scale")
        private val LYRICS_ALIGNMENT = stringPreferencesKey("poster_lyrics_alignment")
        private val WATERMARK_POSITION = stringPreferencesKey("poster_watermark_position")
        private val LINE_SPACING = floatPreferencesKey("poster_line_spacing")
        private val SHOW_WATERMARK = booleanPreferencesKey("poster_show_watermark")
    }

    /**
     * 当前保存的海报配置（未设置过的字段为 null，由 ViewModel 填默认值）。
     */
    val settings: Flow<PosterPrefs> = context.posterDataStore.data.map { p ->
        PosterPrefs(
            style = p[STYLE],
            coverShape = p[COVER_SHAPE],
            colorTheme = p[COLOR_THEME],
            customColorArgb = p[CUSTOM_COLOR],
            fontWeight = p[FONT_WEIGHT],
            fontSizeScale = p[FONT_SIZE_SCALE],
            lyricsAlignment = p[LYRICS_ALIGNMENT],
            watermarkPosition = p[WATERMARK_POSITION],
            lineSpacingMultiplier = p[LINE_SPACING],
            showWatermark = p[SHOW_WATERMARK]
        )
    }

    /**
     * 保存海报配置。只写非 null 字段。
     */
    suspend fun save(prefs: PosterPrefs) {
        context.posterDataStore.edit { p ->
            prefs.style?.let { p[STYLE] = it }
            prefs.coverShape?.let { p[COVER_SHAPE] = it }
            prefs.colorTheme?.let { p[COLOR_THEME] = it }
            prefs.customColorArgb?.let { p[CUSTOM_COLOR] = it }
            prefs.fontWeight?.let { p[FONT_WEIGHT] = it }
            prefs.fontSizeScale?.let { p[FONT_SIZE_SCALE] = it }
            prefs.lyricsAlignment?.let { p[LYRICS_ALIGNMENT] = it }
            prefs.watermarkPosition?.let { p[WATERMARK_POSITION] = it }
            prefs.lineSpacingMultiplier?.let { p[LINE_SPACING] = it }
            prefs.showWatermark?.let { p[SHOW_WATERMARK] = it }
        }
    }
}
