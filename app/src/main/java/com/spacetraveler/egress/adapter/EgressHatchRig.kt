package com.spacetraveler.egress.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.egress.PortalPlacement
import com.spacetraveler.egress.PortalSpot

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_EGRESS_HATCH = "SpaceTraveler"

/**
 * 舱内**圆形出舱盖**的实体（2026-12-06 从立式矩形门退回旧圆形方案）。
 *
 * ## 形态
 *
 * 三层贴地同心圆，口径来自 `design/egress.md` §3.1：
 *
 * | 层 | 半径 | 材质 |
 * | --- | --- | --- |
 * | 白瓷边框 | 0.475…0.600 m | 不透明 Unlit |
 * | 金色纹路 | 0.500…0.545 m | 不透明 Unlit |
 * | 紫色内盘 | 0…0.475 m | 加法混合（发光） |
 *
 * 三层 Y 各错开 2 mm，避免共面 z-fighting；总厚度 6 mm，小于设计上限 30 mm。
 *
 * ## 为什么不用 PBR
 *
 * 舱内只有一盏方向光；PBR 圆盘在暗处几乎全黑（机腹暗部 5–17/255 是同一个问题）。
 * 三层都先用 Unlit 常量色，观感上"白边框 + 发光内盘"就是设计要的两层语义。
 * Tripo 资产未接时这是可用的占位；接资产时替换网格，不改本类接口。
 *
 * ## 摆放与触发是两件事
 *
 * 本类只负责**画**。玩家有没有站进内盘、弹窗该不该出现、确认后切哪个 Stage，
 * 全部在 `EgressPrompt` 与组合根里判；这里不读头姿，也不触发任何切换。
 */
