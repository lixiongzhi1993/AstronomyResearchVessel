package com.spacetraveler.companion

/**
 * 蜂鸟「啾啾」的饥饿值（**纯函数状态机**，零 SDK，JVM 可测）。
 *
 * ## 口径（需求 2026-12-11 第 b 条）
 *
 * - 上限 [MAX] = 100，**数值就是百分比**：`hunger = 100` 表示吃饱，`0` 表示饿到底；
 * - 衰减 [DECAY_PER_MINUTE] = 3 点/分钟 ⇒ 从吃饱到饿到底约 33 分钟；
 * - 进食用 [feed]，按"还差多少"补满，**不溢出**；
 * - 饥饿分档只用于"表现与调度"（叫声、是否主动找花），**不直接改飞行参数**：
 *   飞行动力学是共享的手感口径，不该因为饿就变得不可预测。
 *
 * ## 为什么单独成一个类
 *
 * 它要被"每分钟衰减一次 / 每次进食 / 每次读状态行"三处写，而这三处分散在适配层与调试通道里。
 * 把规则收成不可变值 + 纯函数之后，唯一写者是持有它的适配层，规则本身可在 JVM 上锁住
 * （`CompanionHungerTest`），换数值只改一处常量。
 *
 * @param hunger 当前饥饿值（0–100；构造时会夹一次，避免存档里的脏值把分档判崩）
 */
data class CompanionHunger(val hunger: Float = CompanionHunger.MAX) {

    /** 饥饿分档（表现与调度用；**不**是飞行参数）。 */
    enum class Tier(
        /** 调试 / 日志里的名字（小写唯一口径）。 */
        val wireName: String,
        /** 中文名（日志与回执用）。 */
        val designName: String,
    ) {
        /** 吃饱：不主动找花，叫声轻快。 */
        FULL("full", "吃饱"),

        /** 正常：偶尔找吃的，但优先待机 / 巡视。 */
        OK("ok", "正常"),

        /** 饿了：主动找平整的天星花蜜，叫声变急促。 */
        HUNGRY("hungry", "饿了"),

        /** 饿到底：优先找花，找不到就停在栖杆上低声叫。 */
        STARVING("starving", "饿坏了"),
        ;

        companion object {
            /** 解析调试 / 日志用的名字（不认识返回 `null`）。 */
            fun parse(text: String): Tier? = entries.firstOrNull { it.wireName == text.trim().lowercase() }
        }
    }

    init {
        require(!hunger.isNaN()) { "饥饿值不能是 NaN" }
    }

    /** 夹到合法区间的饥饿值（构造与运算是两条路，读的时候统一走这里）。 */
    val value: Float get() = hunger.coerceIn(0f, MAX)

    /** 当前分档（阈值见 [FULL_FROM] / [OK_FROM] / [HUNGRY_FROM]）。 */
    val tier: Tier
        get() =
            when {
                value >= FULL_FROM -> Tier.FULL
                value >= OK_FROM -> Tier.OK
                value >= HUNGRY_FROM -> Tier.HUNGRY
                else -> Tier.STARVING
            }

    /** 是否该主动去找花（饿了 / 饿到底）。 */
    val seeksFood: Boolean get() = value < OK_FROM

    /**
     * 过了一段时间后的饥饿值。
     *
     * @param seconds 经过的秒数（≤ 0 时原样返回，暂停帧不该让它更饿）
     */
    fun decay(seconds: Float): CompanionHunger {
        if (seconds <= 0f) return this
        val next = value - DECAY_PER_MINUTE * (seconds / 60f)
        return CompanionHunger(next.coerceAtLeast(0f))
    }

    /**
     * 进食。
     *
     * @param amount 可提供的饥饿点数（来自一朵天星花蜜的剩余花蜜，见 [StarNectar]）
     * @return 进食后的状态（`hunger` 补到不超过 [MAX]，`consumed` 是**实际**吃掉的点数：
     *   已经吃饱时它是 0，调用方据此决定花蜜要不要扣）
     */
    fun feed(amount: Float): Fed {
        if (amount <= 0f) return Fed(this, 0f)
        val before = value
        val next = (before + amount).coerceAtMost(MAX)
        return Fed(CompanionHunger(next), next - before)
    }

    /** 一行读数（调试通道 / 气泡复用）。 */
    fun readout(): String = "${value.toInt()}/$MAX（${tier.designName}）"

    /**
     * 一次进食的结果。
     *
     * @param hunger 进食后的饥饿状态
     * @param consumed 实际吃掉的饥饿点数（0 = 本来就不饿）
     */
    data class Fed(val hunger: CompanionHunger, val consumed: Float)

    companion object {
        /** 饥饿值上限（同时也是"吃饱"）。 */
        const val MAX: Float = 100f

        /** 每分钟衰减的饥饿点数（需求值 3）。 */
        const val DECAY_PER_MINUTE: Float = 3f

        /** ≥ 这个值算"吃饱"。 */
        const val FULL_FROM: Float = 80f

        /** ≥ 这个值算"正常"，低于它就开始主动找吃的。 */
        const val OK_FROM: Float = 50f

        /** ≥ 这个值算"饿了"，低于它是"饿坏了"。 */
        const val HUNGRY_FROM: Float = 20f
    }
}

/**
 * 一朵「天星花蜜」的花蜜池（纯函数）。
 *
 * 需求 2026-12-11 第 8 条：一朵花可补充 **200** 点饥饿值，鸟一次进食补满到 100，
 * 所以一朵花通常够吃两次（第一次按缺口、第二次按剩余）。
 * 花蜜抽干时花瓣与花蕊一起消失，只留茎与花托（由适配层按节点显隐实现）。
 *
 * @param remaining 剩余花蜜点数（0–[CAPACITY]）
 */
data class StarNectar(val remaining: Float = StarNectar.CAPACITY) {

    init {
        require(!remaining.isNaN()) { "花蜜剩余量不能是 NaN" }
    }

    /** 夹到合法区间的剩余量。 */
    val value: Float get() = remaining.coerceIn(0f, CAPACITY)

    /** 是否已经抽干（花瓣 / 花蕊该消失了）。 */
    val depleted: Boolean get() = value <= 0f

    /** 是否还能喂（抽干后不再响应"来吃饭"）。 */
    val feedable: Boolean get() = !depleted

    /**
     * 让鸟吃一口。
     *
     * @param wanted 鸟这一口想要多少（来自 [CompanionHunger.feed] 的缺口）
     * @return 新的花蜜状态与实际给出的点数
     */
    fun take(wanted: Float): Taken {
        if (wanted <= 0f || depleted) return Taken(this, 0f)
        val given = wanted.coerceAtMost(value)
        return Taken(StarNectar(value - given), given)
    }

    /** 一行读数。 */
    fun readout(): String = "${value.toInt()}/$CAPACITY${if (depleted) "（已抽干）" else ""}"

    /**
     * 一次取蜜的结果。
     *
     * @param nectar 剩下的花蜜
     * @param given 实际给出的点数（0 = 已经抽干）
     */
    data class Taken(val nectar: StarNectar, val given: Float)

    companion object {
        /** 一朵天星花蜜可提供的饥饿点数（需求值 200）。 */
        const val CAPACITY: Float = 200f
    }
}
