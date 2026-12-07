package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 有环行星的**自转轴倾角**（obliquity）：把环面从「恒贴参考面（= 天球 +Y）」改成
 * 「随真实自转轴倾斜」。
 *
 * ## 为什么需要它（2026-12-06 实测）
 *
 * 改前 `PlanetRings` 给土星 / 天王星的 `RingSystemSpec.pole` 都是 `(0, 1, 0)`，
 * 而飞船的摆位方向（`planet` 指令）落在**参考面内**、与环面法线夹角 90° ⇒
 * 环面与视线共面（**正侧对**），一张零厚度的环面在画面上投影面积 ≈ 0。
 * 模拟器实测：`planet 12 6 0` / `planet 3 6 0` 两档机位，窗内只有行星球面，
 * `PlanetRing-土星` 实体存在（`scene objects` 与日志都读得到）但**一个像素都没有**。
 *
 * 真实土星环面与黄道面夹 26.7°，从行星轨道面看过去自然敞开成一条椭圆环；
 * 天王星近乎躺倒（97.8°），从轨道面看几乎正侧对。这是「环能不能看见」的**物理**来源，
 * 不是取景技巧，所以修在这里（原则 1：模拟先算对）。
 *
 * ## 约定
 *
 * - 角度的参考面 = 天球的赤道面（法线 = 天球 `+Y`），也就是 [RingSystemSpec.pole]
 *   默认值的那个面；本模块返回的 [poleOf] 直接写进 `RingSystemSpec.pole`。
 * - `nodeDegrees` 是倾角方向在参考面内的方位角（从 `+X` 起、绕 `+Y` 为正向）。
 *   真实星历里这个方位由自转轴的赤经给出；本项目的天球 `+X` 是每个星系自己定的，
 *   所以只能用**作者化（authored）的历元**：取 0°，即倾角方向沿天球 `+X`。
 *   结论仍然可断言：法线与参考面法线夹角 = 倾角，单位长度，同输入同输出。
 *
 * ## 数值来源
 *
 * NASA Planetary Fact Sheet（obliquity to orbit，取到 0.01°）：
 * 土星 26.73°、天王星 97.77°。只收录**有环**的两颗 —— 现在只有
 * [PlanetRings.ringSystemOf] 读它，没有环的行星收了也没有读者。
 */
object PlanetObliquity {

    /** 土星自转轴相对轨道面法线的倾角（度），NASA Fact Sheet。环面因此敞开 26.73°。 */
    const val SATURN_OBLIQUITY_DEG = 26.73

    /**
     * 天王星自转轴倾角（度），NASA Fact Sheet。
     *
     * 97.77° > 90° ⇒ 环面几乎与轨道面垂直：从轨道面内看过去**仍然接近正侧对**，
     * 这是天王星真实的样子（它的环是靠掩星发现的），不要为了"好看"把它掰成正面。
     */
    const val URANUS_OBLIQUITY_DEG = 97.77

    /**
     * 一颗行星的自转轴倾角。
     *
     * @param obliquityDegrees 自转轴与参考面法线的夹角（度），0 = 直立、90 = 躺在参考面内
     * @param nodeDegrees 倾角方向在参考面内的方位（度，从 `+X` 起算）
     */
    data class AxialTilt(
        val obliquityDegrees: Double,
        val nodeDegrees: Double,
    )

    /** 作者化历元的方位角：倾角方向沿天球 `+X`（见类注释「约定」）。 */
    private const val AUTHORED_NODE_DEGREES = 0.0

    /** 行星名 → 倾角。查不到 = 无环 / 本项目不表达倾角。 */
    private val tilts: Map<String, AxialTilt> =
        mapOf(
            "土星" to AxialTilt(SATURN_OBLIQUITY_DEG, AUTHORED_NODE_DEGREES),
            "天王星" to AxialTilt(URANUS_OBLIQUITY_DEG, AUTHORED_NODE_DEGREES),
        )

    /**
     * 取某颗行星的倾角。
     *
     * @param planetName 行星中文名（与 `SolarSystem.PLANET_SEEDS` 一致）
     * @return 倾角；没有作者化倾角时 `null`（调用方应保留 `RingSystemSpec` 的默认法线）
     */
    fun tiltOf(planetName: String): AxialTilt? = tilts[planetName]

    /**
     * 取某颗行星的自转轴（= 环面法线），天球系单位向量。
     *
     * @return `null` = 没有倾角数据
     */
    fun poleOf(planetName: String): DoubleVec3? = tiltOf(planetName)?.let { poleOf(it) }

    /**
     * 把倾角换算成环面法线。
     *
     * 做法：法线 = 参考面法线 `+Y` 绕参考面内的 `(cos node, 0, sin node)` 轴转
     * `obliquityDegrees`，展开后的显式形式就是
     * `(sinθ·cosφ, cosθ, sinθ·sinφ)`（θ = 倾角、φ = 方位）。
     * 这样 `arccos(pole.y) = θ` 恒成立，单测直接断言这一条。
     *
     * @param tilt 倾角
     * @return 天球系单位向量（`y = cos θ ≥ −1`；输入是有限值时长度恒为 1）
     */
    fun poleOf(tilt: AxialTilt): DoubleVec3 {
        val theta = Math.toRadians(tilt.obliquityDegrees)
        val phi = Math.toRadians(tilt.nodeDegrees)
        return DoubleVec3(
            sin(theta) * cos(phi),
            cos(theta),
            sin(theta) * sin(phi),
        )
    }
}
