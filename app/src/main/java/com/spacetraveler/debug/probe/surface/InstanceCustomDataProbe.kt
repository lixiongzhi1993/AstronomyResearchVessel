package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.tablet.HmdPoseSource

/**
 * R0 探针 V1+V2：顶点着色器读 `instancecustomdata` + `modelPositionOffset` 逐实例位移
 * （`seamless-landing-v3-continuous-cdlod.md` §7「决定生死的探针」）。
 *
 * ## 它回答的唯一问题
 *
 * `instancecustomdata` 节点能不能在**顶点着色器**阶段求值，把逐实例 float 喂给
 * `Geometry Modifier` 的 `modelPositionOffset`（object space 位移）——这是 v3
 * 「共享网格 + MeshInstancesResource + 顶点 morph」整条路线的地基。
 *
 * ## 判据（3 个 transform 相同的实例，customData[0] = 0 / 0.2 / 0.4）
 *
 * | 现象 | 归因 |
 * | --- | --- |
 * | 3 个立方体沿 +X 排开（间距 0.2 m），颜色黑→红 | V1+V2 全通 |
 * | 1 个红色立方体（重叠） | 片元通、顶点读 customData 失败 / 位移不生效 |
 * | 1 个黑色立方体（默认色） | 全不通 |
 *
 * 3 个实例的 `transform` **完全相同**，唯一差异是 customData[0]，所以「排开」
 * 只可能来自 modelPositionOffset，不会被 transform 掩盖。
 *
 * ## 真机 / 模拟器的差异（为什么这里必须上真机）
 *
 * 模拟器走宿主 GPU（RTX 4060 / Vulkan 1.3），着色器图通道已验（KB 06 §4.0.3）；
 * 真机是 Adreno GPU，`getInstanceCustomData` 在顶点阶段的注入与编译由引擎 + driver
 * 决定。**模拟器能验语法与连线，验不了 Adreno 的顶点阶段行为。** 故本探针
 * ATTACHED 期间先在模拟器排语法错，再上真机取 V1/V2 结论。
 */
object InstanceCustomDataProbe {

    /**
     * 探针总开关。R0 取证期间保持 `true`（挂载 3 个立方体在眼前 1.2 m 处），
     * 取证完成后改回 `false` 并重装，不要让它长期占视野。
     */
    const val ATTACHED = false

    /** 日志标签（与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀，与其它探针区分。 */
    private const val LOG_PREFIX = "INSTANCE-CUSTOMDATA"

    /** 实体名（从实体列表里一眼认出来）。 */
    private const val ENTITY_NAME = "InstanceCustomDataProbe"

    /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
    private const val BUNDLE_URL = "asset://editor-asset.bundle"

    /** 被测材质全路径（bundle 内全路径，叶子名不行，KB 06 §4.0.3）。 */
    private const val MATERIAL_UNDER_TEST =
        "InstanceCustomDataScene/Root/InstanceCustomDataA/InstanceCustomDataMaterial"

    /** 立方体到眼睛的距离（米）。 */
    private const val CUBE_DISTANCE_M = 1.2f

    /** 共享立方体边长（米）：一个实例一个立方体，位移差 0.2 m 看得清。 */
    private const val CUBE_SIZE_M = 0.15f

    /** 逐实例自定义数据槽位：0..16，本探针只用第 0 槽。 */
    private const val CUSTOM_DATA_COUNT = 16

    /** 3 个实例的 customData[0] 值（米）：位移量 + 红色强度。 */
    // 乱序实验：若顶点阶段按实例区分，应看到 3 个方块在 0.4/0.1/0.2 m；若读「最后一个/第一个」，
    // 会看到 1 个方块落在 0.2 m / 0.4 m，据此判定顶点阶段 customData 是否 per-instance。
    private val PROBE_OFFSETS_M = floatArrayOf(0.4f, 0.1f, 0.2f)

    /** 对照立方体边长（米）。 */
    private const val CONTROL_SIZE_M = 0.15f

    /** 对照立方体相对探针实体左移的间距（米）。 */
    private const val CONTROL_OFFSET_M = 0.5f

    /** 头姿来源（唯一读 `com.pico.spatial.tracking.*` 的地方在 [HmdPoseSource] 内部）。 */
    private val headPoseSource = HmdPoseSource()

    /** 当前挂着的容器；换了就说明旧实体已不在画面上，必须重挂。 */
    private var attachedContent: SpatialViewContent? = null

    /** 共享网格（进程内缓存，换容器时复用）。 */
    private var boxMesh: MeshResource? = null

    /** 被测材质（进程内缓存）。 */
    private var material: ShaderGraphMaterial? = null

    /** 实例集合资源（进程内缓存）。 */
    private var instancesResource: MeshInstancesResource? = null

    /** 场景里那一个实体。 */
    private var entity: ModelEntity? = null

