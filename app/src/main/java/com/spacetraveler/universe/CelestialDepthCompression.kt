package com.spacetraveler.universe

import kotlin.math.asin
import kotlin.math.ln
import kotlin.math.sin

/**
 * 系内超巡的**角径保真径向压缩**：语义距离（AU）→ 舷窗内渲染距离与半径。
 *
 * ## 为什么需要它
 *
 * 真实 AU 距离放不进 10 m 天球壳；若只改半角、把球钉在壳距上放大缩小，
 * VR 里一眼能看出「距离没变、物体在胀缩」（巡航 5 Hz 重建就是这种阶跃）。
 *
 * 行业做法（InertialRef ADR-0003 对数径向压缩；本项目 ADR-0003「近真远假」、
 * `sky-backdrop-and-approach.md` §3.3）：**渲染距离与半径同乘一个因子**，
 * 角径 `θ = asin(R/d)` 精确不变，只有深度是压缩后的假值。
 *
 * ## 映射
 *
 * ```
 * θ       = asin(R_au / d_au)               // 真实角径，天花板 90°（不是 atan 的 45°）
 * d_ideal = d_arrival_render · (d_au / d_arrival_au)
 * d_c     = d_ideal                         // d_ideal ≤ nearLimit
 *         | nearLimit + shellSpan · ln(1 + (d_ideal − nearLimit)/nearLimit)
 * s       = sin θ
 * d_c     = max(d_c, c / (1 − s))           // 保角径：球面永远在眼睛前方 c 处
 * R_c     = d_c · s
 * ```
 *
 * `shellSpan = nearLimit` 时，在近限处对 `d_ideal` 的导数为 1（C¹），靠近时不会突变速率。
 *
 * ## 为什么角径必须是 `asin` 而不是 `atan`
 *
 * 球心距 `d`、半径 `R` 时，球在视野里的半角是 `asin(R/d)`（视锥与球相切）。
 * `atan(R/d)` 是**平面切点**的角度，只有 `R ≪ d` 时两者才接近：
 *
 * | 高度 | `asin` 真实角径 | `atan` |
 * | --- | --- | --- |
 * | `0.1 R` | 65.38° | 42.27° |
 * | `0.5 R` | 41.81° | 33.69° |
 * | `1.0 R` | 30.00° | 26.57° |
 * | 贴表面 | 90.00° | 45.00° |
 *
 * 用 `atan` 的后果是**角径天花板 45°**：`SurfaceBandSpec` 的 T1→T2（60°）与
 * T2→T3（85°）边界永远不可达，玩家越靠近天体反而看不到「铺满视野」的临场感。
 * 2026-11-03 由模拟器日志实测确认（摆位要求 89°，渲染出来只有 44.82°）。
 *
 * ## 为什么不能靠「缩小半径」避免穿模
 *
 * 旧实现把 `R_c` 压到 `d_c − c`，角径随之**回收**（越近越小），且眼睛离球面只有 `c`。
 * 正确做法是**推远球心**：`d_c = c / (1 − sinθ)` 使球面恰好停在眼睛前方 `c` 处，
 * 角径保持物理值。θ → 90° 时 `d_c` 趋于无穷，所以在壳深不够时**才**回收角径
 * （[maxRenderDistanceM]），那一段属于 T2 曲壳带，未实现。
 *
 * @param renderDistanceM 眼睛到天体中心的渲染距离（米）
 * @param renderRadiusM 渲染半径（米）；与 [renderDistanceM] 配对，角径 = 物理 θ
 * @param halfAngleDegrees **渲染**半角（度）；壳深受限时小于物理值
 * @param idealRenderDistanceM 未压缩的理想渲染距（米）；单测 / 日志用
 * @param physicalHalfAngleDegrees 物理半角（度）= `asin(R/d)`；与渲染值的差额就是被壳深吃掉的量
 */
data class CelestialRenderPlacement(
    val renderDistanceM: Double,
    val renderRadiusM: Double,
    val halfAngleDegrees: Double,
    val idealRenderDistanceM: Double,
    val physicalHalfAngleDegrees: Double = halfAngleDegrees,
) {
    // 圆面没有球体前缘穿窗问题。只压缩深度，保持双精度导航计算出的张角。
    // 与着色器的最近观察距离一致，避免正好 90° 半角时投影奇异。
    fun discPlacement(physicalHalfDeg: Double): CelestialRenderPlacement {
        val angle = physicalHalfDeg.coerceIn(0.0, 89.0)
        return copy(
            renderRadiusM = renderDistanceM * sin(Math.toRadians(angle)),
            halfAngleDegrees = angle,
            physicalHalfAngleDegrees = angle,
        )
    }
}

