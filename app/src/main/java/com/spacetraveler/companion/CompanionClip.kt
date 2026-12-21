package com.spacetraveler.companion

/**
 * 交付件里实际存在的 6 段片段（**名字逐字来自 `animations[].name`**）。
 *
 * 这一张表是"资产换了就必须同步"的唯一一处：名字写错不会编译失败，
 * 只会在日志里出现一句"资产里没有片段「…」"、画面停在上一帧。
 *
 * 现行资产是 Animal Animator 的摄影测量件（见 `assets/companion/SOURCE.md`），
 * 片段语义与本项目最初选的 vinish 件不同（那件是 `Fly` / `Glide` / `Call` / `Peck` / `Walk`），
 * 对应关系写在 [CompanionClips.forMotion] 的注释里。
 *
 * @param clipName GLB 里的动画名（**区分大小写**）
 * @param designName 中文名（只用于日志与调试回执）
 */
enum class CompanionClip(val clipName: String, val designName: String) {
    /** 原地振翅（悬停）。 */
    HOVER("01_Hover_Idle_Loop", "悬停振翅"),

    /** 向前飞（位移中）。 */
    FLIGHT("02_Forward_Flight_Loop", "前飞"),

    /** 栖停待机（收翅）。 */
    PERCHED("03_Perched_Idle_Loop", "栖停待机"),

    /** 起飞（一次）。本轮未接：需要"一次播放完再切回循环"的调度。 */
    TAKEOFF("04_Takeoff", "起飞"),

    /** 降落（一次）。本轮未接，同上。 */
    LANDING("05_Landing", "降落"),

    /** 采蜜（一次）。留给"讲解时啄一下花 / 啄一下装置"的将来用途。 */
    FEEDING("06_Flower_Feeding", "采蜜"),
    ;

    companion object {
        /** 按 GLB 里的名字反查（找不到返回 `null`，调用方负责打日志）。 */
        fun ofClipName(name: String): CompanionClip? = entries.firstOrNull { it.clipName == name }
    }
}

/**
 * 状态 → 片段的映射（纯函数，JVM 可测）。
 *
 * ## 与设计文档的差异（必须知道）
 *
 * 设计 §8 是按 vinish 件的 6 段写（`Fly` / `Glide` / `Idle` / `Call` / `Peck` / `Walk`）。
 * 换成交付件后：**没有 Glide**（长距离滑翔只能继续用前飞片段）、**没有 Walk**（台面挪步不做）、
 * **上下喙是独立网格但默认张开**（`Open Bill`）—— 所以"说话"不再依赖 `Call`，
 * 片段只负责"在不在飞"。这张映射表按新资产重写，逐条对应见下。
 */
object CompanionClips {

    /**
     * 本帧该播的片段与速率。
     *
     * @param clip 片段
     * @param rate 播放速率（倍）；平台换片段后速度会重置为 1.0，所以**每帧都要写**
     */
    data class Choice(val clip: CompanionClip, val rate: Float)

    /**
     * 选片段。
     *
     * | 情形 | 片段 | 速率 |
     * | --- | --- | --- |
     * | `PERCH` 且已停稳 / `OFF` 且已停稳 | [CompanionClip.PERCHED] | 1.0（收翅待机） |
     * | 其余且速度 < 0.15 m/s | [CompanionClip.HOVER] | 1.0（原地振翅） |
     * | 其余且速度 ≥ 0.15 m/s | [CompanionClip.FLIGHT] | 1.0–1.6（按速度） |
     *
     * **"已停稳"必须由调用方给**：只按模式判会让栖停的鸟一边飞一边播收翅膀的片段
     * （画面上是"翅膀定住 + 身体平移"，比不播还糟）。
     *
     * @param mode 当前行为模式
     * @param speedMps 当前速度大小（m/s）
     * @param settled 是否已到位停稳（[CompanionFlight.arrived] 的结果）
     * @return 片段与速率
     */
    fun forMotion(mode: CompanionMode, speedMps: Float, settled: Boolean): Choice {
        val perched = (mode == CompanionMode.PERCH || mode == CompanionMode.OFF) && settled
        if (perched) return Choice(CompanionClip.PERCHED, 1f)
        val absoluteSpeed = if (speedMps.isNaN()) 0f else speedMps
        if (absoluteSpeed < CompanionSpec.HOVER_SPEED_THRESHOLD_MPS) {
            return Choice(CompanionClip.HOVER, 1f)
        }
        // 振翅频率跟速度走：慢飞 1.0、满速 1.6（设计 §8 的 1.0 / 1.2 / 1.6 三档化简成连续量）
        val ratio = (absoluteSpeed / CompanionSpec.MAX_SPEED_MPS).coerceIn(0f, 1f)
        return Choice(CompanionClip.FLIGHT, 1f + 0.6f * ratio)
    }
}
