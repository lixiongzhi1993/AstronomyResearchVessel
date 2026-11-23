// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/OrderedExtinction.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy；无算法改动
package com.spacetraveler.galaxy

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * 发射-吸收体积的逐步衰减。
 *
 * 形式来自 Nelson Max, “Optical Models for Direct Volume Rendering”
 * （IEEE TVCG 1, 1995）：沿视线 `L += ε · T`，然后 `T *= exp(-Δτ)`。
 * 同一步里的发光用中点权重 `T · exp(-Δτ / 2)`，避免整步光被步首或步尾的尘埃代表。
 * [GalaxySliceBaker] 用的是同一个中点权重。
 *
 * 三通道相对灰光学深度的倍数对齐原先屏幕公式在薄尘埃处的斜率。
 * 旧式是整柱乘完再做 `T · (1 - c·(1-T))`，c 取 0.02 / 0.10 / 0.22；
 * τ→0 时等价于红 / 绿 / 蓝的光学深度约为灰 τ 的 1.02 / 1.10 / 1.22 倍。
 * 改成逐步积分后，薄尘埃的红化保持原斜率，厚尘埃不再把近处的光和远处的光乘同一个 T。
 */
internal object OrderedExtinction {
    /**
     * 灰透射率下限。
     *
     * 与 [GalaxySceneRenderer] 原来的 `MINIMUM_TRANSMISSION` 同一条美术约束：
     * 尘埃最多挡掉约 70% 的星光，暗纹不能积成纯黑。
     */
    const val TRANSMITTANCE_FLOOR: Double = 0.30

    /** 红通道光学深度 / 灰光学深度。见类注释里的薄尘埃斜率。 */
    const val RED_TAU_SCALE: Double = 1.02

    /** 绿通道光学深度 / 灰光学深度。 */
    const val GREEN_TAU_SCALE: Double = 1.10

    /** 蓝通道光学深度 / 灰光学深度。 */
    const val BLUE_TAU_SCALE: Double = 1.22

    /**
     * 本步允许累积的灰光学深度。
     *
     * 已经贴着 [TRANSMITTANCE_FLOOR] 时返回 0，不再继续变黑。
     *
     * @param grayTransmittance 进入这一步之前的灰透射率，范围大约是下限到 1
     * @param proposedOpticalDepth 这一步的灰光学深度 `密度 · 步长 · τ每kpc`，≥ 0
     * @return 实际采纳的灰光学深度
     */
    fun acceptedOpticalDepth(grayTransmittance: Double, proposedOpticalDepth: Double): Double {
        if (proposedOpticalDepth <= 0.0 || grayTransmittance <= TRANSMITTANCE_FLOOR) return 0.0
        val room = -ln(TRANSMITTANCE_FLOOR / grayTransmittance)
        return min(proposedOpticalDepth, room)
    }

    /**
     * 这一步发光应乘的通道权重：进入步时的透射率，再乘这一步自身衰减的平方根。
     *
     * @param channelTransmittance 进入这一步时该通道的透射率
     * @param grayOpticalDepth 本步采纳的灰光学深度
     * @param channelTauScale 该通道光学深度相对灰光学深度的倍数
     */
    fun midpointWeight(
        channelTransmittance: Double,
        grayOpticalDepth: Double,
        channelTauScale: Double,
    ): Double {
        if (grayOpticalDepth <= 0.0) return channelTransmittance
        return channelTransmittance * exp(-0.5 * grayOpticalDepth * channelTauScale)
    }

    /**
     * 走完这一步之后的通道透射率。
     *
     * @param channelTransmittance 进入这一步时该通道的透射率
     * @param grayOpticalDepth 本步采纳的灰光学深度
     * @param channelTauScale 该通道光学深度相对灰光学深度的倍数；灰通道自己传 1
     */
    fun decay(
        channelTransmittance: Double,
        grayOpticalDepth: Double,
        channelTauScale: Double,
    ): Double {
        if (grayOpticalDepth <= 0.0) return channelTransmittance
        return channelTransmittance * exp(-grayOpticalDepth * channelTauScale)
    }
}
