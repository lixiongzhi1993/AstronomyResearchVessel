package com.spacetraveler.universe

import java.util.Locale

/**
 * 一个天体的**扑面角径**：起点（远点）与终点（落点距）的物理半角。
 *
 * 只在 `PortholeEditorHost.showArrivalOf` 里构造一次，交给 [ArrivalPinPlanner] 判断
 * "这颗天体在 5 s 扑面里会不会换档、值不值得钉"。
 *
 * @param id 天体 id（必须与 `RenderCandidate.id` 同一套：`bodyId` 优先、退回显示名）
 * @param startHalfAngleDeg 扑面**起点**（远点）的物理半角（度）；未知时传 `NaN`
 * @param endHalfAngleDeg 扑面**终点**（落点距）的物理半角（度）
 * @param kind 天体类型（决定类型上限）
 * @param role 扑面**终点**的分类角色（用同一套 `RenderTargetClassifier` 在终点排布上算出来的那份；
 *   `AMBIENT` = 终态不可见）
 * @param isCenter 是否抵达的中心天体（`bodiesOf` 的第一颗）。中心天体恒钉，不看角色与跨档
 */
data class ArrivalBodyAngles(
    val id: String,
    val startHalfAngleDeg: Double,
    val endHalfAngleDeg: Double,
    val kind: RenderBodyKind,
    val role: RenderRole,
    val isCenter: Boolean,
)

/**
 * 一条定档请求：这颗天体在整段扑面里的层级固定为"按 [endHalfAngleDeg] 算出的那一档"。
 *
 * @param id 天体 id（与 `RenderCandidate.id` 同一套）
 * @param endHalfAngleDeg 扑面终点的物理半角（度）：定档按它判档，不按本帧角径
 * @param kind 天体类型
 * @param role 角色（决定角色上限；中心天体 `PRIMARY`、其余 `SECONDARY`）
 */
data class ArrivalPinRequest(
    val id: String,
    val endHalfAngleDeg: Double,
    val kind: RenderBodyKind,
    val role: RenderRole = RenderRole.PRIMARY,
)

/**
 * 定档计划的输出。
 *
 * @param requests 要定档的天体（`PRIMARY` 在前，其余按终点角径从大到小）
 * @param skipped 因为超过 [ArrivalPinPlanner.MAX_PINNED_BODIES] 被跳过的天体数（进日志）
 */
data class ArrivalPinPlan(
    val requests: List<ArrivalPinRequest>,
    val skipped: Int,
)

/**
 * **定档名单的纯函数**：从"起点 / 终点角径 + 终点角色"算出哪些天体需要在抵达帧定档。
 *
 * ## 规则（两句话）
 *
 * 1. **中心天体永远定档**；
 * 2. **伴星两条同时成立才定档**：扑面起点的档 ≠ 终点的档，且终态不是 `AMBIENT`（不可见）。
 *
 * ## 为什么伴星只在跨档时定档
 *
 * 定档的代价是"提前把终态层级建出来"。伴星在抵达帧往往还只是光点（`POINT` / `BLOB`），
 * 提前建一张贴片甚至低模是白花的钱；只有**会跨档**的那些才需要提前建 —— 它们本来也会在
 * 扑面中途建，早建只是把换档挪到白闪里，总建件量不变。
 *
 * 实测（2026-11-30，400 个生成系 + 真实星表前 35 群）：41% 的系里至少有一颗伴星跨档，
 * 最坏一例 `BLOB 0.066° → LOW 3.658°`（光斑长成低模真球）。所以这不是理论风险。
 *
 * ## 为什么终态不可见的伴星不钉
 *
 * 定档会压过预算与角色上限。若一颗伴星在扑面结束时**在视野外**（`AMBIENT`，角色上限
 * `BLOB`），把它钉成 `LOW` 会同时犯两个错：整段扑面白建一份低模，且解档那一帧
 * `LOW→BLOB` 硬切。实测 `chart:group/186/g0/s1` 的伴星 `b` 就是这样：定档 `低模`，
 * 扑面结束立刻 `TIER-SWITCH … b 低模→光斑 原因=角色上限背景`。
 *
 * ## 为什么有上限
 *
 * 定档会**压过预算上限**（定档期间不降档）。一个系若同时有十几颗伴星跨档，
 * 抵达帧就会一口气建十几份终态层级，把那一帧的预算吃穿。上限只截"最不显眼的那几颗"：
 * 按终点角径从大到小保留 —— 角径越小的换档越看不出来。
 */
