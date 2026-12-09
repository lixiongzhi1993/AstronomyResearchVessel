package com.spacetraveler.cockpit.adapter.panel

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.cockpit.CockpitControlLayout
import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.cockpit.CockpitControlPanelPose
import com.spacetraveler.cockpit.CockpitControlSurfaceId
import com.spacetraveler.cockpit.CockpitControlVisual
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * 座舱两块按钮面板的**实体 + 贴图 + 命中几何**。
 *
 * ## 挂在哪里
 *
 * 两块面板分别是 `CockpitThrottleRoot` / `CockpitStickRoot` 的**子实体**：
 * 自锁定抓握把底座搬走 / 转过之后，面板由平台矩阵带过去，不需要每帧重写世界位姿。
 * 命中侧则每帧用底座当前位姿算一次世界姿态（[CockpitControlPanelPose.of]），
 * 保证"搬完底座之后仍然点得中"。
 *
 * ## 贴图去重
 *
 * 光栅化一张 768×224 贴图在模拟器上要几百毫秒（KB C50），按帧重画会拖死帧循环。
 * 所以 [updateVisual] 只在**视觉状态变化**时提交一次后台任务，且同一时刻只允许一个 in-flight。
 *
 * 线程：`create` / `updateVisual` / `pump` / `setInteractive` 只在渲染线程调；
 * `surfaceOf` 的 `contains` 从输入线程读 [poseCache]（不可变快照）。
 */
