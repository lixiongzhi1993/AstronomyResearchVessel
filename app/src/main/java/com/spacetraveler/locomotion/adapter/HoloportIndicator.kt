package com.spacetraveler.locomotion.adapter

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
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.locomotion.Holoport
import com.spacetraveler.locomotion.HoloportIndicatorPose
import com.spacetraveler.math.HorizontalPoint
import kotlin.math.cos
import kotlin.math.sin

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_HOLOPORT = "SpaceTraveler"

/**
 * 弧线带的**竖直**半宽（米）。
 *
 * 6 cm 全宽：从弧起点后方看过去，它是一条贴在抛物线上的窄带；
 * 宽度放在**竖直**方向而不是水平方向，是因为玩家永远从弧的起点看过去 ——
 * 水平带在那个视角下是"刀刃朝人"，几乎看不见（见 `design/avatar-and-locomotion.md` §2.3.2）。
 */
private const val ARC_RIBBON_HALF_WIDTH_M = 0.03f

/** 落点圈的内 / 外半径（米）：6 cm 宽的圈，与传送门圆盘（1.2 m 外径）比小一号，不会看混。 */
private const val RING_INNER_RADIUS_M = 0.16f
private const val RING_OUTER_RADIUS_M = 0.22f

/** 圆弧 / 圆环的分段数：0.22 m 半径下每段 4.3 cm，正视看不出棱。 */
private const val RING_SEGMENTS = 32

/** 可用（冷白，与舱内遮罩 / 接引光柱同一色族）与不可用（红）的基色。 */
private val USABLE_COLOR: Color4 = Color4(0.62f, 0.80f, 1.00f, 1f)
private val BLOCKED_COLOR: Color4 = Color4(1.00f, 0.30f, 0.22f, 1f)

/**
 * 指示弧网格的包围盒半尺寸（米，`BoundingBox` 的中心必须是 `Vector3.ZERO`，BUG-0164）。
 *
 * 按**最大可能**取（8 m 弧 + 1.3 m 弧顶 + 余量）：包围盒只参与裁剪，
 * 取大一点最多是"多画一次"；取小了会出现"弧伸到包围盒外就被裁掉"。
 */
private const val ARC_BOUNDS_X_M = 1.0f
private const val ARC_BOUNDS_Y_M = 2.0f
private const val ARC_BOUNDS_Z_M = 9.0f

/** 几何变化的重建阈值：低于它视为"没变"，不重传顶点。 */
private const val REBUILD_DISTANCE_EPS_M = 0.02
private const val REBUILD_HEIGHT_EPS_M = 0.01

/**
 * 看不见时把整棵子树挪到这里（Stage Y，米）。
 *
 * **不用 `isVisible` 切换**：实验记录里 `ModelComponent.isVisible` 反复切换后不再恢复绘制
 * （`knowledge-base/pico-emulator/06-api-surface.md` §5 的已知坑），
 * 而"挪到 y=−60 m"在同样场景下可靠。地表世界的其它 rig 也用同一招。
 */
private const val HIDDEN_Y_M = -60f

/**
 * 摇杆走的**落点指示器**：抛物线弧 + 落点圈（`design/avatar-and-locomotion.md` §2.3.2）。
 *
 * ## 它是什么、不是什么
 *
 * - ✅ 弧 = "松手会走到这里"的指示器；
 * - ❌ 弧 **不是**形象的运动轨迹：形象在地面上走过去（`HoloportDriver`），
 *   这里只是把同一个 `HoloportAim` 画出来。两件事各自独立，不要在形象上加抛物线位移。
 *
 * ## 生命周期与写入纪律
 *
 * [create] → 每帧 [tick]（同一实例、主线程）→ [close]。几何由
 * [HoloportIndicatorPose] 算好（纯函数），本类只做三件事：
 * 1. 需要时**原地替换**弧网格（`replaceWithMeshModel`，实测约 3 ms/百顶点，见 KB §7.4）；
 * 2. 写根实体的位置与偏航；
 * 3. 按可用性换颜色。
 *
 * **不重建网格对象**：`createWithMeshModel` 约 0.5 s/次，逐帧重建必然卡死主线程（KB §7.4）。
 */
