package com.voxly.presentation.viewmodel

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxly.data.local.PosterDataStore
import com.voxly.data.local.PosterPrefs
import com.voxly.domain.repository.AudioRepository
import com.voxly.presentation.components.lyricsposter.ColorExtractor
import com.voxly.presentation.components.lyricsposter.LyricsAlignment
import com.voxly.presentation.components.lyricsposter.PosterColorTheme
import com.voxly.presentation.components.lyricsposter.PosterConfig
import com.voxly.presentation.components.lyricsposter.PosterFontWeight
import com.voxly.presentation.components.lyricsposter.PosterShape
import com.voxly.presentation.components.lyricsposter.PosterStyle
import com.voxly.presentation.components.lyricsposter.WatermarkPosition
import com.voxly.presentation.navigation.LyricsPoster
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Named

/**
 * ViewModel for LyricsPosterScreen.
 * Loads album art from file path for poster generation.
 *
 * 海报编辑配置（样式/形状/主题/字重等）保存在本 VM 的 StateFlow 中：
 * - 旋转/重建后 hiltViewModel() 返回同一实例 → 配置不丢
 * - 每次变更同步发布 StateFlow + 异步持久化到 PosterDataStore（应用级 scope，
 *   VM 销毁也不中断写入，lesson #3）→ 跨会话记忆
 */
@HiltViewModel(assistedFactory = LyricsPosterViewModel.Factory::class)
class LyricsPosterViewModel @AssistedInject constructor(
    @Assisted val navKey: LyricsPoster,
    @ApplicationContext private val context: Context,
    private val audioRepository: AudioRepository,
    private val posterDataStore: PosterDataStore,
    @Named("ApplicationScope") private val appScope: CoroutineScope
) : ViewModel() {

    private val filePath: String = navKey.filePath

    private val _albumArtBytes = MutableStateFlow<ByteArray?>(null)
    val albumArtBytes: StateFlow<ByteArray?> = _albumArtBytes.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // ---- 海报编辑配置（可持久化）----
    private val _posterConfig = MutableStateFlow(PosterConfig())
    val posterConfig: StateFlow<PosterConfig> = _posterConfig.asStateFlow()

    private val _selectedTheme = MutableStateFlow(PosterColorTheme.VIBRANT)
    val selectedTheme: StateFlow<PosterColorTheme> = _selectedTheme.asStateFlow()

    private val _customColor = MutableStateFlow(ColorExtractor.colorOptions.first())
    val customColor: StateFlow<Color> = _customColor.asStateFlow()

    init {
        loadAudioFile()
        loadPersistedConfig()
    }

    private fun loadAudioFile() {
        viewModelScope.launch {
            Timber.tag("Voxly").i("LyricsPoster: generation started")
            _isLoading.update { true }

            try {
                // Load album art
                val albumArtResult = audioRepository.extractAlbumArt(filePath)
                albumArtResult.fold(
                    onSuccess = { bytes ->
                        _albumArtBytes.update { bytes }
                    },
                    onFailure = { /* Ignore album art errors */ }
                )
            } finally {
                _isLoading.update { false }
            }
        }
    }

    // ==================== 配置加载 ====================

    private fun loadPersistedConfig() {
        viewModelScope.launch {
            val prefs = posterDataStore.settings.first()
            _posterConfig.update { cfg ->
                cfg.copy(
                    style = enumOr(prefs.style, PosterStyle.CARD),
                    coverShape = enumOr(prefs.coverShape, PosterShape.ROUNDED_16),
                    fontWeight = enumOr(prefs.fontWeight, PosterFontWeight.BOLD),
                    fontSizeScale = (prefs.fontSizeScale ?: 1.0f).coerceIn(0.5f, 1.5f),
                    lyricsAlignment = enumOr(prefs.lyricsAlignment, LyricsAlignment.START),
                    watermarkPosition = enumOr(prefs.watermarkPosition, WatermarkPosition.START),
                    lineSpacingMultiplier = (prefs.lineSpacingMultiplier ?: 1.4f).coerceIn(1.2f, 1.6f),
                    showWatermark = prefs.showWatermark ?: true
                )
            }
            _selectedTheme.update { enumOr(prefs.colorTheme, PosterColorTheme.VIBRANT) }
            prefs.customColorArgb?.let { argb ->
                _customColor.update { Color(argb.toInt()) }
            }
        }
    }

    // ==================== 配置变更 ====================

    fun setStyle(style: PosterStyle) {
        _posterConfig.update { it.copy(style = style) }
        persistConfig()
    }

    fun setCoverShape(shape: PosterShape) {
        _posterConfig.update { it.copy(coverShape = shape) }
        persistConfig()
    }

    fun setColorTheme(theme: PosterColorTheme) {
        _selectedTheme.update { theme }
        persistConfig()
    }

    fun setCustomColor(color: Color) {
        _selectedTheme.update { PosterColorTheme.CUSTOM }
        _customColor.update { color }
        persistConfig()
    }

    fun setFontWeight(weight: PosterFontWeight) {
        _posterConfig.update { it.copy(fontWeight = weight) }
        persistConfig()
    }

    fun setFontSizeScale(scale: Float) {
        _posterConfig.update { it.copy(fontSizeScale = scale.coerceIn(0.5f, 1.5f)) }
        // 滑块拖动高频触发，防抖后再持久化
        schedulePersist(debounceMs = 300)
    }

    fun setLyricsAlignment(alignment: LyricsAlignment) {
        _posterConfig.update { it.copy(lyricsAlignment = alignment) }
        persistConfig()
    }

    fun setWatermarkPosition(position: WatermarkPosition) {
        _posterConfig.update { it.copy(watermarkPosition = position) }
        persistConfig()
    }

    fun setLineSpacing(spacing: Float) {
        _posterConfig.update { it.copy(lineSpacingMultiplier = spacing.coerceIn(1.2f, 1.6f)) }
        // 滑块拖动高频触发，防抖后再持久化
        schedulePersist(debounceMs = 300)
    }

    fun setShowWatermark(show: Boolean) {
        _posterConfig.update { it.copy(showWatermark = show) }
        persistConfig()
    }

    /**
     * 持久化当前配置。写入用应用级 scope：用户改完立即退出时 VM 销毁，
     * DataStore 写入不被取消（lesson #3）。
     */
    private fun persistConfig() {
        schedulePersist(debounceMs = 0)
    }

    /**
     * 防抖持久化：滑块类连续变更只落盘最后一次；读取在写入时执行，拿到的是最新值。
     */
    private var persistJob: Job? = null

    private fun schedulePersist(debounceMs: Long) {
        persistJob?.cancel()
        persistJob = appScope.launch {
            delay(debounceMs)
            posterDataStore.save(
                PosterPrefs(
                    style = _posterConfig.value.style.name,
                    coverShape = _posterConfig.value.coverShape.name,
                    colorTheme = _selectedTheme.value.name,
                    customColorArgb = _customColor.value.toArgb().toLong(),
                    fontWeight = _posterConfig.value.fontWeight.name,
                    fontSizeScale = _posterConfig.value.fontSizeScale,
                    lyricsAlignment = _posterConfig.value.lyricsAlignment.name,
                    watermarkPosition = _posterConfig.value.watermarkPosition.name,
                    lineSpacingMultiplier = _posterConfig.value.lineSpacingMultiplier,
                    showWatermark = _posterConfig.value.showWatermark
                )
            )
        }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        if (name != null) runCatching { enumValueOf<T>(name) }.getOrDefault(default) else default

    @AssistedFactory
    interface Factory {
        fun create(navKey: LyricsPoster): LyricsPosterViewModel
    }
}