class CockpitControlPanelRig private constructor(
    private val entities: Map<Panel, CockpitControlPanelEntity>,
    private val throttleRoot: Entity,
    private val stickRoot: Entity,
    private val executor: Executor,
) {

    /** 本帧面板世界姿态快照（输入线程只读这一份，不碰 ECS）。 */
    @Volatile
    private var poseCache: Map<Panel, CockpitControlPanelPose> = emptyMap()

    /** 已提交贴图对应的视觉状态（去重键）。 */
    private var lastVisual: Map<Panel, CockpitControlVisual?> =
        Panel.entries.associateWith { null }

    /** 待执行的一次按钮点击（输入线程写，渲染线程取走）。 */
    private val pendingTap = AtomicReference<Pair<Panel, Button>?>(null)

    /** 两块面板各自的可点面（id 全局唯一，见 `CockpitControlSurfaceId`）。 */
    private val faces: List<CockpitControlSurface> =
        Panel.entries.map { panel ->
            CockpitControlSurface(
                panel = panel,
                poseOf = { poseCache[panel] },
                onTap = { tappedPanel, button -> pendingTap.set(tappedPanel to button) },
            )
        }

    /** 是否已挂可命中体积（跟随 hud-4 收放）。 */
    private var interactive: Boolean = false

    /** 为 `true` 时不再接受点击 / 命中（装配已释放）。 */
    @Volatile
    private var closed: Boolean = false

    /** 两块面的注册入口（组合根在建件成功后注册一次）。 */
    fun surfaces(): List<CockpitControlSurface> = faces

    /**
     * 每帧刷新面板世界姿态（命中几何用；渲染由平台父子矩阵负责）。
     *
     * 底座根没有变换 / 面板没建出来时，对应项从快照里缺席 = 这一帧不可点。
     */
    fun updatePoses() {
        if (closed) return
        val poses = HashMap<Panel, CockpitControlPanelPose>(Panel.entries.size)
        for (panel in Panel.entries) {
            if (!entities.containsKey(panel)) continue
            val root = if (panel == Panel.THROTTLE) throttleRoot else stickRoot
            val transform = root.components[TransformComponent::class.java] ?: continue
            val position = transform.position
            val rotation = transform.quaternion
            poses[panel] =
                CockpitControlPanelPose.of(
                    panel = panel,
                    basePositionM = Vec3(position.x, position.y, position.z),
                    baseRotation = FlightQuat(rotation.x, rotation.y, rotation.z, rotation.w),
                )
        }
        poseCache = poses
    }

    /**
     * 写本帧视觉状态（只在变化时重画贴图）。
     *
     * @param visual 悬停 / 按下 / 可用 / 模式
     */
    fun updateVisual(visual: CockpitControlVisual) {
        if (closed) return
        for (panel in Panel.entries) {
            if (lastVisual[panel] == visual) continue
            val entity = entities[panel] ?: continue
            val submitted =
                entity.uploadAsync(
                    producer = { CockpitControlButtonsRasterizer.render(panel, visual) },
                    executor = executor,
                )
            if (submitted) {
                lastVisual = lastVisual + (panel to visual)
            }
        }
    }

    /** 主线程换绑本帧建好的贴图（每帧调一次）。 */
    fun pump() {
        if (closed) return
        for (panel in Panel.entries) {
            entities[panel]?.pumpPendingUpload()?.let { bound ->
                if (bound) Log.i(TAG, "COCKPIT-BUTTON: 面板贴图就绪 ${CockpitControlSurfaceId.of(panel)}")
            }
        }
    }

    /**
     * 跟随 hud-4 收放：收起时撤掉可命中体积，否则收起的按钮仍然会抢眼追落点。
     *
     * @param interactive `true` = 可被平台选中
     */
    fun setInteractive(interactive: Boolean) {
        if (closed || this.interactive == interactive) return
        this.interactive = interactive
        for (entity in entities.values) entity.setInteractive(interactive)
        Log.i(TAG, "COCKPIT-BUTTON: 按钮面${if (interactive) "可点" else "已撤掉可命中体积（收起）"}")
    }

    /**
     * 一条射线指到哪枚按钮（手柄 / 注视悬停反馈用）。
     *
     * @param originM 射线起点（Stage 米）
     * @param direction 射线方向（不必归一化）
     * @param maxDistanceM 最远判定距离（米）
     * @return 面板 + 按钮；没指到时 `null`
     */
    fun hoverButton(originM: Vec3, direction: Vec3, maxDistanceM: Float = HOVER_MAX_DISTANCE_M): Pair<Panel, Button>? {
        var best: Pair<Panel, Button>? = null
        var bestDistance = Float.MAX_VALUE
        for (panel in Panel.entries) {
            val pose = poseCache[panel] ?: continue
            val hit = pose.rayHitM(originM, direction, maxDistanceM) ?: continue
            val button = pose.buttonAt(hit) ?: continue
            val distance = (hit - originM).length()
            if (distance < bestDistance) {
                bestDistance = distance
                best = panel to button
            }
        }
        return best
    }

    /**
     * 取走一次待执行点击（渲染线程，每帧调一次）。
     *
     * @return 面板 + 按钮；`null` = 这一帧没有被点
     */
    fun takeTap(): Pair<Panel, Button>? = pendingTap.getAndSet(null)

    /** 一行诊断读数。 */
    fun describe(): String =
        Panel.entries.joinToString(" ") { panel ->
            entities[panel]?.describe() ?: "${CockpitControlSurfaceId.of(panel)}=未建"
        }

    /** 释放（幂等）。 */
    fun close() {
        if (closed) return
        closed = true
        poseCache = emptyMap()
        pendingTap.set(null)
        for (entity in entities.values) entity.close()
        (executor as? java.util.concurrent.ExecutorService)?.shutdownNow()
    }

    companion object {

        /**
         * 建两块按钮面板（各挂到自己的底座根下）。
         *
         * @param content 场景内容容器
         * @param throttleRoot 速度推杆底座根
         * @param stickRoot 飞行摇杆底座根
         * @return `null` = 两块都没建出来（按钮不显示，飞行照常）
         */
        fun create(
            content: SpatialViewContent,
            throttleRoot: Entity,
            stickRoot: Entity,
        ): CockpitControlPanelRig? {
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "cockpit-buttons").apply { isDaemon = true }
            }
            val entities = HashMap<Panel, CockpitControlPanelEntity>(Panel.entries.size)
            for (panel in Panel.entries) {
                val widthM = CockpitControlPanelEntity.widthOf(panel)
                val heightM = CockpitControlPanelEntity.heightOf(panel)
                val parent = if (panel == Panel.THROTTLE) throttleRoot else stickRoot
                val entity =
                    CockpitControlPanelEntity.create(
                        content = content,
                        parent = parent,
                        name = "CockpitButtonPanel-${panel.name}",
                        widthM = widthM,
                        heightM = heightM,
                    ) ?: continue
                entity.applyLocalPose(
                    centerLocalM =
                        Vec3(
                            x = 0f,
                            y = CockpitControlLayout.PANEL_CENTER_Y_M,
                            z = CockpitControlLayout.panelCenterZ(panel),
                        ),
                    upLocal = CockpitControlLayout.PANEL_UP_LOCAL,
                    toEyeLocal = CockpitControlLayout.PANEL_TO_EYE_LOCAL,
                    widthM = widthM,
                    heightM = heightM,
                )
                entities[panel] = entity
            }
            if (entities.isEmpty()) {
                (executor as java.util.concurrent.ExecutorService).shutdownNow()
                return null
            }
            // 建件当帧就挂上平台可命中体积：实体自己的 `interactable` 初值是 `false`，
            // 这里不先打开的话，之后每次 `setInteractive(true)` 都因为"状态没变"直接返回，
            // 平台眼追 / 捏合永远选不中这块面（2026-12-09 模拟器实测 `可点=false`）。
            val rig = CockpitControlPanelRig(entities, throttleRoot, stickRoot, executor)
            rig.setInteractive(true)
            Log.i(TAG, "COCKPIT-BUTTON: 按钮面就绪 面板=${entities.keys.joinToString("/")}")
            return rig
        }

        /**
         * 手柄 / 注视悬停的最远判定距离（米）。
         *
         * 2.5 m：玩家坐着时面板约 0.6–0.8 m，手臂伸直再加余量也够；
         * 再远会把"指着远处"也读成"指着按钮"，而 HUD 四屏在 1.0–1.2 m 处不会误触。
         */
        const val HOVER_MAX_DISTANCE_M: Float = 2.5f
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG = "SpaceTraveler"
