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
import com.spacetraveler.egress.EgressAvailability
import com.spacetraveler.egress.EgressPlacement
import com.spacetraveler.egress.PortalAccent
import com.spacetraveler.egress.PortalLooks
import com.spacetraveler.egress.PortalPlacement
import com.spacetraveler.egress.PortalSpot

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_EGRESS_PORTAL = "SpaceTraveler"

/**
 * 传送门圆盘的三个圆（半径，米）。
 *
 * 口径来自 `design/egress.md` §3.1：外径 1.20 m、内盘直径 0.95 m、厚度 ≤ 0.03 m。
 * 金色纹路那圈落在**边框内侧**（0.500…0.545），既不盖住内盘的紫光，也不越出外沿。
 */
private const val BORDER_INNER_RADIUS_M = EgressPlacement.PORTAL_INNER_RADIUS_M.toFloat() // 0.475
private const val BORDER_OUTER_RADIUS_M = EgressPlacement.PORTAL_OUTER_RADIUS_M.toFloat() // 0.600
private const val ACCENT_INNER_RADIUS_M = 0.500f
private const val ACCENT_OUTER_RADIUS_M = 0.545f
private const val DISC_RADIUS_M = EgressPlacement.PORTAL_INNER_RADIUS_M.toFloat() // 0.475

/**
 * 三层贴地的 Y 偏移（米，相对地板）。
 *
 * 设计允许 ≤ 0.03 m 的厚度且"贴地不凸起"：三层平面各自错开 2 mm，
 * 避免共面 z-fighting（共面时哪一层在前由深度精度决定，会逐帧闪）。
 */
private const val BORDER_OFFSET_Y_M = 0.002f
private const val ACCENT_OFFSET_Y_M = 0.004f
private const val DISC_OFFSET_Y_M = 0.006f

/** 白瓷边框的颜色（线性 RGB，Unlit 不受舱内平行光影响）。 */
private val BORDER_COLOR: Color4 = Color4(0.90f, 0.92f, 0.96f, 1f)

/** 金 / 琥珀两档纹路色；白瓷档用同色但低强度（见 `PortalLooks`）。 */
private val GOLD_COLOR: Color4 = Color4(1.00f, 0.78f, 0.34f, 1f)
private val AMBER_COLOR: Color4 = Color4(1.00f, 0.58f, 0.18f, 1f)

/**
 * 内盘紫色（加法混合下的基色）。
 *
 * 加法混合下 RGB 就是"加多少光"，所以脉动只乘 RGB；alpha 恒 1，
 * 避免某些实现把 alpha 当覆盖率再做一次乘法（结果会变成"越暗越透"，与"发光"相反）。
 */
private val DISC_COLOR: Color4 = Color4(0.56f, 0.30f, 1.00f, 1f)

/** 写材质的最大频率（Hz）：4 s 周期的呼吸在 10 Hz 采样下完全够用（约 36 级台阶）。 */
private const val MATERIAL_WRITE_HZ = 10.0

/**
 * 舱内传送门（`design/egress.md` §3）的**圆盘实体**。
 *
 * ## 本轮做到哪、没做到哪
 *
 * 做到：按 `PortalSpot` 摆在脚下的地板上、按 `EgressAvailability` 换外观（灰环 / 呼吸紫光 /
 * 金色纹路）、脉动、显隐、释放。摆放位与外观都由**纯函数**给出（`PortalPlacement` /
 * `PortalLooks`），本类只做"把数写进 ECS"。
 *
 * 没做到（明确留给下一轮，不要在别处偷偷补）：
 * - **玩家可摆放**（拖动 / 手势 / 平板按钮）与**空间锚点持久化**：本轮只有默认位，
 *   进度见 `design/egress.md` §3.2；
 * - **Tripo 资产**：`design/egress.md` §3.1 指定用 Tripo 生成"白瓷 + 金线"边框，
 *   当前先用程序化圆环占位（颜色与尺寸按设计数值），资产到位后替换 `create()` 里的网格，
 *   **不要**改本类的状态机接口；
 * - **站进去就出舱**：那是交互设计，未定；本类只表现可用性，不触发任何动作。
 *
 * ## 为什么不用 PBR
 *
 * 舱内只有一盏方向光（`ensureSystemLight`），PBR 圆盘在这种光照下几乎全黑（机腹暗部
 * 5–17/255 是同一个问题）。白瓷边框先用 Unlit 常量色 —— 它与"发光的内盘"在观感上是
 * 同一件事的两个层次，也不会因为光源方向变了就整块消失。
 */
