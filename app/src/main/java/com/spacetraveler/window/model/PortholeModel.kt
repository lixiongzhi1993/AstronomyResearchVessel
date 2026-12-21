package com.spacetraveler.window.model

import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.Shape2D
import kotlin.math.abs

/**
 * 墙面平面的标识。
 *
 * 由平台适配层在吸附时生成（同一次房间扫描里、同一面墙 → 同一个值），
 * 二维几何层只把它当作不透明的键使用。**融合要求整组舷窗的 `planeId` 相同**
 * （ADR-0006 D9：必须共面才能做二维并集）。
 *
 * @param value 适配层用"法线 + 平面偏移"量化得到的稳定哈希
 */
data class PlaneId(val value: Long)

/**
 * 舷窗当前吸附的那面墙（纯数据，不含 SDK 类型）。
 *
 * ## 坐标约定
 *
 * [planeId] 对应的平面坐标系**以墙面中心为原点**：`x` 沿墙面水平向右、`y` 沿墙面竖直向上，单位米。
 * 舷窗所有形状的坐标都在这个坐标系里，所以"轮廓重心有没有出墙"可以直接比矩形边界。
 *
 * @param planeId 平面标识
 * @param halfWidthM 墙面沿水平方向的半宽（米）
 * @param halfHeightM 墙面沿竖直方向的半高（米）
 */
data class HostPlane(
    val planeId: PlaneId,
    val halfWidthM: Float,
    val halfHeightM: Float,
    val spatialFrame: com.spacetraveler.window.render.PlaneFrame? = null,
    /** 存档中已贴墙窗的原墙坐标系。离墙窗仍只使用 spatialFrame。 */
    val mountedFrame: com.spacetraveler.window.render.PlaneFrame? = null,
) {
    /**
     * 平面上的点是否落在这面墙的矩形范围内。
     *
     * 用于 ADR-0006 D10：融合后新轮廓的重心若不在墙内，舷窗降级为"脱离墙面"。
     */
    fun contains(point: Point2): Boolean =
        abs(point.x) <= halfWidthM && abs(point.y) <= halfHeightM
}

/**
 * 边框粗细档（ADR-0006 D5）。
 *
 * 三档而不是任意数值：粗细与颜色是两个**独立**维度（3 × 4，不是 12 个组合），
 * 换粗细不改颜色、换颜色不改粗细。
 *
 * @param bandWidthM 边框带宽度（米），从轮廓向外量
 */
enum class FrameThickness(val bandWidthM: Float) {
    /** 4 cm：最细，适合小窗。 */
    THIN(0.04f),

    /** 7 cm：默认档，与旧矩形窗框的 6 cm 接近。 */
    MEDIUM(0.07f),

    /** 11 cm：最粗，远看也认得出窗框。 */
    THICK(0.11f),
}

/**
 * 边框颜色（ADR-0006 D5）。
 *
 * 具体色值由渲染层映射，模型层不持有 ARGB：换配色方案只改渲染层，不动数据。
 */
enum class FrameColor {
    RED,
    BLACK,
    BLUE,
    WHITE, GOLD, SILVER, WALNUT, OAK, CERAMIC, COPPER,
}

/**
 * 边框样式 = 粗细 × 颜色。
 *
 * @param thickness 粗细档
 * @param color 颜色
 */
data class PortholeStyle(
    val thickness: FrameThickness = FrameThickness.MEDIUM,
    val color: FrameColor = FrameColor.BLACK,
    val profile: FrameProfile = FrameProfile.RECTANGLE,
)

enum class FrameProfile(val label: String) {
    RECTANGLE("矩形"), ROUNDED("圆角矩形"), TRAPEZOID("等腰梯形"), TRIANGLE("三角形"),
}

/**
 * 舷窗状态（ADR-0006 D6）。
 *
 * 虚拟舷窗有两级：编辑中 → 图形确定（仍虚拟）；再"融合保存"才变成真实舷窗。
 */
enum class PortholeState {
    /** 编辑中：半透明占位，可改形状；取消保存即消失。 */
    EDITING,

    /** 图形已确定：仍是虚拟（不渲染星空），可取消确定回到编辑，也可融合保存。 */
    CONFIRMED,

    /** 真实舷窗：只剩外轮廓，渲染星空，不可再改形状。 */
    REAL,
}

/**
 * 一扇舷窗的逻辑状态（不含任何 SDK 类型，可脱离模拟器单测）。
 *
 * - 虚拟（[PortholeState.EDITING] / [PortholeState.CONFIRMED]）用 [shapes] 表达形状，
 *   可以多个图元叠放，**保持各自形状**；
 * - 真实（[PortholeState.REAL]）只用 [outline] 表达形状，原本怎么拼的已经丢失。
 *
 * @param id 稳定标识，由 `PortholeRegistry` 分配
 * @param state 当前状态
 * @param shapes 虚拟舷窗的图元列表（真实舷窗为空）
 * @param outline 真实舷窗的外轮廓（虚拟舷窗为空）
 * @param style 边框样式
 * @param host 当前吸附的墙面；`null` = 悬浮或已脱离墙面（此时不能参与融合）
 * @param anchor 轮廓面积重心在[平面坐标][HostPlane]里的位置（米）
 * @param autoInstalled 是否是**程序自动铺**的窗（默认整墙观察窗 / 后舷窗），而不是玩家画的。
 *   只有它为 `true` 时，"放不进当前墙面"的自愈才允许**丢弃并按当前墙重铺**（2026-12-10 真机拍板）：
 *   玩家自己画 / 融合的窗形状不可被程序改写，房间缩小后宁可保持悬浮。
 */
data class PortholeRecord(
    val id: Long,
    val state: PortholeState,
    val shapes: List<Shape2D>,
    val outline: List<Point2>,
    val style: PortholeStyle,
    val host: HostPlane?,
    val anchor: Point2,
    val autoInstalled: Boolean = false,
) {
    /** 是否是虚拟舷窗（编辑中或已确定）。 */
    val isVirtual: Boolean
        get() = state != PortholeState.REAL

    /** 空中编辑平面也有 host，仅用于定位，不属于房间墙面。 */
    val isAttachedToWall: Boolean
        get() = host != null && host.spatialFrame == null
}
