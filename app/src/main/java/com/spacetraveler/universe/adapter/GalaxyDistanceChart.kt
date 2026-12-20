package com.spacetraveler.universe.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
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
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.quatFromTo
import java.util.Locale
import kotlin.math.tan

/**
 * P0 探针：一张**距离测试图**，用来判定"3D 星系模型摆到天球外面还能不能画出来"。
 *
 * ## 它要回答的三个问题（`approach-pacing-and-sky-follow.md` §3.4 的开工条件）
 *
 * 1. **会不会被天球吞掉** —— 天球是 `OPAQUE + depthWrite=false` 的 10 m 不透明球，
 *    理论上不写深度就挡不住它后面的东西，但"不写深度"与绘制顺序必须实测；
 * 2. **远平面到哪一档** —— Portal 相机的远平面至今未验证（`sky-backdrop-and-approach.md` §4 P0），
 *    而"缩到 <1 px 约 6 km"这个数只在远平面 ≥ 6 km 时才成立；
 * 3. **包围盒会不会被视锥剔除** —— 星系模型半边取 `1.6 × 盘半径`，
 *    一旦包围盒小于真实尺寸，症状是"建件成功、画面里什么都没有"。
 *
 * ## 为什么是"一张图"而不是"逐档改距离"
 *
 * 一次建件（`createWithMeshModel`）实测 0.5–1.0 s，逐档改距离要重装或重建四次。
 * 改成**同一个 mesh 里的四块板**：等张角（每块半角 2°）、不同距离、不同颜色，
 * 一次建件、一张截图就能读出"哪几档画出来了"。颜色是判据本体 ——
 * 加法混合下纯红板只会把红色通道加上去，与星空 / 舱内画面不会混淆。
 *
 * ## 为什么挂在共享宇宙世界下
 *
 * 舷窗的窗面是 **Portal**：玩家透过窗看到的只有 `UniverseWorld@shared` 这一棵树。
 * 只 `content.addEntity` 的实体在窗外**完全不可见**（2026-11-15 实测，
 * 见 [GalaxyModelRig] 的类注释）。所以探针与产品模型走同一条宿主通道。
 *
 * ## 摆位为什么用"房间朝向"而不是船头在天球里的朝向
 *
 * 探针要落在**大舷窗**里（`Δ = I` 时大舷窗在房间的 −Z）。位置是 Stage 坐标，
 * 而 `headingDirection()` 是"船头在**天球**里的方向"（由 `R` 决定，窗外星空会随转向扫过）。
 * 拿它摆房间里的几何，转向之后探针就会跑到墙上去。用 `headingInRoom()`（`Δ · (−Z)`）。
 *
 * @param content 房间侧容器：宇宙世界**还没建**时探针先挂这里（看不见，但世界建好会迁过去）
 * @param universeWorld 共享宇宙世界根的提供者；`null` = 世界还没建
 * @param panels 要摆的板（距离表）；默认 [CHART_PANELS]（5 m 对照 + 30 m / 300 m / 6 km）
 */
