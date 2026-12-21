package com.spacetraveler.interaction

/**
 * 一块可点面在**迁移账本**里的状态。
 *
 * 这套状态存在的唯一目的：让"哪些 UI 还没接标准空间输入"变成一个**可编译、可断言**的事实，
 * 而不是某次会话里谁记得。
 */
enum class SurfaceStatus {
    /** 已接标准链路：必须调 [com.spacetraveler.platform.attachInteractableSurface] 建可命中体积，并注册进 `SpatialClickRouter`。 */
    MIGRATED,

    /**
     * 还没接：**不许**出现 `attachInteractableSurface(`，且源码里必须留 `TODO(交互标准)` 标记。
     *
     * 一旦某个文件名被移到这里，架构闸就要求它在文件里同时出现标记与 [surfaceId]；
     * 接好之后必须把它改成 [MIGRATED]（闸会反向判"已经接好了却还挂着欠账"）。
     */
    PENDING,

    /**
     * 平台 `AttachmentPanel` 托管（平板 / 仪表台中间屏 / 星图）：眼追与捏合由系统提供，
     * 不需要本项目的碰撞体与路由。迁到这里的文件必须真的调 `AttachmentPanel(`。
     */
    SYSTEM_PANEL,
}

/**
 * 迁移账本里的一行。
 *
 * @param surfaceId 路由里的稳定 id（`SpatialSurface.surfaceId`），全局唯一
 * @param ownerFile 相对 `app/src/main/java/com/spacetraveler` 的源码路径
 * @param label 人读的名字（日志 / 文档引用）
 * @param status 迁移状态
 */
data class InteractiveSurfaceEntry(
    val surfaceId: String,
    val ownerFile: String,
    val label: String,
    val status: SurfaceStatus,
)

/**
 * **标准空间输入的迁移账本**（2026-12-07 建立）。
 *
 * ## 为什么要这张表
 *
 * 用户 2026-12-07 的原话：「凡是我们自己做的 UI 界面，眼追和手势操作都不太适配……
 * 每当新增 hud 或者 UI 界面时必须接入标准手势控制」。
 *
 * 判据必须能自动判，否则下一次加 HUD 时又会"顺手"建一块只挂 `ModelComponent` 的贴图四边形 ——
 * 那块面在平台看来**不存在**（没有碰撞体、没有可交互组件），眼追永远选不中它，
 * 只能走本项目自建的射线 + 关节分类，真机实测直接失败（2026-12-07 `MEDIA-IMMERSIVE`
 * 没有一次"捏合 → 一次点击"）。
 *
 * ## 三种状态的硬规则（[com.spacetraveler.architecture.SpatialInputRules] 逐条断言）
 *
 * 断言按 **`ownerFile` 所在目录**扫（而不是只扫那一个文件）：本项目一块面常常由
 * "Rig 管状态 + Entity 管实体"两个文件构成，锁死单个文件名会逼着人把组件挂错地方。
 *
 * | 状态 | 同目录下必须出现 | 同目录下不许出现 |
 * | --- | --- | --- |
 * | [SurfaceStatus.MIGRATED] | `attachInteractableSurface(` 与该行的 `surfaceId` 字面量 | — |
 * | [SurfaceStatus.PENDING] | `TODO(交互标准)` 与该行的 `surfaceId` 字面量 | `attachInteractableSurface(` |
 * | [SurfaceStatus.SYSTEM_PANEL] | `AttachmentPanel(` | `attachInteractableSurface(` |
 *
 * ## 只能变好，不能变坏
 *
 * [PENDING_MAX] 是欠账上限。接好一块就把那一行改成 [MIGRATED]，上限跟着减 ——
 * 想加一块新的自绘可点面，就必须同时把上限减一（等于先还一笔债）。只减不增。
 *
 * 线程：纯常量表，无状态。
 */
object InteractiveSurfaceCatalog {

    /**
     * 允许同时存在的 `PENDING` 条目上限（欠账预算，只许下调）。
     *
     * 2026-12-08：四屏 HUD 接通后从 1 降到 0 —— 项目内已经没有"只画不收"的自绘可点面。
     */
    const val PENDING_MAX: Int = 0

