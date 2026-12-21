package com.spacetraveler.egress

/**
 * 两个**互斥**的渲染场景（不是两个楼层，也不是同一空间的两半）。
 *
 * - [CABIN]：玩家自己的房间（`StageStyle.Mixed`）。这是剧情上的"驾驶舱"，但**不是**
 *   飞船几何内部的空腔 —— 它与飞船外形不共享原点、不共享体积、不共享高度；
 * - [SURFACE]：行星地表（`StageStyle.Mixed`，见 `EgressStageTransition.SURFACE_STAGE_STYLE`）。
 *   飞船整机、接引光柱、虚拟形象都在这里。**不能用 `Full`**：那会关掉
 *   `PortalBackgroundMode.PASSTHROUGH`，舱外门 `B2` 面就看不见真实房间
 *   （2026-11-28 实测；`Full` 只留给 V1 探针入口）。
 *
 * ADR-0004 规定一次只能开一个 Stage，所以两者不会同时存在。
 */
enum class EgressScene {
    /** 舱内：真实房间，飞船外形**永远不可见**。 */
    CABIN,

    /** 地表：纯虚拟世界，房间不可见。 */
    SURFACE,
}

/**
 * 一个场景里允许出现的全部内容（渲染预算的"白名单"）。
 *
 * @param cabinRoom 真实房间（舱壁 / 家具 / 舷窗）是否可见
 * @param portal 舱内传送门是否可见
 * @param shipHull 飞船**整机外形**是否可见
 * @param lightPillarCount 接引光柱点亮数量（0…3；单机恒 1）
 * @param surfaceTerrain 地表地形是否可见
 * @param avatar 虚拟形象是否可见
 */
data class EgressSceneContent(
    val cabinRoom: Boolean,
    val portal: Boolean,
    val shipHull: Boolean,
    val lightPillarCount: Int,
    val surfaceTerrain: Boolean,
    val avatar: Boolean,
)

/**
 * 场景内容策略：**哪个阶段、在哪个场景、允许画什么**。
 *
 * ## 为什么需要这一层（负责人 2026-11-24 反复强调的概念）
 *
 * 房间驾驶舱与飞船是**异空间解耦**的：
 *
 * | 维度 | 房间驾驶舱 | 飞船整机 |
 * | --- | --- | --- |
 * | 体积 | 2–4 m 的真实房间 | 14.19 × 6.06 × 17.44 m |
 * | 位置 | 玩家自己房间的地板 | 地形接触面上的起落架 |
 * | 高度 | 驾驶舱离地 5.0 m（异空间） | 接地点 = 地形（0 m 相对接触面） |
 * | 可见时机 | `Mixed` 舱内 | **只在 `ON_SURFACE`** |
 *
 * "房间在飞船里"只是**叙事**；渲染上两者没有任何坐标 / 体积关系。
 * 所以：
 *
 * 1. **舱内不画飞船**：画出来就会暗示"房间是船体里的一个空腔"，而那会立刻要求
 *    "房间地板高度 + 船体内部高度 = 5 m"这种根本不成立的换算；
 * 2. **出舱后才见飞船**：`ON_SURFACE` 之前 `shipHull` 恒为 `false`；
 * 3. **地表不画房间**：`SURFACE` 场景里 `cabinRoom` 恒为 `false`；
 * 4. **单机只亮一根光柱**：三根全亮会让画面误以为"三个口都在用"。
 *
 * 适配层**必须**按本策略建 / 显隐内容；不要在渲染循环里散落
 * `if (phase == ON_SURFACE)`。删掉飞船实体后，舱内模块仍应能编译与运行。
 */
object EgressScenePolicy {

    /**
     * 计算某场景在某阶段允许的内容。
     *
     * @param scene 当前打开的 Stage 属于哪个场景
     * @param phase 出舱阶段（单一写者维护）
     * @param playerCount 联机人数；单机传 1（或 0，按 1 处理）
     */
    fun contentFor(
        scene: EgressScene,
        phase: EgressPhase,
        playerCount: Int = 1,
    ): EgressSceneContent =
        when (scene) {
            EgressScene.CABIN ->
                EgressSceneContent(
                    cabinRoom = true,
                    // 舱内**永远**画传送门：未降临时是"灰环、内盘不发光"（design/egress.md §3.4），
                    // 而不是整块消失 —— 一块门凭空出现会读成"换了个房间"。
                    // 能不能出舱由 `EgressAvailability` 表达，不由"画不画"表达。
                    portal = phase == EgressPhase.IN_CABIN,
                    // 硬不变式：舱内永不画飞船外形（见类注释第 1 条）
                    shipHull = false,
                    lightPillarCount = 0,
                    surfaceTerrain = false,
                    avatar = false,
                )
            EgressScene.SURFACE -> {
                val surfaceActive =
                    phase == EgressPhase.ON_SURFACE || phase == EgressPhase.BOARDING
                EgressSceneContent(
                    // 硬不变式：地表不画真实房间（见类注释第 3 条）
                    cabinRoom = false,
                    portal = false,
                    shipHull = surfaceActive,
                    lightPillarCount = if (surfaceActive) litPillarCount(playerCount) else 0,
                    surfaceTerrain = surfaceActive,
                    avatar = surfaceActive,
                )
            }
        }

    /**
     * 联机时该点亮几根光柱。
     *
     * 单机（`playerCount <= 1`）恒为 **1**：只亮中间那根。多人时最多 3 根，
     * 其余人的槽位由 [litPillarSlots] 给出。
     */
    fun litPillarCount(playerCount: Int): Int = playerCount.coerceIn(1, HatchAnchors.SLOT_COUNT)

    /**
     * 该点亮的槽位（下标即槽位）。
     *
     * 单机 = `[1]`（中间）；`n` 人 = `[0, 1, …, n−1]`（最多 3 个）。
     * 不按"人数"点亮所有锚点：单机点亮三根会让玩家以为有三个出口在用。
     */
    fun litPillarSlots(playerCount: Int): List<Int> =
        if (playerCount <= 1) {
            listOf(HatchAnchors.DEFAULT_SLOT)
        } else {
            (0 until litPillarCount(playerCount)).toList()
        }
}
