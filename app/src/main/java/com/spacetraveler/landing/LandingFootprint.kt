package com.spacetraveler.landing

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 降落区域（**降落足迹**）：三个起落架接地点构成三角形的**外接圆**。
 *
 * ## 为什么是外接圆（负责人 2026-11-19 第 3 条）
 *
 * 飞船落地时只由三个起落架支撑，任何一根落在坑里 / 坡上都会让机身倾覆。
 * 外接圆是"包住这三个点且在任意朝向下都成立"的最小圆，所以它正是"必须整片平整"的范围。
 *
 * ## 数值从哪来（2026-11-24 起全部换成真实米制）
 *
 * 接地点与半径都由 [ShipLandingGear] 给出 —— 那是
 * `starship_v1_rigged.glb` 在 `LandingGear_Deploy` 末帧（t = 2.0 s）的实测结果
 * （脚本：`docs/resources/starship_v1_rigged/tools/measure_landing_pose.py`）。
 *
 * **旧值整条作废**（不要恢复）：
 *
 * | 旧口径 | 为什么错 |
 * | --- | --- |
 * | 模型高 `0.3472`、`5 m ÷ 0.3472 = 14.40` 倍缩放 | 那一对数是 `hull_v1.glb`（非米制）的包围盒；新整机本来就是 17.44 m 的真实尺寸，再乘 14.4 会得到一艘 96 m 的船 |
 * | 足迹半径 `3.333 m` | 由上一条缩放算出；真实值是 **4.022 m** |
 *
 * 现状：三点接地点 `y` 并不共面（前腿比左主腿高 0.230 m），所以"最低点贴地"时
 * 另外两条腿允许悬空（`design/egress.md` §1.4）。足迹半径仍取三点外接圆：
 * 它是"三个支撑点都可能踩到的范围"，与是否共面无关。
 *
 * ## 这个半径怎么用
 *
 * - [radiusM] = 地形评估的采样半径（`LandingSite.assess`）与托盘六边形的地面覆盖半径；
 * - 托盘六边形在**舱内**的显示半径另由 `CockpitTerrainHex.DEFAULT_DISPLAY_RADIUS_M` 给
 *   （0.074 m），与真实半径无关 —— 需求明确"显示面积要画成合适的尺度，不能与地面真实区域相同"。
 */
object LandingFootprint {

    /**
     * 降落足迹半径（米）：三点在 XZ 平面上的外接圆。
     *
     * 实测 `4.022084 m`（直径约 8.04 m、面积约 50.8 m²）。由 [ShipLandingGear.contacts]
     * 现算而不是抄一个常数：改模型只改一处（`ShipLandingGear`），半径自动跟着变。
     */
    val radiusM: Double =
        circumradiusM(
            ShipLandingGear.front.xM,
            ShipLandingGear.front.zM,
            ShipLandingGear.leftMain.xM,
            ShipLandingGear.leftMain.zM,
            ShipLandingGear.rightMain.xM,
            ShipLandingGear.rightMain.zM,
        )

    /**
     * 三点外接圆半径（与输入同单位）。
     *
     * 公式 `R = abc / (4A)`，`A` 为三角形面积。三点共线（退化）时返回 [Double.POSITIVE_INFINITY]：
     * 共线意味着"没有一个包住它们的圆"，调用方据此判定"足迹无意义"而不是拿一个 0 去比。
     *
     * @param ax 点 A 的 x
     * @param az 点 A 的 z
     * @param bx 点 B 的 x
     * @param bz 点 B 的 z
     * @param cx 点 C 的 x
     * @param cz 点 C 的 z
     * @return 外接圆半径；退化时为正无穷
     */
    @Suppress("LongParameterList")
    fun circumradiusM(
        ax: Double,
        az: Double,
        bx: Double,
        bz: Double,
        cx: Double,
        cz: Double,
    ): Double {
        val sideA = distance(bx, bz, cx, cz)
        val sideB = distance(ax, az, cx, cz)
        val sideC = distance(ax, az, bx, bz)
        // 二倍面积（鞋带公式）。除以 2 之后与 `4A` 里的 4 约掉一次，这里保留最直白的写法
        val doubleArea = abs((bx - ax) * (cz - az) - (cx - ax) * (bz - az))
        val area = doubleArea * 0.5
        if (area <= DEGENERATE_AREA_EPSILON) return Double.POSITIVE_INFINITY
        return sideA * sideB * sideC / (4.0 * area)
    }

    /** 两点距离（同单位）。 */
    private fun distance(x1: Double, z1: Double, x2: Double, z2: Double): Double {
        val dx = x2 - x1
        val dz = z2 - z1
        return sqrt(dx * dx + dz * dz)
    }

    /**
     * 面积判零阈值（**米²**，不是旧注释里的"模型单位²"）。
     *
     * 实测三角形面积约 16 m²；取 1e-9 只拦"真的共线"，
     * 不会把任何正常尺寸的足迹判成退化。
     */
    private const val DEGENERATE_AREA_EPSILON = 1e-9
}
