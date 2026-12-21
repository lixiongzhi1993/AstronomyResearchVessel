package com.spacetraveler.surface

import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 毫米档：**深度契约**、薄壳让位与可见性边界（`design/millimeter-tier.md`）。
 *
 * ## 它是什么（先纠正一个常见误读）
 *
 * 毫米档**不是**"看得见 1 mm 起伏的距离带"，而是"**前后只差 1 mm 的两层不会互相闪**的距离带"。
 * 这两件事差 1–2 个数量级：
 *
 * | 距离 | 1 px 覆盖（1 mrad/px） | 深度量子 | 比值 |
 * | --- | --- | --- | --- |
 * | 3 m | 3 mm | 2.7 µm | 1 100× |
 * | 30 m | 30 mm | 0.5 mm | 60× |
 * | 1 km | 1 m | 1 m | 1× |
 *
 * 闪烁是**时间域**伪影：两层共面时像素本身分不出它们，但深度缓冲会随视点反复选边。
 * 所以要保证"不闪"，深度精度必须比像素足迹细得多 —— 这就是本对象存在的理由。
 * 反过来，"看得见 1 mm"只在 1–2 m 内成立（见 [visibleFeatureM]）。
 *
 * ## 尺度为什么是 30 m（实测，KB `pico-emulator/06-api-surface.md` §4.0.7）
 *
 * | 名义距离 | 实测量子 | 1 mm 契约的余量 |
 * | --- | --- | --- |
 * | 10 m | 28 µm | 35×（精度富余，但最近一环 L19 块边长 19 m，没有第二档几何） |
 * | **30 m** | **0.5 mm** | **2×（取它）** |
 * | 50 m | 1.0 mm | 1×（卡边：实测 1 mm 时蓝块只剩 4.3%） |
 * | 100 m | 4.5 mm | 0.22× |
 *
 * ## 三个职责
 *
 * 1. **薄壳让位**（[requiredDepthGapM] / [requiredNormalOffsetM] / [placementFor]）：
 *    贴地薄壳（水膜 / 航线 / 足迹 / 标线 / 接触阴影）离地表多远才不闪。
 * 2. **近带常驻**（[isInTier]）：毫米档内的地形块不许被 LRU 淘汰
 *    （块重建会连带重建薄壳，表现为"脚下标线周期性闪一下"，那是生命周期问题、不是深度问题）。
 * 3. **细节可见性边界**（[visibleFeatureM]）：这个尺度的起伏在 d 处还有没有 1 px。
 *
 * ## 纯逻辑
 *
 * 不 import 任何平台 SDK、不读全局状态 —— 数字全部可在 JVM 里判死（`MillimeterTierTest`）。
 */
object MillimeterTier {

    /**
     * 毫米档半径（米）：**30 m**。
     *
     * 实测 30 m 处量子 0.5 mm ⇒ 1 mm 契约正好留 2 倍余量；50 m 是 1.0 mm 的零余量卡边，
     * 10 m 虽然精度富余 35 倍但没有独立几何（L19 块边长 19 m 已经跨过它）。
     * 30 m ≈ 1.5 × 最近环块边长，与 ring0 的 3×3 布局对齐。
     */
    const val RADIUS_M: Double = 30.0

    /**
     * 契约量子（米）：**1 mm**。
     *
     * 判据是"沿视线的间隙 ≥ 这个值时，深度缓冲必须分得开"。
     * 它不是实测量子（30 m 处是 0.5 mm），而是**设计上限**：留 2 倍余量吸收
     * 名义/有效距离偏差与真机差异。
     */
    const val CONTRACT_QUANTUM_M: Double = 1.0e-3

    /**
     * 掠射拉伸上限（倍）。
     *
     * 掠射时法线让位 δ 只换来 `δ × cos` 的深度差，所以要让位除以入射余弦；
     * 但 `cos → 0` 会发散，按 12 倍封顶。**与 `PlanetSurfaceRecipe.MIN_INCIDENCE_COS`
     * 和 CPU 光栅的 `MAX_GRAZING_STRETCH = 12` 是同一个数**，不要另立一个。
     */
    const val GRAZING_STRETCH_LIMIT: Double = 12.0