    /**
     * 挂上探针（幂等，可反复调用）。
     *
     * @param content 场景内容容器（由调用方提供；本对象只持有引用用于判重）
     */
    fun attach(content: SpatialViewContent) {
        if (attachedContent === content) return
        attachedContent = content
        placeProbe(content)
    }

    /** 停止探针：取消头姿、清空引用（资源所有权在创建方，不 `close`）。 */
    fun stop() {
        headPoseSource.stop()
        attachedContent = null
        entity = null
        boxMesh = null
        material = null
        instancesResource = null
        Log.i(TAG, "$LOG_PREFIX: 已停止")
    }

    /**
     * 建共享网格、加载材质、组 3 个同 transform 实例、摆到眼前。
     * 任一步失败只记日志，不把场景搞黑。
     *
     * @param content 要插入实体的容器
     */
    private fun placeProbe(content: SpatialViewContent) {
        if (boxMesh == null) {
            boxMesh = runCatching {
                MeshResource.createBox(Vector3(CUBE_SIZE_M, CUBE_SIZE_M, CUBE_SIZE_M))
            }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 立方体网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        }
        if (material == null) {
            material = loadMaterial()
        }
        val mesh = boxMesh ?: run {
            Log.w(TAG, "$LOG_PREFIX: 网格缺失，探针跳过")
            return
        }
        val built = material ?: run {
            Log.w(TAG, "$LOG_PREFIX: 材质缺失，探针跳过（这条路径走不通）")
            return
        }
        built.setBlendingMode(BlendingMode.OPAQUE)
        built.setCullingMode(MaterialCullingMode.NONE)

        // 3 个实例：transform 完全相同，唯一差异是 customData[0]（位移量）。
        val instances = PROBE_OFFSETS_M.mapIndexed { index, offsetM ->
            val data = FloatArray(CUSTOM_DATA_COUNT)
            data[0] = offsetM
            MeshInstancesResource.Instance("icd_$index", sharedTransform(), data)
        }
        val resource = runCatching {
            MeshInstancesResource.create("icdProbe", CUSTOM_DATA_COUNT, instances)
        }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: MeshInstancesResource.create 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: run {
            Log.w(TAG, "$LOG_PREFIX: 实例集合缺失，探针跳过")
            return
        }
        instancesResource = resource

        val builtEntity = runCatching {
            ModelEntity(mesh = mesh, material = built).apply {
                setName(ENTITY_NAME)
                // 关键绑定：把实例集合挂到 ModelComponent.meshInstances。
                val modelComponent = components[ModelComponent::class.java]
                if (modelComponent == null) {
                    Log.w(TAG, "$LOG_PREFIX: ModelComponent 不在组件表（meshInstances 未绑定）")
                } else {
                    modelComponent.meshInstances = resource
                    Log.i(TAG, "$LOG_PREFIX: 绑定 meshInstances 成功")
                }
            }
        }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return

        content.addEntity(builtEntity)
        entity = builtEntity
        placeAtEye(builtEntity)
        // 可见性必须在 addEntity 之后设置：addEntity 前设的 isVisible 可能被引擎重置。
        builtEntity.components[ModelComponent::class.java]?.isVisible = true
        placeControl(content, builtEntity)
        placeInstancesControl(content, builtEntity)
        val pos = builtEntity.components[TransformComponent::class.java]?.position
        Log.i(
            TAG,
            "$LOG_PREFIX: 已挂 3 实例（offset=0/0.2/0.4 m，材质 $MATERIAL_UNDER_TEST），" +
                "实体位置=(${pos?.x}, ${pos?.y}, ${pos?.z})，" +
                "addEntity 后 isVisible=${builtEntity.components[ModelComponent::class.java]?.isVisible}",
        )
    }

    /**
     * 3 个实例共用的 transform：真实头姿正前方 [CUBE_DISTANCE_M] 处，无旋转无缩放。
     *
     * 位移差异只来自 customData[0]，所以这里必须完全一致。
     */
    private fun sharedTransform(): Transform {
        return Transform(Vector3.ZERO, EulerAngles(0f, 0f, 0f), Vector3(1f, 1f, 1f))
    }

    /**
     * 把实体整体摆到真实头姿正前方 [CUBE_DISTANCE_M] 处。
     *
     * 注意：实例的 modelPositionOffset 是 object space 位移，叠加在实体 transform 之上，
     * 所以这里只要摆一次实体位置，3 个实例的 X 位移差就沿实体的 +X 轴展开。
     *
     * @param target 要摆的实体
     */
    private fun placeAtEye(target: ModelEntity) {
        headPoseSource.start()
        val eye = headPoseSource.current() ?: HmdPoseSource.DEFAULT_HEAD_POSE
        val forward = eye.forward.toVector3().normalize()
        val center = eye.positionM.toVector3() + forward * CUBE_DISTANCE_M
        val transform = target.components[TransformComponent::class.java] ?: return
        transform.setPosition(center)
        transform.setScaleVector(Vector3(1f, 1f, 1f))
    }

