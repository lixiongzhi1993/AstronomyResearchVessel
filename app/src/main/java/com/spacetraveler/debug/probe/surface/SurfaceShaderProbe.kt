package com.spacetraveler.debug.probe.surface

import android.util.Log
import android.view.Choreographer
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.adapter.unitHudQuadMesh
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.toVector3
import com.spacetraveler.tablet.HmdPoseSource
import com.spacetraveler.tablet.HeadPose
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * **一次性探针**：验证"地表改由 GPU 片元着色器生成"这条路在模拟器上是否真能跑。
 *
 * ## 它回答的四个问题
 *
 * 1. **通道通不通**：`Custom Function` 注入的 GLSL 能不能编译、`object` 空间位置能不能进到着色器；
 *    对应 `ProbeA`（`probePosition`，单端口，没有顺序歧义）。
 * 2. **参数能不能逐帧喂**：参数名是不是 `<节点名>_<端口名>`、写进去读回来一不一致。
 * 3. **参数到底驱不驱动画面**：同一块板在 `debugMode` 0↔1 之间轮播，
 *    0 = 地形、1 = 步数热力图（蓝→黄）。两张图不同才说明参数真的进了着色器。
 * 4. **贵不贵**：`maxSteps` 从 16 扫到 128，用 `Choreographer` 量**真实呈现节奏**。
 *
 * ## 三个"必须这么写"的实测理由（2026-11-16）
 *
 * - **不能写死摆位**：Stage 原点在玩家脚下、眼高约 1.6 m，摆 `y=0` 整个落到地板下；
 *   而且房间是真实卧室扫出来的，正前方 1.75 m 处左右不一定空旷。
 *   所以位置取**真实头姿**：眼位 + 前向 × 1.75 m，并让板面法线朝向眼睛。
 * - **不能只挂一次**：`Stage` 的 `SpatialViewContent` 会被重建（面板收起/恢复等操作都会触发
 *   `attach()`）。实体挂在旧容器上就再也画不出来了，表现为"日志全都对、画面什么都没有"。
 *   所以每帧都调 [attach]，由本对象判断容器是否换了、换了就重新挂。
 * - **不能用 `isVisible` 轮播**：同一实体的可见性反复切换后不再恢复绘制（实测）。
 *   轮播改成**挪位置**：没轮到的板挪到 y = −50 m，轮到的挪回头姿正前方。
 *
 * ## 不要用它得出画质结论
 *
 * 探针里的地形是与 CPU 高度场**无关**的 3 频带 fBm，只用来产生"够多的光线步进"。
 * 出图不能判断"地形对不对"，只能说"这条路画得出来、代价是多少"。
 */
object SurfaceShaderProbe {

    /**
     * 探针总开关。`true` 时 `UniverseStage.attach()` 会挂上探针板并开始扫描。
     *
     * 默认关闭：它会在玩家正前方画一块地形预览，不属于产品画面。
     * **2026-11-16 已跑过一轮，结论在 KB `06-api-surface.md` §4.0.4.1 与 `05-observed-limits.md` C70**；
     * 现在是 `false`。复验改成 `true` 重装，跑完看 logcat 里 `GPU 地表探针` 前缀的行。
     */
    const val ATTACHED = false

    /** logcat 过滤键：与项目其它日志同一个 tag，便于一次 grep。 */
    private const val TAG = "SpaceTraveler"

    /** 探针实体名前缀，便于从实体列表里认出来。 */
    private const val ENTITY_PREFIX = "SurfaceGpuProbe"

    /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
    private const val BUNDLE_URL = "asset://editor-asset.bundle"

    /** 通道自检材质：单端口，出图是平滑的三向渐变。 */
    private const val MATERIAL_UNDER_TEST_A = "TerrainProbeScene/Root/ProbeA/ProbeMaterialA"

    /** 完整材质：10 个端口，出图应是有地平线的地形。 */
    private const val MATERIAL_UNDER_TEST_B = "TerrainProbeScene/Root/ProbeB/ProbeMaterialB"

    /** 板宽（米）。0.45 m 在 1.0 m 外张角约 25°：够大能看清，又不至于贴脸。 */
    private const val QUAD_WIDTH_M = 0.45f

