package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.min

/**
 * 流式调度的显式状态（`t3-terrain-implementation-plan.md` §5、`landing-next-implementation-plan.md` §5.2）。
 *
 * 状态**由输入推出来**，不是靠外部一步一步设：同一个位置、同一个预算，跑多少次都到同一个状态。
 * 这样"卡在 Warming 不出来"这类问题在单测里就能复现，不必等模拟器。
 */
enum class TerrainStreamState {
    /** 不在 T3、也没有任何占用：什么都不做。 */
    IDLE,

    /** 预热窗口（跃迁倒计时）：只预生成 / 预上传，不淘汰。 */
    WARMING,

    /** 正常调度：在 T3 带内按环推进。 */
    TRACKING,

    /** 槽位装不下整份计划：冻结最外环（`droppedByCapacity > 0`）。 */
    DEGRADED,

    /** 离开 T3：逐帧归还槽位，不是一次性清空（避免一帧几十次 `replace`）。 */
    EVICTING,
}

/**
 * 一帧的输入：**当前位置 + 预算 + 是否在 T3 带内**。
 *
 * 全部是值，不含回调也不含协程句柄 —— 这样 [TerrainStreamer] 能在 JVM 里被逐帧驱动
 * （`modular-decoupling.mdc` §四的验金石）。
 *
 * @param bodySeed 天体种子（来自 [BodyScale.seed]，跨会话不变）
 * @param bodyRadiusM 天体平均半径（米）
 * @param subPointDirection 脚下方向（**天体坐标**，单位向量不必精确归一化）
 * @param eyeAltitudeM 眼睛离**平均球面**的高度（米）
 * @param viewDirection 本帧注视方向（**天体坐标**）；[DoubleVec3.ZERO] = 无偏好，按 `(x, y)` 顺序
 * @param ringCount 环数；调用方按槽位预算往下调时不改这里，改 [TerrainStreamer.slotCapacity]
 * @param deltaSeconds 距上一帧的秒数。只用于"每秒进入新块"的令牌桶；非有限值按 0 处理
 * @param isTerrainEnabled 组合根判定"这一帧允许用真几何地形"（`canUseTerrainBand` 的结果）。
 *   `false` 时流式调度只做归还，**不新建**
 * @param pinnedChunks 毫米档常驻块（本帧**不许淘汰**、优先生成），由
 *   [TerrainLodPolicy.millimeterPinnedChunks] 算出。空集 = 无常驻（默认）
 * @param externalPlan 外部给的计划（瓦片流 `SURF-12` 的结论）。`null` = 用环带计划
 *   （[TerrainLodPolicy.rankForView]）。非 `null` 时**整份取代**环带计划，本类不再算
 *   `TerrainLodPolicy.plan` —— 两条路径的计划口径不同，混用会让 `ringIndex` 变成两种含义
 */
data class TerrainStreamRequest(
    val bodySeed: Long,
    val bodyRadiusM: Double,
    val subPointDirection: DoubleVec3,
    val eyeAltitudeM: Double,
    val viewDirection: DoubleVec3 = DoubleVec3.ZERO,
    val ringCount: Int = TerrainLodPolicy.RING_COUNT,
    val deltaSeconds: Double = 1.0 / 60.0,
    val isTerrainEnabled: Boolean = true,
    val pinnedChunks: Set<TerrainChunkKey> = emptySet(),
    val externalPlan: List<RankedTerrainChunk>? = null,
) {
    init {
        require(bodyRadiusM > 0.0) { "天体半径必须为正，收到 $bodyRadiusM" }
        require(ringCount >= 1) { "环数必须 ≥ 1，收到 $ringCount" }
    }
}

/**
 * 一块地形与它占用的槽位（适配层照着它去 `replaceWithMeshModel`）。
 *
 * @param key 块地址
 * @param slotIndex 网格槽下标（0 until [TerrainStreamer.slotCapacity]）
 * @param ringIndex 它属于第几环（0 = 最近）；[TerrainStreamer.PINNED_OUT_OF_PLAN_RING]（-1）=
 *   本帧计划外的毫米档常驻块（没有真实环号，只用于日志与优先级断言）
 */
data class TerrainChunkSlotTask(
    val key: TerrainChunkKey,
    val slotIndex: Int,
    val ringIndex: Int,
)

/**
 * 一帧的结论：该生成什么、该上传什么、该归还什么。
 *
 * **三个列表互不重叠**，且都已被本帧预算裁过（调用方不必再数上限）。
 *
 * @param state 本帧状态
 * @param builds 交给**后台线程**生成坐标的块（每块一次 `TerrainChunkMeshBuilder.build`）
 * @param uploads 已生成完、可以 `replaceWithMeshModel` 的块。**必须**在完成后调 [TerrainStreamer.onUploadFinished]
 * @param evictions 本帧归还的槽位对应的块地址（适配层把它们隐藏 / 归还）
 * @param wantedChunkCount 本帧计划要显示的块数（已按槽位截断）
 * @param droppedByCapacity 因为槽位不够而没有排进计划的块数；`> 0` ⇒ 最外环被冻结
 * @param residentChunkCount 已经在画面上的块数
 * @param inFlightCount 正在后台生成的块数
 * @param pinnedChunkCount 本帧**生效**的常驻块数（⊆ [TerrainStreamTick.wantedChunkCount]）
 * @param droppedPinnedCount 请求常驻但本帧没生效的块数（槽位/计划里没有它）。
 *   `> 0` ⇒ 常驻被降级，槽位不足时会先牺牲它，而不是牺牲常驻块本身
 */
