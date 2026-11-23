package com.spacetraveler.debug.probe.surface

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
import kotlin.math.tan

/**
 * V3 深度探针的**画出来那一半**：把一个距离上的三格「共面红蓝对照」摆进舷窗的宇宙世界。
 *
 * ## 每格是什么
 *
 * 两个**同向共面**的四边形，只差一个沿视线的前后间隔
 * （0.1 m / 1 m / 10 m，见 [DepthPrecisionModel.COLUMN_SEPARATION_M]）：
 *
 * - 远块：纯红，全张角；
 * - 近块：纯蓝，缩到 0.88，于是远块露出一圈红边 —— 红边是"这格画出来了"的信标。
 *
 * 判读：**格心蓝 = 深度分辨得出这个间隔；格心红 = 分辨不出。**
 * 为什么分辨不出时会变红：深度测试是 `LESS`（相等即失败），网格里远块在前、近块在后，
 * 两个面深度值相同时近块被丢弃，先画的远块留下 —— 所以颜色是**单向**变化的，
 * 不需要"看它闪不闪"这种主观判据。
 *
 * ## 为什么材质是 OPAQUE + 写深度
 *
 * 星系距离图那套用加法混合 + `depthWrite=false`（那是给天空层用的，要叠在星空上）。
 * 深度探针要量的**就是**深度测试本身，所以必须走不透明、开深度测试、**写**深度：
 * 只要写深度被关掉，近块永远后画后赢，三种编码都会"看起来没问题"。
 *
 * ## 为什么挂宇宙世界
 *
 * 舷窗是 Portal：玩家透过窗看到的只有 `UniverseWorld@shared` 这一棵树。
 * 只 `content.addEntity` 的实体在窗外完全不可见（2026-11-15 实测，见 `GalaxyModelRig`）。
 * 地形最终也画在这个世界里，所以在这里量到的深度行为就是地形要面对的那一套。
 *
 * @param content 房间侧容器：宇宙世界还没建时先挂这里（窗外看不见，世界建好后迁过去）
 * @param universeWorld 共享宇宙世界根的提供者；`null` = 世界还没建
 * @param distanceM 这一屏的距离（米）：是**被验的变量**，不随窗孔缩放
 * @param halfAngleDeg 每格半角（度）：按窗孔算出来的值（大窗上更大，判读更清楚）
 * @param nearBehind `true` = 蓝块退到红块**后面**（深度测试的对照，见 [createDepthChartMeshModel]）
 * @param hostInRoom `true` = 只挂在**房间容器**上、不迁进宇宙世界。
 *   用途是给"深度测试到底在哪一层失效"做分层对照：宇宙世界（Portal 里）与房间容器
 *   是两条不同的渲染路径，同一个图卡在两边读数不同，就说明问题在渲染路径而不在几何或材质。
 * @param separationOverrideM 覆盖三列的间隔（米）：给了就让三格都用它（`0` = 完全共面）。
 *   用途是二分"某一档距离上多小的间隔还分辨得开"，以及判 `LESS` / `LEQUAL`。
 */