    /** 全部已知的可点面。 */
    val entries: List<InteractiveSurfaceEntry> =
        listOf(
            InteractiveSurfaceEntry(
                surfaceId = MediaBarSurfaceId.IMMERSIVE_BAR,
                ownerFile = "media/adapter/MediaImmersiveBarRig.kt",
                label = "沉浸播放控制条（7 个按钮 + 进度条）",
                status = SurfaceStatus.MIGRATED,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "egress.prompt",
                ownerFile = "egress/adapter/EgressPromptRig.kt",
                label = "出舱 / 回舱确认弹窗",
                status = SurfaceStatus.MIGRATED,
            ),
            InteractiveSurfaceEntry(
                surfaceId = HudDeckSurfaceId.DECK_PANEL,
                ownerFile = "hud/adapter/HudDeckRig.kt",
                label = "四屏 HUD 面板（航点 / 系统 / 物品 / 天体）",
                // 2026-12-08 接通（BUG-0303）：每屏随显隐挂 / 撤 `CollisionComponent` +
                // `InteractableComponent`，命中与点击走 `hud/adapter/HudDeckSurface.kt`
                // 的 `SpatialSurface`（surfaceId 与本行一致）。
                status = SurfaceStatus.MIGRATED,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "chart.hud",
                ownerFile = "starmap/immersive/adapter/ImmersiveStarMapHost.kt",
                label = "星图立方体外侧 HUD（设置、航线、搜索）",
                status = SurfaceStatus.MIGRATED,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "telescope.panel",
                ownerFile = "telescope/adapter/TelescopeAssemblyRig.kt",
                label = "望远镜支架屏（准星和三条刻度）",
                status = SurfaceStatus.MIGRATED,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "chart.input",
                // 平台面板单独一层 `adapter/panel`：平级目录还有已迁移的 `chart.hud`
                // （`ImmersiveStarMapRig` 里有 `setSurfaceInteractive(`），混在一起会假红。
                ownerFile = "starmap/immersive/adapter/panel/ChartInputStrip.kt",
                label = "星图搜索输入条",
                status = SurfaceStatus.SYSTEM_PANEL,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "tablet.settings",
                ownerFile = "tablet/SettingsTablet.kt",
                label = "设置平板（平台面板）",
                status = SurfaceStatus.SYSTEM_PANEL,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "cockpit.console",
                ownerFile = "cockpit/adapter/ConsolePanelRegistration.kt",
                label = "中央仪表台中间屏（平台面板）",
                status = SurfaceStatus.SYSTEM_PANEL,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "cockpit.throttle.buttons",
                ownerFile = "cockpit/adapter/panel/CockpitControlPanelRig.kt",
                label = "速度推杆后方的 3 个速度按钮（Min / 0 / Max）",
                // 2026-12-09：倾斜 45° 的面板是自绘贴图四边形，必须自己挂碰撞体 +
                // 可交互组件；点击走 `CockpitControlSurface`（同一目录）。
                // 单独一层 `adapter/panel`：`cockpit/adapter` 下还有**平台面板**（中央屏），
                // 那一行按目录判"不许出现碰撞体"，混在一起会假红。
                status = SurfaceStatus.MIGRATED,
            ),
            InteractiveSurfaceEntry(
                surfaceId = "cockpit.stick.button",
                ownerFile = "cockpit/adapter/panel/CockpitControlPanelRig.kt",
                label = "飞行摇杆后方的模式切换按钮",
                status = SurfaceStatus.MIGRATED,
            ),
        )

    /** 按状态筛出一组（闸与文档都用它，避免各处各写一遍过滤）。 */
    fun withStatus(status: SurfaceStatus): List<InteractiveSurfaceEntry> =
        entries.filter { it.status == status }
}

/**
 * 沉浸播放控制条在路由里的 **surfaceId**。
 *
 * 单独一个常量而不是内联字符串：架构闸要拿它去源码里找字面量，两处各写一遍就会漂移。
 */
object MediaBarSurfaceId {
    /** 沉浸控制条（`MediaImmersiveBarRig`）。 */
    const val IMMERSIVE_BAR = "media.bar.immersive"
}

/**
 * 四屏 HUD 面板在路由里的 **surfaceId**。
 *
 * 放在领域层（而不是 `hud/adapter`）：迁移账本要用它，而 `interaction` 反向 import
 * 表现层会把依赖方向倒过来（`modular-decoupling.mdc` §一）。
 * 表现层的 `HudDeckSurface` 只**引用**它 —— 一个 id 只有一处定义。
 */
object HudDeckSurfaceId {
    /** 四屏 HUD（舱内 `tablet/PortholeEditorHost` 与地表 `hud/adapter/HudDeckRig` 共用）。 */
    const val DECK_PANEL = "hud.deck.panel"
}
