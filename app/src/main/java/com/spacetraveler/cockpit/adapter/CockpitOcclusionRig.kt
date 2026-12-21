package com.spacetraveler.cockpit.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.room.occlusion.OccluderRect
import com.spacetraveler.room.occlusion.RoomOcclusion
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.math.Vec3

/**
 * 座舱物体的**房间遮挡**：被墙挡住才不画。
 *
 * ## 做什么
 *
 * 每 [SAMPLE_INTERVAL_SECONDS] 秒一次，对每件登记物：
 * 1. 取物件的轴对齐包围盒（九点采样：中心 + 八角，见 [RoomOcclusion.samplesOf]）；
 * 2. 从眼位到每个采样点各连一条线，看有没有穿过房间承重面矩形；
 * 3. **全部**采样点都被挡才 `showOrHide(false)`，否则保持显示。
 *
 * 为什么是"全部被挡才藏"：逐像素遮挡拿不到（平台没有只写深度的材质，见
 * `docs/changes/2026-12-03-cockpit-grab-and-room-occlusion.md`），
 * 所以退一步做**件级**判定，并且方向选"宁可多画"—— 半个身子藏在墙后时留着，
 * 玩家看到的是"东西伸出来了"，比整件消失好解释。
 *
 * ## 不做的两件事
 *
 * - **抓在手上的件不判遮挡**：玩家把它举到墙后是要看它，藏掉等于抓了个空。
 * - **不判家具**：只挡墙 / 地板 / 天花板矩形，房间里的桌子柜子不在遮挡体里
 *   （房间扫描把它们当家具剔掉了）。缺口写在 [RoomOcclusion] 的类注释里。
 *
 * ## 为什么节流到 4 Hz
 *
 * 判定是纯浮点（16 个矩形 × 9 点 × 3 件 ≈ 430 次求交），但眼位几乎每帧都在抖；
 * 4 Hz 足够跟上"走两步换个墙角"，而显隐本身是二值的，再快也看不出差别。
 */
