package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.tablet.HmdPoseSource
import kotlin.math.cos
import kotlin.math.sin

/**
 * T3 地形块网格表面着色器的**一次性探针**（切片 F1 第一步）。
 *
 * ## 它回答的唯一问题
 *
 * `ND_normal_vector3`（顶点法线通道）能不能编译进 `Custom Function` 节点，
 * 以及 `inputs:space = "object"` 给的是不是**插值顶点法线**（方向正确）。
 *
 * 判据：一个 6 面立方体，法线映射成颜色（`normalProbe`：`n*0.5 + 0.5`），
 * 6 面应分别是 +X 红 / -X 青 / +Y 绿 / -Y 紫 / +Z 蓝 / -Z 黄。
 * 立方体绕 Y 轴偏航 30°，一次截图能看到 +Z（蓝）与 +X（红）两面，一次证两件事。
 *
 * ## 为什么用立方体而不是平面
 *
 * 平面只有 +Z 一种法线，出图是整块纯色——只能证明"通道通"，证明不了"方向对不对"。
 * 立方体 6 面 6 种方向色，一次截图就能同时证"编译通过"与"方向正确"。
 *
 * ## 为什么只做这一件事
 *
 * 切片 F 的完整目标是把 `terrainChunk.glsl` 的 Lambert 光照 + 距离雾 + 色板配色
 * 接进 `TerrainMeshPool`。但那套 10+ 端口的图一旦编译不过，归因要拆半天；
 * 所以先用单端口探针把法线通道这一层独立验掉（handoff「不要做」第 2 条）。
 */
object TerrainChunkShaderProbe {

    /**
     * 探针总开关。`true` 时 `UniverseStage.attach()` 会把立方体摆到眼前。
     *
     * 2026-11-17 **已验完，保持 `false`**：法线通道出图（+Z 淡紫、-X 青）已在模拟器取证，
     * 结论见 KB 06 §4.0.4.3。立方体摆在眼前 1 m、张角约 28°，开着会把地形与舷窗整个挡住
     * （用户 2026-11-17 截图反馈）。需要复验时改回 `true` 重装即可，不要让它进入产品画面。
     */
    const val ATTACHED = false

    /** 日志标签（与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀，与其它探针的 `SURFACE-GPU` 等区分。 */
    private const val LOG_PREFIX = "TERRAIN-CHUNK-SHADER"

    /** 实体名（从实体列表里一眼认出来）。 */
    private const val ENTITY_NAME = "TerrainChunkShaderProbe"

    /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
    private const val BUNDLE_URL = "asset://editor-asset.bundle"

    /** 被测材质全路径（bundle 内全路径，叶子名不行，KB 06 §4.0.3）。 */
    private const val MATERIAL_UNDER_TEST =
        "TerrainChunkScene/Root/TerrainNormalProbe/TerrainNormalProbeMaterial"

    /** 立方体到眼睛的距离（米）。 */
    private const val CUBE_DISTANCE_M = 1.0f

    /** 立方体绕 Y 轴偏航角（弧度）：让 +Z（蓝）与 +X（红）两面同时进视野。 */
    private val CUBE_YAW_RAD = Math.toRadians(30.0).toFloat()

    /** 头姿来源（唯一读 `com.pico.spatial.tracking.*` 的地方在 [HmdPoseSource] 内部）。 */
    private val headPoseSource = HmdPoseSource()

    /** 当前挂着的容器；换了就说明旧实体已经不在画面上，必须重挂。 */
    private var attachedContent: SpatialViewContent? = null

    /** 立方体网格（进程内缓存，换容器时复用）。 */
    private var cubeMesh: MeshResource? = null

    /** 被测材质（进程内缓存）。 */
    private var material: ShaderGraphMaterial? = null

    /** 场景里那一个立方体实体。 */
    private var entity: ModelEntity? = null

    /**
     * 挂上立方体（幂等，可反复调用）。
     *
     * `UniverseStage.attach()` 每次重组都会调到这里；容器没换就什么都不做。
     * 首次挂上时建网格、加载材质、摆到眼前。
     *
     * @param content 场景内容容器（由调用方提供，本对象只持有引用用于判重）
     */
    fun attach(content: SpatialViewContent) {
        if (attachedContent === content) return
        attachedContent = content
        placeCube(content)
    }

    /** 停止探针：取消头姿、清空引用（资源所有权在创建方，不 `close`）。 */
    fun stop() {
        headPoseSource.stop()
        attachedContent = null
        entity = null
        cubeMesh = null
        material = null
        Log.i(TAG, "$LOG_PREFIX: 已停止")
    }

    /** 建网格、加载材质、摆到眼前；任一步失败只记日志，不把场景搞黑。 */
    private fun placeCube(content: SpatialViewContent) {
        if (cubeMesh == null) {
            cubeMesh = runCatching {
                MeshResource.createWithMeshModel(
                    createNormalProbeCubeMeshModel(),
                    cubeBoundingBox(),
                    ENTITY_NAME,
                )
            }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 立方体网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        }
        if (material == null) {
            material = loadMaterial()
        }
        val mesh = cubeMesh ?: run {
            Log.w(TAG, "$LOG_PREFIX: 网格缺失，探针跳过")
            return
        }
        val built = material ?: run {
            Log.w(TAG, "$LOG_PREFIX: 材质缺失，探针跳过（这条路径走不通）")
            return
        }
        built.setBlendingMode(BlendingMode.OPAQUE)
        built.setCullingMode(MaterialCullingMode.NONE)
        val builtEntity = runCatching {
            ModelEntity(mesh = mesh, material = built).apply { setName(ENTITY_NAME) }
        }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return
        content.addEntity(builtEntity)
        entity = builtEntity
        placeAtEye(builtEntity)
        Log.i(TAG, "$LOG_PREFIX: 立方体已挂到容器（材质 $MATERIAL_UNDER_TEST）")
    }

