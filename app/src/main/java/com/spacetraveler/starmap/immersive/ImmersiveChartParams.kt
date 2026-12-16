package com.spacetraveler.starmap.immersive

import kotlin.math.max
import kotlin.math.min

/**
 * 沉浸星图的**几何参数**（2026-12-03 负责人需求第 2、3、8 条）。
 *
 * ## 三个参数只有这三个真值
 *
 * | 参数 | 含义 | 默认 | 范围（需求第 8 条） |
 * | --- | --- | --- | --- |
 * | [cubeEdgeM] | 星图立方体边长（米） | 1.5 m | `> 1 m` |
 * | [boundaryRadiusM] | 天文结构展开边界半径（米） | 0.21 m | `< 1 m` 且 `> 挤压进程长度` |
 * | [squeezeDistanceM] | 双手挤压坍缩所需的进程长度（米） | 0.10 m | `> 5 cm` |
 * | **派生** | 被选中的天文结构半径 | 0.20 m | `= boundaryRadiusM − 1 cm` |
 *
 * 被选中结构的半径**不单独存一份**，而是从边界半径减 1 cm 算出来。需求第 2 条说
 * "微波背景球壳默认半径 20 cm"、第 8 条说"被选中的结构半径 = 边界半径 − 1 cm"，
 * 两处必须同时成立；写成派生值就不会出现"改了边界、球壳半径忘了改"的漂移。
 *
 * ## 需求第 3 条的"直径 20 cm"与第 2/8 条的"半径 20 cm"冲突
 *
 * 第 2 条写"微波背景球壳默认半径 20 cm"，第 8 条写"结构半径 = 边界半径 − 1 cm"
 * （默认即 20 cm）；第 3 条写"收缩为直径 20 cm 大小"。前三处互相印证的是**半径 20 cm**
 * （直径 40 cm），只有第 3 条用了"直径"。本文按**半径 20 cm** 落地，并把第 3 条读成
 * "回到被边界圈住的初始尺寸"；若负责人确认要直径 20 cm，只需改 [MARKED_RADIUS_MARGIN_M]
 * 一处（改成 11 cm），其它公式全部自动跟上。
 *
 * ## 为什么还要一条"立方体装得下边界球"的约束
 *
 * 需求只给了 `边长 > 1 m > 边界半径`，这个条件**不足以保证**边界球装进立方体：
 * `边长 1.05 m、边界半径 0.99 m` 满足字面范围，但边界球直径 1.98 m 比立方体还大，
 * 被选中的结构无论放哪都会同时穿出两个面，需求第 2 条的"拖到边缘会卡住"就无解。
 * 所以 [isValid] 额外要求 `boundaryRadiusM × 2 < cubeEdgeM`；[sanitized] 会把边长抬到
 * 刚好装下，而不是把边界压小（用户设的边界是显式意图，边长只是容器）。
 *
 * ## 单位
 *
 * 所有长度都是**米**，这是 Stage 坐标的单位；与天文单位（Mpc / AU）的换算是渲染层的
 * 事，本类不参与。
 *
 * @param cubeEdgeM 立方体边长（米）
 * @param boundaryRadiusM 天文结构展开边界半径（米）
 * @param squeezeDistanceM 双手挤压坍缩进程长度（米）
 */
