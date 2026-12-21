package com.spacetraveler.architecture

import com.spacetraveler.universe.ArrivalBodyPreload
import com.spacetraveler.universe.LoadTimeEstimator
import com.spacetraveler.universe.adapter.EarthDiscRefresher
import com.spacetraveler.universe.adapter.GalaxyDepartureRig
import com.spacetraveler.universe.adapter.SkyBackdropCover
import com.spacetraveler.universe.adapter.SkyDome
import com.spacetraveler.universe.adapter.UniverseWorldDecorator
import com.spacetraveler.universe.adapter.VoidGalaxyImpostor
import com.spacetraveler.universe.adapter.WarpApproachRig

/**
 * **分层契约的数据表**（审查 R13，2026-12-05）。
 *
 * ## 为什么把规则写成数据，而不是每条写一个 `@Test`
 *
 * 修前 `LayeringContractTest` 有 6 个方法，每条只锁一个方向。要新增一条方向就得复制一个方法，
 * 于是"该锁哪些方向"永远是靠人记；审查里 R6 / R7 的环（`surface ↔ porthole`、
 * `platform → autopilot / flight / window`）就没人补。现在规则是一张表，
 * 增加一条 = 加一行，检查逻辑只有一份。
 *
 * ## 三种力度
 *
 * | 表 | 含义 | 违反时 |
 * | --- | --- | --- |
 * | [forbiddenEdges] | 这条方向**永远不许出现** | 构建失败 |
 * | [frozenEdges] | 当前已经有越界，**冻结在册**：只许减少 | 新增 → 失败；修好但没销账 → 也失败（逼着更新表） |
 * | [leafPackages] / [restrictedPackages] / [sdkFree*] | 整包级约束（零依赖 / 只许依赖某层 / 零 SDK） | 构建失败 |
 *
 * "修好但没销账也失败"是刻意的：债务表一旦可以悄悄过期，它就不再是事实，
 * 下次就有人照着过期的表判断"这里本来就允许越界"。
 *
 * ## 每条规则都必须带理由
 *
 * [ForbiddenEdge.reason] / [FrozenEdge.reason] 里写清**为什么**以及指向哪份文档。
 * 没有理由的规则半年后会被当成"历史包袱"删掉。
 */
object LayeringRules {

    /**
     * 一条禁止的跨包方向。
     *
     * @param from 源包（一级包名）
     * @param to 目标包（一级包名）
     * @param reason 为什么禁止 + 依据文档
     */
    data class ForbiddenEdge(val from: String, val to: String, val reason: String)

    /**
     * 一条**已存在**的越界方向，冻结在册。
     *
     * @param files 当前越界的文件（相对 `com/spacetraveler` 的路径）；只许删不许加
     */
    data class FrozenEdge(
        val from: String,
        val to: String,
        val files: Set<String>,
        val reason: String,
    )

    /** 零项目依赖的叶子包（允许 `math` 之类的同层也没有：一条 `com.spacetraveler.` import 都不许有）。 */
    data class LeafPackage(val name: String, val reason: String)

    /** 只允许依赖指定包（[allowed] 之外一律禁止）。 */
    data class RestrictedPackage(
        val name: String,
        val allowed: Set<String>,
        val reason: String,
    )

    /** 整个包零 SDK import。 */
    data class SdkFreePackage(val name: String, val reason: String)

    /** 包内**非** `adapter/` 的文件零 SDK import（ADR-0008 的适配层例外）。 */
    data class SdkFreeOutsideAdapter(val name: String, val reason: String)

