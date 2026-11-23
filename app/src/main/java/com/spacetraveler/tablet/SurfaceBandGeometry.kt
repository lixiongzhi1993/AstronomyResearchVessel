package com.spacetraveler.tablet

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SystemSkyLayout

/**
 * 当前生效的**近域分带几何**：眼到天体的距离、方向、物理半角。
 *
 * ## 为什么单独成文件
 *
 * 它是组合根算出来、分带 / 贴地 / 地表着色器三处共读的一小组只读量；从
 * `PortholeEditorHost`（15 k 行）里搬出来之后，分带判据可以脱离宿主阅读，
 * 也不必为了看一个 `asin` 去翻 15 k 行。
 *
 * ## 球心 → 眼 的方向
 *
 * @param body 天体（星表行）
 * @param planet 行星；与 [moon] 互斥（两者都为 `null` = 中心天体）
 * @param moon 卫星；与 [planet] 互斥（两者都为 `null` = 中心天体）
 * @param radiusAu 天体半径（AU）
 * @param distanceAu 眼到球心的距离（AU）
 * @param centerDirection 眼 → 球心 的单位方向（天体固定系 / 双精度）
 * @param outwardDirectionUnit **球心 → 眼**的单位方向（**天体固定系**，双精度算出来）。
 *   T3 的 `anchorDirection`、`heightM(...)`、`SurfaceGeo.enuOf`、经纬度读数都用它；
 *   它与 `SurfaceContact.sample` 的方向取法（船位 − 球心）**严格同一个**。
 */
internal class SurfaceBandGeometry(
    val body: SkyBody,
    val planet: Planet?,
    /** 卫星；与 [planet] 互斥（两者都为 `null` = 中心天体） */
    val moon: Moon?,
    val radiusAu: Double,
    val distanceAu: Double,
    val centerDirection: DoubleVec3,
    val outwardDirectionUnit: DoubleVec3,
) {

    /**
     * **物理**半角（度）：`asin(R / d)`。
     *
     * 与 `SystemSkyLayout.bodiesOf` 里算显示角径用的是同一个函数，区别只是这里**不截**
     * 到 `MAX_HALF_ANGLE_DEG` —— 判据要的是"天体真的占多大"，不是"能画到多大"。
     */
    val halfAngleDegrees: Double =
        SystemSkyLayout.physicalHalfAngleDegrees(radiusAu, distanceAu).toDouble()
}
