package com.spacetraveler.flight

import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.pow

/**
 * 飞行速度档位。
 *
 * ## 为什么要分档
 *
 * 从"舱内 20 m"到"星系团 1.8 Gly"跨越约 **25 个数量级**（[ADR-0003] 已论证），
 * 不是一个速度标量能覆盖的：同一个油门曲线既不可能让你在舷窗旁微调，
 * 又不可能让你跨出星系。所以按尺度切档，**每档只负责自己那一段**。
 *
 * 档位是**离散状态**，速度是**档内连续量**——这也是需求里
 * "摇杆行程决定速度"与"档位升档"能同时成立的原因。
 *
 * ## 档位之间的迁移不在这里
 *
 * 本枚举只描述"档位是什么、速度范围多大"。什么时候升档 / 降档、升档要不要充能，
 * 由 [ThrottleLever] 与后续的 `WarpTransit` 决定——**一个类型只承担一件事**，
 * 否则"改手感"和"改状态机"会互相牵连。
 *
 * ## 定标依据（不是随手拍的数）
 *
 * 2026-11-03 之前：跃迁三档共用"最低速跑完本档最远距离 ≈ 1 小时、最高速 ≈ 50 秒"，
 * 于是三档的 `max/min` 恒为 72。
 *
 * 2026-11-03 起改为**上限一律取旧值的 1/10、下限不动**（负责人明确）：
 * 原因是低速档的 0.01c（≈3000 km/s）让"贴着行星飞离"变成一秒钟甩出一个行星半径，
 * 视觉上天体被抽走而不是"慢慢变小"。上限按同一个比例收窄，
 * 等于把所有档的**快端**一起放慢，慢端手感不变。
 *
 * 代价（已记入 `docs/changes/2026-11-03-cruise-dropout-and-speed-caps.md` §5）：
 * 跃迁三档的 `max/min` 从 72 降到约 7，跑完本档最远距离的时间从 50 s 变成约 500 s；
 * 低速档与超巡档之间只剩 `200 → 300 km/s` 这一小段空隙，允许升档时速度跳变。
 *
 * @property titleZh 中文名（HUD 与日志用）
 * @property titleEn 英文名（日志 / 存档用，避免中文名改了存档就对不上）
 */
