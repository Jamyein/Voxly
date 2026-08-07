package com.voxly.presentation.components

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.painter.Painter

/**
 * 封面连续性桥：把元数据编辑器当前显示的封面 [Painter] 按文件路径发布，pop 时列表行同步读回
 * 同一张图——像素级一致、零异步、零重新解码、零 URI 对齐，消除共享过渡接管瞬间的
 * 占位层 / URI 不一致 / 上采样发虚闪烁（predictive-back 手势慢启动时最明显）。
 *
 * 生命周期：编辑器 AsyncImage `onSuccess` 时发布；编辑器离开组合（pop 完成后，行早已读走）
 * 时由 [clear] 清理，避免长持位图引用。
 */
object CoverTransitionBridge {
    val coverByPath: MutableMap<String, Painter> = mutableStateMapOf()

    /** 编辑器封面加载完成后发布（无 filePath 时跳过）。 */
    fun publish(filePath: String, painter: Painter) {
        coverByPath[filePath] = painter
    }

    /** 编辑器离开组合时清理。 */
    fun clear(filePath: String) {
        coverByPath.remove(filePath)
    }
}