object ArrivalPinPlanner {

    /**
     * 一次定档最多钉几颗（含中心天体）。
     *
     * 取 6：实测跨档系里 95% 只有 1–2 颗伴星（400 系 / 223 颗），6 已经留了三倍余量；
     * 再多就不是"防止换脸"，而是把抵达帧当成预建场。
     */
    const val MAX_PINNED_BODIES: Int = 6

    /**
     * 算出定档名单。
     *
     * @param bodies 本系全部天体（含中心天体）的起止角径与终态角色；顺序即 `bodiesOf` 的顺序，
     *   第一颗按中心天体处理（`isCenter` 由调用方填，这里只用来排序与决定角色）
     * @return 定档请求 + 被跳过的数量
     */
    fun plan(bodies: List<ArrivalBodyAngles>): ArrivalPinPlan {
        val candidates =
            bodies
                .filter { body ->
                    body.isCenter ||
                        (body.role != RenderRole.AMBIENT && crossesTier(body))
                }
                .sortedWith(
                    compareByDescending<ArrivalBodyAngles> { it.isCenter }
                        .thenByDescending { it.endHalfAngleDeg },
                )
        val kept = candidates.take(MAX_PINNED_BODIES)
        return ArrivalPinPlan(
            requests =
                kept.map {
                    ArrivalPinRequest(
                        id = it.id,
                        endHalfAngleDeg = it.endHalfAngleDeg,
                        kind = it.kind,
                        // 中心天体按 PRIMARY 定档（日志里的「主=」与角色上限都走这一支）；
                        // 伴星沿用终态角色，解档时分类算出来的角色上限不会比定档时更严。
                        role = if (it.isCenter) RenderRole.PRIMARY else it.role,
                    )
                },
            skipped = candidates.size - kept.size,
        )
    }

    /**
     * 这颗天体在扑面里会不会换档。
     *
     * 起点角径未知（`NaN` / 非有限）时按**会换**处理：定档只是提前建终态层级，
     * 而"漏钉"会让它在扑面中途换脸 —— 两种错的代价不对称。
     */
    private fun crossesTier(body: ArrivalBodyAngles): Boolean {
        val start = body.startHalfAngleDeg
        if (!start.isFinite() || !body.endHalfAngleDeg.isFinite()) return true
        return RenderTiers.tierFromAngle(start) != RenderTiers.tierFromAngle(body.endHalfAngleDeg)
    }
}

/**
 * **抵达帧定档**：天体在抵达表演里的渲染层级只在白闪满盖那一帧决定一次，之后整段不再变。
 *
 * ## 它取代了什么（BUG-0208 方案 A+）
 *
 * 旧设计（方案 §16 的装配窗口）假设"抵达表演期间主目标已经在窗外、只是画得粗"，
 * 于是让泵在表演里把主目标从入场级别热替换到完整层级。实测（BUG-0208）三条前提全不成立：
 *
 * | 旧前提 | 实测 |
 * | --- | --- |
 * | 主目标在窗外 | 到站前窗外是**出发**系统，目的地主星不在候选表里 ⇒ `primaryId = null` |
 * | 有 5–10 s 时间窗 | 窗口时钟在**到站那一帧**归零，而目的地的天体正是那一帧之后才进表 |
 * | 换件由泵执行 | 抵达表演的换件由 `WarpApproachRig` 执行（光斑 → 模型），泵一次都没参与 |
 *
 * 新一代的做法只有一句：**在抵达帧把层级定死，整段表演不换。** 换件（星系盘 → 行星系）
 * 仍然存在，但它发生在 `flashCover = 1` 的白闪里，玩家看不到；而扑面期间那颗越长越大的主星
 * 从第一帧起就是终态层级，不再有"纸板长到 28° 再突然变成真球"的换脸。
 *
 * ## 为什么定档依据是"扑面终点角径"而不是"这一帧角径"
 *
 * 抵达帧 `arrivedBodies` 摆的是**远点**（看得见整个行星系，恒星半角约 0.05°）。
 * 按这一帧角径分类只会得到 `POINT` / `BLOB`，然后这颗星在整个 5 s 扑面里被拉大成一张纸板。
 * 定档要的是"扑面结束时它有多大"（恒星约 14°），所以输入是终点角径，不是本帧角径。
 *
 * ## 多目标（2026-11-30 补）
 *
 * 伴星（行星 / 卫星）同一个问题：实测 41% 的系里至少有一颗伴星在扑面里跨档，
 * 最坏 `光斑 0.066° → 低模 3.658°`。名单由 [ArrivalPinPlanner] 决定：
 * 中心天体恒钉，伴星只在**会跨档**时钉，最多 [ArrivalPinPlanner.MAX_PINNED_BODIES] 颗。
 *
 * ## 为什么不需要"冻结 / 抑制降档 / 失败回退"
 *
 * 定档期间计划恒等于定档值：分类结果不再参与，因此不存在"降档请求"要拦；
 * 建件失败由渲染侧自己的 `failedTierPlan` 记账、`LoadPipeline.onFailed` 收窄建件上限，
 * 与本类无关。旧状态机那三个分支都是"每帧都在变的计划"才需要的。
 *
 * ## 线程
 *
 * 只在组合根的帧回调里读写，不加锁。
 */
