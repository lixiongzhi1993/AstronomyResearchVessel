package com.spacetraveler.debug.probe.surface

import android.graphics.Bitmap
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
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.tablet.HmdPoseSource
import kotlin.math.cos
import kotlin.math.sin

/**
 * 顶点阶段**贴图采样**探针（ADR-0022 §2.2「路径 C」的前置验证）。
 *
 * ## 它回答的唯一问题
 *
 * 顶点着色器里能不能 `texture()` 采样贴图？
 *
 * 地形自阴影要彻底摘掉 CPU，就必须让每个顶点自己去一张高度场里查邻域高度
 * （水平扫一圈，取最大仰角）。`Geometry Modifier` 是能跑的（2026-11-19 已验），
 * 但它能读的输入只有位置 / 法线 / 顶点色 —— 没有 UV、没有贴图。若顶点阶段根本
 * 采不了样，就只能退回「建块时 CPU 算 4 个方位的 skyline 塞进顶点色」
 * （ADR-0022 §2.2.1 路径 B）。
 *
 * ## 结论（2026-11-19，`模拟器已验证`）
 *
 * **能。** 顶点着色器可以 `texture()` 采样，而且 UV 可以由 object 空间 position 现造
 * （`MeshModel` 没有 UV 通道，`ND_texcoord_vector2` 恒为 0，所以必须自己造）。
 * ⇒ ADR-0022 §2.2.1 **路径 C 可走**：地形块只需上传一张高度场贴图，CPU 不再逐顶点算遮挡。
 *
 * 实测判据（同一张 64×64 四色贴图，`closest` 滤波）：
 *
 * | 立方体 | 采样阶段 | 观测 |
 * | --- | --- | --- |
 * | 中（`VertexTextureMaterialA`） | 片元 | 纯色硬边象限：红 5 862 / 绿 3 158 / 蓝 1 281 像素，量化色全为 `(224,0,0)` 一类饱和值 |
 * | 右（`VertexTextureMaterialB`） | 顶点 | **无纯色**（红 979、绿 0、蓝 0），量化色全是混合值 `(224,0,128)` `(192,160,0)` `(160,0,192)` `(224,128,0)`，沿行连续渐变 |
 *
 * 两条判据互斥：若右块其实在片元阶段跑，它也会像中块一样出硬边纯色；
 * 若它没采样（`image` 输出默认值），会是纯黑。**"渐变 + 无纯色"只有顶点插值能解释。**
 *
 * ## 三个立方体（左侧多一个品红基准）
 *
 * 左 = `ProbeScene` 的纯品红老材质（2026-11-14 已验能出图），只用来证明"实体确实在画面上"。
 * 缺了它，"看不见东西"会同时对应"摆位坏了"和"新材质不出图"两种互斥原因。
 *
 * **踩过的坑（值得记住）**：第一版只用 4×4 贴图 + 两个立方体，拍出来两块都是
 * 单色 `(212,216,148)` —— 小到 4×4 的贴图在运行期拿不到有效 texel（`texture_raw`
 * 只有 48 B），看图像贴图没生效。换成 64×64 后立刻出四色象限。**以后验贴图类通道，
 * 贴图别小于 64×64。**
 *
 * ## 编译期前提（已核实）
 *
 * `spatialbundle pack` 退出码 0、`AssetInfo.json` 里同时有 `VertexTextureMaterialA`
 * 与 `VertexTextureMaterialB` 的 `materialinstance` + `shader` 条目、贴图以
 * `texture` / `texture_raw` 两条进 bundle。
 *
 * ## 第二轮：P0「运行时能不能换图」（2026-11-19，`模拟器已验证`）
 *
 * **能。** 入口是泛型 `material.setParameter("<image 节点名>_file", TextureResource.create(bitmap))`
 * —— 写 `setTextureParameter` 编译不过。同一机位、同一材质，只换塞进去的位图：
 * 塞 64×64 黑白横条 ⇒ 中立方体区域白 141 485 + 黑 35 631 px；塞 64×64 纯蓝 ⇒
 * **纯蓝 165 904 px**（全画面纯蓝 0 → 165 904），且只影响设了参数的那一份材质。
 *
 * 三条坑（详细版见 KB 06 §4.0.10）：
 *
 * 1. `getParameterNames()` **返回空数组** —— 参数名只能在打包产物的 `.parameterinfo`
 *    里抄，运行期无法自查。
 * 2. **回读不能当证据**：`getParameter<TextureResource>(name)` 是回声，set 过就非空。
 * 3. **采样器设置来自 `.usda`**（`filtertype` / `addressmode`），换图不会改它。
 */
