package com.spacetraveler.room.occlusion

/**
 * 一块**可以托住物体的水平面**的世界俯视矩形 + 顶面高度（米，Stage 坐标）。
 *
 * 来源是空间网格锚点的世界包围盒（家具：床 / 桌 / 柜 / 沙发）。为什么不用
 * `RoomScan.horizontalSurfaces`：那张表只有**地板与天花板**两种 kind，
 * 床面、桌面都不在里面 —— 而"仪表台看起来放在床上"要的正是床面高度。
 *
 * @param minXM 矩形在 Stage X 上的最小边
 * @param maxXM 矩形在 Stage X 上的最大边
 * @param minZM 矩形在 Stage Z 上的最小边
 * @param maxZM 矩形在 Stage Z 上的最大边
 * @param topYM 顶面高度（米，Stage 坐标）
 * @param label 语义名（日志用；`null` = 未知）
 */
data class SupportSlab(
    val minXM: Float,
    val maxXM: Float,
    val minZM: Float,
    val maxZM: Float,
    val topYM: Float,
    val label: String?,
) {

    /** 俯视面积（平方米）：退化矩形（一条边为 0）返回 0。 */
    val areaM2: Float
        get() = (maxXM - minXM).coerceAtLeast(0f) * (maxZM - minZM).coerceAtLeast(0f)

    /**
     * 与给定俯视矩形在 XZ 上的重叠面积（平方米）。
     *
     * @param otherMinXM 目标矩形 X 最小边
     * @param otherMaxXM 目标矩形 X 最大边
     * @param otherMinZM 目标矩形 Z 最小边
     * @param otherMaxZM 目标矩形 Z 最大边
     */
    fun overlapAreaM2(otherMinXM: Float, otherMaxXM: Float, otherMinZM: Float, otherMaxZM: Float): Float {
        val width = minOf(maxXM, otherMaxXM) - maxOf(minXM, otherMinXM)
        val depth = minOf(maxZM, otherMaxZM) - maxOf(minZM, otherMinZM)
        if (width <= 0f || depth <= 0f) return 0f
        return width * depth
    }
}
