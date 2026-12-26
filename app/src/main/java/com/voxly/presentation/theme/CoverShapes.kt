@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.compositionLocalOf
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import com.voxly.domain.model.CoverShapeSettings
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.domain.model.CoverStyle
import com.voxly.domain.model.CoverStyleSettings

/**
 * `Square` 的圆角半径（相对封面边长的比例）。
 *
 * 0.12：340dp 封面约 41dp 圆角，48dp 小封面约 6dp。
 * 官方 `MaterialShapes.Square` 固定使用 0.3（边长 30%），这里改用自定义圆角方形覆盖。
 */
private const val SQUARE_CORNER_RADIUS = 0.12f

/** 归一化（0..1）的自定义圆角方形；与官方 MaterialShapes 同一坐标口径，可直接参与 Morph。 */
private fun roundedSquarePolygon(): RoundedPolygon = RoundedPolygon.rectangle(
    width = 1f,
    height = 1f,
    rounding = CornerRounding(radius = SQUARE_CORNER_RADIUS),
).normalized()

/** 沉浸式封面用的直角矩形（归一化），不套用任何 Material 形状。 */
private val SharpCoverPolygon: RoundedPolygon = RoundedPolygon.rectangle(
    width = 1f,
    height = 1f,
).normalized()

/**
 * 用户可选的封面形状目录 —— Material Design 3 `MaterialShapes` 的全套 35 个内置形状。
 *
 * [id] 即 `androidx.compose.material3.MaterialShapes` 的属性名，也是持久化到设置里的值；
 * 顺序与官方声明一致。形状多边形是归一化的 [RoundedPolygon]，具体尺寸的 `Shape`
 * 在绘制处用 `polygon.toShape()` 取得（按调用点大小缩放并居中）。
 * 唯一例外是 [Square]：圆角半径按 [SQUARE_CORNER_RADIUS] 自定义，而非官方固定值 0.3。
 */
enum class CoverShapeOption(val id: String, val polygon: RoundedPolygon) {
    Circle("Circle", MaterialShapes.Circle),
    Square("Square", roundedSquarePolygon()),
    Slanted("Slanted", MaterialShapes.Slanted),
    Arch("Arch", MaterialShapes.Arch),
    Fan("Fan", MaterialShapes.Fan),
    Arrow("Arrow", MaterialShapes.Arrow),
    SemiCircle("SemiCircle", MaterialShapes.SemiCircle),
    Oval("Oval", MaterialShapes.Oval),
    Pill("Pill", MaterialShapes.Pill),
    Triangle("Triangle", MaterialShapes.Triangle),
    Diamond("Diamond", MaterialShapes.Diamond),
    ClamShell("ClamShell", MaterialShapes.ClamShell),
    Pentagon("Pentagon", MaterialShapes.Pentagon),
    Gem("Gem", MaterialShapes.Gem),
    Sunny("Sunny", MaterialShapes.Sunny),
    VerySunny("VerySunny", MaterialShapes.VerySunny),
    Cookie4Sided("Cookie4Sided", MaterialShapes.Cookie4Sided),
    Cookie6Sided("Cookie6Sided", MaterialShapes.Cookie6Sided),
    Cookie7Sided("Cookie7Sided", MaterialShapes.Cookie7Sided),
    Cookie9Sided("Cookie9Sided", MaterialShapes.Cookie9Sided),
    Cookie12Sided("Cookie12Sided", MaterialShapes.Cookie12Sided),
    Ghostish("Ghostish", MaterialShapes.Ghostish),
    Clover4Leaf("Clover4Leaf", MaterialShapes.Clover4Leaf),
    Clover8Leaf("Clover8Leaf", MaterialShapes.Clover8Leaf),
    Burst("Burst", MaterialShapes.Burst),
    SoftBurst("SoftBurst", MaterialShapes.SoftBurst),
    Boom("Boom", MaterialShapes.Boom),
    SoftBoom("SoftBoom", MaterialShapes.SoftBoom),
    Flower("Flower", MaterialShapes.Flower),
    Puffy("Puffy", MaterialShapes.Puffy),
    PuffyDiamond("PuffyDiamond", MaterialShapes.PuffyDiamond),
    PixelCircle("PixelCircle", MaterialShapes.PixelCircle),
    PixelTriangle("PixelTriangle", MaterialShapes.PixelTriangle),
    Bun("Bun", MaterialShapes.Bun),
    Heart("Heart", MaterialShapes.Heart),
    ;

