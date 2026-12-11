package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.surface.LimbHaloGeometry
import com.spacetraveler.surface.gpu.PaletteColor

/**
 * **体心临边光晕**（A 层）的实体与资源：一颗天体的那一圈大气，挂在 `terrainRoot` 下。
 *
 * ## 它补的是"T3 里这颗天体没有大气"（BUG-0360 的一半）
 *
 * 眼心天穹（`space.showSkyDome`）只在眼还**在大气里**时成立。曲壳带入口到 100 km
 * 之间（地球 985 km → 100 km，火星 524 km → 100 km）玩家已经在大气之上：
 * 此时正确的画面是"行星剪影外面有一圈发光的空气"，而旧实现是**什么都没有** ——
 * 一颗硬边球，与真空的月球看不出区别。这段正是"天体靠近的过程"里最长的一段。
 *
 * ## 为什么复用 T2 圆面的贴图与径向分布
 *
 * 光晕的形状与亮度分布**只有径向一维**（`limbHaloGlow`），而且 T2 圆面外圈已经把它
 * 烘成一张 256² 的环图。T3 用**同一张图、同一个外扩比（[LimbHaloGeometry.RADIUS_RATIO]）**
 * 之后，`T2 圆面 → T3 真球` 换层时那一圈**逐像素连续**，不会出现"光晕忽然变粗/变细"。
 * 这比"再写一份体积散射"便宜得多，也符合 `gpu-dual-path.mdc`（模拟器上不许新增着色器回合）。
 *
 * ## 摆位为什么写在体固定系米里
 *
 * 与 [TerrainShellLayer] 同一条理由：`terrainRoot` 已经承担「锚点 + 体固定系旋转 +
 * 远带压缩 `1/k`」三件事。这里只写三样：球心（`−anchor × R`）、四边形尺寸
 * （[LimbHaloGeometry] 算出的真实米）、朝向（法线 = `+anchor`，即指向眼睛）。
 *
 * 少了 `1/k` 会怎样：光晕留在"未压缩空间"而地形被压缩 ⇒ 400 km 高度上它会缩成
 * 一小圈套在行星里面（屏幕上看起来是"球里有个环"）。
 *
 * ## 生命周期
 *
 * 一张四边形 + 一张贴图 + 一个材质，**全场只建一次**（与天体无关，换天体不用重建）。
 * 显隐走 `ModelComponent.isVisible`：这一件是加法装饰，没有"挪到视野外"的必要
 * （它每帧都在被摆位，不像圆面有停放位）。
 */
internal class TerrainLimbHaloLayer(private val parent: Entity) {

    /** 四边形实体（`null` = 还没建 / 建失败）。 */
    private var entity: Entity? = null

    /** 四边形网格（±0.5 单位四边形，靠缩放成真实尺寸）。 */
    private var mesh: MeshResource? = null

    /** 加法材质（白环贴图 × 大气色）。 */
    private var material: UnlitMaterial? = null

    /** 圆环贴图（白环 + 黑底；黑在加法下等于"没有"）。 */
    private var texture: TextureResource? = null

    /** 本帧是否应当可见。 */
    private var visible: Boolean = false

    /** 当前基色（大气色 × 增益 × 强度）；用于跳过重复写材质。 */
    private var tint: Color4 = Color4(0f, 0f, 0f, 1f)

    /** 上一次写进变换的尺寸（米）；变化小于 1e-3 相对量就跳过写 ECS。 */
    private var lastHalfExtentM: Float = 0f

    /** 是否已建好（三件资源 + 实体都在）。 */
    val isReady: Boolean get() = entity != null

