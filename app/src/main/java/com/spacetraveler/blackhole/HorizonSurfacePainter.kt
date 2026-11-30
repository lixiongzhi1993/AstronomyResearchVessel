package com.spacetraveler.blackhole

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.surface.SurfaceSample
import com.spacetraveler.surface.SurfaceViewPainter

/**
 * 黑洞**事件视界**的 T2 窗面着色器（`P2-B11`，2026-11-30）。
 *
 * ## 画什么
 *
 * - **地面**：纯黑。视界不发光、也不把任何光反射回来，任何"地面纹理"都是伪造观感
 *   （`first-principles.mdc` §三：不许用贴图掩盖模拟缺失）。
 * - **天空**：外部宇宙被引力透镜压缩成头顶的小亮锥 + 光子环，几何由
 *   [HorizonSky.escapeConeHalfAngleRad] 解析给出。锥外一律黑。
 *
 * 天空**恒不透明**（[skyColorInto] 恒返回 `true`）：远端那层"黑洞阴影 + 盘"的圆面
 * 是按发光区 `3 R_s` 画的，站在视界 `1 R_s` 上时它会把整扇窗糊满；
 * 视界地表一旦接管，窗外就该只剩本类画的东西。
 *
 * ## 与光球着色器（`PhotosphereSurfacePainter`）的关系
 *
 * 两者都实现 [SurfaceViewPainter]，但**不共用**：光球是有温度的球面（米粒 / 临边昏暗 /
 * 黑子），视界是没有温度的几何面（纯黑 + 逃逸锥）。把视界当光球画会得到
 * "一颗发黑光的球"，这正是 2026-11-21 裁定里"地面画面未定"的那一条。
 *
 * ## 坐标系
 *
 * [centerDirectionUnit] / [eyeDistanceM] 与其余 painter 同一条约定（天球坐标、米）；
 * `skyColorInto` 收到的射线与 `colorInto` 的射线同系，所以"天顶"直接用
 * `−centerDirectionUnit`（径向朝外），不需要额外的姿态参数。
 *
 * @param radiusM 事件视界半径（米）。必须与实际停靠的那个面同源
 *   （`PlanetLanding.centerProfileOf(BLACK_HOLE, …).surfaceRadiusM`）
 * @param centerDirectionUnit 眼睛 → 黑洞中心的单位方向（天球坐标）
 * @param eyeDistanceM 眼睛到黑洞中心的距离（米）
 */
class HorizonSurfacePainter(
    override val radiusM: Double,
    override val centerDirectionUnit: DoubleVec3,
    override val eyeDistanceM: Double,
) : SurfaceViewPainter {

    /** 离地高度（米，相对事件视界）：只由 [eyeDistanceM] 与 [radiusM] 推出。 */
    private val altitudeM: Double = (eyeDistanceM - radiusM).coerceAtLeast(0.0)

    /**
     * 天空计算用的眼高（米）：钳到 [HorizonSky.SKY_MAX_ALTITUDE_FRACTION] 以内。
     *
     * 逃逸锥公式在 `r = 1.5 R_s`（离地 `0.5 R_s`）达到 90° 极值，再往外会掉头变小；
     * 而 T2 窗面在黑洞的视界半径上可以一直用到约 `0.15 R_s`（60° 进入阈值）乃至更高。
     * 不钳的话会出现"往上飞、天空反而收窄"。钳位只影响天空读数，不影响 [altitudeM]
     * 本身（诊断仍打印真实眼高）。
     */
    private val skyAltitudeM: Double =
        altitudeM.coerceAtMost(radiusM * HorizonSky.SKY_MAX_ALTITUDE_FRACTION)

    /** 逃逸锥半角（弧度）：本帧唯一的可见尺度。 */
    private val escapeHalfAngleRad: Double =
        HorizonSky.escapeConeHalfAngleRad(skyAltitudeM, radiusM)

    /** 径向朝外（当地天顶）= −眼→球心。 */
    private val upX: Double = -centerDirectionUnit.x
    private val upY: Double = -centerDirectionUnit.y
    private val upZ: Double = -centerDirectionUnit.z

    /**
     * 地表颜色：**纯黑**。
     *
     * @param sample 命中样本（只读；视界上没有可采样的量）
     * @param out 写入线性 RGB（恒 0）
     */
    override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
        out.set(0f, 0f, 0f)
    }

    /**
     * 地平线以上的天空：透镜压缩后的外部宇宙 + 光子环。
     *
     * 恒返回 `true`（不透明），理由见类注释：视界接管时窗面不能透出远场阴影圆面。
     * 射线指向地平线以下（`θ > 90°`）时同样写黑并返回 `true` —— 那只在光栅器边界上
     * 出现几个像素，写成透明会让背面圆面漏出来。
     *
     * @param rayX 从眼睛出发的单位射线 X（与 [centerDirectionUnit] 同一坐标系）
     * @param rayY 同上，Y
     * @param rayZ 同上，Z
     * @param out 写入线性 RGB（0–1）
     * @param timeSeconds 未使用（视界画面不随时间变化）
     * @return 恒 `true`
     */
    override fun skyColorInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        out: MutableLinearRgb,
        timeSeconds: Double,
    ): Boolean {
        val thetaRad = HorizonSky.angleFromZenithRad(rayX, rayY, rayZ, upX, upY, upZ)
        if (thetaRad > HALF_TURN) {
            out.set(0f, 0f, 0f)
            return true
        }
        HorizonSky.colorInto(thetaRad, escapeHalfAngleRad, out)
        return true
    }

    /** 诊断读数（模拟器截不到空间层时靠它判断"这颗黑洞按哪套画"）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "视界 半径=%.3fkm 离地=%.2fm 逃逸锥=%.2f°",
            radiusM / 1_000.0,
            altitudeM,
            Math.toDegrees(escapeHalfAngleRad),
        )

    private companion object {
        /** 平角（弧度）：`acos` 的取值范围是 0..π，超过它的只可能是数值抖动。 */
        const val HALF_TURN = Math.PI
    }
}