class EgressHatchRig private constructor(
    private val root: Entity,
    private val borderMaterial: UnlitMaterial,
    private val accentMaterial: UnlitMaterial,
    private val discMaterial: UnlitMaterial,
    private val meshes: List<MeshResource>,
) {

    /** 当前摆放位；`null` = 还没摆（没有地板 / 没有头姿）。 */
    var spot: PortalSpot? = null
        private set

    /** 当前是否可见（只在翻转时写 ECS）。 */
    private var visible: Boolean = false

    /** 上一帧是否"玩家站在盖里"（只用于日志，不参与摆放）。 */
    private var lastArmed: Boolean = false

    /**
     * 摆一次（不是每帧跟人）。
     *
     * @param newSpot 纯函数算好的摆放位
     * @param yawRadians 圆盘偏航（弧度，绕 +Y）：只影响金线纹路，顺手与玩家朝向一致
     */
    fun place(newSpot: PortalSpot, yawRadians: Float) {
        spot = newSpot
        runCatching {
            transformOf(root)?.apply {
                setPosition(
                    Vector3(
                        newSpot.centerM.xM.toFloat(),
                        newSpot.floorYM.toFloat() + BORDER_OFFSET_Y_M,
                        newSpot.centerM.zM.toFloat(),
                    ),
                )
                setQuaternion(yawQuaternion(yawRadians))
            }
        }.onFailure { Log.w(TAG_EGRESS_HATCH, "HATCH: 摆放失败（变换写入异常）-> ${it.message}") }
        Log.i(
            TAG_EGRESS_HATCH,
            "HATCH: 已摆放 ${PortalPlacement.describe(newSpot)} " +
                "偏航=${"%.1f".format(Math.toDegrees(yawRadians.toDouble()))}°",
        )
    }

    /**
     * 每帧写外观。
     *
     * @param armed 玩家是否站在内盘里；`true` 时内盘更亮、金线全亮
     */
    fun tick(armed: Boolean) {
        if (armed != lastArmed) {
            lastArmed = armed
            Log.i(TAG_EGRESS_HATCH, "HATCH: 玩家${if (armed) "已站进" else "已离开"}出舱盖")
        }
        // 加法混合下 RGB 就是"加多少光"；alpha 恒 1（alpha 不参与亮度口径）
        borderMaterial.setBaseColor(BORDER_COLOR)
        accentMaterial.setBaseColor(if (armed) GOLD_ARMED else GOLD_IDLE)
        discMaterial.setBaseColor(if (armed) DISC_ARMED else DISC_IDLE)
    }

    /** 显示 / 隐藏（可用性变化与 Stage 过渡都走这一条）。 */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        setSubtreeVisible(root, visible)
    }

    /** 立刻隐藏（出舱切换前调用），比等下一帧更早。 */
    fun hide() {
        setVisible(false)
    }

    /** 释放：实体、材质、网格一起还回池子（GPU 资源不在应用堆上）。 */
    fun close() {
        runCatching { root.destroy() }
        runCatching { borderMaterial.close() }
        runCatching { accentMaterial.close() }
        runCatching { discMaterial.close() }
        meshes.forEach { mesh -> runCatching { mesh.close() } }
        spot = null
        visible = false
    }

    companion object {

        /**
         * 建圆盖并挂进场景。
         *
         * @param content 舱内场景的内容容器（与舷窗世界同一个根）
         * @return 建好的 rig；平台拒绝建网格时返回 `null`（场景照常可跑，只是没有出舱盖）
         */
        fun create(content: SpatialViewContent): EgressHatchRig? {
            val borderMesh = buildAnnulus(BORDER_INNER_RADIUS_M, BORDER_OUTER_RADIUS_M, "EgressHatchBorder")
                ?: return null
            val accentMesh = buildAnnulus(ACCENT_INNER_RADIUS_M, ACCENT_OUTER_RADIUS_M, "EgressHatchAccent")
                ?: run {
                    runCatching { borderMesh.close() }
                    return null
                }
            val discMesh = buildDisk(DISC_RADIUS_M, "EgressHatchDisc")
                ?: run {
                    runCatching { borderMesh.close() }
                    runCatching { accentMesh.close() }
                    return null
                }
            val borderMaterial =
                UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(BORDER_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setApplyToneMapping(false)
                }
            val accentMaterial =
                UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(GOLD_IDLE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setApplyToneMapping(false)
                }
            val discMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(DISC_IDLE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val root = Entity().apply { setName("CabinEgressHatch") }
            val border =
                ModelEntity(mesh = borderMesh, material = borderMaterial).apply {
                    setName("CabinEgressHatchBorder")
                    transformOf(this)?.setPosition(Vector3(0f, 0f, 0f))
                    setEntityVisible(this, false)
                }
            val accent =
                ModelEntity(mesh = accentMesh, material = accentMaterial).apply {
                    setName("CabinEgressHatchAccent")
                    transformOf(this)?.setPosition(Vector3(0f, ACCENT_OFFSET_Y_M - BORDER_OFFSET_Y_M, 0f))
                    setEntityVisible(this, false)
                }
            val disc =
                ModelEntity(mesh = discMesh, material = discMaterial).apply {
                    setName("CabinEgressHatchDisc")
                    transformOf(this)?.setPosition(Vector3(0f, DISC_OFFSET_Y_M - BORDER_OFFSET_Y_M, 0f))
                    setEntityVisible(this, false)
                }
            root.addChild(border)
            root.addChild(accent)
            root.addChild(disc)
            content.addEntity(root)
            Log.i(
                TAG_EGRESS_HATCH,
                "HATCH: 圆盖已建 外径=${BORDER_OUTER_RADIUS_M * 2f}m 内盘=${DISC_RADIUS_M * 2f}m 层=边框+纹路+内盘",
            )
            return EgressHatchRig(
                root = root,
                borderMaterial = borderMaterial,
                accentMaterial = accentMaterial,
                discMaterial = discMaterial,
                meshes = listOf(borderMesh, accentMesh, discMesh),
            )
        }
    }
}

/** 边框内 / 外半径（米）：内盘 0.95 m 直径 ⇒ 0.475；外径 1.20 m ⇒ 0.600。 */
private const val BORDER_INNER_RADIUS_M = 0.475f
private const val BORDER_OUTER_RADIUS_M = 0.600f

/** 金色纹路圆环（米）：落在边框内侧，不盖住紫色内盘。 */
private const val ACCENT_INNER_RADIUS_M = 0.500f
private const val ACCENT_OUTER_RADIUS_M = 0.545f

/** 紫色内盘半径（米）。 */
private const val DISC_RADIUS_M = 0.475f

/** 三层贴地偏移（米，相对地板）：各错 2 mm 防 z-fighting。 */
private const val BORDER_OFFSET_Y_M = 0.002f
private const val ACCENT_OFFSET_Y_M = 0.004f
private const val DISC_OFFSET_Y_M = 0.006f

/** 白瓷边框颜色。 */
private val BORDER_COLOR: Color4 = Color4(0.90f, 0.92f, 0.96f, 1f)

/** 未站进时的金线 / 内盘（低强度）。 */
private val GOLD_IDLE: Color4 = Color4(0.55f, 0.43f, 0.19f, 1f)
private val DISC_IDLE: Color4 = Color4(0.20f, 0.11f, 0.38f, 1f)

