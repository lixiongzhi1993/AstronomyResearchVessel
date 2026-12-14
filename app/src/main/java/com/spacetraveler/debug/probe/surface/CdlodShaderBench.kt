package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * R0 取证 V3+V4：CDLOD 顶点噪声（18 octave）与片元 dFdx 法线的**冷编 + 帧时**探针
 * （`seamless-landing-v3-continuous-cdlod.md` §7）。
 *
 * ## 它回答的两个问题
 *
 * | 门 | 判据 | 口径 |
 * | --- | --- | --- |
 * | V3 冷编 | 顶点 18 octave（32 位哈希）材质首次加载编译 ≤ 2 s | `surface ladder` 同口径（`loadFromAssetBundle` 计时） |
 * | V3 帧时 | 16 万顶点渲染占预算 < 20% | 挂载 150 实例 × 33×33 网格后读 `res` 帧间隔 |
 * | V4 冷编 | 片元 dFdx/dFdy 法线材质首次加载编译 ≤ 1 s | 同上 |
 *
 * ## 冷编的"冷"只在第一次可信（照抄 ShaderCompileLadder 的纪律）
 *
 * Adreno 把编译结果按**着色器内容**缓存，同一份 GLSL 第二次加载只要几十毫秒。
 * 所以冷编读数只对**本设备第一次加载**可信；模拟器上先验证"语法与连线通"
 * （加载能成功），真机上第一次加载才是冷编读数。同一台设备想重测必须改 GLSL
 * （哪怕加一行无用常量），否则量到的是缓存命中。
 *
 * ## 帧时为什么必须上真机
 *
 * 模拟器走宿主 GPU（RTX 4060 / Vulkan 1.3），帧间隔差不能当真机预算
 * （KB 06 §7.4 结论 4）。本探针在模拟器上只验证"16 万顶点网格 + 顶点噪声材质
 * 能被渲染出来"（画面有起伏），帧时读数留给真机 `res` 采样。
 */
object CdlodShaderBench {

    /** 日志标签：与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀：与 `SHADER-LADDER` / `INSTANCE-CUSTOMDATA` 区分，`grep CDLOD-BENCH`。 */
    private const val LOG_PREFIX = "CDLOD-BENCH"

    /** 随 APK 打包的产品资产包（V3/V4 材质在 `editor-asset` 模块里）。 */
    private const val BUNDLE_URL = "asset://editor-asset.bundle"

    /** V3 材质全路径（bundle 内全路径，叶子名不行，KB 06 §4.0.3）。 */
    private const val V3_MATERIAL =
        "VertexNoise18Scene/Root/VertexNoise18A/VertexNoise18Material"

    /** V4 材质全路径。 */
    private const val V4_MATERIAL =
        "dFdxNormalScene/Root/dFdxNormalA/dFdxNormalMaterial"

    /** 冷编两档之间的冷却（毫秒）：照抄 ShaderCompileLadder 第 2 条纪律。 */
    private const val COOLDOWN_MILLIS = 1_500L

    // ── 帧时测量（V3 第二判据）──────────────────────────────────────────────

    /** 共享网格：33×33 = 1089 顶点（v3 §5.1 的共享网格规模）。 */
    private const val GRID_QUADS = 32

    /** 共享网格边长（米）：顶点坐标 ±0.5 m，噪声频率覆盖全频带。 */
    private const val GRID_EDGE_M = 1f

    /** 实例数：1089 × 150 ≈ 16.3 万顶点（v3 §5.1 的同屏目标）。 */
    private const val INSTANCE_COUNT = 150

    /** 实例排布的横向数量（15 × 10 网格）。 */
    private const val INSTANCE_COLUMNS = 15

    /** 实例排布间距（米）：避免 150 个面片完全重叠。 */
    private const val INSTANCE_SPACING_M = 1.2f

    /** 帧时网格摆到眼睛正前方的距离（米）。 */
    private const val FRAME_BENCH_DISTANCE_M = 8f

    /** 帧时网格实体名（从实体列表一眼认出来）。 */
    private const val FRAME_BENCH_ENTITY_NAME = "CdlodFrameBench"

    /** 是否有一轮冷编在跑（重复触发会让两份编译争同一块驱动内存）。 */
    private val running = AtomicBoolean(false)

    /** 帧时网格的共享网格（进程内缓存）。 */
    private var sharedMesh: MeshResource? = null

    /** 帧时网格的被测材质（V3 顶点噪声）。 */
    private var frameMaterial: ShaderGraphMaterial? = null

    /** 帧时网格的实例集合。 */
    private var frameInstances: MeshInstancesResource? = null

    /** 帧时网格实体。 */
    private var frameEntity: ModelEntity? = null

    /** 帧时网格挂载的容器（判重用）。 */
    private var frameContent: SpatialViewContent? = null