class ArrivalTierPin {

    /** 定档相位（`render tiers status` 读 [describe]）。 */
    enum class Phase(val titleZh: String) {
        /** 没有定档（常态）。 */
        IDLE("未定档"),

        /** 已定档：名单里每个 id 的层级恒为它自己的定档值，直到解档。 */
        PINNED("已定档"),

        /** 刚解档（保留读数，便于日志确认定档确实结束）。 */
        RELEASED("已解档"),
    }

    /** 当前相位。 */
    var phase: Phase = Phase.IDLE
        private set

    /** 被定档的**中心天体** id；没定档时为 `null`（伴星 id 见 [pinnedIds]）。 */
    var pinnedId: String? = null
        private set

    /** 中心天体的定档层级；没定档时为 `null`。 */
    var pinnedTier: RenderTier? = null
        private set

    /** 本帧所有被定档的 id（中心天体在前；顺序稳定，进日志与覆写都用它）。 */
    val pinnedIds: List<String>
        get() = pinnedTiers.keys.toList()

    /** id → 定档层级。 */
    private val pinnedTiers = LinkedHashMap<String, RenderTier>()

    /** 定档到期时刻（单调时钟，秒）；没定档时为 `NaN`。 */
    private var expiresAtSeconds: Double = Double.NaN

    /**
     * 定档一帧（多目标版本）。
     *
     * @param requests 定档名单（[ArrivalPinPlanner] 的输出）；空表时什么都不做
     * @param nowSeconds 本帧单调时钟（秒）
     * @param durationSeconds 定档持续时长（秒，= 扑面时长）；到期自动解档
     * @param pipelineCeiling 本流水线的层级上限（天球层通常是 `PROXY`）
     * @return 待落日志的行（每颗一行 `ASSEMBLY: 定档 …`）
     */
    fun pin(
        requests: List<ArrivalPinRequest>,
        nowSeconds: Double,
        durationSeconds: Double,
        pipelineCeiling: RenderTier,
    ): List<String> {
        if (requests.isEmpty()) return emptyList()
        pinnedTiers.clear()
        pinnedId = null
        pinnedTier = null
        val format = Locale.US
        val lines = ArrayList<String>(requests.size)
        for (request in requests) {
            val angleTier = RenderTiers.tierFromAngle(request.endHalfAngleDeg)
            // 与 `RenderTierPump.resolveTier` 同一套取严顺序：角径 → 类型 / 角色 → 流水线上限。
            // 不走滞回：这是**一次性决定**，滞回只在"计划每帧都在变"时才有意义。
            val resolved =
                RenderTiers.strictest(
                    RenderTiers.resolve(
                        physicalHalfAngleDegrees = request.endHalfAngleDeg,
                        kind = request.kind,
                        role = request.role,
                        altitudeAboveGroundM = Double.POSITIVE_INFINITY,
                    ),
                    pipelineCeiling,
                )
            pinnedTiers[request.id] = resolved
            val angleText =
                if (request.endHalfAngleDeg.isFinite()) {
                    "%.2f".format(format, request.endHalfAngleDeg)
                } else {
                    "—"
                }
            if (request.role == RenderRole.PRIMARY && pinnedId == null) {
                pinnedId = request.id
                pinnedTier = resolved
            }
            lines +=
                if (request.role == RenderRole.PRIMARY) {
                    "ASSEMBLY: 定档 主=${request.id} 档=${resolved.titleZh}" +
                        " 依据=扑面终点 ${angleText}°（角径档=${angleTier.titleZh}）" +
                        " 持续=${"%.1f".format(format, safeDurationSeconds(durationSeconds))}s"
                } else {
                    "ASSEMBLY: 定档 伴=${request.id} 档=${resolved.titleZh}" +
                        " 依据=扑面终点 ${angleText}°（角径档=${angleTier.titleZh}）"
                }
        }
        phase = Phase.PINNED
        val safeDuration = safeDurationSeconds(durationSeconds)
        expiresAtSeconds =
            if (nowSeconds.isFinite()) nowSeconds + safeDuration else Double.NaN
        return lines
    }

