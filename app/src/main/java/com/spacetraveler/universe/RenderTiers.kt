package com.spacetraveler.universe

/**
 * 一个渲染目标的**画法档位**（七档，方案
 * `docs/design/render-target-tiers-and-leg-pacing.md` §4）。
 *
 * ## 枚举顺序就是层级序数
 *
 * [ordinal] 单调递增 = 越画越细。方案里所有"取严"都是 `min(ordinal)`：
 *
 * ```
 * tier = min(tierFromAngle, typeCeiling, roleCeiling, budgetCeiling)
 * ```
 *
 * 所以**不要重排枚举项**，也不要在这里插入新档（序数会静默改变所有取严结果）。
 * 新增档位必须同时改 [RenderTiers] 的阈值表与 `RenderTierTest` 的边界用例。
 *
 * ## 判据用物理半角，不是显示半角
 *
 * 角径判据一律用 `asin(R/d)` 算出的**物理**半角（不截断）。显示半角被截在 60°
 * （`SystemSkyLayout.displayHalfAngleDegrees`），拿它判层级会让 [SHELL] 只在截断边缘
 * 恰好可达、[WORLD] **永远选不中** —— 这是方案评审的 R1（致命项），
 * `RenderTierPhysicalAngleTest` 锁住它。
 */
enum class RenderTier(val titleZh: String) {
    /** 星点层的一个顶点（4 px 级）：共享星点层承载，不建独立实体。 */
    POINT("光点"),

    /** 共享图集格的加色公告板（径向渐变）：深空图集承载，不建独立实体。 */
    BLOB("光斑"),

    /** 一张离屏烘焙贴图的公告板（星系盘 / 行星圆面）。 */
    PLATE("贴片"),

    /** 低模球（icosphere L4）/ 星系底盘 quad + 点云。 */
    LOW("低模"),

    /** T1 球面代理：角径与相位保真，不会"贴在窗上"。 */
    PROXY("球面代理"),

    /** T2 曲壳带：贴在窗外 1 m 的四边形 + 真 3D 地形块（有离地高度上限）。 */
    SHELL("曲壳"),

    /** T3 地形 / T4 落地出舱：唯一带"可降落地表"语义的档位。 */
    WORLD("世界"),
}

/**
 * 渲染目标的**角色**（方案 §5）。
 *
 * 角色决定层级上限（[RenderTiers.roleCeiling]）：`PRIMARY` 独享 `WORLD`，
 * 其余最多 `PROXY`。这一条是负责人口径「星系团里除了导航目标星系之外，其他星系
 * 只是贴图甚至只有光点」的代码落点。
 */
enum class RenderRole(val titleZh: String) {
    /** 主渲染目标：至多 1 个，导航目标优先；唯一允许升到 [RenderTier.WORLD] 的角色。 */
    PRIMARY("主目标"),

    /**
     * 视野内角径最大、但**不是**导航目标的天体。
     *
     * 评审 R4 单列这个角色：若把它当 `PRIMARY`，无目标飞行时就会为任意一颗路过的行星
     * 建真地形并打开降落判定，把装载预算与 T3 的 36 个槽位全吃在非目标上。
     */
    SALIENT("视野显著目标"),

    /** 次渲染目标：非主、但在视野内或预判窗内会进入视野的渲染目标，至多 6 个。 */
    SECONDARY("次目标"),

    /** 背景候选：只进星点层 / 深空图集，不建独立实体。 */
    AMBIENT("背景"),
}

/**
 * 天体**类型**（只用于层级上限，不是天文分类的完整表达）。
 *
 * 与 `PlanetSurfaceKind` / `SystemCenterKind` 的映射由组合根做 —— 领域层不 import 平台
 * 或行星模块的枚举，保持本文件是纯 Kotlin（`modular-decoupling.mdc` §一）。
 */
enum class RenderBodyKind {
    /** 恒星：没有实体地表，`SHELL` / `WORLD` 对它无定义。 */
    STAR,

    /** 黑洞 / 脉冲星：同上，且安全壳语义与行星不同。 */
    BLACK_HOLE,