    /**
     * 法线让位上限（米）：50 mm。
     *
     * 算出来超过它就**不许画这层薄壳**（[placementFor] 返回 `null`），而不是把值夹住 ——
     * 夹住等于悄悄破坏 1 mm 契约，那一层会照旧闪。50 mm 在 30 m 处是 1.7 px，
     * 已经是肉眼可辨的"浮空"，不再是薄壳。
     */
    const val MAX_NORMAL_OFFSET_M: Double = 0.05

    /**
     * 允许画贴地薄壳的最远距离（米）：1 km。
     *
     * 1 km 处深度让位要 2 m，已经不是"薄壳"；更远的贴地细节只能靠绘制顺序与顶点色，
     * 不能靠深度（`t3-terrain-implementation-plan.md` §6.4.2）。
     */
    const val THIN_SHELL_MAX_DISTANCE_M: Double = 1_000.0

    /**
     * 实测阶梯的一个锚点。
     *
     * @param distanceM 观察距离（米）
     * @param quantumM 该距离上实测出的深度量子（米），取实测区间的**上界**（保守方向）
     */
    data class Anchor(
        val distanceM: Double,
        val quantumM: Double,
    )

    /**
     * 实测阶梯（唯一真相）。
     *
     * 每一条都来自 V3 探针的反演（KB 06 §4.0.6 / §4.0.7），**取每次实测区间的上界**：
     * 宁可把量子估大一点（让位多一点），也不要估小（那会闪）。
     * 30 m 的 0.5 mm 是 0.40 mm（300 µm 点）与 0.60 mm（600 µm 点）两个反演值的折中。
     */
    val MEASURED_LADDER: List<Anchor> =
        listOf(
            Anchor(distanceM = 10.0, quantumM = 3.0e-5),
            Anchor(distanceM = 30.0, quantumM = 5.0e-4),
            Anchor(distanceM = 50.0, quantumM = 1.0e-3),
            Anchor(distanceM = 100.0, quantumM = 4.5e-3),
            Anchor(distanceM = 1_000.0, quantumM = 1.0),
            Anchor(distanceM = 4_650.0, quantumM = 25.0),
            Anchor(distanceM = 10_700.0, quantumM = 150.0),
            Anchor(distanceM = 40_000.0, quantumM = 2_500.0),
        )

    /**
     * 该距离上的深度量子（米）：**相邻锚点之间按 `q ∝ z²` 在 log-log 上插值**。
     *
     * 两端按最近锚点的 `q/z²` 系数外推：
     * - 小于 10 m：`q = (q₁/z₁²)·z²`（1 m 处给 0.3 µm，与 float32 在 1 m 的 ulp 同量级）；
     * - 大于 40 km：仍单调递增，但**不得**把结果用于 > 40 km 的深度判据
     *   （那里深度已经不可靠，见 KB 06 §4.0.6 的 200 km 档）。
     *
     * @param distanceM 观察距离（米），必须为正且有限
     * @return 量子（米）
     */
    fun quantumM(distanceM: Double): Double {
        require(distanceM > 0.0 && distanceM.isFinite()) { "观察距离必须为正且有限，收到 $distanceM" }
        val first = MEASURED_LADDER.first()
        if (distanceM <= first.distanceM) return squareLaw(first, distanceM)
        val last = MEASURED_LADDER.last()
        if (distanceM >= last.distanceM) return squareLaw(last, distanceM)
        for (index in 0 until MEASURED_LADDER.size - 1) {
            val near = MEASURED_LADDER[index]
            val far = MEASURED_LADDER[index + 1]
            if (distanceM > far.distanceM) continue
            // k = ln(q₂/q₁) / ln(z₂/z₁)：两锚点不严格满足 q ∝ z²（上界取值不同），
            // 所以按 log-log 的局部指数插值，而不是硬套平方。
            val exponent = ln(far.quantumM / near.quantumM) / ln(far.distanceM / near.distanceM)
            return near.quantumM * (distanceM / near.distanceM).pow(exponent)
        }
        return squareLaw(last, distanceM)
    }

