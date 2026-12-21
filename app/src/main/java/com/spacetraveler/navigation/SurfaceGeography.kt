package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.PoleGuard
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体表面**当地 ENU 基**：`x = 东`、`y = 北`、`z = 天顶`。
 *
 * ## 与 `surface/SurfaceFrame` 的关系
 *
 * `SurfaceFrame` 已经用同一套规则算过一遍（`east = 参考轴 × up`、`north = up × east`），
 * 但它的入参是"锚点方向 + 天体半径 + 高度"，本类只要**方向**。
 * 两处如果各写一份极区退化保护，迟早会漂成两套北 —— 所以 `SurfaceFrame` 改为委托
 * [SurfaceGeo.enuOf]，这里保留**唯一一份**实现。
 *
 * ## 坐标约定
 *
 * 方向是**天体固定系**（与 `SystemCruiseState` 同一个系：行星全部落在 `y = 0` 平面上）。
 * 极轴取 [SurfaceGeo.POLE_AXIS]（`+Y`），本初子午线取 [SurfaceGeo.PRIME_MERIDIAN]（`+Z`）。
 * 这是**叙事坐标**：项目还没有真实自转轴（词汇表"天体基准姿态"），换真自转轴时只换基，
 * 不动这里的公式。
 *
 * @param up 当地天顶（单位向量，天体固定系）
 * @param east 当地东（单位向量，`参考轴 × up`）
 * @param north 当地北（单位向量，`up × east`）
 */
data class SurfaceEnu(
    val up: DoubleVec3,
    val east: DoubleVec3,
    val north: DoubleVec3,
)

/**
 * 天体表面的**位置读数**：纬度 / 经度 / 当地 ENU。
 *
 * ## 为什么内部不用经纬度、这里又要给
 *
 * `design/landing-and-terrain.md` §4 明确"内部不用 lat/lon"（极点退化、经度在极点无定义），
 * 内部一律用**体固定单位方向**。但调试与录像讲解需要人能读的坐标，
 * 所以经纬度是**导出量**：方向仍是唯一真值，本对象只负责换算。
 *
 * ## 定义（2026-11-18 负责人拍板）
 *
 * | 量 | 定义 | 范围 |
 * | --- | --- | --- |
 * | 纬度 | `asin(d · 极轴)`，极轴 = 天体固定系 `+Y` | `[-90°, +90°]`，北正 |
 * | 经度 | `atan2(d · 东0, d · 本初子午线)`，本初子午线 = `+Z`，东0 = 极轴 × 本初子午线 = `+X` | `[0°, 360°)`，东经为正 |
 * | 东 / 北 / 天顶 | 见 [SurfaceEnu] | 单位向量 |
 *
 * 这与"叙事坐标"口径一致：不是真实自转轴，同一天体同一条方向永远得到同一组读数。
 */
object SurfaceGeo {

