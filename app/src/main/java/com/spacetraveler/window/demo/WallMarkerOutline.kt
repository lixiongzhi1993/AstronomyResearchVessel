package com.spacetraveler.window.demo

import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2

/**
 * 「标点几何整墙窗」的**采样规则**（纯 Kotlin，不碰 SDK，可脱离模拟器单测）。
 *
 * ## 什么是"标点几何"
 *
 * 玩家在平板里画窗时，一档做法是**打若干个点**，取最外层的连线成窗（ADR-0006 D3
 * 的 [HullShape]）。这座船默认那扇"覆盖一整面墙"的窗也用同一套规则生成：
 * 在墙面范围内按网格撒点 → 丢掉落在没有墙皮处的点 → 取凸包。
 *
 * 所以它不是"写死一个矩形"，而是**由墙的实际可用形状决定的多边形**：
 * 墙面缺一角（门洞、立柱、被家具打断）时，那个角上的点会被丢掉，
 * 凸包自然斜切过去 —— 窗不会盖到不存在的墙皮上。
 *
 * ## 为什么只做凸包
 *
 * 全部图元都被限定为凸的（ADR-0006 D3）：凸包不存在自交、等宽偏移与三角化都有简单算法。
 * 代价是**凹进去的缺口会被凸包填平** —— 一面墙中间有个小凹角时，窗仍然会盖住它。
 * 这是刻意接受的：真实房间的缺口（门洞）通常直接通到墙边，凸包本来就会切开。
 *
 * ## 内缩
 *
 * 采样范围先按 `edgeInsetM` 内缩：边框带是**从轮廓向外**画的，轮廓贴着墙边时
 * 有一半边框会伸到墙外，斜视角下能看到"边框切进墙里"。内缩量 = 墙边留白 + 边框带宽，
 * 由调用方算好传进来。
 */

/**
 * 在墙面矩形范围内撒点并挑出"确有墙皮"的那些。
 *
 * @param halfWidthM 墙面半宽（米，平面局部坐标）
 * @param halfHeightM 墙面半高（米）
 * @param edgeInsetM 四周内缩量（米）= 墙边留白 + 边框带宽；必须 > 0
 * @param patches 墙面真实网格补丁（坐标相对墙心，与平面坐标同源）；
 *   空列表表示"平面检测来源，整面都算有墙皮"
 * @return 保留下来的采样点（平面局部坐标，米）。太少（< 3）或墙太小可能返回空列表，
 *   调用方据此放弃开窗，不要强行造形状
 */
fun markedWallSamplePoints(
    halfWidthM: Float,
    halfHeightM: Float,
    edgeInsetM: Float,
    patches: List<WallPatch> = emptyList(),
): List<Point2> {
    val usableWidthM = halfWidthM - edgeInsetM
    val usableHeightM = halfHeightM - edgeInsetM
    if (usableWidthM <= 0f || usableHeightM <= 0f) return emptyList()

    val points = ArrayList<Point2>(MARKER_COLUMNS * MARKER_ROWS)
    for (row in 0 until MARKER_ROWS) {
        // (rows - 1) 段等分：首尾都取到，保证四个角一定在候选点里
        val v = -usableHeightM + 2f * usableHeightM * row / (MARKER_ROWS - 1)
        for (column in 0 until MARKER_COLUMNS) {
            val u = -usableWidthM + 2f * usableWidthM * column / (MARKER_COLUMNS - 1)
            if (patches.isEmpty() || patches.any { it.contains(u, v, PATCH_COVERAGE_MARGIN_M) }) {
                points += Point2(u, v)
            }
        }
    }
    return points
}

/**
 * 由采样点直接得到整墙窗轮廓（逆时针）；点数不足时返回 `null`。
 *
 * 返回的是 `HullShape` 的顶点表，可以直接写进 `PortholeRecord.outline`。
 *
 * @param points [markedWallSamplePoints] 的结果
 */
fun markedWallOutline(points: List<Point2>): List<Point2> =
    HullShape.fromPoints(points)?.outlinePolygon().orEmpty()

/**
 * 沿墙面水平方向的采样列数。
 *
 * 7 列：奇数保证中间那一列正好落在 `u = 0`（玩家正前方），
 * 墙面被切成"左半有墙皮、右半是门洞"时，边界点刚好落在门洞边缘附近。
 * 再多只会让凸包多几个共线点，被 [HullShape] 直接丢掉。
 */
private const val MARKER_COLUMNS = 7

/**
 * 沿墙面竖直方向的采样行数。
 *
 * 5 行：同上，中间一行在 `v = 0`。行数比列数少，因为墙面通常"宽而矮"，
 * 水平方向的形状变化更值得采样。
 */
private const val MARKER_ROWS = 5

/**
 * 判断采样点是否压在墙皮上时允许的缝（米）。
 *
 * 2 cm：网格补丁之间本来就留缝（三角面拼出来的），边缘还有厘米级误差。
 * 取 0 会让靠边的一整列点都被判为"没有墙皮"，窗会莫名其妙缩一圈。
 */
private const val PATCH_COVERAGE_MARGIN_M = 0.02f