    /** 气巨 / 冰巨：有大气与云带、可贴脸看，但没有可降落地表。 */
    GAS_GIANT,

    /** 岩质行星 / 卫星：唯一能走 T3 地形 + T4 落地的类型。 */
    ROCKY,

    /** 星系 / 星系团等虚拟结构：贴片 / 低模底盘是终态。 */
    STRUCTURE,
}

/**
 * **渲染层级判定**（纯函数，可 JVM 测）。
 *
 * ## 四条上限取严
 *
 * ```
 * tier = min(tierFromAngle(θ_phys), typeCeiling(kind), roleCeiling(role), budgetCeiling)
 * ```
 *
 * 四条的理由各不相同：
 *
 * | 上限 | 回答的问题 |
 * | --- | --- |
 * | [tierFromAngle] | 它在画面上有多大 |
 * | [typeCeiling] | 它有没有那种东西（恒星没有地表） |
 * | [roleCeiling] | 它配不配拿最高成本（只有导航目标配） |
 * | [budgetCeiling] | 这一帧的预算够不够（只压非主目标、贴地带豁免） |
 *
 * ## 阈值表就是目标态
 *
 * 这张表沿用现有实现的判据（`PLATE` 512² 烘焙、`LOW` 星系底盘、`PROXY` = T1 上限、
 * `SHELL` = T2 起始 60°），但**与现有代码里的实际阈值并不逐条相等**：
 * 现行 T2 进入角是房间尺度算出来的 27.7°、T1 上限也是 27.7°。差距与迁移顺序见
 * `docs/design/render-target-tiers-and-leg-pacing.md` §11 第 6 条与实施记录；
 * **第 7 步（改建件路径）之前必须先补那张对照表**，本文件只锁定目标态。
 */
object RenderTiers {

    // ─── 角径阈值（**物理**半角，度；判据不截断）─────────────────────────────

    /** `POINT` / `BLOB` 边界：0.05° ≈ 4 px（1280 宽视场 90° 时 1 px ≈ 0.070°）。 */
    const val POINT_BLOB_BOUNDARY_DEG: Double = 0.05

    /** `BLOB` / `PLATE` 边界：0.5° = 全角 1°，即"渲染目标"门槛的半角。 */
    const val BLOB_PLATE_BOUNDARY_DEG: Double = 0.5

    /** `PLATE` / `LOW` 边界：2°。四边形在 12° 以上边缘一眼可见（见下一条）。 */
    const val PLATE_LOW_BOUNDARY_DEG: Double = 2.0

    /** `LOW` / `PROXY` 边界：12°。纸板边缘的可见上限（`PortholeSpace.showCenterBodySphere` 类注释）。 */
    const val LOW_PROXY_BOUNDARY_DEG: Double = 12.0

    /** `PROXY` / `SHELL` 边界：60°，与 `SurfaceBandSpec.T1_T2_BOUNDARY_DEG` 同值。 */
    const val PROXY_SHELL_BOUNDARY_DEG: Double = 60.0

    /** `SHELL` / `WORLD` 边界：85°（方案 §4 表）。 */
    const val SHELL_WORLD_BOUNDARY_DEG: Double = 85.0

    /**
     * `SHELL` / `WORLD` 的**离地高度上限**（米）：40 km。
     *
     * 判据是**曲壳本身能不能冒充"一颗星球"**：T2 曲壳带是贴在窗外 1 m、相对舱室不动的
     * 四边形 —— 离地超过它，玩家看到的就不是"一颗星球"而是"一张跟着船走的地表"，
     * 正是 BUG-0127 复现 #3 的观感来源。超过这一高度必须退 [RenderTier.PROXY]（真球面代理）。
     *
     * ## 与 `GROUND_DRAW_CEILING_M` 的关系（2026-11-30 起脱钩）
     *
     * 两个数**曾经相等，但判据完全不同**：这条是"曲壳像不像星球"（观感），
     * 那条是"真几何能画多远"（深度 + 规划预算）。2026-11-30 地面视距上限抬到 100 km 后
     * 两者**不再相等**，也**不许**为了"保持一致"去改本值 —— 本值往下调会让 T2 过早退成
     * 球面代理（低空反而更糊），往上调会让曲壳露馅。改之前先量"多大高度上曲壳还能骗过人"。
     */
    const val SURFACE_TIER_MAX_ALTITUDE_M: Double = 40_000.0

