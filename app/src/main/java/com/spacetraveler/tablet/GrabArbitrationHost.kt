package com.spacetraveler.tablet

import com.spacetraveler.cockpit.adapter.CockpitFixtureGrab
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.navsphere.NavAnchorHandGrab

/**
 * 抓握仲裁的**宿主句柄**：把"收集 6 个模块的候选 → 交给影子探针"这一段留在组合根之外。
 *
 * ## 为什么单独一个类
 *
 * 这段逻辑只需要三样东西：6 个模块的只读候选、本帧秒数、一个探针实例。
 * 放在 `PortholeEditorHost` 里会各占 1 条 import（`GrabOffer`）、1 个函数与 1 个字段，
 * 而它对组合根的其它职责毫无依赖 —— 属于 `HostBudgetTest` 明确要求"涨之前先搬"的那类。
 *
 * ## 它不改行为
 *
 * [advance] 只读候选（`snapshotOffer()` / `activePartId()`），不推进任何状态机，
 * 不给任何模块授予 token；这是 P0 影子期的硬约束（见 `docs/design/interaction-arbitration.md` §8）。
 *
 * ## 线程
 *
 * 只在帧循环里调（主线程）；不复用锁、不做 IO。
 */
class GrabArbitrationHost(
    private val probe: GrabArbitrationProbe = GrabArbitrationProbe(),
) {

    /**
     * 候选缓冲（每帧 clear 后复用，避免 6 次装箱与一次 list 分配）。
     *
     * 容量 8：当前最多 6 个模块各贡献 1 个候选，留 2 个余量给"一个模块两个部位"的将来。
     */
    private val offers = ArrayList<GrabOffer>(8)

    /**
     * 上一帧跨模块的唯一持有者（`null` = 空手）。
     *
     * 这是「单手一件」的**唯一出口**（BUG-0329，2026-12-12 复现第 2 次）：
     * 六个抓握模块共用同一个握拳键、各自判几何，没有这一份共享持有者时，
     * 抓着 B 经过 A 会让 A 也起抓。组合根在**帧首**把它传给每个模块的 `update`，
     * 模块只允许"保持"、不允许"起抓"（见 `GrabHold.update(ownerPartId)`）。
     *
     * 晚一帧是刻意的：本帧的候选要等各模块推进完才算得出来（见 [advance] 的调用顺序）；
     * 一帧 ≈ 16 ms 的延迟对"起抓"没有可感知影响，却让 P1 不需要改帧序。
     */
    private var holderPartId: String? = null

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 本帧秒数；`0`（截图 / 暂停帧）只衰减意图窗口，不累积
     * @param cockpit 座舱三件套抓握；三件套未装配时为 `null`
     * @param furniture 家具整件抓握（星图白桌 / 传送门框）
     * @param porthole 舷窗玻璃与外边框抓握
     * @param telescope 望远镜支架抓握
     * @param tablet 平板抓握
     * @param navAnchor 锚点模型抓握
     */
    fun advance(
        deltaSeconds: Float,
        cockpit: CockpitFixtureGrab?,
        furniture: CabinFurnitureGrab,
        porthole: CabinPortholeGrab,
        telescope: CabinTelescopeGrab,
        tablet: TabletGrab,
        navAnchor: NavAnchorHandGrab,
    ) {
        offers.clear()
        cockpit?.snapshotOffer()?.let(offers::add)
        furniture.snapshotOffer()?.let(offers::add)
        porthole.snapshotOffer()?.let(offers::add)
        telescope.snapshotOffer()?.let(offers::add)
        tablet.snapshotOffer()?.let(offers::add)
        navAnchor.snapshotOffer()?.let(offers::add)
        // 单一持有者：同一帧最多一个模块在蓄力 / 抓住（跨模块断言就靠这一行读数）
        val holdingPartId =
            cockpit?.activePartId()
                ?: furniture.activePartId()
                ?: porthole.activePartId()
                ?: telescope.activePartId()
                ?: tablet.activePartId()
                ?: navAnchor.activePartId()
        holderPartId = holdingPartId
        probe.onFrame(
            offers = offers,
            holdingPartId = holdingPartId,
            nowSeconds = System.nanoTime() * NANOS_TO_SECONDS,
            deltaSeconds = deltaSeconds,
        )
    }

    /** 一行读数（`grab status` 的执行体）。 */
    fun statusLine(): String = probe.statusLine()

    /**
     * 上一帧跨模块的唯一持有者（部位 id；`null` = 空手）。
     *
     * 组合根在**帧首**把它传给六个抓握模块的 `update(ownerPartId = …)`，
     * 用来实现「单手同一时间只抓一件」（BUG-0329）。
     */
    fun holderPartId(): String? = holderPartId

    /** 清零（`grab reset` 的执行体）。 */
    fun reset() = probe.reset()

    private companion object {
        /** 纳秒 → 秒：与宿主其它计时点同一换算（避免各写一份 1e-9）。 */
        const val NANOS_TO_SECONDS: Double = 1.0e-9
    }
}
