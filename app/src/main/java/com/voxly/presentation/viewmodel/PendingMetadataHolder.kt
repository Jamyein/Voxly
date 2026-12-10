package com.voxly.presentation.viewmodel

import com.voxly.domain.model.AudioMetadata
import com.voxly.domain.repository.OnlineLyricsResult
import com.voxly.domain.repository.OnlineRecording
import dagger.hilt.android.scopes.ActivityRetainedScoped
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/**
 * Activity 级别作用域的待处理元数据持有者。
 *
 * 用于在 OnlineMetadataScreen 和 MetadataEditorScreen 之间可靠传递回填的元数据，
 * 避免依赖 AnimatedContent transition 中脆弱的 rememberSaveable + LaunchedEffect 模式。
 */
@ActivityRetainedScoped
class PendingMetadataHolder @Inject constructor() {

    data class PendingEditorSelection(
        val coverArt: OnlineRecording? = null,
        val lyrics: OnlineLyricsResult? = null
    )

    private val _pending = MutableStateFlow<Map<String, AudioMetadata>>(emptyMap())
    val pending: StateFlow<Map<String, AudioMetadata>> = _pending.asStateFlow()

    private val _selections = MutableStateFlow<Map<String, PendingEditorSelection>>(emptyMap())
    val selections: StateFlow<Map<String, PendingEditorSelection>> = _selections.asStateFlow()

    /**
     * 3000x3000 cover bytes that finished downloading AFTER the metadata was applied.
     * The editor consumes them and attaches the cover without blocking the return.
     */
    private val _lateCovers = MutableStateFlow<Map<String, ByteArray>>(emptyMap())
    val lateCovers: StateFlow<Map<String, ByteArray>> = _lateCovers.asStateFlow()

    /**
     * 为指定文件路径设置待处理的元数据。
     * 如果该文件路径已有待处理数据，将会被覆盖。
     */
    fun put(filePath: String, metadata: AudioMetadata) {
        _pending.update { it + (filePath to metadata) }
    }

    /**
     * 消费（获取并移除）指定文件路径的待处理元数据。
     * @return 如果有待处理数据则返回，否则返回 null
     */
    fun consume(filePath: String): AudioMetadata? {
        val previous = _pending.getAndUpdate { it - filePath }
        return previous[filePath]
    }

    fun putCover(filePath: String, coverArt: OnlineRecording) {
        _selections.update { current ->
            val existing = current[filePath] ?: PendingEditorSelection()
            current + (filePath to existing.copy(coverArt = coverArt))
        }
    }

    fun putLyrics(filePath: String, lyrics: OnlineLyricsResult) {
        _selections.update { current ->
            val existing = current[filePath] ?: PendingEditorSelection()
            current + (filePath to existing.copy(lyrics = lyrics))
        }
    }

    fun consumeSelections(filePath: String): PendingEditorSelection? {
        val previous = _selections.getAndUpdate { it - filePath }
        return previous[filePath]
    }

    /** Hand a late-arriving cover to the editor for [filePath]. */
    fun putLateCover(filePath: String, coverArtBytes: ByteArray) {
        _lateCovers.update { it + (filePath to coverArtBytes) }
    }

    /** Consume (read + remove) the late cover for [filePath], if any. */
    fun consumeLateCover(filePath: String): ByteArray? {
        val previous = _lateCovers.getAndUpdate { it - filePath }
        return previous[filePath]
    }

    /**
     * 清除所有待处理的元数据（通常不需要手动调用）。
     */
    fun clearAll() {
        _pending.value = emptyMap()
        _selections.value = emptyMap()
        _lateCovers.value = emptyMap()
    }
}