    // ─── 滞回（防抖）───────────────────────────────────────────────────────

    /** 升档的比值余量：阈值 × 10%，与 [HYSTERESIS_FLOOR_DEG] 取**更严**者。 */
    const val UPSHIFT_RATIO: Double = 1.10

    /** 降档的比值余量：阈值 × 10%，与 [HYSTERESIS_FLOOR_DEG] 取**更严**者。 */
    const val DOWNSHIFT_RATIO: Double = 0.90

    /**
     * 滞回余量的**绝对下限**（度）：0.02°。
     *
     * 评审 R11：`POINT/BLOB` 边界 0.05° 的 10% 只有 0.005°，而星点层角径抖动本身就在
     * 这个量级，纯比值滞回挡不住。0.02° ≈ `BLOB` 下限的 40%，能盖住抖动又远小于
     * 最窄两档的间距（0.45°）。
     *
     * 与比值余量取 `max`（更严）：若取 `min`（更松），低端余量永远是 0.005°，
     * 这条下限等于不存在（见 `docs/changes/2026-11-26-render-tier-hysteresis-margin.md`）。
     */
    const val HYSTERESIS_FLOOR_DEG: Double = 0.02

    /** 升档前必须在本层级停留的秒数（0.5 s）。 */
    const val UPSHIFT_MIN_DWELL_SECONDS: Double = 0.5

    /** 降档前必须在本层级停留的秒数（1.0 s；降档比升档更保守，避免"换脸"）。 */
    const val DOWNSHIFT_MIN_DWELL_SECONDS: Double = 1.0

    /** 预算压力的滞回窗口（秒）：连续超预算 3 s 才下压，恢复 3 s 才抬回（评审 R2）。 */
    const val BUDGET_HYSTERESIS_SECONDS: Double = 3.0

    // ─── 判据 ──────────────────────────────────────────────────────────────

    /**
     * 由**物理**半角判层级（不含高度、类型、角色、预算）。
     *
     * @param physicalHalfAngleDegrees 物理半角 `asin(R/d)`（度，`0..90`，**不截断**）
     * @return 角径决定的层级；输入非有限 / 负数时按 [RenderTier.POINT] 处理（退化为星点，
     *   不会因为坏数据升到模型）
     */
    fun tierFromAngle(physicalHalfAngleDegrees: Double): RenderTier =
        when {
            !physicalHalfAngleDegrees.isFinite() || physicalHalfAngleDegrees < POINT_BLOB_BOUNDARY_DEG ->
                RenderTier.POINT
            physicalHalfAngleDegrees < BLOB_PLATE_BOUNDARY_DEG -> RenderTier.BLOB
            physicalHalfAngleDegrees < PLATE_LOW_BOUNDARY_DEG -> RenderTier.PLATE
            physicalHalfAngleDegrees < LOW_PROXY_BOUNDARY_DEG -> RenderTier.LOW
            physicalHalfAngleDegrees < PROXY_SHELL_BOUNDARY_DEG -> RenderTier.PROXY
            physicalHalfAngleDegrees < SHELL_WORLD_BOUNDARY_DEG -> RenderTier.SHELL
            else -> RenderTier.WORLD
        }

