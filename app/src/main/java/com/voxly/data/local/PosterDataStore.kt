package com.voxly.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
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
 * 海报配置持久化。
 *
 * 迁移策略：旧键（poster_style / poster_color_theme 等）原样保留在 DataStore 里不删，
 * 新键写入 poster_v2_*。VM 优先读新键，缺失时用旧键映射默认值，老用户设置不丢。
 */
data class PosterPrefs(
    // --- 新配置 ---
    val v2Style: String? = null,
    val aspectRatio: String? = null,
    val v2Background: String? = null,
    val colorSchemeIndex: Int? = null,
    val decorations: Boolean? = null,
    val showWatermark: Boolean? = null,
    // --- 旧字段：只用于读取迁移，save() 不再改写它们 ---
    val style: String? = null,
    val colorTheme: String? = null,
    val customColorArgb: Long? = null,
    val coverShape: String? = null,
    val fontWeight: String? = null,
    val fontSizeScale: Float? = null,
    val lyricsAlignment: String? = null,
    val watermarkPosition: String? = null,
    val lineSpacingMultiplier: Float? = null,
)

@Singleton
class PosterDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val V2_STYLE = stringPreferencesKey("poster_v2_style")
        private val ASPECT_RATIO = stringPreferencesKey("poster_v2_aspect_ratio")
        private val V2_BACKGROUND = stringPreferencesKey("poster_v2_background")
        private val COLOR_SCHEME_INDEX = intPreferencesKey("poster_v2_color_scheme")
        private val DECORATIONS = booleanPreferencesKey("poster_v2_decorations")
        private val SHOW_WATERMARK = booleanPreferencesKey("poster_show_watermark")

        private val LEGACY_STYLE = stringPreferencesKey("poster_style")
        private val LEGACY_COLOR_THEME = stringPreferencesKey("poster_color_theme")
        private val LEGACY_CUSTOM_COLOR = longPreferencesKey("poster_custom_color_argb")
        private val LEGACY_COVER_SHAPE = stringPreferencesKey("poster_cover_shape")
        private val LEGACY_FONT_WEIGHT = stringPreferencesKey("poster_font_weight")
        private val LEGACY_FONT_SIZE_SCALE = floatPreferencesKey("poster_font_size_scale")
        private val LEGACY_LYRICS_ALIGNMENT = stringPreferencesKey("poster_lyrics_alignment")
        private val LEGACY_WATERMARK_POSITION = stringPreferencesKey("poster_watermark_position")
        private val LEGACY_LINE_SPACING = floatPreferencesKey("poster_line_spacing")
    }

    val settings: Flow<PosterPrefs> = context.posterDataStore.data.map { p ->
        PosterPrefs(
            v2Style = p[V2_STYLE],
            aspectRatio = p[ASPECT_RATIO],
            v2Background = p[V2_BACKGROUND],
            colorSchemeIndex = p[COLOR_SCHEME_INDEX],
            decorations = p[DECORATIONS],
            showWatermark = p[SHOW_WATERMARK],
            style = p[LEGACY_STYLE],
            colorTheme = p[LEGACY_COLOR_THEME],
            customColorArgb = p[LEGACY_CUSTOM_COLOR],
            coverShape = p[LEGACY_COVER_SHAPE],
            fontWeight = p[LEGACY_FONT_WEIGHT],
            fontSizeScale = p[LEGACY_FONT_SIZE_SCALE],
            lyricsAlignment = p[LEGACY_LYRICS_ALIGNMENT],
            watermarkPosition = p[LEGACY_WATERMARK_POSITION],
            lineSpacingMultiplier = p[LEGACY_LINE_SPACING],
        )
    }

    /** 只写非 null 的键；其余旧键保持原样以便回滚 / 再次迁移。 */
    suspend fun save(prefs: PosterPrefs) {
        context.posterDataStore.edit { p ->
            prefs.v2Style?.let { p[V2_STYLE] = it }
            prefs.aspectRatio?.let { p[ASPECT_RATIO] = it }
            prefs.v2Background?.let { p[V2_BACKGROUND] = it }
            prefs.customColorArgb?.let { p[LEGACY_CUSTOM_COLOR] = it }
            prefs.colorSchemeIndex?.let { p[COLOR_SCHEME_INDEX] = it }
            prefs.decorations?.let { p[DECORATIONS] = it }
            prefs.showWatermark?.let { p[SHOW_WATERMARK] = it }
        }
    }
}
