package com.spacetraveler.debug.perf

import java.util.Locale

/**
 * **渲染组件模块表**：每个可开关的组件一行，`perf module <key> off` 用。
 *
 * ## 为什么要这张表（而不是在每个 rig 里各写一个布尔）
 *
 * 开发人员 2026-12-07 的要求是"各组件增加开启/关闭的宏，便于控制变量做逐模块性能分析，
 * 有时序或数据流强依赖的多模块需要捆绑在一起算同一个模块组合"。这句话落成两条约束：
 *
 * 1. **一个开关 = 一个模块组合**，不是"一个类一个开关"。例如天体世界的**地形与水体
 *    是同一次绘制**（水体在海平面以下由同一张地形网格与同一支片元着色器画），
 *    拆成两个开关既做不到、量出来也是假的 —— 它们捆成 [TERRAIN]。
 * 2. **模块的开与关必须能被同一份报告解释**。所以每个模块同时声明它拥有哪些
 *    `perfTrace` 切片（[ownedSections]），报告按模块聚合，而不是让人对着 66 行切片名猜。
 *
 * ## 三种"关掉"的含义不一样，必须分开写
 *
 * | 字段 | 关掉之后 | 谁的成本消失 |
 * | --- | --- | --- |
 * | [ownedSections] | 宿主那一帧**不再推进**这些切片 | 我们的**主线程 CPU** |
 * | [visualOffCommand] | 画面里那一层**不画了** | **GPU / 渲染线程** |
 * | 两者都有 | 两头都不做 | 这个组件的全部成本 |
 *
 * 有的模块只有前者（例如望远镜：它有装配与像面更新，但没有"整台不画"的指令）；
 * 有的只有后者（例如天体世界天空与云层：它们的成本几乎全在 GPU 片元上，
 * 主线程只写几个参数 —— 见 [cpuInvisibleReason]）。
 *
 * ## 不许把 [FLIGHT] 关掉
 *
 * 飞行推进（`ST/advanceSession` / `ST/systemCruise` / `ST/cruiseProximity` …）是**模拟基线**：
 * 关掉它之后飞船不动、高度不变，其它组件的读数全部失去意义（例如地形 LOD 不再变化）。
 * 它在表里保留一行，只是为了报告能把它列成"基线，不可关"。
 */
