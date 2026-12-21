package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max

/**
 * 一个**候选渲染目标**（方案 §5.1 的输入）。
 *
 * 只放几何量与身份，不放实体 / 资源句柄：分类是纯数学，能脱离模拟器单测
 * （`modular-decoupling.mdc` §四）。
 *
 * @param id 稳定身份（与天球层 / 星表 / 行星表同一套 id）
 * @param direction 天球方向（单位向量，未旋转系；与 `SkyBody.direction` 同系）
 * @param physicalHalfAngleDegrees **物理**半角 `asin(R/d)`（度，不截断）
 * @param displayHalfAngleDegrees **显示**半角（度，截到 60°；摆位与 1° 门槛用）
 * @param kind 天体类型（决定类型上限）
 * @param approachRateDegreesPerSecond 视线夹角的**闭合速率**（度/秒，正 = 正在靠近视线中心）
 * @param halfAngleGrowthRateDegreesPerSecond 物理半角的**增长率**（度/秒，正 = 正在变大）
 * @param altitudeAboveGroundM 离地高度（米）；不在脚下 / 不知道时传 `POSITIVE_INFINITY`
 */
data class RenderCandidate(
    val id: String,
    val direction: DoubleVec3,
    val physicalHalfAngleDegrees: Double,
    val displayHalfAngleDegrees: Double,
    val kind: RenderBodyKind,
    val approachRateDegreesPerSecond: Double = 0.0,
    val halfAngleGrowthRateDegreesPerSecond: Double = 0.0,
    val altitudeAboveGroundM: Double = Double.POSITIVE_INFINITY,
)

/**
 * 一个候选在本帧的**分类结果**。
 *
 * @param id 候选 id
 * @param role 角色（决定 `roleCeiling`）
 * @param sighted 圆面外沿是否已经在视野内
 * @param angleToViewCenterDegrees 视线夹角 δ（度）
 * @param entersViewSeconds 预判：多久后圆面外沿进入视野（秒；`0` = 已在视野 / 无法预判时为 `null`）
 */
data class RenderTargetEntry(
    val id: String,
    val role: RenderRole,
    val sighted: Boolean,
    val angleToViewCenterDegrees: Double,
    val entersViewSeconds: Double?,
)

/**
 * 一帧的分类结果。
 *
 * @param entries 每个候选的角色（顺序 = 输入顺序，便于对比）
 * @param primaryId 主渲染目标 id（至多 1 个；`null` = 本帧没有主目标）
 * @param secondaryIds 次目标 id（已入视的在前按物理半角降序，预判的在后按入视时间升序）
 * @param ambientCount 背景候选数
 * @param primarySource 主目标来自导航目标还是视野最大者（探针用）
 */
data class RenderTargetFrame(
    val entries: List<RenderTargetEntry>,
    val primaryId: String?,
    val secondaryIds: List<String>,
    val ambientCount: Int,
    val primarySource: PrimarySource,
) {
    /** 主目标来自哪条判据（`RENDER-TARGET` 探针要能一眼看出"为什么它是主目标"）。 */
    enum class PrimarySource {
        /** 导航目标在视野内 / 预判窗内 —— 常规情形。 */
        NAV_TARGET,

        /** 没有导航目标时，视野内角径最大的那个（角色是 `SALIENT`，上限 `PROXY`）。 */
        SALIENT_FALLBACK,

        /** 本帧没有主目标。 */
        NONE,
    }

    /** 某个候选的角色；不在本帧输入里时按背景处理。 */
    fun roleOf(id: String): RenderRole =
        entries.firstOrNull { it.id == id }?.role ?: RenderRole.AMBIENT
}