/** 站进内盘后的金线 / 内盘（全亮）。 */
private val GOLD_ARMED: Color4 = Color4(1.00f, 0.78f, 0.34f, 1f)
private val DISC_ARMED: Color4 = Color4(0.56f, 0.30f, 1.00f, 1f)

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 绕 +Y 的偏航四元数（弧度）。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}

/** 单实体显隐。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        .onFailure { Log.w(TAG_EGRESS_HATCH, "HATCH: 可见性写入失败 -> ${it.message}") }
}

/** 整棵子树显隐（glTF 根节点不一定带 ModelComponent）。 */
private fun setSubtreeVisible(root: Entity, visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        setEntityVisible(current, visible)
        for (child in current.getChildren()) pending.addLast(child)
    }
}

/** XZ 平面上的圆环（法线 +Y）。 */
private fun buildAnnulus(innerRadiusM: Float, outerRadiusM: Float, name: String): MeshResource? =
    runCatching {
        val segments = ANNULUS_SEGMENTS
        val positions = ArrayList<Vector3>((segments + 1) * 2)
        val normals = ArrayList<Vector3>((segments + 1) * 2)
        val colors = ArrayList<Color4>((segments + 1) * 2)
        for (index in 0..segments) {
            val angle = Math.PI * 2.0 * index / segments
            val cos = kotlin.math.cos(angle).toFloat()
            val sin = kotlin.math.sin(angle).toFloat()
            positions.add(Vector3(cos * innerRadiusM, 0f, sin * innerRadiusM))
            positions.add(Vector3(cos * outerRadiusM, 0f, sin * outerRadiusM))
            normals.add(Vector3.UP)
            normals.add(Vector3.UP)
            colors.add(Color4.WHITE)
            colors.add(Color4.WHITE)
        }
        val indices = ArrayList<Int>(segments * 6)
        for (index in 0 until segments) {
            val innerA = index * 2
            val outerA = innerA + 1
            val innerB = innerA + 2
            val outerB = innerA + 3
            indices.add(innerA)
            indices.add(outerA)
            indices.add(outerB)
            indices.add(innerA)
            indices.add(outerB)
            indices.add(innerB)
        }
        val model =
            MeshModel(
                positions = positions,
                triangleIndices = indices,
                normals = normals,
                colors = colors,
            )
        val half = outerRadiusM * 1.1f
        MeshResource.createWithMeshModel(model, BoundingBox(Vector3.ZERO, Vector3(half, 0.01f, half)), name)
    }.onFailure {
        Log.w(TAG_EGRESS_HATCH, "HATCH: 圆环网格创建失败（$name）-> ${it.message}")
    }.getOrNull()

/** XZ 平面上的圆盘（法线 +Y）。 */
private fun buildDisk(radiusM: Float, name: String): MeshResource? =
    runCatching {
        val segments = ANNULUS_SEGMENTS
        val positions = ArrayList<Vector3>(segments + 2)
        val normals = ArrayList<Vector3>(segments + 2)
        val colors = ArrayList<Color4>(segments + 2)
        positions.add(Vector3(0f, 0f, 0f))
        normals.add(Vector3.UP)
        colors.add(Color4.WHITE)
        for (index in 0..segments) {
            val angle = Math.PI * 2.0 * index / segments
            val cos = kotlin.math.cos(angle).toFloat()
            val sin = kotlin.math.sin(angle).toFloat()
            positions.add(Vector3(cos * radiusM, 0f, sin * radiusM))
            normals.add(Vector3.UP)
            colors.add(Color4.WHITE)
        }
        val indices = ArrayList<Int>(segments * 3)
        for (index in 1..segments) {
            indices.add(0)
            indices.add(index)
            indices.add(index + 1)
        }
        val model =
            MeshModel(
                positions = positions,
                triangleIndices = indices,
                normals = normals,
                colors = colors,
            )
        val half = radiusM * 1.1f
        MeshResource.createWithMeshModel(model, BoundingBox(Vector3.ZERO, Vector3(half, 0.01f, half)), name)
    }.onFailure {
        Log.w(TAG_EGRESS_HATCH, "HATCH: 圆盘网格创建失败（$name）-> ${it.message}")
    }.getOrNull()

/** 圆周分段数：0.6 m 半径下每段 7.8 cm，正视看不出棱。 */
private const val ANNULUS_SEGMENTS = 48
