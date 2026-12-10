package com.voxly.presentation.viewmodel

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxly.data.local.PosterDataStore
import com.voxly.data.local.PosterPrefs
import com.voxly.domain.repository.AudioRepository
import com.voxly.presentation.components.lyricsposter.PosterAspectRatio
import com.voxly.presentation.components.lyricsposter.PosterBackground
import com.voxly.presentation.components.lyricsposter.PosterConfig
import com.voxly.presentation.components.lyricsposter.PosterConfigMigration
import com.voxly.presentation.components.lyricsposter.PosterStyle
import com.voxly.presentation.navigation.LyricsPoster
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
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

/** 海报配置集中在单个 StateFlow；写入走应用级 scope，VM 销毁也不中断（lesson #3）。 */
@HiltViewModel(assistedFactory = LyricsPosterViewModel.Factory::class)
class LyricsPosterViewModel @AssistedInject constructor(
    @Assisted val navKey: LyricsPoster,
    private val audioRepository: AudioRepository,
    private val posterDataStore: PosterDataStore,
    @Named("ApplicationScope") private val appScope: CoroutineScope,
) : ViewModel() {

    private val filePath: String = navKey.filePath

    private val _albumArtBytes = MutableStateFlow<ByteArray?>(null)
    val albumArtBytes: StateFlow<ByteArray?> = _albumArtBytes.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _posterConfig = MutableStateFlow(PosterConfig())
    val posterConfig: StateFlow<PosterConfig> = _posterConfig.asStateFlow()

    init {
        loadAudioFile()
        loadPersistedConfig()
    }

    private fun loadAudioFile() {
        viewModelScope.launch {
            Timber.tag("Voxly").i("LyricsPoster: generation started")
            _isLoading.update { true }
            try {
                audioRepository.extractAlbumArt(filePath).fold(
                    onSuccess = { bytes -> _albumArtBytes.update { bytes } },
                    onFailure = { /* 无封面时仍可用渐变/纯色背景 */ },
                )
            } finally {
                _isLoading.update { false }
            }
        }
    }

    private fun loadPersistedConfig() {
        viewModelScope.launch {
            val p = posterDataStore.settings.first()
            val fallback = PosterConfig()
            _posterConfig.value = PosterConfig(
                style = p.v2Style?.let { enumOr(it, PosterStyle.IMMERSIVE) }
                    ?: PosterConfigMigration.style(p.style),
                aspectRatio = enumOr(p.aspectRatio, fallback.aspectRatio),
                background = p.v2Background?.let { enumOr(it, PosterBackground.COVER_BLUR) }
                    ?: PosterConfigMigration.background(p.colorTheme),
                customBackgroundColor = p.customColorArgb?.let { Color(it.toInt()) }
                    ?: fallback.customBackgroundColor,
                colorSchemeIndex = (p.colorSchemeIndex ?: 0).coerceIn(0, 3),
                decorations = p.decorations ?: true,
                showWatermark = p.showWatermark ?: true,
            )
        }
    }

    fun setStyle(style: PosterStyle) = update { it.copy(style = style) }

    fun setAspectRatio(ratio: PosterAspectRatio) = update { it.copy(aspectRatio = ratio) }

    fun setBackground(background: PosterBackground) = update { it.copy(background = background) }

    /** 浅色底自动切深色字方案，避免白字落在浅色背景上不可读。 */
    fun setCustomBackgroundColor(color: Color) = update {
        it.copy(
            background = PosterBackground.SOLID,
            customBackgroundColor = color,
            colorSchemeIndex = if (color.isLight()) 3 else 0,
        )
    }

    private fun Color.isLight(): Boolean = 0.2126f * red + 0.7152f * green + 0.0722f * blue > 0.6f

    fun setColorScheme(index: Int) = update { it.copy(colorSchemeIndex = index.coerceIn(0, 3)) }

    fun setDecorations(enabled: Boolean) = update { it.copy(decorations = enabled) }

    fun setShowWatermark(show: Boolean) = update { it.copy(showWatermark = show) }

    private fun update(transform: (PosterConfig) -> PosterConfig) {
        _posterConfig.update(transform)
        schedulePersist(debounceMs = 250)
    }

    private var persistJob: Job? = null

    private fun schedulePersist(debounceMs: Long) {
        persistJob?.cancel()
        persistJob = appScope.launch {
            delay(debounceMs)
            val cfg = _posterConfig.value
            posterDataStore.save(
                PosterPrefs(
                    v2Style = cfg.style.name,
                    aspectRatio = cfg.aspectRatio.name,
                    v2Background = cfg.background.name,
                    customColorArgb = cfg.customBackgroundColor.toArgb().toLong(),
                    colorSchemeIndex = cfg.colorSchemeIndex,
                    decorations = cfg.decorations,
                    showWatermark = cfg.showWatermark,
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