/**
 * 把语义船位压进舷窗可画深度壳，并给出与物理角径一致的渲染半径。
 */
object CelestialDepthCompression {

    /**
     * 由语义距离与落点壳参数算出一帧的渲染位姿。
     *
     * @param radiusAu 天体物理半径（AU，> 0）
     * @param distanceAu 飞船到天体中心（AU，> 0）
     * @param arrivalDistanceAu 到站落点距（AU，> 0）；与 [arrivalRenderDistanceM] 对齐
     * @param arrivalRenderDistanceM 到站时眼睛到中心的渲染距（米，> 0；≈ 舷窗壳距）
     * @param nearLimitM 近带上限（米）：`d_ideal` 不超过它时不做对数压缩；默认 = 到站渲染距
     * @param shellSpanM 对数壳厚度（米）；默认 = [nearLimitM]，保证近限处 C¹
     * @param maxRenderDistanceM 允许的最大球心距（米）；0 = 不限。超过它时角径被回收
     *   （物理值仍记在 [CelestialRenderPlacement.physicalHalfAngleDegrees]）。
     *   舷窗内应传"眼睛到最远可画深度"：再远就会被背景壳挡住或穿出窗口。
     * @param minEyeClearanceM **眼睛**到渲染球面的最小间隙（米）。
     *
     *   默认 0.35 m 只在"眼睛就站在舷窗处"时成立。本项目眼睛在窗后数米，
     *   而舷窗只渲染窗平面之后的世界 —— 球面一旦比窗平面更近，整个房间就落在球内，
     *   玩家看到的是天体的**内表面**（2026-11-03 用户截图确认）。
     *   所以按**眼睛锚定**摆放的天体（中心天体走 `StarLayerLayout`）必须传
     *   `眼睛到窗平面的距离 + 0.35 m`。
     * @return 渲染位姿；入参非法时退回到站壳上、半角 0 的退化值
     */
    fun placementOf(
        radiusAu: Double,
        distanceAu: Double,
        arrivalDistanceAu: Double,
        arrivalRenderDistanceM: Double,
        nearLimitM: Double = arrivalRenderDistanceM,
        shellSpanM: Double = nearLimitM,
        maxRenderDistanceM: Double = 0.0,
        minEyeClearanceM: Double = MIN_EYE_CLEARANCE_M,
    ): CelestialRenderPlacement {
        if (!(radiusAu > 0.0) || !radiusAu.isFinite() ||
            !(distanceAu > 0.0) || !distanceAu.isFinite() ||
            !(arrivalDistanceAu > 0.0) || !arrivalDistanceAu.isFinite() ||
            !(arrivalRenderDistanceM > 0.0) || !arrivalRenderDistanceM.isFinite() ||
            !(nearLimitM > 0.0) || !nearLimitM.isFinite() ||
            !(shellSpanM > 0.0) || !shellSpanM.isFinite()
        ) {
            return CelestialRenderPlacement(
                renderDistanceM = arrivalRenderDistanceM.coerceAtLeast(1e-6),
                renderRadiusM = 0.0,
                halfAngleDegrees = 0.0,
                idealRenderDistanceM = arrivalRenderDistanceM.coerceAtLeast(1e-6),
            )
        }
        val halfAngleRad = halfAngleRadOf(radiusAu, distanceAu)
        val sinHalf = sin(halfAngleRad).coerceAtMost(SIN_HALF_ANGLE_LIMIT)
        val ideal =
            arrivalRenderDistanceM * (distanceAu / arrivalDistanceAu)
        val compressed = compressDistanceM(ideal, nearLimitM, shellSpanM)
        // 推远球心以保证球面停在眼睛前方 clearance：d = c / (1 − sinθ)
        val clearance = minEyeClearanceM.coerceAtLeast(MIN_EYE_CLEARANCE_M)
        val pushDistance = clearance / (1.0 - sinHalf)
        val wanted = maxOf(compressed, pushDistance)
        val maxDistance = if (maxRenderDistanceM > 0.0) maxRenderDistanceM else wanted
        val distance = wanted.coerceAtMost(maxDistance)
        // 壳深不够时回收角径（球面仍然停在眼睛前方 clearance 处）；这一段属于 T2 曲壳带。
        // 上限下限都要给：maxDistance 若小于 clearance，`distance − clearance` 会变负。
        val radius =
            (distance * sinHalf)
                .coerceAtMost(distance - clearance)
                .coerceAtLeast(0.0)
        return CelestialRenderPlacement(
            renderDistanceM = distance,
            renderRadiusM = radius,
            // 渲染角径 = asin(R_c/d_c)（视锥与球相切的定义式）。
            // 这里**不能**再用 atan：radius 是按 sin 算出来的，用 atan 读回去会把角径算小
            // （60° 的球读成 40.9°），等于把刚修的缺陷换个地方复现。
            halfAngleDegrees = Math.toDegrees(asin((radius / distance).coerceIn(0.0, 1.0))),
            idealRenderDistanceM = ideal,
            physicalHalfAngleDegrees = Math.toDegrees(halfAngleRad),
        )
    }