object VertexTextureProbe {

    /**
     * 探针总开关。
     *
     * 2026-11-19 两轮都验完（顶点采样 + P0 运行时换图），验完时是 `false`。
     * 三个立方体摆在眼前会挡住整个视野，绝不能留在产品画面里；
     * 冷启验证要带 `--ez com.spacetraveler.extra.OPEN_STAGE true`（否则停在 2D 首页，KB C57）。
     *
     * **当前为 `false`**：2026-11-19 的 P0（运行时换图）、P1（节点输入可写）都已验完，
     * 三根立方体不能再留在产品画面里。要复验就临时改回 `true`。
     */
    const val ATTACHED = false

    /** 日志标签（与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀，与其它探针区分。 */
    private const val LOG_PREFIX = "VERTEX-TEXTURE"

    /** 基准实体名（已知能出图的品红材质，只用来证明"实体确实在画面上"）。 */
    private const val ENTITY_CONTROL_NAME = "VertexTextureProbeControl"

    /** 对照实体名。 */
    private const val ENTITY_FRAGMENT_NAME = "VertexTextureProbeFragment"

    /** 实验实体名。 */
    private const val ENTITY_VERTEX_NAME = "VertexTextureProbeVertex"

    /** 地平线图接线探针实体名（第三根立方体，2026-11-19）。 */
    private const val ENTITY_HORIZON_WIRING_NAME = "VertexTextureProbeHorizonWiring"

    /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
    private const val BUNDLE_URL = "asset://editor-asset.bundle"

    /**
     * 基准材质：纯品红（`ProbeScene` 里的老材质，2026-11-14 已验能出图）。
     *
     * 它的存在是为了把"没画出来"拆成两种互斥原因：**摆位/可见性坏了**，还是
     * **新材质本身不出图**。缺了这个基准，两种情况的画面都只是"看不见东西"。
     */
    private const val MATERIAL_CONTROL = "ProbeScene/Root/ProbePlane/ProbeMaterial"

    /** 对照材质：片元阶段采样同一张贴图。 */
    private const val MATERIAL_FRAGMENT_SIDE =
        "VertexTextureScene/Root/VertexTextureA/VertexTextureMaterialA"

    /** 实验材质：顶点阶段采样同一张贴图。 */
    private const val MATERIAL_VERTEX_SIDE =
        "VertexTextureScene/Root/VertexTextureB/VertexTextureMaterialB"

    /**
     * 地平线图接线材质（2026-11-19）。
     *
     * 判据见 `horizonWiring.glsl`：R = 贴图红通道（测"贴图能否当参数进 Custom Function"），
     * G = 点积（测节点图里能不能算 UV），B = 常量 0.5（测这份着色器确实在跑）。
     */
    private const val MATERIAL_HORIZON_WIRING =
        "VertexTextureScene/Root/HorizonWiring/HorizonWiringMaterial"

    /**
     * 立方体面心到眼睛的距离（米）。
     *
     * 取 1.8 m 而不是更近：三个立方体并排横跨约 1.1 m，1.8 m 处张角约 33°，
     * 模拟器视场不论偏 45° 还是 60° 都能整排进画面（1.2 m 时张角 46°，窄视场会切掉两侧）。
     */
    private const val CUBE_DISTANCE_M = 1.8f

    /** 相邻立方体中心的横向间隔（米）：0.55 × 2 + 0.4 边长 = 1.5 m 总宽，互不遮挡。 */
    private const val CUBE_SIDE_OFFSET_M = 0.55f

    /** 绕 Y 轴偏航角（弧度）：让 +Z 与 +X 两面同时进视野，一次看两个面的采样结果。 */
    private val CUBE_YAW_RAD = Math.toRadians(30.0).toFloat()

    /** 头姿来源（唯一读 `com.pico.spatial.tracking.*` 的地方在 [HmdPoseSource] 内部）。 */
    private val headPoseSource = HmdPoseSource()

