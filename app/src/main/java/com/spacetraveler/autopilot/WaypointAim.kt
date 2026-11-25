package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import kotlin.math.acos

/**
 * 巡航段"瞄准落点"的结果。
 *
 * @param directionUnit 从**天体中心**出发的瞄准方向（单位向量，天体固定系 / 系内局部同基）
 * @param offAxisDegrees 瞄准方向与"船当前所在方向"的夹角（度）；被夹取时等于上限
 * @param clamped `true` = 落点在背面，方向被夹到安全锥内（不会直穿天体）
 */
data class AimDirection(
    val directionUnit: DoubleVec3,
    val offAxisDegrees: Double,
    val clamped: Boolean,
)

/**
 * **巡航段瞄准落点**的纯几何（BUG-0191 的结构性修法）。
 *
 * ## 它解决什么
 *
 * 系内巡航原来瞄准**天体球心**：船从哪一面来，就落在那一面。落点在球背面时，
 * "到达交接"的待对准残差可达 **17 000 km**（实测 `NAV-ALIGN: 待对准=16986.7km`），
 * 之后只能靠地表接近段的横向对准慢慢滑过去 —— 峰值横速 3 400 km/s，整片地面不到 1 秒扫完。
 *
 * 改成瞄准"**落点方向上的接近壳点**"之后，船会从落点正上方穿过接近壳，残差退化成
 * 转向死区与交接时刻的几公里，横向对准段基本不再需要长距离滑动。
 *
 * ## 为什么必须有 80° 安全锥（这不是保守，是几何事实）
 *
 * 设天体半径 `R`、接近壳半径 `S`（`S = R / sin 72.5° ≈ 1.049 R`），船在距离 `d ≫ S` 处，
 * 瞄准点 `P = S·û`，`û` 与船方向的夹角为 θ。航迹是一条直线，它对天体中心的**最近距离**
 * 出现在 `P` 之后（而不是航段中间）当且仅当
 *
 * ```
 * d · cos θ ≥ S      ⇔   θ < 90°（因为 d ≫ S）
 * ```
 *
 * - θ < 90°：航段上"到球心距离"单调下降到 `S`（`P` 处），**不会进入壳内**，安全；
 * - θ > 90°：最近点落在航段中间，距离 ≈ `S·sin θ`。θ = 120° 时只有 `0.91 R`
 *   —— **直线会穿过天体**，只能靠 `SurfaceProximity` 的贴地刷回来救，那不是降落。
 *
 * 所以上限取 [MAX_OFFSET_DEGREES] = 80°（留 10° 余量吸收转向死区与帧间抖动）。
 * 超过 80° 就把瞄准方向沿大圆"拧"回 80°，航迹仍然落在安全区，代价是到达点偏离落点，
 * 由地表接近段的横向对准收尾（比原来从球心出发近得多）。
 *
 * ## 单位与非职责
 *
 * - 输入输出都是单位方向（本项目里天体固定系与系内局部同基，见 `SurfaceGeo` 的 `+Y` 极轴）；
 * - 不做速度、不管档位、不改船位 —— 只回答"朝哪个方向瞄"。
 */
object WaypointAim {

    /**
     * 瞄准方向相对"船当前方向"的最大夹角（度）。
     *
     * 80° 的推导见类注释：`θ < 90°` 才保证直线航迹不进入接近壳；
     * 留 10° 余量给转向死区（1.0°）、帧间位移与浮点误差。
     */
    const val MAX_OFFSET_DEGREES: Double = 80.0

    /**
     * 上限的硬封顶（度）：即使调用方传更大的值也只允到 89°。
     *
     * 90° 以上必然让直线航迹穿进接近壳，无论"留多少余量"都不成立。
     */
    const val SAFE_MAX_OFFSET_DEGREES: Double = 89.0

    /** 判零阈值（方向向量长度平方）：与 `GroundTrackAlign` 同一量级。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /**
     * 算出这一帧该瞄准的方向。
     *
     * @param shipDirectionUnit 天体中心 → 船 的方向（不必单位化）
     * @param targetDirectionUnit 天体中心 → 落点 的方向（不必单位化）
     * @param maxOffsetDegrees 安全锥半角（度），会被夹到 `[0, SAFE_MAX_OFFSET_DEGREES]`
     * @return 瞄准方向；任一输入退化时返回 `null`（调用方退回"瞄球心"）
     */
    fun aimDirectionOf(
        shipDirectionUnit: DoubleVec3,
        targetDirectionUnit: DoubleVec3,
        maxOffsetDegrees: Double = MAX_OFFSET_DEGREES,
    ): AimDirection? {
        val ship = shipDirectionUnit.normalized()
        val target = targetDirectionUnit.normalized()
        if (ship.lengthSquared() < DEGENERATE_EPSILON) return null
        if (target.lengthSquared() < DEGENERATE_EPSILON) return null

        val limit = if (maxOffsetDegrees.isFinite()) {
            maxOffsetDegrees.coerceIn(0.0, SAFE_MAX_OFFSET_DEGREES)
        } else {
            MAX_OFFSET_DEGREES
        }
        val separationDegrees =
            Math.toDegrees(acos(DoubleVec3.dot(ship, target).coerceIn(-1.0, 1.0)))
        if (!separationDegrees.isFinite()) return null
        if (separationDegrees <= limit) {
            return AimDirection(directionUnit = target, offAxisDegrees = separationDegrees, clamped = false)
        }
        // 沿大圆把落点方向朝"船当前方向"拧回来：单位球上一步 = 需要收掉的弧度。
        val clampedDirection =
            GroundTrackAlign.stepToward(
                fromUnit = target,
                toUnit = ship,
                stepM = Math.toRadians(separationDegrees - limit),
                radiusM = 1.0,
            )
        if (clampedDirection.lengthSquared() < DEGENERATE_EPSILON) return null
        return AimDirection(directionUnit = clampedDirection, offAxisDegrees = limit, clamped = true)
    }
}