class GalaxyDistanceChart(
    private val content: SpatialViewContent,
    private val universeWorld: (() -> Entity?)? = null,
    /**
     * 要摆哪几块板（距离表，米）。
     *
     * 由调用方给：验远平面时要按实测**改距离表**再测（补 1 km / 2 km / 3 km 找拐点），
     * 写死在类里就只能改代码重装。默认是 [DEFAULT_CHART_DISTANCES]。
     */
    private val panels: List<DistanceChartPanel> = CHART_PANELS,
) {

    /** 建好的整件网格（四块板共用一份）。 */
    private var mesh: MeshResource? = null

    /** 材质：与星系模型**逐项相同**（无光照 + 加法 + 不写深度 + 关色调映射）。 */
    private var material: UnlitMaterial? = null

    /** 场景里的那一个实体。 */
    private var entity: Entity? = null

    /** 实体当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /**
     * 建件时用的张角缩放。
     *
     * 角度已经烘进顶点，改缩放只能重建 —— 所以记下来，`show()` 拿到不同值时才重建。
     */
    private var builtAngularScale: Float = 1f

    /** 是否已经建好（一次建件之后只改变换）。 */
    val isBuilt: Boolean get() = entity != null

    /**
     * 建出测试图并摆到眼位正前方（幂等：重复调用只重新摆位）。
     *
     * @param eyeWorldM 眼位（Stage 坐标，米）：实体原点放在这里，四块板按各自距离往 −Z 铺
     * @param forwardM 房间坐标系里"眼睛看向的方向"（不必归一化）：决定整张图朝哪边
     * @param angularScale 张角缩放（0–1）：窗孔比设计布局小时按比例收，见 [CHART_PANELS]
     * @return 一行读数（失败时说清缺什么）
     */
    fun show(eyeWorldM: Vector3, forwardM: Vector3, angularScale: Float = 1f): String {
        val scale = angularScale.coerceIn(MINIMUM_ANGULAR_SCALE, 1f)
        // 角度烘在顶点里：窗孔比上一次小时只能重建（一次 29 ms，实测）
        if (isBuilt && kotlin.math.abs(scale - builtAngularScale) > ANGULAR_SCALE_REBUILD_EPSILON) {
            close()
        }
        if (!isBuilt && !build(scale)) return "失败：测试图建件失败（看 GALAXY-CHART 警告）"
        val target = entity ?: return "失败：测试图没有实体"
        // 世界可能刚建好（玩家第一次开窗）：挂到当前世界根下，否则窗外看不见
        ensureHosted()
        val transform = target.components?.get(TransformComponent::class.java)
            ?: return "失败：测试图实体没有变换组件（会停在原点）"
        transform.setPosition(eyeWorldM)
        if (forwardM.length() >= MINIMUM_DIRECTION_LENGTH) {
            // 网格里的四边形朝 +Z（与星系模型同一约定）：把 +Z 转到"指向观察者"= 反向看向的方向
            val towardViewer = forwardM.normalize().let { Vector3(-it.x, -it.y, -it.z) }
            runCatching { transform.setQuaternion(quatFromTo(Vector3.FORWARD, towardViewer)) }
                .onFailure {
                    Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 设置朝向失败 -> ${it.message}")
                }
        }
        return describe()
    }

    /** 显示 / 隐藏（不释放资源）。 */
    fun setVisible(visible: Boolean) {
        entity?.components?.get(ModelComponent::class.java)?.isVisible = visible
        Log.i(TAG_GALAXY_CHART, "GALAXY-CHART: 显隐 -> ${if (visible) "显示" else "隐藏"}")
    }

    /** 当前是否可见；`false` 也可能是"还没建"。 */
    fun visible(): Boolean =
        entity?.components?.get(ModelComponent::class.java)?.isVisible ?: false

    /** 实体挂在哪（`true` = 宇宙世界，`false` = 房间容器）。 */
    fun hostedInUniverseWorld(): Boolean = hostedWorld != null

    /** 一行读数：每块板的距离 / 张角 / 颜色，与宿主通道。 */
    fun describe(): String {
        if (!isBuilt) return "GALAXY-CHART: 还没建（`galaxy chart` 建一次）"
        val harbor = if (hostedInUniverseWorld()) "宇宙世界" else "房间容器（窗外看不见）"
        val panelSummary =
            scaledPanels(panels, builtAngularScale).joinToString("；") { panel ->
                "${panel.label} 直径=${"%.1f".format(panel.halfAngleDegrees * 2)}°"
            }
        return "GALAXY-CHART: 已建 可见=${visible()} 宿主=$harbor 布局缩放=${"%.2f".format(builtAngularScale)} 板 $panelSummary"
    }

    /**
     * 迁到**当前**的共享宇宙世界根下（幂等）。
     *
     * 两种时机会用上：建件时世界还没建（玩家还没开窗）；世界被重建过（换房间 / 重扫）。
     */
    fun ensureHosted() {
        val target = entity ?: return
        val world = universeWorld?.invoke()
        if (world === hostedWorld) return
        val previous = hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(target) }
                .onFailure { Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 从旧世界摘除失败 -> ${it.message}") }
        } else {
            runCatching { content.removeRoomEntity(target) }
                .onFailure { Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 从房间摘除失败 -> ${it.message}") }
        }
        if (world == null) {
            content.addRoomEntity(target)
            hostedWorld = null
            return
        }
        world.addChild(target)
        hostedWorld = world
        Log.i(TAG_GALAXY_CHART, "GALAXY-CHART: 已挂进宇宙世界（窗外 Portal 可见）")
    }

    /** 释放整件资源（幂等）。 */
    fun close() {
        entity?.let { current ->
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 从宇宙世界摘除失败 -> ${it.message}") }
            } else {
                runCatching { content.removeRoomEntity(current) }
                    .onFailure { Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 从房间摘除失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedWorld = null
        runCatching { mesh?.close() }
        mesh = null
        runCatching { material?.close() }
        material = null
    }

    /**
     * 建网格 / 材质 / 实体（只做一次）。
     *
     * @param angularScale 张角缩放：窗孔比设计布局小时按比例收（见 [CHART_PANELS]）
     * @return `true` = 已可用（本次建成或本来就有）
     */
    private fun build(angularScale: Float): Boolean {
        if (isBuilt) return true
        val startedAtNanos = System.nanoTime()
        val model = createDistanceChartMeshModel(scaledPanels(panels, angularScale))
        val builtMesh =
            runCatching { createDistanceChartMesh(model) }
                .onFailure {
                    Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull()
                ?: return false
        mesh = builtMesh
        val builtMaterial =
            runCatching {
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(Color4.WHITE)
                    // 与星系模型一致：四边形从任何角度看都是正面
                    setCullingMode(MaterialCullingMode.NONE)
                    // 不写深度：与产品模型同一条绘制策略（这条正是探针要验的）
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            }
                .onFailure {
                    Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull()
        if (builtMaterial == null) {
            runCatching { builtMesh.close() }
            mesh = null
            return false
        }
        material = builtMaterial
        val builtEntity =
            runCatching { ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName("GalaxyDistanceChart") } }
                .onFailure {
                    Log.w(TAG_GALAXY_CHART, "GALAXY-CHART: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull()
        if (builtEntity == null) {
            runCatching { builtMesh.close() }
            runCatching { builtMaterial.close() }
            mesh = null
            material = null
            return false
        }
        entity = builtEntity
        builtAngularScale = angularScale
        val world = universeWorld?.invoke()
        if (world != null) {
            world.addChild(builtEntity)
            hostedWorld = world
            Log.i(TAG_GALAXY_CHART, "GALAXY-CHART: 已挂进宇宙世界（窗外 Portal 可见）")
        } else {
            content.addRoomEntity(builtEntity)
            hostedWorld = null
        }
        val millis = (System.nanoTime() - startedAtNanos) / NANOS_PER_MILLISECOND
        Log.i(
            TAG_GALAXY_CHART,
            "GALAXY-CHART: 建件 ${model.positions.size} 顶点 / ${model.triangleIndices.size / INDICES_PER_TRIANGLE} 三角形 " +
                "耗时=${millis}ms 宿主=${if (hostedInUniverseWorld()) "宇宙世界" else "房间"}",
        )
        return true
    }

    private companion object {
        /** 一个三角形 3 个索引。 */
        const val INDICES_PER_TRIANGLE = 3

        /** 每秒多少纳秒。 */
        const val NANOS_PER_MILLISECOND = 1_000_000L

        /** 判定"方向退化"的长度下限（米）：小于它就不改朝向。 */
        const val MINIMUM_DIRECTION_LENGTH = 1e-4f
    }
}

/**
 * 一块测试板的定义（渲染尺度）。
 *
 * @param label 人读的名字（进读数与日志，不是屏幕文字）
 * @param distanceM 距眼距离（米）：**从眼位沿视线轴量**，不是离窗面
 * @param halfAngleDegrees 半张角（度）：四块板取同一个值，于是"画出来了没有"只由距离决定
 * @param azimuthDegrees 横向偏移（度，向右为正）
 * @param elevationDegrees 纵向偏移（度，向上为正）
 * @param color 顶点色（加法混合下 = 往画面上加什么颜色的光）
 */
data class DistanceChartPanel(
    val label: String,
    val distanceM: Float,
    val halfAngleDegrees: Double,
    val azimuthDegrees: Double,
    val elevationDegrees: Double,
    val color: Color4,
)

/**
 * 默认要验的四个距离（米）：**5 m 是对照组**（在 10 m 天球内），其余三块都在天球外。
 *
 * | 距离 | 想验什么 |
 * | --- | --- |
 * | 5 m | 管线通不通：这块不出现就说明探针本身没画出来，后面的结论全部作废 |
 * | 30 m | 天球（10 m，不写深度）会不会吞掉外面的模型 |
 * | 300 m | 中距离档还在不在（"远离 → 缩小"要经过这一段） |
 * | 6 km | 远平面：这是"缩到 <1 px"所依赖的距离 |
 *
 * **2026-11-15 实测（模拟器）：四块全部画出来了**，6 km 也一样 —— 远平面不在这附近裁。
 * 继续往上扫到 **1e12 m（约 6.7 AU）仍然可见**，说明镜头远平面不是"缩到 <1 px"这条路的门槛。
 * 详细读数见 `docs/changes/2026-11-15-portal-far-plane-and-outside-sky-visibility.md`。
 */
val DEFAULT_CHART_DISTANCES: List<Float> = listOf(5f, 30f, 300f, 6000f)


/**
 * 板颜色（按顺序取）：白（对照）→ 红 → 绿 → 蓝 → 黄 → 品红。
 *
 * 三种纯色通道分开，是为了在 A/B 逐像素差里**按通道认出是哪一块板**：
 * 红板只加红色通道、绿板只加绿色通道 —— 加法混合下这个判据不会被星空底色干扰。
 *
 * ## 蓝色必须是 (0,0,1)，不能带红 / 绿分量
 *
 * 2026-11-15 实测：原来给的是 `(0.2, 0.4, 1)`，归一化后与白色板的方向余弦是 **0.84**，
 * 于是白板边缘的像素被判成蓝板，蓝板读数散布到整个测试图（bbox 覆盖 431×179），
 * 看起来像"蓝板画得到处都是"。纯蓝与白色的余弦是 **0.577**，逐类 argmax 不会再混。
 */
val CHART_PANEL_COLORS: List<Color4> =
    listOf(
        Color4(1f, 1f, 1f, 1f),
        Color4(1f, 0f, 0f, 1f),
        Color4(0f, 1f, 0f, 1f),
        Color4(0f, 0f, 1f, 1f),
        Color4(1f, 1f, 0f, 1f),
        Color4(1f, 0f, 1f, 1f),
    )

/**
 * 一次能验的板数上限（配色表长度）。
 *
 * 超过 6 块时窗孔里塞不下（设计布局的半幅只有 9°，每块板半角 1.7°）：
 * 板与板会重叠，逐通道计数就分不出"是哪一块画出来了"。
 */
val MAX_CHART_PANELS: Int get() = CHART_PANEL_COLORS.size

/** 单块板的半张角（度）。 */
const val CHART_PANEL_HALF_ANGLE_DEGREES: Double = 1.7

/** 列间距（度）：3 列时落在 −6.5° / 0° / +6.5°。 */
private const val CHART_COLUMN_STEP_DEGREES: Double = 6.5

/** 行间距（度）：2 行时落在 +5° / −5°。 */
private const val CHART_ROW_STEP_DEGREES: Double = 5.0

/**
 * 按距离表生成一套测试板（等张角、网格排布）。
 *
 * ## 为什么布局由距离数量决定，而不是写死四个角度
 *
 * 远平面是一条**曲线**（哪一档开始消失），四个点连不出拐点。要按实测改距离表
 * （例如再补 1 km / 2 km / 3 km），只改一张表就能重测，不必动几何代码 ——
 * 布局按 sqrt 分列分行，全部落在 ±8.2° 内（设计半幅 9°）。
 *
 * @param distancesM 距离表（米，1–[MAX_CHART_PANELS] 项）；第 0 项按约定是**对照组**
 * @return 测试板表（顺序与距离表一致）
 */
fun chartPanelsFor(distancesM: List<Float>): List<DistanceChartPanel> {
    require(distancesM.isNotEmpty()) { "测试图至少要一块板" }
    require(distancesM.size <= MAX_CHART_PANELS) {
        "最多 ${MAX_CHART_PANELS} 块板（收到 ${distancesM.size} 块）：再多窗孔里会重叠，逐通道计数就分不出板"
    }
    val columns = when {
        distancesM.size <= 1 -> 1
        distancesM.size <= 4 -> 2
        else -> 3
    }
    val rows = (distancesM.size + columns - 1) / columns
    return distancesM.mapIndexed { index, distanceM ->
        val column = index % columns
        val row = index / columns
        DistanceChartPanel(
            label = LABEL_PREFIXES[index] + formatChartDistance(distanceM),
            distanceM = distanceM,
            halfAngleDegrees = CHART_PANEL_HALF_ANGLE_DEGREES,
            azimuthDegrees = if (columns > 1) (column - (columns - 1) / 2.0) * CHART_COLUMN_STEP_DEGREES else 0.0,
            elevationDegrees = if (rows > 1) ((rows - 1) / 2.0 - row) * CHART_ROW_STEP_DEGREES else 0.0,
            color = CHART_PANEL_COLORS[index],
        )
    }
}

/**
 * 距离的人读写法（读数与日志用，**带单位**）：`5m` / `300m` / `6 km` / `1.5 km` / `1e12m`。
 *
 * 单位写在这里而不是拼在板名外面：外面再拼一个 `m` 会得到 `1 kmm`
 * （2026-11-15 实测读数就是这个样子）。
 *
 * **不许用 `toInt()` 打印距离**：`toInt()` 超过 `Int.MAX_VALUE` 会饱和成 `2147483647`，
 * 于是"3e9 m"在读数里变成一个像是 bug 的数字（2026-11-15 实测踩到）。
 *
 * 只影响显示：判据永远用米，不用这个字符串。
 *
 * @param distanceM 距离（米）
 * @return `5m` / `1.5 km` / `3e12m` 这类写法
 */
fun formatChartDistance(distanceM: Float): String =
    when {
        distanceM >= 1e9f -> "${"%.0e".format(Locale.US, distanceM.toDouble())}m"
        distanceM >= 1000f && distanceM % 1000f == 0f -> "${(distanceM / 1000f).toLong()} km"
        distanceM >= 1000f -> "${"%.1f".format(distanceM / 1000f)} km"
        else -> "${distanceM.toInt()}m"
    }

/** 板名里的颜色前缀（与 [CHART_PANEL_COLORS] 一一对应，人读 + 逐通道判据的对照表）。 */
private val LABEL_PREFIXES = listOf("白", "红", "绿", "蓝", "黄", "品红")

/**
 * 按张角缩放派生出一套测试板（角度乘 [angularScale]，距离不变）。
 *
 * ## 为什么需要缩放
 *
 * 设计布局（中心偏移最多 6.5° + 半角 1.7° ≈ ±8.2°）是按"窗孔半角约 9°"给的。
 * 实测这只窗的 `准星↔窗心` 就有 9.7°，窗孔本身更窄 —— 不缩的话板会落到窗框外，
 * 那时截图上"什么都没画出来"是**假象**（板在窗外面，不是被天球吞了）。
 *
 * 距离**不缩**：距离就是被验的变量，缩了等于换了实验对象。
 *
 * @param panels 原始板表（见 [chartPanelsFor]）
 * @param angularScale 张角缩放（被 [GalaxyDistanceChart.show] 夹在合理区间内）
 * @return 新的一套板（原表不变）
 */
fun scaledPanels(panels: List<DistanceChartPanel>, angularScale: Float): List<DistanceChartPanel> {
    val scale = angularScale.toDouble()
    return panels.map { panel ->
        panel.copy(
            halfAngleDegrees = panel.halfAngleDegrees * scale,
            azimuthDegrees = panel.azimuthDegrees * scale,
            elevationDegrees = panel.elevationDegrees * scale,
        )
    }
}

/**
 * 张角缩放的下限。
 *
 * 0.35 × 2° = 0.7° 半角：2K 窗上仍有约 30 像素宽，能判"画出来了没有"；
 * 再小就接近屏幕上一个点的量级，A/B 求差会被噪声淹掉。
 */
const val MINIMUM_ANGULAR_SCALE = 0.35f

/**
 * 缩放变化超过这个量才重建（避免眼位抖动导致每帧重建）。
 *
 * 0.05 = 半角差 0.1°：肉眼读不出，但足以避免"同一布局反复重建 29 ms 网格"。
 */
private const val ANGULAR_SCALE_REBUILD_EPSILON = 0.05f

/**
 * 把测试板拼成**一个** mesh（四个四边形）。
 *
 * 坐标约定与 `createGalaxyModelMeshModel` 相同：本地 +Z 指向观察者，−Z 是"往前"。
 * 每块板的中心 = `(d·tan 方位, d·tan 俯仰, −d)`，半边长 = `d·tan 半角` ——
 * 于是"半角相同 ⇒ 屏幕上一样大"，距离是唯一变量。
 *
 * @param panels 测试板表
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createDistanceChartMeshModel(panels: List<DistanceChartPanel>): MeshModel {
    require(panels.isNotEmpty()) { "测试图至少要一块板" }
    val positions = ArrayList<Vector3>(panels.size * VERTICES_PER_PANEL)
    val normals = ArrayList<Vector3>(panels.size * VERTICES_PER_PANEL)
    val colors = ArrayList<Color4>(panels.size * VERTICES_PER_PANEL)
    val indices = ArrayList<Int>(panels.size * INDICES_PER_PANEL)

    panels.forEach { panel ->
        val distance = panel.distanceM
        require(distance > 0f) { "板的距离必须为正，收到 $distance" }
        val halfSize = (distance * tan(Math.toRadians(panel.halfAngleDegrees))).toFloat()
        val centerX = (distance * tan(Math.toRadians(panel.azimuthDegrees))).toFloat()
        val centerY = (distance * tan(Math.toRadians(panel.elevationDegrees))).toFloat()
        val z = -distance
        val baseIndex = positions.size
        positions += Vector3(centerX - halfSize, centerY - halfSize, z)
        positions += Vector3(centerX + halfSize, centerY - halfSize, z)
        positions += Vector3(centerX + halfSize, centerY + halfSize, z)
        positions += Vector3(centerX - halfSize, centerY + halfSize, z)
        repeat(VERTICES_PER_PANEL) {
            normals += Vector3(0f, 0f, 1f)
            colors += panel.color
        }
        indices += baseIndex
        indices += baseIndex + 1
        indices += baseIndex + 2
        indices += baseIndex
        indices += baseIndex + 2
        indices += baseIndex + 3
    }

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/**
 * 建测试图的 mesh 资源。
 *
 * 包围盒**按实际顶点算**（不是按某一块板的距离给一个常数）：
 * 6 km 那块板的横向偏移已经到几百米，手写一个常数迟早会小于真实尺寸 ⇒
 * 视锥把整件剔除 ⇒ 症状是"建件成功、画面里什么都没有"。
 *
 * @param model [createDistanceChartMeshModel] 的产物
 */
fun createDistanceChartMesh(model: MeshModel): MeshResource =
    MeshResource.createWithMeshModel(model, distanceChartBoundingBox(model), "GalaxyDistanceChart")

/**
 * 按顶点算包围盒（含 [BOUNDING_MARGIN_SHARE] 余量）。
 *
 * @param model 测试图模型
 * @return 以顶点中点为心、半边长 = 最大半幅 × (1 + 余量) 的包围盒
 */
fun distanceChartBoundingBox(model: MeshModel): BoundingBox {
    if (model.positions.isEmpty()) return BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var minZ = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var maxZ = -Float.MAX_VALUE
    model.positions.forEach { position ->
        if (position.x < minX) minX = position.x
        if (position.y < minY) minY = position.y
        if (position.x > maxX) maxX = position.x
        if (position.y > maxY) maxY = position.y
        if (position.z < minZ) minZ = position.z
        if (position.z > maxZ) maxZ = position.z
    }
    val center = Vector3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
    val extent =
        Vector3(
            (maxX - minX) * 0.5f * (1f + BOUNDING_MARGIN_SHARE),
            (maxY - minY) * 0.5f * (1f + BOUNDING_MARGIN_SHARE),
            (maxZ - minZ) * 0.5f * (1f + BOUNDING_MARGIN_SHARE),
        )
    return BoundingBox(center, extent)
}

/** 每块板 4 个顶点（两个三角形拼一个四边形）。 */
private const val VERTICES_PER_PANEL = 4

/** 每块板 6 个索引。 */
private const val INDICES_PER_PANEL = 6

/** 包围盒余量（相对半幅）：5% 足够盖住浮点误差，又不至于把剔除判据放宽成"永远不剔"。 */
private const val BOUNDING_MARGIN_SHARE = 0.05f

/** 日志标签（与全局 TAG 一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_GALAXY_CHART = "SpaceTraveler"

/**
 * 默认四块测试板（= [DEFAULT_CHART_DISTANCES] 的布局）。
 *
 * 必须放在**全文件最后**：顶层 `val` 按文件顺序初始化，`chartPanelsFor` 会读
 * [CHART_PANEL_COLORS] 与 [LABEL_PREFIXES] —— 写在这些常量之前，类加载时读到 `null` 直接 NPE
 * （2026-11-15 实测：13 个单测全部 `ExceptionInInitializerError`）。
 *
 * 偏移量 ±6.5° / ±5°：大舷窗的张角约 20°，四块板互不重叠又都在窗内。
 */
val CHART_PANELS: List<DistanceChartPanel> = chartPanelsFor(DEFAULT_CHART_DISTANCES)