    /** 当前挂着的容器；换了就说明旧实体已不在画面上，必须重挂。 */
    private var attachedContent: SpatialViewContent? = null

    /** 立方体网格（进程内缓存，三个实体共用一份）。 */
    private var cubeMesh: MeshResource? = null

    /** 基准材质（纯品红，进程内缓存）。 */
    private var controlMaterial: ShaderGraphMaterial? = null

    /** 对照材质（进程内缓存）。 */
    private var fragmentSideMaterial: ShaderGraphMaterial? = null

    /** 实验材质（进程内缓存）。 */
    private var vertexSideMaterial: ShaderGraphMaterial? = null

    /** 地平线图接线材质（进程内缓存，2026-11-19）。 */
    private var horizonWiringMaterial: ShaderGraphMaterial? = null

    /** 场景里那三个立方体实体。 */
    private val placedEntities = ArrayList<ModelEntity>(3)

    /**
     * 挂上两个立方体（幂等，可反复调用）。
     *
     * @param content 场景内容容器（由调用方提供；本对象只持有引用用于判重）
     */
    fun attach(content: SpatialViewContent) {
        if (attachedContent === content) return
        attachedContent = content
        placeCubes(content)
    }

    /** 停止探针：取消头姿、清空引用（资源所有权在创建方，不 `close`）。 */
    fun stop() {
        headPoseSource.stop()
        attachedContent = null
        placedEntities.clear()
        cubeMesh = null
        controlMaterial = null
        fragmentSideMaterial = null
        vertexSideMaterial = null
        Log.i(TAG, "$LOG_PREFIX: 已停止")
    }

    /**
     * 建网格、加载三份材质、摆到眼前；任一步失败只记日志，不把场景搞黑。
     *
     * 从左到右：**品红基准** / **片元采样** / **地平线图接线**（2026-11-19 起第三根换成了接线探针，
     * 顶点采样那一问已在 §4.0.9 验完）。
     *
     * @param content 要插入实体的容器
     */
    private fun placeCubes(content: SpatialViewContent) {
        val mesh = ensureCubeMesh() ?: run {
            Log.w(TAG, "$LOG_PREFIX: 网格缺失，探针跳过")
            return
        }
        val control = ensureMaterial(MATERIAL_CONTROL, controlMaterial) { controlMaterial = it }
        val fragment =
            ensureMaterial(MATERIAL_FRAGMENT_SIDE, fragmentSideMaterial) { fragmentSideMaterial = it }
        val wiring =
            ensureMaterial(MATERIAL_HORIZON_WIRING, horizonWiringMaterial) { horizonWiringMaterial = it }

        val eye = readEyePose()
        val forward = eye.forward.normalized()
        // 右向量 = forward × up（右手系；forward = −Z 时得到 +X）。
        val right = Vec3.cross(forward, WORLD_UP).normalized()
        val center = eye.positionM + forward * CUBE_DISTANCE_M

        // 绕 Y 轴偏航的四元数（轴角展开）：(0, sin(θ/2), 0, cos(θ/2))。
        val halfYaw = CUBE_YAW_RAD * 0.5f
        val cubeQuat = Quat(0f, sin(halfYaw), 0f, cos(halfYaw)).normalize()

        spawn(content, mesh, control, ENTITY_CONTROL_NAME, center - right * CUBE_SIDE_OFFSET_M, cubeQuat)
        spawn(content, mesh, fragment, ENTITY_FRAGMENT_NAME, center, cubeQuat)
        spawn(
            content,
            mesh,
            wiring,
            ENTITY_HORIZON_WIRING_NAME,
            center + right * CUBE_SIDE_OFFSET_M,
            cubeQuat,
        )

        // P0：运行时换图必须在实体建好之前试，这样"换了没生效"不会和"实体用了旧引用"混在一起。
        fragment?.let { probeRuntimeTextureBind(it) }
        // P1：节点输入能不能当参数写（决定地形自阴影的 UV 基向量怎么喂）。
        wiring?.let { probeNodeInputParameter(it) }

        Log.i(
            TAG,
            "$LOG_PREFIX: 已挂三个立方体（左=品红基准 $MATERIAL_CONTROL / 中=片元 " +
                "$MATERIAL_FRAGMENT_SIDE / 右=地平线接线 $MATERIAL_HORIZON_WIRING）",
        )
    }