class DepthPrecisionChart(
    private val content: SpatialViewContent,
    private val universeWorld: (() -> Entity?)? = null,
    private val distanceM: Double,
    private val halfAngleDeg: Double,
    private val nearBehind: Boolean = false,
    private val hostInRoom: Boolean = false,
    private val separationOverrideM: Double? = null,
) {

    /** 建好的整件网格（三格共一份）。 */
    private var mesh: MeshResource? = null

    /** 材质：不透明 + 开深度测试 + 写深度（理由见类注释）。 */
    private var material: UnlitMaterial? = null

    /** 场景里的那一个实体。 */
    private var entity: Entity? = null

    /** 实体当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /** 是否已经建好（一次建件之后只改变换）。 */
    val isBuilt: Boolean get() = entity != null

    /**
     * 建出这一屏并摆到眼位（幂等：重复调用只重新摆位）。
     *
     * @param eyeWorldM 眼位（Stage 坐标，米）：实体原点放在这里，三格按各自距离往 −Z 铺
     * @param forwardM 房间坐标系里"眼睛看向的方向"（不必归一化）：决定整张图朝哪边
     * @return 一行读数（失败时说清缺什么）
     */
    fun show(eyeWorldM: Vector3, forwardM: Vector3): String {
        if (!isBuilt && !build()) return "失败：深度图卡建件失败（看 DEPTH-CHART 警告）"
        val target = entity ?: return "失败：深度图卡没有实体"
        ensureHosted()
        val transform = target.components?.get(TransformComponent::class.java)
            ?: return "失败：深度图卡实体没有变换组件（会停在原点）"
        transform.setPosition(eyeWorldM)
        if (forwardM.length() >= MINIMUM_DIRECTION_LENGTH) {
            // 网格里的四边形朝 +Z：把 +Z 转到"指向观察者" = 反向看向的方向
            val towardViewer = forwardM.normalize().let { Vector3(-it.x, -it.y, -it.z) }
            runCatching { transform.setQuaternion(quatFromTo(Vector3.FORWARD, towardViewer)) }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 设置朝向失败 -> ${it.message}") }
        }
        return describe()
    }

    /** 显示 / 隐藏（不释放资源）。 */
    fun setVisible(visible: Boolean) {
        entity?.components?.get(ModelComponent::class.java)?.isVisible = visible
        Log.i(TAG, "DEPTH-CHART: 显隐 -> ${if (visible) "显示" else "隐藏"}")
    }

    /** 当前是否可见；`false` 也可能是"还没建"。 */
    fun visible(): Boolean = entity?.components?.get(ModelComponent::class.java)?.isVisible ?: false

    /** 实体挂在哪（`true` = 宇宙世界）。 */
    fun hostedInUniverseWorld(): Boolean = hostedWorld != null

    /**
     * 对照模式的后退量（相对距离的份额）。
     *
     * 默认 [DepthPrecisionModel.BEHIND_OFFSET_SHARE]（距离的 10%），保证后退量比任何深度量子都大；
     * 但给了 [separationOverrideM] 时改用它 —— 那时调用方是在**按指定间隔做对照**
     * （例如 `sep 0.1 behind` = 只退 0.1 m，用来验证"比量子小的后退量测不出来"）。
     */
    private fun behindOffsetShare(): Double =
        if (nearBehind && separationOverrideM != null) separationOverrideM / distanceM
        else DepthPrecisionModel.BEHIND_OFFSET_SHARE

    /** 一行读数：距离 / 半角 / 三档间隔 / 宿主。 */
    fun describe(): String {
        if (!isBuilt) return "DEPTH-CHART: 还没建（`surface depth on` 建一次）"
        val harbor = if (hostedInUniverseWorld()) "宇宙世界" else "房间容器（窗外看不见）"
        val separations = DepthPrecisionModel.COLUMN_SEPARATION_M.joinToString("/") { "%.2fm".format(it) }
        val spacing =
            if (separationOverrideM != null) {
                "间隔=覆盖 ${"%.4g".format(separationOverrideM)}m（三格同值）"
            } else {
                "间隔=$separations"
            }
        val order =
            if (nearBehind) {
                "蓝块在后（后退=%.4gm，对照：应变红）".format(distanceM * behindOffsetShare())
            } else {
                "蓝块在前（蓝=分辨出）"
            }
        return "DEPTH-CHART: 已建 距离=${"%.0f".format(distanceM)}m 半角=${"%.2f".format(halfAngleDeg)}° " +
            "$spacing 判据=$order 可见=${visible()} 宿主=$harbor"
    }

    /**
     * 迁到**当前**的共享宇宙世界根下（幂等）。
     *
     * 两种时机会用上：建件时世界还没建（玩家还没开窗）；世界被重建过（换房间 / 重扫）。
     */
    fun ensureHosted() {
        val target = entity ?: return
        // 房间对照模式：只留在房间容器上，绝不迁进宇宙世界（否则对照就没了）
        if (hostInRoom) {
            if (hostedWorld == null) return
            val previous = hostedWorld ?: return
            runCatching { previous.removeChild(target) }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 从宇宙世界摘回房间失败 -> ${it.message}") }
            runCatching { content.addEntity(target) }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 挂回房间失败 -> ${it.message}") }
            hostedWorld = null
            return
        }
        val world = universeWorld?.invoke()
        if (world === hostedWorld) return
        val previous = hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(target) }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 从旧世界摘除失败 -> ${it.message}") }
        } else {
            runCatching { content.removeEntity(target) }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 从房间摘除失败 -> ${it.message}") }
        }
        if (world == null) {
            content.addEntity(target)
            hostedWorld = null
            return
        }
        world.addChild(target)
        hostedWorld = world
        Log.i(TAG, "DEPTH-CHART: 已挂进宇宙世界（窗外 Portal 可见）")
    }

    /** 释放整件资源（幂等）。 */
    fun close() {
        entity?.let { current ->
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG, "DEPTH-CHART: 从宇宙世界摘除失败 -> ${it.message}") }
            } else {
                runCatching { content.removeEntity(current) }
                    .onFailure { Log.w(TAG, "DEPTH-CHART: 从房间摘除失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedWorld = null
        runCatching { mesh?.close() }
        mesh = null
        runCatching { material?.close() }
        material = null
    }

    /** 建网格 / 材质 / 实体（只做一次）。 */
    private fun build(): Boolean {
        if (isBuilt) return true
        val cells = DepthPrecisionModel.chartCellsFor(distanceM, halfAngleDeg, separationOverrideM = separationOverrideM)
        val model = createDepthChartMeshModel(
            cells = cells,
            halfAngleDeg = halfAngleDeg,
            nearBehind = nearBehind,
            behindOffsetShare = behindOffsetShare(),
        )
        val builtMesh =
            runCatching { createDepthChartMesh(model) }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
                ?: return false
        mesh = builtMesh
        val builtMaterial =
            runCatching {
                UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    // 顶点色承担红 / 蓝：基色必须是白，否则两种颜色都会被乘暗
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    // 探针量的是深度测试本身，两条都必须开（只开测试不写深度也能骗过判据）
                    setDepthTest(true)
                    setDepthWrite(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (builtMaterial == null) {
            runCatching { builtMesh.close() }
            mesh = null
            return false
        }
        material = builtMaterial
        val builtEntity =
            runCatching { ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName("DepthPrecisionChart") } }
                .onFailure { Log.w(TAG, "DEPTH-CHART: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (builtEntity == null) {
            runCatching { builtMesh.close() }
            runCatching { builtMaterial.close() }
            mesh = null
            material = null
            return false
        }
        entity = builtEntity
        Log.i(
            TAG,
            "DEPTH-CHART: 建件 ${model.positions.size} 顶点 / ${model.triangleIndices.size / INDICES_PER_TRIANGLE} 三角形 " +
                "距离=${"%.0f".format(distanceM)}m 半角=${"%.2f".format(halfAngleDeg)}°",
        )
        return true
    }

    private companion object {
        /** 一个三角形 3 个索引。 */
        const val INDICES_PER_TRIANGLE = 3

        /** 判定"方向退化"的长度下限（米）：小于它就不改朝向。 */
        const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /** 日志标签（与全局 TAG 一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
        const val TAG = "SpaceTraveler"
    }
}

/**
 * 把一屏三格拼成**一个** mesh（每格两块四边形，远红 / 近蓝）。
 *
 * ## 顶点顺序就是判据的一部分
 *
 * 每格先写**远块**再写**近块**。深度测试 `LESS` 下，两面深度相同时后写的近块被丢弃，
 * 于是"分辨不出"稳定表现为**格心红**，而不是"时红时蓝"。这个顺序不能随手改成先近后远 ——
 * 改了判据方向就反了（近块老是赢，三种编码都会显示"没问题"）。
 *
 * ## 坐标系
 *
 * 与星系距离图同一套：本地 +Z 指向观察者、−Z 是"往前"。
 * 格心 = `(d·tan 偏航, d·tan 俯仰, −d)`，半边长 = `d·tan 半角`，
 * 所以**角大小与距离无关**（距离只改世界尺寸，1 km → 40 km 相差 40 倍）。
 *
 * @param cells 一屏的格子（通常 3 格，同距离）
 * @param halfAngleDeg 每格半角（度）
 * @param nearScale 近块相对远块的缩放（默认 [DepthPrecisionModel.NEAR_QUAD_SCALE]）
 * @param anchorDistanceM 抬头锚点的距离（米，默认 [DepthPrecisionModel.NEAR_ANCHOR_DISTANCE_M]）：
 *   **必须**带上，否则 10.7 km / 40 km 两档会被整件剔掉（理由见该常量）
 * @param nearBehind `false`（默认）= 蓝块在红块**前方**一个列间隔：分辨得出 ⇒ 格心蓝；
 *   `true` = 蓝块退到红块**后方** `distance × BEHIND_OFFSET_SHARE` 处：这是**深度测试本身的对照** ——
 *   深度测试真在跑时蓝块必被红块挡掉 ⇒ 格心红；仍旧蓝就说明深度测试没生效
 *   （后画的后赢）。后退量取距离的 10% 而不是列间隔，理由见 [DepthPrecisionModel.BEHIND_OFFSET_SHARE]
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createDepthChartMeshModel(
    cells: List<DepthPrecisionModel.DepthChartCell>,
    halfAngleDeg: Double,
    nearScale: Double = DepthPrecisionModel.NEAR_QUAD_SCALE,
    anchorDistanceM: Double = DepthPrecisionModel.NEAR_ANCHOR_DISTANCE_M,
    nearBehind: Boolean = false,
    behindOffsetShare: Double = DepthPrecisionModel.BEHIND_OFFSET_SHARE,
): MeshModel {
    require(cells.isNotEmpty()) { "深度图卡至少要一格" }
    require(halfAngleDeg > 0.0) { "半角必须为正，收到 $halfAngleDeg" }
    require(nearScale > 0.0 && nearScale < 1.0) { "近块缩放必须在 (0,1)，收到 $nearScale" }
    require(anchorDistanceM > 0.0) { "锚点距离必须为正，收到 $anchorDistanceM" }
    // 只有对照模式才用到后退量；正常摆法下覆盖间隔 0 会让份额算成 0，那不是错误
    if (nearBehind) {
        require(behindOffsetShare > 0.0) { "对照模式的后退份额必须为正，收到 $behindOffsetShare" }
    }
    require(anchorDistanceM < cells.minOf { it.distanceM }) {
        "锚点距离 $anchorDistanceM 必须比最近的一格（${cells.minOf { it.distanceM }}）更近，否则它就不是锚点"
    }
    val positions = ArrayList<Vector3>(cells.size * VERTICES_PER_QUAD * 2)
    val normals = ArrayList<Vector3>(cells.size * VERTICES_PER_QUAD * 2)
    val colors = ArrayList<Color4>(cells.size * VERTICES_PER_QUAD * 2)
    val indices = ArrayList<Int>(cells.size * INDICES_PER_QUAD * 2)
    val halfAngleTan = tan(Math.toRadians(halfAngleDeg))
    cells.forEach { cell ->
        val distance = cell.distanceM
        require(distance > 0.0) { "格子的距离必须为正，收到 $distance" }
        // 对照模式不用列间隔（它会把后退量量化掉，见 BEHIND_OFFSET_SHARE），
        // 所以只在正常摆法下要求"间隔不小于 0 且小于距离"。
        // 0 是**允许**的：共面恰好是判 LESS / LEQUAL 的判据（见 chartCellsFor 的 separationOverrideM）
        if (!nearBehind) {
            require(cell.separationM >= 0.0 && cell.separationM < distance) {
                "间隔 ${cell.separationM}m 必须在 [0, 距离 ${distance}m) 之间"
            }
        }
        // 远块：整张角，红
        val farHalfSize = (distance * halfAngleTan).toFloat()
        val farCenterX = (distance * tan(Math.toRadians(cell.yawDeg))).toFloat()
        val farCenterY = (distance * tan(Math.toRadians(cell.pitchDeg))).toFloat()
        addQuad(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            centerX = farCenterX,
            centerY = farCenterY,
            z = (-distance).toFloat(),
            halfSize = farHalfSize,
            color = COLOR_FAR,
        )
        // 近块：缩到 nearScale，蓝。尺寸按它**自己的**距离算，于是角大小恰为 nearScale × 整张角
        // 对照模式下退到 distance × 份额处：角大小仍是整张角的 nearScale（屏幕尺寸只由角度决定），
        // 侧向偏移也按自己的距离算 ⇒ 与远块**共轴**，屏幕上同心。
        val nearDistance = if (nearBehind) distance + distance * behindOffsetShare else distance - cell.separationM
        val nearHalfSize = (nearDistance * halfAngleTan * nearScale).toFloat()
        val nearCenterX = (nearDistance * tan(Math.toRadians(cell.yawDeg))).toFloat()
        val nearCenterY = (nearDistance * tan(Math.toRadians(cell.pitchDeg))).toFloat()
        addQuad(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            centerX = nearCenterX,
            centerY = nearCenterY,
            z = (-nearDistance).toFloat(),
            halfSize = nearHalfSize,
            color = COLOR_NEAR,
        )
    }
    // 抬头锚点：贴在 1 m 处的一粒"零像素"面片。它不参与判读，只为让整件网格的
    // 包围盒 / 顶点集里存在一个近处证据 —— 否则整件都在 10.24 km 之外会被整件剔掉，
    // 读到的"没画出来"跟深度毫无关系（见 NEAR_ANCHOR_DISTANCE_M）。
    addQuad(
        positions = positions,
        normals = normals,
        colors = colors,
        indices = indices,
        centerX = 0f,
        centerY = 0f,
        z = (-anchorDistanceM).toFloat(),
        halfSize = DepthPrecisionModel.ANCHOR_HALF_SIZE_M.toFloat(),
        color = COLOR_ANCHOR,
    )
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/**
 * 向各缓冲区追加一个朝向 +Z 的四边形（两个三角形，右手序）。
 *
 * @param centerX 中心横向坐标（米，本地系）
 * @param centerY 中心纵向坐标（米，本地系）
 * @param z 平面的 z 坐标（米，本地系；前方为负）
 * @param halfSize 半边长（米）
 * @param color 顶点色（四个顶点同色）
 */
private fun addQuad(
    positions: MutableList<Vector3>,
    normals: MutableList<Vector3>,
    colors: MutableList<Color4>,
    indices: MutableList<Int>,
    centerX: Float,
    centerY: Float,
    z: Float,
    halfSize: Float,
    color: Color4,
) {
    val baseIndex = positions.size
    positions += Vector3(centerX - halfSize, centerY - halfSize, z)
    positions += Vector3(centerX + halfSize, centerY - halfSize, z)
    positions += Vector3(centerX + halfSize, centerY + halfSize, z)
    positions += Vector3(centerX - halfSize, centerY + halfSize, z)
    repeat(VERTICES_PER_QUAD) {
        normals += Vector3(0f, 0f, 1f)
        colors += color
    }
    indices += baseIndex
    indices += baseIndex + 1
    indices += baseIndex + 2
    indices += baseIndex
    indices += baseIndex + 2
    indices += baseIndex + 3
}

/**
 * 建深度图卡的 mesh 资源。
 *
 * 包围盒**按实际顶点算**：40 km 那档的横向偏移是几百米，手写一个常数迟早会小于真实尺寸
 * ⇒ 视锥把整件剔掉 ⇒ 症状是"建件成功、画面里什么都没有"。
 *
 * 同理，[createDepthChartMeshModel] 里的**抬头锚点**必须留在这份盒子里：整件都在
 * ~10.24 km 之外时平台会整件剔掉（见 `NEAR_ANCHOR_DISTANCE_M`），而锚点是那唯一的近处证据。
 *
 * @param model [createDepthChartMeshModel] 的产物
 */
fun createDepthChartMesh(model: MeshModel): MeshResource =
    MeshResource.createWithMeshModel(model, depthChartBoundingBox(model), "DepthPrecisionChart")

/**
 * 按顶点算包围盒（含 [BOUNDING_MARGIN_SHARE] 余量）。
 *
 * @param model 深度图卡模型
 * @return 以顶点中点为心、半幅 = 最大半幅 × (1 + 余量) 的包围盒
 */
fun depthChartBoundingBox(model: MeshModel): BoundingBox {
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

/** 远块的颜色：纯红（`(1,0,0)`）。格心变红是"深度分辨不出"的判据本体。 */
val COLOR_FAR: Color4 = Color4(1f, 0f, 0f, 1f)

/** 近块的颜色：纯蓝（`(0,0,1)`）。格心是蓝的才算这一格通过。 */
val COLOR_NEAR: Color4 = Color4(0f, 0f, 1f, 1f)

/**
 * 抬头锚点的颜色：纯黑（`(0,0,0)`）。
 *
 * 黑是为了"万一它挤出一个像素"时，在不透明材质下也不至于抢眼 —— 但它本来就不该有像素：
 * 半尺寸 1e-4 m 在 1 m 外只占 0.006°，不足 0.2 px。
 */
val COLOR_ANCHOR: Color4 = Color4(0f, 0f, 0f, 1f)

/** 每个四边形 4 个顶点。 */
private const val VERTICES_PER_QUAD = 4

/** 每个四边形 6 个索引。 */
private const val INDICES_PER_QUAD = 6

/** 包围盒余量（相对半幅）：5% 足够盖住浮点误差，又不至于把剔除判据放宽成"永远不剔"。 */
private const val BOUNDING_MARGIN_SHARE = 0.05f