    /**
     * 天体在视野里的真实半角（弧度）= `asin(R/d)`。
     *
     * 球心距 `d`、半径 `R`：视锥与球相切时半角就是 `asin(R/d)`。`d < R`（已穿入球内）
     * 时按 90° 处理 —— 视锥被球面包围，没有"更宽"的角了。
     *
     * @param radiusAu 天体半径（AU）
     * @param distanceAu 观察者到球心（AU）
     */
    fun halfAngleRadOf(radiusAu: Double, distanceAu: Double): Double =
        // 公式只有一份：`math.AngularSize.radiansOf`（审查 R12）。
        com.spacetraveler.math.AngularSize.radiansOf(distanceAu, radiusAu)

    /**
     * `sin θ` 的上限：留一点余量，避免 `c / (1 − s)` 在贴表面时除零变成无穷。
     *
     * 0.999999 对应 θ ≈ 89.94°，即离表面约 `1e-6 R`（地球约 6 m）—— 已经比任何
     * 可落地高度都低，正常飞行不会走到这里。
     */
    private const val SIN_HALF_ANGLE_LIMIT = 0.999999

    /**
     * 保证渲染球外表面在眼睛前方至少 [MIN_EYE_CLEARANCE_M]（**缩半径**版）。
     *
     * ## 什么时候还会用到它
     *
     * [placementOf] 已经改用「推远球心」保角径，正常路径不该再调这个函数。
     * 它保留给"球心距被外部锁死、只能改半径"的场合（例如壳深不能再涨时的兜底下限）。
     *
     * 缩半径的代价是**角径回收**：越靠近天体，球在视野里反而越小。这只能在
     * 无法推远时接受；当成主路径用会得到"贴到表面反而看不到地表"的错误观感。
     *
     * @param distanceM 渲染距（米，> 0）
     * @param radiusM 未钳制半径（米，≥ 0）
     */
    fun clampOutsideEye(distanceM: Double, radiusM: Double): CelestialRenderPlacement {
        val d = distanceM.coerceAtLeast(MIN_EYE_CLEARANCE_M * 2.0)
        val maxRadius = (d - MIN_EYE_CLEARANCE_M).coerceAtLeast(d * 1e-4)
        val r = radiusM.coerceIn(0.0, maxRadius)
        // 渲染半角与物理半角必须是**同一个式子**：半径本来就是按 `asin` 口径回收的，
        // 用 `atan` 读回去会把角径读小（贴表面时差到 45°），与 [placementOf] 的口径冲突
        // （见本文件头「为什么角径必须是 asin 而不是 atan」）。
        val sinHalf = (r / d).coerceIn(0.0, 1.0)
        return CelestialRenderPlacement(
            renderDistanceM = d,
            renderRadiusM = r,
            halfAngleDegrees = Math.toDegrees(asin(sinHalf)),
            idealRenderDistanceM = d,
            physicalHalfAngleDegrees = Math.toDegrees(asin(sinHalf)),
        )
    }

