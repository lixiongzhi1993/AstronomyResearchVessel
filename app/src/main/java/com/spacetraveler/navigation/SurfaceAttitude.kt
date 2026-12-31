package com.spacetraveler.navigation

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体表面上的**船体姿态读数**（相对当地地平线）。
 *
 * | 量 | 定义 | 符号 |
 * | --- | --- | --- |
 * | 航向 `heading` | 船头水平投影相对**当地北**的夹角 | 0 = 北、`+90°` = 东（顺时针） |
 * | 俯仰 `pitch` | 船头相对当地地平线的仰角 | 正 = 抬头 |
 * | 翻滚 `roll` | 船体右翼绕**船头轴**相对水平面的倾角 | 正 = 右滚（右翼向下），与 `FlightState.rollRateRadPerSecond` 同号 |
 *
 * ## 为什么不在 `FlightQuat` 上直接加欧拉角反解
 *
 * `FlightQuat` 只有"船体 → 天球"一层，没有"当地地平线"的概念；仰角 / 滚转**必须**相对
 * 一个具体的 ENU 基才有意义。把反解放进四元数会让"用哪个北"藏进调用处，
 * 而本项目已经踩过一次"两套北"的坑（`SurfaceFrame` 与 `GroundSkyOrientation`）。
 * 所以：ENU 基由 [SurfaceGeo] 唯一提供，本对象只做投影。
 *
 * @param headingDegrees 航向（度，`[0, 360)`；`|pitch|` 接近 90° 时无定义，返回 0）
 * @param pitchDegrees 俯仰（度，`[-90, +90]`）
 * @param rollDegrees 翻滚（度，`(-180, +180]`；`|pitch|` 接近 90° 时无定义，返回 0）
 * @param degenerate `true` = 船头几乎垂直于地平线，航向 / 翻滚没有唯一解
 */
data class SurfaceAttitudeReadout(
    val headingDegrees: Double,
    val pitchDegrees: Double,
    val rollDegrees: Double,
    val degenerate: Boolean,
) {
    /** 一行读数（调试 / 日志用，固定小数位便于 grep）。 */
    fun describe(): String =
        if (degenerate) {
            "航向=— 俯仰=${"%.2f".format(java.util.Locale.US, pitchDegrees)}° 翻滚=—（船头近垂直，航向不唯一）"
        } else {
            String.format(
                java.util.Locale.US,
                "航向=%.2f° 俯仰=%.2f° 翻滚=%.2f°",
                headingDegrees,
                pitchDegrees,
                rollDegrees,
            )
        }
}

/**
 * 船体三轴在**天体固定系**里的方向。
 *
 * 与 `FlightQuat` 的船体约定一致：`+X` 右、`+Y` 上、`-Z` 前（所以这里单独存 `forward`）。
 *
 * @param forward 船头（单位向量，天体固定系）
 * @param right 船体右（单位向量，天体固定系）
 * @param up 船体上（单位向量，天体固定系）
 */
data class ShipBasisInBody(
    val forward: DoubleVec3,
    val right: DoubleVec3,
    val up: DoubleVec3,
)

/**
 * 天体表面姿态的**读数与解算**（纯函数）。
 *
 * ## 两个方向
 *
 * - [measure]：给三轴与 ENU，读出航向 / 俯仰 / 翻滚（"现在朝哪"）。
 * - [basisOf]：给航向 / 俯仰 / 翻滚与 ENU，解出三轴（"要它朝哪"）。
 *
 * 两者互为逆（在被 `|pitch| = 90°` 排除的区域里），由 JVM 用例锁住。
 *
 * ## 为什么姿态要走"三轴"而不是只给一个船头方向
 *
 * 船头方向只定 2 个自由度；翻滚必须靠船体 +X（右翼）才能读出来。
 * 只拿船头做 `FlightQuat.facing` 会强行把滚转归零，"横着停在地面"就验不到。
 */
object SurfaceAttitude {

