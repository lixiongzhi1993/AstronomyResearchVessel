package com.spacetraveler.surface

import com.spacetraveler.lighting.SystemLightModel
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 地表 Stage 的**太阳平行光**参数（域数据，**不含 SDK 类型**）。
 *
 * ## 为什么需要它
 *
 * 舱内那盏平行光（`lighting/adapter/SystemLightRig`）只服务舱内 Stage；出舱后换了一个
 * `SpatialViewContent`，那盏灯**不跟着走**。结果是地表上所有 PBR 材质（飞船整机）
 * 只剩自发光/环境项，机腹暗到 `5–17/255`（`docs/design/egress.md` §5 的欠账、
 * `docs/changes/2026-11-24-egress-beacon-and-landing-shift.md` §5）。
 *
 * 本类是那盏灯的**纯函数口径**：太阳在天体固定系的单位方向 + 锚点 ENU 基 + 天球旋转
 * → "这一帧光从哪边来、什么颜色、多亮"。适配层（`SurfaceWorldRig`）只负责把它写进
 * `DirectionalLightComponent`，不另算一套方向 —— 舷窗里的太阳圆盘、天空穹顶的昼夜、
 * 地形着色器里的 `sunDirection`、这盏灯**必须同源**（BUG-0057 的教训：两套数据源画同一件事必然错位）。
 *
 * ## 坐标与单位
 *
 * - [directionToStarStage]：**Stage 坐标**单位向量，指向太阳（不是光的行进方向）；
 *   适配层写灯时取反（光从太阳飞过来），与 `SystemLightRig` 同一约定。
 * - [intensity]：引擎的**物理级光度**（不是 0–1），见 [SystemLightModel.MAX_INTENSITY]。
 * - 颜色：峰值归一化到 1，亮度只由 [intensity] 决定。
 *
 * @property directionToStarStage 指向太阳的 Stage 单位方向
 * @property red 光色红分量（0–1）
 * @property green 光色绿分量（0–1）
 * @property blue 光色蓝分量（0–1）
 * @property intensity 强度（引擎光度单位；0 = 关灯）
 */
data class SurfaceSunLight(
    val directionToStarStage: Vec3,
    val red: Float,
    val green: Float,
    val blue: Float,
    val intensity: Float,
) {

    /**
     * 这一帧是否有光可画。
     *
     * 判据两条：强度为正（太阳在地平线下 / 恒星参数退化时是 0），
     * 方向可用（零向量会让 `normalized()` 出 NaN，写进实体四元数就是整帧黑屏）。
     */
    val isVisible: Boolean
        get() = intensity > 0f && directionToStarStage.lengthSquared() > MIN_DIRECTION_LENGTH_SQUARED

    /** 一行读数：日志与 `surface world` 回执用，逐项写出方向 / 强度 / 颜色 / 是否真的在照。 */
    fun describe(): String =
        "方向=(${"%.3f".format(directionToStarStage.x)}, ${"%.3f".format(directionToStarStage.y)}, " +
            "${"%.3f".format(directionToStarStage.z)}) 强度=${"%.1f".format(intensity)} " +
            "色=(${"%.2f".format(red)}, ${"%.2f".format(green)}, ${"%.2f".format(blue)}) 可见=$isVisible"

    private companion object {
        /** 方向向量的最小模长平方：低于它说明换算出了零向量（不写灯）。 */
        const val MIN_DIRECTION_LENGTH_SQUARED = 0.5f
    }
}

/**
 * 太阳 → 地表平行光的换算（全部纯函数，可脱机单测）。
 *
 * ## 为什么"地平线以下要关灯"
 *
 * 平行光没有大气衰减，太阳沉到地平线以下时它仍在照亮 Stage 里的实体 ——
 * 那会让"夜里机腹比地面还亮"，属于**伪造观感**（`first-principles.mdc` §三）。
 * 所以按太阳仰角过一条暮光带：仰角 ≤ [TWILIGHT_START_UP] 关灯，
 * ≥ [TWILIGHT_END_UP] 满强度，中间 smoothstep。
 *
 * ## 为什么不在夜里补环境光
 *
 * 夜间地表确实应该只剩星光级照度；本项目的天空/地形有自己的夜间口径，
 * 这里补一盏环境光会把"夜"画成"灰天"。真需要夜间可读性时**另开**一盏
 * 明确命名为环境光的灯，而不是在这盏太阳光上偷偷加底 —— 那会让白天的强度也失真。
 */
object SurfaceSunLightModel {

    /**
     * 暮光带下沿（太阳方向的**上分量**，即 `sin(仰角)`）：低于它完全不照。
     *
     * `-0.10` ≈ 仰角 −5.7°：定在这一档是因为大气折射后太阳"看起来"已落山约 0.8°，
     * 而民用暮光（−6°）之后直射光才真正消失。再往下就属于"天黑了还有太阳"。
     */
    const val TWILIGHT_START_UP = -0.10

    /**
     * 暮光带上沿：高于它按满强度照。
     *
     * `+0.05` ≈ 仰角 +2.9°：日出后太阳贴地时大气质量极大，直射光被削得厉害；
     * 2.9° 以上才开始有"晒"的感觉。两沿之间用 smoothstep（端点斜率为 0），
     * 避免日出那一秒亮度跳一下。
     */
    const val TWILIGHT_END_UP = 0.05

