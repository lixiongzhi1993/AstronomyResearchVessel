package com.spacetraveler.cockpit

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.sin

/**
 * 速度推杆的**模型震动**（纯函数 + 时间可注入，JVM 可测）。
 *
 * 卡位期间（[ThrottleLeverGate.Output.shake] > 0）推杆整件应该"顶住并嗡嗡震"。
 * 本类只产出一个**局部平移偏移**（米），由 `CockpitAssemblyRig` 写到一个
 * 包住推杆模型的中间实体上 —— 底座的根实体不动，于是：
 *
 * - 抓握壳、自锁定摆位、`cockpit status` 的坐标都不受震动影响（只差 1–2 mm）；
 * - 整个模型（底座 + 滑架 + 握把）一起震，不是只抖握把。
 *
 * ## 为什么幅度这么小、频率这么高
 *
 * 推杆在玩家伸手可及的位置（约 0.5–0.7 m），1.8 mm 的位移约 0.15° 视角：
 * 看得见"在震"，又不会读成"模型坏了 / 位置写错了"。16 Hz 是机械卡位颤动的量级，
 * 低于 8 Hz 会读成"船在晃"，高于 24 Hz 在 72–90 Hz 头显上会采样成随机跳变。
 *
 * 三个轴用不同相位与不同系数，避免"整件沿一条直线来回平移"这种假震动。
 */
class CockpitThrottleShaker(
    private val amplitudeM: Float = AMPLITUDE_M,
    private val frequencyHz: Float = FREQUENCY_HZ,
) {

    /** 已经震了多久（秒）；负数 = 当前没有在震（偏移已归零）。 */
    private var elapsedSeconds: Float = -1f

    /**
     * 推进一帧。
     *
     * @param intensity 震动强度 `0..1`（来自 [ThrottleLeverGate.Output.shake]）
     * @param deltaSeconds 帧间隔（秒）
     * @return 模型局部平移偏移（米）；强度为 0 时恒为 [Vec3.ZERO]
     */
    fun advance(intensity: Float, deltaSeconds: Float): Vec3 {
        val strength = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0f
        if (strength <= 0f) {
            elapsedSeconds = -1f
            return Vec3.ZERO
        }
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0f) return offsetAt(elapsedSeconds, strength)
        elapsedSeconds =
            if (elapsedSeconds < 0f) {
                0f
            } else {
                elapsedSeconds + deltaSeconds.coerceAtMost(MAX_STEP_SECONDS)
            }
        return offsetAt(elapsedSeconds, strength)
    }

    /** 复位（换 Stage / 释放装配）。 */
    fun reset() {
        elapsedSeconds = -1f
    }

    /**
     * 某一时刻的偏移（纯函数，单测可直接断言）。
     *
     * @param elapsedSeconds 已经震了多久（秒）；负数按 0 处理
     * @param intensity 强度 `0..1`
     */
    fun offsetAt(elapsedSeconds: Float, intensity: Float): Vec3 {
        val strength = intensity.coerceIn(0f, 1f)
        if (strength <= 0f) return Vec3.ZERO
        val t = if (elapsedSeconds.isFinite()) elapsedSeconds.coerceAtLeast(0f) else 0f
        val phase = 2.0 * PI * frequencyHz * t
        val amplitude = amplitudeM * strength
        // 三轴不同相位 / 系数：x 最弱（左右甩动最容易读成零件松动），y / z 交替
        return Vec3(
            x = amplitude * 0.45f * sin(phase * 1.00 + 0.7).toFloat(),
            y = amplitude * 0.85f * sin(phase * 1.31 + 2.1).toFloat(),
            z = amplitude * 0.70f * sin(phase * 0.87 + 4.3).toFloat(),
        )
    }

    companion object {

        /** 峰值幅度（米）：1.8 mm，约 0.15° 视角。 */
        const val AMPLITUDE_M: Float = 0.0018f

        /** 主频（Hz）：机械卡位颤动的量级。 */
        const val FREQUENCY_HZ: Float = 16f

        /** 单步最大 dt（秒）：与 `FlightDynamics.MAX_STEP_SECONDS` 同值。 */
        const val MAX_STEP_SECONDS: Float = 0.1f
    }
}
