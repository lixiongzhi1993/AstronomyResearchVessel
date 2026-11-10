package com.spacetraveler.hud.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelSpec
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.toVector3

/**
 * 场景里的**一块 HUD 面板**（一块加法混合的四边形 + 一张随时可换的贴图）。
 *
 * ## 三层职责的边界
 *
 * - 摆位算在 `hud/HudPanelSpec`（纯函数，可单测）；
 * - 文字画在 `hud/HudPanelRasterizer`（Android Canvas，不碰 SDK）；
 * - **本类只做**：建实体、把位图上传成贴图、写 Transform。
 *
 * ## 贴图所有权（必须遵守，否则显存泄漏）
 *
 * 每次 [upload] 都会新注册一张贴图。正确顺序是"先绑新的、再关旧的"，
 * 写反了会让正在被材质引用的贴图被释放（画面变白 / 变黑，日志里看不出原因）；
 * 漏了 `close` 会一路吃满空间渲染池（KB C30，池子在系统服务里，GC 管不到）。
 * 这两件事本类各只做一次，调用点不需要再操心。
 */
class HudPanelEntity private constructor(
    /** 实体本身：子节点 / 可见性 / 变换都由持有方通过它操作。 */
    val entity: ModelEntity,
    private val material: UnlitMaterial,
) {

    /** 当前绑在材质上的贴图；`null` = 还没有任何一帧上传成功。 */
    private var texture: TextureResource? = null

    /** 是否已经打过一次上传失败警告（失败会持续发生，不能每帧刷日志）。 */
    private var warnedOnUpload = false

    /** 面板当前是否可见（由持有方决定，本类只记状态避免重复写 ECS）。 */
    var visible: Boolean = true
        private set

    /** 当前绑定贴图的像素尺寸（日志用；`null` = 还没绑过）。 */
    var textureSize: String? = null
        private set

    /**
     * 上传一张新贴图并换绑。
     *
     * @param bitmap 光栅化结果；**函数返回后一定被回收**，调用方不要再使用
     * @return 是否成功；失败时保留上一张贴图（面板停在上一帧，仍能读）
     */
    fun upload(bitmap: Bitmap): Boolean {
        val widthPx = bitmap.width
        val heightPx = bitmap.height
        val created =
            try {
                TextureResource.create(bitmap)
            } catch (error: Throwable) {
                if (!warnedOnUpload) {
                    warnedOnUpload = true
                    Log.w(TAG_HUD_PANEL, "HUD: 面板贴图上传失败（保留上一帧）-> ${error.message}")
                }
                null
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            } ?: return false
        val previous = texture
        texture = created
        textureSize = "${widthPx}x${heightPx}"
        material.setBaseColorTexture(created)
        // 顺序不能反：先换绑，再关旧图
        previous?.let { runCatching { it.close() } }
        return true
    }

    /**
     * 写一次位姿与尺寸。
     *
     * @param pose 面板姿态（中心 + 正对眼睛 + 上方向）
     * @param widthM 面板宽度（米）；滑进竖线的过程中会小于完整宽度
     * @param heightM 面板高度（米）
     * @param offsetAlongRightM 沿面板右方向再挪多远（米）。面板不是"原地变窄"而是
     *   "贴着竖线滑出去"，所以可见四边形要跟着移动（见 `hudPanelCrop`）
     */
    fun applyPose(pose: HudPanelPose, widthM: Float, heightM: Float, offsetAlongRightM: Float = 0f) {
        val transform = entity.components[TransformComponent::class.java] ?: return
        val right = pose.rightAxis()
        transform.setPosition((pose.centerM + right * offsetAlongRightM).toVector3())
        transform.setQuaternion(
            quatFromBasis(
                xAxis = right.toVector3(),
                yAxis = pose.upAxis.toVector3(),
                zAxis = pose.toEye.toVector3(),
            ),
        )
        transform.setScaleVector(Vector3(widthM, heightM, 1f))
    }

    /**
     * 显示 / 隐藏面板。
     *
     * 隐藏时**只改可见性、不摘实体**：摘掉再挂上会让平台重新走一遍渲染资源绑定，
     * 而收起 / 展开是玩家会反复触发的操作。
     *
     * @param visible `true` = 显示
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
            .onFailure { Log.w(TAG_HUD_PANEL, "HUD: 面板可见性写入失败 -> ${it.message}") }
    }

    /** 释放贴图与材质（舞台拆掉时调用；**幂等**）。 */
    fun close() {
        texture?.let { runCatching { it.close() } }
        texture = null
        runCatching { material.close() }
    }

    companion object {

        /**
         * 建一块 HUD 四边形并挂进场景。
         *
         * 尺寸由调用方给（展开态是 45×40 cm、收起态图标是 6 cm 见方），
         * 网格是共享的 1×1 四边形，尺寸只体现在 Transform 的缩放上。
         *
         * @param content 场景内容容器
         * @param name 实体名（日志 / 调试用）
         * @param widthM 初始宽度（米）
         * @param heightM 初始高度（米）
         * @param mesh 要用的网格；`null` = 共享的单位四边形。
         *   四块面板要传"露出窗口"网格（`HudDeckCropMesh.meshOf`），否则滑进竖线时会整块压扁
         * @return 面板句柄；网格或材质建不出来时返回 `null`（HUD 整层不显示，不影响飞行）
         */
        fun create(
            content: SpatialViewContent,
            name: String,
            widthM: Float = HudPanelSpec.widthMeters(),
            heightM: Float = HudPanelSpec.heightMeters(),
            mesh: MeshResource? = null,
        ): HudPanelEntity? {
            val quadMesh = mesh ?: unitHudQuadMesh() ?: return null
            return runCatching {
                    val material = createHudMaterial()
                    val entity = ModelEntity(mesh = quadMesh, material = material).apply { setName(name) }
                    entity.components[TransformComponent::class.java]?.setScaleVector(
                        Vector3(widthM, heightM, 1f),
                    )
                    content.addEntity(entity)
                    Log.i(
                        TAG_HUD_PANEL,
                        "HUD: 四边形已挂上 $name 尺寸=" +
                            "${"%.2f".format(widthM * 100f)}x${"%.2f".format(heightM * 100f)}cm " +
                            "（姿态与可见性由调用方每帧写）",
                    )
                    HudPanelEntity(entity, material)
                }
                .onFailure { Log.w(TAG_HUD_PANEL, "HUD: 四边形创建失败（$name）-> ${it.message}") }
                .getOrNull()
        }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_HUD_PANEL = "SpaceTraveler"