/**
 * **渲染目标分类**（纯函数，可 JVM 测；方案 §5）。
 *
 * ## 它解决的问题
 *
 * 「星系团里除了导航目标星系之外，其他星系只是贴图甚至只有光点」。分类只回答
 * "谁该独立渲染、各自是什么角色"，**不回答**"画多细"——那是 [RenderTiers] 的事。
 * 两件事分开，才能独立测试与独立回退。
 *
 * ## 三条硬判据
 *
 * 1. **渲染目标门槛**：显示全角 ≥ 1° **且** 物理半角 ≥ 0.5°。第二条排除"显示下限抬出来的
 *    假目标"（极远天体也会被抬到显示下限）。
 * 2. **导航目标优先**当主目标（装载预算挂在它身上，不能因为它暂时偏出视野就不给最高层级）；
 *    没有导航目标时，视野内角径最大者只是 `SALIENT`，**不是** `PRIMARY`（评审 R4）。
 * 3. **次目标至多 6 个**：36 个候选全升贴片会把装载队列塞满。
 *
 * ## 预判窗不得引用本帧角色（评审 R3）
 *
 * 一稿写 `prefetchWindow = f(tier)`，而 `tier` 依赖角色、角色依赖 `tEnter`、`tEnter`
 * 依赖 `prefetchWindow` —— 环形依赖，实现必然死循环或每帧震荡。本类的 [classify]
 * **只接收已经算好的** `prefetchWindowSeconds`；调用方用**上一帧**角色的层级估 ETA，
 * 见 [prefetchWindowSeconds]。`RenderPrefetchNoCycleTest` 锁这条。
 */
object RenderTargetClassifier {

    /**
     * 视野半角（度）：整墙舷窗实测约 90° 全角（`star-dust-tuning.md`）。
     * 真机头显约 100°，届时按平台给的值替换（方案 §11 第 3 条）。
     */
    const val VIEW_HALF_ANGLE_DEG: Double = 45.0

    /** 视野外沿余量（度）：大天体"圆面外沿"进视野就算，球心可以还在视野外。 */
    const val VIEW_MARGIN_DEG: Double = 4.0

    /** 渲染目标门槛：显示**全角** ≥ 1°。 */
    const val RENDER_TARGET_MIN_FULL_ANGLE_DEG: Double = 1.0

    /** 渲染目标门槛的第二条：物理半角 ≥ 0.5°（排除显示下限抬出来的假目标）。 */
    const val RENDER_TARGET_MIN_PHYSICAL_HALF_DEG: Double = 0.5

    /** 次渲染目标上限。 */
    const val MAX_SECONDARY_COUNT: Int = 6

    /** 预判窗下限（秒）。 */
    const val PREFETCH_MIN_SECONDS: Double = 3.0

    /** 预判窗上限（秒）。 */
    const val PREFETCH_MAX_SECONDS: Double = 45.0

    /** 预判窗 = `1.5 × 装载估计 + 2 s`。 */
    const val PREFETCH_LOAD_FACTOR: Double = 1.5

    /** 预判窗的固定余量（秒）。 */
    const val PREFETCH_BASE_SECONDS: Double = 2.0

    /**
     * 预判窗（秒）：用**上一帧**角色的层级估装载，避免循环依赖（评审 R3）。
     *
     * @param loadEstimateSeconds 该层级（或上一帧角色所在层级）的装载耗时估计（秒）
     * @return `clamp(1.5 × 估计 + 2, 3, 45)`
     */
    fun prefetchWindowSeconds(loadEstimateSeconds: Double): Double {
        val estimate = if (loadEstimateSeconds.isFinite()) max(loadEstimateSeconds, 0.0) else 0.0
        return (PREFETCH_LOAD_FACTOR * estimate + PREFETCH_BASE_SECONDS)
            .coerceIn(PREFETCH_MIN_SECONDS, PREFETCH_MAX_SECONDS)
    }

    /** 是否是渲染目标（两条门槛同时成立）。 */
    fun isRenderTarget(candidate: RenderCandidate): Boolean =
        candidate.physicalHalfAngleDegrees >= RENDER_TARGET_MIN_PHYSICAL_HALF_DEG &&
            2.0 * candidate.displayHalfAngleDegrees >= RENDER_TARGET_MIN_FULL_ANGLE_DEG

