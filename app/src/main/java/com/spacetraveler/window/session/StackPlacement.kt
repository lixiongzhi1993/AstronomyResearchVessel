package com.spacetraveler.window.session

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.Shape2D

/**
 * 叠加图元时沿 `x` 的错开步长（米）。
 *
 * 0.18 m ≈ 默认半径（0.26 m）的 0.7 倍：两块必然重叠（能融合成一片），
 * 但轮廓明显错开（一眼看得出加了一块）。完全重合会让玩家以为"点了没反应"。
 */
const val STACKED_SHAPE_STEP_M = 0.18f

/**
 * 叠加落点距墙边的最小留白（米）。
 *
 * 5 cm：与换墙（`WALL_ANCHOR_MARGIN_M`）、存档恢复（`RESTORE_WALL_SLACK_M`）同一档，
 * 避免刚叠上去的图元就被 D10 判成"重心出墙"。
 */
const val STACKED_SHAPE_WALL_MARGIN_M = 0.05f

/**
 * 夹取后与已有图元重心重合的判据（米）。
 *
 * 1 mm：小于墙面扫描的厘米级抖动，也小于平板最小尺寸档（0.10 m）的一个量级 ——
 * 两个重心相差 1 mm 以内，玩家看不出"多了一块"，等于白点一次。
 */
private const val STACKED_SHAPE_DUPLICATE_EPS_M = 1e-3f

/**
 * 叠加一块图元时的落点（米，当前窗所在墙面的平面坐标）。
 *
 * ## 规则
 *
 * 1. 这是这扇窗的第一块：直接用 [base]（[base] 由组合根给，本来就是墙内的合法落点）；
 * 2. 否则按已有图元数沿 `x` 错开 [STACKED_SHAPE_STEP_M]；
 * 3. 窗吸附在墙上时，把落点**夹**到「整块图元都在墙面矩形内」的范围（四边留
 *    [STACKED_SHAPE_WALL_MARGIN_M]）—— 这就是缺口 #31 的"叠到上限时不越界"：
 *    右移 0.18 m 把图元推出墙时，停在墙内最后一格，而不是让窗的重心跑出墙、变成悬浮；
 * 4. 夹取后如果与已有图元重心重合（墙太窄 / 尺寸太大，已经没地方可放），返回 `null`，
 *    由调用方拒绝并说明原因 —— 否则玩家会看到"点了没反应"；
 * 5. 窗是悬浮的（`host == null`）时**不夹取**：没有墙可判，也就没有"越界"这回事。
 *
 * ## 为什么用外接半径而不是重心
 *
 * 用重心判（只保证窗心在墙内）时，一块 0.6 m 半径的图元可以有一半挂在墙外，
 * 而它仍然算"没越界"—— 与玩家的直觉相反。这里按"整块图元在墙内"夹，
 * 顺带保证并集重心一定在墙内（并集是各图元的子集），D10 的不变式自然成立。
 *
 * @param existingShapes 这扇窗已有的图元（顺序即加入顺序，只用来数个数与查重合）
 * @param base 墙面平面上的默认落点（米）
 * @param enclosingRadiusM 新图元的外接半径（米），见 `enclosingRadiusMOf`
 * @param host 这扇窗当前吸附的墙面；`null` = 悬浮
 * @return 落点；没有合法的落点时返回 `null`
 */
fun stackedShapeCenterM(
    existingShapes: List<Shape2D>,
    base: Point2,
    enclosingRadiusM: Float,
    host: HostPlane?,
): Point2? {
    if (existingShapes.isEmpty()) return base
    val candidate = Point2(base.x + STACKED_SHAPE_STEP_M * existingShapes.size, base.y)
    if (host == null) return candidate

    // 墙面比"两倍留白 + 两倍半径"还窄时夹到 0（墙面中心）：没有更好的解，中心至少是合法点
    val limitX = (host.halfWidthM - enclosingRadiusM - STACKED_SHAPE_WALL_MARGIN_M).coerceAtLeast(0f)
    val limitY = (host.halfHeightM - enclosingRadiusM - STACKED_SHAPE_WALL_MARGIN_M).coerceAtLeast(0f)
    val clamped = Point2(
        x = candidate.x.coerceIn(-limitX, limitX),
        y = candidate.y.coerceIn(-limitY, limitY),
    )
    val duplicated = existingShapes.any { it.centroid.distanceTo(clamped) <= STACKED_SHAPE_DUPLICATE_EPS_M }
    return if (duplicated) null else clamped
}