enum class PerfModule(
    /** 指令里的键（小写，`perf module <key> off`）。 */
    val key: String,
    /** 中文名（报告表头与 `perf modules` 回显）。 */
    val titleZh: String,
    /**
     * 这个模块拥有的 `perfTrace` 切片（`ST/` 前缀）。
     *
     * 用于两件事：① 报告按模块聚合；② 模块关掉时，宿主在这些切片里提前返回。
     * **一个切片只能属于一个模块**（否则聚合会出现重复计数），由 `PerfModuleTest` 锁住。
     */
    val ownedSections: List<String>,
    /**
     * 关掉这个模块时顺带执行的既有显隐指令（令牌形式，例如 `sky cloud off`）。
     *
     * 复用既有指令而不是新写显隐路径：那些指令各有自己的 A/B 判据与单测，
     * 另写一条"整层不画"会变成第二套真相。`null` = 这个模块没有整层显隐入口。
     */
    val visualOffCommand: String? = null,
    /** 重新打开时执行的指令（与 [visualOffCommand] 成对；`null` 时不做任何事）。 */
    val visualOnCommand: String? = null,
    /**
     * 主线程读数为什么可能接近 0（`cpuInvisibleReason`）。
     *
     * 写给看报告的人：不然"云层 0.00 ms"会被当成"云不耗性能"，而它实际上是**片元**
     * 在吃 GPU。`null` = 它的成本确实主要在主线程上。
     */
    val cpuInvisibleReason: String? = null,
    /** 这一行是否允许被关掉（只有"模拟基线"与"成本不在本进程"的归集行是 false）。 */
    val switchable: Boolean = true,
    /**
     * 不可关时给人看的原因（`perf module <key> off` 的拒绝理由）。
     *
     * 必须写清"为什么关不了"，否则使用者会以为开关坏了。
     */
    val notSwitchableReason: String? = null,
) {
    // ── 舷窗外 / 舱内 ────────────────────────────────────────────────
    SKY(
        key = "sky",
        titleZh = "背景天空球（天图 / 星点 / 星云 / 深空）",
        ownedSections = listOf(
            "ST/skyLayers",
            "ST/skyLayerRepair",
            "ST/skyFollow",
            "ST/skyOrientation",
            "ST/skyBackdrop",
            "ST/proceduralSky",
            "ST/skyProxy",
            "ST/cruiseSkyUpdate",
            "ST/skyDomeBuild",
            "ST/skyDomeUpdate",
        ),
    ),
    BODIES(
        key = "bodies",
        titleZh = "天体模型（恒星 / 行星 / 致密天体 / 停靠结构）",
        ownedSections = listOf(
            "ST/skyCenter",
            "ST/skyCenterHide",
            "ST/skyImpostorModel",
            "ST/skyImpostorSwap",
            "ST/approachBodies",
            "ST/cruiseSkyBodies",
            "ST/starAnimation",
            "ST/preloadBodies",
            "ST/renderTiers",
            "ST/structureDock",
        ),
    ),
    STAR_MAP(
        key = "starmap",
        titleZh = "沉浸式星图（全息沙盘）",
        ownedSections = listOf("ST/starMap"),
    ),
    NAV(
        key = "nav",
        titleZh = "导航系统（导航球 + 轨道环 + 标定物）",
        ownedSections = listOf(
            "ST/updateNavSphere",
            "ST/cruiseOrbitModel",
            "ST/cruiseOrbitPaths",
            "ST/cruiseOrbitRings",
            "ST/cruiseOrbitSwap",
            "ST/cruiseOrbitUpload",
            "ST/approachOrbitRings",
        ),
        visualOffCommand = "nav anchor hide",
        visualOnCommand = "nav anchor show",
    ),
    TELESCOPE(
        key = "telescope",
        titleZh = "望远镜（装配 + 像面）",
        ownedSections = listOf(
            "ST/telescope",
            "ST/telescopeView",
            "ST/teleSample",
            "ST/teleImage",
            "ST/telePointing",
            "ST/teleGrip",
            "ST/teleCrosshair",
            "ST/teleProbe",
        ),
    ),
    HUD(
        key = "hud",
        titleZh = "HUD（四面板 + 光标）",
        ownedSections = listOf("ST/updateHud"),
        visualOffCommand = "hud hide",
        visualOnCommand = "hud show",
    ),
    COCKPIT(
        key = "cockpit",
        titleZh = "驾驶台（轮盘 / 推力杆 / 托盘）",
        ownedSections = listOf("ST/cockpit"),
    ),
    DUST(
        key = "dust",
        titleZh = "星尘拖尾",
        ownedSections = listOf(
            "ST/starDustBake",
            "ST/starDustField",
            "ST/starDustSwap",
            "ST/starDustBounds",
            "ST/starDustModel",
            "ST/starDustUpload",
        ),
    ),
    PORTHOLE(
        key = "porthole",
        titleZh = "舷窗（分帧建窗 / 判档 / 天球跟眼）",
        ownedSections = listOf(
            "ST/portholeBuild",
            "ST/windowCull",
            "ST/worldContentTier",
            "ST/portholeFaceSide",
            "ST/portholeSave",
            "ST/followEye",
        ),
    ),
    EGRESS(
        key = "egress",
        titleZh = "出舱门 / 圆形出舱盖",
        ownedSections = listOf("ST/cabinEgress"),
    ),
    LIGHT(
        key = "light",
        titleZh = "系统光照（恒星主光）",
        ownedSections = listOf("ST/cruiseLight"),
    ),

    // ── 天体世界（贴地 / 地表 Stage）────────────────────────────────
    TERRAIN(
        key = "terrain",
        titleZh = "天体世界地形（含水体：同一次绘制）",
        ownedSections = listOf(
            "ST/bandGeom",
            "ST/bandQuad",
            "ST/bandContact",
            "ST/cruiseSurfaceBand",
            "ST/t2Bind",
            "ST/t2Raster",
            "ST/t2Upload",
            // 2026-12-12 卡顿定位：`cruiseSurfaceBand` 内部逐帧步骤拆成子切片。
            // 之前只有父切片，看到"250 ms"也答不出是规划、缝合、调度还是上传。
            // 命名以 `ST/terrain` 开头，一眼能看出是同一条流式装配链路。
            "ST/terrainBandPlan",
            "ST/terrainPlan",
            "ST/terrainSeam",
            "ST/terrainPin",
            "ST/terrainStream",
            "ST/terrainDrain",
            "ST/terrainUpload",
            "ST/terrainEvict",
            "ST/terrainSubmit",
            "ST/terrainHorizon",
            "ST/terrainLamp",
            "ST/terrainDetail",
        ),
        cpuInvisibleReason = "地形与水体由同一张网格、同一支片元着色器画（海平面以下是水的分支）；" +
            "主线程只做建块与上传，画的开销在 GPU。要量它只能看帧间隔差，不能看均摊/帧。",
    ),
    AIR_SKY(
        key = "airsky",
        titleZh = "天体世界天空（空气透视 / 散射穹顶）",
        ownedSections = emptyList(),
        visualOffCommand = "sky air off",
        visualOnCommand = "sky air on",
        cpuInvisibleReason = "散射与空气透视是穹顶上的片元计算，主线程不参与；" +
            "关掉后差值只出现在帧间隔（`res` 的间隔均/p95）里。",
    ),
    CLOUD(
        key = "cloud",
        titleZh = "天体世界云层（云穹顶 + 云团）",
        ownedSections = emptyList(),
        visualOffCommand = "sky cloud off",
        visualOnCommand = "sky cloud on",
        cpuInvisibleReason = "GPU 体积云的采样全在片元里；真机实测过它能把帧率压到 2–3 fps，" +
            "但主线程读数仍是 0 ms（判据见 `design/parallax-texture-cloud-plan.md`）。",
    ),

    // ── 平板上的两个应用 ───────────────────────────────────────────
    BROWSER(
        key = "browser",
        titleZh = "浏览器内核（Gecko 画进四边形）",
        ownedSections = emptyList(),
        switchable = false,
        notSwitchableReason = "网页在 Gecko 自己的进程里排版与合成，我们这一侧没有一条每帧代码可关；" +
            "要量它请关掉/最小化窗口，并看 `perf children` 里 Gecko 子进程的 CPU 与帧间隔",
        cpuInvisibleReason = "网页在 Gecko 自己的进程里排版与合成，再把 Surface 交给平台；" +
            "我们的帧体里没有它的一行代码。它的开销看 `perf children` 里 Gecko 子进程的 CPU，" +
            "以及帧间隔（我们早交完、在等它）。",
    ),
    PLAYER(
        key = "player",
        titleZh = "播放器（媒体画面 / 沉浸球）",
        ownedSections = emptyList(),
        switchable = false,
        notSwitchableReason = "解码在平台播放器进程；我们这一侧只在建球时花一次时间，没有每帧路径可关。",
        cpuInvisibleReason = "解码在平台播放器进程；沉浸球只建一次网格，之后每帧不改。" +
            "开销同样看 `perf children` 与帧间隔。",
    ),
    AVATAR(
        key = "avatar",
        titleZh = "玩家化身（手臂 / 身体 / 头显显隐）",
        ownedSections = emptyList(),
        switchable = false,
        notSwitchableReason = "化身由平台身体追踪驱动，收不到我们的每帧开关；" +
            "它的观感与成本用 `avatar body off` / `avatar lamp off` 单独取证",
    ),

    // ── 模拟基线（不可关）──────────────────────────────────────────
    AUDIO(
        key = "audio",
        titleZh = "飞行音效状态机（BGM 起停 / 抖动对齐，不含平台解码）",
        ownedSections = listOf("ST/sound"),
        switchable = false,
        notSwitchableReason = "音效状态机与飞控边沿同源：关掉它就无法验证「抖动与声音同一时间窗」；" +
            "生成与解码分别在 star-music-render 线程和平台音频进程，本读数只覆盖每帧状态推进",
    ),
    MUSICBOX(
        key = "musicbox",
        titleZh = "天体唱片机（公转 / 自转 / 播放状态机）",
        ownedSections = listOf("ST/musicBox"),
        switchable = false,
        notSwitchableReason = "唱片机是玩家操作对象：关掉它就无法测「放唱片 / 播放 / 换歌」这条用例；" +
            "音轨解码在平台音频进程，本读数只覆盖我们的每帧编排（公转 / 自转 / 状态切换）",
    ),
    FLIGHT(
        key = "flight",
        titleZh = "飞行动力学（模拟基线，不可关）",
        ownedSections = listOf(
            "ST/advanceSession",
            "ST/systemCruise",
            "ST/cruiseProximity",
            "ST/updateShake",
            "ST/handleWarpExit",
            "ST/galaxyBoundary",
            "ST/galaxyDeparture",
            "ST/warpShear",
            "ST/warpSkyHandoff",
            "ST/redshiftCurtainBuild",
            "ST/redshiftCurtainUpload",
            "ST/redshiftCurtainOrient",
            "ST/flightSave",
        ),
        switchable = false,
        notSwitchableReason = "模拟基线：关掉之后飞船不动、高度不变，其它组件的读数全部失真",
    ),
    ;

    /** 这个模块是否可关（[FLIGHT] 为 false）。 */
    val canToggle: Boolean get() = switchable

    companion object {
        /** 按指令键查模块；未知键返回 `null`（解析层据此报 `error:`）。 */
        fun ofKey(key: String): PerfModule? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        /** 可关的模块（`perf modules` 列表用）。 */
        val toggleable: List<PerfModule> = entries.filter { it.switchable }

        /** 全部切片 → 所属模块的反查表（报告聚合用；切片名带 `ST/` 前缀）。 */
        val ownerBySection: Map<String, PerfModule> =
            entries.flatMap { module -> module.ownedSections.map { it to module } }.toMap()
    }
}