    /**
     * [tier] 的**上界**（度）：升到下一档所需的最小物理半角。
     *
     * 只对 `POINT..SHELL` 有定义；[RenderTier.WORLD] 没有上界，返回 `Double.POSITIVE_INFINITY`。
     * 滞回与"跨档判定"都用它，避免在别处各写一份阈值表。
     */
    fun upperBoundaryDegrees(tier: RenderTier): Double =
        when (tier) {
            RenderTier.POINT -> POINT_BLOB_BOUNDARY_DEG
            RenderTier.BLOB -> BLOB_PLATE_BOUNDARY_DEG
            RenderTier.PLATE -> PLATE_LOW_BOUNDARY_DEG
            RenderTier.LOW -> LOW_PROXY_BOUNDARY_DEG
            RenderTier.PROXY -> PROXY_SHELL_BOUNDARY_DEG
            RenderTier.SHELL -> SHELL_WORLD_BOUNDARY_DEG
            RenderTier.WORLD -> Double.POSITIVE_INFINITY
        }

    /**
     * [tier] 的**下界**（度）：跌到下一档所需的最大物理半角。
     *
     * 降档滞回用：`θ ≤ lowerBoundaryDegrees(previous) × 0.90`。
     */
    fun lowerBoundaryDegrees(tier: RenderTier): Double =
        when (tier) {
            RenderTier.POINT -> 0.0
            RenderTier.BLOB -> POINT_BLOB_BOUNDARY_DEG
            RenderTier.PLATE -> BLOB_PLATE_BOUNDARY_DEG
            RenderTier.LOW -> PLATE_LOW_BOUNDARY_DEG
            RenderTier.PROXY -> LOW_PROXY_BOUNDARY_DEG
            RenderTier.SHELL -> PROXY_SHELL_BOUNDARY_DEG
            RenderTier.WORLD -> SHELL_WORLD_BOUNDARY_DEG
        }

    /**
     * 天体**类型**决定的层级上限（评审 R5）。
     *
     * 没有这张表，恒星 / 气巨也会被角径一路升到 `SHELL` / `WORLD`：恒星会露出发光的
     * 假地表，气巨会被当成"可降落"。
     *
     * @param kind 天体类型
     * @return 该类型的最高层级
     */
    fun typeCeiling(kind: RenderBodyKind): RenderTier =
        when (kind) {
            RenderBodyKind.STAR, RenderBodyKind.BLACK_HOLE -> RenderTier.LOW
            RenderBodyKind.GAS_GIANT -> RenderTier.SHELL
            RenderBodyKind.ROCKY -> RenderTier.WORLD
            RenderBodyKind.STRUCTURE -> RenderTier.LOW
        }

    /**
     * 角色决定的层级上限。
     *
     * 这是硬上限，**任何预算 / 角径都不能突破它**（模块规则 `first-principles.mdc` §四：
     * 次目标封顶，不许为了"好看"把团内星系升成模型）。
     *
     * @param role 渲染角色
     * @return 该角色的最高层级
     */
    fun roleCeiling(role: RenderRole): RenderTier =
        when (role) {
            RenderRole.PRIMARY -> RenderTier.WORLD
            RenderRole.SALIENT -> RenderTier.PROXY
            RenderRole.SECONDARY -> RenderTier.PROXY
            RenderRole.AMBIENT -> RenderTier.BLOB
        }

    /**
     * 是否处于"贴地带"（`SHELL` / `WORLD` 的语义边界，评审 R16）。
     *
     * 两条任一成立：物理半角 ≥ 60°，或离地 ≤ 40 km。贴地带内**禁止**因预算降档 ——
     * 脚下的地面降成贴片会露出"世界尽头"硬边，那是 P2 硬缺陷，比掉帧严重。
     *
     * @param physicalHalfAngleDegrees 物理半角（度）
     * @param altitudeAboveGroundM 离地高度（米）；未知时传 `Double.POSITIVE_INFINITY`
     */
    fun isSurfaceBand(
        physicalHalfAngleDegrees: Double,
        altitudeAboveGroundM: Double,
    ): Boolean = physicalHalfAngleDegrees >= PROXY_SHELL_BOUNDARY_DEG ||
        altitudeAboveGroundM <= SURFACE_TIER_MAX_ALTITUDE_M