    /**
     * 跑一轮 V3+V4 冷编（异步，立即返回）。
     *
     * @return 一行回执：要么"已开始"，要么"已有一轮在跑"。耗时结果只出现在日志里，
     *   因为冷编可能持续数秒到数十秒，同步等会把调用方（调试指令）卡住。
     */
    fun runColdCompile(): String {
        if (!running.compareAndSet(false, true)) {
            return "$LOG_PREFIX: 已有一轮在跑，等它出 summary"
        }
        Thread({ runColdCompileAll() }, "ST-CdlodShaderBench").apply {
            isDaemon = true
            start()
        }
        return "$LOG_PREFIX: 已开始冷编 V3+V4（每档之间停 ${COOLDOWN_MILLIS / 1000}s），" +
            "结果看日志 `$LOG_PREFIX:`"
    }

    /**
     * 顺序冷编 V3、V4 并记录耗时。
     *
     * 全程在 [runColdCompile] 起的那一条线程上；任一档失败都不中断后面的档
     * （失败本身就是结论：说明这一形态在这台设备上编译不可用）。
     */
    private fun runColdCompileAll() {
        try {
            val bundle =
                runCatching { AssetBundle.load(BUNDLE_URL) }
                    .onFailure {
                        Log.w(TAG, "$LOG_PREFIX: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                    }
                    .getOrNull()
            if (bundle == null) {
                Log.w(TAG, "$LOG_PREFIX: 没有资产包，冷编中止")
                return
            }

            Log.i(TAG, "$LOG_PREFIX: ===== 开始 V3+V4 冷编 =====")
            val steps =
                listOf(
                    "V3-vertex-noise" to V3_MATERIAL,
                    "V4-dfdx-normal" to V4_MATERIAL,
                )
            for ((label, path) in steps) {
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "%s: start %s path=%s nativeHeap=%.1fMB",
                        LOG_PREFIX,
                        label,
                        path,
                        nativeHeapMegabytes(),
                    ),
                )
                val startedAtNanos = System.nanoTime()
                val loaded =
                    runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, path) }
                        .onFailure {
                            Log.w(
                                TAG,
                                "$LOG_PREFIX: $label 抛异常 -> ${it.javaClass.simpleName}: ${it.message}",
                            )
                        }
                        .getOrNull()
                val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "%s: done %s %s 用时=%dms nativeHeap=%.1fMB",
                        LOG_PREFIX,
                        label,
                        if (loaded != null) "成功" else "失败(材质为 null)",
                        millis,
                        nativeHeapMegabytes(),
                    ),
                )
                Thread.sleep(COOLDOWN_MILLIS)
            }
            Log.i(TAG, "$LOG_PREFIX: ===== summary 冷编完成（逐档耗时看上面每行 done）=====")
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.w(TAG, "$LOG_PREFIX: 被中断，冷编未跑完")
        } finally {
            running.set(false)
        }
    }

    /**
     * 挂载 16 万顶点帧时网格（V3 顶点噪声材质），供真机 `res` 读帧间隔。
     *
     * @param content 场景内容容器
     */
    fun attachFrameBench(content: SpatialViewContent) {
        if (frameContent === content && frameEntity != null) {
            Log.i(TAG, "$LOG_PREFIX: 帧时网格已挂载，跳过")
            return
        }
        frameContent = content
        placeFrameBench(content)
    }

    /** 摘掉帧时网格（幂等）。 */
    fun stop() {
        if (frameContent != null && frameEntity != null) {
            runCatching { frameContent?.removeEntity(frameEntity!!) }
                .onFailure { Log.w(TAG, "$LOG_PREFIX: 摘实体失败 -> ${it.javaClass.simpleName}: ${it.message}") }
        }
        frameContent = null
        frameEntity = null
        frameInstances = null
        frameMaterial = null
        sharedMesh = null
        Log.i(TAG, "$LOG_PREFIX: 帧时网格已摘")
    }

    /**
     * 建 33×33 共享网格 + 加载 V3 材质 + 组 150 实例 + 摆到眼前。
     * 任一步失败只记日志，不把场景搞黑。
     */
    private fun placeFrameBench(content: SpatialViewContent) {
        if (sharedMesh == null) {
            sharedMesh = runCatching {
                MeshResource.createWithMeshModel(
                    buildCdlodGrid(),
                    BoundingBox(Vector3.ZERO, Vector3(GRID_EDGE_M * 0.5f, GRID_EDGE_M * 0.5f, GRID_EDGE_M * 0.5f)),
                    "CdlodSharedGrid",
                )
            }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 共享网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        }
        if (frameMaterial == null) {
            val bundle = runCatching { AssetBundle.load(BUNDLE_URL) }.onFailure {
                Log.w(TAG, "$LOG_PREFIX: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
            frameMaterial = bundle?.let {
                runCatching { ShaderGraphMaterial.loadFromAssetBundle(it, V3_MATERIAL) }
                    .onFailure { e ->
                        Log.w(TAG, "$LOG_PREFIX: loadFromAssetBundle($V3_MATERIAL) 失败 -> ${e.javaClass.simpleName}: ${e.message}")
                    }
                    .getOrNull()
            }
        }

        val mesh = sharedMesh ?: run {
            Log.w(TAG, "$LOG_PREFIX: 网格缺失，帧时网格跳过")
            return
        }
        val material = frameMaterial ?: run {
            Log.w(TAG, "$LOG_PREFIX: 材质缺失，帧时网格跳过（冷编那一步会给出失败原因）")
            return
        }
        material.setBlendingMode(BlendingMode.OPAQUE)
        material.setCullingMode(MaterialCullingMode.NONE)

        // 150 个实例排成 15×10 网格：每个实例一份 transform，object 空间顶点相同，
        // 但顶点着色器对每个实例的每个顶点独立执行（16.3 万次 18 octave 噪声）。
        val instances = ArrayList<MeshInstancesResource.Instance>(INSTANCE_COUNT)
        for (index in 0 until INSTANCE_COUNT) {
            val column = index % INSTANCE_COLUMNS
            val row = index / INSTANCE_COLUMNS
            val offsetX = (column - (INSTANCE_COLUMNS - 1) / 2f) * INSTANCE_SPACING_M
            val offsetZ = (row - (INSTANCE_COUNT / INSTANCE_COLUMNS - 1) / 2f) * INSTANCE_SPACING_M
            instances += MeshInstancesResource.Instance(
                "cdlod_$index",
                Transform(Vector3(offsetX, 0f, offsetZ), EulerAngles(0f, 0f, 0f), Vector3(1f, 1f, 1f)),
                FloatArray(0),
            )
        }
        val resource = runCatching {
            MeshInstancesResource.create("cdlodFrame", 0, instances)
        }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: MeshInstancesResource.create 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: run {
            Log.w(TAG, "$LOG_PREFIX: 实例集合缺失，帧时网格跳过")
            return
        }
        frameInstances = resource

        val entity = runCatching {
            ModelEntity(mesh = mesh, material = material).apply {
                setName(FRAME_BENCH_ENTITY_NAME)
                components[ModelComponent::class.java]?.meshInstances = resource
            }
        }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return

        content.addEntity(entity)
        frameEntity = entity
        // 可见性必须在 addEntity 之后设置：addEntity 前设的 isVisible 可能被引擎重置。
        entity.components[ModelComponent::class.java]?.isVisible = true
        // 摆到眼前（无头姿源，直接用内容容器的默认前方 −Z，距离 8 m）。
        entity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, -FRAME_BENCH_DISTANCE_M))
        Log.i(
            TAG,
            "$LOG_PREFIX: 已挂帧时网格 ${INSTANCE_COUNT} 实例 × ${(GRID_QUADS + 1) * (GRID_QUADS + 1)} 顶点" +
                " = ${INSTANCE_COUNT * (GRID_QUADS + 1) * (GRID_QUADS + 1)} 顶点，读帧间隔用 `res`",
        )
    }

    /**
     * 33×33 顶点平面网格（1089 顶点 / 2048 三角），顶点坐标 ±0.5 m。
     *
     * 形状用平面即可：V3 帧时量的是"顶点数 × 18 octave 噪声"的 ALU 成本，
     * 坐标语义（球面投影等）由 R1 另解，不进本探针。
     */
    private fun buildCdlodGrid(): MeshModel {
        val side = GRID_QUADS + 1
        val positions = ArrayList<Vector3>(side * side)
        val normals = ArrayList<Vector3>(side * side)
        val colors = ArrayList<Color4>(side * side)
        val indices = ArrayList<Int>(GRID_QUADS * GRID_QUADS * 6)

        for (row in 0 until side) {
            val v = row.toFloat() / GRID_QUADS - 0.5f
            for (column in 0 until side) {
                val u = column.toFloat() / GRID_QUADS - 0.5f
                positions += Vector3(u * GRID_EDGE_M, 0f, v * GRID_EDGE_M)
                normals += Vector3(0f, 1f, 0f)
                colors += Color4(1f, 1f, 1f, 1f)
            }
        }
        for (row in 0 until GRID_QUADS) {
            for (column in 0 until GRID_QUADS) {
                val topLeft = row * side + column
                val topRight = topLeft + 1
                val bottomLeft = topLeft + side
                val bottomRight = bottomLeft + 1
                indices += topLeft
                indices += bottomLeft
                indices += topRight
                indices += topRight
                indices += bottomLeft
                indices += bottomRight
            }
        }
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
        )
    }

    /**
     * 当前原生堆占用（MB）：冷编爆的是原生 `bad_alloc`，Java 堆读数那时完全正常。
     */
    private fun nativeHeapMegabytes(): Double =
        android.os.Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
}
