package com.spacetraveler.hud.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudRgb
import com.spacetraveler.hud.HudTransformWriter
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.toVector3

/**
 * HUD 里**只有颜色、没有贴图**的一块四边形（面板外侧的竖线、从竖线里冒出来的方形光效）。
 *
 * ## 为什么单独一类，而不复用 [HudPanelEntity]
 *
 * [HudPanelEntity] 的职责里有一半是"贴图的上传与换绑"（`upload` / `close` 的显存所有权），
 * 而竖线和光效**永远不带贴图**：它们的亮度就是材质基色。
 * 混进去之后，"这块面板有没有贴图"会变成一个到处要判的空状态。
 *
 * ## 为什么颜色写基色而不是贴图
 *
 * 材质是加法混合（见 `createHudMaterial`），且基色为白。不带贴图时像素颜色 = 基色，
 * 于是"变灰 / 变亮 / 变透明"都只是改一个 `Color4`：不需要第二套材质，也不需要重建网格。
 */
class HudSolidQuadEntity private constructor(
    /** 实体本身（可见性 / 变换由持有方通过它操作）。 */
    val entity: ModelEntity,
    private val material: UnlitMaterial,
) {

    /** 当前是否可见（避免每帧重复写 ECS）。 */
    var visible: Boolean = false
        private set

    /** 上一次写入的基色；`null` = 还没写过（避免每帧都调 `setBaseColor`）。 */
    private var lastColor: HudRgb? = null
    private val poseWriter = HudTransformWriter<TransformComponent>()

    /**
     * 写一次位姿与尺寸。
     *
     * @param pose 姿态（中心 + 正面 + 上方向；与面板同一套约定）
     * @param widthM 宽度（米）
     * @param heightM 高度（米）
     */
    fun applyPose(pose: HudPanelPose, widthM: Float, heightM: Float) {
        if (widthM <= 0f || heightM <= 0f) {
            poseWriter.invalidate()
            setVisible(false)
            return
        }
        val component = entity.components[TransformComponent::class.java]
        poseWriter.write(component, pose, widthM, heightM) { transform ->
            transform.setPosition(pose.centerM.toVector3())
            transform.setQuaternion(
                quatFromBasis(
                    xAxis = pose.rightAxis().toVector3(),
                    yAxis = pose.upAxis.toVector3(),
                    zAxis = pose.toEye.toVector3(),
                ),
            )
            transform.setScaleVector(Vector3(widthM, heightM, 1f))
        }
    }

    /**
     * 写颜色（线性 RGB，0..1）。与上次相同就不写。
     *
     * @param rgb 基色；亮度全部走这里（加法混合下"暗" = "不发光"）
     */
    fun setColor(rgb: HudRgb) {
        if (lastColor == rgb) return
        lastColor = rgb
        runCatching {
            material.setBaseColor(
                Color4(
                    rgb.red.coerceIn(0f, 1f),
                    rgb.green.coerceIn(0f, 1f),
                    rgb.blue.coerceIn(0f, 1f),
                    1f,
                ),
            )
        }
            .onFailure { Log.w(TAG_HUD_SOLID, "HUD: 纯色四边形颜色写入失败 -> ${it.message}") }
    }

    /**
     * 显示 / 隐藏。
     *
     * @param visible `true` = 显示
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        poseWriter.invalidate()
        this.visible = visible
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
            .onFailure { Log.w(TAG_HUD_SOLID, "HUD: 纯色四边形可见性写入失败 -> ${it.message}") }
    }

    /** 释放材质（网格是共享的，**不在这里关**；幂等）。 */
    fun close() {
        poseWriter.invalidate()
        runCatching { material.close() }
    }

    companion object {

        /**
         * 建一块纯色四边形并挂进场景。
         *
         * 初始基色是纯黑 + 不可见：加法混合下黑 = 不发光，第一帧不会被看见，
         * 免得它出现在 Stage 原点（玩家脚下）闪一下。
         *
         * @param content 场景内容容器
         * @param name 实体名（日志 / 调试用）
         * @return 句柄；网格或材质建不出来时返回 `null`（那一片装饰不画，不影响面板本体）
         */
        fun create(content: SpatialViewContent, name: String): HudSolidQuadEntity? {
            val mesh = unitHudQuadMesh() ?: return null
            return runCatching {
                    val material =
                        // 竖线 / 光效是 HUD 装饰：不测深度，房间网格与舱壁不该挡住它们
                        createHudMaterial(depthTest = false).apply {
                            // 不带贴图：像素颜色就是这个基色（加法混合，黑 = 不发光）
                            setBaseColor(Color4(0f, 0f, 0f, 1f))
                        }
                    val entity = ModelEntity(mesh = mesh, material = material).apply { setName(name) }
                    runCatching { entity.components[ModelComponent::class.java]?.isVisible = false }
                    content.addRoomEntity(entity)
                    Log.i(TAG_HUD_SOLID, "HUD: 纯色四边形已挂上（$name）")
                    HudSolidQuadEntity(entity, material)
                }
                .onFailure { Log.w(TAG_HUD_SOLID, "HUD: 纯色四边形创建失败（$name）-> ${it.message}") }
                .getOrNull()
        }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_HUD_SOLID = "SpaceTraveler"
