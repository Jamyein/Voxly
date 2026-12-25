@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.theme

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionScope.OverlayClip
import androidx.compose.animation.SharedTransitionScope.SharedContentState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath

/**
 * 封面形状渐变（Cookie9Sided 多边形 → 圆角方形）。
 *
 * 共享过渡的 bounds 动画只插值位置/尺寸，不插值 clip 形状；overlay 渲染的是目标端内容的
 * 实时快照（每帧重录 GraphicsLayer），因此需要给共享元素一个随过渡进度变化的裁剪形状。
 *
 * 本文件用 compose-animation 的 [OverlayClip]（`sharedElement`/`sharedBounds` 的
 * `clipInOverlayDuringTransition` 参数）实现：框架在 overlay draw 阶段**逐帧**调用
 * `getClipPath`，并传入当前动画中的 [Rect] bounds（SharedContentNode.draw → drawInOverlay）。
 * 因此裁剪天然帧精确，且只在真实共享过渡期间生效——无过渡时 overlay 不存在，本地渲染走各自
 * 的 settled clip，tab 切换/冷启动不会集体形变（零门控，按构造安全）。
 *
 * 两端共用同一 [Morph] 与同一进度约定：progress=0 → Cookie9Sided（行端稳态），progress=1 →
 * 圆角方形（编辑器稳态）。`settled` 参数 = 本端稳态进度；过渡期间
 * `targetValueByState = { if (Visible) settled else 1f - settled }`。pop 重入时列表行 transition
 * 从 NotVisible 启动 → animateFloat 初值 = 对端形状（= 编辑器稳态圆角方形），首帧即连续；
 * 随后与 bounds 同一页面级 spring 帧同步渐变回本端。predictive-back 取消时
 * 过渡反向，形状自动跟随。
 */

/** 源端多边形：M3 Expressive 的 Cookie9Sided（normalized 单位空间）。 */
private val CookiePolygon = MaterialShapes.Cookie9Sided

/** 艺术家头像形状：M3 Expressive 的 Sunny（与列表/详情端的 `clip` 完全同源）。 */
private val AvatarPolygon = MaterialShapes.Sunny

/**
 * 目标端多边形：4 顶点**轴对齐**圆角方形。注意不能用 `RoundedPolygon(numVertices = 4, ...)` ——
 * 那会生成顶点在 0°/90°/180°/270° 的菱形（对角在轴向），显示为旋转 45° 的方块；轴对齐矩形
 * 必须用 `RoundedPolygon.rectangle(width, height, rounding)`（顶点在四角）。
 * `CornerRounding.radius` 是相对多边形整体尺寸的圆角半径，0.08 ≈ 8%（340dp 封面 ≈ 27dp
 * 圆角，视觉上约等于 extraLarge 的 28dp）。如需微调圆润度，只改这一个常量即可。
 */
private val RoundedSquarePolygon = RoundedPolygon.rectangle(
    width = 1f,
    height = 1f,
    rounding = CornerRounding(radius = 0.08f),
).normalized()

/**
 * 每个 nav entry 只创建一份的共享过渡 clip，由 NavHost 的 NavEntryDecorator 提供。
 * 列表行通过下面的 remember* 辅助函数自动读取，避免每行各建一份 Morph / animateFloat / Path。
 * 脱离 NavHost（预览等）时为 null，辅助函数回退为自行创建。
 */
val LocalCoverRowMorphClip = compositionLocalOf<OverlayClip?> { null }
val LocalCoverEditorMorphClip = compositionLocalOf<OverlayClip?> { null }
val LocalCoverCornerMorphClip = compositionLocalOf<OverlayClip?> { null }

/**
 * 艺术家头像（Sunny 形状）的 overlay 裁剪。两端形状相同，只需随动画 bounds 缩放，
 * 没有 progress 概念——但 overlay 里可能叠着未裁剪的过渡桥图片/占位层，缺了它会飞成方形。
 */
val LocalCoverAvatarMorphClip = compositionLocalOf<OverlayClip?> { null }

/**
 * 封面形状渐变的稳态终点 —— 圆角方形（编辑器详情封面、占位等无过渡场景使用）。
 * 即 [Morph] 在 progress=1 处的形状，与过渡终点几何完全一致。
 */
@Composable
fun rememberSettledCoverShape(): Shape {
    val morph = remember { Morph(CookiePolygon, RoundedSquarePolygon) }
    return remember(morph) { MorphShape(morph, 1f) }
}

private class MorphShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = morph.toPath(progress).asComposePath()
        val scaleMatrix = Matrix().apply { scale(size.width, size.height) }
        path.transform(scaleMatrix)
        path.translate(size.center - path.getBounds().center)
        return Outline.Generic(path)
    }
}

/**
 * 封面形状渐变的 overlay 裁剪，传给 `sharedElement(clipInOverlayDuringTransition = ...)`。
 *
 * 用法（两端相同，仅 [settled] 不同）：
 * - 行端（Cookie 稳态）：`settled = 0f`
 * - 编辑器端（圆角方形稳态）：`settled = 1f`
 *
 * 本地（非过渡）渲染请各自保留 `Modifier.clip(本端稳态形状)`，并放在 `sharedElement` 的
 * **外层**（modifier 链中在 sharedElement 之前）——本地裁剪不进 overlay 录制，overlay 由
 * 本 clip 独立裁剪，两者互不干扰（若放在内层，会与 morph 求交削掉过渡形状）。
 */
