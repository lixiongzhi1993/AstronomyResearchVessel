package com.spacetraveler.frame

/**
 * 一个**可调度任务**在压力下的行为分类。
 *
 * 两类任务的成本形态完全不同，混在一起判会得出错的结论：
 *
 * | 类 | 典型成本 | 能不能中途放弃 | 闸门做什么 |
 * | --- | --- | --- | --- |
 * | [CADENCE] | 0.1–1.9 ms | 能（跳过一帧，状态不坏） | 按节拍**抽帧**（每 N 帧跑一次） |
 * | [HEAVY] | 0.5–2200 ms | **不能**（一次建件 / 一次上传必须做完） | 只在**健康帧**里**开新工**，已经开始的不打断 |
 *
 * 所以 [HEAVY] 的闸门判的是「现在这一刻适不适合开一件不可中断的活」，
 * 而不是「这件活值不值这些毫秒」—— 后者是伪命题：2 s 的建件不因为账上只有
 * 6 ms 的余量就不需要 2 s。
 */
enum class FrameTaskKind {
    /** 可抽帧：跳过一帧不改变正确性。 */
    CADENCE,

    /** 不可中断的重活：只控制「什么时候开始」。 */
    HEAVY,
}

/**
 * 可被调度器节流的任务表。
 *
 * ## 接线状态（2026-12-07）
 *
 * | 任务 | 调用点 | 状态 |
 * | --- | --- | --- |
 * | [TELESCOPE_SAMPLE] | `TelescopeAssemblyRig.sampleAndPaint` 前 | 已接线 |
 * | [TELESCOPE_PANEL] | `TelescopeAssemblyRig` 的 `setPreview` 前 | 已接线 |
 * | [STAR_MAP_REFRESH] | `PortholeEditorHost` 沙盘重投影前 | 已接线 |
 * | [HUD_READOUT] | — | 预留：`ST/updateHud` 里握持 / 指向与读数同切片，整段抽帧会卡指向点 |
 * | [SKY_PROXY] | — | 预留：`updatePlanetSphereProxies` 的返回值决定 impostor 账本，抽一帧就会错画 |
 * | [STAR_MAP_BUILD] / [TERRAIN_BAND] / [SKY_LAYER_REPAIR] / [STAR_DUST_BAKE] | — | 预留：调用点已各自有分帧节拍，需先拆「开新工」与「续做」两段才能接 `admitHeavy` |
 *
 * 预留项**不是**装饰：它们写清了「压力闸将来要接管哪个调用点的哪一段」。
 * 在对应调用点拆成两段之前硬接，换来的是一次错画或一个卡住的读数 —— 见
 * [FrameSchedulingCore.degradeStep] 的说明。
 *
 * ## 为什么键用字符串而不是直接引用 `PerfModule`
 *
 * `PerfModule` 在 `debug/perf` 包里，是**调试设施**。让 `frame` 包反向依赖它会把
 * 「运行期调度」和「性能测量」两层粘在一起（`modular-decoupling.mdc` §一）。
 * 两者是独立的两道闸：`perf module <key> off` 是**人**关的，`FrameTask` 是**系统**关的。
 * 组合根先问 `PerfModuleSwitches`、再问 `FrameScheduler`，顺序不影响结果。
 *
 * ## 每档的间隔倍数（`periodScale`）
 *
 * 数组下标 = [FramePressureLevel.ordinal]（RELAXED / NORMAL / TIGHT / CRITICAL）。
 * 倍数作用在 [basePeriodSeconds] 上；`basePeriodSeconds = 0` 的任务在 RELAXED 下
 * **每帧都放行**，倍数 `2` 意味着隔一帧跑一次。
 *
 * 取值的纪律：NORMAL 档必须一律 `1`。NORMAL 是「贴着预算跑」的正常状态，
 * 在正常状态下抽帧等于无条件降级，与「默认不降观感」相冲突。
 */
