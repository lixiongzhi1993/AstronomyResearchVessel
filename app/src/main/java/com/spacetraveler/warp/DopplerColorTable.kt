package com.spacetraveler.warp

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln

/**
 * 多普勒色相的**一维查表**：`D → 0xRRGGBB`。
 *
 * ## 为什么一维就够（这是本表能成立的全部理由）
 *
 * [RelativisticDoppler.neutralObserved] 的输入只有两样：固定的基色
 * [RelativisticDoppler.NEUTRAL_SKY_RGB]，以及 `D`。温度用的是 `T₀·D`、反射率按 `λ·D` 取样
 * ⇒ 整条光谱只被 `D` 缩放一次；后面的归一化 + 色相夸张 + sRGB 编码也都只吃这次的结果。
 * `D` 本身由 `(β, cosθ)` 合成，但**合成之后这两者不可分**。
 *
 * 所以"逐顶点 81 波段两遍积分"与"按 `D` 查表"是同一个函数的两种实现，
 * 后者把每次重建的 `≈ 1300 次 exp` 换成 4 次数组读 + 3 次 `pow`。
 * 二维 `(β, cosθ)` 表反而更差：64 × 128 项要 1.6 s 建完，而一维 513 项只要 ≈ 30 ms。
 *
 * ## 表里存什么
 *
 * 每节点 4 个 float：`r`、`g`、`b`（线性 sRGB，已除以白平衡基准）+ `相对亮度 y/y_ref`。
 * 存线性分量而不是 8-bit 色：编码前的那一步（归一化 / 色相夸张 / 夹紧）在 8-bit 上有折角，
 * 对**线性值**插值再走同一段收尾，才能与现场积分逐位对齐。
 *
 * ## 边界（**不许跨阈值插值**）
 *
 * `D` 小于"可见光近零"的临界值时，设计和实现都退回 [RelativisticDoppler.DEEPEST_RED_RGB]，
 * 跨过这个点颜色会从深红跳到饱和红 —— 那是设计上的硬跳变，不是插值误差。
 * 所以临界值在建表时用二分**精确定位**，查表时先判阈值再插值，绝不把跳变抹成渐变。
 *
 * ## 精度（单测锁，2026-12-10 实测）
 *
 * 513 节点线性插值对 4 000–20 000 个 `D` 采样（覆盖 `log D` 全域）：
 * **99.9% 的点逐位相同**；一般区间 8-bit 偏差 ≤ 2 级；只有唯一的拐点窄带
 * （`D ≈ 0.936`，蓝通道刚脱离"被色相夸张压到 0"的夹紧区，`|ΔD/D| < 2%`）≤ 5 级。
 *
 * 为什么拐点最差：那一段显示蓝通道是 `2.2·b_ratio − 1.2` 从 0 起步的斜坡，
 * sRGB 编码在近零处斜率约 12.9 ⇒ 线性插值 0.3% 的绝对误差会被放大成十几级 8-bit。
 * 唯一能压住它的办法是加密节点（129 → 257 → 513 实测 23 → 14 → 5 级）。
 * 该窄带在画面上是一条亚度级的环带，且两片水幕本身是渐变加法层 ⇒ 不作为缺陷处理。
 *
 * ## 构建时机
 *
 * 建表是一次性成本（JVM ≈ 30 ms，模拟器同量级），**不在主线程热路径里付**：
 * `PortholeEditorHost` 在 `init` 里用一个后台线程调 [warmUp]，第一次跃迁帧用的就是建好的表。
 * 懒加载仍然保留（单测与调试不必先预热），只是会把这 30 ms 记在第一个调用者头上。
 *
 * ## 线程
 *
 * 表一旦建好就是只读的 FloatArray，可被任意线程并发读；建表用双重检查锁，
 * [isWarm] 可无锁读。纯函数、无隐藏状态：同一 `D` 永远给同一颜色。
 */
internal object DopplerColorTable {

    /**
     * 表的节点数（`log D` 等分）。
     *
     * 513 是实测定出来的，不是取整：拐点窄带的 8-bit 偏差随节点数按二阶收敛
     * （129 → 23 级、257 → 14 级、513 → 5 级）。再多收益不明显，而建表时间线性涨。
     * 表本体 `513 × 4 × 4 B ≈ 8 KB`，常驻 L1/L2 无压力。
     */
    const val KNOT_COUNT: Int = 513

    /**
     * 表覆盖的最小 `D`：顶档 `β = 0.9999` 的正后方。
     *
     * 取值不是常量而是从 [RelativisticDoppler.dopplerFactor] 算出来的 —— 万一以后
     * `BETA_TOP_WARP` 改了，表会自动跟着走，不会留下"表覆盖不到某个方向"的暗坑。
     */
    private val minimumDoppler: Float
        get() = RelativisticDoppler.dopplerFactor(RelativisticDoppler.BETA_TOP_WARP, -1f)

    /** 表覆盖的最大 `D`：顶档的正前方（≈ 141.4）。 */
    private val maximumDoppler: Float
        get() = RelativisticDoppler.dopplerFactor(RelativisticDoppler.BETA_TOP_WARP, 1f)

    /** 已建好的表；`null` = 还没建。读路径无锁，写路径只有 [table] 一处。 */
    @Volatile
    private var cached: Table? = null