    /** 板高（米）。 */
    private const val QUAD_HEIGHT_M = 0.34f

    /** 板到眼睛的距离（米）。必须与着色器的 `quadDistanceM` 参数一致（`.usda` 默认值同此）。 */
    private const val QUAD_DISTANCE_M = 1.0f

    /** 没轮到的板挪到这个高度（米）：远在地板以下，一定不在视野里。 */
    private const val PARKED_HEIGHT_M = -50f

    /** 着眼高度（米，相对标准球面）：5 m ≈ 既能看到近处地面也能看到地平线。 */
    private const val EYE_ALTITUDE_M = 5f

    /** 天体半径（米）：地球，让波长按"9000/6371000"的比例缩放。 */
    private const val PLANET_RADIUS_M = 6_371_000f

    /** 太阳方向（本地坐标系，指向太阳）：抬高约 60°，便于看清受光面。 */
    private val SUN_DIRECTION = Vector3(0.35f, 0.86f, -0.37f)

    /**
     * 要扫的步进上限。
     *
     * 从 16 到 128 覆盖"几乎每像素只走十几步"到"每像素上百步"：
     * 参考工程上限是 420 步（整屏），我们的板只有约 7 万像素，先看几十步够不够。
     */
    private val STEP_SWEEP = listOf(16f, 32f, 64f, 128f)

    /**
     * 两档板尺寸（米）：小档只占视野一角，大档**填满视野**。
     *
     * 为什么必须有大档：模拟器垂直同步在 30 Hz（33.3 ms）。小档下 16→128 步全是 33.3 ms，
     * 只能说明"没溢出"，不能说明"还剩多少余量"。把板放大到整屏视野，才能接近
     * "整片地表都跑这个着色器"的真实负载（2026-11-16 实测：小档全档 33.3 ms，无差异）。
     */
    private val SIZE_SWEEP = listOf(
        "小档 0.45×0.34" to (0.45f to 0.34f),
        "大档 1.30×1.00（填满视野）" to (1.30f to 1.00f),
    )

    /** 每档测量前先静置的毫秒数：让上一档的参数、shader 变体重编译都落定。 */
    private const val SETTLE_MS = 1_200L

    /** 每档的测量窗口（毫秒）。2 s 在 15–30 fps 下能拿到 30–60 帧，够算中位数。 */
    private const val MEASURE_MS = 2_000L

    /** 轮播每一档停留的毫秒数。截图一次约 4 s + hide-panels 还有 3 s 延迟，10 s 才稳。 */
    private const val CAROUSEL_DWELL_MS = 10_000L

    /**
     * 扫描开始前的等待（毫秒）。
     *
     * 必须留出这段：`attach()` 之后平台还会把首页面板、平板、HUD 摆到眼前，
     * 而它们正好悬在探针板前面。第一轮测出来的帧时间就是"板被挡着"的数
     * （2026-11-16：maxSteps 16 与基线差 0.0 ms，明显没画）。
     * 12 s 够人工/脚本发 `panel hide` `tablet hide` `hud hide` 三条指令。
     */
    private const val START_DELAY_MS = 12_000L

    /**
     * 慢帧阈值（毫秒）。
     *
     * 模拟器垂直同步是 30 Hz → 一档 33.3 ms。超过 40 ms 就说明这一帧没赶上本档、
     * 掉到了下一个 vsync（50 ms）。用 40 而不是 50：33.3→50 之间有很多中间值，
     * 卡在 45 ms 的帧同样是"没赶上"。
     */
    private const val SLOW_FRAME_MS = 40.0

    /** 头姿来源（唯一读 `com.pico.spatial.tracking.*` 的地方在 `HmdPoseSource` 内部）。 */
    private val headPoseSource = HmdPoseSource()

    /** 探针自己的协程作用域（跟随探针生命周期，停止时取消）。 */
    private var scope: CoroutineScope? = null

    /** 正在跑的扫描任务（停止时取消）。 */
    private var job: Job? = null

