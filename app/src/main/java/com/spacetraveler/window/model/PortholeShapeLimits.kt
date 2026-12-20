package com.spacetraveler.window.model

import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.Shape2D
import kotlin.math.sqrt

/**
 * 单个图元的尺寸下限（米，外接半径）。
 *
 * 0.10 m：直径 0.2 m，是"还能看清窗内星空"的最小量级（设计 §10「尺寸范围 0.2–3.0 m」的下限
 * 按外接尺寸算就是 0.2 m）。比这更小的窗在平板预览里和一个控制点小球分不开。
 */
const val MIN_SHAPE_RADIUS_M = 0.10f

/** 正方形以外的图元沿用旧观察窗宽度 1.2 m 对应的外接半径上限（米）。 */
const val MAX_SHAPE_RADIUS_M = 0.60f

/** 单个正方形的轮廓边长上限（米），旋转不影响边长。 */
const val MAX_SQUARE_SIDE_M = 2.5f

/** 平板滑块和编辑会话共用外接半径上限。正方形的对角线等于外接圆直径。 */
internal fun maxShapeRadiusM(sideCount: Int): Float =
    if (sideCount == 4) MAX_SQUARE_SIDE_M / sqrt(2f) else MAX_SHAPE_RADIUS_M

/**
 * 一扇虚拟舷窗最多几块图元。
 *
 * 6 的依据是**实测代价**，不是手感（2026-11-24 桌面 JVM，`unionPolygons` 单次耗时，
 * 图元半径 0.26 m、沿 x 每块错开 0.18 m）：
 *
 * | 图元 | 边数 | 耗时 |
 * | --- | --- | --- |
 * | 6 块正六边形 | 36 | 0.48 ms |
 * | 6 块圆（96 段） | 576 | **9.94 ms** |
 * | 8 块圆 | 768 | 14.04 ms |
 * | 12 块圆 | 1152 | 25.70 ms |
 * | 16 块圆 | 1536 | 49.37 ms |
 *
 * 编辑期重建按 16 ms 节流（R3 结论），而真机只会更慢（KB：模拟器 / JVM 数字不能当真机预算）。
 * 取 6 给最坏情形（全是圆）留 1.6 倍余量；取 8 已吃掉整个刷新槽，没有余量，12 直接超预算 1.6 倍。
 */
const val MAX_SHAPES_PER_WINDOW = 6

/**
 * 图元的外接半径（米）：以自身重心为圆心、能盖住整个图元的半径。
 *
 * 只用于尺寸上限与"落点夹进墙面"这类**粗粒度**判定，不参与三角化 / 边框生成。
 *
 * @param shape 任意图元
 * @return 正多边形 = 外接圆半径；圆 / 椭圆 = 有效半长轴；凸包 = 顶点到重心的最远距离
 */
fun enclosingRadiusMOf(shape: Shape2D): Float =
    when (shape) {
        is RegularPolygonShape -> shape.circumradiusM
        // 用 effective 而不是 semiMajorM：焦点被拖开后半长轴会跟着长，玩家看到的大小是 effective
        is EllipseShape -> shape.effectiveSemiMajorM
        is HullShape -> {
            val centroid = shape.centroid
            shape.points.maxOf { it.distanceTo(centroid) }
        }
    }

/**
 * 把玩家输入的图元尺寸夹进 [MIN_SHAPE_RADIUS_M] 到 [maxShapeRadiusM] 之间。
 *
 * ## 为什么在领域层夹
 *
 * 平板滑块本来就走不到范围外，但领域层是唯一的**数据入口**：将来的控制点拖拽缩放、
 * 调试通道、以及任何新调用点都会绕开滑块。同一条范围写在两处必然漂移，
 * 所以范围只在这里定义，平板滑块也按同一规则取值。
 *
 * ## 为什么凸包不夹
 *
 * 复制真实窗得到的凸包必须保留原尺寸。手动标点创建的凸包由标点页单独限制。
 *
 * @param shape 要写进记录的图元
 * @return 缩放后的图元；已在范围内或凸包时**原样返回**同一实例
 */
fun clampedToSizeRange(shape: Shape2D): Shape2D {
    if (shape is HullShape) return shape
    val radius = enclosingRadiusMOf(shape)
    val sideCount = (shape as? RegularPolygonShape)?.sideCount ?: 0
    val target = radius.coerceIn(MIN_SHAPE_RADIUS_M, maxShapeRadiusM(sideCount))
    if (target == radius) return shape
    // 等比缩放（支点是自身重心，ADR-0006 D4），形状比例与旋转角不变
    return shape.scaled(target / radius)
}