    /**
     * 反解：要让量子达到 [quantumM]，观察距离最远能到多少米。
     *
     * 与 [quantumM] 严格互逆（单测锁住），用于回答"哪一档够 X 毫米"。
     * 例：1 mm 契约的一半（0.5 mm）反解给 **30 m**。
     *
     * @param quantumM 目标量子（米），必须为正且有限
     * @return 距离（米）；小于 10 m 或大于 40 km 时是外推值
     */
    fun distanceForQuantumM(quantumM: Double): Double {
        require(quantumM > 0.0 && quantumM.isFinite()) { "目标量子必须为正且有限，收到 $quantumM" }
        val first = MEASURED_LADDER.first()
        if (quantumM <= first.quantumM) {
            return first.distanceM * sqrt(quantumM / first.quantumM)
        }
        val last = MEASURED_LADDER.last()
        if (quantumM >= last.quantumM) {
            return last.distanceM * sqrt(quantumM / last.quantumM)
        }
        for (index in 0 until MEASURED_LADDER.size - 1) {
            val near = MEASURED_LADDER[index]
            val far = MEASURED_LADDER[index + 1]
            if (quantumM > far.quantumM) continue
            val exponent = ln(far.quantumM / near.quantumM) / ln(far.distanceM / near.distanceM)
            return near.distanceM * (quantumM / near.quantumM).pow(1.0 / exponent)
        }
        return last.distanceM * sqrt(quantumM / last.quantumM)
    }

    /**
     * 是否落在毫米档内（**只按距离判**，不参与渲染决策）。
     *
     * 用途只有一个：给 `TerrainStreamer` 算"哪些块必须常驻"。块的淘汰、生成顺序
     * 都由流式调度自己决定，这里不越权。
     *
     * @param distanceM 块与眼睛的最小距离（米）
     */
    fun isInTier(distanceM: Double): Boolean = distanceM > 0.0 && distanceM <= RADIUS_M

    /**
     * 沿**视线**的薄壳让位（米）：`max(契约, 2·q(d))`。
     *
     * 档内恒为 1 mm（因为 `q(30 m) = 0.5 mm`）；档外随量子涨到 2 mm（50 m）/ 9 mm（100 m）/ 2 m（1 km）。
     * 取 2 倍量子是因为"一个量子"只是**恰好**能分辨，任何抖动都会掉出契约。
     *
     * @param distanceM 薄壳到眼睛的距离（米）
     */
    fun requiredDepthGapM(distanceM: Double): Double =
        maxOf(CONTRACT_QUANTUM_M, 2.0 * quantumM(distanceM))

    /**
     * 沿**法线**的薄壳让位（米，**不夹上限**）。
     *
     * 掠射时法线挪 δ 只换来 `δ × cos` 的深度差，所以要除以入射余弦；
     * 余弦按 [GRAZING_STRETCH_LIMIT] 封顶，避免 `cos → 0` 发散。
     * 返回值可能超过 [MAX_NORMAL_OFFSET_M] —— 那表示"这层薄壳不该画"，
     * 由 [placementFor] 判成 `null`，**不要在这里夹住**。
     *
     * @param distanceM 薄壳到眼睛的距离（米）
     * @param incidenceCosine 视线与地表法线夹角的余弦 = `|dot(视线, 法线)|`，必须 > 0
     */
    fun requiredNormalOffsetM(distanceM: Double, incidenceCosine: Double): Double {
        require(incidenceCosine.isFinite() && incidenceCosine > 0.0) {
            "入射余弦必须为正且有限（取 |dot(视线, 法线)|），收到 $incidenceCosine"
        }
        val clamped = incidenceCosine.coerceIn(1.0 / GRAZING_STRETCH_LIMIT, 1.0)
        return requiredDepthGapM(distanceM) / clamped
    }