    /** 保留当地航向。直接向统一的水平四元数插值会连同偏航一起消除。 */
    fun levelStep(current: FlightQuat, up: DoubleVec3, fraction: Float): FlightQuat {
        if (!fraction.isFinite() || fraction <= 0f) return current
        val enu = SurfaceGeo.enuOf(up) ?: return current
        fun Vec3.vector() = DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())
        val right = current.rotate(Vec3.RIGHT).vector()
        val readout = measure(current.rotate(Vec3.FORWARD).vector(), right, enu)
        if (readout.degenerate) {
            // 正竖直时船头的水平投影为零，改由机翼确定摆平方向。
            val horizontal = enu.up.cross(right).normalized()
            if (horizontal.lengthSquared() < 0.5) return current
            return FlightQuat.slerp(current, FlightQuat.facing(horizontal.toVec3(), enu.up.toVec3()), fraction.coerceAtMost(1f))
        }
        val keep = 1.0 - fraction.coerceAtMost(1f)
        val basis = basisOf(readout.headingDegrees, readout.pitchDegrees * keep, readout.rollDegrees * keep, enu)
        return toShipAttitude(basis) ?: current
    }


    /**
     * 读出**当前姿态**相对当地地平线的航向 / 俯仰 / 翻滚。
     *
     * @param forward 船头（天体固定系；不必单位化）
     * @param right 船体右翼（天体固定系；不必单位化）
     * @param enu 当地 ENU 基（[SurfaceGeo.enuOf] 给出）
     * @return 读数；任一输入退化时 `degenerate = true`
     */
    fun measure(forward: DoubleVec3, right: DoubleVec3, enu: SurfaceEnu): SurfaceAttitudeReadout {
        val f = forward.normalized()
        if (f.lengthSquared() < 0.5) return SurfaceAttitudeReadout(0.0, 0.0, 0.0, degenerate = true)
        val pitch = asin(DoubleVec3.dot(f, enu.up).coerceIn(-1.0, 1.0))
        val pitchDegrees = Math.toDegrees(pitch)
        // 水平投影：俯仰接近 ±90° 时长度趋于 0，航向没有唯一解
        val horizontal = f - enu.up * DoubleVec3.dot(f, enu.up)
        if (horizontal.length() < 1e-6) {
            return SurfaceAttitudeReadout(0.0, pitchDegrees, 0.0, degenerate = true)
        }
        val heading =
            Math.toDegrees(
                atan2(
                    DoubleVec3.dot(horizontal, enu.east),
                    DoubleVec3.dot(horizontal, enu.north),
                ),
            )
        val levelRight = DoubleVec3.cross(f, enu.up).normalized()
        if (levelRight.lengthSquared() < 0.5) {
            return SurfaceAttitudeReadout(0.0, pitchDegrees, 0.0, degenerate = true)
        }
        // "水平上"不是天顶：它必须垂直于**船头**，否则俯仰非零时读出的滚转会被俯仰吃掉
        // （实测 h=0 p=-60 r=-75 会读成 -61.8°）。这与 basisOf 的 levelUp 是同一个向量，
        // 两条式子的互逆性由 JVM 用例锁住。
        val levelUp = DoubleVec3.cross(levelRight, f).normalized()
        // 右翼投影到"垂直于船头"的平面上，再与水平右比较；右滚（右翼向下）为正
        val rightPerpendicular =
            (right.normalized() - f * DoubleVec3.dot(right.normalized(), f)).normalized()
        if (rightPerpendicular.lengthSquared() < 0.5) {
            return SurfaceAttitudeReadout(
                headingDegrees = (heading + 360.0) % 360.0,
                pitchDegrees = pitchDegrees,
                rollDegrees = 0.0,
                degenerate = true,
            )
        }
        val roll =
            Math.toDegrees(
                atan2(
                    -DoubleVec3.dot(rightPerpendicular, levelUp),
                    DoubleVec3.dot(rightPerpendicular, levelRight),
                ),
            )
        return SurfaceAttitudeReadout(
            headingDegrees = (heading + 360.0) % 360.0,
            pitchDegrees = pitchDegrees,
            rollDegrees = roll,
            degenerate = false,
        )
    }

    /**
     * 由航向 / 俯仰 / 翻滚**解出**船体三轴（天体固定系）。
     *
     * 解算顺序（与 [measure] 严格互逆）：
     * 1. 船头 = 航向 × 俯仰（不含翻滚）；
     * 2. 水平右 = `船头 × 天顶`；
     * 3. 右翼 = 水平右绕船头转 `roll`（正 = 右翼向下）；
     * 4. 船体上 = `右翼 × 船头`。
     *
     * @param headingDegrees 航向（度，0 = 北、顺时针为正）
     * @param pitchDegrees 俯仰（度，正 = 抬头；绝对值 ≥ 90 会被夹到 89.99）
     * @param rollDegrees 翻滚（度，正 = 右滚）
     * @param enu 当地 ENU 基
     * @return 三轴（单位向量）；输入退化时返回全零，调用方应拒绝执行
     */
    fun basisOf(
        headingDegrees: Double,
        pitchDegrees: Double,
        rollDegrees: Double,
        enu: SurfaceEnu,
    ): ShipBasisInBody {
        // 夹到 ±89.99°：恰好 ±90° 时"水平右"退化，航向失去意义（与 measure 的口径一致）
        val clampedPitchDegrees = pitchDegrees.coerceIn(-89.99, 89.99)
        val forward = SurfaceGeo.directionOf(headingDegrees, clampedPitchDegrees, enu)
        if (forward.lengthSquared() < 0.5) return ShipBasisInBody(DoubleVec3.ZERO, DoubleVec3.ZERO, DoubleVec3.ZERO)
        val levelRight = DoubleVec3.cross(forward, enu.up).normalized()
        val safeLevelRight =
            if (levelRight.lengthSquared() < 0.5) enu.east else levelRight
        val levelUp = DoubleVec3.cross(safeLevelRight, forward).normalized()
        val roll = Math.toRadians(rollDegrees)
        val right =
            (safeLevelRight * cos(roll) - levelUp * sin(roll)).normalized()
        val up = DoubleVec3.cross(right, forward).normalized()
        return ShipBasisInBody(forward = forward, right = right, up = up)
    }

    /**
     * 把天体固定系的三轴折成**船体 → 天体**的姿态 `A`。
     *
     * 与 `FlightQuat.facing` 的列向量约定一致：`xAxis = 右`、`yAxis = 上`、`zAxis = −前`。
     *
     * ## 为什么**不**经过 `SystemSkyFromCruise`（BUG-0148 第 3 次复现，2026-11-22）
     *
     * 旧实现把三轴先送进 `SystemSkyFromCruise.stageDirectionOf(dir, starStageDirection)`。
     * 那是「**系内局部**（+Z 指向主星）→ 天球」的映射，不是「天体固定系 → 天球」——
     * 两者相差一个以主星方向为轴的任意旋转 `M`。而贴地世界的摆放契约是
     * `R = A⁻¹`（`FlightState.skyRotation`，地形块 / 星穹 / 太阳盘都只乘 `R`），
     * 且这些几何的顶点在**天体固定系**里（`SurfaceFrame` 的 east/north/up）。
     * 于是旧实现写进去的是 `R = basis⁻¹·M⁻¹`，`R·当地天顶` 被 `M⁻¹` 多转一层：
     * 2026-11-22 模拟器实测 `surface attitude 0 0 0`（摆平）后
     * `T3-DIAG 地法线Stage=(-0.00,-0.69,-0.72)` —— 画面上下颠倒、地面在头顶。
     *
     * 正确关系：`A` 本身就是「船体 → 天体固定系」，`R = A⁻¹` 就是「天体固定系 → Stage」。
     * 判据（可断言）：`A⁻¹·当地天顶 = (0, 1, 0)`（摆平时），见
     * `SurfaceAttitudeTest.摆平姿态必须把当地天顶送到Stage正上方`。
     *
     * @param basis 三轴（天体固定系；`[basisOf]` 给出）
     * @return 姿态 `A`（船体 → 天体固定系）；[basis] 退化时返回 `null`
     */
    fun toShipAttitude(basis: ShipBasisInBody): FlightQuat? {
        if (basis.forward.lengthSquared() < 0.5) return null
        return FlightQuat
            .quatFromBasis(
                basis.right.toVec3(),
                basis.up.toVec3(),
                (-basis.forward).toVec3(),
            )
            .normalized()
    }

    /**
     * 船头与"指向某点"方向的夹角（度）。
     *
     * 只用于调试读数（目标角度解算）：两边都必须是**同一个系**（天体固定系或天球都行）。
     *
     * @param forward 船头方向
     * @param towardTarget 目标方向
     * @return `[0, 180]`；任一退化时返回 `NaN`
     */
    fun angleBetweenDegrees(forward: DoubleVec3, towardTarget: DoubleVec3): Double {
        val a = forward.normalized()
        val b = towardTarget.normalized()
        if (a.lengthSquared() < 0.5 || b.lengthSquared() < 0.5) return Double.NaN
        // 夹紧后再 acos：浮点误差会让 dot 略超 1，直接 acos 得到 NaN
        val dot = DoubleVec3.dot(a, b).coerceIn(-1.0, 1.0)
        return Math.toDegrees(kotlin.math.acos(dot))
    }
}

/** `DoubleVec3` → 单精度 `Vec3`（只在天体固定系 → 天球这一步降精度）。 */
internal fun DoubleVec3.toVec3(): Vec3 =
    Vec3(x.toFloat(), y.toFloat(), z.toFloat())
