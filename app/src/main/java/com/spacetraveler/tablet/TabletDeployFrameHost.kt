package com.spacetraveler.tablet

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.TabletDeployFrame
import com.spacetraveler.platform.toVec3

/**
 * 读**平板摆放帧**的宿主句柄（商城召唤物的定位基准）。
 *
 * ## 为什么单独一个类
 *
 * 组合根 `PortholeEditorHost` 的结构规模受 `HostBudgetTest` 约束（import / 函数 / 可变字段 / 包），
 * 而"把背板实体变换读成 [TabletDeployFrame]"这件事既不需要帧节拍、也不需要任何其它状态 ——
 * 它只认一个 `Entity?`。收进同包句柄后，组合根只多一个 `val`（0 import、0 函数）。
 *
 * ## 为什么每次调用都现读
 *
 * 平板可以被玩家抓起来挪走、跟手腕转（2026-12-08 起），位置和朝向随时会变；
 * 缓存下来的帧会让召唤物落在"平板曾经在的地方"。读一次的成本就是两个 `components[...]` 查询。
 *
 * @param backplate 取当前平板背板实体（还没挂上时返回 `null`）
 */
class TabletDeployFrameHost(
    private val slideTarget: () -> Vec3? = { null },
    private val backplate: () -> Entity?,
) {

    /**
     * 当前平板帧。
     *
     * @return 背板中心（米，内容空间）+ 正面朝向（局部 `+Z` 旋到内容空间的方向）；
     *   背板未挂上 / 变换组件缺失时为 `null`（调用方退回"眼位兜底"）
     */
    fun frame(): TabletDeployFrame? {
        val entity = backplate() ?: return null
        val transform = entity.components[TransformComponent::class.java] ?: return null
        val quaternion = transform.quaternion
        val facing =
            FlightQuat(quaternion.x, quaternion.y, quaternion.z, quaternion.w)
                .normalized()
                .rotate(TABLET_FRONT_LOCAL)
        // A tap during slide-in must not use the parked (-30 m) or intermediate height.
        return TabletDeployFrame(centerM = slideTarget() ?: transform.position.toVec3(), facing = facing)
    }

    private companion object {

        /**
         * 背板**局部**正面轴（+Z）。
         *
         * 这里不能用 `Vec3.FORWARD`：本项目的 `Vec3.FORWARD` 是 `(0, 0, −1)`（Stage 约定），
         * 而平板摆位用的是 SDK 的 `Vector3.FORWARD = +Z`（`applyTabletPose` 里
         * `quatFromTo(Vector3.FORWARD, facing)`）。混用会把召唤物放到平板**背后**。
         */
        val TABLET_FRONT_LOCAL = Vec3(0f, 0f, 1f)
    }
}