/**
 * 模块开关的**唯一写者**（`perf module <key> on|off`）。
 *
 * ## 为什么是"关掉的集合"而不是每模块一个布尔
 *
 * 默认全开，所以只存"被关掉的那些键"。读方（帧循环里每帧几十次）做一次
 * `key !in disabledKeys`：`@Volatile` 的不可变集合整体替换，读方无锁、不会看到半更新。
 *
 * ## 线程模型
 *
 * 写方 = 调试指令线程；读方 = 帧循环线程。两侧都不持锁等待对方。
 */
object PerfModuleSwitches {

    /** 被关掉的模块键（不可变快照；整体替换）。 */
    @Volatile
    private var disabledKeys: Set<String> = emptySet()

    /**
     * 这个模块现在开着吗。
     *
     * @param module 模块
     * @return true = 正常推进（默认）
     */
    fun enabled(module: PerfModule): Boolean = module.key !in disabledKeys

    /** 按键查询；未知键视为"开着"（不让拼错的键意外关掉什么）。 */
    fun enabled(key: String): Boolean = key !in disabledKeys

    /**
     * 打开 / 关掉一个模块。
     *
     * @param module 模块
     * @param enabled true = 打开（从关掉的集合里移除）
     * @return 改动之后的状态
     */
    @Synchronized
    fun set(module: PerfModule, enabled: Boolean): Boolean {
        val next = LinkedHashSet(disabledKeys)
        if (enabled) next.remove(module.key) else next.add(module.key)
        disabledKeys = next
        return enabled
    }