    /**
     * T1 球面代理**角径保真**的上限半角（度）：超过它，球心就被壳深钳住、角径开始回收。
     *
     * ## 为什么需要这个数
     *
     * 保角径要求 `d_c = c / (1 − sinθ)`（`c` = 眼睛到球面的间隙）。`d_c` 有上限
     * `maxRenderDistanceM`（球心不许出天球壳），把它代回去解出：
     *
     * ```
     * sinθ ≤ 1 − c / d_max
     * ```
     *
     * 超过这个 θ，[placementOf] 只能停在 `d_max` 并把半径回收 —— 玩家看到的是
     * "天体**不再变大**，只有地表花纹在变"，也就是 T1 与 T2 之间的视觉缝隙。
     * 组合根拿它当 **T2 窗面贴图的接管阈值**：一超出保真范围就换画法，
     * 而不是等到固定的 60°。
     *
     * 实测（2026-11-03，舷窗 1.2×0.8 m、眼到窗 4.47 m、天球壳 10 m × 0.90）：
     * `c = 4.82 m`、`d_max = 9.0 m` → `sinθ ≤ 0.4644` → **27.7°**，
     * 与模拟器日志里的渲染角径天花板一致。
     *
     * @param minEyeClearanceM 眼睛到渲染球面的最小间隙（米，> 0）
     * @param maxRenderDistanceM 允许的最大球心距（米，> 0）；0 或非法时表示不限制 → 90°
     * @return 保真上限（度，0–90）；`c ≥ d_max` 时返回 0（球面代理连一点角径都保不住）
     */
    fun maxFaithfulHalfAngleDeg(minEyeClearanceM: Double, maxRenderDistanceM: Double): Double {
        if (!(minEyeClearanceM > 0.0) || !minEyeClearanceM.isFinite()) return 90.0
        if (!(maxRenderDistanceM > 0.0) || !maxRenderDistanceM.isFinite()) return 90.0
        if (minEyeClearanceM >= maxRenderDistanceM) return 0.0
        val sinHalf = (1.0 - minEyeClearanceM / maxRenderDistanceM).coerceIn(0.0, SIN_HALF_ANGLE_LIMIT)
        return Math.toDegrees(asin(sinHalf))
    }

    /**
     * 语义离表面高度（AU）：`d − R`；穿入时为负。
     *
     * @param distanceAu 船到中心（AU）
     * @param radiusAu 天体半径（AU）
     */
    fun surfaceAltitudeAu(distanceAu: Double, radiusAu: Double): Double {
        if (!(distanceAu.isFinite()) || !(radiusAu.isFinite())) return Double.POSITIVE_INFINITY
        return distanceAu - radiusAu
    }

    /**
     * 眼睛到渲染球表面的最小间隙（米）。
     *
     * 0.35 m：略大于常见近平面，留余量避免 z-fight；再大则近贴脸时角径被压得太狠。
     */
    const val MIN_EYE_CLEARANCE_M = 0.35

    /**
     * 把理想渲染距离压进对数壳（近限内恒等）。
     *
     * @param idealDistanceM 未压缩距离（米，≥ 0）
     * @param nearLimitM 近限（米，> 0）
     * @param shellSpanM 壳厚度（米，> 0）
     */
    fun compressDistanceM(
        idealDistanceM: Double,
        nearLimitM: Double,
        shellSpanM: Double,
    ): Double {
        if (!(idealDistanceM.isFinite()) || idealDistanceM <= 0.0) return nearLimitM.coerceAtLeast(1e-6)
        if (!(nearLimitM > 0.0) || !(shellSpanM > 0.0)) return idealDistanceM
        if (idealDistanceM <= nearLimitM) return idealDistanceM
        return nearLimitM + shellSpanM * ln(1.0 + (idealDistanceM - nearLimitM) / nearLimitM)
    }

    /**
     * 压缩映射对 `idealDistanceM` 的解析导数（用于 C¹ 单测）。
     *
     * 近限内为 1；近限外为 `shellSpan / (nearLimit + (ideal − nearLimit))` =
     * `shellSpan / ideal`。当 `shellSpan == nearLimit` 且 `ideal == nearLimit` 时导数 = 1。
     */
    fun compressDerivative(
        idealDistanceM: Double,
        nearLimitM: Double,
        shellSpanM: Double,
    ): Double {
        if (!(idealDistanceM > 0.0) || !(nearLimitM > 0.0) || !(shellSpanM > 0.0)) return 0.0
        if (idealDistanceM <= nearLimitM) return 1.0
        return shellSpanM / idealDistanceM
    }
}
