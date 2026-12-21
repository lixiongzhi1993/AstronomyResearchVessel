package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier

/**
 * 跃迁时的**窗外光线补偿**：把 [RelativisticDoppler.exteriorLightGain] 接到
 * 窗外唯一带亮度旋钮的层（OpenNGC 深空层）上。
 *
 * ## 为什么需要这一层（需求 3a 最后一句）
 *
 * 负责人："如果窗外由于光线不足导致红移现象不明显，可以酌情增加外部光照。"
 * 物理上 `β → 1` 时侧后方被 `D⁴` 压暗（`D = 0.007` 时暗到千分之一以下），
 * 窗外越飞越黑；而**红移现象本身是加法层**（[WarpRedshiftCurtain]），
 * 叠在黑底上反而最清楚。两者不矛盾：
 *
 * - 红移**色相**的可见性由遮罩自己保证（加法，与背景亮度无关）；
 * - 背景**内容**（深空天体 / 星系）的可见性由这里的增益补偿。
 *
 * 所以本类只做后者，且**不碰遮罩**：遮罩亮度由它自己的 `peakStrength` 管。
 *
 * ## 为什么只调深空层
 *
 * 窗外各层的亮度机制不同（2026-12-06 核对）：
 *
 * | 层 | 亮度怎么改 | 能不能按档微调 |
 * | --- | --- | --- |
 * | 母星系底图（`UnlitMaterial` + 烘好的贴图） | 只有 `setBaseColor`（乘数上限 1.0） | ❌ 只能压暗，不能提亮 |
 * | HYG 星点 / 晕圈 | 顶点色，改一次要重建网格 | ⚠️ 可以，但 8 k 星点重建是毫秒级、每次换档一次 |
 * | OpenNGC 深空层 | [com.spacetraveler.porthole.PortholeSpace.setDeepSkyBrightness] 已有的倍数 | ✅ 现成入口 |
 * | 星尘光束 / 星系后掠 | 顶点色，逐帧写 | ⚠️ 会与"速度感"的亮度曲线打架 |
 *
 * 只接深空层是**有意的最小接通**：它已经有"倍数 → 重建顶点色"的成熟路径与防抖阈值，
 * 增益变动 0.05 以内直接忽略，所以换档时最多重建一两次，不会变成每帧开销。
 * 其余层留待需要时按同一套口径接入，不在本轮顺手改。
 *
 * ## 一句话口径
 *
 * 纯函数、无状态：给档位和剖面自带的倍数，返回应该写给深空层的最终倍数。
 */
object WarpExteriorLight {

    /**
     * 深空层最终亮度倍数 = 剖面自带倍数 × 相对论补偿。
     *
     * 非跃迁档（`SUBLIGHT` / `SUPERCRUISE`）`β = 0`，补偿恒为 `1`，
     * 所以巡航时深空层亮度**与改造前完全一致**（剖面倍数原样透传）。
     *
     * @param tier 当前速度档
     * @param profileScale 剖面自己的倍数（`SkyProfile.deepSkyBrightnessScale`，通常 1.0 或 1.6）
     * @return `> 0` 的倍数；参数非法时退回 [profileScale] 的合法值或 `1`
     */
    fun deepSkyScale(tier: ThrottleTier, profileScale: Float): Float {
        val base = if (profileScale.isFinite() && profileScale > 0f) profileScale else 1f
        val boost = RelativisticDoppler.exteriorLightGain(RelativisticDoppler.betaOf(tier))
        return base * boost
    }

    /**
     * 这个档位是否**真的**补偿过（调试读数用：区分"补偿了"与"本来就是 1"）。
     *
     * @param tier 当前速度档
     */
    fun isCompensating(tier: ThrottleTier): Boolean =
        RelativisticDoppler.exteriorLightGain(RelativisticDoppler.betaOf(tier)) > 1.0005f
}