    /** 当前实体挂着的容器；换了容器就说明旧实体已经不在画面上，必须重挂。 */
    private var attachedContent: SpatialViewContent? = null

    /** 网格与材质缓存：换容器时复用，不重复加载资产包。 */
    private var quadMesh: MeshResource? = null
    private var controlMaterial: UnlitMaterial? = null
    private var materialA: ShaderGraphMaterial? = null
    private var materialB: ShaderGraphMaterial? = null

    /** 三块板的承载实体（同一位置，靠挪位置轮播）。 */
    private var controlEntity: ModelEntity? = null
    private var materialAEntity: ModelEntity? = null
    private var materialBEntity: ModelEntity? = null

    /** 当前轮播到哪一档；容器重建后据此恢复可见性。 */
    private var visibleSlot: Slot = Slot.CONTROL

    /** 轮播四档。顺序固定，日志与截图按这个顺序对。 */
    private enum class Slot(val label: String) {
        HEAT_MAP("B 热力图"),
        TERRAIN("B 正常"),
        GRADIENT("A 渐变"),
        CONTROL("对照品红"),
    }

    /**
     * 挂上探针板（幂等，可反复调用）。
     *
     * `UniverseStage.attach()` 每次重组都会调到这里；容器换了就重新挂实体，没换就什么都不做。
     * 扫描协程只在第一次挂上时启动，之后一直循环轮播，直到 [stop]。
     *
     * @param content 场景内容容器（由调用方提供，本对象只持有引用用于判重）
     */
    fun attach(content: SpatialViewContent) {
        if (attachedContent === content) {
            // 容器没换：只保证轮播状态与实体可见性一致，不再新建实体
            applySlot(visibleSlot)
            return
        }
        attachedContent = content
        if (quadMesh == null) {
            quadMesh = unitHudQuadMesh()
            if (quadMesh == null) {
                Log.w(TAG, "GPU 地表探针：单位四边形建不出来，跳过")
                return
            }
        }
        if (materialA == null && materialB == null) {
            loadMaterials()
        }
        if (controlMaterial == null) {
            controlMaterial = buildControlMaterial()
        }
        val mesh = quadMesh ?: return
        controlEntity = placeQuad(content, mesh, controlMaterial, "Control")
        materialAEntity = materialA?.let { placeQuad(content, mesh, it, "A") }
        materialBEntity = materialB?.let { placeQuad(content, mesh, it, "B") }
        applySlot(visibleSlot)
        Log.i(
            TAG,
            "GPU 地表探针：实体已挂到新容器（对照=${controlEntity != null} " +
                "A=${materialAEntity != null} B=${materialBEntity != null}）",
        )
        startScanIfNeeded()
    }

    /**
     * 停止探针：取消扫描、释放头姿、清空缓存。
     *
     * 只清引用，不 `close()` 平台资源（与场景里其它探针一致：所有权在创建方）。
     */
    fun stop() {
        job?.cancel()
        job = null
        scope = null
        headPoseSource.stop()
        attachedContent = null
        controlEntity = null
        materialAEntity = null
        materialBEntity = null
        Log.i(TAG, "GPU 地表探针：已停止")
    }

    /** 加载两个被测材质；失败只记日志，返回 `null` 表示这一路走不通。 */
    private fun loadMaterials() {
        val bundle = runCatching { AssetBundle.load(BUNDLE_URL) }.onFailure {
            Log.w(TAG, "GPU 地表探针：加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return
        Log.i(TAG, "GPU 地表探针：bundle 已加载")
        materialA = loadMaterial(bundle, MATERIAL_UNDER_TEST_A, "A（通道自检）")
        materialB = loadMaterial(bundle, MATERIAL_UNDER_TEST_B, "B（10 端口）")
        materialB?.let { logParameterNames(it) }
    }

    /** 从资产包加载一个材质；失败只记日志并返回 `null`，不打断另一个探针。 */
    private fun loadMaterial(bundle: AssetBundle, path: String, label: String): ShaderGraphMaterial? =
        runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, path) }.onFailure {
            Log.w(
                TAG,
                "GPU 地表探针：loadFromAssetBundle($label, $path) 失败 -> " +
                    "${it.javaClass.simpleName}: ${it.message}",
            )
        }.getOrNull()?.also { Log.i(TAG, "GPU 地表探针：材质 $label 已加载 $path") }