data class ImmersiveChartParams(
    val cubeEdgeM: Double = DEFAULT_CUBE_EDGE_M,
    val boundaryRadiusM: Double = DEFAULT_BOUNDARY_RADIUS_M,
    val squeezeDistanceM: Double = DEFAULT_SQUEEZE_DISTANCE_M,
) {

    /** 立方体半边长（米）：立方体本地坐标的可行区间是 `[−half, +half]`。 */
    val cubeHalfEdgeM: Double get() = cubeEdgeM * 0.5

    /**
     * 被选中的天文结构半径（米）= 边界半径 − 1 cm。
     *
     * 不能小于 0：参数非法时 [sanitized] 会先保证 `boundaryRadiusM > 5 cm`。
     */
    val markedStructureRadiusM: Double
        get() = (boundaryRadiusM - MARKED_RADIUS_MARGIN_M).coerceAtLeast(MIN_POSITIVE_RADIUS_M)

    /** 结构刚展开时的最小半径（米）= 立方体半边长（球内切于立方体，六个面都碰到）。 */
    val minExpandedRadiusM: Double get() = cubeHalfEdgeM

    /**
     * 拉伸放大的硬上限（米）。
     *
     * 需求第 3 条："放大到一定的尺度时则无法继续放大"。上限取最小展开半径的
     * [MAX_EXPANDED_STRETCH_FACTOR] 倍（默认 6 倍），理由见该常量的注释。
     */
    val maxExpandedRadiusM: Double get() = minExpandedRadiusM * MAX_EXPANDED_STRETCH_FACTOR

    /**
     * 拉伸时的**软上限**（米）：握持期间允许超出的橡皮筋余量。
     *
     * 只超出 [EXPANSION_RUBBER_BAND_FRACTION]（6%），松手回弹到 [maxExpandedRadiusM]。
     * 需求第 3 条要求"松手时会回弹拉伸尺度"，没有这一点就只能是硬夹、看起来像卡死。
     */
    val softMaxExpandedRadiusM: Double
        get() = maxExpandedRadiusM * (1.0 + EXPANSION_RUBBER_BAND_FRACTION)

    /**
     * 被选中的结构中心允许偏离立方体中心的最大值（米，逐轴）。
     *
     * 边界球必须整个落在立方体里：`|c| + markedRadius ≤ half`。负数说明参数装不下，
     * [isValid] 会判非法；[sanitized] 会保证它是非负的。
     */
    val maxMarkedCenterOffsetM: Double
        get() = cubeHalfEdgeM - markedStructureRadiusM

    /**
     * 参数是否满足需求第 8 条的全部约束。
     *
     * 判据（全部成立）：
     * 1. 三个值都是有限数；
     * 2. `cubeEdgeM > 1 m`；
     * 3. `boundaryRadiusM < 1 m`；
     * 4. `squeezeDistanceM > 5 cm`；
     * 5. `squeezeDistanceM < boundaryRadiusM`；
     * 6. 边界球装得进立方体：`2 × boundaryRadiusM < cubeEdgeM`；
     * 7. 被选中结构半径为正：`boundaryRadiusM > 1 cm`（由 4、5 蕴含）。
     */
    val isValid: Boolean
        get() = cubeEdgeM.isFinite() &&
            boundaryRadiusM.isFinite() &&
            squeezeDistanceM.isFinite() &&
            cubeEdgeM > MIN_CUBE_EDGE_M &&
            boundaryRadiusM < MAX_BOUNDARY_RADIUS_M &&
            squeezeDistanceM > MIN_SQUEEZE_DISTANCE_M &&
            squeezeDistanceM < boundaryRadiusM &&
            boundaryRadiusM * 2.0 < cubeEdgeM &&
            markedStructureRadiusM > 0.0

    /**
     * 把任意输入收进一条可用的参数。
     *
     * 夹取顺序是**从最细的量往外**：先保证挤压长度合法，再保证边界半径大于它，
     * 最后把立方体抬到装得下边界球。反过来先夹边长会让"用户显式设的边界"被悄悄改小。
     *
     * 幂等：`sanitized().sanitized() == sanitized()`。
     */
    fun sanitized(): ImmersiveChartParams {
        // 上界留出三层余量：`safeSqueeze + EPSILON`（下界）在浮点上仍要严格小于上界
        val squeezeUpper = MAX_BOUNDARY_RADIUS_M - 3.0 * NUMERIC_EPSILON
        val safeSqueeze = squeezeDistanceM
            .takeIf { it.isFinite() }
            ?.coerceIn(MIN_SQUEEZE_DISTANCE_M + NUMERIC_EPSILON, squeezeUpper)
            ?: DEFAULT_SQUEEZE_DISTANCE_M

        val safeBoundary = boundaryRadiusM
            .takeIf { it.isFinite() }
            ?.coerceIn(safeSqueeze + NUMERIC_EPSILON, MAX_BOUNDARY_RADIUS_M - NUMERIC_EPSILON)
            ?: max(DEFAULT_BOUNDARY_RADIUS_M, safeSqueeze + NUMERIC_EPSILON)

        val minimumEdge = max(MIN_CUBE_EDGE_M + NUMERIC_EPSILON, safeBoundary * 2.0 + NUMERIC_EPSILON)
        val safeEdge = cubeEdgeM
            .takeIf { it.isFinite() }
            ?.coerceIn(minimumEdge, MAX_CUBE_EDGE_M)
            ?: max(DEFAULT_CUBE_EDGE_M, minimumEdge)

        return ImmersiveChartParams(
            cubeEdgeM = safeEdge,
            boundaryRadiusM = safeBoundary,
            squeezeDistanceM = safeSqueeze,
        )
    }

    /**
     * 参数的可读摘要（调试与日志用）。
     *
     * 固定两位小数 / 三位小数，便于 grep 与跨语言比较。
     */
    fun describe(): String =
        "边长=${"%.2f".format(cubeEdgeM)}m 边界=%.2fm 挤压=%.3fm 选中半径=%.3fm".format(
            boundaryRadiusM,
            squeezeDistanceM,
            markedStructureRadiusM,
        )

    companion object {

        /** 默认立方体边长（米）：1.5 m × 1.5 m × 1.5 m，玩家可以走进去。 */
        const val DEFAULT_CUBE_EDGE_M: Double = 1.5

        /** 默认天文结构展开边界半径（米）：21 cm。 */
        const val DEFAULT_BOUNDARY_RADIUS_M: Double = 0.21

        /** 默认双手挤压坍缩进程长度（米）：10 cm。 */
        const val DEFAULT_SQUEEZE_DISTANCE_M: Double = 0.10

        /**
         * 被选中结构半径比边界半径小多少（米）。
         *
         * 1 cm：需求第 8 条"天文结构展开边界半径内被选中的天文结构半径 = 边界半径 − 1cm"。
         * 这个空隙让黄色边界环与结构表面**不共面**，环不会被球面 z-fighting 吃掉。
         */
        const val MARKED_RADIUS_MARGIN_M: Double = 0.01

        /** 立方体边长的下限（米）：需求第 8 条"星图立方体边长 > 1m"。 */
        const val MIN_CUBE_EDGE_M: Double = 1.0

        /** 边界半径的上限（米）：需求第 8 条"1m > 天文结构展开边界半径"。 */
        const val MAX_BOUNDARY_RADIUS_M: Double = 1.0

        /** 挤压进程长度的下限（米）：需求第 8 条"双手挤压进程长度 > 5cm"。 */
        const val MIN_SQUEEZE_DISTANCE_M: Double = 0.05

        /**
         * 立方体边长的安全上限（米）。
         *
         * 需求没有给上限；8 m 是"房间还装得下"的工程上限（舱内水平距离上限 6 m，
         * 见 `CabinLayoutStore`），只为防止误输入 1000 之类把场景拉爆。
         * [isValid] **不**检查它 —— 它只影响 [sanitized] 的夹取。
         */
        const val MAX_CUBE_EDGE_M: Double = 8.0

        /**
         * 展开后的最大拉伸倍数（相对最小展开半径）。
         *
         * 取 6：需求第 3 条要求"放大到一定的尺度时无法继续放大，且永远达不到下一级结构"。
         * 相邻天文层级的尺度比通常在 10² 量级以上，6 倍留足余量又不会让光点稀到看不见。
         */
        const val MAX_EXPANDED_STRETCH_FACTOR: Double = 6.0

        /**
         * 拉伸橡皮筋余量（相对上限的比例）。
         *
         * 6%：握持时能看出"已经拉到头了、但还能再拽一点"，松手回弹约 6%，
         * 与需求第 3 条"继续拉伸在松手时会回弹"对应。再大就会真的越过上限。
         */
        const val EXPANSION_RUBBER_BAND_FRACTION: Double = 0.06

        /** 半径的正值下限（米）：防止参数病态时算出 0 或负数。 */
        private const val MIN_POSITIVE_RADIUS_M: Double = 1e-4

        /** 严格不等式的数值余量：让 `=` 的输入不会在浮点上偶然通过。 */
        private const val NUMERIC_EPSILON: Double = 1e-6

        /** 需求的默认参数（1.5 m 立方体 / 21 cm 边界 / 10 cm 挤压）。 */
        val DEFAULT: ImmersiveChartParams = ImmersiveChartParams()

        /**
         * 三条参数的**可调区间**，供平板设置页出滑块 / 输入框。
         *
         * 这是界面约束，不是领域校验：[cubeEdgeRangeM] 的上限取
         * [MAX_CUBE_EDGE_M]，边界与挤压还要同时受彼此约束（设置页每次改动后
         * 调 [sanitized]，不要在这里拼第二条真值）。
         *
         * @param cubeEdgeM 当前立方体边长（米）
         * @param boundaryRadiusM 当前边界半径（米）
         */
        fun editableRanges(
            cubeEdgeM: Double = DEFAULT_CUBE_EDGE_M,
            boundaryRadiusM: Double = DEFAULT_BOUNDARY_RADIUS_M,
        ): ImmersiveEditableRanges {
            // 上界统一减一个余量：区间是闭的，而领域判据是严格不等式
            val boundaryUpper = min(
                MAX_BOUNDARY_RADIUS_M - NUMERIC_EPSILON,
                cubeEdgeM * 0.5 - NUMERIC_EPSILON,
            )
            val squeezeUpper = max(
                MIN_SQUEEZE_DISTANCE_M + NUMERIC_EPSILON,
                boundaryRadiusM - NUMERIC_EPSILON,
            )
            return ImmersiveEditableRanges(
                cubeEdgeM = (MIN_CUBE_EDGE_M + NUMERIC_EPSILON)..MAX_CUBE_EDGE_M,
                boundaryRadiusM = (MIN_SQUEEZE_DISTANCE_M + NUMERIC_EPSILON)..boundaryUpper,
                squeezeDistanceM = (MIN_SQUEEZE_DISTANCE_M + NUMERIC_EPSILON)..squeezeUpper,
            )
        }
    }
}

/**
 * 平板设置页三条参数的可调区间（米）。
 *
 * 所有区间都是**开区间在界面上表现为夹取**：调用方把输入夹进来，再交给
 * [ImmersiveChartParams.sanitized]；本类不承担校验，只提供上下界。
 *
 * @param cubeEdgeM 立方体边长可调区间（米）
 * @param boundaryRadiusM 展开边界半径可调区间（米）
 * @param squeezeDistanceM 挤压进程长度可调区间（米）
 */
data class ImmersiveEditableRanges(
    val cubeEdgeM: ClosedFloatingPointRange<Double>,
    val boundaryRadiusM: ClosedFloatingPointRange<Double>,
    val squeezeDistanceM: ClosedFloatingPointRange<Double>,
)
