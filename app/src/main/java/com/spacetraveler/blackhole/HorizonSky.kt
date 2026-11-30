package com.spacetraveler.blackhole

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 站在**事件视界**上时头顶那片天空的模型（`P2-B11`，2026-11-30 负责人拍板）。
 *
 * ## 画什么（一句口径）
 *
 * 地面 = **纯黑**（视界不发光，也不返回任何光）；天空 = 外部宇宙被引力透镜
 * **压缩成头顶一个小小的亮锥**，锥缘是一圈光子环（"爱因斯坦环"）。
 * 锥外一律黑 —— 那不是"忘了画星星"，而是视界上唯一的可见方向只有径向朝外那一小块。
 *
 * ## 为什么是"一个小锥"而不是整片星空
 *
 * 史瓦西时空里，一条光子要能逃到无穷远，它相对径向朝外的夹角必须小于
 * `sinθ_esc = (3√3/2)·(R_s/r)·√(1 − R_s/r)`（径向逃逸锥，标准结果，见
 * Misner–Thorne–Wheeler《Gravitation》§25.6 的临界碰撞参数 `b_c = 3√3/2 · R_s`）。
 * 在视界上 `r → R_s` ⇒ `θ_esc → 0`：整个外部宇宙被压成一个点。
 * 离视界越远锥越大 —— 以 `3 M☉`（`R_s = 8.86 km`）为例：`+1 m` 1.58°、`+5 m` 3.54°、
 * `+50 m` 11.2°、`+100 m` 15.8°、`+500 m` 34.6°、`+1 km` 48.0°；在 `r = 1.5 R_s`
 * （即离地 `0.5 R_s ≈ 4.43 km`）处达到 90° 上限 —— 那是临界光子球，再往外这个解不再描述
 * "整片天空"，所以窗面那侧把天空眼高钳在 `0.5 R_s`（见 `HorizonSurfacePainter`）。
 *
 * ## 为什么不复用远场那张透镜贴图
 *
 * 那张贴图是**从外面看整颗黑洞**（相机在几十 `R_s` 外、盘占半张板）；把它糊到天穹上
 * 需要球面反投影，还要按眼高重算多重像，本质上是另一套烘焙。这里只用它的**颜色与
 * 相对亮度口径**（`AccretionDiskLight` 的暗金色 / 光子环），几何用解析逃逸锥 ——
 * 纯函数、可在 JVM 上断言，也不占贴图预算（`gpu-dual-path.mdc` 的模拟器版）。
 *
 * ## 单位与坐标
 *
 * 所有角都是**弧度**，所有长度是**米**。`θ` 是视线与"径向朝外"（当地天顶）的夹角。
 */
object HorizonSky {

    /**
     * 逃逸锥半角的下限（弧度）。
     *
     * 数值 1e-4 ≈ 0.0057°，在 8.85 km 的视界上对应约 **0.9 mm** 的离地高度 ——
     * 比停靠精度（5 m）低四个量级，所以它只起"别把 0 拿去当分母"的作用，
     * 不影响任何实际停靠姿态的读数。
     */
    const val MIN_CONE_HALF_ANGLE_RAD: Double = 1e-4

    /** 临界碰撞参数（史瓦西半径倍数）：`b_c = 3√3/2 · R_s`。 */
    val CRITICAL_IMPACT_PARAMETER_RS: Double = 3.0 * sqrt(3.0) / 2.0

    /** 锥内"外部宇宙"的增益：整片星场被压进小锥后，单位立体角上的亮度是外部的好几倍。 */
    const val CONE_GAIN: Double = 0.55

    /** 光子环的相对增益：锥缘那一圈是多重像叠加处，比锥内更亮。 */
    const val RING_GAIN: Double = 1.35

    /** 光子环的高斯半宽（相对 `θ_esc` 的比例）。0.12 ⇒ 环宽约 1.4°，肉眼可辨。 */
    const val RING_SIGMA: Double = 0.12

