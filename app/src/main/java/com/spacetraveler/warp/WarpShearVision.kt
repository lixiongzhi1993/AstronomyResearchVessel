package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier

/**
 * 「跃迁疾驰档」的判据与三张参数表（R1–R4）。
 *
 * ## 它解决的问题
 *
 * 2026-11-15 档位改成"按航段距离分级"之后，**同一颗星系内的长航段也会升到高速档**
 * （24 kly 落在 `JUMP_GALACTIC` 620 ly/s），0.3 kpc 的重烘阈值 **0.48 s** 就跨一次，
 * 而天图重烘恒要 **9.3 s** —— 天球会肉眼可见地落后。设计上不再"降质烘焙"，
 * 而是整段换表现：撤下天球，用**直线光束 + 船尾后掠星系 + 红移色层**表示"我在高速掠过"。
 * 详见 [`docs/design/warp-vision-filter.md`](../../../../../../../docs/design/warp-vision-filter.md)。
 *
 * ## 为什么判据与参数放在纯函数里
 *
 * 触发边界（何时算疾驰、何时退回）、色层色相、光束长度都可以在 JVM 上断言，
 * 组合根只负责"读一次、写一次"。梭形扭曲（R5 / R6）另开 `WarpLens`，
 * 本轮（切片 1）不做。
 */
object WarpShearVision {

    /**
     * 进入疾驰档的最低档位。
     *
     * `JUMP_SECTOR`（5.72 ly/s 起）：从这一档开始，0.3 kpc 的阈值间隔掉到 51 s 以下，
     * 再往上（`JUMP_GALACTIC` 620 ly/s）只剩 0.48 s —— 天球跟随来不及。
     * `JUMP_STELLAR` 仍在盘内低速巡航（0.3 kpc 要 182 s），照常显示天球。
     */
    val MIN_TIER: ThrottleTier = ThrottleTier.JUMP_SECTOR

    /**
     * 船尾星系后掠的时钟倍率（R3）。
     *
     * 离场收缩那套时间线是 5 s（距离 14 m → 10 111 m）；需求要 **≈1 s**，
     * 所以把喂进去的 `deltaSeconds` 乘 5 —— 时间表不动，只换速度。
     */
    const val DEPARTURE_TIME_SCALE: Float = 5f

    /**
     * 色层与遮罩的色相**不再走手调表**（2026-12-06 重做，见 [RelativisticDoppler]）。
     *
     * 旧实现这里有两张 8 行的手写 `FRONT_RGB` / `REAR_RGB`（"越高速越蓝 / 越红"），
     * 没有任何物理依据，而且同一片遮罩里只有一个颜色。现在直接由相对论多普勒算：
     * [RelativisticDoppler.frontChromatic] / [RelativisticDoppler.rearChromatic]。
     *
     * 观感对照（`β` 见类注释的映射表）：
     *
     * | 档 | `β` | 前向 `D` | 前向色 | 后向 `D` | 后向色 |
     * | --- | --- | --- | --- | --- | --- |
     * | 恒星际 | 0.120 | 1.13 | 亮蓝白 | 0.886 | 暖橙 |
     * | 星系内 | 0.905 | 4.49 | 纯蓝 | 0.223 | 红 |
     * | 星系团 | 0.9984 | 35.6 | 纯蓝（已出色域） | 0.028 | 深红 |
     * | 可观测宇宙 | 0.9999 | 141 | 纯蓝（已出色域） | 0.0071 | 最深红 |
     *
     * 顶档之后前向色相停在 sRGB 边界（紫蓝），**不**照抄 Relativity Park 的
     * "超出紫色 → 银白 → 纯白"：那一步它们自己注明是**明确不物理**的示意，
     * 本项目不需要（`docs/design/warp-vision-filter.md` §5 未决 2）。
     */

    /**
     * 是否处于疾驰档。
     *
     * ## 为什么 `APPROACH` 不算"退出"
     *
     * 逼近段的前 90% 是**光点**（`WARP-APPROACH: 段=光点`），目标还只是天上一个点，
     * 那一段仍是"疾驰"。真正需要天球与天体的只有**表演**（贴脸 / 模型显现 / 白闪 / 换天），
     * 所以判据是 `approachPhase != PERFORMANCE`。
     *
     * > 实测教训（2026-11-15）：最初写成"逼近一接管就退出"，结果**疾驰档一次都没进过** ——
     * > 因为档位是按"距离 ÷ 60 s"选的，而逼近视界是"上限 × (10–100 s) 预算"，
     * > 一条按 60 s 标定的航段**必然**一进 TRANSIT 就落进视界，逼近从头接管到尾。
     *
     * @param tier 当前速度档
     * @param inTransit 是否在跃迁途中（充能 / 巡航都不算）
     * @param approachPhase 逼近相位；只有 `PERFORMANCE` 会退出疾驰档
     */
    fun isActive(
        tier: ThrottleTier,
        inTransit: Boolean,
        approachPhase: ApproachPhase,
    ): Boolean =
        inTransit &&
            approachPhase != ApproachPhase.PERFORMANCE &&
            tier.ordinal >= MIN_TIER.ordinal

    /**
     * 前方（蓝移）色相，`0xRRGGBB`。
     *
     * @param tier 当前速度档；非跃迁档返回中性白（无红移）
     */
    fun frontRgb(tier: ThrottleTier): Int = RelativisticDoppler.frontChromatic(tier)

    /**
     * 后方（红移）色相，`0xRRGGBB`（同一套公式的对称方向）。
     *
     * @param tier 当前速度档；非跃迁档返回中性白（无红移）
     */
    fun rearRgb(tier: ThrottleTier): Int = RelativisticDoppler.rearChromatic(tier)
}