class EgressPortalRig private constructor(
    private val root: Entity,
    private val borderMaterial: UnlitMaterial,
    private val accentMaterial: UnlitMaterial,
    private val discMaterial: UnlitMaterial,
    private val meshes: List<MeshResource>,
) {

    /** 当前摆放位；`null` = 还没摆（没有地板 / 没有头姿）。 */
    var spot: PortalSpot? = null
        private set

    /** 摆放时刻（`System.nanoTime()`），脉动相位从这里起算。 */
    private var placedAtNanos: Long = 0L

    /** 上一次写素材的时刻（纳秒），按 [MATERIAL_WRITE_HZ] 节流。 */
    private var lastMaterialWriteNanos: Long = 0L

    /** 上一次打日志的可用性（只在变化时打，状态翻转才是值得留的事件）。 */
    private var lastLoggedAvailability: EgressAvailability? = null

    /** 当前实体是否可见（显隐翻转时才写 ECS）。 */
    private var visible: Boolean = false

    /**
     * 摆一次（**不是每帧跟人**）。
     *
     * 口径见 `design/egress.md` §3.2：默认位是"降落后玩家正前方 1.2 m 的地板"。
     * 每帧重摆会让圆盘跟着玩家走，那就不是"可摆放的门"而是"脚底光标"了。
     *
     * @param newSpot 摆放位（纯函数算好）
     * @param yawRadians 圆盘的偏航（弧度，绕 +Y）：现在只有金线纹路用它，保持与玩家朝向一致
     * @param nowNanos 摆放时刻，脉动从这里起算
     */
    fun place(newSpot: PortalSpot, yawRadians: Float, nowNanos: Long) {
        spot = newSpot
        placedAtNanos = nowNanos
        // 新位置 = 一次新事件：把上次的日志口径清掉，让它重新写一遍
        lastLoggedAvailability = null
        lastMaterialWriteNanos = 0L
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
        }.onFailure {
            Log.w(TAG_EGRESS_PORTAL, "PORTAL: 摆放失败（变换写入异常）-> ${it.message}")
        }
        Log.i(
            TAG_EGRESS_PORTAL,
            "PORTAL: 已摆放 ${PortalPlacement.describe(newSpot)} 偏航=${"%.1f".format(Math.toDegrees(yawRadians.toDouble()))}°",
        )
    }

    /**
     * 每帧推进：把可用性换成外观并写进材质。
     *
     * @param nowNanos `System.nanoTime()`
     * @param availability 本帧的可用性（由组合根按 `EgressConditions` 算好，本类不自己判）
     */
    fun tick(nowNanos: Long, availability: EgressAvailability) {
        val look = PortalLooks.of(availability)
        val changedState = lastLoggedAvailability != availability
        if (changedState) {
            lastLoggedAvailability = availability
            Log.i(
                TAG_EGRESS_PORTAL,
                "PORTAL: 可用性=${availability.name} 可见=${look.visible} 内盘=${look.discStrength} " +
                    "纹路=${look.accent.name}",
            )
        }
        if (!look.visible) {
            if (visible) {
                setSubtreeVisible(root, false)
                visible = false
            }
            return
        }
        if (!visible) {
            setSubtreeVisible(root, true)
            visible = true
        }
        val throttleNanos = (1_000_000_000.0 / MATERIAL_WRITE_HZ).toLong()
        if (!changedState && nowNanos - lastMaterialWriteNanos < throttleNanos) return
        lastMaterialWriteNanos = nowNanos
        val elapsedSeconds = if (placedAtNanos == 0L) 0.0 else (nowNanos - placedAtNanos) / 1_000_000_000.0
        val pulse = PortalLooks.pulseFactor(look, elapsedSeconds)
        val discStrength = (look.discStrength * pulse).coerceIn(0f, 1f)
        borderMaterial.setBaseColor(scaled(BORDER_COLOR, look.borderStrength))
        accentMaterial.setBaseColor(scaled(accentColorOf(look.accent), look.accentStrength))
        discMaterial.setBaseColor(scaled(DISC_COLOR, discStrength))
    }

    /** 立刻隐藏（回舱 / 进地表之前调用）：比等下一帧 tick 更早，避免过渡期留一帧残影。 */
    fun hide() {
        if (!visible) return
        setSubtreeVisible(root, false)
        visible = false
    }

    /** 释放：实体、材质、网格一起还回池子（GPU 资源不在应用堆上，KB C30）。 */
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
         * 建圆盘并挂进场景。
         *
         * 三层同心几何：白瓷边框（0.475…0.600）、金色纹路（0.500…0.545）、紫色内盘（0…0.475）。
         * 不做碰撞体：站立判定用**平面内距离**（`EgressPlacement.isStandingInPortal`），
         * 与舷窗同一条理由 —— 便宜，且不受 Stage 坐标漂移影响。
         *
         * @param content 舱内场景的内容容器（与舷窗世界同一个根）
         * @return 建好的 rig；平台拒绝建网格时返回 `null`（场景照常可跑，只是没有门）
         */
        fun create(content: SpatialViewContent): EgressPortalRig? {
            val borderMesh = buildAnnulus(BORDER_INNER_RADIUS_M, BORDER_OUTER_RADIUS_M, "PortalBorder")
                ?: return null
            val accentMesh = buildAnnulus(ACCENT_INNER_RADIUS_M, ACCENT_OUTER_RADIUS_M, "PortalAccent")
                ?: run {
                    runCatching { borderMesh.close() }
                    return null
                }
            val discMesh = buildDisk(DISC_RADIUS_M, "PortalDisc")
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
                    setBaseColor(GOLD_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setApplyToneMapping(false)
                }
            val discMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(scaled(DISC_COLOR, 0f))
                    // 贴地圆盘从任何角度看都该在：绕它走一圈不该消失
                    setCullingMode(MaterialCullingMode.NONE)
                    // 不写深度：内盘是光，不该挡住边框里那圈金线
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val root = Entity().apply { setName("CabinPortal") }
            val border =
                ModelEntity(mesh = borderMesh, material = borderMaterial).apply {
                    setName("CabinPortalBorder")
                    transformOf(this)?.setPosition(Vector3(0f, 0f, 0f))
                    setEntityVisible(this, false)
                }
            val accent =
                ModelEntity(mesh = accentMesh, material = accentMaterial).apply {
                    setName("CabinPortalAccent")
                    transformOf(this)
                        ?.setPosition(Vector3(0f, ACCENT_OFFSET_Y_M - BORDER_OFFSET_Y_M, 0f))
                    setEntityVisible(this, false)
                }
            val disc =
                ModelEntity(mesh = discMesh, material = discMaterial).apply {
                    setName("CabinPortalDisc")
                    transformOf(this)
                        ?.setPosition(Vector3(0f, DISC_OFFSET_Y_M - BORDER_OFFSET_Y_M, 0f))
                    setEntityVisible(this, false)
                }
            root.addChild(border)
            root.addChild(accent)
            root.addChild(disc)
            content.addEntity(root)
            Log.i(
                TAG_EGRESS_PORTAL,
                "PORTAL: 圆盘已建 外径=${BORDER_OUTER_RADIUS_M * 2f}m 内盘=${DISC_RADIUS_M * 2f}m " +
                    "层=边框+纹路+内盘（Tripo 资产未接，先用程序化圆环占位）",
            )
            return EgressPortalRig(
                root = root,
                borderMaterial = borderMaterial,
                accentMaterial = accentMaterial,
                discMaterial = discMaterial,
                meshes = listOf(borderMesh, accentMesh, discMesh),
            )
        }

        /** 纹路色：白瓷档用白（与边框同色但强度低），金 / 琥珀按枚举给。 */
        private fun accentColorOf(accent: PortalAccent): Color4 =
            when (accent) {
                PortalAccent.WHITE -> BORDER_COLOR
                PortalAccent.GOLD -> GOLD_COLOR
                PortalAccent.AMBER -> AMBER_COLOR
            }
    }
}