    /**
     * 对照材质：普通 `UnlitMaterial` 纯品红。
     *
     * 房间、星空、HUD 里都没有品红，所以"画面里有没有品红"能单独回答
     * "板到底进没进视野"，把"着色器错"和"位置错 / 被挡住"分开。
     */
    private fun buildControlMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 0f, 1f, 1f))
            // 四边形法线朝 +Z、相机朝 −Z：默认剔除会让整块不可见
            setCullingMode(MaterialCullingMode.NONE)
            // 关映射，纯色才不会被压成暗红
            setApplyToneMapping(false)
        }
    }.onFailure {
        Log.w(TAG, "GPU 地表探针：对照材质建不出来 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull()

    /**
     * 在**真实头姿正前方**摆一块板。
     *
     * 位置与朝向分开算：位置只由眼位 + 前向决定；朝向用 `quatFromTo(+Z, 眼 − 板心)`
     * 让板面法线指向眼睛（不用 `lookAt`，它在正上方/正下方退化）。
     *
     * @param suffix 实体名后缀，便于从实体列表认出来
     */
    private fun placeQuad(
        content: SpatialViewContent,
        mesh: MeshResource,
        material: Any?,
        suffix: String,
    ): ModelEntity? = runCatching {
        val entity = when (material) {
            is ShaderGraphMaterial -> {
                material.setBlendingMode(BlendingMode.OPAQUE)
                material.setCullingMode(MaterialCullingMode.NONE)
                ModelEntity(mesh = mesh, material = material)
            }
            is UnlitMaterial -> ModelEntity(mesh = mesh, material = material)
            else -> return null
        }
        entity.setName("$ENTITY_PREFIX$suffix")
        content.addEntity(entity)
        entity
    }.onFailure {
        Log.w(TAG, "GPU 地表探针：挂载 $suffix 失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull()

    /**
     * 把三块板摆成"只有 [slot] 在眼前，其余挪到地板以下"。
     *
     * 为什么不用 `ModelComponent.isVisible`：同一实体反复切可见性后不再恢复绘制（实测），
     * 表现为"日志一切正常、画面什么都没有"。挪位置不会有这个副作用。
     *
     * @param widthM 板宽（米），默认取 [QUAD_WIDTH_M]；压力档会传更大的值
     * @param heightM 板高（米），默认取 [QUAD_HEIGHT_M]
     */
    private fun applySlot(
        slot: Slot,
        widthM: Float = QUAD_WIDTH_M,
        heightM: Float = QUAD_HEIGHT_M,
    ) {
        visibleSlot = slot
        val eye = currentEyePose()
        val forward = eye.forward.toVector3().normalize()
        val center = eye.positionM.toVector3() + forward * QUAD_DISTANCE_M
        // 板面法线（+Z）朝向眼睛：方向取"眼 − 板心"
        val quaternion = quatFromTo(Vector3.FORWARD, (eye.positionM.toVector3() - center).normalize())
        moveTo(controlEntity, if (slot == Slot.CONTROL) center else null, quaternion, widthM, heightM)
        moveTo(materialAEntity, if (slot == Slot.GRADIENT) center else null, quaternion, widthM, heightM)
        moveTo(
            materialBEntity,
            if (slot == Slot.TERRAIN || slot == Slot.HEAT_MAP) center else null,
            quaternion,
            widthM,
            heightM,
        )
    }

    /** 摆一块板：`center == null` 表示挪到地板以下藏起来。 */
    private fun moveTo(
        entity: ModelEntity?,
        center: Vector3?,
        quaternion: Quat,
        widthM: Float = QUAD_WIDTH_M,
        heightM: Float = QUAD_HEIGHT_M,
    ) {
        if (entity == null) return
        runCatching {
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(center ?: Vector3(0f, PARKED_HEIGHT_M, 0f))
                setScaleVector(Vector3(widthM, heightM, 1f))
                setQuaternion(quaternion)
            }
        }.onFailure {
            Log.w(TAG, "GPU 地表探针：摆位失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /**
     * 读一次真实头姿；拿不到就退回"站立眼高 + 正前方"的兜底。
     *
     * `HmdPoseSource.current()` 在追踪首帧之前返回 `null`，这时退回
     * [HmdPoseSource.DEFAULT_HEAD_POSE]（Stage 原点 + 1.6 m、看向 −Z）。
     */
    private fun currentEyePose(): HeadPose {
        headPoseSource.start()
        return headPoseSource.current() ?: HmdPoseSource.DEFAULT_HEAD_POSE
    }

    /**
     * 打印材质的运行时参数名。
     *
     * 实测（2026-11-16）：`getParameterNames()` 返回 **0 个**，即使 `.mat` 里明明声明了
     * `CustomFunction_Default_1..9`。所以它**不能**用来判断"参数通道通不通"，
     * 判据改成"写入后用 `getParameter(name, Float::class.javaObjectType)` 读回来比对"。
     */
    private fun logParameterNames(material: ShaderGraphMaterial) {
        runCatching { material.getParameterNames() }.onSuccess { names ->
            Log.i(TAG, "GPU 地表探针：材质 B 参数名 ${names.size} 个 -> ${names.joinToString(",")}")
        }.onFailure {
            Log.w(TAG, "GPU 地表探针：取参数名失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /** 起扫描协程（主线程：要改 ECS 与用 Choreographer）；只在第一次挂上时启动。 */
    private fun startScanIfNeeded() {
        if (scope != null) return
        val created = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        scope = created
        job = created.launch {
            try {
                // 先等一段时间：让面板 / 平板 / HUD 先摆好、再被收走，否则测到的是"板被挡住"的数
                Log.i(TAG, "GPU 地表探针：${START_DELAY_MS / 1000} s 后开始扫描（这段时间请收起面板 / 平板 / HUD）")
                delay(START_DELAY_MS)
                materialB?.let { stepSweep(it) } ?: Log.w(TAG, "GPU 地表探针：B 缺失，跳过步进扫描")
                carousel()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                Log.w(TAG, "GPU 地表探针：扫描中断 -> ${failure.javaClass.simpleName}: ${failure.message}")
            }
        }
    }

    /**
     * 步进扫描：喂参数 → 静置 → 量帧 → 换档，两档尺寸（视野一角 / 填满视野）。
     *
     * 先量一次"三块板都藏起来"的基线，再逐档显示并测量。每档都先验证参数写入成功
     * （读回一致），否则这一档的帧时间没有意义。
     *
     * 判据：**`maxSteps` 在某一档开始把帧间隔从 33.3 ms（模拟器 30 Hz 垂直同步）
     * 推到 50 ms / 66 ms**，那个步数就是"余量用尽"的位置。真正的决策依据是
     * "真机上每帧能负担多少步"，模拟器的绝对值不能直接搬（见 KB 的档位纪律）。
     */
    private suspend fun stepSweep(material: ShaderGraphMaterial) {
        applySlot(Slot.CONTROL)
        moveTo(controlEntity, null, Quat.identity())
        delay(SETTLE_MS)
        val baseline = measureFrames()
        Log.i(TAG, "GPU 地表探针：基线（三块板全藏）帧间隔中位 ${format(baseline.medianIntervalMs)} ms")

        for ((sizeLabel, size) in SIZE_SWEEP) {
            val (widthM, heightM) = size
            for (maxSteps in STEP_SWEEP) {
                // 尺寸与步数一起喂：着色器里的 quadWidthM 必须与几何一致，
                // 否则 fragPos→米的映射错，地形比例不对（不影响性能，但会影响截图判读）
                applySlot(Slot.TERRAIN, widthM, heightM)
                if (!applyTerrainParameters(material, maxSteps, debugMode = 0f, widthM, heightM)) {
                    Log.w(TAG, "GPU 地表探针：$sizeLabel maxSteps=$maxSteps 的参数没写全，跳过该档")
                    continue
                }
                delay(SETTLE_MS)
                val stats = measureFrames()
                val deltaMs = stats.medianIntervalMs - baseline.medianIntervalMs
                Log.i(
                    TAG,
                    "GPU 地表探针：$sizeLabel maxSteps=${maxSteps.roundToInt()} " +
                        "帧间隔中位 ${format(stats.medianIntervalMs)} ms" +
                        "（基线 ${format(baseline.medianIntervalMs)} ms，差 ${format(deltaMs)} ms）" +
                        "≈ ${format(stats.fps)} fps 样本 ${stats.frameCount} 帧 " +
                        "慢帧(>40ms) ${stats.slowFrameCount}/${stats.frameCount}",
                )
            }
        }
        Log.i(TAG, "GPU 地表探针：步进扫描结束。注意模拟器帧率不能当真机预算")
    }

    /**
     * 轮播：同一位置依次只显示一块板，每档 4 s 并留下日志。
     *
     * 四档的判据各不相同，截图按颜色就能归因：
     * | 档 | 颜色 | 说明 |
     * | --- | --- | --- |
     * | 对照 | 纯品红 | 位置 / 可见性正常 |
     * | A | 平滑三向渐变 | 自定义函数通道通 |
     * | B 热力图 | 蓝→黄 | 参数驱动着色器生效 |
     * | B 正常 | 天空 + 地形 | 完整出图 |
     */
    private suspend fun carousel() {
        var round = 0
        while (true) {
            round += 1
            val material = materialB
            if (material != null) {
                applyTerrainParameters(material, 64f, debugMode = 1f)
                applySlot(Slot.HEAT_MAP)
                Log.i(TAG, "GPU 地表探针：轮播 第${round}轮 1/4 = 热力图（应见蓝→黄）")
                delay(CAROUSEL_DWELL_MS)

                applyTerrainParameters(material, 64f, debugMode = 0f)
                applySlot(Slot.TERRAIN)
                Log.i(TAG, "GPU 地表探针：轮播 第${round}轮 2/4 = B 正常（应见地平线）")
                delay(CAROUSEL_DWELL_MS)
            }
            applySlot(Slot.GRADIENT)
            Log.i(TAG, "GPU 地表探针：轮播 第${round}轮 3/4 = A 渐变（应见平滑三向渐变）")
            delay(CAROUSEL_DWELL_MS)

            applySlot(Slot.CONTROL)
            Log.i(TAG, "GPU 地表探针：轮播 第${round}轮 4/4 = 对照品红（应见纯品红）")
            delay(CAROUSEL_DWELL_MS)
        }
    }

    /**
     * 把 9 个可写端口写进材质，并读回校验。
     *
     * 端口 → 参数名的对应来自打包产物里的 `parameters` 块（`CustomFunction_Default_N`），
     * 与 `.usda` 里端口声明顺序一致：1=窗宽 2=窗高 3=窗距 4=眼高 5=太阳方向 6=半径
     * 7=种子 8=步数上限 9=调试模式。
     *
     * @return 是否全部写入且读回一致（任何一个失败都返回 `false`，并已记日志）
     */
    private fun applyTerrainParameters(
        material: ShaderGraphMaterial,
        maxSteps: Float,
        debugMode: Float,
        widthM: Float = QUAD_WIDTH_M,
        heightM: Float = QUAD_HEIGHT_M,
    ): Boolean {
        val values = listOf(
            "CustomFunction_Default_1" to widthM,
            "CustomFunction_Default_2" to heightM,
            "CustomFunction_Default_3" to QUAD_DISTANCE_M,
            "CustomFunction_Default_4" to EYE_ALTITUDE_M,
            "CustomFunction_Default_6" to PLANET_RADIUS_M,
            "CustomFunction_Default_7" to 0f,
            "CustomFunction_Default_8" to maxSteps,
            "CustomFunction_Default_9" to debugMode,
        )
        var allWritten = true
        for ((name, value) in values) {
            runCatching { material.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(
                    TAG,
                    "GPU 地表探针：setParameter($name, $value) 失败 -> " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }
        }
        runCatching { material.setParameter("CustomFunction_Default_5", SUN_DIRECTION) }.onFailure {
            allWritten = false
            Log.w(
                TAG,
                "GPU 地表探针：setParameter(CustomFunction_Default_5, $SUN_DIRECTION) 失败 -> " +
                    "${it.javaClass.simpleName}: ${it.message}",
            )
        }
        // 读回：`setParameter` 不抛异常不等于写进去了（参数名不对时它可能静默忽略）。
        // 必须带 Class 重载——无参版本会把类型推成 Object，SDK 直接抛
        // `IllegalArgumentException: Unsupported parameter type: Object`（2026-11-16 实测）。
        val readBackSteps = readFloatParameter(material, "CustomFunction_Default_8")
        val readBackDebug = readFloatParameter(material, "CustomFunction_Default_9")
        val consistent = readBackSteps == maxSteps && readBackDebug == debugMode
        if (!consistent) {
            Log.w(
                TAG,
                "GPU 地表探针：参数回读不一致 maxSteps 写入 $maxSteps 读出 $readBackSteps、" +
                    "debugMode 写入 $debugMode 读出 $readBackDebug（参数通道没生效）",
            )
        }
        return allWritten && consistent
    }

    /** 读一个 float 参数；失败返回 `null` 并记一行日志。 */
    private fun readFloatParameter(material: ShaderGraphMaterial, name: String): Float? = try {
        material.getParameter(name, Float::class.javaObjectType) as? Float
    } catch (failure: Throwable) {
        Log.w(TAG, "GPU 地表探针：参数 $name 回读失败 -> ${failure.javaClass.simpleName}: ${failure.message}")
        null
    }

    /** 一段测量窗口内的帧间隔统计。 */
    private data class FrameStats(
        /** 帧间隔中位数（毫秒）。用中位而不是均值：偶发的一两帧卡顿会把均值拉得没有意义。 */
        val medianIntervalMs: Double,
        /** 由中位间隔折算的帧率。 */
        val fps: Double,
        /** 参与统计的帧数。 */
        val frameCount: Int,
        /**
         * 超过 [SLOW_FRAME_MS] 的帧数。
         *
         * 必须看它：中位数会被垂直同步"钉"在 33.3 ms，即使某一档已经偶尔溢出到
         * 50 ms，中位数仍然是 33.3 ms。慢帧计数才是"余量是否用尽"的判据。
         */
        val slowFrameCount: Int,
    )

    /**
     * 用 `Choreographer` 量 [MEASURE_MS] 窗口内的帧间隔。
     *
     * 必须主线程调用（`Choreographer.getInstance()` 依赖 Looper）。
     *
     * @return 帧间隔统计；样本不足时中位数给 0（日志里打出 `0 ms` 一眼能看出没量到）
     */
    private suspend fun measureFrames(): FrameStats {
        val intervals = mutableListOf<Double>()
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val choreographer = Choreographer.getInstance()
                var previousNanos = 0L
                val startedNanos = System.nanoTime()
                val callback = object : Choreographer.FrameCallback {
                    override fun doFrame(frameTimeNanos: Long) {
                        if (previousNanos != 0L) {
                            intervals += (frameTimeNanos - previousNanos) / 1_000_000.0
                        }
                        previousNanos = frameTimeNanos
                        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
                        if (elapsedMs < MEASURE_MS) {
                            choreographer.postFrameCallback(this)
                        } else if (continuation.isActive) {
                            continuation.resume(Unit)
                        }
                    }
                }
                choreographer.postFrameCallback(callback)
            }
        }
        if (intervals.isEmpty()) {
            Log.w(TAG, "GPU 地表探针：一个帧间隔都没采到")
            return FrameStats(medianIntervalMs = 0.0, fps = 0.0, frameCount = 0, slowFrameCount = 0)
        }
        val sorted = intervals.sorted()
        val median = sorted[sorted.size / 2]
        return FrameStats(
            medianIntervalMs = median,
            fps = if (median > 0.0) 1_000.0 / median else 0.0,
            frameCount = sorted.size,
            slowFrameCount = sorted.count { it > SLOW_FRAME_MS },
        )
    }

    /** 日志里统一保留一位小数。 */
    private fun format(value: Double): String = "%.1f".format(value)
}
