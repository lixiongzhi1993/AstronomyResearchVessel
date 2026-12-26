package com.spacetraveler.window.render

import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.platform.removeRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.window.activity.DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS
import com.spacetraveler.window.activity.EyeTrustGate
import com.spacetraveler.window.activity.EyeTrustPhase
import com.spacetraveler.window.activity.WindowActivityConfig
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.activity.WindowActivityTracker
import com.spacetraveler.window.activity.shouldEvaluateActivityTiers
import com.spacetraveler.window.activity.windowAngleFromForwardDeg
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.session.PortholeRegistrySubscription
import kotlin.math.abs
import kotlin.math.max

/**
 * 把注册表里的舷窗**映射成场景里的实体树**（一扇窗一棵 [PortholeVisual]）。
 *
 * ## 单一所有者
 *
 * 注册表是唯一写者，本类只**读快照**、只增删自己的 visual 与宇宙世界实体。
 * 玩家动作改的是注册表，不是这里的 map —— 所以"窗多了一扇/少了一扇"永远能在注册表里查到。
 *
 * ## 自己不该做的事
 *
 * - 不算几何（`window/shape` 负责）；
 * - 不判断规则（`window/session` 负责）；
 * - 不认识星空（[RealPortholeUniverse] 注入）。
 *
 * @param content 场景内容容器（加/删实体都要经过它）
 * @param defaultFrame 默认墙面坐标系：注册表里的舷窗找不到自己那面墙时退回到它
 * @param framesByPlane 各墙面的坐标系（键是 `PlaneFrame.planeIdOf` 算出的稳定 id）
 * @param universe 真实舷窗的星空注入；没有时真实窗显示占位色
 */
