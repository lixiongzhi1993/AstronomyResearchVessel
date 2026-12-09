package com.spacetraveler.tablet

import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.cockpit.adapter.CockpitFixtureGrab
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.interaction.GrabVolumeEntry
import com.spacetraveler.interaction.GrabVolumeLifetime
import com.spacetraveler.interaction.GrabVolumeShape
import com.spacetraveler.interaction.adapter.GrabVolumeRig
import com.spacetraveler.interaction.volumeShapes
import com.spacetraveler.navsphere.NavAnchorHandGrab
import java.util.Locale

/**
 * 抓握判定区的**可视化宿主**：把"哪些部位本帧被判中"翻成半透明体积，并管点亮 / 淡出。
 *
 * ## 为什么单独一个类
 *
 * 与 [GrabArbitrationHost] 同一条理由：这段只需要 6 个模块的**只读**几何快照 + 一个渲染器，
 * 与组合根的其它职责无关。放进 `PortholeEditorHost` 会各占 1 条 import、1 个函数、1 个字段，
 * 而 `HostBudgetTest` 明确要求"涨之前先搬"。
 *
 * ## 它与判定用的是**同一份壳**
 *
 * [advance] 不重算几何：它取各模块在这一帧判定时**已经算过并缓存**的壳
 * （`debugShells(partId)`），所以画出来的体积就是判定用的体积。
 * 若在这里按位姿重算一遍，两边口径一旦漂移，"看得见的抓不到"就永远查不出来。
 *
 * ## 语义（用户 2026-12-09）
 *
 * - 被判中 / 抓住时点亮：即时抓握 = 浅绿 70%，自锁定 = 浅黄 70%；
 * - 点亮 20 s（测试值）后自动淡出，持续抓握也不重置；
 * - 松手（不再判中）后 0.15 s 内淡到透明。
 *
 * ## 默认关闭
 *
 * 只有 `grab volume on` 之后才建实体、才每帧画。关闭时 [advance] 直接返回，
 * 不产生任何平台调用。
 */