    /**
     * 该距离上**一个像素**覆盖的地表米数（"多细的起伏还有 1 px"）。
     *
     * 30 m 处 1 mm 只有 0.03 px，所以"毫米级几何"只在 1–2 m 内有视觉意义；
     * 更细的图案应交给片元高频噪声，不生成几何（`millimeter-tier.md` §3.3）。
     *
     * @param distanceM 到眼睛的距离（米）
     * @param angularTexelRad 一个像素的张角（弧度）；窗内 CPU 光栅用
     *   `2 × 半宽 / 眼到窗距离 / 窗宽像素`，GPU 路径取窗心一次
     */
    fun visibleFeatureM(distanceM: Double, angularTexelRad: Double): Double {
        require(distanceM > 0.0 && distanceM.isFinite()) { "观察距离必须为正且有限，收到 $distanceM" }
        require(angularTexelRad > 0.0 && angularTexelRad.isFinite()) {
            "像素张角必须为正且有限，收到 $angularTexelRad"
        }
        return distanceM * angularTexelRad
    }

    /**
     * 一层贴地薄壳相对地表的落位。
     *
     * @param depthGapM 沿视线的深度间隙（米），≥ [CONTRACT_QUANTUM_M]
     * @param normalOffsetM 沿地表法线的让位（米），等于深度间隙除以入射余弦
     */
    data class ThinShellPlacement(
        val depthGapM: Double,
        val normalOffsetM: Double,
    )

    /**
     * 贴地薄壳的**唯一入口**：所有薄壳构造器都从这里取让位。
     *
     * 返回 `null` 表示"这个距离 / 视角下不该画薄壳"，调用方必须**放弃这层薄壳**
     * 或让它退化成顶点色 / 贴图的一部分，**不许**自己夹一个更小的数字顶上。
     *
     * @param distanceM 薄壳到眼睛的距离（米）
     * @param incidenceCosine 视线与地表法线夹角的余弦 = `|dot(视线, 法线)|`，必须 > 0
     * @return 落位；距离 > [THIN_SHELL_MAX_DISTANCE_M] 或法线让位 > [MAX_NORMAL_OFFSET_M] 时返回 `null`
     */
    fun placementFor(distanceM: Double, incidenceCosine: Double): ThinShellPlacement? {
        val gapM = requiredDepthGapM(distanceM)
        val offsetM = requiredNormalOffsetM(distanceM, incidenceCosine)
        if (distanceM > THIN_SHELL_MAX_DISTANCE_M) return null
        if (offsetM > MAX_NORMAL_OFFSET_M) return null
        return ThinShellPlacement(depthGapM = gapM, normalOffsetM = offsetM)
    }

    /**
     * 一层薄壳的"实际让位 vs 应然让位"对照（M3 的验收工具）。
     *
     * ## 它解决什么
     *
     * [placementFor] 只管"算"，管不住"有没有人绕过它"。而薄壳一旦自己写常量，
     * 现象是**偶发闪烁**（视点一动才闪），在单帧截图里完全看不出来 —— 这类缺陷最难查。
     * 所以给一个能对**任意实际数值**下判断的纯函数：薄壳构造器把自己的数喂进来，
     * 调试指令/单测就能当场判"合规 / 让位不足 / 本就不该画"。
     *
     * @param distanceM 薄壳到眼睛的距离（米）
     * @param incidenceCosine 视线与地表法线夹角的余弦 = `|dot(视线, 法线)|`，必须 > 0
     * @param usedNormalOffsetM 该薄壳实际用的法线让位（米）
     */
    fun auditShell(
        distanceM: Double,
        incidenceCosine: Double,
        usedNormalOffsetM: Double,
    ): ShellAudit {
        require(usedNormalOffsetM.isFinite() && usedNormalOffsetM >= 0.0) {
            "实际让位必须是非负有限值（米），收到 $usedNormalOffsetM"
        }
        val required = placementFor(distanceM, incidenceCosine)?.normalOffsetM
        val shortfallM = if (required == null) 0.0 else maxOf(0.0, required - usedNormalOffsetM)
        return ShellAudit(
            distanceM = distanceM,
            incidenceCosine = incidenceCosine,
            usedNormalOffsetM = usedNormalOffsetM,
            requiredNormalOffsetM = required,
            shortfallM = shortfallM,
        )
    }