    /**
     * 由交接单的三样东西算出本帧的太阳光。
     *
     * @param sunDirectionBody 指向主星的方向（天体固定系，单位向量；交接单原值）
     * @param frame 锚点系（提供当地 ENU 基）
     * @param enuToStage 当地 ENU → Stage 的旋转（与天空穹顶同一个 `groundSkyLook.enuToStage`）
     * @param starTemperatureK 主星有效温度（K）；非有限或 ≤ 0 → 暖白
     * @param starLuminositySolar 主星光度（太阳光度）；非有限或 ≤ 0 → 关灯
     * @param starDistanceAu 锚点到主星的距离（AU）；非有限或 ≤ 0 → 关灯
     * @return 本帧的太阳光参数（退化输入返回 [intensity] = 0）
     */
    fun of(
        sunDirectionBody: DoubleVec3,
        frame: SurfaceFrame,
        enuToStage: FlightQuat,
        starTemperatureK: Double,
        starLuminositySolar: Double,
        starDistanceAu: Double,
    ): SurfaceSunLight {
        val enu = enuDirectionOf(sunDirectionBody, frame)
        val stage = stageDirectionOf(enu, enuToStage)
        val sunUp = AtmosphereSky.sunUp(sunDirectionBody, frame.up)
        return of(
            directionToStarStage = stage,
            sunUp = sunUp,
            starTemperatureK = starTemperatureK,
            starLuminositySolar = starLuminositySolar,
            starDistanceAu = starDistanceAu,
        )
    }

    /**
     * 已经算好方向与仰角的版本（适配层已经把这两个量算过一次时用，避免重复投影）。
     *
     * @param directionToStarStage 指向太阳的 Stage 单位方向
     * @param sunUp 太阳方向在**当地上方向**上的分量（= `sin(仰角)`，−1…1）
     * @param starTemperatureK 主星有效温度（K）
     * @param starLuminositySolar 主星光度（太阳光度）
     * @param starDistanceAu 到主星的距离（AU）
     * @return 本帧的太阳光参数
     */
    fun of(
        directionToStarStage: Vec3,
        sunUp: Double,
        starTemperatureK: Double,
        starLuminositySolar: Double,
        starDistanceAu: Double,
    ): SurfaceSunLight {
        val (red, green, blue) = SystemLightModel.colorOf(starTemperatureK)
        val baseIntensity = SystemLightModel.intensityOf(starLuminositySolar, starDistanceAu)
        val daylight = daylightShare(sunUp)
        val intensity = baseIntensity * daylight
        return SurfaceSunLight(
            // 方向在夜里也要填：关灯只看强度，方向留着便于日志读出"太阳在哪个方位落下"
            directionToStarStage = directionToStarStage,
            red = red,
            green = green,
            blue = blue,
            intensity = if (intensity.isFinite() && intensity > 0f) intensity else 0f,
        )
    }

    /**
     * 太阳在**当地 ENU** 里的单位方向（`x = 东, y = 北, z = 上`）。
     *
     * 与 `SurfaceWorldRig.applySky` 里给太阳圆盘的那个向量是同一个口径：
     * 对天体方向的三个基分量做点积。太阳圆盘、穹顶、本灯必须同源。
     *
     * @param sunDirectionBody 指向主星的方向（天体固定系）
     * @param frame 锚点系
     * @return ENU 单位方向；输入退化时返回 `(0, 0, 1)`（宁可当天顶，也不要 NaN）
     */
    fun enuDirectionOf(sunDirectionBody: DoubleVec3, frame: SurfaceFrame): Vec3 {
        val east = DoubleVec3.dot(sunDirectionBody, frame.east).toFloat()
        val north = DoubleVec3.dot(sunDirectionBody, frame.north).toFloat()
        val up = DoubleVec3.dot(sunDirectionBody, frame.up).toFloat()
        val direction = Vec3(east, north, up).normalized()
        return if (direction.lengthSquared() < 0.5f) Vec3(0f, 0f, 1f) else direction
    }

    /**
     * ENU 方向 → Stage 方向（只乘 [enuToStage] 这一层）。
     *
     * 不能再乘飞行姿态：那样灯的方位会跟着船头转，而 Stage 里的飞船是**钉在世界里**的，
     * 光一动就会看到"阴影在船身上滑"（同一理由见 `GroundSkyLook.enuToStage` 的注释）。
     *
     * @param enuDirection ENU 单位方向
     * @param enuToStage 当地 ENU → Stage 的旋转
     * @return Stage 单位方向
     */
    fun stageDirectionOf(enuDirection: Vec3, enuToStage: FlightQuat): Vec3 =
        enuToStage.rotate(enuDirection).normalized()

    /**
     * 太阳仰角 → 直射光的份额（0…1）。
     *
     * smoothstep：`t = clamp((up − start) / (end − start))`，返回 `t²(3 − 2t)`。
     * 用 smoothstep 而不是线性：线性会在两沿各留一道折痕，日出/日落那一两秒能看出亮度顿一下。
     *
     * @param sunUp 太阳方向在上方向上的分量（−1…1）
     * @return 0 = 不照、1 = 满强度
     */
    fun daylightShare(sunUp: Double): Float {
        if (!sunUp.isFinite()) return 0f
        val span = TWILIGHT_END_UP - TWILIGHT_START_UP
        val position = ((sunUp - TWILIGHT_START_UP) / span).coerceIn(0.0, 1.0)
        val smooth = position * position * (3.0 - 2.0 * position)
        return smooth.toFloat()
    }
}