    /**
     * 视线夹角 δ（度）：`acos(f̂ · d̂)`。
     *
     * 输入退化（零向量 / 非有限）时返回 180°（"不在视野内"），不会抛异常 ——
     * 扫描 4 万个候选时一个坏值不该中断整帧分类。
     *
     * @param forward 眼位前向（单位向量）
     * @param direction 候选方向（单位向量）
     */
    fun angleToForwardDegrees(forward: DoubleVec3, direction: DoubleVec3): Double {
        val forwardLength = forward.length()
        val directionLength = direction.length()
        if (forwardLength <= 1e-9 || directionLength <= 1e-9) return 180.0
        val cosine = forward.dot(direction) / (forwardLength * directionLength)
        if (!cosine.isFinite()) return 180.0
        return Math.toDegrees(acos(cosine.coerceIn(-1.0, 1.0)))
    }

    /**
     * 预判 ①：多久之后**圆面外沿**进入视野（秒）。
     *
     * ```
     * tEnter = ((δ − θ_phys) − (Ω_half + margin)) / 闭合速率
     * ```
     *
     * `δ < 1°` 时直接返回 `0`（评审 R13：`acos` 的导数在 δ→0 处发散，差分得到的速率
     * 会炸成天文数字，把整队重新排队）。
     *
     * @param angleToViewCenterDegrees 视线夹角 δ（度）
     * @param physicalHalfAngleDegrees 物理半角（度）
     * @param approachRateDegreesPerSecond 闭合速率（度/秒，正 = 靠近）
     * @return 秒；已在视野内返回 `0`；速率不为正（不会靠近）返回 `null`
     */
    fun entersViewSeconds(
        angleToViewCenterDegrees: Double,
        physicalHalfAngleDegrees: Double,
        approachRateDegreesPerSecond: Double,
        viewLimitDegrees: Double = VIEW_HALF_ANGLE_DEG + VIEW_MARGIN_DEG,
    ): Double? {
        if (angleToViewCenterDegrees < 1.0) return 0.0
        if (!approachRateDegreesPerSecond.isFinite() || approachRateDegreesPerSecond <= 0.0) return null
        val gap =
            (angleToViewCenterDegrees - physicalHalfAngleDegrees) - viewLimitDegrees
        return max(0.0, gap / approachRateDegreesPerSecond)
    }

    /**
     * 预判 ②：多久之后物理半角跨过 0.5° 门槛（秒）。
     *
     * `θ_phys ≥ 12°` 的目标不再用这条：它已经在 `PROXY` 以上，跨 0.5° 门槛毫无意义
     * （方案 §5.3 末段，原 §11 未决问题 4 的解法）。
     *
     * 返回 `0` 表示**已经过了门槛** —— 这种目标由 [isRenderTarget] 直接判定，
     * 调用方不要拿 `0` 当"预判命中"（否则视野外的大天体也会被当成即将入场）。
     *
     * @param physicalHalfAngleDegrees 物理半角（度）
     * @param growthRateDegreesPerSecond 半角增长率（度/秒）
     * @return 秒；已 ≥ 0.5° 返回 `0`；不增长或已在 `PROXY` 以上返回 `null`
     */
    fun growsToRenderTargetSeconds(
        physicalHalfAngleDegrees: Double,
        growthRateDegreesPerSecond: Double,
    ): Double? {
        // 12° 以上已经在 PROXY 档：跨 0.5° 门槛毫无意义（先判这条，否则 0.0 会盖住它）
        if (physicalHalfAngleDegrees >= RenderTiers.LOW_PROXY_BOUNDARY_DEG) return null
        if (physicalHalfAngleDegrees >= RENDER_TARGET_MIN_PHYSICAL_HALF_DEG) return 0.0
        if (!growthRateDegreesPerSecond.isFinite() || growthRateDegreesPerSecond <= 0.0) return null
        val gap = RENDER_TARGET_MIN_PHYSICAL_HALF_DEG - physicalHalfAngleDegrees
        return max(0.0, gap / growthRateDegreesPerSecond)
    }