    /**
     * 四条上限**取严**（层级序数的最小值）。
     *
     * ## 高度判据的位置（评审 R16）
     *
     * `SHELL` / `WORLD` 额外要求"离地 ≤ 40 km"：超过时**退到 [RenderTier.PROXY]**，
     * 不是退到 `LOW` —— 那颗天体在画面上依然很大，只是不该再"贴窗"。
     * 这一条是**层级选择**的独立上限（40 km），与地形接管门不是同一个数：
     * 接管门的上限是 `SurfaceDrawDistance.GROUND_DRAW_CEILING_M = 100 km`
     * （有大气天体 2026-12-11 起按角差，地球入口 ≈1.4 km）。两者不要互相代入。
     *
     * @param physicalHalfAngleDegrees 物理半角（度，不截断）
     * @param kind 天体类型
     * @param role 渲染角色
     * @param altitudeAboveGroundM 离地高度（米）；天体不在脚下时传 `POSITIVE_INFINITY`
     * @param budgetCeiling 预算给出的上限（`null` = 不压）
     * @return 本帧应使用的层级
     */
    fun resolve(
        physicalHalfAngleDegrees: Double,
        kind: RenderBodyKind,
        role: RenderRole,
        altitudeAboveGroundM: Double,
        budgetCeiling: RenderTier? = null,
    ): RenderTier {
        val fromAngle = tierFromAngle(physicalHalfAngleDegrees)
        val surfaceLimited =
            if (fromAngle.ordinal >= RenderTier.SHELL.ordinal &&
                altitudeAboveGroundM > SURFACE_TIER_MAX_ALTITUDE_M
            ) {
                RenderTier.PROXY
            } else {
                fromAngle
            }
        val budgetLimited = applyBudgetCeiling(surfaceLimited, role, physicalHalfAngleDegrees, altitudeAboveGroundM, budgetCeiling)
        return strictest(budgetLimited, typeCeiling(kind), roleCeiling(role))
    }

    /**
     * 预算上限的实际作用（评审 R2 的三条边界）。
     *
     * 1. `PRIMARY` **永不受**预算约束（它是抵达表演入场级别的唯一来源）；
     * 2. 贴地带完全豁免（[isSurfaceBand]）；
     * 3. 只往下压，不会往上抬。
     *
     * 3 s 滞回不在这里（它需要时间状态），见 [BudgetCeilingLatch]。
     *
     * @param tier 角径 / 高度决定的层级
     * @param role 角色
     * @param physicalHalfAngleDegrees 物理半角（度）
     * @param altitudeAboveGroundM 离地高度（米）
     * @param budgetCeiling 预算上限（`null` = 无压力）
     * @return 施加预算后的层级
     */
    fun applyBudgetCeiling(
        tier: RenderTier,
        role: RenderRole,
        physicalHalfAngleDegrees: Double,
        altitudeAboveGroundM: Double,
        budgetCeiling: RenderTier?,
    ): RenderTier {
        if (budgetCeiling == null) return tier
        if (role == RenderRole.PRIMARY) return tier
        if (isSurfaceBand(physicalHalfAngleDegrees, altitudeAboveGroundM)) return tier
        return if (budgetCeiling.ordinal < tier.ordinal) budgetCeiling else tier
    }