    /**
     * 窗面允许使用的最大眼高（事件视界半径的比例）。
     *
     * 0.5 ⇒ `r = 1.5 R_s`，恰好是临界光子球，也是 [escapeConeHalfAngleRad] 的 90° 极值点。
     * 再往外那条公式不再描述"整片天空"（高阶像要另算），而且锥角会掉头变小。
     * 所以 `HorizonSurfacePainter` 把眼高钳在这里，保证"越飞天空越开"是单调的。
     */
    const val SKY_MAX_ALTITUDE_FRACTION: Double = 0.5

    /**
     * 光子环的显示色（线性 RGB，已含色离度）：暖金。
     *
     * 取 `AccretionDiskLight.DISPLAY_PEAK_TEMPERATURE_K` 的暗金族，而不是蓝色：
     * 视界附近确实有强蓝移，但盘的主色是负责人定的暗金（2026-11-26），
     * 环与盘同一族才不会出现"黑盘配蓝环"的割裂。
     */
    val RING_COLOR = LinearRgb(1.0f, 0.78f, 0.45f)

    /** 锥内星场的显示色（线性 RGB）：偏冷的白，表示被压亮、蓝移的外部恒星。 */
    val CONE_COLOR = LinearRgb(0.80f, 0.86f, 1.0f)

    /**
     * 光子逃逸锥的半角（弧度）。
     *
     * `sinθ = (3√3/2)(R_s/r)·√(1 − R_s/r)`，`r = R_s + 离地高度`。
     * 离地 ≤ 0（已经进视界）时返回 [MIN_CONE_HALF_ANGLE_RAD]。
     *
     * **不是全程单调**：`r > 1.5 R_s` 之后锥角反而变小（临界光子球之外那个解不再
     * 描述整片天空）。近地面带只用到 `0 – 0.5 R_s`，窗面那侧另有钳位，
     * 见 [SKY_MAX_ALTITUDE_FRACTION]。
     *
     * @param altitudeM 离地高度（米，相对事件视界）
     * @param horizonRadiusM 事件视界半径（米）
     * @return 半角（弧度），0 < θ ≤ π/2
     */
    fun escapeConeHalfAngleRad(altitudeM: Double, horizonRadiusM: Double): Double {
        if (!(horizonRadiusM > 0.0) || !horizonRadiusM.isFinite()) return MIN_CONE_HALF_ANGLE_RAD
        val radius = horizonRadiusM + altitudeM.coerceAtLeast(0.0)
        if (!(radius > horizonRadiusM)) return MIN_CONE_HALF_ANGLE_RAD
        val ratio = horizonRadiusM / radius
        val inside = (1.0 - ratio).coerceIn(0.0, 1.0)
        val sine = CRITICAL_IMPACT_PARAMETER_RS * ratio * sqrt(inside)
        if (!(sine > 0.0)) return MIN_CONE_HALF_ANGLE_RAD
        return asin(sine.coerceAtMost(1.0)).coerceIn(MIN_CONE_HALF_ANGLE_RAD, PI / 2.0)
    }

    /**
     * 视线与天顶夹角 [thetaRad] 处的**相对亮度**（0 = 纯黑）。
     *
     * 形状由两段组成：
     * 1. 锥内 `θ < θ_esc`：`(1 − (θ/θ_esc)²)^0.35` —— 越靠锥轴越亮（多重像在轴上叠加）；
     * 2. 锥缘 `θ ≈ θ_esc`：高斯光子环，峰值 [RING_GAIN]。
     *
     * 锥外（`θ > 1.15 θ_esc`）恒 0：视界没有"地平线以上的星空"。
     *
     * @param thetaRad 与天顶的夹角（弧度）
     * @param escapeHalfAngleRad [escapeConeHalfAngleRad] 的结果
     * @return 相对亮度（≥ 0）
     */
    fun brightness(thetaRad: Double, escapeHalfAngleRad: Double): Double {
        val escape = escapeHalfAngleRad.coerceAtLeast(MIN_CONE_HALF_ANGLE_RAD)
        val theta = thetaRad.coerceAtLeast(0.0)
        val x = theta / escape
        if (x > OUTSIDE_CONE_CUTOFF) return 0.0
        val compressed =
            if (x < 1.0) (1.0 - x * x).pow(0.35) * CONE_GAIN else 0.0
        val ringOffset = (x - 1.0) / RING_SIGMA
        val ring = exp(-ringOffset * ringOffset) * RING_GAIN
        return compressed + ring
    }

