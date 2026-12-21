package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * **行星飞行器**（`vehicle/hover_lowalt_v1.glb`）的地表实例：加载 / 摆位 / 显隐。
 *
 * ## 本轮它做什么、不做什么
 *
 * hud-4 的需求（用户 2026-12-03 第 7 条）是"天体表面清单里的行星飞行器只做召唤与收起，
 * 实际功能本轮不做"。所以本类**没有**驾驶、没有悬浮动画、没有起落架：
 * 它只负责"在玩家点按钮时出现在地表某点，再点一次消失"。
 *
 * ## 为什么显隐要遍历子树
 *
 * glTF 的根实体通常**不带** `ModelComponent`（网格在子节点上），给根写 `isVisible`
 * 是空操作 —— `TelescopeImageRig` / `StarMapRig` 都踩过这条（BUG-0245 一族）。
 * [setVisible] 必须写到每个带 `ModelComponent` 的节点。
 *
 * ## 朝向与高度口径（来自资产 `SOURCE.md`，不要再靠眼睛判）
 *
 * - 机头朝本地 **−Z**、+Y 向上、包围盒底面在 **y = 0**、左右前后居中；
 * - 机长 / 翼展 **4.6 m**、含天线高 2.56 m；
 * - 所以摆位时只需要"地面 Y + 悬浮高度"，不需要再加 yaw 修正量。
 *
 * @param root 整机根实体（已挂进场景）
 */
class HoverVehicleRig private constructor(
    private val root: Entity,
) {

    /** 当前是否放出（hud-4 的读数与幂等判断都用它）。 */
    var visible: Boolean = false
        private set

    /**
     * 摆到地表某点。
     *
     * @param groundM 地面接触点（Stage 坐标，米）：本类会自己加 [HOVER_CLEARANCE_M]
     * @param yawRadians 机头偏航（弧度，绕 +Y；0 = 机头朝 −Z）。召唤时朝向玩家，
     *   玩家绕机走一圈能看出这是"车头对着我"而不是"背对我"
     * @return `false` = 根实体没有 `TransformComponent`（平台加载异常），摆位无效
     */
    fun placeOnGround(groundM: Vec3, yawRadians: Float): Boolean {
        val transform = root.components[TransformComponent::class.java] ?: return false
        transform.setPosition(
            Vector3(
                groundM.x.toFloat(),
                groundM.y.toFloat() + HOVER_CLEARANCE_M,
                groundM.z.toFloat(),
            ),
        )
        val half = yawRadians * 0.5f
        transform.setQuaternion(Quat(0f, sin(half), 0f, cos(half)).normalize())
        return true
    }

    /**
     * 放出 / 收起（幂等：值没变就什么都不做）。
     *
     * @param visible `true` = 画出整机
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        var meshCount = 0
        val pending = ArrayDeque<Entity>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val model = current.components[ModelComponent::class.java]
            if (model != null) {
                model.isVisible = visible
                meshCount += 1
            }
            current.getChildren().forEach { pending.addLast(it) }
        }
        Log.i(TAG, "HOVER-VEHICLE: ${if (visible) "放出" else "收起"}（$meshCount 个网格实体）")
    }

    /** 一行读数（`surface vehicle` 与 hud-4 的结果行共用）。 */
    fun describe(): String {
        val position = root.components[TransformComponent::class.java]?.position
        val where = position?.let { "(${"%.2f".format(it.x)}, ${"%.2f".format(it.y)}, ${"%.2f".format(it.z)})" } ?: "—"
        return "行星飞行器 放出=$visible 位置=$where"
    }

    /** 释放整机（地表世界析构时调用）。 */
    fun dispose() {
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG, "HOVER-VEHICLE: 释放失败 -> ${it.message}") }
        visible = false
    }

    companion object {

        /** 资产路径（`asset://` 根 = `app/src/main/assets/`）。 */
        const val ASSET: String = "asset://vehicle/hover_lowalt_v1.glb"

        /**
         * 悬浮离地高度（米）。
         *
         * 资产底面在 `y = 0`，飞行器是"低空悬浮"设定，贴地会被读成"停着一台的模型"。
         * 0.55 m ≈ 机身厚（约 1.0 m）的一半，升力风扇的间隙能从侧面看见，
         * 又不会高到像在飞（用户要的是"召出来的一台载具"，不是飞行表演）。
         */
        const val HOVER_CLEARANCE_M: Float = 0.55f

        /**
         * 加载整机并挂进场景。
         *
         * 失败返回 `null`（只少一台载具，不阻塞地表世界）。
         *
         * @param content 场景内容容器
         */
        @OptIn(ExperimentalSpatialApi::class)
        suspend fun load(content: SpatialViewContent): HoverVehicleRig? {
            val root =
                runCatching { Entity.loadSuspend(ASSET) }
                    .onFailure {
                        Log.w(TAG, "HOVER-VEHICLE: 加载失败 $ASSET -> ${it.javaClass.simpleName}: ${it.message}")
                    }
                    .getOrNull()
                    ?: return null
            root.setName("HoverVehicleRoot")
            content.addEntity(root)
            // 出生即收起：它是"召唤物"，不该在地表世界装配完的那一刻就站在玩家旁边
            val rig = HoverVehicleRig(root)
            rig.setVisible(false)
            Log.i(TAG, "HOVER-VEHICLE: 已加载 $ASSET（出生收起）")
            return rig
        }
    }
}

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG = "SpaceTraveler"