    /**
     * P0 探针：运行时把一张**代码里造的**贴图塞进材质已有的贴图槽，看画面会不会换。
     *
     * ## 为什么用现成材质、不新建一个
     *
     * `VertexTextureMaterialA` 的 `image` 节点已经烘死了一张 64×64 四色图（红/绿/蓝/黄）。
     * 如果运行时能替换它，画面从"四色象限"变成"黑白横条"——**一次重装 APK 就能判**，
     * 不必回 Spatial Editor 重导 asset bundle（那是构建回合，改一次就够，不该拿来试错）。
     *
     * ## 判据
     *
     * 中立方体（片元采样）由四色象限 → **黑白横条** ⇒ `setTextureParameter` 生效。
     * 右立方体（顶点采样）由四块渐变色 → 黑白条的插值 ⇒ 顶点侧也跟着换。
     *
     * 日志三条：`参数名`（列出材质暴露的全部参数名，用来确认贴图槽在不在里面）、
     * `P0 setTextureParameter(<名>) -> <bool>`、`P0 回读 <名> -> <bool>`。
     *
     * @param material 片元侧材质（有烘死贴图的那一份）
     */
    private fun probeRuntimeTextureBind(material: ShaderGraphMaterial) {
        val names = runCatching { material.getParameterNames() }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: P0 getParameterNames 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
        Log.i(TAG, "$LOG_PREFIX: P0 参数名 = ${names?.joinToString(" | ") ?: "（拿不到）"}")

        // 候选名：先试"节点名_输入名"这种打包后的形态，再试裸节点名（大小写两版）。
        // 实测 `parameterinfo` 里是 `samplerParameters.Image_file`，所以第一条最可能中。
        val candidates = buildList {
            add(P0_TEXTURE_PARAMETER_NAME)
            names?.filter { it.contains("file", ignoreCase = true) }?.let { addAll(it) }
            add("Image")
            add("image")
        }.distinct()

        val bitmap = createRuntimeProbeBitmap()
        val texture = runCatching { TextureResource.create(bitmap) }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: P0 TextureResource.create 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: run {
            Log.w(TAG, "$LOG_PREFIX: P0 造贴图失败，跳过")
            return
        }

        for (name in candidates) {
            // 公开入口是泛型 `setParameter`：SDK 里 `setTextureParameter` 不是应用侧可见的方法，
            // 贴图只是 `setParameter` 的一个重载（字节码 `setParameter(String, TextureResource)`）。
            val applied = runCatching { material.setParameter(name, texture) }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: P0 setParameter($name) 抛 -> ${it.javaClass.simpleName}: ${it.message}")
            }.isSuccess
            val readBack = runCatching { material.getParameter<TextureResource>(name) }.getOrNull()
            Log.i(TAG, "$LOG_PREFIX: P0 setParameter($name) -> $applied，回读 -> ${readBack != null}")
            if (applied) {
                Log.i(TAG, "$LOG_PREFIX: P0 已绑定 $name（贴图 ${P0_TEXTURE_SIZE}×${P0_TEXTURE_SIZE} 纯蓝实心）")
                return
            }
        }
        Log.w(TAG, "$LOG_PREFIX: P0 全部候选名都没绑上，退：运行时换图不可用")
    }

    /**
     * P1 探针：**节点输入**能不能当材质参数写。
     *
     * ## 为什么这件事必须先验
     *
     * 地形自阴影的贴图 UV 必须由片元位置算出来：`uv = dot(objectPosition, 基向量) + 偏移`。
     * 其中"基向量"和"偏移"都是**逐块**（甚至逐次重烘）变化的量：
     *
     * - 写进 GLSL 常量：换块就错，整片阴影相对地面平移；
     * - 走 CustomFunction 端口：节点图要反过来读自己的输入端口，形成自引用，打包能不能过未知；
     * - 走节点输入（本探针）：`.parameterinfo` 的 `uniformValues` 里 `EastDot_in2` 本身就是
     *   一个可写参数（`Type 6` = float3），若 SDK 接受 `setParameter("EastDot_in2", Vector3)`，
     *   这条路最干净——不需要额外端口，也不自引用。
     *
     * ## 判据
     *
     * 把 `EastDot.in2` 从 `(1,0,0)` 改成 `(0,1,0)`：接线立方体的 **G 通道渐变从"左右"变成"上下"**。
     * 只改一个参数值、不动任何代码路径，所以"变了"只可能是这个参数真的写进去了。
     * 若日志里 `-> false` 或抛异常，则这条路不通，UV 只能退回 CustomFunction 端口自引用。
     *
     * @param material 接线材质（`EastDot.in2` 预设为 `(1,0,0)`）
     */
    private fun probeNodeInputParameter(material: ShaderGraphMaterial) {
        val applied = runCatching { material.setParameter(P1_NODE_INPUT_NAME, Vector3(0f, 1f, 0f)) }
            .onFailure {
                Log.w(TAG, "$LOG_PREFIX: P1 setParameter($P1_NODE_INPUT_NAME) 抛 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .isSuccess
        val readBack = runCatching { material.getParameter<Vector3>(P1_NODE_INPUT_NAME) }.getOrNull()
        Log.i(
            TAG,
            "$LOG_PREFIX: P1 setParameter($P1_NODE_INPUT_NAME, (0,1,0)) -> $applied，" +
                "回读 -> ${readBack?.let { "(${it.x},${it.y},${it.z})" } ?: "null"}",
        )
    }

    /**
     * 造一张 64×64 的**纯蓝**贴图。
     *
     * 为什么是纯蓝实心而不是横条：判据要能"一眼数出来"。原贴图是红/绿/蓝/黄四象限，
     * 而"纯蓝（`(0,0,255)`）"在整幅画面里本来只有个位数像素（星空里的蓝星）。
     * 绑定一旦生效，中立方体整面会变成纯蓝 ⇒ **数千个纯蓝像素**，与"没生效"差三个数量级，
     * 不依赖任何前景/背景分离。横条不行：画面本身就有黑白结构，数不清。
     *
     * 64×64 是实测下限（4×4 在运行期拿不到有效 texel，见 KB 06 §4.0.9）。
     *
     * @return 可交给 `TextureResource.create` 的位图
     */
    private fun createRuntimeProbeBitmap(): Bitmap =
        Bitmap.createBitmap(P0_TEXTURE_SIZE, P0_TEXTURE_SIZE, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.BLUE)
        }

    /**
     * 取（或建）立方体网格。
     *
     * @return 网格；建件失败时返回 `null`
     */
    private fun ensureCubeMesh(): MeshResource? {
        cubeMesh?.let { return it }
        val built = runCatching {
                MeshResource.createWithMeshModel(
                    createWhiteCubeMeshModel(),
                    cubeBoundingBox(),
                    ENTITY_VERTEX_NAME,
                )
            }
            .onFailure {
                Log.w(TAG, "$LOG_PREFIX: 立方体网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull()
        cubeMesh = built
        return built
    }

    /**
     * 加载一份材质并交给 [keep] 缓存。
     *
     * @param materialPath bundle 内全路径（叶子名不行，KB 06 §4.0.3）
     * @param cached 上次加载成功的实例；非 `null` 时直接复用（本进程只 `AssetBundle.load` 一次）
     * @param keep 成功时把材质写回调用方的字段
     * @return 材质；加载失败时返回 `null`（只记日志，不抛）
     */
    private fun ensureMaterial(
        materialPath: String,
        cached: ShaderGraphMaterial?,
        keep: (ShaderGraphMaterial) -> Unit,
    ): ShaderGraphMaterial? {
        if (cached != null) return cached
        val bundle = runCatching { AssetBundle.load(BUNDLE_URL) }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return null
        val loaded = runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, materialPath) }
            .onFailure {
                Log.w(
                    TAG,
                    "$LOG_PREFIX: loadFromAssetBundle($materialPath) 失败 -> " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }
            .getOrNull() ?: return null
        loaded.setBlendingMode(BlendingMode.OPAQUE)
        loaded.setCullingMode(MaterialCullingMode.NONE)
        keep(loaded)
        return loaded
    }

    /**
     * 读一次眼位；没有可信头姿时退回 [HmdPoseSource.DEFAULT_HEAD_POSE]。
     *
     * @return 摆位用的头姿（米，Stage 坐标）
     */
    private fun readEyePose(): com.spacetraveler.tablet.HeadPose {
        headPoseSource.start()
        return headPoseSource.current() ?: HmdPoseSource.DEFAULT_HEAD_POSE
    }

    /**
     * 建一个立方体实体并摆到指定位置。
     *
     * @param content 容器
     * @param mesh 共用网格
     * @param material 该立方体绑定的材质；`null` 时跳过（另一半仍能出图，判据依旧成立）
     * @param name 实体名
     * @param center 立方体中心（米，Stage 坐标）
     * @param quat 立方体朝向（绕 Y 偏航）
     */
    private fun spawn(
        content: SpatialViewContent,
        mesh: MeshResource,
        material: ShaderGraphMaterial?,
        name: String,
        center: Vec3,
        quat: Quat,
    ) {
        if (material == null) {
            Log.w(TAG, "$LOG_PREFIX: $name 的材质缺失，这个立方体不建")
            return
        }
        val entity = runCatching {
                ModelEntity(mesh = mesh, material = material).apply { setName(name) }
            }
            .onFailure {
                Log.w(TAG, "$LOG_PREFIX: $name 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull() ?: return
        content.addEntity(entity)
        val transform = entity.components[TransformComponent::class.java]
        if (transform == null) {
            Log.w(TAG, "$LOG_PREFIX: $name 没有 TransformComponent，无法摆位")
            return
        }
        transform.setPosition(center.toVector3())
        transform.setScaleVector(Vector3(1f, 1f, 1f))
        transform.setQuaternion(quat)
        placedEntities += entity
    }
}

/** Stage 坐标的"上"（Y 向上），只用来和 forward 叉乘求右向量。 */
private val WORLD_UP = Vec3(0f, 1f, 0f)

/**
 * 6 面白色立方体（24 顶点，每面独立法线）。
 *
 * 顶点色必须是白色：`Geometry Modifier` 写 `color` 的前提是网格自带顶点色属性
 * （引擎侧 `#if defined(HAS_ATTRIBUTE_COLOR)`），白色同时是"顶点阶段没生效"的对照色。
 *
 * @return 半尺寸 [TEXTURE_PROBE_HALF_SIZE_M] 的立方体模型
 */
private fun createWhiteCubeMeshModel(): MeshModel {
    val h = TEXTURE_PROBE_HALF_SIZE_M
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
    val e = TEXTURE_PROBE_HALF_SIZE_M * 1.05f
    // 盒心必须在实体原点（`BoundingBox(中心, 半尺寸)`；KB C77 / BUG-0164）
    return BoundingBox(Vector3.ZERO, Vector3(e, e, e))
}

/**
 * 立方体半尺寸（米）。
 *
 * 文件级常量：object 内的私有成员与文件级函数互相访问不到，故提到文件级。
 * 取 0.20（边长 0.4 m）而不是 [VertexStageProbe] 的 0.25：本探针要三个并排，
 * 0.4 + 0.15 间隙 = 0.55 的中心间隔刚好不重叠，也能整排进更窄的视场。
 */
private const val TEXTURE_PROBE_HALF_SIZE_M = 0.20f

/**
 * P0 探针要替换的贴图参数名。
 *
 * 依据：`spatialbundle` 产出的 `.parameterinfo` 里贴图槽写作
 * `"samplerParameters":{"Image_file":{...}}`，即「image 节点名 + `_file`」。
 * 这个名字在运行时是否被 `setTextureParameter` 接受**正是 P0 要验的事**，
 * 所以 [VertexTextureProbe.probeRuntimeTextureBind] 还会把 `getParameterNames()`
 * 全量打出来、并追加所有含 `file` 的名字做兜底尝试。
 */
private const val P0_TEXTURE_PARAMETER_NAME = "Image_file"

/** P0 探针贴图边长（像素）：64 是实测下限（4×4 在运行期拿不到有效 texel）。 */
private const val P0_TEXTURE_SIZE = 64

/**
 * P1 探针要写的**节点输入**名。
 *
 * 名字来自 `spatialbundle` 产出的 `.parameterinfo` 里 `uniformValues` 的键：
 * `"EastDot_in2": {... Type 6 ...}`，即「节点名 + `_` + 输入端口名」。
 * 与贴图槽的 `Image_file` 是同一套命名规则（§4.0.10）。
 */
private const val P1_NODE_INPUT_NAME = "EastDot_in2"
