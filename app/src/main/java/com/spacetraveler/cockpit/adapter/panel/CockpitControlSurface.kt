package com.spacetraveler.cockpit.adapter.panel

import com.spacetraveler.cockpit.CockpitControlLayout
import com.spacetraveler.cockpit.CockpitControlSurfaceId
import com.spacetraveler.interaction.SpatialClick
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.math.Vec3

/**
 * 座舱按钮面的**平台可点面**（每块面板一个，id 见 [CockpitControlSurfaceId]）。
 *
 * ## 为什么需要它
 *
 * 只挂贴图四边形 = 平台眼追选不中、捏合给不出落点（BUG-0303 的形态）。
 * 接上 `CollisionComponent` + `InteractableComponent` 之后，平台会把
 * `SpatialTapValue.position`（Stage 米）送进来，本类只回答"落在哪枚按钮上"。
 *
 * ## 为什么 consume 只排队、不执行
 *
 * 平台回调在 Compose 输入线程；按钮动作会改杆位 / 卡位状态 / 摇杆模式，
 * 这些必须在帧循环里做（`modular-decoupling.mdc` §三）。本类只记一次待执行点击，
 * 由组合根下一帧取走（[CockpitControlPanelRig.takeTap]）。
 *
 * ## 几何
 *
 * 命中与绘制共用 [CockpitControlPanelRig.poseOf]（每帧由底座当前位姿算出的世界姿态）
 * 与 [CockpitControlLayout.buttonAt]（同一组归一化芯片矩形）。
 *
 * 线程：`contains` / `consume` 由输入线程调用，只读写本类的 volatile 字段与不可变姿态快照。
 *
 * @param panel 这块面对应哪块面板
 * @param poseOf 取本帧面板世界姿态（`null` = 这一帧面板不可点）
 * @param onTap 排队一次点击（渲染线程稍后取走）
 */
class CockpitControlSurface(
    private val panel: CockpitControlLayout.Panel,
    private val poseOf: () -> com.spacetraveler.cockpit.CockpitControlPanelPose?,
    private val onTap: (CockpitControlLayout.Panel, CockpitControlLayout.Button) -> Unit,
) : SpatialSurface {

    override val surfaceId: String = CockpitControlSurfaceId.of(panel)

    override fun contains(pointM: Vec3): Boolean = buttonAt(pointM) != null

    override fun consume(pointM: Vec3): Boolean {
        val button = buttonAt(pointM) ?: return false
        onTap(panel, button)
        return true
    }

    override fun consume(click: SpatialClick): Boolean = consume(click.pointM)

    /**
     * 落点 → 按钮（命中与绘制同一份几何）。
     *
     * @param pointM 平台落点（Stage 米）
     * @return 落在某枚芯片上时返回它
     */
    private fun buttonAt(pointM: Vec3): CockpitControlLayout.Button? {
        val pose = poseOf() ?: return null
        return pose.buttonAt(pointM)
    }
}
