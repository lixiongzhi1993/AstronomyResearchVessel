package com.spacetraveler.surface

import com.spacetraveler.planet.BodyScale
import kotlin.math.abs

/**
 * 天体的**表现分带**（`design/landing-and-terrain.md` §2）。
 *
 * ## 为什么按张角分、不按距离分
 *
 * 同一个"20 km"对 0.4 R⊕ 的岩石行星与 13 R⊕ 的气巨完全不是一回事：前者已经贴地，
 * 后者还在高空。张角 `θ = asin(R/(R+h))` 把两者统一到"它在我视野里占多大"这一个量上，
 * 所以每个玩家看到的"变大过程"手感和阈值都一致。
 *
 * 顺序即层级：`ordinal` 越大越靠近地表。这个顺序被 [SurfaceBandSelector] 的回滞算法依赖，
 * **不要在中间插新带**（会让已经落盘的回滞语义悄悄变掉）。
 */
enum class SurfaceBand(
    /** 日志 / 调试面板用的中文名。 */
    val title: String,
    /** 这一带是否有**真实地形几何**（立方球分块）。 */
    val hasRealTerrain: Boolean,
) {
    /** `θ < 12°`：现有 impostor 贴片（实心圆面 + 外发光），无地形、无碰撞。 */
    T0_IMPOSTOR("远域贴片", hasRealTerrain = false),

    /** `12° ≤ θ < 60°`：低模球面代理，保角径与相位，无地形、无碰撞。 */
    T1_SPHERE_PROXY("球面代理", hasRealTerrain = false),

    /** `60° ≤ θ < 85°`：以玩家下点为心的粗 LOD 球面壳，真实曲率，无碰撞。 */
    T2_SHELL_BAND("曲壳带", hasRealTerrain = false),

    /** `θ ≥ 85°`：真实分块地形 + 解析高度场碰撞。 */
    T3_TERRAIN("地形带", hasRealTerrain = true),

    /** `h ≤ 5 m`：落地 / 悬停俯瞰。地形与碰撞同 T3，差别在飞行约束与界面。 */
    T4_TOUCHDOWN("落地", hasRealTerrain = true),
    ;

    /** 这一带是否做**体积碰撞**（解析高度场）。与 [hasRealTerrain] 同生死：没地形就没碰撞。 */
    val hasCollision: Boolean get() = hasRealTerrain

    companion object {
        /** 按层级从远到近排好的列表，供回滞算法按下标移动。 */
        val LADDER: List<SurfaceBand> = entries.toList()
    }
}

/**
 * 分带的**角度边界**（度）与回滞、淡入常量。
 *
 * 三个角度值来自 `design/landing-and-terrain.md` §2 的表，换算出的地球高度见该节；
 * 换任何一个都要同时改那张表，否则"文档说 985 km、代码按 800 km 切"。
 */
object SurfaceBandSpec {

    /** T0 → T1 边界（度）。地球对应高度 24,272 km。 */
    const val T0_T1_BOUNDARY_DEG = 12.0

    /** T1 → T2 边界（度）。地球对应高度 985.6 km。 */
    const val T1_T2_BOUNDARY_DEG = 60.0

    /** T2 → T3 边界（度）。地球对应高度 24.3 km。 */
    const val T2_T3_BOUNDARY_DEG = 85.0

    /**
     * 回滞半宽（度）：**进入**一带要多越过边界这么多，**退出**要少这么多。
     *
     * 为什么是 2°：悬停在边界附近时，姿态抖动会让张角来回穿过边界；
     * 不带回滞就会反复重建整层（`create` 是 0.66–1.0 s/次，S0 实测），表现为画面卡死。
     * 2° 在 T2→T3 边界（85°）上对应地球高度约 ±19%（22→27 km），人看不出"这段为什么不换"，
     * 但足以吞掉抖动。
     */
    const val BAND_HYSTERESIS_DEG = 2.0

    /**
     * 换带时**不做**交叉淡入（2026-11-13 决定，见 `docs/changes/2026-11-13-t1-t2-handover.md`）。
     *
     * 历史：这里曾有一个 `CROSS_FADE_SECONDS = 0.4`，KDoc 写着"ADR-0003 §2.3 要求角尺寸
     * 不变地换模型"。但全工程**没有任何代码读它** —— T1 球面代理换 T2 窗面贴图是同一帧
     * 硬切。留一个没人用的常数比"明确不做"更糟：读代码的人会以为淡入已经实现。
     *
     * 现在真实的交接手段是**内容就绪**而不是时间淡入：T2 窗面在拿到这一颗天体的第一张
     * 贴图之前保持隐藏、球面代理继续画（`PortholeSpace.showSurfaceView`），
     * 所以切换不会露出黑方块，只是"球 → 铺满窗的地表"这一帧仍然是一次跳变。
     * 真要淡入，需要双份绘制 + 材质 alpha 动画，属独立设计项（ADR-0003 §2.3 已改口径）。
     */