class PortholeScene(
    private val content: SpatialViewContent,
    private val defaultFrame: PlaneFrame,
    private val framesByPlane: Map<PlaneId, PlaneFrame>,
    private val universe: RealPortholeUniverse?,
    /**
     * 不贴墙的舷窗（记录的 `host == null`）要摆在哪里：按 id 给一个"空中坐标系"。
     *
     * 为什么不放在记录里：`window/model` 不允许出现 `Vector3` / `Quat` 这类平台类型，
     * 而"离墙之后悬在哪儿"只有渲染侧知道。没有条目时退回 [defaultFrame] ——
     * 那扇窗仍画在默认墙面上，只是窗面变成玻璃（看不见星空）。
     */
    private val detachedFrames: Map<Long, PlaneFrame> = emptyMap(),
) {

    /** 舷窗 id → 实体树。 */
    fun showManagedWindow(id: Long?) {
        for ((key, visual) in visuals) visual.setManaged(key == id)
    }

    private val visuals = LinkedHashMap<Long, PortholeVisual>()
    internal var returningMeshes: WindowMeshTransfer<MeshResource>? = null

    /** 仅转交窗面和框的网格资源。实体、材质、门户与坐标均属于本场景。 */
    internal fun transferMeshes(destination: WindowMeshTransfer<MeshResource>) {
        for (visual in visuals.values) visual.transferMeshes(destination)
    }

    internal fun updateStarlight(toStar: Vec3?, red: Float, green: Float, blue: Float, intensity: Float) {
        for (visual in visuals.values) visual.updateStarlight(toStar, red, green, blue, intensity)
    }

    private var captureHidden = false

    fun setCaptureHidden(hidden: Boolean) {
        captureHidden = hidden
        visuals.values.forEach { it.setCaptureHidden(hidden) }
    }

    /** 舷窗 id → 它当前用的墙面坐标系归属。换墙时要重建实体树（朝向变了）。 */
    private val hostByVisual = LinkedHashMap<Long, HostPlane?>()

    /** 舷窗 id → 为它建的宇宙世界实体（只有真实窗有）。 */
    private val universeWorlds = LinkedHashMap<Long, Entity>()

    /**
     * 舷窗 id → 最近一次同步时算出的**窗面位姿**（Stage 坐标，米）。
     *
     * 屏幕外目标箭头要"贴在某扇窗的框上"，它必须拿到与窗内画面**同一个**视口：
     * 半宽半高取自轮廓极值（[viewportOf]），自己再算一遍就会与窗内图像的比例错开。
     * 所以这里把算过的视口留下来，由 [viewportSnapshot] 只读地交出去。
     */
    private val viewports = LinkedHashMap<Long, WindowViewport>()

    /** 已经订阅过的注册表，避免重复注册监听。 */
    private var attachedRegistry: PortholeRegistry? = null

    /**
     * 注册表订阅的成对持有者（缺口 #34，`P4-D4`）。
     *
     * 场景会随房间重扫 / 画质切换被重建，**旧实例必须摘掉监听**，否则它继续收到快照、
     * 在同一份 `content` 上再建一遍窗（窗画两遍），并且把原生网格一直占着。
     * 订阅逻辑本身是纯 Kotlin（`PortholeRegistrySubscription`），有 JVM 单测。
     */
    private val registrySubscription = PortholeRegistrySubscription { snapshot -> sync(snapshot) }

    /**
     * 舷窗 id → 上一次判定的"眼睛在房间侧"。
     *
     * 存上一次而不是每帧按符号硬切：眼位在窗面附近抖动时（呼吸、头显噪声），
     * 硬切会让窗面/玻璃每帧闪一次。消抖见 [viewedFromRoomSide]。
     */
    private val faceSides = LinkedHashMap<Long, Boolean>()

    /**
     * 舷窗 id → "房间在窗面法线的哪一侧"（`+1` / `−1`）。
     *
     * ## 为什么需要它（2026-11-04 负责人第二次反馈）
     *
     * 判侧原来直接拿 `(眼 − 窗心)·法线` 的符号当"房间侧"。这等于假设
     * **墙面法线一定指向房间内侧** —— 可房间是扫描出来的，平面法线朝哪一侧由平台与
     * 扫描朝向决定；一旦某面墙的法线朝外，"玩家在房间里"会被判成"背面"，
     * 于是玩家在屋里看到的恰好是背面玻璃的分支。
     *
     * 所以改成**自标定**：第一次为这扇窗判侧时，把当时的眼位符号记下来。
     * 舷窗只能从房间里贴到墙上（编辑动作发生在房间里），所以那一刻眼位所在的一侧
     * 就是房间侧。之后所有判定都乘这个符号，法线朝里朝外都不影响结论。
     */
    private val roomSideSigns = LinkedHashMap<Long, Float>()

    /**
     * 调试用的"强制按某一侧渲染"。
     *
     * `null` = 正常按眼位判定；`true` / `false` = 忽略眼位、所有窗都按房间侧 / 背面画。
     *
     * 为什么要有它：模拟器的头位**挪不动**（KB C34，拖鼠标只改朝向、不改位置），
     * 而"背面玻璃"这条需求的核心分支（关 Portal + 窗面换玻璃材质）只有走到墙外才会执行。
     * 强制开关让这条分支在模拟器上也能被真正跑一遍 —— 验的是"代码路径走通、
     * Portal 关掉、窗面换成玻璃"，**不是**"从墙外看进来对不对"（那要真机走一圈）。
     */
    private var forcedSide: Boolean? = null

    /**
     * 活跃度判定的参数（R / 立体余量 / 猜的半 FOV / 迟滞 / 注视区半角）。
     *
     * 注视区半角由 [setGazePartition] 从平板设置里灌进来；默认 `null` = 不做注视分区。
     */
    private var activityConfig = WindowActivityConfig()

    /** 天体分级和舷窗使用同一双眼外围范围。 */
    val activeViewDegrees: Double get() = activityConfig.activeLimitDeg.toDouble()

    /** 带迟滞的逐窗判档器；键 = 舷窗 id。参数变化时通过 `updateConfig` 换一份。 */
    private val activityTracker = WindowActivityTracker(activityConfig)

    /**
     * 换注视分区参数（平板开关 / 半角 / 调试指令改了就调用）。
     *
     * @param gazeHalfAngleDeg 注视区半角（度）；`null` = 不做注视分区
     * @return 参数真的变了返回 `true`（组合根据此打一条日志）
     */
    fun setGazePartition(gazeHalfAngleDeg: Float?): Boolean {
        val next = activityConfig.copy(gazeHalfAngleDeg = gazeHalfAngleDeg)
        if (next == activityConfig) return false
        activityConfig = next
        activityTracker.updateConfig(next)
        // 档位缓存清掉：半角一变，上一帧按旧半角落下的呈现要重算
        activityTiers.clear()
        Log.i(
            TAG_PORTHOLE_SCENE,
            "PORTHOLE-SCENE: 注视分区=" +
                (gazeHalfAngleDeg?.let { "${"%.1f".format(it)}°（全角 ${"%.1f".format(it * 2f)}°）" } ?: "关"),
        )
        return true
    }

    /** 舷窗 id → 本帧档位（只在变化时写进 visual）。 */
    private val activityTiers = LinkedHashMap<Long, WindowActivityTier>()

    /** 舷窗 id → 本帧算出的夹角（度），调试读数用。 */
    private val activityAnglesDeg = LinkedHashMap<Long, Float>()

    /**
     * 判档前的眼位可信闸门（带**不对称防抖**，见 [EyeTrustGate]）。
     *
     * 为什么要它：没有防抖时"不可信 → 可信"当帧生效，平台偶发单帧毛刺就会让分级
     * 停用再恢复，而每次恢复都可能立刻落一批 C 档（关 Portal）并强制重烘 6 份星尘 ——
     * 比多画一帧贵一个量级（ADR-0017 §9 #9）。
     */
    private val eyeTrustGate = EyeTrustGate()

    /**
     * 上一次**记进日志**的分级启停状态（`null` = 还没打过）。
     *
     * 只在变化那一帧打日志：`DISTRUSTED` / `RECOVERING` / `TRUSTED` 是事件不是每帧状态，
     * 每帧打会把一条毛刺埋进几十万行里。
     */
    private var lastTrustPhase: EyeTrustPhase? = null


    /**
     * 是否已经处于"眼位不可信 ⇒ 全部 A 档"的降级状态。
     *
     * 只用来**避免每帧清空判档历史**：`WindowActivityTracker.clear()` 会丢掉每个窗的
     * `GazeConeMembership` 对象，每帧清就会每帧重建 6 个（降级路径不该制造新的稳态分配）。
     */
    private var forceAllActive = false

    /**
     * 调试用的"强制活跃度档"（`render tier force a|b|c`）。
     *
     * `null` = 按头朝向自动判。为什么需要它：模拟器头位朝向可以拖鼠标改（KB C34），
     * 但"把窗移到 70° 之外"要改房间布局；强制档让 C 档的关 Portal / 停星尘
     * 在模拟器上也能被真正跑一遍（验的是代码路径与读数，不是画面观感）。
     */
    private var forcedActivityTier: WindowActivityTier? = null

    /**
     * 单次窗面构建的**最坏**耗时（毫秒，Phase 0 打点）。
     *
     * 一次构建含窗面 / 边框 / 轮廓三次原生网格创建；ANR 的输入是最坏值，
     * 所以这里记累计最大值而不是平均值。
     */
    private var maxVisualBuildMs = 0L

    /**
     * 还没建实体树的舷窗（BUG-0049 修法 A：一次 `sync` 不再建全部窗）。
     *
     * [sync] 只把"需要新建 / 重建"的窗排进来，真正的实体创建由
     * [pumpPendingBuilds] 在帧循环里逐帧推进。
     */
    private val pendingBuilds = PortholeBuildQueue()

    /**
     * 实体树已建好、**窗面内容还没灌**的窗（第二阶段的队列）。
     *
     * ## 为什么把一扇窗拆成两帧
     *
     * 冷启动实测一扇窗的最坏成本：建实体树 ~1.0 s + 灌窗面（窗面 / 边框 / 轮廓三次
     * 原生创建）~2.0 s。放在一帧里就是 3 s 的主线程占用，与同帧的首次巡航逻辑
     * 叠加会逼近 WindowManager 的 5 s 输入分发超时（BUG-0049 残余）。
     * 拆开之后单帧峰值 = max(1.0 s, 2.0 s)，而且"先建树"的那一帧结束时窗已经占位
     * （玩家看到的是玻璃洞，不是空气），下一帧再灌内容不会有跳变。
     */
    private val pendingFirstUpdate = PortholeBuildQueue()

    /** 本次会话已经建成的窗数（调试读数：证明是逐帧建的，不是一帧建完）。 */
    private var builtWindowCount = 0

    /** 单次 [pumpPendingBuilds] 的最坏耗时（毫秒）。 */
    private var maxPumpBuildMs = 0L

    /**
     * 订阅注册表并立即同步一次。
     *
     * 幂等：同一个注册表重复调用只订阅一次；换了另一份注册表会先摘掉旧的。
     * 与 [detach] / [destroy] 成对：场景重建时必须销毁旧实例（组合根负责），
     * 否则旧监听会留在表里继续建窗（缺口 #34）。
     */
    fun attach(registry: PortholeRegistry) {
        if (attachedRegistry === registry) return
        attachedRegistry = registry
        registrySubscription.subscribe(registry)
    }

    /**
     * 摘掉注册表监听，但**不销毁**实体。
     *
     * 幂等。`destroy()` 内部也会调用它 —— 正常情况下调用方只需要 `destroy()`；
     * 单独需要"停收通知但仍保留场景"时才用它。没有它，[attach] 的反向就一直缺着。
     */
    fun detach() {
        attachedRegistry = null
        registrySubscription.detach()
    }

    /** 是否还订阅着注册表（调试读数 / 单测判据用）。 */
    fun isAttached(): Boolean = attachedRegistry != null

    /**
     * 把场景对齐到给定的舷窗快照。
     *
     * 幂等：同一份快照重复调用只做"已存在则刷新"，
     * 所以注册表变更与场景就绪晚到都不需要额外协调。
     *
     * @param records 注册表快照（不可变）
     */
    private val guides = SnapGuides(content)
    private var workspace: HostSurface? = null

    fun showGuides(nearby: List<HostSurface>, target: HostSurface?, moving: PlaneFrame?) {
        val plane = workspace?.let { if (moving == null) it else it.copy(frame = moving) }
        guides.show(nearby.filter { it.hostPlane.spatialFrame == null } + listOfNotNull(plane), target)
    }

    fun sync(records: List<PortholeRecord>) {
        val host = records.firstOrNull { it.isVirtual && it.host?.spatialFrame != null }?.host
        workspace = host?.spatialFrame?.let { HostSurface(SurfaceKind.FRONT, it, host) }
        showGuides(emptyList(), null, null)
        val alive = records.mapTo(HashSet()) { it.id }
        pruneVisuals(alive)

        var queued = 0
        for (record in records) {
            val existing = visuals[record.id]
            // 新建 / 换墙重建：实体树与宇宙世界都要多次原生建网格，**不能在这一帧做**
            // （BUG-0049：6 扇窗同帧建等于数秒主线程占用）。排进队列，由帧循环逐帧推进。
            if (existing == null || needsRebuild(record, existing)) {
                // 换墙使旧树上待灌的窗面失效，不能先把旧位姿提交一帧。
                pendingFirstUpdate.forget(record.id)
                pendingBuilds.enqueue(listOf(record))
                queued++
                continue
            }
            // 排队换墙后又撤销，旧建树请求也不能在随后覆盖当前墙面。
            pendingBuilds.forget(record.id)
            // 建树和灌窗面之间的编辑必须交给第二阶段，否则画面停在旧位置直到重启。
            if (pendingFirstUpdate.refreshIfPending(record)) continue
            updateVisual(record, existing)
        }
        pendingBuilds.retainOnly(alive)
        pendingFirstUpdate.retainOnly(alive)
        if (queued > 0 || !pendingBuilds.isEmpty || !pendingFirstUpdate.isEmpty) {
            Log.i(
                TAG_PORTHOLE_SCENE,
                "PORTHOLE-SCENE: 建窗排队 本次入队=$queued 待建树=${pendingBuilds.size} " +
                    "待灌窗面=${pendingFirstUpdate.size} 已建成=$builtWindowCount",
            )
        }
    }

    /**
     * 还有多少扇窗排在建窗队列里（0 = 全部建成）。
     *
     * 组合根用它决定"能不能开始做别的后台重活"：冷启动时建窗是主线程的重活，
     * HUD 贴图的后台创建会抢同一个 CPU（模拟器只有几个核），同帧并行会让单扇窗
     * 从 0.7 s 涨到 3 s（实测）。
     */
    fun pendingBuildCount(): Int = pendingBuilds.size + pendingFirstUpdate.size

    /**
     * 推进分帧建窗。进舱黑场按建树、窗面、窗框材质和网格分帧提交，普通编辑仍一次灌完。
     *
     * ## 两个阶段
     *
     * | 阶段 | 做什么 | 冷启动单扇代价 |
     * | --- | --- | --- |
     * | 一 | `ensureVisual`：实体树 + 宇宙世界（多次原生网格创建） | ~1.0 s |
     * | 二 | `updateVisual`：窗面 / 边框 / 轮廓 | ~2.0 s |
     *
     * 阶段二**优先**：树已经建好的窗已经占了资源，越早灌完越早出画面。
     * 阶段二做完这一帧就返回；阶段一在预算内可以连做几扇的树（单扇树 ~1 s，
     * 预算到了就停，至少做一扇 —— 否则单扇树 > 预算时会永久卡住）。
     *
     * ## 调用约束
     *
     * 必须在主线程（渲染线程所在线程）的帧循环里调，且最好排在判档 / 跟眼之前：
     * 新建的窗这一帧就能参与活跃度判定，不会出现"先关着一帧再开"的闪。
     *
     * @param budgetMs 本次最多占用多少毫秒（默认 [PORTHOLE_BUILD_BUDGET_MS]）
     * @return 本次做过的重活块数（0 = 两个队列都空）
     */
    fun pumpPendingBuilds(budgetMs: Long = PORTHOLE_BUILD_BUDGET_MS, splitFace: Boolean = false): Int {
        if (pendingBuilds.isEmpty && pendingFirstUpdate.isEmpty) return 0
        val startNanos = System.nanoTime()
        // ① 阶段二：灌一扇窗的窗面内容，这一帧就到这里（它是更贵的一块）
        val first = pendingFirstUpdate.peek()
        val owner = first?.let { visuals[it.id] }
        if (first != null && owner != null && !owner.awaitInitialMeshes(first, splitFace)) return 0
        if (splitFace) {
            val next = first
            val visual = owner
            if (next != null && visual != null && !visual.hasPreparedFace) {
                runCatching { visual.update(next, frameOf(next), faceOnly = true) }
                    .onFailure { Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 预建窗面失败 id=${next.id}", it) }
                if (visual.hasPreparedFace) {
                    logPumpBuild(1, "预建窗面", startNanos)
                    return 1
                }
            }
            if (next != null && visual != null && visual.hasPreparedFace) {
                // 材质创建与网格上载都可能等待运行时。只在创建新材质且超预算时让出这一帧。
                val prepared = runCatching { visual.prepareBandMaterial(next) }
                    .onFailure { Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 预建窗框材质失败 id=${next.id}", it) }
                    .getOrDefault(false)
                if (prepared && (System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND >= budgetMs) {
                    logPumpBuild(1, "窗框材质", startNanos)
                    return 1
                }
            }
        }
        pendingFirstUpdate.poll()?.let { record ->
            val visual = visuals[record.id]
            if (visual == null) {
                // 树被销毁了（窗被删 / 换墙重建）：退回阶段一重新建
                pendingBuilds.enqueue(listOf(record))
            } else {
                try {
                    updateVisual(record, visual)
                } finally {
                    visual.clearInitialMeshes()
                }
                builtWindowCount++
                logPumpBuild(1, if (splitFace) "完成窗框" else "灌窗面", startNanos)
                return 1
            }
        }
        // ② 阶段一：只建树，窗面留到下一帧
        var staged = 0
        while (true) {
            val elapsedMs = (System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND
            if (staged > 0 && (splitFace || elapsedMs >= budgetMs)) break
            val record = pendingBuilds.poll() ?: break
            if (ensureVisual(record) != null) {
                pendingFirstUpdate.enqueue(listOf(record))
                staged++
            }
        }
        if (staged > 0) logPumpBuild(staged, "建树", startNanos)
        return staged
    }

    /** 建窗打点（分阶段）。`本次` 与 `阶段` 一起看才知道这一帧贵在哪个阶段。 */
    private fun logPumpBuild(count: Int, stage: String, startNanos: Long) {
        val pumpMs = (System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND
        if (pumpMs > maxPumpBuildMs) maxPumpBuildMs = pumpMs
        Log.i(
            TAG_PORTHOLE_SCENE,
            "PORTHOLE-SCENE: 分帧建窗 阶段=$stage 本次=$count 扇 耗时=${pumpMs}ms " +
                "待建树=${pendingBuilds.size} 待灌窗面=${pendingFirstUpdate.size} " +
                "已建成=$builtWindowCount 累计最坏=${maxPumpBuildMs}ms",
        )
    }

    /**
     * 这扇窗现有的实体树是否必须重建。
     *
     * 两种情况：
     * 1. **换墙**：`PortholeVisual` 的坐标系在创建时固定，换一面朝向不同的墙只改位置不够；
     * 2. **贴墙的真实窗还没有宇宙世界**：`portalWorld` 在创建时注入，改状态改不进去。
     *
     * @return `true` = 要先销毁旧实体再重建
     */
    private fun needsRebuild(record: PortholeRecord, existing: PortholeVisual): Boolean {
        // 换墙要重建：`PortholeVisual` 的坐标系在创建时固定，换一面朝向不同的墙只改位置不够
        // （窗会侧着贴在墙上）。
        //
        // **取下（贴墙 → 悬浮）不重建**：几何坐标没变，只有窗面形态从 Portal 换成玻璃，
        // 那一步在 `updateVisual` 里原地完成。位姿由抓握覆盖（`PortholeVisual.setGrabPose`）
        // 或空中坐标系（`detachedFrames`）决定 —— 重建会付 0.7~3 s 的实体重建代价，
        // 而抓握拖动必须逐帧跟手。
        val previousPlaneId = hostByVisual[record.id]?.planeId
        val nextPlaneId = record.host?.planeId
        val wallChanged = nextPlaneId != null && previousPlaneId != nextPlaneId
        val needsUniverse =
            record.state == PortholeState.REAL &&
                record.isAttachedToWall &&
                universeWorlds[record.id] == null
        return wallChanged || needsUniverse
    }

    /**
     * 拖动中的位姿覆盖（用户 2026-12-07：外边框自锁定抓握取下后跟随手部移动）。
     *
     * 只写 `root` 变换，不动注册表、不动网格 —— 见 [PortholeVisual.setGrabPose] 的说明。
     *
     * @param id 舷窗 id
     * @param positionM 窗心（Stage 米）；`null` = 清掉覆盖，回到按锚点摆放
     * @param rotation 窗面朝向（单位四元数）；`null` = 沿用墙面朝向
     */
    fun setGrabPose(id: Long, positionM: Vec3?, rotation: Quat?) {
        visuals[id]?.setGrabPose(positionM, rotation)
    }

    /**
     * 刷新一扇**已经建好实体树**的窗：窗面 / 边框 / 轮廓、宇宙世界位置、视口。
     *
     * 单个窗渲染失败不能拖垮其他窗：捕获后继续下一扇，并留下日志。
     * 打点（`PORTHOLE-SCENE: 窗面构建`）不删：它含窗面 / 边框 / 轮廓三次原生创建，
     * 是"单帧还有没有别的尖峰"的唯一连续判据（ADR-0017 §5 Phase 0）。
     *
     * @param record 舷窗快照
     * @param visual 已存在的实体树
     */
    private fun updateVisual(record: PortholeRecord, visual: PortholeVisual) {
        val buildStartNanos = System.nanoTime()
        runCatching { visual.update(record, frameOf(record)) }
            .onFailure {
                Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 更新失败 id=${record.id} -> ${it.message}")
            }
        val buildMs = (System.nanoTime() - buildStartNanos) / NANOS_PER_MILLISECOND
        if (buildMs > maxVisualBuildMs) maxVisualBuildMs = buildMs
        Log.i(
            TAG_PORTHOLE_SCENE,
            "PORTHOLE-SCENE: 窗面构建 id=${record.id} 耗时=${buildMs}ms 累计最坏=${maxVisualBuildMs}ms",
        )
        syncUniverseWorldPosition(record)
        // 视口每次都重算：窗口被拖动 / 缩放后，箭头的位置必须跟着走
        val previousViewport = viewports[record.id]
        val viewport = viewportOf(record, frameOf(record))
        viewports[record.id] = viewport
        // 窗被改形状 / 缩放：把新位姿交回宇宙世界（T2 边界与星尘孔径预算都要跟着变）
        if (viewport != previousViewport) {
            if (universeWorlds[record.id] != null) {
                runCatching { universe?.updateWorldViewport(record.id, viewport) }
                    .onFailure {
                        Log.w(
                            TAG_PORTHOLE_SCENE,
                            "PORTHOLE-SCENE: 窗面位姿刷新失败 id=${record.id} -> ${it.message}",
                        )
                    }
            }
        }
    }


    /**
     * 当前所有舷窗的窗面位姿（只读快照）。
     *
     * 调用方（屏幕外目标箭头）按它逐窗投影；本类不关心箭头怎么画。
     *
     * @return 舷窗 id → 视口（米，Stage 坐标）；没有窗时为空
     */
    fun viewportSnapshot(): Map<Long, WindowViewport> = viewports.toMap()

    /**
     * 按当前眼位刷新每扇窗"从哪一侧看"，并在换侧时切换窗面呈现（星空 / 玻璃）。
     *
     * 每帧调一次（窗一般只有 1–2 扇，开销可忽略）。**只有换侧那一帧**会写 ECS，
     * 不在同一侧时重复调用什么都不做。
     *
     * @param eyeM 眼睛位置（Stage 坐标，米）
     */
    fun updateFaceSide(eyeM: Vec3) {
        if (viewports.isEmpty()) return
        // 强制侧生效时不看眼位：调试要的是"跑另一条分支"，不是"模拟另一个眼位"
        if (forcedSide != null) return
        for ((id, viewport) in viewports) {
            val visual = visuals[id] ?: continue
            val center = Vec3(
                viewport.centerM.x.toFloat(),
                viewport.centerM.y.toFloat(),
                viewport.centerM.z.toFloat(),
            )
            val normal = Vec3(
                viewport.normalAxis.x.toFloat(),
                viewport.normalAxis.y.toFloat(),
                viewport.normalAxis.z.toFloat(),
            )
            // 有符号距离：> 0 = 眼睛在法线一侧；法线朝里还是朝外由 [roomSideSigns] 标定
            val signedM = Vec3.dot(eyeM - center, normal)
            // 首次见到这扇窗：用当前眼位标定"房间在法线的哪一侧"（见 [roomSideSigns]）
            val roomSign = roomSideSigns.getOrPut(id) {
                val sign = roomSideSignOf(signedM)
                Log.i(
                    TAG_PORTHOLE_SCENE,
                    "PORTHOLE-SCENE: 舷窗 id=$id 房间侧标定 sign=$sign（眼位沿法线 ${"%.2f".format(signedM)} m）",
                )
                sign
            }
            val roomSideDistanceM = signedM * roomSign
            val previous = faceSides[id]
            val fromRoom = viewedFromRoomSide(roomSideDistanceM, previous)
            if (previous != fromRoom) {
                faceSides[id] = fromRoom
                visual.setViewedFromRoom(fromRoom)
            }
        }
    }

    /**
     * 按**注视方向**给每扇窗判活跃度档，并把「休眠档」落到渲染（关 Portal、窗面换玻璃）。
     *
     * ## 为什么放在渲染层而不是各层自己判
     *
     * 档位是**一扇窗一个结论**，而窗面 / Portal / 星尘 / 天球分属不同模块。
     * 各层各判一次会出现"窗面关了、星尘还在烘"的半档状态（ADR-0017 §3.5 的教训：
     * 不要为同一件事造第二套锥）。这里判一次，结果交给组合根分发给
     * `PortholeSpace.setDormantWindows` 与 `StarDustRig`。
     *
     * ## 调用顺序（硬约束）
     *
     * 必须在 `PortholeSpace.followEye` **之前**：先把它判成休眠，这一帧就不写天球跟眼；
     * 反过来会让所有窗每帧都先跟一次眼（省不掉的那部分成本）。
     *
     * ## 只有进出档那一帧写 ECS
     *
     * 判档每帧都算（纯数学，6 扇窗 = 6 次夹角），但 `setActivityTier` 在档位不变时
     * 直接返回 —— 关 / 开 Portal 要换材质、动渲染节点，不能每帧重做。
     *
     * @param eyeM 眼睛位置（米，Stage 坐标）
     * @param gazeForward **平滑后的**注视方向（Stage，任意长度）。
     *   不要传原始头朝向：那会在阈值上每帧翻转（ADR-0017 §3.3，平滑器见
     *   `GazeDirectionSmoother`）
     * @param eyeTrusted 本帧眼位 / 前向是否来自平台真实数据。`false` = 不判档、
     *   全部窗按 A 档呈现（兜底眼位配兜底前向与真实站位无关，判错会真的关掉 Portal；
     *   见 [shouldEvaluateActivityTiers]）。恢复判档还要数满 [EyeTrustGate] 的防抖时长
     * @param nowSeconds 单调时钟（秒），供注视区「最短停留 0.4 s」与眼位恢复防抖计时
     * @return 本帧的休眠窗 / 外周窗集合与计数（组合根拿去喂 `PortholeSpace` 与 `StarDustRig`）
     */
    fun cullInactiveWindows(
        eyeM: Vec3,
        gazeForward: Vec3,
        eyeTrusted: Boolean,
        nowSeconds: Double = System.nanoTime() * 1e-9,
    ): WindowActivitySummary {
        val gradingEnabled = eyeTrustGate.update(eyeTrusted, nowSeconds)
        // 分级启停只在变化那一帧打一行：这是**降级 / 恢复**事件，不是每帧状态。
        // 没有这一行，读数里的 "眼位=恢复防抖中" 一闪而过，事后无法判断
        // "分级为什么停用了一帧" 是头姿毛刺还是真实故障（E3 验收判据）。
        if (eyeTrustGate.phase != lastTrustPhase) {
            lastTrustPhase = eyeTrustGate.phase
            Log.i(
                TAG_PORTHOLE_SCENE,
                "PORTHOLE-SCENE: 分级状态 ${eyeTrustGate.phase.name}" +
                    if (eyeTrustGate.phase == EyeTrustPhase.RECOVERING) {
                        "（已累计 ${"%.2f".format(eyeTrustGate.recoveryElapsedSeconds)}/" +
                            "${"%.2f".format(DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS)} s 可信）"
                    } else {
                        ""
                    },
            )
        }
        // 强制档是**人为指定**（`render tier force`），与眼位无关：模拟器取证要靠它把每一档
        // 真正跑一遍，所以必须绕过眼位闸门 —— 否则头姿源异常时调试手段会一起失效。
        if (forcedActivityTier == null && !gradingEnabled) {
            return forceAllWindowsActive()
        }
        forceAllActive = false
        if (viewports.isEmpty()) {
            activityTiers.clear()
            activityAnglesDeg.clear()
            return WindowActivitySummary(
                dormantWindowIds = emptySet(),
                peripheralWindowIds = emptySet(),
                activeCount = 0,
                dormantCount = 0,
                gradingEnabled = true,
            )
        }
        val dormantWindowIds = LinkedHashSet<Long>()
        val peripheralWindowIds = LinkedHashSet<Long>()
        var dormantCount = 0
        for ((id, viewport) in viewports) {
            val center =
                Vec3(
                    viewport.centerM.x.toFloat(),
                    viewport.centerM.y.toFloat(),
                    viewport.centerM.z.toFloat(),
                )
            val angleDeg =
                windowAngleFromForwardDeg(
                    eyeM = eyeM,
                    forward = gazeForward,
                    centerM = center,
                    rightAxis = viewport.rightAxis.toVec3(),
                    upAxis = viewport.upAxis.toVec3(),
                    halfWidthM = viewport.halfWidthM.toFloat(),
                    halfHeightM = viewport.halfHeightM.toFloat(),
                )
            activityAnglesDeg[id] = angleDeg
            // 强制档时不喂 tracker：否则迟滞历史会被"假角度"污染，切回自动要重新收敛
            val tier = forcedActivityTier ?: activityTracker.update(id, angleDeg, nowSeconds)
            if (activityTiers[id] != tier) {
                activityTiers[id] = tier
                visuals[id]?.setActivityTier(tier)
                Log.i(
                    TAG_PORTHOLE_SCENE,
                    "PORTHOLE-SCENE: 活跃度 id=$id $tier（夹角 ${"%.1f".format(angleDeg)}°，" +
                        "活跃上限 ${"%.1f".format(activityConfig.activeLimitDeg)}°）",
                )
            }
            when (tier) {
                WindowActivityTier.DORMANT -> {
                    dormantCount++
                    // 按**窗 id** 而不是世界根：共享世界下 6 扇窗的世界根是同一个实体，
                    // 按世界判会把整片星空一起休眠（Phase 3 引入的约束）。
                    if (universeWorlds[id] != null) dormantWindowIds += id
                }
                WindowActivityTier.PERIPHERAL -> peripheralWindowIds += id
                WindowActivityTier.GAZE -> Unit
            }
        }
        activityTiers.keys.retainAll(viewports.keys)
        activityAnglesDeg.keys.retainAll(viewports.keys)
        return WindowActivitySummary(
            dormantWindowIds = dormantWindowIds,
            peripheralWindowIds = peripheralWindowIds,
            activeCount = viewports.size - dormantCount,
            dormantCount = dormantCount,
            gradingEnabled = true,
        )
    }

    /**
     * 分级停用时的呈现：全部窗按 A 档，并清掉判档历史。
     *
     * 两个入口：眼位不可信（`DISTRUSTED`）与"已恢复可信但还没数满防抖"（`RECOVERING`）。
     * 两者呈现完全相同（全 A 档）—— 区别只在读数与日志，那是给人看的。
     *
     * ## 什么时候清历史
     *
     * **只在刚进入停用状态时清一次**（不是每帧）。兜底眼位攒下的迟滞历史与"锥内"状态，
     * 在眼位恢复可信后会让第一帧按旧几何判档（该唤醒的窗还睡着、该降的窗还开着）；
     * 清空后恢复的第一帧按硬阈值重判，代价只有一次。但每帧清会每帧重建 6 个
     * `GazeConeMembership`，那不是降级路径该付的成本。
     *
     * ## 为什么要打日志
     *
     * 这是**降级**：分级渲染停用、全部窗按全效果画。按模块解耦规则，降级必须在日志里
     * 说清"降了什么、为什么"，否则下一轮读数会把"没有 B/C 档"当成判档坏了。
     *
     * @return 全活跃的判定结果，`gradingEnabled = false`
     */
    private fun forceAllWindowsActive(): WindowActivitySummary {
        // 只在**刚进入**停用状态时清一次判档历史：`activityTracker.clear()` 会丢掉每个窗的
        // `GazeConeMembership` 对象，每帧清就变成每帧重建 6 个（降级路径不该制造新的稳态分配）
        if (!forceAllActive) {
            forceAllActive = true
            activityTracker.clear()
        }
        // 夹角每帧清空（`clear()` 不分配）：停用期间的夹角是兜底眼位算出来的，
        // 留着会让读数看起来"判过档"，而 `未判` 才是真实状态
        activityAnglesDeg.clear()
        val reason = eyeTrustGate.phase.reasonText()
        viewports.keys.forEach { id ->
            if (activityTiers[id] != WindowActivityTier.GAZE) {
                activityTiers[id] = WindowActivityTier.GAZE
                visuals[id]?.setActivityTier(WindowActivityTier.GAZE)
                Log.i(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 活跃度 id=$id GAZE（$reason）")
            }
        }
        activityTiers.keys.retainAll(viewports.keys)
        return WindowActivitySummary(
            dormantWindowIds = emptySet(),
            peripheralWindowIds = emptySet(),
            activeCount = viewports.size,
            dormantCount = 0,
            gradingEnabled = false,
        )
    }

    /**
     * 读数里怎么描述这次停用（`DISTRUSTED` / `RECOVERING`）。
     *
     * 只有"已确认可信"才算启用；其余两态都停用，但原因不同 ——
     * 把原因写进读数，才不会把"恢复防抖中"误读成"眼位一直不可信"。
     */
    private fun EyeTrustPhase.reasonText(): String =
        when (this) {
            EyeTrustPhase.TRUSTED -> "分级启用"
            EyeTrustPhase.DISTRUSTED -> "眼位不可信，分级停用"
            EyeTrustPhase.RECOVERING -> "眼位恢复防抖中，分级暂挂"
        }

    /**
     * 强制所有窗按某一档渲染（`render tier force a|b|c`），或恢复自动。
     *
     * 强制档只改"这一帧按哪档呈现"，不改任何几何。
     * 恢复自动时清空迟滞历史：不清理的话，强制 C 档期间攒下的"上次档位"
     * 会让第一帧的判定走错分支（该唤醒的窗按 DORMANT 的规则才醒）。
     *
     * @param tier `null` = 恢复按头朝向自动判
     */
    fun forceActivityTier(tier: WindowActivityTier?) {
        forcedActivityTier = tier
        activityTracker.clear()
        // 清空本帧档位缓存，让下一帧无条件重新落一遍呈现（含从 C 档恢复）
        activityTiers.clear()
        Log.i(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 强制活跃度=${tier?.name ?: "自动"}")
    }

    /** 强制档当前值；`null` = 自动。调试读数用。 */
    val forcedActivityTierValue: WindowActivityTier? get() = forcedActivityTier

    /**
     * 一行活跃度读数（`render tier status` 用）。
     *
     * 三件事必须能分开看：**分级启没启用**（含"恢复防抖中"这个中间态）、
     * 每扇窗当前档位、每扇窗的夹角。缺任何一项都会让"档位不对"无法归因。
     *
     * @return 阈值 / 强制值 / 分级启停状态 / 每窗档位与夹角；没有窗时说明"无舷窗"
     */
    fun activityStatusText(): String {
        if (viewports.isEmpty()) return "无舷窗"
        val windows =
            viewports.keys.joinToString("；") { id ->
                val tier = activityTiers[id]?.name ?: "未判"
                val angle = activityAnglesDeg[id]
                val angleText = if (angle == null) "—" else "${"%.1f".format(angle)}°"
                "窗$id=$tier($angleText)"
            }
        val forced = forcedActivityTier?.let { "强制=${it.name}" } ?: "自动"
        val eyeText =
            when (eyeTrustGate.phase) {
                EyeTrustPhase.TRUSTED -> "眼位=可信"
                // 强制档绕过闸门：档位是人为指定的，与眼位无关
                EyeTrustPhase.DISTRUSTED ->
                    if (forcedActivityTier != null) {
                        "眼位=不可信（强制档优先）"
                    } else {
                        "眼位=不可信（分级停用，全部 A 档）"
                    }
                EyeTrustPhase.RECOVERING ->
                    if (forcedActivityTier != null) {
                        "眼位=恢复防抖中 ${"%.2f".format(eyeTrustGate.recoveryElapsedSeconds)}/" +
                            "${"%.2f".format(DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS)} s（强制档优先）"
                    } else {
                        "眼位=恢复防抖中 ${"%.2f".format(eyeTrustGate.recoveryElapsedSeconds)}/" +
                            "${"%.2f".format(DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS)} s（分级暂挂，全部 A 档）"
                    }
            }
        val gaze =
            activityConfig.gazeHalfAngleDeg?.let {
                " · 注视分区 ${"%.1f".format(it)}°（全角 ${"%.1f".format(it * 2f)}°）"
            } ?: " · 注视分区关"
        return "阈值 ${"%.1f".format(activityConfig.activeLimitDeg)}°" +
            "（${activityConfig.halfHorizontalFovDeg.toInt()}° FOV + " +
            "${activityConfig.marginDeg.toInt()}°R + ${activityConfig.stereoMarginDeg.toInt()}°双眼）" +
            " $forced$gaze · $eyeText · $windows"
    }

    /** 休眠窗的计数（调试 / 日志用）。 */
    val dormantWindowCount: Int get() = activityTiers.values.count { it == WindowActivityTier.DORMANT }

    /**
     * 每扇窗窗面的**实际呈现**（回读 ECS，调试读数用）。
     *
     * @return 每扇窗一行；没有窗时为空
     */
    fun facePresentationLines(): List<String> =
        visuals.map { (id, visual) -> "窗=$id ${visual.facePresentationText}" }

    /**
     * 每扇窗窗面的**实际呈现类型**（`星空` / `玻璃` / `虚拟`）。
     *
     * 调试读数用。与"判定在哪一侧"分开：离墙的真实舷窗两侧都是玻璃，
     * 不能拿 `viewedFromRoom` 去推断窗面画的是什么（见 `PortholeVisual.faceModeLabel`）。
     *
     * @return 舷窗 id → 呈现类型；没有窗时为空
     */
    fun faceModeSnapshot(): Map<Long, String> = visuals.mapValues { (_, visual) -> visual.faceModeLabel }

    /**
     * 每扇窗当前的观察侧快照（只读）。
     *
     * @return 舷窗 id → `true` = 眼睛在房间侧
     */
    fun faceSideSnapshot(): Map<Long, Boolean> = faceSides.toMap()

    /**
     * 每扇窗的"房间侧标定符号"快照（只读）。
     *
     * 调试读数要用它把"沿法线的有符号距离"翻译成"房间侧 / 背面"，
     * 否则墙面法线朝外时读数会与实际呈现相反（那正是这个符号存在的理由）。
     *
     * @return 舷窗 id → `+1` / `−1`；还没标定过的窗不在表里
     */
    fun roomSideSnapshot(): Map<Long, Float> = roomSideSigns.toMap()

    /**
     * 强制所有窗按某一侧渲染（调试用），或恢复按眼位自动判定。
     *
     * 只改"这一帧呈现什么"，不动任何几何：背面时把 Portal 摘掉、窗面换成玻璃材质，
     * 所以这条指令验证的正是"摘 Portal 之后窗内真的不再是星空"。
     *
     * @param fromRoom `true` = 一律按房间侧（Portal 星空）；`false` = 一律按背面（透明玻璃）；
     *   `null` = 恢复自动
     */
    fun forceFaceSide(fromRoom: Boolean?) {
        forcedSide = fromRoom
        Log.i(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 强制视线侧=${fromRoom?.let { if (it) "房间" else "背面" } ?: "自动"}")
        if (fromRoom == null) return
        for ((id, visual) in visuals) {
            faceSides[id] = fromRoom
            visual.setViewedFromRoom(fromRoom)
        }
    }

    /** 当前的强制侧（`null` = 自动）；调试读数用。 */
    fun forcedFaceSide(): Boolean? = forcedSide

    /**
     * 释放全部实体与网格资源，并**摘掉注册表监听**（场景销毁时调用）。
     *
     * 为什么把摘监听放在这里而不是只靠调用方记得 `detach()`：销毁是唯一必经的收尾点，
     * 漏一次就会留下一个永久监听（缺口 #34）。`destroy()` 幂等，重复调用安全。
     */
    fun destroy() {
        guides.close()
        detach()
        visuals.keys.toList().forEach { id ->
            visuals.remove(id)?.destroy()
            removeUniverseWorld(id)
        }
        viewports.clear()
        hostByVisual.clear()
        faceSides.clear()
        roomSideSigns.clear()
        pendingBuilds.clear()
        pendingFirstUpdate.clear()
    }

    /** 删掉已经不在快照里的舷窗实体。 */
    private fun pruneVisuals(alive: Set<Long>) {
        val gone = visuals.keys.filter { it !in alive }
        for (id in gone) {
            visuals.remove(id)?.destroy()
            hostByVisual.remove(id)
            faceSides.remove(id)
            roomSideSigns.remove(id)
            activityTiers.remove(id)
            activityAnglesDeg.remove(id)
            activityTracker.forget(id)
            pendingBuilds.forget(id)
            removeUniverseWorld(id)
            Log.i(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 移除舷窗 id=$id")
        }
        // 找不到 visual 的窗（创建失败）也不该留下视口给箭头用
        viewports.keys.retainAll(alive)
    }

    /**
     * 取（必要时新建）某扇窗的实体树。
     *
     * 墙面变了要**重建**：`PortholeVisual` 的坐标系在创建时固定，换一面朝向不同的墙
     * 只改位置不够（窗会侧着贴在墙上）。重建的代价是一次实体创建，不是一次网格创建，
     * 只在"搬到另一面墙"时发生。
     */
    private fun ensureVisual(record: PortholeRecord): PortholeVisual? {
        val existing = visuals[record.id]
        val frame = frameOf(record)
        // 换面要重建：`PortholeVisual` 的坐标系在创建时固定，换一面朝向不同的墙
        // 只改位置不够（窗会侧着贴在墙上）。重建的代价是一次实体创建，不是一次网格创建，
        // 只在"搬到另一面墙"时发生。
        val hostChanged = existing != null && hostByVisual[record.id] != record.host
        // 真实舷窗变成贴墙状态时必须重建：`portalWorld` 在创建时注入，改状态改不进去
        val needsUniverseRebuild =
            existing != null &&
                record.state == PortholeState.REAL &&
                record.isAttachedToWall &&
                universeWorlds[record.id] == null
        if (existing != null && !hostChanged && !needsUniverseRebuild) {
            return existing
        }
        existing?.let {
            visuals.remove(record.id)
            hostByVisual.remove(record.id)
            it.destroy()
            removeUniverseWorld(record.id)
        }

        val world =
            if (record.state == PortholeState.REAL && record.isAttachedToWall) {
                createUniverseWorld(record, frame)
            } else {
                // 离墙的真实舷窗只有玻璃，不为它建一套星空：星空球 + 星点 mesh 是这轮
                // 内存预算里最贵的部分（模拟器空闲内存本来就只有一百多 MB）
                null
            }
        world?.let { universeWorlds[record.id] = it }
        val visual =
            runCatching {
                    PortholeVisual.create(
                        content = content,
                        recordId = record.id,
                        planeFrame = frame,
                        portalWorld = world,
                        realFaceMaterial = universe?.faceMaterial,
                    )
                }
                .onFailure {
                    removeUniverseWorld(record.id)
                    Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 创建失败 id=${record.id} -> ${it.message}")
                }
                .getOrNull()
                ?: return null

        visual.returningMeshes = returningMeshes
        if (returningMeshes != null) {
            runCatching { visual.prepareBandMaterial(record) }
                .onFailure { Log.w(TAG_PORTHOLE_SCENE, "回舱预建窗框材质失败，灌窗时重试 id=${record.id}", it) }
        }
        visuals[record.id] = visual
        visual.setCaptureHidden(captureHidden)
        hostByVisual[record.id] = record.host
        Log.i(
            TAG_PORTHOLE_SCENE,
            "PORTHOLE-SCENE: 新建舷窗 id=${record.id} state=${record.state} " +
                "host=${record.host?.planeId?.value ?: "none"}",
        )
        return visual
    }

    /**
     * 舷窗所在面的坐标系。
     *
     * 贴墙的窗用那面墙的坐标系；不贴墙的窗没有墙可参照，用组合根给它的
     * [detachedFrames]（没有条目时退回默认面）。
     *
     * **与墙面挖孔共用** [frameOfPorthole]：画在哪面墙上与"哪面墙不许挡它"必须是同一个答案，
     * 两边各算一套就会出现"墙上画着一扇窗、却没人在那面墙上挖洞"（BUG-0255 #2）。
     */
    private fun frameOf(record: PortholeRecord): PlaneFrame =
        frameOfPorthole(record, framesByPlane, detachedFrames, defaultFrame)

    /**
     * 窗心在 Stage 世界坐标里的位置（米）。
     *
     * [PlaneFrame] 用本项目的 `Vec3` 计算（纯几何、可单测），交给 ECS 时在这里转成
     * SDK 的 `Vector3` —— 这是渲染层唯一的换算点，见 `platform/VectorBridge.kt`。
     */
    private fun anchorWorld(record: PortholeRecord, frame: PlaneFrame) =
        frame.toWorld(record.anchor).toVector3()

    /** 为真实舷窗建宇宙世界；失败时返回 null（窗面显示占位色，不会崩）。 */
    private fun createUniverseWorld(record: PortholeRecord, frame: PlaneFrame): Entity? {
        val universe = universe ?: run {
            Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 没有注入星空，真实舷窗 id=${record.id} 显示占位色")
            return null
        }
        if (universe.faceMaterial == null) {
            Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: PortalMaterial 不可用，真实舷窗 id=${record.id} 显示占位色")
        }
        return runCatching { universe.createWorldAt(record.id, anchorWorld(record, frame), viewportOf(record, frame)) }
            .onFailure {
                Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 宇宙世界创建失败 id=${record.id} -> ${it.message}")
            }
            .getOrNull()
    }

    /**
     * 由舷窗记录 + 所在墙面算出**窗面位姿**（Stage 坐标，米）。
     *
     * ## 为什么半宽半高取轮廓的极值而不是墙面尺寸
     *
     * 墙面通常比舷窗大得多（整墙观察窗就是特例）。T2 的图像按 `2×半宽 : 2×半高` 的比例铺满
     * 四边形；用墙面尺寸会把真实比例拉歪，窗外地表的形状随之变形。
     * 记录里的 `outline` 就是窗的实际轮廓（平面坐标，相对墙面原点），
     * 取它相对 [PortholeRecord.anchor] 的最大偏移即可，且在窗被拖动 / 缩放后自动跟上。
     *
     * ## 坐标系
     *
     * [PlaneFrame] 的三轴是 `Vec3`（本项目类型），这里一次性换成领域层的 `DoubleVec3`，
     * 之后 T2 的整条链路（光栅器 / 着色器）都只用双精度。
     *
     * @param record 舷窗记录
     * @param frame 它所在的墙面坐标系
     * @return 窗面位姿；轮廓为空时退回"墙面九成"的保守尺寸
     */
    private fun viewportOf(record: PortholeRecord, frame: PlaneFrame): WindowViewport {
        val anchor = record.anchor
        var halfWidth = 0f
        var halfHeight = 0f
        record.outline.forEach { point ->
            halfWidth = max(halfWidth, abs(point.x - anchor.x))
            halfHeight = max(halfHeight, abs(point.y - anchor.y))
        }
        if (halfWidth <= MIN_VIEWPORT_HALF_M || halfHeight <= MIN_VIEWPORT_HALF_M) {
            // 轮廓退化（建窗中途 / 单点形状）：用墙面的九成，至少保证图像不是零面积
            halfWidth = frame.halfWidthM * FALLBACK_VIEWPORT_FRACTION
            halfHeight = frame.halfHeightM * FALLBACK_VIEWPORT_FRACTION
        }
        val center = frame.toWorld(anchor)
        return WindowViewport(
            centerM = DoubleVec3(center.x.toDouble(), center.y.toDouble(), center.z.toDouble()),
            rightAxis = frame.rightAxis.toDoubleVec3(),
            upAxis = frame.upAxis.toDoubleVec3(),
            normalAxis = frame.normalAxis.toDoubleVec3(),
            halfWidthM = halfWidth.toDouble(),
            halfHeightM = halfHeight.toDouble(),
        )
    }

    /**
     * 窗被搬动后的世界位置同步（共享世界下**无事可做**）。
     *
     * ## 为什么现在不需要
     *
     * 旧实现给每扇窗建一个世界、球心放在窗心，窗一搬就得把世界根一起搬。
     * Phase 3 之后全场景只有**一个**世界根、固定在 Stage 原点，内容按 Stage 坐标摆；
     * 与窗心相关的是逐窗几何（星尘 / 曲壳带四边形），它们走 `updateUniverseViewport`。
     * 这条保留为空实现，是因为调用点属于"窗被搬动后的统一收尾"，不该只为一个模块改动。
     */
    @Suppress("UNUSED_PARAMETER")
    private fun syncUniverseWorldPosition(record: PortholeRecord) = Unit

    /**
     * 摘掉某扇窗对宇宙世界的引用。
     *
     * 顺序：**先通知实现方清引用，再删实体**（BUG-0027）。反过来的话，实现方手里留着的
     * 是已经 `removeEntity` 的 Entity，之后每帧给死实体写变换、报表里也把它算进去。
     *
     * ## 共享世界下"删实体"要等最后一扇窗
     *
     * 6 扇窗的 `PortalComponent` 指向同一个世界根：第一扇窗被删就 `removeEntity`，
     * 其余五扇的星空会立刻一起消失。所以只有"没有任何窗再指向它"时才真正删。
     *
     * 通知失败只记日志：清理失败不该让"删窗"这件事半途而废（实体仍然要删掉）。
     */
    private fun removeUniverseWorld(id: Long) {
        val world = universeWorlds.remove(id) ?: return
        runCatching { universe?.removeWorld(id) }
            .onFailure {
                Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 宇宙世界清理失败 id=$id -> ${it.message}")
            }
        // 还有别的窗在用同一个世界根：不能删
        if (universeWorlds.values.any { it === world }) return
        runCatching { content.removeRoomEntity(world) }
            .onFailure {
                Log.w(TAG_PORTHOLE_SCENE, "PORTHOLE-SCENE: 宇宙世界移除失败 id=$id -> ${it.message}")
            }
    }
}

/** 渲染层日志标签（与 `PortholeVisual` 用同一个，便于一次筛出整条链路）。 */
internal const val TAG_PORTHOLE_SCENE = "SpaceTraveler"

/**
 * 一帧的活跃度判定结果（交给组合根分发给其他模块）。
 *
 * @property dormantWindowIds 本帧应停止渲染的**窗 id**（喂给 `PortholeSpace.setDormantWindows`）。
 *   不能按世界根：共享世界下 6 扇窗共用一个世界根实体。
 * @property peripheralWindowIds 本帧处于 **B 档（注视区外、视锥内）** 的窗 id
 *   （喂给 `StarDustRig` 降重烘频率）。只影响内容档，**不影响** Portal 开关。
 * @property activeCount 本帧活跃（A / B 档）的窗数
 * @property dormantCount 本帧休眠（C 档）的窗数
 * @property gradingEnabled 本帧是否真的按夹角判了档。`false` = 分级停用、全部窗按 A 档呈现
 *   （BUG-0054）；停用有两种原因 —— 眼位不可信，或眼位刚恢复、还在防抖时长内
 *   （`EyeTrustGate`）。此时 `gazeCount` 等于窗数，世界内容档会保持 `FULL`。
 *   强制档（`render tier force`）绕过闸门，该字段仍为 `true`（按强制档呈现，未按夹角判）
 */
data class WindowActivitySummary(
    val dormantWindowIds: Set<Long>,
    val peripheralWindowIds: Set<Long>,
    val activeCount: Int,
    val dormantCount: Int,
    val gradingEnabled: Boolean = true,
) {
    /**
     * 本帧 **A 档（注视区）** 的窗数 = 活跃 − 外周。
     *
     * 组合根用它决定「世界级内容档」（`WorldContentTierGate`）：共享世界下星点 / 晕圈
     * 只能整层切，所以判据必须是"有没有任何一扇窗还在注视区"，而不是某扇窗的档位。
     */
    val gazeCount: Int get() = (activeCount - peripheralWindowIds.size).coerceAtLeast(0)
}

/**
 * 窗面位姿的最小半尺寸（米）。
 *
 * 低于它视为"轮廓还没建好"：0.01 m = 1 cm，比任何真实的舷窗都小一个量级以上。
 */
private const val MIN_VIEWPORT_HALF_M = 0.01f

/** 轮廓退化时用墙面尺寸的多少倍作为兜底（0.9 = 九成，留一圈边框）。 */
private const val FALLBACK_VIEWPORT_FRACTION = 0.9f

/**
 * 纳秒 → 毫秒的除数（Phase 0 打点）。
 *
 * 整数毫秒足够：判据是"有没有越过 ANR 线"，亚毫秒精度没有意义。
 */
private const val NANOS_PER_MILLISECOND = 1_000_000L

/**
 * 单帧允许花在"建窗"上的毫秒数（BUG-0049 修法 A）。
 *
 * 8 ms：60 Hz 一帧 16.7 ms 的一半。留一半给飞行逻辑 + 渲染提交，
 * 免得"把 ANR 修好之后变成每帧卡"。
 *
 * 为什么不是"每帧一扇"：单扇成本本身可能 1–5 s，按预算卡住才能保证
 * 单帧占用可预测；"至少建一扇"由 `pumpPendingBuilds` 保证，不会永久卡住。
 */
internal const val PORTHOLE_BUILD_BUDGET_MS = 8L

/**
 * 第一次判侧时，用当时的眼位标定"房间在窗面法线的哪一侧"。
 *
 * ## 为什么需要标定（2026-11-04 负责人第二次反馈）
 *
 * "眼位在法线正侧 = 房间侧"这条约定只有在**墙面法线指向房间内侧**时成立。
 * 房间是扫描出来的，平面法线的朝向由平台与扫描方向决定；一旦某面墙的法线朝外，
 * 站在房间里的玩家会被判成"背面"，于是看到的是背面玻璃那条分支。
 *
 * 舷窗只能从房间里贴到墙上（编辑动作发生在房间里），所以**第一次判侧时的眼位
 * 一定在房间侧**。把它当时的符号记下来（`+1` / `−1`），之后所有有符号距离都乘它，
 * 法线朝里朝外都不影响结论。
 *
 * @param firstSignedDistanceM 第一次判侧时"眼位 − 窗心"沿法线的有符号距离（米）
 * @return `+1` = 法线正侧就是房间侧；`−1` = 法线反侧才是房间侧
 */
internal fun roomSideSignOf(firstSignedDistanceM: Float): Float =
    if (firstSignedDistanceM >= 0f) 1f else -1f

/**
 * 判定"眼睛在窗面的哪一侧"（`true` = 房间侧），带消抖。
 *
 * ## 为什么要消抖
 *
 * 眼位每帧都在抖（呼吸 + 头显噪声，毫米级）。若直接按 `signed > 0` 切，
 * 站在窗面附近时窗面会在星空与玻璃之间每帧互换 —— 视觉上是"闪烁的黑片"，
 * 比原来那块黑底还糟。
 *
 * 所以：已经在某一侧时，要求越过中线 [FACE_SIDE_HYSTERESIS_M] 才换侧。
 * 站在窗面附近 2 cm 内任意抖动都不会触发切换。
 *
 * @param signedDistanceM 眼睛到窗面的有符号距离（沿窗面法线，米；正 = **房间侧**，
 *   已在调用处乘过 [roomSideSignOf] 的标定符号）
 * @param previous 上一次的判定；`null` = 第一次
 * @param hysteresisM 换侧所需的越线距离（米）
 * @return 本帧的判定
 */
internal fun viewedFromRoomSide(
    signedDistanceM: Float,
    previous: Boolean?,
    hysteresisM: Float = FACE_SIDE_HYSTERESIS_M,
): Boolean =
    when (previous) {
        null -> signedDistanceM >= 0f
        true -> signedDistanceM > -hysteresisM
        false -> signedDistanceM > hysteresisM
    }

/**
 * 换侧所需的越线距离（米）。
 *
 * 2 cm：大于呼吸/手柄抖动（毫米级），又小于"走到墙的另一边"（几十厘米以上），
 * 所以正常走动不会被它卡住。
 */
internal const val FACE_SIDE_HYSTERESIS_M = 0.02f