class CockpitOcclusionRig(
    /** 被判定物：id 只用于日志与"是否被抓着"的比对。 */
    private val entries: List<Entry>,
) {

    /**
     * 一件被判定物。
     *
     * @param id 抓握 id（与 `com.spacetraveler.interaction.GrabCatalog` 一致）
     * @param root 显隐作用的根实体
     * @param halfExtentM 包围盒半尺寸（米，装配根坐标；底部在根位置上，中心抬 `halfExtentM.y`）
     */
    class Entry(
        val id: String,
        val root: Entity,
        val transform: TransformComponent?,
        val halfExtentM: Vector3,
    )

    /** 上次判定的时间（秒）；`NaN` = 还没判过。 */
    private var lastSampleSeconds: Double = Double.NaN

    /** 上一次的可见性（`id → 是否可见`），只在变化时打日志。 */
    private val lastVisible = mutableMapOf<String, Boolean>()

    /**
     * 显隐**由别人负责**的子实体名（`Entity.name`）。
     *
     * 命中这些实体的子树节点时，本判定不写 `isVisible`，只把"父级该不该画"通过
     * [onOwnedVisibility] 回调给所有者，由所有者与它自己的开关相乘。
     *
     * 为什么需要这道口子：中间屏是 `consoleRoot` 的子实体，而本判定每 0.25 s 会把
     * 整棵子树的 `isVisible` 写回 `true`；不留口子的话 `cockpit screen visible off`
     * 半秒内就被抹掉，A/B 求差拿不到干净的"关掉"那一帧（2026-12-04 实测）。
     */
    var ownedVisibilityNames: Set<String> = emptySet()

    /** 子树里出现过 [ownedVisibilityNames] 命中项时的父级显隐回调；`null` = 没有所有者。 */
    var onOwnedVisibility: ((Boolean) -> Unit)? = null

    /** 被判隐藏的次数（`cockpit status` 用）。 */
    var hiddenCount: Int = 0
        private set

    /**
     * 三件套是否被 hud-4 收起。
     *
     * 收起时本判定**必须停手**：它每 0.25 s 会把每件写的 `isVisible` 改回 `true`，
     * 不设这道闸，收起后不到 1/4 秒东西就自己回来了（hud-4 的开关等于无效）。
     */
    private var suppressed: Boolean = false

    /**
     * 跟随 hud-4 的开 / 关。
     *
     * 从收起恢复时必须清掉节流时间，让下一帧立刻重判 —— 否则要等下一个 4 Hz 节拍，
     * 期间三件套是"放出了但要等 0.25 s 才逐个画出来"。
     *
     * @param suppressed `true` = 三件套已被收起（本判定停手）
     */
    fun setSuppressed(suppressed: Boolean) {
        if (this.suppressed == suppressed) return
        this.suppressed = suppressed
        if (!suppressed) lastSampleSeconds = Double.NaN
        lastVisible.clear()
    }

    /**
     * 每帧调用（内部按 [SAMPLE_INTERVAL_SECONDS] 节流）。
     *
     * @param eyeM 眼位（米，Stage 坐标）
     * @param rects 房间承重面矩形；空表 = 房间几何还没到，一律当"全可见"（不要误藏）
     * @param grabbedId 正被抓在手上的件 id（`null` = 没抓）
     * @param nowSeconds 单调时钟（秒）
     */
    fun update(
        eyeM: Vec3,
        rects: List<OccluderRect>,
        grabbedId: String?,
        nowSeconds: Double,
    ) {
        if (suppressed) return
        if (rects.isEmpty()) return
        if (lastSampleSeconds.isFinite() && nowSeconds - lastSampleSeconds < SAMPLE_INTERVAL_SECONDS) {
            return
        }
        lastSampleSeconds = nowSeconds
        var hidden = 0
        for (entry in entries) {
            val position = entry.transform?.position ?: continue
            // 抓在手上的件固定显示：藏掉会让"抓起一个看不见的东西"变成更难解释的现象
            val visible =
                entry.id == grabbedId || isVisible(
                    eyeM = eyeM,
                    centerM = Vec3(
                        position.x.toFloat(),
                        position.y + entry.halfExtentM.y,
                        position.z.toFloat(),
                    ),
                    halfExtentM = Vec3(
                        entry.halfExtentM.x,
                        entry.halfExtentM.y,
                        entry.halfExtentM.z,
                    ),
                    rects = rects,
                )
            if (!visible) hidden += 1
            val previous = lastVisible[entry.id]
            if (previous != visible) {
                lastVisible[entry.id] = visible
                Log.i(
                    TAG,
                    "COCKPIT-OCC: ${entry.id} ${if (visible) "可见（恢复绘制）" else "被墙挡住（隐藏）"}",
                )
            }
            runCatching { entry.root.applyVisibility(visible) }
                .onFailure { Log.w(TAG, "COCKPIT-OCC: ${entry.id} 显隐失败 -> ${it.message}") }
        }
        hiddenCount = hidden
    }

    /** 一行状态读数（`cockpit status` 追加）。 */
    fun describe(): String = "遮挡=${if (lastSampleSeconds.isNaN()) "未判" else "$hiddenCount 件隐藏"}"

    /**
     * 全部恢复绘制并清空判定状态（**切到逐像素遮挡时必须先调**）。
     *
     * 件级判定是二值的：一旦把某件隐藏了，切到 GPU 逐像素之后没人会把它放回来，
     * 表现为"床已经能逐像素挡了，但那件东西整个不见了"。清 `lastSampleSeconds`
     * 是为了让退回件级判定时立刻重判，而不是等下一个 4 Hz 节拍。
     */
    fun showAll() {
        lastSampleSeconds = Double.NaN
        hiddenCount = 0
        lastVisible.clear()
        // 收起态下"全部恢复绘制"会把 hud-4 收起来的三件套放回来：
        // 这条路径只在切遮挡方案时走，与召唤开关是两件事，不能让后者被前者覆盖。
        if (suppressed) return
        for (entry in entries) {
            runCatching { entry.root.applyVisibility(true) }
                .onFailure { Log.w(TAG, "COCKPIT-OCC: ${entry.id} 恢复可见失败 -> ${it.message}") }
        }
    }

    /**
     * 单件的可见性：九个采样点里至少一个没被挡就算可见。
     *
     * 抽成 `internal` 是为了能脱离引擎在 JVM 上钉死（虽然判定本体在 [RoomOcclusion]）。
     */
    internal fun isVisible(
        eyeM: Vec3,
        centerM: Vec3,
        halfExtentM: Vec3,
        rects: List<OccluderRect>,
    ): Boolean = RoomOcclusion.anyVisible(eyeM, RoomOcclusion.samplesOf(centerM, halfExtentM), rects)

    companion object {

        /**
         * 按装配根登记三件套（**只有三件**：其余可抓握物件的遮挡不在本轮范围内）。
         *
         * 半尺寸是本轮实测的离线包络一半（`cockpit/SOURCE.md`）：
         * 推杆 0.327×0.200×0.268 m、摇杆 0.204×0.290×0.196 m；
         * 仪表台没有离线量过，按平板槽位外观取 0.50×0.32×0.40 m 外接盒。
         * 盒子只影响"藏早了/藏晚了"的粒度，不影响判定正确性。
         */
        fun of(rig: CockpitAssemblyRig): CockpitOcclusionRig {
            val extents = mapOf(
                GrabCatalog.throttle.id to Vector3(0.164f, 0.100f, 0.134f),
                GrabCatalog.joystick.id to Vector3(0.102f, 0.145f, 0.098f),
                GrabCatalog.console.id to Vector3(0.250f, 0.160f, 0.200f),
            )
            val entries =
                rig.grabFixtures().mapNotNull { fixture ->
                    val transform = fixture.root.components[TransformComponent::class.java]
                        ?: return@mapNotNull null
                    val extent = extents[fixture.id] ?: return@mapNotNull null
                    Entry(fixture.id, fixture.root, transform, extent)
                }
            return CockpitOcclusionRig(entries).apply {
                // 中间屏的承载实体挂在仪表台根下，但显隐归 CockpitConsoleScreenRig 自己管
                // （调试 `cockpit screen visible` 与遮挡判定必须各自独立，不能互写 isVisible）
                ownedVisibilityNames =
                    setOf(
                        CockpitConsoleScreenRig.ENTITY_NAME,
                        "CockpitTargetRoot",
                    )
                onOwnedVisibility = { rig.setConsoleScreenParentVisible(it) }
            }
        }

        private const val TAG = "CockpitOcclusion"

        /** 判定间隔（秒）。4 Hz：显隐是二值的，再快看不出差别。 */
        private const val SAMPLE_INTERVAL_SECONDS = 0.25
    }

    /**
     * 整棵子树读写可见性。
     *
     * glTF 根节点通常不带 `ModelComponent`（网格在子节点上），只写根等于什么都没做
     * —— 与 `StarMapRig` 的同名扩展同一条教训（BUG-0107 一类"整层不消失"）。
     *
     * 名字落在 [ownedVisibilityNames] 的节点**不写**：它们自己管自己的 `isVisible`，
     * 这里只把父级结论回调一次（见 [onOwnedVisibility]）。
     */
    private fun Entity.applyVisibility(visible: Boolean) {
        val pending = ArrayDeque<Entity>()
        pending.addLast(this)
        var ownedHit = false
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val name = runCatching { current.getName() }.getOrNull()
            if (!name.isNullOrEmpty() && name in ownedVisibilityNames) {
                ownedHit = true
                // 目标模型、雾和文字分别受内容控制，墙体遮挡仅切换整个根节点。
                if (name == "CockpitTargetRoot") continue
            } else {
                current.components[ModelComponent::class.java]?.isVisible = visible
            }
            current.getChildren().forEach { pending.addLast(it) }
        }
        if (ownedHit) onOwnedVisibility?.invoke(visible)
    }
}