    /**
     * [auditShell] 的结果。
     *
     * @param distanceM 薄壳到眼睛的距离（米）
     * @param incidenceCosine 入射余弦
     * @param usedNormalOffsetM 实际用的法线让位（米）
     * @param requiredNormalOffsetM 应然让位（米）；`null` = 这个距离/视角下**应当不画**
     * @param shortfallM 差多少才够（米）；已合规或应拒绝时为 0
     */
    data class ShellAudit(
        val distanceM: Double,
        val incidenceCosine: Double,
        val usedNormalOffsetM: Double,
        val requiredNormalOffsetM: Double?,
        val shortfallM: Double,
    ) {
        /** `true` = 这个距离/视角下本来就不该画薄壳（画了就是错的）。 */
        val isForbidden: Boolean get() = requiredNormalOffsetM == null

        /** `true` = 实际让位不小于应然值。 */
        val isCompliant: Boolean get() = !isForbidden && shortfallM <= 0.0

        /** 一行判定。合规时也打出来，便于连拍两次对照"数没变"。 */
        fun describe(): String {
            val used = fixedSummary(usedNormalOffsetM)
            return when {
                isForbidden ->
                    "薄壳审计：**应拒绝** —— 这个距离/掠射角下不该画薄壳，实际用了 $used"
                isCompliant ->
                    "薄壳审计：合规 使用=$used 应然=${fixedSummary(requiredNormalOffsetM!!)}"
                else ->
                    "薄壳审计：**让位不足** 使用=$used 应然=${fixedSummary(requiredNormalOffsetM!!)} " +
                        "差=${fixedSummary(shortfallM)}"
            }
        }
    }

    /** 审计文案里的毫米数（与 `describeStatus` 同一口径：两位小数、US 小数点）。 */
    private fun fixedSummary(metersM: Double): String = fixed(metersM * 1_000.0, 2) + "mm"

    /**
     * 一行读数，给 `surface mm status` 与日志用（M1）。
     *
     * 不含"最细环 / 常驻块数"：那些是调试指令从 `TerrainLodPolicy` / `TerrainStreamer`
     * 另取的字段，本对象不该知道它们。
     *
     * @param distanceM 当前考察的距离（米），通常是最近薄壳或眼到地面
     * @param angularTexelRad 当前最大窗口的一个像素张角（弧度）
     * @param incidenceCosine 当前视线与地表的入射余弦
     */
    fun describeStatus(
        distanceM: Double,
        angularTexelRad: Double,
        incidenceCosine: Double,
    ): String {
        val quantumMm = quantumM(distanceM) * 1_000.0
        val margin = CONTRACT_QUANTUM_M / quantumM(distanceM)
        val gapMm = requiredDepthGapM(distanceM) * 1_000.0
        val offsetMm = requiredNormalOffsetM(distanceM, incidenceCosine) * 1_000.0
        val featureMm = visibleFeatureM(distanceM, angularTexelRad) * 1_000.0
        val inside = if (isInTier(distanceM)) "是" else "否"
        // 一律走 Locale.US：这条读数会被日志与脚本文本匹配（`0.50mm`），
        // 换成逗号小数点的区域设置会让判据悄悄失配。
        return "MM-TIER: 半径=${fixed(RADIUS_M, 1)}m 契约=${fixed(CONTRACT_QUANTUM_M * 1_000.0, 1)}mm " +
            "量子@${fixed(distanceM, 1)}m=${fixed(quantumMm, 2)}mm " +
            "余量=${fixed(margin, 1)}x 档内=$inside\n" +
            "         薄壳让位(视线)=${fixed(gapMm, 2)}mm " +
            "法线@cos${fixed(incidenceCosine, 2)}=${fixed(offsetMm, 2)}mm " +
            "可见特征=${fixed(featureMm, 1)}mm"
    }

    /** 固定小数位、固定小数点（`Locale.US`）：读数是文本判据，不能跟区域设置漂。 */
    private fun fixed(value: Double, decimals: Int): String =
        String.format(Locale.US, "%." + decimals + "f", value)

    /**
     * 以某个锚点为基准的平方律：`q = (q_a / z_a²) · z²`。
     *
     * 只用于阶梯两端的外推（小于 10 m、大于 40 km）；阶梯之间用 log-log 插值，
     * 因为实测上界在相邻锚点上的 `q/z²` 系数并不完全相同。
     */
    private fun squareLaw(anchor: Anchor, distanceM: Double): Double {
        val ratio = distanceM / anchor.distanceM
        return anchor.quantumM * ratio * ratio
    }
}
