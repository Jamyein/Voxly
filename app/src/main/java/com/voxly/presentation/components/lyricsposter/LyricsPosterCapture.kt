package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 歌词海报 GraphicsLayer 捕获器。
 *
 * 设计要点（性能）：预览阶段**直接绘制内容**，GraphicsLayer 只在导出（captureAsync）时按需录制一次。
 * 避免"每帧重录整个海报进 layer"——海报内容较重（渐变/边框/多文本），在真机 GPU 上
 * 每帧重录会让 RenderThread 长时间满载（ANR：主线程卡在 nSyncAndDrawFrame）。
 */
@Stable
class PosterCapture(
    internal val graphicsLayer: GraphicsLayer,
    private val scope: CoroutineScope
) {
    private var contentSize: IntSize = IntSize.Zero
    private var isReady: Boolean = false

    /**
     * 是否请求在下一帧录制（导出时置 true，录制完成后清 false）。
     * snapshot 状态：draw 中读取订阅 → 置 true 触发重绘；录制后写 false 即稳定（无循环）。
     */
    internal var recordRequested: Boolean by mutableStateOf(false)

    internal fun updateSize(size: IntSize) {
        contentSize = size
        isReady = size.width > 0 && size.height > 0
    }

    /**
     * 是否已准备好捕获（已测量到布局尺寸）
     */
    fun isReady(): Boolean = isReady

    /**
     * 捕获海报为 Bitmap（分辨率 = 布局像素 × exportScale）。
     * 必须先调用 [captureAsync] 或手动触发一次录制（[requestRecord]）让 GraphicsLayer 包含最新内容。
     */
    suspend fun capture(): Bitmap? = withContext(Dispatchers.Default) {
        if (!isReady || contentSize == IntSize.Zero) {
            return@withContext null
        }
        try {
            graphicsLayer.toImageBitmap().asAndroidBitmap()
        } catch (e: Exception) {
            Timber.e(e, "Failed to capture poster")
            null
        }
    }

    /**
     * 按需录制：请求下一帧把海报记录进 GraphicsLayer（含 exportScale 高清缩放），
     * 等待录制帧完成后再 [capture]。预览阶段不录制（性能）。
     *
     * @param exportScale 导出缩放（1f 原尺寸 / 2f 高清）
     */
    fun captureAsync(
        exportScale: Float,
        onCaptured: (Bitmap?) -> Unit
    ) {
        scope.launch {
            // 请求录制 + 轮询等待录制帧落地（drawWithContent 录制后清 recordRequested）
            recordRequested = true
            var waited = 0
            while (recordRequested && waited < 16) {
                delay(16) // Main 上让出，让 Choreographer 帧运行并完成录制
                waited++
            }
            val bitmap = capture()
            recordRequested = false
            onCaptured(bitmap)
        }
    }
}

/**
 * 创建并记住海报捕获器
 */
@Composable
fun rememberPosterCapture(): PosterCapture {
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()

    return remember(graphicsLayer, scope) {
        PosterCapture(graphicsLayer, scope)
    }
}

/**
 * 海报捕获容器。
 *
 * 预览：直接绘制内容（不经 GraphicsLayer）。
 * 导出：[PosterCapture.captureAsync] 置 recordRequested 后，下一帧把内容按 exportScale 录制进
 * GraphicsLayer（record 尺寸 ×scale + DrawScope 内 scale 变换，文本/矢量以 scale 倍像素重渲染），
 * 再 drawLayer 反向缩放显示（仅录制帧如此）。
 */
@Composable
fun PosterCaptureBox(
    capture: PosterCapture,
    exportScale: Float = 1f,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                capture.updateSize(
                    IntSize(
                        coordinates.size.width,
                        coordinates.size.height
                    )
                )
            }
            .drawWithContent {
                if (capture.recordRequested) {
                    // 导出帧：按 exportScale 录制内容到 GraphicsLayer
                    val scale = exportScale
                    capture.graphicsLayer.record(
                        size = IntSize(
                            (size.width * scale).toInt(),
                            (size.height * scale).toInt()
                        )
                    ) {
                        if (scale != 1f) {
                            scale(scale, scale, pivot = Offset.Zero) {
                                this@drawWithContent.drawContent()
                            }
                        } else {
                            this@drawWithContent.drawContent()
                        }
                    }
                    // 预览显示（录制帧也正常显示，高清时反向缩放回布局尺寸）
                    if (scale != 1f) {
                        withTransform({ scale(1f / scale, 1f / scale, pivot = Offset.Zero) }) {
                            drawLayer(capture.graphicsLayer)
                        }
                    } else {
                        drawLayer(capture.graphicsLayer)
                    }
                } else {
                    // 预览帧：直接绘制，不录制（避免每帧重录的渲染开销）
                    this@drawWithContent.drawContent()
                }
            }
    ) {
        content()
    }
}