enum class ThrottleTier(
    val titleZh: String,
    val titleEn: String,
) {

    /**
     * 亚光速：舱内到近域。
     *
     * 前进上限 **200 km/s**（2026-11-03 负责人指定，原为 0.01c ≈ 2998 km/s）。
     *
     * ## 为什么是 200
     *
     * 亚光速是**唯一**会贴着天体表面飞的档：它的速度直接决定"天体在视野里变小的速率"。
     * 以地球为例，200 km/s 每秒只走掉半径的 3%，角径每秒变化约 1°——玩家能看着
     * 地表慢慢退成圆盘；而 3000 km/s 是每秒 47% 半径，角径每秒变化十几度，
     * 观感是"行星被猛地抽走"。VR 里这种突变会立刻被识别成"不是真的在飞"。
     *
     * 后退只有 50 km/s —— 辅助推进器弱于主推力，这个不对称是刻意的（能冲不能倒）。
     */
    SUBLIGHT("亚光速", "SUBLIGHT"),

    /**
     * 行星系超巡：0.01–100 AU。
     *
     * 上限 **200.1c**（原 2001c 的 1/10）；下限仍是 0.001c —— 下限不动是这次调整的硬约束，
     * 所以上限收窄之后本档的区间比从 2×10⁶ 降到 2×10⁵（对数映射照常工作）。
     *
     * 2001c 这个原始量级取自公开资料（1 AU 在 1c 下约 8.3 min）；
     * 实际最高速还会被**引力井限速**压住（`navigation.md` §1.1）。
     */
    SUPERCRUISE("行星系超巡", "SUPERCRUISE"),

    /**
     * 行星系跃迁：同一星系内，恒星系之间（4 ly – 2 kly）。
     *
     * 4 ly 是最近恒星（比邻星 4.24 ly）的量级；上限 2 kly 取银河系盘面直径的 2%，
     * 横穿整盘属于"星系跃迁"而不是这一档。
     */
    JUMP_SYSTEM("行星系跃迁", "JUMP_SYSTEM"),

    /**
     * 星系跃迁：同一星系团内，星系之间（0.1 – 10 Mly）。
     *
     * 10 Mly ≈ 本星系群直径；0.1 Mly 是"到最近矮星系"的量级。
     */
    JUMP_GALAXY("星系跃迁", "JUMP_GALAXY"),

    /**
     * 星系团跃迁：星系团之间（10 Mly – 1.8 Gly），**最高档**。
     *
     * 上限 1.8 Gly 不是可观测宇宙的边界（465 亿 ly），而是"团间跃迁"这个动作的
     * 合理量级——再远就该是超星系团层级，本项目明确不做那一级。
     */
    JUMP_CLUSTER("星系团跃迁", "JUMP_CLUSTER"),
    ;

    /**
     * 是否是跃迁档（**不可转向、不可平移、无后退速度**）。
     *
     * 跃迁时飞船只有"向前"一个自由度：姿态由自动对准独占（`FlightSession.applyWarpAlignment`），
     * 平移在跃迁尺度上等于 0（见 `FlightControl.snapshot` 的输入归零）。
     */
    val isJump: Boolean get() = this != SUBLIGHT && this != SUPERCRUISE

    /**
     * 这一档**跨越 / 捕获**的是哪一级天文结构；亚光速与超巡为 `null`。
     *
     * 三个跃迁档与三级结构一一对应（方案 §4）：行星系跃迁跨恒星系之间、
     * 星系跃迁跨星系之间、团跃迁跨团之间。越过目标后"锁更大一级结构"就是拿
     * **再上一档**的这个值去检索（见 `FlightSession.beginRelockManeuver`）——
     * 所以 JUMP_CLUSTER 返回 `GALAXY_CLUSTER`，而它的更高一档是 `null`（到顶，不再重锁）。
     */
    val jumpTargetKind: WarpTargetKind?
        get() =
            when (this) {
                SUBLIGHT, SUPERCRUISE -> null
                JUMP_SYSTEM -> WarpTargetKind.PLANETARY_SYSTEM
                JUMP_GALAXY -> WarpTargetKind.GALAXY
                JUMP_CLUSTER -> WarpTargetKind.GALAXY_CLUSTER
            }

    /**
     * 本档的速度区间（**语义速度**，km/s）。
     *
     * 用 km/s 作为唯一内部单位，而不是"每档自己的单位"：混用单位是这类代码最经典的
     * bug 来源（把 ly/s 当 km/s 算，差 9.46×10¹² 倍且看不出错）。
     * 显示时再由 [SpeedReading] 换算成玩家熟悉的单位。
     *
     * @return 前进方向的速度区间；[SpeedBand.min] 可能为 0（亚光速）
     */
    fun speedBandKmPerSecond(): SpeedBand =
        when (this) {
            SUBLIGHT -> SpeedBand(0.0, SUBLIGHT_FORWARD_MAX_KM_PER_SECOND)
            SUPERCRUISE -> SpeedBand(SUPERCRUISE_MIN_KM_PER_SECOND, SUPERCRUISE_MAX_KM_PER_SECOND)
            JUMP_SYSTEM -> SpeedBand(
                JUMP_SYSTEM_MIN_LY_PER_SECOND * KILOMETERS_PER_LIGHT_YEAR,
                JUMP_SYSTEM_MAX_LY_PER_SECOND * KILOMETERS_PER_LIGHT_YEAR,
            )
            JUMP_GALAXY -> SpeedBand(
                JUMP_GALAXY_MIN_KLY_PER_SECOND * 1_000.0 * KILOMETERS_PER_LIGHT_YEAR,
                JUMP_GALAXY_MAX_KLY_PER_SECOND * 1_000.0 * KILOMETERS_PER_LIGHT_YEAR,
            )
            JUMP_CLUSTER -> SpeedBand(
                JUMP_CLUSTER_MIN_MLY_PER_SECOND * 1_000_000.0 * KILOMETERS_PER_LIGHT_YEAR,
                JUMP_CLUSTER_MAX_MLY_PER_SECOND * 1_000_000.0 * KILOMETERS_PER_LIGHT_YEAR,
            )
        }

    companion object {
        /** 光速（km/s）。精确值，不是近似。 */
        const val LIGHT_SPEED_KM_PER_SECOND = 299_792.458

        /** 一光年的公里数（`c × 儒略年 365.25 d`）。 */
        const val KILOMETERS_PER_LIGHT_YEAR = 9_460_730_472_580.8

        /** 亚光速前进上限（km/s）：**200**（2026-11-03 负责人指定，原为 0.01c ≈ 2998）。 */
        const val SUBLIGHT_FORWARD_MAX_KM_PER_SECOND = 200.0

        /** 亚光速后退上限（km/s，取正数表示幅度）：辅助推进器，只有主推力的 1/4。 */
        const val SUBLIGHT_REVERSE_MAX_KM_PER_SECOND = 50.0

        /** 超巡下限：0.001c ≈ 300 km/s。**不能为 0**（需求明确要求，见文档 §3.1），且本次不下调。 */
        const val SUPERCRUISE_MIN_KM_PER_SECOND = LIGHT_SPEED_KM_PER_SECOND * 0.001

        /**
         * 超巡上限：200.1c。
         *
         * 旧值 2001c 的 1/10（2026-11-03 "上限一律取 1/10"）。下限不动（0.001c），
         * 所以 `SUPERCRUISE_MIN = 300 km/s` 与亚光速上限 200 km/s 之间只剩 100 km/s 的空隙 ——
         * 升档时速度会往上跳一下，这是这次调整**明确允许**的（负责人原话）。
         */
        const val SUPERCRUISE_MAX_KM_PER_SECOND = LIGHT_SPEED_KM_PER_SECOND * 200.1

        /** 行星系跃迁速度区间（ly/s）：2 kly ÷ 3600 s 与旧上限 40 的 1/10。 */
        const val JUMP_SYSTEM_MIN_LY_PER_SECOND = 0.55
        const val JUMP_SYSTEM_MAX_LY_PER_SECOND = 4.0

        /** 星系跃迁速度区间（kly/s）：10 Mly ÷ 3600 s 与旧上限 200 的 1/10。 */
        const val JUMP_GALAXY_MIN_KLY_PER_SECOND = 2.8
        const val JUMP_GALAXY_MAX_KLY_PER_SECOND = 20.0

        /** 星系团跃迁速度区间（Mly/s）：1.8 Gly ÷ 3600 s 与旧上限 36 的 1/10。 */
        const val JUMP_CLUSTER_MIN_MLY_PER_SECOND = 0.5
        const val JUMP_CLUSTER_MAX_MLY_PER_SECOND = 3.6
    }
}