    /**
     * 分类（**唯一入口**）。
     *
     * @param candidates 本帧候选（可以是全量 4 万个；只做点积，不建任何对象体系）
     * @param forward 眼位前向（单位向量，天球系）
     * @param navTargetId 导航目标 id（`null` = 无导航目标）
     * @param prefetchWindowSeconds 预判窗（秒），必须由调用方用**上一帧**角色的层级估算
     * @return 分类结果
     */
    fun classify(
        candidates: List<RenderCandidate>,
        forward: DoubleVec3,
        navTargetId: String?,
        prefetchWindowSeconds: Double,
        viewLimitDegrees: Double = VIEW_HALF_ANGLE_DEG + VIEW_MARGIN_DEG,
    ): RenderTargetFrame {
        // ── 第一遍：只算方向与入视判据（纯数学，允许全量）──
        val angles = DoubleArray(candidates.size)
        val sighted = BooleanArray(candidates.size)
        val renderTarget = BooleanArray(candidates.size)
        val enterSeconds = arrayOfNulls<Double>(candidates.size)
        val growSeconds = arrayOfNulls<Double>(candidates.size)
        val window = if (prefetchWindowSeconds.isFinite()) prefetchWindowSeconds else PREFETCH_MIN_SECONDS
        for (index in candidates.indices) {
            val candidate = candidates[index]
            val angle = angleToForwardDegrees(forward, candidate.direction)
            angles[index] = angle
            // 圆面外沿进视野即算"已入视"：大天体贴着视野边缘时球心在外、盘面已经进来。
            // **必须按画出来的半角判**（`displayHalfAngleDegrees`）：地球这类天体
            // θ_phys = 84° 而画出来被夹到 60°，按物理半角算 `132.9° − 84° = 48.9° ≤ 49°`
            // 会判成"已入视"，于是它每 30 s 抢一次 `SALIENT` 再退回（翻档）。
            // 按画出来的 60° 算是 `72.9° > 49°` ⇒ 不在视野内，与屏幕上的事实一致。
            sighted[index] =
                (angle - drawnHalfAngleDegrees(candidate)) <= viewLimitDegrees
            renderTarget[index] = isRenderTarget(candidate)
            enterSeconds[index] =
                entersViewSeconds(
                    angleToViewCenterDegrees = angle,
                    physicalHalfAngleDegrees = drawnHalfAngleDegrees(candidate),
                    viewLimitDegrees = viewLimitDegrees,
                    approachRateDegreesPerSecond = candidate.approachRateDegreesPerSecond,
                )
            growSeconds[index] =
                growsToRenderTargetSeconds(
                    physicalHalfAngleDegrees = candidate.physicalHalfAngleDegrees,
                    growthRateDegreesPerSecond = candidate.halfAngleGrowthRateDegreesPerSecond,
                )
        }

        // ── 主目标：导航目标优先 ──
        val navIndex =
            navTargetId?.let { id -> candidates.indices.firstOrNull { candidates[it].id == id } }
        val navQualifies =
            navIndex != null &&
                renderTarget[navIndex] &&
                (sighted[navIndex] ||
                    (enterSeconds[navIndex]?.let { it <= window } == true))
        val primaryIndex: Int?
        val primarySource: RenderTargetFrame.PrimarySource
        if (navQualifies) {
            primaryIndex = navIndex
            primarySource = RenderTargetFrame.PrimarySource.NAV_TARGET
        } else {
            // 没有导航目标：视野内角径最大的渲染目标只是 SALIENT（上限 PROXY，评审 R4）
            primaryIndex = null
            primarySource = RenderTargetFrame.PrimarySource.NONE
        }
        val salientIndex =
            candidates.indices
                .filter { it != primaryIndex && renderTarget[it] && sighted[it] }
                .maxByOrNull { candidates[it].physicalHalfAngleDegrees }

        // ── 次目标：已入视按物理半角降序在前，预判按入视时间升序在后（评审 R12）──
        val sightedSecondary =
            candidates.indices
                .filter { it != primaryIndex && it != salientIndex && renderTarget[it] && sighted[it] }
                .sortedByDescending { candidates[it].physicalHalfAngleDegrees }
                .take(MAX_SECONDARY_COUNT)
        val upcomingSecondary =
            candidates.indices
                .filter { index ->
                    if (index == primaryIndex || index == salientIndex || sighted[index]) {
                        return@filter false
                    }
                    // ① 已过渲染目标门槛：只等它进视野
                    val entersSoon =
                        renderTarget[index] && entersWithinWindow(enterSeconds[index], window)
                    // ② 还没过门槛（θ_phys < 0.5°）：等它"长大"到门槛
                    val growsSoon =
                        candidates[index].physicalHalfAngleDegrees < RENDER_TARGET_MIN_PHYSICAL_HALF_DEG &&
                            entersWithinWindow(growSeconds[index], window)
                    entersSoon || growsSoon
                }
                // 两个预判取更早的那个，保证"先到先排队"（评审 R12 的排序口径）
                .sortedBy { index ->
                    minOf(
                        enterSeconds[index] ?: Double.MAX_VALUE,
                        growSeconds[index] ?: Double.MAX_VALUE,
                    )
                }
                .take((MAX_SECONDARY_COUNT - sightedSecondary.size).coerceAtLeast(0))
        val secondaryIndices = sightedSecondary + upcomingSecondary

        // ── 角色回填 ──
        val entries = ArrayList<RenderTargetEntry>(candidates.size)
        for (index in candidates.indices) {
            val role =
                when {
                    index == primaryIndex -> RenderRole.PRIMARY
                    index == salientIndex -> RenderRole.SALIENT
                    index in secondaryIndices -> RenderRole.SECONDARY
                    else -> RenderRole.AMBIENT
                }
            entries +=
                RenderTargetEntry(
                    id = candidates[index].id,
                    role = role,
                    sighted = sighted[index],
                    angleToViewCenterDegrees = angles[index],
                    entersViewSeconds = enterSeconds[index],
                )
        }
        val ambientCount = candidates.size - (if (primaryIndex != null) 1 else 0) - entries.count {
            it.role == RenderRole.SECONDARY || it.role == RenderRole.SALIENT
        }
        return RenderTargetFrame(
            entries = entries,
            primaryId = primaryIndex?.let { candidates[it].id },
            secondaryIds = secondaryIndices.map { candidates[it].id },
            ambientCount = ambientCount.coerceAtLeast(0),
            primarySource = primarySource,
        )
    }

