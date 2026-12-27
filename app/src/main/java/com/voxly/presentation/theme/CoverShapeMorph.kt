@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.theme

import android.graphics.Matrix as AndroidMatrix
import android.graphics.Path as AndroidPath
import android.graphics.RectF as AndroidRectF
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionScope.OverlayClip
import androidx.compose.animation.SharedTransitionScope.SharedContentState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.voxly.domain.model.CoverShapeSlot
import kotlin.math.min

/**
 * 封面形状的共享过渡裁剪（overlay clip）。
 *
 * 共享元素过渡期间，overlay 渲染的是目标端（进入端）内容的实时快照；框架逐帧调用
 * `OverlayClip.getClipPath` 并传入当前动画中的 bounds。这里按两端页面在设置里选中的
 * [CoverShapeOption] 生成裁剪路径：
 *
 * - 进入端（`Visible`）稳态取**本页**所选形状；
 * - 过渡起点取**对端**页面所选形状；
 * - 两端形状不同时用 [Morph] 随页面级 spatial spring 做形变（`progress 0 = 对端形状`，
 *   `progress 1 = 本端形状`）；`Morph` 不可用时（异常几何）退化为本端/目标页形状静态裁剪；
 * - 两端形状相同则 `Morph(X, X)` 等价于静态形状。
 *
 * 与旧实现一致，本地（非过渡）渲染仍由各页面自己的 `Modifier.clip(本端稳态形状)` 负责，
 * 且 clip 必须放在 `sharedElement` 的**外层**：overlay 由本 OverlayClip 独立裁剪，
 * 内层 clip 会被录制进 overlay 并与之求交削形。
 */

/** 一次 (本端槽位 → 对端槽位) 的 overlay 裁剪条目。 */
private data class CoverOverlayClipEntry(
    val mySlot: CoverShapeSlot,
    val otherSlot: CoverShapeSlot,
    val clip: OverlayClip,
)

/**
 * 当前导航 entry 预先创建好的 overlay 裁剪表。列表页的行数很多，逐行创建 Morph /
 * animateFloat / Path 会随行数线性放大过渡开销，因此每个 entry 在入口处用
 * [ProvideCoverOverlayClip] 建一次，行内用 [rememberCoverShapeOverlayClip] 复用。
 */
private val LocalCoverOverlayClips = compositionLocalOf<List<CoverOverlayClipEntry>> { emptyList() }

/**
 * 为当前页面提供「本页形状 ↔ 对端页面形状」的共享封面 overlay 裁剪。
 *
 * 用法：在导航 entry（或页面根）包一层，[mySlot] 是当前页面自己的形状槽位，
 * [otherSlot] 是共享元素另一端的槽位；page 内所有 `sharedElement` 调用传入相同
 * (mySlot, otherSlot) 即可通过 [rememberCoverShapeOverlayClip] 复用这一个实例。
 * 可嵌套（如艺术家详情页的「头像 ↔ 列表头像」和「歌曲行 ↔ 编辑器」两套）。
 *
 * @param transition 当前 entry 的 `EnterExitState` 过渡；页面不在 NavDisplay 过渡中时为 null，
 *   此时直接渲染内容（页面自身的 [rememberCoverShapeOverlayClip] 会回退为自建实例）。
 */
@Composable
fun ProvideCoverOverlayClip(
    mySlot: CoverShapeSlot,
    otherSlot: CoverShapeSlot,
    transition: Transition<EnterExitState>?,
    content: @Composable () -> Unit,
) {
    if (transition == null) {
        content()
        return
    }
    val outer = LocalCoverOverlayClips.current
    val clip = rememberCoverShapeOverlayClipInternal(transition, mySlot, otherSlot)
    val entries = remember(outer, mySlot, otherSlot, clip) {
        outer + CoverOverlayClipEntry(mySlot, otherSlot, clip)
    }
    CompositionLocalProvider(LocalCoverOverlayClips provides entries, content = content)
}