/**
 * 一个速度区间（km/s）。
 *
 * `min` 可以为 0（亚光速）；`max` 必须 `> min`。
 */
data class SpeedBand(val min: Double, val max: Double) {

    init {
        require(max > min) { "速度区间必须 max > min，收到 min=$min max=$max" }
    }

    /** 区间比值（`max/min`）。亚光速的 `min = 0` 时无意义，返回 [Double.POSITIVE_INFINITY]。 */
    val ratio: Double get() = if (min <= 0.0) Double.POSITIVE_INFINITY else max / min
}

/**
 * 推力滑块（"纵向滑块"）的行程 → 档位内速度的映射。
 * 推力滑块（"纵向滑块"）的行程 → 档位内速度的映射。
 *
 * ## 为什么必须是对数映射
 *
 * 除亚光速外，每档速度区间都跨 1 个数量级以上（跃迁三档约 7 倍，超巡约 2×10⁵ 倍）。
 * 若用线性映射，滑块行程的前 90% 只覆盖最低速那一小段——整段行程几乎都挤在最慢端，
 * 想快一点就得推到底，根本没法微调。对数映射让**每一段行程覆盖相同的倍数**，
 * 于是"慢端微调"与"快端拉满"同时成立。
 *
 * ## 行程的四段（2026-11-01 改：**正中 = 零速**）
 *
 * ```
 *  0.00 ── 0.03   0.03 ─────────── 0.50 ─────────── 0.96   0.96 ── 1.00
 *   │  降档档位   │     后退区      │    前进行程     │         │   越界档
 *   └ 仅非亚光速   └ 仅亚光速/超巡   └ 对数映射        └ 速度停在 v_max
 *     有效          有真实后退       v_min…v_max
 * ```
 *
 * **零速点在正中（[ZERO_SPEED_POSITION]）**，不是"靠下一点"：杆的物理位置就是
 * "现在要多少速"，中间 = 停住，往上 = 前进，往下 = 后退。理由有两条：
 *
 * 1. **可读性**：一根杆的中间在视觉上天然被读作"中性位"；零速点放在 12% 处时，
 *    玩家看到的"居中"其实是在后退，第一次上手必然误判。
 * 2. **对称**：后退区与前进行程等分半根杆，来回推的距离一样，
 *    不会出现"往前推 84% 的行程、往后只有 9%"这种手感不对称。
 *
 * 代价：跃迁档没有后退速度（需求明确要求），它们的前进行程仍然从
 * [DOWNSHIFT_ZONE_END] 起算 —— 也就是**跃迁档的杆是整根前进的**。
 * 这不是疏忽：跃迁中"停住"在物理上不存在（最快也要 `v_min`），
 * 硬把半根杆做成空档只会让跃迁时半个行程没反应。
 * 界面用 [travelStartPosition] 画分区色带，两种档位各自正确。
 *
 * - **降档档位**：需求里"向后独立档，仅在非低速状态可用，用于速度降档"。
 *   它是**意图**而不是速度，所以位置 `< [DOWNSHIFT_ZONE_END]` 在亚光速以外一律
 *   被解读为"请求降档"，由上层（`TierController` / `WarpTransit`）决定怎么降。
 * - **后退区**：只有亚光速与超巡有真实后退速度。
 * - **前进行程**：本档 `v_min … v_max` 的对数映射（亚光速用平方曲线）。
 * - **越界档**：速度停在 `v_max`，由上层决定要不要升档。
 */
