package com.spacetraveler.avatar.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.avatar.AvatarLampGlow
import com.spacetraveler.math.HorizontalPoint

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_AVATAR_GLOW = "SpaceTraveler"

/**
 * 光池看不见时整棵子树挪到的高度（Stage Y，米）。
 *
 * 与 `HoloportIndicator` / 地表其它 rig 同一招：**不用 `ModelComponent.isVisible` 切换**，
 * 实测反复切 `isVisible` 后会不再恢复绘制（KB 06 §5 的已知坑）。
 */
private const val HIDDEN_Y_M = -60f

/**
 * 随身光的**贴地光池**（`avatar` 模块的适配层，唯一 import SDK 的地方）。
 *
 * ## 它画什么
 *
 * 以形象脚下为中心、半径 [AvatarLampGlow.RADIUS_M] 的环扇形，顶点色随半径平滑衰减，
 * `BlendingMode.ADD` + 不写深度：亮度叠加到地形上，不遮挡、不参与深度排序。
 *
 * ## 为什么不用平台点光源
 *
 * 见 [com.spacetraveler.avatar.AvatarLampGlow] 的类注释：地形是自写着色器图，
 * 不采样场景光源（模拟器 A/B 实测整帧差 0 像素）。本类只做"看得见的那一半"。
 *
 * ## 贴合地面
 *
 * 顶点 Y 由调用方给的高度查询逐点采样（`groundYAt`），并抬高
 * [AvatarLampGlow.GROUND_OFFSET_M]：平地上看不出区别，上坡时不会被地形咬掉半个圆。
 *
 * ## 写入纪律
 *
 * - 根实体位置每帧可写（廉价）；
 * - 顶点**只在**位移超过 [AvatarLampGlow.REBUILD_STEP_M] 或亮度变化超过
 *   [AvatarLampGlow.BRIGHTNESS_EPSILON] 时重建（`replaceWithMeshModel` 约 3 ms/百顶点）；
 * - 顶点数固定，所以复用同一个 [MeshResource]，不重建资源对象。
 */