data class TerrainStreamTick(
    val state: TerrainStreamState,
    val builds: List<TerrainChunkSlotTask>,
    val uploads: List<TerrainChunkSlotTask>,
    val evictions: List<TerrainChunkKey>,
    val wantedChunkCount: Int,
    val droppedByCapacity: Int,
    val residentChunkCount: Int,
    val inFlightCount: Int,
    val pinnedChunkCount: Int = 0,
    val droppedPinnedCount: Int = 0,
    /**
     * 本帧被逐环换级保护下来的**兜底块**数（不在计划里、但覆盖着还在生成的细块）。
     *
     * `> 0` 是**预期**状态：说明换级正在进行，画面由粗一级的块兜着，不会露洞。
     * 若它长期不回落（十几帧都是同一个非零值），说明细化被卡住了，去查生成预算与失败重试。
     */
    val retainedBackdropCount: Int = 0,
) {
    /** 一行读数，用于 `T3-STREAM` 日志。 */
    fun describe(): String =
        "状态=$state 计划=$wantedChunkCount 丢=$droppedByCapacity 在画=$residentChunkCount " +
            "在飞=$inFlightCount 生成=${builds.size} 上传=${uploads.size} 归还=${evictions.size} " +
            "常驻=$pinnedChunkCount 弃常驻=$droppedPinnedCount 兜底=$retainedBackdropCount"
}

/**
 * T3 真几何地形的**流式调度状态机**（切片 C 的纯逻辑一半，`t3-terrain-implementation-plan.md` §5）。
 *
 * ## 它做什么、不做什么
 *
 * | 层 | 职责 |
 * | --- | --- |
 * | 本类 | 选哪些块、占哪个槽、每帧生成 / 上传 / 归还各几个、状态是什么 |
 * | 适配层（`surface/adapter/TerrainMeshPool`） | 预建 `MeshResource`、`replaceWithMeshModel`、实体显隐 |
 * | 组合根 | 每帧喂 [TerrainStreamRequest]、把 [TerrainStreamTick] 转成调用；判 `isTerrainEnabled` |
 *
 * 本类**不 import 任何平台 SDK、不碰线程、不碰 GPU 资源**，所以能在 JVM 上逐帧驱动
 * （`TerrainStreamerTest`）。它也不会自己 `delay()` 等生成 —— 生成完成由
 * [onBuildFinished] / [onBuildFailed] 报告（`modular-decoupling.mdc` §三：不用时间当同步机制）。
 *
 * ## 三条硬约束（都来自设计，不要在这里自由发挥）
 *
 * 1. **槽位总量固定**：会话内只 `replace` 不 `create`，把"进 T3 卡 0.66 s"摊掉（S0 实测）。
 * 2. **每帧预算固定**：生成 ≤ [maxBuildsPerTick]、上传 ≤ [maxUploadsPerTick]、
 *    在飞 ≤ [maxInFlightBuilds]、每秒进入新块 ≤ [maxNewChunksPerSecond]。
 *    `replaceWithMeshModel` 625 顶点实测 9.29 ms（S0），所以上传一次就是一帧的大头。
 * 3. **块地址稳定**：同一个 [TerrainChunkKey] 永远对应同一份顶点（高度是方向的纯函数），
 *    所以卸载不等于"下次重新长一样"，只是"把同一份顶点再算一次"。
 * 4. **毫米档常驻优先**：`request.pinnedChunks` 里的块不许淘汰（哪怕它已不在本帧计划里），
 *    并被排到生成 / 上传队列最前。它**不是**第二套计划：常驻块照样不改变"画面该显示哪些块"，
 *    只是把"脚下 30 m 内反复建了又弃"这条尖峰掐掉（`design/millimeter-tier.md` §3.2）。
 *
 * ## 槽位守恒
 *
 * `resident + 在飞 + 待上传 + 正在上传 + 空闲 = slotCapacity` 恒成立（单测锁住）。
 * 任何一条路径忘了归还槽位，都会表现为"跑一会儿就不出新块了"，而且日志里没有报错 ——
 * 所以这是本类最需要断言的一条不变式。
 *
 * ## 线程约定
 *
 * 非线程安全，只在**组合根的一个线程**上调用。后台线程只收到 [TerrainChunkSlotTask] 的**值**，
 * 算完后把结果交回同一个线程（[onBuildFinished] 不是线程安全的，不要在生成线程里直接调）。
 *
 * @param slotCapacity 网格槽总数。默认 `环数 × 9`（[TerrainLodPolicy.RING_COUNT] = 4 ⇒ 36），
 *   必须**恰好等于**计划块数：小于它时每帧会裁掉最外环的块，覆盖半径掉一档
 *   （2026-11-18 的 `计划=24 丢=3` 就是 24 槽只装 3 环 27 块的结果）
 * @param maxBuildsPerTick 每帧最多排几块去生成。取 2：生成在后台，但每块都要读高度场
 * @param maxUploadsPerTick 每帧最多上传几块。取 1：625 顶点 `replace` 实测 9.29 ms，是整帧最大的单项
 * @param maxInFlightBuilds 同时在飞的生成任务上限。取 3：再多就说明"排得比算得快"，
 *   只会把内存抬高而不会更快出块
 * @param maxEvictionsPerTick 每帧最多归还几个槽。取 1：归还同样要碰 ECS，不该一帧几十次
 * @param maxNewChunksPerSecond 每秒允许**新进入**的块数（令牌桶稳态值）。环带取 8；
 *   瓦片流必须 ≥ 每秒要换的块数（50 m/s ≈ 24），见 `TileBudget.DEFAULT_NEW_TILES_PER_SECOND`
 */
