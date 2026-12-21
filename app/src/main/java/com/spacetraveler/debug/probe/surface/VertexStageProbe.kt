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
 * 顶点着色器阶段的一次性探针（ADR-0022 §2「序 3」欠的那一笔）。
 *
 * ## 它回答的唯一问题
 *
 * `Custom Function` 节点能不能在**顶点着色器**阶段求值，并把结果经
 * `Geometry Modifier` 的 `color` 端口写进顶点色的插值通道、片元用 `Geom Color` 读回。
 *
 * ## 结论（2026-11-19，`模拟器已验证`）
 *
 * **能。** 全链路通。这条通路成立意味着：地形自阴影（「地平线遮挡」）可以在
 * GPU 顶点阶段算 —— 太阳方向转动时**不需要** CPU 重建网格、不需要
 * `replaceWithMeshModel` 上传（后者实测 625 顶点 9.29 ms，36 块合计约 335 ms）。
 *
 * `.usda` 侧唯一正确的 material 端口名是 `token outputs:spatial:vertex.connect`
 * （**不是** `mtlx:` 前缀）。写错会让整份材质从 bundle 里静默消失 —— 详见
 * `VertexStageScene.usda` 头注释。
 *
 * ## 判据（为什么顶点 hash 能区分阶段）
 *
 * 材质里的函数 `vertexProbe`（`vertexProbe.glsl`）用 **object 空间位置** 做
 * `floor(position * 4.0)` 的 hash。立方体只有 8 个唯一角点位置，所以：
 *
 * | 实际执行阶段 | 出图形态 |
 * | --- | --- |
 * | 顶点（实测） | 每面两个大三角形的线性插值渐变（Gouraud），面内有明显的对角分界 |
 * | 片元（若被平台降级） | `floor(position * 4.0)` 在面内切出 2×2 细密格子 |
 * | 完全没生效 | 网格自带顶点色（本探针传纯白） |
 *
 * 三种形态差别极大，一次截图即可归因。
 *
 * 实测数据（A/B 差异区）：面内 r 通道相邻差中位 4 / 90 分位 14（平滑，无硬格）；
 * sRGB 均值 (150, 188, 131) = 线性 (0.30, 0.50, 0.25)，b 正是哨兵 0.25、
 * g 正是侧面法线 `0*0.5+0.5`。
 */
object VertexStageProbe {

    /**
     * 探针总开关。
     *
     * 2026-11-19 **已验完，保持 `false`**：顶点阶段通路已在模拟器上取证
     * （Gouraud 渐变 + 哨兵色 0.25 + 面内平滑梯度），结论见本文件头注释与
     * `docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0.7。
     * 立方体摆在眼前 1.2 m 处会挡视野，需要复验时改回 `true` 重装即可，
     * 不要让它进入产品画面。
     */
    const val ATTACHED = false

    /** 日志标签（与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀，与其它探针区分。 */
    private const val LOG_PREFIX = "VERTEX-STAGE"

    /** 实体名（从实体列表里一眼认出来）。 */
    private const val ENTITY_NAME = "VertexStageProbe"

    /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
    private const val BUNDLE_URL = "asset://editor-asset.bundle"

    /** 被测材质全路径（bundle 内全路径，叶子名不行，KB 06 §4.0.3）。 */
    private const val MATERIAL_UNDER_TEST =
        "VertexStageScene/Root/VertexStageA/VertexStageMaterialA"

    /** 立方体到眼睛的距离（米）：1.2 m 外张角约 24°，够看清面内渐变又不贴脸。 */
    private const val CUBE_DISTANCE_M = 1.2f

    /** 绕 Y 轴偏航角（弧度）：让 +Z 与 +X 两面同时进视野，一次看两个面的分界。 */
    private val CUBE_YAW_RAD = Math.toRadians(30.0).toFloat()

    /** 头姿来源（唯一读 `com.pico.spatial.tracking.*` 的地方在 [HmdPoseSource] 内部）。 */
    private val headPoseSource = HmdPoseSource()

    /** 当前挂着的容器；换了就说明旧实体已不在画面上，必须重挂。 */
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
     * @param content 场景内容容器（由调用方提供；本对象只持有引用用于判重）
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

    /**
     * 建网格、加载材质、摆到眼前；任一步失败只记日志，不把场景搞黑。
     *
     * @param content 要插入实体的容器
     */
    private fun placeCube(content: SpatialViewContent) {
        if (cubeMesh == null) {
            cubeMesh = runCatching {
                MeshResource.createWithMeshModel(
                    createVertexProbeCubeMeshModel(),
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

    /**
     * 摆到真实头姿正前方 [CUBE_DISTANCE_M] 处，绕 Y 轴偏航 [CUBE_YAW_RAD]。
     *
     * @param target 要摆的实体
     */
    private fun placeAtEye(target: ModelEntity) {
        headPoseSource.start()
        val eye = headPoseSource.current() ?: HmdPoseSource.DEFAULT_HEAD_POSE
        val forward = eye.forward.toVector3().normalize()
        val center = eye.positionM.toVector3() + forward * CUBE_DISTANCE_M
        // 绕 Y 轴偏航的四元数（轴角展开）：(0, sin(θ/2), 0, cos(θ/2))。
        val halfYaw = CUBE_YAW_RAD * 0.5f
        val cubeQuat = Quat(0f, sin(halfYaw), 0f, cos(halfYaw)).normalize()
        val transform = target.components[TransformComponent::class.java] ?: return
        transform.setPosition(center)
        transform.setScaleVector(Vector3(1f, 1f, 1f))
        transform.setQuaternion(cubeQuat)
    }

    /**
     * 从资产包加载被测材质。
     *
     * @return 材质；加载失败时返回 `null`（只记日志，不抛）
     */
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
 * 6 面立方体（24 顶点，每面独立法线，顶点色**必须是白色**）。
 *
 * 顶点色在这里是必要的：`Geometry Modifier` 写 `color` 的前提是
 * 网格本身带顶点色属性（引擎侧 `#if defined(HAS_ATTRIBUTE_COLOR)`，
 * 见 `mx_geometrymodifier_vertexshader.glsl`）。白色同时充当"顶点阶段没生效"的对照：
 * 那样 `Geom Color` 读回的就是白色。
 *
 * @return 半尺寸 [VERTEX_PROBE_HALF_SIZE_M] 的立方体模型
 */
private fun createVertexProbeCubeMeshModel(): MeshModel {
    val h = VERTEX_PROBE_HALF_SIZE_M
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
 * 必须对称：包围盒参与 `inputs:space = "object"` 的原点（BUG-0118）。
 *
 * @return 对称包围盒
 */
private fun cubeBoundingBox(): BoundingBox {
    val e = VERTEX_PROBE_HALF_SIZE_M * 1.05f
    // 盒心必须在实体原点（`BoundingBox(中心, 半尺寸)`；KB C77 / BUG-0164）
    return BoundingBox(Vector3.ZERO, Vector3(e, e, e))
}

/**
 * 立方体半尺寸（米）。
 *
 * 文件级常量：object 内的私有成员与文件级函数互相访问不到，故提到文件级。
 */
private const val VERTEX_PROBE_HALF_SIZE_M = 0.25f