object ThrottleLever {

    /** 降档档位的结束位置（滑块行程比例，0–1）。 */
    const val DOWNSHIFT_ZONE_END = 0.03f

    /**
     * 零速位置（滑块行程比例，0–1）：杆的正中。
     *
     * 它同时是**后退区与前进行程的分界**：低于它是后退，高于它是前进。
     * 界面默认摆在这里（`FlightInputState` 的初始杆位、全停的复位位）。
     */
    const val ZERO_SPEED_POSITION = 0.5f

    /** 前进行程的结束位置；再往上就是越界档（滑块行程比例，0–1）。 */
    const val TRAVEL_ZONE_END = 0.96f

    /**
     * 该档位"前进行程"的起点位置。
     *
     * 有真实后退的档位从 [ZERO_SPEED_POSITION] 起算；跃迁档没有后退区，
     * 从 [DOWNSHIFT_ZONE_END] 起算（整根杆都是前进）。
     *
     * @param tier 档位
     * @return 前进行程的起点（滑块行程比例）
     */
    fun travelStartPosition(tier: ThrottleTier): Float =
        if (hasReverseSpeed(tier)) ZERO_SPEED_POSITION else DOWNSHIFT_ZONE_END

    /**
     * 该档位"推力杆行程零点"的位置：推到这里是零速（跃迁档是最低速）。
     *
     * 与 [travelStartPosition] 是同一个数，分开命名是因为**语义不同**：
     * 一个说"前进从哪开始"，一个说"复位到哪"。合并之后调用处读不懂。
     *
     * @param tier 档位
     */
    fun zeroPosition(tier: ThrottleTier): Float = travelStartPosition(tier)

    /**
     * 滑块是否处在越界档（"无限加速档"）区。
     *
     * @param position 滑块位置 `0..1`（超出会被夹紧）
     */
    fun isOverdrive(position: Float): Boolean = position.coerceIn(0f, 1f) > TRAVEL_ZONE_END

    /**
     * 是否请求降档。
     *
     * 亚光速已经是最低档，所以**亚光速下这一段不表示降档**（表示后退的尽头）。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`
     */
    fun isDownshiftRequested(tier: ThrottleTier, position: Float): Boolean =
        tier != ThrottleTier.SUBLIGHT && position.coerceIn(0f, 1f) < DOWNSHIFT_ZONE_END

