package com.spacetraveler.predev.sky.flight

/**
 * 天空球范围的切换策略。
 *
 * 三种策略放在同一个 demo 里对比，是为了回答"飞出星空范围时到底怎么切"：
 *
 * | 策略 | 做法 | 代价 |
 * | --- | --- | --- |
 * | [PHYSICAL] | 星点本来就有真实三维位置，只有弥散天按距离**渐变** | 需要世界星场与流式生成；没有"切"的动作 |
 * | [COVER_FLASH] | 硬换星表 / 天图，但用 0.12 s 闪光盖住那一帧（父项目现行方案） | 有 0.3 s 过曝；必须等资产就绪 |
 * | [HARD_CUT] | 直接换，不做任何遮挡 | 会看到整片星空跳变；只用于对照 |
 *
 * ## 为什么"渐变"和"闪光"不是二选一
 *
 * - **星点**必须渐变或藏起来：两套星表交叉淡入会出现"每颗星变成两个"的鬼影，
 *   而且点状物最容易被眼睛抓到。
 * - **弥散光**可以渐变：银河带 / 星云是低频的，两片天按权重混合不会出现可辨的重影。
 * - **资产换底**（几十 MB 的贴图）不能渐变：两张不透明大图挂成半透明会排序失控，
 *   所以父项目选择闪光壳。本 demo 的 [COVER_FLASH] 就是那条路的最小复现。
 *
 * ## 坐标与单位
 *
 * `distanceFromAnchorLightYears` 是相机到"本天空球锚点"的距离（光年）。
 * 边界与渐变半宽都以光年计。demo 里边界 55,000 ly、半宽 8,000 ly。
 */
enum class SkyTransitionMode(val commandName: String) {
    /** 物理连续：星表不换，只有弥散天按距离渐变。推荐。 */
    PHYSICAL("physical"),

    /** 闪光换天：硬换星表 / 天图，用加法闪光盖住切换帧。父项目现行方案。 */
    COVER_FLASH("flash"),

    /** 硬切：不做遮挡，用来直观看到"不处理会怎样"。 */
    HARD_CUT("cut"),
    ;

    companion object {
        /** 按命令行名解析；未知名字抛错。 */
        fun parse(name: String): SkyTransitionMode =
            entries.firstOrNull { it.commandName.equals(name, ignoreCase = true) }
                ?: error("未知切换模式 `$name`，可用：${entries.joinToString(", ") { it.commandName }}")
    }
}

/** 切换机内部阶段；只有 [COVER_FLASH] 会离开 [IDLE]。 */
enum class SkyTransitionPhase {
    /** 空闲（物理连续模式永远停在这里）。 */
    IDLE,

    /** 闪光上升：不透明度 0 → 1。 */
    COVER_RISE,

    /** 盖满保持：此时执行换表，玩家看不到。 */
    COVER_HOLD,

    /** 闪光下降：不透明度 1 → 0。 */
    COVER_FALL,
}

/**
 * 一帧的切换结果。
 *
 * @param phase 本帧结束时所处阶段（供 HUD / 日志）
 * @param coverOpacity 加法闪光不透明度 `[0,1]`；0 = 不可见
 * @param domeBlend 弥散天混合权重：0 = 星系内部，1 = 星系外虚空
 * @param swapNow **本帧**执行换表（星表 epoch +1）；只会出现在盖满的那一帧
 * @param starEpoch 当前星表世代；变化即代表整片星点重新生成
 * @param outsideSkyRange 当前是否已在本天空球范围之外
 */
data class SkyTransitionTick(
    val phase: SkyTransitionPhase,
    val coverOpacity: Double,
    val domeBlend: Double,
    val swapNow: Boolean,
    val starEpoch: Int,
    val outsideSkyRange: Boolean,
)

/**
 * 天空球范围切换机（纯逻辑，可单测）。
 *
 * ## 状态机（闪光模式）
 *
 * ```
 * Idle ──越过边界──▶ CoverRise(0.12 s)
 *                      └─▶ CoverHold(0.10 s，这一帧 swapNow) ─▶ CoverFall(0.18 s) ─▶ Idle
 * ```
 *
 * 上升沿 0.12 s ≈ 60 Hz 下 7 帧：短到像"过曝一下"，长到不像掉帧。
 * 下降沿 0.18 s 比上升略长：亮起来是突然的，暗下去是眼睛在适应。
 *
 * ## 为什么换表只做一次
 *
 * `swapNow` 只在 `CoverHold` 的第一帧报出；调用方据此把星表 epoch +1。
 * 如果每帧都 +1，星点会一直闪。用 `pendingSide` 记住"要换到哪一侧"，
 * 闪光结束前不响应新的边界穿越 —— 连续来回穿边界没有意义，而且会让闪光永远停不下来。
 *
 * @param mode 切换策略
 * @param boundaryDistanceLightYears 边界到锚点的距离（光年）
 * @param blendHalfWidthLightYears 物理渐变的半宽（光年）；只在 [SkyTransitionMode.PHYSICAL] 生效
 */