    /**
     * 某个目标本帧被定档的层级。
     *
     * @param id 目标 id（`null` = 本帧没有目标）
     * @return 定档值；没定档 / id 不在名单里时 `null`（调用方用分类结果）
     */
    fun tierFor(id: String?): RenderTier? =
        if (phase == Phase.PINNED && id != null) pinnedTiers[id] else null

    /**
     * 推进一帧：到期就解档。
     *
     * @param nowSeconds 本帧单调时钟（秒）
     * @return 待落日志的行（解档那一帧一行，其余为空）
     */
    fun advance(nowSeconds: Double): List<String> {
        if (phase != Phase.PINNED) return emptyList()
        // 时钟倒退（nanos 溢出前的重建帧）或没登记到期时刻时**不解档**：
        // 宁可多定一帧，也不要在表演中途因为一个坏时钟突然换档。
        if (!nowSeconds.isFinite() || !expiresAtSeconds.isFinite()) return emptyList()
        if (nowSeconds < expiresAtSeconds) return emptyList()
        return release("到期")
    }

    /**
     * 解档（幂等）。
     *
     * @param reason 原因（进日志：`扑面结束` / `到期` / `离开行星系`）
     * @return 待落日志的行（只有真正从 `PINNED` 转出时一行）
     */
    fun release(reason: String): List<String> {
        if (phase != Phase.PINNED) return emptyList()
        val id = pinnedId
        val held = pinnedTier
        val companions = (pinnedTiers.size - if (id != null) 1 else 0).coerceAtLeast(0)
        pinnedTiers.clear()
        phase = Phase.RELEASED
        pinnedId = null
        pinnedTier = null
        expiresAtSeconds = Double.NaN
        return listOf(
            "ASSEMBLY: 解档 主=${id ?: "无"} 保持=${held?.titleZh ?: "无"} 伴=$companions 原因=$reason",
        )
    }

    /** 静默复位（`render tiers off` / 场景重建）：不落日志。 */
    fun reset() {
        phase = Phase.IDLE
        pinnedTiers.clear()
        pinnedId = null
        pinnedTier = null
        expiresAtSeconds = Double.NaN
    }

    /** 一行读数（`render tiers status` 用）。 */
    fun describe(): String =
        when (phase) {
            Phase.IDLE -> "未定档"
            Phase.PINNED -> {
                val main = pinnedTier?.titleZh ?: "无"
                val companions = pinnedTiers.size - if (pinnedId != null) 1 else 0
                if (companions > 0) "定档=$main+${companions}伴" else "定档=$main"
            }
            Phase.RELEASED -> "已解档"
        }

    /** 持续时长兜底：非有限 / 非正数按 0（到期由 next frame 立即解档）。 */
    private fun safeDurationSeconds(durationSeconds: Double): Double =
        if (durationSeconds.isFinite() && durationSeconds > 0.0) durationSeconds else 0.0
}