/**
 * 取当前页面的共享封面 overlay 裁剪：优先复用 [ProvideCoverOverlayClip] 提供的同
 * (mySlot, otherSlot) 实例；未提供（预览、adaptive pane 内嵌编辑器等）时退化为自建一份。
 *
 * @param sheetCutTopY 沉浸式内容面板上沿的 root-Y（px）。传入时跳过预建实例、自建带裁剪的
 *   overlay：overlay 里的封面在面板（含其顶部圆角）以下不绘制——过渡全程封面都位于面板之下，
 *   避免"飞行时封面在最上层、落位后才被面板叠压"的层级翻转。仅当前页面为沉浸式目标端时传入。
 * @param sheetCutCornerRadius 内容面板顶部圆角半径，用于把面板圆角形状从 overlay 中扣掉，
 *   使圆角缺口处仍能看到封面（与落位后的稳态一致）。
 * @param topBarExclusions 顶栏按钮等的 root 坐标区域（px）：从飞行封面路径中扣掉，使顶栏
 *   始终显示在封面之上，而不是落位后才被顶栏压住（按钮是圆形，按内切圆扣除）。
 */
@Composable
fun rememberCoverShapeOverlayClip(
    transition: Transition<EnterExitState>,
    mySlot: CoverShapeSlot,
    otherSlot: CoverShapeSlot,
    sheetCutTopY: State<Float>? = null,
    sheetCutCornerRadius: Dp = 28.dp,
    topBarExclusions: State<List<Rect>>? = null,
): OverlayClip {
    if (sheetCutTopY == null && topBarExclusions == null) {
        val provided = LocalCoverOverlayClips.current.firstOrNull {
            it.mySlot == mySlot && it.otherSlot == otherSlot
        }
        if (provided != null) return provided.clip
    }
    return rememberCoverShapeOverlayClipInternal(
        transition = transition,
        mySlot = mySlot,
        otherSlot = otherSlot,
        sheetCutTopY = sheetCutTopY,
        sheetCutCornerRadius = sheetCutCornerRadius,
        topBarExclusions = topBarExclusions,
    )
}

