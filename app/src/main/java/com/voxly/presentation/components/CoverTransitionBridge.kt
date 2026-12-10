package com.voxly.presentation.components

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.painter.Painter

/**
 * 封面连续性桥，按文件路径传递已解码的 [Painter]，两端各用一张表，互不覆盖：
 * - [publishSource]/[takeSource]：源端（列表/网格）→ 目标端首帧，一次性消费。
 * - [publish]/[coverByPath]：目标端 → 源端 pop 首帧，目标端离开组合时 [clear]。
 *
 * 两端都复用对方已解码的同一张图，首帧像素级一致、零异步、零重新解码，
 * 消除共享过渡接管瞬间的占位层 / URI 不一致 / 上采样发虚闪烁。
 */
object CoverTransitionBridge {
    /** 目标端封面，供源端 pop 时同步读回。 */
    val coverByPath: MutableMap<String, Painter> = mutableStateMapOf()

    // 只在组合期一次性 take，无需状态订阅；LinkedHashMap 保证按加载顺序淘汰最旧的条目。
    private val sourceByPath: MutableMap<String, Painter> = linkedMapOf()

    /** 目标端封面加载完成后发布（无 filePath 时由调用方跳过）。 */
    fun publish(filePath: String, painter: Painter) {
        coverByPath[filePath] = painter
    }

    /** 源端封面加载完成后发布，供目标端首帧取用。 */
    fun publishSource(filePath: String, painter: Painter) {
        sourceByPath[filePath] = painter
        // 列表滚动会不断发布；只保留最近若干条，避免长期持有缩略图位图。
        while (sourceByPath.size > 16) {
            sourceByPath.remove(sourceByPath.keys.first())
        }
    }

    /** 目标端首帧一次性取用，取走即清。 */
    fun takeSource(filePath: String?): Painter? = filePath?.let { sourceByPath.remove(it) }

    /** 目标端离开组合时清理。 */
    fun clear(filePath: String) {
        coverByPath.remove(filePath)
    }
}