class HoloportIndicator private constructor(
    private val root: Entity,
    private val ringEntity: ModelEntity,
    private val arcMesh: MeshResource,
    private val ringMesh: MeshResource,
    private val material: UnlitMaterial,
) {

    /** 当前是否可见（可见性用"是否挪到隐藏位"表达，见 [HIDDEN_Y_M]）。 */
    var isVisible: Boolean = false
        private set

    /** 上次重建网格时的几何（判"要不要重传顶点"）。 */
    private var lastDistanceM: Double = Double.NaN
    private var lastHeightM: Double = Double.NaN
    private var lastApexM: Double = Double.NaN
    private var lastRingVisible: Boolean = false

    /** 上一次写进材质的可用性（颜色只在翻转时写，避免逐帧写材质）。 */
    private var lastColorUsable: Boolean? = null

    /** 上一次写进日志的状态（只在变化时打，避免逐帧刷屏）。 */
    private var lastLoggedUsable: Boolean? = null

    /**
     * 推进一帧。
     *
     * @param pose 本帧的指示器几何；`null` = 没有瞄准（弧消失）
     */
    fun tick(pose: HoloportIndicatorPose?) {
        if (pose == null) {
            hide()
            return
        }
        val distance = pose.landingOffsetM.lengthM
        val geometryChanged =
            !isVisible ||
                !lastDistanceM.isFinite() ||
                kotlin.math.abs(distance - lastDistanceM) > REBUILD_DISTANCE_EPS_M ||
                kotlin.math.abs(pose.landingHeightM - lastHeightM) > REBUILD_HEIGHT_EPS_M ||
                kotlin.math.abs(pose.apexHeightM - lastApexM) > REBUILD_HEIGHT_EPS_M

        transformOf(root)?.apply {
            setPosition(Vector3(pose.originStageM.x, pose.originStageM.y, pose.originStageM.z))
            setQuaternion(yawQuaternion(pose.yawRadians))
        }
        if (geometryChanged) rebuildArc(pose)

        // 落点圈：没有落点（被拒 / 无地形）时挪到隐藏位，不切 isVisible
        val ringStageM = pose.landingRingStageM()
        transformOf(ringEntity)?.setPosition(
            if (ringStageM == null) {
                Vector3(0f, HIDDEN_Y_M, 0f)
            } else {
                // 圈是 root 的子实体：局部坐标，所以减掉根的位置
                Vector3(
                    (ringStageM.x - pose.originStageM.x),
                    (ringStageM.y - pose.originStageM.y),
                    (ringStageM.z - pose.originStageM.z),
                )
            },
        )
        lastRingVisible = ringStageM != null
        if (lastColorUsable != pose.usable) {
            lastColorUsable = pose.usable
            material.setBaseColor(if (pose.usable) USABLE_COLOR else BLOCKED_COLOR)
        }
        isVisible = true

        if (lastLoggedUsable != pose.usable) {
            lastLoggedUsable = pose.usable
            Log.i(
                TAG_HOLOPORT,
                "AVATAR: 指示弧 距离=${"%.2f".format(distance)}m 落点高差=${
                    "%.2f".format(pose.landingHeightM)
                }m 弧高=${"%.2f".format(pose.apexHeightM)}m 可用=${pose.usable} 落点圈=$lastRingVisible",
            )
        }
    }

    /** 立刻隐藏（松杆 / 回舱 / 释放前）。幂等。 */
    fun hide() {
        if (!isVisible && lastDistanceM.isNaN()) return
        transformOf(root)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
        isVisible = false
        lastDistanceM = Double.NaN
        lastLoggedUsable = null
        lastColorUsable = null
    }

    /** 释放：实体、材质、网格一起还回池子（GPU 资源不在应用堆上，KB C30）。 */
    fun close() {
        runCatching { root.destroy() }
        runCatching { material.close() }
        runCatching { arcMesh.close() }
        runCatching { ringMesh.close() }
        isVisible = false
    }

    /**
     * 原地重建弧网格（顶点数固定为 `2 × (ARC_SEGMENTS + 1)`，所以可以复用同一个 [MeshResource]）。
     *
     * 顶点在**根实体的局部系**里：`x` 是水平横向（只用来给带子一点宽度），
     * `z` 是前进方向（负 = 前），`y` 是高度。
     */
    private fun rebuildArc(pose: HoloportIndicatorPose) {
        val localOffset = localOffsetOf(pose)
        val points =
            Holoport.arcPoints(
                landingOffsetM = localOffset,
                landingHeightM = pose.landingHeightM,
                apexHeightM = pose.apexHeightM,
            )
        val positions = ArrayList<Vector3>(points.size * 2)
        val normals = ArrayList<Vector3>(points.size * 2)
        val colors = ArrayList<Color4>(points.size * 2)
        for (point in points) {
            val x = point.offsetM.xM.toFloat()
            val z = point.offsetM.zM.toFloat()
            val y = point.heightM.toFloat()
            positions.add(Vector3(x, y - ARC_RIBBON_HALF_WIDTH_M, z))
            positions.add(Vector3(x, y + ARC_RIBBON_HALF_WIDTH_M, z))
            // Unlit 不读法线；给一个朝上的占位值，保持 MeshModel 的三组数组齐长
            normals.add(Vector3.UP)
            normals.add(Vector3.UP)
            colors.add(Color4.WHITE)
            colors.add(Color4.WHITE)
        }
        val indices = ArrayList<Int>(Holoport.ARC_SEGMENTS * 6)
        for (index in 0 until Holoport.ARC_SEGMENTS) {
            val lowA = index * 2
            val highA = lowA + 1
            val lowB = lowA + 2
            val highB = lowA + 3
            // 两个三角形都按同一绕向（从 +X 侧看是正面）；材质 culling = NONE，绕向不影响可见
            indices.add(lowA)
            indices.add(highA)
            indices.add(highB)
            indices.add(lowA)
            indices.add(highB)
            indices.add(lowB)
        }
        val model =
            MeshModel(
                positions = positions,
                triangleIndices = indices,
                normals = normals,
                colors = colors,
            )
        runCatching {
                arcMesh.replaceWithMeshModel(
                    model,
                    BoundingBox(Vector3.ZERO, Vector3(ARC_BOUNDS_X_M, ARC_BOUNDS_Y_M, ARC_BOUNDS_Z_M)),
                )
            }
            .onFailure { Log.w(TAG_HOLOPORT, "AVATAR: 弧网格重建失败 -> ${it.message}") }
        lastDistanceM = pose.landingOffsetM.lengthM
        lastHeightM = pose.landingHeightM
        lastApexM = pose.apexHeightM
    }

    /**
     * 世界水平偏移 → 根实体局部系（`Ry(−yaw)`）。
     *
     * 推导见 `Holoport.forwardOf`：`Ry(yaw)` 把局部 `(x, z)` 映到 `(x·cos + z·sin, −x·sin + z·cos)`，
     * 取逆即 `localX = x·cos − z·sin`、`localZ = x·sin + z·cos`。
     */
    private fun localOffsetOf(pose: HoloportIndicatorPose): HorizontalPoint {
        val cosYaw = cos(pose.yawRadians.toDouble())
        val sinYaw = sin(pose.yawRadians.toDouble())
        val dx = pose.landingOffsetM.xM
        val dz = pose.landingOffsetM.zM
        return HorizontalPoint(xM = dx * cosYaw - dz * sinYaw, zM = dx * sinYaw + dz * cosYaw)
    }

    companion object {

        /**
         * 建指示器并挂进场景。
         *
         * @param content 地表场景的内容容器
         * @return 建好时返回 rig；平台拒绝建网格时返回 `null`（移动照常，只是没有指示弧）
         */
        fun create(content: SpatialViewContent): HoloportIndicator? {
            val ringMesh = buildRing() ?: return null
            // 弧网格先用"一个退化三角形"占位，第一次 tick 就 replace 成真正的抛物线
            val arcMesh = buildArcPlaceholder() ?: run {
                runCatching { ringMesh.close() }
                return null
            }
            val material =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(USABLE_COLOR)
                    // 从任何角度看都该在（弧是双面薄带）
                    setCullingMode(MaterialCullingMode.NONE)
                    // 不写深度：它是"光"，不该挡住地形细节，也不该被自己叠加成黑边
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val root =
                Entity().apply {
                    setName("HoloportIndicatorRoot")
                    transformOf(this)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
                }
            val arc =
                ModelEntity(mesh = arcMesh, material = material).apply {
                    setName("HoloportIndicatorArc")
                    transformOf(this)?.setPosition(Vector3.ZERO)
                }
            val ring =
                ModelEntity(mesh = ringMesh, material = material).apply {
                    setName("HoloportIndicatorRing")
                    transformOf(this)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
                }
            root.addChild(arc)
            root.addChild(ring)
            content.addEntity(root)
            Log.i(
                TAG_HOLOPORT,
                "AVATAR: 指示器已建（抛物线弧 ${Holoport.ARC_SEGMENTS} 段 + 落点圈 r=" +
                    "${RING_OUTER_RADIUS_M}m，加法混合、不写深度）",
            )
            return HoloportIndicator(
                root = root,
                ringEntity = ring,
                arcMesh = arcMesh,
                ringMesh = ringMesh,
                material = material,
            )
        }

        /** XZ 平面上的落点圆环（法线 +Y）：内 / 外各 `RING_SEGMENTS + 1` 个点。 */
        private fun buildRing(): MeshResource? =
            runCatching {
                val positions = ArrayList<Vector3>((RING_SEGMENTS + 1) * 2)
                val normals = ArrayList<Vector3>((RING_SEGMENTS + 1) * 2)
                val colors = ArrayList<Color4>((RING_SEGMENTS + 1) * 2)
                for (index in 0..RING_SEGMENTS) {
                    val angle = Math.PI * 2.0 * index / RING_SEGMENTS
                    val cos = kotlin.math.cos(angle).toFloat()
                    val sin = kotlin.math.sin(angle).toFloat()
                    positions.add(Vector3(cos * RING_INNER_RADIUS_M, 0f, sin * RING_INNER_RADIUS_M))
                    positions.add(Vector3(cos * RING_OUTER_RADIUS_M, 0f, sin * RING_OUTER_RADIUS_M))
                    normals.add(Vector3.UP)
                    normals.add(Vector3.UP)
                    colors.add(Color4.WHITE)
                    colors.add(Color4.WHITE)
                }
                val indices = ArrayList<Int>(RING_SEGMENTS * 6)
                for (index in 0 until RING_SEGMENTS) {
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
                MeshResource.createWithMeshModel(
                    model,
                    BoundingBox(Vector3.ZERO, Vector3(RING_OUTER_RADIUS_M * 1.2f, 0.01f, RING_OUTER_RADIUS_M * 1.2f)),
                    "HoloportLandingRing",
                )
            }.onFailure {
                Log.w(TAG_HOLOPORT, "AVATAR: 落点圈网格创建失败 -> ${it.message}")
            }.getOrNull()

        /**
         * 弧网格的初始占位：一个 1 mm 的三角形。
         *
         * 为什么不用"有真实形状的初始弧"：`createWithMeshModel` 约 0.5 s/次，
         * 建两个就要多花半秒；第一次 `tick` 会立刻把它 replace 成真弧（约 3 ms）。
         */
        private fun buildArcPlaceholder(): MeshResource? =
            runCatching {
                val model =
                    MeshModel(
                        positions =
                            arrayListOf(
                                Vector3(0f, 0f, 0f),
                                Vector3(0.001f, 0f, 0f),
                                Vector3(0f, 0f, -0.001f),
                            ),
                        triangleIndices = arrayListOf(0, 1, 2),
                        normals = arrayListOf(Vector3.UP, Vector3.UP, Vector3.UP),
                        colors = arrayListOf(Color4.WHITE, Color4.WHITE, Color4.WHITE),
                    )
                MeshResource.createWithMeshModel(
                    model,
                    BoundingBox(Vector3.ZERO, Vector3(ARC_BOUNDS_X_M, ARC_BOUNDS_Y_M, ARC_BOUNDS_Z_M)),
                    "HoloportArc",
                )
            }.onFailure {
                Log.w(TAG_HOLOPORT, "AVATAR: 指示弧网格创建失败 -> ${it.message}")
            }.getOrNull()
    }
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 绕 +Y 的偏航四元数（弧度）。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, sin(half), 0f, cos(half)).normalize()
}