    /**
     * 该档位是否有真实的后退速度。
     *
     * 亚光速与超巡有（需求：超巡"前进与后退绝对值相同"）；跃迁档一律没有。
     */
    fun hasReverseSpeed(tier: ThrottleTier): Boolean = !tier.isJump

    /**
     * 杆是否停在**降档档位**（`< DOWNSHIFT_ZONE_END`）。
     *
     * 这一段是"意图"而不是速度：它是请求降档，或（已在最低档时）**保持当前速度**。
     * 见 `FlightInput.holdsForwardSpeed`。
     *
     * @param position 滑块位置 `0..1`
     */
    fun isInDownshiftZone(position: Float): Boolean =
        position.coerceIn(0f, 1f) < DOWNSHIFT_ZONE_END

    /**
     * 减速行程（`0..1`）：杆**从远端（越界档起点）往回拉了多少**。
     *
     * ## 映射规则（负责人 2026-11-01 明确）
     *
     * > 减速的加速度以油门距离远端的行程来计算（即距离 0 速度区越近，减速的加速度越大）。
     *
     * 所以：
     *
     * | 杆位 | 行程 | 手感 |
     * | --- | --- | --- |
     * | 越界档（`≥ 0.96`） | 1 | 满推 = 满推力，两个方向都能立刻改速 |
     * | 刚好在越界档下沿（`0.96`） | 0 | 往回拉一丝 = 几乎不减速（微调） |
     * | 零速点（`0.50` / 跃迁档 `0.03`） | 1 | 拉到底 = 满行程刹车 |
     * | 降档档位 | 1 | 拉到底 = 满行程刹车 |
     *
     * 这解释了为什么"加速度式的杆"必须区分两个行程：**加速看离得多远，减速看拉回多少**。
     * 两者是同一个物理量在不同方向的读法，但数值不相等（杆位 0.7 时前进行程 0.43、
     * 减速行程 0.57），所以不能共用一个函数。
     *
     * @param tier 当前档位（决定零速点在哪）
     * @param position 滑块位置 `0..1`
     * @return 减速行程 `0..1`
     */
    fun brakeFraction(tier: ThrottleTier, position: Float): Float {
        val clamped = position.coerceIn(0f, 1f)
        if (clamped < DOWNSHIFT_ZONE_END) return 1f
        // 越界档 = 满推：此时若速度仍在下降（例如刚升档还没爬满），按满推力算，
        // 否则杆明明推在最高处却"刹不住"，读起来像控件失灵。
        if (clamped > TRAVEL_ZONE_END) return 1f
        val span = TRAVEL_ZONE_END - zeroPosition(tier)
        if (span <= 0f) return 1f
        return ((TRAVEL_ZONE_END - clamped) / span).coerceIn(0f, 1f)
    }

    /**
     * 推力杆的**操控行程**（`0..1`）：杆离本档"零速点"有多远。
     *
     * ## 它决定加速度，不决定速度
     *
     * 速度由 [forwardSpeedKmPerSecond] / [reverseSpeedKmPerSecond] 给出；
     * 本函数给的是"要多快到位"（`AccelerationModel` 的加速度系数）。
     * 两者都用杆位算，但**不是同一个量**：亚光速行程中段的速度是上限的 25%
     * （平方曲线），行程却是 50% —— 这正是"慢段好微调、快段有推力"的来源。
     *
     * - 前进行程：`(位置 − 起点) ÷ (越界档起点 − 起点)`；
     * - 后退区：`(零速点 − 位置) ÷ (零速点 − 降档档位边界)`；
     * - 越界档 / 降档档位：按满行程算（那是"要用最大推力"的表达）。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`
     * @return 行程 `0..1`
     */
    fun travelFraction(tier: ThrottleTier, position: Float): Float {
        val clamped = position.coerceIn(0f, 1f)
        if (clamped < DOWNSHIFT_ZONE_END) return 1f
        val travelStart = travelStartPosition(tier)
        if (clamped < travelStart) {
            val reverseSpan = travelStart - DOWNSHIFT_ZONE_END
            if (reverseSpan <= 0f) return 0f
            return ((travelStart - clamped) / reverseSpan).coerceIn(0f, 1f)
        }
        val span = TRAVEL_ZONE_END - travelStart
        if (span <= 0f) return 1f
        return ((clamped - travelStart) / span).coerceIn(0f, 1f)
    }

