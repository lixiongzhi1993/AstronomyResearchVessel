package com.spacetraveler.avatar.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.avatar.AvatarLamp

/**
 * 形象的**随身隐形光源**（唯一 import `PointLightComponent` 的地方）。
 *
 * ## 实体结构
 *
 * ```
 * Avatar（容器：位置 = 脚下、缩放恒 1）
 * ├── AvatarModel（GLB，缩放 = DISPLAY_SCALE）
 * └── AvatarLamp（无网格，只有 Transform + PointLight）
 * ```
 *
 * 挂在容器下而不是 GLB 下：GLB 那一层带 3.2× 身高缩放，把灯挂上去会被二次放大，
 * 位置也会跟着骨骼/动画漂。容器恒 `scale = 1`，局部 Y 就是世界米。
 *
 * ## 为什么"隐藏形象"不会关灯
 *
 * `AvatarRigEntity.setVisible` 只写 `ModelComponent.isVisible`，而本实体**没有**
 * `ModelComponent`。所以第一人称（身体整体隐藏）时灯照常亮：
 * 玩家要的正是"我看不见自己，但四周被照亮"。这不是漏写显隐，是有意的。
 *
 * ## 与全局环境光的分工
 *
 * - 环境光（`SurfaceAmbientRig`）：整个上半球的天空辐照 + 下半球地面反弹，**与玩家位置无关**；
 * - 本灯：只照玩家附近。抬环境光会"整船一起变亮"，抬本灯才有"走过去才亮"的空间感。
 *   2026-11-24 用户要求把前者降下来、后者加上来（见修改报告）。
 *
 * ## 平台事实与档位
 *
 * `PointLightComponent(color, intensity, attenuationRadius)` 的构造器与三个字段
 * 已经 `javap` 核对（BOM 6.2.8，`com.pico.spatial.core.ecs.PointLightComponent`）；
 * **强度量纲没有文档**，所以默认值只能靠模拟器扫值 —— 档位：`模拟器已验证`（见修改报告）。
 */
class AvatarLampRig private constructor(
    /** 灯实体（容器 root 的子节点；销毁随 root 一起，也可先单独关）。 */
    private val entity: Entity,
    /** 平台光源组件；`null` = 平台没给（实体没建成），本 rig 降级为"没有灯"。 */
    private val light: PointLightComponent?,
) {

    /** 调试图层 / 产品开关：`false` = 强度写 0（不是删组件，重新打开不必重建）。 */
    var enabled: Boolean = true
        private set

    /** 当前写入的强度（原生量纲）；`0` = 关灯。 */
    var intensity: Float = AvatarLamp.DEFAULT_INTENSITY
        private set

    /** 是否真的挂上了平台组件（`false` = 降级，`avatar status` 会写"未接入"）。 */
    val isAttached: Boolean get() = light != null

    /**
     * 按当前开关 / 强度写一次平台组件。
     *
     * 只在值**实质变化**时写：点光源是逐帧求值的，每帧无脑 `setIntensity`
     * 会让平台反复同步到原生侧（与本项目其它 rig 同一条节流纪律）。
     */
    fun apply() {
        val target = if (enabled) AvatarLamp.clampIntensity(intensity) else AvatarLamp.MIN_INTENSITY
        if (!target.isFinite()) return
        if (kotlin.math.abs(target - appliedIntensity) <= INTENSITY_EPSILON) return
        val component = light ?: return
        runCatching { component.intensity = target }
            .onFailure { Log.w(TAG_AVATAR_LAMP, "AVATAR-LAMP: 强度写入失败 -> ${it.message}") }
            .onSuccess { appliedIntensity = target }
    }

    /**
     * 开关。
     *
     * @param value `true` = 按 [intensity] 点亮；`false` = 强度写 0
     */
    fun setEnabled(value: Boolean) {
        enabled = value
        apply()
    }

    /**
     * 改强度（原生量纲，会被 [AvatarLamp.clampIntensity] 夹取）。
     *
     * @param value 期望强度；非有限值按 0
     */
    fun setIntensity(value: Float) {
        intensity = AvatarLamp.clampIntensity(value)
        apply()
    }

    /** 一行读数（`avatar status` 用）：开关 / 强度 / 半径 / 位置高度。 */
    fun describe(): String =
        if (!isAttached) {
            "未接入"
        } else {
            "开关=${if (enabled) "on" else "off"} 强度=${"%.1f".format(if (enabled) intensity else 0f)} " +
                "半径=${"%.1f".format(AvatarLamp.ATTENUATION_RADIUS_M)}m " +
                "高度=${"%.2f".format(AvatarLamp.HEIGHT_M)}m"
        }

    /** 释放灯实体（幂等）。必须在容器 `destroy()` 之前调，避免二次释放。 */
    fun close() {
        runCatching { entity.destroy() }
            .onFailure { Log.w(TAG_AVATAR_LAMP, "AVATAR-LAMP: 灯实体销毁失败 -> ${it.message}") }
    }

    /** 上一次真正写进组件的强度；`NaN` = 还没写过。 */
    private var appliedIntensity: Float = Float.NaN

    companion object {

        /**
         * 在形象容器下建一盏灯。
         *
         * 失败只降级（没有随身光，画面退回"只有环境光"），不抛给形象装配流程 ——
         * 看不到自己的灯比看不到自己的形象轻得多。
         *
         * @param parent 形象容器（`scale` 必须是 1，见类注释）
         * @return 装配好的 rig；实体 / 组件建不出来时返回 `null`
         */
        fun attach(parent: Entity): AvatarLampRig? =
            runCatching {
                val lamp = Entity().apply { setName("AvatarLamp") }
                parent.addChild(lamp)
                val transform = lamp.components[TransformComponent::class.java]
                transform?.setPosition(Vector3(0f, AvatarLamp.HEIGHT_M, 0f))
                val color = AvatarLamp.COLOR
                val component =
                    PointLightComponent(
                        Color4(color.red, color.green, color.blue, 1f),
                        AvatarLamp.DEFAULT_INTENSITY,
                        AvatarLamp.ATTENUATION_RADIUS_M,
                    )
                lamp.components.set(component)
                Log.i(
                    TAG_AVATAR_LAMP,
                    "AVATAR-LAMP: 随身光已挂 强度=${AvatarLamp.DEFAULT_INTENSITY} " +
                        "半径=${AvatarLamp.ATTENUATION_RADIUS_M}m 高度=${AvatarLamp.HEIGHT_M}m " +
                        "色=(${"%.2f".format(color.red)}, ${"%.2f".format(color.green)}, " +
                        "${"%.2f".format(color.blue)})",
                )
                AvatarLampRig(entity = lamp, light = component)
            }
                .onFailure { Log.w(TAG_AVATAR_LAMP, "AVATAR-LAMP: 随身光挂不上（降级为无灯）-> ${it.message}") }
                .getOrNull()
    }
}

/** 日志标签（与项目其它模块同一串）。 */
private const val TAG_AVATAR_LAMP = "SpaceTraveler"

/**
 * 强度比较容差（原生量纲）。
 *
 * 0.01：远大于 float 往返误差，又远小于扫值的档距（5 / 25 / 100 / 400），
 * 所以不会因为一次浮点往返就每帧重写组件。
 */
private const val INTENSITY_EPSILON = 0.01f