/** 按强度缩放 RGB，alpha 保持 1（加法 / 不透混合下 alpha 不参与"亮度"口径）。 */
private fun scaled(color: Color4, strength: Float): Color4 {
    val s = strength.coerceIn(0f, 1f)
    return Color4(color.red * s, color.green * s, color.blue * s, 1f)
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 绕 +Y 的偏航四元数（弧度）。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}

/** 单实体显隐（`ModelComponent` 不在根上时是空操作，见 [setSubtreeVisible]）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        .onFailure { Log.w(TAG_EGRESS_PORTAL, "PORTAL: 可见性写入失败 -> ${it.message}") }
}

/**
 * 整棵子树显隐。
 *
 * 与 `SurfaceShipRig` 同一条结论：glTF 根节点不一定带 `ModelComponent`，
 * 只写根的 `isVisible` 在部分资产上等于什么都没做。本 rig 只有三层，深度很小。
 */
private fun setSubtreeVisible(root: Entity, visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        setEntityVisible(current, visible)
        for (child in current.getChildren()) {
            pending.addLast(child)
        }
    }
}

/** XZ 平面上的圆环（法线 +Y）：内 / 外两根圆各 `segments + 1` 个点。 */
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
        Log.w(TAG_EGRESS_PORTAL, "PORTAL: 圆环网格创建失败（$name）-> ${it.message}")
    }.getOrNull()

/** XZ 平面上的圆盘（法线 +Y）：圆心一份 + 外圈 `segments + 1` 个点。 */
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
        Log.w(TAG_EGRESS_PORTAL, "PORTAL: 圆盘网格创建失败（$name）-> ${it.message}")
    }.getOrNull()

/**
 * 圆周分段数。
 *
 * 48 段：外径 0.6 m 时每段弧长 7.8 cm，正视时看不出棱；再密对 1.2 m 的圆盘没有收益。
 * 与出舱口光环同一个数（`SurfaceShipRig` 的 `hatchRingMeshModel`）。
 */
private const val ANNULUS_SEGMENTS = 48