    /**
     * 把滑块位置换算成本档的**前进**目标速度（km/s）。
     *
     * 跃迁档在降档档位里也返回 `v_min`（因为它没有别的物理解释），
     * 是否真的降档由 [isDownshiftRequested] 判断 —— **速度与意图分开返回**，
     * 上层不会因为"读到 0 速度"而误判成"驾驶员要停"。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`（超出会被夹紧）
     * @return 前进目标速度（km/s，`>= 0`）
     */
    fun forwardSpeedKmPerSecond(tier: ThrottleTier, position: Float): Double {
        val clamped = position.coerceIn(0f, 1f)
        val band = tier.speedBandKmPerSecond()
        // 有后退区的档位，前进从零速点（正中）起算；没有后退区的档位，从降档档位边界起算
        val travelStart = travelStartPosition(tier)
        val travel =
            ((clamped - travelStart) / (TRAVEL_ZONE_END - travelStart)).toDouble().coerceIn(0.0, 1.0)
        if (travel <= 0.0) return band.min
        if (band.min <= 0.0) {
            // 亚光速：从 0 起，用平方曲线让低速段好微调（对数在 0 处发散）
            return band.max * travel * travel
        }
        // 其余档位：对数映射，每段行程覆盖相同倍数
        return band.min * (band.max / band.min).pow(travel)
    }

    /**
     * 把滑块位置换算成 `-1..1` 的前后**比例**（只给显示与"归一化"用）。
     *
     * ## 为什么动力学不再吃它
     *
     * 档位化飞行要求绝对速度：超巡上限 200.1c，用 `比例 × 巡航速度` 表达需要
     * 一个专门为档位服务的倍率，等于把档位偷渡进动力学。所以
     * `FlightInput.targetForwardSpeedKmPerSecond` 直接给 km/s，
     * 本方法只服务于"HUD 上那一格进度"这类读比例的地方。
     *
     * 归一化必须按**本档量程**：亚光速后退只有 50 km/s，若按本档上限 200 归一，
     * "满后退"只值 25% 比例，HUD 看起来像没反应。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`
     * @return `-1..1`，负值 = 后退
     */
    fun longitudinalFraction(tier: ThrottleTier, position: Float): Float {
        val reverse = reverseSpeedKmPerSecond(tier, position)
        if (reverse < 0.0) {
            val reference =
                if (tier == ThrottleTier.SUBLIGHT) {
                    ThrottleTier.SUBLIGHT_REVERSE_MAX_KM_PER_SECOND
                } else {
                    tier.speedBandKmPerSecond().max
                }
            return (reverse / reference).toFloat().coerceIn(-1f, 0f)
        }
        return (forwardSpeedKmPerSecond(tier, position) / tier.speedBandKmPerSecond().max)
            .toFloat()
            .coerceIn(0f, 1f)
    }

    /**
     * 后退速度（km/s，返回**负值**）。
     *
     * 亚光速用线性（量程只有 50 km/s，线性已经够用）；超巡用对数
     * （区间跨 5 个数量级，线性会让 0.001c–1c 挤在最后一格）。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`
     * @return 负的速度值；不在后退区（或在没有后退速度的档位）时返回 `0.0`
     */
    fun reverseSpeedKmPerSecond(tier: ThrottleTier, position: Float): Double {
        if (!hasReverseSpeed(tier)) return 0.0
        val clamped = position.coerceIn(0f, 1f)
        if (clamped < DOWNSHIFT_ZONE_END || clamped >= ZERO_SPEED_POSITION) return 0.0
        // 后退区边界处为 0，降档档位边界处为满后退
        val out =
            ((ZERO_SPEED_POSITION - clamped) / (ZERO_SPEED_POSITION - DOWNSHIFT_ZONE_END))
                .toDouble()
                .coerceIn(0.0, 1.0)
        val band = tier.speedBandKmPerSecond()
        return if (band.min <= 0.0) {
            -ThrottleTier.SUBLIGHT_REVERSE_MAX_KM_PER_SECOND * out
        } else {
            -(band.min * (band.max / band.min).pow(out))
        }
    }
}