    /**
     * 层级切换的**滞回**（评审 R11）。
     *
     * | 方向 | 判据 |
     * | --- | --- |
     * | 升档 | `θ ≥ 上界 + max(上界×10%, 0.02°)`，且在本层级停留 ≥ 0.5 s |
     * | 降档 | `θ ≤ 下界 − max(下界×10%, 0.02°)`，且在本层级停留 ≥ 1.0 s |
     *
     * 绝对下限取**更严**者（不是更松者）：低端 `POINT/BLOB` 边界 0.05° 的 10% 只有
     * 0.005°，与星点层角径抖动同量级，比它更松的余量挡不住抖动。详见
     * `docs/changes/2026-11-26-render-tier-hysteresis-margin.md`。
     *
     * @param previous 上一帧的层级
     * @param physicalHalfAngleDegrees 本帧物理半角（度）
     * @param secondsInTier 已经在 [previous] 停留的秒数（同一层级累计；换档时归零）
     * @return 本帧应使用的层级（可能仍是 [previous]）
     */
    fun applyHysteresis(
        previous: RenderTier,
        physicalHalfAngleDegrees: Double,
        secondsInTier: Double,
    ): RenderTier {
        if (!physicalHalfAngleDegrees.isFinite() || physicalHalfAngleDegrees < 0.0) return previous
        val raw = tierFromAngle(physicalHalfAngleDegrees)
        if (raw == previous) return previous
        return if (raw.ordinal > previous.ordinal) {
            if (secondsInTier < UPSHIFT_MIN_DWELL_SECONDS) return previous
            val boundary = upperBoundaryDegrees(previous)
            val threshold = boundary + hysteresisMarginDegrees(boundary * (UPSHIFT_RATIO - 1.0))
            if (physicalHalfAngleDegrees >= threshold) raw else previous
        } else {
            if (secondsInTier < DOWNSHIFT_MIN_DWELL_SECONDS) return previous
            val boundary = lowerBoundaryDegrees(previous)
            val threshold = boundary - hysteresisMarginDegrees(boundary * (1.0 - DOWNSHIFT_RATIO))
            if (physicalHalfAngleDegrees <= threshold) raw else previous
        }
    }

    /**
     * 滞回余量（度）：`max(比值余量, 0.02°)`。
     *
     * @param ratioMargin 比值余量（度，= 阈值 × 10%）
     */
    private fun hysteresisMarginDegrees(ratioMargin: Double): Double =
        maxOf(ratioMargin, HYSTERESIS_FLOOR_DEG)

    /** 层级序数的最小值（取严）。 */
    fun strictest(vararg tiers: RenderTier?): RenderTier =
        tiers.filterNotNull().minByOrNull { it.ordinal } ?: RenderTier.POINT
}

/**
 * 预算上限的**3 秒滞回**（评审 R2 第 3 条：只在连续超预算 3 s 后下压，恢复 3 s 才抬回）。
 *
 * 为什么必须是状态而不是纯函数：预算压力是"持续一段时间的条件"，单帧高低会让
 * `PLATE` / `LOW` 每帧跳一次 —— 那正是评审要挡的"换脸"。
 *
 * 线程约定：只在组合根的帧回调里读写，不加锁。
 */
class BudgetCeilingLatch(
    private val holdSeconds: Double = RenderTiers.BUDGET_HYSTERESIS_SECONDS,
) {

    init {
        require(holdSeconds >= 0.0) { "滞回窗口不能为负（现在是 $holdSeconds s）" }
    }

    /** 当前生效的预算上限（`null` = 没有压力 / 还没到 3 s）。 */
    var activeCeiling: RenderTier? = null
        private set

    /** 已经连续"有压力"或"无压力"多少秒（方向记在 [pressureHeld] 里）。 */
    private var heldSeconds: Double = 0.0

    /** 当前累计的方向：`true` = 正在攒"下压"的时长。 */
    private var pressureHeld: Boolean = false

    /**
     * 推进一帧。
     *
     * @param overBudget 本帧是否超预算
     * @param ceiling 本帧预算允许的上限（`overBudget` 时才有意义）
     * @param deltaSeconds 本帧步长（秒）
     * @return 本帧应当使用的预算上限；`null` = 不压
     */
    fun update(
        overBudget: Boolean,
        ceiling: RenderTier?,
        deltaSeconds: Double,
    ): RenderTier? {
        val step = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0
        if (overBudget == pressureHeld) {
            heldSeconds += step
        } else {
            pressureHeld = overBudget
            heldSeconds = step
        }
        if (heldSeconds >= holdSeconds) {
            activeCeiling = if (pressureHeld) ceiling else null
        }
        return activeCeiling
    }

    /** `RENDER-TARGET` 探针用：一行读数。 */
    fun describe(): String =
        "预算上限=${activeCeiling?.titleZh ?: "无"} 已持续=${"%.1f".format(java.util.Locale.US, heldSeconds)}s"
}
