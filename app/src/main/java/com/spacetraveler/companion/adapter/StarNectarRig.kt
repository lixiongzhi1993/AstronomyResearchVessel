package com.spacetraveler.companion.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.companion.CompanionSpec
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_NECTAR = "SpaceTraveler"

/**
 * **天星花蜜的道具实体**（本包唯一负责这朵花的文件）。
 *
 * ## 实体结构
 *
 * ```
 * StarNectarRoot（容器：位置 = 花盆底面中心，不旋转、不缩放）
 *  └── 模型（GLB 整机：花瓣 / 花蕊 / 茎 / 花托是四个独立节点）
 * ```
 *
 * ## 为什么花瓣与花蕊要单独拿着
 *
 * 需求第 8 条要求"消耗完毕时花朵和花蕊消失"—— 这两件在资产里本来就是独立节点
 * （`FlowerPetals` / `FlowerCore`，见 `tools/asset/extract_companion_props.py`），
 * 所以抽干时只关这两个节点的可见性，茎与花托留着当"空杆"。
 *
 * ## 不缩放
 *
 * 缩放已经**烘焙进 GLB**（0.22 倍 + 底面对齐到 `y=0`）：运行期把实体放到吸附点即可，
 * 与 `HummingbirdRig` 同一条口径（不在适配层写 `DISPLAY_SCALE`）。
 */