class AvatarGroundGlow private constructor(
    /** 光池根（位置 = 光池中心；只要还活着就每帧写）。 */
    private val root: Entity,
    private val mesh: MeshResource,
    private val material: UnlitMaterial,
) {

    /** 当前是否在画（`false` = 挪到隐藏位）。 */
    var isVisible: Boolean = false
        private set

    /** 上次重建几何时的中心（米，Stage 水平面）；`null` = 还没建过。 */
    private var lastCenter: HorizontalPoint? = null

    /** 上次重建时用的最大增亮（0–1）。 */
    private var lastBrightness: Float = Float.NaN

    /**
     * 推进一帧。
     *
     * @param center 光池中心的水平位置（米，Stage）；通常是形象的落脚点
     * @param groundYAt 这一点的地面在 Stage 里的 Y（米）；返回 `null` = 解析不出地形（本帧隐藏）
     * @param brightness 最大增亮（0–1，见 [AvatarLampGlow.brightnessOf]）；`<= 0` = 关灯
     */
    fun tick(center: HorizontalPoint, groundYAt: (HorizontalPoint) -> Double?, brightness: Float) {
        if (brightness <= 0f) {
            hide()
            return
        }
        val centerY = groundYAt(center)
        if (centerY == null || !centerY.isFinite()) {
            hide()
            return
        }
        transformOf(root)?.setPosition(Vector3(center.xM.toFloat(), centerY.toFloat(), center.zM.toFloat()))
        val moved = lastCenter?.distanceTo(center) ?: Double.MAX_VALUE
        val brightnessChanged =
            !lastBrightness.isFinite() || kotlin.math.abs(brightness - lastBrightness) > AvatarLampGlow.BRIGHTNESS_EPSILON
        if (!isVisible || moved > AvatarLampGlow.REBUILD_STEP_M || brightnessChanged) {
            rebuild(center, centerY, brightness, groundYAt)
        }
        isVisible = true
    }

    /** 立刻隐藏（关灯 / 解析不到地形 / 释放前）。幂等。 */
    fun hide() {
        if (!isVisible) return
        transformOf(root)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
        isVisible = false
        lastCenter = null
        lastBrightness = Float.NaN
    }

    /** 释放：实体、材质、网格一起还回池子（GPU 资源不在应用堆上，KB C30）。 */
    fun close() {
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_AVATAR_GLOW, "AVATAR-GLOW: 光池实体销毁失败 -> ${it.message}") }
        runCatching { material.close() }
            .onFailure { Log.w(TAG_AVATAR_GLOW, "AVATAR-GLOW: 光池材质释放失败 -> ${it.message}") }
        runCatching { mesh.close() }
            .onFailure { Log.w(TAG_AVATAR_GLOW, "AVATAR-GLOW: 光池网格释放失败 -> ${it.message}") }
        isVisible = false
    }

    /**
     * 按当前位置与地面高度重建顶点色 / 顶点 Y。
     *
     * 顶点在**根实体的局部系**里：XZ 是相对中心的偏移，Y 是"该点的地面 − 中心地面 + 抬高量"。
     */
    private fun rebuild(
        center: HorizontalPoint,
        centerY: Double,
        brightness: Float,
        groundYAt: (HorizontalPoint) -> Double?,
    ) {
        val samples = AvatarLampGlow.samples()
        val positions = ArrayList<Vector3>(samples.size)
        val normals = ArrayList<Vector3>(samples.size)
        val colors = ArrayList<Color4>(samples.size)
        val tint = AvatarLampGlow.TINT
        for (sample in samples) {
            val point = HorizontalPoint(center.xM + sample.offsetXM, center.zM + sample.offsetZM)
            // 采样失败（超出高度场 / 退化方向）就退回中心地面：宁可平一点，也不要整块消失
            val groundY = groundYAt(point)?.takeIf { it.isFinite() } ?: centerY
            val localY = (groundY - centerY).toFloat() + AvatarLampGlow.GROUND_OFFSET_M
            positions.add(Vector3(sample.offsetXM, localY, sample.offsetZM))
            // Unlit 不读法线；给一个朝上的占位值，保持 MeshModel 的三组数组齐长
            normals.add(Vector3.UP)
            val weight = sample.brightness * brightness
            colors.add(Color4(tint.red * weight, tint.green * weight, tint.blue * weight, 1f))
        }
        val model =
            MeshModel(
                positions = positions,
                triangleIndices = AvatarLampGlow.indices().toMutableList(),
                normals = normals,
                colors = colors,
            )
        runCatching {
                mesh.replaceWithMeshModel(
                    model,
                    BoundingBox(
                        Vector3.ZERO,
                        Vector3(
                            AvatarLampGlow.RADIUS_M,
                            AvatarLampGlow.RADIUS_M,
                            AvatarLampGlow.RADIUS_M,
                        ),
                    ),
                )
            }
            .onFailure { Log.w(TAG_AVATAR_GLOW, "AVATAR-GLOW: 光池顶点重建失败 -> ${it.message}") }
        lastCenter = center
        lastBrightness = brightness
    }

    companion object {

        /**
         * 建光池并挂进场景。
         *
         * 失败只降级（脚下没有光池，其它照常）：比"没有形象"轻得多。
         *
         * @param content 地表场景的内容容器
         * @return 建好时返回 rig；平台拒绝建网格 / 材质时返回 `null`
         */
        fun create(content: SpatialViewContent): AvatarGroundGlow? {
            val mesh = buildPlaceholderMesh() ?: return null
            val material =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(Color4.WHITE)
                    // 光池是贴地薄片，从任何角度看都该在
                    setCullingMode(MaterialCullingMode.NONE)
                    // 它是"光"：不写深度，也不被后续绘制遮挡
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val root =
                Entity().apply {
                    setName("AvatarGroundGlow")
                    transformOf(this)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
                }
            val model =
                ModelEntity(mesh = mesh, material = material).apply {
                    setName("AvatarGroundGlowDisc")
                    transformOf(this)?.setPosition(Vector3.ZERO)
                }
            root.addChild(model)
            content.addEntity(root)
            Log.i(
                TAG_AVATAR_GLOW,
                "AVATAR-GLOW: 随身光池已建 半径=${AvatarLampGlow.RADIUS_M}m " +
                    "环=${AvatarLampGlow.RINGS}×${AvatarLampGlow.SEGMENTS}段 增亮上限=" +
                    "${"%.2f".format(AvatarLampGlow.GLOW_GAIN)}（加法混合、不写深度）",
            )
            return AvatarGroundGlow(root = root, mesh = mesh, material = material)
        }

        /**
         * 初始网格：顶点数与 [AvatarLampGlow.samples] 一致、亮度全 0。
         *
         * 为什么一开始就建满顶点：`replaceWithMeshModel` 要求顶点数固定；
         * 而且第一次 `tick` 会立刻把亮度写进去，不需要"从退化三角形长出来"。
         */
        private fun buildPlaceholderMesh(): MeshResource? {
            val samples = AvatarLampGlow.samples()
            val positions = ArrayList<Vector3>(samples.size)
            val normals = ArrayList<Vector3>(samples.size)
            val colors = ArrayList<Color4>(samples.size)
            for (sample in samples) {
                positions.add(Vector3(sample.offsetXM, AvatarLampGlow.GROUND_OFFSET_M, sample.offsetZM))
                normals.add(Vector3.UP)
                colors.add(Color4(0f, 0f, 0f, 1f))
            }
            val model =
                MeshModel(
                    positions = positions,
                    triangleIndices = AvatarLampGlow.indices().toMutableList(),
                    normals = normals,
                    colors = colors,
                )
            return runCatching {
                    MeshResource.createWithMeshModel(
                        model,
                        BoundingBox(
                            Vector3.ZERO,
                            Vector3(
                                AvatarLampGlow.RADIUS_M,
                                AvatarLampGlow.RADIUS_M,
                                AvatarLampGlow.RADIUS_M,
                            ),
                        ),
                        "AvatarGroundGlowDisc",
                    )
                }
                .onFailure { Log.w(TAG_AVATAR_GLOW, "AVATAR-GLOW: 光池网格创建失败 -> ${it.message}") }
                .getOrNull()
        }
    }
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]