@Composable
fun rememberCoverMorphOverlayClip(
    transition: Transition<EnterExitState>,
    settled: Float,
): OverlayClip {
    // NavHost 已按 entry 提供时直接复用（一个 entry 一份，而非每行一份）。
    val provided = if (settled == 0f) LocalCoverRowMorphClip.current else LocalCoverEditorMorphClip.current
    if (provided != null) return provided
    val morph = remember { Morph(CookiePolygon, RoundedSquarePolygon) }
    // 复用 Matrix / RectF：pathWriter 每帧调用，不能每帧 new。
    val scaleMatrix = remember { android.graphics.Matrix() }
    val boundsRect = remember { android.graphics.RectF() }
    return rememberMorphOverlayClip(
        transition = transition,
        settled = settled,
        target = 1f - settled,
        label = "coverMorphOverlayClip",
    ) { progress, bounds, _, path ->
        morph.toPath(progress, path)
        fitPathToBounds(path, bounds, scaleMatrix, boundsRect)
    }
}

/**
 * 固定形状的 overlay 裁剪（两端同一形状，无需进度）：每帧按当前动画 bounds 缩放到位。
 * 用于艺术家头像这类"形状不变、尺寸变化"的共享元素——overlay 里的内容并不一定自带裁剪。
 */
@Composable
fun rememberAvatarOverlayClip(): OverlayClip {
    LocalCoverAvatarMorphClip.current?.let { return it }
    // 同一个多边形做 Morph，复用上面的归一化 → bounds 映射。
    val morph = remember { Morph(AvatarPolygon, AvatarPolygon) }
    val scaleMatrix = remember { android.graphics.Matrix() }
    val boundsRect = remember { android.graphics.RectF() }
    val androidPath = remember { android.graphics.Path() }
    val composePath = remember(androidPath) { androidPath.asComposePath() }
    return remember(morph, androidPath, composePath) {
        object : OverlayClip {
            override fun getClipPath(
                sharedContentState: SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path {
                morph.toPath(0f, androidPath)
                fitPathToBounds(androidPath, bounds, scaleMatrix, boundsRect)
                return composePath
            }
        }
    }
}

/** 把归一化（0..1）多边形路径缩放并居中到 overlay 的 [bounds]。 */
private fun fitPathToBounds(
    path: android.graphics.Path,
    bounds: Rect,
    scaleMatrix: android.graphics.Matrix,
    boundsRect: android.graphics.RectF,
) {
    scaleMatrix.setScale(bounds.width, bounds.height)
    path.transform(scaleMatrix)
    path.computeBounds(boundsRect, true)
    path.offset(
        bounds.left + (bounds.width - boundsRect.width()) / 2f - boundsRect.left,
        bounds.top + (bounds.height - boundsRect.height()) / 2f - boundsRect.top,
    )
}

/**
 * 圆角矩形 corner 半径渐变的 overlay 裁剪（专辑网格 12dp ↔ 详情 28dp，`sharedElement` 的
 * `clipInOverlayDuringTransition` 参数）。[bounds] 已是 overlay 坐标系（含 topLeft 偏移），
 * 圆角半径用 [Density] 把 dp 进度换算成 px。
 *
 * @param settledCornerDp 本端稳态圆角（dp）
 * @param targetCornerDp  对端圆角（dp）
 * @param useLocalClip    是否复用 NavEntry 提供的行端 clip；详情端需要反向 28→12，必须关闭。
 */
@Composable
fun rememberCornerMorphOverlayClip(
    transition: Transition<EnterExitState>,
    settledCornerDp: Float,
    targetCornerDp: Float,
    useLocalClip: Boolean = true,
): OverlayClip {
    if (useLocalClip) LocalCoverCornerMorphClip.current?.let { return it }
    val roundRect = remember { android.graphics.RectF() }
    return rememberMorphOverlayClip(
        transition = transition,
        settled = settledCornerDp,
        target = targetCornerDp,
        label = "cornerMorphOverlayClip",
    ) { progress, bounds, density, path ->
        val cornerPx = with(density) { progress.dp.toPx() }
        path.rewind()
        roundRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
        path.addRoundRect(
            roundRect,
            cornerPx,
            cornerPx,
            android.graphics.Path.Direction.CW,
        )
    }
}

/**
 * 通用 overlay 形状渐变裁剪实现：帧精确（框架逐帧调用 getClipPath 并传入当前动画 bounds）、
 * 零分配（复用同一 [android.graphics.Path]，[pathWriter] 原地重写——框架文档明确建议复用 Path）、
 * 仅在真实共享过渡期间生效（overlay 只存在于过渡中）。
 *
 * [pathWriter] 必须把形状写入 [android.graphics.Path]，且最终位于 overlay 坐标系
 * （lookaheadScopeCoordinates 空间，含 bounds.topLeft 偏移）。
 */
@Composable
private fun rememberMorphOverlayClip(
    transition: Transition<EnterExitState>,
    settled: Float,
    target: Float,
    label: String,
    pathWriter: (progress: Float, bounds: Rect, density: Density, path: android.graphics.Path) -> Unit,
): OverlayClip {
    // animateFloat 的 remember 键是 (initialValue, targetValue, spec, converter, label)，不包含
    // transitionSpec/targetValueByState lambda 身份 → 返回的 State 跨重组稳定，可安全捕获。
    val spatialSpec = rememberPageSpatialSpec<Float>()
    val progress = transition.animateFloat(
        transitionSpec = { spatialSpec },
        label = label,
        targetValueByState = { if (it == EnterExitState.Visible) settled else target },
    )
    val androidPath = remember { android.graphics.Path() }
    val composePath = remember { androidPath.asComposePath() }
    return remember {
        object : OverlayClip {
            override fun getClipPath(
                sharedContentState: SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path {
                pathWriter(progress.value, bounds, density, androidPath)
                return composePath
            }
        }
    }
}