    companion object {
        /** 默认形状：Square（圆角方形），对应 [com.voxly.domain.model.DEFAULT_COVER_SHAPE_ID]。 */
        val Default: CoverShapeOption = Square

        private val byId: Map<String, CoverShapeOption> = entries.associateBy { it.id }

        /** 把持久化/传入的 id 解析为形状；未知或空值回退到 [Default]。 */
        fun fromId(id: String?): CoverShapeOption = id?.let(byId::get) ?: Default
    }
}

/**
 * 当前生效的六页封面形状 + 两个页面的封面呈现风格
 * （[com.voxly.domain.model.CoverShapeSettings] / [CoverStyleSettings] 的解析结果）。
 * 由导航根从设置流构造并通过 [LocalCoverShapes] 提供给全部页面。
 */
data class CoverShapes(
    val songList: CoverShapeOption = CoverShapeOption.Default,
    val metadataEditor: CoverShapeOption = CoverShapeOption.Default,
    val albumList: CoverShapeOption = CoverShapeOption.Default,
    val albumDetail: CoverShapeOption = CoverShapeOption.Default,
    val artistList: CoverShapeOption = CoverShapeOption.Default,
    val artistDetail: CoverShapeOption = CoverShapeOption.Default,
    /** 元数据编辑页：形状卡片 or 沉浸式封面 */
    val metadataEditorStyle: CoverStyle = CoverStyle.SHAPED_CARD,
    /** 专辑详情页：形状卡片 or 沉浸式封面 */
    val albumDetailStyle: CoverStyle = CoverStyle.SHAPED_CARD,
) {
    operator fun get(slot: CoverShapeSlot): CoverShapeOption = when (slot) {
        CoverShapeSlot.SONG_LIST -> songList
        CoverShapeSlot.METADATA_EDITOR -> metadataEditor
        CoverShapeSlot.ALBUM_LIST -> albumList
        CoverShapeSlot.ALBUM_DETAIL -> albumDetail
        CoverShapeSlot.ARTIST_LIST -> artistList
        CoverShapeSlot.ARTIST_DETAIL -> artistDetail
    }

    /** 该页是否使用沉浸式封面（通栏贴顶、不套用形状）。 */
    fun isImmersive(slot: CoverShapeSlot): Boolean = when (slot) {
        CoverShapeSlot.METADATA_EDITOR -> metadataEditorStyle == CoverStyle.IMMERSIVE_COVER
        CoverShapeSlot.ALBUM_DETAIL -> albumDetailStyle == CoverStyle.IMMERSIVE_COVER
        else -> false
    }

    /**
     * 该页封面实际使用的多边形：沉浸式页面用直角矩形，其余页面用所选 Material 形状。
     * 既用于稳态裁剪，也用于共享过渡两端（源/目标）的形变起点/终点。
     */
    fun polygonFor(slot: CoverShapeSlot): RoundedPolygon =
        if (isImmersive(slot)) SharpCoverPolygon else this[slot].polygon

    companion object {
        fun from(
            settings: CoverShapeSettings,
            styleSettings: CoverStyleSettings = CoverStyleSettings(),
        ): CoverShapes = CoverShapes(
            songList = CoverShapeOption.fromId(settings.songList),
            metadataEditor = CoverShapeOption.fromId(settings.metadataEditor),
            albumList = CoverShapeOption.fromId(settings.albumList),
            albumDetail = CoverShapeOption.fromId(settings.albumDetail),
            artistList = CoverShapeOption.fromId(settings.artistList),
            artistDetail = CoverShapeOption.fromId(settings.artistDetail),
            metadataEditorStyle = styleSettings.metadataEditor,
            albumDetailStyle = styleSettings.albumDetail,
        )
    }
}

/**
 * 六页封面形状配置。根节点按设置流更新；缺省（预览/测试）即六页都取 [CoverShapeOption.Default]。
 */
val LocalCoverShapes = compositionLocalOf { CoverShapes() }