    /** 摆到真实头姿正前方 [CUBE_DISTANCE_M] 处，绕 Y 轴偏航 [CUBE_YAW_RAD]。 */
    private fun placeAtEye(target: ModelEntity) {
        headPoseSource.start()
        val eye = headPoseSource.current() ?: HmdPoseSource.DEFAULT_HEAD_POSE
        val forward = eye.forward.toVector3().normalize()
        val center = eye.positionM.toVector3() + forward * CUBE_DISTANCE_M
        // 绕 Y 轴偏航的四元数（轴角展开）：(0, sin(θ/2), 0, cos(θ/2))，θ 取 [CUBE_YAW_RAD]。
        val halfYaw = CUBE_YAW_RAD * 0.5f
        val cubeQuat = Quat(0f, sin(halfYaw), 0f, cos(halfYaw)).normalize()
        val transform = target.components[TransformComponent::class.java] ?: return
        transform.setPosition(center)
        transform.setScaleVector(Vector3(1f, 1f, 1f))
        transform.setQuaternion(cubeQuat)
    }

    /** 从资产包加载被测材质；失败只记日志并返回 `null`。 */
    private fun loadMaterial(): ShaderGraphMaterial? {
        val bundle = runCatching { AssetBundle.load(BUNDLE_URL) }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return null
        return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, MATERIAL_UNDER_TEST) }
            .onFailure {
                Log.w(
                    TAG,
                    "$LOG_PREFIX: loadFromAssetBundle($MATERIAL_UNDER_TEST) 失败 -> " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }
            .getOrNull()
    }
}

/**
 * 6 面立方体（24 顶点，每面独立法线）。
 *
 * 法线映射成颜色后 6 面 6 色：+X 红 / -X 青 / +Y 绿 / -Y 紫 / +Z 蓝 / -Z 黄。
 * 每面 4 顶点 + 2 个三角形；绕向不影响（材质关剔除），但按"从外部看逆时针"排。
 *
 * @return 半尺寸 [CUBE_HALF_SIZE_M] 的立方体模型
 */
private fun createNormalProbeCubeMeshModel(): MeshModel {
    val h = CUBE_HALF_SIZE_M
    // 6 面法线：+X / -X / +Y / -Y / +Z / -Z
    val faceNormals = listOf(
        Vector3(1f, 0f, 0f),
        Vector3(-1f, 0f, 0f),
        Vector3(0f, 1f, 0f),
        Vector3(0f, -1f, 0f),
        Vector3(0f, 0f, 1f),
        Vector3(0f, 0f, -1f),
    )
    // 每面 4 个角点（从外部看逆时针）
    val faceCorners = listOf(
        listOf(Vector3(h, -h, -h), Vector3(h, h, -h), Vector3(h, h, h), Vector3(h, -h, h)),
        listOf(Vector3(-h, -h, h), Vector3(-h, h, h), Vector3(-h, h, -h), Vector3(-h, -h, -h)),
        listOf(Vector3(-h, h, -h), Vector3(-h, h, h), Vector3(h, h, h), Vector3(h, h, -h)),
        listOf(Vector3(-h, -h, h), Vector3(-h, -h, -h), Vector3(h, -h, -h), Vector3(h, -h, h)),
        listOf(Vector3(-h, -h, h), Vector3(h, -h, h), Vector3(h, h, h), Vector3(-h, h, h)),
        listOf(Vector3(h, -h, -h), Vector3(-h, -h, -h), Vector3(-h, h, -h), Vector3(h, h, -h)),
    )
    val positions = ArrayList<Vector3>(24)
    val normals = ArrayList<Vector3>(24)
    val colors = ArrayList<Color4>(24)
    val indices = ArrayList<Int>(36)
    for (face in 0 until 6) {
        val base = face * 4
        val normal = faceNormals[face]
        val corners = faceCorners[face]
        for (corner in 0 until 4) {
            positions += corners[corner]
            normals += normal
            colors += Color4(1f, 1f, 1f, 1f)
        }
        indices += base + 0
        indices += base + 1
        indices += base + 2
        indices += base + 0
        indices += base + 2
        indices += base + 3
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/**
 * 立方体的对称包围盒（半尺寸 × 1.05 余量）。
 *
 * 必须对称：包围盒参与 `inputs:space = "object"` 的原点（BUG-0118），
 * 写偏了会让法线（以及后续的位置）整体带偏移。
 */
private fun cubeBoundingBox(): BoundingBox {
    val e = CUBE_HALF_SIZE_M * 1.05f
    // 盒心必须在实体原点（`BoundingBox(中心, 半尺寸)`；KB C77 / BUG-0164）
    return BoundingBox(Vector3.ZERO, Vector3(e, e, e))
}

/**
 * 立方体半尺寸（米）。0.25 m 在 1.0 m 外张角约 28°，够看清又不贴脸。
 *
 * 文件级：`TerrainChunkShaderProbe` 的 [createNormalProbeCubeMeshModel] 与
 * [cubeBoundingBox] 是同文件函数，访问不到 object 的 `private` 成员，故提到文件级。
 */
private const val CUBE_HALF_SIZE_M = 0.25f