    /** 被关掉的模块键（报告与 `perf modules` 回显用，按关掉的先后顺序）。 */
    fun disabledSnapshot(): List<String> = disabledKeys.toList()

    /** 全部打开（`perf modules all on`）。 */
    @Synchronized
    fun enableAll() {
        disabledKeys = emptySet()
    }

    /**
     * 一行可读的开关状态（`perf modules` 的正文）。
     *
     * 每个模块一行，前缀 `PERF-MOD`，便于 logcat 与脚本按前缀抓。
     */
    fun describe(): String {
        val off = disabledKeys
        val lines = ArrayList<String>(PerfModule.entries.size + 1)
        for (module in PerfModule.entries) {
            val state =
                when {
                    !module.switchable -> "基线（不可关）"
                    module.key in off -> "关"
                    else -> "开"
                }
            val visual = module.visualOffCommand?.let { " 显隐指令=$it" } ?: ""
            lines += String.format(Locale.US, "PERF-MOD: %-9s %-6s %s%s", module.key, state, module.titleZh, visual)
        }
        lines +=
            if (off.isEmpty()) {
                "PERF-MOD: 当前全开（`perf module <key> off` 关掉一个）"
            } else {
                "PERF-MOD: 当前关掉=${off.joinToString(",")}"
            }
        return lines.joinToString("\n")
    }
}