    /** 预判量是否落在窗口内（`0` 也算：已经 / 即将成立；`null` = 不会发生）。 */
    private fun entersWithinWindow(seconds: Double?, window: Double): Boolean =
        seconds != null && seconds <= window

    /**
     * 这颗天体**画出来**的半角（度）：`displayHalfAngleDegrees`。
     *
     * 与 `physicalHalfAngleDegrees` 的区别是两处夹取：小目标有显示下限（不被画成不可见），
     * 大目标被夹到 60°（`SkyBody.halfAngleDegrees` 的上限）。"已入视"问的是
     * "屏幕上那块圆面的外沿进来没有"，所以必须用画出来的这一份。
     *
     * 退化（调用方没填 / 给了非正值）时退回物理半角：宁可保守，也不把已经画在
     * 屏幕上的东西判成看不见。
     *
     * @param candidate 候选
     * @return 度
     */
    private fun drawnHalfAngleDegrees(candidate: RenderCandidate): Double =
        if (candidate.displayHalfAngleDegrees > 0.0 && candidate.displayHalfAngleDegrees.isFinite()) {
            candidate.displayHalfAngleDegrees
        } else {
            candidate.physicalHalfAngleDegrees
        }

    /**
     * 一帧的层级（把分类结果与 [RenderTiers] 接起来）。
     *
     * @param candidate 候选
     * @param role 本帧角色
     * @param budgetCeiling 预算上限（`null` = 不压）
     */
    fun tierOf(
        candidate: RenderCandidate,
        role: RenderRole,
        budgetCeiling: RenderTier? = null,
    ): RenderTier =
        RenderTiers.resolve(
            physicalHalfAngleDegrees = candidate.physicalHalfAngleDegrees,
            kind = candidate.kind,
            role = role,
            altitudeAboveGroundM = candidate.altitudeAboveGroundM,
            budgetCeiling = budgetCeiling,
        )

    /** 预计光束宽度（度）→ `cos` 的便利封装：给"预判窗内是否已入视"之类的离线计算用。 */
    internal fun cosineOfDegrees(degrees: Double): Double = cos(Math.toRadians(degrees))
}