    /**
     * 挂一个**对照立方体**：普通 `UnlitMaterial` 亮绿，不用 meshInstances、不用 ShaderGraph，
     * 摆在探针实体左侧 0.5 m。用于把「基础渲染通不通」与「ShaderGraph+instances 通不通」分开归因：
     * 截图里看到绿方块 = 渲染管线本身没问题，问题在材质/实例；看不到 = 位置/可见性问题。
     *
     * @param content 探针挂载的同一容器
     * @param probe 已挂到场景的探针实体（用它的位置偏移）
     */
    private fun placeControl(content: SpatialViewContent, probe: ModelEntity) {
        val mesh = MeshResource.createBox(Vector3(CONTROL_SIZE_M, CONTROL_SIZE_M, CONTROL_SIZE_M))
        val material = UnlitMaterial.create().apply { setBaseColor(Color4(0f, 1f, 0f, 1f)) }
        val control = ModelEntity(mesh, material).apply { setName("InstanceCustomDataControl") }
        val probePos = probe.components[TransformComponent::class.java]?.position ?: return
        control.components[TransformComponent::class.java]?.setPosition(
            Vector3(probePos.x - CONTROL_OFFSET_M, probePos.y, probePos.z),
        )
        control.components[ModelComponent::class.java]?.isVisible = true
        runCatching { content.addEntity(control) }
            .onFailure { Log.w(TAG, "$LOG_PREFIX: 对照实体挂载失败 -> ${it.javaClass.simpleName}: ${it.message}") }
        Log.i(TAG, "$LOG_PREFIX: 对照绿方块已挂（位置=(${probePos.x - CONTROL_OFFSET_M}, ${probePos.y}, ${probePos.z})）")
    }

    /**
     * 挂一个**实例对照立方体**：`UnlitMaterial` 亮蓝 + `MeshInstancesResource`（3 实例，
     * customData[0]=0/0.2/0.4），摆在探针实体右侧 0.5 m。
     *
     * 它把「meshInstances 能不能渲染多个实例」与「ShaderGraph 顶点位移材质能不能渲染」
     * 分开归因：UnlitMaterial 不读 customData、不做顶点位移，所以 3 个实例会**重叠成一个**；
     * 只要能看到亮蓝方块，就说明 meshInstances 这条渲染通路本身没问题，问题出在 ShaderGraph
     * 材质（`ND_geometrymodifier_vertexshader` / 顶点读 customData）。看不到 = meshInstances 本身不渲染。
     *
     * @param content 探针挂载的同一容器
     * @param probe 已挂到场景的探针实体（用它的位置偏移）
     */
    private fun placeInstancesControl(content: SpatialViewContent, probe: ModelEntity) {
        val mesh = MeshResource.createBox(Vector3(CONTROL_SIZE_M, CONTROL_SIZE_M, CONTROL_SIZE_M))
        val material = UnlitMaterial.create().apply { setBaseColor(Color4(0f, 0f, 1f, 1f)) }
        // 排开实验：3 个实例用**不同 transform**（沿 +X 排开 -0.2/0/0.2 m），customData 全 0。
        // 若看到 3 个分离蓝方块 → MeshInstancesResource 确实渲染了 3 个实例（红探针只出 1 个
        // 就锁定是「顶点阶段 customData 不区分」）；若仍只有 1 个 → meshInstances 只提交了 1 个实例。
        val instances =
            (0 until 3).map { index ->
                val data = FloatArray(CUSTOM_DATA_COUNT)
                val offsetX = (index - 1) * 0.2f
                MeshInstancesResource.Instance(
                    "ctl_$index",
                    Transform(Vector3(offsetX, 0f, 0f), EulerAngles(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                    data,
                )
            }
        val resource = MeshInstancesResource.create("ctlInstances", CUSTOM_DATA_COUNT, instances)
        val control = ModelEntity(mesh, material).apply {
            setName("InstanceCustomDataInstancesControl")
            components[ModelComponent::class.java]?.meshInstances = resource
        }
        val probePos = probe.components[TransformComponent::class.java]?.position ?: return
        control.components[TransformComponent::class.java]?.setPosition(
            Vector3(probePos.x + CONTROL_OFFSET_M, probePos.y, probePos.z),
        )
        control.components[ModelComponent::class.java]?.isVisible = true
        runCatching { content.addEntity(control) }
            .onFailure { Log.w(TAG, "$LOG_PREFIX: 实例对照挂载失败 -> ${it.javaClass.simpleName}: ${it.message}") }
        Log.i(TAG, "$LOG_PREFIX: 实例对照蓝方块已挂（位置=(${probePos.x + CONTROL_OFFSET_M}, ${probePos.y}, ${probePos.z})）")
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