class SkyRangeTransition(
    val mode: SkyTransitionMode,
    private val boundaryDistanceLightYears: Double,
    private val blendHalfWidthLightYears: Double = 8_000.0,
) {
    /** 当前所处阶段。 */
    var phase: SkyTransitionPhase = SkyTransitionPhase.IDLE
        private set

    /** 当前闪光不透明度（0–1）。 */
    var coverOpacity: Double = 0.0
        private set

    /** 当前星表世代；每次换表 +1。 */
    var starEpoch: Int = 0
        private set

    /** 当前是否在边界之外。 */
    var outsideSkyRange: Boolean = false
        private set

    /** 本帧是否刚刚完成换表（一次性）。 */
    private var swapReported = false

    /** 闪光阶段已走过的秒数。 */
    private var phaseElapsedSeconds = 0.0

    /** 正在闪光时，目标要换到哪一侧（`true` = 边界外）。 */
    private var pendingOutside = false

    /**
     * 推进一帧。
     *
     * @param distanceFromAnchorLightYears 相机到锚点的距离（光年）
     * @param deltaSeconds 本帧秒数；负数 / NaN 按 0 处理
     * @return 本帧的闪光、混合权重与换表事件
     */
    fun update(distanceFromAnchorLightYears: Double, deltaSeconds: Double): SkyTransitionTick {
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0
        val shouldBeOutside = distanceFromAnchorLightYears >= boundaryDistanceLightYears
        swapReported = false

        when (mode) {
            SkyTransitionMode.PHYSICAL -> {
                // 物理模式：不换星表、不闪光；弥散天在边界前后平滑过渡。
                outsideSkyRange = shouldBeOutside
                coverOpacity = 0.0
                phase = SkyTransitionPhase.IDLE
            }

            SkyTransitionMode.HARD_CUT -> {
                if (shouldBeOutside != outsideSkyRange) {
                    outsideSkyRange = shouldBeOutside
                    starEpoch += 1
                    swapReported = true
                }
                coverOpacity = 0.0
                phase = SkyTransitionPhase.IDLE
            }

            SkyTransitionMode.COVER_FLASH -> advanceCoverFlash(shouldBeOutside, dt)
        }

        return SkyTransitionTick(
            phase = phase,
            coverOpacity = coverOpacity,
            domeBlend = domeBlendFor(distanceFromAnchorLightYears),
            swapNow = swapReported,
            starEpoch = starEpoch,
            outsideSkyRange = outsideSkyRange,
        )
    }

    /** 闪光模式：上升 → 盖满换表 → 下降。 */
    private fun advanceCoverFlash(shouldBeOutside: Boolean, deltaSeconds: Double) {
        if (phase == SkyTransitionPhase.IDLE && shouldBeOutside != outsideSkyRange) {
            // 只在空闲时受理新的穿越；闪光中再穿越会被忽略，等这一轮结束。
            pendingOutside = shouldBeOutside
            phase = SkyTransitionPhase.COVER_RISE
            phaseElapsedSeconds = 0.0
            coverOpacity = 0.0
        }

        when (phase) {
            SkyTransitionPhase.IDLE -> {
                coverOpacity = 0.0
            }

            SkyTransitionPhase.COVER_RISE -> {
                phaseElapsedSeconds += deltaSeconds
                if (phaseElapsedSeconds >= COVER_RISE_SECONDS) {
                    phase = SkyTransitionPhase.COVER_HOLD
                    phaseElapsedSeconds = 0.0
                    coverOpacity = 1.0
                    outsideSkyRange = pendingOutside
                    starEpoch += 1
                    swapReported = true
                } else {
                    coverOpacity = phaseElapsedSeconds / COVER_RISE_SECONDS
                }
            }

            SkyTransitionPhase.COVER_HOLD -> {
                phaseElapsedSeconds += deltaSeconds
                coverOpacity = 1.0
                if (phaseElapsedSeconds >= COVER_HOLD_SECONDS) {
                    phase = SkyTransitionPhase.COVER_FALL
                    phaseElapsedSeconds = 0.0
                }
            }

            SkyTransitionPhase.COVER_FALL -> {
                phaseElapsedSeconds += deltaSeconds
                if (phaseElapsedSeconds >= COVER_FALL_SECONDS) {
                    phase = SkyTransitionPhase.IDLE
                    phaseElapsedSeconds = 0.0
                    coverOpacity = 0.0
                } else {
                    coverOpacity = 1.0 - phaseElapsedSeconds / COVER_FALL_SECONDS
                }
            }
        }
    }

    /** 弥散天混合权重：物理模式平滑过渡，其余模式按边界离散切换。 */
    private fun domeBlendFor(distanceFromAnchorLightYears: Double): Double = when (mode) {
        SkyTransitionMode.PHYSICAL -> smoothstep(
            boundaryDistanceLightYears - blendHalfWidthLightYears,
            boundaryDistanceLightYears + blendHalfWidthLightYears,
            distanceFromAnchorLightYears,
        )

        // 闪光 / 硬切：换表之后才把新天露出来；换表前仍是旧天。
        SkyTransitionMode.COVER_FLASH,
        SkyTransitionMode.HARD_CUT,
        -> if (outsideSkyRange) 1.0 else 0.0
    }

    /** 重置到初始状态（demo 的 R 键）。 */
    fun reset() {
        phase = SkyTransitionPhase.IDLE
        coverOpacity = 0.0
        starEpoch = 0
        outsideSkyRange = false
        swapReported = false
        phaseElapsedSeconds = 0.0
        pendingOutside = false
    }

    companion object {
        /** 闪光上升沿（秒）。 */
        const val COVER_RISE_SECONDS: Double = 0.12

        /** 盖满保持（秒）；这一帧完成换表。 */
        const val COVER_HOLD_SECONDS: Double = 0.10

        /** 闪光下降沿（秒）。 */
        const val COVER_FALL_SECONDS: Double = 0.18

        /** 三阶 smoothstep。 */
        fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
            if (edge1 <= edge0) return if (value < edge0) 0.0 else 1.0
            val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
            return t * t * (3.0 - 2.0 * t)
        }
    }
}