    /**
     * 禁止方向：分层倒置与已拍板的解耦（ADR-0008 / ADR-0025）。
     *
     * 这些方向当前实测**都是 0**，所以它们是硬规则，不留债务。
     */
    val forbiddenEdges: List<ForbiddenEdge> =
        listOf(
            ForbiddenEdge(
                from = "universe",
                to = "surface",
                reason = "ADR-0025 §2.2：行星描述数据归 planet，universe 不得认识地表渲染",
            ),
            ForbiddenEdge(
                from = "surface",
                to = "universe",
                reason = "ADR-0025 §2.2：地表不得反向依赖星表 / 天体身份（太阳相位覆盖已迁 debug/probe）",
            ),
            ForbiddenEdge(
                from = "celestial",
                to = "universe",
                reason = "ADR-0025 §7.1：外观 / 测光量归 celestial，反向依赖会把 celestial 拖进星表语义",
            ),
            ForbiddenEdge(
                from = "celestial",
                to = "surface",
                reason = "ADR-0025 §7.1：celestial 是更低的公共层，不得认识渲染包",
            ),
            ForbiddenEdge(
                from = "planet",
                to = "surface",
                reason = "ADR-0025 §2.1：planet 是描述性数据的叶子，不得依赖任何渲染包",
            ),
            ForbiddenEdge(
                from = "planet",
                to = "universe",
                reason = "ADR-0025 §2.1：planet 是最低层，universe 才是它的使用者而非提供者",
            ),
            ForbiddenEdge(
                from = "surface",
                to = "porthole",
                reason =
                    "R6（2026-12-05 拆环）：舷窗是地表渲染的下游消费者，跨模块装配归 content/SurfaceWorldRig。" +
                        "反向依赖一旦回来就是 surface↔porthole 环，必须当场红",
            ),
            ForbiddenEdge(
                from = "surface",
                to = "tablet",
                reason =
                    "R6 同源：地表渲染不得认识表盘 / 平板状态，装配由 content/SurfaceWorldRig 承担（那一个文件是唯一越界者，已移出 surface）",
            ),
            ForbiddenEdge(
                from = "surface",
                to = "content",
                reason =
                    "R6 闭环：content 装着地表世界的装配者（SurfaceWorldRig），surface 反向依赖它会立刻成环",
            ),
            ForbiddenEdge(
                from = "flight",
                to = "tablet",
                reason = "ADR-0027：飞控是领域接口，任何 UI（平板 / Stage）只能作为它的消费者",
            ),
            ForbiddenEdge(
                from = "flight",
                to = "content",
                reason = "ADR-0027：飞控不得依赖 Stage / Compose 组合根",
            ),
            ForbiddenEdge(
                from = "autopilot",
                to = "tablet",
                reason = "第一性原理 §四：自动驾驶只许调用飞控接口，不得反向依赖 UI",
            ),
            ForbiddenEdge(
                from = "autopilot",
                to = "content",
                reason = "第一性原理 §四：自动驾驶不得依赖 Stage 组合根",
            ),
            ForbiddenEdge(
                from = "platform",
                to = "autopilot",
                reason =
                    "R7（2026-12-05 拆倒置）：最低层只做 SDK 桥与观测，不得认识航线模型。" +
                        "存档适配器跟着被存的数据走 → `autopilot/RoutePlanStore.kt`",
            ),
            ForbiddenEdge(
                from = "platform",
                to = "flight",
                reason =
                    "R7 同源：`platform` 不得认识飞行存档契约（`FlightSaveCodec` 属于飞控领域）" +
                        "→ `flight/FlightSaveStore.kt`",
            ),
            ForbiddenEdge(
                from = "platform",
                to = "window",
                reason =
                    "R7 同源：`platform` 不得认识舷窗布置格式（`PortholeRegistryCodec` 属于窗面领域）" +
                        "→ `window/session/PortholeStore.kt`",
            ),
        )