class GrabVolumeHost(
    private val lifetime: GrabVolumeLifetime = GrabVolumeLifetime(),
) {

    /** 半透明体积渲染器（第一次 `on` 时建）。 */
    private var rig: GrabVolumeRig? = null

    /** 上一帧的画布（复用，避免每帧新分配）。 */
    private val entries = ArrayList<GrabVolumeEntry>(8)

    /** 部位 → 最近一次取到的图元（淡出期间壳已经拿不到了，用这份继续画）。 */
    private val cachedShapes = HashMap<String, List<GrabVolumeShape>>()

    /** 本帧被判中的部位 id（复用集合）。 */
    private val activePartIds = HashSet<String>(8)

    /** 候选缓冲（复用）。 */
    private val offers = ArrayList<GrabOffer>(8)

    /** 开关是否打开（`false` = 完全不碰平台）。 */
    var enabled: Boolean = false
        private set

    /**
     * 开 / 关可视化层。
     *
     * @param on `true` = 建实体并开始画；`false` = 隐藏（实体保留，下次开不必重建）
     * @param content 场景内容容器；`null` = 场景还没绑上
     * @return 一行回执（调试通道直接回复用户）
     */
    fun setEnabled(on: Boolean, content: SpatialViewContent?): String {
        enabled = on
        if (!on) {
            rig?.hide()
            lifetime.reset()
            cachedShapes.clear()
            return "抓握体积层：已关闭"
        }
        if (content == null) {
            enabled = false
            return "抓握体积层：场景还没绑上，稍后再试"
        }
        if (rig == null) {
            rig = GrabVolumeRig.attach(content)
            if (rig == null) {
                enabled = false
                return "抓握体积层：建不出来（平台拒绝建实体，详见 logcat）"
            }
        }
        return "抓握体积层：已开启（即时=浅绿70% / 自锁定=浅黄70%，点亮 ${GrabVolumeLifetime.DEBUG_VISIBLE_SECONDS.toInt()} s）"
    }

    /**
     * 推进一帧并画。
     *
     * @param deltaSeconds 本帧秒数
     * @param content 场景内容容器（关闭 / 未绑定时可为 `null`）
     * @param cockpit 座舱三件套抓握；未装配为 `null`
     * @param furniture 家具整件抓握
     * @param porthole 舷窗玻璃与外边框
     * @param telescope 望远镜支架
     * @param tablet 平板
     * @param navAnchor 锚点模型
     */
    fun advance(
        deltaSeconds: Float,
        content: SpatialViewContent?,
        cockpit: CockpitFixtureGrab?,
        furniture: CabinFurnitureGrab,
        porthole: CabinPortholeGrab,
        telescope: CabinTelescopeGrab,
        tablet: TabletGrab,
        navAnchor: NavAnchorHandGrab,
    ) {
        if (!enabled) return
        val renderer = rig ?: return
        if (content == null) return

        activePartIds.clear()
        offers.clear()
        cockpit?.snapshotOffer()?.let(offers::add)
        furniture.snapshotOffer()?.let(offers::add)
        porthole.snapshotOffer()?.let(offers::add)
        telescope.snapshotOffer()?.let(offers::add)
        tablet.snapshotOffer()?.let(offers::add)
        navAnchor.snapshotOffer()?.let(offers::add)
        for (offer in offers) {
            // 只点亮"真的在判定范围内"的候选：仅仅"最近"但差几十厘米不算被判定抓握
            if (offer.insideReach) activePartIds.add(offer.partId)
        }
        // 已经抓住但手移开的部位仍要点亮（"抓住"本身就是判定成立）
        cockpit?.activePartId()?.let(activePartIds::add)
        furniture.activePartId()?.let(activePartIds::add)
        porthole.activePartId()?.let(activePartIds::add)
        telescope.activePartId()?.let(activePartIds::add)
        tablet.activePartId()?.let(activePartIds::add)
        navAnchor.activePartId()?.let(activePartIds::add)

        // 先把本帧还拿得到几何的部位刷新进缓存（淡出期间沿用这份）
        for (partId in activePartIds) {
            val shells =
                shellsFor(partId, cockpit, furniture, porthole, telescope, tablet, navAnchor)
            if (shells.isNotEmpty()) {
                cachedShapes[partId] = shells.flatMap { it.volumeShapes() }
            }
        }

        val opacities = lifetime.update(activePartIds, deltaSeconds)
        entries.clear()
        val iterator = cachedShapes.entries.iterator()
        while (iterator.hasNext()) {
            val cacheEntry = iterator.next()
            val opacity = opacities[cacheEntry.key]
            if (opacity == null) {
                // 生命周期已经熄掉：这份几何不再需要
                iterator.remove()
                continue
            }
            entries.add(
                GrabVolumeEntry(
                    partId = cacheEntry.key,
                    mode = GrabCatalog.find(cacheEntry.key)?.mode ?: GrabMode.INSTANT,
                    shapes = cacheEntry.value,
                    opacity = opacity,
                ),
            )
        }
        renderer.render(entries)
    }

    /**
     * 一行读数（`grab volume status`）：开关状态 + 当前显示的部位 + 每个壳的中心与半尺寸。
     *
     * 中心读数存在的原因：用户 2026-12-09 报"平板抓握区在平板后方"。
     * 把壳中心与半尺寸打出来，就能和模型的 `TransformComponent.position` 直接对比，
     * 不必靠肉眼猜"偏了几厘米"。
     */
    fun statusLine(): String {
        val renderer = rig
        val head =
            String.format(
                Locale.US,
                "抓握体积层=%s 显示=%d 个部位 实例=%d 点亮=%.0fs 淡出=%.2fs",
                if (enabled) "开" else "关",
                cachedShapes.size,
                renderer?.slotCount ?: 0,
                GrabVolumeLifetime.DEBUG_VISIBLE_SECONDS,
                GrabVolumeLifetime.DEFAULT_FADE_SECONDS,
            )
        if (cachedShapes.isEmpty()) return head
        val details =
            cachedShapes.entries.joinToString("；") { (partId, shapes) ->
                val label = GrabCatalog.find(partId)?.label ?: partId
                val shape = shapes.firstOrNull()
                if (shape == null) {
                    "$label=$partId 无图元"
                } else {
                    "$label=$partId ${describeShape(shape)}"
                }
            }
        return "$head 明细：$details"
    }

    /** 场景重建 / 关层时清空所有记忆。 */
    fun reset() {
        lifetime.reset()
        cachedShapes.clear()
        entries.clear()
        rig?.hide()
    }

    /** 内容容器被释放时调一次：连共享网格一起释放。 */
    fun close() {
        rig?.close()
        rig = null
        enabled = false
        lifetime.reset()
        cachedShapes.clear()
    }

    /**
     * 某个部位这一帧**判定时用过的**壳：依次问 6 个模块，取第一个非空结果。
     *
     * 为什么不是一个 map：部位 id 已经带模块前缀（`telescope.stand` / `nav.anchor`），
     * 但 `cockpit` 的 `console` 与 `joystick` 没有前缀，靠 id 反推模块会漏。
     * 6 次只读调用每帧的开销远小于一次原生网格创建，不值得为此造注册表。
     */
    private fun shellsFor(
        partId: String,
        cockpit: CockpitFixtureGrab?,
        furniture: CabinFurnitureGrab,
        porthole: CabinPortholeGrab,
        telescope: CabinTelescopeGrab,
        tablet: TabletGrab,
        navAnchor: NavAnchorHandGrab,
    ): List<GrabShell> {
        cockpit?.debugShells(partId)?.takeIf { it.isNotEmpty() }?.let { return it }
        furniture.debugShells(partId).takeIf { it.isNotEmpty() }?.let { return it }
        porthole.debugShells(partId).takeIf { it.isNotEmpty() }?.let { return it }
        telescope.debugShells(partId).takeIf { it.isNotEmpty() }?.let { return it }
        tablet.debugShells(partId).takeIf { it.isNotEmpty() }?.let { return it }
        return navAnchor.debugShells(partId)
    }

    /** 把一个图元写成"形状 + 中心 + 尺度"的人读串。 */
    private fun describeShape(shape: GrabVolumeShape): String =
        when (shape) {
            is GrabVolumeShape.Box ->
                String.format(
                    Locale.US,
                    "盒 心=(%.3f, %.3f, %.3f) 半=(%.3f, %.3f, %.3f)",
                    shape.centerM.x,
                    shape.centerM.y,
                    shape.centerM.z,
                    shape.halfExtentsM.x,
                    shape.halfExtentsM.y,
                    shape.halfExtentsM.z,
                )

            is GrabVolumeShape.Sphere ->
                String.format(
                    Locale.US,
                    "球 心=(%.3f, %.3f, %.3f) 半径=%.3f",
                    shape.centerM.x,
                    shape.centerM.y,
                    shape.centerM.z,
                    shape.radiusM,
                )

            is GrabVolumeShape.Cylinder ->
                String.format(
                    Locale.US,
                    "柱 心=(%.3f, %.3f, %.3f) 半高=%.3f 半径=%.3f",
                    shape.centerM.x,
                    shape.centerM.y,
                    shape.centerM.z,
                    shape.halfLengthM,
                    shape.radiusM,
                )
        }
}