class StarNectarRig private constructor(
    /** 容器：位置是"底面中心"（米，内容空间）。 */
    private val root: Entity,
    /** 花瓣节点（抽干时隐藏）；资产版本不同可能为 `null`。 */
    private val petals: Entity?,
    /** 花蕊节点（抽干时隐藏）；同上。 */
    private val core: Entity?,
) {

    /** 花盆底面中心（米，**内容空间**）；抓放与"是否放平"都用它。 */
    var baseM: Vec3 = Vec3.ZERO
        private set

    /** 当前是否开着花（花瓣 + 花蕊都可见）。 */
    var blooming: Boolean = true
        private set

    /** 花心位置（米，内容空间）：鸟吸食时的对位点。 */
    fun headM(): Vec3 = baseM + Vec3.UP * CompanionSpec.FLOWER_HEAD_LOCAL_M

    /**
     * 开花 / 凋谢（吃完切到凋谢）。
     *
     * 只切两个节点的 `ModelComponent.isVisible`：容器与茎 / 花托不动，
     * 所以"空杆留在桌上"是状态而不是另建实体。
     *
     * ## 产品路径只往"凋谢"走（2026-12-11 负责人确认当前状态符合要求）
     *
     * 抽干后"花瓣 + 花蕊消失、只剩茎与花托"已经在模拟器上验过：
     * 日志 `NECTAR: 花的状态=凋谢（只剩茎与花托）`，同机位 A/B 的画面差异全部落在花的
     * 那一小块（逐像素差 2.3%，掩码内均值从灰白 ~(59,55,59) 变成暗底 (24,10,6)）。
     *
     * 反向（`bird bloom on` 恢复）在模拟器上**只有组件读数恢复、画面不重绘** ——
     * 这是平台显隐的实现细节，产品路径不会走到（一朵花抽干后不会自己再开），
     * 所以不为此引入别的开关；调试后门的 `on` 只用来读组件状态。
     */
    fun setBlooming(blooming: Boolean) {
        if (this.blooming == blooming) return
        this.blooming = blooming
        setNodeVisible(petals, blooming)
        setNodeVisible(core, blooming)
        Log.i(TAG_NECTAR, "NECTAR: 花的状态=${if (blooming) "盛开" else "凋谢（只剩茎与花托）"}")
    }

    /** 挪到新的吸附点（抓放 / 重新摆位）。 */
    fun moveTo(baseM: Vec3) {
        this.baseM = baseM
        runCatching {
            root.components[TransformComponent::class.java]?.setPosition(baseM.toVector3())
        }.onFailure { Log.w(TAG_NECTAR, "NECTAR: 摆位失败 -> ${it.message}") }
    }

    /** 销毁实体（换一朵新花时先销毁旧的）。 */
    fun dispose() {
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_NECTAR, "NECTAR: 销毁失败 -> ${it.message}") }
    }

    companion object {

        /**
         * 在指定吸附点生成一朵花（**初始不可见之前不复用**：调用方保证先销毁旧的）。
         *
         * @param content 舱内场景容器
         * @param baseM 底面中心（米，内容空间；应由 `CompanionRoam.snapToNearestSurface` 给出）
         * @param yawRadians 朝向（弧度，绕 +Y）
         * @param resolveBaseM 模型返回后读取最新落点，返回 null 表示这次摆放已被撤销。
         * @return 装配好的实体；加载失败返回 `null`（舱内照常能玩，只是这朵花没出现）
         */
        suspend fun load(
            content: SpatialViewContent,
            baseM: Vec3,
            yawRadians: Float = 0f,
            resolveBaseM: () -> Vec3? = { baseM },
        ): StarNectarRig? {
            val model =
                runCatching { Entity.loadSuspend(CompanionSpec.FLOWER_ASSET_PATH) }
                    .onFailure { Log.w(TAG_NECTAR, "NECTAR: 资产加载失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return null
            val target = resolveBaseM()
            if (target == null) {
                runCatching { model.destroy() }
                    .onFailure { Log.w(TAG_NECTAR, "NECTAR: 回收撤销的模型失败", it) }
                Log.i(TAG_NECTAR, "NECTAR: 请求已撤销，未挂入场景")
                return null
            }
            return runCatching {
                model.setName("StarNectarModel")
                val root = Entity().apply { setName("StarNectarRoot") }
                root.addChild(model)
                content.addRoomEntity(root)
                val rig = StarNectarRig(root, model.findNode(NODE_PETALS), model.findNode(NODE_CORE))
                rig.moveTo(target)
                runCatching {
                    root.components[TransformComponent::class.java]?.setQuaternion(yawQuaternion(yawRadians))
                }
                Log.i(
                    TAG_NECTAR,
                    "NECTAR: 已生成 @ (${fmt(target)}) 花瓣节点=${rig.petals != null} 花蕊节点=${rig.core != null}",
                )
                rig
            }
                .onFailure {
                    Log.w(TAG_NECTAR, "NECTAR: 装配失败 -> ${it.message}")
                    runCatching { model.destroy() }
                }
                .getOrNull()
        }

        /** 花瓣节点名（资产里已重命名，见拆分脚本）。 */
        private const val NODE_PETALS = "FlowerPetals"

        /** 花蕊节点名。 */
        private const val NODE_CORE = "FlowerCore"
    }
}

/** 按名字找子实体；找不到返回 `null`（资产版本不同是正常情形）。 */
private fun Entity.findNode(name: String): Entity? = runCatching { findEntity(name) }.getOrNull()
/** 节点显隐（`null` 时是空操作）。
 *
 * 失败必须留痕：`runCatching` 静默吞掉时，`bird bloom` 会回报"凋谢"而画面上花瓣还在
 * （2026-12-11 实测踩到过一次），读数与画面就对不上了。
 */
private fun setNodeVisible(entity: Entity?, visible: Boolean) {
    if (entity == null) return
    runCatching {
        val component = entity.components[ModelComponent::class.java]
        if (component == null) {
            Log.w(TAG_NECTAR, "NECTAR: 节点 ${entity.getName()} 没有 ModelComponent，显隐设置无效")
            return@runCatching
        }
        component.isVisible = visible
        if (component.isVisible != visible) {
            Log.w(
                TAG_NECTAR,
                "NECTAR: 节点 ${entity.getName()} 显隐写入被忽略（想=$visible 实际=${component.isVisible}）",
            )
        }
    }.onFailure { Log.w(TAG_NECTAR, "NECTAR: 节点显隐设置失败 -> ${it.message}") }
}

/** 一行坐标读数（日志用，保留 2 位小数）。 */
private fun fmt(point: Vec3): String =
    String.format(java.util.Locale.US, "%.2f, %.2f, %.2f", point.x, point.y, point.z)

/** 绕 +Y 的偏航四元数（与 `HummingbirdRig` / `PerchRig` 同口径）。 */
private fun yawQuaternion(yawRadians: Float): com.pico.spatial.core.math.Quat {
    val half = yawRadians * 0.5f
    return com.pico.spatial.core.math.Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}