enum class FrameTask(
    /** 调试读数里的短名。 */
    val key: String,
    val titleZh: String,
    val kind: FrameTaskKind,
    /**
     * RELAXED 档的最小间隔（秒）。`0` = 每帧都算到期。
     *
     * 非零值用于「本来就不需要每帧做」的活（例如星图网格重建实测 2.2 s 一次，
     * 每帧试只是白问一次）。
     */
    val basePeriodSeconds: Double = 0.0,
    /** 每档的间隔倍数，下标 = [FramePressureLevel.ordinal]。 */
    private val periodScale: FloatArray = floatArrayOf(1f, 1f, 1f, 1f),
) {
    // ── 可抽帧（CADENCE）─────────────────────────────────────────────

    /**
     * 望远镜的取样与上屏（`ST/teleSample`）。
     *
     * RELAXED / NORMAL 每帧都跑：玩家凑在目镜前时画面必须跟手。
     * TIGHT 降到 1.5 倍、CRITICAL 降到 3 倍 —— 目镜里的星空是**静态天体**，
     * 隔两帧刷一次只看得出「拖了一下」，不会看到错的画面。
     */
    TELESCOPE_SAMPLE(
        key = "teleSample",
        titleZh = "望远镜取样",
        kind = FrameTaskKind.CADENCE,
        periodScale = floatArrayOf(1f, 1f, 1.5f, 3f),
    ),

    /**
     * 望远镜支架屏的缩略图与刻度（`ST/teleImage` 里 `setPreview` / `setIndicators`）。
     *
     * 比 [TELESCOPE_SAMPLE] 更能省：缩略图每帧重建一张网格，而它只是**辅助读数**。
     * 抽帧不动 `setCursor`（指向点必须每帧跟手，见 `pointer-cursor.mdc`）。
     */
    TELESCOPE_PANEL(
        key = "telePanel",
        titleZh = "望远镜支架屏",
        kind = FrameTaskKind.CADENCE,
        periodScale = floatArrayOf(1f, 1f, 2f, 4f),
    ),

    /**
     * 全息星图的每帧刷新（`ST/starMap`）。
     *
     * 跃迁途中（[FrameContext.warpInTransit]）另有硬下限 1 Hz —— 那段时间窗外全是
     * 疾驰档光束，沙盘上的标记位置玩家来不及读。
     */
    STAR_MAP_REFRESH(
        key = "starMap",
        titleZh = "全息星图刷新",
        kind = FrameTaskKind.CADENCE,
        periodScale = floatArrayOf(1f, 1f, 2f, 4f),
    ),

    /**
     * HUD 四面板读数（`ST/updateHud`）。
     *
     * 抽帧只影响数值变化的显示延迟（最高 2 帧 ≈ 33 ms），玩家读不出来。
     * **不抽**指向点与握持判定：它们在同一个切片里，但不在这个闸门的管辖范围
     * （那部分必须每帧跑，见 `updateHud` 的握持让出注释）。
     */
    HUD_READOUT(
        key = "hudReadout",
        titleZh = "HUD 读数",
        kind = FrameTaskKind.CADENCE,
        periodScale = floatArrayOf(1f, 1f, 1.5f, 2f),
    ),

    /**
     * 行星球面代理的每帧摆位（`ST/skyProxy`）。
     *
     * 它是 0.6–0.8 ms 的大项，但**不能抽太狠**：代理球的位置每帧跟着观测距变，
     * 抽到 3 倍时近处行星会「一跳一跳」。所以 CRITICAL 才到 3 倍，且只在
     * 远离（角径小）时有意义 —— 角径大的那些由 `renderTiers` 的 `budgetCeiling`
     * 单独压，不走这个闸门。
     */
    SKY_PROXY(
        key = "skyProxy",
        titleZh = "行星球面代理",
        kind = FrameTaskKind.CADENCE,
        periodScale = floatArrayOf(1f, 1f, 1.5f, 3f),
    ),

    // ── 不可中断的重活（HEAVY）──────────────────────────────────────

    /**
     * 星图构件建网格（`StarMapBuildPacer` 管的那些）。
     *
     * 单次 0.5–2.2 s 主线程，**一旦开始就不能撤**。所以闸门只判「现在开不开工」。
     */
    STAR_MAP_BUILD(
        key = "starMapBuild",
        titleZh = "星图构件建网格",
        kind = FrameTaskKind.HEAVY,
        basePeriodSeconds = 2.5,
    ),

    /**
     * 天体世界地形带块（`ST/cruiseSurfaceBand` / `ST/bandGeom`）。
     *
     * 单块 0.2–3.6 ms，比星图建件轻得多，但它每帧都可能想建好几块。
     */
    TERRAIN_BAND(
        key = "terrainBand",
        titleZh = "地形带建块",
        kind = FrameTaskKind.HEAVY,
    ),

    /**
     * 共用天空层的补建（`ST/skyLayers` / `ST/skyLayerRepair`）。
     *
     * 启动期这座桥最贵（一次建一层网格），而且它与建窗互斥 —— 两件重活同帧会
     * 逼近 WindowManager 的 5 s 输入分发超时。
     */
    SKY_LAYER_REPAIR(
        key = "skyLayerRepair",
        titleZh = "共用天空层补建",
        kind = FrameTaskKind.HEAVY,
    ),

    /**
     * 星尘重烘（`ST/starDustBake`）。
     *
     * 每帧最多一扇窗；静止时不脏、成本≈0。
     */
    STAR_DUST_BAKE(
        key = "starDustBake",
        titleZh = "星尘重烘",
        kind = FrameTaskKind.HEAVY,
    ),
    ;

    /**
     * 在某一压力档下的间隔倍数。
     *
     * @param level 压力档
     * @return 相对 [basePeriodSeconds] 的倍数（≥ 1）
     */
    fun periodScaleAt(level: FramePressureLevel): Float {
        val index = level.ordinal.coerceIn(0, periodScale.size - 1)
        return periodScale[index].coerceAtLeast(1f)
    }

    companion object {
        /** 按 key 查任务；未知 key 返回 `null`。 */
        fun ofKey(key: String): FrameTask? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}

/**
 * 本帧的**上下文**：决定「哪些任务现在做了也看不见」。
 *
 * ## 为什么上下文与压力分开
 *
 * 压力回答「这一帧有没有余量」，上下文回答「这件事现在做了有没有意义」。
 * 两者独立：帧率很好但玩家在逛网页时，窗外的地形建块照样没有意义；
 * 帧率很差但玩家正贴着目镜看时，望远镜取样一秒都不能省。
 *
 * 所以闸门是 `admit = 上下文允许 && 压力允许`，**上下文优先**：上下文说「不需要」时，
 * 不管压力多低都不做（省下来的还给了别的任务）。
 *
 * @param browserWindowOpen 多媒体浏览器窗口开着（含播放器形态）。平台不给窗口位姿
 *   （`WindowContainerParamsUpdater` 只有 4 个 setter），所以判据只能到「开着」这一级，
 *   判不出「它是否挡住了视野」。反过来由 [gazeWindowCount] 兜底：玩家一转头看舷窗，
 *   那一扇就进 A 档，上下文立刻解除。
 * @param gazeWindowCount 本帧 A 档（注视区）舷窗数。> 0 说明玩家正在看窗外。
 * @param telescopeFrozen 望远镜已冻结（眼距超出可观察距离，见 `TelescopeVisibility`）。
 * @param warpInTransit 跃迁途中（`session.warp.isInTransit`）
 */
data class FrameContext(
    val browserWindowOpen: Boolean = false,
    val gazeWindowCount: Int = 0,
    val telescopeFrozen: Boolean = false,
    val warpInTransit: Boolean = false,
) {
    /**
     * 窗外内容现在**值不值得按全精度画**。
     *
     * `false` 只发生在「浏览器开着且玩家没有在看任何一扇窗」这一种组合：
     * 两个条件缺一不可 —— 只看浏览器就降档，会让「浏览器开着但我在看窗外」被降；
     * 只看注视窗就不降，会让「浏览器全屏盖住视野」白占满预算。
     */
    val backdropFullFidelity: Boolean
        get() = !browserWindowOpen || gazeWindowCount > 0
}

/**
 * 一帧的调度结果（不可变读数，`perf degrade` 与组合根共用）。
 *
 * @param pressure 本帧压力读数
 * @param context 本帧上下文
 * @param enabled 调度器是否启用（`perf degrade off` 时为 false，所有闸门一律放行）
 * @param degradeStep 建议的降级级数 0..3（0 = 不降）。组合根按它选降级动作
 * @param spareBudgetMs 攒下来的「可花预算」（毫秒），见 [FrameSchedulingCore]
 * @param heavyAllowed 现在能不能开一件不可中断的重活
 * @param overBudget 是否已超预算（供 `RenderTierPump` 的 `budgetCeiling` 用）
 */
data class FrameSchedulingSnapshot(
    val pressure: FramePressureReading,
    val context: FrameContext,
    val enabled: Boolean,
    val degradeStep: Int,
    val spareBudgetMs: Float,
    val heavyAllowed: Boolean,
    val overBudget: Boolean,
) {
    /** 一行读数。 */
    fun describe(): String = pressure.describe() +
        String.format(
            java.util.Locale.US,
            " 调度=%s 降级=%d 余量=%.1fms 重活=%s 窗外全精度=%s",
            if (enabled) "自适应" else "关",
            degradeStep,
            spareBudgetMs,
            if (heavyAllowed) "可开" else "等待",
            if (context.backdropFullFidelity) "是" else "否",
        )
}
