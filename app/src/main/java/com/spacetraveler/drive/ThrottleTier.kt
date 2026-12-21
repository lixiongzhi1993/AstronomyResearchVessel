package com.spacetraveler.drive

import kotlin.math.pow

/**
 * 飞行速度档位。
 *
 * ## 为什么要分档
 *
 * 从"舱内 20 m"到"可观测宇宙 45 Gly"跨越约 **27 个数量级**（[ADR-0003] 已论证），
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
 * ## 定标依据（2026-11-15 负责人改需求后重定标）
 *
 * 旧规则（2026-11-03 – 2026-11-15）：**档位按天文结构层级划定**
 * （行星系跃迁 = 恒星系之间、星系跃迁 = 星系之间、团跃迁 = 团之间）。
 * 它有三个结构性缺陷：
 *
 * 1. 相邻两档之间留有 **25–700 倍的速度缺口**（4 ly/s → 2.8 kly/s），
 *    落在缺口里的距离没有任何一档"刚好合适"，只能以最高速一秒冲过去；
 * 2. 档位上限由**目标的天文层级**决定，于是"锁一个 24 kly 外的行星系"只能升到
 *    行星系跃迁（4 ly/s）—— 要飞 1.7 小时（2026-11-15 模拟器实测 27 893 s）；
 * 3. 想锁得更远只能加档，而每加一档就得再编一个"结构名"。
 *
 * 新规则（负责人原话）：
 *
 * > 将当前的跃迁档位升档由原本的天文结构尺度决定，改为**目标实际距离**决定档位。
 * > 最高档位最高速度要求 **20 分钟横跨可见宇宙直径**。但是有目标跃迁自动降档
 * > 依然是按照目标天文结构层级做降档。
 *
 * 于是这里改成一条**连续的几何阶梯**：
 *
 * ```
 * 每档 max/min = 10.4（逐档可改）      相邻两档首尾相接（本档 max == 上一档 min）
 * 底档 min    = 0.55 ly/s               顶档 max = 75.72 Mly/s
 * ```
 *
 * 顶档 max 由"20 分钟横跨直径"反推：可观测宇宙直径 90.87 Gly ÷ 1200 s ≈ 75.72 Mly/s。
 * 底档 min 沿用 0.55 ly/s（与旧行星系跃迁同值，短航段手感不变）。
 * 两者相差 8.14 个数量级，均分 8 档 ⇒ 每档比值 10.4（**不是整数 10**：既要留住
 * 0.55 的底、又要让顶档落在 20 分钟，比值只能由这两个端点反推；它逐档可改）。
 *
 * ## 档位名现在描述"这一段距离在宇宙里有多粗"，不是"捕获了哪一级结构"
 *
 * | 档 | 一分钟能飞完的距离（约） | 对应的宇宙尺度 |
 * | --- | --- | --- |
 * | 恒星际 | 33–343 ly | 邻近恒星 |
 * | 星区 | 343 ly–3.6 kly | 本星际云 / 古尔德带 |
 * | 星系内 | 3.6–37 kly | 星系盘 |
 * | 星系际 | 37–384 kly | 星系晕 / 卫星星系 |
 * | 星系群 | 384 kly–4 Mly | 本星系群 |
 * | 星系团 | 4–41 Mly | 室女座团 |
 * | 超星系团 | 41–430 Mly | 拉尼亚凯亚 |
 * | 可观测宇宙 | 430 Mly–4.5 Gly（最远 45 Gly 需 10 min） | 全宇宙 |
 *
 * 注意"档位名 ↔ 天文结构"不再一一对应：**档位是速度轴，结构是几何轴**。
 * 结构那一轴仍然由 `WarpDescent` 负责（抵达每级结构必须降一档），
 * 两者作用在一起才是玩家看到的时序（见 [com.spacetraveler.warp.WarpDescent]）。
 *
 * @property titleZh 中文名（HUD 与日志用）
 * @property titleEn 英文名（日志用，避免中文名改了日志就对不上）
 * @property speedUnit 速度读数的显示单位族（HUD / 日志用）
 */