    /**
     * 冻结的越界。**只许减少**。
     *
     * 冻结不是说"这样没问题"，而是"修它需要一次业务归属决策，先不许变大"。
     *
     * > R6 的 `surface ↔ porthole` 环已于 2026-12-05 拆掉：唯一越界的
     * > `surface/adapter/SurfaceWorldRig.kt` 是 T3 世界的**装配者**（同时认识 avatar / egress /
     * > portal / tablet / porthole），不属于"地表渲染能力"，已移到 `content/`（Stage 层）。
     * > 反向的 `surface → porthole / tablet / content` 现在是 [forbiddenEdges] 里的硬规则；
     * > 正向的 `porthole → surface`（舷窗消费地表渲染配方）不再计入债务。
     *
     * > R7 的 `platform → autopilot / flight / window` 三条倒置于 2026-12-05 拆掉：
     * > 三个 `*Store.kt` 已移到各自领域包（适配器跟着被存的数据走），
     * > 反向依赖现在是 [forbiddenEdges] 里的硬规则，不再留债务。
     */
    val frozenEdges: List<FrozenEdge> =
        listOf(
            FrozenEdge(
                from = "universe",
                to = "warp",
                files =
                    setOf(
                        "universe/ArrivalBodyPreload.kt",
                        "universe/LoadTimeEstimator.kt",
                        "universe/adapter/GalaxyDepartureRig.kt",
                        "universe/adapter/WarpApproachRig.kt",
                    ),
                reason = "ADR-0025 §5.1：'跃迁目标表归谁'未决，这对互认值类型暂不切",
            ),
            FrozenEdge(
                from = "warp",
                to = "universe",
                files =
                    setOf(
                        "warp/LegPacing.kt",
                        "warp/SystemBodyTargeting.kt",
                        "warp/WarpAddress.kt",
                        "warp/WarpDescent.kt",
                        "warp/WarpLanding.kt",
                        "warp/WarpModelPlacement.kt",
                        "warp/WarpTargeting.kt",
                        "warp/WarpTransit.kt",
                    ),
                reason = "ADR-0025 §5.1：同上（目标模型仍认星表身份）",
            ),
        )

    /** 叶子包：一条项目内 import 都不许有。 */
    val leafPackages: List<LeafPackage> =
        listOf(
            LeafPackage("math", "ADR-0008：纯几何 / 纯数学，任何项目包都不该被它依赖回来"),
            LeafPackage("drive", "ADR-0025 §2.2：档位是纯枚举与换算，叶片层"),
            LeafPackage("pointer", "指向点样式只有一套常量与贴图，不得认识任何使用它的模块"),
            LeafPackage("frame", "帧阶段表只描述顺序，不得依赖具体 Stage 实现"),
            LeafPackage("trace", "追踪埋点是纯记录结构，不得依赖业务"),
        )

    /** 只允许依赖指定包。 */
    val restrictedPackages: List<RestrictedPackage> =
        listOf(
            RestrictedPackage(
                name = "planet",
                allowed = setOf("math"),
                reason = "ADR-0025 §2.2：planet 是描述性数据叶子，只允许向下依赖 math",
            ),
        )

    /** 零 SDK import 的包（实测当前全为 0，含领域与飞控）。 */
    val sdkFreePackages: List<SdkFreePackage> =
        listOf(
            "atmosphere",
            "autopilot",
            "celestial",
            "compact",
            "drive",
            "flight",
            "frame",
            "galaxy",
            "horizon",
            "landing",
            "math",
            "planet",
            "pointer",
            "readout",
            "settings",
            "skin",
            "trace",
            "warp",
        ).map { SdkFreePackage(it, "ADR-0008：领域 / 纯逻辑包不得 import com.pico.*") }

    /**
     * 允许在 `adapter/` 里碰 SDK、但**包内其它文件**不许碰的渲染包。
     *
     * 这些包实测当前都干净（越界全在 `adapter/`），所以是硬规则。
     */
    val sdkFreeOutsideAdapter: List<SdkFreeOutsideAdapter> =
        listOf(
            "avatar",
            "blackhole",
            "cockpit",
            "egress",
            "hud",
            "lighting",
            "locomotion",
            "navigation",
            "navsphere",
            "placement",
            "portal",
            "room",
            "star",
            "starmap",
            "surface",
            "telescope",
            "universe",
        ).map {
            SdkFreeOutsideAdapter(
                name = it,
                reason = "ADR-0008：SDK 类型只出现在 adapter/，领域文件必须能用纯 JVM 测",
            )
        }
}