    /**
     * 建出实体（幂等；建过一次之后换天体不再重建）。
     *
     * @return `true` = 可用
     */
    fun ensure(): Boolean {
        if (entity != null) return true
        val builtMesh =
            runCatching {
                MeshResource.createWithMeshModel(
                    createHaloQuadMeshModel(),
                    // 包围盒纪律（BUG-0164）：几何对称在原点，盒心必须是 `Vector3.ZERO`
                    BoundingBox(
                        Vector3.ZERO,
                        Vector3(HALO_QUAD_BOUNDING_EXTENT, HALO_QUAD_BOUNDING_EXTENT, 0.01f),
                    ),
                    "TerrainLimbHalo",
                )
            }.onFailure {
                Log.w(TAG, "T3-LIMB: 四边形网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull() ?: return false
        val builtBitmap =
            runCatching { buildHaloRingBitmap(PLANET_HALO_TEXTURE_PX) }
                .onFailure { Log.w(TAG, "T3-LIMB: 圆环位图光栅化失败 -> ${it.message}") }
                .getOrNull()
        if (builtBitmap == null) {
            runCatching { builtMesh.close() }
            return false
        }
        val builtTexture =
            runCatching { TextureResource.create(builtBitmap) }
                .onFailure { Log.w(TAG, "T3-LIMB: 圆环贴图上传失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        builtBitmap.recycle()
        if (builtTexture == null) {
            runCatching { builtMesh.close() }
            return false
        }
        val builtMaterial =
            runCatching {
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(tint)
                    setBaseColorTexture(builtTexture)
                    // 加法层不写深度（会挡住同方向的星空），但要测深度：
                    // 被自己的地形挡住的半边必须不画，否则近地面会出现"整片地面发亮"。
                    setDepthWrite(false)
                    setDepthTest(true)
                    setCullingMode(MaterialCullingMode.NONE)
                    // 与 HUD / 圆面光晕同一条依据（KB C56）：开色调映射会压掉大气色
                    setApplyToneMapping(false)
                }
            }.onFailure {
                Log.w(TAG, "T3-LIMB: 加法材质建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        if (builtMaterial == null) {
            runCatching { builtMesh.close() }
            runCatching { builtTexture.close() }
            return false
        }
        val created =
            runCatching { ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName("TerrainLimbHalo") } }
                .onFailure { Log.w(TAG, "T3-LIMB: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (created == null) {
            runCatching { builtMesh.close() }
            runCatching { builtTexture.close() }
            runCatching { builtMaterial.close() }
            return false
        }
        created.components[ModelComponent::class.java]?.isVisible = false
        val attached =
            runCatching { parent.addChild(created) }
                .onFailure { Log.w(TAG, "T3-LIMB: 挂进 terrainRoot 失败 -> ${it.message}") }
                .isSuccess
        if (!attached) {
            runCatching { builtMesh.close() }
            runCatching { builtTexture.close() }
            runCatching { builtMaterial.close() }
            return false
        }
        entity = created
        mesh = builtMesh
        material = builtMaterial
        texture = builtTexture
        Log.i(TAG, "T3-LIMB: 体心临边光晕已建件 贴图=${PLANET_HALO_TEXTURE_PX}² 外径比=${LimbHaloGeometry.RADIUS_RATIO}")
        return true
    }

    /**
     * 按本帧的天体与眼位摆位（体固定系，米）。
     *
     * @param anchorDirection 脚点方向（体固定系，径向向外，单位向量）= 球心 → 眼的方向
     * @param bodyRadiusM 天体半径（米）
     * @param eyeAboveGroundM 眼离脚下接触面的高度（米）
     * @param hazeColor 临边大气色（线性光，满白昼值；与 T2 圆面 `hazeColor` 同源）
     * @param strength01 本帧强度（0–1，见 [com.spacetraveler.surface.AtmosphereLayerFade]）
     */
    fun place(
        anchorDirection: DoubleVec3,
        bodyRadiusM: Double,
        eyeAboveGroundM: Double,
        hazeColor: PaletteColor,
        strength01: Float,
    ) {
        if (strength01 <= 0f) {
            setVisible(false)
            return
        }
        if (entity == null && !ensure()) return
        val halo = entity
        val transform = halo?.components[TransformComponent::class.java] ?: return
        val halfExtentM =
            LimbHaloGeometry.quadHalfExtentM(bodyRadiusM, bodyRadiusM + eyeAboveGroundM).toFloat()
        if (!(halfExtentM > 0f)) {
            setVisible(false)
            return
        }
        val nextTint =
            Color4(
                (hazeColor.red * PLANET_HALO_GAIN * strength01).toFloat(),
                (hazeColor.green * PLANET_HALO_GAIN * strength01).toFloat(),
                (hazeColor.blue * PLANET_HALO_GAIN * strength01).toFloat(),
                1f,
            )
        if (nextTint != tint) {
            tint = nextTint
            runCatching { material?.setBaseColor(nextTint) }
                .onFailure { Log.w(TAG, "T3-LIMB: 写基色失败 -> ${it.message}") }
        }
        runCatching {
            // 球心：沿 −anchor 退一个半径
            transform.setPosition(
                Vector3(
                    (-anchorDirection.x * bodyRadiusM).toFloat(),
                    (-anchorDirection.y * bodyRadiusM).toFloat(),
                    (-anchorDirection.z * bodyRadiusM).toFloat(),
                ),
            )
            // 尺寸：平面贴图的外径 = 剪影平面半径 × 1.16（见 [LimbHaloGeometry]）
            val sizeDelta = halfExtentM - lastHalfExtentM
            if (lastHalfExtentM == 0f ||
                sizeDelta > lastHalfExtentM * 1e-3f ||
                sizeDelta < -lastHalfExtentM * 1e-3f
            ) {
                lastHalfExtentM = halfExtentM
                transform.setScaleVector(Vector3(halfExtentM * 2f, halfExtentM * 2f, 1f))
            }
            // 朝向：局部 +Z（四边形朝外法线）指向**眼睛** = +anchor。
            // 贴图绕法线旋转对称 ⇒ 另外两轴取任意正交补都等价（与圆面的取法同一套，
            // 见 `PlanetSurfaceShaderSurface` 的 `discFlatRadiusM`：退化时把 hint 换 +X）。
            val normal =
                Vector3(
                    anchorDirection.x.toFloat(),
                    anchorDirection.y.toFloat(),
                    anchorDirection.z.toFloat(),
                )
            val hint =
                if (normal.y > DISC_UP_HINT_LIMIT || normal.y < -DISC_UP_HINT_LIMIT) {
                    Vector3(1f, 0f, 0f)
                } else {
                    Vector3(0f, 1f, 0f)
                }
            val right = Vector3.cross(hint, normal).normalize()
            val up = Vector3.cross(normal, right).normalize()
            transform.setQuaternion(quatFromBasis(right, up, normal))
        }.onFailure { Log.w(TAG, "T3-LIMB: 写变换失败 -> ${it.message}") }
        setVisible(true)
    }

    /** 显隐（幂等；只在状态真的变化时写 ECS）。 */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        entity?.components[ModelComponent::class.java]?.isVisible = visible
    }

    /** 一行读数（`SURFACE-LAYERS` 用）。 */
    fun describe(): String =
        when {
            !isReady -> "晕=未建"
            visible -> "晕=可见"
            else -> "晕=收起"
        }

    /** 关闭资源并摘实体（幂等）。 */
    fun release() {
        entity?.let { halo ->
            runCatching { parent.removeChild(halo) }
                .onFailure { Log.w(TAG, "T3-LIMB: 摘除光晕实体失败 -> ${it.message}") }
        }
        entity = null
        runCatching { mesh?.close() }
            .onFailure { Log.w(TAG, "T3-LIMB: 关闭网格失败 -> ${it.message}") }
        mesh = null
        runCatching { material?.close() }
            .onFailure { Log.w(TAG, "T3-LIMB: 关闭材质失败 -> ${it.message}") }
        material = null
        runCatching { texture?.close() }
            .onFailure { Log.w(TAG, "T3-LIMB: 关闭贴图失败 -> ${it.message}") }
        texture = null
        lastHalfExtentM = 0f
        visible = false
    }

    private companion object {
        /** 日志标签（与全项目一致）。 */
        const val TAG = "SpaceTraveler"

        /** 单位四边形 ±0.5：包围盒半边长与 `createHaloQuadMeshModel` 一致。 */
        const val HALO_QUAD_BOUNDING_EXTENT = 0.5f

        /**
         * 辅助轴的退化阈值：|法线·+Y| 大于它时改用 +X。
         *
         * 与 `PlanetSurfaceShaderSurface.DISC_UP_HINT_LIMIT`（0.99 = 约 8°）同一个数：
         * 两处都在求"法线到眼睛"的平面基，取法必须一致，否则同一帧圆面与光晕会差一个滚转。
         */
        const val DISC_UP_HINT_LIMIT = 0.99f
    }
}
