package com.spacetraveler.room

import com.spacetraveler.math.Vec3

/**
 * 一块**水平承载面**的种类。
 *
 * 只分地板与天花板：舷窗要装在"玩家脚下"或"玩家头顶"的面上，
 * 中间高度的桌面 / 床面不承载舷窗（那是摆件的地方，见 `asset-sourcing` 的摆放语义）。
 */
enum class HorizontalKind {
    /** 地板：法线朝上（+Y），窗面朝房间内侧。 */
    FLOOR,

    /** 天花板：法线朝下（−Y），窗面朝房间内侧。 */
    CEILING,
}

/**
 * 一块水平承载面（地板 / 天花板），与 [WallPlane] 同构：中心 + 法线 + 面内两轴 + 半宽高。
 *
 * ## 为什么不能复用 [WallPlane]
 *
 * `WallPlane.right` 用的是 `UP × normal`。水平面的法线就是 `±UP`，叉积为零向量，
 * `right` 会退化成 NaN，整套平面坐标（`surfaceU` / `pointAtSurface`）全部失效。
 * 所以水平面必须**显式给面内两轴**。
 *
 * ## 坐标系（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）
 *
 * 平面坐标 `(x, y)` 对应世界坐标
 * `center + rightAxis·x + upAxis·y`，`normal` 指向房间内侧。
 *
 * | 种类 | normal | rightAxis | upAxis | 平面 `+y` 指向 |
 * | --- | --- | --- | --- | --- |
 * | 地板 | `+Y` | `+X` | `−Z` | 玩家正前方 |
 * | 天花板 | `−Y` | `+X` | `+Z` | 玩家身后 |
 *
 * 两行都满足右手系 `right × up = normal`（地板的 `X × (−Z) = +Y`、天花板的 `X × Z = −Y`）。
 * 这是硬约束：`PlaneFrame.rotation` 用这三个基向量直接构旋转矩阵，
 * 不满足右手系会得到一个"镜像"，窗面会被翻到背面。
 *
 * @param kind 地板 / 天花板
 * @param center 面心（米，Stage 坐标）。地板上就是玩家脚下那块地板的中点
 * @param halfWidth 沿 [rightAxis] 的半宽（米）
 * @param halfHeight 沿 [upAxis] 的半高（米）
 * @param semantics 来源标签（日志用，例如 `FLOOR(mesh)`）
 */
data class HorizontalSurface(
    val kind: HorizontalKind,
    val center: Vec3,
    val halfWidth: Float,
    val halfHeight: Float,
    val semantics: String,
) {
    /** 面法线（单位向量，指向房间内侧）。地板 `+Y`，天花板 `−Y`。 */
    val normal: Vec3
        get() = if (kind == HorizontalKind.FLOOR) Vec3(0f, 1f, 0f) else Vec3(0f, -1f, 0f)

    /** 面内水平轴（单位向量，恒 `+X`）。选 `+X` 是因为它与玩家的左右方向一致，形状不容易转歪。 */
    val rightAxis: Vec3
        get() = Vec3(1f, 0f, 0f)

    /**
     * 面内另一条轴（单位向量）。
     *
     * 地板取 `−Z` 让平面 `+y` 指向玩家正前方（形状的"下方"落在玩家这一侧，抬头看是正的）；
     * 天花板必须取 `+Z`，否则 `right × up = −normal`，旋转矩阵会变成镜像。
     */
    val upAxis: Vec3
        get() = if (kind == HorizontalKind.FLOOR) Vec3(0f, 0f, -1f) else Vec3(0f, 0f, 1f)

    /** 面内水平位置是否落在面上（米，平面坐标）。舷窗窗心超出它就压到面外了。 */
    fun contains(x: Float, y: Float): Boolean =
        x >= -halfWidth && x <= halfWidth && y >= -halfHeight && y <= halfHeight

    /**
     * 世界坐标里的水平位置是否落在面内（米，Stage 坐标）。
     *
     * 用于挑"玩家脚下那块地板 / 头顶那块天花板"：把点投到面内两轴上再比半宽半高，
     * 不直接比 `x`/`z`，这样以后换成斜着的面也仍然成立。
     */
    fun containsWorldXZ(x: Float, z: Float): Boolean {
        val delta = Vec3(x - center.x, 0f, z - center.z)
        return contains(Vec3.dot(delta, rightAxis), Vec3.dot(delta, upAxis))
    }

    companion object {

        /**
         * 由一组落在同一水平面上的顶点求包围盒，构造承载面。
         *
         * 只取 `(x, z)` 包围盒与 `y` 均值：水平面本来就是平的，包围盒会略微高估可用面积，
         * 但舷窗只需要判断"放不放得下"，不需要多边形并集（与 `RoomScan` 的取舍一致）。
         *
         * @param points 世界坐标顶点（米）；少于 3 个或包围盒退化时返回 null
         */
        fun of(kind: HorizontalKind, points: Array<Vec3>, semantics: String): HorizontalSurface? {
            if (points.size < 3) return null
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE
            var maxZ = -Float.MAX_VALUE
            var ySum = 0f
            points.forEach { point ->
                minX = minOf(minX, point.x)
                maxX = maxOf(maxX, point.x)
                minZ = minOf(minZ, point.z)
                maxZ = maxOf(maxZ, point.z)
                ySum += point.y
            }
            if (minX >= maxX || minZ >= maxZ) return null
            val center = Vec3((minX + maxX) / 2f, ySum / points.size, (minZ + maxZ) / 2f)
            // 半高按"面内 y 轴"量：地板取 −Z，天花板取 +Z，两者跨度都是 z 方向的一半
            return HorizontalSurface(
                kind = kind,
                center = center,
                halfWidth = (maxX - minX) / 2f,
                halfHeight = (maxZ - minZ) / 2f,
                semantics = semantics,
            )
        }
    }
}