    /**
     * 落地带（T4）的进入高度（米）。
     *
     * 5 m 是产品给的**降落模式**悬停高度（R5）：再低就看不清下方的地形结构，再高就不算"贴地"。
     * **2026-11-24 口径**：这个 5 m 是**驾驶舱地面**到地表接触面的高度，**不是**飞船底部 /
     * 起落架高度；飞船整机按起落架真实接地站到地形上（`ShipLandingGear`），两者永不相减。
     *
     * **2026-11-19 起飞行模式到不了这一带**：飞行模式的碰撞地板是
     * `SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M`（100 m），贴到 100 m 就重置回 100 m。
     * 只有降落模式会固定在地面 5 m 并锁存（驾驶台「降落」按钮 / `landing start`），那时才会进入 T4。
     */
    const val TOUCHDOWN_ALTITUDE_M = 5.0

    /**
     * 落地带的**退出**倍数：高度要涨到 `5 m × 2 = 10 m` 才退回 T3。
     *
     * 为什么用倍数而不是绝对米数：门槛是 5 m，抖动来自悬浮控制（约 ±0.5 m），
     * 2 倍既够吞掉抖动，又不会让人"抬一下还在落地视图里"。
     */
    const val TOUCHDOWN_EXIT_FACTOR = 2.0

    /** 落地带的退出高度（米），由 [TOUCHDOWN_ALTITUDE_M] × [TOUCHDOWN_EXIT_FACTOR] 派生。 */
    const val TOUCHDOWN_EXIT_ALTITUDE_M = TOUCHDOWN_ALTITUDE_M * TOUCHDOWN_EXIT_FACTOR

    /**
     * 第 [index] 带与第 [index]+1 带之间的角度边界（度）。
     *
     * 只定义前三条：T3 → T4 不是角度边界（5 m 处张角已是 89.93°），而是高度边界。
     *
     * @param index 0 = T0|T1、1 = T1|T2、2 = T2|T3
     * @return 边界角度（度）；[index] 越出 0..2 时返回 null
     */
    fun boundaryDeg(index: Int): Double? =
        when (index) {
            0 -> T0_T1_BOUNDARY_DEG
            1 -> T1_T2_BOUNDARY_DEG
            2 -> T2_T3_BOUNDARY_DEG
            else -> null
        }

    /**
     * 同上，但直接给**弧度** —— 比较一律在这里做。
     *
     * 为什么不"先转成度再比"：`Math.toDegrees(Math.toRadians(60.0))` **不保证**正好等于 60.0
     * （实测末位差 1 ulp），于是"恰好 60° 属于哪一带"会随调用顺序变化。
     * 换算只在比较前做一次，边界值与输入值用同一个 `toRadians`，才能做到"边界值归属确定"。
     *
     * @param index 0 = T0|T1、1 = T1|T2、2 = T2|T3
     * @return 边界弧度；[index] 越出 0..2 时返回 null
     */
    fun boundaryRad(index: Int): Double? = boundaryDeg(index)?.let(Math::toRadians)

    /** 回滞半宽（弧度），由 [BAND_HYSTERESIS_DEG] 换算一次。 */
    val hysteresisRad: Double get() = Math.toRadians(BAND_HYSTERESIS_DEG)
}

/**
 * 无回滞的**纯函数选带**：只根据当前状态算出"物理上应该在哪一带"。
 *
 * 用途：首帧、传送 / 调试跳转、单测。**日常每帧不要直接用它** —— 它会在边界上抖，
 * 用 [SurfaceBandSelector]。
 */
object SurfaceBandRules {

    /**
     * 按张角与高度选带（无回滞）。
     *
     * 判定顺序先高度后角度：`h ≤ 5 m` 一定是 T4，不必再比角度。
     *
     * @param halfAngleRad 天体半角（弧度），来自 [BodyScale.halfAngleRad]
     * @param altitudeM 离平均球面的高度（米）
     */
    fun bandOf(halfAngleRad: Double, altitudeM: Double): SurfaceBand {
        if (altitudeM <= SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M) return SurfaceBand.T4_TOUCHDOWN
        // 边界值（恰好 12° / 60° / 85°）归属于**更近**的一带，与 §2 表里的 `≤` / `≥` 一致
        return when {
            halfAngleRad < (SurfaceBandSpec.boundaryRad(0) ?: 0.0) -> SurfaceBand.T0_IMPOSTOR
            halfAngleRad < (SurfaceBandSpec.boundaryRad(1) ?: 0.0) -> SurfaceBand.T1_SPHERE_PROXY
            halfAngleRad < (SurfaceBandSpec.boundaryRad(2) ?: 0.0) -> SurfaceBand.T2_SHELL_BAND
            else -> SurfaceBand.T3_TERRAIN
        }
    }
}

/**
 * 带**回滞**的分带选择器：唯一一处决定"现在在哪一带"的地方。
 *
 * ## 为什么要有状态
 *
 * 回滞的定义就是"答案依赖上一次的答案"：从 T0 升到 T1 要越过 `12° + 2°`，
 * 从 T1 降回 T0 要退到 `12° − 2°`。所以纯函数不够，必须记一个当前带。
 *
 * ## 线程与所有权
 *
 * 只由渲染侧/组合根的单一线程每帧调用（`modular-decoupling.mdc` §三：单一所有者）。
 * 它不持有任何 SDK 对象，可以在 JVM 单测里完整覆盖 —— 这也是把它从渲染里拆出来的理由。
 *
 * @param initial 起始带。产品开局在天上，默认 [SurfaceBand.T0_IMPOSTOR]
 */
