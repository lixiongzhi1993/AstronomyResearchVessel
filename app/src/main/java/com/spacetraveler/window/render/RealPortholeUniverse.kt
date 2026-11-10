package com.spacetraveler.window.render

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.WindowViewport

/**
 * 真实舷窗需要的那一小组"场景能力"，由组合根注入。
 *
 * ## 为什么用接口而不是直接调 `universe`
 *
 * 星空（Portal 世界、星点、PortalMaterial）属于 `universe` 模块，而 `render` 是表现层。
 * 让 `render` 直接 import `universe` 会把"渲染层依赖领域内容"固化下来，
 * 以后换星空实现要改渲染层。这里只声明**渲染层真正需要的两样东西**：
 *
 * 1. 窗外那个宇宙世界的**材质**（PortalMaterial 或占位）；
 * 2. 按给定位置**新建**一个宇宙世界实体。
 *
 * 实现放在组合根（`content/UniverseStage.kt`）：那里同时认识 `universe` 与 `render`，
 * 依赖方向仍然是"组合根 → 两边"。
 */
interface RealPortholeUniverse {

    /**
     * 真实舷窗窗面的材质。
     *
     * `null` = Portal 材质不可用，渲染层会退回洋红占位（一眼能看出是缺能力，不是窗坏了）。
     */
    val faceMaterial: Material?

    /**
     * 建一个"窗外的宇宙"：Portal 世界根实体 + 星空球（+ 星点），并把实体加进场景。
     *
     * ## 返回的实体可以**共享**
     *
     * 实现方（`PortholeSpace`）可以在多扇窗之间共用一个世界根（ADR-0017 §10 Phase 3）：
     * 6 次调用可能返回同一个 `Entity`。所以渲染层**不能**把世界根当窗的身份，
     * 后续 [updateWorldViewport] / [removeWorld] 都按 [windowId] 定位。
     *
     * @param windowId 舷窗记录 id（逐窗状态的唯一标识）
     * @param anchorWorldM 窗心（米，Stage 坐标）
     * @param viewport 窗面位姿（Stage 坐标）。T2 曲壳带的逐纹素投影需要"窗面朝哪、多宽多高"；
     *   为 `null` 时这扇窗不参与 T2（其它天空层照常）
     * @return 建成的世界根实体；失败时返回 null（窗外显示占位色）
     */
    fun createWorldAt(
        windowId: Long,
        anchorWorldM: Vector3,
        viewport: WindowViewport? = null,
    ): Entity?

    /**
     * 窗面被**改形状 / 缩放 / 拖动**后，把新的窗面位姿交回实现方。
     *
     * ## 为什么必须有这条
     *
     * [createWorldAt] 把 `viewport` 拍在实现方（`universe/PortholeSpace` 的 `SkyRig.viewport`）
     * 里，而那是建世那一刻的**快照**。玩家之后把窗拉大，渲染层每次都重算了 `viewportOf`，
     * 但实现方手里还是旧的 —— 窗外的地表画到旧边界、星尘的孔径预算也停在旧值。
     * 注册有、更新没有，是同一类"扩展点不完整"（对照 [removeWorld]）。
     *
     * ## 约定
     *
     * - 只在位姿真的变了时调用（渲染层自己判等，避免每帧写实现方）。
     * - 默认空实现：不持有视口的实现不受影响。
     *
     * @param windowId 舷窗记录 id（共享世界下世界根不能标识一扇窗）
     * @param viewport 新窗面位姿；`null` = 这扇窗暂时没有可用视口
     */
    fun updateWorldViewport(windowId: Long, viewport: WindowViewport?) = Unit

    /**
     * 摘掉一扇窗对宇宙世界的引用（窗被删除 / 换墙重建时调用）。
     *
     * ## 为什么需要这条
     *
     * 建世时有 [createWorldAt]，拆世界时却没有对口的方法 —— 实现方（`universe/PortholeSpace`）
     * 只能靠整场 `clear()`，于是删掉一扇窗之后它仍然握着已 `removeEntity` 的 rig / 星尘实体，
     * 每帧继续给死实体写变换（BUG-0027）。注册路径有、注销路径没有，是
     * `modular-decoupling` 里「扩展点要显式」的反例。
     *
     * ## 约定
     *
     * - 本方法**不负责**把实体从场景里删掉：渲染层在本方法返回后自己 `removeEntity`
     *   （共享世界时要等最后一扇窗，渲染层负责判）。
     * - 只丢引用，**不释放**共享网格 / 贴图（下一次建窗还要用）。
     * - 默认空实现：不是所有实现都持有额外引用，不实现也不该编译不过。
     *
     * @param windowId 舷窗记录 id（共享世界下按窗注销，不能按世界根）
     */
    fun removeWorld(windowId: Long) = Unit
}