@Composable
private fun rememberCoverShapeOverlayClipInternal(
    transition: Transition<EnterExitState>,
    mySlot: CoverShapeSlot,
    otherSlot: CoverShapeSlot,
    sheetCutTopY: State<Float>? = null,
    sheetCutCornerRadius: Dp = 28.dp,
    topBarExclusions: State<List<Rect>>? = null,
): OverlayClip {
    val shapes = LocalCoverShapes.current
    // 沉浸式页面在 polygonFor 里解析为直角矩形。任一端是沉浸式时不复刻形状形变：
    // 进入端直接以自己的稳态形状裁剪（编辑器/详情页 → 直角矩形；返回列表 → 列表所选形状）。
    val from = shapes.polygonFor(otherSlot)
    val to = shapes.polygonFor(mySlot)
    val spatialSpec = rememberPageSpatialSpec<Float>()
    val progress = transition.animateFloat(
        transitionSpec = { spatialSpec },
        label = "coverShapeOverlay_${mySlot.name}_${otherSlot.name}",
        targetValueByState = { if (it == EnterExitState.Visible) 1f else 0f },
    )
    // 沉浸式封面不做形状形变：静态使用本端（进入端）形状裁剪。
    val morphingEnabled = !shapes.isImmersive(mySlot) && !shapes.isImmersive(otherSlot)
    // Morph 支持不同顶点数的多边形（内部会自动切分曲线对齐），但仍兜底捕获异常几何。
    val morph = remember(morphingEnabled, from, to) {
        if (morphingEnabled) runCatching { Morph(from, to) }.getOrNull() else null
    }
    val androidPath = remember { AndroidPath() }
    val composePath = remember(androidPath) { androidPath.asComposePath() }
    val scaleMatrix = remember { AndroidMatrix() }
    val boundsRect = remember { AndroidRectF() }
    // 沉浸式目标端的面板裁剪：overlay 画在整页之上的 overlay 层里，这里把面板形状从
    // 封面路径中扣掉，使过渡期间封面也被面板"压住"，而不是落位后才切换层级。
    val sheetMask = remember { AndroidPath() }
    val sheetRect = remember { AndroidRectF() }
    val cornerRadii = remember { FloatArray(8) }
    val exclusionPath = remember { AndroidPath() }
    val sheetWidthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx()
    }
    return remember(
        morph, to, progress, androidPath, composePath, scaleMatrix, boundsRect,
        sheetMask, sheetRect, cornerRadii, sheetCutTopY, sheetCutCornerRadius, sheetWidthPx,
        exclusionPath, topBarExclusions,
    ) {
        object : OverlayClip {
            override fun getClipPath(
                sharedContentState: SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path {
                if (morph != null) {
                    morph.toPath(progress.value, androidPath)
                } else {
                    // 退化路径：直接以本端（目标页）形状裁剪，动画仍只由 bounds 驱动。
                    androidPath.rewind()
                    to.toPath(androidPath)
                }
                fitPathToBounds(androidPath, bounds, scaleMatrix, boundsRect)
                if (sheetCutTopY != null) {
                    val cutTop = sheetCutTopY.value
                    if (cutTop > 0f && !cutTop.isNaN()) {
                        val radiusPx = with(density) { sheetCutCornerRadius.toPx() }
                        cornerRadii[0] = radiusPx
                        cornerRadii[1] = radiusPx
                        cornerRadii[2] = radiusPx
                        cornerRadii[3] = radiusPx
                        cornerRadii[4] = 0f
                        cornerRadii[5] = 0f
                        cornerRadii[6] = 0f
                        cornerRadii[7] = 0f
                        sheetRect.set(0f, cutTop, sheetWidthPx, cutTop + 100000f)
                        sheetMask.rewind()
                        sheetMask.addRoundRect(sheetRect, cornerRadii, AndroidPath.Direction.CW)
                        androidPath.op(sheetMask, AndroidPath.Op.DIFFERENCE)
                    }
                }
                val exclusions = topBarExclusions?.value
                if (!exclusions.isNullOrEmpty()) {
                    for (i in exclusions.indices) {
                        val r = exclusions[i]
                        if (r.width <= 0f || r.height <= 0f) continue
                        exclusionPath.rewind()
                        exclusionPath.addOval(r.left, r.top, r.right, r.bottom, AndroidPath.Direction.CW)
                        androidPath.op(exclusionPath, AndroidPath.Op.DIFFERENCE)
                    }
                }
                return composePath
            }
        }
    }
}

/**
 * 固定圆角矩形的 overlay 裁剪（无形状形变）。用于专辑唱片区（书脊样式）这类不参与
 * 可配置形状的封面端：过渡（pop 回书脊页）时目标端就是这条圆角书脊，直接按圆角矩形裁。
 */
@Composable
fun rememberRoundedRectOverlayClip(cornerRadius: Dp): OverlayClip {
    val androidPath = remember { AndroidPath() }
    val composePath = remember(androidPath) { androidPath.asComposePath() }
    val boundsRect = remember { AndroidRectF() }
    return remember(cornerRadius, androidPath, composePath, boundsRect) {
        object : OverlayClip {
            override fun getClipPath(
                sharedContentState: SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path {
                val radiusPx = with(density) { cornerRadius.toPx() }
                    .coerceAtMost(min(bounds.width, bounds.height) / 2f)
                androidPath.rewind()
                boundsRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
                androidPath.addRoundRect(
                    boundsRect,
                    radiusPx,
                    radiusPx,
                    AndroidPath.Direction.CW,
                )
                return composePath
            }
        }
    }
}

/** 把归一化（0..1）多边形路径缩放并居中到 overlay 的 [bounds]。 */
private fun fitPathToBounds(
    path: AndroidPath,
    bounds: Rect,
    scaleMatrix: AndroidMatrix,
    boundsRect: AndroidRectF,
) {
    scaleMatrix.setScale(bounds.width, bounds.height)
    path.transform(scaleMatrix)
    path.computeBounds(boundsRect, true)
    path.offset(
        bounds.left + (bounds.width - boundsRect.width()) / 2f - boundsRect.left,
        bounds.top + (bounds.height - boundsRect.height()) / 2f - boundsRect.top,
    )
}