class SurfaceBandSelector(initial: SurfaceBand = SurfaceBand.T0_IMPOSTOR) {

    /** 当前所在带。外部只读；换带只能经由 [update] / [reset]。 */
    var current: SurfaceBand = initial
        private set

    /**
     * 推进一帧，返回本帧结束时的带。
     *
     * 两条规则：
     *
     * 1. **连续飞行**（常态）：换带要"越过边界 + 回滞" —— 向上（角度变大）要 `≥ 边界 + 2°`，
     *    向下要 `≤ 边界 − 2°`。这样姿态抖动不会把带抖来抖去。
     * 2. **不连续跳转**（抵达 / 传送 / 调试）：一次跨两带以上时**直接采用**物理带。
     *    回滞存在的意义是"吞掉边界附近的抖动"，而"从 0° 直接到 86°"不是抖动；
     *    若也走回滞，86° 的抵达（地球约 15.6 km 高空）会被卡在曲壳带，
     *    直到角度涨到 87°（约 8.7 km 高）才进地形 —— 玩家在这 7 km 里看到的是粗糙壳。
     *
     * @param halfAngleRad 天体半角（弧度）
     * @param altitudeM 离平均球面的高度（米）
     * @return 本帧结束时的带（与 [current] 相同）
     */
    fun update(halfAngleRad: Double, altitudeM: Double): SurfaceBand {
        val raw = SurfaceBandRules.bandOf(halfAngleRad, altitudeM)

        // 跳两带以上 = 不连续，不适用回滞
        if (abs(raw.ordinal - current.ordinal) >= DISCONTINUITY_BAND_JUMP) {
            current = raw
            return raw
        }

        // 已在落地带：要抬到退出高度才退回 T3（5 m 进、10 m 出）
        if (current == SurfaceBand.T4_TOUCHDOWN) {
            if (altitudeM <= SurfaceBandSpec.TOUCHDOWN_EXIT_ALTITUDE_M) return SurfaceBand.T4_TOUCHDOWN
            return advanceAngular(SurfaceBand.T3_TERRAIN, halfAngleRad)
        }

        val band = advanceAngular(current, halfAngleRad)
        // 进入落地带只看高度：T3 之上没有角度边界
        if (band == SurfaceBand.T3_TERRAIN && altitudeM <= SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M) {
            current = SurfaceBand.T4_TOUCHDOWN
            return SurfaceBand.T4_TOUCHDOWN
        }
        return band
    }

    /**
     * 在 T0–T3 这条角度梯子上按回滞移动，返回新带。
     *
     * 落地带不在这条梯子上（它由高度决定），所以这里的上界是 [SurfaceBand.T3_TERRAIN]。
     *
     * @param from 起始带（调用方保证不是 T4）
     * @param halfAngleRad 天体半角（弧度）
     */
    private fun advanceAngular(from: SurfaceBand, halfAngleRad: Double): SurfaceBand {
        var index = from.ordinal.coerceAtMost(SurfaceBand.T3_TERRAIN.ordinal)
        val hysteresis = SurfaceBandSpec.hysteresisRad

        // 向上换带：必须越过 "边界 + 回滞"。T3 之上没有角度边界，所以最多走到 T3 的下标。
        while (index < SurfaceBand.T3_TERRAIN.ordinal) {
            val boundary = SurfaceBandSpec.boundaryRad(index) ?: break
            if (halfAngleRad < boundary + hysteresis) break
            index++
        }

        // 向下换带：必须退到 "边界 − 回滞" 以下
        while (index > 0) {
            val boundary = SurfaceBandSpec.boundaryRad(index - 1) ?: break
            if (halfAngleRad > boundary - hysteresis) break
            index--
        }

        val band = SurfaceBand.LADDER[index]
        current = band
        return band
    }

    /**
     * 强制把带设为 [band]（传送、从降落伞模式返回、调试跳转之后用）。
     *
     * 不做回滞判断：调用方明确知道"现在就在这一带"。
     * 注意 [update] 已经能识别"跨两带以上"的不连续跳转，所以**忘了调它也不会错位**；
     * 它只用于"跳一档但要立即生效"的场合（例如恰好落在边界内侧）。
     */
    fun reset(band: SurfaceBand) {
        current = band
    }

    private companion object {
        /**
         * 一帧内跨几带就视为"不连续跳转"、跳过回滞。
         *
         * 取 2：连续飞行时一帧（16 ms）内张角变化远小于一带的宽度（T2→T3 是 25°）。
         * 地球轨道上以 50 m/s 下降，一帧只改 0.8 m 高度，对应张角变化约 1e-5°。
         * 所以"跨两带"只可能来自抵达 / 传送 / 调试注入，不是飞行本身。
         */
        const val DISCONTINUITY_BAND_JUMP = 2
    }
}