    /**
     * 极轴：天体固定系 `+Y`（行星 / 卫星 / 伴生天体的轨道平面法线）。
     *
     * 换真实自转轴时只改这一个常量与 [PRIME_MERIDIAN]，其余公式不动。
     */
    val POLE_AXIS: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0)

    /** 本初子午线方向（天体固定系 `+Z`）：经度在这里是 0°。 */
    val PRIME_MERIDIAN: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0)

    /**
     * 参考轴与天顶的余弦下限：低于它才算"可用参考轴"。
     *
     * **唯一真值在 [PoleGuard.PARALLEL_DOT]**（`cos 1.81° ≈ 0.9995`）；这里保留别名只为
     * 既有调用方与测试仍能读到。极区没有绝对意义上的东，这里只要求存在一组稳定正交基。
     *
     * 2026-11-22 之前 `phaseBasisOf` 用的是 0.97，两处对"极区从哪开始"给出不同答案，
     * 纬度 75.9°–88.2° 的东向不一致（见 [PoleGuard]）。
     */
    const val POLE_GUARD_DOT: Double = PoleGuard.PARALLEL_DOT

    /**
     * 由东 / 北 / 天顶三个方向反推**当地 ENU 基**。
     *
     * 两个输入都先归一化；参考轴退化（与天顶夹角 < 约 1.8°）时按 `+X`、再按 `+Z` 兜底，
     * 所以极点附近也永远返回一组正交基（方向本身没有绝对意义，稳定即可）。
     *
     * @param upDirection 当地天顶（天体固定系；不必单位化）
     * @param referenceAxis 定"东"的参考轴（天体固定系；默认 [POLE_AXIS]）
     * @return ENU 基；[upDirection] 退化（零向量）时返回 `null`
     */
    fun enuOf(upDirection: DoubleVec3, referenceAxis: DoubleVec3 = POLE_AXIS): SurfaceEnu? {
        val up = upDirection.normalized()
        if (up.lengthSquared() < 0.5) return null
        val axis =
            PoleGuard.firstUsableAxis(
                direction = up,
                candidates = listOf(referenceAxis, DoubleVec3(1.0, 0.0, 0.0), DoubleVec3(0.0, 0.0, 1.0)),
            )
        val east = DoubleVec3.cross(axis.normalized(), up).normalized()
        if (east.lengthSquared() < 0.5) return null
        val north = DoubleVec3.cross(up, east).normalized()
        return SurfaceEnu(up = up, east = east, north = north)
    }

    /**
     * 纬度（度，北正）：`asin(d · 极轴)`。
     *
     * @param direction 天体固定系下的单位方向（不必单位化；零向量返回 0）
     * @return `[-90, +90]`
     */
    fun latitudeDegrees(direction: DoubleVec3): Double {
        val unit = direction.normalized()
        if (unit.lengthSquared() < 0.5) return 0.0
        return Math.toDegrees(asin(DoubleVec3.dot(unit, POLE_AXIS).coerceIn(-1.0, 1.0)))
    }

    /**
     * 经度（度，东经为正，`[0, 360)`）：`atan2(d · 东0, d · 本初子午线)`。
     *
     * 极点处 `atan2(0, 0)` 得到 0 —— 与"经度在极点无定义"的口径一致：
     * 读数给出 0，但**不要把它当成有意义的值**（纬度 ±90 时经度任意）。
     *
     * @param direction 天体固定系下的单位方向（不必单位化；零向量返回 0）
     * @return `[0, 360)`
     */
    fun longitudeDegrees(direction: DoubleVec3): Double {
        val unit = direction.normalized()
        if (unit.lengthSquared() < 0.5) return 0.0
        val eastAtPrimeMeridian = DoubleVec3.cross(POLE_AXIS, PRIME_MERIDIAN).normalized()
        val alongEast = DoubleVec3.dot(unit, eastAtPrimeMeridian)
        val alongPrime = DoubleVec3.dot(unit, PRIME_MERIDIAN)
        val degrees = Math.toDegrees(atan2(alongEast, alongPrime))
        return (degrees + 360.0) % 360.0
    }

    /**
     * 一条方向是否可以算经度：纬度接近两极时经度无意义。
     *
     * @param direction 天体固定系下的单位方向
     * @return `true` = 距两极都超过 0.05°（读数可解释）
     */
    fun hasDefinedLongitude(direction: DoubleVec3): Boolean {
        val latitude = latitudeDegrees(direction)
        return abs(latitude) < 89.95
    }

    /**
     * 把方向投到当地 ENU 三轴上（**单位向量**，分量即 `east / north / up` 的余弦）。
     *
     * @param direction 天体固定系下的方向（不必单位化）
     * @param enu 当地 ENU 基
     * @return `(x = 东, y = 北, z = 天顶)`；[direction] 退化时返回零向量
     */
    fun toEnuComponents(direction: DoubleVec3, enu: SurfaceEnu): DoubleVec3 {
        val unit = direction.normalized()
        if (unit.lengthSquared() < 0.5) return DoubleVec3.ZERO
        return DoubleVec3(
            x = DoubleVec3.dot(unit, enu.east),
            y = DoubleVec3.dot(unit, enu.north),
            z = DoubleVec3.dot(unit, enu.up),
        )
    }

    /**
     * 当地 ENU 分量 → 天体固定系方向（[toEnuComponents] 的逆）。
     *
     * 用于"给一个航向 / 俯仰，算出它在天体固定系里指向哪"。
     *
     * @param components `(x = 东, y = 北, z = 天顶)` 的分量（不必单位化）
     * @param enu 当地 ENU 基
     * @return 天体固定系单位方向；[components] 退化时返回零向量
     */
    fun fromEnuComponents(components: DoubleVec3, enu: SurfaceEnu): DoubleVec3 {
        val vector =
            enu.east * components.x + enu.north * components.y + enu.up * components.z
        val unit = vector.normalized()
        return if (unit.lengthSquared() < 0.5) DoubleVec3.ZERO else unit
    }

    /**
     * 由航向 / 俯仰构造一个**水平系方向**（不含翻滚）。
     *
     * 航向 0° = 正北、+90° = 正东；俯仰正 = 抬头。返回的是天体固定系方向，
     * 直接可以交给 [SurfaceAttitude.measure] 或姿态解算。
     *
     * @param headingDegrees 航向（度，0 = 北、顺时针为正）
     * @param pitchDegrees 俯仰（度，正 = 抬头）
     * @param enu 当地 ENU 基
     * @return 天体固定系单位方向
     */
    fun directionOf(headingDegrees: Double, pitchDegrees: Double, enu: SurfaceEnu): DoubleVec3 {
        val heading = Math.toRadians(headingDegrees)
        val pitch = Math.toRadians(pitchDegrees)
        val horizontal = cos(pitch)
        val components =
            DoubleVec3(
                x = horizontal * sin(heading),
                y = horizontal * cos(heading),
                z = sin(pitch),
            )
        return fromEnuComponents(components, enu)
    }
}
