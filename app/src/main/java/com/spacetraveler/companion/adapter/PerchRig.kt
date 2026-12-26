package com.spacetraveler.companion.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.companion.CompanionSpec
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_PERCH = "SpaceTraveler"

/**
 * **停歇横杆的道具实体**（啾啾的默认休息位）。
 *
 * ## 实体结构
 *
 * ```
 * CompanionPerchRoot（容器：位置 = 杆底座中心，姿态由四元数表示）
 *  └── 模型（GLB：单节点 `PerchBar`，底面烘焙在 y=0）
 * ```
 *
 * ## 栖位怎么算
 *
 * 鸟的根节点在脚底，杆顶在局部 `y = 0.065`（[CompanionSpec.PERCH_TOP_LOCAL_M]，拆分脚本
 * 实测的包围盒）。所以栖位 = 杆底座 + 杆自身的上方向 × 0.065。
 */
class PerchRig private constructor(private val root: Entity) {

    /** 杆底座中心（米，内容空间）。 */
    var baseM: Vec3 = Vec3.ZERO
        private set

    /** 杆的内容空间朝向，模型、抓握壳与栖位共用。 */
    var rotation: FlightQuat = FlightQuat.IDENTITY
        private set

    /** 鸟该站的栖位（米，内容空间）：杆顶中心。 */
    fun perchPointM(): Vec3 = baseM + rotation.rotate(Vec3.UP) * CompanionSpec.PERCH_TOP_LOCAL_M

    internal fun setVisible(visible: Boolean) = setSubtreeVisible(root, visible)

    /** 挪到新的位置（抓放落定 / 调试挪位）。 */
    fun moveTo(baseM: Vec3, rotation: FlightQuat = FlightQuat.IDENTITY) {
        this.baseM = baseM
        this.rotation = rotation
        runCatching {
            root.components[TransformComponent::class.java]?.apply {
                setPosition(baseM.toVector3())
                setQuaternion(com.pico.spatial.core.math.Quat(rotation.x, rotation.y, rotation.z, rotation.w))
            }
        }.onFailure { Log.w(TAG_PERCH, "PERCH: 摆位失败 -> ${it.message}") }
    }

    /** 销毁实体。 */
    fun dispose() {
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_PERCH, "PERCH: 销毁失败 -> ${it.message}") }
    }

    companion object {

        /**
         * 在指定位置生成一根横杆。
         *
         * @param content 舱内场景容器
         * @param baseM 底座中心（米，内容空间）
         * @param rotation 休息横杆的内容空间朝向
         * @return 装配好的实体；加载失败返回 `null`
         */
        suspend fun load(
            content: SpatialViewContent,
            baseM: Vec3,
            rotation: FlightQuat = FlightQuat.IDENTITY,
            visible: Boolean = true,
        ): PerchRig? {
            val model =
                runCatching { Entity.loadSuspend(CompanionSpec.PERCH_ASSET_PATH) }
                    .onFailure { Log.w(TAG_PERCH, "PERCH: 资产加载失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return null
            return runCatching {
                model.setName("CompanionPerchModel")
                val root = Entity().apply { setName("CompanionPerchRoot") }
                root.addChild(model)
                if (!visible) setSubtreeVisible(root, false)
                content.addRoomEntity(root)
                val rig = PerchRig(root)
                rig.moveTo(baseM, rotation)
                Log.i(TAG_PERCH, "PERCH: 已生成（杆顶 y=+${CompanionSpec.PERCH_TOP_LOCAL_M} m）")
                rig
            }
                .onFailure {
                    Log.w(TAG_PERCH, "PERCH: 装配失败 -> ${it.message}")
                    runCatching { model.destroy() }
                }
                .getOrNull()
        }
    }
}
