package com.spacetraveler.companion.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.companion.CompanionSpec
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
 * CompanionPerchRoot（容器：位置 = 杆底座中心，绕 +Y 偏航）
 *  └── 模型（GLB：单节点 `PerchBar`，底面烘焙在 y=0）
 * ```
 *
 * ## 栖位怎么算
 *
 * 鸟的根节点在脚底，杆顶在局部 `y = 0.065`（[CompanionSpec.PERCH_TOP_LOCAL_M]，拆分脚本
 * 实测的包围盒）。所以栖位 = 杆底座 + 上方向 × 0.065。箱体是水平的，不随偏航变化。
 *
 * ## 还没做的
 *
 * 设计 §2.5 要的是"玩家自锁定抓握摆放 + 栖位相对姿态从 `prop_perch` 骨骼反解"。
 * 本轮只做**自动放置**（召唤时放到眼前地面）与调试挪位；抓握接
 * `CabinFurnitureGrab` 是下一阶段的事，`PerchRig` 已经把"世界栖位"收成一个方法，
 * 那一步只需要在抓握落定时调 [moveTo]。
 */
class PerchRig private constructor(private val root: Entity) {

    /** 杆底座中心（米，内容空间）。 */
    var baseM: Vec3 = Vec3.ZERO
        private set

    /**
     * 杆的偏航（弧度，绕 +Y）。
     *
     * 只有抓握壳需要它：杆转了 90° 之后，长边横在 X 上，"贴住杆身"与"贴住杆端"
     * 是两处不同的空间（见 `CompanionPropShapes.perchShell`）。
     */
    var yawRadians: Float = 0f
        private set

    /** 鸟该站的栖位（米，内容空间）：杆顶中心。 */
    fun perchPointM(): Vec3 = baseM + Vec3.UP * CompanionSpec.PERCH_TOP_LOCAL_M

    /** 挪到新的位置（抓放落定 / 调试挪位）。 */
    fun moveTo(baseM: Vec3, yawRadians: Float = 0f) {
        this.baseM = baseM
        this.yawRadians = yawRadians
        runCatching {
            root.components[TransformComponent::class.java]?.apply {
                setPosition(baseM.toVector3())
                setQuaternion(yawQuaternion(yawRadians))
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
         * @param yawRadians 朝向（弧度）
         * @return 装配好的实体；加载失败返回 `null`
         */
        suspend fun load(content: SpatialViewContent, baseM: Vec3, yawRadians: Float = 0f): PerchRig? {
            val model =
                runCatching { Entity.loadSuspend(CompanionSpec.PERCH_ASSET_PATH) }
                    .onFailure { Log.w(TAG_PERCH, "PERCH: 资产加载失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return null
            return runCatching {
                model.setName("CompanionPerchModel")
                val root = Entity().apply { setName("CompanionPerchRoot") }
                root.addChild(model)
                content.addEntity(root)
                val rig = PerchRig(root)
                rig.moveTo(baseM, yawRadians)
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

/** 绕 +Y 的偏航四元数（与 `HummingbirdRig` 同口径）。 */
private fun yawQuaternion(yawRadians: Float): com.pico.spatial.core.math.Quat {
    val half = yawRadians * 0.5f
    return com.pico.spatial.core.math.Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}