enum class ThrottleTier(
    val titleZh: String,
    val titleEn: String,
    val speedUnit: SpeedUnit,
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
     * 后退上限为前进的一半，辅助推进器弱于主推力。
     */
    SUBLIGHT("亚光速", "SUBLIGHT", SpeedUnit.KILOMETERS_PER_SECOND),

    /**
     * 行星系超巡：0.01–100 AU。
     *
     * 上限 **200.1c**（原 2001c 的 1/10）；下限仍是 0.001c —— 下限不动是那次调整的硬约束，
     * 所以上限收窄之后本档的区间比从 2×10⁶ 降到 2×10⁵（对数映射照常工作）。
     *
     * 2001c 这个原始量级取自公开资料（1 AU 在 1c 下约 8.3 min）；
     * 实际最高速还会被**引力井限速**压住（`navigation.md` §1.1）。
     */
    SUPERCRUISE("行星系超巡", "SUPERCRUISE", SpeedUnit.LIGHT_SPEED),

    /** 恒星际跃迁：0.55–5.72 ly/s（一分钟 33–343 ly，邻近恒星之间）。 */
    JUMP_STELLAR("恒星际跃迁", "JUMP_STELLAR", SpeedUnit.LIGHT_YEARS_PER_SECOND),

    /** 星区跃迁：5.72–59.6 ly/s（一分钟 343 ly–3.6 kly，本星际云 / 古尔德带量级）。 */
    JUMP_SECTOR("星区跃迁", "JUMP_SECTOR", SpeedUnit.LIGHT_YEARS_PER_SECOND),

    /** 星系内跃迁：59.6–620 ly/s（一分钟 3.6–37 kly，横穿星系盘）。 */
    JUMP_GALACTIC("星系内跃迁", "JUMP_GALACTIC", SpeedUnit.LIGHT_YEARS_PER_SECOND),

    /** 星系际跃迁：620 ly–6.45 kly/s（一分钟 37–384 kly，星系晕 / 卫星星系）。 */
    JUMP_INTERGALACTIC("星系际跃迁", "JUMP_INTERGALACTIC", SpeedUnit.KILOLIGHT_YEARS_PER_SECOND),

    /** 星系群跃迁：6.45–67.2 kly/s（一分钟 384 kly–4 Mly，本星系群量级）。 */
    JUMP_GROUP("星系群跃迁", "JUMP_GROUP", SpeedUnit.KILOLIGHT_YEARS_PER_SECOND),

    /** 星系团跃迁：67.2–699 kly/s（一分钟 4–41 Mly，室女座团量级）。 */
    JUMP_CLUSTER("星系团跃迁", "JUMP_CLUSTER", SpeedUnit.KILOLIGHT_YEARS_PER_SECOND),

    /** 超星系团跃迁：0.699–7.28 Mly/s（一分钟 41–430 Mly，拉尼亚凯亚量级）。 */
    JUMP_SUPERCLUSTER("超星系团跃迁", "JUMP_SUPERCLUSTER", SpeedUnit.MEGALIGHT_YEARS_PER_SECOND),

    /**
     * 可观测宇宙跃迁：7.28–75.72 Mly/s，**最高档**。
     *
     * 顶速按"20 分钟横跨可观测宇宙直径"反推：90.87 Gly ÷ 1200 s ≈ 75.72 Mly/s。
     * 单条最远航段（半径 45.4 Gly）满杆 10 分钟飞完 —— 这就是玩家能经历的
     * "最漫长的跃迁"，再远也没有了（星表最远目标约 45 Gly）。
     */
    JUMP_OBSERVABLE("可观测宇宙跃迁", "JUMP_OBSERVABLE", SpeedUnit.MEGALIGHT_YEARS_PER_SECOND),
    ;

    /**
     * 是否是跃迁档（**不可转向、不可平移、无后退速度**）。
     *
     * 跃迁时飞船只有"向前"一个自由度：姿态由自动对准独占（`FlightSession.applyWarpAlignment`），
     * 平移在跃迁尺度上等于 0（见 `FlightControl.snapshot` 的输入归零）。
     */
    val isJump: Boolean get() = this != SUBLIGHT && this != SUPERCRUISE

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
            else -> jumpBandOf(ordinal - JUMP_FIRST_ORDINAL)
        }

    /**
     * 本档的**最高速**（ly/s）。只给"距离 → 档位"这类换算用，不要拿它当显示值。
     */
    val maxLightYearsPerSecond: Double
        get() = speedBandKmPerSecond().max / KILOMETERS_PER_LIGHT_YEAR

    /** 本档的**最高速**（km/s）。语义速度，可以直接喂给速度闭环。 */
    val maxKmPerSecond: Double
        get() = speedBandKmPerSecond().max

    companion object {

        /** 第一个跃迁档的序号（`SUBLIGHT` / `SUPERCRUISE` 之后的第一个）。 */
        private val JUMP_FIRST_ORDINAL: Int = JUMP_STELLAR.ordinal

        /**
         * 每个跃迁档的**最低速**（ly/s）。最后一档的最高速单列为 [JUMP_TOP_MAX_LY_PER_SECOND]。
         *
         * 这张表就是整条阶梯：`band[i] = [mins[i], mins[i+1])`，所以**相邻两档首尾相接**、
         * 不存在缺口。要调某一档的手感就改它的 min —— 但改完必须满足"上一档的 max
         * 等于本档的 min"（由本表结构自动成立）与"顶档最高速 = 75.72 Mly/s"
         * （`ThrottleTierTest` 会拦住破坏这两条不变量的改动）。
         *
         * 数值由 `r = (75.723e6 / 0.55)^(1/8) = 10.4077` 逐档乘出来，四舍五入到 4 位有效数字。
         */
        private val JUMP_BAND_MIN_LY_PER_SECOND =
            doubleArrayOf(
                0.55,
                5.724,
                59.58,
                620.0,
                6_453.0,
                67_170.0,
                699_100.0,
                7_276_000.0,
            )

        /**
         * 顶档最高速（ly/s）= 可观测宇宙直径 ÷ 20 min。
         *
         * 直径取 2 × 45 434 Mly（`StarMapView.SHELL_RADIUS_MPC = 13930` Mpc 的可观测半径）：
         * `90 868 Mly / 1 200 s = 75 723 Mly/s`。飞行包不能依赖星图包，所以这个数在这里
         * 复算一遍并写明来源；`StarMapScaleTest` 那边只锁星图自己的半径。
         */
        const val JUMP_TOP_MAX_LY_PER_SECOND = 75_723_000.0

        /** 光速（km/s）。精确值，不是近似。 */
        const val LIGHT_SPEED_KM_PER_SECOND = 299_792.458

        /** 一光年的公里数（`c × 儒略年 365.25 d`）。 */
        const val KILOMETERS_PER_LIGHT_YEAR = 9_460_730_472_580.8

        /** 亚光速前进上限（km/s）：**200**（2026-11-03 负责人指定，原为 0.01c ≈ 2998）。 */
        const val SUBLIGHT_FORWARD_MAX_KM_PER_SECOND = 200.0

        /** 亚光速后退上限（km/s，取正数表示幅度）。 */
        const val SUBLIGHT_REVERSE_MAX_KM_PER_SECOND = SUBLIGHT_FORWARD_MAX_KM_PER_SECOND / 2

        /** 超巡下限：0.001c ≈ 300 km/s。**不能为 0**（需求明确要求，见文档 §3.1），且本次不下调。 */
        const val SUPERCRUISE_MIN_KM_PER_SECOND = LIGHT_SPEED_KM_PER_SECOND * 0.001

        /**
         * 超巡上限：200.1c。
         *
         * 旧值 2001c 的 1/10（2026-11-03 "上限一律取 1/10"）。下限不动（0.001c），
         * 所以 `SUPERCRUISE_MIN = 300 km/s` 与亚光速上限 200 km/s 之间只剩 100 km/s 的空隙 ——
         * 升档时速度会往上跳一下，这是那次调整**明确允许**的（负责人原话）。
         */
        const val SUPERCRUISE_MAX_KM_PER_SECOND = LIGHT_SPEED_KM_PER_SECOND * 200.1

        /**
         * "距离 → 档位"用的参考航段时间（秒）。
         *
         * 与逼近调度的飞行段预算（10–100 s）同一个量级、取中值 60 s：一段距离 `d`
         * 需要的参考速度就是 `d / 60`，档位取"区间能装下这个速度"的那一档。
         * 于是**满杆巡航**飞完这段要 6–60 s，随后逼近段再把抵达收敛到 10–100 s 的预算里。
         */
        const val REFERENCE_TRANSIT_SECONDS = 60.0

        /** 全部跃迁档（顺序即升档顺序）。 */
        val jumpTiers: List<ThrottleTier> by lazy {
            entries.filter { it.isJump }
        }

        /**
         * **距离 → 该航段允许升到的最高档**（2026-11-15 新规则）。
         *
         * 取"区间能装下 `距离 ÷ [REFERENCE_TRANSIT_SECONDS]`"的最低一档：
         *
         * | 航段 | 参考速度 | 得到的档 |
         * | --- | --- | --- |
         * | 24 kly | 400 ly/s | 星系内跃迁（59.6–620 ly/s） |
         * | 330 kly | 5.5 kly/s | 星系际跃迁（620 ly/s–6.45 kly/s） |
         * | 45.4 Gly | 75.7 Mly/s | 可观测宇宙跃迁（顶档） |
         *
         * 比底档还近的航段返回底档（0.55 ly/s 起步，短航段就是几秒的事）；
         * 比顶档还远的航段返回顶档 —— 再快就违反"20 分钟横跨直径"这条硬标定。
         *
         * @param legLightYears 航段距离（光年）；非有限值 / 负值按 0 处理
         * @param referenceSeconds 参考航段时间（秒），`<= 0` 时退回 [REFERENCE_TRANSIT_SECONDS]
         * @return 档位；`legLightYears <= 0` 时返回 [JUMP_STELLAR]
         */
        fun tierForDistance(
            legLightYears: Double,
            referenceSeconds: Double = REFERENCE_TRANSIT_SECONDS,
        ): ThrottleTier {
            val distance = if (legLightYears.isFinite()) legLightYears.coerceAtLeast(0.0) else 0.0
            val seconds =
                if (referenceSeconds.isFinite() && referenceSeconds > 0.0) {
                    referenceSeconds
                } else {
                    REFERENCE_TRANSIT_SECONDS
                }
            val referenceLyPerSecond = distance / seconds
            var fallback = JUMP_STELLAR
            for (tier in entries) {
                if (!tier.isJump) continue
                fallback = tier
                if (referenceLyPerSecond <= tier.maxLightYearsPerSecond) return tier
            }
            return fallback
        }

        /**
         * 跃迁档阶梯的第 `index` 段（`0` = 第一个跃迁档）。
         *
         * @param index 段序号；超出范围时夹到两端（调用方不会越界，夹紧只是兜底）
         */
        private fun jumpBandOf(index: Int): SpeedBand {
            val mins = JUMP_BAND_MIN_LY_PER_SECOND
            val clamped = index.coerceIn(0, mins.size - 1)
            val minLy = mins[clamped]
            val maxLy = mins.getOrNull(clamped + 1) ?: JUMP_TOP_MAX_LY_PER_SECOND
            return SpeedBand(minLy * KILOMETERS_PER_LIGHT_YEAR, maxLy * KILOMETERS_PER_LIGHT_YEAR)
        }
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
 *
 * ## 为什么必须是对数映射
 *
 * 除亚光速外，每档速度区间都跨 1 个数量级以上（跃迁档约 10.4 倍，超巡约 2×10⁵ 倍）。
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
 * 跃迁 Min 点为零，整段正向。航程调度仍使用各档原有的正速度区间。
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
     * 杆位复位点。跃迁档在 Min，超巡中位仍有最低前进速度。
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
     * 亚光速与超巡有，跃迁档一律没有。
     */
    fun hasReverseSpeed(tier: ThrottleTier): Boolean = !tier.isJump

    /** 后退速度幅度。超巡按当前行星系的实际量程定标。 */
    fun reverseLimit(tier: ThrottleTier, band: SpeedBand): Double =
        when (tier) {
            ThrottleTier.SUBLIGHT -> ThrottleTier.SUBLIGHT_REVERSE_MAX_KM_PER_SECOND
            ThrottleTier.SUPERCRUISE -> band.max / 5.0
            else -> 0.0
        }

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
     * 后退时前进分量为零，避免把巡航下限叠加到负速度。降档意图另由 [isDownshiftRequested] 判断。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`（超出会被夹紧）
     * @param band 本档的速度区间；默认静态区间。行星系超巡按系尺度定标后由
     *   `FlightInputState` 传入（见 `SystemCruiseBand`）——**不传**会让小系里的目标速度
     *   仍是 200c，杆一推就飞出系外
     * @return 前进目标速度（km/s，`>= 0`）
     */
    fun forwardSpeedKmPerSecond(
        tier: ThrottleTier,
        position: Float,
        band: SpeedBand = tier.speedBandKmPerSecond(),
    ): Double {
        val clamped = position.coerceIn(0f, 1f)
        // 有后退区的档位，前进从零速点（正中）起算；没有后退区的档位，从降档档位边界起算
        val travelStart = travelStartPosition(tier)

        if (clamped < travelStart) return 0.0
        val travel = (clamped.toDouble() - travelStart) / (TRAVEL_ZONE_END.toDouble() - travelStart)
        return forwardAt(tier, band, travel)
    }

    internal fun forwardAt(tier: ThrottleTier, band: SpeedBand, travel: Double): Double {
        if (travel >= 1.0) return band.max
        if (tier.isJump && band.min > 0.0) {
            // 平移原指数曲线并重新定标，确保 Min 真正为零且刚离开 Min 不会跳到整档下限。
            return band.max * Math.expm1(Math.log(band.ratio) * travel) / (band.ratio - 1.0)
        }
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
     * 前进、后退分别归一，满后退始终显示为 -1。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`
     * @param band 本档速度区间（默认静态区间；超巡可被按系定标，见 [forwardSpeedKmPerSecond]）
     * @return `-1..1`，负值 = 后退
     */
    fun longitudinalFraction(
        tier: ThrottleTier,
        position: Float,
        band: SpeedBand = tier.speedBandKmPerSecond(),
    ): Float {
        val reverse = reverseSpeedKmPerSecond(tier, position, band)
        if (reverse < 0.0) {
            return (reverse / reverseLimit(tier, band)).toFloat().coerceIn(-1f, 0f)
        }
        return (forwardSpeedKmPerSecond(tier, position, band) / band.max)
            .toFloat()
            .coerceIn(0f, 1f)
    }

    /**
     * 后退速度（km/s，返回**负值**）。
     *
     * 亚光速用线性，超巡用对数
     * （区间跨 5 个数量级，线性会让 0.001c–1c 挤在最后一格）。
     *
     * @param tier 当前档位
     * @param position 滑块位置 `0..1`
     * @param band 本档速度区间（默认静态区间；超巡按系定标时由调用方传入）
     * @return 负的速度值；不在后退区（或在没有后退速度的档位）时返回 `0.0`
     */
    fun reverseSpeedKmPerSecond(
        tier: ThrottleTier,
        position: Float,
        band: SpeedBand = tier.speedBandKmPerSecond(),
    ): Double {
        if (!hasReverseSpeed(tier)) return 0.0
        val clamped = position.coerceIn(0f, 1f)
        if (clamped < DOWNSHIFT_ZONE_END || clamped >= ZERO_SPEED_POSITION) return 0.0
        // 后退区边界处为 0，降档档位边界处为满后退
        val out = (ZERO_SPEED_POSITION.toDouble() - clamped) / (ZERO_SPEED_POSITION.toDouble() - DOWNSHIFT_ZONE_END)
        return reverseAt(tier, band, out)
    }

    internal fun reverseAt(tier: ThrottleTier, band: SpeedBand, out: Double): Double {
        val limit = reverseLimit(tier, band)
        if (out >= 1.0) return -limit
        if (band.min <= 0.0 || band.min >= limit) return -limit * out
        return -(band.min * (limit / band.min).pow(out))
    }
}