    /**
     * 取某个多普勒因子对应的显示色相。
     *
     * @param doppler `D > 0`；非正 / 非有限时按 1（无位移，返回中性白）处理
     * @return `0xRRGGBB`；`D` 低于近黑临界值时返回 [RelativisticDoppler.DEEPEST_RED_RGB]
     */
    fun chromatic(doppler: Float): Int {
        val table = table()
        val resolved = if (doppler > 0f && doppler.isFinite()) doppler else 1f
        // 设计上的硬跳变：跨过临界点就是"可见光已经没了"，兜底色不参与插值
        if (resolved < table.thresholdDoppler) return RelativisticDoppler.DEEPEST_RED_RGB
        val clamped = resolved.coerceAtMost(table.maximumDoppler)
        val u = ((ln(clamped) - table.logMinimum) * table.inverseStep).coerceAtMost(table.lastIndex.toFloat())
        val lower = floor(u).toInt().coerceIn(table.firstValidKnot - 1, table.lastIndex - 1)
        val fraction = (u - lower).coerceIn(0f, 1f)
        val base = lower * COMPONENT_COUNT
        val next = base + COMPONENT_COUNT
        val values = table.values
        fun mixture(component: Int): Float {
            val a = values[base + component]
            return a + (values[next + component] - a) * fraction
        }
        return RelativisticDoppler.chromaticOfComponents(mixture(0), mixture(1), mixture(2))
    }

    /** 提前建表（帧外调，避免第一个跃迁帧付 ≈ 25 ms）。可重复调用。 */
    fun warmUp() {
        table()
    }

    /** 表是否已就绪（调试读数 / 单测断言用，不触发构建）。 */
    fun isWarm(): Boolean = cached != null

    /** 近黑临界值 `D*`：小于它一律返回 [RelativisticDoppler.DEEPEST_RED_RGB]。 */
    fun thresholdDoppler(): Float = table().thresholdDoppler

    /** 表覆盖的 `D` 区间下界（顶档正后方）。 */
    fun minimumCoveredDoppler(): Float = table().minimumDoppler

    /** 表覆盖的 `D` 区间上界（顶档正前方）。 */
    fun maximumCoveredDoppler(): Float = table().maximumDoppler

    /** 已建好的表（双重检查锁；建一次 ≈ 25 ms，之后全是只读）。 */
    private fun table(): Table {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val built = buildTable()
            cached = built
            return built
        }
    }

    /**
     * 建表：`log D` 等分 [KNOT_COUNT] 个节点，节点值 = 现场积分的线性四分量。
     *
     * 近黑段的节点本来取不到值（`neutralObserved` 返回 `null`）；建完后在"最后一个 null 与
     * 第一个非 null"之间二分出临界值，并把前一个节点改写成**临界点本身**的值，
     * 这样插值区间的起点与兜底色的分界严格重合。
     */
    private fun buildTable(): Table {
        val low = minimumDoppler
        val high = maximumDoppler
        val logLow = ln(low)
        val logHigh = ln(high)
        val step = (logHigh - logLow) / (KNOT_COUNT - 1)
        val values = FloatArray(KNOT_COUNT * COMPONENT_COUNT) { Float.NaN }
        val knotDoppler = FloatArray(KNOT_COUNT) { index -> exp(logLow + step * index) }
        var firstValid = -1
        for (index in 0 until KNOT_COUNT) {
            val observed = RelativisticDoppler.neutralObserved(knotDoppler[index]) ?: continue
            observed.copyInto(values, index * COMPONENT_COUNT)
            if (firstValid < 0) firstValid = index
        }
        if (firstValid <= 0) {
            // 极端退化（连最暗端都非 null / 全部 null）：整张表退回一个常量颜色。
            val fallback =
                RelativisticDoppler.neutralObserved((low + high) * 0.5f)
                    ?: floatArrayOf(1f, 1f, 1f, 1f)
            for (component in 0 until COMPONENT_COUNT) {
                values[component] = fallback[component]
            }
            firstValid = 1
        }
        var blackLimit = knotDoppler[firstValid - 1]
        var validLimit = knotDoppler[firstValid]
        repeat(THRESHOLD_BISECTION_STEPS) {
            val middle = exp((ln(blackLimit) + ln(validLimit)) * 0.5f)
            if (RelativisticDoppler.neutralObserved(middle) == null) {
                blackLimit = middle
            } else {
                validLimit = middle
            }
        }
        RelativisticDoppler.neutralObserved(validLimit)?.copyInto(values, (firstValid - 1) * COMPONENT_COUNT)
        return Table(
            logMinimum = logLow,
            inverseStep = 1f / step,
            maximumDoppler = high,
            minimumDoppler = low,
            thresholdDoppler = validLimit,
            firstValidKnot = firstValid,
            lastIndex = KNOT_COUNT - 1,
            values = values,
        )
    }

    /** 每个节点的分量数：`r`、`g`、`b`、相对亮度。 */
    private const val COMPONENT_COUNT = 4

    /** 临界值的二分步数：24 步把 `[blackLimit, validLimit]` 压到浮点精度以内。 */
    private const val THRESHOLD_BISECTION_STEPS = 24

    /**
     * 建好的表。
     *
     * @param logMinimum `ln(D)` 下界
     * @param inverseStep `1 / 每个节点的 log 步长`
     * @param maximumDoppler 覆盖上界（超过按上界取色，不越界）
     * @param minimumDoppler 覆盖下界（只在调试读数里报）
     * @param thresholdDoppler 近黑临界值：小于它返回兜底深红
     * @param firstValidKnot 第一个"非近黑"节点的下标
     * @param lastIndex 最后一个下标（插值取 `lastIndex - 1` 段）
     * @param values 节点值，按 `下标 × 4` 摊平
     */
    private class Table(
        val logMinimum: Float,
        val inverseStep: Float,
        val maximumDoppler: Float,
        val minimumDoppler: Float,
        val thresholdDoppler: Float,
        val firstValidKnot: Int,
        val lastIndex: Int,
        val values: FloatArray,
    )
}