class TerrainStreamer(
    val slotCapacity: Int = DEFAULT_SLOT_CAPACITY,
    private val maxBuildsPerTick: Int = DEFAULT_MAX_BUILDS_PER_TICK,
    private val maxUploadsPerTick: Int = DEFAULT_MAX_UPLOADS_PER_TICK,
    private val maxInFlightBuilds: Int = DEFAULT_MAX_IN_FLIGHT_BUILDS,
    private val maxEvictionsPerTick: Int = DEFAULT_MAX_EVICTIONS_PER_TICK,
    private val maxNewChunksPerSecond: Double = DEFAULT_MAX_NEW_CHUNKS_PER_SECOND,
) {

    init {
        require(slotCapacity > 0) { "槽位总数必须 > 0，收到 $slotCapacity" }
        require(maxBuildsPerTick > 0) { "每帧生成上限必须 > 0，收到 $maxBuildsPerTick" }
        require(maxUploadsPerTick > 0) { "每帧上传上限必须 > 0，收到 $maxUploadsPerTick" }
        require(maxInFlightBuilds > 0) { "在飞上限必须 > 0，收到 $maxInFlightBuilds" }
        require(maxEvictionsPerTick > 0) { "每帧归还上限必须 > 0，收到 $maxEvictionsPerTick" }
        require(maxNewChunksPerSecond > 0.0) {
            "每秒新块上限必须 > 0，收到 $maxNewChunksPerSecond"
        }
    }

    /**
     * 空闲槽位（后进先出无所谓：同一帧内谁先拿到不影响画面）。
     *
     * 初始化时按 [slotCapacity] 一次建满：会话内不再 new，对应"只 replace 不 create"。
     */
    private val freeSlots = ArrayDeque<Int>().apply { for (slot in 0 until slotCapacity) addLast(slot) }

    /** 块 → 槽位。块的整个生命周期（生成中 / 待上传 / 正在上传 / 在画）都由它记着槽。 */
    private val slotOfChunk = LinkedHashMap<TerrainChunkKey, Int>()

    /** 已排给后台、还没回报结果的块。 */
    private val inFlightChunks = LinkedHashSet<TerrainChunkKey>()

    /** 后台算完、等着上传的块（按完成顺序，先完成先上传）。 */
    private val pendingUploadChunks = LinkedHashSet<TerrainChunkKey>()

    /** 已交给适配层、等待 `replace` 完成的块。占着槽，但还不在画面上。 */
    private val uploadingChunks = LinkedHashSet<TerrainChunkKey>()

    /** 已在画面上的块 → 上次被需要的时间（LRU 依据）。 */
    private val residentChunks = LinkedHashMap<TerrainChunkKey, ResidentChunk>()

    /** 生成失败的块 → 允许重试的帧号（失败不该每帧重试，那会把预算吃光）。 */
    private val retryAfterTick = HashMap<TerrainChunkKey, Int>()

    /** 帧计数：LRU 与失败冷却的时钟。 */
    private var tickIndex: Int = 0

    /** 新块令牌（单位：块）。初值给满 burst，让预热窗口能一次排满一波。 */
    private var newChunkTokens: Double = burstTokenCapacity()

    /** 是否处于预热窗口（[warmUp] 打开、[beginTracking] 关闭）。 */
    private var isWarming: Boolean = false

    /** 上一帧"想要"的块（[onBuildFinished] 判"算完时还需不需要它"用）。 */
    private var lastWantedChunks: Set<TerrainChunkKey> = emptySet()

    /** 上一帧是否允许用真几何地形（同上）。 */
    private var lastTerrainEnabled: Boolean = false

    /** 上一帧生效的常驻块数（只给 [statusText] 用，不参与调度）。 */
    private var lastPinnedCount: Int = 0

    /**
     * 本帧被"逐环换级"保护下来的兜底块（按 LRU 顺序，最老的在前）。
     *
     * 这些块不在本帧计划里，但它覆盖的地面上有更细的块还在生成 —— 现在删掉就会露洞
     * （判据见 [TerrainRingSwitch.mayRetire]）。它们只受**软保护**：
     * 槽位耗尽、需要腾地方给新块时，仍然会把最老的这块还回去（否则新块永远排不上，
     * 兜底块就成了永久占位）。
     */
    private val retainedBackdrops = LinkedHashSet<TerrainChunkKey>()

    /** 上一帧留下的兜底块数（只给 [statusText] 与 [TerrainStreamTick] 用）。 */
    private var lastRetainedBackdropCount: Int = 0

    /** 上一帧的常驻集（[onBuildFinished] 判"算完时还需不需要"用）。 */
    private var lastPinnedChunks: Set<TerrainChunkKey> = emptySet()

    /**
     * 最近几帧"想要过"的块（FIFO，容量 [RECENT_WANTED_CAPACITY_FACTOR] × 槽位）。
     *
     * ## 为什么必须有这一份
     *
     * 生成在后台、有 1–3 帧的延迟。移动时块地址每帧都在变，若"算完时只认**本帧**计划"，
     * 那么 50 m/s 以上**每一次生成都白做**：算完的那一刻它已经不在计划里，被直接丢弃
     * 并归还槽位。2026-11-29 仿真实测（`TiledStreamSimulationTest`）：
     * 50 m/s 时上传 40 块 / 归还 41 块，150 m/s 时上传 **0** 块 —— 不是"慢"，是"从不显示"。
     *
     * 判据从"此刻还要不要它"放宽成"最近几帧有没有要过它"：这段时间内它的 LOD 只会差一级，
     * 画出来是"粗一点"，而不是"地面上一个洞"。真正过期的块仍会由 LRU 逐帧归还。
     */
    private val recentWantedChunks = LinkedHashSet<TerrainChunkKey>()

    /** 本帧计划要显示的块数（对外只读，日志用）。 */
    val wantedChunkCount: Int get() = lastWantedChunks.size

    /** 已在画面上的块数。 */
    val residentChunkCount: Int get() = residentChunks.size

    /** 正在后台生成的块数。 */
    val inFlightCount: Int get() = inFlightChunks.size

    /** 后台算完、等着上传的块数。 */
    val pendingUploadCount: Int get() = pendingUploadChunks.size

    /** 已交给适配层、还没 `replace` 完成的块数。 */
    val uploadingCount: Int get() = uploadingChunks.size

    /** 空闲槽位数；与 [residentChunkCount] 一起用于断言"槽位守恒"。 */
    val freeSlotCount: Int get() = freeSlots.size

    /** 某个块当前是否已在画面上。 */
    fun isResident(key: TerrainChunkKey): Boolean = residentChunks.containsKey(key)

    /**
     * 已在画面上的块地址（只读快照，给父级兜底算 `protectedAncestors` 用）。
     *
     * 返回新建的集合：调用方每帧会遍历它，直接暴露内部 `keys` 视图会在遍历期间
     * 被下一帧的 `update()` 改到（`ConcurrentModificationException` 的经典形态）。
     */
    fun residentKeys(): Set<TerrainChunkKey> = LinkedHashSet(residentChunks.keys)

    /** 某个块占用的槽位；不在任何阶段时为 `null`。 */
    fun slotIndexOf(key: TerrainChunkKey): Int? = slotOfChunk[key]

    /** 进入预热窗口（跃迁倒计时内）：允许生成与上传，但不归还槽位。 */
    fun warmUp() {
        isWarming = true
    }

    /** 预热结束、真正进入 T3 带：转入正常调度。 */
    fun beginTracking() {
        isWarming = false
    }

    /**
     * 推进一帧：算出这一帧该生成 / 上传 / 归还什么。
     *
     * 顺序是固定的（顺序决定同一帧内的槽位是否够用，不能换）：
     *
     * 1. 算"想要"的块，并按槽位截断（[TerrainLodPolicy.rankForView] 的环号 + 注视方向序）
     * 2. 给还在计划里的在画块续命（LRU 时钟）
     * 3. 归还不在计划里的在画块（≤ [maxEvictionsPerTick]）；`isTerrainEnabled = false` 时改成
     *    **全部**在画块按 LRU 归还（那时"计划"仍算得出来，但它已经不作数）
     * 4. 排上传（≤ [maxUploadsPerTick]）；已经不需要的直接丢，不再上传
     * 5. 排生成（≤ [maxBuildsPerTick]、在飞 ≤ [maxInFlightBuilds]、令牌桶）
     *
     * @param request 本帧位置与预算
     * @return 本帧结论；三个列表都不含重复项
     */
    fun update(request: TerrainStreamRequest): TerrainStreamTick {
        tickIndex++
        accumulateNewChunkTokens(request.deltaSeconds)

        val ranked =
            request.externalPlan
                ?: TerrainLodPolicy.rankForView(
                    plan =
                        TerrainLodPolicy.plan(
                            bodySeed = request.bodySeed,
                            bodyRadiusM = request.bodyRadiusM,
                            subPointDirection = request.subPointDirection,
                            eyeAltitudeM = request.eyeAltitudeM,
                            ringCount = request.ringCount,
                        ),
                    viewDirection = request.viewDirection,
                )
        val wanted = ranked.take(slotCapacity)
        val wantedKeys = wanted.mapTo(HashSet(wanted.size)) { it.key }
        val ringOfChunk = HashMap<TerrainChunkKey, Int>(wanted.size)
        for (entry in wanted) ringOfChunk[entry.key] = entry.ringIndex
        lastWantedChunks = wantedKeys
        lastTerrainEnabled = request.isTerrainEnabled
        val droppedByCapacity = ranked.size - wanted.size

        // ---- 0. 常驻集（毫米档）：**以调用方给的为准**，不按"是否在本帧计划里"过滤 ----
        //
        // 为什么不过滤：常驻的意义正是"哪怕这一帧不在计划里（槽位裁剪 / 环数下调 / 漂过半块）
        // 也不许淘汰"。若先按 `wantedKeys` 过滤，常驻就退化成"本来就有的保护"，等于没做。
        // 唯一的上限是槽位总量：钉超过槽位数量的点没有意义，按地址序保留前 `slotCapacity` 个，
        // 其余的记进 `droppedPinnedCount`（这就是"槽位不足时先解除常驻"的降级路径）。
        val pinnedOrder =
            request.pinnedChunks
                .sortedWith(compareBy({ it.level }, { it.face }, { it.x }, { it.y }))
                .take(slotCapacity)
        val pinnedKeys = pinnedOrder.toHashSet()
        val droppedPinnedCount = request.pinnedChunks.size - pinnedKeys.size
        lastPinnedChunks = pinnedKeys
        lastPinnedCount = pinnedKeys.size

        // 最近要过的块：本帧的计划 + 常驻并进去，超出容量从最老的开始丢。
        // 必须在"排上传 / 生成"之前更新，这样同一帧内的判定用的就是本帧的最新记录。
        for (entry in wanted) recentWantedChunks.add(entry.key)
        for (key in pinnedKeys) recentWantedChunks.add(key)
        val recentCapacity = slotCapacity * RECENT_WANTED_CAPACITY_FACTOR
        while (recentWantedChunks.size > recentCapacity) {
            val oldest = recentWantedChunks.first()
            recentWantedChunks.remove(oldest)
        }

        // 生成 / 上传的先后：常驻先（计划内的常驻按原名次，计划外的排在计划内常驻之后）
        val buildQueue = ArrayList<RankedTerrainChunk>(wanted.size + pinnedKeys.size)
        for (key in pinnedOrder) {
            buildQueue +=
                RankedTerrainChunk(
                    key = key,
                    ringIndex = ringOfChunk[key] ?: PINNED_OUT_OF_PLAN_RING,
                    viewAngleRad = 0.0,
                )
        }
        for (entry in wanted) if (!pinnedKeys.contains(entry.key)) buildQueue += entry

        // ---- 1. 在画块续命（顺序决定 LRU 的先后）----
        for (key in residentChunks.keys) {
            if (wantedKeys.contains(key)) residentChunks.getValue(key).lastUsedTick = tickIndex
        }

        val evictions = ArrayList<TerrainChunkKey>()
        retainedBackdrops.clear()
        if (!request.isTerrainEnabled) {
            // 离开 T3：先把**没用完**的中间态全部丢掉（这些块上不了画面，留着只会占槽）
            for (key in pendingUploadChunks.toList()) releaseSlot(key)
            for (key in uploadingChunks.toList()) releaseSlot(key)
            // 在飞的不能撤销，但也不再等它：完成时由 `onBuildFinished` 直接归还
            for (key in leastRecentlyUsedResident()) {
                if (evictions.size >= maxEvictionsPerTick) break
                evictions += key
                releaseSlot(key)
            }
        } else {
            // ---- 2. 归还不在计划里的在画块（逐帧，避免一次几十次 ECS 写）----
            //
            // 逐环换级：不在计划里的粗块**不许抢在细块上屏之前退场**。
            // 换级（种子变细一级）会让整份计划换地址，此时上一帧在画的块全部"不在计划里"；
            // 若照旧逐帧归还，屏幕上会先是"外围一圈空白"，再是"越降越空"（BUG-0350）。
            // 判据在 `TerrainRingSwitch`：它覆盖的地面上有更细的块被要、且那些细块还没全在画
            // ⇒ 它是那片地唯一的画面，留着。软保护上限 [MAX_RETAINED_BACKDROPS]。
            val residentKeySet = residentChunks.keys.toHashSet()
            for (key in leastRecentlyUsedUnwanted()) {
                if (!TerrainRingSwitch.mayRetire(key, wantedKeys, residentKeySet)) {
                    if (retainedBackdrops.size < MAX_RETAINED_BACKDROPS) {
                        retainedBackdrops.add(key)
                        continue
                    }
                    // 兜底块已经够多了：宁可淘汰最老的一块兜底，也不让槽位被永久占住。
                    val oldest = retainedBackdrops.firstOrNull()
                    if (oldest != null) retainedBackdrops.remove(oldest)
                }
                if (evictions.size >= maxEvictionsPerTick) break
                // 毫米档常驻：哪怕这一帧已经不在计划里（换环数 / 裁剪 / 移动过半块），也不淘汰。
                // 出了 30 m 就不再出现在 pinnedChunks 里，下一帧照常按 LRU 归还 —— 不会漏。
                if (pinnedKeys.contains(key)) continue
                evictions += key
                releaseSlot(key)
            }
        }
        lastRetainedBackdropCount = retainedBackdrops.size

        // ---- 3. 排上传 ----
        val uploads = ArrayList<TerrainChunkSlotTask>()
        if (request.isTerrainEnabled) {
            // 常驻块先上传：它们就在脚下，晚一帧就是"脚下少一块"
            val uploadOrder =
                if (pinnedKeys.isEmpty()) {
                    pendingUploadChunks.toList()
                } else {
                    pendingUploadChunks.toList().sortedBy { if (pinnedKeys.contains(it)) 0 else 1 }
                }
            for (key in uploadOrder) {
                if (uploads.size >= maxUploadsPerTick) break
                // 算完了但最近几帧都没人要过（视线转开 / 换了位置 / 换了 LOD）：
                // 直接丢，省一次 9.29 ms。这里必须用 recent 而不是本帧的 wanted ——
                // 用本帧 wanted 会把"1 帧前还要、这 1 帧刚超出去"的块全丢掉，
                // 移动时等于从不显示（见 [recentWantedChunks] 的实测读数）。
                if (!wantedKeys.contains(key) &&
                    !pinnedKeys.contains(key) &&
                    !recentWantedChunks.contains(key)
                ) {
                    releaseSlot(key)
                    continue
                }
                val slot = slotOfChunk[key] ?: continue
                pendingUploadChunks.remove(key)
                uploadingChunks.add(key)
                uploads +=
                    TerrainChunkSlotTask(
                        key = key,
                        slotIndex = slot,
                        ringIndex = ringOfChunk[key] ?: PINNED_OUT_OF_PLAN_RING,
                    )
            }
        }

        // ---- 4. 排生成 ----
        val builds = ArrayList<TerrainChunkSlotTask>()
        if (request.isTerrainEnabled) {
            for (entry in buildQueue) {
                if (builds.size >= maxBuildsPerTick) break
                if (inFlightChunks.size >= maxInFlightBuilds) break
                if (newChunkTokens < 1.0) break
                val key = entry.key
                if (residentChunks.containsKey(key)) continue
                if (inFlightChunks.contains(key)) continue
                if (pendingUploadChunks.contains(key)) continue
                if (uploadingChunks.contains(key)) continue
                if ((retryAfterTick[key] ?: -1) > tickIndex) continue
                // 槽位没了：先回收**最老的兜底块**。兜底块只是"别露洞"的软保护，
                // 没有它新块永远排不上，洞也永远填不上（否则换级时就地死锁）。
                val slot = freeSlots.removeFirstOrNull() ?: reclaimOldestBackdrop(evictions) ?: break
                newChunkTokens -= 1.0
                slotOfChunk[key] = slot
                inFlightChunks.add(key)
                builds +=
                    TerrainChunkSlotTask(
                        key = key,
                        slotIndex = slot,
                        ringIndex = entry.ringIndex,
                    )
            }
            // 冷却到期的失败记录可以清掉，避免表无限增长
            if (retryAfterTick.isNotEmpty()) {
                val expired = retryAfterTick.filterValues { it <= tickIndex }.keys.toList()
                for (key in expired) retryAfterTick.remove(key)
            }
        }

        val state =
            when {
                !request.isTerrainEnabled ->
                    if (holdsAnySlot()) TerrainStreamState.EVICTING else TerrainStreamState.IDLE
                isWarming -> TerrainStreamState.WARMING
                droppedByCapacity > 0 -> TerrainStreamState.DEGRADED
                else -> TerrainStreamState.TRACKING
            }

        return TerrainStreamTick(
            state = state,
            builds = builds,
            uploads = uploads,
            evictions = evictions,
            wantedChunkCount = wanted.size,
            droppedByCapacity = droppedByCapacity,
            residentChunkCount = residentChunks.size,
            inFlightCount = inFlightChunks.size,
            pinnedChunkCount = pinnedKeys.size,
            droppedPinnedCount = droppedPinnedCount,
            retainedBackdropCount = retainedBackdrops.size,
        )
    }

    /**
     * 报告"这块已经生成完了"（后台线程算完，回到调度线程再调）。
     *
     * 算完时已经不需要的块会被**直接丢弃**并归还槽位 —— 否则会白付一次 `replace`。
     *
     * @param key 完成生成的块
     * @return `true` = 已进入待上传队列；`false` = 已丢弃（不需要 / 没有排过它）
     */
    fun onBuildFinished(key: TerrainChunkKey): Boolean {
        if (!inFlightChunks.remove(key)) return false
        val stillNeeded =
            lastTerrainEnabled &&
                (lastWantedChunks.contains(key) ||
                    lastPinnedChunks.contains(key) ||
                    recentWantedChunks.contains(key))
        if (!stillNeeded) {
            releaseSlot(key)
            return false
        }
        pendingUploadChunks.add(key)
        return true
    }

    /**
     * 报告"这块生成失败"（高度场异常 / 取消）。
     *
     * 归还槽位，并给一个冷却窗口，避免同一块每帧重排把预算吃光。
     *
     * @param key 失败的块
     * @param retryDelayTicks 多少帧后才允许重试，默认 [DEFAULT_RETRY_DELAY_TICKS]
     */
    fun onBuildFailed(key: TerrainChunkKey, retryDelayTicks: Int = DEFAULT_RETRY_DELAY_TICKS) {
        if (!inFlightChunks.remove(key)) return
        retryAfterTick[key] = tickIndex + retryDelayTicks.coerceAtLeast(1)
        releaseSlot(key)
    }

    /**
     * 报告"这块已经 `replace` 到槽位上、并在画面上了"。
     *
     * 必须在**上传成功之后**调。提前调会让下一帧以为它已在画面上，
     * 表现是"块的位置有槽、但内容还是上一块的地形"。
     *
     * @param key 已上传的块
     * @return `true` = 转为在画；`false` = 没有这块的上传记录
     */
    fun onUploadFinished(key: TerrainChunkKey): Boolean {
        if (!uploadingChunks.remove(key)) return false
        if (!slotOfChunk.containsKey(key)) return false
        residentChunks[key] = ResidentChunk(slotOfChunk.getValue(key), tickIndex)
        return true
    }

    /**
     * 报告"这块上传失败"（`replace` 抛异常 / 槽位坏了）。
     *
     * 归还槽位并进冷却；下一帧按正常优先级重新排。
     *
     * @param key 失败的块
     * @param retryDelayTicks 冷却帧数，默认 [DEFAULT_RETRY_DELAY_TICKS]
     */
    fun onUploadFailed(key: TerrainChunkKey, retryDelayTicks: Int = DEFAULT_RETRY_DELAY_TICKS) {
        if (!uploadingChunks.remove(key)) return
        retryAfterTick[key] = tickIndex + retryDelayTicks.coerceAtLeast(1)
        releaseSlot(key)
    }

    /** 场景拆掉 / 换天体：清空全部记账（槽位也复位），下一次从头来。 */
    fun reset() {
        freeSlots.clear()
        for (slot in 0 until slotCapacity) freeSlots.addLast(slot)
        slotOfChunk.clear()
        inFlightChunks.clear()
        pendingUploadChunks.clear()
        uploadingChunks.clear()
        residentChunks.clear()
        retryAfterTick.clear()
        tickIndex = 0
        newChunkTokens = burstTokenCapacity()
        isWarming = false
        lastWantedChunks = emptySet()
        lastTerrainEnabled = false
        lastPinnedCount = 0
        lastPinnedChunks = emptySet()
        recentWantedChunks.clear()
    }

    /** 一行状态（日志 `T3-STREAM` 用）。 */
    fun statusText(): String =
        "状态=${if (isWarming) "预热" else "跟踪"} 槽位=$slotCapacity " +
            "在画=${residentChunks.size} 在飞=${inFlightChunks.size} " +
            "待传=${pendingUploadChunks.size} 空闲=${freeSlots.size} 常驻=$lastPinnedCount " +
            "兜底=$lastRetainedBackdropCount 帧=$tickIndex"

    /** 在画块按"最久没被需要"排，且只给**不在本帧计划里**的块（它们才是该归还的）。 */
    private fun leastRecentlyUsedUnwanted(): List<TerrainChunkKey> =
        residentChunks.entries
            .asSequence()
            .filter { !lastWantedChunks.contains(it.key) }
            .sortedWith(lruOrder())
            .map { it.key }
            .toList()

    /**
     * 在画块的 LRU 顺序，**不带"是否在计划里"的过滤**。
     *
     * 离开 T3 时必须用它：那时"计划"仍然算得出来（位置没变），若按 [leastRecentlyUsedUnwanted]
     * 过滤，同位置的块全部"还在计划里"⇒ 一个都不归还 ⇒ 状态永远停在 EVICTING。
     * 这条曾经真实发生过（`离开地形带逐帧归还_最终回到空闲` 卡在 EVICTING）。
     */
    private fun leastRecentlyUsedResident(): List<TerrainChunkKey> =
        residentChunks.entries
            .asSequence()
            .sortedWith(lruOrder())
            .map { it.key }
            .toList()

    /** LRU 比较器：先按上次被需要的帧，再用地址兜底（顺序必须确定，日志才能复现）。 */
    private fun lruOrder(): Comparator<Map.Entry<TerrainChunkKey, ResidentChunk>> =
        compareBy<Map.Entry<TerrainChunkKey, ResidentChunk>> { it.value.lastUsedTick }
            .thenBy { it.key.level }
            .thenBy { it.key.face }
            .thenBy { it.key.x }
            .thenBy { it.key.y }

    /** 归还一块占用的槽位（任何阶段都适用）。重复归还是安全的，第二次是空操作。 */
    private fun releaseSlot(key: TerrainChunkKey) {
        val slot = slotOfChunk.remove(key) ?: return
        inFlightChunks.remove(key)
        pendingUploadChunks.remove(key)
        uploadingChunks.remove(key)
        residentChunks.remove(key)
        freeSlots.addLast(slot)
    }

    /**
     * 槽位耗尽时回收**最老的一块兜底块**，把它让出的槽位返回给新块。
     *
     * 兜底块（[retainedBackdrops]）只是"换级时别露洞"的软保护：它不在计划里，
     * 迟早要被更细的块取代。若槽位被它占满而新块排不上，就会出现"兜底永远兜着、
     * 细化永远开始不了"的死锁 —— 所以这里必须让路。
     *
     * @param evictions 本帧的归还清单（就地追加，调用方会把它交给适配层隐藏）
     * @return 让出的槽位编号；没有兜底块可回收时返回 `null`
     */
    private fun reclaimOldestBackdrop(evictions: MutableList<TerrainChunkKey>): Int? {
        val oldest = retainedBackdrops.firstOrNull() ?: return null
        retainedBackdrops.remove(oldest)
        if (lastWantedChunks.contains(oldest)) return null
        val slot = slotOfChunk[oldest] ?: return null
        evictions += oldest
        releaseSlot(oldest)
        lastRetainedBackdropCount = retainedBackdrops.size
        return slot
    }

    /** 还有没有块占着槽（任何阶段）。 */
    private fun holdsAnySlot(): Boolean = slotOfChunk.isNotEmpty()

    /**
     * 按秒累积新块令牌，并夹到 burst 上限。
     *
     * 夹上限的意义：一帧卡顿 2 s 之后不该一口气排 16 块 —— 那会让卡顿雪上加霜。
     *
     * @param deltaSeconds 距上一帧的秒数；非有限或负数按 0 处理（一帧坏数不该把预算灌满）
     */
    private fun accumulateNewChunkTokens(deltaSeconds: Double) {
        val sanitized = if (deltaSeconds.isFinite()) deltaSeconds.coerceAtLeast(0.0) else 0.0
        newChunkTokens =
            min(burstTokenCapacity(), newChunkTokens + sanitized * maxNewChunksPerSecond)
    }

    /**
     * 令牌桶容量（块）。
     *
     * 取 2 秒的量：够覆盖"进 T3 时一口气填满近环"，又不至于在一帧卡顿后排出一整屏。
     */
    private fun burstTokenCapacity(): Double = maxNewChunksPerSecond * TOKEN_BURST_SECONDS

    /** 一块在画面上的记账。 */
    private class ResidentChunk(val slotIndex: Int, var lastUsedTick: Int)

    companion object {

        /**
         * 槽位总数 = **环数 × 每环 9 块**（`TerrainLodPolicy.RING_COUNT × 3 × 3`）。
         *
         * 2026-11-18 由 24 改成 `RING_COUNT × 9`：24 < 27 时每帧有 3 块永远装不下，
         * 实机读数 `T3-DIAG … 计划=24 丢=3 槽位=24 占用=24`，被裁的正是最外环的块 ——
         * 覆盖半径因此只有"次外环"的 245 m，而雾的饱和点又按最外环算，两者差一倍。
         *
         * 现在 4 环 = 36 槽，`丢=` 必须恒为 0（这条是 `TerrainChunkPlanTest` 的断言）。
         */
        const val DEFAULT_SLOT_CAPACITY: Int = TerrainLodPolicy.RING_COUNT * 9

        /** 每帧生成上限（块）：后台任务，2 块足以跟上设计速度。 */
        const val DEFAULT_MAX_BUILDS_PER_TICK: Int = 2

        /**
         * 每帧上传上限（块）：1。
         *
         * 依据是 S0 实测 —— 625 顶点 `replaceWithMeshModel` 9.29 ms，一帧只剩 33 ms 时
         * 两块就是 18.6 ms，会直接掉帧。想提高必须先有"按顶点数记账"的实测（§5 的 700 顶点/帧）。
         */
        const val DEFAULT_MAX_UPLOADS_PER_TICK: Int = 1

        /** 同时在飞上限（块）：3。再多只会抬高内存，不会更快出块。 */
        const val DEFAULT_MAX_IN_FLIGHT_BUILDS: Int = 3

        /** 每帧归还上限（块）：1。归还也要碰 ECS，不该一帧几十次。 */
        const val DEFAULT_MAX_EVICTIONS_PER_TICK: Int = 1

        /**
         * 每秒新块上限：8（环带路径的初值）。
         *
         * 环带只有 36 块、进带时一次要 36 块，8 块/秒已能在 4 s 内长满；
         * **瓦片流不要用这个值**：它每秒要换的块数是速度的函数（50 m/s ≈ 24 块/秒），
         * 用 8 会永久欠账（实测在画数 63 → 5）。瓦片流走 `TileBudget.DEFAULT_NEW_TILES_PER_SECOND`。
         */
        const val DEFAULT_MAX_NEW_CHUNKS_PER_SECOND: Double = 8.0

        /**
         * "最近要过的块"集合容量 = 槽位数 × 本系数。
         *
         * 取 2 的依据：移动时每帧换掉的块数 ≈ `速度 / 叶子边长`，50 m/s 下约 0.8 块/帧，
         * 生成延迟 1–3 帧 ⇒ 一份 1 倍槽位（64）的记录已经覆盖约 80 帧的历史，
         * 远超延迟需要；再大只会让"早就没人要"的块长期不被丢弃。
         */
        const val RECENT_WANTED_CAPACITY_FACTOR: Int = 2

        /**
         * 逐环换级时最多留几块**兜底块**（不在计划里、但覆盖着还在生成的细块）。
         *
         * 为什么是 12：一次种子换级要顶住的根块最多 3×3 = 9 块（加一圈边缘的粗块约 12），
         * 再多就说明"计划与画面差得太远"（例如传送），那种情况该让兜底块让位给新块，
         * 而不是继续兜着一片已经不相关的粗地形。
         */
        const val MAX_RETAINED_BACKDROPS: Int = 12

        /** 令牌桶按几秒的量做 burst 上限：2 秒。 */
        const val TOKEN_BURST_SECONDS: Double = 2.0

        /**
         * 生成 / 上传失败后的冷却帧数：60 帧（60 fps 下 1 s）。
         *
         * 用帧数而不是秒：纯 JVM 拿不到真实时间，而"坏一块"不需要亚秒级重试。
         */
        const val DEFAULT_RETRY_DELAY_TICKS: Int = 60

        /**
         * 计划外常驻块的"环号"占位值。
         *
         * 常驻块可以在本帧计划之外（这正是常驻的意义），此时它没有真实环号。
         * 用**负数**而不是 0：0 是真实存在的最近环，写成 0 会让日志读成"近环块"。
         */
        const val PINNED_OUT_OF_PLAN_RING: Int = -1
    }
}