    /**
     * 把相对亮度写成颜色（线性 RGB），写进复用容器。
     *
     * 锥内按"星场色 → 环色"过渡：`x ≥ 0.8` 之后逐渐偏暖，这样环与锥内的分界不硬。
     *
     * @param thetaRad 与天顶的夹角（弧度）
     * @param escapeHalfAngleRad 逃逸锥半角（弧度）
     * @param out 输出（线性 RGB）
     * @return `true` = 有光（`out` 已写）；`false` = 纯黑（`out` 写成 0）
     */
    fun colorInto(thetaRad: Double, escapeHalfAngleRad: Double, out: MutableLinearRgb): Boolean {
        val brightness = brightness(thetaRad, escapeHalfAngleRad)
        if (brightness <= 0.0) {
            out.set(0f, 0f, 0f)
            return false
        }
        val escape = escapeHalfAngleRad.coerceAtLeast(MIN_CONE_HALF_ANGLE_RAD)
        val warmth = ((thetaRad / escape - WARM_START) / (1.0 - WARM_START)).coerceIn(0.0, 1.0)
        val red = CONE_COLOR.red + (RING_COLOR.red - CONE_COLOR.red) * warmth
        val green = CONE_COLOR.green + (RING_COLOR.green - CONE_COLOR.green) * warmth
        val blue = CONE_COLOR.blue + (RING_COLOR.blue - CONE_COLOR.blue) * warmth
        out.set(
            (red * brightness).toFloat(),
            (green * brightness).toFloat(),
            (blue * brightness).toFloat(),
        )
        out.clamp()
        return true
    }

    /**
     * 视线（单位向量）与"径向朝外"的夹角（弧度）。
     *
     * @param rayX 视线 X（与天顶同一个坐标系）
     * @param rayY 同上，Y
     * @param rayZ 同上，Z
     * @param upX 径向朝外（天顶）X
     * @param upY 同上，Y
     * @param upZ 同上，Z
     * @return 夹角（弧度，0 = 正对天顶）
     */
    fun angleFromZenithRad(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        upX: Double,
        upY: Double,
        upZ: Double,
    ): Double {
        val cosine = (rayX * upX + rayY * upY + rayZ * upZ).coerceIn(-1.0, 1.0)
        return acos(cosine)
    }

    /**
     * 一个可见方向在窗口里的**角半径**判据用的小工具：给定锥半角与窗口竖直半张角，
     * 返回锥在窗口高度里占的比例（0–1）。
     *
     * 只给单测与文档读数用，不参与渲染。
     *
     * @param escapeHalfAngleRad 逃逸锥半角（弧度）
     * @param windowHalfHeightRad 窗口竖直方向的半张角（弧度）
     */
    fun coneScreenShare(escapeHalfAngleRad: Double, windowHalfHeightRad: Double): Double {
        if (!(windowHalfHeightRad > 0.0)) return 0.0
        return (escapeHalfAngleRad / windowHalfHeightRad).coerceIn(0.0, 1.0)
    }

    /** 锥外的截断倍数：`θ > 1.15 θ_esc` 一律黑（留 15% 给光子环的尾巴）。 */
    private const val OUTSIDE_CONE_CUTOFF = 1.15

    /** 从哪个 `θ/θ_esc` 开始把颜色往环的暖色偏（0.8 = 锥的外 20%）。 */
    private const val WARM_START = 0.8
}
